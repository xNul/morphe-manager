/*
 * Copyright 2026 Morphe.
 * https://github.com/MorpheApp/morphe-manager
 */

package app.morphe.manager.ui.screen.shared

import android.app.Application
import androidx.activity.ComponentActivity
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.text.BasicText
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.getUnclippedBoundsInRoot
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import kotlin.test.assertEquals

/** The main screen's pages and the navigation between them, with Discover added in front of the others. */
@RunWith(RobolectricTestRunner::class)
@Config(application = Application::class)
class MainNavigationTest {
    @get:Rule
    val rule = createAndroidComposeRule<ComponentActivity>()

    // What a screen reader says for each item, which is also its label
    private val labels = listOf("Discover", "Sources", "Apps", "Settings")

    private fun showMainScreen() {
        rule.setContent {
            // Opens on the apps, as the main screen does
            val pagerState = rememberPagerState(initialPage = MainPage.APPS.ordinal) { MainPage.entries.size }
            MainPagerScaffold(pagerState = pagerState) { page, _ -> BasicText("Page ${page.name}") }
        }
    }

    private fun pressBack() = rule.runOnIdle { rule.activity.onBackPressedDispatcher.onBackPressed() }

    @Test
    fun `discover is the first page`() {
        assertEquals(MainPage.DISCOVER, MainPage.entries.first())
        assertEquals(listOf(MainPage.DISCOVER, MainPage.SOURCES, MainPage.APPS, MainPage.SETTINGS), MainPage.entries)
    }

    @Test
    fun `the navigation lists discover first, then sources, apps and settings`() {
        showMainScreen()
        val lefts = labels.map { label -> rule.onNodeWithContentDescription(label).getUnclippedBoundsInRoot().left }
        assertEquals(lefts.sorted(), lefts)
    }

    @Test
    fun `the main screen still opens on the apps`() {
        showMainScreen()
        rule.onNodeWithText("Page APPS").assertIsDisplayed()
    }

    @Test
    fun `discover opens from the navigation and back returns to the apps`() {
        showMainScreen()
        rule.onNodeWithContentDescription("Discover").performClick()
        rule.onNodeWithText("Page DISCOVER").assertIsDisplayed()

        pressBack()
        rule.onNodeWithText("Page APPS").assertIsDisplayed()
    }
}
