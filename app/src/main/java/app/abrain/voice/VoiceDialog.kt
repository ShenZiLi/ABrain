package app.abrain.voice

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import app.abrain.archive.VoiceLine
import app.abrain.ui.GlassDialog
import app.abrain.ui.Mark
import app.abrain.ui.StatusChip

@Composable
internal fun VoiceDialog(
    call: BailianCall?,
    permissionError: Boolean,
    onClose: () -> Unit,
) {
    val state = call?.state?.collectAsState()?.value
    GlassDialog("实时对话", Mark.WAVE, onClose) {
        if (permissionError) {
            Text("请先开启麦克风权限。", color = MaterialTheme.colorScheme.error)
        } else if (state == null) {
            StatusChip("正在准备语音")
        } else {
            StatusChip(state.status)
            VoiceLines(state.lines, state.draft)
            if (!state.ended) Row(Modifier.fillMaxWidth(), Arrangement.spacedBy(8.dp)) {
                OutlinedButton(onClick = { call?.interrupt() }, enabled = state.speaking, modifier = Modifier.weight(1f)) {
                    Text("打断")
                }
                Button(onClick = { call?.stop() }, modifier = Modifier.weight(1f)) { Text("结束") }
            }
        }
    }
}

@Composable
internal fun VoiceTranscript(lines: List<VoiceLine>, onClose: () -> Unit) {
    GlassDialog("对话转写", Mark.DOCUMENT, onClose) {
        if (lines.isEmpty()) Text("这段语音还没有可回看的转写。", style = MaterialTheme.typography.bodyMedium)
        VoiceLines(lines)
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
            VoiceBubble("${it.speaker}$suffix", it.text, it.speaker == "?")
        }
        if (draft.isNotBlank()) item {
            VoiceBubble("伴侣", draft, false)
        }
    }
}

@Composable
private fun VoiceBubble(speaker: String, text: String, user: Boolean) {
    val palette = MaterialTheme.colorScheme
    Column(
        Modifier.fillMaxWidth()
            .padding(start = if (user) 16.dp else 0.dp, end = if (user) 0.dp else 16.dp)
            .background(if (user) palette.primaryContainer else palette.surfaceContainer, MaterialTheme.shapes.small)
            .padding(12.dp),
        verticalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        Text(speaker, style = MaterialTheme.typography.labelLarge, color = palette.primary)
        if (text.isNotBlank()) Text(text, style = MaterialTheme.typography.bodyLarge)
    }
}
