package org.home.library.ui

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.assertTextEquals
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTextInput
import org.home.library.data.Location
import org.home.library.ui.common.LocationPicker
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

@RunWith(RobolectricTestRunner::class)
class LocationPickerTest {
    @get:Rule val compose = createComposeRule()

    private var chosen: Pair<Location, String> = Location.HOME to ""

    private fun show(start: Location = Location.HOME, detail: String = "") {
        chosen = start to detail
        compose.setContent {
            var state by remember { mutableStateOf(start to detail) }
            LocationPicker(state.first, state.second, onChange = { loc, d -> state = loc to d; chosen = loc to d })
        }
    }

    @Test
    fun loanedPromptsForWhoAndRequiresText() {
        show()
        compose.onNodeWithTag("location-loaned").performClick()
        compose.onNodeWithText("Who is it loaned to?").assertExists()
        compose.onNodeWithTag("location-detail-ok").assertIsNotEnabled()
        compose.onNodeWithTag("location-detail-input").performTextInput("  Alice ")
        compose.onNodeWithTag("location-detail-ok").assertIsEnabled().performClick()
        assertEquals(Location.LOANED to "Alice", chosen)
        compose.onNodeWithTag("location-detail").assertTextEquals("Alice")
    }

    @Test
    fun cancellingThePromptKeepsThePreviousLocation() {
        show(Location.WORK)
        compose.onNodeWithTag("location-other").performClick()
        compose.onNodeWithText("Where is it?").assertExists()
        compose.onNodeWithText("Cancel").performClick()
        assertEquals(Location.WORK to "", chosen)
        compose.onNodeWithText("Where is it?").assertDoesNotExist()
    }

    @Test
    fun plainLocationsApplyImmediatelyAndClearDetail() {
        show(Location.LOANED, "Bob")
        compose.onNodeWithTag("location-ranch").performClick()
        assertEquals(Location.RANCH to "", chosen)
        compose.onNodeWithTag("location-detail").assertDoesNotExist()
    }

    @Test
    fun changeReopensPromptWithCurrentDetail() {
        show(Location.OTHER, "Attic")
        compose.onNodeWithText("Change").performClick()
        compose.onNodeWithTag("location-detail-input").assertTextEquals("Attic")
    }
}
