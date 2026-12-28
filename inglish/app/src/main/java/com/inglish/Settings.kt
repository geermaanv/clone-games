package com.inglish

import android.content.Context
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.Base64
import java.security.KeyStore
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec

class Settings(context: Context) {
    private val prefs = context.getSharedPreferences("settings", Context.MODE_PRIVATE)
    private val secrets = context.getSharedPreferences("secrets", Context.MODE_PRIVATE)

    var interests: String
        get() = prefs.getString("interests", "").orEmpty()
        set(value) = prefs.edit().putString("interests", value).apply()

    /** Apagado: botón para hablar en la charla y avance manual en el repaso. */
    var handsFree: Boolean
        get() = prefs.getBoolean("hands_free", true)
        set(value) = prefs.edit().putBoolean("hands_free", value).apply()

    /** Cifrada con una clave de Android Keystore. Null si falta o si ya no se puede descifrar. */
    var apiKey: String?
        get() = secrets.getString("api_key", null)?.let { stored ->
            runCatching {
                val (iv, data) = stored.split(":").map { Base64.decode(it, Base64.NO_WRAP) }
                val cipher = Cipher.getInstance(TRANSFORMATION)
                cipher.init(Cipher.DECRYPT_MODE, secretKey(), GCMParameterSpec(128, iv))
                String(cipher.doFinal(data))
            }.getOrNull()
        }
        set(value) {
            if (value.isNullOrBlank()) {
                secrets.edit().remove("api_key").apply()
                return
            }
            val cipher = Cipher.getInstance(TRANSFORMATION)
            cipher.init(Cipher.ENCRYPT_MODE, secretKey())
            val data = cipher.doFinal(value.trim().toByteArray())
            val stored = listOf(cipher.iv, data).joinToString(":") { Base64.encodeToString(it, Base64.NO_WRAP) }
            secrets.edit().putString("api_key", stored).apply()
        }

    private fun secretKey(): SecretKey {
        val store = KeyStore.getInstance(PROVIDER).apply { load(null) }
        (store.getKey(ALIAS, null) as? SecretKey)?.let { return it }
        return KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, PROVIDER).run {
            init(
                KeyGenParameterSpec.Builder(ALIAS, KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT)
                    .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
                    .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
                    .build(),
            )
            generateKey()
        }
    }

    private companion object {
        const val PROVIDER = "AndroidKeyStore"
        const val ALIAS = "inglish_api_key"
        const val TRANSFORMATION = "AES/GCM/NoPadding"
    }
}
