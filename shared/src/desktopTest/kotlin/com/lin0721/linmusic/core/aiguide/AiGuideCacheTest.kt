package com.lin0721.linmusic.core.aiguide

import com.lin0721.linmusic.core.cache.MetadataCache
import com.lin0721.linmusic.core.preferences.PreferencesStores
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.builtins.serializer
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import java.nio.file.Files

class AiGuideCacheTest {

    @Test
    fun cacheSizeCountsEntriesAndClearRemovesThem() = runBlocking {
        val dir = Files.createTempDirectory("melodia-ai-guide-cache").toFile()
        try {
            val cache = MetadataCache.scoped(File(dir, "ai_guide")) { "global" }
            val repository = AiGuideRepository(
                configStore = AiGuideConfigStore(PreferencesStores.get(File(dir, "config.preferences_pb"))),
                client = AiGuideClient(),
                cache = cache
            )
            assertEquals(0L, repository.cacheSizeBytes())
            cache.write("ne_1_zh", String.serializer(), "导听")
            assertTrue(repository.cacheSizeBytes() > 0L)

            repository.clearCache()

            assertEquals(0L, repository.cacheSizeBytes())
        } finally {
            dir.deleteRecursively()
        }
    }
}
