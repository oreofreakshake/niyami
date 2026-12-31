package me.yazak.niyami.taxi.data

import android.content.Context
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.Base64
import androidx.core.content.edit
import java.security.GeneralSecurityException
import java.security.KeyStore
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec

/** Keeps the session, the open trip and recent places between visits. */
interface TaxiStore {
    operator fun get(key: String): String?

    operator fun set(key: String, value: String?)

    fun clear()
}

/** Encrypted with a key that can't leave this phone, so a backup of it is of no use elsewhere. */
class EncryptedStore(context: Context) : TaxiStore {
    private val kept = context.getSharedPreferences("taxi", Context.MODE_PRIVATE)

    private fun key(): SecretKey {
        val keys = KeyStore.getInstance(PROVIDER).apply { load(null) }
        (keys.getKey(ALIAS, null) as? SecretKey)?.let { return it }
        val spec = KeyGenParameterSpec.Builder(ALIAS, KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT)
            .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
            .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
            .build()
        return KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, PROVIDER).run {
            init(spec)
            generateKey()
        }
    }

    override fun get(key: String): String? = try {
        kept.getString(key, null)?.let { text ->
            val (iv, data) = text.split(":").map { Base64.decode(it, Base64.NO_WRAP) }
            Cipher.getInstance(CIPHER).run {
                init(Cipher.DECRYPT_MODE, key(), GCMParameterSpec(128, iv))
                String(doFinal(data))
            }
        }
    } catch (_: GeneralSecurityException) {
        // Restored from another phone. Signing in again replaces it.
        null
    }

    override fun set(key: String, value: String?) {
        if (value == null) return kept.edit { remove(key) }
        try {
            val cipher = Cipher.getInstance(CIPHER).apply { init(Cipher.ENCRYPT_MODE, key()) }
            val data = cipher.doFinal(value.toByteArray())
            val text = listOf(cipher.iv, data).joinToString(":") { Base64.encodeToString(it, Base64.NO_WRAP) }
            kept.edit { putString(key, text) }
        } catch (_: GeneralSecurityException) {
            // Never kept unencrypted. It lasts until the app closes.
        }
    }

    override fun clear() = kept.edit { clear() }

    private companion object {
        const val PROVIDER = "AndroidKeyStore"
        const val ALIAS = "taxi"
        const val CIPHER = "AES/GCM/NoPadding"
    }
}
