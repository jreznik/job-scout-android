package cz.jobscout.app.server

import android.content.Context
import cz.jobscout.app.domain.ai.cloud.AndroidKeystoreAesGcmCipher
import cz.jobscout.app.domain.ai.cloud.KeyCipher
import cz.jobscout.app.domain.ai.cloud.KeyValueStore
import cz.jobscout.app.domain.ai.cloud.SharedPrefsKeyValueStore
import java.nio.charset.StandardCharsets
import java.security.MessageDigest
import java.security.SecureRandom
import java.util.Base64

/**
 * Encrypted storage for the local MCP server Bearer token.
 *
 * Uses AES-256-GCM backed by Android Keystore on-device (and an injectable [KeyCipher] +
 * [KeyValueStore] for pure-JVM unit tests). Tokens are 32 cryptographically random bytes encoded
 * as URL-safe Base64 without padding.
 */
class McpTokenStore(
    private val store: KeyValueStore,
    private val cipher: KeyCipher,
    private val random: SecureRandom = SecureRandom()
) {
    fun getToken(): String? {
        val raw = store.getString(KEY_ENC_TOKEN) ?: return null
        val parts = raw.split(':', limit = 2)
        if (parts.size != 2) return null
        return runCatching {
            val iv = Base64.getDecoder().decode(parts[0])
            val ct = Base64.getDecoder().decode(parts[1])
            String(cipher.decrypt(iv, ct), StandardCharsets.UTF_8)
                .trim()
                .takeIf { it.isNotEmpty() }
        }.getOrNull()
    }

    fun getOrCreateToken(): String = getToken() ?: rotateToken()

    fun rotateToken(): String {
        val fresh = generateToken(random)
        saveToken(fresh)
        return fresh
    }

    fun saveToken(rawToken: String) {
        val clean = rawToken.trim()
        require(clean.isNotEmpty()) { "MCP token must not be blank" }
        val (iv, ct) = cipher.encrypt(clean.toByteArray(StandardCharsets.UTF_8))
        val encoded = Base64.getEncoder().encodeToString(iv) + ":" + Base64.getEncoder().encodeToString(ct)
        store.putString(KEY_ENC_TOKEN, encoded)
    }

    fun deleteToken() {
        store.remove(KEY_ENC_TOKEN)
    }

    companion object {
        private const val PREFS_NAME = "jobscout_secure_mcp_token"
        private const val KEY_ALIAS = "jobscout_mcp_bearer_token_v1"
        private const val KEY_ENC_TOKEN = "enc_mcp_bearer_token"
        private const val TOKEN_BYTES = 32

        fun createAndroid(context: Context): McpTokenStore {
            val prefs = context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            return McpTokenStore(
                store = SharedPrefsKeyValueStore(prefs),
                cipher = AndroidKeystoreAesGcmCipher(alias = KEY_ALIAS)
            )
        }

        fun generateToken(random: SecureRandom = SecureRandom()): String {
            val bytes = ByteArray(TOKEN_BYTES)
            random.nextBytes(bytes)
            return Base64.getUrlEncoder().withoutPadding().encodeToString(bytes)
        }

        fun maskToken(token: String): String {
            val clean = token.trim()
            if (clean.isEmpty()) return ""
            if (clean.length <= 10) return "••••" + clean.takeLast(minOf(2, clean.length))
            return clean.take(6) + "••••" + clean.takeLast(4)
        }

        fun constantTimeEquals(provided: String?, expected: String?): Boolean {
            if (provided.isNullOrBlank() || expected.isNullOrBlank()) return false
            val a = provided.toByteArray(StandardCharsets.UTF_8)
            val b = expected.toByteArray(StandardCharsets.UTF_8)
            return MessageDigest.isEqual(a, b)
        }
    }
}
