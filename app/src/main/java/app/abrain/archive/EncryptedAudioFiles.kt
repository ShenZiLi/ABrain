package app.abrain.archive

import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.AtomicFile
import java.io.File
import java.io.FileOutputStream
import java.io.IOException
import java.nio.ByteBuffer
import java.nio.file.Files
import java.nio.file.StandardCopyOption.ATOMIC_MOVE
import java.security.KeyStore
import java.security.SecureRandom
import java.util.UUID
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec
import javax.crypto.spec.SecretKeySpec

private const val IV_BYTES = 12
private const val TAG_BITS = 128
private const val CIPHER = "AES/GCM/NoPadding"

internal class ArchiveKeys(directory: File) {
    private val keyStore = KeyStore.getInstance("AndroidKeyStore").apply { load(null) }
    private val alias = "abrain.archive.wrap.v1"
    private val wrappingKey = (keyStore.getKey(alias, null) as? SecretKey)
        ?: KeyGenerator.getInstance("AES", "AndroidKeyStore").run {
            init(
                KeyGenParameterSpec.Builder(alias, KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT)
                    .setKeySize(256)
                    .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
                    .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
                    .build(),
            )
            generateKey()
        }

    val database = loadOrCreate(directory, "database")
    val audio = SecretKeySpec(loadOrCreate(directory, "audio"), "AES")

    private fun loadOrCreate(directory: File, name: String): ByteArray {
        val atomic = AtomicFile(File(directory, "$name.key"))
        if (atomic.baseFile.exists()) {
            val wrapped = atomic.readFully()
            return decrypt(wrappingKey, wrapped, name.toByteArray())
        }
        val key = ByteArray(32).also(SecureRandom()::nextBytes)
        val output = atomic.startWrite()
        try {
            output.write(encrypt(wrappingKey, key, name.toByteArray()))
            atomic.finishWrite(output)
        } catch (failure: Exception) {
            atomic.failWrite(output)
            throw failure
        }
        return key
    }
}

internal class EncryptedAudioFiles(private val directory: File, private val key: SecretKey) {
    private val headerBytes = 36
    private val version = 1

    fun seal(segment: Segment, pcm: ByteArray) {
        require(pcm.size == segment.frames * 2)
        val id = UUID.fromString(segment.sessionId)
        val header = ByteBuffer.allocate(headerBytes + pcm.size)
            .putInt(version).putLong(id.mostSignificantBits).putLong(id.leastSignificantBits)
            .putInt(segment.sequence).putLong(segment.startMs).putInt(segment.frames).put(pcm).array()
        val target = path(segment)
        val staging = File(directory, "${target.name}.part")
        FileOutputStream(staging).use {
            it.write(encrypt(key, header, target.name.toByteArray(Charsets.UTF_8)))
            it.fd.sync()
        }
        Files.move(staging.toPath(), target.toPath(), ATOMIC_MOVE)
    }

    fun read(segment: Segment): ByteArray {
        val (header, pcm) = read(path(segment))
        if (header != segment) throw IOException("片段索引与文件不一致")
        return pcm
    }

    fun recover(known: (String) -> Set<Int>, attach: (Segment) -> Unit) {
        val indexed = mutableMapOf<String, Set<Int>>()
        for (file in directory.listFiles().orEmpty()) {
            if (file.extension == "part") {
                file.delete()
                continue
            }
            if (file.extension != "pcm") continue
            val id = file.nameWithoutExtension.substringBeforeLast('_')
            val sequence = file.nameWithoutExtension.substringAfterLast('_').toIntOrNull() ?: continue
            if (sequence in indexed.getOrPut(id) { known(id) }) continue
            val segment = runCatching { read(file).first }.getOrNull() ?: continue
            if (file.name == path(segment).name) attach(segment)
        }
    }

    private fun path(segment: Segment) = File(directory, "${segment.sessionId}_${segment.sequence}.pcm")

    private fun read(file: File): Pair<Segment, ByteArray> {
        val overhead = headerBytes + IV_BYTES + TAG_BITS / 8
        if (file.length() !in (overhead + 2).toLong()..(overhead + 160_000L)) {
            throw IOException("文件长度无效")
        }
        val bytes = file.readBytes()
        val plaintext = decrypt(key, bytes, file.name.toByteArray(Charsets.UTF_8))
        val fields = ByteBuffer.wrap(plaintext)
        if (fields.int != version) throw IOException("无法识别片段版本")
        val id = UUID(fields.long, fields.long).toString()
        val segment = Segment(id, fields.int, fields.long, fields.int)
        if (segment.sequence < 0 || segment.startMs < 0 || segment.frames !in 1..80_000 ||
            bytes.size != overhead + segment.frames * 2
        ) throw IOException("片段长度或时间无效")
        return segment to plaintext.copyOfRange(headerBytes, plaintext.size)
    }
}

private fun encrypt(key: SecretKey, bytes: ByteArray, associated: ByteArray): ByteArray {
    val cipher = Cipher.getInstance(CIPHER)
    cipher.init(Cipher.ENCRYPT_MODE, key)
    cipher.updateAAD(associated)
    return cipher.iv + cipher.doFinal(bytes)
}

private fun decrypt(key: SecretKey, bytes: ByteArray, associated: ByteArray): ByteArray {
    val cipher = Cipher.getInstance(CIPHER)
    cipher.init(Cipher.DECRYPT_MODE, key, GCMParameterSpec(TAG_BITS, bytes, 0, IV_BYTES))
    cipher.updateAAD(associated)
    return cipher.doFinal(bytes, IV_BYTES, bytes.size - IV_BYTES)
}
