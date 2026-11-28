package app.abrain.ui

import androidx.compose.animation.core.CubicBezierEasing
import androidx.compose.animation.core.Easing
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.platform.LocalContext
import android.provider.Settings

/**
 * 全应用共用的动效 token。曲线取自 animate-plugin 规范：
 * 强 ease-out 用于进入/状态切换，强 ease-in-out 用于页面内移动。
 * 所有动效只改 transform / opacity，避免触发 layout 与重绘。
 */
internal val EaseOutStrong: Easing = CubicBezierEasing(0.23f, 1f, 0.32f, 1f)
internal val EaseInOutStrong: Easing = CubicBezierEasing(0.77f, 0f, 0.175f, 1f)

internal object Motion {
    const val EnterMs = 200
    const val StaggerMs = 40
    const val PressMs = 120
    const val ReducedEnterMs = 120
}

/**
 * 尊重系统「动画缩放」设置：scale=0 即用户关闭动画。
 * 用 remember 缓存，避免每次重组都查 Settings。
 */
@Composable
internal fun rememberReducedMotion(): Boolean {
    val context = LocalContext.current
    return remember(context) {
        runCatching {
            Settings.Global.getFloat(context.contentResolver, Settings.Global.ANIMATOR_DURATION_SCALE, 1f) == 0f
        }.getOrDefault(false)
    }
}

/** 把动效时长按用户的动画缩放折算；关闭动画时给一个很短的可见过渡。 */
@Composable
internal fun motionDuration(baseMs: Int): Int {
    val context = LocalContext.current
    return remember(context, baseMs) {
        val scale = runCatching {
            Settings.Global.getFloat(context.contentResolver, Settings.Global.ANIMATOR_DURATION_SCALE, 1f)
        }.getOrDefault(1f)
        if (scale == 0f) Motion.ReducedEnterMs else (baseMs * scale).toInt().coerceAtLeast(1)
    }
}
