package com.lin0721.linmusic.core.comment.domain

import com.lin0721.linmusic.core.comment.data.CommentSortType
import com.lin0721.linmusic.core.comment.data.CommentsV2Data
import com.lin0721.linmusic.core.comment.data.FloorCommentsData
import com.lin0721.linmusic.core.comment.ui.CommentsState
import com.lin0721.linmusic.core.model.CommentItem
import com.lin0721.linmusic.core.model.CommentUser
import com.lin0721.linmusic.core.network.AppError
import com.lin0721.linmusic.core.network.AppString
import com.lin0721.linmusic.core.comment.data.QQAwareCommentRepository
import com.lin0721.linmusic.core.comment.data.qqSongThreadId
import com.lin0721.linmusic.core.network.ResourceProvider
import com.lin0721.linmusic.core.platform.AccountId
import com.lin0721.linmusic.core.platform.TrackId
import com.lin0721.linmusic.core.platform.UnifiedComment
import com.lin0721.linmusic.core.platform.UnifiedCreator
import com.lin0721.linmusic.core.platform.UnifiedRepliedComment
import com.lin0721.linmusic.core.platform.repository.CommentTarget
import com.lin0721.linmusic.core.platform.repository.PlatformCommentRepository
import com.lin0721.linmusic.core.platform.repository.PlatformCommentRouter
import com.lin0721.linmusic.core.platform.repository.UnifiedCommentsPage
import com.lin0721.linmusic.core.platform.repository.UnifiedFloorCommentsPage
import com.lin0721.linmusic.core.source.MusicPlatform
import com.lin0721.linmusic.core.qq.anonymousQqCommentService
import com.lin0721.linmusic.core.qq.qqCommentListResponse
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.test.runCurrent
import com.lin0721.linmusic.core.comment.data.CommentRepository
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runTest
import okhttp3.mockwebserver.MockWebServer
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlinx.coroutines.ExperimentalCoroutinesApi

@OptIn(ExperimentalCoroutinesApi::class)
class CommentsSectionControllerTest {

    private val fakeResourceProvider = object : ResourceProvider() {
        override fun getString(key: AppString): String = "error"
    }

    private val testAuthor = CommentUser(userId = 99L, nickname = "测试用户", avatarUrl = "")

    private fun newController(repository: FakeCommentRepository, scope: TestScope) =
        CommentsSectionController(
            scope = scope,
            repository = repository,
            onToast = {},
            resourceProvider = fakeResourceProvider
        )

    @Test
    fun `A切B再返回A时初次打开A的迟到主列表不得覆盖最新A`() = runTest {
        val pending = mutableListOf<Pair<String, CompletableDeferred<Result<CommentsV2Data>>>>()
        val repository = object : CommentRepository by FakeCommentRepository() {
            override fun getCommentsV2(
                threadId: String, pageNo: Int, pageSize: Int, cursor: String, sortType: CommentSortType
            ): Flow<Result<CommentsV2Data>> = flow {
                val result = CompletableDeferred<Result<CommentsV2Data>>()
                pending += threadId to result
                emit(result.await())
            }
        }
        val controller = CommentsSectionController(
            scope = this, repository = repository, onToast = {}, resourceProvider = fakeResourceProvider
        )
        controller.load("R_SO_4_10")
        runCurrent()
        controller.reset()
        controller.load("R_SO_4_20")
        runCurrent()
        controller.reset()
        controller.load("R_SO_4_10")
        runCurrent()
        assertEquals(listOf("R_SO_4_10", "R_SO_4_20", "R_SO_4_10"), pending.map { it.first })
        fun page(id: Long) = Result.success(CommentsV2Data(comments = listOf(CommentItem(commentId = id))))
        pending[2].second.complete(page(333L))
        runCurrent()
        assertEquals(333L, (controller.commentsState.value as CommentsState.Success).comments.single().commentId)
        pending[1].second.complete(page(222L))
        runCurrent()
        assertEquals(333L, (controller.commentsState.value as CommentsState.Success).comments.single().commentId)
        pending[0].second.complete(page(111L))
        advanceUntilIdle()
        assertEquals(333L, (controller.commentsState.value as CommentsState.Success).comments.single().commentId)
    }

    @Test
    fun `QQ平台主列表先A后B再A时旧A不得覆盖新A`() = runTest {
        val pending = mutableListOf<Pair<CommentTarget, CompletableDeferred<Result<UnifiedCommentsPage>>>>()
        val repository = object : PlatformCommentRepository by RecordingQqRepository() {
            override fun getComments(
                target: CommentTarget, pageNo: Int, pageSize: Int, cursor: String, sortType: CommentSortType
            ): Flow<Result<UnifiedCommentsPage>> = flow {
                val result = CompletableDeferred<Result<UnifiedCommentsPage>>()
                pending += target to result
                emit(result.await())
            }
        }
        val controller = CommentsSectionController(
            scope = this, repository = FakeCommentRepository(), onToast = {}, resourceProvider = fakeResourceProvider,
            platformCommentRouter = PlatformCommentRouter(mapOf(MusicPlatform.QQ to repository))
        )
        val a = CommentTarget.TrackTarget(TrackId.qq("a"), qqSongId = 10L)
        val b = CommentTarget.TrackTarget(TrackId.qq("b"), qqSongId = 20L)
        controller.loadTarget(a)
        runCurrent()
        controller.loadTarget(b)
        runCurrent()
        controller.loadTarget(a)
        runCurrent()
        assertEquals(listOf(a, b, a), pending.map { it.first })
        fun page(id: String) = Result.success(UnifiedCommentsPage(listOf(UnifiedComment(id = id, platform = MusicPlatform.QQ))))
        pending[2].second.complete(page("333"))
        runCurrent()
        assertEquals(333L, (controller.commentsState.value as CommentsState.Success).comments.single().commentId)
        pending[1].second.complete(page("222"))
        pending[0].second.complete(page("111"))
        advanceUntilIdle()
        assertEquals(333L, (controller.commentsState.value as CommentsState.Success).comments.single().commentId)
    }

    @Test
    fun `切回已缓存排序后拒绝旧分页且允许重新分页`() = runTest {
        val pending = mutableListOf<Pair<Pair<Int, CommentSortType>, CompletableDeferred<Result<CommentsV2Data>>>>()
        val repository = object : CommentRepository by FakeCommentRepository() {
            override fun getCommentsV2(
                threadId: String, pageNo: Int, pageSize: Int, cursor: String, sortType: CommentSortType
            ): Flow<Result<CommentsV2Data>> = flow {
                val result = CompletableDeferred<Result<CommentsV2Data>>()
                pending += (pageNo to sortType) to result
                emit(result.await())
            }
        }
        val controller = CommentsSectionController(
            scope = this, repository = repository, onToast = {}, resourceProvider = fakeResourceProvider
        )
        fun page(id: Long, more: Boolean = false) =
            Result.success(CommentsV2Data(comments = listOf(CommentItem(commentId = id)), hasMore = more, cursor = "next"))
        controller.load("R_SO_4_10")
        runCurrent()
        pending[0].second.complete(page(101L, more = true))
        runCurrent()
        controller.loadMore()
        runCurrent()
        controller.changeSort(CommentSortType.LATEST)
        runCurrent()
        pending[2].second.complete(page(202L))
        runCurrent()
        controller.changeSort(CommentSortType.RECOMMEND)
        runCurrent()
        assertEquals(3, pending.size) // 缓存命中不重复请求
        pending[1].second.complete(page(102L)) // 旧排序的分页迟到
        runCurrent()
        val cached = controller.commentsState.value as CommentsState.Success
        assertEquals(listOf(101L), cached.comments.map { it.commentId })
        assertTrue(cached.hasMore)
        assertFalse(cached.isLoadingMore)
        controller.loadMore()
        runCurrent()
        assertEquals(2 to CommentSortType.RECOMMEND, pending[3].first)
        pending[3].second.complete(page(103L))
        advanceUntilIdle()
        assertEquals(listOf(101L, 103L), (controller.commentsState.value as CommentsState.Success).comments.map { it.commentId })
    }

    @Test
    fun `同目标重试的旧失败被丢弃当前请求仍可更新`() = runTest {
        val pending = mutableListOf<CompletableDeferred<Result<CommentsV2Data>>>()
        val repository = object : CommentRepository by FakeCommentRepository() {
            override fun getCommentsV2(
                threadId: String, pageNo: Int, pageSize: Int, cursor: String, sortType: CommentSortType
            ): Flow<Result<CommentsV2Data>> = flow {
                val result = CompletableDeferred<Result<CommentsV2Data>>()
                pending += result
                emit(result.await())
            }
        }
        val controller = CommentsSectionController(
            scope = this, repository = repository, onToast = {}, resourceProvider = fakeResourceProvider
        )
        controller.load("R_SO_4_10")
        runCurrent()
        controller.retry()
        runCurrent()
        pending[0].complete(Result.failure(AppError.NetworkError))
        runCurrent()
        assertTrue(controller.commentsState.value is CommentsState.Loading)
        // 同一次请求不可因重复选择当前排序而失效。
        controller.changeSort(CommentSortType.RECOMMEND)
        pending[1].complete(Result.success(CommentsV2Data(comments = listOf(CommentItem(commentId = 202L)))))
        advanceUntilIdle()
        assertEquals(202L, (controller.commentsState.value as CommentsState.Success).comments.single().commentId)
    }

    private suspend fun TestScope.assertMutatedBusyCacheCanPage(
        delete: Boolean,
        oldPageFails: Boolean
    ) {
        data class PendingPage(
            val page: Int, val cursor: String, val sort: CommentSortType,
            val deferred: CompletableDeferred<Result<CommentsV2Data>>
        )
        val pending = mutableListOf<PendingPage>()
        val fake = FakeCommentRepository().apply {
            addCommentResult = Result.success(CommentItem(commentId = 303L))
        }
        val repository = object : CommentRepository by fake {
            override fun getCommentsV2(
                threadId: String, pageNo: Int, pageSize: Int, cursor: String, sortType: CommentSortType
            ): Flow<Result<CommentsV2Data>> = flow {
                val result = CompletableDeferred<Result<CommentsV2Data>>()
                pending += PendingPage(pageNo, cursor, sortType, result)
                emit(result.await())
            }
        }
        val controller = CommentsSectionController(
            scope = this, repository = repository, onToast = {}, resourceProvider = fakeResourceProvider
        )
        fun page(ids: List<Long>, total: Int, cursor: String, more: Boolean = true) =
            Result.success(CommentsV2Data(
                comments = ids.map { CommentItem(commentId = it) }, totalCount = total,
                hasMore = more, cursor = cursor
            ))
        controller.load("R_SO_4_10")
        runCurrent()
        pending[0].deferred.complete(page(listOf(111L), 2, "rec"))
        runCurrent()
        controller.changeSort(CommentSortType.LATEST)
        runCurrent()
        pending[1].deferred.complete(page(listOf(201L, 202L), 2, "latest-1"))
        runCurrent()
        controller.loadMore()
        runCurrent()
        assertEquals(2, pending[2].page)
        assertEquals("latest-1", pending[2].cursor)
        assertTrue((controller.commentsState.value as CommentsState.Success).isLoadingMore)
        if (delete) controller.deleteComment(CommentItem(commentId = 201L))
        else controller.submitComment("new", testAuthor)
        runCurrent()
        val expected = if (delete) listOf(202L) else listOf(303L, 201L, 202L)
        val total = if (delete) 1 else 3
        val mutated = controller.commentsState.value as CommentsState.Success
        assertEquals(expected, mutated.comments.map { it.commentId })
        assertEquals(total, mutated.total)
        // 发评/删评必须真实发生在分页仍在途时，使忙状态写入缓存。
        assertTrue(mutated.isLoadingMore)
        controller.changeSort(CommentSortType.RECOMMEND)
        controller.changeSort(CommentSortType.LATEST)
        runCurrent()
        assertEquals(3, pending.size)
        val restored = controller.commentsState.value as CommentsState.Success
        assertEquals(expected, restored.comments.map { it.commentId })
        assertEquals(total, restored.total)
        assertEquals("latest-1", restored.cursor)
        assertTrue(restored.hasMore)
        assertFalse(restored.isLoadingMore)
        assertEquals(null, restored.loadMoreError)
        // 旧分页迟到（成功或失败）不得覆盖已恢复的快照。
        val oldResult = if (oldPageFails) Result.failure(AppError.NetworkError) else page(listOf(999L), 999, "old")
        pending[2].deferred.complete(oldResult)
        runCurrent()
        assertEquals(restored, controller.commentsState.value)
        controller.loadMore()
        runCurrent()
        assertEquals(4, pending.size)
        assertEquals(2, pending[3].page)
        assertEquals("latest-1", pending[3].cursor)
        assertEquals(CommentSortType.LATEST, pending[3].sort)
        pending[3].deferred.complete(page(listOf(404L), total, "latest-2", more = false))
        advanceUntilIdle()
        val final = controller.commentsState.value as CommentsState.Success
        assertEquals(expected + 404L, final.comments.map { it.commentId })
        assertEquals("latest-2", final.cursor)
        assertFalse(final.isLoadingMore)
        assertEquals(null, final.loadMoreError)
    }

    @Test
    fun `分页中发评后切回忙缓存旧成功无效且可继续分页`() = runTest {
        assertMutatedBusyCacheCanPage(delete = false, oldPageFails = false)
    }

    @Test
    fun `分页中乐观删评后切回忙缓存旧失败无效且可继续分页`() = runTest {
        assertMutatedBusyCacheCanPage(delete = true, oldPageFails = true)
    }

    @Test
    fun `同一有效主列表请求可多次发射且同排序无操作不会失效`() = runTest {
        val next = CompletableDeferred<Unit>()
        var requestCount = 0
        val repository = object : CommentRepository by FakeCommentRepository() {
            override fun getCommentsV2(
                threadId: String, pageNo: Int, pageSize: Int, cursor: String, sortType: CommentSortType
            ): Flow<Result<CommentsV2Data>> = flow {
                requestCount++
                emit(Result.success(CommentsV2Data(comments = listOf(CommentItem(commentId = 10L)))))
                next.await()
                emit(Result.success(CommentsV2Data(comments = listOf(CommentItem(commentId = 20L)))))
            }
        }
        val controller = CommentsSectionController(
            scope = this, repository = repository, onToast = {}, resourceProvider = fakeResourceProvider
        )
        controller.load("R_SO_4_10")
        runCurrent()
        assertEquals(10L, (controller.commentsState.value as CommentsState.Success).comments.single().commentId)
        controller.changeSort(CommentSortType.RECOMMEND)
        controller.load("R_SO_4_10")
        runCurrent()
        assertEquals(1, requestCount)
        next.complete(Unit)
        advanceUntilIdle()
        assertEquals(20L, (controller.commentsState.value as CommentsState.Success).comments.single().commentId)
        assertEquals(1, requestCount)
    }

    private suspend fun TestScope.assertDelayedDeleteFailure(
        roundTrip: Boolean,
        failureBeforePage: Boolean,
        oldPageFails: Boolean,
        startFreshPageBeforeRollback: Boolean = false,
        freshPageFinishesBeforeRollback: Boolean = false
    ) {
        data class PendingPage(
            val page: Int, val cursor: String, val sort: CommentSortType,
            val deferred: CompletableDeferred<Result<CommentsV2Data>>
        )
        val pending = mutableListOf<PendingPage>()
        val deletion = CompletableDeferred<Result<Unit>>()
        val fake = FakeCommentRepository().apply { addCommentResult = Result.success(CommentItem(commentId = 303L)) }
        val repository = object : CommentRepository by fake {
            override fun getCommentsV2(
                threadId: String, pageNo: Int, pageSize: Int, cursor: String, sortType: CommentSortType
            ): Flow<Result<CommentsV2Data>> = flow {
                val result = CompletableDeferred<Result<CommentsV2Data>>()
                pending += PendingPage(pageNo, cursor, sortType, result)
                emit(result.await())
            }
            override fun deleteComment(threadId: String, commentId: Long): Flow<Result<Unit>> = flow {
                emit(deletion.await())
            }
        }
        val controller = CommentsSectionController(
            scope = this, repository = repository, onToast = {}, resourceProvider = fakeResourceProvider
        )
        fun page(ids: List<Long>, total: Int, cursor: String, more: Boolean = true) =
            Result.success(CommentsV2Data(
                comments = ids.map { CommentItem(commentId = it) }, totalCount = total,
                hasMore = more, cursor = cursor
            ))
        fun visible() = controller.commentsState.value as CommentsState.Success
        controller.load("R_SO_4_10")
        runCurrent()
        pending[0].deferred.complete(page(listOf(111L, 201L), 2, "rec"))
        runCurrent()
        controller.changeSort(CommentSortType.LATEST)
        runCurrent()
        pending[1].deferred.complete(page(listOf(201L, 202L), 2, "latest-1"))
        runCurrent()
        controller.loadMore()
        runCurrent()
        controller.deleteComment(CommentItem(commentId = 201L))
        runCurrent()
        // 删评失败回滚时不得抹去之后一次已成功的发评。
        controller.submitComment("new", testAuthor)
        runCurrent()
        assertEquals(listOf(303L, 202L), visible().comments.map { it.commentId })
        assertTrue(visible().isLoadingMore)
        if (roundTrip) {
            controller.changeSort(CommentSortType.RECOMMEND)
            assertEquals(listOf(111L), visible().comments.map { it.commentId })
            controller.changeSort(CommentSortType.LATEST)
            runCurrent()
            assertFalse(visible().isLoadingMore)
        }
        if (startFreshPageBeforeRollback) {
            controller.loadMore()
            runCurrent()
            assertEquals(4, pending.size)
            assertTrue(visible().isLoadingMore)
        }
        val oldResponse = if (oldPageFails) Result.failure(AppError.NetworkError)
            else page(listOf(404L), 3, "latest-2")
        if (freshPageFinishesBeforeRollback) {
            pending[3].deferred.complete(page(listOf(505L), 3, "fresh-2"))
            runCurrent()
        }
        if (!failureBeforePage) {
            pending[2].deferred.complete(oldResponse)
            runCurrent()
        }
        deletion.complete(Result.failure(AppError.NetworkError))
        runCurrent()
        val expectedAfterRollback = listOf(303L, 201L, 202L) +
            (if (freshPageFinishesBeforeRollback) listOf(505L) else if (!roundTrip && !failureBeforePage && !oldPageFails) listOf(404L) else emptyList())
        assertEquals(expectedAfterRollback, visible().comments.map { it.commentId })
        assertEquals(3, visible().total)
        val realBusy = (startFreshPageBeforeRollback && !freshPageFinishesBeforeRollback) || (!roundTrip && failureBeforePage)
        assertEquals(realBusy, visible().isLoadingMore)
        if (failureBeforePage) {
            pending[2].deferred.complete(oldResponse)
            runCurrent()
        }
        if (roundTrip) {
            assertEquals(expectedAfterRollback, visible().comments.map { it.commentId })
            assertEquals(realBusy, visible().isLoadingMore)
        }
        if (startFreshPageBeforeRollback && !freshPageFinishesBeforeRollback) {
            pending[3].deferred.complete(page(listOf(505L), 3, "fresh-2"))
            runCurrent()
        }
        // 另一已受乐观删评影响的排序缓存也恢复原条目，但不覆盖新总数。
        controller.changeSort(CommentSortType.RECOMMEND)
        assertEquals(listOf(111L, 201L), visible().comments.map { it.commentId })
        assertEquals(3, visible().total)
        controller.changeSort(CommentSortType.LATEST)
        assertFalse(visible().isLoadingMore)
        val currentIds = visible().comments.map { it.commentId }
        val currentCursor = visible().cursor
        controller.loadMore()
        runCurrent()
        val fresh = pending.last()
        assertEquals(currentCursor, fresh.cursor)
        assertEquals(if (freshPageFinishesBeforeRollback || startFreshPageBeforeRollback || !roundTrip && !oldPageFails) 3 else 2, fresh.page)
        fresh.deferred.complete(page(listOf(606L), 3, "fresh-final", more = false))
        advanceUntilIdle()
        assertEquals(currentIds + 606L, visible().comments.map { it.commentId })
        assertFalse(visible().isLoadingMore)
    }

    @Test
    fun `删评失败在排序往返后的旧分页成败前后均可恢复并续页`() = runTest {
        for (before in listOf(false, true)) for (oldFails in listOf(false, true)) {
            assertDelayedDeleteFailure(roundTrip = true, failureBeforePage = before, oldPageFails = oldFails)
        }
    }

    @Test
    fun `删评失败未切排序时不清除真实在途分页或回退游标`() = runTest {
        for (before in listOf(false, true)) for (oldFails in listOf(false, true)) {
            assertDelayedDeleteFailure(roundTrip = false, failureBeforePage = before, oldPageFails = oldFails)
        }
    }

    @Test
    fun `切回后删评失败保留新分页真实忙态及已返回的服务端总数`() = runTest {
        for (finished in listOf(false, true)) {
            assertDelayedDeleteFailure(
                roundTrip = true, failureBeforePage = true, oldPageFails = true,
                startFreshPageBeforeRollback = true, freshPageFinishesBeforeRollback = finished
            )
        }
    }

    @Test
    fun `删评迟到失败不把条目插回同目标重新加载的新列表`() = runTest {
        val pending = mutableListOf<CompletableDeferred<Result<CommentsV2Data>>>()
        val deletion = CompletableDeferred<Result<Unit>>()
        val repository = object : CommentRepository by FakeCommentRepository() {
            override fun getCommentsV2(
                threadId: String, pageNo: Int, pageSize: Int, cursor: String, sortType: CommentSortType
            ): Flow<Result<CommentsV2Data>> = flow {
                val result = CompletableDeferred<Result<CommentsV2Data>>()
                pending += result
                emit(result.await())
            }
            override fun deleteComment(threadId: String, commentId: Long): Flow<Result<Unit>> = flow { emit(deletion.await()) }
        }
        val controller = CommentsSectionController(
            scope = this, repository = repository, onToast = {}, resourceProvider = fakeResourceProvider
        )
        controller.load("R_SO_4_10")
        runCurrent()
        pending[0].complete(Result.success(CommentsV2Data(comments = listOf(CommentItem(commentId = 201L)))))
        runCurrent()
        controller.deleteComment(CommentItem(commentId = 201L))
        runCurrent()
        controller.reset()
        controller.load("R_SO_4_10")
        runCurrent()
        pending[1].complete(Result.success(CommentsV2Data(comments = listOf(CommentItem(commentId = 777L)), totalCount = 5)))
        runCurrent()
        val current = controller.commentsState.value
        deletion.complete(Result.failure(AppError.NetworkError))
        advanceUntilIdle()
        assertEquals(current, controller.commentsState.value)
    }

    @Test
    fun `同一Flow后续首屏已替换列表时删评失败不复活旧评论`() = runTest {
        val second = CompletableDeferred<Unit>()
        val deletion = CompletableDeferred<Result<Unit>>()
        val repository = object : CommentRepository by FakeCommentRepository() {
            override fun getCommentsV2(
                threadId: String, pageNo: Int, pageSize: Int, cursor: String, sortType: CommentSortType
            ): Flow<Result<CommentsV2Data>> = flow {
                emit(Result.success(CommentsV2Data(comments = listOf(CommentItem(commentId = 201L)), totalCount = 1)))
                second.await()
                emit(Result.success(CommentsV2Data(comments = listOf(CommentItem(commentId = 777L)), totalCount = 5)))
            }
            override fun deleteComment(threadId: String, commentId: Long): Flow<Result<Unit>> = flow { emit(deletion.await()) }
        }
        val controller = CommentsSectionController(
            scope = this, repository = repository, onToast = {}, resourceProvider = fakeResourceProvider
        )
        controller.load("R_SO_4_10")
        runCurrent()
        controller.deleteComment(CommentItem(commentId = 201L))
        runCurrent()
        second.complete(Unit)
        runCurrent()
        val current = controller.commentsState.value
        deletion.complete(Result.failure(AppError.NetworkError))
        advanceUntilIdle()
        assertEquals(current, controller.commentsState.value)
    }

    @Test
    fun `删评后分页权威总数经新发评同步其他排序时迟到删评失败不重复加总数`() = runTest {
        val pending = mutableListOf<CompletableDeferred<Result<CommentsV2Data>>>()
        val deletion = CompletableDeferred<Result<Unit>>()
        val fake = FakeCommentRepository().apply {
            addCommentResult = Result.success(CommentItem(commentId = 303L))
        }
        val repository = object : CommentRepository by fake {
            override fun getCommentsV2(
                threadId: String, pageNo: Int, pageSize: Int, cursor: String, sortType: CommentSortType
            ): Flow<Result<CommentsV2Data>> = flow {
                val result = CompletableDeferred<Result<CommentsV2Data>>()
                pending += result
                emit(result.await())
            }
            override fun deleteComment(threadId: String, commentId: Long): Flow<Result<Unit>> = flow {
                emit(deletion.await())
            }
        }
        val controller = CommentsSectionController(
            scope = this, repository = repository, onToast = {}, resourceProvider = fakeResourceProvider
        )
        fun page(ids: List<Long>, total: Int, cursor: String) = Result.success(CommentsV2Data(
            comments = ids.map { CommentItem(commentId = it) }, totalCount = total, hasMore = true, cursor = cursor
        ))
        fun visible() = controller.commentsState.value as CommentsState.Success
        controller.load("R_SO_4_10")
        runCurrent()
        pending[0].complete(page(listOf(201L, 202L), 2, "rec-1"))
        runCurrent()
        controller.changeSort(CommentSortType.LATEST)
        runCurrent()
        pending[1].complete(page(listOf(201L, 202L), 2, "latest-1"))
        runCurrent()
        controller.loadMore()
        runCurrent()
        controller.deleteComment(CommentItem(commentId = 201L))
        runCurrent()
        assertEquals(1, visible().total)
        assertTrue(visible().isLoadingMore)
        // 本次删评仍在途，服务端分页已返回权威 total=2。
        pending[2].complete(page(listOf(404L), 2, "latest-2"))
        runCurrent()
        assertEquals(2, visible().total)
        controller.submitComment("new", testAuthor)
        runCurrent()
        assertEquals(3, visible().total)
        assertEquals(listOf(303L, 202L, 404L), visible().comments.map { it.commentId })
        // 推荐排序同步的是最新排序的服务端总数来源，而不仅一个整数。
        controller.changeSort(CommentSortType.RECOMMEND)
        assertEquals(3, visible().total)
        assertEquals(listOf(202L), visible().comments.map { it.commentId })
        controller.changeSort(CommentSortType.LATEST)
        deletion.complete(Result.failure(AppError.NetworkError))
        advanceUntilIdle()
        assertEquals(3, visible().total)
        assertEquals(listOf(303L, 201L, 202L, 404L), visible().comments.map { it.commentId })
        assertEquals("latest-2", visible().cursor)
        assertFalse(visible().isLoadingMore)
        controller.changeSort(CommentSortType.RECOMMEND)
        assertEquals(3, visible().total)
        assertEquals(listOf(201L, 202L), visible().comments.map { it.commentId })
        assertEquals("rec-1", visible().cursor)
        assertFalse(visible().isLoadingMore)
        assertEquals(3, pending.size) // 往返缓存未诱发额外请求
    }

    @Test
    fun `load成功后状态为Success且带上第一页游标信息`() = runTest {
        val repository = FakeCommentRepository().apply {
            commentsV2Result = Result.success(
                CommentsV2Data(
                    comments = listOf(CommentItem(commentId = 1)),
                    totalCount = 100,
                    hasMore = true,
                    cursor = "999",
                    sortType = CommentSortType.RECOMMEND.wireValue
                )
            )
        }
        val controller = newController(repository, this)

        controller.load("R_SO_4_1")
        advanceUntilIdle()

        val state = controller.commentsState.value as CommentsState.Success
        assertEquals(1, state.comments.size)
        assertEquals(100, state.total)
        assertTrue(state.hasMore)
        assertEquals("999", state.cursor)
        assertEquals(CommentSortType.RECOMMEND, state.sortType)
    }

    @Test
    fun `load失败后状态为Error`() = runTest {
        val repository = FakeCommentRepository().apply {
            commentsV2Result = Result.failure(AppError.NetworkError)
        }
        val controller = newController(repository, this)

        controller.load("R_SO_4_1")
        advanceUntilIdle()

        assertTrue(controller.commentsState.value is CommentsState.Error)
    }

    @Test
    fun `loadMore请求第二页并把新评论追加到列表末尾`() = runTest {
        val repository = FakeCommentRepository().apply {
            commentsV2Result = Result.success(
                CommentsV2Data(comments = listOf(CommentItem(commentId = 1)), hasMore = true, cursor = "10")
            )
        }
        val controller = newController(repository, this)
        controller.load("R_SO_4_1")
        advanceUntilIdle()

        repository.commentsV2Result = Result.success(
            CommentsV2Data(comments = listOf(CommentItem(commentId = 2)), hasMore = false, cursor = "20")
        )
        controller.loadMore()
        advanceUntilIdle()

        val state = controller.commentsState.value as CommentsState.Success
        assertEquals(listOf(1L, 2L), state.comments.map { it.commentId })
        assertEquals(2, repository.lastGetCommentsV2Call?.pageNo)
        assertEquals(false, state.hasMore)
    }

    @Test
    fun `changeSort会重置分页并重新从第一页加载`() = runTest {
        val repository = FakeCommentRepository().apply {
            commentsV2Result = Result.success(CommentsV2Data(comments = listOf(CommentItem(commentId = 1))))
        }
        val controller = newController(repository, this)
        controller.load("R_SO_4_1")
        advanceUntilIdle()

        controller.changeSort(CommentSortType.HOT)
        advanceUntilIdle()

        assertEquals(1, repository.lastGetCommentsV2Call?.pageNo)
        assertEquals(CommentSortType.HOT, repository.lastGetCommentsV2Call?.sortType)
        val state = controller.commentsState.value as CommentsState.Success
        assertEquals(CommentSortType.HOT, state.sortType)
    }

    @Test
    fun `点赞先乐观更新再请求成功后保留新状态`() = runTest {
        val repository = FakeCommentRepository().apply {
            commentsV2Result = Result.success(
                CommentsV2Data(comments = listOf(CommentItem(commentId = 1, likedCount = 5, liked = false)))
            )
            likeResult = Result.success(Unit)
        }
        val controller = newController(repository, this)
        controller.load("R_SO_4_1")
        advanceUntilIdle()

        controller.like((controller.commentsState.value as CommentsState.Success).comments.first())
        advanceUntilIdle()

        val comment = (controller.commentsState.value as CommentsState.Success).comments.first()
        assertTrue(comment.liked)
        assertEquals(6, comment.likedCount)
    }

    @Test
    fun `点赞请求失败会回滚到点赞前的状态`() = runTest {
        val repository = FakeCommentRepository().apply {
            commentsV2Result = Result.success(
                CommentsV2Data(comments = listOf(CommentItem(commentId = 1, likedCount = 5, liked = false)))
            )
            likeResult = Result.failure(AppError.NetworkError)
        }
        val controller = newController(repository, this)
        controller.load("R_SO_4_1")
        advanceUntilIdle()

        controller.like((controller.commentsState.value as CommentsState.Success).comments.first())
        advanceUntilIdle()

        val comment = (controller.commentsState.value as CommentsState.Success).comments.first()
        assertEquals(false, comment.liked)
        assertEquals(5, comment.likedCount)
    }

    @Test
    fun `submitComment成功后把新评论插到列表最前面`() = runTest {
        val repository = FakeCommentRepository().apply {
            commentsV2Result = Result.success(CommentsV2Data(comments = listOf(CommentItem(commentId = 1))))
            addCommentResult = Result.success(CommentItem(commentId = 2, content = "hi"))
        }
        val controller = newController(repository, this)
        controller.load("R_SO_4_1")
        advanceUntilIdle()

        controller.submitComment("hi", testAuthor)
        advanceUntilIdle()

        val state = controller.commentsState.value as CommentsState.Success
        assertEquals(listOf(2L, 1L), state.comments.map { it.commentId })
    }

    @Test
    fun `submitComment拿不到新评论对象时插入本地乐观评论且total加1`() = runTest {
        val repository = FakeCommentRepository().apply {
            commentsV2Result = Result.success(CommentsV2Data(comments = listOf(CommentItem(commentId = 1)), totalCount = 10))
            addCommentResult = Result.success(null)
        }
        val controller = newController(repository, this)
        controller.load("R_SO_4_1")
        advanceUntilIdle()

        controller.submitComment("hi", testAuthor)
        advanceUntilIdle()

        val state = controller.commentsState.value as CommentsState.Success
        assertEquals(2, state.comments.size)
        assertEquals("hi", state.comments.first().content)
        assertEquals(testAuthor, state.comments.first().user)
        assertEquals(1L, state.comments[1].commentId)
        assertEquals(11, state.total)
    }

    @Test
    fun `deleteComment成功后从列表移除`() = runTest {
        val repository = FakeCommentRepository().apply {
            commentsV2Result = Result.success(
                CommentsV2Data(comments = listOf(CommentItem(commentId = 1), CommentItem(commentId = 2)), totalCount = 2)
            )
            deleteCommentResult = Result.success(Unit)
        }
        val controller = newController(repository, this)
        controller.load("R_SO_4_1")
        advanceUntilIdle()

        controller.deleteComment(CommentItem(commentId = 1))
        advanceUntilIdle()

        val state = controller.commentsState.value as CommentsState.Success
        assertEquals(listOf(2L), state.comments.map { it.commentId })
        assertEquals(1, state.total)
    }

    @Test
    fun `deleteComment失败后恢复原列表`() = runTest {
        val repository = FakeCommentRepository().apply {
            commentsV2Result = Result.success(CommentsV2Data(comments = listOf(CommentItem(commentId = 1)), totalCount = 1))
            deleteCommentResult = Result.failure(AppError.NetworkError)
        }
        val controller = newController(repository, this)
        controller.load("R_SO_4_1")
        advanceUntilIdle()

        controller.deleteComment(CommentItem(commentId = 1))
        advanceUntilIdle()

        val state = controller.commentsState.value as CommentsState.Success
        assertEquals(listOf(1L), state.comments.map { it.commentId })
        assertEquals(1, state.total)
    }

    private fun floorRepository(likeResult: Result<Unit>) = FakeCommentRepository().apply {
        commentsV2Result = Result.success(
            CommentsV2Data(comments = listOf(CommentItem(commentId = 1, likedCount = 5, liked = false)))
        )
        floorResult = Result.success(
            FloorCommentsData(
                comments = listOf(CommentItem(commentId = 2, likedCount = 3, liked = false, parentCommentId = 1)),
                hasMore = false,
                totalCount = 1
            )
        )
        this.likeResult = likeResult
    }

    @Test
    fun `楼层里给回复点赞会更新楼层状态`() = runTest {
        val controller = newController(floorRepository(Result.success(Unit)), this)
        controller.load("R_SO_4_1")
        advanceUntilIdle()
        controller.openFloor((controller.commentsState.value as CommentsState.Success).comments.first())
        advanceUntilIdle()

        controller.like((controller.floorState.value as CommentFloorState.Success).replies.first())
        advanceUntilIdle()

        val reply = (controller.floorState.value as CommentFloorState.Success).replies.first()
        assertTrue(reply.liked)
        assertEquals(4, reply.likedCount)
        val main = (controller.commentsState.value as CommentsState.Success).comments.first()
        assertEquals(false, main.liked)
        assertEquals(5, main.likedCount)
    }

    @Test
    fun `楼层里给回复点赞失败会回滚`() = runTest {
        val controller = newController(floorRepository(Result.failure(AppError.NetworkError)), this)
        controller.load("R_SO_4_1")
        advanceUntilIdle()
        controller.openFloor((controller.commentsState.value as CommentsState.Success).comments.first())
        advanceUntilIdle()

        controller.like((controller.floorState.value as CommentFloorState.Success).replies.first())
        advanceUntilIdle()

        val reply = (controller.floorState.value as CommentFloorState.Success).replies.first()
        assertEquals(false, reply.liked)
        assertEquals(3, reply.likedCount)
    }

    @Test
    fun `楼层里给楼主点赞同步到主列表`() = runTest {
        val controller = newController(floorRepository(Result.success(Unit)), this)
        controller.load("R_SO_4_1")
        advanceUntilIdle()
        controller.openFloor((controller.commentsState.value as CommentsState.Success).comments.first())
        advanceUntilIdle()

        controller.like((controller.floorState.value as CommentFloorState.Success).ownerComment)
        advanceUntilIdle()

        val owner = (controller.floorState.value as CommentFloorState.Success).ownerComment
        assertTrue(owner.liked)
        assertEquals(6, owner.likedCount)
        val main = (controller.commentsState.value as CommentsState.Success).comments.first()
        assertTrue(main.liked)
        assertEquals(6, main.likedCount)
    }

    @Test
    fun `openFloor成功后floorState为Success`() = runTest {
        val owner = CommentItem(commentId = 1, content = "owner")
        val repository = FakeCommentRepository().apply {
            floorResult = Result.success(
                FloorCommentsData(
                    comments = listOf(CommentItem(commentId = 2, content = "reply", parentCommentId = 1)),
                    hasMore = false,
                    totalCount = 1
                )
            )
        }
        val controller = newController(repository, this)

        controller.openFloor(owner)
        advanceUntilIdle()

        val state = controller.floorState.value as CommentFloorState.Success
        assertEquals(1L, state.ownerComment.commentId)
        assertEquals(listOf(2L), state.replies.map { it.commentId })
        assertEquals(false, state.hasMore)
    }

    @Test
    fun `closeFloor把floorState重置为Idle`() = runTest {
        val repository = FakeCommentRepository()
        val controller = newController(repository, this)
        controller.openFloor(CommentItem(commentId = 1))
        advanceUntilIdle()

        controller.closeFloor()

        assertTrue(controller.floorState.value is CommentFloorState.Idle)
    }

    @Test
    fun `切换排序后切回原排序命中缓存不重复发起网络请求`() = runTest {
        val repository = FakeCommentRepository().apply {
            commentsV2Result = Result.success(
                CommentsV2Data(comments = listOf(CommentItem(commentId = 101, content = "推荐内容")))
            )
        }
        val controller = newController(repository, this)

        // 1. 初次加载推荐
        controller.load("R_SO_4_1")
        advanceUntilIdle()
        val firstState = controller.commentsState.value as CommentsState.Success
        assertEquals(101L, firstState.comments.first().commentId)

        // 2. 切换到最新
        repository.commentsV2Result = Result.success(
            CommentsV2Data(comments = listOf(CommentItem(commentId = 202, content = "最新内容")))
        )
        controller.changeSort(CommentSortType.LATEST)
        advanceUntilIdle()
        val latestState = controller.commentsState.value as CommentsState.Success
        assertEquals(202L, latestState.comments.first().commentId)

        // 3. 切回推荐：直接命中缓存，哪怕 repository 失败也能立即呈现原推荐内容
        repository.commentsV2Result = Result.failure(AppError.NetworkError)
        controller.changeSort(CommentSortType.RECOMMEND)
        advanceUntilIdle()

        val restoredState = controller.commentsState.value as CommentsState.Success
        assertEquals(CommentSortType.RECOMMEND, restoredState.sortType)
        assertEquals(101L, restoredState.comments.first().commentId)
    }

    @Test
    fun `酷狗评论与楼层回复映射会保留 CommentUser platform 为 KUGOU`() = runTest {
        val kugouCommentsRepo = object : PlatformCommentRepository {
            override fun getComments(target: CommentTarget, pageNo: Int, pageSize: Int, cursor: String, sortType: CommentSortType) =
                flowOf(
                    Result.success(
                        UnifiedCommentsPage(
                            comments = listOf(
                                UnifiedComment(
                                    id = "7001",
                                    platform = MusicPlatform.KUGOU,
                                    author = UnifiedCreator(id = AccountId.kugou(123L), nickname = "酷狗主评"),
                                    content = "主评论",
                                    repliedTo = listOf(
                                        UnifiedRepliedComment(
                                            author = UnifiedCreator(id = AccountId.kugou(456L), nickname = "酷狗被回复人"),
                                            content = "原句",
                                            commentId = "7000"
                                        )
                                    )
                                )
                            )
                        )
                    )
                )
            override fun getFloorComments(target: CommentTarget, parentCommentId: String, cursorOrTime: Long, pageNo: Int, limit: Int, kugouSpecialId: String?) =
                flowOf(Result.success(UnifiedFloorCommentsPage(emptyList())))
            override fun addComment(target: CommentTarget, content: String) = flowOf(Result.success<UnifiedComment?>(null))
            override fun replyComment(target: CommentTarget, commentId: String, content: String, pid: String, replyUserName: String?, replyContent: String?, kugouSpecialId: String?) =
                flowOf(Result.success<UnifiedComment?>(null))
            override fun deleteComment(target: CommentTarget, commentId: String, tid: String?, kugouSpecialId: String?) = flowOf(Result.success(Unit))
            override fun likeComment(target: CommentTarget, commentId: String, like: Boolean) = flowOf(Result.success(Unit))
        }
        val stubRepo = object : PlatformCommentRepository {
            override fun getComments(target: CommentTarget, pageNo: Int, pageSize: Int, cursor: String, sortType: CommentSortType) =
                flowOf(Result.success(UnifiedCommentsPage(emptyList())))
            override fun getFloorComments(target: CommentTarget, parentCommentId: String, cursorOrTime: Long, pageNo: Int, limit: Int, kugouSpecialId: String?) =
                flowOf(Result.success(UnifiedFloorCommentsPage(emptyList())))
            override fun addComment(target: CommentTarget, content: String) = flowOf(Result.success<UnifiedComment?>(null))
            override fun replyComment(target: CommentTarget, commentId: String, content: String, pid: String, replyUserName: String?, replyContent: String?, kugouSpecialId: String?) =
                flowOf(Result.success<UnifiedComment?>(null))
            override fun deleteComment(target: CommentTarget, commentId: String, tid: String?, kugouSpecialId: String?) = flowOf(Result.success(Unit))
            override fun likeComment(target: CommentTarget, commentId: String, like: Boolean) = flowOf(Result.success(Unit))
        }
        val router = PlatformCommentRouter(
            mapOf(
                MusicPlatform.NETEASE to stubRepo,
                MusicPlatform.KUGOU to kugouCommentsRepo,
                MusicPlatform.QQ to stubRepo,
                MusicPlatform.KUWO to stubRepo,
                MusicPlatform.MIGU to stubRepo,
                MusicPlatform.LX to stubRepo
            )
        )
        val controller = CommentsSectionController(
            scope = this,
            repository = FakeCommentRepository(),
            onToast = {},
            resourceProvider = fakeResourceProvider,
            platformCommentRouter = router
        )

        controller.loadTarget(CommentTarget.TrackTarget(TrackId.kugou("KG_CMT_1")))
        advanceUntilIdle()

        val state = controller.commentsState.value as CommentsState.Success
        val item = state.comments.single()
        assertEquals(MusicPlatform.KUGOU, item.user.platform)
        assertEquals(123L, item.user.userId)
        assertEquals(MusicPlatform.KUGOU, item.beReplied?.single()?.user?.platform)
    }

    @Test
    fun `QQAwareCommentRepository 解析出的 CommentUser platform 为 QQ`() = runTest {
        val server = MockWebServer()
        server.enqueue(qqCommentListResponse("""{"CmId":"q1","Nick":"Q友","Content":"真好听","PubTime":1700000000}"""))
        server.start()
        try {
            val qqRepo = QQAwareCommentRepository(
                netease = FakeCommentRepository(),
                commentService = anonymousQqCommentService(server)
            )
            val flow = qqRepo.getCommentsV2(qqSongThreadId(12345L), 1, 20, "", CommentSortType.LATEST)
            var result: CommentsV2Data? = null
            flow.collect { result = it.getOrThrow() }
            assertEquals(MusicPlatform.QQ, result?.comments?.single()?.user?.platform)
        } finally {
            server.shutdown()
        }
    }

    private class RecordingQqRepository(var readOnly: Boolean = false) : PlatformCommentRepository {
        val cursors = mutableListOf<String>()
        val replied = mutableListOf<String>()
        val deleted = mutableListOf<String>()
        val floorCursors = mutableListOf<Long>()
        var writeResult: Result<Unit> = Result.success(Unit)
        var floorPages: List<UnifiedFloorCommentsPage> = emptyList()

        override fun getComments(target: CommentTarget, pageNo: Int, pageSize: Int, cursor: String, sortType: CommentSortType): Flow<Result<UnifiedCommentsPage>> {
            cursors += cursor
            val comments = if (pageNo == 1) {
                listOf(
                    UnifiedComment(id = "1!mine", platform = MusicPlatform.QQ, isSelf = true),
                    UnifiedComment(id = "1!other", platform = MusicPlatform.QQ)
                )
            } else {
                emptyList()
            }
            return flowOf(Result.success(UnifiedCommentsPage(comments, hasMore = true, cursor = "seq$pageNo", readOnly = readOnly)))
        }

        override fun getFloorComments(target: CommentTarget, parentCommentId: String, cursorOrTime: Long, pageNo: Int, limit: Int, kugouSpecialId: String?): Flow<Result<UnifiedFloorCommentsPage>> {
            floorCursors += cursorOrTime
            return flowOf(Result.success(floorPages.getOrElse(pageNo - 1) { UnifiedFloorCommentsPage(emptyList()) }))
        }
        override fun addComment(target: CommentTarget, content: String) = flowOf(Result.success<UnifiedComment?>(null))
        override fun replyComment(target: CommentTarget, commentId: String, content: String, pid: String, replyUserName: String?, replyContent: String?, kugouSpecialId: String?): Flow<Result<UnifiedComment?>> {
            replied += commentId
            return flowOf(Result.success(null))
        }
        override fun deleteComment(target: CommentTarget, commentId: String, tid: String?, kugouSpecialId: String?): Flow<Result<Unit>> {
            deleted += commentId
            return flowOf(writeResult)
        }
        override fun likeComment(target: CommentTarget, commentId: String, like: Boolean) = flowOf(writeResult)
    }

    private fun qqController(repository: RecordingQqRepository, scope: TestScope) = CommentsSectionController(
        scope = scope,
        repository = FakeCommentRepository(),
        onToast = {},
        resourceProvider = fakeResourceProvider,
        platformCommentRouter = PlatformCommentRouter(mapOf(MusicPlatform.QQ to repository))
    )

    private val qqTarget = CommentTarget.TrackTarget(TrackId.qq("mid"), qqSongId = 1L)

    @Test
    fun `QQ 开放点赞楼层回复删除与排序，且只能删本人评论`() = runTest {
        val repository = RecordingQqRepository()
        val controller = qqController(repository, this)
        controller.loadTarget(qqTarget)
        advanceUntilIdle()

        val state = controller.commentsState.value as CommentsState.Success
        assertFalse(state.readOnly)
        assertTrue(state.canLike && state.supportsFloor)
        assertTrue(state.canReply && state.canDelete && state.supportsSort)
        val (mine, other) = state.comments
        assertTrue(state.canDeleteComment(mine, currentUserId = null))
        assertFalse(state.canDeleteComment(other, currentUserId = 0L))

        controller.submitReply(other.commentId, "回复", testAuthor)
        controller.deleteComment(other)
        controller.deleteComment(mine)
        advanceUntilIdle()

        assertEquals(listOf("1!other"), repository.replied)
        assertEquals(listOf("1!mine"), repository.deleted)
    }

    @Test
    fun `QQ 翻页回传上一页游标而不是按页码换算`() = runTest {
        val repository = RecordingQqRepository()
        val controller = qqController(repository, this)
        controller.loadTarget(qqTarget)
        advanceUntilIdle()
        controller.loadMore()
        advanceUntilIdle()
        controller.changeSort(CommentSortType.HOT)
        advanceUntilIdle()

        assertEquals(listOf("", "seq1", ""), repository.cursors)
    }

    @Test
    fun `QQ 只读页不开放写操作但保留排序`() = runTest {
        val controller = qqController(RecordingQqRepository(readOnly = true), this)
        controller.loadTarget(qqTarget)
        advanceUntilIdle()

        val state = controller.commentsState.value as CommentsState.Success
        assertTrue(state.readOnly)
        assertFalse(state.canReply || state.canDelete || state.canLike)
        assertTrue(state.supportsSort && state.supportsFloor)
    }

    private fun floorPage(cursor: Long, vararg ids: String, total: Int = 0) = UnifiedFloorCommentsPage(
        comments = ids.map { UnifiedComment(id = it, platform = MusicPlatform.QQ, isSelf = true) },
        totalCount = total,
        hasMore = true,
        nextCursor = cursor
    )

    @Test
    fun `QQ 楼层用游标翻页，达到首页 Total 后停止`() = runTest {
        val repository = RecordingQqRepository(readOnly = true).apply {
            floorPages = listOf(floorPage(11L, "r1", "r2", total = 3), floorPage(22L, "r3"))
        }
        val controller = qqController(repository, this)
        controller.loadTarget(qqTarget)
        advanceUntilIdle()
        controller.openFloor((controller.commentsState.value as CommentsState.Success).comments.first())
        advanceUntilIdle()
        controller.loadMoreFloor()
        advanceUntilIdle()
        controller.loadMoreFloor()
        advanceUntilIdle()

        val floor = controller.floorState.value as CommentFloorState.Success
        assertEquals(listOf("r1", "r2", "r3"), floor.replies.map { it.commentKey })
        assertFalse(floor.hasMore)
        assertEquals(listOf(-1L, 11L), repository.floorCursors)
    }

    @Test
    fun `QQ 点赞失败回滚`() = runTest {
        val repository = RecordingQqRepository().apply { writeResult = Result.failure(AppError.NetworkError()) }
        val controller = qqController(repository, this)
        controller.loadTarget(qqTarget)
        advanceUntilIdle()

        controller.like((controller.commentsState.value as CommentsState.Success).comments.first())
        advanceUntilIdle()

        val comment = (controller.commentsState.value as CommentsState.Success).comments.first()
        assertFalse(comment.liked)
        assertEquals(0, comment.likedCount)
    }

    @Test
    fun `QQ 删除楼层回复只改楼层，失败时放回原位`() = runTest {
        val repository = RecordingQqRepository().apply { floorPages = listOf(floorPage(11L, "r1", "r2")) }
        val controller = qqController(repository, this)
        controller.loadTarget(qqTarget)
        advanceUntilIdle()
        controller.openFloor((controller.commentsState.value as CommentsState.Success).comments.first())
        advanceUntilIdle()
        fun floorKeys() = (controller.floorState.value as CommentFloorState.Success).replies.map { it.commentKey }
        val total = (controller.commentsState.value as CommentsState.Success).total

        repository.writeResult = Result.failure(AppError.NetworkError())
        controller.deleteComment((controller.floorState.value as CommentFloorState.Success).replies.first())
        advanceUntilIdle()
        assertEquals(listOf("r1", "r2"), floorKeys())

        repository.writeResult = Result.success(Unit)
        controller.deleteComment((controller.floorState.value as CommentFloorState.Success).replies.first())
        advanceUntilIdle()
        assertEquals(listOf("r2"), floorKeys())
        assertEquals(total, (controller.commentsState.value as CommentsState.Success).total)
    }

    @Test
    fun `QQ 只读线程可经平台路由展开楼层`() = runTest {
        val repository = RecordingQqRepository().apply { floorPages = listOf(floorPage(11L, "r1")) }
        val controller = CommentsSectionController(
            scope = this,
            repository = FakeCommentRepository(),
            onToast = {},
            resourceProvider = fakeResourceProvider,
            platformCommentRouter = PlatformCommentRouter(mapOf(MusicPlatform.QQ to repository))
        )
        controller.load(qqSongThreadId(1L))
        advanceUntilIdle()
        controller.openFloor(CommentItem(commentId = 5, commentKey = "1!root"))
        advanceUntilIdle()

        val floor = controller.floorState.value as CommentFloorState.Success
        assertEquals(listOf("r1"), floor.replies.map { it.commentKey })
    }

    @Test
    fun `评论翻页失败保留hasMore并记录loadMoreError，重试成功后清空并追加`() = runTest {
        val toasts = mutableListOf<String>()
        val repo = FakeCommentRepository().apply {
            commentsV2Result = Result.success(CommentsV2Data(comments = listOf(CommentItem(commentId = 1)), hasMore = true, cursor = "10"))
        }
        val controller = CommentsSectionController(this, repo, { toasts += it }, fakeResourceProvider)
        controller.load("R_SO_4_1")
        advanceUntilIdle()

        repo.commentsV2Result = Result.failure(IllegalStateException("翻页失败"))
        controller.loadMore()
        advanceUntilIdle()
        val failed = controller.commentsState.value as CommentsState.Success
        assertEquals(listOf(1L), failed.comments.map { it.commentId })
        assertTrue(failed.hasMore)
        assertFalse(failed.isLoadingMore)
        assertEquals("翻页失败", failed.loadMoreError)
        assertTrue(toasts.isEmpty())

        repo.commentsV2Result = Result.success(CommentsV2Data(comments = listOf(CommentItem(commentId = 2)), hasMore = false, cursor = "20"))
        controller.loadMore()
        advanceUntilIdle()
        val retried = controller.commentsState.value as CommentsState.Success
        assertEquals(listOf(1L, 2L), retried.comments.map { it.commentId })
        assertFalse(retried.hasMore)
        assertEquals(null, retried.loadMoreError)
    }
}
