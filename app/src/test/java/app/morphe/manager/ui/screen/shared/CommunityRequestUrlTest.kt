/*
 * Copyright 2026 Morphe.
 * https://github.com/MorpheApp/morphe-manager
 */

package app.morphe.manager.ui.screen.shared

import kotlin.test.Test
import kotlin.test.assertEquals

class CommunityRequestUrlTest {
    @Test
    fun `a search becomes the request page's query, trimmed and encoded`() {
        assertEquals(
            "https://morphe-patches.software/requests?q=pocket+casts+%26+more",
            communityRequestUrl("  pocket casts & more ")
        )
    }

    @Test
    fun `no search opens the request page itself`() {
        assertEquals("https://morphe-patches.software/requests", communityRequestUrl("   "))
    }
}
