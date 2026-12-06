/*
 * Copyright 2026 Morphe.
 * https://github.com/MorpheApp/morphe-manager
 */

package app.morphe.manager.ui.viewmodel

import app.morphe.manager.domain.apk.ApkOffer
import app.morphe.manager.domain.apk.ApkStore
import app.morphe.patcher.patch.AppTarget
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

class StoreOfferTest {
    private val offer = ApkOffer("com.reddit.frontpage", "2026.48.1", 2648030, 100, ApkStore.GOOGLE_PLAY, reference = "1")

    private fun session(version: String?) = PatchFlowSession(
        packageName = "com.reddit.frontpage",
        appName = "Reddit",
        recommendedVersion = AppTarget(version = version),
        storeOffer = offer
    )

    @Test
    fun `a store's version is offered only where the run asks for that version`() {
        assertEquals(offer, session("2026.48.1").offerForRequest)
        assertNull(session("2026.40.0").offerForRequest)
    }

    @Test
    fun `a run taking any version takes the store's`() {
        assertEquals(offer, session(null).offerForRequest)
    }
}
