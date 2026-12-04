package moe.https.syncthing.ui.util

import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.calculateEndPadding
import androidx.compose.foundation.layout.calculateStartPadding
import androidx.compose.runtime.Composable
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.unit.dp

/** Adds the default Xiaomi settings list spacing to the Scaffold insets. */
@Composable
internal fun PaddingValues.withPageContentSpacing(): PaddingValues {
    val layoutDirection = LocalLayoutDirection.current
    return PaddingValues(
        start = calculateStartPadding(layoutDirection),
        top = calculateTopPadding() + 4.27.dp,
        end = calculateEndPadding(layoutDirection),
        bottom = calculateBottomPadding() + 32.dp,
    )
}
