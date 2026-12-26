package org.cy.qna

import androidx.compose.runtime.Composable
import androidx.compose.runtime.key
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.dp
import com.hrm.codehigh.renderer.CodeDefaults
import com.hrm.latex.renderer.model.LatexConfig
import com.hrm.latex.renderer.model.LatexTheme
import com.hrm.markdown.parser.MarkdownParser
import com.hrm.markdown.parser.ast.Document
import com.hrm.markdown.parser.ast.Paragraph
import com.hrm.markdown.renderer.Markdown
import com.hrm.markdown.renderer.MarkdownAdmonitionColors
import com.hrm.markdown.renderer.MarkdownColors
import com.hrm.markdown.renderer.MarkdownLayout
import com.hrm.markdown.renderer.MarkdownSoftBreakPolicy
import com.hrm.markdown.renderer.MarkdownTypography
import top.yukonga.miuix.kmp.basic.Text
import top.yukonga.miuix.kmp.theme.MiuixTheme
import com.hrm.markdown.parser.ast.Text as MarkdownText

private val blankMarker = Regex("_{4,}")

// 相邻的填空横线会被 Markdown 当作成对的强调标记。
internal fun String.stemMarkdown() = if ("____" in this) blankMarker.replace(this) { "\\_".repeat(it.value.length) } else this

@Composable
internal fun rememberDocument(source: String) = remember(source) { MarkdownParser().parse(source) }

@Composable
internal fun rememberStemDocument(stem: String) = rememberDocument(remember(stem) { stem.stemMarkdown() })

internal fun Document.plainText(): String? {
    val paragraph = children.singleOrNull() as? Paragraph ?: return null
    return (paragraph.children.singleOrNull() as? MarkdownText)?.literal
}

@Composable
internal fun RichText(
    source: String,
    modifier: Modifier = Modifier,
    fontSize: TextUnit = MiuixTheme.textStyles.main.fontSize,
    weight: FontWeight = FontWeight.Normal,
    selectable: Boolean = false,
    document: Document = rememberDocument(source),
) {
    val color = ink
    val styles = MiuixTheme.textStyles
    val style = styles.paragraph.copy(color = color, fontSize = fontSize, lineHeight = fontSize * 1.56f, fontWeight = weight)
    val plain = document.plainText()
    if (!selectable && plain != null) {
        Text(plain, modifier, color, style = style)
        return
    }

    val palette = MiuixTheme.colorScheme
    val dark = palette.background.luminance() < 0.5f
    val emphasis = accent
    val secondary = muted
    val error = palette.error
    val rule = palette.dividerLine
    val panel = palette.surfaceContainerHigh
    val colors =
        remember(color, emphasis, secondary, error, rule, panel) {
            MarkdownColors(
                text = color,
                heading = color,
                link = emphasis,
                blockQuoteBorder = emphasis,
                blockQuoteText = secondary,
                divider = rule,
                listBullet = emphasis,
                tableBorder = rule,
                tableHeaderBackground = panel,
                highlight = emphasis.copy(alpha = .18f),
                taskChecked = emphasis,
                taskUnchecked = secondary,
                kbdBackground = panel,
                spoiler = secondary,
                containerBackground = panel,
                containerHeaderBackground = panel,
                admonitions =
                    listOf("NOTE", "TIP", "IMPORTANT", "WARNING", "CAUTION").associateWith {
                        val tint = if (it == "WARNING" || it == "CAUTION") error else emphasis
                        MarkdownAdmonitionColors(tint, tint.copy(alpha = .08f), tint)
                    },
            )
        }
    val code =
        remember(dark, panel, rule) {
            val defaults = if (dark) CodeDefaults.darkColors() else CodeDefaults.lightColors()
            defaults.copy(
                background = panel,
                inlineBackground = panel,
                inlineBorder = Color.Transparent,
                lineNumberDivider = rule,
            )
        }
    val typography =
        remember(style, styles) {
            MarkdownTypography(
                text = style,
                h1 = styles.title2.copy(color = color),
                h2 = styles.title3.copy(color = color),
                h3 = styles.title4.copy(color = color),
                h4 = style.copy(fontWeight = FontWeight.SemiBold),
                h5 = style.copy(fontWeight = FontWeight.Medium),
                h6 = style.copy(fontWeight = FontWeight.Medium),
            )
        }
    val measurer = rememberTextMeasurer()
    val plugins = remember(code, measurer) { listOf(LessonCode(code, measurer)) }
    // 行内公式的绘制对象随布局缓存，换色时保留文档，只重建绘制状态。
    key(color, dark) {
        Markdown(
            document = document,
            modifier = modifier,
            typography = typography,
            colors = colors,
            layout =
                MarkdownLayout(
                    blockSpacing = 12.dp,
                    blockCornerRadius = 16.dp,
                    blockQuoteBorderWidth = 3.dp,
                    blockQuotePadding = 10.dp,
                    blockPadding = 4.dp,
                ),
            codeColors = code,
            codeLayout = codeLayout,
            directivePlugins = plugins,
            latexConfig =
                LatexConfig(
                    fontSize = fontSize,
                    theme = if (dark) LatexTheme.dark(color) else LatexTheme.light(color),
                    accessibilityEnabled = true,
                ),
            softBreakPolicy = MarkdownSoftBreakPolicy.LineBreak,
            enableSelection = selectable,
            enableScroll = false,
        )
    }
}
