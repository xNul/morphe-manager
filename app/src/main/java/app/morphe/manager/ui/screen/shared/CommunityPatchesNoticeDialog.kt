/*
 * Copyright 2026 Morphe.
 * https://github.com/MorpheApp/morphe-manager
 */

package app.morphe.manager.ui.screen.shared

import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.res.stringResource
import app.morphe.manager.R
import app.morphe.manager.domain.manager.PreferencesManager
import app.morphe.manager.util.AppCoroutineScope
import app.morphe.manager.util.COMMUNITY_PATCHES_URL
import java.net.URLEncoder
import kotlinx.coroutines.launch
import org.koin.compose.koinInject

/**
 * Opens the community patches website at [url], or calls [onNoticeNeeded] for the caller to show
 * [CommunityPatchesNoticeDialog] while the user has not yet agreed to it.
 */
@Composable
fun rememberOpenCommunityPatches(url: String = COMMUNITY_PATCHES_URL, onNoticeNeeded: () -> Unit): () -> Unit {
    val acknowledged = rememberCommunityNoticeAgreed()
    val openUrl = rememberOpenUrl()
    val currentUrl by rememberUpdatedState(url)
    val currentOnNoticeNeeded by rememberUpdatedState(onNoticeNeeded)
    return { if (acknowledged) openUrl(currentUrl) else currentOnNoticeNeeded() }
}

/** Whether the user has agreed to [CommunityPatchesNoticeDialog], which is asked once. */
@Composable
fun rememberCommunityNoticeAgreed(): Boolean {
    val prefs: PreferencesManager = koinInject()
    val acknowledged by prefs.communityNoticeAcknowledged.getAsState()
    return acknowledged
}

/** The page of the community patches website where patches for [query] are asked for. */
fun communityRequestUrl(query: String): String =
    "$COMMUNITY_PATCHES_URL/requests" +
            query.trim().takeIf { it.isNotEmpty() }?.let { "?q=${URLEncoder.encode(it, "UTF-8")}" }.orEmpty()

/**
 * Opens the community patches website at [url], saying first that nothing it lists is reviewed by
 * Morphe. Agreeing to it once is enough, see [rememberOpenCommunityPatches].
 */
@Composable
fun DialogHostScope.CommunityPatchesNoticeDialog(url: String = COMMUNITY_PATCHES_URL, onDismiss: () -> Unit) {
    val openUrl = rememberOpenUrl()
    CommunityPatchesNoticeDialog(primaryText = stringResource(R.string.open), onDismiss = onDismiss, onAgree = { openUrl(url) })
}

/**
 * Says that nothing the community lists is reviewed by Morphe, before [onAgree] goes on to what
 * the user asked for, which [primaryText] names.
 */
@Composable
fun DialogHostScope.CommunityPatchesNoticeDialog(primaryText: String, onDismiss: () -> Unit, onAgree: () -> Unit) {
    val prefs: PreferencesManager = koinInject()
    val appScope: AppCoroutineScope = koinInject()
    ConfirmDialog(
        title = stringResource(R.string.sources_dialog_community_notice_title),
        message = stringResource(R.string.sources_dialog_community_notice_message),
        primaryText = primaryText,
        isPrimaryDestructive = false,
        onDismiss = onDismiss,
        onConfirm = {
            // Written where the dialog leaving at once cannot cut it off
            appScope.launch { prefs.communityNoticeAcknowledged.update(true) }
            onDismiss()
            onAgree()
        }
    )
}
