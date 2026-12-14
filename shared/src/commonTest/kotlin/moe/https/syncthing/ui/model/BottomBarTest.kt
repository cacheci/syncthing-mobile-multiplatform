package moe.https.syncthing.ui.model

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class BottomBarTest {
    @Test
    fun capacityAccountsForTheFloatingLayoutOfEachStyle() {
        assertEquals(3, MainUiState.calculateBottomBarCapacity(421, showLabels = true))
        assertEquals(4, MainUiState.calculateBottomBarCapacity(422, showLabels = true))
        assertEquals(5, MainUiState.calculateBottomBarCapacity(800, showLabels = true))
        assertEquals(5, MainUiState.calculateBottomBarCapacity(373, showLabels = false))
        assertEquals(6, MainUiState.calculateBottomBarCapacity(374, showLabels = false))
    }

    @Test
    fun hiddenPagesRemainSelectableAndTheDefaultReturnsWhenItFits() {
        val initial = MainUiState()
        assertTrue(initial.canToggleBottomBarPage(AppPage.WEBUI))
        val state = initial.copy(
            bottomBarPages = initial.bottomBarPages + AppPage.WEBUI,
            defaultBottomBarPage = AppPage.WEBUI,
        )
        val narrow = MainUiState.visibleBottomBarPages(state.bottomBarPages, capacity = 3)
        assertEquals(AppPage.CORE, state.visibleDefaultPage(narrow))
        val wide = MainUiState.visibleBottomBarPages(state.bottomBarPages, capacity = 6)
        assertEquals(AppPage.WEBUI, state.visibleDefaultPage(wide))
    }

    @Test
    fun overflowKeepsSelectedHomeAndSettingsThenUsesDisplayOrder() {
        val selected = AppPage.entries.reversed().toSet()
        assertEquals(
            setOf(AppPage.CORE, AppPage.DEVICES, AppPage.SETTINGS),
            MainUiState.visibleBottomBarPages(selected, capacity = 3),
        )
        assertEquals(
            setOf(AppPage.DEVICES, AppPage.FOLDERS, AppPage.WEBUI, AppPage.SETTINGS),
            MainUiState.visibleBottomBarPages(selected - AppPage.CORE, capacity = 4),
        )
        assertEquals(
            setOf(AppPage.CORE, AppPage.DEVICES, AppPage.FOLDERS),
            MainUiState.visibleBottomBarPages(selected - AppPage.SETTINGS, capacity = 3),
        )
    }
}
