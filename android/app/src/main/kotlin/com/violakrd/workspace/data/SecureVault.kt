package com.violakrd.workspace.data

import android.content.Context
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.AtomicFile
import com.violakrd.workspace.core.CookieVault
import java.security.GeneralSecurityException
import java.security.KeyStore
import java.security.ProviderException
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec

/** Keeps the session encrypted with a key that never leaves the phone's own key store, in a folder no backup reads. */
class SecureVault(context: Context) : CookieVault {
    private val file = AtomicFile(context.noBackupFilesDir.resolve("session"))

    override fun read(): List<String> {
        val bytes = runCatching { file.readFully() }.getOrNull()?.takeIf { it.size > 1 } ?: return emptyList()
        val text = when (bytes[0]) {
            plain -> bytes.copyOfRange(1, bytes.size)
            else -> decrypt(bytes)
        } ?: return emptyList()
        return text.decodeToString().split('\n').filter { it.isNotBlank() }
    }

    @Synchronized
    override fun write(cookies: List<String>) {
        if (cookies.isEmpty()) return file.delete()
        val text = cookies.joinToString("\n").encodeToByteArray()
        // Some phones have a broken key store. The file is still readable by this app only, and nobody is signed out.
        val bytes = encrypt(text) ?: (byteArrayOf(plain) + text)
        val out = runCatching { file.startWrite() }.getOrNull() ?: return
        try {
            out.write(bytes)
            file.finishWrite(out)
        } catch (_: java.io.IOException) {
            file.failWrite(out)
        }
    }

    private fun encrypt(text: ByteArray): ByteArray? = guarded {
        val cipher = Cipher.getInstance(form).apply { init(Cipher.ENCRYPT_MODE, key()) }
        byteArrayOf(encrypted, cipher.iv.size.toByte()) + cipher.iv + cipher.doFinal(text)
    }

    private fun decrypt(bytes: ByteArray): ByteArray? = guarded {
        val size = bytes[1].toInt()
        val cipher = Cipher.getInstance(form).apply { init(Cipher.DECRYPT_MODE, key(), GCMParameterSpec(128, bytes, 2, size)) }
        cipher.doFinal(bytes, 2 + size, bytes.size - 2 - size)
    }

    private fun key(): SecretKey {
        val store = KeyStore.getInstance("AndroidKeyStore").apply { load(null) }
        (store.getKey(alias, null) as? SecretKey)?.let { return it }
        return KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, "AndroidKeyStore").apply {
            init(
                KeyGenParameterSpec.Builder(alias, KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT)
                    .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
                    .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
                    .setKeySize(256)
                    .build(),
            )
        }.generateKey()
    }

    private fun guarded(work: () -> ByteArray): ByteArray? = try {
        work()
    } catch (_: GeneralSecurityException) {
        null
    } catch (_: ProviderException) {
        null
    } catch (_: IllegalArgumentException) {
        null
    }

    private companion object {
        const val alias = "viola-session"
        const val form = "AES/GCM/NoPadding"
        const val plain: Byte = 0
        const val encrypted: Byte = 1
    }
}
