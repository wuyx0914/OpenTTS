package dev.wuyx.opentts.ui.screens

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Check
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import dev.wuyx.opentts.R
import kotlin.math.max

@Composable
private fun TextPage(body: String) {
    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(bottom = 24.dp)) {
        ContentWidth {
            Panel { Text(body, style = MaterialTheme.typography.bodyLarge, modifier = Modifier.padding(20.dp)) }
            Spacer(Modifier.height(16.dp))
        }
    }
}

@Composable
fun HelpScreen() = TextPage(stringResource(R.string.help_body))

@Composable
fun LegalScreen() = TextPage(stringResource(R.string.legal_page_body))

@Composable
fun AcknowledgementsScreen() = TextPage(stringResource(R.string.ack_body))

@Composable
fun AboutScreen(version: String) = TextPage(stringResource(R.string.about_body, version))

/** The launcher mark: a voice as bars. [reveal] sweeps it in from the left (1 = fully drawn). */
@Composable
fun WaveformMark(reveal: Float, modifier: Modifier = Modifier, color: androidx.compose.ui.graphics.Color = MaterialTheme.colorScheme.primary) {
    val profile = remember { floatArrayOf(0.35f, 0.6f, 0.9f, 0.55f, 0.75f, 1f, 0.45f, 0.8f, 0.65f, 0.95f, 0.4f, 0.7f, 0.85f, 0.5f, 0.3f, 0.6f, 0.9f, 0.5f, 0.75f, 0.4f, 0.65f, 0.85f, 0.45f, 0.3f) }
    Canvas(modifier) {
        val n = profile.size
        val gap = 4.dp.toPx()
        val w = (size.width - gap * (n - 1)) / n
        val mid = size.height / 2
        profile.forEachIndexed { i, p ->
            val shown = (reveal * (n + 2) - i).coerceIn(0f, 1f)
            if (shown <= 0f) return@forEachIndexed
            val h = max(4f, p * size.height * shown)
            val x = i * (w + gap) + w / 2
            drawLine(color, Offset(x, mid - h / 2), Offset(x, mid + h / 2), strokeWidth = w, cap = StrokeCap.Round)
        }
    }
}

/** First launch: the mark, one line on what the app does, the legal notice, and the one button that accepts it. */
@Composable
fun WelcomeScreen(onDone: () -> Unit) {
    val reduced = rememberReducedMotion()
    val reveal = remember { Animatable(if (reduced) 1f else 0f) }
    LaunchedEffect(Unit) { if (reveal.value < 1f) reveal.animateTo(1f, tween(1100, easing = FastOutSlowInEasing)) }
    val scheme = MaterialTheme.colorScheme
    Column(Modifier.fillMaxSize().padding(horizontal = 24.dp, vertical = 16.dp), verticalArrangement = androidx.compose.foundation.layout.Arrangement.spacedBy(16.dp)) {
        Column(Modifier.weight(1f).fillMaxWidth().verticalScroll(rememberScrollState())) {
            Spacer(Modifier.height(48.dp))
            Box(Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) { WaveformMark(reveal.value, Modifier.width(264.dp).height(100.dp)) }
            Text(stringResource(R.string.welcome_title), style = MaterialTheme.typography.headlineMedium, modifier = Modifier.padding(top = 32.dp))
            Text(stringResource(R.string.welcome_subtitle), style = MaterialTheme.typography.bodyLarge, color = scheme.onSurfaceVariant, modifier = Modifier.padding(top = 8.dp))
            Spacer(Modifier.height(32.dp))
            Panel { Text(stringResource(R.string.legal_body), style = MaterialTheme.typography.bodyMedium, color = scheme.onSurfaceVariant, modifier = Modifier.padding(20.dp)) }
            Spacer(Modifier.height(16.dp))
        }
        PrimaryButton(stringResource(R.string.welcome_agree), onClick = onDone, icon = Icons.Default.Check, modifier = Modifier.fillMaxWidth())
    }
}
