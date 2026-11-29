package app.abrain.voice

import android.graphics.Matrix
import android.graphics.SurfaceTexture
import android.view.TextureView
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.viewinterop.AndroidView

@Composable
internal fun CameraViewfinder(preview: CameraPreview?, modifier: Modifier = Modifier) {
    AndroidView(
        modifier = modifier,
        factory = { context ->
            CropTextureView(context).apply {
                surfaceTextureListener = object : TextureView.SurfaceTextureListener {
                    override fun onSurfaceTextureAvailable(surface: SurfaceTexture, width: Int, height: Int) {
                        VoiceCallService.active?.attachViewfinder(surface, display?.rotation ?: 0)
                    }

                    override fun onSurfaceTextureDestroyed(surface: SurfaceTexture): Boolean {
                        VoiceCallService.active?.detachViewfinder(surface)
                        return true
                    }

                    override fun onSurfaceTextureSizeChanged(surface: SurfaceTexture, width: Int, height: Int) = Unit
                    override fun onSurfaceTextureUpdated(surface: SurfaceTexture) = Unit
                }
            }
        },
        update = { view -> view.preview = preview },
    )
}

private class CropTextureView(context: android.content.Context) : TextureView(context) {
    var preview: CameraPreview? = null
        set(value) {
            field = value
            value?.let(::cropPreview)
        }

    override fun onSizeChanged(w: Int, h: Int, oldw: Int, oldh: Int) {
        super.onSizeChanged(w, h, oldw, oldh)
        preview?.let(::cropPreview)
    }
}

private fun TextureView.cropPreview(preview: CameraPreview) {
    if (width == 0 || height == 0) return
    val x = width / 2f
    val y = height / 2f
    val swapped = preview.rotation % 180 != 0
    val orientedWidth = if (swapped) preview.height else preview.width
    val orientedHeight = if (swapped) preview.width else preview.height
    val fill = maxOf(width.toFloat() / orientedWidth, height.toFloat() / orientedHeight)
    setTransform(Matrix().apply {
        setScale(preview.width * fill / width, preview.height * fill / height, x, y)
        postRotate(preview.rotation.toFloat(), x, y)
        if (preview.front) postScale(-1f, 1f, x, y)
    })
}
