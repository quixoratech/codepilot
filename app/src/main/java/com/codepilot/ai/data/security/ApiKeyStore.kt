package com.codepilot.ai.data.security

import android.content.Context
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.put
import java.io.File
import java.security.KeyStore
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec

/**
 * API-key storage for Phase 2 providers.
 *
 * Keys live in a single AES-GCM-encrypted file (`codepilot_keys.enc`) whose
 * key is held by the Android Keystore (`codepilot_api_keys_v1`) — the key
 * material itself never enters app storage. The plaintext JSON map is only
 * ever in memory. If the platform Keystore is unavailable (some emulators),
 * keys fall back to process memory only and are lost on process death; the
 * UI still never displays a stored key.
 *
 * Nothing here is ever logged, put in Room/DataStore, or sent anywhere except
 * as the Authorization header to the user's own configured provider endpoint.
 */
class ApiKeyStore(context: Context) {

    private val appContext = context.applicationContext
    private val file: File = File(appContext.filesDir, FILE_NAME)
    private val memoryFallback = mutableMapOf<String, String>()
    private var useEncryption: Boolean = true
    private val lock = Any()

    fun get(profileId: String): String? = synchronized(lock) {
        currentMapLocked()[profileId]?.takeIf { it.isNotBlank() }
    }

    fun has(profileId: String): Boolean = get(profileId) != null

    fun put(profileId: String, apiKey: String) {
        synchronized(lock) {
            val map = currentMapLocked()
            if (apiKey.isBlank()) map.remove(profileId) else map[profileId] = apiKey.trim()
            persistLocked(map)
        }
    }

    fun remove(profileId: String) {
        synchronized(lock) {
            val map = currentMapLocked()
            map.remove(profileId)
            persistLocked(map)
        }
    }

    // Phase 4 perf: decrypted map is cached in memory (process-lifetime)
    // instead of re-reading + decrypting the file on every get(); the cache
    // is replaced on every persist and dropped when encryption degrades.
    private var cachedMap: MutableMap<String, String>? = null

    private fun currentMapLocked(): MutableMap<String, String> {
        cachedMap?.let { return it }
        if (!useEncryption) {
            cachedMap = memoryFallback
            return memoryFallback
        }
        if (!file.isFile || file.length() == 0L) {
            val empty = mutableMapOf<String, String>()
            cachedMap = empty
            return empty
        }
        return try {
            val plaintext = decryptLocked(file.readBytes())
            val element = Json.parseToJsonElement(plaintext.decodeToString(Charsets.UTF_8)) as? JsonObject
            val map = mutableMapOf<String, String>()
            element?.forEach { (key, value) ->
                (value as? JsonPrimitive)?.contentOrNull?.let { map[key] = it }
            }
            cachedMap = map
            map
        } catch (_: Exception) {
            // Corrupt/undecryptable store (e.g. key invalidated after a lock-screen
            // reset): degrade to memory-only rather than crashing; stored keys are
            // treated as absent and the user can re-enter them.
            useEncryption = false
            memoryFallback.clear()
            memoryFallback
        }
    }

    private fun persistLocked(map: Map<String, String>) {
        if (!useEncryption) {
            memoryFallback.clear()
            memoryFallback.putAll(map)
            cachedMap = memoryFallback
            return
        }
        try {
            val json = buildJsonObject {
                map.forEach { (key, value) -> put(key, JsonPrimitive(value)) }
            }.toString()
            val encrypted = encryptLocked(json.encodeToByteArray())
            val tmp = File(appContext.filesDir, "$FILE_NAME.tmp")
            tmp.writeBytes(encrypted)
            if (!tmp.renameTo(file)) {
                file.writeBytes(encrypted)
                tmp.delete()
            }
            cachedMap = map.toMutableMap()
        } catch (_: Exception) {
            useEncryption = false
            memoryFallback.clear()
            memoryFallback.putAll(map)
            cachedMap = memoryFallback
        }
    }

    private fun encryptLocked(plaintext: ByteArray): ByteArray {
        val key = keyOrNull() ?: throw IllegalStateException("Keystore unavailable")
        val cipher = Cipher.getInstance(TRANSFORMATION)
        cipher.init(Cipher.ENCRYPT_MODE, key)
        return cipher.iv + cipher.doFinal(plaintext)
    }

    private fun decryptLocked(bytes: ByteArray): ByteArray {
        require(bytes.size > IV_LENGTH) { "Encrypted key store is truncated" }
        val key = keyOrNull() ?: throw IllegalStateException("Keystore unavailable")
        val cipher = Cipher.getInstance(TRANSFORMATION)
        cipher.init(Cipher.DECRYPT_MODE, key, GCMParameterSpec(TAG_BITS, bytes.copyOfRange(0, IV_LENGTH)))
        return cipher.doFinal(bytes.copyOfRange(IV_LENGTH, bytes.size))
    }

    private var cachedKey: SecretKey? = null
    private var keyFailed = false

    private fun keyOrNull(): SecretKey? {
        cachedKey?.let { return it }
        if (keyFailed) return null
        return try {
            val keyStore = KeyStore.getInstance(ANDROID_KEYSTORE)
            keyStore.load(null)
            val existing = keyStore.getKey(KEY_ALIAS, null) as? SecretKey
            if (existing != null) {
                cachedKey = existing
                existing
            } else {
                val generator = KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, ANDROID_KEYSTORE)
                generator.init(
                    KeyGenParameterSpec.Builder(
                        KEY_ALIAS,
                        KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT
                    )
                        .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
                        .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
                        .setKeySize(256)
                        .build()
                )
                generator.generateKey().also { cachedKey = it }
            }
        } catch (_: Exception) {
            keyFailed = true
            useEncryption = false
            null
        }
    }

    private companion object {
        const val FILE_NAME = "codepilot_keys.enc"
        const val KEY_ALIAS = "codepilot_api_keys_v1"
        const val ANDROID_KEYSTORE = "AndroidKeyStore"
        const val TRANSFORMATION = "AES/GCM/NoPadding"
        const val IV_LENGTH = 12
        const val TAG_BITS = 128
    }
}
