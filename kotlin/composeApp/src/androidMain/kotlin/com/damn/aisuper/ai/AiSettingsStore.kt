package com.damn.aisuper.ai

import android.content.Context
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.Base64
import androidx.core.content.edit
import com.damn.aisuper.util.Logger
import kotlinx.serialization.json.Json
import java.security.KeyStore
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec

/**
 * Providers and API keys, encrypted with an AES key that never leaves the Android Keystore.
 *
 * @wk-id ai-settings-store
 * @wk-tags kotlin, android, ai, settings
 * @wk-categories ai-applet-editing
 */
class AiSettingsStore(context: Context) {
    private val prefs = context.getSharedPreferences("ai_settings", Context.MODE_PRIVATE)
    private val json = Json { ignoreUnknownKeys = true }

    fun load(): AiSettings {
        val stored = prefs.getString(KEY, null) ?: return AiSettings()
        return try {
            val (iv, data) = stored.split(':').map { Base64.decode(it, Base64.NO_WRAP) }
            val cipher = Cipher.getInstance(TRANSFORMATION)
            cipher.init(Cipher.DECRYPT_MODE, secretKey(), GCMParameterSpec(128, iv))
            json.decodeFromString<AiSettings>(cipher.doFinal(data).decodeToString())
        } catch (e: Exception) { // e.g. prefs restored from a backup of another device: its key is not here
            Logger.w("AI") { "Stored AI settings are unreadable, starting over: ${e.javaClass.simpleName}" }
            AiSettings()
        }
    }

    fun save(settings: AiSettings) {
        val cipher = Cipher.getInstance(TRANSFORMATION)
        cipher.init(Cipher.ENCRYPT_MODE, secretKey())
        val data = cipher.doFinal(json.encodeToString(AiSettings.serializer(), settings).encodeToByteArray())
        prefs.edit { putString(KEY, listOf(cipher.iv, data).joinToString(":") { Base64.encodeToString(it, Base64.NO_WRAP) }) }
    }

    private fun secretKey(): SecretKey {
        val store = KeyStore.getInstance("AndroidKeyStore").apply { load(null) }
        (store.getKey(ALIAS, null) as? SecretKey)?.let { return it }
        return KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, "AndroidKeyStore").apply {
            init(
                KeyGenParameterSpec.Builder(ALIAS, KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT)
                    .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
                    .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
                    .setKeySize(256)
                    .build()
            )
        }.generateKey()
    }

    private companion object {
        const val KEY = "settings"
        const val ALIAS = "aisuper_ai_settings"
        const val TRANSFORMATION = "AES/GCM/NoPadding"
    }
}
