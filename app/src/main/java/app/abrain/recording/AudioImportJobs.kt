package app.abrain.recording

import android.content.Context
import android.media.MediaCodec
import android.media.MediaExtractor
import android.media.MediaFormat
import android.net.Uri
import android.os.Handler
import android.os.HandlerThread
import app.abrain.archive.*
import app.abrain.voice.BailianSettingsStore
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import java.nio.ByteOrder
import java.util.UUID

internal data class AudioImportState(val busy: Boolean = false, val message: String = "", val sessionId: String? = null)

internal object AudioImportJobs {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val mutableState = MutableStateFlow(AudioImportState())
    val state = mutableState.asStateFlow()

    @Synchronized fun start(context: Context, uri: Uri, name: String, format: String) {
        if (mutableState.value.busy) return
        mutableState.value = AudioImportState(true, "正在读取音频…")
        val app = context.applicationContext
        scope.launch {
            val archive = ArchiveRepository.get(app)
            val id = UUID.randomUUID().toString()
            val thread = HandlerThread("ABrain imported audio").apply { start() }
            val callback = Handler(thread.looper)
            var recognition: ListeningRecognition? = null
            var created = false
            try {
                require(format in listOf("pcm", "wav", "mp3", "opus", "speex", "aac", "amr"))
                val settingsStore = BailianSettingsStore(app)
                val credentials = settingsStore.load()
                check(credentials.configured) { "请先配置百炼连接。" }
                check(RecordingService.state.value.id == null) { "请先结束当前倾听，再导入音频。" }
                validateAudio(app, uri, format)
                archive.start(id, "listening_import")
                created = true
                archive.save(ImportedAudio(id, name, format))
                app.contentResolver.openInputStream(uri)!!.use { archive.saveSource(id, it) }
                mutableState.value = AudioImportState(true, "正在用 Message 识别音频…", id)
                recognition = ListeningRecognition(id, credentials, callback,
                    onLine = { archive.save(it) },
                    onDraft = {},
                    onStatus = { if (it != null) mutableState.value = AudioImportState(true, it, id) },
                    options = settingsStore.loadRecognition(), format = format, imported = true,
                    onTask = { archive.save(it) })
                archive.openSource(id).use { input ->
                    val buffer = ByteArray(3200)
                    while (true) {
                        currentCoroutineContext().ensureActive()
                        val size = input.read(buffer)
                        if (size < 0) break
                        recognition.sendImported(buffer.copyOf(size))
                    }
                }
                val finished = CompletableDeferred<Unit>()
                recognition.finish { finished.complete(Unit) }
                withTimeout(6_000) { finished.await() }
                check(recognition.terminalError == null) { recognition.terminalError.orEmpty() }
                val decode = runCatching { decodeForPlayback(app, uri, format, id, archive) }
                if (decode.isSuccess) archive.save(ImportedAudio(id, name, format, true))
                archive.state(id, "complete")
                ListeningSummaryJobs.request(app, id)
                mutableState.value = AudioImportState(false,
                    if (decode.isSuccess) "音频识别完成，可查看原文和回听。" else "识别完成。手机暂不能解码此格式，可导出原音频回听。", id)
            } catch (failure: Exception) {
                if (created) runCatching { archive.state(id, "interrupted", failure.message) }
                mutableState.value = AudioImportState(false, failure.message ?: "音频导入失败。", if (created) id else null)
            } finally {
                recognition?.cancel()
                thread.quitSafely()
            }
        }
    }

    private fun validateAudio(context: Context, uri: Uri, format: String) {
        if (format == "pcm" || format == "speex") return
        val extractor = MediaExtractor()
        try {
            extractor.setDataSource(context, uri, null)
            val track = (0 until extractor.trackCount).map { extractor.getTrackFormat(it) }
                .firstOrNull { it.getString(MediaFormat.KEY_MIME)?.startsWith("audio/") == true }
                ?: error("文件没有可识别的音轨。")
            require(track.getInteger(MediaFormat.KEY_SAMPLE_RATE) == 16000 &&
                track.getInteger(MediaFormat.KEY_CHANNEL_COUNT) == 1) { "Message 文件识别需要 16 kHz 单声道音频，请转换后导入。" }
        } finally { extractor.release() }
    }

    private fun decodeForPlayback(context: Context, uri: Uri, format: String, id: String, archive: ArchiveRepository) {
        val recording = RecordingSession { archive.seal(Segment(id, it.sequence, it.startMs, it.frames), it.bytes) }
        recording.resume(0)
        if (format == "pcm") {
            archive.openSource(id).use { input ->
                val buffer = ByteArray(3200)
                while (true) {
                    val count = input.readNBytes(buffer, 0, buffer.size)
                    if (count == 0) break
                    require(count % 2 == 0) { "PCM 数据不完整。" }
                    val samples = ShortArray(count / 2)
                    java.nio.ByteBuffer.wrap(buffer, 0, count).order(ByteOrder.LITTLE_ENDIAN).asShortBuffer().get(samples)
                    recording.append(samples, samples.size)
                }
            }
            recording.finish()
            return
        }
        val extractor = MediaExtractor()
        var decoder: MediaCodec? = null
        try {
            extractor.setDataSource(context, uri, null)
            val index = (0 until extractor.trackCount).first { extractor.getTrackFormat(it).getString(MediaFormat.KEY_MIME)!!.startsWith("audio/") }
            val track = extractor.getTrackFormat(index)
            extractor.selectTrack(index)
            decoder = MediaCodec.createDecoderByType(track.getString(MediaFormat.KEY_MIME)!!)
            decoder.configure(track, null, null, 0)
            decoder.start()
            var inputDone = false
            var outputDone = false
            var idle = 0
            val info = MediaCodec.BufferInfo()
            while (!outputDone) {
                if (!inputDone) {
                    val inputIndex = decoder.dequeueInputBuffer(10_000)
                    if (inputIndex >= 0) {
                        val buffer = decoder.getInputBuffer(inputIndex)!!
                        val count = extractor.readSampleData(buffer, 0)
                        if (count < 0) {
                            decoder.queueInputBuffer(inputIndex, 0, 0, 0, MediaCodec.BUFFER_FLAG_END_OF_STREAM)
                            inputDone = true
                        } else {
                            decoder.queueInputBuffer(inputIndex, 0, count, extractor.sampleTime, 0)
                            extractor.advance()
                        }
                    }
                }
                val outputIndex = decoder.dequeueOutputBuffer(info, 10_000)
                if (outputIndex >= 0) {
                    idle = 0
                    val buffer = decoder.getOutputBuffer(outputIndex)!!
                    buffer.position(info.offset)
                    buffer.limit(info.offset + info.size)
                    val samples = ShortArray(info.size / 2)
                    buffer.order(ByteOrder.LITTLE_ENDIAN).asShortBuffer().get(samples)
                    recording.append(samples, samples.size)
                    decoder.releaseOutputBuffer(outputIndex, false)
                    outputDone = info.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM != 0
                } else if (outputIndex == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED) {
                    val output = decoder.outputFormat
                    require(output.getInteger(MediaFormat.KEY_SAMPLE_RATE) == 16000 && output.getInteger(MediaFormat.KEY_CHANNEL_COUNT) == 1)
                    require(output.getInteger(MediaFormat.KEY_PCM_ENCODING, android.media.AudioFormat.ENCODING_PCM_16BIT) == android.media.AudioFormat.ENCODING_PCM_16BIT)
                } else {
                    idle++
                    check(idle < 1000) { "手机音频解码超时。" }
                }
            }
            recording.finish()
        } finally { runCatching { decoder?.stop() }; decoder?.release(); extractor.release() }
    }
}
