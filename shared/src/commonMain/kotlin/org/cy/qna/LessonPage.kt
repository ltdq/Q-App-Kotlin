package org.cy.qna

import androidx.compose.animation.core.Animatable
import androidx.compose.foundation.ScrollState
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.pager.PagerState
import androidx.compose.foundation.relocation.BringIntoViewRequester
import androidx.compose.foundation.relocation.bringIntoViewRequester
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.State
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.layout.boundsInRoot
import androidx.compose.ui.layout.layout
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInRoot
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.CustomAccessibilityAction
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.customActions
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.offset
import androidx.compose.ui.unit.toSize
import org.jetbrains.compose.resources.stringResource
import top.yukonga.miuix.kmp.basic.BasicComponent
import top.yukonga.miuix.kmp.basic.Checkbox
import top.yukonga.miuix.kmp.basic.HorizontalDivider
import top.yukonga.miuix.kmp.basic.MiuixScrollBehavior
import top.yukonga.miuix.kmp.basic.Scaffold
import top.yukonga.miuix.kmp.basic.ScrollBehavior
import top.yukonga.miuix.kmp.basic.Text
import top.yukonga.miuix.kmp.basic.TextButton
import top.yukonga.miuix.kmp.blur.layerBackdrop
import top.yukonga.miuix.kmp.blur.rememberLayerBackdrop
import top.yukonga.miuix.kmp.glass.GlassIconButton
import top.yukonga.miuix.kmp.glass.GlassMotion
import top.yukonga.miuix.kmp.glass.GlassPopupAnchor
import top.yukonga.miuix.kmp.glass.GlassTopAppBar
import top.yukonga.miuix.kmp.glass.GlassTopAppBarDefaults
import top.yukonga.miuix.kmp.icon.MiuixIcons
import top.yukonga.miuix.kmp.icon.symbol.GridView
import top.yukonga.miuix.kmp.icon.symbol.Send
import top.yukonga.miuix.kmp.theme.MiuixTheme
import top.yukonga.miuix.kmp.utils.overScrollVertical

@Composable
internal fun LessonPage(
    study: Study,
    model: StudyModel,
    rail: RailPosition?,
    inLibrary: Boolean,
    directory: DirectoryMotion,
    bookmarkAnchor: GlassPopupAnchor,
    showBookmarks: () -> Unit,
    confirming: State<Float>?,
    confirmCorrect: (Int) -> Unit,
    finish: () -> Unit,
) {
    val backdrop = rememberLayerBackdrop()
    val scroll = MiuixScrollBehavior()
    val list = key(study.current.id) { rememberScrollState() }
    val floating by remember(list, directory) { derivedStateOf { list.canScrollBackward || directory.active } }
    val takingExam = study.bank.isExam && !study.examFinished
    LaunchedEffect(study.current.id) {
        scroll.state.heightOffset = 0f
    }
    Scaffold(
        topBar = {
            GlassTopAppBar(
                title = "",
                expandable = false,
                isContentScrolled = floating,
                progressiveBlur = true,
                scrollBehavior = scroll,
                backdrop = backdrop,
                navigationIcon = {
                    Text(
                        study.bank.name,
                        Modifier
                            .layout { measurable, constraints ->
                                val button = GlassTopAppBarDefaults.ButtonSize
                                val start = 12.dp.roundToPx() + (rail?.titleOffset ?: 0)
                                val text = measurable.measure(constraints.offset(horizontal = -start))
                                val height = button.roundToPx()
                                layout(start + text.width, height) { text.placeRelative(start, height / 2 - text.height / 2) }
                            }.widthIn(max = if (rail != null) 480.dp else 180.dp)
                            .then(if (rail != null) Modifier else Modifier.shared(study.bank.id)),
                        style = MiuixTheme.textStyles.title3,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                },
                actions = {
                    BookmarkButton(study.current.saved, bookmarkAnchor, floating, showBookmarks)
                    Spacer(Modifier.width(8.dp))
                    if (takingExam) {
                        GlassIconButton(onClick = { if (confirming == null) finish() }) {
                            Glyph(MiuixIcons.Symbol.Send, stringResource(Res.string.submit_exam))
                        }
                    } else {
                        GlassIconButton(
                            onClick = { directory.open(study.examFinished || study.answer != null) },
                            modifier = Modifier.onGloballyPositioned { directory.buttonBounds = it.boundsInRoot() },
                        ) {
                            Glyph(MiuixIcons.Symbol.GridView, stringResource(Res.string.question_directory), size = 26.dp)
                        }
                    }
                },
            )
        },
    ) { insets ->
        Box(Modifier.fillMaxSize().layerBackdrop(backdrop), contentAlignment = Alignment.TopCenter) {
            val canTurn = !inLibrary && !directory.active && confirming == null
            val gestures = if (canTurn) Modifier.questionNavigation(study, model) else Modifier
            SwipePages(
                study = study,
                model = model,
                enabled = canTurn,
                modifier =
                    Modifier
                        .fillMaxSize()
                        .graphicsLayer()
                        .testTag("lessonBody")
                        .then(gestures),
            ) { page, active, pager ->
                LessonQuestion(
                    page = page,
                    active = active,
                    pager = pager,
                    pageScroll = if (active) list else rememberScrollState(),
                    confirmation = if (active) confirming else null,
                    sharedStem = if (active) Modifier.shared(study.current.id) else Modifier,
                    insets = insets,
                    rail = rail,
                    scroll = scroll,
                    directory = directory,
                    model = model,
                    confirmCorrect = confirmCorrect,
                )
            }
            DirectoryFlight(directory, insets)
        }
    }
}

@Composable
private fun LessonQuestion(
    page: Study,
    active: Boolean,
    pager: PagerState,
    pageScroll: ScrollState,
    confirmation: State<Float>?,
    sharedStem: Modifier,
    insets: PaddingValues,
    rail: RailPosition?,
    scroll: ScrollBehavior,
    directory: DirectoryMotion,
    model: StudyModel,
    confirmCorrect: (Int) -> Unit,
) {
    val answer = page.answer ?: if (page.examFinished) 0 else null
    val skipped = page.bank.isExam && page.answer == 0
    val question = page.current.question
    val explanation = if (confirmation == null) answer else null
    // 考试确认结束时直接接续已显示的边框，避免随解析再次淡入。
    val reveal = remember(confirmation != null) { Animatable(if (explanation == null) 0f else 1f) }
    var displayedAnswer by remember { mutableStateOf(explanation) }
    val hidden = active && directory.hideLessonCard
    val openedSkipped = remember { skipped }
    LaunchedEffect(explanation) {
        if (explanation != null) displayedAnswer = explanation
        reveal.animateTo(if (explanation != null) 1f else 0f, GlassMotion.popupMorphBlur())
        if (explanation == null) displayedAnswer = null
    }
    Column(
        Modifier
            .fillMaxSize()
            .lessonBody(rail)
            .then(if (!active || directory.active) Modifier.clearAndSetSemantics {} else Modifier)
            .background(MiuixTheme.colorScheme.surface)
            .overScrollVertical(onOffsetChanged = { scroll.state.overscrollOffset = it })
            .nestedScroll(scroll.nestedScrollConnection)
            .verticalScroll(pageScroll, overscrollEffect = null, enabled = active && !directory.active)
            .layout { measurable, constraints ->
                val child = measurable.measure(constraints)
                // 收起讲解时保留已滚过的距离，用户向上滚动后再释放尾部空间。
                val offset = if (displayedAnswer == null && question.type == CHOICE) pageScroll.value else 0
                val height = maxOf(child.height, constraints.minHeight + offset)
                layout(child.width, height) { child.place(0, 0) }
            }.padding(top = insets.calculateTopPadding() + 8.dp, bottom = insets.calculateBottomPadding() + 96.dp)
            .padding(horizontal = 12.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        QuestionFace(
            page.current,
            compact = false,
            document = directory.document(page.current),
            modifier =
                Modifier
                    .onGloballyPositioned {
                        if (active) {
                            directory.lesson = page.current.id to Rect(it.positionInRoot(), it.size.toSize())
                        }
                    }.graphicsLayer {
                        alpha = if (hidden) 0f else 1f
                        translationY = if (active && !hidden) directory.departure.toPx() else 0f
                    }.then(if (active) Modifier.testTag("lessonCard") else Modifier),
            sharedStem = sharedStem,
        )
        if (question.type == CHOICE) {
            val multiple = question.format == QuestionKind.Multiple
            val takingExam = page.bank.isExam && !page.examFinished
            val interactive = active && confirmation == null && !directory.active && !pager.isScrollInProgress
            val showConfirm = multiple && answer == null
            val count = question.options.size + if (showConfirm) 1 else 0
            // 收起讲解时保留上一轮的边框，选择状态仍以当前答案为准。
            val feedback = confirmation ?: reveal.asState()
            question.options.forEachIndexed { index, option ->
                Choice(
                    index,
                    option,
                    chosen = (answer ?: page.draft).includes(index),
                    result = answer ?: displayedAnswer,
                    progress = feedback,
                    confirming = confirmation != null,
                    multiple = multiple,
                    enabled = answer == null,
                    modifier = Modifier.cardFade { directory.choiceAlpha(index, count) },
                ) {
                    if (interactive) {
                        if (takingExam && !multiple && option.correct) confirmCorrect(1 shl index)
                        model.respond(index, page.current.id)
                    }
                }
            }
            if (showConfirm) {
                TextButton(
                    text = stringResource(Res.string.confirm_choices),
                    onClick = {
                        if (interactive) {
                            if (takingExam && page.draft == question.correctMask) confirmCorrect(page.draft)
                            model.confirmChoices(page.current.id)
                        }
                    },
                    enabled = page.draft != 0,
                    modifier = Modifier.fillMaxWidth().cardFade { directory.choiceAlpha(count - 1, count) },
                )
            }
        }
        displayedAnswer?.let { value ->
            val revealAnswer =
                if (skipped && !openedSkipped) {
                    // 选项可能占满几屏，点“不会”后把解析开头移到悬浮菜单上方。
                    val start = remember { BringIntoViewRequester() }
                    val density = LocalDensity.current
                    LaunchedEffect(start) {
                        start.bringIntoView(Rect(0f, 0f, 1f, with(density) { 280.dp.toPx() }))
                    }
                    Modifier.bringIntoViewRequester(start)
                } else {
                    Modifier
                }
            Explanation(question, value, skipped, revealAnswer.cardFade { reveal.value * directory.explanationAlpha })
        }
    }
}

@Composable
private fun Modifier.questionNavigation(
    study: Study,
    model: StudyModel,
): Modifier {
    val id = study.current.id
    val previous = stringResource(Res.string.previous_question)
    val next = stringResource(Res.string.next_question)
    return semantics {
        customActions =
            buildList {
                if (study.turnPage(false) !== study) {
                    add(
                        CustomAccessibilityAction(previous) {
                            model.turnPage(false, id)
                            true
                        },
                    )
                }
                if (study.turnPage(true) !== study) {
                    add(
                        CustomAccessibilityAction(next) {
                            model.turnPage(true, id)
                            true
                        },
                    )
                }
            }
    }
}

// 翻页使用整个窗口宽度，只有正文在侧栏右侧的可用区域内居中。
private fun Modifier.lessonBody(rail: RailPosition?): Modifier =
    layout { measurable, constraints ->
        val maxWidth = 820.dp.roundToPx()
        val fits = constraints.maxWidth - (rail?.width ?: 0) >= maxWidth
        val width = if (fits) maxWidth else minOf(maxWidth, constraints.maxWidth - (rail?.inset ?: 0))
        val body = measurable.measure(Constraints.fixed(width, constraints.maxHeight))
        layout(constraints.maxWidth, body.height) {
            val x = (constraints.maxWidth + (rail?.inset ?: 0) - width) / 2
            if (rail == null) body.placeRelative(x, 0) else body.placeRelativeWithLayer(x, 0)
        }
    }

@Composable
private fun Choice(
    index: Int,
    option: Option,
    chosen: Boolean,
    result: Int?,
    progress: State<Float>,
    confirming: Boolean,
    multiple: Boolean,
    enabled: Boolean,
    modifier: Modifier,
    click: () -> Unit,
) {
    val right = result != null && option.correct
    val wrong = result != null && result.includes(index) && !option.correct
    // 色板中 On Primary 和 On Error 色块的描边取各自的配对色。
    val border =
        when {
            right -> MiuixTheme.colorScheme.primary
            wrong -> MiuixTheme.colorScheme.error
            else -> Color.Unspecified
        }
    val description =
        when {
            right -> stringResource(if (confirming) Res.string.correct_feedback else Res.string.correct_option)
            wrong -> stringResource(Res.string.selected_option)
            else -> null
        }
    StudyCard(
        modifier = if (right && confirming) modifier.testTag("correctFeedback") else modifier,
        borderColor = border,
        borderProgress = progress,
    ) {
        BasicComponent(
            modifier =
                Modifier.testTag("choice:$index").heightIn(min = 64.dp).semantics(mergeDescendants = true) {
                    role = if (multiple) Role.Checkbox else Role.RadioButton
                    if (!multiple) selected = chosen
                    if (!enabled && description != null) stateDescription = description
                },
            onClick = if (enabled) click else null,
            startAction = {
                Text(
                    stringResource(Res.string.option_letters)[index].toString(),
                    Modifier.width(22.dp),
                    muted,
                    style = MiuixTheme.textStyles.body1,
                )
            },
            endActions = if (multiple) ({ Checkbox(checked = chosen, onCheckedChange = null) }) else null,
        ) {
            RichText(option.text)
        }
    }
}

@Composable
private fun Explanation(
    question: Question,
    answer: Int,
    skipped: Boolean,
    modifier: Modifier,
) {
    StudyCard(
        modifier = modifier.testTag("explanation"),
        insideMargin = PaddingValues(18.dp),
    ) {
        val answers = question.answers
        if (answers == null) {
            ChoiceFeedback(question, answer, skipped)
        } else {
            answers.direct?.let { AnswerSection(stringResource(Res.string.direct_answer), it) }
            answers.full?.let {
                if (answers.direct != null) Spacer(Modifier.height(16.dp))
                AnswerSection(
                    stringResource(if (question.format == QuestionKind.Proof) Res.string.full_proof else Res.string.full_answer),
                    it,
                )
            }
        }
        if (question.analysis.isNotBlank()) {
            HorizontalDivider(Modifier.padding(vertical = 14.dp))
            AnswerSection(stringResource(Res.string.analysis_heading), question.analysis)
        }
    }
}

@Composable
private fun ChoiceFeedback(
    question: Question,
    answer: Int,
    skipped: Boolean,
) {
    val expected = question.correctMask
    val shown = answer or expected
    // 表格、代码围栏和独立公式需要保留块首，不能和反馈文字拼在同一行。
    val blocks =
        question.options.indices.any { index ->
            val text = question.options[index].text
            shown.includes(index) && ('\n' in text || text.startsWith("$$"))
        }
    if (blocks) {
        if (answer != 0 && answer != expected) {
            AnswerSection(stringResource(Res.string.selected_option), question.choiceText(answer, "\n\n"))
            Spacer(Modifier.height(16.dp))
        }
        val label =
            when {
                skipped -> Res.string.skipped_answer_heading
                answer == expected -> Res.string.correct_feedback
                else -> Res.string.correct_option
            }
        AnswerSection(stringResource(label), question.choiceText(expected, "\n\n"))
        return
    }
    val correct = question.choiceText(expected)
    val title =
        when (answer) {
            0 -> stringResource(if (skipped) Res.string.answer_skipped else Res.string.answer_only, correct)
            expected -> stringResource(Res.string.answer_correct, correct)
            else -> stringResource(Res.string.answer_wrong, question.choiceText(answer), correct)
        }
    RichText(title, weight = FontWeight.Medium)
}

@Composable
private fun AnswerSection(
    title: String,
    content: String,
) {
    Text(title, color = accent, style = MiuixTheme.textStyles.body2, fontWeight = FontWeight.Medium)
    Spacer(Modifier.height(6.dp))
    RichText(content, Modifier.fillMaxWidth(), selectable = true)
}
