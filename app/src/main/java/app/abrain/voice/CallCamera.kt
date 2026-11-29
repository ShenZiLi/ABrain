package app.abrain.voice

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.ImageFormat
import android.graphics.Matrix
import android.graphics.SurfaceTexture
import android.hardware.camera2.CameraCaptureSession
import android.hardware.camera2.CameraCharacteristics
import android.hardware.camera2.CameraDevice
import android.hardware.camera2.CameraManager
import android.hardware.camera2.CaptureRequest
import android.media.ImageReader
import android.os.Handler
import android.os.SystemClock
import android.view.Surface
import java.io.ByteArrayOutputStream
import kotlin.math.abs

internal class CallCamera(
    private val context: Context,
    private val handler: Handler,
    private val onFrame: (ByteArray) -> Unit,
    private val onViewfinder: (Int, Int, Int, Boolean) -> Unit,
    private val onTorchReady: (Boolean) -> Unit,
    private val onError: () -> Unit,
) {
    private var device: CameraDevice? = null
    private var session: CameraCaptureSession? = null
    private var reader: ImageReader? = null
    private var previewSurface: Surface? = null
    private var previewRequest: CaptureRequest.Builder? = null
    private var torchAvailable = false
    private var torchEnabled = false
    private var closed = false
    private var lastFrame = 0L

    @SuppressLint("MissingPermission")
    @Suppress("DEPRECATION")
    fun start(front: Boolean, rotation: Int, texture: SurfaceTexture) {
        val manager = context.getSystemService(CameraManager::class.java)
        val facing = if (front) CameraCharacteristics.LENS_FACING_FRONT else CameraCharacteristics.LENS_FACING_BACK
        val candidates = manager.cameraIdList.filter {
            manager.getCameraCharacteristics(it).get(CameraCharacteristics.LENS_FACING) == facing
        }
        val camera = if (front) candidates.firstOrNull() else candidates.minByOrNull { id ->
            val lens = manager.getCameraCharacteristics(id)
            val focal = lens.get(CameraCharacteristics.LENS_INFO_AVAILABLE_FOCAL_LENGTHS)?.firstOrNull()
            val sensorWidth = lens.get(CameraCharacteristics.SENSOR_INFO_PHYSICAL_SIZE)?.width
            if (focal != null && sensorWidth != null && sensorWidth > 0) abs(focal / sensorWidth * 36f - 25f)
            else Float.MAX_VALUE
        }
        if (camera == null) {
            onError()
            return
        }
        val info = manager.getCameraCharacteristics(camera)
        val streams = checkNotNull(info.get(CameraCharacteristics.SCALER_STREAM_CONFIGURATION_MAP))
        val dimensions = streams.getOutputSizes(ImageFormat.JPEG).minBy { abs(maxOf(it.width, it.height) - 640) }
        val preview = streams.getOutputSizes(SurfaceTexture::class.java)
            .minBy { abs(maxOf(it.width, it.height) - 1280) }
        val sensor = info.get(CameraCharacteristics.SENSOR_ORIENTATION) ?: 0
        val display = when (rotation) {
            Surface.ROTATION_90 -> 90
            Surface.ROTATION_180 -> 180
            Surface.ROTATION_270 -> 270
            else -> 0
        }
        val rotate = (sensor + if (front) display else -display).mod(360)
        torchAvailable = info.get(CameraCharacteristics.FLASH_INFO_AVAILABLE) == true
        texture.setDefaultBufferSize(preview.width, preview.height)
        val viewfinder = Surface(texture)
        previewSurface = viewfinder
        onViewfinder(preview.width, preview.height, rotate, front)
        val buffer = ImageReader.newInstance(dimensions.width, dimensions.height, ImageFormat.JPEG, 2)
        reader = buffer
        buffer.setOnImageAvailableListener({ source ->
            runCatching {
                source.acquireLatestImage()?.use { frame ->
                    val now = SystemClock.elapsedRealtime()
                    if (closed || now - lastFrame < FRAME_INTERVAL_MS) return@use
                    lastFrame = now
                    val bytes = frame.planes[0].buffer.let { ByteArray(it.remaining()).also(it::get) }
                    val image = BitmapFactory.decodeByteArray(bytes, 0, bytes.size) ?: return@use
                    val upright = Bitmap.createBitmap(image, 0, 0, image.width, image.height,
                        Matrix().apply { postRotate(rotate.toFloat()) }, true)
                    try {
                        onFrame(encodePicture(upright))
                    } finally {
                        if (upright !== image) upright.recycle()
                        image.recycle()
                    }
                }
            }.onFailure { if (!closed) onError() }
        }, handler)
        manager.openCamera(camera, object : CameraDevice.StateCallback() {
            override fun onOpened(opened: CameraDevice) {
                if (closed) {
                    opened.close()
                    return
                }
                device = opened
                runCatching {
                    opened.createCaptureSession(listOf(viewfinder, buffer.surface), object : CameraCaptureSession.StateCallback() {
                        override fun onConfigured(configured: CameraCaptureSession) {
                            if (closed) {
                                configured.close()
                                return
                            }
                            session = configured
                            runCatching {
                                previewRequest = opened.createCaptureRequest(CameraDevice.TEMPLATE_PREVIEW)
                                    .apply { addTarget(viewfinder) }
                                updatePreview()
                                onTorchReady(torchAvailable)
                                handler.post(capturePicture)
                            }.onFailure { onError() }
                        }
                        override fun onConfigureFailed(configured: CameraCaptureSession) {
                            configured.close()
                            if (!closed) onError()
                        }
                    }, handler)
                }.onFailure { onError() }
            }
            override fun onDisconnected(disconnected: CameraDevice) {
                disconnected.close()
                if (!closed) onError()
            }
            override fun onError(failed: CameraDevice, error: Int) {
                failed.close()
                if (!closed) onError()
            }
        }, handler)
    }

    private val capturePicture = object : Runnable {
        override fun run() {
            val opened = device ?: return
            val output = reader ?: return
            if (closed) return
            runCatching {
                val request = opened.createCaptureRequest(CameraDevice.TEMPLATE_PREVIEW).apply {
                    addTarget(output.surface)
                    previewSurface?.let { addTarget(it) }
                    set(CaptureRequest.FLASH_MODE, if (torchEnabled) CaptureRequest.FLASH_MODE_TORCH else CaptureRequest.FLASH_MODE_OFF)
                }
                session?.capture(request.build(), null, handler)
            }.onFailure { if (!closed) onError() }
            if (!closed) handler.postDelayed(this, FRAME_INTERVAL_MS)
        }
    }

    fun toggleTorch(): Boolean {
        if (!torchAvailable || closed) return false
        torchEnabled = !torchEnabled
        updatePreview()
        return torchEnabled
    }

    private fun updatePreview() {
        val request = previewRequest ?: return
        request.set(CaptureRequest.FLASH_MODE, if (torchEnabled) CaptureRequest.FLASH_MODE_TORCH else CaptureRequest.FLASH_MODE_OFF)
        session?.setRepeatingRequest(request.build(), null, handler)
    }

    fun close() {
        closed = true
        handler.removeCallbacks(capturePicture)
        session?.close()
        device?.close()
        reader?.close()
        previewSurface?.release()
    }
}

internal const val FRAME_INTERVAL_MS = 1_000L
internal const val MAX_PICTURE_BYTES = 96 * 1024

internal fun encodePicture(bitmap: Bitmap): ByteArray {
    val ratio = 768f / maxOf(bitmap.width, bitmap.height)
    val sample = if (ratio < 1f) Bitmap.createScaledBitmap(bitmap,
        (bitmap.width * ratio).toInt(), (bitmap.height * ratio).toInt(), true) else bitmap
    return ByteArrayOutputStream().use { output ->
        sample.compress(Bitmap.CompressFormat.JPEG, 75, output)
        if (output.size() > MAX_PICTURE_BYTES) {
            output.reset()
            sample.compress(Bitmap.CompressFormat.JPEG, 55, output)
        }
        output.toByteArray()
    }.also { if (sample !== bitmap) sample.recycle() }
}
