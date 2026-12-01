package com.hospitality.staff.data

import android.content.Context
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.Base64
import io.github.jan.supabase.auth.SessionManager
import io.github.jan.supabase.auth.user.UserSession
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import java.security.KeyStore
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec

/** Refresh tokens are encrypted by the device keystore; guest records stay in memory. */
@android.annotation.SuppressLint("ApplySharedPref") // Atomic persistence on Dispatchers.IO, never the UI thread.
class SecureSessionManager(context: Context) : SessionManager {
    private val prefs = context.getSharedPreferences("hospitality_secure_session", Context.MODE_PRIVATE)
    private val alias = "hospitality.auth.v1"
    private val codec = Json { ignoreUnknownKeys = true; encodeDefaults = true }
    private fun key(): SecretKey {
        val store = KeyStore.getInstance("AndroidKeyStore").apply { load(null) }
        return (store.getKey(alias, null) as? SecretKey) ?: KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, "AndroidKeyStore").apply {
            init(KeyGenParameterSpec.Builder(alias, KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT)
                .setBlockModes(KeyProperties.BLOCK_MODE_GCM).setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE).build())
        }.generateKey()
    }
    override suspend fun saveSession(session: UserSession) = withContext(Dispatchers.IO) {
        val cipher = Cipher.getInstance("AES/GCM/NoPadding").apply { init(Cipher.ENCRYPT_MODE, key()) }
        val encrypted = cipher.doFinal(codec.encodeToString(session).toByteArray(Charsets.UTF_8))
        check(prefs.edit().putString("iv", Base64.encodeToString(cipher.iv, Base64.NO_WRAP)).putString("ciphertext", Base64.encodeToString(encrypted, Base64.NO_WRAP)).commit()) { "Could not store your session securely." }
    }
    override suspend fun loadSession(): UserSession? = withContext(Dispatchers.IO) {
        runCatching {
            val iv = prefs.getString("iv", null) ?: return@withContext null
            val encrypted = prefs.getString("ciphertext", null) ?: return@withContext null
            val cipher = Cipher.getInstance("AES/GCM/NoPadding").apply { init(Cipher.DECRYPT_MODE, key(), GCMParameterSpec(128, Base64.decode(iv, Base64.NO_WRAP))) }
            codec.decodeFromString<UserSession>(cipher.doFinal(Base64.decode(encrypted, Base64.NO_WRAP)).toString(Charsets.UTF_8))
        }.getOrElse { prefs.edit().clear().commit(); null }
    }
    override suspend fun deleteSession() = withContext(Dispatchers.IO) { prefs.edit().clear().commit(); Unit }
}
