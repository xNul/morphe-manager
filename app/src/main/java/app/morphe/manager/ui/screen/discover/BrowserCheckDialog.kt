/*
 * Copyright 2026 Morphe.
 * https://github.com/MorpheApp/morphe-manager
 */

package app.morphe.manager.ui.screen.discover

import android.annotation.SuppressLint
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.net.toUri
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.morphe.manager.R
import app.morphe.manager.domain.apk.BrowserChecks
import app.morphe.manager.ui.screen.shared.AppDialog
import app.morphe.manager.ui.screen.shared.AppDialogOutlinedButton
import app.morphe.manager.ui.screen.shared.DialogHost
import app.morphe.manager.ui.screen.shared.DialogHostScope
import org.koin.compose.koinInject

/** Shows each check a website puts before a download, see [BrowserChecks], while it waits on the user. */
@Composable
fun BrowserCheckHost() {
    val checks: BrowserChecks = koinInject()
    val check by checks.current.collectAsStateWithLifecycle()
    DialogHost(target = check) { BrowserCheckDialog(it) }
}

/** The site in an in-app browser, which closes by itself once the site lets the user through. */
@SuppressLint("SetJavaScriptEnabled") // The check runs as script on the site's own page
@Composable
private fun DialogHostScope.BrowserCheckDialog(check: BrowserChecks.Check) {
    AppDialog(
        onDismissRequest = { check.finish(false) },
        title = stringResource(R.string.apk_browser_check_title),
        description = stringResource(
            R.string.apk_browser_check_message,
            check.url.toUri().host.orEmpty().removePrefix("www.")
        ),
        scrollable = false,
        footer = {
            AppDialogOutlinedButton(
                text = stringResource(android.R.string.cancel),
                onClick = { check.finish(false) },
                modifier = Modifier.fillMaxWidth()
            )
        }
    ) {
        AndroidView(
            factory = { context ->
                WebView(context).apply {
                    settings.javaScriptEnabled = true
                    settings.domStorageEnabled = true
                    webViewClient = object : WebViewClient() {
                        override fun onPageFinished(view: WebView, url: String) {
                            // Cloudflare titles its check so; any other page is the one asked for
                            if (view.title?.startsWith(CHECK_PAGE_TITLE) == false) check.finish(true)
                        }
                    }
                    loadUrl(check.url)
                }
            },
            onRelease = WebView::destroy,
            modifier = Modifier.fillMaxWidth().height(420.dp)
        )
    }
}

private const val CHECK_PAGE_TITLE = "Just a moment"
