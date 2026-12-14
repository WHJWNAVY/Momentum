package shub39.momentum.data

import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class PhotoDateTest {
    @Test
    fun exifCaptureDateTakesPrecedenceOverOtherDates() {
        val date =
            photoDateFromMetadata(
                original = "2020:02:29 23:59:59",
                digitized = "2021:01:01 00:00:00",
                dateTakenMillis = Instant.parse("2022-01-01T00:00:00Z").toEpochMilli(),
                zone = ZoneId.of("UTC"),
            )

        assertEquals(LocalDate.of(2020, 2, 29), date)
    }

    @Test
    fun invalidOriginalFallsBackToDigitizedDate() {
        val date = photoDateFromMetadata("2023:02:29 12:00:00", "2023:03:01 12:00:00", null, ZoneId.of("UTC"))

        assertEquals(LocalDate.of(2023, 3, 1), date)
    }

    @Test
    fun mediaStoreTimestampUsesDeviceTimeZone() {
        val date =
            photoDateFromMetadata(
                original = null,
                digitized = null,
                dateTakenMillis = Instant.parse("2024-01-01T23:30:00Z").toEpochMilli(),
                zone = ZoneId.of("Asia/Shanghai"),
            )

        assertEquals(LocalDate.of(2024, 1, 2), date)
    }

    @Test
    fun missingOrInvalidDatesAreNotGuessed() {
        assertNull(photoDateFromMetadata(null, null, null, ZoneId.of("UTC")))
        assertNull(photoDateFromMetadata("2023:02:29 00:00:00", null, 0, ZoneId.of("UTC")))
    }

    @Test
    fun occupiedAndFutureDaysAreNotImported() {
        val today = LocalDate.of(2024, 6, 1)
        val occupied = setOf(today.minusDays(1).toEpochDay())

        assertNull(availablePhotoDate(null, occupied, today))
        assertNull(availablePhotoDate(today.minusDays(1), occupied, today))
        assertNull(availablePhotoDate(today.plusDays(1), occupied, today))
        assertEquals(today.toEpochDay(), availablePhotoDate(today, occupied, today))
        assertEquals(today.minusYears(5).toEpochDay(), availablePhotoDate(today.minusYears(5), occupied, today))
    }
}
