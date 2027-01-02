package com.lin0721.linmusic.core.comment.presentation

import com.lin0721.linmusic.core.comment.domain.CommentFloorState
import com.lin0721.linmusic.core.model.BeRepliedComment
import com.lin0721.linmusic.core.model.CommentItem
import com.lin0721.linmusic.core.model.CommentUser
import com.lin0721.linmusic.core.source.MusicPlatform
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class FloorRepliesTest {

    private val owner = CommentItem(commentId = 100L, user = user(100L), content = "楼主")

    private fun user(id: Long) = CommentUser(userId = id, nickname = "用户$id")

    private fun reply(id: Long, to: Long = owner.commentId, text: String? = "原文$to") = CommentItem(
        commentId = id,
        user = user(id),
        content = "内容$id",
        beReplied = listOf(BeRepliedComment(user(to), text, to))
    )

    private fun floor(vararg pages: List<CommentItem>, sent: List<CommentItem> = emptyList()) = CommentFloorState.Success(
        ownerComment = owner,
        replies = sent + pages.flatMap { it },
        hasMore = false,
        replyPages = pages.flatMapIndexed { index, page -> page.map { it.commentId to index + 1 } }.toMap()
    )

    private fun ids(rows: List<FloorReply>) = rows.map { it.comment.commentId }

    @Test
    fun `直接回复楼主的各自成行且不重复引用楼主`() {
        val rows = arrangeFloorReplies(floor(listOf(reply(1L), reply(2L), CommentItem(commentId = 3L))))
        assertEquals(listOf(1L, 2L, 3L), ids(rows))
        assertTrue(rows.none { it.nested || it.continuesBelow || it.quote != null || it.replyTo != null })
    }

    @Test
    fun `再深的回复也只缩进一级并标明对象`() {
        val chain = (2L..30L).map { reply(it, to = it - 1) }
        val rows = arrangeFloorReplies(floor(listOf(reply(1L)) + chain + reply(40L)))
        assertEquals((1L..30L).toList() + 40L, ids(rows))
        assertFalse(rows.first().nested)
        assertTrue(rows.subList(1, 30).all { it.nested })
        // 直接回复组内第一条的由连线表达，不再写对象
        assertNull(rows[1].replyTo)
        assertEquals("用户2", rows[2].replyTo)
        assertEquals("用户29", rows[29].replyTo)
        assertTrue(rows[28].continuesBelow)
        assertFalse(rows[29].continuesBelow)
        assertFalse(rows[30].nested)
    }

    @Test
    fun `穿插的对话按组归拢并保持先后`() {
        val rows = arrangeFloorReplies(floor(listOf(reply(1L), reply(2L), reply(3L, to = 1L), reply(4L, to = 2L), reply(5L, to = 3L))))
        assertEquals(listOf(1L, 3L, 5L, 2L, 4L), ids(rows))
    }

    @Test
    fun `翻页加载的回复不插回前一页的组`() {
        val first = floor(listOf(reply(1L), reply(2L)))
        val both = floor(listOf(reply(1L), reply(2L)), listOf(reply(3L, to = 1L), reply(4L, to = 3L)))
        assertEquals(ids(arrangeFloorReplies(first)), ids(arrangeFloorReplies(both)).take(2))
        val rows = arrangeFloorReplies(both)
        assertEquals(listOf(1L, 2L, 3L, 4L), ids(rows))
        assertFalse(rows[2].nested)
        assertEquals("原文1", rows[2].quote?.content)
        assertTrue(rows[3].nested)
    }

    @Test
    fun `对象没有加载到时附原文且原文为空只留昵称`() {
        val rows = arrangeFloorReplies(floor(listOf(reply(1L, to = 9L), reply(2L, to = 9L, text = null))))
        assertEquals("原文9", rows[0].quote?.content)
        assertNull(rows[0].replyTo)
        assertNull(rows[1].quote)
        assertEquals("用户9", rows[1].replyTo)
    }

    @Test
    fun `刚发出的回复排到对象那一组的末尾`() {
        val sent = reply(-5L, to = 1L)
        val rows = arrangeFloorReplies(floor(listOf(reply(1L), reply(2L, to = 1L)), listOf(reply(3L)), sent = listOf(sent)))
        assertEquals(listOf(1L, 2L, -5L, 3L), ids(rows))
    }

    @Test
    fun `没有对象id时按昵称与原文匹配`() {
        fun kugou(id: Long, quoted: CommentItem) = CommentItem(
            commentId = id,
            user = user(id),
            content = "内容$id",
            beReplied = listOf(BeRepliedComment(CommentUser(nickname = quoted.user.nickname), quoted.content))
        )
        val first = kugou(1L, owner)
        val rows = arrangeFloorReplies(floor(listOf(first, kugou(2L, first))))
        assertNull(rows[0].quote)
        assertTrue(rows[1].nested)
    }

    @Test
    fun `引用自己或互相引用时每条仍只出现一次`() {
        val rows = arrangeFloorReplies(floor(listOf(reply(1L, to = 2L), reply(2L, to = 1L), reply(3L, to = 3L), reply(4L, to = 1L))))
        assertEquals(listOf(1L, 2L, 3L, 4L), ids(rows))
    }

    @Test
    fun `楼主标识按账号判断且没有数字id时比对整个用户`() {
        val state = floor(emptyList())
        assertTrue(state.isFloorOwner(CommentUser(userId = 100L, nickname = "改名后")))
        assertFalse(state.isFloorOwner(user(1L)))
        val qqUser = CommentUser(nickname = "同名", avatarUrl = "a", platform = MusicPlatform.QQ)
        val qqFloor = state.copy(ownerComment = owner.copy(user = qqUser))
        assertTrue(qqFloor.isFloorOwner(qqUser.copy()))
        assertFalse(qqFloor.isFloorOwner(qqUser.copy(avatarUrl = "b")))
    }
}
