/*
 * Copyright 2026 Morphe.
 * https://github.com/MorpheApp/morphe-manager
 */

package app.morphe.manager.ui.screen.discover

import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.Dp
import app.morphe.manager.R
import app.morphe.manager.ui.screen.shared.Defaults
import app.morphe.manager.ui.screen.shared.EmptyState
import app.morphe.manager.ui.screen.shared.PageHeader
import app.morphe.manager.ui.screen.shared.PinnedHeaderPage
import com.composables.icons.materialsymbols.MaterialSymbols
import com.composables.icons.materialsymbols.rounded.Explore

/**
 * The Discover page of the main screen, where apps the sources can patch are found, installed or not.
 *
 * @param bottomBarHeight Height of the navigation floating over the page's lower edge, left clear at
 *   the end of its scroll.
 * @param onHeaderHeightChange Told the header's height, for what floats over the page below it.
 */
@Composable
fun DiscoverPage(
    bottomBarHeight: Dp,
    modifier: Modifier = Modifier,
    onHeaderHeightChange: (Dp) -> Unit = {}
) {
    val scrollState = rememberScrollState()

    PinnedHeaderPage(
        header = { PageHeader(title = stringResource(R.string.discover)) },
        scrollState = scrollState,
        modifier = modifier,
        onHeaderHeightChange = onHeaderHeightChange
    ) { insets ->
        EmptyState(
            message = stringResource(R.string.discover_empty),
            subtitle = stringResource(R.string.discover_empty_description),
            icon = MaterialSymbols.Rounded.Explore,
            contentColor = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier
                .fillMaxSize()
                .verticalScroll(scrollState)
                .padding(
                    start = insets.horizontal,
                    top = insets.top + Defaults.SpaceMedium,
                    end = insets.horizontal,
                    bottom = bottomBarHeight + Defaults.SpaceLarge
                )
        )
    }
}
