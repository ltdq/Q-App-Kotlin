package org.cy.qna

import androidx.compose.animation.AnimatedVisibilityScope
import androidx.compose.animation.EnterExitState
import androidx.compose.animation.core.Transition
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.createChildTransition
import androidx.compose.animation.core.updateTransition
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.unit.LayoutDirection

internal val LocalWorkspacePage = compositionLocalOf<AnimatedVisibilityScope?> { null }

private class WorkspacePage(
    override val transition: Transition<EnterExitState>,
) : AnimatedVisibilityScope

@Composable
internal fun WorkspaceContent(
    inLibrary: Boolean,
    content: @Composable (Int) -> Unit,
) {
    val rtl = LocalLayoutDirection.current == LayoutDirection.Rtl
    val pages = updateTransition(inLibrary)
    val offset = pages.animateFloat(transitionSpec = { workspaceSpring() }) { if (it) 1f else 0f }
    Box(Modifier.fillMaxSize().clipToBounds()) {
        for (index in 0..1) {
            val library = index == 1
            val selected = library == inLibrary
            var visited by remember { mutableStateOf(selected) }
            if (!visited && !selected) continue
            if (!visited) SideEffect { visited = true }
            // 已访问的页面保留排版和滚动位置。滑动只移动图层，离屏页不参与绘制。
            val visibility = pages.createChildTransition { if (it == library) EnterExitState.Visible else EnterExitState.PostExit }
            val page = remember(visibility) { WorkspacePage(visibility) }
            CompositionLocalProvider(LocalWorkspacePage provides page) {
                Box(
                    Modifier
                        .fillMaxSize()
                        .graphicsLayer {
                            val distance = (index - offset.value) * size.width
                            translationX = if (rtl) -distance else distance
                            alpha = if (kotlin.math.abs(distance) >= size.width) 0f else 1f
                        }.then(if (selected) Modifier else Modifier.clearAndSetSemantics {}),
                ) {
                    content(index)
                }
            }
        }
    }
}
