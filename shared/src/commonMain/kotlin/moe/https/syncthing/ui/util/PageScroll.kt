package moe.https.syncthing.ui.util

import androidx.compose.foundation.ScrollState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import top.yukonga.miuix.kmp.utils.overScrollVertical

/**
 * Applies Miuix vertical overscroll so non-overflowing pages still bounce,
 * while disabling the duplicate theme-level [androidx.compose.foundation.OverscrollEffect].
 */
@Composable
internal fun Modifier.pageVerticalScroll(
    state: ScrollState = rememberScrollState(),
    enabled: Boolean = true,
): Modifier = this
    .overScrollVertical(isEnabled = { enabled })
    .verticalScroll(
        state = state,
        overscrollEffect = null,
        enabled = enabled,
    )
