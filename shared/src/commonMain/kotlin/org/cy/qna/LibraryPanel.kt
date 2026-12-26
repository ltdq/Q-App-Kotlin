package org.cy.qna

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.waitForUpOrCancellation
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.systemBarsPadding
import androidx.compose.foundation.layout.wrapContentSize
import androidx.compose.foundation.layout.wrapContentWidth
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.PagerDefaults
import androidx.compose.foundation.pager.PagerState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.input.TextFieldState
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.State
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.boundsInWindow
import androidx.compose.ui.layout.layout
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.util.lerp
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import org.jetbrains.compose.resources.stringResource
import top.yukonga.miuix.kmp.basic.IconButton
import top.yukonga.miuix.kmp.basic.Text
import top.yukonga.miuix.kmp.blur.Backdrop
import top.yukonga.miuix.kmp.blur.layerBackdrop
import top.yukonga.miuix.kmp.blur.rememberLayerBackdrop
import top.yukonga.miuix.kmp.glass.GlassMotion
import top.yukonga.miuix.kmp.glass.GlassNavigationRailDefaults
import top.yukonga.miuix.kmp.glass.GlassSegmentedTabRow
import top.yukonga.miuix.kmp.glass.glassPanel
import top.yukonga.miuix.kmp.glass.glassPress
import top.yukonga.miuix.kmp.icon.MiuixIcons
import top.yukonga.miuix.kmp.icon.symbol.Add
import top.yukonga.miuix.kmp.icon.symbol.Bookmark
import top.yukonga.miuix.kmp.icon.symbol.ChevronForward
import top.yukonga.miuix.kmp.icon.symbol.Sidebar
import top.yukonga.miuix.kmp.icon.symbol.SidebarCollapse
import top.yukonga.miuix.kmp.material.GlassShape
import top.yukonga.miuix.kmp.theme.MiuixTheme
import top.yukonga.miuix.kmp.utils.PagerNavigationSpringSpec
import top.yukonga.miuix.kmp.utils.springAnimateToPage
import kotlin.uuid.Uuid

internal val BankKind.label: String
    @Composable get() =
        stringResource(
            when (this) {
                BankKind.Imported -> Res.string.bank
                BankKind.Favorite -> Res.string.question_list
                BankKind.Exam -> Res.string.exam
            },
        )

private val BankKind.sectionTitle: String
    @Composable get() = if (this == BankKind.Favorite) stringResource(Res.string.favorites) else label

internal val BankKind.addLabel: String
    @Composable get() =
        stringResource(
            when (this) {
                BankKind.Imported -> Res.string.import_json
                BankKind.Favorite -> Res.string.create_list
                BankKind.Exam -> Res.string.create_exam
            },
        )

internal class LibraryState(
    initial: BankKind,
) {
    val search = TextFieldState()
    val pager = PagerState(initial.ordinal) { BankKind.entries.size }
    private var requestedPage by mutableStateOf<Int?>(null)
    val section get() = BankKind.entries[requestedPage ?: pager.currentPage]
    val expanded = BankKind.entries.associateWith { mutableStateOf(true) }

    // 点击分段栏时立即选中目标，手势接管后只跟随当前页。
    suspend fun selectSection(index: Int) {
        requestedPage = index
        try {
            pager.springAnimateToPage(index)
        } finally {
            if (requestedPage == index) requestedPage = null
        }
    }
}

internal class BankActions(
    val inLibrary: Boolean,
    val select: (Uuid) -> Unit,
    val manage: (Bank, Rect) -> Unit,
    val add: (BankKind) -> Unit,
    val search: suspend (String, Long) -> List<SearchHit>,
    val openQuestion: (Uuid, Uuid) -> Unit,
)

@Composable
internal fun LibraryPage(
    study: Study?,
    banks: List<Bank>,
    browser: LibraryState,
    actions: BankActions,
) {
    val scope = rememberCoroutineScope()
    val backdrop = rememberLayerBackdrop()
    Column(
        Modifier
            .fillMaxSize()
            .background(MiuixTheme.colorScheme.surface)
            .systemBarsPadding()
            .imePadding()
            .padding(top = 12.dp),
    ) {
        Box(Modifier.padding(horizontal = 12.dp)) { LibrarySearch(browser.search) }
        GlassSegmentedTabRow(
            tabs = BankKind.entries.map { it.sectionTitle },
            selectedIndex = browser.section.ordinal,
            onSelect = { index ->
                scope.launch(start = CoroutineStart.UNDISPATCHED) { browser.selectSection(index) }
            },
            backdrop = backdrop,
            modifier = Modifier.fillMaxWidth().padding(12.dp),
        )
        LibraryContent(study, banks, browser, actions, panel = false, modifier = Modifier.layerBackdrop(backdrop))
    }
}

@Composable
internal fun LibraryPanel(
    study: Study?,
    banks: List<Bank>,
    browser: LibraryState,
    backdrop: Backdrop,
    width: Dp,
    actions: BankActions,
    expanded: Boolean,
    progress: State<Float>,
    toggle: () -> Unit,
) {
    val toggleLabel = stringResource(if (expanded) Res.string.collapse_sidebar else Res.string.open_library)
    val diameter = GlassNavigationRailDefaults.CollapsedHeight
    val collapsedTop = GlassNavigationRailDefaults.CollapsedTop
    val shape = remember { GlassShape(28.dp) }
    BoxWithConstraints(
        Modifier.systemBarsPadding().imePadding().padding(
            start = GlassNavigationRailDefaults.Margin,
            bottom = GlassNavigationRailDefaults.Margin,
        ),
    ) {
        val height = (maxHeight - 8.dp).coerceAtLeast(0.dp)
        Box(
            Modifier
                .offset { IntOffset(0, (collapsedTop + (8.dp - collapsedTop) * progress.value).roundToPx()) }
                .layout { measurable, _ ->
                    val fraction = progress.value
                    val size =
                        Constraints.fixed(
                            lerp(diameter.roundToPx(), width.roundToPx(), fraction),
                            lerp(diameter.roundToPx(), height.roundToPx(), fraction),
                        )
                    val panel = measurable.measure(size)
                    layout(panel.width, panel.height) { panel.placeRelative(0, 0) }
                }.testTag("tabletPanel")
                .glassPanel(
                    backdrop,
                    shape,
                    material = GlassNavigationRailDefaults.material(),
                    stroke = GlassNavigationRailDefaults.stroke(),
                    shading = false,
                ).clip(shape),
        ) {
            // 收起时保留列表布局和滚动位置，避免重新展开首帧重建整个侧栏。
            Column(
                Modifier
                    .wrapContentSize(Alignment.TopStart, unbounded = true)
                    .size(width, height)
                    .graphicsLayer { alpha = ((progress.value - .48f) / .52f).coerceIn(0f, 1f) }
                    .padding(top = 56.dp)
                    .then(if (expanded) Modifier else Modifier.clearAndSetSemantics {}),
            ) {
                Box(Modifier.padding(horizontal = PanelInset)) { LibrarySearch(browser.search) }
                LibraryContent(study, banks, browser, actions, panel = true)
            }
            IconButton(
                onClick = toggle,
                modifier =
                    Modifier
                        .offset {
                            IntOffset((8.dp * progress.value).roundToPx(), (4.dp * progress.value).roundToPx())
                        }.size(diameter)
                        .semantics { contentDescription = toggleLabel },
            ) {
                MotionSwap(expanded) {
                    Glyph(if (it) MiuixIcons.Symbol.SidebarCollapse else MiuixIcons.Symbol.Sidebar, size = 25.dp)
                }
            }
        }
    }
}

@Composable
private fun LibraryContent(
    study: Study?,
    banks: List<Bank>,
    browser: LibraryState,
    actions: BankActions,
    panel: Boolean,
    modifier: Modifier = Modifier,
) {
    val query =
        browser.search.text
            .toString()
            .trim()
    val names = remember(banks) { banks.associate { it.id to it.name } }
    val groups =
        remember(banks, query) {
            val matches = if (query.isEmpty()) banks else banks.filter { it.name.contains(query, ignoreCase = true) }
            matches.groupBy { it.kind }
        }
    val results = remember(query, banks) { mutableStateListOf<SearchHit>() }
    var done by remember(query, banks) { mutableStateOf(query.isEmpty()) }
    val lists = BankKind.entries.associateWith { rememberLazyListState() }
    val scroll = rememberScrollState()
    LaunchedEffect(query) {
        lists.values.forEach { it.requestScrollToItem(0) }
        scroll.scrollTo(0)
    }
    val listPadding = if (panel) PaddingValues(horizontal = PanelInset, vertical = 8.dp) else PaddingValues(12.dp, 8.dp, 12.dp, 92.dp)
    val section: @Composable (BankKind, Modifier) -> Unit = { kind, listModifier ->
        val entries = groups[kind].orEmpty()
        val sharing = !panel && browser.section == kind
        if (!panel && kind != BankKind.Imported) SectionSummary(kind, entries)
        if (entries.isNotEmpty() || query.isNotEmpty()) {
            val tag =
                when (kind) {
                    BankKind.Imported -> "bankResults"
                    BankKind.Favorite -> "listResults"
                    BankKind.Exam -> "examResults"
                }
            LazyColumn(
                modifier = listModifier.fillMaxWidth().testTag(tag),
                state = lists.getValue(kind),
                contentPadding = listPadding,
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                if (entries.isEmpty() && (kind != BankKind.Imported || (done && results.isEmpty()))) {
                    item { LibraryHint(kind) }
                }
                bankRows(entries, study?.bank?.id, actions, sharing)
                if (kind != BankKind.Imported || study == null) return@LazyColumn
                items(results, key = { it.id }) { hit ->
                    QuestionRow(
                        hit.id,
                        hit.heading,
                        hit.stem,
                        matchDescription(hit.match, hit.detail),
                        names.getValue(hit.bankId),
                        current = study.current.id == hit.id,
                        sharing = sharing,
                    ) { actions.openQuestion(hit.bankId, hit.id) }
                }
                if (!done) {
                    item(key = "nextPage") {
                        val after = results.lastOrNull()?.cursor ?: 0L
                        LaunchedEffect(query, banks, after) {
                            if (after == 0L) delay(110)
                            val page = actions.search(query, after)
                            results.addAll(page)
                            done = page.size < SEARCH_PAGE_SIZE
                        }
                    }
                }
            }
        }
    }
    if (!panel) {
        HorizontalPager(
            state = browser.pager,
            modifier = modifier.fillMaxSize().testTag("librarySections"),
            userScrollEnabled = actions.inLibrary,
            flingBehavior = PagerDefaults.flingBehavior(state = browser.pager, snapAnimationSpec = PagerNavigationSpringSpec),
            overscrollEffect = null,
        ) { page ->
            val semantics = if (page == browser.section.ordinal) Modifier else Modifier.clearAndSetSemantics {}
            Column(Modifier.fillMaxSize().then(semantics)) {
                section(BankKind.entries[page], Modifier)
            }
        }
        return
    }
    BoxWithConstraints(modifier.fillMaxSize()) {
        val open = BankKind.entries.count { browser.expanded.getValue(it).value && (it in groups || query.isNotEmpty()) }
        val share = (maxHeight - SectionHeight * BankKind.entries.size) / open.coerceAtLeast(1)
        // 软键盘压缩侧栏时仍给每组保留一行，通过外层滚动访问其余分组。
        val height = share.coerceAtLeast(88.dp)
        val container = if (height > share) Modifier.verticalScroll(scroll) else Modifier
        Column(Modifier.fillMaxSize().then(container)) {
            for (kind in BankKind.entries) {
                var expanded by browser.expanded.getValue(kind)
                SectionTitle(
                    title = kind.sectionTitle,
                    expanded = expanded,
                    toggle = { expanded = !expanded },
                    actionLabel = kind.addLabel,
                    onAdd = { actions.add(kind) },
                )
                if (expanded) section(kind, Modifier.heightIn(max = height))
            }
        }
    }
}

@Composable
private fun SectionSummary(
    kind: BankKind,
    entries: List<Bank>,
) {
    Row(Modifier.fillMaxWidth().padding(horizontal = 24.dp).padding(bottom = 4.dp), horizontalArrangement = Arrangement.SpaceBetween) {
        val style = MiuixTheme.textStyles.body2
        if (kind == BankKind.Exam) {
            Text(stringResource(Res.string.exam_count, entries.size), color = muted, style = style)
            if (entries.any { it.examFinished }) Text(stringResource(Res.string.exam_score_heading), color = muted, style = style)
        } else {
            Text(stringResource(Res.string.question_list_count, entries.size), color = muted, style = style)
        }
    }
}

private val PanelInset = 10.dp
private val SectionHeight = 48.dp

@Composable
private fun SectionTitle(
    title: String,
    expanded: Boolean,
    toggle: () -> Unit,
    actionLabel: String,
    onAdd: () -> Unit,
) {
    val toggleLabel = stringResource(if (expanded) Res.string.collapse_section else Res.string.expand_section, title)
    val rotation by animateFloatAsState(if (expanded) 90f else 0f, tween(220))
    val style = MiuixTheme.textStyles.body2
    val iconSize = with(LocalDensity.current) { style.fontSize.toDp() }
    Row(Modifier.fillMaxWidth().padding(horizontal = PanelInset), verticalAlignment = Alignment.CenterVertically) {
        Row(
            Modifier
                .weight(1f)
                .heightIn(min = SectionHeight)
                .clickable(
                    interactionSource = null,
                    indication = null,
                    role = Role.Button,
                    onClick = toggle,
                ).semantics {
                    heading()
                    contentDescription = toggleLabel
                }.padding(start = 14.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            Text(title, color = muted, style = style, fontWeight = FontWeight.Medium)
            Box(Modifier.rotate(rotation)) {
                Glyph(MiuixIcons.Symbol.ChevronForward, color = muted, size = iconSize)
            }
        }
        IconButton(onClick = onAdd, modifier = Modifier.size(SectionHeight)) {
            Glyph(MiuixIcons.Symbol.Add, actionLabel, accent, 20.dp)
        }
    }
}

@Composable
private fun LibraryHint(kind: BankKind) {
    val message =
        when (kind) {
            BankKind.Imported -> Res.string.no_banks_or_questions_found
            BankKind.Favorite -> Res.string.no_favorites_found
            BankKind.Exam -> Res.string.no_exams_found
        }
    Text(
        stringResource(message),
        Modifier.padding(horizontal = 14.dp, vertical = 12.dp),
        color = muted,
        style = MiuixTheme.textStyles.body2,
    )
}

private fun LazyListScope.bankRows(
    banks: List<Bank>,
    activeId: Uuid?,
    actions: BankActions,
    sharing: Boolean,
) {
    items(banks, key = { it.id }) { bank ->
        var bounds by remember { mutableStateOf(Rect.Zero) }
        var pressX by remember { mutableStateOf<Float?>(null) }
        val active = bank.id == activeId
        val kind = bank.kind.label
        val scoreDescription =
            if (bank.examFinished) {
                stringResource(Res.string.exam_score_description, bank.size, bank.correctCount)
            } else {
                null
            }
        val selection = animateFloatAsState(if (active) 1f else 0f, GlassMotion.popupMorphBlur())

        val interactions = remember { MutableInteractionSource() }
        StudyCard(
            borderColor = accent,
            borderProgress = selection,
            modifier =
                Modifier
                    .onGloballyPositioned { bounds = it.boundsInWindow() }
                    .semantics {
                        selected = active
                        if (scoreDescription != null) stateDescription = scoreDescription
                    }.pointerInput(Unit) {
                        awaitEachGesture {
                            pressX = awaitFirstDown(requireUnconsumed = false, pass = PointerEventPass.Initial).position.x
                            waitForUpOrCancellation(pass = PointerEventPass.Initial)
                            pressX = null
                        }
                    }.combinedClickable(
                        interactionSource = interactions,
                        indication = null,
                        onClick = { if (bank.size > 0) actions.select(bank.id) },
                        onLongClickLabel = stringResource(Res.string.manage_bank_kind, kind),
                        onLongClick = {
                            val x = pressX?.let { bounds.left + it } ?: bounds.center.x
                            actions.manage(bank, bounds.copy(left = x, right = x))
                        },
                    ).glassPress(interactions),
        ) {
            Row(
                Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 13.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                val titleColor = lerp(ink, accent, selection.value)
                if (bank.isList) Glyph(MiuixIcons.Symbol.Bookmark, color = titleColor, size = 22.dp)
                Text(
                    bank.name,
                    Modifier
                        .weight(1f)
                        .then(if (sharing && active) Modifier.wrapContentWidth(Alignment.Start).shared(bank.id) else Modifier),
                    color = titleColor,
                    style = MiuixTheme.textStyles.body1,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                if (!bank.isExam || bank.examFinished) {
                    val count =
                        if (bank.isExam) {
                            stringResource(Res.string.exam_score, bank.correctCount, bank.size)
                        } else {
                            stringResource(Res.string.bank_question_count, bank.size)
                        }
                    Text(count, color = lerp(muted, accent, selection.value), style = MiuixTheme.textStyles.footnote1)
                }
            }
        }
    }
}
