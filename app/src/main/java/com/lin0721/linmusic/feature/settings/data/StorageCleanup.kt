package com.lin0721.linmusic.feature.settings.data

import java.io.File

// 各自有独立统计与清理入口的目录
private val MANAGED_CACHE_DIRS = setOf("audio_cache", "video_cache", "image_cache", "logs")

internal fun sizeOf(file: File): Long = file.walkTopDown().filter { it.isFile }.sumOf { it.length() }

// 可安全清理的其他临时文件，下载中和可续传的文件除外
internal fun clearableTempFiles(cacheDir: File, externalCacheDir: File?, isDownloadFile: (File) -> Boolean): List<File> =
    cacheDir.listFiles().orEmpty().filter { it.name !in MANAGED_CACHE_DIRS && !isDownloadFile(it) } +
        externalCacheDir?.listFiles().orEmpty()

// 全部尝试删除，任一失败返回 false
internal fun deleteAll(files: List<File>): Boolean =
    files.fold(true) { allDeleted, file -> file.deleteRecursively() && allDeleted }

// 旧版一键清理删掉过 Coil 的 journal，遗留图片不受其管理，只能直接删文件
// 只删本次启动前的文件，避开正在加载的图片；journal 仍在使用，必须保留
internal fun deleteImageCacheLeftovers(imageCacheDir: File, processStartMs: Long): Boolean =
    deleteAll(
        imageCacheDir.listFiles().orEmpty()
            .filter { !it.name.startsWith("journal") && it.lastModified() < processStartMs }
    )
