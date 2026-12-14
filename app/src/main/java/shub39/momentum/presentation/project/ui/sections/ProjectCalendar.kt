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
package shub39.momentum.presentation.project.ui.sections

import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilledTonalIconButton
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.MaterialTheme.colorScheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarDuration
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import com.kizitonwose.calendar.compose.VerticalCalendar
import com.kizitonwose.calendar.compose.rememberCalendarState
import com.kizitonwose.calendar.core.OutDateStyle
import com.kizitonwose.calendar.core.yearMonth
import com.skydoves.landscapist.coil3.CoilImage
import java.time.LocalDate
import java.time.YearMonth
import java.time.format.DateTimeFormatter
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.launch
import shub39.momentum.R
import shub39.momentum.core.data_classes.Day
import shub39.momentum.core.data_classes.Project
import shub39.momentum.core.data_classes.Theme
import shub39.momentum.core.enums.AppTheme
import shub39.momentum.data.getPlaceholder
import shub39.momentum.presentation.project.PhotoImportState
import shub39.momentum.presentation.project.ProjectAction
import shub39.momentum.presentation.project.ProjectState
import shub39.momentum.presentation.shared.ExpressiveTopBar
import shub39.momentum.presentation.shared.LazierBlur
import shub39.momentum.presentation.shared.LazierDefaults
import shub39.momentum.presentation.shared.LazierDefaults.lazierEdgeBlur
import shub39.momentum.presentation.shared.MomentumTheme
import shub39.momentum.presentation.shared.flexFontEmphasis
import shub39.momentum.presentation.shared.flexFontRounded
import shub39.momentum.presentation.shared.photoBlur
import shub39.momentum.presentation.shared.photoEdgeBlur

@Composable
fun ProjectCalendar(
    state: ProjectState,
    onAction: (ProjectAction) -> Unit,
    onNavigateBack: () -> Unit,
    onNavigateToDayInfo: (Long) -> Unit,
) {
    val context = LocalContext.current
    val snackbarHostState = remember { SnackbarHostState() }
    val snackbarScope = rememberCoroutineScope()
    val importing = state.photoImport is PhotoImportState.Processing
    val startMonth =
        minOf(
            YearMonth.of(2025, 1),
            state.days.minOfOrNull { YearMonth.from(LocalDate.ofEpochDay(it.date)) }
                ?: YearMonth.now(),
        )
    val calendarState =
        rememberCalendarState(
            startMonth = startMonth,
            endMonth = YearMonth.now(),
            firstVisibleMonth = YearMonth.now(),
            outDateStyle = OutDateStyle.EndOfRow,
        )
    val imagePicker =
        rememberLauncherForActivityResult(ActivityResultContracts.PickMultipleVisualMedia()) {
            images ->
            if (images.isNotEmpty()) onAction(ProjectAction.OnImportPhotos(images))
        }

    BackHandler(enabled = importing) { onAction(ProjectAction.OnCancelPhotoImport) }

    LaunchedEffect(startMonth) { calendarState.startMonth = startMonth }

    LaunchedEffect(state.photoImport) {
        val result = state.photoImport as? PhotoImportState.Done ?: return@LaunchedEffect
        showPhotoImportResult(
            snackbarScope = snackbarScope,
            snackbarHostState = snackbarHostState,
            message =
                context.getString(
                    if (result.unprocessed > 0) R.string.photo_import_stopped
                    else R.string.photo_import_result,
                    result.imported,
                    result.skipped,
                    result.failed,
                    result.unprocessed,
                ),
            onClear = { onAction(ProjectAction.OnClearPhotoImport) },
        )
    }

    Scaffold(
        snackbarHost = { SnackbarHost(snackbarHostState) },
        topBar = {
            ExpressiveTopBar(
                title = {
                    Text(text = stringResource(R.string.calendar), fontFamily = flexFontEmphasis())
                },
                navigationIcon = {
                    FilledTonalIconButton(onClick = onNavigateBack, enabled = !importing) {
                        Icon(
                            painter = painterResource(R.drawable.nav_arrow_back),
                            contentDescription = null,
                        )
                    }
                },
                actions = {
                    val progress = state.photoImport as? PhotoImportState.Processing
                    if (progress != null) {
                        Text(
                            text = "${progress.processed}/${progress.total}",
                            modifier = Modifier.padding(end = 8.dp),
                        )
                        CircularProgressIndicator(
                            modifier = Modifier.padding(end = 16.dp).size(24.dp)
                        )
                        TextButton(
                            enabled = !progress.isCancelling,
                            onClick = { onAction(ProjectAction.OnCancelPhotoImport) },
                        ) {
                            Text(
                                stringResource(
                                    if (progress.isCancelling) R.string.photo_import_stopping
                                    else R.string.cancel
                                )
                            )
                        }
                    } else {
                        FilledTonalIconButton(
                            enabled =
                                state.project != null && state.photoImport == PhotoImportState.Idle,
                            onClick = {
                                imagePicker.launch(
                                    PickVisualMediaRequest(
                                        ActivityResultContracts.PickVisualMedia.ImageOnly
                                    )
                                )
                            },
                        ) {
                            Icon(
                                painter = painterResource(R.drawable.add_photo),
                                contentDescription = stringResource(R.string.import_photos),
                            )
                        }
                    }
                },
            )
        },
    ) { padding ->
        val today = LocalDate.now()
        VerticalCalendar(
            reverseLayout = true,
            state = calendarState,
            contentPadding = LazierDefaults.contentPaddingWith(padding),
            modifier = Modifier.fillMaxWidth().lazierEdgeBlur(LazierBlur.Top),
            monthHeader = { month ->
                val days =
                    state.days.count { LocalDate.ofEpochDay(it.date).yearMonth == month.yearMonth }

                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween,
                    modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp).fillMaxWidth(),
                ) {
                    Text(
                        text = month.yearMonth.format(DateTimeFormatter.ofPattern("MMMM yyyy")),
                        style =
                            MaterialTheme.typography.headlineSmall.copy(
                                fontFamily = flexFontEmphasis()
                            ),
                    )

                    Card(
                        colors =
                            CardDefaults.cardColors(
                                contentColor = colorScheme.onPrimary,
                                containerColor = colorScheme.primary,
                            ),
                        shape = CircleShape,
                    ) {
                        Text(
                            text = "$days/${month.yearMonth.lengthOfMonth()}",
                            modifier = Modifier.padding(8.dp),
                            fontFamily = flexFontRounded(),
                        )
                    }
                }
            },
            monthFooter = { Spacer(modifier = Modifier.height(16.dp)) },
            dayContent = { day ->
                if (day.position.name == "MonthDate") {
                    val possibleDay = day.date <= today

                    Box(
                        modifier =
                            Modifier.align(Alignment.Center)
                                .height(100.dp)
                                .fillMaxWidth()
                                .padding(2.dp)
                                .clip(CircleShape)
                                .clickable(enabled = possibleDay && !importing) {
                                    onNavigateToDayInfo(day.date.toEpochDay())
                                },
                        contentAlignment = Alignment.BottomCenter,
                    ) {
                        state.days
                            .find { it.date == day.date.toEpochDay() }
                            ?.let { foundDay ->
                                Box {
                                    CoilImage(
                                        previewPlaceholder = getPlaceholder(),
                                        imageModel = { foundDay.image },
                                        failure = {
                                            Box(
                                                modifier =
                                                    Modifier.matchParentSize()
                                                        .border(
                                                            width = 2.dp,
                                                            color = colorScheme.error,
                                                            shape = CircleShape,
                                                        )
                                            )
                                        },
                                        modifier =
                                            Modifier.fillMaxSize().clip(CircleShape).photoBlur(2.dp),
                                    )

                                    Box(
                                        modifier =
                                            Modifier.fillMaxSize()
                                                .background(
                                                    brush =
                                                        Brush.verticalGradient(
                                                            0f to Color.Transparent,
                                                            1f to colorScheme.secondaryContainer,
                                                        )
                                                )
                                                .clip(CircleShape)
                                                .photoEdgeBlur(endRadius = 2.dp)
                                    )
                                }
                            }
                            ?: Box(
                                modifier =
                                    Modifier.fillMaxSize()
                                        .background(color = colorScheme.surfaceContainer)
                                        .clip(CircleShape)
                            )

                        Text(
                            text = day.date.dayOfMonth.toString(),
                            color =
                                if (possibleDay) {
                                    colorScheme.onSecondaryContainer
                                } else {
                                    colorScheme.onSecondaryContainer.copy(alpha = 0.5f)
                                },
                            fontFamily = flexFontRounded(),
                            modifier = Modifier.padding(bottom = 4.dp),
                        )
                    }
                }
            },
        )
    }
}

internal fun showPhotoImportResult(
    snackbarScope: CoroutineScope,
    snackbarHostState: SnackbarHostState,
    message: String,
    onClear: () -> Unit,
) {
    onClear()
    snackbarScope.launch {
        snackbarHostState.currentSnackbarData?.dismiss()
        snackbarHostState.showSnackbar(message = message, duration = SnackbarDuration.Short)
    }
}

@Preview
@Composable
private fun Preview() {
    var state by remember {
        mutableStateOf(
            ProjectState(
                project =
                    Project(id = 1, title = "Sample Project", description = "A sample project"),
                days =
                    (0..10).map {
                        Day(
                            id = it.toLong(),
                            projectId = 1,
                            image = "",
                            comment = it.toString(),
                            date = LocalDate.now().minusDays(it.toLong()).toEpochDay(),
                            isFavorite = false,
                        )
                    },
            )
        )
    }

    MomentumTheme(theme = Theme(appTheme = AppTheme.DARK)) {
        ProjectCalendar(state = state, onAction = {}, onNavigateBack = {}, onNavigateToDayInfo = {})
    }
}
