package com.lin0721.linmusic.core.ui.components

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInParent
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.lin0721.linmusic.core.ui.badge.DraggableUnreadBadge
import com.lin0721.linmusic.core.ui.interaction.pressable
import com.lin0721.linmusic.core.ui.theme.LocalUiMotion
import com.lin0721.linmusic.core.ui.theme.MelodiaColors
import com.lin0721.linmusic.core.ui.theme.MelodiaPress
import com.lin0721.linmusic.core.ui.theme.MelodiaSpacing
import com.lin0721.linmusic.core.ui.theme.PillRadius
import kotlin.math.roundToInt

// 受控的横向筛选药丸组：Library 的分类过滤、Home 的内容筛选共用；
// slidingIndicator 为真时改为带弹簧滑动选中底色的胶囊组
@Composable
fun FilterChipsRow(
    items: List<String>,
    selectedIndex: Int,
    onSelected: (Int) -> Unit,
    modifier: Modifier = Modifier,
    badges: Map<Int, Int> = emptyMap(),
    onBadgeDismiss: ((index: Int) -> Unit)? = null,
    slidingIndicator: Boolean = false,
    indicatorContainerColor: Color? = null,
    inactiveContentColor: Color? = null
) {
    if (slidingIndicator) {
        SlidingFilterChipsRow(
            items = items,
            selectedIndex = selectedIndex,
            onSelected = onSelected,
            modifier = modifier,
            badges = badges,
            onBadgeDismiss = onBadgeDismiss,
            containerColor = indicatorContainerColor,
            inactiveContentColor = inactiveContentColor
        )
        return
    }

    LazyRow(
        modifier = modifier.padding(top = MelodiaSpacing.sm),
        contentPadding = PaddingValues(horizontal = 20.dp),
        horizontalArrangement = Arrangement.spacedBy(12.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        items(items.indices.toList(), key = { it }) { index ->
            val isSelected = index == selectedIndex
            val badgeCount = badges[index] ?: 0
            Box(
                modifier = Modifier
                    .height(36.dp)
                    .pressable(MelodiaPress.Pill) { onSelected(index) }
                    .clip(RoundedCornerShape(PillRadius))
                    .background(if (isSelected) MaterialTheme.colorScheme.primary else MelodiaColors.Overlay.copy(alpha = 0.1f))
                    .padding(horizontal = 18.dp),
                contentAlignment = Alignment.Center
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    Text(
                        text = items[index],
                        color = if (isSelected) MaterialTheme.colorScheme.onPrimary else MelodiaColors.PillContent,
                        fontSize = 14.sp
                    )
                    if (badgeCount > 0) {
                        DraggableUnreadBadge(
                            count = badgeCount,
                            onDismiss = { onBadgeDismiss?.invoke(index) },
                            enabled = onBadgeDismiss != null,
                            // 选中态底色即为强调色，角标反色以免融成一团
                            containerColor = if (isSelected) MaterialTheme.colorScheme.onPrimary else MelodiaColors.Accent,
                            contentColor = if (isSelected) MaterialTheme.colorScheme.primary else MelodiaColors.OnAccent
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun SlidingFilterChipsRow(
    items: List<String>,
    selectedIndex: Int,
    onSelected: (Int) -> Unit,
    modifier: Modifier,
    badges: Map<Int, Int>,
    onBadgeDismiss: ((index: Int) -> Unit)?,
    containerColor: Color?,
    inactiveContentColor: Color?
) {
    val motion = LocalUiMotion.current
    val density = LocalDensity.current
    val itemBounds = remember { mutableStateMapOf<Int, Pair<Float, Float>>() }
    val selectedBounds = itemBounds[selectedIndex]
    val indicatorSpec = motion.spring<Float>(dampingRatio = 0.72f, stiffness = 400f)

    val indicatorX by animateFloatAsState(
        targetValue = selectedBounds?.first ?: 0f,
        animationSpec = indicatorSpec,
        label = "chip_indicator_x"
    )
    val indicatorWidth by animateFloatAsState(
        targetValue = selectedBounds?.second ?: 0f,
        animationSpec = indicatorSpec,
        label = "chip_indicator_w"
    )

    val capsuleShape = RoundedCornerShape(PillRadius)
    val resolvedContainer = containerColor ?: MelodiaColors.Overlay.copy(alpha = 0.08f)
    val resolvedInactive = inactiveContentColor ?: MelodiaColors.PillContent

    Box(
        modifier = modifier
            .horizontalScroll(rememberScrollState())
            .padding(horizontal = MelodiaSpacing.md)
    ) {
        Box(
            modifier = Modifier
                .clip(capsuleShape)
                .background(resolvedContainer)
                .border(0.5.dp, MelodiaColors.Divider.copy(alpha = 0.5f), capsuleShape)
                .padding(MelodiaSpacing.xs)
        ) {
            if (selectedBounds != null && indicatorWidth > 0f) {
                Box(
                    modifier = Modifier
                        .offset { IntOffset(indicatorX.roundToInt(), 0) }
                        .width(with(density) { indicatorWidth.toDp() })
                        .height(32.dp)
                        .clip(capsuleShape)
                        .background(MelodiaColors.Accent)
                )
            }

            Row(
                horizontalArrangement = Arrangement.spacedBy(MelodiaSpacing.xs),
                verticalAlignment = Alignment.CenterVertically
            ) {
                items.forEachIndexed { index, label ->
                    val isSelected = index == selectedIndex
                    val badgeCount = badges[index] ?: 0
                    val textColor by animateColorAsState(
                        targetValue = if (isSelected) MelodiaColors.OnAccent else resolvedInactive,
                        animationSpec = motion.tween(180),
                        label = "chip_text_color"
                    )
                    Box(
                        modifier = Modifier
                            .height(32.dp)
                            .onGloballyPositioned { coords ->
                                val x = coords.positionInParent().x
                                val w = coords.size.width.toFloat()
                                val prev = itemBounds[index]
                                if (prev == null || prev.first != x || prev.second != w) {
                                    itemBounds[index] = x to w
                                }
                            }
                            .pressable(MelodiaPress.Pill) { onSelected(index) }
                            .clip(capsuleShape)
                            .padding(horizontal = 14.dp),
                        contentAlignment = Alignment.Center
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            Text(
                                text = label,
                                color = textColor,
                                fontSize = 13.sp,
                                fontWeight = if (isSelected) FontWeight.SemiBold else FontWeight.Normal,
                                maxLines = 1
                            )
                            if (badgeCount > 0) {
                                DraggableUnreadBadge(
                                    count = badgeCount,
                                    onDismiss = { onBadgeDismiss?.invoke(index) },
                                    enabled = onBadgeDismiss != null,
                                    containerColor = if (isSelected) MelodiaColors.OnAccent else MelodiaColors.Accent,
                                    contentColor = if (isSelected) MelodiaColors.Accent else MelodiaColors.OnAccent
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}
