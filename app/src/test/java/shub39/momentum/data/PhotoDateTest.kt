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

import java.io.File
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.async
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import shub39.momentum.core.data_classes.Day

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
        val date =
            photoDateFromMetadata(
                "2023:02:29 12:00:00",
                "2023:03:01 12:00:00",
                null,
                ZoneId.of("UTC"),
            )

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
    fun legacyExifDatesUseHyphensAndStillValidateLeapDays() {
        assertEquals(LocalDate.of(2024, 2, 29), parseExifDate("2024-02-29 23:59:59"))
        assertNull(parseExifDate("2023-02-29 23:59:59"))
        assertNull(parseExifDate("2024-02:29 23:59:59"))
        assertEquals(
            LocalDate.of(2024, 2, 29),
            photoDateFromMetadata("2024-02-29 23:59:59", null, null, ZoneId.of("UTC")),
        )
    }

    @Test
    fun occupiedAndFutureDaysAreNotImported() {
        val today = LocalDate.of(2024, 6, 1)
        val occupied = setOf(today.minusDays(1).toEpochDay())

        assertNull(availablePhotoDate(null, occupied, today))
        assertNull(availablePhotoDate(today.minusDays(1), occupied, today))
        assertNull(availablePhotoDate(today.plusDays(1), occupied, today))
        assertEquals(today.toEpochDay(), availablePhotoDate(today, occupied, today))
        assertEquals(
            today.minusYears(5).toEpochDay(),
            availablePhotoDate(today.minusYears(5), occupied, today),
        )
    }

    @Test
    fun manualPhotoFinishingBeforeImportDoesNotGetOverwritten() = runBlocking {
        val fixture = PhotoStoreFixture()
        val copyStarted = CompletableDeferred<Unit>()
        val finishCopy = CompletableDeferred<Unit>()
        val importAttempted = CompletableDeferred<Unit>()
        fixture.onCopy = { day ->
            if (day.image == "manual") {
                copyStarted.complete(Unit)
                finishCopy.await()
            }
        }

        val manual = async { fixture.store.saveImage(fixture.day("manual"), replace = true) }
        copyStarted.await()
        val imported = async {
            importAttempted.complete(Unit)
            fixture.store.saveImage(fixture.day("imported"), replace = false)
        }
        importAttempted.await()
        finishCopy.complete(Unit)

        assertTrue(manual.await())
        assertFalse(imported.await())
        assertEquals(listOf("copy-manual"), fixture.days.map { it.image })
        assertEquals(setOf("copy-manual"), fixture.files)
    }

    @Test
    fun manualPhotoAfterImportReplacesSameRecordWithoutLosingMetadata() = runBlocking {
        val fixture = PhotoStoreFixture()
        val copyStarted = CompletableDeferred<Unit>()
        val finishCopy = CompletableDeferred<Unit>()
        val manualAttempted = CompletableDeferred<Unit>()
        fixture.onCopy = { day ->
            if (day.image == "imported") {
                copyStarted.complete(Unit)
                finishCopy.await()
            }
        }
        val importedDay = fixture.day("imported").copy(comment = "note", isFavorite = true)

        val imported = async { fixture.store.saveImage(importedDay, replace = false) }
        copyStarted.await()
        val manual = async {
            manualAttempted.complete(Unit)
            fixture.store.saveImage(fixture.day("manual"), replace = true)
        }
        manualAttempted.await()
        finishCopy.complete(Unit)

        assertTrue(imported.await())
        assertTrue(manual.await())
        assertEquals(1, fixture.days.size)
        assertEquals(1L, fixture.days.single().id)
        assertEquals("copy-manual", fixture.days.single().image)
        assertEquals("note", fixture.days.single().comment)
        assertTrue(fixture.days.single().isFavorite)
        assertEquals(setOf("copy-manual"), fixture.files)
    }

    @Test
    fun failedDatabaseWriteKeepsOldImageAndRemovesNewCopy() = runBlocking {
        val fixture = PhotoStoreFixture()
        fixture.days.add(fixture.day("old").copy(id = 1))
        fixture.files.add("old")
        fixture.failWrite = true

        val result = runCatching { fixture.store.saveImage(fixture.day("new"), replace = true) }

        assertTrue(result.isFailure)
        assertEquals("old", fixture.days.single().image)
        assertEquals(setOf("old"), fixture.files)
    }

    @Test
    fun sharedImageIsNotDeletedWhenAnotherDayStillReferencesIt() = runBlocking {
        val fixture = PhotoStoreFixture()
        fixture.days.add(fixture.day("old").copy(id = 1))
        fixture.days.add(fixture.day("old").copy(id = 2, date = 101))
        fixture.files.add("old")

        fixture.store.saveImage(fixture.day("new"), replace = true)

        assertEquals(setOf("old", "copy-new"), fixture.files)
    }

    @Test
    fun imageCleanupIsLimitedToTheMatchingProjectDirectory() {
        val filesDir = File(System.getProperty("java.io.tmpdir"), "momentum-files")

        assertTrue(isProjectImage(File(filesDir, "1/photo"), filesDir, 1))
        assertFalse(isProjectImage(File(filesDir, "2/photo"), filesDir, 1))
        assertFalse(isProjectImage(File(filesDir.parentFile, "gallery/photo"), filesDir, 1))
    }

    @Test
    fun cancellingDuringCopyFinishesTheCurrentDatabaseWrite() = runBlocking {
        val fixture = PhotoStoreFixture()
        val copyStarted = CompletableDeferred<Unit>()
        val finishCopy = CompletableDeferred<Unit>()
        fixture.onCopy = {
            copyStarted.complete(Unit)
            finishCopy.await()
        }

        val job = launch { fixture.store.saveImage(fixture.day("new"), replace = false) }
        copyStarted.await()
        job.cancel()
        finishCopy.complete(Unit)
        job.join()

        assertEquals("copy-new", fixture.days.single().image)
        assertEquals(setOf("copy-new"), fixture.files)
    }

    @Test
    fun updatingAStaleDayPreservesTheCurrentImageAndOtherMetadata() = runBlocking {
        val fixture = PhotoStoreFixture()
        val stale = fixture.day("old").copy(id = 1)
        fixture.days.add(stale.copy(image = "current", isFavorite = true))

        fixture.store.updateDay(stale) { it.copy(comment = "updated") }

        assertEquals("current", fixture.days.single().image)
        assertEquals("updated", fixture.days.single().comment)
        assertTrue(fixture.days.single().isFavorite)
    }

    private class PhotoStoreFixture {
        val days = mutableListOf<Day>()
        val files = mutableSetOf<String>()
        var failWrite = false
        var onCopy: suspend (Day) -> Unit = {}
        private var nextId = 1L

        val store =
            DayPhotoStore(
                getProjectDays = { projectId -> days.filter { it.projectId == projectId } },
                getAllDays = { days.toList() },
                upsertDay = { day ->
                    check(!failWrite)
                    val saved = if (day.id == 0L) day.copy(id = nextId++) else day
                    days.removeAll { it.id == saved.id }
                    days.add(saved)
                },
                deleteDay = { day -> days.removeAll { it.id == day.id } },
                copyImage = { day ->
                    onCopy(day)
                    "copy-${day.image}".also { files.add(it) }
                },
                deleteImage = { day -> files.remove(day.image) },
            )

        fun day(image: String) =
            Day(projectId = 1, image = image, comment = null, date = 100, isFavorite = false)
    }
}
