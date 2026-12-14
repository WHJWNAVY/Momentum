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
package shub39.momentum.presentation.project

import androidx.compose.material3.SnackbarDuration
import androidx.compose.material3.SnackbarHostState
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import kotlinx.coroutines.yield
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Test
import shub39.momentum.presentation.project.ui.sections.showPhotoImportResult

class PhotoImportSnackbarTest {
    @Test
    fun cancellingTheEffectDoesNotLeaveTheImportResultPending() = runBlocking {
        val hostState = SnackbarHostState()
        val snackbarJob = SupervisorJob()
        val snackbarScope = CoroutineScope(coroutineContext + snackbarJob)
        var state: PhotoImportState = PhotoImportState.Done(0, 2, 0, 0)
        val effect = launch {
            showPhotoImportResult(snackbarScope, hostState, "result") {
                state = PhotoImportState.Idle
            }
        }

        try {
            awaitSnackbar(hostState, "result")
            effect.cancelAndJoin()

            assertEquals(PhotoImportState.Idle, state)
            assertNotNull(hostState.currentSnackbarData)
        } finally {
            effect.cancelAndJoin()
            snackbarJob.cancelAndJoin()
        }
    }

    @Test
    fun resultUsesShortSnackbarDuration() = runBlocking {
        val hostState = SnackbarHostState()
        val snackbarJob = SupervisorJob()
        val snackbarScope = CoroutineScope(coroutineContext + snackbarJob)
        val effect = launch { showPhotoImportResult(snackbarScope, hostState, "result") {} }

        try {
            awaitSnackbar(hostState, "result")

            assertEquals(SnackbarDuration.Short, hostState.currentSnackbarData?.visuals?.duration)
        } finally {
            effect.cancelAndJoin()
            snackbarJob.cancelAndJoin()
        }
    }

    @Test
    fun aNewResultReplacesAnExistingSnackbar() = runBlocking {
        val hostState = SnackbarHostState()
        val snackbarJob = SupervisorJob()
        val snackbarScope = CoroutineScope(coroutineContext + snackbarJob)
        var clearCount = 0
        val first = launch {
            showPhotoImportResult(snackbarScope, hostState, "first") { clearCount++ }
        }
        val second = launch {
            awaitSnackbar(hostState, "first")
            showPhotoImportResult(snackbarScope, hostState, "second") { clearCount++ }
        }

        try {
            awaitSnackbar(hostState, "second")

            assertEquals(2, clearCount)
        } finally {
            first.cancelAndJoin()
            second.cancelAndJoin()
            snackbarJob.cancelAndJoin()
        }
    }

    private suspend fun awaitSnackbar(hostState: SnackbarHostState, message: String) {
        withTimeout(2_000) {
            while (hostState.currentSnackbarData?.visuals?.message != message) yield()
        }
    }
}
