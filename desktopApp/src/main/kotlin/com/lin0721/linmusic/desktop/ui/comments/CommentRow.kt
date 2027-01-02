package com.lin0721.linmusic.desktop.ui.comments

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.hoverable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsHoveredAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.ReadOnlyComposable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.pointer.PointerEventType
import androidx.compose.ui.input.pointer.PointerIcon
import androidx.compose.ui.input.pointer.isSecondaryPressed
import androidx.compose.ui.input.pointer.onPointerEvent
import androidx.compose.ui.input.pointer.pointerHoverIcon
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.DpOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.lin0721.linmusic.core.i18n.S
import com.lin0721.linmusic.core.comment.presentation.formatLikedCount
import com.lin0721.linmusic.core.comment.presentation.quotedReplyText
import com.lin0721.linmusic.core.model.BeRepliedComment
import com.lin0721.linmusic.core.model.CommentItem
import com.lin0721.linmusic.core.source.MusicPlatform
import com.lin0721.linmusic.core.ui.icons.PersonRemove
import com.lin0721.linmusic.desktop.ui.components.Cover
import com.lin0721.linmusic.desktop.ui.components.DesktopMenu
import com.lin0721.linmusic.desktop.ui.components.HoverReveal
import com.lin0721.linmusic.desktop.ui.components.SimpleMenuItem
import com.lin0721.linmusic.desktop.ui.shell.LocalDesktopNavigator
import com.lin0721.linmusic.desktop.ui.theme.DesktopColors
import com.lin0721.linmusic.core.ui.icons.MelodiaIcons
import com.lin0721.linmusic.core.ui.icons.Copy
import com.lin0721.linmusic.core.ui.icons.Delete
import com.lin0721.linmusic.core.ui.icons.MoreHoriz
import com.lin0721.linmusic.core.ui.icons.Reply
import com.lin0721.linmusic.core.ui.icons.ThumbUp

internal val CommentRowPadding = 8.dp
internal val CommentAvatarGap = 12.dp
private val MoreButtonSize = 28.dp
private val SubtleText: Color @Composable @ReadOnlyComposable get() = DesktopColors.TextTertiary

// 单条评论。interactive 为假时是预览卡里的静态展示，不响应悬停、点赞与菜单；
// 悬停出现“更多”按钮，右键同样打开菜单（复制 / 回复 / 屏蔽他人 / 自己的评论可删除）
@OptIn(ExperimentalComposeUiApi::class)
@Composable
fun CommentRow(
    comment: CommentItem,
    modifier: Modifier = Modifier,
    interactive: Boolean = true,
    contentMaxLines: Int = Int.MAX_VALUE,
    avatarSize: Dp = 36.dp,
    isFloorOwner: Boolean = false,
    replyTo: String? = null,
    quote: BeRepliedComment? = comment.beReplied?.firstOrNull(),
    canLike: Boolean = true,
    onLike: () -> Unit = {},
    onReply: (() -> Unit)? = null,
    onExpandFloor: (() -> Unit)? = null,
    onBlock: (() -> Unit)? = null,
    onDelete: (() -> Unit)? = null
) {
    val density = LocalDensity.current
    val hoverSource = remember { MutableInteractionSource() }
    val hovered by hoverSource.collectIsHoveredAsState()
    var rowHeightPx by remember { mutableIntStateOf(0) }
    var contextMenuOffset by remember { mutableStateOf<DpOffset?>(null) }
    var menuOpen by remember { mutableStateOf(false) }
    val clipboard = LocalClipboardManager.current
    val revealed = interactive && (hovered || menuOpen || contextMenuOffset != null)
    val navigator = if (interactive) LocalDesktopNavigator.current else null
    val userId = comment.user.userId
    val userClick = if (navigator != null && comment.user.platform == MusicPlatform.NETEASE && userId > 0) {
        Modifier.pointerHoverIcon(PointerIcon.Hand).clickable { navigator.openProfile(userId) }
    } else {
        Modifier
    }

    Row(
        modifier.fillMaxWidth().clip(RoundedCornerShape(8.dp))
            .onSizeChanged { rowHeightPx = it.height }
            .then(
                if (interactive) {
                    Modifier.hoverable(hoverSource).onPointerEvent(PointerEventType.Press) { event ->
                        if (event.buttons.isSecondaryPressed) {
                            val position = event.changes.firstOrNull()?.position ?: return@onPointerEvent
                            contextMenuOffset = with(density) {
                                DpOffset(position.x.toDp(), (position.y - rowHeightPx).toDp())
                            }
                        }
                    }
                } else {
                    Modifier
                }
            )
            .background(if (revealed) DesktopColors.Hover else Color.Transparent)
            .padding(CommentRowPadding),
        horizontalArrangement = Arrangement.spacedBy(CommentAvatarGap)
    ) {
        Cover(comment.user.avatarUrl, avatarSize, modifier = userClick, shape = CircleShape)
        Column(Modifier.weight(1f)) {
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                Row(
                    Modifier.weight(1f).padding(end = 8.dp),
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        comment.user.nickname,
                        color = DesktopColors.TextGray,
                        fontSize = 12.sp,
                        fontWeight = FontWeight.Medium,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f, fill = false).then(userClick)
                    )
                    if (isFloorOwner) {
                        Text(
                            S.social.comment.floorOwnerTag,
                            color = DesktopColors.TextPrimary,
                            fontSize = 10.sp,
                            lineHeight = 14.sp,
                            maxLines = 1,
                            modifier = Modifier.clip(RoundedCornerShape(4.dp)).background(DesktopColors.AccentContainer)
                                .padding(horizontal = 5.dp, vertical = 1.dp)
                        )
                    }
                }
                if (interactive) {
                    Box {
                        HoverReveal(revealed = revealed) {
                            IconButton(onClick = { menuOpen = true }, modifier = Modifier.size(MoreButtonSize)) {
                                Icon(MelodiaIcons.MoreHoriz, S.desktop.moreCommentActions, tint = DesktopColors.TextGray)
                            }
                        }
                        CommentMenu(
                            expanded = menuOpen,
                            canReply = onReply != null,
                            canBlock = onBlock != null,
                            canDelete = onDelete != null,
                            onDismiss = { menuOpen = false },
                            onCopy = { clipboard.setText(AnnotatedString(comment.content)) },
                            onReply = { onReply?.invoke() },
                            onBlock = { onBlock?.invoke() },
                            onDelete = { onDelete?.invoke() }
                        )
                    }
                    if (contextMenuOffset != null) {
                        CommentMenu(
                            expanded = true,
                            offset = contextMenuOffset ?: DpOffset.Zero,
                            canReply = onReply != null,
                            canBlock = onBlock != null,
                            canDelete = onDelete != null,
                            onDismiss = { contextMenuOffset = null },
                            onCopy = { clipboard.setText(AnnotatedString(comment.content)) },
                            onReply = { onReply?.invoke() },
                            onBlock = { onBlock?.invoke() },
                            onDelete = { onDelete?.invoke() }
                        )
                    }
                }
                LikeButton(comment, interactive && canLike, showIcon = canLike, onLike = onLike)
            }

            val replyPrefixColor = DesktopColors.TextGray
            Text(
                buildAnnotatedString {
                    if (replyTo != null) {
                        withStyle(SpanStyle(color = replyPrefixColor)) { append(S.social.comment.replyTargetLabel(replyTo)) }
                        append(' ')
                    }
                    append(comment.content)
                },
                color = DesktopColors.TextPrimary.copy(alpha = 0.95f),
                fontSize = 13.sp,
                lineHeight = 19.sp,
                maxLines = contentMaxLines,
                overflow = if (contentMaxLines < Int.MAX_VALUE) TextOverflow.Ellipsis else TextOverflow.Clip,
                modifier = Modifier.padding(top = 2.dp)
            )
            if (quote != null) {
                val quoteBarColor = DesktopColors.Overlay.copy(alpha = 0.18f)
                Text(
                    quotedReplyText(quote),
                    color = SubtleText,
                    fontSize = 12.sp,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.padding(top = 6.dp)
                        .drawBehind { drawRect(quoteBarColor, size = Size(2.dp.toPx(), size.height)) }
                        .padding(start = 8.dp)
                )
            }
            Row(Modifier.padding(top = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                Text(comment.timeStr.orEmpty(), color = SubtleText, fontSize = 11.sp, modifier = Modifier.padding(vertical = 3.dp))
                if (interactive && onReply != null) {
                    Text(
                        S.social.comment.actionReply,
                        color = DesktopColors.TextGray,
                        fontSize = 11.sp,
                        modifier = Modifier.padding(start = 6.dp).clip(CircleShape)
                            .pointerHoverIcon(PointerIcon.Hand).clickable(onClick = onReply)
                            .padding(horizontal = 8.dp, vertical = 3.dp)
                    )
                }
                if (interactive && onExpandFloor != null && comment.replyCount > 0) {
                    Text(
                        S.social.comment.expandReplies(comment.replyCount),
                        color = DesktopColors.TextPrimary.copy(alpha = 0.85f),
                        fontSize = 11.sp,
                        lineHeight = 14.sp,
                        modifier = Modifier.padding(start = 6.dp).clip(CircleShape)
                            .background(DesktopColors.Overlay.copy(alpha = 0.1f))
                            .pointerHoverIcon(PointerIcon.Hand).clickable(onClick = onExpandFloor)
                            .padding(horizontal = 10.dp, vertical = 3.dp)
                    )
                }
            }
        }
    }
}

@Composable
private fun LikeButton(comment: CommentItem, interactive: Boolean, showIcon: Boolean, onLike: () -> Unit) {
    val tint = if (comment.liked) DesktopColors.Accent else DesktopColors.TextGray
    Row(
        Modifier.clip(CircleShape)
            .then(if (interactive) Modifier.pointerHoverIcon(PointerIcon.Hand).clickable(onClick = onLike) else Modifier)
            .padding(horizontal = 8.dp, vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(4.dp)
    ) {
        Text(formatLikedCount(comment.likedCount), color = tint.copy(alpha = if (comment.liked) 1f else 0.8f), fontSize = 12.sp)
        if (showIcon) {
            Icon(MelodiaIcons.ThumbUp, if (comment.liked) S.desktop.unlikeLabel else S.desktop.likeLabel, tint = tint, modifier = Modifier.size(14.dp))
        }
    }
}

@Composable
private fun CommentMenu(
    expanded: Boolean,
    offset: DpOffset = DpOffset.Zero,
    canReply: Boolean,
    canBlock: Boolean,
    canDelete: Boolean,
    onDismiss: () -> Unit,
    onCopy: () -> Unit,
    onReply: () -> Unit,
    onBlock: () -> Unit,
    onDelete: () -> Unit
) {
    DesktopMenu(expanded = expanded, onDismiss = onDismiss, offset = offset, width = 160.dp) {
        SimpleMenuItem(S.social.comment.actionCopy, icon = MelodiaIcons.Copy, onClick = { onDismiss(); onCopy() })
        if (canReply) SimpleMenuItem(S.social.comment.actionReply, icon = MelodiaIcons.Reply, onClick = { onDismiss(); onReply() })
        if (canBlock) SimpleMenuItem(S.social.comment.actionBlock, icon = MelodiaIcons.PersonRemove, onClick = { onDismiss(); onBlock() })
        if (canDelete) SimpleMenuItem(S.common.delete, icon = MelodiaIcons.Delete, danger = true, onClick = { onDismiss(); onDelete() })
    }
}
