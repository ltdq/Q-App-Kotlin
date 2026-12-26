package org.cy.qna

import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.DeviceConfigurationOverride
import androidx.compose.ui.test.ForcedSize
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.click
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasScrollToIndexAction
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isSelected
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.longClick
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performScrollToIndex
import androidx.compose.ui.test.performTextReplacement
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.swipeLeft
import androidx.compose.ui.test.swipeRight
import androidx.compose.ui.test.swipeUp
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.unit.DpSize
import androidx.compose.ui.unit.dp
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.test.platform.app.InstrumentationRegistry
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class LessonUiTest {
    @get:Rule
    val ui = createComposeRule()

    @get:Rule
    val directory = TemporaryFolder(InstrumentationRegistry.getInstrumentation().targetContext.cacheDir)

    private val firstStem = hasText("选择存储芯片内部存储单元", substring = true) and hasClickAction()
    private val secondStem = hasText("CPU 与存储器进行数据传输时", substring = true) and hasClickAction()
    private val sourceBank = hasText("未命名题库") and hasClickAction()
    private val banksTab = hasText("题库") and !hasContentDescription("题库")
    private val phone get() = ui.onAllNodes(hasContentDescription("题库")).fetchSemanticsNodes().isNotEmpty()

    private fun launch(
        onImport: (StudyModel) -> Unit = {},
        onExport: (Bank) -> Unit = {},
    ): Study {
        val context = InstrumentationRegistry.getInstrumentation().context
        lateinit var model: StudyModel
        ui.setContent {
            model = viewModel { StudyModel(":memory:") }
            QnaApp(
                model,
                onImport = {
                    if (model.study.value == null) {
                        model.importBank {
                            context.assets
                                .open("计算机组成原理.json")
                                .bufferedReader()
                                .use { it.readText() }
                        }
                    } else {
                        onImport(model)
                    }
                },
                onExport = onExport,
            )
        }
        awaitNode(hasTestTag("librarySearch"))
        ui.onNodeWithText("还没有题库").assertDoesNotExist()
        ui.onNodeWithText("没找到相关题库或题目").assertDoesNotExist()
        val tabletActions = ui.onNodeWithTag("tabletActions", useUnmergedTree = true)
        val emptyBar = if (phone) null else tabletActions.assertIsDisplayed().fetchSemanticsNode()
        if (emptyBar != null) {
            val panel = ui.onNodeWithTag("tabletPanel", useUnmergedTree = true).fetchSemanticsNode().boundsInRoot
            val toolbar = emptyBar.boundsInRoot
            assertEquals(panel.bottom, toolbar.bottom, 1f)
            assertTrue(toolbar.left > panel.right)
            assertNoPagingButtons()
            ui.onNodeWithText("查看讲解").assertIsDisplayed().assertIsNotEnabled()
        }
        ui.onNodeWithContentDescription("导入 JSON").assertIsDisplayed().performClick()
        awaitText("片选引脚")
        if (emptyBar != null) {
            assertEquals(emptyBar.id, tabletActions.fetchSemanticsNode().id)
            ui.onNodeWithText("查看讲解").assertIsEnabled()
            assertNoPagingButtons()
        }
        return checkNotNull(model.study.value)
    }

    private fun awaitText(label: String) = awaitNode(hasText(label))

    private fun awaitNode(matcher: SemanticsMatcher) {
        ui.waitUntil(timeoutMillis = 8000) {
            ui.onAllNodes(matcher).fetchSemanticsNodes().isNotEmpty()
        }
    }

    private fun assertNoPagingButtons() {
        ui.onNodeWithContentDescription("上一题").assertDoesNotExist()
        ui.onNodeWithContentDescription("下一题").assertDoesNotExist()
        ui.onNodeWithContentDescription("从头浏览").assertDoesNotExist()
    }

    private fun openLibrary() {
        if (phone) ui.onNodeWithContentDescription("题库").performClick()
        ui.onNodeWithTag("librarySearch").assertIsDisplayed()
    }

    private fun selectAndStudy(row: SemanticsMatcher) {
        ui.onNode(row).performClick()
        awaitNode(row and isSelected())
        if (phone) {
            ui.onNodeWithContentDescription("题库").assertIsSelected()
            ui.onNodeWithContentDescription("学习").performClick()
        }
    }

    private fun saveInNewList(name: String = "重点回顾") {
        ui.onNodeWithContentDescription("收藏本题").performClick()
        awaitText("新建题单")
        val existing = ui.onNodeWithText("已有题单").fetchSemanticsNode().boundsInRoot
        val create = ui.onNodeWithText("新建题单")
        assertTrue(existing.bottom <= create.fetchSemanticsNode().boundsInRoot.top)
        create.performClick()
        awaitNode(hasTestTag("newListName"))
        ui.onNodeWithTag("newListName").performTextReplacement(name)
        ui.onNodeWithText("创建").performClick()
        awaitNode(hasContentDescription("管理收藏"))
    }

    @Test
    fun importWaitsForConfirmationAndUsesTheEditedName() {
        val sample = Question(CHOICE, "导入后的题目", listOf(Option("甲", true), Option("乙")))
        var pending by mutableStateOf<BankImport?>(null)
        var confirmations = 0
        ui.setContent {
            val model = viewModel { StudyModel(":memory:") }
            CompositionLocalProvider(LocalBankImport provides pending) {
                QnaApp(
                    model,
                    onImport = {
                        pending =
                            BankImport("文件名称", dismiss = { pending = null }) { name ->
                                confirmations++
                                model.importBank(name) { QuestionFile.write(listOf(sample)) }
                            }
                    },
                    onExport = {},
                )
            }
        }
        awaitNode(hasTestTag("librarySearch"))
        val add = ui.onNodeWithContentDescription("导入 JSON")
        val suggested = hasTestTag("importName") and hasText("文件名称")
        add.performClick()
        awaitNode(suggested)
        ui.onNode(suggested).performTextReplacement("放弃导入")
        ui.onNodeWithText("取消").performClick()
        ui.onNodeWithTag("importName").assertDoesNotExist()
        ui.runOnIdle { assertEquals(0, confirmations) }

        add.performClick()
        awaitNode(suggested)
        ui.onNode(suggested).performTextReplacement("自定义题库")
        ui.onNodeWithText("导入").performClick()
        awaitText(sample.stem)
        ui.onNode(hasText("自定义题库") and !hasClickAction()).assertIsDisplayed()
        ui.runOnIdle { assertEquals(1, confirmations) }
    }

    @Test
    fun emptyPhoneKeepsBothPagesAndResizesItsActionBar() {
        var imports = 0
        ui.setContent {
            DeviceConfigurationOverride(DeviceConfigurationOverride.ForcedSize(DpSize(390.dp, 800.dp))) {
                val model = viewModel { StudyModel(":memory:") }
                QnaApp(model, onImport = { imports++ }, onExport = {})
            }
        }
        awaitNode(hasTestTag("librarySearch"))
        val library = ui.onNodeWithContentDescription("题库")
        val lesson = ui.onNodeWithContentDescription("学习")
        val navigation = ui.onNodeWithTag("phoneNavigation", useUnmergedTree = true)
        val actions = ui.onNodeWithTag("phoneActions", useUnmergedTree = true)
        library.assertIsDisplayed().assertIsSelected()
        assertTrue(lesson.fetchSemanticsNode().boundsInRoot.left < library.fetchSemanticsNode().boundsInRoot.left)
        val wideNavigation = navigation.fetchSemanticsNode().boundsInRoot
        val plus = actions.fetchSemanticsNode().boundsInRoot
        assertEquals(plus.height, plus.width, 1f)
        assertTrue(wideNavigation.right < plus.left)
        val search = ui.onNodeWithTag("librarySearch").assertIsDisplayed().fetchSemanticsNode()
        ui.onNodeWithText("搜索", useUnmergedTree = true).assertIsDisplayed()
        val favorites = ui.onNodeWithText("收藏").assertIsDisplayed()
        assertTrue(search.boundsInRoot.bottom <= favorites.fetchSemanticsNode().boundsInRoot.top)
        val importBank = ui.onNodeWithContentDescription("导入 JSON")
        val addId = importBank.assertIsDisplayed().fetchSemanticsNode().id
        val createList = ui.onNodeWithContentDescription("创建题单")
        createList.assertDoesNotExist()
        favorites.performClick().assertIsSelected()
        importBank.assertDoesNotExist()
        ui.onNodeWithText("创建题单").assertDoesNotExist()
        assertEquals(addId, createList.assertIsDisplayed().fetchSemanticsNode().id)
        assertEquals(plus, actions.fetchSemanticsNode().boundsInRoot)
        createList.performClick()
        awaitNode(hasTestTag("newListName"))
        ui.onNodeWithTag("newListName").performTextReplacement("空题单")
        ui.onNodeWithText("创建").performClick()
        awaitNode(hasText("空题单") and hasText("0 题"))
        ui.runOnIdle { assertEquals(0, imports) }
        ui.onNode(banksTab).performClick().assertIsSelected()
        assertEquals(addId, importBank.assertIsDisplayed().fetchSemanticsNode().id)
        createList.assertDoesNotExist()

        lesson.performClick().assertIsSelected()
        ui.onNodeWithTag("librarySearch").assertDoesNotExist()
        ui.onNodeWithContentDescription("导入 JSON").assertDoesNotExist()
        assertNoPagingButtons()
        ui.onNodeWithText("查看讲解").assertIsDisplayed().assertIsNotEnabled()
        ui.onRoot().performTouchInput { swipeLeft() }
        lesson.assertIsSelected()
        val narrowNavigation = navigation.fetchSemanticsNode().boundsInRoot
        val toolbar = actions.fetchSemanticsNode().boundsInRoot
        assertTrue(narrowNavigation.width < wideNavigation.width)
        assertTrue(narrowNavigation.right < toolbar.left)
        assertTrue(toolbar.width > plus.width)

        library.performClick().assertIsSelected()
        ui.onNodeWithTag("librarySearch").assertIsDisplayed()
        assertEquals(plus.width, actions.fetchSemanticsNode().boundsInRoot.width, 1f)
        ui.onRoot().performTouchInput { swipeRight() }
        library.assertIsSelected()
        ui.onNode(banksTab).assertIsSelected()
        importBank.assertIsDisplayed().performClick()
        ui.runOnIdle { assertEquals(1, imports) }
    }

    @Test
    fun draggingMovesTheQuestionBeforeReleaseAndReversingKeepsTheAnswer() {
        launch()
        ui.onNodeWithText("查看讲解").performClick()
        awaitText("正确答案是地址引脚")
        val body = ui.onNodeWithTag("lessonBody")
        val width = body.fetchSemanticsNode().boundsInRoot.width
        val choice = ui.onNodeWithText("片选引脚")

        fun right() = choice.fetchSemanticsNode().boundsInRoot.right

        val start = right()
        body.performTouchInput {
            down(Offset(width * .8f, centerY))
            moveBy(Offset(-width * .16f, 0f), 48)
        }
        val first = right()
        assertTrue("松手前选项应随题目移动", first < start - width * .08f)
        body.performTouchInput { moveBy(Offset(-width * .20f, 0f), 48) }
        assertEquals(first - width * .20f, right(), 3f)
        body.performTouchInput { moveBy(Offset(width * .20f, 0f), 48) }
        assertEquals(first, right(), 3f)
        body.performTouchInput {
            moveBy(Offset(width * .12f, 0f), 48)
            moveBy(Offset.Zero, 160)
            up()
        }
        assertEquals(start, right(), 1f)
        ui.onNodeWithText("正确答案是地址引脚").assertIsDisplayed()
    }

    @Test
    fun aShortFlickTurnsOneQuestionWhileASlowShortDragReturns() {
        launch()
        val body = ui.onNodeWithTag("lessonBody")
        body.performTouchInput { swipeLeft(startX = width * .7f, endX = width * .6f, durationMillis = 600) }
        ui.onNodeWithText("片选引脚").assertIsDisplayed()
        body.performTouchInput { swipeLeft(startX = width * .7f, endX = width * .6f, durationMillis = 48) }
        awaitText("数据总线")
        ui.onNodeWithText("数据总线").assertIsDisplayed()
        ui.onNodeWithText("查看讲解").assertIsDisplayed()
    }

    @Test
    fun grabbingASettlingQuestionCanBringItBackWithoutSavingThePreview() {
        launch()
        val body = ui.onNodeWithTag("lessonBody")
        val width = body.fetchSemanticsNode().boundsInRoot.width
        val choice = ui.onNodeWithText("片选引脚")
        val start = choice.fetchSemanticsNode().boundsInRoot.right
        ui.mainClock.autoAdvance = false
        try {
            body.performTouchInput {
                down(Offset(width * .8f, centerY))
                moveBy(Offset(-width * .57f, 0f), 96)
                moveBy(Offset.Zero, 160)
                up()
            }
            ui.mainClock.advanceTimeBy(64)
            val moving = choice.fetchSemanticsNode().boundsInRoot.right
            assertTrue(moving < start - width * .54f)
            body.performTouchInput {
                down(Offset(width * .12f, centerY))
                moveBy(Offset(width * .17f, 0f), 16)
            }
            ui.mainClock.advanceTimeBy(32)
            val grabbed = choice.fetchSemanticsNode().boundsInRoot.right
            assertTrue("start=$start moving=$moving grabbed=$grabbed width=$width", grabbed > moving + width * .08f)
            body.performTouchInput {
                moveBy(Offset(width * .60f, 0f), 80)
                up()
            }
        } finally {
            ui.mainClock.autoAdvance = true
        }
        choice.assertIsDisplayed()
        assertEquals(start, choice.fetchSemanticsNode().boundsInRoot.right, 1f)
        ui.onNodeWithContentDescription("题目目录").performClick()
        awaitNode(firstStem and hasText("当前"))
    }

    @Test
    fun cancellingABackwardDragLeavesTheNextSwipeAvailable() {
        launch()
        val body = ui.onNodeWithTag("lessonBody")
        body.performTouchInput { swipeLeft() }
        awaitText("数据总线")
        body.performTouchInput {
            down(center)
            moveBy(Offset(width * .36f, 0f), 120)
            moveBy(Offset.Zero, 180)
            up()
        }
        ui.onNodeWithText("数据总线").assertIsDisplayed()
        body.performTouchInput { swipeRight() }
        awaitText("片选引脚")
        ui.onNodeWithText("地址引脚").performClick()
        awaitText("收起讲解")
    }

    @Test
    fun phoneSwipesStopAtBothEndsAndKeepExplanation() {
        val options = listOf(Option("甲", true), Option("乙"))
        val questions = List(3) { Question(CHOICE, "练习第 ${it + 1} 题", options) }
        val data = QuestionFile.write(questions)
        ui.setContent {
            DeviceConfigurationOverride(DeviceConfigurationOverride.ForcedSize(DpSize(390.dp, 800.dp))) {
                val model = viewModel { StudyModel(":memory:").apply { importBank { data } } }
                QnaApp(model, onImport = {}, onExport = {})
            }
        }
        awaitText(questions.first().stem)
        val body = ui.onNodeWithTag("lessonBody")
        val lesson = ui.onNodeWithContentDescription("学习")
        assertNoPagingButtons()
        ui.onNodeWithText("查看讲解").performClick()
        awaitText("收起讲解")
        body.performTouchInput { swipeRight() }
        ui.onNodeWithText(questions.first().stem).assertIsDisplayed()
        ui.onNodeWithText("收起讲解").assertIsDisplayed()
        body.performTouchInput { swipeLeft() }
        awaitText(questions[1].stem)
        ui.onNodeWithText("查看讲解").assertIsDisplayed()
        lesson.assertIsSelected()
        body.performTouchInput { swipeRight() }
        awaitText(questions.first().stem)
        body.performTouchInput { swipeLeft() }
        awaitText(questions[1].stem)
        body.performTouchInput { swipeLeft() }
        awaitText(questions.last().stem)
        assertNoPagingButtons()
        ui.onNodeWithText("查看讲解").performClick()
        awaitText("收起讲解")
        body.performTouchInput { swipeLeft() }
        ui.onNodeWithText(questions.last().stem).assertIsDisplayed()
        ui.onNodeWithText("收起讲解").assertIsDisplayed()
        lesson.assertIsSelected()
        ui.onNodeWithTag("librarySearch").assertDoesNotExist()
    }

    @Test
    fun opensLastStudiedBankAndQuestionOnLaunch() {
        val path = directory.newFile("resume.db").absolutePath
        val options = listOf(Option("甲", true), Option("乙"))
        val first = Question(CHOICE, "起始题目", options)
        val last = first.copy(stem = "上次停留的题目")
        Library(path).use { library ->
            library.initialize()
            val bank = library.importBank(QuestionFile.write(listOf(first, last)), "上次学习的题库")
            library.importBank(QuestionFile.write(listOf(first)), "另一个题库")
            library.saveProgress(library.select(bank.bank.id).focus(1).respond(1))
        }
        ui.setContent {
            val model = viewModel { StudyModel(path) }
            QnaApp(model, onImport = {}, onExport = {})
        }
        awaitText(last.stem)
        val title = ui.onNode(hasText("上次学习的题库") and !hasClickAction()).assertIsDisplayed()
        val directoryButton = ui.onNodeWithContentDescription("题目目录")
        assertEquals(
            title
                .fetchSemanticsNode()
                .boundsInRoot.center.y,
            directoryButton
                .fetchSemanticsNode()
                .boundsInRoot.center.y,
            1f,
        )
        ui.onNodeWithText("你选择了乙，正确答案是甲").assertIsDisplayed()
        ui.onNodeWithText(first.stem).assertDoesNotExist()
        if (phone) {
            ui.onNodeWithContentDescription("学习").assertIsSelected()
        } else {
            ui.onNode(hasText("上次学习的题库") and isSelected()).assertIsDisplayed()
        }
    }

    @Test
    fun renameThenRemoveLastBank() {
        val study = launch()
        ui.onNodeWithText("共 ${study.bank.size} 题").assertDoesNotExist()
        openLibrary()
        val row = ui.onNode(sourceBank and hasText("${study.bank.size} 题"))
        val bounds = row.fetchSemanticsNode().boundsInRoot
        val touchX = bounds.width * .2f
        row.performTouchInput { longClick(center.copy(x = touchX)) }
        awaitText("重命名")
        val first = ui.onNodeWithText("重命名").fetchSemanticsNode().boundsInRoot
        assertEquals(with(ui.density) { 16.dp.toPx() }, first.top - bounds.bottom, 2f)
        assertEquals(bounds.left + touchX + with(ui.density) { 7.dp.toPx() }, first.left, 2f)
        ui.onNodeWithText("重命名").performClick()
        awaitText("保存")
        ui.onNodeWithTag("bankName").performTextReplacement("我的题库")
        ui.onNodeWithText("保存").performClick()
        val renamed = hasText("我的题库") and isSelected()
        awaitNode(renamed)
        ui.onNode(renamed).performTouchInput { longClick() }
        awaitText("移除题库")
        ui.onNodeWithText("移除题库").performClick()
        awaitText("移除「我的题库」？")
        ui.onNodeWithText("移除").performClick()
        ui.waitUntil(timeoutMillis = 8000) { ui.onAllNodes(renamed).fetchSemanticsNodes().isEmpty() }
        awaitNode(hasTestTag("librarySearch"))
        ui.onNodeWithText("还没有题库").assertDoesNotExist()
        if (phone) {
            ui.onNodeWithContentDescription("题库").assertIsSelected()
            ui.onNodeWithContentDescription("学习").assertIsDisplayed()
        } else {
            ui.onNodeWithText("Q&A").assertDoesNotExist()
            ui.onNodeWithContentDescription("收起侧栏").performClick()
            val open = ui.onNodeWithContentDescription("打开题库")
            ui.onNodeWithText("Q&A").assertDoesNotExist()
            open.performClick()
            ui.onNodeWithContentDescription("导入题库").assertDoesNotExist()
        }
        ui.onNodeWithContentDescription("导入 JSON").assertIsDisplayed().performClick()
        awaitText("片选引脚")
        if (phone) ui.onNodeWithContentDescription("学习").assertIsSelected()
    }

    @Test
    fun importAfterReopeningAndExportInactiveBankWithoutSwitching() {
        var exported: Bank? = null
        launch(
            onImport = { model ->
                model.importBank {
                    QuestionFile.write(
                        listOf(
                            model.study.value!!
                                .current.question,
                        ),
                    )
                }
            },
            onExport = { exported = it },
        )
        openLibrary()
        if (phone) {
            ui.onNodeWithContentDescription("学习").performClick()
            awaitText("片选引脚")
            ui.onNodeWithContentDescription("导入 JSON").assertDoesNotExist()
            ui.onNodeWithContentDescription("学习").assertIsSelected()
            openLibrary()
        } else {
            val title = ui.onNode(hasText("未命名题库") and !hasClickAction())
            val expanded = title.assertIsDisplayed().fetchSemanticsNode()
            val expandedLeft = expanded.boundsInRoot.left
            val collapse = ui.onNodeWithContentDescription("收起侧栏")
            val toggleId = collapse.fetchSemanticsNode().id
            collapse.performClick()
            collapse.assertDoesNotExist()
            val open = ui.onNodeWithContentDescription("打开题库").assertIsDisplayed()
            assertEquals(toggleId, open.fetchSemanticsNode().id)
            val collapsed = title.assertIsDisplayed().fetchSemanticsNode()
            assertEquals(expanded.id, collapsed.id)
            assertEquals(
                collapsed.boundsInRoot.center.y,
                open
                    .fetchSemanticsNode()
                    .boundsInRoot.center.y,
                2f,
            )
            assertTrue(collapsed.boundsInRoot.left < expandedLeft)
            open.performClick()
            assertEquals(expandedLeft, title.fetchSemanticsNode().boundsInRoot.left, 1f)
            ui.onNodeWithContentDescription("导入题库").assertDoesNotExist()
            ui.onNodeWithContentDescription("收起题库").performClick()
            ui.onNode(sourceBank).assertDoesNotExist()
        }
        ui.onNodeWithContentDescription("导入 JSON").assertIsDisplayed().performClick()
        if (!phone && ui.onAllNodes(hasContentDescription("展开题库")).fetchSemanticsNodes().isNotEmpty()) {
            ui.onNodeWithContentDescription("展开题库").performClick()
        }
        val imported = hasText("未命名题库 2") and isSelected()
        awaitNode(imported)
        ui.onNodeWithContentDescription("导出当前题库").assertDoesNotExist()
        ui.onNodeWithText("导出题库").assertDoesNotExist()
        ui.onNode(sourceBank).performTouchInput { longClick() }
        awaitText("导出题库")
        ui.onNodeWithText("导出题库").performClick()
        ui.onNode(imported).assertIsDisplayed()
        ui.runOnIdle { assertEquals("未命名题库", exported?.name) }
    }

    @Test
    fun searchingAnalysisOpensTheMatchingQuestionInAnInactiveBank() {
        val path = directory.newFile("search.db").absolutePath
        val first = Question(CHOICE, "太阳从哪边升起？", listOf(Option("东方", true), Option("西方")))
        val target =
            Question(
                CHOICE,
                "月球绕哪颗行星运行？",
                listOf(Option("地球", true), Option("火星")),
                analysis = "月球是地球的天然卫星。",
            )
        val current = Question(CHOICE, "地图上通常用哪边表示东？", listOf(Option("右侧", true), Option("左侧")))
        Library(path).use { library ->
            library.initialize()
            library.importBank(QuestionFile.write(listOf(first, target)), "天文常识")
            library.importBank(QuestionFile.write(listOf(current)), "读图")
        }
        ui.setContent {
            val model = viewModel { StudyModel(path) }
            QnaApp(model, onImport = {}, onExport = {})
        }
        awaitText(current.stem)
        openLibrary()
        ui.onNodeWithTag("librarySearch").performTextReplacement("天然卫星")
        val result = hasText(target.stem, substring = true) and hasClickAction()
        awaitNode(result)
        ui.onNode(result).performScrollTo().performClick()
        awaitNode(hasText("天文常识") and !hasClickAction())
        awaitNode(hasText(target.stem) and !hasClickAction())
        ui.onNodeWithText("地球").assertIsDisplayed()
        if (phone) ui.onNodeWithContentDescription("学习").assertIsSelected()
    }

    @Test
    fun librarySearchLoadsMoreThanOnePage() {
        val path = directory.newFile("pages.db").absolutePath
        val options = listOf(Option("甲", true), Option("乙"))
        val data = List(80) { Question(CHOICE, "匹配样本 $it", options) }
        Library(path).use { db ->
            db.initialize()
            db.importBank(QuestionFile.write(data), "未命名题库")
        }
        ui.setContent {
            val model = viewModel { StudyModel(path) }
            QnaApp(model, onImport = {}, onExport = {})
        }
        awaitText(data.first().stem)
        openLibrary()
        val search = ui.onNodeWithTag("librarySearch")
        search.performTextReplacement("未命名")
        awaitNode(sourceBank)
        search.performTextReplacement("单选题")
        awaitNode(hasText(data.first().stem) and hasClickAction())
        val list = ui.onNodeWithTag("bankResults")
        list.performScrollToIndex(63)
        val next = hasText(data[64].stem) and hasClickAction()
        awaitNode(next)
        ui.onNode(next).performScrollTo().performClick()
        awaitNode(hasText(data[64].stem) and !hasClickAction())
    }

    @Test
    fun librarySectionsSeparateImportedBanksAndCustomLists() {
        launch()
        saveInNewList()
        ui.onNodeWithText("片选引脚").assertIsDisplayed()
        ui.onNode(hasText("未命名题库") and !hasClickAction()).assertIsDisplayed()
        ui.onNodeWithTag("lessonBody").performTouchInput { swipeLeft() }
        awaitText("数据总线")
        openLibrary()
        val search = ui.onNodeWithTag("librarySearch")
        val custom = hasText("重点回顾") and hasText("1 题")
        val saved = ui.onNode(custom)
        val banks = ui.onNode(banksTab)
        val favorites = ui.onNodeWithText("收藏")
        search.performTextReplacement("无此题库")
        awaitText("没找到相关题库或题目")
        ui.onNodeWithText("没找到相关题库或题目").assertIsDisplayed()
        ui.onNodeWithContentDescription("清空搜索").performClick()
        awaitNode(sourceBank)
        ui.onNode(sourceBank).assertIsDisplayed()
        if (phone) {
            saved.assertDoesNotExist()
            favorites.performClick().assertIsSelected()
            ui.onNode(sourceBank).assertDoesNotExist()
            saved.assertIsDisplayed()
            banks.performClick().assertIsSelected()
            saved.assertDoesNotExist()
        } else {
            fun toggle(
                title: String,
                expanded: Boolean,
            ) {
                val action = if (expanded) "收起$title" else "展开$title"
                val header = ui.onNode(hasText(title) and hasContentDescription(action) and hasClickAction())
                val bounds = header.assertIsDisplayed().fetchSemanticsNode().boundsInRoot
                assertTrue(bounds.height >= with(ui.density) { 48.dp.roundToPx() })
                val label = ui.onNodeWithText(title, useUnmergedTree = true).fetchSemanticsNode().boundsInRoot
                val x = if (expanded) label.center.x else label.right + with(ui.density) { 10.dp.toPx() }
                header.performTouchInput { click(center.copy(x = x - bounds.left)) }
            }
            toggle("题库", true)
            ui.onNode(sourceBank).assertDoesNotExist()
            saved.assertIsDisplayed()
            toggle("题库", false)
            toggle("收藏", true)
            saved.assertDoesNotExist()
            ui.onNode(sourceBank).assertIsDisplayed()
            toggle("收藏", false)
        }
        if (phone) favorites.performClick()
        ui.onNode(firstStem).assertDoesNotExist()
        search.performTextReplacement("948137265")
        val noResults = if (phone) "没找到相关收藏" else "没找到相关题库或题目"
        awaitText(noResults)
        ui.onNodeWithText(noResults).assertIsDisplayed()
        saved.assertDoesNotExist()
        search.performTextReplacement("重点回顾")
        awaitNode(custom)
        saved.assertIsDisplayed()
        if (phone) banks.performClick()
        search.performTextReplacement("存储器连接")
        awaitNode(firstStem)
        ui.onNode(firstStem).performScrollTo().performClick()
        awaitText("片选引脚")
        ui.onNodeWithContentDescription("管理收藏").assertIsDisplayed()
    }

    @Test
    fun existingListCanAddAndRemoveAnotherQuestionWithoutSwitchingBanks() {
        launch()
        saveInNewList()
        ui.onNodeWithTag("lessonBody").performTouchInput { swipeLeft() }
        awaitText("数据总线")
        if (!phone) ui.onNodeWithContentDescription("收起收藏").performClick()

        fun toggleMembership(action: String) {
            ui.onNodeWithContentDescription(action).performClick()
            awaitText("已有题单")
            ui.onNodeWithText("已有题单").performClick()
            awaitText("重点回顾")
            ui.onNodeWithText("重点回顾").performClick()
        }

        toggleMembership("收藏本题")
        awaitNode(hasContentDescription("管理收藏"))
        ui.onNodeWithText("数据总线").assertIsDisplayed()
        toggleMembership("管理收藏")
        awaitNode(hasContentDescription("收藏本题"))
        ui.onNodeWithText("数据总线").assertIsDisplayed()
        ui.onNodeWithTag("lessonBody").performTouchInput { swipeRight(startX = width * .4f) }
        awaitText("片选引脚")
        ui.onNodeWithContentDescription("管理收藏").assertIsDisplayed()
        ui.onNode(hasText("未命名题库") and !hasClickAction()).assertIsDisplayed()
    }

    @Test
    fun creatingAListFromSelectedQuestionsPreservesTheSourcePosition() {
        val source = launch()
        ui.onNodeWithTag("lessonBody").performTouchInput { swipeLeft() }
        awaitText("数据总线")
        openLibrary()
        if (phone) {
            ui.onNodeWithText("收藏").performClick()
            ui.onNodeWithContentDescription("导入 JSON").assertDoesNotExist()
        } else {
            ui.onNodeWithContentDescription("收起收藏").performClick()
        }
        ui.onNodeWithContentDescription("创建题单").assertIsDisplayed().performClick()
        awaitNode(hasTestTag("listName"))
        ui.onNodeWithText("创建").assertIsNotEnabled()
        ui.onNodeWithText("已选 0 题").assertIsDisplayed()
        ui.onNodeWithTag("listName").performTextReplacement("重点回顾")
        ui.onNodeWithText("创建").assertIsEnabled()
        ui.onNodeWithTag("listSearch").performTextReplacement("片选引脚")
        ui.onNodeWithTag("pick:${source.items[1].id}").assertDoesNotExist()
        ui.onNodeWithTag("pick:${source.items[0].id}").performClick()
        ui.onNodeWithText("已选 1 题").assertIsDisplayed()
        ui.onNodeWithText("创建").performClick()
        if (phone) {
            ui.onNodeWithText("收藏").assertIsSelected()
        } else if (ui.onAllNodes(hasContentDescription("展开收藏")).fetchSemanticsNodes().isNotEmpty()) {
            ui.onNodeWithContentDescription("展开收藏").performClick()
        }
        val created = hasText("重点回顾") and hasText("1 题")
        awaitNode(created)
        ui.onNode(created and isSelected()).assertDoesNotExist()
        selectAndStudy(created)
        awaitText("片选引脚")
        ui.onNode(hasText("重点回顾") and !hasClickAction()).assertIsDisplayed()
        ui.onNodeWithContentDescription("管理收藏").assertIsDisplayed()
        openLibrary()
        if (phone) ui.onNode(banksTab).performClick()
        selectAndStudy(sourceBank)
        awaitText("数据总线")
        ui.onNodeWithContentDescription("收藏本题").assertIsDisplayed()
        ui.onNodeWithTag("lessonBody").performTouchInput { swipeRight(startX = width * .4f) }
        awaitText("片选引脚")
        ui.onNodeWithContentDescription("管理收藏").assertIsDisplayed()
    }

    @Test
    fun importNamesAndValidationMessagesUseResources() {
        val valid = Question(CHOICE, "样本", listOf(Option("甲", true), Option("乙")))
        val data = QuestionFile.write(listOf(valid))
        val messages = mutableListOf<String>()
        lateinit var model: StudyModel
        ui.setContent {
            model = viewModel { StudyModel(":memory:") }
            LaunchedEffect(model) { model.messages.collect { messages.add(it) } }
        }
        ui.waitUntil(8000) { model.loaded.value }
        for (name in listOf("未命名题库", "未命名题库 2", "未命名题库 3")) {
            ui.runOnIdle { model.importBank(" ") { data } }
            ui.waitUntil(8000) {
                model.study.value
                    ?.bank
                    ?.name == name
            }
        }
        ui.runOnIdle { model.importBank { QuestionFile.write(listOf(valid, valid.copy(stem = ""))) } }
        ui.waitUntil(8000) { messages.size == 4 }
        ui.runOnIdle {
            assertEquals("已将 1 道题导入「未命名题库 3」", messages[2])
            assertEquals("数组第 2 项缺少题干。", messages.last())
            assertEquals(3, model.banks.value.size)
        }
    }

    @Test
    fun longQuestionKeepsOnlyTheTwoEndpointLayoutsDuringFlight() {
        val stem = "存储器按顺序访问一段连续地址时，如何让多个存储模块交替工作？".repeat(5)
        val row = Question(CHOICE, stem, listOf(Option("甲", true), Option("乙")))
        ui.setContent {
            DeviceConfigurationOverride(DeviceConfigurationOverride.ForcedSize(DpSize(1024.dp, 768.dp))) {
                val model = viewModel { StudyModel(":memory:").apply { importBank { QuestionFile.write(listOf(row)) } } }
                QnaApp(model, onImport = {}, onExport = {})
            }
        }
        awaitText(stem)

        fun layouts() =
            ui.onAllNodes(hasText(stem), useUnmergedTree = true).fetchSemanticsNodes().mapNotNull { node ->
                val results = mutableListOf<TextLayoutResult>()
                val getLayout =
                    node.config
                        .getOrNull(SemanticsActions.GetTextLayoutResult)
                        ?.action
                if (getLayout?.invoke(results) != true) return@mapNotNull null
                results.firstOrNull()?.let { layout ->
                    Triple(
                        layout.layoutInput.constraints.maxWidth,
                        layout.layoutInput.style.fontSize,
                        List(layout.lineCount) { layout.getLineEnd(it) },
                    )
                }
            }
        val full = layouts().single()
        assertTrue(full.third.size > 2)
        ui.onNodeWithContentDescription("题目目录").performClick()
        awaitNode(hasTestTag("directorySearch"))
        val preview = layouts().first { it.third.size == 2 }
        assertTrue(full.first != preview.first)
        val endpoints = setOf(full, preview)

        fun checkFlight() {
            var inMotion = false
            repeat(12) {
                ui.mainClock.advanceTimeBy(16)
                val visible = layouts()
                if (visible.size > 2) inMotion = true
                assertTrue("动画产生了中间排版：$visible", endpoints.containsAll(visible))
            }
            assertTrue("应采样到过渡层", inMotion)
        }
        try {
            ui.mainClock.autoAdvance = false
            ui.onNodeWithContentDescription("关闭目录").performClick()
            checkFlight()
            ui.mainClock.autoAdvance = true
            ui.waitForIdle()
            ui.mainClock.autoAdvance = false
            ui.onNodeWithContentDescription("题目目录").performClick()
            checkFlight()
        } finally {
            ui.mainClock.autoAdvance = true
        }
    }

    @Test
    fun directoryCardMovesBeforeListPlacementAndReversesInFlight() {
        launch()
        val button = ui.onNodeWithContentDescription("题目目录")
        val position = button.fetchSemanticsNode().boundsInRoot.center
        val card = ui.onNodeWithTag("lessonCard", useUnmergedTree = true)
        val origin = card.fetchSemanticsNode().positionInRoot.y
        val flight = ui.onNodeWithTag("directoryFlight", useUnmergedTree = true)

        fun top() = flight.fetchSemanticsNode().positionInRoot.y

        fun toggle() = ui.onRoot().performTouchInput { click(position) }

        ui.mainClock.autoAdvance = false
        try {
            toggle()
            ui.mainClock.advanceTimeBy(32)
            assertTrue("目录排版期间原卡应该已起步", card.fetchSemanticsNode().positionInRoot.y > origin)
            ui.mainClock.advanceTimeBy(96)
            val outgoing = top()
            assertTrue(outgoing > origin)
            toggle()
            ui.mainClock.advanceTimeBy(112)
            val returning = top()
            assertTrue("反向后应回到两个端点之间 $origin → $outgoing → $returning", returning > origin && returning < outgoing)
            toggle()
            ui.mainClock.advanceTimeBy(16)
            assertEquals(returning, top(), (outgoing - origin) * .35f)
            ui.mainClock.advanceTimeBy(112)
            assertTrue(top() > returning)
        } finally {
            ui.mainClock.autoAdvance = true
        }
        ui.onNode(firstStem and hasText("当前")).assertIsDisplayed()
        ui.onNodeWithContentDescription("关闭目录").performClick()
        assertEquals(origin, card.fetchSemanticsNode().positionInRoot.y, 1f)
    }

    @Test
    fun directoryReversalKeepsSearchUntilCompletelyClosed() {
        launch()
        val button = ui.onNodeWithContentDescription("题目目录")
        val position = button.fetchSemanticsNode().boundsInRoot.center
        button.performClick()
        val search = ui.onNodeWithTag("directorySearch")
        search.performTextReplacement("存储单元的引脚")
        ui.waitUntil(8000) { ui.onAllNodes(secondStem).fetchSemanticsNodes().isEmpty() }
        ui.onNode(firstStem).assertIsDisplayed()
        ui.mainClock.autoAdvance = false
        try {
            ui.onNodeWithContentDescription("关闭目录").performClick()
            ui.mainClock.advanceTimeBy(96)
            ui.onRoot().performTouchInput { click(position) }
        } finally {
            ui.mainClock.autoAdvance = true
        }
        val query = hasTestTag("directorySearch") and hasText("存储单元的引脚")
        ui.onNode(query).assertIsDisplayed()
        ui.onNodeWithContentDescription("关闭目录").performClick()
        button.performClick()
        ui.onNode(query).assertDoesNotExist()
        ui.onNode(secondStem).assertIsDisplayed()
    }

    @Test
    fun directoryAcceptsPressAcrossBothLandingFrames() {
        launch()
        val button = ui.onNodeWithContentDescription("题目目录")
        val position = button.fetchSemanticsNode().boundsInRoot.center
        val close = ui.onNodeWithContentDescription("关闭目录")
        val root = ui.onRoot()

        fun pressAcrossLanding() {
            root.performTouchInput { down(position) }
            ui.mainClock.advanceTimeBy(176)
            root.performTouchInput { up() }
            ui.mainClock.advanceTimeBy(800)
        }

        ui.mainClock.autoAdvance = false
        try {
            for (delay in listOf(256L, 320L, 400L, 464L, 528L)) {
                button.performClick()
                ui.mainClock.advanceTimeBy(delay)
                pressAcrossLanding()
                close.assertDoesNotExist()
                button.performClick()
                ui.mainClock.advanceTimeBy(800)
                close.performClick()
                ui.mainClock.advanceTimeBy(delay)
                pressAcrossLanding()
                close.assertIsDisplayed()
                close.performClick()
                ui.mainClock.advanceTimeBy(800)
            }
        } finally {
            ui.mainClock.autoAdvance = true
        }
        ui.onNodeWithText("片选引脚").assertIsDisplayed()
    }

    @Test
    fun directoryDragTakesOverDuringLanding() {
        launch()
        ui.mainClock.autoAdvance = false
        try {
            ui.onNodeWithContentDescription("题目目录").performClick()
            ui.mainClock.advanceTimeBy(272)
            val row = ui.onNode(secondStem)
            val before = row.fetchSemanticsNode().positionInRoot.y
            ui.onNodeWithTag("directoryList").performTouchInput {
                down(center)
                moveBy(Offset(0f, -height * .14f), 48)
            }
            ui.mainClock.advanceTimeBy(48)
            assertTrue("目录应在回弹结束前就能滚动", row.fetchSemanticsNode().positionInRoot.y < before - 90f)
            ui.onNodeWithTag("directoryList").performTouchInput { up() }
        } finally {
            ui.mainClock.autoAdvance = true
        }
        ui.onNodeWithContentDescription("关闭目录").performClick()
        ui.onNodeWithText("片选引脚").assertIsDisplayed()
    }

    @Test
    fun directoryHandoffKeepsTheCardAlignedAfterReversing() {
        launch()
        val button = ui.onNodeWithContentDescription("题目目录")
        val position = button.fetchSemanticsNode().boundsInRoot.center
        button.performClick()
        val row = ui.onNode(firstStem and hasText("当前"))
        val settled = row.fetchSemanticsNode().positionInRoot.y
        val flight = ui.onNodeWithTag("directoryFlight", useUnmergedTree = true)
        ui.mainClock.autoAdvance = false
        try {
            ui.onNodeWithContentDescription("关闭目录").performClick()
            ui.mainClock.advanceTimeBy(112)
            ui.onRoot().performTouchInput { click(position) }
            ui.mainClock.advanceTimeBy(192)
            flight.assertExists()
            var before = flight.fetchSemanticsNode().positionInRoot.y
            repeat(36) {
                ui.mainClock.advanceTimeByFrame()
                if (ui.onAllNodes(hasTestTag("directoryFlight"), useUnmergedTree = true).fetchSemanticsNodes().isEmpty()) {
                    val after = row.fetchSemanticsNode().positionInRoot.y
                    assertEquals("交接前的卡片未到位", settled, before, 2f)
                    assertEquals("交接后卡片出现跳动", before, after, 2f)
                    return
                }
                before = flight.fetchSemanticsNode().positionInRoot.y
            }
            error("目录仍未完成交接")
        } finally {
            ui.mainClock.autoAdvance = true
        }
    }

    @Test
    fun directoryReopensDuringCardReturnAndRestoresTheLesson() {
        launch()
        ui.onNodeWithText("查看讲解").performClick()
        awaitText("正确答案是地址引脚")
        val open = ui.onNodeWithContentDescription("题目目录")
        val close = ui.onNodeWithContentDescription("关闭目录")
        val location = open.fetchSemanticsNode().boundsInRoot.center
        open.performClick()
        awaitNode(hasTestTag("directorySearch"))
        ui.mainClock.autoAdvance = false
        try {
            for (delay in listOf(96L, 32L, 208L, 144L)) {
                close.performTouchInput { click() }
                ui.mainClock.advanceTimeBy(delay)
                ui.onRoot().performTouchInput { click(location) }
                ui.mainClock.advanceTimeBy(800)
                close.assertIsDisplayed()
                ui.onNode(firstStem and hasText("当前")).assertIsDisplayed()
            }
        } finally {
            ui.mainClock.autoAdvance = true
        }
        close.performClick()
        close.assertDoesNotExist()
        ui.onNodeWithText("正确答案是地址引脚").assertIsDisplayed()
        ui.onNodeWithTag("lessonBody").performTouchInput { swipeLeft() }
        awaitText("数据总线")
    }

    @Test
    fun rapidDirectoryTapsNeverLeaveTheLessonHidden() {
        launch()
        val open = ui.onNodeWithContentDescription("题目目录")
        val close = ui.onNodeWithContentDescription("关闭目录")
        val location = open.fetchSemanticsNode().boundsInRoot.center
        ui.mainClock.autoAdvance = false
        try {
            for (gap in listOf(160L, 112L, 80L, 48L, 16L)) {
                repeat(8) {
                    ui.onRoot().performTouchInput { click(location) }
                    ui.mainClock.advanceTimeBy(gap)
                }
                ui.mainClock.advanceTimeBy(1000)
                if (ui.onAllNodes(hasContentDescription("关闭目录")).fetchSemanticsNodes().isNotEmpty()) {
                    close.performClick()
                    ui.mainClock.advanceTimeBy(1000)
                }
                close.assertDoesNotExist()
                ui.onNodeWithText("地址引脚").assertIsDisplayed()
            }
        } finally {
            ui.mainClock.autoAdvance = true
        }
        open.performClick()
        awaitNode(firstStem)
        close.performClick()
        ui.onNodeWithText("地址引脚").assertIsDisplayed().performTouchInput { click() }
        awaitText("答对了，你选择了地址引脚")
    }

    @Test
    fun directoryStartsWhileOptionsAreFading() {
        launch()
        ui.onNodeWithText("查看讲解").performClick()
        awaitText("正确答案是地址引脚")
        ui.mainClock.autoAdvance = false
        try {
            ui.onNodeWithContentDescription("题目目录").performClick()
            ui.mainClock.advanceTimeBy(112)
            ui.onNodeWithTag("directorySearch").assertExists()
        } finally {
            ui.mainClock.autoAdvance = true
        }
        ui.onNodeWithContentDescription("关闭目录").performClick()
        awaitText("正确答案是地址引脚")
    }

    @Test
    fun directoryReopensAtTheCurrentQuestionAndCentersMiddleRows() {
        val study = launch()
        ui.onNodeWithContentDescription("题目目录").performClick()
        awaitNode(firstStem)
        val stem = "运算器虽由许多部件组成"
        val target = hasText(stem, substring = true)
        // 按行定位，避免可见部分位于悬浮搜索框背后。
        val row = study.items.indexOfFirst { stem in it.question.stem }
        val directory = hasScrollToIndexAction() and hasTestTag("directoryList")
        ui.onNode(directory).performScrollToIndex(row)
        ui.onNode(target).assertIsDisplayed()
        ui.onNodeWithContentDescription("关闭目录").performClick()
        ui.onNodeWithContentDescription("关闭目录").assertDoesNotExist()
        ui.onNodeWithText(study.current.question.stem).assertIsDisplayed()
        ui.onNodeWithContentDescription("题目目录").performClick()
        awaitNode(hasTestTag("directorySearch"))
        ui.onNode(firstStem and hasText("当前")).assertIsDisplayed()
        ui.onNode(target).assertDoesNotExist()
        ui.onNode(directory).performScrollToIndex(row)
        ui.onNode(target).performClick()
        ui.onNodeWithContentDescription("关闭目录").assertDoesNotExist()
        ui.onNodeWithContentDescription("题目目录").performClick()
        awaitNode(hasTestTag("directorySearch"))
        val card =
            ui
                .onNode(target and hasText("当前"))
                .assertIsDisplayed()
                .fetchSemanticsNode()
                .boundsInRoot
        val header = ui.onNodeWithTag("directorySearch").fetchSemanticsNode().boundsInRoot
        val list = ui.onNode(directory).fetchSemanticsNode().boundsInRoot
        assertEquals((header.bottom + list.bottom) / 2f, card.center.y, card.height * .2f)
    }

    @Test
    fun directoryKeepsOriginalOrderAcrossTopicsAndHundredQuestionBoundaries() {
        val options = listOf(Option("甲", true), Option("乙"))
        val rows = List(205) { index -> Question(CHOICE, "原题 ${index + 1}", options, topic = if (index % 2 == 0) "甲类" else "乙类") }
        val data = QuestionFile.write(rows)
        ui.setContent {
            val model = viewModel { StudyModel(":memory:").apply { importBank { data } } }
            QnaApp(model, onImport = {}, onExport = {})
        }
        awaitText(rows.first().stem)
        val open = ui.onNodeWithContentDescription("题目目录")
        val directory = ui.onNodeWithTag("directoryList")

        fun row(index: Int) = ui.onNode(hasText(rows[index].stem) and hasClickAction())
        open.performClick()
        awaitNode(hasTestTag("directoryList"))
        val first =
            row(0)
                .assertIsDisplayed()
                .fetchSemanticsNode()
                .positionInRoot.y
        val second =
            row(1)
                .assertIsDisplayed()
                .fetchSemanticsNode()
                .positionInRoot.y
        assertTrue(
            first < second && second <
                row(2)
                    .assertIsDisplayed()
                    .fetchSemanticsNode()
                    .positionInRoot.y,
        )
        directory.performScrollToIndex(99)
        row(99).assertIsDisplayed()
        row(100).assertIsDisplayed().performClick()
        awaitText(rows[100].stem)
        open.performClick()
        awaitNode(hasText(rows[100].stem) and hasText("当前"))
        val search = ui.onNodeWithTag("directorySearch")
        search.performTextReplacement("乙类")
        awaitNode(hasText(rows[1].stem) and hasClickAction())
        row(0).assertDoesNotExist()
        search.performTextReplacement("")
        awaitNode(hasText(rows[100].stem) and hasText("当前"))
        directory.performScrollToIndex(rows.lastIndex)
        row(rows.lastIndex).assertIsDisplayed().performClick()
        awaitText(rows.last().stem)
    }

    @Test
    fun dismissingSearchKeepsTheQuestionAndItsAnswerUntilAnotherIsSelected() {
        launch()
        ui.onNodeWithTag("lessonBody").performTouchInput { swipeLeft() }
        awaitText("数据总线")
        ui.onNodeWithText("查看讲解").performClick()
        awaitText("正确答案是数据总线")
        val open = ui.onNodeWithContentDescription("题目目录")
        val close = ui.onNodeWithContentDescription("关闭目录")
        open.performClick()
        awaitNode(hasTestTag("directorySearch"))
        ui.onNodeWithText("全部").assertDoesNotExist()
        ui.onNodeWithTag("directorySearch").performTextReplacement("存储单元的引脚")
        ui.waitUntil(8000) { ui.onAllNodes(secondStem).fetchSemanticsNodes().isEmpty() }
        ui.onNode(firstStem).assertIsDisplayed()
        ui.onNode(secondStem).assertDoesNotExist()
        ui.onNodeWithText("正确答案是数据总线").assertDoesNotExist()
        close.performClick()
        close.assertDoesNotExist()
        awaitText("正确答案是数据总线")
        open.performClick()
        awaitNode(hasTestTag("directorySearch"))
        ui.onNode(secondStem and hasText("当前")).assertIsDisplayed().performClick()
        awaitText("正确答案是数据总线")
        open.performClick()
        awaitNode(firstStem)
        ui.onNode(firstStem).performClick()
        awaitText("片选引脚")
        close.assertDoesNotExist()
        ui.onNodeWithText("正确答案是数据总线").assertDoesNotExist()
    }

    @Test
    fun directoryClearsSearchAfterJumpingToSecondQuestion() {
        launch()
        ui.onNodeWithContentDescription("题目目录").performClick()
        awaitNode(hasTestTag("directorySearch"))
        ui.onNodeWithTag("directorySearch").performTextReplacement("双向数据传输")
        awaitNode(secondStem)
        ui.onNode(secondStem).performClick()
        awaitText("数据总线")
        ui.onNodeWithContentDescription("题目目录").performClick()
        awaitNode(hasTestTag("directorySearch"))
        ui.onNode(hasTestTag("directorySearch") and hasText("双向数据传输")).assertDoesNotExist()
        ui.onNode(firstStem).assertIsDisplayed()
        ui.onNode(secondStem and hasText("当前")).assertIsDisplayed()
    }

    @Test
    fun returningFromLibraryReusesTheLongExplanationAndItsScrollPosition() {
        val sample = Question(CHOICE, "长解析测试", listOf(Option("甲", true), Option("乙")), analysis = "**解析** 段落\n\n".repeat(30))
        val data = QuestionFile.write(listOf(sample))
        ui.setContent {
            DeviceConfigurationOverride(DeviceConfigurationOverride.ForcedSize(DpSize(390.dp, 800.dp))) {
                val model = viewModel { StudyModel(":memory:").apply { importBank { data } } }
                QnaApp(model, onImport = {}, onExport = {})
            }
        }
        awaitText(sample.stem)
        ui.onNodeWithText("查看讲解").performClick()
        awaitText("收起讲解")
        val card = ui.onNodeWithTag("explanation", useUnmergedTree = true)
        val start = card.fetchSemanticsNode().positionInRoot.y
        ui.onNodeWithTag("lessonBody").performTouchInput { swipeUp(startY = height * .7f, endY = height * .3f, durationMillis = 500) }
        val before = card.assertIsDisplayed().fetchSemanticsNode()
        val top = before.positionInRoot.y
        assertTrue(top < start)
        openLibrary()
        ui.onNodeWithText("收起讲解").assertDoesNotExist()
        ui.onNodeWithContentDescription("学习").performClick().assertIsSelected()
        val after = card.assertIsDisplayed().fetchSemanticsNode()
        assertEquals(before.id, after.id)
        assertEquals(top, after.positionInRoot.y, 1f)
        ui.onNodeWithText("收起讲解").assertIsDisplayed()
    }

    @Test
    fun explanationFadesInPlaceWithoutMovingTheQuestion() {
        lateinit var model: StudyModel
        val sample = Question(CHOICE, "题目", listOf(Option("正确", true, true), Option("错误", fixed = true)), analysis = "详细说明\n\n".repeat(30))
        ui.setContent {
            model = viewModel { StudyModel(":memory:").apply { importBank { QuestionFile.write(listOf(sample)) } } }
            QnaApp(model, onImport = {}, onExport = {})
        }
        awaitText("题目")
        val stem = ui.onNodeWithText("题目")
        val start = stem.fetchSemanticsNode().boundsInRoot
        ui.onNodeWithText("查看讲解").performClick()
        awaitText("正确答案是正确")
        assertEquals(start, stem.fetchSemanticsNode().boundsInRoot)
        val card = ui.onNodeWithTag("explanation", useUnmergedTree = true)
        val full = card.fetchSemanticsNode().boundsInRoot
        ui.mainClock.autoAdvance = false
        try {
            ui.onNodeWithText("收起讲解").performClick()
            ui.waitUntil(3000) { model.study.value?.answer == null }
            ui.mainClock.advanceTimeBy(120)
            assertEquals(full, card.assertIsDisplayed().fetchSemanticsNode().boundsInRoot)
            assertEquals(start, stem.fetchSemanticsNode().boundsInRoot)
            ui.onNodeWithText("正确答案是正确").assertIsDisplayed()
        } finally {
            ui.mainClock.autoAdvance = true
        }
        card.assertDoesNotExist()
        assertEquals(start, stem.fetchSemanticsNode().boundsInRoot)
    }

    @Test
    fun scrollingBeforeTogglingExplanationKeepsTheSameOptionAtTheSameHeight() {
        val sample = Question(CHOICE, "位置测试", List(20) { Option("测试选项$it", it == 1) }, analysis = "解析段落\n\n".repeat(25))
        val data = QuestionFile.write(listOf(sample, sample.copy(stem = "另一题")))
        ui.setContent {
            val model = viewModel { StudyModel(":memory:").apply { importBank { data } } }
            QnaApp(model, onImport = {}, onExport = {})
        }
        awaitText("位置测试")
        val option = ui.onNodeWithText("测试选项15").performScrollTo()
        val before = option.assertIsDisplayed().fetchSemanticsNode().boundsInRoot
        ui.onNodeWithText("查看讲解").performClick()
        awaitText("正确答案是测试选项1")
        assertEquals(before, option.fetchSemanticsNode().boundsInRoot)
        val body = ui.onNodeWithTag("lessonBody")
        body.performTouchInput {
            down(center)
            moveBy(Offset(-width * .18f, 0f), 80)
            moveBy(Offset(width * .15f, 0f), 80)
            moveBy(Offset.Zero, 160)
            up()
        }
        assertEquals(before, option.fetchSemanticsNode().boundsInRoot)
        ui.onNodeWithText("收起讲解").performClick()
        awaitText("查看讲解")
        assertEquals(before, option.fetchSemanticsNode().boundsInRoot)
    }

    @Test
    fun bankPopupOpensAboveTheLastVisibleRow() {
        val path = directory.newFile("many.db").absolutePath
        val sample = QuestionFile.write(listOf(Question(CHOICE, "样本", listOf(Option("一", true), Option("二")))))
        Library(path).use { db ->
            db.initialize()
            repeat(22) { db.importBank(sample, "题库第${it}组") }
        }
        ui.setContent {
            val model = viewModel { StudyModel(path) }
            QnaApp(model, onImport = {}, onExport = {})
        }
        awaitText("样本")
        openLibrary()
        ui.onNodeWithTag("bankResults").performScrollToIndex(21)
        val last = ui.onNode(hasText("题库第21组") and hasClickAction())
        val row = last.assertIsDisplayed().fetchSemanticsNode().boundsInRoot
        last.performTouchInput { longClick() }
        awaitText("重命名")
        val lastAction = ui.onNodeWithText("移除题库").fetchSemanticsNode().boundsInRoot
        assertEquals(with(ui.density) { 16.dp.toPx() }, row.top - lastAction.bottom, 2f)
    }

    @Test
    fun wrongChoiceExplanationRetryAndNext() {
        launch()
        ui.onNodeWithText("片选引脚").performScrollTo().performClick()
        awaitText("你选择了片选引脚，正确答案是地址引脚")
        ui.onNodeWithText("收起讲解").performClick()
        awaitText("查看讲解")
        ui.onNodeWithText("地址引脚").performScrollTo().performClick()
        awaitText("答对了，你选择了地址引脚")
        ui.onNodeWithTag("lessonBody").performTouchInput { swipeLeft() }
        awaitText("数据总线")
        ui.onNodeWithText("查看讲解").performClick()
        awaitText("正确答案是数据总线")
        ui.onNodeWithText("收起讲解").performClick()
        awaitText("查看讲解")
        ui.onNodeWithText("正确答案是数据总线").assertDoesNotExist()
        ui.onNodeWithTag("lessonBody").performTouchInput { swipeRight(startX = width * .4f) }
        awaitText("片选引脚")
        ui.onNodeWithText("查看讲解").assertIsDisplayed()
    }

    @Test
    fun customDirectoryContainsOnlyItsOwnQuestions() {
        launch()
        saveInNewList()
        openLibrary()
        if (phone) ui.onNodeWithText("收藏").performClick()
        selectAndStudy(hasText("重点回顾") and hasClickAction())
        awaitNode(hasText("重点回顾") and !hasClickAction())
        ui.onNodeWithContentDescription("题目目录").performClick()
        awaitNode(hasTestTag("directorySearch"))
        ui.onNodeWithText("全部").assertDoesNotExist()
        ui.onNode(firstStem).assertIsDisplayed()
        ui.onNode(secondStem).assertDoesNotExist()
        ui.onNodeWithTag("directorySearch").performTextReplacement("双向数据传输")
        awaitText("没找到相关题目")
        ui.onNodeWithTag("directorySearch").performTextReplacement("片选引脚")
        awaitNode(firstStem)
        ui.onNode(firstStem).assertIsDisplayed().performClick()
        awaitText("片选引脚")
        ui.onNodeWithContentDescription("管理收藏").assertIsDisplayed()
    }
}
