package org.cy.qna

import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.hasAnyAncestor
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.swipe
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.test.platform.app.InstrumentationRegistry
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class RichFrameTest {
    @get:Rule val ui = createComposeRule()

    @get:Rule val folder = TemporaryFolder(InstrumentationRegistry.getInstrumentation().targetContext.cacheDir)

    @Test
    fun mixedBlocksInLesson() {
        val source =
            QuestionFile.write(
                listOf(
                    Question(
                        WRITTEN,
                        "缓存行大小为 64 字节。数组首地址按缓存行对齐，每个 `int` 占 4 字节。依次读取 64 个元素，共访问多少个缓存行？\n\n" +
                            "```c\nfor (int i = 0; i < 64; ++i) {\n    sum += a[i];\n}\n```",
                        topic = "缓存行与空间局部性",
                        kind = "solution",
                        answers = Answers(full = "每个缓存行有 64 字节，能放 16 个元素。\n\n$$\\frac{64\\times 4}{64}=4$$\n\n因此共访问 $4$ 个缓存行。"),
                        analysis = "> 先确认数组起始地址是否对齐，再按字节计算访问范围。",
                    ),
                ),
            )
        val path = folder.newFile("panels.db").absolutePath
        Library(path).use {
            it.initialize()
            it.importBank(source, "计算机组成原理")
        }
        ui.setContent {
            val model = viewModel { StudyModel(path) }
            QnaApp(model, onImport = {}, onExport = {})
        }
        ui.waitUntil(8000) { ui.onAllNodes(hasTestTag("lessonBody")).fetchSemanticsNodes().isNotEmpty() }
        ui.onNodeWithTag("lessonBody").assertExists()
        ui.onNodeWithText("查看讲解").performClick()
        ui.waitUntil(8000) { ui.onAllNodes(hasTestTag("explanation")).fetchSemanticsNodes().isNotEmpty() }
        ui.waitForIdle()
        ui.onNodeWithTag("codePanel").assertIsDisplayed()
        ui.onNodeWithText("解答").assertIsDisplayed()
        ui.onNodeWithTag("mathPanel").assertDoesNotExist()
        ui.onNodeWithContentDescription("复制代码").assertDoesNotExist()
        ui.onNodeWithText("Copy").assertDoesNotExist()
    }

    @Test
    fun wideCodeAndDisplayMathScrollWithoutTurningThePage() {
        val code = "int offset = " + "baseAddress + ".repeat(12) + "length;"
        val stem = "```c\n$code\n```\n\n| 字段 | 数值 |\n|---|---|\n| 偏移 | $6$ |\n\n$$" + "1234+".repeat(24) + "1$$"
        val data =
            QuestionFile.write(
                listOf(
                    Question(WRITTEN, stem, kind = "fill", answers = Answers("6")),
                    Question(WRITTEN, "下一道题", kind = "fill", answers = Answers("7")),
                ),
            )
        ui.setContent {
            val model = viewModel { StudyModel(":memory:").apply { importBank { data } } }
            QnaApp(model, onImport = {}, onExport = {})
        }
        ui.waitUntil(8000) { ui.onAllNodes(hasTestTag("codePanel")).fetchSemanticsNodes().isNotEmpty() }
        val body = ui.onNodeWithTag("lessonBody")
        val scrollable = SemanticsMatcher.keyIsDefined(SemanticsProperties.HorizontalScrollAxisRange)
        val blocks = ui.onAllNodes(scrollable and hasAnyAncestor(hasTestTag("lessonBody")), useUnmergedTree = true)
        val wide =
            blocks.fetchSemanticsNodes().mapIndexedNotNull { index, node ->
                index.takeIf { node.config[SemanticsProperties.HorizontalScrollAxisRange].maxValue() > 0f }
            }
        assertEquals(2, wide.size)
        for (index in wide) {
            val panel = blocks[index].assertIsDisplayed()
            val before = panel.captureToImage().asAndroidBitmap()
            panel.performTouchInput { swipe(Offset(right * .85f, bottom * .75f), Offset(left + 20f, bottom * .75f)) }
            ui.waitForIdle()
            assertFalse(before.sameAs(panel.captureToImage().asAndroidBitmap()))
            body.assertIsDisplayed()
            ui.onNodeWithTag("codePanel").assertIsDisplayed()
        }
    }
}
