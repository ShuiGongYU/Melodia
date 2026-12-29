package com.lin0721.linmusic.feature.podcast.ui

import com.lin0721.linmusic.core.auth.UserPreferences
import com.lin0721.linmusic.core.i18n.AppI18n
import com.lin0721.linmusic.core.network.ResourceProvider
import com.lin0721.linmusic.core.network.toUserMessage
import com.lin0721.linmusic.core.player.PlaybackController
import com.lin0721.linmusic.feature.podcast.data.PodcastProgressPreferences
import com.lin0721.linmusic.feature.podcast.data.PodcastRepository
import com.lin0721.linmusic.feature.podcast.domain.PodcastProgram
import com.lin0721.linmusic.feature.podcast.domain.PodcastProgressEntry
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

// 播放器里当前播客节目的状态，供全屏页、迷你条与桌面播放栏切换成播客专属控件
data class PodcastPlayerState(
    val isPodcast: Boolean = false,
    val radioId: Long = 0,
    val radioName: String = "",
    val subscribed: Boolean = false,
    val isSubscribing: Boolean = false
) {
    // 队列项没带电台 id（旧队列）时无法订阅
    val canSubscribe: Boolean get() = isPodcast && radioId > 0
}

// 当前电台在平板播放页展示的简介与节目列表
data class PodcastRadioContentState(
    val radioId: Long = 0,
    val radioDesc: String = "",
    val programs: List<PodcastProgram> = emptyList(),
    // 节目列表已取到或已失败；为假时还不能断定没有内容
    val isSettled: Boolean = false
) {
    val hasCards: Boolean get() = radioDesc.isNotBlank() || programs.isNotEmpty()
}

private data class RadioInfo(val name: String, val subscribed: Boolean, val desc: String = "")

// 跟随播放器的当前节目，维护其所属电台的订阅状态并提供订阅切换；全局单例，迷你条与全屏页共用同一份状态
class PodcastPlayerController(
    private val scope: CoroutineScope,
    private val repository: PodcastRepository,
    private val userPreferences: UserPreferences,
    private val playbackController: PlaybackController,
    private val resourceProvider: ResourceProvider,
    private val progressPreferences: PodcastProgressPreferences? = null
) {
    private val _state = MutableStateFlow(PodcastPlayerState())
    val state: StateFlow<PodcastPlayerState> = _state.asStateFlow()

    private val _radioContent = MutableStateFlow(PodcastRadioContentState())
    val radioContent: StateFlow<PodcastRadioContentState> = _radioContent.asStateFlow()

    val progressMap: StateFlow<Map<Long, PodcastProgressEntry>> = if (progressPreferences == null) {
        MutableStateFlow(emptyMap())
    } else {
        progressPreferences.entries
            .map { entries -> entries.associateBy(PodcastProgressEntry::songId) }
            .stateIn(scope, SharingStarted.Eagerly, emptyMap())
    }

    // 电台详情与节目列表缓存；登录账号变化后整体作废
    private val cache = HashMap<Long, RadioInfo>()
    private val programsCache = HashMap<Long, List<PodcastProgram>>()
    private var loadingContentRadioId: Long = 0L
    private var contentLoadJob: Job? = null
    private var cachedUid: Long? = null

    init {
        scope.launch {
            combine(
                playbackController.currentQueueItem,
                playbackController.playContext,
                userPreferences.userProfile.map { it?.uid }.distinctUntilChanged()
            ) { item, context, uid -> Triple(item, context, uid) }
                .collectLatest { (item, context, uid) ->
                    if (uid != cachedUid) {
                        cache.clear()
                        programsCache.clear()
                        contentLoadJob?.cancel()
                        loadingContentRadioId = 0L
                        _radioContent.value = PodcastRadioContentState()
                        cachedUid = uid
                    }
                    if (context != PlaybackController.CONTEXT_PODCAST) {
                        _state.value = PodcastPlayerState()
                        contentLoadJob?.cancel()
                        loadingContentRadioId = 0L
                        _radioContent.value = PodcastRadioContentState()
                        return@collectLatest
                    }
                    val radioId = item?.radioId ?: 0L
                    val info = cache[radioId]
                    _state.value = PodcastPlayerState(
                        isPodcast = true,
                        radioId = radioId,
                        radioName = info?.name ?: item?.artist?.substringBefore(" · ").orEmpty(),
                        subscribed = info?.subscribed ?: false
                    )
                    if (_radioContent.value.radioId != radioId) {
                        contentLoadJob?.cancel()
                        loadingContentRadioId = 0L
                        val cachedPrograms = programsCache[radioId]
                        _radioContent.value = PodcastRadioContentState(
                            radioId = radioId,
                            radioDesc = info?.desc.orEmpty(),
                            programs = cachedPrograms.orEmpty(),
                            isSettled = cachedPrograms != null
                        )
                    } else if (info != null && _radioContent.value.radioDesc != info.desc) {
                        _radioContent.update { it.copy(radioDesc = info.desc) }
                    }
                    if (radioId > 0 && info == null) loadRadio(radioId)
                }
        }
    }

    // 仅由平板播放页（全屏与侧栏）触发；同一电台已加载或加载中不重复请求，失败不缓存以便重试
    fun loadRadioContent(radioId: Long) {
        if (radioId <= 0L) return
        val cachedPrograms = programsCache[radioId]
        val cachedDesc = cache[radioId]?.desc.orEmpty()
        if (cachedPrograms != null) {
            if (_radioContent.value.radioId != radioId || _radioContent.value.programs != cachedPrograms || _radioContent.value.radioDesc != cachedDesc) {
                _radioContent.value = PodcastRadioContentState(
                    radioId = radioId,
                    radioDesc = cachedDesc,
                    programs = cachedPrograms,
                    isSettled = true
                )
            }
            return
        }
        if (loadingContentRadioId == radioId) return
        contentLoadJob?.cancel()
        loadingContentRadioId = radioId
        _radioContent.value = PodcastRadioContentState(radioId = radioId, radioDesc = cachedDesc)
        contentLoadJob = scope.launch {
            val page = fetch(repository.getRadioPrograms(radioId = radioId, offset = 0, asc = false))
            val isStale = loadingContentRadioId != radioId || _state.value.radioId != radioId
            if (isStale) return@launch
            loadingContentRadioId = 0L
            if (page != null) {
                programsCache[radioId] = page.items
                _radioContent.value = PodcastRadioContentState(
                    radioId = radioId,
                    radioDesc = cache[radioId]?.desc.orEmpty(),
                    programs = page.items,
                    isSettled = true
                )
            } else {
                _radioContent.update { if (it.radioId == radioId) it.copy(isSettled = true) else it }
            }
        }
    }

    // 订阅或取消订阅当前节目所属电台。订阅接口未登录时同样返回成功却不生效，必须先拦住
    fun toggleSubscribe(onToast: suspend (String) -> Unit) {
        val current = _state.value
        if (!current.canSubscribe || current.isSubscribing) return
        val radioId = current.radioId

        scope.launch {
            val s = AppI18n.current.podcast
            if (userPreferences.userProfile.first() == null) {
                onToast(s.toastLoginToSubscribe)
                return@launch
            }
            val target = !current.subscribed
            _state.update { if (it.radioId == radioId) it.copy(isSubscribing = true) else it }

            val result = try {
                repository.setRadioSubscribed(radioId, target).first()
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Result.failure(e)
            }

            if (result.isSuccess) {
                val existing = cache[radioId]
                cache[radioId] = RadioInfo(existing?.name ?: current.radioName, target, existing?.desc.orEmpty())
                _state.update {
                    if (it.radioId == radioId) it.copy(subscribed = target, isSubscribing = false) else it
                }
                onToast(if (target) s.toastSubscribed else s.toastUnsubscribed)
            } else {
                _state.update { if (it.radioId == radioId) it.copy(isSubscribing = false) else it }
                onToast(
                    result.exceptionOrNull()?.toUserMessage(resourceProvider).orEmpty()
                        .ifBlank { AppI18n.current.error.bizDefault }
                )
            }
        }
    }

    private suspend fun loadRadio(radioId: Long) {
        val detail = fetch(repository.getRadioDetail(radioId)) ?: return
        cache[radioId] = RadioInfo(detail.name, detail.subscribed, detail.desc)
        _state.update {
            if (it.radioId == radioId) it.copy(radioName = detail.name, subscribed = detail.subscribed) else it
        }
        _radioContent.update {
            if (it.radioId == radioId) it.copy(radioDesc = detail.desc) else it
        }
    }

    private suspend fun <T> fetch(flow: Flow<Result<T>>): T? = try {
        flow.first().getOrNull()
    } catch (e: CancellationException) {
        throw e
    } catch (e: Exception) {
        null
    }
}
