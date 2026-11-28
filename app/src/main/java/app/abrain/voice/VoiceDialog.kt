package app.abrain.voice

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import app.abrain.archive.VoiceLine

@Composable
internal fun VoiceDialog(
    call: BailianCall?,
    canStart: Boolean,
    permissionError: Boolean,
    onStart: (String, String) -> Unit,
    onClose: () -> Unit,
) {
    var address by remember { mutableStateOf("") }
    var token by remember { mutableStateOf("") }
    val state = call?.state?.collectAsState()?.value
    Dialog(onDismissRequest = onClose) {
        Surface(shape = MaterialTheme.shapes.large) {
            Column(Modifier.padding(20.dp).imePadding(), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Text("百炼实时语音", style = MaterialTheme.typography.titleLarge)
                if (state == null || state.ended) {
                    state?.let { Text(it.status) }
                    OutlinedTextField(
                        address, { address = it }, Modifier.fillMaxWidth(),
                        label = { Text("网关地址") },
                        placeholder = { Text("wss://…/v1/voice") },
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Uri),
                        singleLine = true,
                    )
                    OutlinedTextField(
                        token, { token = it }, Modifier.fillMaxWidth(),
                        label = { Text("网关访问令牌") },
                        visualTransformation = PasswordVisualTransformation(),
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password),
                        singleLine = true,
                    )
                    Text("开始后，当次语音将发给阿里云百炼。录音和转写加密保存在本机。")
                    if (permissionError) Text("请先开启麦克风权限。", color = MaterialTheme.colorScheme.error)
                    if (address.isNotBlank() && !validGateway(address.trim())) {
                        Text("请输入以 /v1/voice 结尾的安全 WebSocket 地址。", color = MaterialTheme.colorScheme.error)
                    }
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Button(
                            onClick = { onStart(address.trim(), token.trim()) },
                            enabled = canStart && validGateway(address.trim()) && token.trim().matches(Regex("[A-Za-z0-9_-]{32,128}")),
                        ) { Text("开始语音") }
                        OutlinedButton(onClick = onClose) { Text("关闭") }
                    }
                } else {
                    Text(state.status)
                    VoiceLines(state.lines, state.draft)
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        OutlinedButton(onClick = { call?.interrupt() }, enabled = state.speaking) { Text("打断") }
                        Button(onClick = { call?.stop() }) { Text("结束") }
                    }
                }
            }
        }
    }
}

@Composable
internal fun VoiceTranscript(lines: List<VoiceLine>, onClose: () -> Unit) {
    Dialog(onDismissRequest = onClose) {
        Surface(shape = MaterialTheme.shapes.large) {
            Column(Modifier.padding(20.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Text("对话转写", style = MaterialTheme.typography.titleLarge)
                if (lines.isEmpty()) Text("这段语音还没有可回看的转写。")
                VoiceLines(lines)
                OutlinedButton(onClick = onClose) { Text("关闭") }
            }
        }
    }
}

@Composable
private fun VoiceLines(lines: List<VoiceLine>, draft: String = "") {
    val list = rememberLazyListState()
    val count = lines.size + if (draft.isBlank()) 0 else 1
    LaunchedEffect(lines.lastOrNull()?.ordinal, draft.isNotBlank()) {
        if (count > 0) list.scrollToItem(count - 1)
    }
    LazyColumn(
        Modifier.heightIn(max = 300.dp), state = list, verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        items(lines, key = { it.ordinal }) {
            val suffix = if (it.interrupted) " · 已打断" else ""
            Text("${it.speaker}$suffix", style = MaterialTheme.typography.labelLarge)
            if (it.text.isNotBlank()) Text(it.text)
        }
        if (draft.isNotBlank()) item {
            Text("伴侣", style = MaterialTheme.typography.labelLarge)
            Text(draft)
        }
    }
}
