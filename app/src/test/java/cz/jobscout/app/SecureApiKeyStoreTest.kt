package cz.jobscout.app

import cz.jobscout.app.domain.ai.cloud.CloudAiProvider
import cz.jobscout.app.domain.ai.cloud.JvmAesGcmCipher
import cz.jobscout.app.domain.ai.cloud.KeyValueStore
import cz.jobscout.app.domain.ai.cloud.SecureApiKeyStore
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import javax.crypto.KeyGenerator

class SecureApiKeyStoreTest {

    private class InMemoryKv : KeyValueStore {
        val map = mutableMapOf<String, String>()
        override fun getString(key: String): String? = map[key]
        override fun putString(key: String, value: String) { map[key] = value }
        override fun remove(key: String) { map.remove(key) }
    }

    private fun newStore(): Pair<SecureApiKeyStore, InMemoryKv> {
        val keyGen = KeyGenerator.getInstance("AES").apply { init(256) }
        val kv = InMemoryKv()
        return SecureApiKeyStore(kv, JvmAesGcmCipher(keyGen.generateKey())) to kv
    }

    @Test
    fun encryptDecryptRoundtripAndRandomIvPerSave() {
        val (store, kv) = newStore()
        val raw = "sk-ant-api03-abcdefghijklmnop1234"
        store.saveKey(CloudAiProvider.CLAUDE, raw)
        assertTrue(store.hasKey(CloudAiProvider.CLAUDE))
        assertEquals(raw, store.getKey(CloudAiProvider.CLAUDE))

        val enc1 = kv.map["enc_api_key_claude"]!!
        assertFalse(enc1.contains("abcdefgh"))
        assertFalse(enc1.contains("1234"))

        store.saveKey(CloudAiProvider.CLAUDE, raw)
        val enc2 = kv.map["enc_api_key_claude"]!!
        assertNotEquals(enc1, enc2)
        assertEquals(raw, store.getKey(CloudAiProvider.CLAUDE))
    }

    @Test
    fun maskingCoversAllFourProvidersAndShortKeys() {
        assertEquals("sk-ant-••••1234", SecureApiKeyStore.maskApiKey("sk-ant-api03-xyz9991234"))
        assertEquals("AIza••••90ab", SecureApiKeyStore.maskApiKey("AIzaSyDummyKeyValue90ab"))
        assertEquals("sk-proj-••••5678", SecureApiKeyStore.maskApiKey("sk-proj-something5678"))
        assertEquals("xai-••••4321", SecureApiKeyStore.maskApiKey("xai-grok-secret-4321"))
        assertEquals("••••ab", SecureApiKeyStore.maskApiKey("1234ab"))
        assertEquals("", SecureApiKeyStore.maskApiKey("   "))
    }

    @Test
    fun deleteAndBlankSaveClearEntriesAndTamperedCiphertextFailsClosed() {
        val (store, kv) = newStore()
        store.saveKey(CloudAiProvider.GEMINI, "AIzaTestKey9999")
        store.saveKey(CloudAiProvider.GROK, "xai-TestKey4321")
        assertEquals(listOf(CloudAiProvider.GEMINI, CloudAiProvider.GROK), store.configuredProviders())
        assertEquals("xai-••••4321", store.getMaskedKey(CloudAiProvider.GROK))

        store.deleteKey(CloudAiProvider.GEMINI)
        assertFalse(store.hasKey(CloudAiProvider.GEMINI))
        assertNull(store.getKey(CloudAiProvider.GEMINI))

        store.saveKey(CloudAiProvider.GROK, "   ")
        assertFalse(store.hasKey(CloudAiProvider.GROK))

        store.saveKey(CloudAiProvider.OPENAI, "sk-valid-key-9876")
        kv.map["enc_api_key_openai"] = "AAAA:BBBB"
        assertNull(store.getKey(CloudAiProvider.OPENAI))
        assertFalse(store.hasKey(CloudAiProvider.OPENAI))
    }
}
