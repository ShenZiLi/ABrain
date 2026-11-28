package app.abrain.voice

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import app.abrain.archive.VoiceLine
import app.abrain.ui.GlassDialog
import app.abrain.ui.Mark

@Composable
internal fun VoiceTranscript(lines: List<VoiceLine>, onClose: () -> Unit) {
    GlassDialog("对话转写", Mark.DOCUMENT, onClose) {
        if (lines.isEmpty()) Text("这段语音还没有可回看的转写。", style = MaterialTheme.typography.bodyMedium)
        VoiceLines(lines)
    }
}

@Composable
private fun VoiceLines(lines: List<VoiceLine>) {
    val list = rememberLazyListState()
    LaunchedEffect(lines.lastOrNull()?.ordinal) {
        if (lines.isNotEmpty()) list.scrollToItem(lines.lastIndex)
    }
    LazyColumn(
        Modifier.heightIn(max = 300.dp), state = list, verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        items(lines, key = { it.ordinal }) {
            val suffix = if (it.interrupted) " · 已打断" else ""
            VoiceBubble("${it.speaker}$suffix", it.text, it.speaker == "你")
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
