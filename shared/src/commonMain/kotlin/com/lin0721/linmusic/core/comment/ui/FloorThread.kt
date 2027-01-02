package com.lin0721.linmusic.core.comment.ui

import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.lin0721.linmusic.core.comment.presentation.FloorReply

// 楼层行内头像的位置，连线按它对齐
data class FloorThreadMetrics(
    val avatarStart: Dp,
    val avatarTop: Dp,
    val avatarSize: Dp,
    val nestedAvatarStart: Dp,
    val nestedAvatarSize: Dp
)

// 从组内第一条的头像向下引线，在每条嵌套回复的头像处拐入
fun Modifier.floorThread(row: FloorReply, metrics: FloorThreadMetrics, color: Color): Modifier = drawBehind {
    if (!row.nested && !row.continuesBelow) return@drawBehind
    val stroke = 1.5.dp.toPx()
    val x = (metrics.avatarStart + metrics.avatarSize / 2).toPx()
    if (!row.nested) {
        val top = (metrics.avatarTop + metrics.avatarSize + 6.dp).toPx()
        if (top < size.height) drawLine(color, Offset(x, top), Offset(x, size.height), stroke)
        return@drawBehind
    }
    val centerY = (metrics.avatarTop + metrics.nestedAvatarSize / 2).toPx()
    val radius = 8.dp.toPx()
    val elbow = Path().apply {
        moveTo(x, if (row.continuesBelow) centerY - radius else 0f)
        lineTo(x, centerY - radius)
        quadraticTo(x, centerY, x + radius, centerY)
        lineTo((metrics.nestedAvatarStart - 4.dp).toPx(), centerY)
    }
    drawPath(elbow, color, style = Stroke(stroke))
    if (row.continuesBelow) drawLine(color, Offset(x, 0f), Offset(x, size.height), stroke)
}
