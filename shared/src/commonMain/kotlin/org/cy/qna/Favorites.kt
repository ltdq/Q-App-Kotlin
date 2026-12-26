package org.cy.qna

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.text.input.TextFieldLineLimits
import androidx.compose.foundation.text.input.TextFieldState
import androidx.compose.foundation.text.input.clearText
import androidx.compose.foundation.text.input.rememberTextFieldState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.mutableStateSetOf
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.state.ToggleableState
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.DpSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.hrm.markdown.parser.ast.Document
import org.jetbrains.compose.resources.stringResource
import top.yukonga.miuix.kmp.basic.ButtonDefaults
import top.yukonga.miuix.kmp.basic.Checkbox
import top.yukonga.miuix.kmp.basic.SearchClearButton
import top.yukonga.miuix.kmp.basic.Text
import top.yukonga.miuix.kmp.basic.TextButton
import top.yukonga.miuix.kmp.blur.Backdrop
import top.yukonga.miuix.kmp.glass.GlassBottomSheet
import top.yukonga.miuix.kmp.glass.GlassDialogButtonRole
import top.yukonga.miuix.kmp.glass.GlassIconButton
import top.yukonga.miuix.kmp.glass.GlassNavigationBarDefaults
import top.yukonga.miuix.kmp.glass.GlassTextField
import top.yukonga.miuix.kmp.icon.MiuixIcons
import top.yukonga.miuix.kmp.icon.symbol.Close1
import top.yukonga.miuix.kmp.icon.symbol.Search
import top.yukonga.miuix.kmp.squircle.squircleSurface
import top.yukonga.miuix.kmp.theme.MiuixTheme
import kotlin.uuid.Uuid

@Composable
internal fun LibrarySearch(
    search: TextFieldState,
    tag: String = "librarySearch",
) {
    val focus = LocalFocusManager.current
    GlassTextField(
        search,
        Modifier.fillMaxWidth().testTag(tag),
        insideMargin = DpSize(12.dp, 11.dp),
        label = stringResource(Res.string.search),
        textStyle = MiuixTheme.textStyles.body1,
        useLabelAsPlaceholder = true,
        lineLimits = TextFieldLineLimits.SingleLine,
        keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
        onKeyboardAction = { focus.clearFocus() },
        leadingIcon = {
            Box(Modifier.padding(start = 14.dp, end = 4.dp)) {
                Glyph(MiuixIcons.Symbol.Search, color = muted, size = 20.dp)
            }
        },
        trailingIcon = {
            if (search.text.isNotEmpty()) {
                SearchClearButton(
                    onClick = { search.clearText() },
                    modifier = Modifier.size(40.dp),
                    contentDescription = stringResource(Res.string.clear_search),
                )
            }
        },
    )
}

@Composable
internal fun QuestionRow(
    id: Uuid,
    heading: String,
    stem: String,
    detail: String,
    source: String,
    current: Boolean = false,
    checked: Boolean? = null,
    sharing: Boolean = false,
    onClick: () -> Unit,
) {
    val action =
        if (checked == null) {
            Modifier.clickable(onClick = onClick)
        } else {
            Modifier.testTag("pick:$id").toggleable(checked, role = Role.Checkbox) { onClick() }
        }
    Row(
        Modifier
            .fillMaxWidth()
            .squircleSurface(if (current) GlassNavigationBarDefaults.indicatorColor() else Color.Transparent, 16.dp)
            .then(action)
            .padding(horizontal = 14.dp, vertical = 10.dp),
        horizontalArrangement = Arrangement.spacedBy(12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Text(
                stringResource(Res.string.question_source, heading, source),
                color = if (current) accent else muted,
                style = MiuixTheme.textStyles.footnote1,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            QuestionPreview(stem, if (sharing && current) Modifier.shared(id) else Modifier)
            MatchDetail(detail)
        }
        if (checked != null) Checkbox(ToggleableState(checked), onClick = null)
    }
}

@Composable
internal fun matchDescription(
    kind: MatchKind?,
    content: String,
): String =
    when (kind) {
        MatchKind.Option -> stringResource(Res.string.option_match, content)
        MatchKind.Answer -> stringResource(Res.string.answer_match, content)
        MatchKind.Analysis -> stringResource(Res.string.analysis_match, content)
        null -> content
    }

@Composable
internal fun Question.matchDescription(
    query: String,
    typeLabel: String,
): String {
    if (query.isEmpty()) return ""
    val ellipsis = stringResource(Res.string.excerpt_ellipsis)
    val (kind, content) = remember(this, query, typeLabel, ellipsis) { matchDetail(query, typeLabel, ellipsis) }
    return matchDescription(kind, content)
}

@Composable
internal fun MatchDetail(text: String) {
    if (text.isNotEmpty()) {
        Text(text, color = muted, style = MiuixTheme.textStyles.body2, maxLines = 2, overflow = TextOverflow.Ellipsis)
    }
}

@Composable
internal fun CreateListSheet(
    show: Boolean,
    study: Study?,
    backdrop: Backdrop,
    dismiss: () -> Unit,
    create: (String, List<Uuid>) -> Unit,
) {
    ListNameDialog(show && study == null, backdrop, dismiss) { create(it, emptyList()) }
    GlassBottomSheet(
        show = show && study != null,
        onDismissRequest = dismiss,
        backdrop = backdrop,
        insideMargin = DpSize.Zero,
        startAction = {
            Text(stringResource(Res.string.create_list), Modifier.padding(start = 24.dp), style = MiuixTheme.textStyles.title3)
        },
        endAction = {
            GlassIconButton(onClick = dismiss, modifier = Modifier.padding(end = 12.dp)) {
                Glyph(MiuixIcons.Symbol.Close1, stringResource(Res.string.close_create_list))
            }
        },
    ) { _ ->
        if (study == null) return@GlassBottomSheet
        val name = rememberTextFieldState()
        val search = rememberTextFieldState()
        val selected = remember { mutableStateSetOf<Uuid>() }
        val query = search.text.toString().trim()
        val labels = QuestionKind.entries.map { stringResource(it.label) }
        val matches =
            remember(study.items, query, labels) {
                if (query.isEmpty()) study.items else study.items.filter { it.question.run { matches(query, labels[format.ordinal]) } }
            }
        val list = rememberLazyListState()
        LaunchedEffect(query) { list.requestScrollToItem(0) }
        Column(
            Modifier
                .fillMaxWidth()
                .fillMaxHeight(.82f)
                .navigationBarsPadding()
                .padding(horizontal = 12.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            GlassTextField(
                name,
                Modifier.fillMaxWidth().testTag("listName"),
                lineLimits = TextFieldLineLimits.SingleLine,
                label = stringResource(Res.string.list_name),
                useLabelAsPlaceholder = true,
            )
            Text(
                stringResource(Res.string.pick_questions),
                Modifier.padding(start = 12.dp, top = 4.dp),
                style = MiuixTheme.textStyles.body2,
                color = muted,
            )
            LibrarySearch(search, "listSearch")
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                val all = matches.isNotEmpty() && selected.size >= matches.size && matches.all { it.id in selected }
                TextButton(
                    if (all) stringResource(Res.string.clear_selection) else stringResource(Res.string.select_all),
                    enabled = matches.isNotEmpty(),
                    onClick = {
                        for (item in matches) {
                            if (all) selected.remove(item.id) else selected.add(item.id)
                        }
                    },
                    insideMargin = PaddingValues(horizontal = 12.dp, vertical = 10.dp),
                    colors = ButtonDefaults.textButtonColors(color = Color.Transparent, textColor = accent),
                )
                Text(
                    stringResource(Res.string.selection_count, selected.size),
                    Modifier.weight(1f),
                    color = muted,
                    style = MiuixTheme.textStyles.body2,
                )
                TextButton(
                    stringResource(Res.string.create),
                    onClick = {
                        create(name.text.toString(), selected.toList())
                        dismiss()
                    },
                    enabled = name.text.isNotBlank(),
                    colors = ButtonDefaults.textButtonColorsPrimary(),
                    insideMargin = PaddingValues(horizontal = 24.dp, vertical = 10.dp),
                )
            }
            LazyColumn(state = list, modifier = Modifier.fillMaxWidth()) {
                if (matches.isEmpty()) item { Text(stringResource(Res.string.no_questions_found), Modifier.padding(14.dp), color = muted) }
                items(matches, key = { it.id }) { item ->
                    val checked = item.id in selected
                    QuestionRow(
                        item.id,
                        item.question.topic.ifBlank { labels[item.question.format.ordinal] },
                        item.question.stem,
                        item.question.matchDescription(query, labels[item.question.format.ordinal]),
                        study.bank.name,
                        checked = checked,
                    ) {
                        if (checked) selected.remove(item.id) else selected.add(item.id)
                    }
                }
            }
        }
    }
}

@Composable
internal fun QuestionPreview(
    stem: String,
    modifier: Modifier,
    document: Document = rememberStemDocument(stem),
) {
    val plain = document.plainText()
    if (plain != null) {
        Text(plain, modifier, ink, style = MiuixTheme.textStyles.body1, maxLines = 2, overflow = TextOverflow.Ellipsis)
    } else {
        RichText(stem, modifier, fontSize = 16.sp, document = document)
    }
}
