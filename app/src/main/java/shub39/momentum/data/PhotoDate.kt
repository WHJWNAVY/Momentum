package shub39.momentum.data

import java.time.DateTimeException
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.time.format.ResolverStyle

private val exifDateFormat =
    DateTimeFormatter.ofPattern("uuuu:MM:dd").withResolverStyle(ResolverStyle.STRICT)

internal fun parseExifDate(value: String?): LocalDate? {
    if (value == null || value.length < 10) return null

    return try {
        LocalDate.parse(value.take(10), exifDateFormat)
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
    parseExifDate(original)?.let { return it }
    parseExifDate(digitized)?.let { return it }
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
