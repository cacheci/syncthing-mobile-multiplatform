package moe.https.syncthing.ui.screen

import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import moe.https.syncthing.core.CoreState
import moe.https.syncthing.generated.resources.Res
import moe.https.syncthing.generated.resources.common_core_not_running
import moe.https.syncthing.generated.resources.common_state_core_failed
import moe.https.syncthing.generated.resources.common_state_core_not_installed
import moe.https.syncthing.generated.resources.webui_address_unavailable
import moe.https.syncthing.generated.resources.webui_address_unavailable_message
import moe.https.syncthing.generated.resources.webui_core_failed_message
import moe.https.syncthing.generated.resources.webui_core_installing_message
import moe.https.syncthing.generated.resources.webui_core_installing_title
import moe.https.syncthing.generated.resources.webui_core_not_installed_message
import moe.https.syncthing.generated.resources.webui_core_starting_message
import moe.https.syncthing.generated.resources.webui_core_starting_title
import moe.https.syncthing.generated.resources.webui_core_stopped_message
import moe.https.syncthing.generated.resources.webui_core_stopping_title
import moe.https.syncthing.generated.resources.webui_unavailable_message
import moe.https.syncthing.ui.component.CoreNotReadyTakePlace
import moe.https.syncthing.ui.util.withPageContentSpacing
import org.jetbrains.compose.resources.stringResource
import top.yukonga.miuix.kmp.basic.ScrollBehavior

@Composable
internal fun WebviewScreen(
    coreState: CoreState,
    topAppBarScrollBehavior: ScrollBehavior,
    webUiEndpoint: String?,
    reloadToken: Int,
    renderCoreWebUi: @Composable (
        webUiEndpoint: String,
        reloadToken: Int,
        topInset: Dp,
        bottomInset: Dp,
        initialScrollY: Dp,
        onScrollYChanged: (Int) -> Unit,
        modifier: Modifier,
    ) -> Unit,
    modifier: Modifier = Modifier,
    uiPadding: PaddingValues,
    pagePaddingHorizontal: Dp,
) {
    if (coreState == CoreState.RUNNING && webUiEndpoint != null) {
        val density = LocalDensity.current
        // Keep the top inset fixed to the expanded TopAppBar height so scrolling never resizes or shifts the WebView.
        val expandedTopPadding = with(density) {
            val currentTopPx = uiPadding.calculateTopPadding().toPx()
            val heightOffsetPx = topAppBarScrollBehavior.state.heightOffset
            (currentTopPx - heightOffsetPx).coerceAtLeast(currentTopPx).toDp()
        }
        val initialScrollY = remember(webUiEndpoint, reloadToken, topAppBarScrollBehavior) {
            with(density) {
                (-topAppBarScrollBehavior.state.contentOffset).coerceAtLeast(0f).toDp()
            }
        }
        val onScrollYChanged = remember(topAppBarScrollBehavior) {
            { scrollY: Int ->
                val state = topAppBarScrollBehavior.state
                val limit = state.heightOffsetLimit
                state.heightOffset = if (limit < 0f) {
                    (-scrollY.toFloat()).coerceIn(limit, 0f)
                } else {
                    0f
                }
                state.contentOffset = -scrollY.toFloat()
            }
        }
        renderCoreWebUi(
            webUiEndpoint,
            reloadToken,
            expandedTopPadding,
            uiPadding.calculateBottomPadding() + 16.dp,
            initialScrollY,
            onScrollYChanged,
            modifier.fillMaxSize(),
        )
        return
    }

    val [title, message] = when (coreState) {
        CoreState.NOT_INSTALLED -> stringResource(Res.string.common_state_core_not_installed) to stringResource(Res.string.webui_core_not_installed_message)
        CoreState.STOPPED -> stringResource(Res.string.common_core_not_running) to stringResource(Res.string.webui_core_stopped_message)
        CoreState.INSTALLING -> stringResource(Res.string.webui_core_installing_title) to stringResource(Res.string.webui_core_installing_message)
        CoreState.STARTING -> stringResource(Res.string.webui_core_starting_title) to stringResource(Res.string.webui_core_starting_message)
        CoreState.STOPPING -> stringResource(Res.string.webui_core_stopping_title) to stringResource(Res.string.webui_unavailable_message)
        CoreState.FAILED -> stringResource(Res.string.common_state_core_failed) to stringResource(Res.string.webui_core_failed_message)
        CoreState.RUNNING -> stringResource(Res.string.webui_address_unavailable) to stringResource(Res.string.webui_address_unavailable_message)
    }

    CoreNotReadyTakePlace(
        title = title,
        message = message,
        modifier = modifier.padding(horizontal = pagePaddingHorizontal),
        contentPadding = uiPadding.withPageContentSpacing(),
    )
}
