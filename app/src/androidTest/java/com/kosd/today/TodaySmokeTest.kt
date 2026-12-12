package com.kosd.today

import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.test.ext.junit.runners.AndroidJUnit4
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class TodaySmokeTest {
    @get:Rule
    val compose = createAndroidComposeRule<MainActivity>()

    private fun navItem(label: String) = hasText(label) and hasClickAction()

    @Test
    fun bottomNavigationSwitchesTabs() {
        compose.onNode(navItem("Today")).assertIsDisplayed()
        compose.onNode(navItem("Time Manager")).performClick()
        compose.onNodeWithText("TIME MANAGER").assertIsDisplayed()
        compose.onNode(navItem("Guide")).performClick()
        compose.onNodeWithText("Plan your day").assertIsDisplayed()
        compose.onNode(navItem("Today")).performClick()
        compose.onNode(hasText("Good ", substring = true)).assertIsDisplayed()
    }

    @Test
    fun todayHeaderShowsGreeting() {
        compose.onNode(hasText("Good ", substring = true)).assertIsDisplayed()
    }
}
