/*
 * Copyright (C) 2026  Shubham Gorai
 *
 * This program is free software: you can redistribute it and/or modify
 * it under the terms of the GNU General Public License as published by
 * the Free Software Foundation, either version 3 of the License, or
 * (at your option) any later version.
 *
 * This program is distributed in the hope that it will be useful,
 * but WITHOUT ANY WARRANTY; without even the implied warranty of
 * MERCHANTABILITY or FITNESS FOR A PARTICULAR PURPOSE.  See the
 * GNU General Public License for more details.
 *
 * You should have received a copy of the GNU General Public License
 * along with this program.  If not, see <https://www.gnu.org/licenses/>.
 */
package shub39.momentum.viewmodels

import android.util.Log
import androidx.compose.ui.util.fastForEachIndexed
import androidx.core.net.toUri
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import androidx.media3.common.MediaItem
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.ExoPlayer.Builder
import androidx.media3.exoplayer.ExoPlayer.REPEAT_MODE_ALL
import io.github.vinceglb.filekit.PlatformFile
import io.github.vinceglb.filekit.dialogs.toAndroidUri
import java.time.LocalDate
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.koin.core.annotation.KoinViewModel
import shub39.momentum.core.data_classes.Day
import shub39.momentum.core.data_classes.MontageConfig
import shub39.momentum.core.data_classes.Project
import shub39.momentum.core.data_classes.toMontageConfig
import shub39.momentum.core.data_classes.toMontageOptions
import shub39.momentum.core.enums.VideoAction
import shub39.momentum.core.interfaces.AlarmScheduler
import shub39.momentum.core.interfaces.FaceDetector
import shub39.momentum.core.interfaces.MontageMaker
import shub39.momentum.core.interfaces.MontageState
import shub39.momentum.core.interfaces.ProjectRepository
import shub39.momentum.core.interfaces.ProjectSelection
import shub39.momentum.data.ImageHandler
import shub39.momentum.data.MontageHandler
import shub39.momentum.data.availablePhotoDate
import shub39.momentum.presentation.project.PhotoImportState
import shub39.momentum.presentation.project.ProjectAction
import shub39.momentum.presentation.project.ProjectState
import shub39.momentum.presentation.project.ScanState

@OptIn(ExperimentalCoroutinesApi::class)
@KoinViewModel
class ProjectViewModel(
    private val selection: ProjectSelection,
    private val montageMaker: MontageMaker,
    private val faceDetector: FaceDetector,
    private val repository: ProjectRepository,
    private val scheduler: AlarmScheduler,
    private val imageHandler: ImageHandler,
    private val montageHandler: MontageHandler,
) : ViewModel() {
    private val _exoPlayer = MutableStateFlow<ExoPlayer?>(null)
    val exoPlayer =
        _exoPlayer
            .asStateFlow()
            .stateIn(
                scope = viewModelScope,
                started = SharingStarted.WhileSubscribed(5000),
                initialValue = null,
            )

    /** The only state without a persistent owner: in-flight montages and face scans. */
    private val ephemeral = MutableStateFlow(ProjectEphemeral())
    private var cancelPhotoImport = false

    private val content: Flow<ProjectContent> =
        selection.selectedProjectId.flatMapLatest { projectId ->
            if (projectId == null) {
                flowOf(ProjectContent())
            } else {
                combine(
                    repository.getProjectByIdFlow(projectId),
                    repository.getDaysByProjectId(projectId),
                    repository.getMontageOptionsFlow(projectId),
                ) { project, days, options ->
                    ProjectContent(
                        project = project,
                        days = days,
                        montageConfig = options?.toMontageConfig() ?: MontageConfig(),
                    )
                }
            }
        }

    val state =
        combine(content, ephemeral) { content, ephemeral ->
                ProjectState(
                    project = content.project,
                    days = content.days,
                    montage = ephemeral.montage,
                    montageConfig = content.montageConfig,
                    scanState = ephemeral.scanState,
                    photoImport = ephemeral.photoImport,
                )
            }
            .stateIn(
                scope = viewModelScope,
                started = SharingStarted.WhileSubscribed(5000),
                initialValue = ProjectState(),
            )

    init {
        // Selecting another project discards everything scoped to the previous one
        viewModelScope.launch {
            selection.selectedProjectId.collect {
                _exoPlayer.value?.release()
                _exoPlayer.value = null
                ephemeral.value = ProjectEphemeral()
            }
        }
    }

    fun onAction(action: ProjectAction) {
        when (action) {
            is ProjectAction.OnUpdateCameraOptions ->
                viewModelScope.launch {
                    val currentProject = state.value.project ?: return@launch
                    repository.upsertProject(
                        currentProject.copy(cameraOptions = action.cameraOptions)
                    )
                }

            is OnUpdateProject ->
                viewModelScope.launch {
                    repository.upsertProject(action.project)
                    scheduler.schedule(action.project)
                }

            is OnDeleteProject ->
                viewModelScope.launch {
                    repository.deleteProject(action.project)
                    scheduler.cancel(action.project)
                    selection.clearSelection()
                }

            is OnDeleteDay ->
                viewModelScope.launch { imageHandler.dayPhotoStore.removeDay(action.day) }

            is OnUpsertDay ->
                viewModelScope.launch {
                    if (action.isNewImage) {
                        val uri = PlatformFile(action.day.image).toAndroidUri()
                        val faceData = faceDetector.getFaceDataFromUri(uri)
                        Log.d("ProjectViewModel", "faceData : $faceData")

                        imageHandler.dayPhotoStore.saveImage(
                            action.day.copy(faceData = faceData),
                            replace = true,
                        )
                    } else {
                        imageHandler.dayPhotoStore.updateDay(action.day) { current ->
                            current.copy(
                                comment = action.day.comment,
                                isFavorite = action.day.isFavorite,
                            )
                        }
                    }
                }

            is OnUpdateDayComment ->
                viewModelScope.launch {
                    imageHandler.dayPhotoStore.updateDay(action.day) { current ->
                        current.copy(comment = action.comment)
                    }
                }

            is OnUpdateDayFavorite ->
                viewModelScope.launch {
                    imageHandler.dayPhotoStore.updateDay(action.day) { current ->
                        current.copy(isFavorite = action.isFavorite)
                    }
                }

            is OnImportPhotos -> {
                val projectId = selection.selectedProjectId.value ?: return
                if (
                    action.images.isEmpty() || ephemeral.value.photoImport != PhotoImportState.Idle
                ) {
                    return
                }
                cancelPhotoImport = false
                ephemeral.update {
                    it.copy(photoImport = PhotoImportState.Processing(0, action.images.size))
                }
                viewModelScope.launch {
                    var imported = 0
                    var skipped = 0
                    var failed = 0
                    try {
                        for ((index, uri) in action.images.withIndex()) {
                            if (cancelPhotoImport) break
                            if (selection.selectedProjectId.value != projectId) return@launch

                            try {
                                val photoDate =
                                    withContext(Dispatchers.IO) { imageHandler.getPhotoDate(uri) }
                                val date =
                                    availablePhotoDate(photoDate, emptySet(), LocalDate.now())
                                if (
                                    date == null ||
                                        repository.getDaysByProjectId(projectId).first().any {
                                            it.date == date
                                        }
                                ) {
                                    skipped++
                                } else {
                                    val day =
                                        Day(
                                            projectId = projectId,
                                            image = uri.toString(),
                                            comment = null,
                                            date = date,
                                            isFavorite = false,
                                        )
                                    val faceData = faceDetector.getFaceDataFromUri(uri)
                                    if (
                                        imageHandler.dayPhotoStore.saveImage(
                                            day.copy(faceData = faceData),
                                            replace = false,
                                        )
                                    )
                                        imported++
                                    else skipped++
                                }
                            } catch (exception: CancellationException) {
                                throw exception
                            } catch (exception: Exception) {
                                Log.e("ProjectViewModel", "Could not import photo", exception)
                                failed++
                            }

                            ephemeral.update {
                                val progress = it.photoImport as? PhotoImportState.Processing
                                if (progress == null) it
                                else it.copy(photoImport = progress.copy(processed = index + 1))
                            }
                        }
                    } catch (exception: CancellationException) {
                        throw exception
                    } catch (exception: Exception) {
                        Log.e("ProjectViewModel", "Could not import photos", exception)
                        failed += action.images.size - imported - skipped - failed
                    } finally {
                        if (selection.selectedProjectId.value == projectId) {
                            ephemeral.update {
                                it.copy(
                                    photoImport =
                                        PhotoImportState.Done(
                                            imported,
                                            skipped,
                                            failed,
                                            action.images.size - imported - skipped - failed,
                                        )
                                )
                            }
                        }
                    }
                }
            }

            OnCancelPhotoImport -> {
                cancelPhotoImport = true
                ephemeral.update {
                    val progress = it.photoImport as? PhotoImportState.Processing
                    if (progress == null) it
                    else it.copy(photoImport = progress.copy(isCancelling = true))
                }
            }

            OnClearPhotoImport -> {
                ephemeral.update { it.copy(photoImport = PhotoImportState.Idle) }
            }

            is OnCreateMontage ->
                viewModelScope.launch {
                    val projectId = selection.selectedProjectId.value ?: return@launch
                    val options = state.value.montageConfig.toMontageOptions(projectId)

                    val builtMontage =
                        montageHandler.getBuiltMontage(
                            projectId = projectId,
                            options = options,
                            days = action.days,
                        )
                    if (builtMontage != null) {
                        _exoPlayer.value?.apply {
                            clearMediaItems()
                            setMediaItem(MediaItem.fromUri(builtMontage.toUri()))
                            prepare()
                        }

                        ephemeral.update {
                            it.copy(
                                montage =
                                    MontageState.Success(
                                        file = builtMontage,
                                        config = state.value.montageConfig,
                                    )
                            )
                        }
                    } else {
                        montageMaker
                            .createMontageFlow(
                                days = action.days,
                                config = state.value.montageConfig,
                            )
                            .flowOn(Dispatchers.Default)
                            .collect { montageState ->
                                Log.d("ProjectViewModel", "Montage state: $montageState")

                                if (montageState is MontageState.Success) {
                                    val file =
                                        montageHandler.copyMontageToFiles(
                                            montage = montageState.file,
                                            projectId = projectId,
                                            options = options,
                                            days = action.days,
                                        )

                                    _exoPlayer.value?.apply {
                                        clearMediaItems()
                                        setMediaItem(MediaItem.fromUri(file.toUri()))
                                        prepare()
                                    }

                                    ephemeral.update {
                                        it.copy(
                                            montage =
                                                montageState.copy(
                                                    file = file,
                                                    config = state.value.montageConfig,
                                                )
                                        )
                                    }
                                } else {
                                    ephemeral.update { it.copy(montage = montageState) }
                                }
                            }
                    }
                }

            OnClearMontageState -> {
                _exoPlayer.value?.release()
                _exoPlayer.value = null
                ephemeral.update { it.copy(montage = MontageState.ProcessingImages()) }
            }

            is OnPlayerAction -> {
                _exoPlayer.value?.let {
                    when (action.playerAction.action) {
                        VideoAction.PLAY -> it.play()
                        VideoAction.PAUSE -> it.pause()
                        VideoAction.SEEK -> {
                            (action.playerAction.data as? Long)?.let { position ->
                                it.seekTo(position)
                            }
                        }
                    }
                }
            }

            is OnInitializeExoPlayer -> {
                if (_exoPlayer.value == null) {
                    _exoPlayer.update {
                        Builder(action.context).build().apply {
                            prepare()
                            repeatMode = REPEAT_MODE_ALL
                        }
                    }
                }
            }

            is OnEditMontageConfig -> {
                viewModelScope.launch {
                    selection.selectedProjectId.value?.let { projectId ->
                        repository.upsertMontageOptions(action.config.toMontageOptions(projectId))
                    }
                }
            }

            is OnUpdateReminder ->
                viewModelScope.launch {
                    val newProject =
                        state.value.project?.copy(alarm = action.alarmData) ?: return@launch

                    repository.upsertProject(newProject)

                    if (action.alarmData == null) {
                        scheduler.cancel(newProject)
                    } else {
                        scheduler.schedule(newProject)
                    }
                }

            is OnResetMontagePrefs ->
                viewModelScope.launch {
                    selection.selectedProjectId.value?.let { projectId ->
                        repository.upsertMontageOptions(MontageConfig().toMontageOptions(projectId))
                    }
                }

            OnStartFaceScan ->
                viewModelScope.launch {
                    if (state.value.days.isEmpty()) return@launch

                    ephemeral.update { it.copy(scanState = ScanState.Processing(0f)) }
                    val size = state.value.days.size

                    try {
                        withContext(Dispatchers.IO) {
                            state.value.days.fastForEachIndexed { index, day ->
                                ephemeral.update {
                                    it.copy(
                                        scanState =
                                            ScanState.Processing(index.toFloat() / size.toFloat())
                                    )
                                }

                                val uri = PlatformFile(day.image).toAndroidUri()
                                val faceData = faceDetector.getFaceDataFromUri(uri)
                                imageHandler.dayPhotoStore.updateDay(day) { current ->
                                    if (current.image == day.image)
                                        current.copy(faceData = faceData)
                                    else current
                                }
                            }
                        }
                    } catch (e: Exception) {
                        Log.e("ProjectViewModel", "Error while scanning project for faces: ", e)
                    } finally {
                        ephemeral.update { it.copy(scanState = ScanState.Done) }
                    }
                }

            OnResetScanState -> {
                ephemeral.update { it.copy(scanState = ScanState.Idle) }
            }
        }
    }

    override fun onCleared() {
        super.onCleared()
        _exoPlayer.value?.release()
    }
}

/** Project data owned by [ProjectRepository]; the only flow this screen derives from. */
private data class ProjectContent(
    val project: Project? = null,
    val days: List<Day> = emptyList(),
    val montageConfig: MontageConfig = MontageConfig(),
)

/** In-flight state that belongs to the session, not to the database. */
private data class ProjectEphemeral(
    val montage: MontageState = MontageState.ProcessingImages(),
    val scanState: ScanState = ScanState.Idle,
    val photoImport: PhotoImportState = PhotoImportState.Idle,
)
