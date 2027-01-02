package com.lin0721.linmusic.core.player

import android.content.Context
import androidx.annotation.OptIn
import androidx.media3.common.util.UnstableApi
import androidx.media3.database.StandaloneDatabaseProvider
import androidx.media3.datasource.cache.SimpleCache
import com.lin0721.linmusic.core.log.AppLogger
import com.lin0721.linmusic.core.preferences.SettingsPreferences
import java.io.File

private const val TAG = "VideoCacheManager"
private const val VIDEO_CACHE_DIR_NAME = "video_cache"

// MV 与动态封面共用的视频磁盘缓存（LRU），与音频缓存目录隔离
@UnstableApi
object VideoCacheManager {
    private var cache: SimpleCache? = null
    private var evictor: ResizableLruEvictor? = null

    @Synchronized
    fun getCache(
        context: Context,
        maxSize: Long = SettingsPreferences.VIDEO_CACHE_SIZE_512_MB
    ): SimpleCache {
        if (cache == null) {
            val appContext = context.applicationContext
            val cacheDir = File(appContext.cacheDir, VIDEO_CACHE_DIR_NAME)
            val databaseProvider = StandaloneDatabaseProvider(appContext)
            val newEvictor = ResizableLruEvictor(SettingsPreferences.normalizeVideoCacheMaxSize(maxSize))
            cache = SimpleCache(cacheDir, newEvictor, databaseProvider)
            evictor = newEvictor
        }
        return cache!!
    }

    // 上限下调后立即淘汰超出部分
    @Synchronized
    fun updateMaxSize(context: Context, newMaxSize: Long) {
        val normalized = SettingsPreferences.normalizeVideoCacheMaxSize(newMaxSize)
        try {
            val current = getCache(context, normalized)
            evictor?.resize(current, normalized)
        } catch (e: Exception) {
            AppLogger.e(TAG, "调整视频缓存上限失败", e)
        }
    }

    // 缓存尚未创建时无需淘汰，避免按默认上限提前建出实例
    @Synchronized
    fun removeResource(cacheKey: String?) {
        val key = cacheKey?.trim().orEmpty()
        if (key.isEmpty()) return
        val current = cache ?: return
        runCatching {
            current.removeResource(key)
        }.onFailure {
            AppLogger.w(TAG, "淘汰视频磁盘缓存失败 key=$key", it)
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
            val appContext = context.applicationContext
            val cacheDir = File(appContext.cacheDir, VIDEO_CACHE_DIR_NAME)
            SimpleCache.delete(cacheDir, StandaloneDatabaseProvider(appContext))
            !cacheDir.exists()
        }
    } catch (e: Exception) {
        AppLogger.e(TAG, "清除视频缓存失败", e)
        false
    }

    // 供储存空间页展示占用大小，直接读磁盘目录
    fun getCacheDirSize(context: Context): Long {
        val cacheDir = File(context.applicationContext.cacheDir, VIDEO_CACHE_DIR_NAME)
        return if (cacheDir.exists()) {
            cacheDir.walkTopDown().filter { it.isFile }.sumOf { it.length() }
        } else {
            0L
        }
    }
}
