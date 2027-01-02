package com.lin0721.linmusic.core.player

import android.content.Context
import androidx.annotation.OptIn
import androidx.media3.common.util.UnstableApi
import androidx.media3.database.StandaloneDatabaseProvider
import androidx.media3.datasource.cache.ContentMetadata
import androidx.media3.datasource.cache.SimpleCache
import com.lin0721.linmusic.core.log.AppLogger
import java.io.File

private const val TAG = "AudioCacheManager"

@UnstableApi
object AudioCacheManager {
    private var cache: SimpleCache? = null
    private var evictor: ResizableLruEvictor? = null

    @Synchronized
    fun getCache(context: Context, maxSize: Long): SimpleCache {
        if (cache == null) {
            val cacheDir = File(context.cacheDir, "audio_cache")
            val databaseProvider = StandaloneDatabaseProvider(context)
            val newEvictor = ResizableLruEvictor(maxSize)
            cache = SimpleCache(cacheDir, newEvictor, databaseProvider)
            evictor = newEvictor
        }
        return cache!!
    }

    // 上限下调后立即淘汰超出部分
    @Synchronized
    fun updateMaxSize(context: Context, newMaxSize: Long) {
        try {
            val current = getCache(context, newMaxSize)
            evictor?.resize(current, newMaxSize)
        } catch (e: Exception) {
            AppLogger.e(TAG, "调整音频缓存上限失败", e)
        }
    }

    @Synchronized
    fun clearCache(context: Context): Boolean = try {
        val current = cache
        if (current != null && current.isHealthy()) {
            current.removeAllResources()
        } else {
            // 初始化失败的实例无法再用，连同目录一起重置
            current?.release()
            cache = null
            evictor = null
            val cacheDir = File(context.cacheDir, "audio_cache")
            SimpleCache.delete(cacheDir, StandaloneDatabaseProvider(context))
            !cacheDir.exists()
        }
    } catch (e: Exception) {
        AppLogger.e(TAG, "清除音频缓存失败", e)
        false
    }

    // 在指定歌曲中找出播放缓存里已完整缓存的，返回 songId 到缓存 key 的映射；key 形如 songId/文件名
    fun findCompleteKeys(context: Context, maxSize: Long, songIds: Set<Long>): Map<Long, String> {
        if (songIds.isEmpty()) return emptyMap()
        return try {
            val cache = getCache(context, maxSize)
            val result = HashMap<Long, String>()
            for (key in cache.keys) {
                val songId = key.substringBefore('/', "").toLongOrNull() ?: continue
                if (songId !in songIds || songId in result) continue
                val length = ContentMetadata.getContentLength(cache.getContentMetadata(key))
                if (length > 0 && cache.isCached(key, 0, length)) result[songId] = key
            }
            result
        } catch (e: Exception) {
            AppLogger.e(TAG, "查询已缓存歌曲失败", e)
            emptyMap()
        }
    }

    // 供储存空间页展示占用大小，直接读磁盘目录
    fun getCacheDirSize(context: Context): Long {
        val cacheDir = File(context.cacheDir, "audio_cache")
        return cacheDir.walkTopDown().filter { it.isFile }.sumOf { it.length() }
    }
}
