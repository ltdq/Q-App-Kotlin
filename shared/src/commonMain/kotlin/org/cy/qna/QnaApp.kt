package org.cy.qna

import androidx.compose.animation.SharedTransitionLayout
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.displayCutout
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.systemBarsPadding
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.text.input.clearText
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.State
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.util.lerp
import org.jetbrains.compose.resources.stringResource
import top.yukonga.miuix.kmp.basic.CircularProgressIndicator
import top.yukonga.miuix.kmp.basic.Scaffold
import top.yukonga.miuix.kmp.basic.SnackbarHost
import top.yukonga.miuix.kmp.basic.SnackbarHostState
import top.yukonga.miuix.kmp.basic.Text
import top.yukonga.miuix.kmp.basic.TextButton
import top.yukonga.miuix.kmp.blur.layerBackdrop
import top.yukonga.miuix.kmp.blur.rememberLayerBackdrop
import top.yukonga.miuix.kmp.glass.GlassFloatingToolbar
import top.yukonga.miuix.kmp.glass.GlassMotion
import top.yukonga.miuix.kmp.glass.GlassNavigationRailDefaults
import top.yukonga.miuix.kmp.glass.GlassTopAppBarDefaults
import top.yukonga.miuix.kmp.glass.rememberGlassPopupAnchor
import top.yukonga.miuix.kmp.symbol.Symbol
import top.yukonga.miuix.kmp.symbol.VariableSymbol
import top.yukonga.miuix.kmp.theme.MiuixTheme
import top.yukonga.miuix.kmp.theme.ThemeController
import kotlin.uuid.Uuid

internal val ink: Color @Composable get() = MiuixTheme.colorScheme.onSurface
internal val muted: Color @Composable get() = MiuixTheme.colorScheme.onSurfaceVariantSummary
internal val accent: Color @Composable get() = MiuixTheme.colorScheme.primary

@Composable
internal fun Glyph(
    symbol: VariableSymbol,
    label: String? = null,
    color: Color = ink,
    size: Dp = 23.dp,
) {
    Symbol(symbol, label, Modifier.size(size), tint = color)
}

@Composable
fun QnaApp(
    model: StudyModel,
    onImport: () -> Unit,
    onExport: (Bank) -> Unit,
) {
    val study by model.study.collectAsState()
    val loaded by model.loaded.collectAsState()
    val error by model.loadError.collectAsState()
    MiuixTheme(controller = remember { ThemeController() }) {
        SharedTransitionLayout(Modifier.fillMaxSize()) {
            CompositionLocalProvider(LocalTransitions provides this) {
                AppContent(loaded, error, study, model, onImport, onExport)
            }
        }
    }
}

@Composable
private fun AppContent(
    loaded: Boolean,
    error: String?,
    study: Study?,
    model: StudyModel,
    onImport: () -> Unit,
    onExport: (Bank) -> Unit,
) {
    val directory =
        key(study?.bank?.id) {
            val scope = rememberCoroutineScope()
            remember { DirectoryMotion(scope) }
        }
    val messages = remember(model) { SnackbarHostState() }
    LaunchedEffect(model) {
        model.messages.collect { messages.showSnackbar(it) }
    }
    Box(Modifier.fillMaxSize().directoryToggle(directory)) {
        Scaffold(
            snackbarHost = { SnackbarHost(messages, Modifier.imePadding().padding(bottom = 72.dp)) },
        ) { _ ->
            if (loaded) {
                Workspace(study, model, onImport, onExport, directory)
            } else {
                Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                    if (error == null) {
                        CircularProgressIndicator(progress = null)
                    } else {
                        Column(horizontalAlignment = Alignment.CenterHorizontally) {
                            Text(error.orEmpty())
                            TextButton(stringResource(Res.string.retry), model::load)
                        }
                    }
                }
            }
        }
    }
}

internal class RailPosition(
    private val progress: State<Float>,
    val width: Int,
    private val button: Int,
) {
    val inset get() = lerp(0, width, progress.value)

    val titleOffset get() = lerp(button, width, progress.value)
}

@Composable
private fun Workspace(
    active: Study?,
    model: StudyModel,
    onImport: () -> Unit,
    onExport: (Bank) -> Unit,
    directory: DirectoryMotion,
) {
    var confirmation by remember(active?.bank?.id) { mutableStateOf<Study?>(null) }
    val check = remember(confirmation) { Animatable(0f) }
    val study = confirmation ?: active
    var finishing by remember(active?.bank?.id) { mutableStateOf(false) }
    LaunchedEffect(confirmation) {
        if (confirmation == null) return@LaunchedEffect
        check.animateTo(1f, GlassMotion.springOf(.66f, .30f))
        confirmation = null
    }
    val banks = study?.banks ?: model.banks.collectAsState().value
    val browser = remember { LibraryState(study?.bank?.kind ?: BankKind.Imported) }
    var creating by rememberSaveable { mutableStateOf<BankKind?>(null) }
    var expanded by rememberSaveable { mutableStateOf(true) }
    var target by remember { mutableStateOf<Bank?>(null) }
    var anchor by remember { mutableStateOf(Rect.Zero) }
    var menu by remember { mutableStateOf(BankMenu.Hidden) }
    val bookmarkAnchor = rememberGlassPopupAnchor()
    var bookmarks by remember { mutableStateOf(false) }
    val page = rememberLayerBackdrop()
    val overlay = rememberLayerBackdrop()
    BoxWithConstraints(Modifier.fillMaxSize().windowInsetsPadding(WindowInsets.displayCutout.only(WindowInsetsSides.Horizontal))) {
        val wide = maxWidth >= 740.dp
        val railWidth = (maxWidth * .26f).coerceIn(240.dp, 312.dp)
        val progress =
            animateFloatAsState(
                if (wide && expanded) 1f else 0f,
                GlassMotion.barExpand(),
                visibilityThreshold = .0001f,
            )
        val density = LocalDensity.current
        val rail =
            remember(wide, railWidth, density) {
                if (wide) {
                    with(density) {
                        RailPosition(progress, (railWidth + 12.dp).roundToPx(), GlassTopAppBarDefaults.ButtonSize.roundToPx())
                    }
                } else {
                    null
                }
            }
        var inLibrary by remember(wide, study == null) { mutableStateOf(!wide && study == null) }
        var destination by remember { mutableStateOf<Pair<Uuid, Uuid?>?>(null) }
        LaunchedEffect(destination, study?.bank?.id, study?.current?.id) {
            val (bank, question) = destination ?: return@LaunchedEffect
            if (study?.bank?.id == bank && (question == null || study.current.id == question)) {
                destination = null
                inLibrary = false
            }
        }
        val focus = LocalFocusManager.current
        LaunchedEffect(inLibrary, wide) {
            if (!inLibrary && !wide) focus.clearFocus()
        }
        val actions =
            BankActions(
                inLibrary = inLibrary,
                select = {
                    focus.clearFocus()
                    if (it != study?.bank?.id) model.select(it)
                    if (inLibrary && browser.section == BankKind.Exam) destination = it to null
                },
                manage = { bank, bounds ->
                    focus.clearFocus()
                    target = bank
                    anchor = bounds
                    menu = BankMenu.Actions
                },
                add = { kind ->
                    focus.clearFocus()
                    browser.expanded.getValue(kind).value = true
                    browser.search.clearText()
                    if (kind == BankKind.Imported) onImport() else creating = kind
                },
                search = model::search,
                openQuestion = { bankId, id ->
                    focus.clearFocus()
                    model.openQuestion(bankId, id)
                    if (inLibrary) destination = bankId to id
                },
            )
        Box(Modifier.fillMaxSize().layerBackdrop(overlay)) {
            Box(
                Modifier
                    .fillMaxSize()
                    .layerBackdrop(page)
                    .background(MiuixTheme.colorScheme.surface),
            ) {
                WorkspaceContent(inLibrary) { index ->
                    if (index == 0) {
                        if (study != null) {
                            key(study.bank.id) {
                                LessonPage(
                                    study,
                                    model,
                                    rail = rail,
                                    inLibrary = inLibrary,
                                    directory = directory,
                                    bookmarkAnchor = bookmarkAnchor,
                                    showBookmarks = { if (confirmation == null) bookmarks = true },
                                    confirming = if (confirmation == null) null else check.asState(),
                                    confirmCorrect = { confirmation = study.copy(answer = it) },
                                    finish = { finishing = true },
                                )
                                if (!study.bank.isExam || study.examFinished) {
                                    Directory(
                                        study,
                                        directory,
                                        overlay,
                                        wide,
                                        jump = if (study.examFinished) model::review else model::focus,
                                    )
                                }
                            }
                        } else {
                            Box(Modifier.fillMaxSize().background(MiuixTheme.colorScheme.surface))
                        }
                    } else {
                        LibraryPage(study, banks, browser, actions)
                    }
                }
            }
            if (wide) {
                GlassFloatingToolbar(
                    modifier =
                        Modifier
                            .align(Alignment.BottomEnd)
                            .systemBarsPadding()
                            .imePadding()
                            .padding(end = GlassNavigationRailDefaults.Margin, bottom = GlassNavigationRailDefaults.Margin)
                            .testTag("tabletActions"),
                    backdrop = page,
                    outSidePadding = PaddingValues(0.dp),
                ) {
                    LessonActions(study, model, active = confirmation == null)
                }
                LibraryPanel(
                    study,
                    banks,
                    browser,
                    page,
                    railWidth,
                    actions,
                    expanded,
                    progress,
                    toggle = { expanded = !expanded },
                )
            } else {
                PhoneBar(
                    inLibrary,
                    study,
                    model,
                    page,
                    this@BoxWithConstraints.maxWidth,
                    confirming = confirmation != null,
                    onSelect = { inLibrary = it == 1 },
                    addLabel = browser.section.addLabel,
                    onAdd = { actions.add(browser.section) },
                    modifier = Modifier.align(Alignment.BottomCenter),
                )
            }
        }
        // 菜单只采样页面，二级弹窗由 Miuix 另行叠加一级菜单的背景。
        if (study != null) {
            BookmarkMenu(bookmarks, bookmarkAnchor, study, model, overlay) { bookmarks = false }
            if (study.bank.isExam) {
                FinishExamDialog(finishing, study, overlay, dismiss = { finishing = false }, confirm = model::finishExam)
            }
        }
        BankDialogs(menu, target, anchor, overlay, model, onExport) { menu = it }
        ImportDialog(overlay)
        CreateListSheet(creating == BankKind.Favorite, study, overlay, dismiss = { creating = null }, create = model::createList)
        CreateExamDialog(creating == BankKind.Exam, banks, study?.bank, overlay, dismiss = { creating = null }, create = model::createExam)
    }
}
