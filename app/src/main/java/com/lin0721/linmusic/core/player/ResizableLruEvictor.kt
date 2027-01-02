package com.lin0721.linmusic.core.player

import androidx.annotation.OptIn
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.cache.Cache
import androidx.media3.datasource.cache.CacheEvictor
import androidx.media3.datasource.cache.CacheSpan
import androidx.media3.datasource.cache.LeastRecentlyUsedCacheEvictor
import androidx.media3.datasource.cache.SimpleCache

// Media3 的 LRU 上限不可变，改上限时换内部实例，避免关闭播放器正在使用的缓存
@OptIn(UnstableApi::class)
internal class ResizableLruEvictor(maxBytes: Long) : CacheEvictor {

    private var delegate = LeastRecentlyUsedCacheEvictor(maxBytes)

    // SimpleCache 回调时持有自身锁，这里用同一把锁
    fun resize(cache: Cache, maxBytes: Long) = synchronized(cache) {
        val resized = LeastRecentlyUsedCacheEvictor(maxBytes)
        delegate = resized
        cache.keys.flatMap { cache.getCachedSpans(it) }
            .sortedBy { it.lastTouchTimestamp }
            .forEach { resized.onSpanAdded(cache, it) }
    }

    override fun requiresCacheSpanTouches(): Boolean = delegate.requiresCacheSpanTouches()

    override fun onCacheInitialized() = delegate.onCacheInitialized()

    override fun onStartFile(cache: Cache, key: String, position: Long, length: Long) =
        delegate.onStartFile(cache, key, position, length)

    override fun onSpanAdded(cache: Cache, span: CacheSpan) = delegate.onSpanAdded(cache, span)

    override fun onSpanRemoved(cache: Cache, span: CacheSpan) = delegate.onSpanRemoved(cache, span)

    override fun onSpanTouched(cache: Cache, oldSpan: CacheSpan, newSpan: CacheSpan) =
        delegate.onSpanTouched(cache, oldSpan, newSpan)
}

// 逐条删除而不关闭实例，正在播放的歌曲可继续读写
@OptIn(UnstableApi::class)
internal fun Cache.removeAllResources(): Boolean = synchronized(this) {
    val files = keys.flatMap { getCachedSpans(it) }.mapNotNull { it.file }
    keys.toList().forEach(::removeResource)
    // Media3 不反馈文件删除失败
    files.none { it.exists() }
}

@OptIn(UnstableApi::class)
internal fun SimpleCache.isHealthy(): Boolean = runCatching { checkInitialization() }.isSuccess
