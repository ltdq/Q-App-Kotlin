package org.cy.qna

import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.text.input.TextFieldLineLimits
import androidx.compose.foundation.text.input.rememberTextFieldState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import org.jetbrains.compose.resources.stringResource
import top.yukonga.miuix.kmp.blur.Backdrop
import top.yukonga.miuix.kmp.glass.GlassDialog
import top.yukonga.miuix.kmp.glass.GlassDialogButtonRole
import top.yukonga.miuix.kmp.glass.GlassTextField

class BankImport(
    val suggestedName: String,
    val dismiss: () -> Unit,
    val confirm: (String) -> Unit,
)

val LocalBankImport = compositionLocalOf<BankImport?> { null }

@Composable
internal fun ImportDialog(backdrop: Backdrop) {
    val pending = LocalBankImport.current
    val dismiss = pending?.dismiss ?: {}
    GlassDialog(
        onDismissRequest = dismiss,
        show = pending != null,
        backdrop = backdrop,
        title = stringResource(Res.string.import_bank),
    ) {
        val name = rememberTextFieldState(pending?.suggestedName.orEmpty())
        GlassTextField(
            name,
            Modifier.fillMaxWidth().testTag("importName"),
            lineLimits = TextFieldLineLimits.SingleLine,
            label = stringResource(Res.string.import_name_hint),
            useLabelAsPlaceholder = true,
        )
        Spacer(Modifier.height(18.dp))
        BankButtons(Res.string.confirm_import, GlassDialogButtonRole.Primary, true, dismiss) {
            pending?.confirm?.invoke(name.text.toString())
        }
    }
}
