package com.netdiskhub.app.data

import android.content.Context
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import java.io.File
import java.nio.ByteBuffer
import java.security.KeyStore
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec

/**
 * 用 Android Keystore + AES-256-GCM 保存会话数据。
 *
 * 几条硬约束：
 * 1. 密钥只存在于 Keystore（`AndroidKeyStore`），导不出来，也不写进任何文件。
 * 2. AES-GCM 自带认证标签：密文被改一个字节，解密就失败。这是唯一的安全边界，
 *    因此 Rust 侧的 CRC 只用来提前拒绝明显损坏，不在这里代替完整性校验。
 * 3. AAD 绑定 providerId：把 A 网盘的密文挪给 B 网盘用，解密直接失败。
 * 4. 解密失败（含 Keystore 被清、密钥不见了、标签不匹配）一律当「本地不可恢复」：
 *    返回 null 并删除坏文件，绝不把损坏数据送去 Rust。
 * 5. 文件放在应用私有目录，文件名只有 providerId，后缀固定。
 */
class KeystoreSessionStore(
    context: Context,
    private val directory: File = File(context.filesDir, "session"),
) : SessionStore {

    override fun save(providerId: String, blob: ByteArray): Boolean {
        // 先拷一份再加密：调用方传进来的数组不能被就地抹掉，否则调用方拿到的
        // 还是「有效字节」的假设会被悄悄破坏（登录成功后还要用它做别的事）。
        val plain = blob.copyOf()
        val cipher = try {
            Cipher.getInstance(TRANSFORMATION)
        } catch (failure: Exception) {
            plain.fill(0)
            return false
        }
        return try {
            cipher.init(Cipher.ENCRYPT_MODE, secretKey())
            cipher.updateAAD(providerId.toByteArray(Charsets.UTF_8))
            val body = cipher.doFinal(plain)
            val packed = ByteBuffer.allocate(cipher.iv.size + body.size)
                .put(cipher.iv)
                .put(body)
                .array()
            directory.mkdirs()
            target(providerId).writeBytes(packed)
            true
        } catch (failure: Exception) {
            // 密钥不可用、磁盘满、目录没权限：都当作「没保存成功」，由上层提示用户。
            target(providerId).delete()
            false
        } finally {
            // 明文副本用完立刻抹掉，缩短它在内存里的存活时间。
            plain.fill(0)
        }
    }

    override fun exists(providerId: String): Boolean = target(providerId).isFile

    override fun load(providerId: String): ByteArray? {
        val file = target(providerId)
        if (!file.isFile) {
            return null
        }
        val packed = try {
            file.readBytes()
        } catch (failure: Exception) {
            file.delete()
            return null
        }
        if (packed.size <= IV_BYTES) {
            file.delete()
            return null
        }
        val cipher = try {
            Cipher.getInstance(TRANSFORMATION)
        } catch (failure: Exception) {
            return null
        }
        return try {
            val iv = packed.copyOfRange(0, IV_BYTES)
            val body = packed.copyOfRange(IV_BYTES, packed.size)
            cipher.init(Cipher.DECRYPT_MODE, secretKey(), GCMParameterSpec(TAG_BITS, iv))
            cipher.updateAAD(providerId.toByteArray(Charsets.UTF_8))
            cipher.doFinal(body)
        } catch (failure: Exception) {
            // 标签校验失败、Keystore 里的密钥被清掉、文件被替换——都按不可恢复处理。
            file.delete()
            null
        }
    }

    override fun clear(providerId: String) {
        target(providerId).delete()
    }

    private fun target(providerId: String): File = File(directory, sanitized(providerId) + ".bin")

    /** 取（必要时创建）Keystore 里的 AES 密钥。密钥不可导出，也不落盘。 */
    private fun secretKey(): SecretKey {
        val keyStore = KeyStore.getInstance(PROVIDER)
        keyStore.load(null)
        (keyStore.getKey(KEY_ALIAS, null) as? SecretKey)?.let { return it }
        val generator = KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, PROVIDER)
        generator.init(
            KeyGenParameterSpec.Builder(
                KEY_ALIAS,
                KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT,
            )
                .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
                .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
                .setKeySize(KEY_BITS)
                // 不要求用户认证：恢复会话发生在启动时，弹指纹会把「自动恢复」变成要人工介入。
                .setUserAuthenticationRequired(false)
                .build(),
        )
        return generator.generateKey()
    }

    private companion object {
        const val PROVIDER = "AndroidKeyStore"
        const val TRANSFORMATION = "AES/GCM/NoPadding"
        const val KEY_ALIAS = "netdiskhub-session-v1"
        const val KEY_BITS = 256
        /** GCM 推荐的 IV 长度；密文末尾自动附加 16 字节认证标签。 */
        const val IV_BYTES = 12
        const val TAG_BITS = 128
    }
}

/** 文件名里只留安全字符：providerId 来自内部常量，仍然不直接拼进路径。 */
internal fun sanitized(providerId: String): String =
    providerId.map { if (it.isLetterOrDigit() || it == '-' || it == '_') it else '_' }.joinToString("")

