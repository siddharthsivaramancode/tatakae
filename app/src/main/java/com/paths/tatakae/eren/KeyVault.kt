package com.paths.tatakae.eren

import android.content.Context
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.Base64
import androidx.core.content.edit
import java.security.KeyStore
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec

/** The API key, encrypted by a key that never leaves the Android Keystore. Nothing here may be logged. */
class KeyVault(context: Context) {
    private val prefs = context.getSharedPreferences("eren_key", Context.MODE_PRIVATE)

    fun save(key: String) {
        val cipher = Cipher.getInstance(TRANSFORM).apply { init(Cipher.ENCRYPT_MODE, wrapper()) }
        val sealed = cipher.doFinal(key.toByteArray())
        prefs.edit { putString(IV, encode(cipher.iv)); putString(SEALED, encode(sealed)) }
    }

    /** Null when there is no key, or when the Keystore can no longer open it. */
    fun read(): String? {
        val iv = prefs.getString(IV, null) ?: return null
        val sealed = prefs.getString(SEALED, null) ?: return null
        return runCatching {
            val cipher = Cipher.getInstance(TRANSFORM).apply { init(Cipher.DECRYPT_MODE, wrapper(), GCMParameterSpec(128, decode(iv))) }
            String(cipher.doFinal(decode(sealed)))
        }.getOrNull()
    }

    fun clear() {
        prefs.edit { clear() }
        runCatching { store().deleteEntry(ALIAS) }
    }

    private fun store() = KeyStore.getInstance(PROVIDER).apply { load(null) }

    private fun wrapper(): SecretKey = store().getKey(ALIAS, null) as? SecretKey
        ?: KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, PROVIDER).run {
            init(
                KeyGenParameterSpec.Builder(ALIAS, KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT)
                    .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
                    .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
                    .setKeySize(256)
                    .build()
            )
            generateKey()
        }

    private fun encode(bytes: ByteArray) = Base64.encodeToString(bytes, Base64.NO_WRAP)
    private fun decode(text: String) = Base64.decode(text, Base64.NO_WRAP)

    companion object {
        private const val PROVIDER = "AndroidKeyStore"
        private const val ALIAS = "eren_api_key"
        private const val TRANSFORM = "AES/GCM/NoPadding"
        private const val IV = "iv"
        private const val SEALED = "sealed"

        /** What is wrong with a pasted key, or null if its shape is right. */
        fun problem(key: String): String? = when {
            key.startsWith("sk-ant-admin") -> "That is an admin key. Create a standard API key."
            !key.startsWith("sk-ant-") || key.length < 30 -> "That is not an Anthropic API key. It starts with sk-ant-."
            key.any { it !in '!'..'~' } -> "The key contains a space or a character that does not belong."
            else -> null
        }
    }
}
