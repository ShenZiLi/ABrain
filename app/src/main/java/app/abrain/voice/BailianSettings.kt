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

internal const val BAILIAN_VOICE_MODEL = "qwen3.8-omni-flash-realtime"
internal const val BAILIAN_MEMORY_MODEL = "qwen3.8-flash"

private val keyPattern = Regex("[A-Za-z0-9_-]{16,256}")

internal fun validBailianKey(key: String): Boolean =
    (key.startsWith("sk-") || key.startsWith("st-")) && key.matches(keyPattern)

internal fun validBailianWorkspace(workspace: String): Boolean =
    workspace.matches(Regex("[A-Za-z0-9](?:[A-Za-z0-9-]{0,61}[A-Za-z0-9])?"))

internal class BailianSettings(val enabled: Boolean = true, val apiKey: String = "", val workspace: String = "") {
    val configured get() = enabled && validBailianKey(apiKey) && validBailianWorkspace(workspace)

    val host: String
        get() {
            require(validBailianWorkspace(workspace)) { "请输入有效的百炼业务空间 ID。" }
            return "$workspace.cn-beijing.maas.aliyuncs.com"
        }
}

internal class BailianSettingsStore(context: Context) {
    private val recognitionFile = AtomicFile(File(context.noBackupFilesDir, "message-options.v1"))
    @Synchronized
    fun loadRecognition(): app.abrain.recording.MessageOptions = try {
        val bytes = recognitionFile.readFully()
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.DECRYPT_MODE, deviceKey(), GCMParameterSpec(128, bytes.copyOfRange(0, 12)))
        app.abrain.recording.MessageOptions.from(JSONObject(cipher.doFinal(bytes, 12, bytes.size - 12).decodeToString()))
    } catch (_: FileNotFoundException) { app.abrain.recording.MessageOptions() }

    @Synchronized
    fun saveRecognition(options: app.abrain.recording.MessageOptions) {
        options.validate()
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.ENCRYPT_MODE, deviceKey())
        val bytes = cipher.iv + cipher.doFinal(options.json().toString().encodeToByteArray())
        val stream = recognitionFile.startWrite()
        try { stream.write(bytes); recognitionFile.finishWrite(stream) }
        catch (failure: Exception) { recognitionFile.failWrite(stream); throw failure }
    }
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
            BailianSettings(data.getBoolean("enabled"), data.getString("key"), data.optString("workspace"))
        } catch (_: FileNotFoundException) {
            null
        }
        if (!BuildConfig.DEBUG || !bootstrap.isFile) return saved ?: BailianSettings()
        try {
            val previous = saved ?: BailianSettings()
            if (bootstrap.length() > 512) return previous
            val content = bootstrap.readText().trim()
            val provisioned = runCatching { JSONObject(content) }.getOrNull()
            val key = saved?.apiKey ?: (provisioned?.optString("key") ?: content)
                .takeIf(::validBailianKey).orEmpty()
            val workspace = previous.workspace.ifEmpty {
                provisioned?.optString("workspace")?.takeIf(::validBailianWorkspace).orEmpty()
            }
            if (key == previous.apiKey && workspace == previous.workspace) return previous
            return BailianSettings(previous.enabled, key, workspace).also(::save)
        } finally {
            bootstrap.delete()
        }
    }

    @Synchronized
    fun save(settings: BailianSettings) {
        require(settings.apiKey.isEmpty() || validBailianKey(settings.apiKey))
        require(settings.workspace.isEmpty() || validBailianWorkspace(settings.workspace))
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.ENCRYPT_MODE, deviceKey())
        val json = JSONObject().put("enabled", settings.enabled).put("key", settings.apiKey)
            .put("workspace", settings.workspace)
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
