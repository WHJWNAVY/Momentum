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
package shub39.momentum

import androidx.activity.compose.setContent
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.swipeLeft
import androidx.test.ext.junit.runners.AndroidJUnit4
import java.time.LocalDate
import java.time.format.DateTimeFormatter
import java.time.format.FormatStyle
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import shub39.momentum.app.MainActivity
import shub39.momentum.core.data_classes.Day
import shub39.momentum.presentation.project.ProjectState
import shub39.momentum.presentation.project.ui.sections.DayInfo

@RunWith(AndroidJUnit4::class)
class DayInfoPagerTest {
    @get:Rule val composeRule = createAndroidComposeRule<MainActivity>()

    @Test
    fun importingAnEarlierPhotoKeepsTheCurrentlyVisibleDate() {
        val selectedDate = LocalDate.now().minusDays(3)
        val visibleDate = selectedDate.plusDays(1)
        val days = mutableStateOf(emptyList<Day>())
        val formatter = DateTimeFormatter.ofLocalizedDate(FormatStyle.FULL)

        composeRule.runOnUiThread {
            composeRule.activity.setContent {
                MaterialTheme {
                    DayInfo(
                        selectedDate = selectedDate.toEpochDay(),
                        state = ProjectState(days = days.value),
                        onAction = {},
                        onNavigateBack = {},
                        onNavigateToCamera = {},
                    )
                }
            }
        }

        composeRule.onNodeWithText(selectedDate.format(formatter)).assertIsDisplayed()
        composeRule.onRoot().performTouchInput { swipeLeft() }
        composeRule.onNodeWithText(visibleDate.format(formatter)).assertIsDisplayed()

        composeRule.runOnIdle {
            days.value =
                listOf(
                    Day(
                        projectId = 1,
                        image = "",
                        comment = null,
                        date = selectedDate.minusYears(10).toEpochDay(),
                        isFavorite = false,
                    )
                )
        }
        composeRule.onNodeWithText(visibleDate.format(formatter)).assertIsDisplayed()

        composeRule.runOnIdle { days.value = emptyList() }
        composeRule.onNodeWithText(visibleDate.format(formatter)).assertIsDisplayed()
    }
}
