package app.abrain.ui

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.Shapes
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.Dp

private val Ink = Color(0xFF142B46)
private val Ocean = Color(0xFF155678)
private val Slate = Color(0xFF3E596B)
private val Frost = Color(0xFFF5FAFD)
private val Mist = Color(0xFFE5F3FA)
private val Mint = Color(0xFFE8F7F0)

@Composable
internal fun ABrainTheme(content: @Composable () -> Unit) {
    MaterialTheme(
        colorScheme = lightColorScheme(
            primary = Ocean, onPrimary = Color.White,
            primaryContainer = Color(0xFFD4EDF7), onPrimaryContainer = Ink,
            secondary = Slate, onSecondary = Color.White,
            background = Frost, onBackground = Ink,
            surface = Frost, onSurface = Ink, surfaceVariant = Mist, onSurfaceVariant = Slate,
            surfaceContainer = Color(0xFFEDF6FB), surfaceContainerHigh = Mist,
            outline = Color(0xFF607B90), outlineVariant = Color(0xFFCADDE9),
        ),
        shapes = Shapes(
            small = RoundedCornerShape(12.dp),
            medium = RoundedCornerShape(18.dp),
            large = RoundedCornerShape(26.dp),
        ),
    ) {
        CompositionLocalProvider(LocalContentColor provides MaterialTheme.colorScheme.onSurface, content = content)
    }
}

@Composable
internal fun GlassBackdrop(content: @Composable () -> Unit) {
    Box(Modifier.fillMaxSize().background(Brush.verticalGradient(listOf(Frost, Mist, Mint, Frost)))) {
        Canvas(Modifier.fillMaxSize()) {
            val radius = size.width * 0.78f
            val center = Offset(size.width * 0.9f, size.height * 0.21f)
            drawCircle(
                brush = Brush.radialGradient(listOf(Color(0xFFC6DCFA), Color.Transparent), center, radius),
                radius = radius,
                center = center,
            )
        }
        content()
    }
}

@Composable
internal fun GlassPanel(
    modifier: Modifier = Modifier,
    featured: Boolean = false,
    selected: Boolean = false,
    content: @Composable () -> Unit,
) {
    val shape = if (featured) MaterialTheme.shapes.large else MaterialTheme.shapes.medium
    val tint = if (selected) MaterialTheme.colorScheme.primaryContainer else Frost
    val edge = if (selected) MaterialTheme.colorScheme.primary.copy(alpha = 0.55f) else Color(0xFFCDDFEB)
    Box(
        modifier
            .shadow(if (featured) 7.dp else 2.dp, shape, ambientColor = Ocean.copy(alpha = 0.18f), spotColor = Ocean.copy(alpha = 0.18f))
            .clip(shape)
            .background(Brush.linearGradient(listOf(Color.White.copy(alpha = 0.94f), tint.copy(alpha = 0.76f))))
            .border(1.dp, Brush.linearGradient(listOf(Color.White, edge)), shape),
    ) { content() }
}

@Composable
internal fun ListeningOrb(recording: Boolean, diameter: Dp = 128.dp) {
    Canvas(Modifier.size(diameter)) {
        val radius = size.minDimension * 0.39f
        drawCircle(
            brush = Brush.radialGradient(
                listOf(Color(0xFFC3E8F8), Color(0xFFB3CEF5).copy(alpha = 0.38f), Color.Transparent),
                center, size.minDimension / 2,
            ),
        )
        drawCircle(
            brush = Brush.linearGradient(listOf(Color.White, Color(0xFFBEE4F6), Color(0xFFD8F2E7))),
            radius = radius,
        )
        drawCircle(Color.White, radius - 1.dp.toPx(), style = Stroke(1.5.dp.toPx()))
        drawArc(
            color = Color.White.copy(alpha = 0.84f), startAngle = 205f, sweepAngle = 96f, useCenter = false,
            topLeft = center - Offset(radius * 0.79f, radius * 0.79f),
            size = androidx.compose.ui.geometry.Size(radius * 1.58f, radius * 1.58f),
            style = Stroke(2.dp.toPx(), cap = StrokeCap.Round),
        )
        val heights = if (recording) listOf(0.29f, 0.58f, 0.83f, 0.49f, 0.24f)
        else listOf(0.22f, 0.43f, 0.66f, 0.43f, 0.22f)
        heights.forEachIndexed { index, height ->
            val x = center.x + (index - 2) * 8.dp.toPx()
            val half = radius * height / 2
            drawLine(Ocean, Offset(x, center.y - half), Offset(x, center.y + half), 3.dp.toPx(), StrokeCap.Round)
        }
    }
}
