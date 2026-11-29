package app.abrain.ui

import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.LocalIndication
import androidx.compose.runtime.remember
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp

@Composable
internal fun SettingsHomeScreen(
    themeMode: ThemeMode,
    onThemeMode: (ThemeMode) -> Unit,
    modelConfigured: Boolean,
    onOpenModelSettings: () -> Unit,
    onOpenRecordingArchive: () -> Unit,
    onOpenRecognition: () -> Unit,
) {
    val palette = MaterialTheme.colorScheme
    val typography = MaterialTheme.typography
    val modelRowInteraction = remember { MutableInteractionSource() }
    GlassBackdrop {
        Column(
            Modifier.fillMaxSize().widthIn(max = 576.dp)
                .windowInsetsPadding(WindowInsets.safeDrawing)
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 20.dp, vertical = 16.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            Text("设置", Modifier.semantics { heading() }, style = typography.headlineMedium,
                fontWeight = FontWeight.SemiBold)
            GlassPanel(Modifier.fillMaxWidth(), featured = true) {
                Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                        MarkTile(Mark.SPARK)
                        Column(Modifier.weight(1f).padding(start = 12.dp)) {
                            Text("主题外观", style = typography.titleMedium, fontWeight = FontWeight.SemiBold)
                            Text("选择应用的亮色或暗色显示", style = typography.bodySmall, color = palette.onSurfaceVariant)
                        }
                    }
                    SegmentedChoice(
                        labels = ThemeMode.entries.map { it.label },
                        selected = ThemeMode.entries.indexOf(themeMode),
                        onSelect = { onThemeMode(ThemeMode.entries[it]) },
                    )
                }
            }
            GlassPanel(
                Modifier.fillMaxWidth().pressFeedback(modelRowInteraction).clickable(
                    interactionSource = modelRowInteraction,
                    indication = LocalIndication.current,
                    onClick = onOpenModelSettings,
                )
                    .semantics { contentDescription = "进入模型配置" },
                featured = true,
            ) {
                Row(
                    Modifier.fillMaxWidth().heightIn(min = 76.dp).padding(horizontal = 16.dp, vertical = 12.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    MarkTile(Mark.WAVE)
                    Column(Modifier.weight(1f).padding(start = 12.dp)) {
                        Text("模型配置", maxLines = 1, style = typography.titleMedium, fontWeight = FontWeight.SemiBold)
                        Text(if (modelConfigured) "已连接阿里百炼" else "尚未配置模型连接",
                            maxLines = 1, style = typography.bodySmall, color = palette.onSurfaceVariant)
                    }
                }
            }
            OutlinedButton(onClick = onOpenRecordingArchive, modifier = Modifier.fillMaxWidth()) {
                Text("录音档案")
            }
            OutlinedButton(onClick = onOpenRecognition, modifier = Modifier.fillMaxWidth()) {
                Text("倾听识别、人名与项目热词")
            }
        }
    }
}
