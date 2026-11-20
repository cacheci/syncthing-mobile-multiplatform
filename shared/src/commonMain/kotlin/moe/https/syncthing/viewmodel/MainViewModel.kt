package moe.https.syncthing.viewmodel

import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import moe.https.syncthing.storage.AppSettingPrivateStorage
import moe.https.syncthing.ui.model.AppLanguage
import moe.https.syncthing.ui.model.AppPage
import moe.https.syncthing.ui.model.AppThemeMode
import moe.https.syncthing.ui.model.MainUiState

class MainViewModel(
    private val appSettingsStorage: AppSettingPrivateStorage,
) : ViewModel() {
    private var hasConfiguredBottomBarPages = appSettingsStorage.contains(
        AppSettingPrivateStorage.KEY_BOTTOM_BAR_PAGES,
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
            AppSettingPrivateStorage.KEY_BOTTOM_BAR_DEFAULT_PAGE,
            page.name,
        )
        mutableUiState.value = currentState.copy(defaultBottomBarPage = page)
    }

    fun onFloatingBottomBarChanged(floating: Boolean) {
        val currentState = mutableUiState.value
        if (currentState.floatingBottomBar == floating) return
        appSettingsStorage.putBoolean(
            AppSettingPrivateStorage.KEY_FLOATING_BOTTOM_BAR,
            floating,
        )
        mutableUiState.value = currentState.copy(floatingBottomBar = floating)
    }

    fun onTopBarBlurChanged(enabled: Boolean) {
        val currentState = mutableUiState.value
        if (currentState.topBarBlurEnabled == enabled) return
        appSettingsStorage.putBoolean(
            AppSettingPrivateStorage.KEY_TOP_BAR_BLUR,
            enabled,
        )
        mutableUiState.value = currentState.copy(topBarBlurEnabled = enabled)
    }

    fun onBottomBarBlurChanged(enabled: Boolean) {
        val currentState = mutableUiState.value
        if (currentState.bottomBarBlurEnabled == enabled) return
        appSettingsStorage.putBoolean(
            AppSettingPrivateStorage.KEY_BOTTOM_BAR_BLUR,
            enabled,
        )
        mutableUiState.value = currentState.copy(bottomBarBlurEnabled = enabled)
    }

    fun onThemeModeChanged(mode: AppThemeMode) {
        val currentState = mutableUiState.value
        if (currentState.themeMode == mode) return
        appSettingsStorage.putString(
            AppSettingPrivateStorage.KEY_THEME_MODE,
            mode.name,
        )
        mutableUiState.value = currentState.copy(themeMode = mode)
    }

    fun onAppLanguageChanged(language: AppLanguage) {
        if (mutableUiState.value.appLanguage == language) return
        appSettingsStorage.putString(AppSettingPrivateStorage.KEY_APP_LANGUAGE, language.name)
        mutableUiState.value = mutableUiState.value.copy(appLanguage = language)
    }

    fun onMonetEnabledChanged(enabled: Boolean) {
        val currentState = mutableUiState.value
        if (currentState.monetEnabled == enabled) return
        appSettingsStorage.putBoolean(
            AppSettingPrivateStorage.KEY_MONET_ENABLED,
            enabled,
        )
        mutableUiState.value = currentState.copy(monetEnabled = enabled)
    }

    fun onHighContrastModeChanged(enabled: Boolean) {
        val currentState = mutableUiState.value
        if (currentState.highContrastMode == enabled) return
        appSettingsStorage.putBoolean(
            AppSettingPrivateStorage.KEY_HIGH_CONTRAST_MODE,
            enabled,
        )
        mutableUiState.value = currentState.copy(highContrastMode = enabled)
    }

    private fun updateBottomBarPages(pages: Set<AppPage>) {
        val normalizedPages = normalizeBottomBarPages(pages)
        val normalizedDefaultPage = resolveDefaultBottomBarPage(
            page = mutableUiState.value.defaultBottomBarPage,
            availablePages = normalizedPages,
        )
        appSettingsStorage.putStringSet(
            AppSettingPrivateStorage.KEY_BOTTOM_BAR_PAGES,
            normalizedPages.mapTo(mutableSetOf(), AppPage::name),
        )
        appSettingsStorage.putString(
            AppSettingPrivateStorage.KEY_BOTTOM_BAR_DEFAULT_PAGE,
            normalizedDefaultPage.name,
        )
        mutableUiState.value = mutableUiState.value.copy(
            bottomBarPages = normalizedPages,
            defaultBottomBarPage = normalizedDefaultPage,
        )
    }

    private fun loadUiState(): MainUiState {
        val storedPageNames = appSettingsStorage.getStringSet(
            AppSettingPrivateStorage.KEY_BOTTOM_BAR_PAGES,
        )
        val bottomBarPages = normalizeBottomBarPages(
            if (storedPageNames == null) {
                MainUiState.DEFAULT_BOTTOM_BAR_PAGES
            } else {
                AppPage.entries.filterTo(mutableSetOf()) { it.name in storedPageNames }
            },
        )
        val storedDefaultPage = appSettingsStorage.getString(
            AppSettingPrivateStorage.KEY_BOTTOM_BAR_DEFAULT_PAGE,
        )?.let { storedName ->
            AppPage.entries.firstOrNull { it.name == storedName }
        }
        return MainUiState(
            bottomBarPages = bottomBarPages,
            defaultBottomBarPage = resolveDefaultBottomBarPage(
                page = storedDefaultPage,
                availablePages = bottomBarPages,
            ),
            floatingBottomBar = appSettingsStorage.getBoolean(
                AppSettingPrivateStorage.KEY_FLOATING_BOTTOM_BAR,
                false,
            ),
            topBarBlurEnabled = appSettingsStorage.getBoolean(
                AppSettingPrivateStorage.KEY_TOP_BAR_BLUR,
                true,
            ),
            bottomBarBlurEnabled = appSettingsStorage.getBoolean(
                AppSettingPrivateStorage.KEY_BOTTOM_BAR_BLUR,
                true,
            ),
            highContrastMode = appSettingsStorage.getBoolean(
                AppSettingPrivateStorage.KEY_HIGH_CONTRAST_MODE,
                false,
            ),
            monetEnabled = appSettingsStorage.getBoolean(
                AppSettingPrivateStorage.KEY_MONET_ENABLED,
                false,
            ),
            themeMode = appSettingsStorage.getString(AppSettingPrivateStorage.KEY_THEME_MODE)
                ?.let { storedMode -> AppThemeMode.entries.firstOrNull { it.name == storedMode } }
                ?: AppThemeMode.SYSTEM,
            appLanguage = appSettingsStorage.getString(AppSettingPrivateStorage.KEY_APP_LANGUAGE)
                ?.let { storedLanguage -> AppLanguage.entries.firstOrNull { it.name == storedLanguage } }
                ?: AppLanguage.SYSTEM,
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
            appSettingsStorage: AppSettingPrivateStorage,
        ): ViewModelProvider.Factory = viewModelFactory {
            initializer {
                MainViewModel(appSettingsStorage)
            }
        }
    }
}
