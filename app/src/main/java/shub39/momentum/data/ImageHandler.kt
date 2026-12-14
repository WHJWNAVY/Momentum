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
import androidx.core.net.toFile
import androidx.core.net.toUri
import androidx.exifinterface.media.ExifInterface
import io.github.vinceglb.filekit.PlatformFile
import io.github.vinceglb.filekit.dialogs.toAndroidUri
import java.io.File
import java.time.LocalDate
import java.time.ZoneId
import kotlin.time.Clock
import org.koin.core.annotation.Single
import shub39.momentum.core.data_classes.Day

@Single
class ImageHandler(private val context: Context) {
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
        val originalDate = parseExifDate(exifDates?.first) ?: parseExifDate(exifDates?.second)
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
        if (!destDirectory.exists()) destDirectory.mkdirs()

        val destFile = File(destDirectory, "${day.date}_${Clock.System.now().epochSeconds}")

        destDirectory.listFiles()?.find { it.name.startsWith("${day.date}_") }?.delete()

        val uri = PlatformFile(day.image).toAndroidUri()
        context.contentResolver.openInputStream(uri)?.use { inputStream ->
            destFile.outputStream().use { outputStream -> inputStream.copyTo(outputStream) }
        }

        return destFile.toUri()
    }

    fun deleteDayImage(day: Day) {
        if (day.image.isEmpty()) return

        try {
            val uri = PlatformFile(day.image).toAndroidUri()
            uri.toFile().delete()
        } catch (e: Exception) {
            e.printStackTrace()
        }
    }
}
