package moe.https.syncthing.ui.theme

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.ReadOnlyComposable
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.lerp
import top.yukonga.miuix.kmp.theme.Colors
import top.yukonga.miuix.kmp.theme.MiuixTheme
import top.yukonga.miuix.kmp.theme.TextStyles
import top.yukonga.miuix.kmp.theme.ThemeController
import top.yukonga.miuix.kmp.theme.ColorSchemeMode as MiuixColorSchemeMode

typealias AppThemeController = ThemeController
typealias ColorSchemeMode = MiuixColorSchemeMode

@Immutable
data class StatusColors(
    val ok: Color,
    val okContainer: Color,
    val fail: Color,
    val failContainer: Color,
    val pending: Color,
    val pendingContainer: Color,
    val disconnected: Color,
    val disconnectedContainer: Color,
    val down: Color,
    val downContainer: Color,
)

private val LightStatusColors = StatusColors(
    ok = Color(0xFF2E7D32),
    okContainer = Color(0xFFD5E5D5),
    fail = Color(0xFFE94634),
    failContainer = Color(0xFFFFDDD6),
    pending = Color(0xFFB26A00),
    pendingContainer = Color(0xFFF1E1D2),
    disconnected = Color(0xFF7A48A3),
    disconnectedContainer = Color(0xFFE3D9EE),
    down = Color(0xFF666666),
    downContainer = Color(0xFFDEDEDE),
)

private val HcLightStatusColors = StatusColors(
    ok = Color(0xFF155218),
    okContainer = Color(0xFFEDFFED),
    fail = Color(0xFF63150E),
    failContainer = Color(0xFFFFEEEA),
    pending = Color(0xFF47300F),
    pendingContainer = Color(0xFFFFF6E9),
    disconnected = Color(0xFF270C3D),
    disconnectedContainer = Color(0xFFF7EFFF),
    down = Color(0xFF444444),
    downContainer = Color(0xFFFFFFFF),
)

private val DarkStatusColors = StatusColors(
    ok = Color(0xFF2E7D32),
    okContainer = Color(0xFF293528),
    fail = Color(0xFFFF3728),
    failContainer = Color(0xFFD2E29),
    pending = Color(0xFFB26A00),
    pendingContainer = Color(0xFF3E3226),
    disconnected = Color(0xFF7A48A3),
    disconnectedContainer = Color(0xFF342C3C),
    down = Color(0xFF666666),
    downContainer = Color(0xFF303030),
)

private val HcDarkStatusColors = StatusColors(
    ok = Color(0xFF98EC9E),
    okContainer = Color(0xFF293528),
    fail = Color(0xFFF3C6C2),
    failContainer = Color(0xFFD2E29),
    pending = Color(0xFFFFE6B7),
    pendingContainer = Color(0xFF3E3226),
    disconnected = Color(0xFFE4C0FF),
    disconnectedContainer = Color(0xFF342C3C),
    down = Color(0xFFC7C7C7),
    downContainer = Color(0xFF303030),
)

private fun StatusColors.blendContainers(primary: Color): StatusColors = copy(
    okContainer = lerp(okContainer, primary, 0.1f),
    failContainer = lerp(failContainer, primary, 0.1f),
    pendingContainer = lerp(pendingContainer, primary, 0.1f),
    disconnectedContainer = lerp(disconnectedContainer, primary, 0.1f),
    downContainer = lerp(downContainer, primary, 0.1f),
)

private val LocalStatusColors = staticCompositionLocalOf { LightStatusColors }

@Immutable
data class ColorfulPaletteColors(
    val a: Color,
    val b: Color,
    val c: Color,
    val d: Color,
    val e: Color,
    val f: Color,
    val g: Color,
    val h: Color,
)

private val CommonColorfulPaletteColors = ColorfulPaletteColors(
    a = Color(0xFFD44640),
    b = Color(0xFFF3A040),
    c = Color(0xFF89CB34),
    d = Color(0xFF08904F),
    e = Color(0xFF2A67E2),
    f = Color(0xFF6000BF),
    g = Color(0xFF7F3734),
    h = Color(0xFFD062A7),
)

private val LocalColorfulPaletteColors = staticCompositionLocalOf { CommonColorfulPaletteColors }

@Composable
fun AppTheme(
    controller: AppThemeController,
    textStyles: TextStyles = MiuixTheme.textStyles,
    content: @Composable () -> Unit,
) {
    val isDark = when (controller.colorSchemeMode) {
        ColorSchemeMode.Dark,
        ColorSchemeMode.MonetDark,
        -> true

        ColorSchemeMode.Light,
        ColorSchemeMode.MonetLight,
        -> false

        ColorSchemeMode.System,
        ColorSchemeMode.MonetSystem,
        -> controller.isDark ?: isSystemInDarkTheme()
    }
    MiuixTheme(
        controller = controller,
        textStyles = textStyles,
    ) {
        var statusColors = if (MiuixTheme.accessibility.enhanceContrast) {
            if (isDark) HcDarkStatusColors else HcLightStatusColors
        } else {
            if (isDark) DarkStatusColors else LightStatusColors
        }
        if (MiuixTheme.isDynamicColor) statusColors = statusColors.blendContainers(MiuixTheme.colorScheme.primary)
        CompositionLocalProvider(
            LocalStatusColors provides statusColors,
            LocalColorfulPaletteColors provides CommonColorfulPaletteColors,
            content = content,
        )
    }
}

object AppTheme {
    val colorScheme: Colors
        @Composable @ReadOnlyComposable
        get() = MiuixTheme.colorScheme

    val textStyles: TextStyles
        @Composable @ReadOnlyComposable
        get() = MiuixTheme.textStyles

    val statusColors: StatusColors
        @Composable @ReadOnlyComposable
        get() = LocalStatusColors.current

    val colorfulPaletteColors: ColorfulPaletteColors
        @Composable @ReadOnlyComposable
        get() = LocalColorfulPaletteColors.current

    val isDynamicColor: Boolean
        @Composable @ReadOnlyComposable
        get() = MiuixTheme.isDynamicColor

    val showBorders: Boolean
        @Composable @ReadOnlyComposable
        get() = MiuixTheme.accessibility.showBorders
}
