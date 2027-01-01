package com.lin0721.linmusic.core.comment.domain

import com.lin0721.linmusic.core.comment.data.CommentRepository
import com.lin0721.linmusic.core.comment.data.CommentSortType
import com.lin0721.linmusic.core.comment.data.isQQThread
import com.lin0721.linmusic.core.comment.data.qqSongIdOfThread
import com.lin0721.linmusic.core.comment.ui.CommentsState
import com.lin0721.linmusic.core.i18n.AppI18n
import com.lin0721.linmusic.core.model.BeRepliedComment
import com.lin0721.linmusic.core.model.CommentItem
import com.lin0721.linmusic.core.model.CommentUser
import com.lin0721.linmusic.core.network.ResourceProvider
import com.lin0721.linmusic.core.network.toUserMessage
import com.lin0721.linmusic.core.platform.TrackId
import com.lin0721.linmusic.core.platform.UnifiedComment
import com.lin0721.linmusic.core.platform.repository.CommentTarget
import com.lin0721.linmusic.core.platform.repository.PlatformCommentRouter
import com.lin0721.linmusic.core.source.MusicPlatform
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.launch
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlin.math.absoluteValue

private const val PAGE_SIZE = 20

// 评论交互与可浏览清单解耦
private val COMMENT_INTERACTIVE_PLATFORMS = setOf(MusicPlatform.NETEASE, MusicPlatform.KUGOU, MusicPlatform.QQ)

// 这两个平台按页码或偏移自行换算游标，其余评论取自 QQ，须回传上一页的 SeqNo
private val PAGE_CURSOR_PLATFORMS = setOf(MusicPlatform.NETEASE, MusicPlatform.KUGOU)

sealed interface CommentComposerState {
    data object Idle : CommentComposerState
    data object Submitting : CommentComposerState
    // 提交失败，未清空输入框内容，UI 侧据此保留用户已输入的草稿而不是清空重打
    data object Failed : CommentComposerState
}

sealed interface CommentFloorState {
    data object Idle : CommentFloorState
    data object Loading : CommentFloorState
    data class Success(
        val ownerComment: CommentItem,
        val replies: List<CommentItem>,
        val hasMore: Boolean,
        val isLoadingMore: Boolean = false,
        val loadMoreError: String? = null
    ) : CommentFloorState
    data class Error(val message: String, val ownerComment: CommentItem) : CommentFloorState
}

private data class TabCacheEntry(
    val state: CommentsState.Success,
    val pageNo: Int,
    // 首屏替换后不再回滚上一份列表；分页追加保留列表身份。
    val listGeneration: Long,
    // 当前 total 对应的服务端结果代次，不必等于本排序自己的最后分页代次。
    val totalResultGeneration: Long
)

// 评论区共享逻辑：Player/Playlist 两个 ViewModel 各自持有一个实例并转发状态，
// 避免加载/分页/排序/点赞/发表/回复/删除/楼层这些逻辑在两处重复实现
class CommentsSectionController(
    private val scope: CoroutineScope,
    private val repository: CommentRepository,
    private val onToast: suspend (String) -> Unit,
    private val resourceProvider: ResourceProvider,
    private val platformCommentRouter: PlatformCommentRouter? = null
) {

    private val _commentsState = MutableStateFlow<CommentsState>(CommentsState.Loading())
    val commentsState: StateFlow<CommentsState> = _commentsState.asStateFlow()

    private val _composerState = MutableStateFlow<CommentComposerState>(CommentComposerState.Idle)
    val composerState: StateFlow<CommentComposerState> = _composerState.asStateFlow()

    private val _floorState = MutableStateFlow<CommentFloorState>(CommentFloorState.Idle)
    val floorState: StateFlow<CommentFloorState> = _floorState.asStateFlow()

    // 每次更换评论对象时递增，界面据此清掉指向旧评论的回复对象
    private val _targetVersion = MutableStateFlow(0)
    val targetVersion: StateFlow<Int> = _targetVersion.asStateFlow()

    private var threadId: String = ""
    private var currentTarget: CommentTarget? = null
    private var currentKugouSpecialId: String? = null
    private var currentSortType: CommentSortType = CommentSortType.RECOMMEND
    private var currentPageNo: Int = 1
    // 主列表请求代次：切歌/复位/切排序（包括命中缓存）后，即使目标重新相同，迟到响应也不能写回。
    private var pageRequestGeneration: Long = 0L
    // 同一个有效 Flow 也可能多次发出服务端页；每次成功结果都有独立身份。
    private var pageResultSequence: Long = 0L
    // 楼层打开、关闭或复位后，旧请求不能覆盖当前楼层与分页游标。
    private var floorRequestToken: Long = 0L
    private var currentFloorPageNo: Int = 1
    private var currentFloorCursor: Long? = null
    private var currentFloorTotal: Int = 0
    private var currentFloorLoaded: Int = 0
    private val sortCache = mutableMapOf<CommentSortType, TabCacheEntry>()

    val activePlatform: MusicPlatform
        get() = currentTarget?.platform ?: if (isQQThread(threadId)) MusicPlatform.QQ else MusicPlatform.NETEASE

    fun load(threadId: String) {
        if (this.currentTarget == null && this.threadId == threadId && _commentsState.value is CommentsState.Success) {
            return
        }
        if (this.currentTarget != null || this.threadId != threadId) {
            onTargetChanged()
        }
        this.currentTarget = null
        this.currentKugouSpecialId = null
        this.threadId = threadId
        sortCache.clear()
        this.currentPageNo = 1
        _commentsState.value = CommentsState.Loading(sortType = currentSortType)
        fetchPage(pageNo = 1, sortType = currentSortType, previousCursor = null, append = false)
    }

    fun loadTarget(target: CommentTarget) {
        if (platformCommentRouter == null && target.platform == MusicPlatform.NETEASE) {
            legacyNeteaseThreadId(target)?.let {
                load(it)
                return
            }
        }
        if (this.currentTarget == target && _commentsState.value is CommentsState.Success) {
            return
        }
        if (this.currentTarget != target) {
            onTargetChanged()
        }
        this.currentTarget = target
        this.currentKugouSpecialId = null
        this.threadId = ""
        sortCache.clear()
        this.currentPageNo = 1
        _commentsState.value = CommentsState.Loading(sortType = currentSortType)
        fetchPage(pageNo = 1, sortType = currentSortType, previousCursor = null, append = false)
    }

    private fun onTargetChanged() {
        pageRequestGeneration++
        _targetVersion.value++
        resetTransientUi()
    }

    fun retry() {
        if (currentTarget != null || threadId.isNotEmpty()) {
            fetchPage(pageNo = currentPageNo, sortType = currentSortType, previousCursor = null, append = false)
        }
    }

    fun loadMore() {
        val state = _commentsState.value as? CommentsState.Success ?: return
        if (!state.hasMore || state.isLoadingMore) return
        _commentsState.value = state.copy(isLoadingMore = true, loadMoreError = null)
        fetchPage(pageNo = currentPageNo + 1, sortType = currentSortType, previousCursor = state.cursor, append = true)
    }

    fun changeSort(sortType: CommentSortType) {
        if (sortType == currentSortType) return
        pageRequestGeneration++
        currentSortType = sortType
        val cached = sortCache[sortType]
        if (cached != null) {
            currentPageNo = cached.pageNo
            // 点赞/发评/删评等可在分页尚未返回时保存列表快照；切回缓存后旧分页已失效。
            // 保留当时的评论、页号和游标，只清理已失效的加载状态。
            val restored = if (cached.state.isLoadingMore) {
                cached.state.copy(isLoadingMore = false, loadMoreError = null)
            } else {
                cached.state
            }
            sortCache[sortType] = cached.copy(state = restored)
            _commentsState.value = restored
        } else {
            val lastTotal = (_commentsState.value as? CommentsState.Success)?.total
                ?: _commentsState.value.totalCount
            _commentsState.value = CommentsState.Loading(sortType = sortType, totalCount = lastTotal)
            currentPageNo = 1
            fetchPage(pageNo = 1, sortType = sortType, previousCursor = null, append = false)
        }
    }

    private fun cacheFetchedPage(state: CommentsState.Success, pageNo: Int, append: Boolean) {
        val generation = ++pageResultSequence
        val previous = sortCache[state.sortType]
        val listGeneration = if (append) previous?.listGeneration ?: generation else generation
        sortCache[state.sortType] = TabCacheEntry(state, pageNo, listGeneration, generation)
    }

    // 乐观操作保留当前有效列表及服务端页结果的身份，不把一次局部修改当成首屏替换。
    private fun cacheListMutation(state: CommentsState.Success, pageNo: Int) {
        val previous = sortCache[state.sortType]
        sortCache[state.sortType] = previous?.copy(state = state, pageNo = pageNo)
            ?: (++pageResultSequence).let { TabCacheEntry(state, pageNo, it, 0L) }
    }

    private fun fetchPage(pageNo: Int, sortType: CommentSortType, previousCursor: String?, append: Boolean) {
        val requestGeneration = ++pageRequestGeneration
        if (!append && _commentsState.value !is CommentsState.Loading) {
            val lastTotal = (_commentsState.value as? CommentsState.Success)?.total
                ?: _commentsState.value.totalCount
            _commentsState.value = CommentsState.Loading(sortType = sortType, totalCount = lastTotal)
        }
        val cursor = if (activePlatform in PAGE_CURSOR_PLATFORMS) {
            sortType.cursorFor(pageNo, PAGE_SIZE, previousCursor)
        } else {
            previousCursor.orEmpty()
        }
        val requestThreadId = threadId
        val requestTarget = currentTarget
        val router = platformCommentRouter

        if (requestTarget != null && router != null) {
            scope.launch {
                router.getComments(requestTarget, pageNo, PAGE_SIZE, cursor, sortType).collect { result ->
                    if (requestGeneration != pageRequestGeneration || requestTarget != currentTarget || sortType != currentSortType) return@collect
                    result.onSuccess { data ->
                        currentPageNo = pageNo
                        if (!data.kugouSpecialId.isNullOrBlank()) {
                            currentKugouSpecialId = data.kugouSpecialId
                        }
                        val previous = if (append) _commentsState.value as? CommentsState.Success else null
                        val mappedNormal = data.comments.map { it.toCommentItem() }
                        val mappedHot = if (append) previous?.hotComments.orEmpty() else data.hotComments.map { it.toCommentItem() }
                        val mergedComments = if (append && previous != null) previous.comments + mappedNormal else mappedNormal
                        val platform = requestTarget.platform
                        val interactive = platform in COMMENT_INTERACTIVE_PLATFORMS
                        val readOnly = !interactive || data.readOnly
                        val writable = !readOnly
                        val newState = CommentsState.Success(
                            hotComments = mappedHot,
                            comments = mergedComments,
                            total = data.totalCount,
                            sortType = sortType,
                            cursor = data.cursor,
                            hasMore = data.hasMore,
                            isLoadingMore = false,
                            readOnly = readOnly,
                            platform = platform,
                            canLike = platform == MusicPlatform.NETEASE ||
                                (platform == MusicPlatform.QQ && writable),
                            canReply = writable,
                            canDelete = writable,
                            supportsFloor = interactive,
                            supportsSort = interactive
                        )
                        _commentsState.value = newState
                        cacheFetchedPage(newState, pageNo, append)
                    }.onFailure { error ->
                        if (append) {
                            val previous = _commentsState.value as? CommentsState.Success
                            if (previous != null) {
                                _commentsState.value = previous.copy(
                                    isLoadingMore = false,
                                    loadMoreError = error.toUserMessage(resourceProvider)
                                )
                            }
                        } else {
                            val lastTotal = _commentsState.value.totalCount
                            _commentsState.value = CommentsState.Error(
                                message = error.toUserMessage(resourceProvider),
                                sortType = sortType,
                                totalCount = lastTotal
                            )
                        }
                    }
                }
            }
            return
        }

        scope.launch {
            repository.getCommentsV2(requestThreadId, pageNo, PAGE_SIZE, cursor, sortType).collect { result ->
                // 代次同时覆盖 A→B→A、排序切回和同目标的新请求，不能只比较 threadId/排序。
                if (requestGeneration != pageRequestGeneration || requestTarget != currentTarget || requestThreadId != threadId || sortType != currentSortType) return@collect
                result.onSuccess { data ->
                    currentPageNo = pageNo
                    val previous = if (append) _commentsState.value as? CommentsState.Success else null
                    val mergedComments = if (append && previous != null) previous.comments + data.comments else data.comments
                    val readOnly = isQQThread(requestThreadId)
                    val newState = CommentsState.Success(
                        hotComments = if (append) previous?.hotComments.orEmpty() else emptyList(),
                        comments = mergedComments,
                        total = data.totalCount,
                        sortType = sortType,
                        cursor = data.cursor,
                        hasMore = data.hasMore,
                        isLoadingMore = false,
                        readOnly = readOnly,
                        platform = if (readOnly) MusicPlatform.QQ else MusicPlatform.NETEASE,
                        // QQ 线程的楼层经平台路由读取
                        supportsFloor = !readOnly || platformCommentRouter != null
                    )
                    _commentsState.value = newState
                    cacheFetchedPage(newState, pageNo, append)
                }.onFailure { error ->
                    if (append) {
                        val previous = _commentsState.value as? CommentsState.Success
                        if (previous != null) {
                            _commentsState.value = previous.copy(
                                isLoadingMore = false,
                                loadMoreError = error.toUserMessage(resourceProvider)
                            )
                        }
                    } else {
                        val lastTotal = _commentsState.value.totalCount
                        _commentsState.value = CommentsState.Error(
                            message = error.toUserMessage(resourceProvider),
                            sortType = sortType,
                            totalCount = lastTotal
                        )
                    }
                }
            }
        }
    }

    // 楼层里的回复不在主列表中，需同时改楼层状态，否则点赞后界面不变
    fun like(comment: CommentItem) {
        val requestTarget = currentTarget
        val requestThreadId = threadId
        if ((requestTarget == null && requestThreadId.isEmpty()) || comment.commentId == 0L) return
        if (requestTarget != null && requestTarget.platform == MusicPlatform.KUGOU) {
            scope.launch { onToast(AppI18n.current.social.comment.toastKugouLikeUnsupported) }
            return
        }
        val targetLike = !comment.liked
        applyLikeState(comment.commentId, targetLike)

        scope.launch {
            val flow = if (requestTarget != null && platformCommentRouter != null) {
                val commentKey = comment.commentKey.ifBlank { comment.commentId.toString() }
                platformCommentRouter.likeComment(requestTarget, commentKey, targetLike)
            } else {
                repository.likeComment(requestThreadId, comment.commentId, targetLike)
            }
            flow.collect { result ->
                if (requestTarget != currentTarget || requestThreadId != threadId) return@collect
                result.onFailure { error ->
                    applyLikeState(comment.commentId, !targetLike)
                    onToast(error.toUserMessage(resourceProvider))
                }
            }
        }
    }

    // 按目标状态改写，已是目标状态的条目不动，回滚时不会把计数改错
    private fun applyLikeState(commentId: Long, liked: Boolean) {
        fun CommentItem.withLike(): CommentItem =
            if (this.commentId != commentId || this.liked == liked) this
            else copy(liked = liked, likedCount = (likedCount + if (liked) 1 else -1).coerceAtLeast(0))

        fun CommentsState.Success.withLike(): CommentsState.Success = copy(
            comments = comments.map { it.withLike() },
            hotComments = hotComments.map { it.withLike() }
        )

        (_commentsState.value as? CommentsState.Success)?.let { state ->
            _commentsState.value = state.withLike()
        }
        sortCache.keys.toList().forEach { type ->
            sortCache[type]?.let { entry -> sortCache[type] = entry.copy(state = entry.state.withLike()) }
        }
        (_floorState.value as? CommentFloorState.Success)?.let { floor ->
            _floorState.value = floor.copy(
                ownerComment = floor.ownerComment.withLike(),
                replies = floor.replies.map { it.withLike() }
            )
        }
    }

    // author 用于服务端未按预期返回新评论对象时，本地兜底构造一条乐观展示的评论——
    fun submitComment(content: String, author: CommentUser) {
        if (content.isBlank() || !hasActiveSource()) return
        _composerState.value = CommentComposerState.Submitting
        val requestTarget = currentTarget
        val requestThreadId = threadId
        val optimisticComment = buildOptimisticComment(author, content)
        scope.launch {
            val resultFlow = if (requestTarget != null && platformCommentRouter != null) {
                platformCommentRouter.addComment(requestTarget, content).let { flow ->
                    kotlinx.coroutines.flow.flow {
                        flow.collect { res -> emit(res.map { it?.toCommentItem() }) }
                    }
                }
            } else {
                repository.addComment(requestThreadId, content)
            }
            resultFlow.collect { result ->
                if (requestTarget != currentTarget || requestThreadId != threadId) return@collect
                result.onSuccess { newComment ->
                    _composerState.value = CommentComposerState.Idle
                    onToast(AppI18n.current.social.comment.toastSendSuccess)
                    val state = _commentsState.value as? CommentsState.Success ?: return@onSuccess
                    val commentToInsert = newComment ?: optimisticComment
                    val newTotal = state.total + 1
                    val updatedState = state.copy(comments = listOf(commentToInsert) + state.comments, total = newTotal)
                    _commentsState.value = updatedState
                    cacheListMutation(updatedState, currentPageNo)

                    // 跨 Tab 同步总评论数时也传递服务端总数来源，不改变各自的列表身份。
                    val totalResultGeneration = sortCache.getValue(state.sortType).totalResultGeneration
                    sortCache.forEach { (type, entry) ->
                        if (type != state.sortType) {
                            sortCache[type] = entry.copy(
                                state = entry.state.copy(total = newTotal),
                                totalResultGeneration = totalResultGeneration
                            )
                        }
                    }
                }.onFailure { error ->
                    // 失败态不清空输入框内容，交由 UI 保留用户已输入的草稿
                    _composerState.value = CommentComposerState.Failed
                    onToast(error.toUserMessage(resourceProvider))
                }
            }
        }
    }

    fun submitReply(parentCommentId: Long, content: String, author: CommentUser) {
        if (content.isBlank() || !hasActiveSource()) return
        _composerState.value = CommentComposerState.Submitting
        val requestTarget = currentTarget
        val requestThreadId = threadId
        val optimisticReply = buildOptimisticComment(author, content, parentCommentId = parentCommentId)
        val floor = _floorState.value as? CommentFloorState.Success
        val targetComment = findCommentById(parentCommentId)
        scope.launch {
            val resultFlow = if (requestTarget != null && platformCommentRouter != null) {
                val floorOwnerKey = floor?.ownerComment?.let { it.commentKey.ifBlank { it.commentId.toString() } }
                val targetKey = targetComment?.let { it.commentKey.ifBlank { it.commentId.toString() } }
                    ?: parentCommentId.toString()
                val isSubReply = floor != null && floor.ownerComment.commentId != parentCommentId
                val tid = floorOwnerKey ?: targetKey
                val pid = if (isSubReply) targetKey else "0"
                platformCommentRouter.replyComment(
                    target = requestTarget,
                    commentId = tid,
                    content = content,
                    pid = pid,
                    replyUserName = if (isSubReply) targetComment?.user?.nickname else null,
                    replyContent = if (isSubReply) targetComment?.content else null,
                    kugouSpecialId = currentKugouSpecialId
                ).let { flow ->
                    kotlinx.coroutines.flow.flow {
                        flow.collect { res -> emit(res.map { it?.toCommentItem() }) }
                    }
                }
            } else {
                repository.replyComment(requestThreadId, parentCommentId, content)
            }
            resultFlow.collect { result ->
                if (requestTarget != currentTarget || requestThreadId != threadId) return@collect
                result.onSuccess { newComment ->
                    _composerState.value = CommentComposerState.Idle
                    onToast(AppI18n.current.social.comment.toastSendSuccess)

                    val currentFloor = _floorState.value as? CommentFloorState.Success
                    val commentToInsert = newComment ?: optimisticReply
                    if (currentFloor != null) {
                        _floorState.value = currentFloor.copy(replies = listOf(commentToInsert) + currentFloor.replies)
                    }

                    // 楼主评论的"展开 N 条回复"计数同步 +1，不管当前有没有打开楼层页都要更新
                    val topLevelCommentId = currentFloor?.ownerComment?.commentId ?: parentCommentId
                    adjustReplyCount(topLevelCommentId, 1)
                }.onFailure { error ->
                    _composerState.value = CommentComposerState.Failed
                    onToast(error.toUserMessage(resourceProvider))
                }
            }
        }
    }

    private fun adjustReplyCount(commentId: Long, delta: Int) {
        val listState = _commentsState.value as? CommentsState.Success ?: return
        fun CommentItem.adjusted() =
            if (this.commentId == commentId) copy(replyCount = (replyCount + delta).coerceAtLeast(0)) else this
        val updated = listState.copy(
            comments = listState.comments.map { it.adjusted() },
            hotComments = listState.hotComments.map { it.adjusted() }
        )
        _commentsState.value = updated
        cacheListMutation(updated, currentPageNo)
    }

    // 楼层回复不计入主列表总数，只改楼层与楼主的回复数
    private fun deleteQqReply(comment: CommentItem, floor: CommentFloorState.Success) {
        val requestTarget = currentTarget ?: return
        val router = platformCommentRouter ?: return
        val index = floor.replies.indexOfFirst { it.commentKey == comment.commentKey }
        val ownerId = floor.ownerComment.commentId
        _floorState.value = floor.copy(replies = floor.replies.filterNot { it.commentKey == comment.commentKey })
        adjustReplyCount(ownerId, -1)
        scope.launch {
            router.deleteComment(requestTarget, comment.commentKey).collect { result ->
                if (requestTarget != currentTarget) return@collect
                result.onFailure { error ->
                    val current = _floorState.value as? CommentFloorState.Success
                    if (current != null && current.ownerComment.commentId == ownerId) {
                        val replies = current.replies.toMutableList()
                        replies.add(index.coerceIn(0, replies.size), comment)
                        _floorState.value = current.copy(replies = replies)
                    }
                    adjustReplyCount(ownerId, 1)
                    onToast(error.toUserMessage(resourceProvider))
                }
            }
        }
    }

    fun deleteComment(comment: CommentItem) {
        val currentState = _commentsState.value as? CommentsState.Success ?: return
        if (currentState.platform == MusicPlatform.QQ) {
            if (!comment.isSelf) return
            val floor = _floorState.value as? CommentFloorState.Success
            if (floor != null && floor.replies.any { it.commentKey == comment.commentKey }) {
                deleteQqReply(comment, floor)
                return
            }
        }
        val newTotal = (currentState.total - 1).coerceAtLeast(0)
        fun sameComment(first: CommentItem, second: CommentItem): Boolean =
            if (first.commentKey.isNotBlank() && second.commentKey.isNotBlank()) {
                first.commentKey == second.commentKey
            } else {
                first.commentId == second.commentId
            }
        fun isSameComment(item: CommentItem): Boolean = sameComment(comment, item)

        // 只记录本次删评前被影响的列表；在途分页可能使当前显示状态比缓存更新。
        cacheListMutation(currentState, currentPageNo)
        val previousEntries = sortCache.toMap()
        val deleteWatermark = pageResultSequence

        val updated = currentState.copy(
            comments = currentState.comments.filterNot(::isSameComment),
            hotComments = currentState.hotComments.filterNot(::isSameComment),
            total = newTotal
        )
        _commentsState.value = updated
        cacheListMutation(updated, currentPageNo)

        // 跨 Tab 同步删除
        sortCache.forEach { (type, entry) ->
            if (type != currentState.sortType) {
                val updatedState = entry.state.copy(
                    comments = entry.state.comments.filterNot(::isSameComment),
                    hotComments = entry.state.hotComments.filterNot(::isSameComment),
                    total = (entry.state.total - 1).coerceAtLeast(0)
                )
                sortCache[type] = entry.copy(state = updatedState)
            }
        }

        // 将本次删除的条目合回仍有效的当前列表，优先保持原相邻条目，而非覆盖整份状态。
        fun restoreRemoved(current: List<CommentItem>, before: List<CommentItem>): List<CommentItem> {
            if (current.any(::isSameComment)) return current
            val index = before.indexOfFirst(::isSameComment)
            if (index < 0) return current
            fun position(item: CommentItem): Int? = current.indexOfFirst { sameComment(it, item) }.takeIf { it >= 0 }
            val next = before.drop(index + 1).firstNotNullOfOrNull(::position)
            val previous = before.take(index).asReversed().firstNotNullOfOrNull(::position)
            val insertion = next ?: previous?.plus(1) ?: index.coerceIn(0, current.size)
            return current.toMutableList().apply { add(insertion, before[index]) }
        }

        val requestTarget = currentTarget
        val requestThreadId = threadId
        val floorOwnerKey = (_floorState.value as? CommentFloorState.Success)?.ownerComment?.commentKey
            ?.takeIf { it.isNotBlank() }
        scope.launch {
            val flow = if (requestTarget != null && platformCommentRouter != null) {
                val cid = comment.commentKey.ifBlank { comment.commentId.toString() }
                platformCommentRouter.deleteComment(
                    target = requestTarget,
                    commentId = cid,
                    tid = floorOwnerKey,
                    kugouSpecialId = currentKugouSpecialId
                )
            } else {
                repository.deleteComment(requestThreadId, comment.commentId)
            }
            var rolledBack = false
            flow.collect { result ->
                if (requestTarget != currentTarget || requestThreadId != threadId || rolledBack) return@collect
                result.onFailure { error ->
                    rolledBack = true
                    previousEntries.forEach { (sort, before) ->
                        val entry = sortCache[sort] ?: return@forEach
                        // 首屏重新加载（含切歌重开）产生新列表，不能插回旧快照的条目。
                        if (entry.listGeneration != before.listGeneration) return@forEach
                        val visible = (_commentsState.value as? CommentsState.Success)?.takeIf { it.sortType == sort && currentSortType == sort }
                        val latest = visible ?: entry.state
                        // 当前总数可能由另一排序传播；只在它仍源自本次删除前的服务端结果时逆转计数。
                        val restoreTotal = entry.totalResultGeneration <= deleteWatermark && before.state.total > 0
                        val restored = latest.copy(
                            comments = restoreRemoved(latest.comments, before.state.comments),
                            hotComments = restoreRemoved(latest.hotComments, before.state.hotComments),
                            total = latest.total + if (restoreTotal) 1 else 0
                        )
                        sortCache[sort] = entry.copy(state = restored)
                        if (visible != null) _commentsState.value = restored
                    }
                    onToast(error.toUserMessage(resourceProvider))
                }
            }
        }
    }

    fun openFloor(comment: CommentItem) {
        floorRequestToken++
        currentFloorPageNo = 1
        currentFloorCursor = null
        _floorState.value = CommentFloorState.Loading
        fetchFloor(comment, time = -1, pageNo = 1, append = false)
    }

    fun retryFloor() {
        val state = _floorState.value as? CommentFloorState.Error ?: return
        openFloor(state.ownerComment)
    }

    fun loadMoreFloor() {
        val state = _floorState.value as? CommentFloorState.Success ?: return
        if (!state.hasMore || state.isLoadingMore) return
        val lastTime = currentFloorCursor ?: state.replies.lastOrNull()?.time ?: -1
        _floorState.value = state.copy(isLoadingMore = true, loadMoreError = null)
        fetchFloor(state.ownerComment, time = lastTime, pageNo = currentFloorPageNo + 1, append = true)
    }

    fun closeFloor() {
        floorRequestToken++
        _floorState.value = CommentFloorState.Idle
    }

    // 仅重置楼层与输入态，不动已加载列表
    fun resetTransientUi() {
        closeFloor()
        _composerState.value = CommentComposerState.Idle
    }

    // 切歌或关闭弹层时复位状态，避免异步解析期间残留上一首的列表、错误或楼层
    fun reset() {
        pageRequestGeneration++
        threadId = ""
        currentTarget = null
        currentKugouSpecialId = null
        currentSortType = CommentSortType.RECOMMEND
        currentPageNo = 1
        currentFloorPageNo = 1
        currentFloorCursor = null
        currentFloorTotal = 0
        currentFloorLoaded = 0
        sortCache.clear()
        closeFloor()
        _composerState.value = CommentComposerState.Idle
        _commentsState.value = CommentsState.Loading(sortType = CommentSortType.RECOMMEND)
    }

    fun hasActiveSource(): Boolean = currentTarget != null || threadId.isNotEmpty()

    private fun fetchFloor(ownerComment: CommentItem, time: Long, pageNo: Int, append: Boolean) {
        val requestToken = floorRequestToken
        val requestTarget = currentTarget
        val requestThreadId = threadId
        val router = platformCommentRouter
        val floorTarget = requestTarget ?: qqSongIdOfThread(requestThreadId)?.let {
            CommentTarget.TrackTarget(TrackId.qq(it.toString()), qqSongId = it)
        }
        scope.launch {
            if (floorTarget != null && router != null) {
                val parentId = ownerComment.commentKey.ifBlank { ownerComment.commentId.toString() }
                router.getFloorComments(
                    target = floorTarget,
                    parentCommentId = parentId,
                    cursorOrTime = time,
                    pageNo = pageNo,
                    limit = PAGE_SIZE,
                    kugouSpecialId = currentKugouSpecialId
                ).collect { result ->
                    if (requestToken != floorRequestToken || requestTarget != currentTarget || requestThreadId != threadId) return@collect
                    result.onSuccess { data ->
                        currentFloorPageNo = pageNo
                        val previous = _floorState.value as? CommentFloorState.Success
                        val mapped = data.comments.map { it.toCommentItem() }
                        var merged = if (append && previous != null) previous.replies + mapped else mapped
                        var hasMore = data.hasMore
                        if (floorTarget.platform == MusicPlatform.QQ) {
                            // 本地插入的新回复翻页时会再次出现
                            merged = merged.distinctBy { it.commentKey }
                            currentFloorCursor = data.nextCursor
                            if (!append) currentFloorTotal = data.totalCount
                            currentFloorLoaded = (if (append) currentFloorLoaded else 0) + mapped.size
                            // 末页 HasMore 可能仍为 1
                            if (currentFloorTotal > 0 && currentFloorLoaded >= currentFloorTotal) hasMore = false
                        }
                        _floorState.value = CommentFloorState.Success(
                            ownerComment = ownerComment,
                            replies = merged,
                            hasMore = hasMore,
                            isLoadingMore = false
                        )
                    }.onFailure { error ->
                        if (append) {
                            val previous = _floorState.value as? CommentFloorState.Success
                            if (previous != null) {
                                _floorState.value = previous.copy(
                                    isLoadingMore = false,
                                    loadMoreError = error.toUserMessage(resourceProvider)
                                )
                            }
                        } else {
                            _floorState.value = CommentFloorState.Error(error.toUserMessage(resourceProvider), ownerComment)
                        }
                    }
                }
            } else {
                repository.getFloorComments(requestThreadId, ownerComment.commentId, time, PAGE_SIZE).collect { result ->
                    if (requestToken != floorRequestToken || requestTarget != currentTarget || requestThreadId != threadId) return@collect
                    result.onSuccess { data ->
                        currentFloorPageNo = pageNo
                        val previous = _floorState.value as? CommentFloorState.Success
                        val merged = if (append && previous != null) previous.replies + data.comments else data.comments
                        _floorState.value = CommentFloorState.Success(
                            ownerComment = ownerComment,
                            replies = merged,
                            hasMore = data.hasMore,
                            isLoadingMore = false
                        )
                    }.onFailure { error ->
                        if (append) {
                            val previous = _floorState.value as? CommentFloorState.Success
                            if (previous != null) {
                                _floorState.value = previous.copy(
                                    isLoadingMore = false,
                                    loadMoreError = error.toUserMessage(resourceProvider)
                                )
                            }
                        } else {
                            _floorState.value = CommentFloorState.Error(error.toUserMessage(resourceProvider), ownerComment)
                        }
                    }
                }
            }
        }
    }

    private fun findCommentById(commentId: Long): CommentItem? {
        (_floorState.value as? CommentFloorState.Success)?.let { floor ->
            if (floor.ownerComment.commentId == commentId) return floor.ownerComment
            floor.replies.firstOrNull { it.commentId == commentId }?.let { return it }
        }
        val listState = _commentsState.value as? CommentsState.Success ?: return null
        return listState.hotComments.firstOrNull { it.commentId == commentId }
            ?: listState.comments.firstOrNull { it.commentId == commentId }
    }

    private fun legacyNeteaseThreadId(target: CommentTarget): String? = when (target) {
        is CommentTarget.TrackTarget -> target.trackId.neteaseIdOrNull()?.let { "R_SO_4_$it" }
        is CommentTarget.PlaylistTarget -> target.playlistId.neteaseIdOrNull()?.let { "A_PL_0_$it" }
        is CommentTarget.AlbumTarget -> target.albumId.neteaseIdOrNull()?.let { "R_AL_3_$it" }
        is CommentTarget.RawNeteaseThread -> target.threadId
    }

    private fun UnifiedComment.toCommentItem(): CommentItem {
        val numericId = id.toLongOrNull()?.takeIf { it != 0L }
            ?: -(id.hashCode().toLong().absoluteValue + 1L)
        return CommentItem(
            commentId = numericId,
            user = CommentUser(
                userId = author.id?.rawId?.toLongOrNull() ?: 0L,
                nickname = author.nickname,
                avatarUrl = author.avatarUrl,
                platform = author.id?.platform ?: platform
            ),
            content = content,
            time = timeMs,
            timeStr = timeText,
            likedCount = likedCount,
            liked = liked,
            beReplied = repliedTo.map { replied ->
                BeRepliedComment(
                    user = replied.author?.let { a ->
                        CommentUser(
                            userId = a.id?.rawId?.toLongOrNull() ?: 0L,
                            nickname = a.nickname,
                            avatarUrl = a.avatarUrl,
                            platform = a.id?.platform ?: platform
                        )
                    },
                    content = replied.content,
                    beRepliedCommentId = replied.commentId?.toLongOrNull()
                )
            }.takeIf { it.isNotEmpty() },
            replyCount = replyCount,
            parentCommentId = parentCommentId?.toLongOrNull() ?: 0L,
            commentKey = id,
            parentCommentKey = parentCommentId.orEmpty(),
            isSelf = isSelf
        )
    }

    // 服务端未按预期返回新评论对象时的本地兜底：commentId 用负数时间戳标记"未与服务端 ID 对齐"，
    private fun buildOptimisticComment(author: CommentUser, content: String, parentCommentId: Long = 0): CommentItem {
        val now = System.currentTimeMillis()
        return CommentItem(
            commentId = -now,
            user = author,
            content = content,
            time = now,
            timeStr = AppI18n.current.social.comment.timeJustNow,
            likedCount = 0,
            liked = false,
            parentCommentId = parentCommentId
        )
    }
}

