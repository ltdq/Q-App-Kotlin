package org.cy.qna

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.text.input.TextFieldLineLimits
import androidx.compose.foundation.text.input.rememberTextFieldState
import androidx.compose.foundation.text.input.setTextAndPlaceCursorAtEnd
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import org.jetbrains.compose.resources.stringResource
import top.yukonga.miuix.kmp.basic.Text
import top.yukonga.miuix.kmp.blur.Backdrop
import top.yukonga.miuix.kmp.glass.GlassDialog
import top.yukonga.miuix.kmp.glass.GlassDialogButton
import top.yukonga.miuix.kmp.glass.GlassDialogButtonRole
import top.yukonga.miuix.kmp.glass.GlassDropdownPreference
import top.yukonga.miuix.kmp.glass.GlassTextField
import top.yukonga.miuix.kmp.glass.GlassTextFieldDefaults
import top.yukonga.miuix.kmp.squircle.squircleSurface
import top.yukonga.miuix.kmp.theme.LocalContentColor
import top.yukonga.miuix.kmp.theme.MiuixTheme
import kotlin.uuid.Uuid

@Composable
internal fun FinishExamDialog(
    show: Boolean,
    study: Study,
    backdrop: Backdrop,
    dismiss: () -> Unit,
    confirm: () -> Unit,
) {
    val answered = study.answeredCount
    GlassDialog(
        show = show,
        onDismissRequest = dismiss,
        backdrop = backdrop,
        title = stringResource(Res.string.finish_exam_title),
        summary = stringResource(Res.string.finish_exam_summary, answered, study.bank.size - answered),
    ) {
        BankButtons(Res.string.confirm_submission, GlassDialogButtonRole.Primary, true, dismiss, confirm)
    }
}

@Composable
internal fun CreateExamDialog(
    show: Boolean,
    banks: List<Bank>,
    active: Bank?,
    backdrop: Backdrop,
    dismiss: () -> Unit,
    create: (String, Uuid, Int) -> Unit,
) {
    GlassDialog(onDismissRequest = dismiss, show = show, backdrop = backdrop, title = stringResource(Res.string.create_exam)) {
        val sources = remember(banks) { banks.filter { it.kind == BankKind.Imported && it.examSize > 0 } }
        if (sources.isEmpty()) {
            Text(stringResource(Res.string.exam_requires_bank), Modifier.fillMaxWidth(), color = muted, textAlign = TextAlign.Center)
            Spacer(Modifier.height(18.dp))
            GlassDialogButton(dismiss, Modifier.fillMaxWidth(), role = GlassDialogButtonRole.Primary) {
                Text(stringResource(Res.string.acknowledge), color = LocalContentColor.current)
            }
            return@GlassDialog
        }
        val focus = LocalFocusManager.current
        var index by rememberSaveable { mutableIntStateOf(sources.indexOfFirst { it.id == active?.id }.coerceAtLeast(0)) }
        val source = sources[index]
        val names = remember(banks) { banks.mapTo(mutableSetOf()) { it.name } }
        val suggested = source.examName(names)
        val name = rememberTextFieldState(suggested)
        var previousSuggestion by rememberSaveable { mutableStateOf(suggested) }
        LaunchedEffect(suggested) {
            if (previousSuggestion != suggested && name.text.toString() == previousSuggestion) {
                name.setTextAndPlaceCursorAtEnd(suggested)
            }
            previousSuggestion = suggested
        }
        val count = key(source.id) { rememberTextFieldState(source.examSize.toString()) }
        val amount = count.text.toString().toIntOrNull() ?: 0
        val valid = amount in 1..source.examSize
        Column {
            Column(
                Modifier.weight(1f, fill = false).verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                GlassDropdownPreference(
                    title = stringResource(Res.string.exam_source),
                    items = remember(sources) { sources.map { it.name } },
                    selectedIndex = index,
                    onSelectedIndexChange = { index = it },
                    onExpandedChange = { if (it) focus.clearFocus() },
                    backdrop = backdrop,
                    insideMargin = PaddingValues(horizontal = 16.dp, vertical = 10.dp),
                    modifier =
                        Modifier
                            .testTag("examSource")
                            .squircleSurface(GlassTextFieldDefaults.textFieldColors().backgroundColor, GlassTextFieldDefaults.CornerRadius),
                )
                GlassTextField(
                    name,
                    Modifier.fillMaxWidth().testTag("examName"),
                    label = stringResource(Res.string.exam_name),
                    lineLimits = TextFieldLineLimits.SingleLine,
                    keyboardOptions = KeyboardOptions(imeAction = ImeAction.Next),
                )
                GlassTextField(
                    count,
                    Modifier.fillMaxWidth().testTag("examCount"),
                    label = stringResource(Res.string.exam_question_count),
                    lineLimits = TextFieldLineLimits.SingleLine,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number, imeAction = ImeAction.Done),
                    onKeyboardAction = { focus.clearFocus() },
                    trailingIcon = {
                        Text(
                            stringResource(Res.string.exam_available_questions, source.examSize),
                            Modifier.padding(end = 16.dp),
                            color = muted,
                            style = MiuixTheme.textStyles.body2,
                        )
                    },
                )
                if (!valid) {
                    Text(
                        stringResource(Res.string.exam_count_hint, source.examSize),
                        Modifier.padding(horizontal = 12.dp),
                        color = MiuixTheme.colorScheme.error,
                        style = MiuixTheme.textStyles.body2,
                    )
                }
            }
            Spacer(Modifier.height(18.dp))
            BankButtons(Res.string.create, GlassDialogButtonRole.Primary, valid && name.text.isNotBlank(), dismiss) {
                create(name.text.toString().trim(), source.id, amount)
            }
        }
    }
}

@Composable
private fun Bank.examName(taken: Set<String>): String {
    val base = stringResource(Res.string.suggested_exam_name, name)
    var candidate = base
    var suffix = 2
    while (candidate in taken) {
        candidate = stringResource(Res.string.numbered_name, base, suffix++)
    }
    return candidate
}
