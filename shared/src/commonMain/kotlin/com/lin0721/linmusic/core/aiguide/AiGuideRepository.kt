package com.lin0721.linmusic.core.aiguide

import com.lin0721.linmusic.core.cache.MetadataCache
import com.lin0721.linmusic.core.i18n.ResolvedLanguage
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flow
import kotlinx.serialization.builtins.serializer

class AiGuideRepository(
    configStore: AiGuideConfigStore,
    private val client: AiGuideClient,
    private val cache: MetadataCache,
    private val infoProvider: AiGuideTrackInfoProvider? = null,
    private val configFlow: Flow<AiGuideConfig> = configStore.config
) {
    suspend fun cached(track: AiGuideTrack, lang: ResolvedLanguage): String? =
        cache.read(track.cacheKey(lang), String.serializer())?.takeIf { it.isNotBlank() }

    suspend fun cacheSizeBytes(): Long = cache.sizeBytes()

    // 与写入共用缓存内部的锁
    suspend fun clearCache() = cache.clearAll()

    fun generate(
        track: AiGuideTrack,
        lang: ResolvedLanguage,
        force: Boolean = false
    ): Flow<AiGuideState> = flow {
        if (track.title.isBlank()) {
            emit(AiGuideState.Error(AiGuideError.Parse))
            return@flow
        }
        val config = configFlow.first()
        if (!config.isConfigured) {
            emit(AiGuideState.NotConfigured)
            return@flow
        }
        val key = track.cacheKey(lang)
        if (!force) {
            val hit = cache.read(key, String.serializer())?.takeIf { it.isNotBlank() }
            if (hit != null) {
                emit(AiGuideState.Done(text = hit, fromCache = true))
                return@flow
            }
        }
        val webSearch = config.isWebSearchActive
        val source = track.infoSource?.takeIf { infoProvider != null }
        val searchQuery = if (webSearch && config.provider == AiGuideProvider.KIMI) {
            listOf(track.title, track.artist).filter { it.isNotBlank() }.joinToString(" ")
        } else {
            null
        }
        // 查资料期间先进入生成中状态
        if (source != null || searchQuery != null) emit(AiGuideState.Streaming(""))
        val (info, searchResults) = coroutineScope {
            val info = async { source?.let { infoProvider?.fetch(it) } ?: AiGuideTrackInfo() }
            val results = async { searchQuery?.let { client.searchKimi(config, it) }.orEmpty() }
            info.await() to results.await()
        }
        val searched = webSearch && (searchQuery == null || searchResults.isNotEmpty())
        val messages = AiGuidePrompt.build(track, lang, info, searched, searchResults)
        val buffer = StringBuilder()
        var failure: AiGuideError? = null
        fun visible(complete: Boolean): String {
            val raw = buffer.toString()
            return if (webSearch) AiGuideCitationCleaner.clean(raw, complete) else raw
        }
        // 只拦截上游错误，下游 collector 抛出的异常须原样透传
        client.stream(config, messages)
            .catch { e -> failure = e as? AiGuideError ?: AiGuideError.Network(e) }
            .collect { delta ->
                buffer.append(delta)
                emit(AiGuideState.Streaming(visible(complete = false)))
            }
        val error = failure
        val fullText = visible(complete = true)
        when {
            error != null -> emit(AiGuideState.Error(error))
            fullText.isBlank() -> emit(AiGuideState.Error(AiGuideError.Parse))
            else -> {
                cache.write(key, String.serializer(), fullText)
                emit(AiGuideState.Done(text = fullText, fromCache = false))
            }
        }
    }
}
