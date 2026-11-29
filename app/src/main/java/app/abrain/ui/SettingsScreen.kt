package app.abrain.ui

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.expandVertically
import androidx.compose.animation.shrinkVertically
import androidx.compose.animation.togetherWith
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.unit.dp
import app.abrain.voice.BAILIAN_MEMORY_MODEL
import app.abrain.voice.BAILIAN_VOICE_MODEL
import app.abrain.voice.BailianSettings
import app.abrain.voice.validBailianKey
import app.abrain.voice.validBailianWorkspace

private data class SettingsOption(val label: String, val detail: String? = null)

private val bailian = SettingsOption("百炼")
private val inactive = SettingsOption("不启用")
private val voiceModel = SettingsOption("千问 3.8 Omni Flash", BAILIAN_VOICE_MODEL)
private val memoryModel = SettingsOption("千问 3.8 Flash", BAILIAN_MEMORY_MODEL)
private val controlHeight = 56.dp

@Composable
internal fun SettingsScreen(
    saved: BailianSettings, notice: String?, busy: Boolean,
    onSave: (BailianSettings) -> Unit, onBack: () -> Unit,
) {
    var enabled by remember(saved) { mutableStateOf(saved.enabled) }
    var key by remember(saved) { mutableStateOf("") }
    var keyCleared by remember(saved) { mutableStateOf(false) }
    var workspace by remember(saved) { mutableStateOf(saved.workspace) }
    val edited = key.trim()
    val showSavedKey = saved.apiKey.isNotEmpty() && !keyCleared
    val effectiveKey = edited.ifEmpty { saved.apiKey }
    val workspaceId = workspace.trim()
    val validWorkspace = validBailianWorkspace(workspaceId)
    val validKey = validBailianKey(effectiveKey)
    val palette = MaterialTheme.colorScheme
    val typography = MaterialTheme.typography

    GlassBackdrop {
        Box(Modifier.fillMaxSize(), contentAlignment = Alignment.TopCenter) {
            Column(Modifier.widthIn(max = 576.dp).fillMaxSize().windowInsetsPadding(WindowInsets.safeDrawing)) {
                Column(
                    Modifier.weight(1f).verticalScroll(rememberScrollState()).padding(horizontal = 20.dp, vertical = 16.dp),
                    verticalArrangement = Arrangement.spacedBy(14.dp),
                ) {
                    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                        IconButton(onClick = onBack, modifier = Modifier.semantics {
                            contentDescription = "返回设置"
                        }) {
                            val ink = LocalContentColor.current
                            Canvas(Modifier.size(22.dp)) {
                                drawLine(ink, Offset(size.width, 0f), Offset(0f, size.height / 2), 2.dp.toPx(), StrokeCap.Round)
                                drawLine(ink, Offset(0f, size.height / 2), Offset(size.width, size.height), 2.dp.toPx(), StrokeCap.Round)
                            }
                        }
                        Text("模型配置", Modifier.semantics { heading() }, style = typography.headlineMedium,
                            fontWeight = FontWeight.SemiBold)
                    }
                    SettingsSection("模型厂商") {
                        SettingsDropdown(
                            selected = if (enabled) bailian else inactive,
                            options = listOf(bailian, inactive),
                            mark = Mark.SPARK,
                            enabled = !busy,
                            onSelect = { enabled = it == bailian },
                        )
                    }
                    val disclosureDuration = motionDuration(Motion.EnterMs)
                    AnimatedVisibility(
                        visible = enabled,
                        enter = fadeIn(tween(disclosureDuration, easing = EaseOutStrong)) +
                            expandVertically(tween(disclosureDuration, easing = EaseOutStrong), expandFrom = Alignment.Top),
                        exit = fadeOut(tween(disclosureDuration, easing = EaseOutStrong)) +
                            shrinkVertically(tween(disclosureDuration, easing = EaseOutStrong), shrinkTowards = Alignment.Top),
                    ) {
                        Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                            SettingsSection("模型配置") {
                                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                                    Text("实时语音模型", style = typography.labelLarge, color = palette.onSurfaceVariant)
                                    SettingsDropdown(voiceModel, enabled = !busy)
                                }
                                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                                    Text("提炼模型", style = typography.labelLarge, color = palette.onSurfaceVariant)
                                    SettingsDropdown(memoryModel, enabled = !busy)
                                }
                            }
                            SettingsSection("连接配置") {
                                Text("实时语音和提炼共用此连接。",
                                    color = palette.onSurfaceVariant, style = typography.bodySmall)
                                ConnectionField(workspace, { workspace = it.take(63) },
                                    label = "业务空间 ID", hint = "输入业务空间 ID",
                                    keyboardOptions = KeyboardOptions(autoCorrectEnabled = false),
                                    enabled = !busy)
                                if (workspaceId.isNotEmpty() && !validWorkspace) {
                                    Text("请输入有效的业务空间 ID。", color = palette.error, style = typography.bodySmall)
                                }
                                ConnectionField(key, { key = it.take(256) }, label = "API Key",
                                    hint = if (showSavedKey) "·".repeat(saved.apiKey.length) else "输入 API Key",
                                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password),
                                    visualTransformation = PasswordVisualTransformation(), enabled = !busy,
                                    trailingIcon = if (showSavedKey || key.isNotEmpty()) {
                                        {
                                            ClearKeyButton(enabled = !busy) {
                                                key = ""
                                                keyCleared = true
                                            }
                                        }
                                    } else null)
                                if (edited.isNotEmpty() && !validKey) {
                                    Text("请输入有效格式的百炼 API Key。", color = palette.error, style = typography.bodySmall)
                                }
                            }
                        }
                    }
                }
                Surface(color = palette.surface) {
                    Column(Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 8.dp),
                        verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        notice?.let {
                            Text(it, Modifier.semantics { liveRegion = LiveRegionMode.Polite },
                                style = typography.bodySmall, color = palette.onSurfaceVariant)
                        }
                        Button(
                            onClick = {
                                val settings = if (enabled) BailianSettings(true, effectiveKey, workspaceId)
                                else BailianSettings(false, saved.apiKey, saved.workspace)
                                onSave(settings)
                            },
                            modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp),
                            enabled = !busy && (!enabled || (validWorkspace && validKey)),
                        ) { Text("保存设置") }
                    }
                }
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun ConnectionField(
    value: String,
    onValueChange: (String) -> Unit,
    label: String,
    hint: String,
    keyboardOptions: KeyboardOptions,
    enabled: Boolean,
    visualTransformation: VisualTransformation = VisualTransformation.None,
    trailingIcon: (@Composable () -> Unit)? = null,
) {
    val palette = MaterialTheme.colorScheme
    val typography = MaterialTheme.typography
    val interaction = remember { MutableInteractionSource() }
    val colors = OutlinedTextFieldDefaults.colors(
        unfocusedBorderColor = palette.outlineVariant,
        disabledBorderColor = palette.outlineVariant,
    )
    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Text(label, style = typography.labelLarge, color = palette.onSurfaceVariant)
        BasicTextField(
            value = value,
            onValueChange = onValueChange,
            modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp)
                .semantics { contentDescription = label },
            textStyle = typography.labelLarge.copy(color = palette.onSurface),
            cursorBrush = SolidColor(palette.primary),
            interactionSource = interaction,
            keyboardOptions = keyboardOptions,
            visualTransformation = visualTransformation,
            singleLine = true,
            enabled = enabled,
        ) { innerTextField ->
            OutlinedTextFieldDefaults.DecorationBox(
                value = value,
                innerTextField = innerTextField,
                enabled = enabled,
                singleLine = true,
                visualTransformation = visualTransformation,
                interactionSource = interaction,
                placeholder = {
                    Text(hint, Modifier.horizontalScroll(rememberScrollState()),
                        style = typography.labelLarge, color = palette.onSurfaceVariant, maxLines = 1)
                },
                trailingIcon = trailingIcon,
                contentPadding = PaddingValues(horizontal = 16.dp, vertical = 8.dp),
                colors = colors,
                container = {
                    OutlinedTextFieldDefaults.Container(
                        enabled = enabled, isError = false, interactionSource = interaction,
                        colors = colors, shape = MaterialTheme.shapes.small,
                    )
                },
            )
        }
    }
}

@Composable
private fun ClearKeyButton(enabled: Boolean, onClick: () -> Unit) {
    IconButton(onClick = onClick, enabled = enabled,
        modifier = Modifier.semantics { contentDescription = "清除 API Key 输入" }) {
        val color = LocalContentColor.current
        Canvas(Modifier.size(18.dp)) {
            val inset = size.width * .27f
            val end = size.width - inset
            val stroke = 1.8.dp.toPx()
            drawLine(color, Offset(inset, inset), Offset(end, end), stroke, StrokeCap.Round)
            drawLine(color, Offset(end, inset), Offset(inset, end), stroke, StrokeCap.Round)
        }
    }
}

@Composable
private fun SettingsSection(title: String, content: @Composable ColumnScope.() -> Unit) {
    GlassPanel(Modifier.fillMaxWidth(), featured = true) {
        Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Text(title, Modifier.semantics { heading() }, style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.SemiBold)
            content()
        }
    }
}

@Composable
private fun SettingsDropdown(
    selected: SettingsOption,
    enabled: Boolean,
    options: List<SettingsOption> = listOf(selected),
    mark: Mark? = null,
    onSelect: (SettingsOption) -> Unit = {},
) {
    var expanded by remember { mutableStateOf(false) }
    var anchorWidth by remember { mutableIntStateOf(0) }
    val duration = motionDuration(160)
    val rotation by animateFloatAsState(if (expanded) 180f else 0f,
        tween(duration, easing = EaseOutStrong), label = "dropdown-arrow")
    val palette = MaterialTheme.colorScheme
    Box(Modifier.fillMaxWidth()) {
        OutlinedButton(
            onClick = { expanded = true },
            modifier = Modifier.fillMaxWidth().heightIn(min = controlHeight).onSizeChanged { anchorWidth = it.width },
            enabled = enabled,
            shape = MaterialTheme.shapes.small,
            border = BorderStroke(1.dp, palette.outlineVariant),
            contentPadding = PaddingValues(horizontal = 16.dp, vertical = 8.dp),
        ) {
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp), verticalAlignment = Alignment.CenterVertically) {
                mark?.let { MarkTile(it) }
                AnimatedContent(selected, Modifier.weight(1f), transitionSpec = {
                    fadeIn(tween(duration, easing = EaseOutStrong)) togetherWith fadeOut(tween(duration, easing = EaseOutStrong))
                }, label = "dropdown-selection") { option ->
                    DropdownLabel(option, showDetail = false)
                }
                Canvas(Modifier.size(14.dp).graphicsLayer { rotationZ = rotation }) {
                    val middleY = size.height * .42f
                    val offset = size.width * .26f
                    val centerX = size.width / 2
                    val from = middleY - offset / 2
                    val to = middleY + offset / 2
                    drawLine(palette.primary, Offset(centerX - offset, from), Offset(centerX, to), 1.65.dp.toPx(), StrokeCap.Round)
                    drawLine(palette.primary, Offset(centerX, to), Offset(centerX + offset, from), 1.65.dp.toPx(), StrokeCap.Round)
                }
            }
        }
        DropdownMenu(expanded = expanded, onDismissRequest = { expanded = false },
            modifier = Modifier.width(with(LocalDensity.current) { anchorWidth.toDp() })) {
            options.forEach { option ->
                val active = option == selected
                DropdownMenuItem(
                    text = { DropdownLabel(option) },
                    trailingIcon = if (active) ({ Text("✓", color = palette.primary) }) else null,
                    onClick = {
                        expanded = false
                        onSelect(option)
                    },
                    modifier = Modifier.semantics { this.selected = active },
                )
            }
        }
    }
}

@Composable
private fun DropdownLabel(option: SettingsOption, showDetail: Boolean = true, modifier: Modifier = Modifier) {
    Column(modifier, verticalArrangement = Arrangement.spacedBy(1.dp)) {
        Text(option.label, maxLines = 1, style = MaterialTheme.typography.labelLarge)
        if (showDetail) option.detail?.let {
            Text(it, maxLines = 1, style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}
