package org.cy.qna

import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.PagerDefaults
import androidx.compose.foundation.pager.PagerState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Modifier
import top.yukonga.miuix.kmp.utils.PagerNavigationSpringSpec
import top.yukonga.miuix.kmp.utils.springAnimateToPage
import kotlin.math.abs

@Composable
internal fun SwipePages(
    study: Study,
    model: StudyModel,
    enabled: Boolean,
    modifier: Modifier = Modifier,
    content: @Composable (Study, Boolean, PagerState) -> Unit,
) {
    val exam = study.bank.isExam && !study.examFinished
    val size = study.items.size
    // 考试时只暴露本题，揭晓后才允许向前翻一题。自动进题也在同一条轨道上移动。
    var examStart by remember(exam) { mutableIntStateOf(study.position) }
    val first = if (exam) examStart else 0
    val end = if (exam) minOf(size, study.position + if (study.answer == null) 1 else 2) else size
    val count = rememberUpdatedState(end - first)
    val pager = remember(exam) { PagerState(study.position - first) { count.value } }
    var pending by remember(pager) { mutableIntStateOf(-1) }

    LaunchedEffect(pager, study.position, size, first) {
        val target = study.position - first
        if (exam && target > 0) {
            if (pager.currentPage != target) pager.springAnimateToPage(target)
            examStart = study.position
            pager.requestScrollToPage(0)
            return@LaunchedEffect
        } else if (pending != study.position && pager.currentPage != target) {
            pager.scrollToPage(target)
        }
        pending = -1
        // 同向连续拖动和反向接管都由同一个 Pager 处理，只在真正停到整页时保存进度。
        snapshotFlow {
            val settled = !pager.isScrollInProgress && abs(pager.currentPageOffsetFraction) * pager.layoutInfo.pageSize < .5f
            if (settled) pager.currentPage else null
        }.collect { page ->
            if (page == null || page == target) return@collect
            val index = page + first
            if (index == pending) return@collect
            pending = index
            when {
                exam -> model.turnPage(true, study.current.id)
                study.examFinished -> model.review(index)
                else -> model.focus(index)
            }
        }
    }

    HorizontalPager(
        state = pager,
        modifier = modifier.fillMaxSize(),
        userScrollEnabled = enabled && (!exam || study.answer != null),
        flingBehavior = PagerDefaults.flingBehavior(state = pager, snapAnimationSpec = PagerNavigationSpringSpec),
        key = { page -> study.items[first + page].id.toString() },
        beyondViewportPageCount = 1,
        overscrollEffect = null,
    ) { page ->
        val index = page + first
        val current = index == study.position
        val preview =
            when {
                current -> study
                exam -> study.copy(position = index, answer = study.examAnswers.getOrNull(index), draft = 0)
                study.examFinished -> study.review(index)
                else -> study.focus(index)
            }
        content(preview, current, pager)
    }
}
