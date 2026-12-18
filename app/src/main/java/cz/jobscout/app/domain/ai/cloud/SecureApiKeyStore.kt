package cz.jobscout.app.domain.ai.cloud

import android.content.Context
import android.content.SharedPreferences
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import java.nio.charset.StandardCharsets
import java.security.KeyStore
import java.security.SecureRandom
import java.util.Base64
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec

interface KeyValueStore {
    fun getString(key: String): String?
    fun putString(key: String, value: String)
    fun remove(key: String)
}

interface KeyCipher {
    fun encrypt(plaintext: ByteArray): Pair<ByteArray, ByteArray>
    fun decrypt(iv: ByteArray, ciphertext: ByteArray): ByteArray
}

class SharedPrefsKeyValueStore(private val prefs: SharedPreferences) : KeyValueStore {
    override fun getString(key: String): String? = prefs.getString(key, null)
    override fun putString(key: String, value: String) {
        prefs.edit().putString(key, value).apply()
    }
    override fun remove(key: String) {
        prefs.edit().remove(key).apply()
    }
}

/**
 * AES-256-GCM cipher backed by Android Keystore. Generates a fresh 12-byte IV for every encryption.
 */
class AndroidKeystoreAesGcmCipher(
    private val alias: String = KEY_ALIAS
) : KeyCipher {
    companion object {
        private const val KEY_ALIAS = "jobscout_cloud_ai_api_keys_v1"
        private const val ANDROID_KEYSTORE = "AndroidKeyStore"
        private const val TRANSFORMATION = "AES/GCM/NoPadding"
        private const val TAG_LENGTH_BITS = 128
    }

    private fun getOrCreateKey(): SecretKey {
        val ks = KeyStore.getInstance(ANDROID_KEYSTORE).apply { load(null) }
        (ks.getKey(alias, null) as? SecretKey)?.let { return it }
        val keyGen = KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, ANDROID_KEYSTORE)
        val spec = KeyGenParameterSpec.Builder(
            alias,
            KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT
        )
            .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
            .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
            .setKeySize(256)
            .build()
        keyGen.init(spec)
        return keyGen.generateKey()
    }

    override fun encrypt(plaintext: ByteArray): Pair<ByteArray, ByteArray> {
        val cipher = Cipher.getInstance(TRANSFORMATION)
        cipher.init(Cipher.ENCRYPT_MODE, getOrCreateKey())
        val ciphertext = cipher.doFinal(plaintext)
        return cipher.iv to ciphertext
    }

    override fun decrypt(iv: ByteArray, ciphertext: ByteArray): ByteArray {
        val cipher = Cipher.getInstance(TRANSFORMATION)
        cipher.init(Cipher.DECRYPT_MODE, getOrCreateKey(), GCMParameterSpec(TAG_LENGTH_BITS, iv))
        return cipher.doFinal(ciphertext)
    }
}

/**
 * Pure-JVM AES-256-GCM cipher for unit testing (uses explicit random 12-byte IV per entry).
 */
class JvmAesGcmCipher(private val secretKey: SecretKey) : KeyCipher {
    private val rng = SecureRandom()

    override fun encrypt(plaintext: ByteArray): Pair<ByteArray, ByteArray> {
        val iv = ByteArray(12).also { rng.nextBytes(it) }
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.ENCRYPT_MODE, secretKey, GCMParameterSpec(128, iv))
        return iv to cipher.doFinal(plaintext)
    }

    override fun decrypt(iv: ByteArray, ciphertext: ByteArray): ByteArray {
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.DECRYPT_MODE, secretKey, GCMParameterSpec(128, iv))
        return cipher.doFinal(ciphertext)
    }
}

/**
 * Stores user-provided cloud AI API keys encrypted at rest (AES-256-GCM).
 * Keys are never logged or exposed in exceptions; UI only receives masked previews.
 */
class SecureApiKeyStore(
    private val store: KeyValueStore,
    private val cipher: KeyCipher
) {
    private val encoder = Base64.getEncoder()
    private val decoder = Base64.getDecoder()

    fun saveKey(provider: CloudAiProvider, rawKey: String) {
        val trimmed = rawKey.trim()
        if (trimmed.isEmpty()) {
            deleteKey(provider)
            return
        }
        val (iv, ciphertext) = cipher.encrypt(trimmed.toByteArray(StandardCharsets.UTF_8))
        val payload = encoder.encodeToString(iv) + ":" + encoder.encodeToString(ciphertext)
        store.putString(encKey(provider), payload)
        store.putString(maskKey(provider), maskApiKey(trimmed))
    }

    fun getKey(provider: CloudAiProvider): String? {
        val payload = store.getString(encKey(provider)) ?: return null
        val parts = payload.split(":")
        if (parts.size != 2) return null
        return try {
            val iv = decoder.decode(parts[0])
            val ct = decoder.decode(parts[1])
            val plain = cipher.decrypt(iv, ct)
            String(plain, StandardCharsets.UTF_8).takeIf { it.isNotBlank() }
        } catch (_: Throwable) {
            null
        }
    }

    fun hasKey(provider: CloudAiProvider): Boolean =
        !store.getString(encKey(provider)).isNullOrBlank() && getKey(provider) != null

    fun getMaskedKey(provider: CloudAiProvider): String? {
        if (!hasKey(provider)) return null
        return store.getString(maskKey(provider)) ?: getKey(provider)?.let(::maskApiKey)
    }

    fun deleteKey(provider: CloudAiProvider) {
        store.remove(encKey(provider))
        store.remove(maskKey(provider))
    }

    fun configuredProviders(): List<CloudAiProvider> =
        CloudAiProvider.entries.filter { hasKey(it) }

    fun snapshotMaskedKeys(): Map<CloudAiProvider, String> =
        CloudAiProvider.entries.mapNotNull { p -> getMaskedKey(p)?.let { p to it } }.toMap()

    private fun encKey(provider: CloudAiProvider): String = "enc_api_key_" + provider.id
    private fun maskKey(provider: CloudAiProvider): String = "mask_api_key_" + provider.id

    companion object {
        private const val PREFS_NAME = "jobscout_secure_api_keys"

        fun createAndroid(context: Context): SecureApiKeyStore {
            val prefs = context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            return SecureApiKeyStore(
                store = SharedPrefsKeyValueStore(prefs),
                cipher = AndroidKeystoreAesGcmCipher()
            )
        }

        fun maskApiKey(rawKey: String): String {
            val key = rawKey.trim()
            if (key.isEmpty()) return ""
            if (key.length <= 8) return "••••" + key.takeLast(minOf(2, key.length))
            val prefix = when {
                key.startsWith("sk-ant-") -> "sk-ant-"
                key.startsWith("sk-proj-") -> "sk-proj-"
                key.startsWith("sk-") -> "sk-"
                key.startsWith("AIza") -> "AIza"
                key.startsWith("xai-") -> "xai-"
                else -> key.take(4)
            }
            val suffix = key.takeLast(4)
            return "$prefix••••$suffix"
        }
    }
}
