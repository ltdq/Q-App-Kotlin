package org.cy.qna

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.runtime.Composable
import androidx.compose.runtime.State
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.compositeOver
import androidx.compose.ui.graphics.isSpecified
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.lerp
import top.yukonga.miuix.kmp.glass.GlassCard
import top.yukonga.miuix.kmp.glass.GlassCardDefaults
import top.yukonga.miuix.kmp.glass.glassShadow
import top.yukonga.miuix.kmp.material.GlassEdgeStrokes
import top.yukonga.miuix.kmp.material.GlassShadows
import top.yukonga.miuix.kmp.material.GlassShape
import top.yukonga.miuix.kmp.squircle.squircleBorder
import top.yukonga.miuix.kmp.theme.MiuixTheme

private val cardShape = GlassShape(GlassCardDefaults.CornerRadius)

@Composable
internal fun StudyCard(
    modifier: Modifier = Modifier,
    insideMargin: PaddingValues = GlassCardDefaults.InsideMargin,
    onClick: (() -> Unit)? = null,
    borderColor: Color = Color.Unspecified,
    borderProgress: State<Float>? = null,
    content: @Composable ColumnScope.() -> Unit,
) {
    // 同一张卡片在页面、飞行层和目录上使用相同的底色。
    val fill = GlassCardDefaults.color().compositeOver(MiuixTheme.colorScheme.surface)
    val colors = GlassCardDefaults.colors(color = fill)
    val dark = MiuixTheme.colorScheme.background.luminance() < 0.5f
    val stroke = GlassEdgeStrokes.forTheme(dark)
    val edge = if (dark) stroke.color else Color.White
    val progress = if (borderColor.isSpecified) borderProgress else null
    Box(
        modifier = modifier.fillMaxWidth().glassShadow(cardShape, GlassShadows.Low),
        propagateMinConstraints = true,
    ) {
        if (onClick == null) {
            GlassCard(insideMargin = insideMargin, colors = colors, content = content)
        } else {
            GlassCard(insideMargin = insideMargin, colors = colors, onClick = onClick, content = content)
        }
        // squircleBorder 先于内容绘制，置于卡片上层才能沿原生轮廓显示。
        Spacer(
            Modifier.matchParentSize().squircleBorder(
                width = { if (progress == null) stroke.width else lerp(stroke.width, 2.dp, progress.value.coerceIn(0f, 1f)) },
                color = { if (progress == null) edge else lerp(edge, borderColor, progress.value.coerceIn(0f, 1f)) },
                cornerRadius = GlassCardDefaults.CornerRadius,
            ),
        )
    }
}
