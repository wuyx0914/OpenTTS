package dev.wuyx.opentts.ui.screens

import android.provider.Settings
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Clear
import androidx.compose.material.icons.filled.Info
import androidx.compose.material.icons.filled.Warning
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.FilledTonalIconButton
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.RadioButton
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import dev.wuyx.opentts.R
import dev.wuyx.opentts.engine.Pcm
import dev.wuyx.opentts.ui.theme.MonoMedium
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.util.concurrent.ConcurrentHashMap
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.sin

val ScreenPadding = 16.dp
val ControlShape = RoundedCornerShape(10.dp)
val PanelShape = RoundedCornerShape(16.dp)
val SheetShape = RoundedCornerShape(24.dp)

/** True when the user turned animations off in the system; every decorative motion gets an instant path instead. */
@Composable
fun rememberReducedMotion(): Boolean {
    val ctx = LocalContext.current
    return remember { Settings.Global.getFloat(ctx.contentResolver, Settings.Global.ANIMATOR_DURATION_SCALE, 1f) == 0f }
}

/** The app theme (not the system appearance) decides whether we are on a dark surface. */
@Composable
fun isAppDarkTheme(): Boolean = MaterialTheme.colorScheme.background.luminance() < 0.5f

/** Caps content width on wide windows so forms and lists never stretch across a tablet. */
@Composable
fun ContentWidth(modifier: Modifier = Modifier, content: @Composable ColumnScope.() -> Unit) {
    Box(modifier.fillMaxWidth(), contentAlignment = Alignment.TopCenter) {
        Column(Modifier.widthIn(max = 640.dp), content = content)
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun AppTopBar(title: String, modifier: Modifier = Modifier, navigationIcon: (@Composable () -> Unit)? = null, actions: @Composable RowScope.() -> Unit = {}) {
    TopAppBar(
        title = { Text(title, style = MaterialTheme.typography.headlineSmall, maxLines = 1, overflow = TextOverflow.Ellipsis) },
        navigationIcon = { navigationIcon?.invoke() },
        actions = actions,
        colors = TopAppBarDefaults.topAppBarColors(containerColor = MaterialTheme.colorScheme.background),
        modifier = modifier,
    )
}

@Composable
fun SectionLabel(text: String, modifier: Modifier = Modifier) {
    Text(
        text, modifier = modifier.padding(start = ScreenPadding + 4.dp, end = ScreenPadding, top = 20.dp, bottom = 8.dp),
        style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant,
    )
}

/** The one grouping surface: a hairline border, no shadow, and nothing nested inside it. */
@Composable
fun Panel(modifier: Modifier = Modifier, content: @Composable ColumnScope.() -> Unit) {
    Surface(
        modifier = modifier.fillMaxWidth().padding(start = ScreenPadding, end = ScreenPadding, bottom = 12.dp), shape = PanelShape,
        color = MaterialTheme.colorScheme.surface, border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
    ) {
        Column(Modifier.padding(vertical = 4.dp), content = content)
    }
}

@Composable
fun PanelRow(
    title: String? = null, body: String? = null, value: String? = null, modifier: Modifier = Modifier,
    leading: (@Composable () -> Unit)? = null, trailing: (@Composable () -> Unit)? = null,
    onClick: (() -> Unit)? = null, divider: Boolean = true,
    titleStyle: TextStyle = MaterialTheme.typography.titleMedium, titleColor: Color = MaterialTheme.colorScheme.onSurface,
) {
    val click = if (onClick != null) Modifier.clickable(onClick = onClick) else Modifier
    Column(modifier.fillMaxWidth()) {
        Row(
            Modifier.fillMaxWidth().then(click).heightIn(min = 56.dp).padding(horizontal = 16.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            if (leading != null) { Box(Modifier.size(40.dp), contentAlignment = Alignment.Center) { leading() }; Spacer(Modifier.width(12.dp)) }
            Column(Modifier.weight(1f, fill = value == null)) {
                if (title != null) Text(title, style = titleStyle, color = titleColor, maxLines = 2, overflow = TextOverflow.Ellipsis)
                if (body != null) Text(body, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(top = 2.dp))
            }
            if (value != null) { Spacer(Modifier.width(12.dp)); Text(value, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis) }
            if (trailing != null) { Spacer(Modifier.width(12.dp)); trailing() }
        }
        if (divider) HorizontalDivider(Modifier.padding(start = 16.dp), color = MaterialTheme.colorScheme.outlineVariant)
    }
}

/** A row that leads somewhere: icon, title, optional value, chevron. */
@Composable
fun NavRow(
    icon: ImageVector?, title: String, body: String? = null, value: String? = null,
    divider: Boolean = true, modifier: Modifier = Modifier, onClick: () -> Unit,
) {
    PanelRow(
        title = title, body = body, onClick = onClick, divider = divider, modifier = modifier,
        leading = icon?.let { { Icon(it, contentDescription = null, tint = MaterialTheme.colorScheme.primary, modifier = Modifier.size(22.dp)) } },
        trailing = {
            Row(verticalAlignment = Alignment.CenterVertically) {
                if (value != null) Text(value, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1)
                Icon(Icons.AutoMirrored.Filled.KeyboardArrowRight, contentDescription = null, tint = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.size(20.dp))
            }
        },
    )
}

/** The whole row is the switch (Role.Switch on the row; the Switch is only the indicator). */
@Composable
fun ToggleRow(title: String, body: String?, checked: Boolean, divider: Boolean = true, enabled: Boolean = true, modifier: Modifier = Modifier, onChange: (Boolean) -> Unit) {
    val click = Modifier.toggleable(value = checked, role = Role.Switch, enabled = enabled, onValueChange = onChange)
    Column(modifier.fillMaxWidth()) {
        Row(
            Modifier.fillMaxWidth().then(click).heightIn(min = 56.dp).padding(horizontal = 16.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Column(Modifier.weight(1f)) {
                Text(title, style = MaterialTheme.typography.titleMedium, color = if (enabled) MaterialTheme.colorScheme.onSurface else MaterialTheme.colorScheme.onSurface.copy(alpha = 0.38f))
                if (body != null) Text(body, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(top = 2.dp))
            }
            Spacer(Modifier.width(12.dp))
            Switch(checked = checked, onCheckedChange = null, enabled = enabled)
        }
        if (divider) HorizontalDivider(Modifier.padding(start = 16.dp), color = MaterialTheme.colorScheme.outlineVariant)
    }
}

@Composable
fun SliderRow(label: String, value: Float, range: ClosedFloatingPointRange<Float>, valueText: String, modifier: Modifier = Modifier, onChange: (Float) -> Unit) {
    Column(modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 4.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.padding(top = 6.dp)) {
            Text(label, style = MaterialTheme.typography.titleMedium, modifier = Modifier.weight(1f))
            Text(valueText, style = MonoMedium, color = MaterialTheme.colorScheme.primary)
        }
        Slider(
            value = value, onValueChange = onChange, valueRange = range,
            colors = SliderDefaults.colors(inactiveTrackColor = MaterialTheme.colorScheme.surfaceContainerHighest),
        )
    }
}

@Composable
fun <T> SegmentedRow(options: List<Pair<T, String>>, selected: T, modifier: Modifier = Modifier, onSelect: (T) -> Unit) {
    SingleChoiceSegmentedButtonRow(modifier.fillMaxWidth()) {
        options.forEachIndexed { i, (value, label) ->
            SegmentedButton(
                selected = value == selected,
                onClick = { onSelect(value) },
                shape = SegmentedButtonDefaults.itemShape(index = i, count = options.size),
                label = { Text(label, style = MaterialTheme.typography.labelLarge, maxLines = 1) },
                icon = { if (value == selected) Icon(Icons.Default.Check, contentDescription = null, modifier = Modifier.size(16.dp)) },
                colors = SegmentedButtonDefaults.colors(
                    activeContainerColor = MaterialTheme.colorScheme.primaryContainer,
                    activeContentColor = MaterialTheme.colorScheme.onPrimaryContainer,
                    inactiveContainerColor = MaterialTheme.colorScheme.surface,
                    inactiveContentColor = MaterialTheme.colorScheme.onSurface,
                ),
            )
        }
    }
}

/** − / value / + with a large tabular figure; the buttons disable at the bounds. */
@Composable
fun Stepper(value: Int, onChange: (Int) -> Unit, min: Int, max: Int, modifier: Modifier = Modifier) {
    Row(modifier, verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        FilledTonalIconButton(onClick = { onChange((value - 1).coerceAtLeast(min)) }, enabled = value > min) { Text("−", style = MaterialTheme.typography.titleLarge) }
        Text("$value", style = MaterialTheme.typography.headlineMedium.copy(fontFeatureSettings = "tnum"), modifier = Modifier.widthIn(min = 64.dp), textAlign = TextAlign.Center)
        FilledTonalIconButton(onClick = { onChange((value + 1).coerceAtMost(max)) }, enabled = value < max) { Text("+", style = MaterialTheme.typography.titleLarge) }
    }
}

@Composable
fun PrimaryButton(text: String, modifier: Modifier = Modifier, enabled: Boolean = true, icon: ImageVector? = null, onClick: () -> Unit) {
    Button(onClick = onClick, modifier = modifier.heightIn(min = 52.dp), shape = ControlShape, enabled = enabled) {
        if (icon != null) { Icon(icon, contentDescription = null, modifier = Modifier.size(18.dp)); Spacer(Modifier.width(8.dp)) }
        Text(text, style = MaterialTheme.typography.labelLarge, maxLines = 1)
    }
}

@Composable
fun TonalButton(text: String, modifier: Modifier = Modifier, enabled: Boolean = true, icon: ImageVector? = null, onClick: () -> Unit) {
    FilledTonalButton(onClick = onClick, modifier = modifier.heightIn(min = 48.dp), shape = ControlShape, enabled = enabled) {
        if (icon != null) { Icon(icon, contentDescription = null, modifier = Modifier.size(18.dp)); Spacer(Modifier.width(8.dp)) }
        Text(text, style = MaterialTheme.typography.labelLarge, maxLines = 1)
    }
}

@Composable
fun OutlinedAppButton(text: String, modifier: Modifier = Modifier, enabled: Boolean = true, icon: ImageVector? = null, onClick: () -> Unit) {
    OutlinedButton(onClick = onClick, modifier = modifier.heightIn(min = 48.dp), shape = ControlShape, enabled = enabled) {
        if (icon != null) { Icon(icon, contentDescription = null, modifier = Modifier.size(18.dp)); Spacer(Modifier.width(8.dp)) }
        Text(text, style = MaterialTheme.typography.labelLarge, maxLines = 1)
    }
}

@Composable
fun TextAction(text: String, modifier: Modifier = Modifier, enabled: Boolean = true, destructive: Boolean = false, onClick: () -> Unit) {
    TextButton(
        onClick = onClick, modifier = modifier.heightIn(min = 48.dp), enabled = enabled,
        colors = ButtonDefaults.textButtonColors(contentColor = if (destructive) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.primary),
    ) { Text(text, style = MaterialTheme.typography.labelLarge, maxLines = 1) }
}

enum class BadgeTone { ACCENT, NEUTRAL, GOOD, WARN, BAD }

/** A small label; the text inside carries the meaning, the tone only repeats it. */
@Composable
fun StatusBadge(text: String, tone: BadgeTone = BadgeTone.NEUTRAL, modifier: Modifier = Modifier) {
    val scheme = MaterialTheme.colorScheme
    val dark = isAppDarkTheme()
    val (bg, fg) = when (tone) {
        BadgeTone.ACCENT -> scheme.primary to scheme.onPrimary
        BadgeTone.NEUTRAL -> scheme.surfaceContainerHighest to scheme.onSurface
        BadgeTone.GOOD -> scheme.tertiaryContainer to scheme.onTertiaryContainer
        BadgeTone.WARN -> (if (dark) Color(0xFF3B2A12) else Color(0xFFFFF1DC)) to (if (dark) Color(0xFFFFCF8A) else Color(0xFF7A4600))
        BadgeTone.BAD -> scheme.errorContainer to scheme.onErrorContainer
    }
    Surface(modifier, shape = RoundedCornerShape(8.dp), color = bg) {
        Text(text, style = MaterialTheme.typography.labelMedium, color = fg, modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp), maxLines = 1)
    }
}

enum class NoticeTone { INFO, GOOD, WARN, BAD }

/** Inline message with an icon, so the tone is readable without color. */
@Composable
fun Notice(text: String, tone: NoticeTone = NoticeTone.INFO, modifier: Modifier = Modifier, action: (@Composable () -> Unit)? = null) {
    val scheme = MaterialTheme.colorScheme
    val dark = isAppDarkTheme()
    val (bg, fg, glyph) = when (tone) {
        NoticeTone.INFO -> Triple(scheme.surfaceContainerHigh, scheme.onSurface, Icons.Default.Info)
        NoticeTone.GOOD -> Triple(scheme.tertiaryContainer, scheme.onTertiaryContainer, Icons.Default.CheckCircle)
        NoticeTone.WARN -> Triple(if (dark) Color(0xFF3B2A12) else Color(0xFFFFF1DC), if (dark) Color(0xFFFFCF8A) else Color(0xFF7A4600), Icons.Default.Warning)
        NoticeTone.BAD -> Triple(scheme.errorContainer, scheme.onErrorContainer, Icons.Default.Clear)
    }
    Surface(modifier.fillMaxWidth(), shape = ControlShape, color = bg) {
        Row(Modifier.padding(start = 14.dp, end = if (action != null) 8.dp else 14.dp, top = 12.dp, bottom = 12.dp), verticalAlignment = Alignment.CenterVertically) {
            Icon(glyph, contentDescription = null, tint = fg, modifier = Modifier.size(18.dp))
            Spacer(Modifier.width(10.dp))
            Text(text, color = fg, style = MaterialTheme.typography.bodyMedium, modifier = Modifier.weight(1f))
            if (action != null) { Spacer(Modifier.width(8.dp)); action() }
        }
    }
}

@Composable
fun ConfirmDialog(title: String, body: String?, confirm: String, onConfirm: () -> Unit, onDismiss: () -> Unit, dismiss: String? = null, destructive: Boolean = true) {
    AlertDialog(
        onDismissRequest = onDismiss, shape = MaterialTheme.shapes.large,
        title = { Text(title, style = MaterialTheme.typography.headlineSmall) },
        text = body?.let { { Text(it, style = MaterialTheme.typography.bodyMedium) } },
        confirmButton = {
            TextButton(onClick = { onConfirm(); onDismiss() }, colors = ButtonDefaults.textButtonColors(contentColor = if (destructive) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.primary)) { Text(confirm) }
        },
        dismissButton = dismiss?.let { { TextButton(onClick = onDismiss) { Text(it) } } },
    )
}

/** Single-choice list as a dialog: a radio row per option, empty state when there is nothing to pick. */
@Composable
fun <T> PickerDialog(
    title: String, options: List<T>, selected: T?, label: (T) -> String, onSelect: (T) -> Unit, onDismiss: () -> Unit,
    emptyText: String? = null,
) {
    AlertDialog(
        onDismissRequest = onDismiss, shape = MaterialTheme.shapes.large,
        title = { Text(title, style = MaterialTheme.typography.headlineSmall) },
        text = {
            if (options.isEmpty()) {
                Text(emptyText.orEmpty(), style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
            } else {
                Column(Modifier.verticalScroll(rememberScrollState())) {
                    options.forEach { o ->
                        val on = o == selected
                        Row(
                            Modifier.fillMaxWidth().clip(ControlShape).selectable(selected = on, role = Role.RadioButton, onClick = { onSelect(o) })
                                .padding(start = 4.dp, end = 12.dp, top = 10.dp, bottom = 10.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            RadioButton(selected = on, onClick = null)
                            Spacer(Modifier.width(8.dp))
                            Text(label(o), style = MaterialTheme.typography.titleMedium, modifier = Modifier.weight(1f))
                        }
                    }
                }
            }
        },
        confirmButton = {},
        dismissButton = { TextButton(onClick = onDismiss) { Text(stringResource(R.string.action_cancel)) } },
    )
}

/** Short forms edit in a sheet: keyboard-friendly, with the verb button pinned under the fields. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun FormSheet(title: String, onDismiss: () -> Unit, confirmLabel: String, onConfirm: () -> Unit, confirmEnabled: Boolean = true, content: @Composable ColumnScope.() -> Unit) {
    ModalBottomSheet(onDismissRequest = onDismiss, sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true), shape = SheetShape, containerColor = MaterialTheme.colorScheme.surface) {
        Column(Modifier.fillMaxWidth().padding(horizontal = 24.dp).padding(bottom = 24.dp)) {
            Text(title, style = MaterialTheme.typography.headlineSmall, modifier = Modifier.padding(bottom = 16.dp))
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(12.dp), content = content)
            Spacer(Modifier.padding(top = 12.dp))
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                OutlinedAppButton(stringResource(R.string.action_cancel), onClick = onDismiss, modifier = Modifier.weight(1f))
                PrimaryButton(confirmLabel, onClick = onConfirm, modifier = Modifier.weight(1f), enabled = confirmEnabled)
            }
        }
    }
}

@Composable
fun EmptyState(title: String, body: String, modifier: Modifier = Modifier, icon: ImageVector? = null, action: (@Composable () -> Unit)? = null) {
    Column(modifier.fillMaxWidth().padding(horizontal = 32.dp, vertical = 40.dp), horizontalAlignment = Alignment.CenterHorizontally) {
        if (icon != null) Icon(icon, contentDescription = null, modifier = Modifier.size(40.dp), tint = MaterialTheme.colorScheme.onSurfaceVariant)
        Text(title, style = MaterialTheme.typography.headlineSmall, textAlign = TextAlign.Center, modifier = Modifier.padding(top = if (icon != null) 16.dp else 0.dp))
        Text(body, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant, textAlign = TextAlign.Center, modifier = Modifier.padding(top = 8.dp))
        if (action != null) Box(Modifier.padding(top = 20.dp)) { action() }
    }
}

/** Chinese display name for a voice's language code; codes outside the picker's list show as-is. */
@Composable
fun languageLabel(code: String): String = when (code) {
    "auto", "" -> stringResource(R.string.lang_auto)
    "zh-CN" -> stringResource(R.string.lang_zh_cn)
    "zh-TW" -> stringResource(R.string.lang_zh_tw)
    "yue" -> stringResource(R.string.lang_yue)
    "en-US" -> stringResource(R.string.lang_en)
    else -> code
}

/** Peak per bucket, normalised to the loudest bucket so every clip fills its thumbnail. */
fun wavePeaks(samples: ShortArray, count: Int): FloatArray {
    if (samples.isEmpty()) return FloatArray(0)
    val out = FloatArray(count)
    val per = max(1, samples.size / count)
    var global = 1e-3f
    for (i in 0 until count) {
        var m = 0
        val a = i * per
        val b = minOf(samples.size, a + per)
        for (k in a until b) m = max(m, abs(samples[k].toInt()))
        out[i] = m.toFloat(); global = max(global, m.toFloat())
    }
    for (i in out.indices) out[i] = (out[i] / global).coerceIn(0f, 1f)
    return out
}

/** Peaks keyed by file identity, so a list of voices decodes each clip once per edit. */
private object WaveCache {
    private val map = ConcurrentHashMap<String, FloatArray>()
    fun get(key: String): FloatArray? = map[key]
    fun put(key: String, peaks: FloatArray) { map[key] = peaks }
}

@Composable
fun rememberWavePeaks(path: String?, decode: (File) -> Pcm?, bars: Int = 28): FloatArray? {
    val file = path?.takeIf { it.isNotBlank() }?.let(::File)
    val key = file?.let { "${it.absolutePath}:${it.lastModified()}:${it.length()}" }
    val state = remember(key) { mutableStateOf(key?.let(WaveCache::get)) }
    androidx.compose.runtime.LaunchedEffect(key) {
        if (key != null && state.value == null && file != null && file.exists()) {
            val peaks = withContext(Dispatchers.IO) { runCatching { decode(file) }.getOrNull()?.let { wavePeaks(it.samples, bars) } }
            if (peaks != null) { WaveCache.put(key, peaks); state.value = peaks }
        }
    }
    return state.value
}

/**
 * The voice's fingerprint: its real reference clip as bars. While a preview plays the bars ripple
 * (status motion that ends with the clip); with animations off it stays a still image.
 */
@Composable
fun WaveformThumb(
    peaks: FloatArray?, playing: Boolean, modifier: Modifier = Modifier,
    color: Color = MaterialTheme.colorScheme.secondary, activeColor: Color = MaterialTheme.colorScheme.primary, barWidth: Dp = 2.dp, gap: Dp = 2.dp,
) {
    val reduced = rememberReducedMotion()
    val phase = if (playing && !reduced) {
        rememberInfiniteTransition(label = "wave").animateFloat(0f, 1f, infiniteRepeatable(tween(1400, easing = LinearEasing)), label = "phase").value
    } else 0f
    val amp by animateFloatAsState(if (playing) 1f else 0f, tween(if (reduced) 0 else 220), label = "amp")
    Canvas(modifier) {
        val n = max(1, peaks?.size ?: 0)
        val bw = barWidth.toPx(); val g = gap.toPx()
        val total = n * bw + (n - 1) * g
        val scale = if (total > size.width) size.width / total else 1f
        val w = bw * scale; val gp = g * scale
        val startX = (size.width - (n * w + (n - 1) * gp)) / 2f
        val mid = size.height / 2f
        val maxH = size.height * 0.92f
        for (i in 0 until n) {
            val base = if (peaks != null && i < peaks.size) peaks[i] else 0f
            var h = if (base <= 0f) 2.dp.toPx() else max(4f, base * maxH)
            if (amp > 0.01f) {
                val wave = 0.5f + 0.5f * sin((phase * 2f * PI + i * 0.55f)).toFloat()
                h = h * (1f - amp) + (maxH * (0.25f + 0.75f * wave)) * amp
            }
            val x = startX + i * (w + gp) + w / 2
            drawLine(color = lerp(color, activeColor, amp), start = Offset(x, mid - h / 2), end = Offset(x, mid + h / 2), strokeWidth = w, cap = StrokeCap.Round)
        }
    }
}
