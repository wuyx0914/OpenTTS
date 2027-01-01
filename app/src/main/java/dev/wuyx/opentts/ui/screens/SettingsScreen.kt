package dev.wuyx.opentts.ui.screens

import android.Manifest
import android.content.Intent
import android.os.Build
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.filled.Build
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Info
import androidx.compose.material.icons.filled.List
import androidx.compose.material.icons.filled.Share
import androidx.compose.material.icons.filled.Star
import androidx.compose.material.icons.filled.Warning
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import dev.wuyx.opentts.R
import dev.wuyx.opentts.data.PauseCadence
import dev.wuyx.opentts.data.ThemeMode
import dev.wuyx.opentts.engine.EngineMode
import dev.wuyx.opentts.ui.MainViewModel
import dev.wuyx.opentts.ui.Screen
import dev.wuyx.opentts.ui.icons.AppIcons
import dev.wuyx.opentts.ui.theme.MonoMedium
import dev.wuyx.opentts.ui.theme.MonoSmall

/** Sections: System access & reading, Engine, Local HTTP API, Data & appearance, Help. Grouped lists, the most used first. */
@Composable
fun SettingsScreen(vm: MainViewModel, onNavigate: (Screen) -> Unit) {
    val ctx = LocalContext.current
    val scheme = MaterialTheme.colorScheme
    val isDefault by vm.isDefaultEngine.collectAsState()
    val lockRate by vm.lockAppRate.collectAsState()
    val keepAlive by vm.keepAlive.collectAsState()
    val speed by vm.globalSpeed.collectAsState()
    val volume by vm.globalVolume.collectAsState()
    val cadence by vm.pauseCadence.collectAsState()
    val running by vm.serverRunning.collectAsState()
    val serverError by vm.serverError.collectAsState()
    val port by vm.httpPort.collectAsState()
    val token by vm.httpToken.collectAsState()
    val lan by vm.lan.collectAsState()
    val themeMode by vm.themeMode.collectAsState()
    val rules by vm.rules.collectAsState()
    val engineMode by vm.engineMode.collectAsState()
    val modelStatus by vm.modelStatus.collectAsState()
    val pocketStatus by vm.pocketStatus.collectAsState()
    val pokkaStatus by vm.pokkaStatus.collectAsState()
    var portText by remember(port) { mutableStateOf(port.toString()) }
    var ioSheet by remember { mutableStateOf(false) }
    val notifPermission = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { }
    val portValid = portText.toIntOrNull()?.let { it in 1024..65535 } == true

    @Suppress("UNUSED_VARIABLE") val statuses = listOf(modelStatus, pocketStatus, pokkaStatus) // collected so the engine row tracks installs
    Column(Modifier.fillMaxSize()) {
        AppTopBar(title = stringResource(R.string.tab_settings))
        Column(Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).padding(bottom = 24.dp)) {
         ContentWidth {
            // ---- System access & reading -------------------------------------------------------------------------
            SectionLabel(stringResource(R.string.settings_system_section))
            Panel {
                PanelRow(
                    title = stringResource(if (isDefault) R.string.settings_system_status_default else R.string.settings_system_status_not),
                    titleStyle = MaterialTheme.typography.titleLarge, body = stringResource(R.string.settings_system_hint),
                    leading = { Icon(if (isDefault) Icons.Default.CheckCircle else Icons.Default.Info, contentDescription = null, tint = if (isDefault) scheme.tertiary else scheme.onSurfaceVariant, modifier = Modifier.padding(end = 10.dp)) },
                    trailing = { TonalButton(stringResource(R.string.settings_system_button), onClick = { runCatching { ctx.startActivity(Intent("com.android.settings.TTS_SETTINGS")) } }) },
                )
                ToggleRow(stringResource(R.string.settings_lock_rate), stringResource(R.string.settings_lock_rate_body), lockRate, onChange = vm::setLockAppRate)
                ToggleRow(stringResource(R.string.settings_keep_alive), stringResource(R.string.settings_keep_alive_body), keepAlive, onChange = vm::setKeepAlive)
                SliderRow(stringResource(R.string.settings_speed), speed, 0.5f..2f, "${"%.2f".format(speed)}x", onChange = vm::setGlobalSpeed)
                SliderRow(stringResource(R.string.settings_volume), volume, 0.5f..1.5f, "${(volume * 100).toInt()}%", onChange = vm::setGlobalVolume)
                Column(Modifier.padding(horizontal = 16.dp, vertical = 10.dp)) {
                    Text(stringResource(R.string.settings_cadence), style = MaterialTheme.typography.titleMedium)
                    Spacer(Modifier.height(8.dp))
                    SegmentedRow(
                        listOf(PauseCadence.COMPACT to stringResource(R.string.cadence_compact), PauseCadence.STANDARD to stringResource(R.string.cadence_standard), PauseCadence.RELAXED to stringResource(R.string.cadence_relaxed)),
                        selected = cadence, onSelect = vm::setPauseCadence,
                    )
                }
                NavRow(Icons.Default.List, stringResource(R.string.settings_rules), stringResource(R.string.settings_rules_body), value = rules.size.toString(), divider = false) { onNavigate(Screen.Rules) }
            }

            // ---- Engine ------------------------------------------------------------------------------------------
            SectionLabel(stringResource(R.string.settings_engine_section))
            Panel {
                val ready = vm.synth.anyEngineAvailable
                val modelBody = when {
                    !ready -> stringResource(R.string.settings_model_body_missing)
                    engineMode == EngineMode.POKKA -> stringResource(R.string.settings_model_body_pokka)
                    engineMode == EngineMode.POCKET -> stringResource(R.string.settings_model_body_pocket)
                    else -> stringResource(R.string.settings_model_body_cpu)
                }
                PanelRow(
                    title = stringResource(R.string.settings_model_mgmt), body = modelBody, onClick = { onNavigate(Screen.ModelManagement) },
                    leading = { Icon(Icons.Default.Build, contentDescription = null, tint = scheme.primary, modifier = Modifier.padding(end = 10.dp)) },
                    trailing = {
                        StatusBadge(
                            stringResource(when { !ready -> R.string.home_engine_chip_missing; engineMode == EngineMode.POKKA -> R.string.home_engine_chip_pokka; engineMode == EngineMode.POCKET -> R.string.home_engine_chip_pocket; else -> R.string.home_engine_chip_local }),
                            if (ready) BadgeTone.GOOD else BadgeTone.WARN,
                        )
                        Icon(Icons.AutoMirrored.Filled.KeyboardArrowRight, contentDescription = null, tint = scheme.onSurfaceVariant, modifier = Modifier.padding(start = 6.dp))
                    },
                )
                NavRow(
                    Icons.Default.Share, stringResource(R.string.settings_export_logs), null, divider = false,
                ) {
                    val send = Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_TEXT, vm.logsDump())
                    ctx.startActivity(Intent.createChooser(send, ctx.getString(R.string.settings_export_logs)))
                }
            }

            // ---- Local HTTP API --------------------------------------------------------------------------------------
            SectionLabel(stringResource(R.string.settings_http_section))
            Panel {
                ToggleRow(stringResource(R.string.settings_http_switch), null, running, onChange = { on ->
                    if (on && Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) notifPermission.launch(Manifest.permission.POST_NOTIFICATIONS)
                    vm.toggleServer(on)
                })
                Column(Modifier.padding(horizontal = 16.dp, vertical = 8.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    OutlinedTextField(
                        value = portText, onValueChange = { portText = it.filter(Char::isDigit).take(5) },
                        label = { Text(stringResource(R.string.settings_http_port)) }, singleLine = true, shape = ControlShape,
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                        isError = !portValid,
                        supportingText = if (!portValid) ({ Text(stringResource(R.string.settings_http_port_bad)) }) else null,
                        trailingIcon = { TextAction(stringResource(R.string.action_save), enabled = portValid && portText.toInt() != port) { portText.toInt()?.let(vm::setHttpPort) } },
                        modifier = Modifier.fillMaxWidth(),
                    )
                    serverError?.let { Notice(stringResource(R.string.settings_http_failed, it), NoticeTone.BAD) }
                    OutlinedTextField(token, { vm.setHttpToken(it) }, label = { Text(stringResource(R.string.settings_http_token)) }, singleLine = true, shape = ControlShape, modifier = Modifier.fillMaxWidth())
                }
                CopyRow(stringResource(R.string.settings_http_local), "http://127.0.0.1:$port") { vm.copy(it) }
                CopyRow(stringResource(R.string.settings_http_lan), lan.ifBlank { stringResource(R.string.settings_http_lan_none) }, enabled = lan.isNotBlank()) { vm.copy(it) }
                Box(Modifier.padding(horizontal = 16.dp, vertical = 8.dp)) { Notice(stringResource(R.string.settings_http_plain), NoticeTone.WARN) }
                HorizontalDivider(Modifier.padding(start = 16.dp), color = scheme.outlineVariant)
                Column(Modifier.padding(horizontal = 16.dp, vertical = 12.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Text(stringResource(R.string.settings_legado_title), style = MaterialTheme.typography.titleMedium)
                    Text(stringResource(R.string.settings_legado_body), style = MaterialTheme.typography.bodySmall, color = scheme.onSurfaceVariant)
                }
                CopyRow(stringResource(R.string.settings_legado_default), "/api/legado/default") { vm.copy("http://127.0.0.1:$port/api/legado/default") }
                CopyRow(stringResource(R.string.settings_legado_all), "/api/legado/all") { vm.copy("http://127.0.0.1:$port/api/legado/all") }
                HorizontalDivider(Modifier.padding(start = 16.dp), color = scheme.outlineVariant)
                Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(stringResource(R.string.settings_api_routes), style = MaterialTheme.typography.titleMedium)
                    Surface(shape = ControlShape, color = scheme.surfaceContainerHigh) {
                        Text("/v1/audio/speech\n/v1/models\n/api/tts\n/api/voices\n/api/legado/*\n/api/roles/*\n/api/ambience/*", style = MonoSmall, modifier = Modifier.padding(12.dp))
                    }
                }
            }

            // ---- Data & appearance ---------------------------------------------------------------------------
            SectionLabel(stringResource(R.string.settings_data_section))
            Panel {
                NavRow(AppIcons.Folder, stringResource(R.string.settings_voice_pack), stringResource(R.string.io_voice_pack_body)) { ioSheet = true }
                Column(Modifier.padding(horizontal = 16.dp, vertical = 10.dp)) {
                    Text(stringResource(R.string.settings_appearance), style = MaterialTheme.typography.titleMedium)
                    Spacer(Modifier.height(8.dp))
                    SegmentedRow(
                        listOf(ThemeMode.SYSTEM to stringResource(R.string.theme_system), ThemeMode.LIGHT to stringResource(R.string.theme_light), ThemeMode.DARK to stringResource(R.string.theme_dark)),
                        selected = themeMode, onSelect = vm::setThemeMode,
                    )
                }
            }

            // ---- Help -------------------------------------------------------------------------------------------
            SectionLabel(stringResource(R.string.settings_help_section))
            Panel {
                NavRow(Icons.Default.Info, stringResource(R.string.settings_help), stringResource(R.string.settings_help_body)) { onNavigate(Screen.Help) }
                NavRow(Icons.Default.Warning, stringResource(R.string.settings_legal), stringResource(R.string.settings_legal_body)) { onNavigate(Screen.Legal) }
                NavRow(Icons.Default.Star, stringResource(R.string.settings_ack), stringResource(R.string.settings_ack_body)) { onNavigate(Screen.Acknowledgements) }
                NavRow(AppIcons.Waves, stringResource(R.string.settings_about), stringResource(R.string.settings_about_body), divider = false) { onNavigate(Screen.About) }
            }
         }
        }
    }

    if (ioSheet) ImportExportSheet(vm, onDismiss = { ioSheet = false })
}

/** Label over a mono URL, with the copy verb at the end. */
@Composable
private fun CopyRow(label: String, value: String, divider: Boolean = true, enabled: Boolean = true, onCopy: (String) -> Unit) {
    Column(Modifier.fillMaxWidth()) {
        Row(Modifier.fillMaxWidth().padding(start = 16.dp, end = 8.dp, top = 10.dp, bottom = 6.dp), verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text(label, style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                Text(value, style = MonoMedium, color = MaterialTheme.colorScheme.primary, modifier = Modifier.padding(top = 2.dp))
            }
            TextAction(stringResource(R.string.action_copy), enabled = enabled, onClick = { onCopy(value) })
        }
        if (divider) HorizontalDivider(Modifier.padding(start = 16.dp), color = MaterialTheme.colorScheme.outlineVariant)
    }
}
