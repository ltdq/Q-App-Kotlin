package org.cy.qna

import androidx.compose.ui.test.DeviceConfigurationOverride
import androidx.compose.ui.test.ForcedSize
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.swipeLeft
import androidx.compose.ui.test.swipeRight
import androidx.compose.ui.unit.DpSize
import androidx.compose.ui.unit.dp
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.test.platform.app.InstrumentationRegistry
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class ContinuousSwipeTest {
    @get:Rule val ui = createComposeRule()

    @get:Rule val folder = TemporaryFolder(InstrumentationRegistry.getInstrumentation().targetContext.cacheDir)

    private lateinit var model: StudyModel

    private fun launch(size: Int = 8) {
        val path = folder.newFile("gestures.db").absolutePath
        Library(path).use { db ->
            db.initialize()
            val rows = List(size) { Question(CHOICE, "题目 $it", listOf(Option("甲", true), Option("乙"))) }
            val study = db.importBank(QuestionFile.write(rows), "原始题库")
            db.createList("收藏甲", listOf(study.current.id))
            db.createExam("试卷乙", study.bank.id)
        }
        ui.setContent {
            DeviceConfigurationOverride(DeviceConfigurationOverride.ForcedSize(DpSize(390.dp, 800.dp))) {
                model = viewModel { StudyModel(path) }
                QnaApp(model, onImport = {}, onExport = {})
            }
        }
        ui.waitUntil(8000) { ui.onAllNodes(hasTestTag("lessonBody")).fetchSemanticsNodes().isNotEmpty() }
        ui.waitForIdle()
    }

    // 停在回弹的前几帧就开始下一次滑动，不让测试框架自动等到静止。
    private fun flicks(
        tag: String,
        count: Int,
        forward: Boolean,
    ) {
        val page = ui.onNodeWithTag(tag)
        ui.mainClock.autoAdvance = false
        try {
            repeat(count) {
                page.performTouchInput {
                    if (forward) swipeLeft(width * .88f, width * .12f, 112) else swipeRight(width * .12f, width * .88f, 112)
                }
                ui.mainClock.advanceTimeBy(64)
            }
        } finally {
            ui.mainClock.autoAdvance = true
        }
        ui.waitForIdle()
    }

    @Test
    fun consecutiveSwipesAdvanceAndReturnWithoutWaitingForSettle() {
        launch()
        flicks("lessonBody", 3, true)
        ui.waitUntil(3000) { model.study.value?.position == 3 }
        ui.onNodeWithText("题目 3").assertIsDisplayed()
        flicks("lessonBody", 2, false)
        ui.waitUntil(3000) { model.study.value?.position == 1 }
        ui.onNodeWithText("题目 1").assertIsDisplayed()
        ui.onNodeWithContentDescription("题库").performClick()
        ui.onNodeWithContentDescription("学习").performClick()
        ui.onNodeWithText("题目 1").assertIsDisplayed()
    }

    @Test
    fun repeatedFlicksStopAtTheLastQuestionAndCanReverse() {
        launch()
        model.focus(6)
        ui.waitUntil(3000) { model.study.value?.position == 6 }
        ui.onNodeWithText("题目 6").assertIsDisplayed()
        flicks("lessonBody", 3, true)
        ui.onNodeWithText("题目 7").assertIsDisplayed()
        assertEquals(7, model.study.value?.position)
        flicks("lessonBody", 2, false)
        ui.onNodeWithText("题目 5").assertIsDisplayed()
        assertEquals(5, model.study.value?.position)
    }

    @Test
    fun shortBankStopsAtBothEndsDuringConsecutiveSwipes() {
        launch(size = 2)
        flicks("lessonBody", 6, true)
        ui.onNodeWithText("题目 1").assertIsDisplayed()
        assertEquals(1, model.study.value?.position)
        flicks("lessonBody", 6, false)
        ui.onNodeWithText("题目 0").assertIsDisplayed()
        assertEquals(0, model.study.value?.position)
    }

    @Test
    fun adjacentLibraryPagesNeverLeaveTheBankTitleInFront() {
        launch()
        ui.onNodeWithContentDescription("题库").performClick()
        val title = ui.onNodeWithText("原始题库").assertIsDisplayed()
        val start = title.fetchSemanticsNode().boundsInRoot
        repeat(2) {
            flicks("librarySections", 2, true)
            ui.onNodeWithText("考试").assertIsSelected()
            ui.onNodeWithText("试卷乙").assertIsDisplayed()
            title.assertDoesNotExist()
            ui.onNodeWithText("收藏甲").assertDoesNotExist()
            flicks("librarySections", 2, false)
            assertEquals(start, title.assertIsDisplayed().fetchSemanticsNode().boundsInRoot)
            ui.onNodeWithText("试卷乙").assertDoesNotExist()
        }
    }

    @Test
    fun switchingWorkspacesMidFlingKeepsTheChosenQuestionAndTab() {
        launch()
        val library = ui.onNodeWithContentDescription("题库")
        val lesson = ui.onNodeWithContentDescription("学习")
        ui.mainClock.autoAdvance = false
        try {
            ui.onNodeWithTag("lessonBody").performTouchInput { swipeLeft(width * .88f, width * .12f, 112) }
            ui.mainClock.advanceTimeBy(64)
            library.performClick()
            ui.mainClock.advanceTimeBy(144)
            ui.onNodeWithText("考试").performClick()
            ui.mainClock.advanceTimeBy(48)
            lesson.performClick()
        } finally {
            ui.mainClock.autoAdvance = true
        }
        ui.waitForIdle()
        ui.onNodeWithText("题目 1").assertIsDisplayed()
        library.performClick()
        ui.onNodeWithText("考试").assertIsSelected()
        ui.onNodeWithText("试卷乙").assertIsDisplayed()
        ui.onNodeWithText("收藏甲").assertDoesNotExist()
        ui.onNodeWithText("原始题库").assertDoesNotExist()
        flicks("librarySections", 1, false)
        ui.onNodeWithText("收藏甲").assertIsDisplayed()
    }

    @Test
    fun reversingWorkspaceTransitionKeepsOnlyTheFinalTitle() {
        launch()
        val library = ui.onNodeWithContentDescription("题库")
        val lesson = ui.onNodeWithContentDescription("学习")
        ui.mainClock.autoAdvance = false
        try {
            repeat(3) {
                library.performClick()
                ui.mainClock.advanceTimeBy(96)
                lesson.performClick()
                ui.mainClock.advanceTimeBy(80)
            }
        } finally {
            ui.mainClock.autoAdvance = true
        }
        ui.waitForIdle()
        lesson.assertIsSelected()
        ui.onNodeWithText("原始题库").assertIsDisplayed()
        ui.onNodeWithText("题目 0").assertIsDisplayed()
        library.performClick()
        ui.onNodeWithText("原始题库").assertIsDisplayed()
        ui.onNodeWithText("题目 0").assertDoesNotExist()
    }
}
