package com.lin0721.linmusic.core.qq

import com.lin0721.linmusic.core.auth.UserPreferences
import com.lin0721.linmusic.core.kugou.runCatchingCancellable
import com.lin0721.linmusic.core.network.AppError
import com.lin0721.linmusic.core.source.MusicPlatform
import kotlinx.coroutines.flow.first
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put

data class QqAddCommentResultDto(
    val commentId: String,
    val parentCommentId: String = "",
    val subCode: Int = 0,
    val message: String = "",
    val verifyUrl: String = ""
)

// QQ 音乐评论写服务
class QqCommentService(
    private val cgiClient: QqCgiClient,
    private val userPreferences: UserPreferences
) {
    suspend fun addComment(
        bizId: String,
        content: String,
        bizType: Int = BIZ_TYPE_SONG,
        replyCommentId: String? = null,
        bizSubType: Int? = null
    ): Result<QqAddCommentResultDto> = runCatchingCancellable {
        val credential = activeCredential() ?: throw AppError.Unauthorized
        val cleanBizId = bizId.trim()
        require(cleanBizId.isNotEmpty()) { "缺少 QQ 评论业务 ID" }
        val cleanContent = content.trim()
        require(cleanContent.isNotEmpty()) { "评论内容不能为空" }

        val response = cgiClient.executeCgi(
            module = "music.globalComment.CommentWriteServer",
            method = "AddComment",
            param = buildJsonObject {
                put("Content", cleanContent)
                put("BizType", bizType)
                put("BizId", cleanBizId)
                replyCommentId?.trim()?.takeIf { it.isNotEmpty() }?.let {
                    put("RepliedCmId", it)
                }
                if (bizSubType != null) {
                    put("BizSubType", bizSubType)
                }
            },
            credentialOverride = credential
        )
        val subCode = response.data.qqSafeInt("SubCode", 0)
        val msg = response.data.qqSafeString("Msg")
        if (subCode != 0) {
            throw AppError.BizError(subCode, msg.ifBlank { "QQ 音乐评论发送失败 ($subCode)" })
        }
        val commentId = response.data.qqSafeString("AddedCmId")
        val verifyUrl = response.data.qqSafeString("VerifyUrl")
        // 触发风控时 SubCode 仍可能为 0
        if (commentId.isBlank() && verifyUrl.isNotBlank()) {
            throw AppError.BizError(-1, msg.ifBlank { "QQ 音乐要求安全验证，评论未发送" })
        }
        QqAddCommentResultDto(
            commentId = commentId,
            parentCommentId = response.data.qqSafeString("ParentCmId"),
            subCode = subCode,
            message = msg,
            verifyUrl = verifyUrl
        )
    }

    suspend fun deleteComment(commentId: String): Result<Unit> = runCatchingCancellable {
        val credential = activeCredential() ?: throw AppError.Unauthorized
        val cleanId = commentId.trim()
        require(cleanId.isNotEmpty()) { "缺少 QQ 评论 ID" }

        val response = cgiClient.executeCgi(
            module = "music.globalComment.CommentWriteServer",
            method = "DelComment",
            param = buildJsonObject { put("CommentId", cleanId) },
            credentialOverride = credential
        )
        // 字段名与 AddComment 的 SubCode 大小写不同
        val subCode = response.data.qqSafeInt("Subcode", 0)
        if (subCode != 0) {
            throw AppError.BizError(
                subCode,
                response.data.qqSafeString("Msg").ifBlank { "QQ 音乐评论删除失败 ($subCode)" }
            )
        }
    }

    private suspend fun activeCredential(): QqCredential? {
        val account = userPreferences.activeAccountOf(MusicPlatform.QQ).first() ?: return null
        return QqCredential.fromCredentialMap(account.credentials, fallbackUid = account.effectivePlatformUid)
            .takeIf { it.isValid }
    }

    companion object {
        const val BIZ_TYPE_SONG = 1
        const val BIZ_TYPE_ALBUM = 2
        const val BIZ_TYPE_PLAYLIST = 3
    }
}
