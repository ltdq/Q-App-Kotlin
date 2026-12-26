package org.cy.qna

import androidx.compose.foundation.interaction.DragInteraction
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.layout.LazyLayoutCacheWindow
import androidx.compose.foundation.text.input.TextFieldState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.findRootCoordinates
import androidx.compose.ui.layout.layout
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInRoot
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.DpSize
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withContext
import org.jetbrains.compose.resources.stringResource
import top.yukonga.miuix.kmp.basic.CircularProgressIndicator
import top.yukonga.miuix.kmp.basic.Text
import top.yukonga.miuix.kmp.blur.Backdrop
import top.yukonga.miuix.kmp.glass.GlassBottomSheet
import top.yukonga.miuix.kmp.glass.GlassIconButton
import top.yukonga.miuix.kmp.icon.MiuixIcons
import top.yukonga.miuix.kmp.icon.symbol.Close1
import top.yukonga.miuix.kmp.nav.gesture.PredictiveBackHandler
import top.yukonga.miuix.kmp.theme.MiuixTheme
import kotlin.math.roundToInt

internal class DirectoryMatches(
    val query: String,
    val indices: IntArray,
)

internal suspend fun StudyItems.searchDirectory(
    query: String,
    labels: List<String>,
    previous: DirectoryMatches?,
): DirectoryMatches? {
    if (query.isEmpty()) return null
    return withContext(Dispatchers.Default) {
        // 追加关键词时只搜索上一轮命中的题，保留原题序，落位时可按下标二分查找。
        val candidates = previous?.takeIf { query.contains(it.query, ignoreCase = true) }?.indices
        val indices = IntArray(candidates?.size ?: size)
        val matchType = labels.any { it.contains(query, ignoreCase = true) }
        var count = 0
        for (row in indices.indices) {
            ensureActive()
            val index = candidates?.get(row) ?: row
            val question = get(index).question
            val label = if (matchType) labels[question.format.ordinal] else ""
            if (question.matches(query, label)) indices[count++] = index
        }
        DirectoryMatches(query, if (count == indices.size) indices else indices.copyOf(count))
    }
}

@Composable
internal fun Directory(
    study: Study,
    motion: DirectoryMotion,
    backdrop: Backdrop,
    wide: Boolean,
    jump: (Int) -> Unit,
) {
    val focus = LocalFocusManager.current
    val session = motion.session
    val search = remember(session) { TextFieldState() }
    val margin = with(LocalDensity.current) { 12.dp.toPx() }
    val labels = QuestionKind.entries.map { stringResource(it.label) }
    var results by remember(search, study.items, labels) { mutableStateOf<DirectoryMatches?>(null) }
    val query = results?.query.orEmpty()
    val matching = results?.indices
    val count = matching?.size ?: study.items.size
    // 搜索结果使用独立的滚动位置，清空后恢复原列表。
    val contents = remember(session, study.items) { LazyListState(study.position) }
    var preparedUntil by remember(session, study.items) { mutableIntStateOf(contents.firstVisibleItemIndex) }
    val preparing by remember(session, study.items) { derivedStateOf { motion.opening && preparedUntil != Int.MAX_VALUE } }
    var searching by remember(session, study.items) { mutableStateOf(false) }
    val filtered = remember(session) { LazyListState() }
    val list = if (results == null) contents else filtered

    fun locate(
        index: Int,
        opening: Boolean,
    ): DirectoryEntry {
        val item = study.items[index]
        val row = matching?.binarySearch(index) ?: index
        return motion.locate(item, list, row, index == study.position, query, margin, opening)
    }

    fun close(index: Int = study.position) {
        if (!motion.show) return
        motion.dismiss(locate(index, false))
        focus.clearFocus()
        if (index != study.position) jump(index)
    }
    LaunchedEffect(search, study.items, labels) {
        snapshotFlow { if (motion.show) search.text.toString().trim() else null }.collectLatest { text ->
            if (text == null || text == results?.query.orEmpty()) return@collectLatest
            motion.takeOverList()
            searching = true
            try {
                results = study.items.searchDirectory(text, labels, results)
                if (results != null) filtered.requestScrollToItem(0)
            } finally {
                searching = false
            }
        }
    }
    LaunchedEffect(list) {
        list.interactionSource.interactions.collect {
            if (it is DragInteraction.Start) motion.takeOverList()
        }
    }
    LaunchedEffect(session, motion.show) {
        if (!motion.show || motion.entry != null) return@LaunchedEffect
        snapshotFlow { list.layoutInfo.viewportSize.height }.first { it > 0 }
        val cell = list.layoutInfo.visibleItemsInfo.firstOrNull { it.key == study.current.id }
        if (cell != null && cell.index > 0 && search.text.isEmpty()) {
            val inset = (list.layoutInfo.viewportEndOffset - cell.size).coerceAtLeast(0) / 2
            list.scrollToItem(cell.index, -inset)
        }
        motion.enter(locate(study.position, true))
    }
    LaunchedEffect(session, motion.opening) {
        if (!motion.opening) return@LaunchedEffect
        snapshotFlow { list.layoutInfo.viewportSize.height }.first { it > 0 }
        // 面板从底部露出，优先排好当前题，再逐帧填满可见区域。
        while (preparedUntil < count - 1) {
            withFrameNanos { }
            val last = list.layoutInfo.visibleItemsInfo.lastOrNull() ?: break
            if (last.index <= preparedUntil) break
            preparedUntil++
        }
        preparedUntil = Int.MAX_VALUE
    }
    GlassBottomSheet(
        show = motion.show,
        onDismissRequest = { close() },
        // 面板不能抢在下方选项淡出前盖住它。保留 Miuix 的拖动、回弹和退出位移。
        modifier =
            Modifier.layout { measurable, constraints ->
                val panel = measurable.measure(constraints)
                layout(panel.width, panel.height) {
                    val position = coordinates
                    val offset =
                        if (position == null || !motion.active) {
                            0
                        } else {
                            val bottom = position.findRootCoordinates().size.height
                            val limit = bottom - panel.height * motion.sheetReveal
                            (limit - position.positionInRoot().y).roundToInt().coerceAtLeast(0)
                        }
                    panel.place(0, offset)
                }
            },
        // 面板移动时避免整页模糊，落位后恢复玻璃效果，搜索栏仅采样目录。
        backdrop = if (motion.show && !motion.opening) backdrop else null,
        stroke = null,
        progressiveBlur = true,
        scrollOffset = { if (list.firstVisibleItemIndex > 0) 1f else list.firstVisibleItemScrollOffset.toFloat() },
        insideMargin = DpSize.Zero,
        startAction = {
            Text(stringResource(Res.string.question_directory), Modifier.padding(start = 24.dp), style = MiuixTheme.textStyles.title3)
        },
        endAction = {
            GlassIconButton(onClick = { close() }, modifier = Modifier.padding(end = 12.dp)) {
                Glyph(MiuixIcons.Symbol.Close1, stringResource(Res.string.close_directory))
            }
        },
        headerBottomContent = {
            Box(Modifier.fillMaxWidth().padding(horizontal = 12.dp).padding(bottom = 10.dp)) {
                LibrarySearch(search, "directorySearch")
            }
        },
    ) { innerPadding ->
        // 默认返回处理在面板离屏后才回调，提前接收提交才能从可见卡片开始还原。
        PredictiveBackHandler(
            enabled = motion.show,
            onProgress = { events -> events.collect {} },
            onCommit = { close() },
            onCancel = {},
        )
        val body = Modifier.fillMaxWidth().fillMaxHeight(if (wide) .97f else .86f)
        var showLoader by remember { mutableStateOf(false) }
        LaunchedEffect(preparing, searching) {
            showLoader = false
            if (preparing || searching) {
                delay(160)
                showLoader = true
            }
        }
        // 让搜索框与首行的首次测量错开一帧，面板尺寸保持不变。
        var ready by remember { mutableStateOf(false) }
        if (!ready) {
            LaunchedEffect(Unit) { withFrameNanos { ready = true } }
            Spacer(body)
            return@GlassBottomSheet
        }
        Box(body) {
            LazyColumn(
                state = list,
                cacheWindow = DirectoryCacheWindow,
                userScrollEnabled = motion.show,
                modifier =
                    Modifier
                        .fillMaxSize()
                        .onGloballyPositioned(motion::positioned)
                        .navigationBarsPadding()
                        .graphicsLayer { alpha = if (preparing || (searching && showLoader)) 0f else 1f }
                        .testTag("directoryList"),
                contentPadding =
                    PaddingValues(
                        start = 12.dp,
                        end = 12.dp,
                        top = innerPadding.calculateTopPadding() + 2.dp,
                        bottom = 12.dp,
                    ),
                verticalArrangement = Arrangement.spacedBy(DirectorySpacing),
            ) {
                if (count == 0) {
                    item {
                        Text(
                            stringResource(Res.string.no_questions_found),
                            Modifier.padding(16.dp),
                            color = muted,
                        )
                    }
                }
                val limit = if (preparing) preparedUntil else Int.MAX_VALUE
                val partial = limit < count - 1
                items(
                    count = if (partial) limit + 1 else count,
                    key = { row -> study.items[matching?.get(row) ?: row].id },
                ) { row ->
                    val index = matching?.get(row) ?: row
                    val item = study.items[index]
                    QuestionFace(
                        item,
                        compact = true,
                        document = motion.document(item),
                        current = index == study.position,
                        detail = item.question.matchDescription(query, labels[item.question.format.ordinal]),
                        modifier = Modifier.directoryRow(motion, row),
                        onClick = { close(index) },
                    )
                }
                if (partial) {
                    item(key = "unmeasured") { Spacer(Modifier.fillParentMaxHeight()) }
                }
            }
            if (showLoader && (preparing || searching)) {
                CircularProgressIndicator(Modifier.align(Alignment.Center), progress = null)
            }
        }
    }
}

private val DirectoryCacheWindow = LazyLayoutCacheWindow(aheadFraction = .5f, behindFraction = .5f, isNonScrollCachingEnabled = false)
