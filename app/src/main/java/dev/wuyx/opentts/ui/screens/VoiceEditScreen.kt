package dev.wuyx.opentts.ui.screens

import android.Manifest
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.foundation.BorderStroke
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.RangeSlider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.Saver
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import dev.wuyx.opentts.R
import dev.wuyx.opentts.data.NoiseLevel
import dev.wuyx.opentts.data.VoiceProfile
import dev.wuyx.opentts.engine.AudioDecoder
import dev.wuyx.opentts.engine.Pcm
import dev.wuyx.opentts.engine.ReferenceProcessor
import dev.wuyx.opentts.ui.MainViewModel
import dev.wuyx.opentts.ui.icons.AppIcons
import dev.wuyx.opentts.ui.theme.MonoLarge
import dev.wuyx.opentts.ui.theme.MonoSmall
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import java.io.File
import java.util.Locale
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.roundToInt

private val LANGUAGES = listOf("auto", "zh-CN", "zh-TW", "yue", "en-US")
private val DraftSaver = Saver<VoiceProfile, String>(
    save = { Json.encodeToString(VoiceProfile.serializer(), it) },
    restore = { runCatching { Json.decodeFromString(VoiceProfile.serializer(), it) }.getOrNull() },
)

/**
 * "Create voice" / "Edit voice": the reference clip first (import or record, then trim and process),
 * then parameters, with the save action pinned under the thumb. The draft survives rotation.
 */
@Composable
fun VoiceEditScreen(vm: MainViewModel, id: String, onDone: () -> Unit) {
    val voices by vm.voices.collectAsState()
    val groups by vm.groups.collectAsState()
    val recording by vm.recording.collectAsState()
    val pocketInstalled by vm.pocketStatus.collectAsState()
    val pokkaInstalled by vm.pokkaStatus.collectAsState()
    val existing = voices.firstOrNull { it.id == id }
    val draft = rememberSaveable(stateSaver = DraftSaver) { mutableStateOf(existing ?: VoiceProfile(id = id, name = "")) }
    var trimStart by rememberSaveable { mutableStateOf(draft.value.trimStart) }
    var trimEnd by rememberSaveable { mutableStateOf(draft.value.trimEnd) }
    var decoded by remember { mutableStateOf<Pcm?>(null) }
    var sourceRate by rememberSaveable { mutableStateOf<Int?>(null) }
    var processedDuration by rememberSaveable { mutableStateOf<Float?>(null) }
    var processing by remember { mutableStateOf(false) }
    var pickGroup by remember { mutableStateOf(false) }
    var pickLanguage by remember { mutableStateOf(false) }
    var recordOpen by rememberSaveable { mutableStateOf(false) }
    var recordSecs by remember { mutableStateOf(0f) }
    val scope = rememberCoroutineScope()
    val ctx = LocalContext.current
    val scheme = MaterialTheme.colorScheme

    val src = draft.value.originalAudioPath.takeIf { it.isNotBlank() }?.let(::File)?.takeIf { it.exists() }
    LaunchedEffect(id, src?.absolutePath) {
        val f = src ?: return@LaunchedEffect
        val pcm = withContext(Dispatchers.IO) { vm.synth.refProcessor.decode(f) } ?: return@LaunchedEffect
        decoded = pcm; sourceRate = pcm.sampleRate
        if (trimEnd <= 0f) trimEnd = pcm.samples.size.toFloat() / pcm.sampleRate
    }

    fun load(file: File, pcm: Pcm) {
        decoded = pcm; sourceRate = pcm.sampleRate
        trimStart = 0f; trimEnd = pcm.samples.size.toFloat() / pcm.sampleRate
        draft.value = draft.value.copy(originalAudioPath = file.absolutePath)
        if (pcm.samples.size.toFloat() / pcm.sampleRate > ReferenceProcessor.MAX_SECONDS) {
            vm.showMessage(ctx.getString(R.string.edit_too_long, ReferenceProcessor.MAX_SECONDS.toInt()))
        }
        if (pcm.truncated) vm.showMessage(ctx.getString(R.string.edit_video_truncated, AudioDecoder.VIDEO_MAX_SECONDS.toInt()))
    }

    val picker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        uri?.let { u -> scope.launch { vm.importAudio(id, u)?.let { (f, p) -> load(f, p) } ?: vm.showMessage(ctx.getString(R.string.edit_processing_failed)) } }
    }
    val micPermission = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        if (granted) recordOpen = true else vm.showMessage(ctx.getString(R.string.edit_record_permission))
    }
    LaunchedEffect(recording) {
        val f = recording
        if (f != null) {
            var ticks = 0
            while (vm.recording.value != null && ticks < ReferenceProcessor.MAX_SECONDS.toInt() * 10) { delay(100); ticks++; recordSecs = ticks / 10f }
            vm.stopRecording()
            recordOpen = false
            delay(150)
            val pcm = vm.synth.refProcessor.decode(f)
            if (pcm != null) load(f, pcm)
        } else recordSecs = 0f
    }

    val total = decoded?.let { it.samples.size.toFloat() / it.sampleRate } ?: 0f
    val keep = trimEnd - trimStart
    val rate = sourceRate

    Column(Modifier.fillMaxSize()) {
        Column(Modifier.fillMaxWidth().weight(1f).verticalScroll(rememberScrollState()).padding(bottom = 24.dp)) {
         ContentWidth {
            Text(stringResource(R.string.edit_subtitle), style = MaterialTheme.typography.bodyMedium, color = scheme.onSurfaceVariant, modifier = Modifier.padding(horizontal = ScreenPadding + 4.dp, vertical = 8.dp))

            // ---- 1. reference audio -------------------------------------------------------------------------------
            SectionLabel(stringResource(R.string.edit_section_audio))
            Panel {
                Row(Modifier.fillMaxWidth().padding(16.dp), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    SourceTile(AppIcons.Folder, stringResource(R.string.edit_select_file), Modifier.weight(1f), onClick = { picker.launch(arrayOf("audio/*", "video/*")) })
                    SourceTile(AppIcons.Mic, stringResource(R.string.edit_record), Modifier.weight(1f), onClick = { micPermission.launch(Manifest.permission.RECORD_AUDIO) })
                }
                if (src == null || decoded == null || rate == null) {
                    Text(stringResource(R.string.edit_section_audio_body), style = MaterialTheme.typography.bodyMedium, color = scheme.onSurfaceVariant, modifier = Modifier.padding(start = 16.dp, end = 16.dp, bottom = 16.dp))
                } else {
                    HorizontalDividerPadding()
                    PanelRow(
                        title = stringResource(R.string.edit_audio_ready, src.name), titleStyle = MaterialTheme.typography.bodyLarge,
                        body = stringResource(when { rate == ReferenceProcessor.TARGET_RATE -> R.string.edit_source_native; rate > ReferenceProcessor.TARGET_RATE -> R.string.edit_source_resampled; else -> R.string.edit_source_low }, rate / 1000),
                        leading = { Icon(Icons.Default.CheckCircle, contentDescription = null, tint = scheme.tertiary, modifier = Modifier.size(22.dp)) }, divider = false,
                    )
                    if (total > ReferenceProcessor.MAX_RECOMMENDED) {
                        Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth().padding(start = 16.dp, end = 8.dp)) {
                            Text(stringResource(R.string.edit_long_audio_hint, total), style = MaterialTheme.typography.bodyMedium, modifier = Modifier.weight(1f))
                            TextAction(stringResource(R.string.edit_auto_suggest)) { vm.suggestClip(src) { r -> if (r.isNotEmpty()) { trimStart = r[0]; trimEnd = r[1] } } }
                        }
                    }
                    Column(Modifier.padding(horizontal = 16.dp, vertical = 12.dp).fillMaxWidth().clip(ControlShape).background(scheme.surfaceContainerHigh).padding(12.dp)) {
                        Text(stringResource(R.string.edit_keep_range, trimStart, trimEnd, keep, total), style = MaterialTheme.typography.titleSmall, color = scheme.onSurface)
                        Spacer(Modifier.height(8.dp))
                        WaveformTrim(decoded!!, trimStart, trimEnd) { s, e -> trimStart = s; trimEnd = e }
                        RangeSlider(
                            value = trimStart..trimEnd, onValueChange = { r -> trimStart = r.start; trimEnd = r.endInclusive }, valueRange = 0f..total.coerceAtLeast(0.1f),
                            colors = SliderDefaults.colors(inactiveTrackColor = scheme.surfaceContainerHighest),
                        )
                        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                            Text("0.0s", style = MonoSmall, color = scheme.onSurfaceVariant)
                            Text(
                                stringResource(R.string.edit_recommended_range), style = MaterialTheme.typography.labelMedium,
                                color = if (keep > ReferenceProcessor.MAX_RECOMMENDED) scheme.error else scheme.onSurfaceVariant,
                                modifier = Modifier.weight(1f), textAlign = androidx.compose.ui.text.style.TextAlign.Center, maxLines = 2,
                            )
                            Text(String.format(Locale.US, "%.1fs", total), style = MonoSmall, color = scheme.onSurfaceVariant)
                        }
                        Spacer(Modifier.height(8.dp))
                        TonalButton(stringResource(R.string.edit_preview_clip), onClick = { vm.previewClip(src, trimStart, trimEnd) }, icon = Icons.Default.PlayArrow)
                        processedDuration?.let { Text("✓ ${"%.1f".format(it)} s · 24 kHz", style = MonoSmall, color = scheme.primary, modifier = Modifier.padding(top = 10.dp)) }
                    }
                    Spacer(Modifier.height(12.dp))
                }
            }

            // ---- 2. parameters -------------------------------------------------------------------------------------
            SectionLabel(stringResource(R.string.edit_section_params))
            Panel {
                Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    OutlinedTextField(draft.value.name, { draft.value = draft.value.copy(name = it) }, label = { Text(stringResource(R.string.edit_name)) }, singleLine = true, shape = ControlShape, modifier = Modifier.fillMaxWidth())
                    OutlinedTextField(
                        draft.value.promptText, { draft.value = draft.value.copy(promptText = it) }, label = { Text(stringResource(R.string.edit_prompt_text)) },
                        supportingText = { Text(stringResource(R.string.edit_prompt_hint)) }, shape = ControlShape, modifier = Modifier.fillMaxWidth(), minLines = 2,
                    )
                }
                HorizontalDividerPadding()
                val langLabel = languageLabel(draft.value.language)
                PanelRow(title = stringResource(R.string.edit_language), value = if (draft.value.language == "auto") stringResource(R.string.edit_language_auto) else langLabel, onClick = { pickLanguage = true })
                Column(Modifier.padding(horizontal = 16.dp, vertical = 12.dp)) {
                    Text(stringResource(R.string.edit_precision), style = MaterialTheme.typography.titleMedium)
                    Text(stringResource(R.string.edit_precision_body), style = MaterialTheme.typography.bodySmall, color = scheme.onSurfaceVariant)
                    Spacer(Modifier.height(8.dp))
                    Stepper(draft.value.numSteps, { draft.value = draft.value.copy(numSteps = it) }, min = 1, max = 20)
                }
                HorizontalDividerPadding()
                val groupName = groups.firstOrNull { it.id == draft.value.groupId }?.membershipName ?: ""
                PanelRow(title = stringResource(R.string.edit_group), value = groupName, onClick = { pickGroup = true })
                SliderRow(stringResource(R.string.edit_speed), draft.value.speed, 0.7f..1.4f, "${"%.2f".format(draft.value.speed)}x") { draft.value = draft.value.copy(speed = it) }
                SliderRow(stringResource(R.string.edit_gain), draft.value.gain, 0.5f..1.5f, "${(draft.value.gain * 100).roundToInt()}%") { draft.value = draft.value.copy(gain = it) }
            }

            // ---- advanced processing: always open, kept last because most clips never need it -----------------------
            SectionLabel(stringResource(R.string.edit_advanced))
            Panel {
                Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Text(stringResource(R.string.edit_advanced_body), style = MaterialTheme.typography.bodyMedium, color = scheme.onSurfaceVariant)
                    Text(stringResource(R.string.edit_noise_reduction), style = MaterialTheme.typography.titleSmall)
                    Text(stringResource(R.string.edit_noise_body), style = MaterialTheme.typography.bodySmall, color = scheme.onSurfaceVariant)
                    SegmentedRow(
                        listOf(NoiseLevel.OFF to stringResource(R.string.nr_off), NoiseLevel.LIGHT to stringResource(R.string.nr_light), NoiseLevel.STANDARD to stringResource(R.string.nr_standard), NoiseLevel.STRONG to stringResource(R.string.nr_strong)),
                        selected = draft.value.noiseReduction,
                    ) { draft.value = draft.value.copy(noiseReduction = it) }
                    ToggleRow(stringResource(R.string.edit_silence_trim), stringResource(R.string.edit_silence_body), draft.value.silenceTrim, divider = false) { draft.value = draft.value.copy(silenceTrim = it) }
                    Text(stringResource(R.string.edit_processing_order), style = MaterialTheme.typography.bodySmall, color = scheme.onSurfaceVariant)
                }
            }
         }
        }

        // ---- pinned action bar ---------------------------------------------------------------------------------------
        Surface(color = scheme.surface, border = BorderStroke(1.dp, scheme.outlineVariant)) {
            ContentWidth {
            Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 12.dp), horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.CenterVertically) {
                TextAction(stringResource(R.string.edit_discard), onClick = onDone)
                PrimaryButton(
                    stringResource(if (processing) R.string.edit_processing else R.string.edit_save_enable),
                    icon = if (processing) null else Icons.Default.Check,
                    enabled = draft.value.name.isNotBlank() && !processing &&
                        (src != null || existing?.refAudioPath?.isNotBlank() == true) && (draft.value.promptText.isNotBlank() || pocketInstalled is dev.wuyx.opentts.engine.ModelManager.Status.Ready || pokkaInstalled is dev.wuyx.opentts.engine.ModelManager.Status.Ready),
                    onClick = {
                        scope.launch {
                            processing = true
                            try {
                                var v = draft.value.copy(trimStart = trimStart, trimEnd = trimEnd)
                                // With a source clip the processed ref.wav is rebuilt from the current trim and noise settings.
                                src?.let { source ->
                                    val r = vm.processReference(id, source, trimStart, trimEnd, v.noiseReduction, v.silenceTrim)
                                    v = v.copy(refAudioPath = File(vm.store.voiceDir(id), "ref.wav").absolutePath)
                                    processedDuration = r.durationSec
                                }
                                vm.saveVoice(v)
                                if (vm.defaultVoiceId.value.isBlank()) vm.setDefaultVoice(v.id)
                                onDone()
                            } catch (e: Exception) {
                                vm.showMessage(e.message ?: vm.getMessage(R.string.error_unknown))
                            } finally {
                                processing = false
                            }
                        }
                    },
                    modifier = Modifier.weight(1f),
                )
            }
            }
        }
    }

    // ---- dialogs -----------------------------------------------------------------------------------------------
    if (pickGroup) {
        PickerDialog(stringResource(R.string.edit_group), groups, groups.firstOrNull { it.id == draft.value.groupId }, { it.membershipName }, { draft.value = draft.value.copy(groupId = it.id); pickGroup = false }, { pickGroup = false })
    }
    if (pickLanguage) {
        val auto = stringResource(R.string.edit_language_auto)
        val labels = LANGUAGES.associateWith { if (it == "auto") auto else languageLabel(it) }
        PickerDialog(stringResource(R.string.edit_language), LANGUAGES, draft.value.language, { labels[it].orEmpty() }, { draft.value = draft.value.copy(language = it); pickLanguage = false }, { pickLanguage = false })
    }
    if (recordOpen) RecordSheet(recording != null, recordSecs, onStart = { vm.startRecording(id) }, onStop = { vm.stopRecording() }, onDismiss = { vm.stopRecording(); recordOpen = false })
}

/** One of the two ways to bring in a clip: an outlined tile with its icon and verb. */
@Composable
private fun SourceTile(icon: ImageVector, label: String, modifier: Modifier = Modifier, onClick: () -> Unit) {
    Surface(onClick = onClick, modifier = modifier, shape = ControlShape, color = MaterialTheme.colorScheme.surface, border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline)) {
        Column(Modifier.fillMaxWidth().heightIn(min = 88.dp).padding(vertical = 14.dp), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Icon(icon, contentDescription = null, tint = MaterialTheme.colorScheme.primary, modifier = Modifier.size(26.dp))
            Text(label, style = MaterialTheme.typography.labelLarge, maxLines = 1)
        }
    }
}

/** Recording runs in a sheet: a running clock in mono digits, the live state in words, and the one button that flips between start and stop. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun RecordSheet(recording: Boolean, secs: Float, onStart: () -> Unit, onStop: () -> Unit, onDismiss: () -> Unit) {
    val scheme = MaterialTheme.colorScheme
    ModalBottomSheet(onDismissRequest = onDismiss, sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true), shape = SheetShape, containerColor = scheme.surface) {
        Column(Modifier.fillMaxWidth().padding(horizontal = 24.dp).padding(bottom = 32.dp), horizontalAlignment = Alignment.CenterHorizontally) {
            Text(stringResource(R.string.edit_record_title), style = MaterialTheme.typography.headlineSmall)
            Spacer(Modifier.height(6.dp))
            Text(stringResource(R.string.edit_record_body), style = MaterialTheme.typography.bodyMedium, color = scheme.onSurfaceVariant, textAlign = androidx.compose.ui.text.style.TextAlign.Center)
            Spacer(Modifier.height(24.dp))
            Box(Modifier.size(72.dp).clip(CircleShape).background(if (recording) scheme.errorContainer else scheme.surfaceContainerHigh), contentAlignment = Alignment.Center) {
                Icon(AppIcons.Mic, contentDescription = null, tint = if (recording) scheme.error else scheme.onSurfaceVariant, modifier = Modifier.size(32.dp))
            }
            Spacer(Modifier.height(16.dp))
            val s = secs.toInt(); val tenths = ((secs - s) * 10).toInt()
            Text(String.format(Locale.US, "%02d:%02d.%d", s / 60, s % 60, tenths), style = MonoLarge.copy(fontSize = MaterialTheme.typography.headlineMedium.fontSize, lineHeight = MaterialTheme.typography.headlineMedium.lineHeight), color = scheme.onSurface)
            Text(
                if (recording) "● " + stringResource(R.string.edit_recording) else stringResource(R.string.edit_record_ready),
                style = MaterialTheme.typography.labelLarge, color = if (recording) scheme.error else scheme.onSurfaceVariant, modifier = Modifier.padding(top = 4.dp),
            )
            Spacer(Modifier.height(24.dp))
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                OutlinedAppButton(stringResource(R.string.action_cancel), onClick = onDismiss, modifier = Modifier.weight(1f))
                PrimaryButton(stringResource(if (recording) R.string.edit_record_stop else R.string.edit_record_start), onClick = if (recording) onStop else onStart, icon = if (recording) AppIcons.Stop else AppIcons.Mic, modifier = Modifier.weight(1f))
            }
        }
    }
}

/** Waveform with a tinted selected region; tap nearer a handle to move it. Fine adjustment happens on the RangeSlider below. */
@Composable
fun WaveformTrim(pcm: Pcm, start: Float, end: Float, onRange: (Float, Float) -> Unit) {
    val scheme = MaterialTheme.colorScheme
    val bars = remember(pcm) { wavePeaks(pcm.samples, 140) }
    val total = pcm.samples.size.toFloat() / pcm.sampleRate
    Canvas(
        Modifier.fillMaxWidth().height(120.dp).clip(ControlShape).background(scheme.surface)
            .pointerInput(total) {
                detectTapGestures { off ->
                    val t = (off.x / size.width * total).coerceIn(0f, total)
                    if (abs(t - start) < abs(t - end)) onRange(t.coerceIn(0f, (end - 0.2f).coerceAtLeast(0f)), end)
                    else onRange(start, t.coerceIn((start + 0.2f).coerceAtMost(total), total))
                }
            },
    ) {
        val w = size.width / bars.size.coerceAtLeast(1)
        val selL = start / total.coerceAtLeast(0.01f) * size.width
        val selR = end / total.coerceAtLeast(0.01f) * size.width
        drawRect(color = scheme.primary.copy(alpha = 0.12f), topLeft = Offset(selL, 0f), size = Size(selR - selL, size.height))
        val mid = size.height / 2
        val idle = scheme.onSurfaceVariant.copy(alpha = 0.45f)
        bars.forEachIndexed { i, p ->
            val x = i * w + w / 2
            val bh = max(3f, p * size.height * 0.86f)
            drawLine(color = if (x >= selL && x <= selR) scheme.primary else idle, start = Offset(x, mid - bh / 2), end = Offset(x, mid + bh / 2), strokeWidth = w * 0.6f, cap = androidx.compose.ui.graphics.StrokeCap.Round)
        }
        listOf(selL, selR).forEach { x ->
            drawRect(color = scheme.primary, topLeft = Offset(x - 1.5.dp.toPx(), 0f), size = Size(3.dp.toPx(), size.height))
            drawRoundRect(color = scheme.primary, topLeft = Offset(x - 7.dp.toPx(), mid - 11.dp.toPx()), size = Size(14.dp.toPx(), 22.dp.toPx()), cornerRadius = androidx.compose.ui.geometry.CornerRadius(4.dp.toPx(), 4.dp.toPx()))
        }
    }
}

@Composable
private fun HorizontalDividerPadding() = androidx.compose.material3.HorizontalDivider(Modifier.padding(start = 16.dp), color = MaterialTheme.colorScheme.outlineVariant)
