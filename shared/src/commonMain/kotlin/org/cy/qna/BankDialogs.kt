package org.cy.qna

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.displayCutout
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.systemBars
import androidx.compose.foundation.layout.union
import androidx.compose.foundation.text.input.TextFieldLineLimits
import androidx.compose.foundation.text.input.rememberTextFieldState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.key
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import org.jetbrains.compose.resources.StringResource
import org.jetbrains.compose.resources.stringResource
import top.yukonga.miuix.kmp.basic.Text
import top.yukonga.miuix.kmp.blur.Backdrop
import top.yukonga.miuix.kmp.glass.GlassDialog
import top.yukonga.miuix.kmp.glass.GlassDialogButton
import top.yukonga.miuix.kmp.glass.GlassDialogButtonRole
import top.yukonga.miuix.kmp.glass.GlassPopup
import top.yukonga.miuix.kmp.glass.GlassPopupDefaults
import top.yukonga.miuix.kmp.glass.GlassPopupItem
import top.yukonga.miuix.kmp.glass.GlassPopupSizing
import top.yukonga.miuix.kmp.glass.GlassTextField
import top.yukonga.miuix.kmp.icon.MiuixIcons
import top.yukonga.miuix.kmp.icon.symbol.Delete
import top.yukonga.miuix.kmp.icon.symbol.Download
import top.yukonga.miuix.kmp.icon.symbol.Rename
import top.yukonga.miuix.kmp.symbol.toImageVector
import top.yukonga.miuix.kmp.theme.LocalContentColor
import top.yukonga.miuix.kmp.theme.MiuixTheme

internal enum class BankMenu { Hidden, Actions, Rename, Remove }

@Composable
internal fun BoxScope.BankDialogs(
    menu: BankMenu,
    target: Bank?,
    anchor: Rect,
    backdrop: Backdrop,
    model: StudyModel,
    onExport: (Bank) -> Unit,
    show: (BankMenu) -> Unit,
) {
    val dismiss = { show(BankMenu.Hidden) }
    val kind = target?.kind?.label.orEmpty()
    val density = LocalDensity.current
    val gap = with(density) { 8.dp.toPx() }
    // GlassPopup 向下从 top 展开，向上从 bottom 展开，两条起边都放在条目外。
    val edges = anchor.copy(top = anchor.bottom + gap, bottom = anchor.top - gap)
    val safe = WindowInsets.systemBars.union(WindowInsets.displayCutout)
    val above = edges.bottom - safe.getTop(density)
    val below = LocalWindowInfo.current.containerSize.height - safe.getBottom(density) - edges.top
    val available = with(density) { maxOf(above, below).toDp() } - GlassPopupDefaults.SafeMargin
    // 首次长按前就挂载弹窗，让内置弹簧从关闭状态开始。
    GlassPopup(
        show = menu == BankMenu.Actions,
        onDismissRequest = { if (menu == BankMenu.Actions) dismiss() },
        anchorBounds = edges,
        sizing = GlassPopupSizing(maxHeight = available.coerceIn(0.dp, GlassPopupDefaults.MaxHeight)),
        backdrop = backdrop,
        horizontalAlignment = if (LocalLayoutDirection.current == LayoutDirection.Ltr) Alignment.Start else Alignment.End,
    ) {
        if (target == null) return@GlassPopup
        GlassPopupItem(
            text = stringResource(Res.string.rename),
            icon = remember { MiuixIcons.Symbol.Rename.toImageVector() },
            onClick = { show(BankMenu.Rename) },
        )
        if (!target.isExam) {
            GlassPopupItem(
                text = stringResource(Res.string.export_kind, kind),
                enabled = target.size > 0,
                icon = remember { MiuixIcons.Symbol.Download.toImageVector() },
                onClick = {
                    dismiss()
                    onExport(target)
                },
            )
        }
        GlassPopupItem(
            text = stringResource(Res.string.remove_kind, kind),
            contentColor = MiuixTheme.colorScheme.error,
            icon = remember { MiuixIcons.Symbol.Delete.toImageVector() },
            onClick = { show(BankMenu.Remove) },
        )
    }
    if (target == null) return
    GlassDialog(
        onDismissRequest = dismiss,
        show = menu == BankMenu.Rename,
        backdrop = backdrop,
        title = stringResource(Res.string.rename_kind, kind),
    ) {
        val name = key(target.id) { rememberTextFieldState(target.name) }
        GlassTextField(
            name,
            Modifier.fillMaxWidth().testTag("bankName"),
            lineLimits = TextFieldLineLimits.SingleLine,
            label = stringResource(Res.string.kind_name, kind),
            useLabelAsPlaceholder = true,
        )
        Spacer(Modifier.height(18.dp))
        BankButtons(Res.string.save, GlassDialogButtonRole.Primary, name.text.isNotBlank(), dismiss) {
            model.rename(target.id, name.text.toString())
        }
    }
    GlassDialog(
        onDismissRequest = dismiss,
        show = menu == BankMenu.Remove,
        backdrop = backdrop,
        title = stringResource(Res.string.remove_title, target.name),
        summary =
            if (target.isExam) {
                stringResource(Res.string.remove_exam_summary)
            } else {
                stringResource(Res.string.remove_kind_summary, kind)
            },
    ) {
        BankButtons(Res.string.remove, GlassDialogButtonRole.Destructive, true, dismiss) { model.remove(target.id) }
    }
}

@Composable
internal fun BankButtons(
    label: StringResource,
    role: GlassDialogButtonRole,
    enabled: Boolean,
    dismiss: () -> Unit,
    confirm: () -> Unit,
) {
    Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
        GlassDialogButton(dismiss, Modifier.weight(1f)) { Text(stringResource(Res.string.cancel), color = LocalContentColor.current) }
        GlassDialogButton(
            onClick = {
                confirm()
                dismiss()
            },
            modifier = Modifier.weight(1f),
            enabled = enabled,
            role = role,
        ) { Text(stringResource(label), color = LocalContentColor.current) }
    }
}
