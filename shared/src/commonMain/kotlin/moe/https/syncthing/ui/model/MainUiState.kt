package moe.https.syncthing.ui.model

import androidx.compose.ui.unit.dp
import top.yukonga.miuix.kmp.basic.FloatingNavigationBarDefaults

data class MainUiState(
    val bottomBarPages: Set<AppPage> = DEFAULT_BOTTOM_BAR_PAGES,
    val defaultBottomBarPage: AppPage = AppPage.CORE,
    val floatingBottomBar: Boolean = false,
    val topBarBlurEnabled: Boolean = true,
    val bottomBarBlurEnabled: Boolean = true,
    val showBorders: Boolean = false,
    val enhanceContrast: Boolean = false,
    val showStateIndicators: Boolean = false,
    val monetEnabled: Boolean = false,
    val themeMode: AppThemeMode = AppThemeMode.SYSTEM,
    val appLanguage: AppLanguage = AppLanguage.SYSTEM,
    val showBottomBarLabels: Boolean = true,
    val developerModeEnabled: Boolean = false,
) {
    fun canToggleBottomBarPage(page: AppPage): Boolean {
        if (page !in bottomBarPages) return true
        return when (page) {
            AppPage.SETTINGS -> AppPage.CORE in bottomBarPages
            AppPage.CORE -> AppPage.SETTINGS in bottomBarPages
            else -> bottomBarPages.size > 1
        }
    }

    fun visibleDefaultPage(visiblePages: Set<AppPage>): AppPage =
        defaultBottomBarPage.takeIf(visiblePages::contains) ?: AppPage.entries.first(visiblePages::contains)

    companion object {
        const val DEFAULT_BOTTOM_BAR_CAPACITY = 5

        val BOTTOM_BAR_PAGE_PRIORITY: List<AppPage> = listOf(
            AppPage.CORE,
            AppPage.FOLDERS,
            AppPage.DEVICES,
            AppPage.RECENT_CHANGES,
            AppPage.SETTINGS,
            AppPage.WEBUI,
        )

        val DEFAULT_BOTTOM_BAR_PAGES: Set<AppPage> =
            BOTTOM_BAR_PAGE_PRIORITY.take(DEFAULT_BOTTOM_BAR_CAPACITY).toSet()

        internal val labeledBarOuterPadding = 20.dp
        internal val floatingBarBorder = 0.75.dp

        fun calculateBottomBarCapacity(windowWidthDp: Int, showLabels: Boolean = true): Int {
            if (windowWidthDp <= 0) return DEFAULT_BOTTOM_BAR_CAPACITY

            // Reserve the floating layout even when docked so switching bars keeps the selection.
            val spacing = FloatingNavigationBarDefaults.ItemSpacing
            val padding = FloatingNavigationBarDefaults.HorizontalPadding + floatingBarBorder
            val available = windowWidthDp.dp - padding * 2
            // Only adjacent items need a gap, so add one gap back before dividing.
            val capacity = if (showLabels) {
                val contentWidth = available - labeledBarOuterPadding * 2
                ((contentWidth + spacing) / (80.dp + spacing)).toInt()
                    .coerceAtMost(DEFAULT_BOTTOM_BAR_CAPACITY)
            } else {
                val iconWidth = FloatingNavigationBarDefaults.IconSize +
                    FloatingNavigationBarDefaults.IconPadding * 2
                ((available + spacing) / (iconWidth + spacing)).toInt()
            }
            return capacity.coerceIn(MIN_BOTTOM_BAR_CAPACITY, AppPage.entries.size)
        }

        fun visibleBottomBarPages(
            selectedPages: Set<AppPage>,
            capacity: Int,
        ): Set<AppPage> {
            val limit = capacity.coerceAtLeast(MIN_BOTTOM_BAR_CAPACITY)
            if (selectedPages.size <= limit) return selectedPages

            val overflow = AppPage.entries
                .filter { it in selectedPages && it != AppPage.CORE && it != AppPage.SETTINGS }
                .takeLast(selectedPages.size - limit)
            return selectedPages - overflow.toSet()
        }

        const val MIN_BOTTOM_BAR_CAPACITY = 3
    }
}

enum class AppThemeMode {
    SYSTEM,
    LIGHT,
    DARK,
}

enum class AppLanguage {
    SYSTEM,
    ZH,
    EN,
}

enum class AppPage {
    CORE,
    DEVICES,
    FOLDERS,
    WEBUI,
    RECENT_CHANGES,
    SETTINGS,
}
