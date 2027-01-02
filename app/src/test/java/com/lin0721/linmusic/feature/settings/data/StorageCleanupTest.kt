package com.lin0721.linmusic.feature.settings.data

import com.lin0721.linmusic.core.download.SongDownloadWorker
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File

class StorageCleanupTest {

    @get:Rule
    val folder = TemporaryFolder()

    private fun file(path: String, size: Int = 10): File =
        File(folder.root, path).apply {
            parentFile?.mkdirs()
            writeBytes(ByteArray(size))
        }

    @Test
    fun `其他临时文件不含独立统计的目录和下载断点`() {
        listOf("audio_cache/a", "video_cache/a", "image_cache/a", "logs/a").forEach { file("cache/$it") }
        val partial = file("cache/dl_1_exhigh_100.part")
        file("cache/dl_1_123.flac", 20)
        file("cache/lyrics/1.ttml", 30)
        file("external/tmp", 40)

        val files = clearableTempFiles(
            File(folder.root, "cache"), File(folder.root, "external"), SongDownloadWorker::isDownloadFile
        )

        assertEquals(setOf("dl_1_123.flac", "lyrics", "tmp"), files.map { it.name }.toSet())
        assertEquals(90L, files.sumOf(::sizeOf))
        assertTrue(deleteAll(files))
        assertTrue(partial.exists())
        assertTrue(File(folder.root, "cache/logs/a").exists())
    }

    @Test
    fun `清理遗留图片时保留索引和本次启动后的文件`() {
        val journal = file("image_cache/journal").apply { setLastModified(1_000) }
        val leftover = file("image_cache/abc.1").apply { setLastModified(1_000) }
        val loading = file("image_cache/def.1.tmp").apply { setLastModified(9_000) }

        assertTrue(deleteImageCacheLeftovers(File(folder.root, "image_cache"), processStartMs = 5_000))

        assertTrue(journal.exists())
        assertTrue(loading.exists())
        assertFalse(leftover.exists())
    }

    @Test
    fun `目录不存在时占用为零`() {
        val missing = File(folder.root, "missing")
        assertEquals(0L, sizeOf(missing))
        assertTrue(clearableTempFiles(missing, null) { false }.isEmpty())
        assertTrue(deleteImageCacheLeftovers(missing, processStartMs = 0))
    }
}
