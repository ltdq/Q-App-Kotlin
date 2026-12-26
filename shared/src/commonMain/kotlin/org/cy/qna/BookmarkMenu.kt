package org.cy.qna

import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.text.input.TextFieldLineLimits
import androidx.compose.foundation.text.input.rememberTextFieldState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import org.jetbrains.compose.resources.stringResource
import top.yukonga.miuix.kmp.basic.DropdownEntry
import top.yukonga.miuix.kmp.basic.DropdownItem
import top.yukonga.miuix.kmp.blur.Backdrop
import top.yukonga.miuix.kmp.glass.GlassDialog
import top.yukonga.miuix.kmp.glass.GlassDialogButtonRole
import top.yukonga.miuix.kmp.glass.GlassIconButton
import top.yukonga.miuix.kmp.glass.GlassIconDropdownMenu
import top.yukonga.miuix.kmp.glass.GlassPopupAnchor
import top.yukonga.miuix.kmp.glass.GlassTextField
import top.yukonga.miuix.kmp.glass.GlassTopAppBarDefaults
import top.yukonga.miuix.kmp.glass.glassPopupAnchor
import top.yukonga.miuix.kmp.glass.glassPopupAnchorContent
import top.yukonga.miuix.kmp.icon.MiuixIcons
import top.yukonga.miuix.kmp.icon.symbol.Bookmark
import top.yukonga.miuix.kmp.icon.symbol.BookmarkFill
import top.yukonga.miuix.kmp.symbol.Symbol

@Composable
internal fun BookmarkButton(
    saved: Boolean,
    anchor: GlassPopupAnchor,
    scrolled: Boolean,
    onClick: () -> Unit,
) {
    GlassIconButton(
        onClick = onClick,
        modifier = Modifier.glassPopupAnchor(anchor, cornerRadius = GlassTopAppBarDefaults.ButtonSize / 2, floating = scrolled),
    ) {
        MotionSwap(saved) { selected ->
            Symbol(
                if (selected) MiuixIcons.Symbol.BookmarkFill else MiuixIcons.Symbol.Bookmark,
                stringResource(if (selected) Res.string.manage_bookmarks else Res.string.bookmark_question),
                Modifier.size(23.dp).glassPopupAnchorContent(anchor),
                tint = if (selected) accent else ink,
            )
        }
    }
}

@Composable
internal fun BoxScope.BookmarkMenu(
    show: Boolean,
    anchor: GlassPopupAnchor,
    study: Study,
    model: StudyModel,
    backdrop: Backdrop,
    dismiss: () -> Unit,
) {
    var creating by remember { mutableStateOf(false) }
    val existing = stringResource(Res.string.existing_lists)
    val newList = stringResource(Res.string.new_list)
    val entries =
        remember(study.banks, study.current.listIds, existing, newList) {
            val children =
                study.banks.filter { it.isList }.map { bank ->
                    DropdownItem(text = bank.name, selected = bank.id in study.current.listIds, onClick = { model.toggleList(bank.id) })
                }
            listOf(
                DropdownEntry(
                    listOf(
                        DropdownItem(text = existing, enabled = children.isNotEmpty(), children = children),
                        DropdownItem(text = newList, onClick = { creating = true }),
                    ),
                ),
            )
        }
    GlassIconDropdownMenu(
        show = show,
        onDismissRequest = dismiss,
        anchor = anchor,
        anchorContent = {
            if (study.current.saved) {
                Glyph(MiuixIcons.Symbol.BookmarkFill, color = accent)
            } else {
                Glyph(MiuixIcons.Symbol.Bookmark)
            }
        },
        entries = entries,
        backdrop = backdrop,
        collapseOnSelection = true,
    )
    val close = { creating = false }
    ListNameDialog(creating, backdrop, close) { model.createList(it, listOf(study.current.id)) }
}

@Composable
internal fun ListNameDialog(
    show: Boolean,
    backdrop: Backdrop,
    close: () -> Unit,
    create: (String) -> Unit,
) {
    GlassDialog(onDismissRequest = close, show = show, backdrop = backdrop, title = stringResource(Res.string.new_list)) {
        val name = rememberTextFieldState()
        GlassTextField(
            name,
            Modifier.fillMaxWidth().testTag("newListName"),
            lineLimits = TextFieldLineLimits.SingleLine,
            label = stringResource(Res.string.list_name),
            useLabelAsPlaceholder = true,
        )
        Spacer(Modifier.height(18.dp))
        BankButtons(Res.string.create, GlassDialogButtonRole.Primary, name.text.isNotBlank(), close) {
            create(name.text.toString())
        }
    }
}
