/*
 * Copyright 2026 Morphe.
 * https://github.com/MorpheApp/morphe-manager
 */

package app.morphe.manager.ui.viewmodel

import kotlin.test.Test
import kotlin.test.assertEquals

/** The pages about an app that the patch flow opens over, and leaves in place as it moves on. */
class HomeDialogStackTest {
    @Test
    fun `the flow moves on over both pages about an app, Discover's and the installed one's`() {
        val discover = HomeDialog.DiscoverApp("com.example", token = 1)
        val installed = HomeDialog.AppInfo("app.morphe.example", token = 1)
        val stack = HomeDialogStack()

        stack.open(discover)
        stack.open(installed)
        stack.open(HomeDialog.ApkAvailability)
        stack.advanceTo(HomeDialog.DownloadInstructions)

        assertEquals(listOf(discover, installed, HomeDialog.DownloadInstructions), stack.entries)
    }

    @Test
    fun `closing the flow's dialogs leaves Discover's page open`() {
        val discover = HomeDialog.DiscoverApp("com.example", token = 1)
        val stack = HomeDialogStack()

        stack.open(discover)
        stack.advanceTo(HomeDialog.ApkAvailability)
        stack.closeAll { it !is HomeDialog.Underlay }

        assertEquals(listOf<HomeDialog>(discover), stack.entries)
    }
}
