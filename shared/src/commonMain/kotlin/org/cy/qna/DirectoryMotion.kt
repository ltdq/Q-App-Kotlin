package org.cy.qna

import androidx.collection.LruCache
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.EaseInOutSine
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.tween
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.waitForUpOrCancellation
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.geometry.lerp
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.BlurEffect
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Paint
import androidx.compose.ui.graphics.TileMode
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.layer.drawLayer
import androidx.compose.ui.graphics.rememberGraphicsLayer
import androidx.compose.ui.graphics.withSaveLayer
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.layout.LayoutCoordinates
import androidx.compose.ui.layout.findRootCoordinates
import androidx.compose.ui.layout.layout
import androidx.compose.ui.layout.positionInRoot
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.testTag
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.dp
import androidx.compose.ui.util.lerp
import com.hrm.markdown.parser.MarkdownParser
import com.hrm.markdown.parser.ast.Document
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.launch
import org.jetbrains.compose.resources.stringResource
import top.yukonga.miuix.kmp.anim.folmeSpring
import top.yukonga.miuix.kmp.basic.Text
import top.yukonga.miuix.kmp.glass.GlassTopAppBarDefaults
import top.yukonga.miuix.kmp.theme.MiuixTheme
import kotlin.math.abs
import kotlin.math.roundToInt
import kotlin.uuid.Uuid

internal data class DirectoryEntry(
    val item: Item,
    val bounds: Rect,
    val row: Int,
    val above: Float,
    val visible: Boolean,
    val current: Boolean,
    val query: String,
)

internal class DirectoryMotion(
    private val scope: CoroutineScope,
) {
    // 同一题干在学习页、飞行层和列表中共享解析结果，换题库时整个缓存随之释放。
    private val stems =
        object : LruCache<String, Document>(48) {
            override fun create(key: String): Document = MarkdownParser().parse(key.stemMarkdown())
        }

    fun document(item: Item): Document = checkNotNull(stems[item.question.stem])

    private enum class Phase { Closed, Opening, Open, Closing }

    var session by mutableIntStateOf(0)
        private set
    var buttonBounds = Rect.Zero

    private var phase by mutableStateOf(Phase.Closed)
    val active get() = phase != Phase.Closed
    val opening get() = phase == Phase.Opening
    val show get() = opening || phase == Phase.Open
    val hideLessonCard get() = entry != null || phase == Phase.Open
    var entry by mutableStateOf<DirectoryEntry?>(null)
        private set
    var lesson by mutableStateOf<Pair<Uuid, Rect>?>(null)
    private var listCoordinates: LayoutCoordinates? = null
    var listTop by mutableFloatStateOf(0f)
        private set
    val interceptToggle get() = opening || phase == Phase.Closing || (!show && listCoordinates?.isAttached == true)
    val progress = Animatable(0f)
    private val cards = Animatable(1f)
    val departure get() = 42.dp * (1f - cards.value)
    val sheetReveal get() = EaseInOutSine.transform(1f - cards.value)
    private var hasExplanation by mutableStateOf(false)
    private val optionEnd get() = if (hasExplanation) .84f else 1f
    val explanationAlpha get() = ((cards.value - .62f) / .38f).coerceIn(0f, 1f)

    private suspend fun animateCards(target: Float) {
        val duration = if (hasExplanation) 460 else 380
        cards.animateTo(target, tween((duration * abs(target - cards.value)).roundToInt(), easing = LinearEasing))
    }

    fun choiceAlpha(
        index: Int,
        count: Int,
    ): Float {
        // 整组时长固定，四个选项的起点依次相隔约 75 ms。
        val start = .6f * index / (count - 1)
        return ((cards.value / optionEnd - start) / .4f).coerceIn(0f, 1f)
    }

    fun open(answered: Boolean = hasExplanation) {
        if (show) return
        if (!active) {
            session++
            listCoordinates = null
            hasExplanation = answered
        }
        phase = Phase.Opening
        // 点击时就移动原卡。目录定位完成后，飞行层沿用这一位移。
        scope.launch(start = CoroutineStart.UNDISPATCHED) {
            animateCards(0f)
        }
        entry?.let(::enter)
    }

    // 同一 Animatable 直接接管上一段弹簧，反向时保留速度和帧时间。
    fun enter(target: DirectoryEntry) {
        entry = target
        scope.launch(start = CoroutineStart.UNDISPATCHED) {
            progress.animateTo(1f, folmeSpring(.97f, .43f, .0001f))
            handOff()
        }
    }

    fun positioned(coordinates: LayoutCoordinates) {
        listCoordinates = coordinates
        listTop = coordinates.positionInRoot().y
        if (opening && !progress.isRunning && progress.value == 1f) handOff()
    }

    private fun handOff() {
        // 反向展开时面板还在上移。待列表底边到位，再让真实行接替卡片。
        val list = listCoordinates ?: return
        if (!list.isAttached || list.positionInRoot().y.roundToInt() + list.size.height != list.findRootCoordinates().size.height) return
        phase = Phase.Open
        entry = null
    }

    fun takeOverList() {
        if (!opening || entry == null) return
        phase = Phase.Open
        entry = null
        scope.launch(start = CoroutineStart.UNDISPATCHED) { progress.snapTo(1f) }
    }

    fun dismiss(origin: DirectoryEntry?) {
        if (!show) return
        val selected = origin != null && !origin.current && origin.item.id != entry?.item?.id
        if (!opening || selected) entry = origin
        phase = Phase.Closing
        if (selected) hasExplanation = false
        scope.launch(start = CoroutineStart.UNDISPATCHED) {
            val restore =
                launch(start = CoroutineStart.UNDISPATCHED) {
                    animateCards(1f)
                }
            if (selected) progress.snapTo(1f)
            progress.animateTo(0f, folmeSpring(.98f, .28f, .0002f))
            restore.join()
            if (!show) {
                entry = null
                phase = Phase.Closed
            }
        }
    }

    fun locate(
        item: Item,
        list: LazyListState,
        row: Int,
        current: Boolean,
        query: String,
        margin: Float,
        opening: Boolean,
    ): DirectoryEntry {
        val coordinates =
            listCoordinates?.takeIf { it.isAttached }
                ?: return DirectoryEntry(item, Rect.Zero, row, 0f, false, current, "")
        val info = list.layoutInfo
        val cell = info.visibleItemsInfo.firstOrNull { it.key == item.id }
        val origin = coordinates.positionInRoot()
        val screen = coordinates.findRootCoordinates().size
        val width = coordinates.size.width - margin.roundToInt() * 2f
        val height = cell?.size?.toFloat() ?: margin * 7
        // 弹层入场时仍在上移，目标固定在它停稳后的坐标，退出则取点击时的实际坐标。
        val top = if (opening) (screen.height - coordinates.size.height).toFloat() else origin.y
        val y = top - info.viewportStartOffset + (cell?.offset ?: 0)
        val visible = cell != null && cell.offset + cell.size > 0 && cell.offset < info.viewportEndOffset && y < screen.height
        val start =
            when {
                visible -> Offset(origin.x + margin, y)
                row > list.firstVisibleItemIndex -> Offset(origin.x + margin, screen.height.toFloat())
                else -> Offset(origin.x + margin, -height)
            }
        val above =
            when (row) {
                0 -> 0f
                info.totalItemsCount - 1 -> 1f
                else -> ((cell?.offset ?: 0) / (info.viewportEndOffset - height).coerceAtLeast(1f)).coerceIn(0f, 1f)
            }
        return DirectoryEntry(item, Rect(start, Size(width, height)), row, above, visible, current, query)
    }
}

internal fun Modifier.directoryRow(
    motion: DirectoryMotion,
    row: Int,
): Modifier =
    graphicsLayer {
        val target = motion.entry
        if (target == null || !target.visible) {
            alpha = if (motion.opening || !motion.active) 0f else 1f
            translationY = 0f
        } else if (row == target.row) {
            alpha = 0f
            translationY = 0f
        } else {
            // 上下两组共用一个空隙，首尾卡片只推开有内容的一侧。
            val progress = motion.progress.value.coerceIn(0f, 1f)
            val distance = (target.bounds.height + DirectorySpacing.toPx()) * (1f - progress * progress)
            translationY = distance * (if (row < target.row) target.above else target.above - 1f)
            alpha = (progress * 2f).coerceAtMost(1f)
        }
    }

internal val DirectorySpacing = 10.dp

internal fun Modifier.cardFade(progress: () -> Float): Modifier = graphicsLayer { alpha = progress() }

// 按下和抬起可能横跨落位帧，手势跟随页面生命周期，避免随着飞行层一同消失。
internal fun Modifier.directoryToggle(motion: DirectoryMotion): Modifier =
    pointerInput(motion) {
        awaitEachGesture {
            val down = awaitFirstDown(pass = PointerEventPass.Initial)
            val button = motion.buttonBounds
            if (!motion.interceptToggle || down.position !in button) return@awaitEachGesture
            val closing = !motion.show
            val origin = motion.entry
            down.consume()
            val up = waitForUpOrCancellation(PointerEventPass.Initial) ?: return@awaitEachGesture
            up.consume()
            if (up.position in button) {
                if (closing) motion.open() else motion.dismiss(motion.entry ?: origin)
            }
        }
    }

@Composable
internal fun DirectoryFlight(
    motion: DirectoryMotion,
    insets: PaddingValues,
) {
    val entry = motion.entry ?: return
    val lesson = motion.lesson?.takeIf { it.first == entry.item.id }?.second
    val label = stringResource(entry.item.question.format.label)
    val detail = entry.item.question.matchDescription(entry.query, label)
    val document = motion.document(entry.item)
    val progress = { if (lesson == null) 1f else motion.progress.value.coerceIn(0f, 1f) }
    val layer = rememberGraphicsLayer()
    val density = LocalDensity.current
    val overhang = with(density) { GlassTopAppBarDefaults.ProgressiveBlurOverhang.roundToPx().toFloat() }
    val barBottom = with(density) { insets.calculateTopPadding().roundToPx() } + overhang

    fun overlayStart() = minOf(barBottom, motion.listTop - overhang)

    // 只录制一次，顶栏仍能采样题干，目录的玻璃背景和搜索栏都采不到它。
    StudyCard(
        modifier =
            Modifier
                .drawWithContent {
                    layer.record { this@drawWithContent.drawContent() }
                    clipRect(bottom = overlayStart() + overhang) { drawLayer(layer) }
                }.layout { measurable, constraints ->
                    val from = lesson?.translate(0f, motion.departure.toPx()) ?: entry.bounds
                    val bounds = lerp(from, entry.bounds, progress())
                    val content = measurable.measure(Constraints.fixed(bounds.width.roundToInt(), bounds.height.roundToInt()))
                    layout(constraints.maxWidth, constraints.maxHeight) {
                        val origin = coordinates?.positionInRoot() ?: Offset.Zero
                        content.place((bounds.left - origin.x).roundToInt(), (bounds.top - origin.y).roundToInt())
                    }
                }.clearAndSetSemantics { testTag = "directoryFlight" }
                .graphicsLayer { alpha = if (entry.visible) 1f else 1f - progress() },
        insideMargin = PaddingValues(0.dp),
    ) {
        QuestionTransition(
            lessonWidth = (lesson ?: entry.bounds).width.roundToInt(),
            previewWidth = entry.bounds.width.roundToInt(),
            progress = progress,
            lesson = { QuestionContent(entry.item, compact = false, document = document) },
            preview = { QuestionContent(entry.item, compact = true, current = entry.current, detail = detail, document = document) },
        )
    }
    with(LocalTransitions.current) {
        Spacer(
            Modifier
                .fillMaxSize()
                .renderInSharedTransitionScopeOverlay { true }
                .drawWithCache {
                    // 仅在顶栏下沿渐变交接，避免目录遮罩把同一张卡片截成明暗两段。
                    val top = overlayStart()
                    val band = Rect(0f, top, size.width, top + overhang)
                    val mask = Brush.verticalGradient(listOf(Color.Transparent, Color.Black), top, band.bottom)
                    val paint = Paint()
                    onDrawBehind {
                        clipRect(top = band.bottom) { drawLayer(layer) }
                        clipRect(top = top, bottom = band.bottom) {
                            drawContext.canvas.withSaveLayer(band, paint) {
                                drawLayer(layer)
                                drawRect(mask, blendMode = BlendMode.DstIn)
                            }
                        }
                    }
                },
        )
    }
}

@Composable
private fun QuestionTransition(
    lessonWidth: Int,
    previewWidth: Int,
    progress: () -> Float,
    lesson: @Composable () -> Unit,
    preview: @Composable () -> Unit,
) {
    val styles = MiuixTheme.textStyles
    val ratio = styles.body1.fontSize.value / styles.title3.fontSize.value
    Layout(
        modifier = Modifier.fillMaxSize().clipToBounds(),
        content = {
            Box { lesson() }
            Box { preview() }
        },
    ) { children, constraints ->
        // 两份文本始终使用各自的最终宽度，动画只改变卡片边界和图层，不触发重新断行。
        val full = children[0].measure(Constraints.fixedWidth(lessonWidth))
        val compact = children[1].measure(Constraints.fixedWidth(previewWidth))
        val start = 16.dp.toPx()
        val end = 12.dp.toPx()
        layout(constraints.maxWidth, constraints.maxHeight) {
            val t = progress()
            val previewing = t >= .5f
            val face = if (previewing) compact else full
            val inset = if (previewing) end else start
            val top = lerp(start, end, t)
            val fontScale = lerp(1f, ratio, t) / (if (previewing) ratio else 1f)
            val fit = (constraints.maxWidth - start) / (face.width - start).coerceAtLeast(1f)
            val scale = minOf(fontScale, fit.coerceAtLeast(0f))
            val clarity = (abs(t - .5f) / .24f).coerceAtMost(1f)
            // 在模糊最强处切换排版，避免两套断行叠印。
            face.placeWithLayer(0, 0) {
                transformOrigin = TransformOrigin(0f, 0f)
                scaleX = scale
                scaleY = scale
                translationX = start * (1f - scale)
                translationY = top - inset * scale
                alpha = .38f + .62f * clarity
                val radius = (1f - clarity) * 3.dp.toPx()
                renderEffect = if (radius > .5f) BlurEffect(radius, radius, TileMode.Decal) else null
            }
        }
    }
}

@Composable
internal fun QuestionFace(
    item: Item,
    compact: Boolean,
    document: Document,
    modifier: Modifier = Modifier,
    current: Boolean = false,
    detail: String = "",
    sharedStem: Modifier = Modifier,
    onClick: (() -> Unit)? = null,
) {
    StudyCard(modifier, insideMargin = PaddingValues(0.dp), onClick = onClick) {
        QuestionContent(item, compact, current, detail, sharedStem, document)
    }
}

@Composable
private fun QuestionContent(
    item: Item,
    compact: Boolean,
    current: Boolean = false,
    detail: String = "",
    sharedStem: Modifier = Modifier,
    document: Document,
) {
    val question = item.question
    val styles = MiuixTheme.textStyles
    val label = stringResource(question.format.label)
    val heading = if (question.topic.isBlank()) label else question.topic
    Column(Modifier.fillMaxWidth().padding(top = if (compact) 12.dp else 16.dp, bottom = if (compact) 12.dp else 18.dp)) {
        Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp), verticalAlignment = Alignment.CenterVertically) {
            Text(
                heading,
                Modifier.weight(1f),
                accent,
                style = styles.body2.copy(lineHeight = styles.body2.fontSize * 1.45f),
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            if (!compact && question.topic.isNotBlank()) Text(label, color = muted, style = styles.footnote1)
            if (compact && current) Text(stringResource(Res.string.current_question), color = muted, style = styles.footnote1)
        }
        if (compact) {
            QuestionPreview(question.stem, Modifier.padding(horizontal = 16.dp).padding(top = 6.dp), document)
            if (detail.isNotEmpty()) Box(Modifier.padding(horizontal = 16.dp)) { MatchDetail(detail) }
        } else {
            RichText(
                question.stem,
                Modifier.padding(horizontal = 18.dp).padding(top = 10.dp).then(sharedStem),
                fontSize = styles.title3.fontSize,
                document = document,
            )
        }
    }
}
