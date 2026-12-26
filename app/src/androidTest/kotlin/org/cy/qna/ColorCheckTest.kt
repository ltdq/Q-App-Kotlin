package org.cy.qna

import android.graphics.Bitmap
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.hasAnyAncestor
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.unit.dp
import androidx.lifecycle.viewmodel.compose.viewModel
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test

class ColorCheckTest {
    @get:Rule val ui = createComposeRule()

    private lateinit var model: StudyModel

    private fun launch(question: Question) {
        val sample = QuestionFile.write(listOf(question))
        ui.setContent {
            model = viewModel { StudyModel(":memory:").apply { importBank { sample } } }
            QnaApp(model, onImport = {}, onExport = {})
        }
        ui.waitUntil(8000) { ui.onAllNodes(hasTestTag("choice:0"), useUnmergedTree = true).fetchSemanticsNodes().isNotEmpty() }
    }

    private fun choice(index: Int) = ui.onNodeWithTag("choice:$index", useUnmergedTree = true)

    private fun captureChoice(index: Int) = choice(index).captureToImage().asAndroidBitmap()

    private fun Bitmap.border() = List(with(ui.density) { 4.dp.roundToPx() }) { getPixel(width / 2, it) }

    private fun awaitExplanation() {
        ui.waitUntil(8000) { ui.onAllNodes(hasTestTag("explanation"), useUnmergedTree = true).fetchSemanticsNodes().isNotEmpty() }
        ui.waitForIdle()
    }

    private fun Bitmap.interior(): Bitmap {
        // 包含原先放置对错号的右侧区域，只避开圆角与描边。
        val inset = with(ui.density) { 10.dp.roundToPx() }
        return Bitmap.createBitmap(this, inset, inset, width - 2 * inset, height - 2 * inset)
    }

    @Test
    fun bankSelectionAnimatesTextAndBorderTogether() {
        val question = Question(CHOICE, "一加一等于几？", listOf(Option("一"), Option("二", true)))
        launch(question)
        val first = checkNotNull(model.study.value).bank
        model.importBank("数学练习") { QuestionFile.write(listOf(question.copy(stem = "一乘二等于几？"))) }
        ui.waitUntil(8000) { checkNotNull(model.study.value).bank.name == "数学练习" }
        if (ui.onAllNodes(hasContentDescription("题库")).fetchSemanticsNodes().isNotEmpty()) {
            ui.onNodeWithContentDescription("题库").performClick()
        }
        val row = ui.onNode(hasText(first.name) and hasClickAction())
        val other = ui.onNode(hasText("数学练习") and hasClickAction())

        fun cards() = listOf(row, other).map { it.captureToImage().asAndroidBitmap() }

        other.assertIsSelected()
        val initial = cards()
        ui.mainClock.autoAdvance = false
        try {
            model.select(first.id)
            ui.waitUntil(3000) { checkNotNull(model.study.value).bank.id == first.id }
            ui.mainClock.advanceTimeBy(128)
            val changing = cards()
            ui.mainClock.advanceTimeBy(240)
            row.assertIsSelected()
            val end = cards()
            for (i in initial.indices) {
                for (state in listOf(initial, end)) {
                    assertNotEquals(state[i].border(), changing[i].border())
                    assertTrue(!state[i].interior().sameAs(changing[i].interior()))
                }
                assertEquals(initial[i].border(), end[1 - i].border())
            }
            val primary = end.first().border().first()
            assertTrue(primary == Color(0xFF3482FF).toArgb() || primary == Color(0xFF277AF7).toArgb())
        } finally {
            ui.mainClock.autoAdvance = true
        }
    }

    @Test
    fun wrongAnswerPreservesCodePanelsAndSyntaxColors() {
        val options = listOf(Option("```c\nreturn 0;\n```"), Option("```c\nreturn 1;\n```", true))
        launch(Question(CHOICE, "哪条语句返回 1？", options))

        fun panel(index: Int) = hasTestTag("codePanel") and hasAnyAncestor(hasTestTag("choice:$index"))

        fun capture(index: Int) = ui.onNode(panel(index), useUnmergedTree = true).captureToImage().asAndroidBitmap()

        fun colors(index: Int): Set<Color> {
            val line = hasText("return $index;") and hasAnyAncestor(panel(index))
            val text =
                ui
                    .onNode(line, useUnmergedTree = true)
                    .fetchSemanticsNode()
                    .config[SemanticsProperties.Text]
                    .single()
            return text.spanStyles.map { it.item.color }.toSet()
        }

        val syntax = colors(0)
        // GitHub Light 和 One Dark Pro 的关键字与数字应保留各自的颜色。
        assertTrue(
            syntax.containsAll(listOf(Color(0xFFCF222E), Color(0xFF0550AE))) ||
                syntax.containsAll(listOf(Color(0xFFC678DD), Color(0xFFD19A66))),
        )
        val before = options.indices.map { capture(it) }
        choice(0).performClick()
        awaitExplanation()
        for (index in options.indices) {
            assertEquals(syntax, colors(index))
            assertTrue("选项 $index 的代码框发生了变化", before[index].sameAs(capture(index)))
        }
    }

    @Test
    fun feedbackChangesOnlyCardBordersAndPreservesTextAndFractions() {
        val options = listOf(Option("$\\frac{2}{6}$"), Option("**四分之三**", true), Option("八分之一"))
        launch(Question(CHOICE, "计算 $\\frac{1}{2}+\\frac{1}{4}$ 的结果。", options))

        val before = options.indices.map(::captureChoice)

        fun bordersAfterAnswer(selected: Int): List<List<Int>> {
            choice(selected).performClick()
            awaitExplanation()
            return options.indices.map { index ->
                val card = captureChoice(index)
                assertTrue("选项 $index 的正文发生了变化", before[index].interior().sameAs(card.interior()))
                card.border()
            }
        }

        val wrong = bordersAfterAnswer(0)
        assertNotEquals(before[0].border(), wrong[0])
        assertNotEquals(before[1].border(), wrong[1])
        // RC07 浅色和深色的 Error / Primary，防止反馈误用容器前景色。
        assertTrue(wrong[0].any { it == Color(0xFFE94634).toArgb() || it == Color(0xFFF12522).toArgb() })
        assertTrue(wrong[1].any { it == Color(0xFF3482FF).toArgb() || it == Color(0xFF277AF7).toArgb() })
        assertEquals(before[2].border(), wrong[2])

        ui.onNodeWithText("收起讲解").performClick()
        ui.waitUntil(8000) { ui.onAllNodes(hasTestTag("explanation"), useUnmergedTree = true).fetchSemanticsNodes().isEmpty() }
        val correct = bordersAfterAnswer(1)
        assertEquals(before[0].border(), correct[0])
        assertEquals(wrong[1], correct[1])
        assertEquals(before[2].border(), correct[2])
    }

    @Test
    fun feedbackBordersFadeInAndOutWithTheExplanation() {
        launch(Question(CHOICE, "一加一等于几？", listOf(Option("一"), Option("二", true))))

        fun edges() = (0..1).map { captureChoice(it).border() }

        val initial = edges()
        ui.mainClock.autoAdvance = false
        try {
            choice(0).performClick()
            ui.waitUntil(3000) { model.study.value?.answer != null }
            ui.mainClock.advanceTimeBy(112)
            val entering = edges()
            ui.mainClock.advanceTimeBy(240)
            val shown = edges()
            ui.onNodeWithText("收起讲解").performClick()
            ui.waitUntil(3000) { model.study.value?.answer == null }
            ui.mainClock.advanceTimeBy(112)
            val leaving = edges()
            ui.mainClock.advanceTimeBy(240)
            for (index in initial.indices) {
                for (frame in listOf(entering, leaving)) {
                    assertNotEquals(initial[index], frame[index])
                    assertNotEquals(shown[index], frame[index])
                }
            }
            assertEquals(initial, edges())
        } finally {
            ui.mainClock.autoAdvance = true
        }
    }

    @Test
    fun multipleChoiceKeepsDraftChecksAndMarksMissedAndIncorrectCardsSeparately() {
        val options = listOf(Option("二", true), Option("三"), Option("四", true), Option("五"))
        launch(Question(CHOICE, "哪些是偶数？", options))
        choice(0).performClick()
        choice(1).performClick()
        val draft = options.indices.map(::captureChoice)
        ui.onNodeWithText("确认选择").performClick()
        awaitExplanation()
        val result = options.indices.map(::captureChoice)
        for (index in options.indices) {
            assertTrue("选项 $index 的勾选状态或正文发生了变化", draft[index].interior().sameAs(result[index].interior()))
        }
        assertNotEquals(draft[0].border(), result[0].border())
        assertNotEquals(draft[1].border(), result[1].border())
        assertNotEquals(result[0].border(), result[1].border())
        assertEquals(result[0].border(), result[2].border())
        assertEquals(draft[3].border(), result[3].border())
    }
}
