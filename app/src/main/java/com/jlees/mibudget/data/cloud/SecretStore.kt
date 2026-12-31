package com.jlees.mibudget.data.cloud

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
 * Stores sensitive credentials (API keys, OAuth access/refresh tokens) encrypted at rest
 * using Android Keystore (AES-256-GCM). Never included in backups or exported JSON.
 */
interface SecretStorage {
    fun get(key: String): String?
    fun put(key: String, value: String?)
    fun remove(key: String) = put(key, null)
    fun clearPrefix(prefix: String)
}

class KeystoreSecretStore(context: Context) : SecretStorage {
    private val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)

    override fun get(key: String): String? {
        val raw = prefs.getString(key, null) ?: return null
        return runCatching { decrypt(raw) }.getOrNull()
    }

    override fun put(key: String, value: String?) {
        if (value.isNullOrEmpty()) {
            prefs.edit().remove(key).apply()
        } else {
            val enc = runCatching { encrypt(value) }.getOrNull() ?: return
            prefs.edit().putString(key, enc).apply()
        }
    }

    override fun clearPrefix(prefix: String) {
        val editor = prefs.edit()
        prefs.all.keys.filter { it.startsWith(prefix) }.forEach { editor.remove(it) }
        editor.apply()
    }

    private fun getOrCreateKey(): SecretKey {
        val ks = KeyStore.getInstance(ANDROID_KEYSTORE).apply { load(null) }
        val existing = ks.getEntry(KEY_ALIAS, null) as? KeyStore.SecretKeyEntry
        if (existing != null) return existing.secretKey
        val kg = KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, ANDROID_KEYSTORE)
        kg.init(
            KeyGenParameterSpec.Builder(
                KEY_ALIAS,
                KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT,
            )
                .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
                .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
                .setKeySize(256)
                .build()
        )
        return kg.generateKey()
    }

    private fun encrypt(plainText: String): String {
        val cipher = Cipher.getInstance(TRANSFORMATION)
        cipher.init(Cipher.ENCRYPT_MODE, getOrCreateKey())
        val iv = cipher.iv
        val encrypted = cipher.doFinal(plainText.toByteArray(Charsets.UTF_8))
        val combined = ByteArray(1 + iv.size + encrypted.size)
        combined[0] = iv.size.toByte()
        System.arraycopy(iv, 0, combined, 1, iv.size)
        System.arraycopy(encrypted, 0, combined, 1 + iv.size, encrypted.size)
        return Base64.encodeToString(combined, Base64.NO_WRAP)
    }

    private fun decrypt(encoded: String): String {
        val combined = Base64.decode(encoded, Base64.NO_WRAP)
        val ivSize = combined[0].toInt() and 0xFF
        val iv = combined.copyOfRange(1, 1 + ivSize)
        val ciphertext = combined.copyOfRange(1 + ivSize, combined.size)
        val cipher = Cipher.getInstance(TRANSFORMATION)
        cipher.init(Cipher.DECRYPT_MODE, getOrCreateKey(), GCMParameterSpec(128, iv))
        return String(cipher.doFinal(ciphertext), Charsets.UTF_8)
    }

    companion object {
        private const val PREFS_NAME = "moneymap_secrets"
        private const val ANDROID_KEYSTORE = "AndroidKeyStore"
        private const val KEY_ALIAS = "moneymap_secret_key_v1"
        private const val TRANSFORMATION = "AES/GCM/NoPadding"

        // Secret keys
        const val AI_API_KEY = "ai_api_key"
        const val GOOGLE_ACCESS_TOKEN = "google_access_token"
        const val GOOGLE_REFRESH_TOKEN = "google_refresh_token"
        const val GOOGLE_EXPIRES_AT = "google_expires_at"
        const val GOOGLE_SCOPES = "google_scopes"
        const val ONEDRIVE_ACCESS_TOKEN = "onedrive_access_token"
        const val ONEDRIVE_REFRESH_TOKEN = "onedrive_refresh_token"
        const val ONEDRIVE_EXPIRES_AT = "onedrive_expires_at"
        const val ZOHO_ACCESS_TOKEN = "zoho_access_token"
        const val ZOHO_REFRESH_TOKEN = "zoho_refresh_token"
        const val ZOHO_EXPIRES_AT = "zoho_expires_at"
        const val ZOHO_REGION = "zoho_region"
        const val ZOHO_API_DOMAIN = "zoho_api_domain"
    }
}

/** Simple in-memory implementation for JVM unit tests. */
class InMemorySecretStore : SecretStorage {
    private val map = HashMap<String, String>()
    override fun get(key: String): String? = map[key]
    override fun put(key: String, value: String?) {
        if (value.isNullOrEmpty()) map.remove(key) else map[key] = value
    }
    override fun clearPrefix(prefix: String) {
        map.keys.removeAll { it.startsWith(prefix) }
    }
}
