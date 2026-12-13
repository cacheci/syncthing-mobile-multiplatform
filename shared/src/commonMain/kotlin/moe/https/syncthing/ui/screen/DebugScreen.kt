package moe.https.syncthing.ui.screen

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import moe.https.syncthing.AppSubPage
import moe.https.syncthing.generated.resources.Res
import moe.https.syncthing.generated.resources.common_action_back
import moe.https.syncthing.generated.resources.setting_developer_go_to_page
import moe.https.syncthing.generated.resources.setting_developer_mode
import moe.https.syncthing.generated.resources.setting_restart_may_be_required
import moe.https.syncthing.ui.component.BlurredSmallTopAppBar
import moe.https.syncthing.ui.component.InfoSwitch
import moe.https.syncthing.ui.component.SmallTitleCard
import moe.https.syncthing.ui.component.barBackdropSource
import moe.https.syncthing.ui.model.AppPage
import moe.https.syncthing.ui.theme.AppTheme
import moe.https.syncthing.ui.theme.ArrowLeft
import moe.https.syncthing.ui.theme.MingCuteIcons
import moe.https.syncthing.ui.util.withPageContentSpacing
import org.jetbrains.compose.resources.stringResource
import top.yukonga.miuix.kmp.basic.Card
import top.yukonga.miuix.kmp.basic.Icon
import top.yukonga.miuix.kmp.basic.IconButton
import top.yukonga.miuix.kmp.basic.MiuixScrollBehavior
import top.yukonga.miuix.kmp.basic.Scaffold
import top.yukonga.miuix.kmp.basic.SnackbarHost
import top.yukonga.miuix.kmp.basic.SnackbarHostState
import top.yukonga.miuix.kmp.blur.LayerBackdrop
import top.yukonga.miuix.kmp.preference.ArrowPreference
import top.yukonga.miuix.kmp.utils.overScrollVertical
import top.yukonga.scripta.editor.CodeEditor
import top.yukonga.scripta.editor.EditorColors
import top.yukonga.scripta.editor.EditorLanguage
import top.yukonga.scripta.editor.EditorSymbol
import top.yukonga.scripta.editor.rememberSaveableCodeEditorController
import moe.https.syncthing.localizedTitle as localizedSubPageTitle
import moe.https.syncthing.ui.util.localizedTitle as localizedPageTitle

@Composable
internal fun DevSettingPage(
    switchToAppPage: ( targetPage: AppPage ) -> Unit,
    navigateToAppSubPage: ( targetPage: AppSubPage ) -> Unit,
    navigateBack: () -> Unit,
    developerModeEnabled: Boolean,
    toggleDeveloperMode: () -> Unit,
    pagePaddingHorizontal: Dp,
    barBackdrop: LayerBackdrop?,
) {
    val snackbarHostState = remember { SnackbarHostState() }
    val scrollBehavior = MiuixScrollBehavior()
    Scaffold(
        containerColor = AppTheme.colorScheme.surface,
        topBar = { BlurredSmallTopAppBar(
            title = "DEBUG*",
            scrollBehavior = scrollBehavior,
            backdrop = barBackdrop,
            navigationIcon = {
                IconButton( onClick = navigateBack ) {
                    Icon(
                        imageVector = MingCuteIcons.ArrowLeft,
                        contentDescription = stringResource(Res.string.common_action_back),
                    )
                }
            },
        ) },
        snackbarHost = {
            SnackbarHost(state = snackbarHostState)
        },
    ) { padding ->
        val pagePadding = padding.withPageContentSpacing()
        LazyColumn(
            modifier = Modifier
                .fillMaxSize()
                .barBackdropSource(barBackdrop)
                .overScrollVertical()
                .nestedScroll(
                    scrollBehavior.nestedScrollConnection,
                ),
            overscrollEffect = null,
            contentPadding = PaddingValues(
                start = pagePaddingHorizontal,
                top = pagePadding.calculateTopPadding(),
                end = pagePaddingHorizontal,
                bottom = pagePadding.calculateBottomPadding(),
            ),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            item {
                Card {
                    InfoSwitch(
                        title = stringResource(Res.string.setting_developer_mode),
                        summary = stringResource(Res.string.setting_restart_may_be_required),
                        checked = developerModeEnabled,
                        enabled = true,
                        onCheckedChange = { toggleDeveloperMode() }
                    )
                }
            }

            item {
                SmallTitleCard(
                    title = stringResource(Res.string.setting_developer_go_to_page)
                ) {
                    Column {
                        AppPage.entries.forEach { item ->
                            ArrowPreference(
                                title = item.localizedPageTitle(),
                                onClick = { switchToAppPage(item) },
                            )
                        }
                        AppSubPage.entries.forEach { item ->
                            ArrowPreference(
                                title = item.localizedSubPageTitle(),
                                onClick = { navigateToAppSubPage(item) },
                            )
                        }
                    }
                }
            }

            item {
                val ignoreEditorController = rememberSaveableCodeEditorController(
                    initialText = "The quick brown fox jumps over the lazy dog.",
                )
                CodeEditor(
                    controller = ignoreEditorController,
                    language = EditorLanguage.PlainText,
                    colors = if (isSystemInDarkTheme()) EditorColors.Default else EditorColors.Light,
                    symbols = listOf(
                        EditorSymbol(label = "*"),
                        EditorSymbol(label = "**"),
                        EditorSymbol(label = "!"),
                        EditorSymbol(label = "//"),
                        EditorSymbol(label = "(?d)"),
                        EditorSymbol(label = "(?i)"),
                        EditorSymbol(label = "#include", value = "#include "),
                    ),
                    windowInsetsEnabled = false,
                    readOnly = false,
                    softWrap = true,
                    overscrollEnabled = false,
                    autoClosePairs = false,
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(320.dp)
                )
            }
        }
    }
}
