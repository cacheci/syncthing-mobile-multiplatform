package moe.https.syncthing

import android.net.Uri
import android.widget.TextView
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.viewinterop.AndroidView
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.withContext
import moe.https.syncthing.core.CoreRuntime
import moe.https.syncthing.core.UnixWebUiProxy

@Composable
internal fun CoreWebUi(
    runtime: CoreRuntime,
    endpoint: String,
    reloadToken: Int,
    onScroll: (deltaY: Float, isAtTop: Boolean) -> Unit,
    modifier: Modifier,
) {
    var session by remember(endpoint, reloadToken) { mutableStateOf<WebUiSession?>(null) }
    var failed by remember(endpoint, reloadToken) { mutableStateOf(false) }
    LaunchedEffect(endpoint, reloadToken) {
        val proxy = if (endpoint.startsWith("unix://")) runtime.createWebUiProxy() else null
        try {
            session = withContext(Dispatchers.IO) {
                if (proxy != null) {
                    proxy.start(15_000)
                    WebUiSession(
                        proxy.origin + UnixWebUiProxy.BOOTSTRAP_PATH,
                        mapOf(UnixWebUiProxy.BOOTSTRAP_HEADER to proxy.bootstrapKey),
                        runtime.guiCredentials(),
                    )
                } else {
                    val path = runtime.webUiLoginPath()
                    WebUiSession(endpoint + path, emptyMap(), runtime.guiCredentials().takeIf { Uri.parse(path).getQueryParameter("token") == null })
                }
            }
            awaitCancellation()
        } catch (error: CancellationException) {
            throw error
        } catch (_: Exception) {
            failed = true
        } finally {
            if (proxy != null) withContext(NonCancellable + Dispatchers.IO) { proxy.stop() }
        }
    }
    session?.let { active ->
        AndroidSystemWebView(
            url = active.url,
            username = active.credentials?.first.orEmpty(),
            password = active.credentials?.second.orEmpty(),
            isTrustedCertificate = runtime::isGuiCertificateTrusted,
            reloadToken = reloadToken,
            onScroll = onScroll,
            modifier = modifier,
            initialHeaders = active.headers,
        )
    }
    if (failed) {
        AndroidView(factory = { TextView(it).apply { setText(R.string.webui_load_failed) } }, modifier = modifier)
    }
}

private data class WebUiSession(
    val url: String,
    val headers: Map<String, String>,
    val credentials: Pair<String, String>?,
)
