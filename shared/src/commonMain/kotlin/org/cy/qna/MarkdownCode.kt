package org.cy.qna

import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.TextMeasurer
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.hrm.codehigh.renderer.CodeBlock
import com.hrm.codehigh.renderer.CodeColors
import com.hrm.codehigh.renderer.CodeLayout
import com.hrm.codehigh.renderer.CodeTypography
import com.hrm.codehigh.renderer.measureCodeBlockSize
import com.hrm.markdown.renderer.MarkdownCodeBlockRenderer
import com.hrm.markdown.renderer.MarkdownCodeBlockRequest
import com.hrm.markdown.renderer.MarkdownMeasuredContent
import com.hrm.markdown.renderer.MarkdownRenderKeys
import com.hrm.markdown.runtime.MarkdownDirectivePlugin
import com.hrm.markdown.runtime.MarkdownPluginRegistrar
import top.yukonga.miuix.kmp.material.GlassShape

private val codeCorner = 16.dp

internal val codeLayout =
    CodeLayout(
        shape = GlassShape(codeCorner),
        contentPadding = PaddingValues(12.dp),
        lineNumberWidth = 32.dp,
        lineNumberDividerWidth = .5.dp,
        inlineShape = GlassShape(6.dp),
        inlineBorderWidth = 1.dp,
        inlineContentPadding = PaddingValues(horizontal = 5.dp, vertical = 1.dp),
    )

private val codeType = CodeTypography().let { it.copy(text = it.text.copy(fontSize = 14.sp)) }

// 默认代码块始终预留复制栏。让同一个 Markdown 引擎按实际展示的代码内容测量、绘制。
internal class LessonCode(
    private val colors: CodeColors,
    private val measurer: TextMeasurer,
) : MarkdownDirectivePlugin,
    MarkdownCodeBlockRenderer {
    override val id = "lesson-code"

    override fun registerReplacements(registrar: MarkdownPluginRegistrar) {
        registrar.replace(MarkdownRenderKeys.CodeBlock, this)
    }

    override fun prepare(request: MarkdownCodeBlockRequest): MarkdownMeasuredContent {
        val code = request.code.removeSuffix("\n")
        val title = request.title.orEmpty()
        val size =
            measureCodeBlockSize(
                code,
                request.language,
                title,
                showCopyButton = false,
                typography = codeType,
                layout = codeLayout,
                density = request.density,
                textMeasurer = measurer,
            )
        return MarkdownMeasuredContent(request.maxWidthPx, size.height) { modifier ->
            CodeBlock(
                code = code,
                modifier = modifier.testTag("codePanel"),
                language = request.language,
                title = title,
                colors = colors,
                typography = codeType,
                layout = codeLayout,
                showCopyButton = false,
                showLineNumbers = request.showLineNumbers,
                startLine = request.startLine,
                highlightedLines = request.highlightedLines,
            )
        }
    }
}
