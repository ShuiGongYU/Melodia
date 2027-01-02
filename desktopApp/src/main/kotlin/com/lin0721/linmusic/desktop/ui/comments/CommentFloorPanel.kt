package com.lin0721.linmusic.desktop.ui.comments

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.lin0721.linmusic.core.comment.commentAutoLoad
import com.lin0721.linmusic.core.comment.presentation.arrangeFloorReplies
import com.lin0721.linmusic.core.comment.presentation.isFloorOwner
import com.lin0721.linmusic.core.comment.ui.CommentsState
import com.lin0721.linmusic.core.comment.ui.FloorThreadMetrics
import com.lin0721.linmusic.core.comment.ui.floorThread
import com.lin0721.linmusic.core.i18n.S
import com.lin0721.linmusic.core.comment.domain.CommentComposerState
import com.lin0721.linmusic.core.comment.domain.CommentFloorState
import com.lin0721.linmusic.core.model.CommentItem
import com.lin0721.linmusic.core.platform.PlatformMessages
import com.lin0721.linmusic.core.source.MusicPlatform
import com.lin0721.linmusic.desktop.ui.components.HoverScrollbarBox
import com.lin0721.linmusic.desktop.ui.components.LoadMoreError
import com.lin0721.linmusic.desktop.ui.components.OverlayPanelHeader
import com.lin0721.linmusic.desktop.ui.shell.LocalDesktopNavigator
import com.lin0721.linmusic.desktop.ui.theme.DesktopColors

// 距回复末尾还剩这么多条时开始加载下一页
private const val LOAD_MORE_THRESHOLD = 2

private val OwnerAvatarSize = 40.dp
private val ReplyAvatarSize = 32.dp
private val NestedAvatarSize = 24.dp
private val NestedIndent = ReplyAvatarSize + CommentAvatarGap
private val FloorThread = FloorThreadMetrics(
    avatarStart = CommentRowPadding,
    avatarTop = CommentRowPadding,
    avatarSize = ReplyAvatarSize,
    nestedAvatarStart = CommentRowPadding + NestedIndent,
    nestedAvatarSize = NestedAvatarSize
)

// 楼层详情：某条评论下的全部回复，盖在评论列表之上，关闭后回到评论列表；底部可直接回复
@Composable
fun CommentFloorPanel(
    floorState: CommentFloorState,
    owner: CommentItem?,
    composerState: CommentComposerState,
    currentUserId: Long?,
    host: CommentsHost,
    onBlock: (CommentItem) -> Unit,
    onRequestDelete: (CommentItem) -> Unit,
    commentsState: CommentsState.Success?,
    modifier: Modifier = Modifier
) {
    val navigator = LocalDesktopNavigator.current
    var replyTarget by remember { mutableStateOf<CommentItem?>(null) }
    val focusRequester = remember { FocusRequester() }
    val ownerComment = (floorState as? CommentFloorState.Success)?.ownerComment ?: owner
    val loginMessage = PlatformMessages.loginPlatformFirstPlaylistToast(commentsState?.platform ?: MusicPlatform.NETEASE)

    Column(modifier.fillMaxSize().padding(top = 16.dp)) {
        OverlayPanelHeader(
            title = S.social.comment.floorTitle,
            closeDescription = S.desktop.backToComments,
            onClose = host::closeFloor,
            modifier = Modifier.padding(horizontal = 16.dp)
        )
        Box(Modifier.weight(1f).fillMaxWidth().padding(top = 8.dp)) {
            when (floorState) {
                is CommentFloorState.Idle -> Unit
                is CommentFloorState.Loading -> Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                    CircularProgressIndicator(color = DesktopColors.Accent, modifier = Modifier.size(24.dp), strokeWidth = 2.dp)
                }
                is CommentFloorState.Error -> Column(
                    Modifier.fillMaxSize().padding(horizontal = 24.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.Center
                ) {
                    Text(floorState.message, color = DesktopColors.TextGray, fontSize = 14.sp, textAlign = TextAlign.Center)
                    if (ownerComment != null) {
                        Button(
                            onClick = { host.openFloor(ownerComment) },
                            colors = ButtonDefaults.buttonColors(containerColor = DesktopColors.Accent),
                            modifier = Modifier.padding(top = 12.dp)
                        ) { Text(S.common.retry, color = DesktopColors.OnAccent) }
                    }
                }
                is CommentFloorState.Success -> FloorList(
                    state = floorState,
                    currentUserId = currentUserId,
                    host = host,
                    commentsState = commentsState,
                    onReply = { comment ->
                        if (currentUserId == null) {
                            navigator.showMessage(loginMessage)
                        } else {
                            replyTarget = comment
                            focusRequester.requestFocus()
                        }
                    },
                    onBlock = { comment ->
                        if (replyTarget?.user == comment.user) replyTarget = null
                        onBlock(comment)
                    },
                    onRequestDelete = onRequestDelete
                )
            }
        }
        if (floorState is CommentFloorState.Success && commentsState?.readOnly != true) {
            CommentInputBar(
                replyTarget = replyTarget,
                composerState = composerState,
                focusRequester = focusRequester,
                placeholder = S.social.comment.replyToOwnerPlaceholder,
                onClearReplyTarget = { replyTarget = null },
                onSubmit = { content ->
                    if (currentUserId == null) {
                        navigator.showMessage(loginMessage)
                    } else {
                        // 未指定回复对象时回复楼主
                        val parentId = replyTarget?.commentId ?: floorState.ownerComment.commentId
                        host.reply(parentId, content)
                        replyTarget = null
                    }
                }
            )
        }
    }
}

@Composable
private fun FloorList(
    state: CommentFloorState.Success,
    currentUserId: Long?,
    host: CommentsHost,
    commentsState: CommentsState.Success?,
    onReply: (CommentItem) -> Unit,
    onBlock: (CommentItem) -> Unit,
    onRequestDelete: (CommentItem) -> Unit
) {
    val listState = rememberLazyListState()
    val nearEnd by remember(listState, state.replies.size) {
        derivedStateOf {
            val lastVisible = listState.layoutInfo.visibleItemsInfo.lastOrNull()?.index ?: 0
            // 前面还有楼主评论与回复数标题两项
            lastVisible >= state.replies.size - LOAD_MORE_THRESHOLD
        }
    }
    val needsManualLoad = commentAutoLoad(
        listKey = state.ownerComment.commentId,
        nearEnd = nearEnd,
        visibleCount = state.replies.size,
        canLoadMore = state.hasMore && !state.isLoadingMore && state.loadMoreError == null,
        onLoadMore = host::loadMoreFloor
    )

    fun deleteAction(comment: CommentItem): (() -> Unit)? =
        if (commentsState?.canDeleteComment(comment, currentUserId) == true) {
            { onRequestDelete(comment) }
        } else null
    fun blockAction(comment: CommentItem): (() -> Unit)? =
        if (commentsState?.isOwnComment(comment, currentUserId) == true) null else ({ onBlock(comment) })

    val canLike = commentsState?.canLike ?: true
    val canReply = commentsState?.canReply != false

    val rows = remember(state) { arrangeFloorReplies(state) }

    HoverScrollbarBox(listState) {
        LazyColumn(
            state = listState,
            modifier = Modifier.fillMaxSize(),
            contentPadding = PaddingValues(bottom = 8.dp)
        ) {
            item(key = "owner") {
                CommentRow(
                    comment = state.ownerComment,
                    modifier = Modifier.padding(horizontal = 8.dp),
                    avatarSize = OwnerAvatarSize,
                    canLike = canLike,
                    onLike = { host.like(state.ownerComment) },
                    onReply = if (canReply) ({ onReply(state.ownerComment) }) else null,
                    onBlock = blockAction(state.ownerComment),
                    onDelete = deleteAction(state.ownerComment)
                )
                Box(
                    Modifier.padding(vertical = 8.dp).fillMaxWidth().height(6.dp)
                        .background(DesktopColors.Overlay.copy(alpha = 0.05f))
                )
                Text(
                    S.social.comment.allRepliesHeader(maxOf(state.ownerComment.replyCount, state.replies.size)),
                    color = DesktopColors.TextPrimary,
                    fontSize = 13.sp,
                    fontWeight = FontWeight.Medium,
                    modifier = Modifier.padding(horizontal = 16.dp, vertical = 4.dp)
                )
            }
            items(rows, key = { it.comment.commentId }) { row ->
                val reply = row.comment
                CommentRow(
                    comment = reply,
                    modifier = Modifier.padding(horizontal = 8.dp)
                        .floorThread(row, FloorThread, DesktopColors.Overlay.copy(alpha = 0.16f))
                        .padding(start = if (row.nested) NestedIndent else 0.dp),
                    avatarSize = if (row.nested) NestedAvatarSize else ReplyAvatarSize,
                    isFloorOwner = state.isFloorOwner(reply.user),
                    replyTo = row.replyTo,
                    quote = row.quote,
                    canLike = canLike,
                    onLike = { host.like(reply) },
                    onReply = if (canReply) ({ onReply(reply) }) else null,
                    onBlock = blockAction(reply),
                    onDelete = deleteAction(reply)
                )
            }
            if (state.isLoadingMore) {
                item(key = "loading") {
                    Box(Modifier.fillMaxWidth().padding(16.dp), contentAlignment = Alignment.Center) {
                        CircularProgressIndicator(color = DesktopColors.Accent, modifier = Modifier.size(20.dp), strokeWidth = 2.dp)
                    }
                }
            }
            if (needsManualLoad) {
                item(key = "blocked_page_hint") { BlockedPageHint(onLoadMore = host::loadMoreFloor) }
            }
            state.loadMoreError?.let { message ->
                item(key = "load_more_error") { LoadMoreError(message, host::loadMoreFloor) }
            }
        }
    }
}
