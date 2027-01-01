package dev.wuyx.opentts.ui.screens

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Clear
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import dev.wuyx.opentts.R
import dev.wuyx.opentts.engine.EngineMode
import dev.wuyx.opentts.engine.ModelManager
import dev.wuyx.opentts.engine.RuntimeLoader
import dev.wuyx.opentts.ui.MainViewModel
import dev.wuyx.opentts.ui.icons.AppIcons
import dev.wuyx.opentts.ui.theme.MonoSmall

/** The download state shared by the runtime and every model; both status types map onto it. */
private sealed interface Dl {
    data object Missing : Dl
    data object Ready : Dl
    data class Busy(val received: Long, val total: Long, val indeterminate: Boolean, val label: String) : Dl
    data class Failed(val message: String) : Dl
}

private fun ModelManager.Status.toDl(): Dl = when (this) {
    ModelManager.Status.NotInstalled -> Dl.Missing
    is ModelManager.Status.Downloading -> Dl.Busy(received, total, indeterminate, label)
    ModelManager.Status.Ready -> Dl.Ready
    is ModelManager.Status.Failed -> Dl.Failed(message)
}

private fun RuntimeLoader.Status.toDl(): Dl = when (this) {
    RuntimeLoader.Status.NotInstalled -> Dl.Missing
    is RuntimeLoader.Status.Downloading -> Dl.Busy(received, total, indeterminate, label)
    RuntimeLoader.Status.Ready -> Dl.Ready
    is RuntimeLoader.Status.Failed -> Dl.Failed(message)
}

private fun pct(received: Long, total: Long): Int = ((received * 100) / maxOf(1, total)).toInt()

@Composable
private fun Dl.badge(current: Boolean = false): Pair<String, BadgeTone> = when (this) {
    Dl.Ready -> stringResource(if (current) R.string.model_status_current else R.string.model_status_ready) to (if (current) BadgeTone.ACCENT else BadgeTone.GOOD)
    is Dl.Busy -> (if (indeterminate) stringResource(R.string.model_extracting) else "${pct(received, total)}%") to BadgeTone.NEUTRAL
    is Dl.Failed -> stringResource(R.string.model_status_failed) to BadgeTone.BAD
    Dl.Missing -> stringResource(R.string.model_status_missing) to BadgeTone.NEUTRAL
}

/** The runtime library and the three voice models, each a panel whose status ring shows download progress. */
@Composable
fun ModelManagementScreen(vm: MainViewModel) {
    val status by vm.modelStatus.collectAsState()
    val pocketStatus by vm.pocketStatus.collectAsState()
    val pokkaStatus by vm.pokkaStatus.collectAsState()
    val runtime by vm.runtimeStatus.collectAsState()
    val threads by vm.numThreads.collectAsState()
    val engineMode by vm.engineMode.collectAsState()
    val modelImporter = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri -> uri?.let(vm::importModel) }
    val pocketImporter = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri -> uri?.let(vm::importPocket) }
    val pokkaImporter = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri -> uri?.let(vm::importPokka) }
    val runtimeImporter = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri -> uri?.let(vm::importRuntime) }

    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(bottom = 24.dp)) {
        ContentWidth {
            SectionLabel(stringResource(R.string.model_section_runtime))
            val rt = runtime.toDl()
            Panel {
                PanelRow(
                    title = stringResource(R.string.runtime_title), titleStyle = MaterialTheme.typography.titleLarge,
                    body = stringResource(R.string.runtime_body, RuntimeLoader.abi),
                    leading = { StatusRing(rt) }, trailing = { StatusBadge(rt.badge().first, rt.badge().second) }, divider = rt is Dl.Ready,
                )
                when (rt) {
                    is Dl.Busy -> ProgressBlock(rt)
                    is Dl.Failed -> FailedBlock(rt.message) { vm.downloadRuntime() }
                    Dl.Ready -> {
                        Column(Modifier.padding(horizontal = 16.dp, vertical = 12.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                            Text(stringResource(R.string.model_status_size, MainViewModel.formatBytes(RuntimeLoader.sizeBytes())), style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                            TextAction(stringResource(R.string.runtime_delete, MainViewModel.formatBytes(RuntimeLoader.sizeBytes())), destructive = true, onClick = vm::deleteRuntime)
                        }
                        HorizontalDivider(Modifier.padding(start = 16.dp), color = MaterialTheme.colorScheme.outlineVariant)
                        SliderRow(stringResource(R.string.settings_threads), threads.toFloat(), 1f..8f, "$threads", onChange = { vm.setNumThreads(it.toInt()) })
                    }
                    Dl.Missing -> Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                        PrimaryButton(stringResource(R.string.runtime_download, "${RuntimeLoader.AAR_SIZE / 1048576} MB"), onClick = { vm.downloadRuntime() }, icon = AppIcons.Download, modifier = Modifier.fillMaxWidth())
                        OutlinedAppButton(stringResource(R.string.runtime_import), onClick = { runtimeImporter.launch(arrayOf("*/*")) }, icon = AppIcons.Upload, modifier = Modifier.fillMaxWidth())
                    }
                }
            }

            SectionLabel(stringResource(R.string.model_section_models))
            EnginePanel(stringResource(R.string.model_pokka_title), stringResource(R.string.model_pokka_body), pokkaStatus.toDl(), engineMode == EngineMode.POKKA, ModelManager.SIZE_MB_POKKA, { vm.synth.pokkaModel.sizeBytes() },
                onDownload = { vm.downloadPokka() }, onImport = { pokkaImporter.launch(arrayOf("*/*")) }, onDelete = { vm.deletePokka() }, onSwitch = { vm.switchEngine(EngineMode.POKKA) })
            EnginePanel(stringResource(R.string.model_standard), stringResource(R.string.model_standard_body), status.toDl(), engineMode == EngineMode.STANDARD, ModelManager.SIZE_MB_ZIPVOICE, { vm.synth.models.sizeBytes() },
                onDownload = { vm.downloadModel() }, onImport = { modelImporter.launch(arrayOf("*/*")) }, onDelete = { vm.deleteModel() }, onSwitch = { vm.switchEngine(EngineMode.STANDARD) })
            EnginePanel(stringResource(R.string.model_pocket_title), stringResource(R.string.model_pocket_body), pocketStatus.toDl(), engineMode == EngineMode.POCKET, ModelManager.SIZE_MB_POCKET, { vm.synth.pocketModel.sizeBytes() },
                onDownload = { vm.downloadPocket() }, onImport = { pocketImporter.launch(arrayOf("*/*")) }, onDelete = { vm.deletePocket() }, onSwitch = { vm.switchEngine(EngineMode.POCKET) })
        }
    }
}

@Composable
private fun EnginePanel(
    title: String, body: String, dl: Dl, current: Boolean, downloadMb: Long, sizeBytes: () -> Long,
    onDownload: () -> Unit, onImport: () -> Unit, onDelete: () -> Unit, onSwitch: () -> Unit,
) {
    Panel {
        PanelRow(
            title = title, titleStyle = MaterialTheme.typography.titleLarge, body = body,
            leading = { StatusRing(dl) }, trailing = { StatusBadge(dl.badge(current).first, dl.badge(current).second) }, divider = dl is Dl.Ready,
        )
        when (dl) {
            is Dl.Busy -> ProgressBlock(dl)
            is Dl.Failed -> FailedBlock(dl.message, onDownload)
            Dl.Ready -> Column(Modifier.padding(horizontal = 16.dp, vertical = 12.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Text(stringResource(R.string.model_status_size, MainViewModel.formatBytes(sizeBytes())), style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                if (!current) { Spacer(Modifier.height(4.dp)); TonalButton(stringResource(R.string.model_switch, title), onClick = onSwitch, icon = Icons.Default.Check, modifier = Modifier.fillMaxWidth()) }
                TextAction(stringResource(R.string.model_delete, MainViewModel.formatBytes(sizeBytes())), destructive = true, onClick = onDelete)
            }
            Dl.Missing -> Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                PrimaryButton(stringResource(R.string.model_download, "$downloadMb MB"), onClick = onDownload, icon = AppIcons.Download, modifier = Modifier.fillMaxWidth())
                OutlinedAppButton(stringResource(R.string.model_import), onClick = onImport, icon = AppIcons.Upload, modifier = Modifier.fillMaxWidth())
            }
        }
    }
}

/** Ready is a check, missing a download arrow, failed a cross, in progress a determinate ring with the percentage inside. */
@Composable
private fun StatusRing(dl: Dl) {
    val scheme = MaterialTheme.colorScheme
    Box(Modifier.size(44.dp), contentAlignment = Alignment.Center) {
        when (dl) {
            Dl.Ready -> Disc(scheme.tertiaryContainer) { Icon(Icons.Default.Check, contentDescription = null, tint = scheme.onTertiaryContainer, modifier = Modifier.size(22.dp)) }
            is Dl.Failed -> Disc(scheme.errorContainer) { Icon(Icons.Default.Clear, contentDescription = null, tint = scheme.onErrorContainer, modifier = Modifier.size(22.dp)) }
            Dl.Missing -> Disc(scheme.surfaceContainerHigh) { Icon(AppIcons.Download, contentDescription = null, tint = scheme.onSurfaceVariant, modifier = Modifier.size(22.dp)) }
            is Dl.Busy -> if (dl.indeterminate) {
                CircularProgressIndicator(modifier = Modifier.size(44.dp), trackColor = scheme.surfaceContainerHigh, strokeWidth = 4.dp)
            } else {
                CircularProgressIndicator(progress = { dl.received.toFloat() / maxOf(1, dl.total) }, modifier = Modifier.size(44.dp), trackColor = scheme.surfaceContainerHigh, strokeWidth = 4.dp)
                Text("${pct(dl.received, dl.total)}%", style = MaterialTheme.typography.labelSmall, color = scheme.onSurface)
            }
        }
    }
}

@Composable
private fun Disc(color: androidx.compose.ui.graphics.Color, content: @Composable () -> Unit) {
    Surface(shape = CircleShape, color = color) { Box(Modifier.size(44.dp), contentAlignment = Alignment.Center) { content() } }
}

@Composable
private fun ProgressBlock(d: Dl.Busy) {
    Column(Modifier.padding(horizontal = 16.dp, vertical = 12.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
        if (d.indeterminate) {
            Text(stringResource(R.string.model_extracting), style = MaterialTheme.typography.bodyMedium)
            LinearProgressIndicator(Modifier.fillMaxWidth(), trackColor = MaterialTheme.colorScheme.surfaceContainerHigh)
        } else {
            Text(stringResource(R.string.model_downloading, pct(d.received, d.total), MainViewModel.formatBytes(d.received), MainViewModel.formatBytes(d.total)), style = MaterialTheme.typography.bodyMedium)
            LinearProgressIndicator(progress = { d.received.toFloat() / maxOf(1, d.total) }, modifier = Modifier.fillMaxWidth(), trackColor = MaterialTheme.colorScheme.surfaceContainerHigh)
            if (d.label.isNotBlank()) Text(d.label, style = MonoSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}

@Composable
private fun FailedBlock(message: String, retry: () -> Unit) {
    Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Notice(stringResource(R.string.model_failed, message), NoticeTone.BAD)
        PrimaryButton(stringResource(R.string.action_retry), onClick = retry, modifier = Modifier.fillMaxWidth())
    }
}
