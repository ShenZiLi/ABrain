package app.abrain.ui

import androidx.compose.animation.core.CubicBezierEasing
import androidx.compose.animation.core.Easing
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.animation.AnimatedContentTransitionScope
import androidx.compose.animation.ContentTransform
import androidx.compose.animation.SizeTransform
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.graphicsLayer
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
    const val ReducedEnterMs = 0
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

/** Compose applies the system duration scale to animation specs. */
@Composable
internal fun motionDuration(baseMs: Int): Int {
    return if (rememberReducedMotion()) Motion.ReducedEnterMs else baseMs
}

internal fun <T> AnimatedContentTransitionScope<T>.pageTransition(
    duration: Int, forward: Boolean, travel: Int = 8,
): ContentTransform {
    val direction = if (forward) 1 else -1
    val spec = tween<Float>(duration, easing = EaseOutStrong)
    val offset = tween<androidx.compose.ui.unit.IntOffset>(duration, easing = EaseOutStrong)
    return ((fadeIn(spec) + slideInHorizontally(offset) { if (duration > 0) direction * it / travel else 0 })
        togetherWith (fadeOut(spec) + slideOutHorizontally(offset) { if (duration > 0) -direction * it / (travel * 2) else 0 }))
        .using(SizeTransform(clip = false))
}

@Composable
internal fun Modifier.pressFeedback(interaction: MutableInteractionSource, enabled: Boolean = true): Modifier {
    val pressed by interaction.collectIsPressedAsState()
    val duration = motionDuration(Motion.PressMs)
    val scale by animateFloatAsState(
        if (enabled && pressed && duration > 0) 0.96f else 1f,
        tween(if (pressed && duration > 0) 80 else duration, easing = EaseOutStrong),
        label = "press-feedback",
    )
    return graphicsLayer { scaleX = scale; scaleY = scale }
}
