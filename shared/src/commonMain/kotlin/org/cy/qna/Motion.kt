package org.cy.qna

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.BoundsTransform
import androidx.compose.animation.SharedTransitionScope
import androidx.compose.animation.SizeTransform
import androidx.compose.animation.core.LinearOutSlowInEasing
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.layout.Box
import androidx.compose.runtime.Composable
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.semantics.clearAndSetSemantics
import top.yukonga.miuix.kmp.glass.GlassMotion

internal val LocalTransitions = staticCompositionLocalOf<SharedTransitionScope> { throw IllegalStateException() }

internal fun <T> workspaceSpring() = GlassMotion.springOf<T>(.96f, .265f)

private val travel = BoundsTransform { _, _ -> workspaceSpring() }

@Composable
internal fun Modifier.shared(key: Any): Modifier {
    val page = LocalWorkspacePage.current ?: return this
    return with(LocalTransitions.current) {
        sharedBounds(
            sharedContentState = rememberSharedContentState(key),
            animatedVisibilityScope = page,
            boundsTransform = travel,
            resizeMode = SharedTransitionScope.ResizeMode.scaleToBounds(ContentScale.Fit, Alignment.CenterStart),
            enter = fadeIn(tween(155, easing = LinearOutSlowInEasing)),
            exit = fadeOut(tween(130)),
        )
    }
}

@Composable
internal fun <T> MotionSwap(
    target: T,
    content: @Composable (T) -> Unit,
) {
    AnimatedContent(
        targetState = target,
        contentAlignment = Alignment.Center,
        transitionSpec = {
            val enter =
                fadeIn(tween(140, delayMillis = 34, easing = LinearOutSlowInEasing)) +
                    scaleIn(GlassMotion.springOf(.8f, .26f), initialScale = .9f)
            val exit = fadeOut(tween(110)) + scaleOut(tween(130), targetScale = .9f)
            (enter togetherWith exit).using(SizeTransform { _, _ -> GlassMotion.default() })
        },
    ) { value ->
        Box(if (value == target) Modifier else Modifier.clearAndSetSemantics {}) {
            content(value)
        }
    }
}
