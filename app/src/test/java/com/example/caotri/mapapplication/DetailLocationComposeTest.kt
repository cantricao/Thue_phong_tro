package com.example.caotri.mapapplication

import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.example.caotri.mapapplication.ui.detail.DetailLocationScreen
import com.example.caotri.mapapplication.ui.detail.DetailLocationUiState
import com.example.caotri.mapapplication.ui.detail.formatAreaText
import com.example.caotri.mapapplication.ui.theme.MapAppTheme
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config

@RunWith(AndroidJUnit4::class)
@Config(sdk = [34])
class DetailLocationComposeTest {

    @get:Rule
    val composeTestRule = createComposeRule()

    @Test
    fun displaysListingDetailsAndTriggersCallbacks() {
        var shareClicked = false
        var directionsClicked = false
        val state = DetailLocationUiState(
            title = "Phòng trọ Quận 10",
            cost = "3.500.000 đ",
            areas = "25m2",
            formattedAddress = "123 Đường 3 Tháng 2, TP.HCM",
            address = "123 Đường 3/2, Quận 10",
            routeDetail = null,
            detail = "Gần trường đại học"
        )

        composeTestRule.setContent {
            MapAppTheme {
                DetailLocationScreen(
                    state = state,
                    onShareClick = { shareClicked = true },
                    onDirectionsClick = { directionsClicked = true }
                )
            }
        }

        composeTestRule.onNodeWithText("3.500.000 đ").performScrollTo().assertIsDisplayed()
        composeTestRule.onNodeWithText("123 Đường 3 Tháng 2, TP.HCM").performScrollTo().assertIsDisplayed()
        composeTestRule.onNodeWithText("Unknown").performScrollTo().assertIsDisplayed()
        composeTestRule.onNodeWithText("Gần trường đại học").performScrollTo().assertIsDisplayed()

        composeTestRule.onNodeWithText("Chia sẻ").performScrollTo().performClick()
        assertTrue(shareClicked)

        composeTestRule.onNodeWithContentDescription("Chỉ đường").performClick()
        assertTrue(directionsClicked)
    }

    @Test
    fun formatAreaTextAddsSuperscriptForSquareUnit() {
        val formatted = formatAreaText("25m2")
        assertEquals("25m2", formatted.text)
        assertEquals(1, formatted.spanStyles.size)
        assertEquals("2", formatted.text.substring(formatted.spanStyles[0].start, formatted.spanStyles[0].end))
    }
}
