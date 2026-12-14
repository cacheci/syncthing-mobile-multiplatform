package moe.https.syncthing.ui.component

import androidx.compose.animation.core.animate
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.util.VelocityTracker
import androidx.compose.ui.input.pointer.util.addPointerInputChange
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.Velocity
import androidx.compose.ui.unit.dp
import kotlin.math.abs
import moe.https.syncthing.ui.model.AppPage
import top.yukonga.miuix.kmp.blur.LayerBackdrop
import top.yukonga.miuix.kmp.utils.PagerNavigationSpringSpec

@Composable
internal fun MainPagePager(
    currentPage: AppPage,
    visiblePages: Set<AppPage>,
    switchToAppPage: (AppPage) -> Unit,
    bottomBarBackdrop: LayerBackdrop?,
    content: @Composable (page: AppPage, webUiActive: Boolean) -> Unit,
) {
    val pages = remember(visiblePages) { AppPage.entries.filter(visiblePages::contains) }
    val switchPage by rememberUpdatedState(switchToAppPage)
    val selectedPage by rememberUpdatedState(currentPage)
    val direction = if (LocalLayoutDirection.current == LayoutDirection.Ltr) 1f else -1f
    var anchor by remember(pages) { mutableStateOf(currentPage) }
    var preview by remember(pages) { mutableStateOf<AppPage?>(null) }
    var offsetFraction by remember(pages) { mutableFloatStateOf(0f) }
    var pageWidth by remember { mutableFloatStateOf(0f) }
    var releaseVelocity by remember(pages) { mutableFloatStateOf(0f) }
    var held by remember(pages) { mutableStateOf(false) }
    var settledPage by remember(pages) { mutableStateOf(currentPage) }

    // A tab click can jump directly to any page. A drag only reveals its immediate neighbour.
    val destination = if (currentPage != anchor) currentPage else preview
    val step = when {
        destination == null -> 0f
        destination.ordinal > anchor.ordinal -> 1f
        else -> -1f
    }
    LaunchedEffect(pages, currentPage, held, destination, pageWidth) {
        if (held || pageWidth == 0f) return@LaunchedEffect
        if (destination == null) {
            settledPage = currentPage
            return@LaunchedEffect
        }
        // Retain the outgoing pair if the user taps the original tab mid-transition.
        preview = destination
        val target = if (currentPage == anchor) 0f else -step
        val start = if (offsetFraction * step > 0f) 0f else offsetFraction
        // Miuix's spring settles in pixels, while the layout tracks fractions of a page.
        val width = pageWidth
        val initialVelocity = releaseVelocity
        releaseVelocity = 0f
        animate(
            initialValue = start * width,
            targetValue = target * width,
            initialVelocity = initialVelocity,
            animationSpec = PagerNavigationSpringSpec,
        ) { value, _ ->
            if (!held) offsetFraction = (value / width).coerceIn(minOf(0f, -step), maxOf(0f, -step))
        }
        if (held) return@LaunchedEffect
        settledPage = currentPage
        anchor = currentPage
        preview = null
        offsetFraction = 0f
    }

    val gestures = Modifier.pointerInput(pages, direction) {
        if (pages.size < 2) return@pointerInput
        awaitEachGesture {
            val down = awaitFirstDown(requireUnconsumed = false, pass = PointerEventPass.Initial)
            // The WebView may have mounted while waiting for this touch.
            val pass = if (settledPage == AppPage.WEBUI) PointerEventPass.Initial else PointerEventPass.Main
            val page = selectedPage
            val index = pages.indexOf(page)
            if (index < 0 || size.width == 0) return@awaitEachGesture
            val outgoing = if (anchor == page) preview else anchor
            held = outgoing != null
            val start = offsetFraction + when {
                page == anchor -> 0f
                page.ordinal > anchor.ordinal -> 1f
                else -> -1f
            }
            val tracker = VelocityTracker()
            tracker.addPointerInputChange(down)
            var dragging = false
            try {
                while (true) {
                    val change = awaitPointerEvent(pass).changes.singleOrNull() ?: break
                    if (change.id != down.id || change.isConsumed || selectedPage != page) break
                    val delta = change.position - down.position
                    tracker.addPointerInputChange(change)
                    if (!dragging) {
                        if (!change.pressed) break
                        if (delta.getDistance() < viewConfiguration.touchSlop) continue
                        if (abs(delta.x) <= abs(delta.y)) break
                        // Rebase on the incoming page without moving either visible page.
                        held = true
                        anchor = page
                        dragging = true
                    }
                    val fraction = start + direction * delta.x / size.width
                    val neighbour = when {
                        // Preserve a direct tab jump until the drag crosses the incoming page.
                        outgoing != null && fraction * start > 0f -> outgoing
                        fraction < 0f -> pages.getOrNull(index + 1)
                        fraction > 0f -> pages.getOrNull(index - 1)
                        else -> null
                    }
                    preview = neighbour
                    offsetFraction = if (neighbour == null) 0f else fraction.coerceIn(-1f, 1f)
                    change.consume()
                    if (!change.pressed) {
                        val limit = viewConfiguration.maximumFlingVelocity
                        val velocity = direction * tracker.calculateVelocity(Velocity(limit, limit)).x
                        val commit = if (abs(velocity) > 400.dp.toPx()) {
                            velocity * fraction > 0f
                        } else {
                            abs(fraction) >= 0.5f
                        }
                        if (neighbour != null) {
                            releaseVelocity = velocity
                            if (commit) switchPage(neighbour)
                        }
                        break
                    }
                }
            } finally {
                held = false
            }
        }
    }

    // Keep the WebView mounted through exit and outside the recorded blur layer.
    val webUiActive = settledPage == AppPage.WEBUI
    Box(
        Modifier.fillMaxSize()
            .onSizeChanged { pageWidth = it.width.toFloat() }
            .clipToBounds()
            .then(gestures),
    ) {
        if (webUiActive && bottomBarBackdrop != null) {
            Box(Modifier.matchParentSize().barBackdropSource(bottomBarBackdrop))
        }
        Box(Modifier.fillMaxSize().barBackdropSource(bottomBarBackdrop.takeUnless { webUiActive })) {
            for (page in listOfNotNull(anchor, destination)) {
                key(page) {
                    val origin = if (page == anchor) 0f else step
                    Box(
                        Modifier.fillMaxSize().graphicsLayer {
                            translationX = direction * (origin + offsetFraction) * size.width
                        },
                    ) {
                        content(page, webUiActive)
                    }
                }
            }
        }
    }
}
