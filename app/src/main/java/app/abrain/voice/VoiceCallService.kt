package app.abrain.voice

import android.app.Activity
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.ServiceInfo
import android.graphics.Bitmap
import android.graphics.SurfaceTexture
import android.graphics.PixelFormat
import android.hardware.display.DisplayManager
import android.hardware.display.VirtualDisplay
import android.media.ImageReader
import android.media.projection.MediaProjection
import android.media.projection.MediaProjectionManager
import android.os.Handler
import android.os.HandlerThread
import android.os.IBinder
import android.os.Looper
import android.os.SystemClock
import android.view.WindowManager
import app.abrain.MainActivity
import app.abrain.recording.RecordingService
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

internal enum class CallPictureSource { NONE, CAMERA, SCREEN }

internal data class CameraPreview(val width: Int, val height: Int, val rotation: Int, val front: Boolean)

internal data class CallPictureState(
    val source: CallPictureSource = CallPictureSource.NONE,
    val preview: CameraPreview? = null,
    val notice: String? = null,
    val torchAvailable: Boolean = false,
    val torchOn: Boolean = false,
)

internal class VoiceCallService : Service() {
    private val scope = CoroutineScope(Dispatchers.Main.immediate + SupervisorJob())
    private val main = Handler(Looper.getMainLooper())
    private val mediaThread = HandlerThread("ABrain call pictures")
    private lateinit var media: Handler
    private var currentCall: BailianCall? = null
    private var starting = false
    private var camera: CallCamera? = null
    private var projection: MediaProjection? = null
    private var projectionCallback: MediaProjection.Callback? = null
    private var virtualDisplay: VirtualDisplay? = null
    private var screenReader: ImageReader? = null
    private var frontCamera = false
    private var viewfinder: SurfaceTexture? = null
    @Volatile private var generation = 0L
    private val screenOff = object : BroadcastReceiver() {
        override fun onReceive(context: Context, intent: Intent) = hangUp()
    }

    override fun onCreate() {
        super.onCreate()
        active = this
        mediaThread.start()
        media = Handler(mediaThread.looper)
        registerReceiver(screenOff, IntentFilter(Intent.ACTION_SCREEN_OFF), RECEIVER_NOT_EXPORTED)
    }

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        when (intent?.action) {
            START -> startVoice()
            SHARE -> intent.getParcelableExtra(CONSENT, Intent::class.java)?.let(::startShare)
            STOP_SHARE -> stopShare()
            HANG_UP -> hangUp()
            else -> stopSelf()
        }
        return START_NOT_STICKY
    }

    private fun startVoice() {
        if (starting || currentCall?.state?.value?.ended == false) return
        if (!runCatching { showForeground(sharing = false) }.isSuccess) {
            startupError.value = "无法启动通话服务，请检查麦克风权限。"
            stopSelf()
            return
        }
        starting = true
        scope.launch {
            val settings = runCatching { withContext(Dispatchers.IO) { BailianSettingsStore(applicationContext).load() } }
                .getOrNull()
            starting = false
            if (settings?.configured != true || RecordingService.state.value.id != null) {
                startupError.value = "无法开始通话，请检查百炼设置或结束正在进行的录音。"
                stopSelf()
                return@launch
            }
            val call = BailianCall(this@VoiceCallService, settings)
            currentCall = call
            calls.value = call
            call.state.first { it.ended }
            closePictures()
            stopSelf()
        }
    }

    fun toggleCamera(rotation: Int) {
        if (pictures.value.source == CallPictureSource.CAMERA) closePictures()
        else openCamera(front = false, rotation)
    }

    fun flipCamera(rotation: Int) {
        if (pictures.value.source == CallPictureSource.CAMERA) openCamera(!frontCamera, rotation)
    }

    fun attachViewfinder(texture: SurfaceTexture, rotation: Int) {
        if (pictures.value.source != CallPictureSource.CAMERA || viewfinder === texture) return
        viewfinder = texture
        openCamera(frontCamera, rotation)
    }

    fun detachViewfinder(texture: SurfaceTexture) {
        if (viewfinder !== texture) return
        viewfinder = null
        if (pictures.value.source != CallPictureSource.CAMERA) return
        val previous = camera
        generation++
        camera = null
        pictures.value = CallPictureState(CallPictureSource.CAMERA)
        media.post { previous?.close() }
    }

    fun toggleTorch() {
        val capture = camera ?: return
        val token = generation
        media.post {
            runCatching { capture.toggleTorch() }.onSuccess { enabled ->
                main.post { if (generation == token) pictures.value = pictures.value.copy(torchOn = enabled) }
            }.onFailure {
                main.post { if (generation == token) pictures.value = pictures.value.copy(notice = "无法切换手电筒。") }
            }
        }
    }

    private fun openCamera(front: Boolean, rotation: Int) {
        val call = currentCall ?: return
        if (call.state.value.ended || !call.state.value.live) return
        val wasSharing = pictures.value.source == CallPictureSource.SCREEN
        val texture = viewfinder
        closePictures()
        if (wasSharing) showForeground(sharing = false)
        frontCamera = front
        val token = generation
        pictures.value = CallPictureState(CallPictureSource.CAMERA)
        if (texture == null) return
        viewfinder = texture
        val capture = CallCamera(this, media, onFrame = { jpeg ->
            call.sendPicture(jpeg) { generation == token }
        }, onViewfinder = { width, height, rotationDegrees, mirror ->
            main.post {
                if (generation == token) pictures.value = pictures.value.copy(
                    preview = CameraPreview(width, height, rotationDegrees, mirror),
                )
            }
        }, onTorchReady = { available ->
            main.post { if (generation == token) pictures.value = pictures.value.copy(torchAvailable = available) }
        }, onError = {
            main.post {
                if (generation == token) {
                    closePictures("摄像头不可用，语音通话仍在继续。")
                }
            }
        })
        camera = capture
        media.post {
            runCatching { capture.start(front, rotation, texture) }.onFailure {
                main.post {
                    if (generation == token) closePictures("摄像头不可用，语音通话仍在继续。")
                }
            }
        }
    }

    private fun startShare(consent: Intent) {
        val call = currentCall ?: return
        if (!call.state.value.live || call.state.value.ended) return
        closePictures()
        val token = generation
        try {
            showForeground(sharing = true)
            val capture = checkNotNull(getSystemService(MediaProjectionManager::class.java)
                .getMediaProjection(Activity.RESULT_OK, consent))
            projection = capture
            val callback = object : MediaProjection.Callback() {
                override fun onStop() {
                    if (generation == token) stopShare("系统已停止共享屏幕。")
                }

                override fun onCapturedContentResize(width: Int, height: Int) {
                    if (generation != token || width <= 0 || height <= 0) return
                    runCatching {
                        val old = screenReader
                        val reader = screenBuffer(width, height, call, token)
                        screenReader = reader
                        checkNotNull(virtualDisplay).apply {
                            resize(reader.width, reader.height, resources.displayMetrics.densityDpi)
                            surface = reader.surface
                        }
                        media.post { old?.close() }
                    }.onFailure { stopShare("屏幕尺寸发生变化，共享已停止。") }
                }
            }
            projectionCallback = callback
            capture.registerCallback(callback, main)
            val bounds = getSystemService(WindowManager::class.java).maximumWindowMetrics.bounds
            val reader = screenBuffer(bounds.width(), bounds.height(), call, token)
            screenReader = reader
            virtualDisplay = capture.createVirtualDisplay("ABrain screen sharing", reader.width, reader.height,
                resources.displayMetrics.densityDpi, DisplayManager.VIRTUAL_DISPLAY_FLAG_AUTO_MIRROR,
                reader.surface, null, null)
            checkNotNull(virtualDisplay)
            pictures.value = CallPictureState(CallPictureSource.SCREEN)
        } catch (_: Exception) {
            stopShare("无法开始屏幕共享，语音通话仍在继续。")
        }
    }

    private fun screenBuffer(width: Int, height: Int, call: BailianCall, token: Long): ImageReader {
        val ratio = minOf(1f, 768f / maxOf(width, height))
        val reader = ImageReader.newInstance((width * ratio).toInt().coerceAtLeast(1),
            (height * ratio).toInt().coerceAtLeast(1), PixelFormat.RGBA_8888, 2)
        var lastFrame = 0L
        reader.setOnImageAvailableListener({ source ->
            runCatching {
                source.acquireLatestImage()?.use { image ->
                    val now = SystemClock.elapsedRealtime()
                    if (generation != token || now - lastFrame < FRAME_INTERVAL_MS) return@use
                    lastFrame = now
                    val plane = image.planes[0]
                    val padded = Bitmap.createBitmap(plane.rowStride / plane.pixelStride, image.height,
                        Bitmap.Config.ARGB_8888)
                    padded.copyPixelsFromBuffer(plane.buffer)
                    val frame = Bitmap.createBitmap(padded, 0, 0, image.width, image.height)
                    try {
                        call.sendPicture(encodePicture(frame)) { generation == token }
                    } finally {
                        if (frame !== padded) frame.recycle()
                        padded.recycle()
                    }
                }
            }
        }, media)
        return reader
    }

    fun stopShare(notice: String? = null) {
        if (projection == null && pictures.value.source != CallPictureSource.SCREEN && notice == null) return
        closePictures(notice)
        if (!uiVisible) hangUp()
        else if (currentCall?.state?.value?.ended == false) showForeground(sharing = false)
    }

    private fun closePictures(notice: String? = null) {
        generation++
        val previous = camera
        val reader = screenReader
        camera = null
        viewfinder = null
        screenReader = null
        virtualDisplay?.release()
        virtualDisplay = null
        projectionCallback?.let { projection?.unregisterCallback(it) }
        projectionCallback = null
        projection?.stop()
        projection = null
        media.post { previous?.close(); reader?.close() }
        pictures.value = CallPictureState(notice = notice)
    }

    fun hangUp() {
        closePictures()
        currentCall?.stop()
        stopSelf()
    }

    private fun showForeground(sharing: Boolean) {
        val manager = getSystemService(NotificationManager::class.java)
        manager.createNotificationChannel(NotificationChannel(CHANNEL, "ABrain 实时通话", NotificationManager.IMPORTANCE_LOW))
        val open = PendingIntent.getActivity(this, 1,
            Intent(this, MainActivity::class.java).setAction(RETURN).addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
        val notification = Notification.Builder(this, CHANNEL)
            .setSmallIcon(android.R.drawable.stat_sys_phone_call)
            .setContentTitle(if (sharing) "ABrain 正在共享屏幕" else "ABrain 通话中")
            .setContentText("点此返回通话")
            .setContentIntent(open)
            .setOngoing(true)
            .addAction(Notification.Action.Builder(null, "返回通话", open).build())
        if (sharing) notification.addAction(Notification.Action.Builder(null, "停止共享", command(STOP_SHARE)).build())
        notification.addAction(Notification.Action.Builder(null, "挂断", command(HANG_UP)).build())
        val types = ServiceInfo.FOREGROUND_SERVICE_TYPE_MICROPHONE or
            if (sharing) ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PROJECTION else 0
        startForeground(905, notification.build(), types)
    }

    private fun command(action: String): PendingIntent =
        PendingIntent.getService(this, action.hashCode(), Intent(this, VoiceCallService::class.java).setAction(action),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)

    override fun onDestroy() {
        unregisterReceiver(screenOff)
        closePictures()
        currentCall?.stop()
        active = null
        stopForeground(STOP_FOREGROUND_REMOVE)
        scope.cancel()
        mediaThread.quitSafely()
        super.onDestroy()
    }

    companion object {
        private const val CHANNEL = "abrain-live-call"
        private const val START = "app.abrain.voice.START"
        private const val SHARE = "app.abrain.voice.SHARE"
        private const val CONSENT = "projection_consent"
        private const val STOP_SHARE = "app.abrain.voice.STOP_SHARE"
        private const val HANG_UP = "app.abrain.voice.HANG_UP"
        const val RETURN = "app.abrain.voice.RETURN"

        var active: VoiceCallService? = null
            private set
        var uiVisible = false
        private val calls = MutableStateFlow<BailianCall?>(null)
        val call = calls.asStateFlow()
        internal val pictures = MutableStateFlow(CallPictureState())
        internal val startupError = MutableStateFlow<String?>(null)

        fun start(context: Context) {
            startupError.value = null
            calls.value = null
            try {
                context.startForegroundService(Intent(context, VoiceCallService::class.java).setAction(START))
            } catch (_: RuntimeException) {
                startupError.value = "无法启动通话服务，请返回后重试。"
            }
        }

        fun share(context: Context, consent: Intent) {
            try {
                context.startService(Intent(context, VoiceCallService::class.java).setAction(SHARE).putExtra(CONSENT, consent))
            } catch (_: RuntimeException) {
                pictures.value = pictures.value.copy(notice = "无法启动屏幕共享，请重试。")
            }
        }
    }
}
