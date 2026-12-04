package moe.https.syncthing.ui.theme

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.ReadOnlyComposable
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color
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

private fun lightStatusColors(containerAlpha: Float): StatusColors {
    val ok = Color(0xFF2E7D32)
    val fail = Color(0xFFE94634)
    val pending = Color(0xFFB26A00)
    val disconnected = Color(0xFF7A48A3)
    val down = Color(0xFF666666)
    return StatusColors(
        ok = ok,
        okContainer = ok.copy(alpha = containerAlpha),
        fail = fail,
        failContainer = fail.copy(alpha = containerAlpha),
        pending = pending,
        pendingContainer = pending.copy(alpha = containerAlpha),
        disconnected = disconnected,
        disconnectedContainer = disconnected.copy(alpha = containerAlpha),
        down = down,
        downContainer = down.copy(alpha = containerAlpha),
    )
}

private val LightStatusColors = lightStatusColors(containerAlpha = 0.20f)

private val DarkStatusColors = LightStatusColors.copy(
    fail = Color(0xFFFF3728),
)

private val HcLightStatusColors = lightStatusColors(containerAlpha = 0.08f).copy(
    ok = Color(0xFF155218),
    fail = Color(0xFF63150E),
    pending = Color(0xFF47300F),
    disconnected = Color(0xFF270C3D),
    down = Color(0xFF444444),
)

private val HcDarkStatusColors = HcLightStatusColors.copy(
    ok = Color(0xFF98EC9E),
    fail = Color(0xFFF3C6C2),
    pending = Color(0xFFFFE6B7),
    disconnected = Color(0xFFE4C0FF),
    down = Color(0xFFC7C7C7),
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
        val statusColors = if (MiuixTheme.accessibility.enhanceContrast) {
            if (isDark) HcDarkStatusColors else HcLightStatusColors
        } else {
            if (isDark) DarkStatusColors else LightStatusColors
        }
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
