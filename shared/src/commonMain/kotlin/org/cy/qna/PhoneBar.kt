package org.cy.qna

import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.requiredSize
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.text.TextAutoSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.State
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.layout
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.disabled
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.util.lerp
import org.jetbrains.compose.resources.stringResource
import top.yukonga.miuix.kmp.basic.Button
import top.yukonga.miuix.kmp.basic.ButtonDefaults
import top.yukonga.miuix.kmp.basic.IconButton
import top.yukonga.miuix.kmp.basic.Text
import top.yukonga.miuix.kmp.blur.Backdrop
import top.yukonga.miuix.kmp.glass.GlassFloatingToolbar
import top.yukonga.miuix.kmp.glass.GlassMotion
import top.yukonga.miuix.kmp.glass.GlassNavigationBar
import top.yukonga.miuix.kmp.glass.GlassNavigationBarDefaults
import top.yukonga.miuix.kmp.glass.GlassNavigationItem
import top.yukonga.miuix.kmp.icon.MiuixIcons
import top.yukonga.miuix.kmp.icon.symbol.Add
import top.yukonga.miuix.kmp.icon.symbol.Book
import top.yukonga.miuix.kmp.icon.symbol.ChevronForward
import top.yukonga.miuix.kmp.icon.symbol.Read
import top.yukonga.miuix.kmp.material.GlassShadows
import top.yukonga.miuix.kmp.symbol.toImageVector
import top.yukonga.miuix.kmp.theme.MiuixTheme

private val ExplanationFontSize = 18.sp
private val ExamButtonSize = 48.dp

@Composable
internal fun PhoneBar(
    inLibrary: Boolean,
    study: Study?,
    model: StudyModel,
    backdrop: Backdrop,
    available: Dp,
    confirming: Boolean,
    onSelect: (Int) -> Unit,
    addLabel: String,
    onAdd: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val studyLabel = stringResource(Res.string.study)
    val bankLabel = stringResource(Res.string.bank)
    val tabs =
        remember(studyLabel, bankLabel) {
            listOf(
                GlassNavigationItem(MiuixIcons.Symbol.Read.toImageVector(), studyLabel, studyLabel),
                GlassNavigationItem(MiuixIcons.Symbol.Book.toImageVector(), bankLabel, bankLabel),
            )
        }
    val destination = if (inLibrary) 1f else 0f
    val progress = animateFloatAsState(destination, GlassMotion.springOf(.8f, .24f), visibilityThreshold = .001f)
    val density = LocalDensity.current
    val height = if (density.fontScale >= 1.6f) 62.dp else 56.dp
    val actionWidth =
        if (study?.bank?.isExam == true && !study.examFinished) {
            // 以总题数预留进度宽度，翻过整十、整百题时箭头不移动。
            val sample = stringResource(Res.string.exam_progress, study.bank.size, study.bank.size)
            val measurer = rememberTextMeasurer()
            val style = MiuixTheme.textStyles.button
            val width = remember(measurer, sample, style) { measurer.measure(sample, style).size.width }
            with(density) { width.toDp() + ExamButtonSize + 36.dp }
        } else {
            with(density) { ExplanationFontSize.toDp() * 4 + 40.dp }
        }
    val maxActionWidth = (available - 148.dp).coerceIn(132.dp, 224.dp)
    val controlsWidth by animateDpAsState(
        actionWidth.coerceIn(132.dp, maxActionWidth),
        GlassMotion.barExpand(),
    )
    Row(
        modifier
            .widthIn(max = 460.dp)
            .fillMaxWidth()
            .navigationBarsPadding()
            .padding(horizontal = 12.dp, vertical = 10.dp),
        horizontalArrangement = Arrangement.spacedBy(GlassNavigationBarDefaults.ActionSpacing),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        GlassNavigationBar(
            items = tabs,
            selectedIndex = if (inLibrary) 1 else 0,
            onSelect = onSelect,
            backdrop = backdrop,
            defaultWindowInsetsPadding = false,
            height = height,
            modifier =
                Modifier
                    .weight(1f)
                    .height(height)
                    .testTag("phoneNavigation"),
        )
        GlassFloatingToolbar(
            modifier =
                Modifier
                    .height(height)
                    .layout { measurable, constraints ->
                        val width = lerp(controlsWidth.roundToPx(), height.roundToPx(), progress.value)
                        val surface = measurable.measure(constraints.copy(minWidth = width, maxWidth = width))
                        layout(width, surface.height) { surface.placeRelative(0, 0) }
                    }.testTag("phoneActions"),
            backdrop = backdrop,
            shadow = GlassShadows.Float,
            outSidePadding = PaddingValues(0.dp),
        ) {
            Box(Modifier.fillMaxSize().clip(CircleShape), contentAlignment = Alignment.Center) {
                val showAdd by remember { derivedStateOf { progress.value > .5f } }
                if (showAdd) {
                    IconButton(
                        onClick = onAdd,
                        modifier = Modifier.requiredSize(height).reveal(progress, true, inLibrary),
                        enabled = inLibrary,
                    ) {
                        Glyph(MiuixIcons.Symbol.Add, addLabel, accent, 28.dp)
                    }
                } else {
                    LessonActions(
                        study,
                        model,
                        Modifier.requiredSize(controlsWidth, height).reveal(progress, false, inLibrary),
                        compact = true,
                        active = !inLibrary && !confirming,
                    )
                }
            }
        }
    }
}

private fun Modifier.reveal(
    progress: State<Float>,
    add: Boolean,
    inLibrary: Boolean,
): Modifier =
    then(if (add == inLibrary) Modifier else Modifier.clearAndSetSemantics {}).graphicsLayer {
        val fraction = if (add) progress.value else 1f - progress.value
        alpha = ((fraction - .5f) * 2f).coerceIn(0f, 1f)
        scaleX = .7f + .3f * (2f * fraction - 1f)
        scaleY = scaleX
    }

@Composable
internal fun LessonActions(
    study: Study?,
    model: StudyModel,
    modifier: Modifier = Modifier,
    compact: Boolean = false,
    active: Boolean = true,
) {
    if (study != null && study.bank.isExam && !study.examFinished) {
        ExamActions(study, model, modifier, active, compact)
        return
    }
    if (study?.examFinished == true) {
        Box(modifier.padding(horizontal = 12.dp, vertical = 10.dp), contentAlignment = Alignment.Center) {
            Text(
                stringResource(Res.string.exam_progress, study.position + 1, study.bank.size),
                style = MiuixTheme.textStyles.body2,
                maxLines = 1,
            )
        }
        return
    }
    Button(
        modifier = modifier,
        enabled = active && study != null,
        insideMargin = PaddingValues(horizontal = if (compact) 0.dp else 18.dp, vertical = 10.dp),
        onClick = {
            if (study != null) {
                if (study.answer == null) model.preview(study.current.id) else model.focus(study.position)
            }
        },
        colors = ButtonDefaults.buttonColors(color = Color.Transparent, disabledColor = Color.Transparent),
    ) {
        MotionSwap(study?.answer != null) { shown ->
            Text(
                stringResource(if (shown) Res.string.collapse_explanation else Res.string.show_explanation),
                color = if (study != null) ink else MiuixTheme.colorScheme.disabledOnSurface,
                style = MiuixTheme.textStyles.button,
                maxLines = 1,
                fontSize = ExplanationFontSize,
                fontWeight = FontWeight.Medium,
            )
        }
    }
}

@Composable
private fun ExamActions(
    study: Study,
    model: StudyModel,
    modifier: Modifier,
    active: Boolean,
    compact: Boolean,
) {
    val next = study.answer != null
    Row(
        modifier.height(56.dp).padding(start = 16.dp, end = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            stringResource(Res.string.exam_progress, study.position + 1, study.bank.size),
            Modifier.weight(1f, fill = compact).padding(end = 4.dp),
            textAlign = TextAlign.Center,
            autoSize = if (compact) TextAutoSize.StepBased(12.sp, MiuixTheme.textStyles.button.fontSize, 1.sp) else null,
            style = MiuixTheme.textStyles.button,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
        IconButton(
            onClick = {
                if (next) model.turnPage(true, study.current.id) else model.skip(study.current.id)
            },
            enabled = active,
            modifier = Modifier.size(ExamButtonSize).semantics(mergeDescendants = true) { if (!active) disabled() },
        ) {
            Glyph(
                MiuixIcons.Symbol.ChevronForward,
                stringResource(if (next) Res.string.next_question else Res.string.skip_question),
                if (active) accent else MiuixTheme.colorScheme.disabledOnSurface,
            )
        }
    }
}
