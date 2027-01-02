package com.lin0721.linmusic.core.comment.presentation

import com.lin0721.linmusic.core.comment.domain.CommentFloorState
import com.lin0721.linmusic.core.model.BeRepliedComment
import com.lin0721.linmusic.core.model.CommentItem
import com.lin0721.linmusic.core.model.CommentUser

// 楼层里的一行。最多缩进一级，更深的回复留在同一组内，用 replyTo 标明对象
data class FloorReply(
    val comment: CommentItem,
    val nested: Boolean = false,
    // 同组下面还有回复，连线要继续往下画
    val continuesBelow: Boolean = false,
    val replyTo: String? = null,
    // 对象没有排在同一组时附上原文
    val quote: BeRepliedComment? = null
)

fun CommentFloorState.Success.isFloorOwner(user: CommentUser): Boolean {
    val owner = ownerComment.user
    // QQ 不返回数字 id
    return if (owner.userId != 0L) owner.userId == user.userId && owner.platform == user.platform else owner == user
}

// 把互相回复的评论排到一起；翻页加载的回复不插回前面的组，避免出现在已经划过的位置
fun arrangeFloorReplies(floor: CommentFloorState.Success): List<FloorReply> {
    val replies = floor.replies
    val byId = replies.associateBy { it.commentId }
    val byContent = replies.asReversed().associateBy { it.user.nickname to it.content }

    fun parentOf(reply: CommentItem): CommentItem? {
        val quoted = reply.quotedReply(floor.ownerComment) ?: return null
        val parent = quoted.beRepliedCommentId?.let(byId::get)
            ?: byContent[quoted.user?.nickname.orEmpty() to quoted.content.orEmpty()]
                .takeIf { quoted.beRepliedCommentId == null }
            ?: return null
        // 刚发出的回复没有页码，直接归到对象所在的组
        val page = floor.replyPages[reply.commentId]
        return parent.takeIf { page == null || page == floor.replyPages[parent.commentId] }
    }

    val parents = replies.associate { it.commentId to parentOf(it) }

    fun rootOf(reply: CommentItem): CommentItem {
        val visited = mutableSetOf<Long>()
        var current = reply
        while (visited.add(current.commentId)) current = parents[current.commentId] ?: return current
        // 互相引用成环时各自单独成行
        return reply
    }

    return replies.groupBy { rootOf(it).commentId }
        .let { groups -> replies.mapNotNull { root -> groups[root.commentId]?.let { root to it } } }
        .flatMap { (root, members) ->
            val children = members.filter { it.commentId != root.commentId }
                .sortedBy { if (it.commentId in floor.replyPages) 0 else 1 }
            val quoted = root.quotedReply(floor.ownerComment)
            val hasQuoteText = !quoted?.content.isNullOrBlank()
            listOf(
                FloorReply(
                    comment = root,
                    continuesBelow = children.isNotEmpty(),
                    replyTo = quoted?.user?.nickname?.takeIf { !hasQuoteText && it.isNotBlank() },
                    quote = quoted?.takeIf { hasQuoteText }
                )
            ) + children.mapIndexed { index, child ->
                val parent = parents[child.commentId]
                FloorReply(
                    comment = child,
                    nested = true,
                    continuesBelow = index < children.lastIndex,
                    replyTo = parent?.takeIf { it.commentId != root.commentId }?.user?.nickname
                )
            }
        }
}

// 被回复的评论，直接回复楼主时为空
private fun CommentItem.quotedReply(owner: CommentItem): BeRepliedComment? {
    val quoted = beReplied?.firstOrNull() ?: return null
    val toOwner = quoted.beRepliedCommentId?.let { it == owner.commentId }
        // 酷狗只给昵称与原文
        ?: (quoted.user?.nickname == owner.user.nickname && quoted.content == owner.content)
    return quoted.takeIf { !toOwner }
}
