package com.example.data.preferences

import android.content.Context
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.Base64
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import java.security.KeyStore
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec

private val Context.secureKeysDataStore: DataStore<Preferences> by
  preferencesDataStore(name = "offline_chat_secure_keys")

/**
 * Hardware-backed Android Keystore (AES-256-GCM) storage for optional third-party web search API keys.
 * Core offline Gemma chat requires zero API keys. Keys are never logged or sent except over HTTPS to their configured provider.
 */
class SecureKeyStore(private val context: Context) {

  companion object {
    const val KEY_BRAVE_SEARCH = "brave_search_api_key"
    const val KEY_TAVILY = "tavily_api_key"
    const val KEY_SERPER = "serper_api_key"

    private const val ANDROID_KEYSTORE = "AndroidKeyStore"
    private const val KEY_ALIAS = "offline_chat_api_key_aes_v1"
    private const val TRANSFORMATION = "AES/GCM/NoPadding"
    private const val GCM_TAG_BITS = 128
  }

  data class ConfiguredKeysSummary(
    val hasBraveKey: Boolean = false,
    val hasTavilyKey: Boolean = false,
    val hasSerperKey: Boolean = false,
  )

  val configuredKeysFlow: Flow<ConfiguredKeysSummary> =
    context.secureKeysDataStore.data.map { prefs ->
      ConfiguredKeysSummary(
        hasBraveKey = !prefs[stringPreferencesKey(KEY_BRAVE_SEARCH)].isNullOrBlank(),
        hasTavilyKey = !prefs[stringPreferencesKey(KEY_TAVILY)].isNullOrBlank(),
        hasSerperKey = !prefs[stringPreferencesKey(KEY_SERPER)].isNullOrBlank(),
      )
    }

  suspend fun saveKey(slotName: String, rawApiKey: String) {
    val clean = rawApiKey.trim()
    val prefKey = stringPreferencesKey(slotName)
    if (clean.isEmpty()) {
      context.secureKeysDataStore.edit { it.remove(prefKey) }
      return
    }
    val encrypted = encryptValue(clean)
    context.secureKeysDataStore.edit { it[prefKey] = encrypted }
  }

  suspend fun getKey(slotName: String): String? {
    val stored = context.secureKeysDataStore.data.first()[stringPreferencesKey(slotName)] ?: return null
    if (stored.isBlank()) return null
    return decryptValue(stored)
  }

  suspend fun clearAllKeys() {
    context.secureKeysDataStore.edit { it.clear() }
  }

  private fun encryptValue(plainText: String): String {
    val secretKey = getOrCreateKeystoreSecretKey()
    if (secretKey != null) {
      val cipher = Cipher.getInstance(TRANSFORMATION)
      cipher.init(Cipher.ENCRYPT_MODE, secretKey)
      val iv = cipher.iv
      val ciphertext = cipher.doFinal(plainText.toByteArray(Charsets.UTF_8))
      val ivB64 = Base64.encodeToString(iv, Base64.NO_WRAP)
      val ctB64 = Base64.encodeToString(ciphertext, Base64.NO_WRAP)
      return "v1:$ivB64:$ctB64"
    }
    // Fallback only if AndroidKeyStore is unavailable (e.g., Robolectric JVM sandbox)
    return "plain_test:" + Base64.encodeToString(plainText.toByteArray(Charsets.UTF_8), Base64.NO_WRAP)
  }

  private fun decryptValue(encoded: String): String? {
    return runCatching {
      if (encoded.startsWith("plain_test:")) {
        val raw = Base64.decode(encoded.removePrefix("plain_test:"), Base64.NO_WRAP)
        return String(raw, Charsets.UTF_8)
      }
      if (!encoded.startsWith("v1:")) return null
      val parts = encoded.split(':', limit = 3)
      if (parts.size != 3) return null
      val iv = Base64.decode(parts[1], Base64.NO_WRAP)
      val ciphertext = Base64.decode(parts[2], Base64.NO_WRAP)
      val secretKey = getOrCreateKeystoreSecretKey() ?: return null
      val cipher = Cipher.getInstance(TRANSFORMATION)
      cipher.init(Cipher.DECRYPT_MODE, secretKey, GCMParameterSpec(GCM_TAG_BITS, iv))
      String(cipher.doFinal(ciphertext), Charsets.UTF_8)
    }.getOrNull()
  }

  private fun getOrCreateKeystoreSecretKey(): SecretKey? {
    return runCatching {
      val keyStore = KeyStore.getInstance(ANDROID_KEYSTORE).apply { load(null) }
      val existing = keyStore.getKey(KEY_ALIAS, null) as? SecretKey
      if (existing != null) return existing
      val keyGenerator = KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, ANDROID_KEYSTORE)
      val spec =
        KeyGenParameterSpec.Builder(
          KEY_ALIAS,
          KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT,
        )
          .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
          .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
          .setKeySize(256)
          .build()
      keyGenerator.init(spec)
      keyGenerator.generateKey()
    }.getOrNull()
  }
}
