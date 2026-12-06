/*
 * Copyright 2026 Morphe.
 * https://github.com/MorpheApp/morphe-manager
 */

package app.morphe.manager.domain.apk

import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/**
 * Checks a website makes that a person is there, such as Cloudflare's, which a download waits on
 * while the user passes them in an in-app browser. The browser shares its cookies with the
 * download, so a check passed there lets the download through.
 */
class BrowserChecks {
    /** A check open at [url], finished with whether the user passed it. */
    class Check(val url: String) {
        internal val result = CompletableDeferred<Boolean>()

        fun finish(passed: Boolean) {
            result.complete(passed)
        }
    }

    private val open = MutableStateFlow<Check?>(null)

    /** The check waiting on the user, for the screen to show. */
    val current: StateFlow<Check?> = open.asStateFlow()

    /** Asks the user to pass the check at [url], and whether they did. */
    suspend fun ask(url: String): Boolean {
        val check = Check(url)
        open.value = check
        return try {
            check.result.await()
        } finally {
            open.compareAndSet(check, null)
        }
    }
}
