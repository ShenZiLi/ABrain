package app.abrain.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.Checkbox
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import app.abrain.voice.BailianModel
import app.abrain.voice.BailianSettings
import app.abrain.voice.validBailianKey

@Composable
internal fun SettingsScreen(saved: BailianSettings, notice: String?, busy: Boolean, onSave: (BailianSettings) -> Unit) {
    var enabled by remember(saved) { mutableStateOf(saved.enabled) }
    var key by remember(saved) { mutableStateOf("") }
    var model by remember(saved) { mutableStateOf(saved.model) }
    var showModels by remember { mutableStateOf(false) }
    val edited = key.trim()
    val effectiveKey = edited.ifEmpty { saved.apiKey }
    val invalid = edited.isNotEmpty() && !validBailianKey(edited)
    GlassBackdrop {
        Box(Modifier.fillMaxSize(), contentAlignment = Alignment.TopCenter) {
            Column(
                Modifier.widthIn(max = 576.dp).fillMaxSize().windowInsetsPadding(WindowInsets.safeDrawing)
                    .imePadding().verticalScroll(rememberScrollState()).padding(20.dp),
                verticalArrangement = Arrangement.spacedBy(16.dp),
            ) {
                Text("设置", style = MaterialTheme.typography.headlineMedium, fontWeight = FontWeight.SemiBold)
                GlassPanel(Modifier.fillMaxWidth(), featured = true) {
                    Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                        Text("大模型服务", style = MaterialTheme.typography.titleLarge)
                        Row(Modifier.fillMaxWidth(), Arrangement.spacedBy(10.dp), Alignment.CenterVertically) {
                            MarkTile(Mark.WAVE)
                            Text("阿里云百炼", Modifier.weight(1f), style = MaterialTheme.typography.titleMedium)
                            Checkbox(checked = enabled, onCheckedChange = { enabled = it }, enabled = !busy,
                                modifier = Modifier.semantics { contentDescription = "启用阿里云百炼" },
                            )
                        }
                        Text("实时语音模型", style = MaterialTheme.typography.labelLarge)
                        Box(Modifier.fillMaxWidth()) {
                            OutlinedButton(
                                onClick = { showModels = true },
                                enabled = enabled && !busy,
                                modifier = Modifier.fillMaxWidth(),
                            ) {
                                Text(model?.title ?: "请选择实时语音模型", Modifier.weight(1f))
                                Text("▾")
                            }
                            DropdownMenu(expanded = showModels, onDismissRequest = { showModels = false }) {
                                BailianModel.entries.forEach { option ->
                                    DropdownMenuItem(
                                        text = { Text(option.title + if (option == BailianModel.FLASH) "（推荐）" else "") },
                                        onClick = {
                                            model = option
                                            showModels = false
                                        },
                                    )
                                }
                            }
                        }
                        Text("实时语音会发给百炼。录音和转写加密保存在本机。",
                            color = MaterialTheme.colorScheme.onSurfaceVariant, style = MaterialTheme.typography.bodySmall)
                        GlassField(key, { key = it.take(256) }, label = { Text("API Key") },
                            placeholder = { if (saved.apiKey.isNotEmpty()) Text("已保存，输入新 Key 可替换") },
                            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password),
                            visualTransformation = PasswordVisualTransformation(), singleLine = true, enabled = !busy)
                        if (invalid) Text("请输入有效格式的百炼 API Key。", color = MaterialTheme.colorScheme.error)
                        Button(
                            onClick = { onSave(BailianSettings(enabled, effectiveKey, model)) },
                            modifier = Modifier.fillMaxWidth(),
                            enabled = !busy && !invalid && (!enabled || (model != null && validBailianKey(effectiveKey))),
                        ) { Text("保存设置") }
                        notice?.let {
                            Text(it, Modifier.semantics { liveRegion = LiveRegionMode.Polite },
                                style = MaterialTheme.typography.bodyMedium)
                        }
                        if (saved.apiKey.isNotEmpty()) {
                            TextButton(onClick = { onSave(BailianSettings()) }, enabled = !busy) { Text("移除本机 API Key") }
                        }
                    }
                }
            }
        }
    }
}
