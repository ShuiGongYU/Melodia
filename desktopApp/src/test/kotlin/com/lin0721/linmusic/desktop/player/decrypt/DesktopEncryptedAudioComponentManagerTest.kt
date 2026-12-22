package com.lin0721.linmusic.desktop.player.decrypt

import com.lin0721.linmusic.core.component.ENCRYPTED_AUDIO_ABI_VERSION
import com.lin0721.linmusic.core.component.ENCRYPTED_AUDIO_COMPONENT_ID
import com.lin0721.linmusic.core.decrypt.DecryptException
import kotlinx.coroutines.runBlocking
import okhttp3.Interceptor
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Protocol
import okhttp3.Response
import okhttp3.ResponseBody.Companion.toResponseBody
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import java.io.File
import java.nio.file.Files
import java.security.MessageDigest
import java.util.concurrent.atomic.AtomicInteger

class DesktopEncryptedAudioComponentManagerTest {

    private lateinit var tempDir: File

    @Before
    fun setUp() {
        tempDir = Files.createTempDirectory("melodia-component-test").toFile()
    }

    @After
    fun tearDown() {
        tempDir.deleteRecursively()
    }

    @Test
    fun `校验失败时不替换已有组件并保持原组件可用`() = runBlocking {
        val goodBytes = "good-lib-v1".toByteArray()
        val libFile = File(tempDir, DesktopEncryptedAudioComponentManager.libraryFileNameFor("linux-x64"))
        libFile.writeBytes(goodBytes)
        File(tempDir, "version.txt").writeText("1.0.0")

        val badBytes = "corrupted-v2".toByteArray()
        val wrongSha = sha256("other-content".toByteArray())
        val catalog = catalogJson(version = "2.0.0", abi = ENCRYPTED_AUDIO_ABI_VERSION, size = badBytes.size.toLong(), sha256 = wrongSha)

        val manager = DesktopEncryptedAudioComponentManager(
            componentDir = tempDir,
            catalogUrl = "https://example.test/index.json",
            httpClient = fakeHttpsClient(catalog, badBytes),
            platformKey = "linux-x64",
            appVersionProvider = { "1.0.0" },
            libraryLoader = { fakeLibrary(abi = ENCRYPTED_AUDIO_ABI_VERSION) }
        )
        assertTrue(manager.isAvailable)

        val ok = manager.installOrUpdate()
        assertFalse(ok)
        assertEquals("good-lib-v1", libFile.readText())
        assertEquals("1.0.0", File(tempDir, "version.txt").readText().trim())
        assertTrue(manager.isAvailable)
        assertTrue(manager.state.value is EncryptedAudioComponentState.Failed)
    }

    @Test
    fun `ABI 不符时视为不可用`() {
        val libFile = File(tempDir, DesktopEncryptedAudioComponentManager.libraryFileNameFor("linux-x64"))
        libFile.writeBytes("abi-mismatch".toByteArray())

        val manager = DesktopEncryptedAudioComponentManager(
            componentDir = tempDir,
            catalogUrl = "https://example.test/index.json",
            httpClient = fakeHttpsClient("{}", ByteArray(0)),
            platformKey = "linux-x64",
            appVersionProvider = { "1.0.0" },
            libraryLoader = { fakeLibrary(abi = 999) }
        )

        assertFalse(manager.isAvailable)
        assertTrue(manager.state.value is EncryptedAudioComponentState.Failed)
        val reason = (manager.state.value as EncryptedAudioComponentState.Failed).reason
        assertTrue(reason.contains("999"))
    }

    @Test
    fun `安装成功写入版本且删除后恢复未安装状态`() = runBlocking {
        val payload = "valid-lib-v1".toByteArray()
        val catalog = catalogJson(version = "1.2.3", abi = ENCRYPTED_AUDIO_ABI_VERSION, size = payload.size.toLong(), sha256 = sha256(payload))
        val closeCount = AtomicInteger(0)

        val manager = DesktopEncryptedAudioComponentManager(
            componentDir = tempDir,
            catalogUrl = "https://example.test/index.json",
            httpClient = fakeHttpsClient(catalog, payload),
            platformKey = "linux-x64",
            appVersionProvider = { "1.0.0" },
            libraryLoader = { fakeLibrary(abi = ENCRYPTED_AUDIO_ABI_VERSION, closeCount = closeCount) }
        )
        assertFalse(manager.isAvailable)
        assertEquals(EncryptedAudioComponentState.NotInstalled, manager.state.value)

        assertTrue(manager.installOrUpdate())
        assertTrue(manager.isAvailable)
        val installed = manager.state.value as EncryptedAudioComponentState.Installed
        assertEquals("1.2.3", installed.version)
        assertEquals(payload.size.toLong(), installed.sizeBytes)

        val session = manager.decryptor.open("VALID_EKEY")!!
        val buf = byteArrayOf(0x01, 0x02)
        session.decrypt(0L, buf, 0, buf.size)
        session.close()
        session.close()
        assertEquals(1, closeCount.get())
        val closedThrew = runCatching { session.decrypt(0L, buf, 0, buf.size) }.exceptionOrNull() is DecryptException
        assertTrue(closedThrew)

        manager.deleteComponent()
        assertFalse(manager.isAvailable)
        assertEquals(EncryptedAudioComponentState.NotInstalled, manager.state.value)
        assertFalse(File(tempDir, DesktopEncryptedAudioComponentManager.libraryFileNameFor("linux-x64")).exists())
    }

    private fun catalogJson(version: String, abi: Int, size: Long, sha256: String): String = """
        {
          "format": 1,
          "components": [
            {
              "id": "$ENCRYPTED_AUDIO_COMPONENT_ID",
              "version": "$version",
              "abi": $abi,
              "minAppVersion": "1.0.0",
              "files": {
                "linux-x64": {
                  "url": "https://example.test/libmdc-linux-x64.so",
                  "sha256": "$sha256",
                  "size": $size
                }
              }
            }
          ]
        }
    """.trimIndent()

    private fun fakeHttpsClient(catalog: String, payload: ByteArray): OkHttpClient =
        OkHttpClient.Builder()
            .addInterceptor(Interceptor { chain ->
                val req = chain.request()
                val body = if (req.url.encodedPath.endsWith(".json")) {
                    catalog.toResponseBody("application/json".toMediaType())
                } else {
                    payload.toResponseBody("application/octet-stream".toMediaType())
                }
                Response.Builder()
                    .request(req)
                    .protocol(Protocol.HTTP_1_1)
                    .code(200)
                    .message("OK")
                    .body(body)
                    .build()
            })
            .build()

    private fun fakeLibrary(abi: Int, closeCount: AtomicInteger = AtomicInteger(0)): EncryptedAudioLibrary =
        object : EncryptedAudioLibrary {
            override fun abiVersion(): Int = abi
            override fun openSession(ekey: ByteArray, errorOut: IntArray): Long = 1L
            override fun decrypt(handle: Long, offset: Long, buf: ByteArray, len: Int): Int = 0
            override fun audioLength(handle: Long, fileSize: Long, tail: ByteArray): Long = fileSize
            override fun closeSession(handle: Long) {
                closeCount.incrementAndGet()
            }
        }

    private fun sha256(bytes: ByteArray): String =
        MessageDigest.getInstance("SHA-256").digest(bytes).joinToString("") { "%02x".format(it) }
}
