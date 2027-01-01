package dev.wuyx.opentts.ui.screens

import android.Manifest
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
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.unit.dp
import dev.wuyx.opentts.R
import dev.wuyx.opentts.engine.EngineMode
import dev.wuyx.opentts.engine.Pcm
import dev.wuyx.opentts.ui.MainViewModel
import dev.wuyx.opentts.ui.icons.AppIcons
import dev.wuyx.opentts.ui.theme.MonoLarge
import dev.wuyx.opentts.ui.theme.MonoSmall
import kotlinx.coroutines.launch

/** Test types and the text each one fills into the field. Paragraph breaks act as pause points for every engine. */
private val SAMPLES: List<Pair<String, String>> = listOf(
    "日常对话" to "今天天气真不错，阳光透过窗户洒进房间，微风轻轻吹过，桌上的咖啡还冒着热气。这样的午后，什么都不做，只是安静地坐一会儿，也是一种难得的享受。",
    "数字与单位" to "今天是 2026 年 12 月 31 日，当前气温 26.5 摄氏度，空气湿度为 68%。从北京到上海的距离约为 1,200 公里，高铁最快只需要 4 小时 18 分钟。商品原价 1,299.99 元，现在打八五折，仅需 1,104.99 元。",
    "英文混读" to "欢迎使用 Android Voice Assistant。This is a text-to-speech quality test. 当前设备运行的是 Qualcomm Snapdragon 8 Gen 3，GPU 型号为 Adreno 750。Let's see how naturally the engine handles Chinese and English mixed together.",
    "情绪表达" to "你说什么？这怎么可能！\n\n等等，先别着急，让我仔细想一想。\n\n哈哈哈，原来是这样！我还以为发生了什么大事呢。\n\n不过说真的，这次能够成功，真的太让人开心了！",
    "古风小说" to "夜色渐深，明月高悬。\n\n少年独自站在山巅，衣袂随风而动。他望着远处连绵起伏的群山，眼神中透露出一丝坚定。\n\n三年前，他还是一个无法修炼的普通人。如今，历经无数生死磨难，他终于踏入了筑基境。\n\n从今往后，这天地之大，何处不可去？",
    "长句与复杂标点" to "如果你认为，一个人的成功，仅仅取决于天赋、运气和机遇，那么你可能忽略了一个更加重要的因素——坚持。因为真正决定一个人能够走多远的，从来不是他起点有多高，而是当他遇到困难、挫折，甚至一次又一次失败的时候，是否依然愿意继续向前。",
    "快速朗读" to "春夏秋冬，四季轮回。风吹草低，鸟语花香，山川湖海，日月星辰。红橙黄绿青蓝紫，酸甜苦辣咸鲜香。吃葡萄不吐葡萄皮，不吃葡萄倒吐葡萄皮。",
    "低声与悬疑" to "嘘……别说话。\n\n你有没有听见？\n\n走廊尽头，好像有什么东西正在移动。\n\n咚……咚……咚……\n\n声音越来越近了。\n\n可是，这栋房子里，明明只有我们两个人。",
    "对话场景" to "“师父，我什么时候才能成为真正的强者？”\n\n“等你不再执着于成为强者的时候。”\n\n“弟子愚钝，还请师父明示。”\n\n“山外有山，人外有人。修行之路，永无止境。你现在需要做的，不是想着超越别人，而是先战胜昨天的自己。”",
    "超长连续文本" to "清晨，第一缕阳光穿过云层，落在青云山脉的最高处。山间雾气缭绕，远远望去，仿佛整座山都漂浮在云海之上。\n\n林风已经在这里修炼了整整三个时辰。他缓缓收回双手，深吸一口气，感受着体内灵气的流动。经过这段时间的努力，他终于发现，原本停滞不前的修为，似乎出现了一丝松动。\n\n就在这时，远处突然传来一声悠长的钟鸣。\n\n咚——\n\n钟声穿过山谷，惊起无数飞鸟。\n\n林风抬起头，只见天边出现了一道金色光芒。紧接着，一道古老而神秘的声音，在所有人的脑海中同时响起：\n\n“青云秘境，即将开启。凡年龄未满三十岁、修为达到筑基境者，皆可参加此次试炼。”\n\n听到这个消息，整座青云宗瞬间沸腾起来。\n\n有人兴奋，有人紧张，也有人露出了贪婪的神色。\n\n而林风只是轻轻握紧了拳头。\n\n他知道，属于自己的机会，终于来了。",
)

/** The audition bench: one uncached synthesis on a chosen voice and text, RTF as the headline number, the live log below. */
@Composable
fun BenchmarkScreen(vm: MainViewModel) {
    val voices by vm.voices.collectAsState()
    val defaultId by vm.defaultVoiceId.collectAsState()
    val logs by vm.logs.collectAsState()
    val lastRtf by vm.lastRtf.collectAsState()
    val engineMode by vm.engineMode.collectAsState()
    @Suppress("UNUSED_VARIABLE") val statuses = listOf(vm.modelStatus.collectAsState(), vm.pocketStatus.collectAsState(), vm.pokkaStatus.collectAsState()) // collected so the engine badge tracks installs
    var voiceKey by rememberSaveable { mutableStateOf<String?>(null) }
    var sampleName by rememberSaveable { mutableStateOf<String?>(null) }
    var text by rememberSaveable { mutableStateOf("") }
    var rtf by remember { mutableStateOf<Float?>(null) }
    var genMs by remember { mutableStateOf<Long?>(null) }
    var audioSec by remember { mutableStateOf<Float?>(null) }
    var lastPcm by remember { mutableStateOf<Pcm?>(null) }
    var lastVoice by remember { mutableStateOf("") }
    var running by remember { mutableStateOf(false) }
    var voicePicker by remember { mutableStateOf(false) }
    var samplesPicker by remember { mutableStateOf(false) }
    val scope = rememberCoroutineScope()
    val scheme = MaterialTheme.colorScheme
    val chosen = voices.firstOrNull { it.key == voiceKey } ?: voices.firstOrNull { it.id == defaultId } ?: voices.firstOrNull()
    // Voices are listed as "[group]name" so same-named voices in different groups stay apart.
    fun label(v: dev.wuyx.opentts.data.VoiceProfile) = "［" + (vm.group(v.groupId)?.membershipName ?: v.groupId) + "］" + v.name
    val ready = vm.synth.anyEngineAvailable
    val rtfShown = rtf ?: lastRtf.takeIf { it >= 0 }
    fun save() {
        val pcm = lastPcm ?: return
        scope.launch {
            runCatching { vm.saveAudition(pcm, lastVoice) }
                .onSuccess { vm.showMessage(vm.getMessage(R.string.bench_saved, it)) }
                .onFailure { vm.showMessage(vm.getMessage(R.string.bench_save_failed, it.message ?: "")) }
        }
    }
    val savePermission = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        if (granted) save() else vm.showMessage(vm.getMessage(R.string.bench_save_permission))
    }

    Column(Modifier.fillMaxSize()) {
        AppTopBar(title = stringResource(R.string.tab_lab))
        Column(Modifier.fillMaxWidth().weight(1f).verticalScroll(rememberScrollState()).padding(bottom = 24.dp)) {
            ContentWidth {
                Panel {
                    Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                        Row(verticalAlignment = Alignment.Top) {
                            Column(Modifier.weight(1f)) {
                                Text(stringResource(R.string.bench_rtf), style = MaterialTheme.typography.labelMedium, color = scheme.onSurfaceVariant)
                                Text(
                                    rtfShown?.let { "%.2f".format(it) } ?: "--",
                                    style = MaterialTheme.typography.displaySmall.copy(fontFamily = FontFamily.Monospace), color = scheme.onSurface,
                                )
                            }
                            StatusBadge(
                                stringResource(when { !ready -> R.string.home_engine_chip_missing; engineMode == EngineMode.POKKA -> R.string.home_engine_chip_pokka; engineMode == EngineMode.POCKET -> R.string.home_engine_chip_pocket; else -> R.string.home_engine_chip_local }),
                                if (ready) BadgeTone.GOOD else BadgeTone.WARN,
                            )
                        }
                        rtf?.let {
                            Notice(
                                stringResource(if (it <= 1f) R.string.bench_verdict_good else R.string.bench_verdict_bad),
                                if (it <= 1f) NoticeTone.GOOD else NoticeTone.WARN,
                            )
                        }
                        Text(stringResource(R.string.bench_uncached), style = MaterialTheme.typography.bodySmall, color = scheme.onSurfaceVariant)
                        Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                            Stat(stringResource(R.string.bench_total_gen), genMs?.let { MainViewModel.formatSec(it) } ?: "--", Modifier.weight(1f))
                            Stat(stringResource(R.string.bench_audio_len), audioSec?.let { "%.2f s".format(it) } ?: "--", Modifier.weight(1f))
                        }
                    }
                }

                SectionLabel(stringResource(R.string.bench_setup))
                Panel {
                    PanelRow(title = stringResource(R.string.bench_voice), value = chosen?.let(::label) ?: "—", onClick = { voicePicker = true })
                    PanelRow(title = stringResource(R.string.bench_samples), value = sampleName ?: stringResource(R.string.bench_samples_none), onClick = { samplesPicker = true })
                    Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                        OutlinedTextField(
                            value = text, onValueChange = { text = it }, placeholder = { Text(stringResource(R.string.bench_text_label)) }, shape = ControlShape, minLines = 3,
                            trailingIcon = if (text.isNotEmpty()) ({ IconButton(onClick = { text = "" }) { Icon(Icons.Default.Close, contentDescription = stringResource(R.string.bench_clear)) } }) else null,
                            modifier = Modifier.fillMaxWidth(),
                        )
                        if (running) LinearProgressIndicator(Modifier.fillMaxWidth(), trackColor = scheme.surfaceContainerHighest)
                        PrimaryButton(
                            stringResource(if (running) R.string.bench_running else R.string.bench_run), icon = if (running) null else AppIcons.Waves,
                            enabled = chosen != null && text.isNotBlank() && !running, onClick = {
                                val v = chosen ?: return@PrimaryButton
                                running = true
                                scope.launch {
                                    try {
                                        val r = vm.benchmark(text, v.key, play = false)
                                        rtf = r.rtf; genMs = r.elapsedMs; audioSec = r.audioSec; lastPcm = r.pcm; lastVoice = v.name
                                    } catch (e: Exception) {
                                        vm.showMessage(e.message ?: vm.getMessage(R.string.error_unknown))
                                    } finally {
                                        running = false
                                    }
                                }
                            },
                            modifier = Modifier.fillMaxWidth(),
                        )
                        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                            OutlinedAppButton(stringResource(R.string.bench_play), icon = Icons.Default.PlayArrow, enabled = lastPcm != null, onClick = { lastPcm?.let(vm.audition::play) }, modifier = Modifier.weight(1f))
                            OutlinedAppButton(
                                stringResource(R.string.bench_save), icon = AppIcons.Download, enabled = lastPcm != null && !running,
                                onClick = { if (vm.needsSavePermission()) savePermission.launch(Manifest.permission.WRITE_EXTERNAL_STORAGE) else save() },
                                modifier = Modifier.weight(1f),
                            )
                        }
                    }
                }

                Row(
                    Modifier.fillMaxWidth().padding(start = ScreenPadding + 4.dp, end = 4.dp, top = 20.dp, bottom = 8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(stringResource(R.string.bench_logs), style = MaterialTheme.typography.labelMedium, color = scheme.onSurfaceVariant, modifier = Modifier.weight(1f))
                    IconButton(onClick = vm::clearLogs, enabled = logs.isNotEmpty()) {
                        Icon(Icons.Default.Delete, contentDescription = stringResource(R.string.bench_logs_clear), tint = scheme.onSurfaceVariant)
                    }
                }
                val dark = isAppDarkTheme()
                Box(Modifier.padding(horizontal = ScreenPadding)) {
                    Surface(shape = PanelShape, color = if (dark) scheme.surfaceContainerLowest else Color(0xFF1C1917), border = androidx.compose.foundation.BorderStroke(1.dp, scheme.outlineVariant)) {
                        Text(
                            logs.asReversed().joinToString("\n").ifEmpty { stringResource(R.string.bench_logs_empty) },
                            style = MonoSmall, color = if (dark) scheme.onSurfaceVariant else Color(0xFFEFE9E1), modifier = Modifier.padding(14.dp),
                        )
                    }
                }
            }
        }
    }

    if (voicePicker) {
        PickerDialog(stringResource(R.string.bench_voice), voices, chosen, ::label, { voiceKey = it.key; voicePicker = false }, { voicePicker = false }, emptyText = stringResource(R.string.home_empty_title))
    }
    if (samplesPicker) {
        PickerDialog(stringResource(R.string.bench_samples), SAMPLES, SAMPLES.firstOrNull { it.first == sampleName }, { it.first }, { sampleName = it.first; text = it.second; samplesPicker = false }, { samplesPicker = false })
    }
}

@Composable
private fun Stat(label: String, value: String, modifier: Modifier = Modifier) {
    Surface(modifier, shape = ControlShape, color = MaterialTheme.colorScheme.surfaceContainerHigh) {
        Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Text(label, style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
            Text(value, style = MonoLarge, color = MaterialTheme.colorScheme.onSurface)
        }
    }
}
