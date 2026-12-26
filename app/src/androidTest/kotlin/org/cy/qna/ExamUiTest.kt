package org.cy.qna

import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.DeviceConfigurationOverride
import androidx.compose.ui.test.ForcedSize
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.longClick
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.test.performTextReplacement
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.swipeLeft
import androidx.compose.ui.test.swipeRight
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.unit.DpSize
import androidx.compose.ui.unit.dp
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.test.platform.app.InstrumentationRegistry
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class ExamUiTest {
    @get:Rule
    val ui = createComposeRule()

    @get:Rule
    val directory = TemporaryFolder(InstrumentationRegistry.getInstrumentation().targetContext.cacheDir)

    private fun launch(
        size: DpSize,
        examSize: Int? = null,
        extraOptions: Int = 0,
    ) {
        val path = directory.newFile("exam-ui.db").absolutePath
        val options = listOf(Option("正确选项", true), Option("错误选项")) + List(extraOptions) { Option("备选 $it") }
        Library(path).use { db ->
            db.initialize()
            val rows = List(4) { Question(CHOICE, "基础练习 $it", options, "错误原因") }
            val source = db.importBank(QuestionFile.write(rows), "基础")
            db.importBank(QuestionFile.write(rows.take(1)), "进阶")
            if (examSize != null) db.select(db.createExam("自测", source.bank.id, examSize).id)
        }
        ui.setContent {
            DeviceConfigurationOverride(DeviceConfigurationOverride.ForcedSize(size)) {
                val model = viewModel { StudyModel(path) }
                QnaApp(model, onImport = {}, onExport = { error("考试不应触发导出") })
            }
        }
        await(hasText("正确选项"))
    }

    private fun await(matcher: SemanticsMatcher) {
        ui.waitUntil(timeoutMillis = 8000) { ui.onAllNodes(matcher).fetchSemanticsNodes().isNotEmpty() }
    }

    @Test
    fun phoneCreatesExamAnswersOnceAndShowsScore() {
        launch(DpSize(390.dp, 800.dp))
        val library = ui.onNodeWithContentDescription("题库")
        library.performClick()
        ui.onNodeWithText("考试").performClick()
        ui.onNodeWithContentDescription("创建考试").performClick()
        await(hasTestTag("examCount") and hasText("1"))
        ui.onNodeWithTag("examName").performTextReplacement("小测")
        ui.onNodeWithTag("examSource").performClick()
        await(hasText("基础"))
        ui.onNodeWithText("基础").performClick()
        await(hasTestTag("examCount") and hasText("4"))
        ui.onNode(hasTestTag("examName") and hasText("小测")).assertIsDisplayed()
        val amount = ui.onNodeWithTag("examCount")
        val create = ui.onNodeWithText("创建")
        amount.performTextReplacement("5")
        create.assertIsNotEnabled()
        amount.performTextReplacement("3")
        create.assertIsEnabled().performClick()
        val row = hasText("小测") and hasClickAction()
        await(row)
        ui.onNodeWithText("0/3").assertDoesNotExist()
        ui.onNodeWithText("答对数 / 总题数").assertDoesNotExist()
        ui.onNode(row).performClick()
        await(hasText("第 1 / 3 题"))
        ui.onNodeWithContentDescription("学习").assertIsSelected()
        ui.onNodeWithContentDescription("题目目录").assertDoesNotExist()
        ui.onNodeWithContentDescription("上一题").assertDoesNotExist()
        ui.onNodeWithText("查看讲解").assertDoesNotExist()
        val skip = ui.onNodeWithContentDescription("不会，查看解析")
        val next = ui.onNodeWithContentDescription("下一题")
        val body = ui.onNodeWithTag("lessonBody")
        body.performTouchInput { swipeLeft() }
        ui.onNodeWithText("第 1 / 3 题").assertIsDisplayed()
        skip.assertIsEnabled()
        next.assertDoesNotExist()
        ui.mainClock.autoAdvance = false
        try {
            ui.onNodeWithText("正确选项").performClick()
            ui.mainClock.advanceTimeBy(128)
            ui.onNodeWithTag("correctFeedback").assertIsDisplayed()
            ui.onNodeWithText("第 1 / 3 题").assertIsDisplayed()
            ui.onNodeWithTag("explanation").assertDoesNotExist()
            ui.onNodeWithContentDescription("交卷").performClick()
            ui.onNodeWithContentDescription("收藏本题").performClick()
            ui.mainClock.advanceTimeBy(32)
            ui.onNodeWithText("确认交卷").assertDoesNotExist()
            ui.onNodeWithText("新建题单").assertDoesNotExist()
        } finally {
            ui.mainClock.autoAdvance = true
        }
        await(hasText("第 2 / 3 题"))
        body.performTouchInput { swipeRight() }
        ui.onNodeWithText("第 2 / 3 题").assertIsDisplayed()
        skip.assertIsEnabled()
        next.assertDoesNotExist()
        ui.onNodeWithText("错误选项").performClick()
        await(hasText("错误原因"))
        body.performTouchInput { swipeRight() }
        ui.onNodeWithText("第 2 / 3 题").assertIsDisplayed()
        skip.assertDoesNotExist()
        next.assertIsEnabled()
        library.performClick()
        ui.onNodeWithText("1/3").assertDoesNotExist()
        ui.onNode(row).performClick()
        await(hasText("错误原因"))
        next.performClick()
        await(hasText("第 3 / 3 题"))
        ui.onNodeWithText("正确选项").performClick()
        await(hasContentDescription("题目目录"))
        ui.onNodeWithText("从头回看").assertDoesNotExist()
        ui.onNodeWithText("收起讲解").assertDoesNotExist()
        ui.onNodeWithText("查看讲解").assertDoesNotExist()
        ui.onNodeWithText("第 3 / 3 题").assertIsDisplayed()
        ui.onNodeWithContentDescription("交卷").assertDoesNotExist()
        await(hasText("答对了", substring = true))
        next.assertDoesNotExist()
        skip.assertDoesNotExist()
        ui.onNodeWithContentDescription("上一题").assertDoesNotExist()
        body.performTouchInput { swipeLeft() }
        ui.onNodeWithText("第 3 / 3 题").assertIsDisplayed()
        body.performTouchInput { swipeRight() }
        await(hasText("第 2 / 3 题"))
        ui.onNodeWithText("你选择了", substring = true).assertIsDisplayed()
        body.performTouchInput { swipeRight() }
        await(hasText("第 1 / 3 题"))
        ui.onNodeWithText("答对了", substring = true).assertIsDisplayed()
        body.performTouchInput { swipeRight() }
        ui.onNodeWithText("第 1 / 3 题").assertIsDisplayed()
        body.performTouchInput { swipeLeft() }
        await(hasText("第 2 / 3 题"))
        ui.onNodeWithText("你选择了", substring = true).assertIsDisplayed()
        ui.onNodeWithTag("explanation").assertIsDisplayed()
        library.performClick()
        ui.onNode(row and hasText("2/3")).assertIsDisplayed()
    }

    @Test
    fun skippingScrollsPastLongOptionsToTheExplanation() {
        launch(DpSize(390.dp, 800.dp), examSize = 1, extraOptions = 16)
        ui.onNodeWithContentDescription("不会，查看解析").performClick()
        await(hasText("错误原因"))
        ui.onNodeWithText("错误原因").assertIsDisplayed()
        ui.onNodeWithText("本题不会，正确答案是正确选项").assertIsDisplayed()
    }

    @Test
    fun skippingRevealsExplanationAndAllowsSwipingForwardWithoutCredit() {
        launch(DpSize(390.dp, 800.dp), examSize = 2)
        val skip = ui.onNodeWithContentDescription("不会，查看解析")
        val next = ui.onNodeWithContentDescription("下一题")
        val body = ui.onNodeWithTag("lessonBody")
        val feedback = hasText("本题不会，正确答案是正确选项")
        ui.onNodeWithText("第 1 / 2 题").assertIsDisplayed()
        val bar = ui.onNodeWithTag("phoneActions", useUnmergedTree = true).fetchSemanticsNode().boundsInRoot
        val skipBounds = skip.assertIsEnabled().fetchSemanticsNode().boundsInRoot
        assertTrue(bar.right - skipBounds.center.x <= bar.height * .6f)
        skip.performClick()
        await(feedback)
        ui.onNodeWithText("错误原因").assertIsDisplayed()
        ui.onNode(hasClickAction() and hasText("正确选项")).assertDoesNotExist()
        skip.assertDoesNotExist()
        val nextBounds = next.assertIsEnabled().fetchSemanticsNode().boundsInRoot
        assertEquals(skipBounds.center.x, nextBounds.center.x, 1f)
        body.performTouchInput { swipeLeft() }
        await(hasText("第 2 / 2 题"))
        skip.assertIsEnabled()
        next.assertDoesNotExist()
        ui.onNodeWithTag("explanation").assertDoesNotExist()
        ui.onNodeWithText("正确选项").performClick()
        await(hasContentDescription("题目目录"))
        body.performTouchInput { swipeRight() }
        await(feedback)
        skip.assertDoesNotExist()
        ui.onNodeWithContentDescription("题库").performClick()
        ui.onNode(hasText("自测") and hasText("1/2")).assertIsDisplayed()
    }

    @Test
    fun earlySubmissionReviewsTheEntirePaperWithoutMarkingUnansweredQuestions() {
        launch(DpSize(1024.dp, 768.dp))
        ui.onNodeWithContentDescription("创建考试").performClick()
        await(hasTestTag("examName"))
        ui.onNodeWithTag("examSource").performClick()
        ui.onNode(hasText("基础") and !hasText("4 题")).performClick()
        await(hasTestTag("examCount") and hasText("4"))
        ui.onNodeWithTag("examName").performTextReplacement("随堂测试")
        ui.onNodeWithText("创建").performClick()
        await(hasText("随堂测试") and hasClickAction())
        ui.onNodeWithText("0/4").assertDoesNotExist()
        ui.onNodeWithText("随堂测试").performClick()
        await(hasContentDescription("交卷"))
        ui.onNodeWithText("交卷").assertDoesNotExist()
        ui.onNodeWithText("正确选项").performClick()
        await(hasText("第 2 / 4 题"))
        ui.onNodeWithText("错误选项").performClick()
        await(hasText("你选择了", substring = true))
        val body = ui.onNodeWithTag("lessonBody")
        body.performTouchInput { swipeLeft() }
        await(hasText("第 3 / 4 题"))
        ui.onNodeWithContentDescription("交卷").performClick()
        await(hasText("确认交卷"))
        ui.onNodeWithText("取消").performClick()
        ui.onNodeWithText("第 3 / 4 题").assertIsDisplayed()
        ui.onNodeWithContentDescription("交卷").performClick()
        await(hasText("确认交卷"))
        ui.onNodeWithText("确认交卷").performClick()
        await(hasText("随堂测试") and hasText("1/4"))
        ui.onNodeWithText("从头回看").assertDoesNotExist()
        ui.onNodeWithText("你选择了", substring = true).assertDoesNotExist()
        ui.onNodeWithText("答对了", substring = true).assertDoesNotExist()
        ui.onNodeWithText("正确答案是", substring = true).assertIsDisplayed()
        ui.onNodeWithText("错误原因").assertIsDisplayed()
        ui.onNodeWithContentDescription("上一题").assertDoesNotExist()
        ui.onNodeWithContentDescription("下一题").assertDoesNotExist()
        body.performTouchInput { swipeRight(startX = width * .4f) }
        await(hasText("第 2 / 4 题"))
        ui.onNodeWithText("你选择了", substring = true).assertIsDisplayed()
        body.performTouchInput { swipeLeft() }
        await(hasText("第 3 / 4 题"))
        ui.onNodeWithText("正确答案是", substring = true).assertIsDisplayed()
        ui.onNodeWithText("你选择了", substring = true).assertDoesNotExist()
        ui.onNodeWithContentDescription("题目目录").performClick()
        await(hasTestTag("directorySearch"))
        val questions = hasText("基础练习", substring = true) and hasClickAction()
        ui.waitUntil(8000) { ui.onAllNodes(questions).fetchSemanticsNodes().size == 4 }
        ui.onAllNodes(questions)[0].performClick()
        await(hasText("答对了", substring = true))
        ui.onNode(hasText("随堂测试") and hasText("1/4")).assertIsDisplayed()
    }

    @Test
    fun submittingWithoutAnswersShowsOnlyTheCorrectAnswerAndExplanation() {
        launch(DpSize(390.dp, 800.dp))
        ui.onNodeWithContentDescription("题库").performClick()
        ui.onNodeWithText("考试").performClick()
        ui.onNodeWithContentDescription("创建考试").performClick()
        await(hasTestTag("examName"))
        ui.onNodeWithText("创建").performClick()
        val exam = hasText("进阶 · 考试") and hasClickAction()
        await(exam)
        ui.onNodeWithText("0/1").assertDoesNotExist()
        ui.onNode(exam).performClick()
        await(hasContentDescription("交卷"))
        ui.onNodeWithContentDescription("交卷").performClick()
        await(hasText("确认交卷"))
        ui.onNodeWithText("确认交卷").performClick()
        await(hasContentDescription("题目目录"))
        ui.onNodeWithText("正确选项").assertIsDisplayed()
        ui.onNodeWithText("错误原因").assertIsDisplayed()
        ui.onNodeWithText("正确答案是", substring = true).assertIsDisplayed()
        ui.onNodeWithText("答对了", substring = true).assertDoesNotExist()
        ui.onNodeWithText("你选择了", substring = true).assertDoesNotExist()
        ui.onNodeWithText("本题不会", substring = true).assertDoesNotExist()
        ui.onNodeWithContentDescription("不会，查看解析").assertDoesNotExist()
        ui.onNode(hasClickAction() and hasText("正确选项")).assertDoesNotExist()
        ui.onNodeWithContentDescription("上一题").assertDoesNotExist()
        ui.onNodeWithContentDescription("下一题").assertDoesNotExist()
        ui.onNodeWithText("第 1 / 1 题").assertIsDisplayed()
        ui.onNodeWithContentDescription("题库").performClick()
        ui.onNode(exam and hasText("0/1")).assertIsDisplayed()
    }

    @Test
    fun tabletCreatesRenamesAndRemovesExamWithoutExport() {
        launch(DpSize(1024.dp, 768.dp))
        ui.onNodeWithContentDescription("收起考试").performClick()
        ui.onNodeWithContentDescription("创建考试").performClick()
        await(hasTestTag("examName"))
        // ForcedSize 缩放平板布局时，手机系统键盘仍按真实屏幕尺寸占位。
        ui.onNodeWithTag("examName").performSemanticsAction(SemanticsActions.SetText) { check(it(AnnotatedString("周测"))) }
        ui.onNodeWithText("创建").performClick()
        val row = hasText("周测") and hasClickAction()
        ui.waitUntil(8000) { ui.onAllNodes(hasTestTag("examName")).fetchSemanticsNodes().isEmpty() }
        await(row)
        ui.onNode(row).performScrollTo().performTouchInput { longClick() }
        await(hasText("重命名"))
        ui.onNodeWithText("导出", substring = true).assertDoesNotExist()
        ui.onNodeWithText("重命名").performClick()
        await(hasTestTag("bankName"))
        ui.onNodeWithTag("bankName").performSemanticsAction(SemanticsActions.SetText) { check(it(AnnotatedString("月测"))) }
        ui.onNodeWithText("保存").performClick()
        val renamed = hasText("月测") and hasClickAction()
        ui.waitUntil(8000) { ui.onAllNodes(hasTestTag("bankName")).fetchSemanticsNodes().isEmpty() }
        await(renamed)
        ui
            .onNode(renamed)
            .performScrollTo()
            .assertIsDisplayed()
            .performClick()
        await(hasText("第 1 / 1 题"))
        ui.onNodeWithText("错误选项").performClick()
        await(renamed and hasText("0/1"))
        ui.onNodeWithText("错误原因").assertIsDisplayed()
        ui.onNode(renamed).performScrollTo().performTouchInput { longClick() }
        await(hasText("移除考试"))
        ui.onNodeWithText("移除考试").performClick()
        await(hasText("移除「月测」？"))
        ui.onNodeWithText("移除").performClick()
        await(hasText("查看讲解"))
        ui.onNode(renamed).assertDoesNotExist()
    }
}
