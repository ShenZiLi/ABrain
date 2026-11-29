package app.abrain.ui

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.Shapes
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.Dp
import app.abrain.R

private val Ink = Color(0xFF142B46)
private val Ocean = Color(0xFF155678)
private val Slate = Color(0xFF3E596B)
private val Frost = Color(0xFFF5FAFD)
private val Mist = Color(0xFFE5F3FA)
private val IconBlue = Color(0xFFD7E9FE)

private val DarkInk = Color(0xFFE8F2FA)
private val DarkOcean = Color(0xFF7DC4E8)
private val DarkSlate = Color(0xFFA8C2D3)
private val DarkFrost = Color(0xFF101D2C)
private val DarkMist = Color(0xFF16293C)
private val DarkBackdropBlue = Color(0xFF172C47)

internal val LocalDarkTheme = compositionLocalOf { false }

@Composable
internal fun ABrainTheme(themeMode: ThemeMode = ThemeMode.SYSTEM, content: @Composable () -> Unit) {
    val dark = when (themeMode) {
        ThemeMode.SYSTEM -> isSystemInDarkTheme()
        ThemeMode.LIGHT -> false
        ThemeMode.DARK -> true
    }
    val colors = if (dark) darkColorScheme(
        primary = DarkOcean, onPrimary = Color(0xFF062338),
        primaryContainer = Color(0xFF224A63), onPrimaryContainer = DarkInk,
        secondary = DarkSlate, onSecondary = Color(0xFF102232),
        background = DarkFrost, onBackground = DarkInk,
        surface = DarkFrost, onSurface = DarkInk, surfaceVariant = DarkMist, onSurfaceVariant = DarkSlate,
        surfaceContainer = Color(0xFF1A3046), surfaceContainerHigh = Color(0xFF1F3A52),
        outline = Color(0xFF6E93AC), outlineVariant = Color(0xFF2E485D),
        error = Color(0xFFFF8A80), onError = Color(0xFF3B0A0A),
        errorContainer = Color(0xFF5C1A1A), onErrorContainer = Color(0xFFFFD6D0),
    ) else lightColorScheme(
        primary = Ocean, onPrimary = Color.White,
        primaryContainer = Color(0xFFD4EDF7), onPrimaryContainer = Ink,
        secondary = Slate, onSecondary = Color.White,
        background = Frost, onBackground = Ink,
        surface = Frost, onSurface = Ink, surfaceVariant = Mist, onSurfaceVariant = Slate,
        surfaceContainer = Color(0xFFEDF6FB), surfaceContainerHigh = Mist,
        outline = Color(0xFF607B90), outlineVariant = Color(0xFFCADDE9),
    )
    MaterialTheme(
        colorScheme = colors,
        shapes = Shapes(
            small = RoundedCornerShape(12.dp),
            medium = RoundedCornerShape(18.dp),
            large = RoundedCornerShape(26.dp),
        ),
    ) {
        CompositionLocalProvider(LocalDarkTheme provides dark, content = content)
    }
}

@Composable
internal fun GlassBackdrop(content: @Composable () -> Unit) {
    val dark = LocalDarkTheme.current
    val top = if (dark) Color(0xFF0B1623) else Frost
    val mid = if (dark) DarkMist else Mist
    val blue = if (dark) DarkBackdropBlue else IconBlue
    val glow = if (dark) Color(0xFF23486A) else Color(0xFFC6DCFA)
    Box(Modifier.fillMaxSize().background(Brush.verticalGradient(listOf(top, mid, blue, top)))) {
        Canvas(Modifier.fillMaxSize()) {
            val radius = size.width * 0.78f
            val center = Offset(size.width * 0.9f, size.height * 0.21f)
            drawCircle(
                brush = Brush.radialGradient(
                    listOf(glow.copy(alpha = if (dark) 0.5f else 1f), Color.Transparent), center, radius,
                ),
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
    val dark = LocalDarkTheme.current
    val palette = MaterialTheme.colorScheme
    val shape = if (featured) MaterialTheme.shapes.large else MaterialTheme.shapes.medium
    val tint = if (selected) palette.primaryContainer else if (dark) DarkFrost else Frost
    val edge = if (selected) palette.primary.copy(alpha = 0.55f)
    else if (dark) Color(0xFF35536B) else Color(0xFFCDDFEB)
    val surfaceA = if (dark) Color(0xE61A3046) else Color.White.copy(alpha = 0.94f)
    val surfaceB = if (dark) tint.copy(alpha = 0.92f) else tint.copy(alpha = 0.76f)
    val halo = palette.primary.copy(alpha = if (dark) 0.32f else 0.18f)
    Box(
        modifier
            .shadow(if (featured) 7.dp else 2.dp, shape, ambientColor = halo, spotColor = halo)
            .clip(shape)
            .background(Brush.linearGradient(listOf(surfaceA, surfaceB)))
            .border(1.dp, Brush.linearGradient(listOf(if (dark) Color(0xFF4A6D87) else Color.White, edge)), shape),
    ) { content() }
}

@Composable
internal fun CompanionAvatar(
    modifier: Modifier = Modifier,
    description: String? = "伴侣头像",
    @androidx.annotation.DrawableRes imageResource: Int = R.drawable.companion_avatar,
) {
    Image(
        painter = painterResource(imageResource),
        contentDescription = description,
        modifier = modifier.clip(CircleShape),
    )
}

@Composable
internal fun ListeningOrb(recording: Boolean, diameter: Dp = 128.dp) {
    val dark = LocalDarkTheme.current
    val ink = if (dark) Color(0xFFB7E4F7) else Ocean
    Canvas(Modifier.size(diameter)) {
        val radius = size.minDimension * 0.39f
        drawCircle(
            brush = Brush.radialGradient(
                listOf(Color(0xFFC3E8F8).copy(alpha = if (dark) 0.42f else 1f),
                    Color(0xFFB3CEF5).copy(alpha = if (dark) 0.25f else 0.38f), Color.Transparent),
                center, size.minDimension / 2,
            ),
        )
        drawCircle(
            brush = Brush.linearGradient(listOf(
                if (dark) Color(0xFF1F3A52) else Color.White,
                if (dark) Color(0xFF2A5570) else Color(0xFFBEE4F6),
                if (dark) Color(0xFF304E77) else IconBlue,
            )),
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
            drawLine(ink, Offset(x, center.y - half), Offset(x, center.y + half), 3.dp.toPx(), StrokeCap.Round)
        }
    }
}
