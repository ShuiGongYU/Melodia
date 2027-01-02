package com.lin0721.linmusic.core.player

import androidx.annotation.OptIn
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.cache.Cache
import androidx.media3.datasource.cache.CacheSpan
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import java.lang.reflect.Proxy
import java.util.TreeSet

@OptIn(UnstableApi::class)
class ResizableLruEvictorTest {

    private val spans = mutableListOf<CacheSpan>()
    private lateinit var evictor: ResizableLruEvictor

    private val cache = Proxy.newProxyInstance(Cache::class.java.classLoader, arrayOf(Cache::class.java)) { proxy, method, args ->
        when (method.name) {
            "getKeys" -> spans.mapTo(HashSet()) { it.key }
            "getCachedSpans" -> spans.filterTo(TreeSet()) { it.key == args[0] }
            "removeSpan" -> {
                spans.remove(args[0])
                evictor.onSpanRemoved(proxy as Cache, args[0] as CacheSpan)
            }
            "removeResource" -> {
                spans.filter { it.key == args[0] }.forEach {
                    spans.remove(it)
                    evictor.onSpanRemoved(proxy as Cache, it)
                }
            }
            else -> error("未预期的调用 ${method.name}")
        }
    } as Cache

    private fun add(key: String, touchedAt: Long) {
        val span = CacheSpan(key, 0, 100, touchedAt, File(key))
        spans += span
        evictor.onSpanAdded(cache, span)
    }

    private fun keys() = spans.map { it.key }.toSet()

    @Test
    fun `下调上限立即淘汰最久未用的`() {
        evictor = ResizableLruEvictor(1000)
        add("new", 3)
        add("old", 1)
        add("mid", 2)

        evictor.resize(cache, 200)
        assertEquals(setOf("new", "mid"), keys())

        add("latest", 4)
        assertEquals(setOf("new", "latest"), keys())
    }

    @Test
    fun `上调上限后按新上限容纳`() {
        evictor = ResizableLruEvictor(200)
        add("a", 1)
        add("b", 2)

        evictor.resize(cache, 300)
        add("c", 3)
        assertEquals(setOf("a", "b", "c"), keys())
    }

    @Test
    fun `缓存文件未删掉时清空返回失败`() {
        evictor = ResizableLruEvictor(200)
        val remaining = File.createTempFile("span", null)
        try {
            add(remaining.path, 1)
            assertFalse(cache.removeAllResources())
        } finally {
            remaining.delete()
        }
    }

    @Test
    fun `清空后占用重新累计`() {
        evictor = ResizableLruEvictor(200)
        add("a", 1)
        add("b", 2)

        assertTrue(cache.removeAllResources())
        assertTrue(spans.isEmpty())

        add("c", 3)
        add("d", 4)
        assertEquals(setOf("c", "d"), keys())
    }
}
