package com.netdiskhub.app

import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.netdiskhub.app.data.KeystoreSessionStore
import com.netdiskhub.app.data.sanitized
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File

/**
 * Keystore + AES-GCM 会话存储的真机行为。
 *
 * 这些断言只有在真实 Android 上才有意义：AndroidKeyStore provider、GCM 标签校验、
 * 以及文件系统语义都不在宿主机 JVM 上。
 */
@RunWith(AndroidJUnit4::class)
class SessionStoreTest {

    private val context get() = InstrumentationRegistry.getInstrumentation().targetContext

    private fun store(): KeystoreSessionStore {
        val dir = File(context.filesDir, "session-test-" + System.nanoTime())
        dir.mkdirs()
        return KeystoreSessionStore(context, dir)
    }

    private fun payload(): ByteArray = ByteArray(24) { (it * 7).toByte() }

    @Test
    fun savedBlobComesBackUnchanged() {
        val store = store()
        val data = payload()
        assertTrue("保存应当成功", store.save("nutstore", data))
        val loaded = store.load("nutstore")
        assertNotNull("刚保存的数据必须能读回", loaded)
        assertArrayEquals(data, loaded)
        store.clear("nutstore")
        assertNull("清除后不得再读出数据", store.load("nutstore"))
    }

    @Test
    fun ciphertextOnDiskDoesNotContainThePlaintext() {
        val dir = File(context.filesDir, "session-test-" + System.nanoTime()).apply { mkdirs() }
        val store = KeystoreSessionStore(context, dir)
        assertTrue(store.save("nutstore", payload()))
        val file = File(dir, sanitized("nutstore") + ".bin")
        assertTrue("密文文件应存在", file.isFile)
        val onDisk = file.readBytes()
        // 明文是一段可辨认的等差序列；它在密文里原样出现就说明根本没加密。
        assertFalse("磁盘上不得出现明文", onDisk.containsSubsequence(payload()))
        assertTrue("密文应当比明文长（含 IV 与认证标签）", onDisk.size > payload().size)
    }

    @Test
    fun tamperedCiphertextIsRejectedInsteadOfDecrypted() {
        val dir = File(context.filesDir, "session-test-" + System.nanoTime()).apply { mkdirs() }
        val store = KeystoreSessionStore(context, dir)
        assertTrue(store.save("nutstore", payload()))
        val file = File(dir, sanitized("nutstore") + ".bin")
        val bytes = file.readBytes()
        // 改最后一个字节 = 改到认证标签，GCM 必须拒绝。
        bytes[bytes.size - 1] = (bytes[bytes.size - 1].toInt() xor 0xFF).toByte()
        file.writeBytes(bytes)
        assertNull("被篡改的密文必须当作不可恢复", store.load("nutstore"))
        assertFalse("坏文件应当被清掉", file.isFile)
    }

    @Test
    fun truncatedFileIsRejected() {
        val dir = File(context.filesDir, "session-test-" + System.nanoTime()).apply { mkdirs() }
        val store = KeystoreSessionStore(context, dir)
        assertTrue(store.save("nutstore", payload()))
        val file = File(dir, sanitized("nutstore") + ".bin")
        file.writeBytes(ByteArray(4))
        assertNull("长度不足的文件必须当作不可恢复", store.load("nutstore"))
        assertFalse(file.isFile)
    }

    @Test
    fun ciphertextBoundToAnotherProviderCannotBeDecrypted() {
        val dir = File(context.filesDir, "session-test-" + System.nanoTime()).apply { mkdirs() }
        val store = KeystoreSessionStore(context, dir)
        assertTrue(store.save("nutstore", payload()))
        val source = File(dir, sanitized("nutstore") + ".bin")
        val stolen = source.readBytes()
        // 把 A 网盘的密文复制成 B 网盘的文件：AAD 绑定 providerId，必须解不开。
        File(dir, sanitized("other") + ".bin").writeBytes(stolen)
        assertNull("跨 Provider 复用密文必须失败", store.load("other"))
    }

    @Test
    fun clearIsIdempotent() {
        val store = store()
        store.clear("never-saved")
        store.clear("never-saved")
        assertNull(store.load("never-saved"))
    }

    @Test
    fun providerIdCannotEscapeTheDirectory() {
        // providerId 来自内部常量，但仍然不允许拼出路径穿越：
        // 点号和斜杠都被替换掉，结果里不可能再出现路径分隔符或上级目录。
        assertEquals("___etc", sanitized("../etc"))
        assertFalse("文件名里不得出现路径分隔符", sanitized("../etc").contains('/'))
        assertFalse("文件名里不得出现上级目录", sanitized("../etc").contains(".."))
    }

    @Test
    fun missingFileIsReportedAsNoSession() {
        assertNull(store().load("nothing-here"))
    }
}

private fun ByteArray.containsSubsequence(needle: ByteArray): Boolean {
    if (needle.isEmpty() || needle.size > size) {
        return false
    }
    outer@ for (start in 0..(size - needle.size)) {
        for (offset in needle.indices) {
            if (this[start + offset] != needle[offset]) {
                continue@outer
            }
        }
        return true
    }
    return false
}
