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

import java.time.DateTimeException
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.time.format.ResolverStyle

private val exifDateFormat =
    DateTimeFormatter.ofPattern("uuuu:MM:dd").withResolverStyle(ResolverStyle.STRICT)
private val legacyExifDateFormat =
    DateTimeFormatter.ofPattern("uuuu-MM-dd").withResolverStyle(ResolverStyle.STRICT)

internal fun parseExifDate(value: String?): LocalDate? {
    if (value == null || value.length < 10) return null

    return try {
        val formatter =
            if (value[4] == '-' && value[7] == '-') legacyExifDateFormat else exifDateFormat
        LocalDate.parse(value.take(10), formatter)
    } catch (_: DateTimeException) {
        null
    }
}

internal fun photoDateFromMetadata(
    original: String?,
    digitized: String?,
    dateTakenMillis: Long?,
    zone: ZoneId,
): LocalDate? {
    parseExifDate(original)?.let {
        return it
    }
    parseExifDate(digitized)?.let {
        return it
    }
    if (dateTakenMillis == null || dateTakenMillis <= 0) return null

    return try {
        Instant.ofEpochMilli(dateTakenMillis).atZone(zone).toLocalDate()
    } catch (_: DateTimeException) {
        null
    }
}

internal fun availablePhotoDate(
    date: LocalDate?,
    occupiedDates: Set<Long>,
    today: LocalDate,
): Long? {
    if (date == null || date.isAfter(today)) return null
    return date.toEpochDay().takeUnless { it in occupiedDates }
}
