package org.cy.qna

import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.swipeLeft
import androidx.lifecycle.viewmodel.compose.viewModel
import org.junit.Rule
import org.junit.Test

class FormatsUiTest {
    @get:Rule
    val ui = createComposeRule()

    private fun await(text: String) {
        ui.waitUntil(8000) { ui.onAllNodes(hasText(text)).fetchSemanticsNodes().isNotEmpty() }
    }

    @Test
    fun multipleSelectionCanBeEditedAndWrittenAnswersStaySeparate() {
        val sample =
            QuestionFile.write(
                listOf(
                    Question(CHOICE, "哪些是偶数？", listOf(Option("二", true), Option("三"), Option("四", true))),
                    Question(WRITTEN, "说明理由", kind = "proof", answers = Answers(full = "这是完整证明。\n\n".repeat(35)), analysis = "先从定义入手。"),
                    Question(WRITTEN, "三加二等于 ____。", kind = "fill", answers = Answers("五")),
                ),
            )
        ui.setContent {
            val model = viewModel { StudyModel(":memory:").apply { importBank { sample } } }
            QnaApp(model, onImport = {}, onExport = {})
        }
        await("多选题")
        ui.onNodeWithText("确认选择").assertIsNotEnabled()
        ui.onNodeWithText("四").performClick()
        ui.onNodeWithText("三").performClick()
        ui.onNodeWithText("三").performClick()
        ui.onNodeWithText("解析").assertDoesNotExist()
        ui.onNodeWithText("确认选择").performClick()
        await("你选择了四，正确答案是二、四")
        ui.onNodeWithText("收起讲解").performClick()
        await("确认选择")
        ui.onNodeWithText("四").performClick()
        ui.onNodeWithText("二").performClick()
        ui.onNodeWithText("确认选择").performClick()
        await("答对了，你选择了二、四")
        ui.onNodeWithTag("lessonBody").performTouchInput { swipeLeft() }
        await("证明题")
        ui.onNodeWithText("证明").assertDoesNotExist()
        ui.onNodeWithText("查看讲解").performClick()
        await("证明")
        ui.onNodeWithText("解析").performScrollTo().assertIsDisplayed()
        ui.onNodeWithText("收起讲解").performClick()
        await("查看讲解")
        ui.onNodeWithText("说明理由").assertIsDisplayed()
        ui.onNodeWithTag("lessonBody").performTouchInput { swipeLeft() }
        await("填空题")
        ui.onNodeWithText("查看讲解").performClick()
        await("参考答案")
        ui.onNodeWithText("解析").assertDoesNotExist()
    }
}
