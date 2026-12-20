package com.example.data.security

import android.content.Context
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.Base64
import com.example.data.model.GitHubAccount
import java.security.KeyStore
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec

/**
 * Hardware-backed Android Keystore AES-256-GCM storage for the GitHub Personal Access Token.
 * Preferences file `apkforge_secure_prefs` is excluded from cloud backup and device transfer.
 */
class SecureTokenStore(context: Context) {

    private val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)

    fun saveSession(token: String, account: GitHubAccount) {
        val encrypted = encrypt(token.trim())
        prefs.edit()
            .putString(KEY_TOKEN_CIPHER, encrypted.cipherTextB64)
            .putString(KEY_TOKEN_IV, encrypted.ivB64)
            .putString(KEY_USER_LOGIN, account.login)
            .putString(KEY_USER_NAME, account.displayName)
            .putString(KEY_USER_AVATAR, account.avatarUrl)
            .putString(KEY_USER_SCOPES, account.scopes.joinToString(","))
            .apply()
    }

    fun getToken(): String? {
        val cipherB64 = prefs.getString(KEY_TOKEN_CIPHER, null) ?: return null
        val ivB64 = prefs.getString(KEY_TOKEN_IV, null) ?: return null
        return runCatching { decrypt(cipherB64, ivB64) }.getOrNull()
    }

    fun getCachedAccount(): GitHubAccount? {
        val login = prefs.getString(KEY_USER_LOGIN, null) ?: return null
        if (getToken().isNullOrBlank()) return null
        val name = prefs.getString(KEY_USER_NAME, null).orEmpty().ifBlank { login }
        val avatar = prefs.getString(KEY_USER_AVATAR, null)
        val scopes = prefs.getString(KEY_USER_SCOPES, "")
            .orEmpty()
            .split(",")
            .map { it.trim() }
            .filter { it.isNotEmpty() }
        return GitHubAccount(
            login = login,
            displayName = name,
            avatarUrl = avatar,
            scopes = scopes
        )
    }

    fun clearSession() {
        prefs.edit().clear().apply()
        runCatching {
            val ks = KeyStore.getInstance(ANDROID_KEYSTORE).apply { load(null) }
            if (ks.containsAlias(KEY_ALIAS)) {
                ks.deleteEntry(KEY_ALIAS)
            }
        }
    }

    private fun getOrCreateKey(): SecretKey {
        val ks = KeyStore.getInstance(ANDROID_KEYSTORE).apply { load(null) }
        val existing = ks.getEntry(KEY_ALIAS, null) as? KeyStore.SecretKeyEntry
        if (existing != null) return existing.secretKey

        val generator = KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, ANDROID_KEYSTORE)
        val spec = KeyGenParameterSpec.Builder(
            KEY_ALIAS,
            KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT
        )
            .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
            .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
            .setKeySize(256)
            .build()
        generator.init(spec)
        return generator.generateKey()
    }

    private fun encrypt(plainText: String): EncryptedPayload {
        val cipher = Cipher.getInstance(TRANSFORMATION)
        cipher.init(Cipher.ENCRYPT_MODE, getOrCreateKey())
        val cipherBytes = cipher.doFinal(plainText.toByteArray(Charsets.UTF_8))
        return EncryptedPayload(
            cipherTextB64 = Base64.encodeToString(cipherBytes, Base64.NO_WRAP),
            ivB64 = Base64.encodeToString(cipher.iv, Base64.NO_WRAP)
        )
    }

    private fun decrypt(cipherB64: String, ivB64: String): String {
        val cipher = Cipher.getInstance(TRANSFORMATION)
        val spec = GCMParameterSpec(GCM_TAG_BITS, Base64.decode(ivB64, Base64.NO_WRAP))
        cipher.init(Cipher.DECRYPT_MODE, getOrCreateKey(), spec)
        val plainBytes = cipher.doFinal(Base64.decode(cipherB64, Base64.NO_WRAP))
        return String(plainBytes, Charsets.UTF_8)
    }

    private data class EncryptedPayload(val cipherTextB64: String, val ivB64: String)

    companion object {
        private const val PREFS_NAME = "apkforge_secure_prefs"
        private const val ANDROID_KEYSTORE = "AndroidKeyStore"
        private const val KEY_ALIAS = "apkforge_github_token_key"
        private const val TRANSFORMATION = "AES/GCM/NoPadding"
        private const val GCM_TAG_BITS = 128

        private const val KEY_TOKEN_CIPHER = "token_cipher"
        private const val KEY_TOKEN_IV = "token_iv"
        private const val KEY_USER_LOGIN = "user_login"
        private const val KEY_USER_NAME = "user_name"
        private const val KEY_USER_AVATAR = "user_avatar"
        private const val KEY_USER_SCOPES = "user_scopes"
    }
}
