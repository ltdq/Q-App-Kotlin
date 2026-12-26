package org.cy.qna

import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.test.DeviceConfigurationOverride
import androidx.compose.ui.test.ForcedSize
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.click
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTextReplacement
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.swipeLeft
import androidx.compose.ui.test.swipeRight
import androidx.compose.ui.unit.DpSize
import androidx.compose.ui.unit.dp
import androidx.lifecycle.viewmodel.compose.viewModel
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test

class TabMotionTest {
    @get:Rule
    val ui = createComposeRule()

    private fun launchPhone() {
        ui.setContent {
            DeviceConfigurationOverride(DeviceConfigurationOverride.ForcedSize(DpSize(390.dp, 800.dp))) {
                val model = viewModel { StudyModel(":memory:") }
                QnaApp(model, onImport = {}, onExport = {})
            }
        }
        ui.waitUntil(8000) { ui.onAllNodes(hasText("收藏")).fetchSemanticsNodes().isNotEmpty() }
    }

    @Test
    fun floatingNavigationSelectsOnReleaseAndKeepsTapSupport() {
        launchPhone()
        val bar = ui.onNodeWithTag("phoneNavigation", useUnmergedTree = true)
        val library = ui.onNodeWithContentDescription("题库")
        val lesson = ui.onNodeWithContentDescription("学习")
        bar.performTouchInput {
            down(Offset(width * .75f, centerY))
            advanceEventTime(300)
            moveTo(Offset(width * .25f, centerY), 120)
        }
        library.assertIsSelected()
        ui.onNodeWithContentDescription("导入 JSON").assertIsDisplayed()
        bar.performTouchInput { up() }
        lesson.assertIsSelected()
        ui.onNodeWithText("查看讲解").assertIsDisplayed()
        bar.performTouchInput { swipeRight(startX = width * .25f, endX = width * .75f) }
        library.assertIsSelected()
        lesson.performTouchInput { click() }
        lesson.assertIsSelected()
        library.performTouchInput { click() }
        library.assertIsSelected()
    }

    @Test
    fun reversingOrCancellingNavigationDragKeepsTheCurrentPage() {
        launchPhone()
        val bar = ui.onNodeWithTag("phoneNavigation", useUnmergedTree = true)
        val library = ui.onNodeWithContentDescription("题库")
        val search = ui.onNodeWithTag("librarySearch")
        search.performTextReplacement("检索词")
        bar.performTouchInput {
            down(Offset(width * .75f, centerY))
            moveTo(Offset(width * .25f, centerY), 100)
            moveTo(Offset(width * .75f, centerY), 100)
            up()
        }
        library.assertIsSelected()
        bar.performTouchInput {
            down(Offset(width * .75f, centerY))
            moveTo(Offset(width * .25f, centerY), 100)
            cancel()
        }
        library.assertIsSelected()
        ui.onNodeWithText("检索词").assertIsDisplayed()
    }

    @Test
    fun swipingLibrarySectionsUpdatesTabsAndActionsWithoutLeavingTheLibrary() {
        launchPhone()
        val sections = ui.onNodeWithTag("librarySections")
        val banks = ui.onNode(hasText("题库") and !hasContentDescription("题库"))
        val favorites = ui.onNodeWithText("收藏")
        val exams = ui.onNodeWithText("考试")
        val library = ui.onNodeWithContentDescription("题库")
        val search = ui.onNodeWithTag("librarySearch")
        banks.assertIsSelected()
        library.assertIsSelected()
        sections.performTouchInput { swipeLeft() }
        favorites.assertIsSelected()
        ui.onNodeWithContentDescription("创建题单").assertIsDisplayed()
        sections.performTouchInput { swipeLeft() }
        exams.assertIsSelected()
        ui.onNodeWithContentDescription("创建考试").assertIsDisplayed()
        sections.performTouchInput { swipeLeft() }
        exams.assertIsSelected()
        library.assertIsSelected()
        sections.performTouchInput { swipeRight() }
        favorites.assertIsSelected()
        ui.onNodeWithContentDescription("创建题单").assertIsDisplayed()
        sections.performTouchInput { swipeRight() }
        banks.assertIsSelected()
        ui.onNodeWithContentDescription("导入 JSON").assertIsDisplayed()
        sections.performTouchInput { swipeRight() }
        banks.assertIsSelected()
        library.assertIsSelected()

        exams.performClick().assertIsSelected()
        search.performTextReplacement("查找样本")
        sections.performTouchInput { swipeRight() }
        favorites.assertIsSelected()
        ui.onNodeWithText("查找样本").assertIsDisplayed()
        ui.onNodeWithContentDescription("创建题单").assertIsDisplayed()
    }

    @Test
    fun reversingLibrarySwipeKeepsTheSelectedTabAndSearch() {
        launchPhone()
        ui.onNodeWithText("收藏").performClick()
        ui.onNodeWithTag("librarySearch").performTextReplacement("检索词")
        val sections = ui.onNodeWithTag("librarySections")
        val results = ui.onNodeWithTag("listResults")
        val start = results.fetchSemanticsNode().boundsInRoot
        for (sign in listOf(-1, 1)) {
            sections.performTouchInput {
                down(center)
                moveBy(Offset(sign * width * .20f, 0f), 48)
            }
            val first = results.fetchSemanticsNode().positionInRoot.x
            assertTrue((first - start.left) * sign > start.width * .12f)
            sections.performTouchInput { moveBy(Offset(sign * width * .10f, 0f), 32) }
            assertEquals(first + sign * start.width * .10f, results.fetchSemanticsNode().positionInRoot.x, 3f)
            ui.onNodeWithText("收藏").assertIsSelected()
            ui.onNodeWithContentDescription("创建题单").assertIsDisplayed()
            sections.performTouchInput {
                moveBy(Offset(-sign * width * .26f, 0f), 80)
                moveBy(Offset.Zero, 160)
                up()
            }
            assertEquals(start, results.fetchSemanticsNode().boundsInRoot)
            ui.onNodeWithText("收藏").assertIsSelected()
            ui.onNodeWithText("检索词").assertIsDisplayed()
            ui.onNodeWithContentDescription("创建题单").assertIsDisplayed()
        }
    }

    @Test
    fun phoneTabsAcceptTouchBeforeTheLibraryPageSettles() {
        launchPhone()
        val favorites = ui.onNodeWithText("收藏")
        val settled = favorites.fetchSemanticsNode().boundsInRoot
        ui.onNodeWithContentDescription("学习").performClick().assertIsSelected()
        favorites.assertDoesNotExist()
        ui.mainClock.autoAdvance = false
        try {
            ui.onNodeWithContentDescription("题库").performClick()
            ui.mainClock.advanceTimeBy(128)
            val moving = favorites.assertIsDisplayed().fetchSemanticsNode().boundsInRoot
            assertTrue("题库页应仍在滑入", moving.left > settled.left + 1f)
            // 语义点击会直接调用 onSelect，覆盖不了翻页与手指触摸的竞争。
            favorites.performTouchInput {
                down(center)
                moveBy(Offset(1f, 0f))
                up()
            }
            ui.mainClock.advanceTimeBy(32)
            favorites.assertIsSelected()
        } finally {
            ui.mainClock.autoAdvance = true
        }
        favorites.assertIsSelected()
        ui.onNodeWithContentDescription("创建题单").assertIsDisplayed()
    }
}
