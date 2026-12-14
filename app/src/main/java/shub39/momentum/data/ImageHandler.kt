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
package shub39.momentum.data

import android.content.Context
import android.net.Uri
import android.provider.MediaStore
import android.util.Log
import androidx.core.net.toFile
import androidx.core.net.toUri
import androidx.exifinterface.media.ExifInterface
import io.github.vinceglb.filekit.PlatformFile
import io.github.vinceglb.filekit.dialogs.toAndroidUri
import java.io.File
import java.time.LocalDate
import java.time.ZoneId
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import org.koin.core.annotation.Single
import shub39.momentum.core.data_classes.Day
import shub39.momentum.core.interfaces.ProjectRepository

@Single
class ImageHandler(private val context: Context, private val repository: ProjectRepository) {
    internal val dayPhotoStore =
        DayPhotoStore(
            getProjectDays = { projectId -> repository.getDaysByProjectId(projectId).first() },
            getAllDays = { repository.getDays().first() },
            upsertDay = { day -> repository.upsertDay(day) },
            deleteDay = { day -> repository.deleteDay(day) },
            copyImage = { day ->
                withContext(Dispatchers.IO) { copyImageToAppData(day).toString() }
            },
            deleteImage = { day -> withContext(Dispatchers.IO) { deleteDayImage(day) } },
        )

    fun getPhotoDate(uri: Uri): LocalDate? {
        val resolver = context.contentResolver
        val exifDates =
            runCatching {
                    resolver.openInputStream(uri)?.use { input ->
                        val exif = ExifInterface(input)
                        exif.getAttribute(ExifInterface.TAG_DATETIME_ORIGINAL) to
                            exif.getAttribute(ExifInterface.TAG_DATETIME_DIGITIZED)
                    }
                }
                .getOrNull()
        val originalDate =
            photoDateFromMetadata(exifDates?.first, exifDates?.second, null, ZoneId.systemDefault())
        if (originalDate != null) return originalDate

        val dateTaken =
            runCatching {
                    resolver
                        .query(uri, arrayOf(MediaStore.Images.Media.DATE_TAKEN), null, null, null)
                        ?.use { cursor ->
                            if (cursor.moveToFirst() && !cursor.isNull(0)) cursor.getLong(0)
                            else null
                        }
                }
                .getOrNull()
        return photoDateFromMetadata(null, null, dateTaken, ZoneId.systemDefault())
    }

    fun copyImageToAppData(day: Day): Uri {
        val destDirectory = File(context.filesDir, day.projectId.toString())
        check(destDirectory.isDirectory || destDirectory.mkdirs())
        val destFile = File.createTempFile("${day.date}_photo_", "", destDirectory)

        try {
            val uri = PlatformFile(day.image).toAndroidUri()
            val input = checkNotNull(context.contentResolver.openInputStream(uri))
            input.use { inputStream ->
                destFile.outputStream().use { outputStream -> inputStream.copyTo(outputStream) }
            }
            check(destFile.length() > 0)
            return destFile.toUri()
        } catch (exception: Throwable) {
            destFile.delete()
            throw exception
        }
    }

    fun deleteDayImage(day: Day) {
        if (day.image.isEmpty()) return

        try {
            val uri = PlatformFile(day.image).toAndroidUri()
            val file = uri.toFile()
            if (isProjectImage(file, context.filesDir, day.projectId)) file.delete()
        } catch (e: Exception) {
            e.printStackTrace()
        }
    }
}

internal fun isProjectImage(file: File, filesDir: File, projectId: Long): Boolean =
    file.canonicalFile.parentFile == File(filesDir, projectId.toString()).canonicalFile

internal class DayPhotoStore(
    private val getProjectDays: suspend (Long) -> List<Day>,
    private val getAllDays: suspend () -> List<Day>,
    private val upsertDay: suspend (Day) -> Unit,
    private val deleteDay: suspend (Day) -> Unit,
    private val copyImage: suspend (Day) -> String,
    private val deleteImage: suspend (Day) -> Unit,
) {
    private val mutex = Mutex()

    suspend fun saveImage(day: Day, replace: Boolean): Boolean =
        mutex.withLock {
            withContext(NonCancellable) {
                val existing = getProjectDays(day.projectId).find { it.date == day.date }
                if (existing != null && !replace) return@withContext false

                val updated = existing?.copy(image = day.image, faceData = day.faceData) ?: day
                val copied = updated.copy(image = copyImage(updated))
                try {
                    upsertDay(copied)
                } catch (exception: Throwable) {
                    runCatching { deleteImage(copied) }.onFailure { exception.addSuppressed(it) }
                    throw exception
                }
                if (existing != null) deleteIfUnused(existing)
                true
            }
        }

    suspend fun updateDay(day: Day, update: (Day) -> Day) {
        mutex.withLock {
            val current = getProjectDays(day.projectId).find { it.id == day.id } ?: return
            upsertDay(update(current))
        }
    }

    suspend fun removeDay(day: Day) {
        mutex.withLock {
            withContext(NonCancellable) {
                val current =
                    getProjectDays(day.projectId).find { it.id == day.id } ?: return@withContext
                deleteDay(current)
                deleteIfUnused(current)
            }
        }
    }

    private suspend fun deleteIfUnused(day: Day) {
        runCatching {
                if (day.image.isNotEmpty() && getAllDays().none { it.image == day.image }) {
                    deleteImage(day)
                }
            }
            .onFailure { Log.w("ImageHandler", "Could not remove unused image", it) }
    }
}
