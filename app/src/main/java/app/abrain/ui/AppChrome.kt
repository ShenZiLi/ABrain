package app.abrain.ui

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog

internal enum class Mark { DOCUMENT, WAVE, ARCHIVE, SPARK }

@Composable
internal fun MarkTile(mark: Mark, modifier: Modifier = Modifier, prominent: Boolean = false) {
    val palette = MaterialTheme.colorScheme
    Box(
        modifier.size(if (prominent) 52.dp else 40.dp)
            .background(palette.primaryContainer, RoundedCornerShape(13.dp)),
        contentAlignment = Alignment.Center,
    ) {
        Canvas(Modifier.size(if (prominent) 26.dp else 21.dp)) {
            val w = size.width
            val stroke = 1.65.dp.toPx()
            val pen = palette.primary
            fun line(x1: Float, y1: Float, x2: Float, y2: Float) =
                drawLine(pen, Offset(w * x1, w * y1), Offset(w * x2, w * y2), stroke, StrokeCap.Round)
            when (mark) {
                Mark.DOCUMENT -> {
                    drawRoundRect(pen, Offset(w * .23f, w * .12f), Size(w * .54f, w * .76f),
                        androidx.compose.ui.geometry.CornerRadius(w * .09f), style = Stroke(stroke))
                    line(.36f, .42f, .64f, .42f)
                    line(.36f, .60f, .56f, .60f)
                }
                Mark.WAVE -> {
                    line(.16f, .43f, .16f, .57f)
                    line(.33f, .32f, .33f, .68f)
                    line(.50f, .19f, .50f, .81f)
                    line(.67f, .32f, .67f, .68f)
                    line(.84f, .43f, .84f, .57f)
                }
                Mark.ARCHIVE -> {
                    drawRoundRect(pen, Offset(w * .15f, w * .24f), Size(w * .70f, w * .56f),
                        androidx.compose.ui.geometry.CornerRadius(w * .09f), style = Stroke(stroke))
                    line(.15f, .43f, .85f, .43f)
                    line(.41f, .57f, .59f, .57f)
                }
                Mark.SPARK -> {
                    val path = Path().apply {
                        moveTo(w * .5f, w * .10f)
                        lineTo(w * .60f, w * .40f)
                        lineTo(w * .90f, w * .50f)
                        lineTo(w * .60f, w * .60f)
                        lineTo(w * .50f, w * .90f)
                        lineTo(w * .40f, w * .60f)
                        lineTo(w * .10f, w * .50f)
                        lineTo(w * .40f, w * .40f)
                        close()
                    }
                    drawPath(path, pen, style = Stroke(stroke))
                }
            }
        }
    }
}

@Composable
internal fun SegmentedChoice(labels: List<String>, selected: Int, onSelect: (Int) -> Unit) {
    val palette = MaterialTheme.colorScheme
    Row(
        Modifier.fillMaxWidth().clip(RoundedCornerShape(18.dp))
            .background(palette.primaryContainer.copy(alpha = .58f))
            .padding(4.dp).selectableGroup(),
        horizontalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        labels.forEachIndexed { index, label ->
            val active = selected == index
            val shape = RoundedCornerShape(14.dp)
            Box(
                Modifier.weight(1f).heightIn(min = 48.dp).clip(shape)
                    .background(if (active) palette.surfaceContainerHigh else Color.Transparent)
                    .then(if (active) Modifier.border(1.dp, palette.outlineVariant, shape) else Modifier)
                    .selectable(selected = active, role = Role.Tab, onClick = { onSelect(index) })
                    .padding(horizontal = 5.dp, vertical = 7.dp),
                contentAlignment = Alignment.Center,
            ) {
                Text(label, style = MaterialTheme.typography.labelLarge, textAlign = TextAlign.Center,
                    color = if (active) palette.primary else palette.onSurfaceVariant,
                    fontWeight = if (active) FontWeight.SemiBold else FontWeight.Medium)
            }
        }
    }
}

@Composable
internal fun StatusChip(text: String) {
    Text(
        text, Modifier.background(MaterialTheme.colorScheme.primaryContainer, RoundedCornerShape(50))
            .padding(horizontal = 10.dp, vertical = 5.dp),
        style = MaterialTheme.typography.labelMedium,
        color = MaterialTheme.colorScheme.onPrimaryContainer,
    )
}

@Composable
internal fun GlassField(
    value: String, onValueChange: (String) -> Unit, modifier: Modifier = Modifier,
    label: @Composable () -> Unit, placeholder: (@Composable () -> Unit)? = null,
    keyboardOptions: KeyboardOptions = KeyboardOptions.Default,
    visualTransformation: VisualTransformation = VisualTransformation.None,
    singleLine: Boolean = false, minLines: Int = 1, enabled: Boolean = true,
) {
    val palette = MaterialTheme.colorScheme
    OutlinedTextField(
        value, onValueChange, modifier.fillMaxWidth(), label = label, placeholder = placeholder,
        visualTransformation = visualTransformation, keyboardOptions = keyboardOptions,
        singleLine = singleLine, minLines = minLines, enabled = enabled, shape = MaterialTheme.shapes.small,
        colors = OutlinedTextFieldDefaults.colors(
            focusedContainerColor = Color.White, unfocusedContainerColor = palette.surfaceContainer,
            unfocusedBorderColor = palette.outline,
        ),
    )
}

@Composable
internal fun GlassDialog(title: String, mark: Mark, onClose: () -> Unit, body: @Composable () -> Unit) {
    Dialog(onDismissRequest = onClose) {
        GlassPanel(Modifier.fillMaxWidth(), featured = true) {
            Column(
                Modifier.imePadding().heightIn(max = 620.dp).verticalScroll(rememberScrollState()).padding(20.dp),
                verticalArrangement = Arrangement.spacedBy(14.dp),
            ) {
                Row(Modifier.fillMaxWidth(), Arrangement.spacedBy(10.dp), Alignment.CenterVertically) {
                    MarkTile(mark)
                    Text(title, Modifier.weight(1f), style = MaterialTheme.typography.titleLarge,
                        fontWeight = FontWeight.SemiBold)
                    TextButton(onClick = onClose) { Text("关闭") }
                }
                body()
            }
        }
    }
}
