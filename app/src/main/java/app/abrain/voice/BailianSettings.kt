package app.abrain.voice

import android.content.Context
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.AtomicFile
import app.abrain.BuildConfig
import java.io.File
import java.io.FileNotFoundException
import java.security.KeyStore
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec
import org.json.JSONObject

internal enum class BailianModel(val title: String, val id: String) {
    FLASH("Qwen 3.5 Omni Flash", "qwen3.5-omni-flash-realtime"),
    PLUS("Qwen 3.5 Omni Plus", "qwen3.5-omni-plus-realtime");

    val endpoint get() = "wss://dashscope.aliyuncs.com/api-ws/v1/realtime?model=$id"
}

private val keyPattern = Regex("[A-Za-z0-9_-]{16,256}")

internal fun validBailianKey(key: String): Boolean =
    (key.startsWith("sk-") || key.startsWith("st-")) && key.matches(keyPattern)

internal class BailianSettings(val enabled: Boolean = false, val apiKey: String = "", val model: BailianModel? = null) {
    val configured get() = enabled && model != null && validBailianKey(apiKey)
}

internal class BailianSettingsStore(context: Context) {
    private val encrypted = AtomicFile(File(context.noBackupFilesDir, "model-service.v1"))
    private val bootstrap = File(context.filesDir, ".bailian-bootstrap")
    private val alias = "abrain.model-service.v1"

    @Synchronized
    fun load(): BailianSettings {
        val saved = try {
            val bytes = encrypted.readFully()
            val cipher = Cipher.getInstance("AES/GCM/NoPadding")
            cipher.init(Cipher.DECRYPT_MODE, deviceKey(), GCMParameterSpec(128, bytes.copyOfRange(0, 12)))
            val data = JSONObject(cipher.doFinal(bytes, 12, bytes.size - 12).decodeToString())
            val model = BailianModel.entries.find { it.id == data.optString("model") }
            BailianSettings(data.getBoolean("enabled"), data.getString("key"), model)
        } catch (_: FileNotFoundException) {
            null
        }
        if (!BuildConfig.DEBUG || !bootstrap.isFile) return saved ?: BailianSettings()
        try {
            if (saved != null || bootstrap.length() > 512) return saved ?: BailianSettings()
            val key = bootstrap.readText().trim()
            if (!validBailianKey(key)) return BailianSettings()
            return BailianSettings(apiKey = key).also(::save)
        } finally {
            bootstrap.delete()
        }
    }

    @Synchronized
    fun save(settings: BailianSettings) {
        require(settings.apiKey.isEmpty() || validBailianKey(settings.apiKey))
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.ENCRYPT_MODE, deviceKey())
        val json = JSONObject().put("enabled", settings.enabled).put("key", settings.apiKey)
            .put("model", settings.model?.id.orEmpty())
        val bytes = cipher.iv + cipher.doFinal(json.toString().encodeToByteArray())
        val stream = encrypted.startWrite()
        try {
            stream.write(bytes)
            encrypted.finishWrite(stream)
        } catch (failure: Exception) {
            encrypted.failWrite(stream)
            throw failure
        }
    }

    private fun deviceKey(): SecretKey {
        val store = KeyStore.getInstance("AndroidKeyStore").apply { load(null) }
        (store.getKey(alias, null) as? SecretKey)?.let { return it }
        return KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, "AndroidKeyStore").run {
            init(KeyGenParameterSpec.Builder(alias, KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT)
                .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
                .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
                .setKeySize(256)
                .build())
            generateKey()
        }
    }
}
