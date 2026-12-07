package dev.martucc.raybanclaude

import android.content.Context
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.Base64
import java.security.KeyStore
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec

/**
 * Impostazioni dell'app. La chiave API Anthropic e' cifrata con AES-256-GCM usando una chiave
 * generata nell'Android Keystore (hardware-backed sull'S26), quindi non esce mai in chiaro dal
 * telefono e non finisce nei backup (allowBackup=false).
 */
class SecureStore(context: Context) {
  private val prefs = context.getSharedPreferences("settings", Context.MODE_PRIVATE)

  var apiKey: String?
    get() = prefs.getString(KEY_API, null)?.let { runCatching { decrypt(it) }.getOrNull() }
    set(value) {
      prefs
          .edit()
          .apply {
            if (value.isNullOrBlank()) remove(KEY_API) else putString(KEY_API, encrypt(value.trim()))
          }
          .apply()
    }

  var model: String
    get() = prefs.getString(KEY_MODEL, DEFAULT_MODEL) ?: DEFAULT_MODEL
    set(value) = prefs.edit().putString(KEY_MODEL, value.trim().ifEmpty { DEFAULT_MODEL }).apply()

  /** low / medium / high: per un assistente vocale conta la velocita', default low. */
  var effort: String
    get() = prefs.getString(KEY_EFFORT, "low") ?: "low"
    set(value) = prefs.edit().putString(KEY_EFFORT, value).apply()

  /** Dopo la risposta riascolta subito, cosi' si parla a ruota libera senza toccare nulla. */
  var conversationMode: Boolean
    get() = prefs.getBoolean(KEY_CONVO, true)
    set(value) = prefs.edit().putBoolean(KEY_CONVO, value).apply()

  private fun secretKey(): SecretKey {
    val ks = KeyStore.getInstance("AndroidKeyStore").apply { load(null) }
    (ks.getEntry(ALIAS, null) as? KeyStore.SecretKeyEntry)?.let {
      return it.secretKey
    }
    val gen = KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, "AndroidKeyStore")
    gen.init(
        KeyGenParameterSpec.Builder(
                ALIAS,
                KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT,
            )
            .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
            .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
            .setKeySize(256)
            .build()
    )
    return gen.generateKey()
  }

  private fun encrypt(plain: String): String {
    val cipher = Cipher.getInstance(TRANSFORMATION)
    cipher.init(Cipher.ENCRYPT_MODE, secretKey())
    val iv = cipher.iv
    val ct = cipher.doFinal(plain.toByteArray(Charsets.UTF_8))
    return Base64.encodeToString(iv + ct, Base64.NO_WRAP)
  }

  private fun decrypt(stored: String): String {
    val raw = Base64.decode(stored, Base64.NO_WRAP)
    val iv = raw.copyOfRange(0, 12)
    val ct = raw.copyOfRange(12, raw.size)
    val cipher = Cipher.getInstance(TRANSFORMATION)
    cipher.init(Cipher.DECRYPT_MODE, secretKey(), GCMParameterSpec(128, iv))
    return String(cipher.doFinal(ct), Charsets.UTF_8)
  }

  companion object {
    const val DEFAULT_MODEL = "claude-opus-5-5"
    private const val ALIAS = "raybanclaude_api_key"
    private const val TRANSFORMATION = "AES/GCM/NoPadding"
    private const val KEY_API = "api_key_enc"
    private const val KEY_MODEL = "model"
    private const val KEY_EFFORT = "effort"
    private const val KEY_CONVO = "conversation_mode"
  }
}
