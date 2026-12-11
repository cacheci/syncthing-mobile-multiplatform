package moe.https.syncthing.viewmodel

import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import moe.https.syncthing.storage.AppSettingsStorage
import moe.https.syncthing.ui.model.AppLanguage
import moe.https.syncthing.ui.model.AppPage
import moe.https.syncthing.ui.model.AppThemeMode
import moe.https.syncthing.ui.model.MainUiState

class MainViewModel(
    private val appSettingsStorage: AppSettingsStorage,
) : ViewModel() {
    private var hasConfiguredBottomBarPages = appSettingsStorage.contains(
        AppSettingsStorage.KEY_BOTTOM_BAR_PAGES,
    )
    private val mutableUiState = MutableStateFlow(loadUiState())
    val uiState: StateFlow<MainUiState> = mutableUiState.asStateFlow()

    fun onBottomBarPageToggled(page: AppPage) {
        val currentPages = mutableUiState.value.bottomBarPages
        val updatedPages = if (page in currentPages) {
            // At least one page should be selected
            if (currentPages.size == 1) return
            // One page between CORE and SETTING should be selected
            if (page == AppPage.SETTINGS && AppPage.CORE !in currentPages) return
            if (page == AppPage.CORE && AppPage.SETTINGS !in currentPages) return
            // Remove page from current
            currentPages - page
        } else {
            if (currentPages.size >= mutableUiState.value.maxBottomBarPages) return
            currentPages + page
        }
        updateBottomBarPages(updatedPages)
    }

    fun onBottomBarCapacityChanged(capacity: Int) {
        val normalizedCapacity = capacity.coerceIn(
            MainUiState.MIN_BOTTOM_BAR_CAPACITY,
            AppPage.entries.size,
        )
        if (mutableUiState.value.maxBottomBarPages != normalizedCapacity) {
            mutableUiState.value = mutableUiState.value.copy(
                maxBottomBarPages = normalizedCapacity,
            )
        }
        if (hasConfiguredBottomBarPages) return

        hasConfiguredBottomBarPages = true
        updateBottomBarPages(
            MainUiState.BOTTOM_BAR_PAGE_PRIORITY
                .take(normalizedCapacity)
                .toSet(),
        )
    }

    fun onDefaultBottomBarPageSelected(page: AppPage) {
        val currentState = mutableUiState.value
        if (page !in currentState.bottomBarPages) return

        appSettingsStorage.putString(
            AppSettingsStorage.KEY_BOTTOM_BAR_DEFAULT_PAGE,
            page.name,
        )
        mutableUiState.value = currentState.copy(defaultBottomBarPage = page)
    }

    fun onFloatingBottomBarChanged(floating: Boolean) {
        val currentState = mutableUiState.value
        if (currentState.floatingBottomBar == floating) return
        appSettingsStorage.putBoolean(
            AppSettingsStorage.KEY_FLOATING_BOTTOM_BAR,
            floating,
        )
        mutableUiState.value = currentState.copy(floatingBottomBar = floating)
    }

    fun onTopBarBlurChanged(enabled: Boolean) {
        val currentState = mutableUiState.value
        if (currentState.topBarBlurEnabled == enabled) return
        appSettingsStorage.putBoolean(
            AppSettingsStorage.KEY_TOP_BAR_BLUR,
            enabled,
        )
        mutableUiState.value = currentState.copy(topBarBlurEnabled = enabled)
    }

    fun onShowBottomBarLabelsChanged(enabled: Boolean) {
        val currentState = mutableUiState.value
        if (currentState.showBottomBarLabels == enabled) return
        appSettingsStorage.putBoolean(AppSettingsStorage.KEY_SHOW_BOTTOM_BAR_LABELS, enabled)
        mutableUiState.value = currentState.copy(showBottomBarLabels = enabled)
    }

    fun onBottomBarBlurChanged(enabled: Boolean) {
        val currentState = mutableUiState.value
        if (currentState.bottomBarBlurEnabled == enabled) return
        appSettingsStorage.putBoolean(
            AppSettingsStorage.KEY_BOTTOM_BAR_BLUR,
            enabled,
        )
        mutableUiState.value = currentState.copy(bottomBarBlurEnabled = enabled)
    }

    fun onThemeModeChanged(mode: AppThemeMode) {
        val currentState = mutableUiState.value
        if (currentState.themeMode == mode) return
        appSettingsStorage.putString(
            AppSettingsStorage.KEY_THEME_MODE,
            mode.name,
        )
        mutableUiState.value = currentState.copy(themeMode = mode)
    }

    fun onAppLanguageChanged(language: AppLanguage) {
        if (mutableUiState.value.appLanguage == language) return
        appSettingsStorage.putString(AppSettingsStorage.KEY_APP_LANGUAGE, language.name)
        mutableUiState.value = mutableUiState.value.copy(appLanguage = language)
    }

    fun toggleDeveloperMode() {
        val updated = !mutableUiState.value.developerModeEnabled
        appSettingsStorage.putBoolean(AppSettingsStorage.KEY_DEVELOPER_MODE, updated)
        mutableUiState.value = mutableUiState.value.copy(developerModeEnabled = updated)
    }

    fun onMonetEnabledChanged(enabled: Boolean) {
        val currentState = mutableUiState.value
        if (currentState.monetEnabled == enabled) return
        appSettingsStorage.putBoolean(
            AppSettingsStorage.KEY_MONET_ENABLED,
            enabled,
        )
        mutableUiState.value = currentState.copy(monetEnabled = enabled)
    }

    fun onShowBordersChanged(enabled: Boolean) {
        val currentState = mutableUiState.value
        if (currentState.showBorders == enabled) return
        if (!enabled && currentState.enhanceContrast) {
            appSettingsStorage.putBoolean(
                AppSettingsStorage.KEY_ACCESSIBILITY_ENHANCE_CONTRAST,
                false,
            )
        }
        appSettingsStorage.putBoolean(
            AppSettingsStorage.KEY_ACCESSIBILITY_SHOW_BORDERS,
            enabled,
        )
        mutableUiState.value = currentState.copy(
            showBorders = enabled,
            enhanceContrast = enabled && currentState.enhanceContrast,
        )
    }

    fun onEnhanceContrastChanged(enabled: Boolean) {
        val currentState = mutableUiState.value
        if (currentState.enhanceContrast == enabled) return
        if (enabled && !currentState.showBorders) {
            appSettingsStorage.putBoolean(
                AppSettingsStorage.KEY_ACCESSIBILITY_SHOW_BORDERS,
                true,
            )
        }
        appSettingsStorage.putBoolean(
            AppSettingsStorage.KEY_ACCESSIBILITY_ENHANCE_CONTRAST,
            enabled,
        )
        mutableUiState.value = currentState.copy(
            showBorders = enabled || currentState.showBorders,
            enhanceContrast = enabled,
        )
    }

    fun onShowStateIndicatorsChanged(enabled: Boolean) {
        val currentState = mutableUiState.value
        if (currentState.showStateIndicators == enabled) return
        appSettingsStorage.putBoolean(
            AppSettingsStorage.KEY_ACCESSIBILITY_SHOW_STATE_INDICATORS,
            enabled,
        )
        mutableUiState.value = currentState.copy(showStateIndicators = enabled)
    }

    private fun updateBottomBarPages(pages: Set<AppPage>) {
        val normalizedPages = normalizeBottomBarPages(pages)
        val normalizedDefaultPage = resolveDefaultBottomBarPage(
            page = mutableUiState.value.defaultBottomBarPage,
            availablePages = normalizedPages,
        )
        appSettingsStorage.putStringSet(
            AppSettingsStorage.KEY_BOTTOM_BAR_PAGES,
            normalizedPages.mapTo(mutableSetOf(), AppPage::name),
        )
        appSettingsStorage.putString(
            AppSettingsStorage.KEY_BOTTOM_BAR_DEFAULT_PAGE,
            normalizedDefaultPage.name,
        )
        mutableUiState.value = mutableUiState.value.copy(
            bottomBarPages = normalizedPages,
            defaultBottomBarPage = normalizedDefaultPage,
        )
    }

    private fun loadUiState(): MainUiState {
        val storedPageNames = appSettingsStorage.getStringSet(
            AppSettingsStorage.KEY_BOTTOM_BAR_PAGES,
        )
        val bottomBarPages = normalizeBottomBarPages(
            if (storedPageNames == null) {
                MainUiState.DEFAULT_BOTTOM_BAR_PAGES
            } else {
                AppPage.entries.filterTo(mutableSetOf()) { it.name in storedPageNames }
            },
        )
        val storedDefaultPage = appSettingsStorage.getString(
            AppSettingsStorage.KEY_BOTTOM_BAR_DEFAULT_PAGE,
        )?.let { storedName ->
            AppPage.entries.firstOrNull { it.name == storedName }
        }
        val showBorders = appSettingsStorage.getBoolean(
            AppSettingsStorage.KEY_ACCESSIBILITY_SHOW_BORDERS,
            false,
        )
        val enhanceContrast = appSettingsStorage.getBoolean(
            AppSettingsStorage.KEY_ACCESSIBILITY_ENHANCE_CONTRAST,
            false,
        )
        if (enhanceContrast && !showBorders) {
            appSettingsStorage.putBoolean(
                AppSettingsStorage.KEY_ACCESSIBILITY_SHOW_BORDERS,
                true,
            )
        }
        return MainUiState(
            bottomBarPages = bottomBarPages,
            defaultBottomBarPage = resolveDefaultBottomBarPage(
                page = storedDefaultPage,
                availablePages = bottomBarPages,
            ),
            floatingBottomBar = appSettingsStorage.getBoolean(
                AppSettingsStorage.KEY_FLOATING_BOTTOM_BAR,
                false,
            ),
            topBarBlurEnabled = appSettingsStorage.getBoolean(
                AppSettingsStorage.KEY_TOP_BAR_BLUR,
                true,
            ),
            showBottomBarLabels = appSettingsStorage.getBoolean(
                AppSettingsStorage.KEY_SHOW_BOTTOM_BAR_LABELS,
                true,
            ),
            bottomBarBlurEnabled = appSettingsStorage.getBoolean(
                AppSettingsStorage.KEY_BOTTOM_BAR_BLUR,
                true,
            ),
            showBorders = showBorders || enhanceContrast,
            enhanceContrast = enhanceContrast,
            showStateIndicators = appSettingsStorage.getBoolean(
                AppSettingsStorage.KEY_ACCESSIBILITY_SHOW_STATE_INDICATORS,
                false,
            ),
            monetEnabled = appSettingsStorage.getBoolean(
                AppSettingsStorage.KEY_MONET_ENABLED,
                false,
            ),
            themeMode = appSettingsStorage.getString(AppSettingsStorage.KEY_THEME_MODE)
                ?.let { storedMode -> AppThemeMode.entries.firstOrNull { it.name == storedMode } }
                ?: AppThemeMode.SYSTEM,
            appLanguage = appSettingsStorage.getString(AppSettingsStorage.KEY_APP_LANGUAGE)
                ?.let { storedLanguage -> AppLanguage.entries.firstOrNull { it.name == storedLanguage } }
                ?: AppLanguage.SYSTEM,
            developerModeEnabled = appSettingsStorage.getBoolean(
                AppSettingsStorage.KEY_DEVELOPER_MODE,
                false,
            ),
        )
    }

    private fun normalizeBottomBarPages(pages: Set<AppPage>): Set<AppPage> = buildSet {
        val normalizedPages = AppPage.entries
            .filter { it in pages }
            .takeIf { it != emptyList<AppPage>() } ?: listOf(AppPage.CORE)
        addAll(normalizedPages)
    }

    private fun resolveDefaultBottomBarPage(
        page: AppPage?,
        availablePages: Set<AppPage>,
    ): AppPage = when {
        page != null && page in availablePages -> page
        AppPage.CORE in availablePages -> AppPage.CORE
        else -> AppPage.entries.first(availablePages::contains)
    }

    companion object {
        fun factory(
            appSettingsStorage: AppSettingsStorage,
        ): ViewModelProvider.Factory = viewModelFactory {
            initializer {
                MainViewModel(appSettingsStorage)
            }
        }
    }
}
