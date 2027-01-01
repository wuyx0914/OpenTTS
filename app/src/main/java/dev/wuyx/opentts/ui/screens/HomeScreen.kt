package dev.wuyx.opentts.ui.screens

import androidx.compose.animation.core.animateDpAsState
import androidx.activity.compose.BackHandler
import androidx.compose.animation.core.tween
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Build
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Search
import androidx.compose.material3.Checkbox
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.FloatingActionButton
import androidx.compose.material3.Icon
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.listSaver
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import dev.wuyx.opentts.R
import dev.wuyx.opentts.data.VoiceGroup
import dev.wuyx.opentts.data.VoiceProfile
import dev.wuyx.opentts.engine.EngineMode
import dev.wuyx.opentts.engine.Pcm
import dev.wuyx.opentts.ui.MainViewModel
import dev.wuyx.opentts.ui.icons.AppIcons
import java.io.File
import java.util.Locale

private enum class HomeMenu { IMPORT_EXPORT, BATCH, NEW_GROUP, CLEAR_CACHE }

/** The voice library: group strip, one row per voice with its waveform, a FAB to create, and an inline multi-select mode. */
@Composable
fun HomeScreen(vm: MainViewModel, onEdit: (String) -> Unit, onSettings: () -> Unit, onSearch: () -> Unit, onModels: () -> Unit) {
    val voices by vm.voices.collectAsState()
    val groups by vm.groups.collectAsState()
    val defaultId by vm.defaultVoiceId.collectAsState()
    val playingKey by vm.playingKey.collectAsState()
    @Suppress("UNUSED_VARIABLE") val modelStatus by vm.modelStatus.collectAsState() // collected so the engine badge refreshes after an install
    val pocketStatus by vm.pocketStatus.collectAsState()
    val pokkaStatus by vm.pokkaStatus.collectAsState()
    val engineMode by vm.engineMode.collectAsState()
    var selectedGroup by rememberSaveable { mutableStateOf<String?>(null) }
    var menuOpen by remember { mutableStateOf(false) }
    var deleteFor by remember { mutableStateOf<VoiceProfile?>(null) }
    var deleteGroupFor by remember { mutableStateOf<VoiceGroup?>(null) }
    var moveFor by remember { mutableStateOf<VoiceProfile?>(null) }
    var newGroupOpen by remember { mutableStateOf(false) }
    var ioSheetOpen by remember { mutableStateOf(false) }
    var selecting by rememberSaveable { mutableStateOf(false) }
    var selected by rememberSaveable(stateSaver = listSaver<Set<String>, String>(save = { it.toList() }, restore = { it.toSet() })) { mutableStateOf(emptySet<String>()) }
    var pickGroup by remember { mutableStateOf(false) }
    var pickPrecision by remember { mutableStateOf(false) }
    var confirmDelete by remember { mutableStateOf(false) }
    val haptic = LocalHapticFeedback.current
    val decode = remember(vm) { { f: File -> vm.synth.refProcessor.decode(f) } }

    val group = groups.firstOrNull { it.id == selectedGroup } ?: groups.firstOrNull()
    // The built-in tab lists everything; user groups list their own members.
    val shown = if (group?.builtIn == true) voices else voices.filter { it.groupId == group?.id }
    val modelReady = vm.synth.anyEngineAvailable
    val anySelected = selected.isNotEmpty()
    fun exitSelection() { selecting = false; selected = emptySet() }
    // Back leaves multi-select before it leaves the app.
    BackHandler(enabled = selecting) { exitSelection() }

    Box(Modifier.fillMaxSize()) {
        Column(Modifier.fillMaxSize()) {
            AppTopBar(
                title = if (selecting) stringResource(R.string.home_selected_count, selected.size) else stringResource(R.string.tab_voices),
                navigationIcon = {
                    if (selecting) IconButton(onClick = ::exitSelection) { Icon(Icons.Default.Close, contentDescription = stringResource(R.string.home_exit_selection)) }
                },
                actions = {
                    if (selecting) {
                        val all = voices.isNotEmpty() && selected.containsAll(voices.map { it.id })
                        IconButton(onClick = { selected = if (all) emptySet() else voices.map { it.id }.toSet() }) {
                            Icon(if (all) Icons.Default.Close else AppIcons.SelectAll, contentDescription = stringResource(if (all) R.string.home_deselect_all else R.string.home_select_all))
                        }
                    } else {
                        IconButton(onClick = onSearch) { Icon(Icons.Default.Search, contentDescription = stringResource(R.string.home_search_voices)) }
                        Box {
                            IconButton(onClick = { menuOpen = true }) { Icon(Icons.Default.MoreVert, contentDescription = stringResource(R.string.home_more_options)) }
                            DropdownMenu(expanded = menuOpen, onDismissRequest = { menuOpen = false }) {
                                listOf(
                                    HomeMenu.IMPORT_EXPORT to R.string.home_import_export,
                                    HomeMenu.BATCH to R.string.home_batch,
                                    HomeMenu.NEW_GROUP to R.string.home_new_group,
                                    HomeMenu.CLEAR_CACHE to R.string.home_clear_cache,
                                ).forEach { (m, label) ->
                                    DropdownMenuItem(text = { Text(stringResource(label)) }, onClick = {
                                        menuOpen = false
                                        when (m) {
                                            HomeMenu.IMPORT_EXPORT -> ioSheetOpen = true
                                            HomeMenu.BATCH -> selecting = true
                                            HomeMenu.NEW_GROUP -> newGroupOpen = true
                                            HomeMenu.CLEAR_CACHE -> vm.clearCache()
                                        }
                                    })
                                }
                            }
                        }
                    }
                },
            )

            // Capped width on wide windows; the extra bottom padding lets the last rows scroll clear of the FAB.
            Box(Modifier.fillMaxSize(), contentAlignment = Alignment.TopCenter) {
            LazyColumn(Modifier.widthIn(max = 720.dp).fillMaxSize(), contentPadding = PaddingValues(bottom = 96.dp)) {
                if (!modelReady && !selecting) {
                    item {
                        Box(Modifier.padding(horizontal = ScreenPadding, vertical = 8.dp)) {
                            Notice(stringResource(R.string.home_model_missing), NoticeTone.WARN, action = { TextAction(stringResource(R.string.home_install_model), onClick = onModels) })
                        }
                    }
                }
                if (voices.isNotEmpty() && !selecting) {
                    item {
                        LazyRow(contentPadding = PaddingValues(horizontal = ScreenPadding), horizontalArrangement = Arrangement.spacedBy(2.dp), verticalAlignment = Alignment.CenterVertically) {
                            items(groups, key = { it.id }) { g -> GroupTab(g.displayName, selected = group?.id == g.id, onLongClick = if (g.builtIn) null else ({ deleteGroupFor = g })) { selectedGroup = g.id } }
                            item { IconButton(onClick = { newGroupOpen = true }) { Icon(Icons.Default.Add, contentDescription = stringResource(R.string.home_new_group), tint = MaterialTheme.colorScheme.onSurfaceVariant) } }
                        }
                        Row(Modifier.fillMaxWidth().padding(start = ScreenPadding + 4.dp, end = ScreenPadding, top = 4.dp, bottom = 6.dp), verticalAlignment = Alignment.CenterVertically) {
                            Text(stringResource(R.string.home_voices_count, shown.size), style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.weight(1f))
                            val badge = stringResource(when { !modelReady -> R.string.home_engine_chip_missing; engineMode == EngineMode.POKKA -> R.string.home_engine_chip_pokka; engineMode == EngineMode.POCKET -> R.string.home_engine_chip_pocket; else -> R.string.home_engine_chip_local })
                            StatusBadge(badge, if (modelReady) BadgeTone.GOOD else BadgeTone.WARN, modifier = Modifier.clip(RoundedCornerShape(8.dp)).clickable(onClick = onSettings))
                        }
                    }
                }
                if (voices.isEmpty() && !selecting) {
                    item {
                        EmptyState(
                            title = stringResource(R.string.home_empty_title), body = stringResource(R.string.home_empty), icon = AppIcons.Waves,
                            action = { PrimaryButton(stringResource(R.string.home_create), onClick = { onEdit(vm.newId()) }, icon = Icons.Default.Add) },
                        )
                    }
                } else if (shown.isEmpty() && !selecting) {
                    item {
                        EmptyState(
                            title = stringResource(R.string.home_group_empty_title), body = stringResource(R.string.home_group_empty),
                            action = { OutlinedAppButton(stringResource(R.string.home_create), onClick = { onEdit(vm.newId()) }, icon = Icons.Default.Add) },
                        )
                    }
                }
                items((if (selecting) voices else shown), key = { it.id }) { v ->
                    VoiceRow(
                        voice = v,
                        isDefault = v.id == defaultId,
                        playing = playingKey == v.id,
                        selecting = selecting,
                        checked = v.id in selected,
                        decode = decode,
                        onClick = {
                            if (selecting) selected = if (v.id in selected) selected - v.id else selected + v.id
                            else if (v.id != defaultId) { vm.setDefaultVoice(v.id); haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove) }
                        },
                        onLongClick = if (selecting) null else ({ selecting = true; selected = setOf(v.id) }),
                        onPlay = { vm.audition(v) },
                        onEdit = { onEdit(v.id) },
                        onMove = { moveFor = v },
                        onDelete = { deleteFor = v },
                    )
                }
            }
            }
        }

        if (!selecting && voices.isNotEmpty()) {
            FloatingActionButton(
                onClick = { onEdit(vm.newId()) },
                shape = CircleShape, containerColor = MaterialTheme.colorScheme.primary, contentColor = MaterialTheme.colorScheme.onPrimary,
                modifier = Modifier.align(Alignment.BottomEnd).padding(16.dp),
            ) { Icon(Icons.Default.Add, contentDescription = stringResource(R.string.home_create), modifier = Modifier.size(28.dp)) }
        }
        if (selecting) {
            Surface(Modifier.align(Alignment.BottomCenter).fillMaxWidth(), color = MaterialTheme.colorScheme.surface, border = androidx.compose.foundation.BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant)) {
                Row(Modifier.padding(horizontal = 8.dp, vertical = 8.dp), horizontalArrangement = Arrangement.SpaceEvenly) {
                    ActionTile(AppIcons.Folder, stringResource(R.string.batch_group), enabled = anySelected) { pickGroup = true }
                    ActionTile(Icons.Default.Build, stringResource(R.string.batch_precision), enabled = anySelected) { pickPrecision = true }
                    ActionTile(Icons.Default.Delete, stringResource(R.string.action_delete), enabled = anySelected, destructive = true) { confirmDelete = true }
                }
            }
        }

        deleteFor?.let { v ->
            ConfirmDialog(
                title = stringResource(R.string.home_delete_title, v.name), body = stringResource(R.string.home_delete_body),
                confirm = stringResource(R.string.action_delete), onConfirm = { vm.deleteVoice(v.id) }, onDismiss = { deleteFor = null },
                dismiss = stringResource(R.string.action_cancel),
            )
        }
        deleteGroupFor?.let { g ->
            ConfirmDialog(
                title = stringResource(R.string.home_delete_group_title, g.name), body = stringResource(R.string.home_delete_group_body, voices.count { it.groupId == g.id }),
                confirm = stringResource(R.string.action_delete), onConfirm = { vm.deleteGroup(g.id); selectedGroup = null; deleteGroupFor = null }, onDismiss = { deleteGroupFor = null },
                dismiss = stringResource(R.string.action_cancel),
            )
        }
        moveFor?.let { v ->
            PickerDialog(
                title = stringResource(R.string.home_move_to_group), options = groups, selected = groups.firstOrNull { it.id == v.groupId },
                label = { it.membershipName }, onSelect = { vm.moveToGroup(listOf(v.id), it.id); moveFor = null }, onDismiss = { moveFor = null },
            )
        }
        if (newGroupOpen) {
            var name by remember { mutableStateOf("") }
            FormSheet(
                title = stringResource(R.string.home_new_group), onDismiss = { newGroupOpen = false }, confirmLabel = stringResource(R.string.action_add),
                onConfirm = { if (name.isNotBlank()) { vm.saveGroup(name); selectedGroup = null; newGroupOpen = false } }, confirmEnabled = name.isNotBlank(),
            ) { OutlinedTextField(name, { name = it }, label = { Text(stringResource(R.string.home_new_group_hint)) }, singleLine = true, shape = ControlShape, modifier = Modifier.fillMaxWidth()) }
        }
        if (pickGroup) {
            PickerDialog(
                title = stringResource(R.string.batch_group), options = groups, selected = null, label = { it.membershipName },
                onSelect = { vm.moveToGroup(selected, it.id); pickGroup = false; exitSelection() }, onDismiss = { pickGroup = false },
            )
        }
        if (pickPrecision) {
            var steps by remember { mutableStateOf(4) }
            FormSheet(
                title = stringResource(R.string.batch_precision), onDismiss = { pickPrecision = false }, confirmLabel = stringResource(R.string.action_save),
                onConfirm = { vm.setPrecision(selected, steps); pickPrecision = false; exitSelection() },
            ) {
                Text(stringResource(R.string.batch_set_precision, selected.size), style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                Stepper(steps, { steps = it }, min = 1, max = 20, modifier = Modifier.align(Alignment.CenterHorizontally))
            }
        }
        if (confirmDelete) {
            ConfirmDialog(
                title = stringResource(R.string.action_delete), body = stringResource(R.string.batch_delete_confirm, selected.size),
                confirm = stringResource(R.string.action_delete), onConfirm = { vm.deleteVoices(selected); exitSelection() },
                onDismiss = { confirmDelete = false }, dismiss = stringResource(R.string.action_cancel),
            )
        }
        if (ioSheetOpen) ImportExportSheet(vm, onDismiss = { ioSheetOpen = false })
    }
}

/** A text tab with a short accent underline: the group filter for the list. Long-press offers to delete a user group. */
@OptIn(ExperimentalFoundationApi::class)
@Composable
fun GroupTab(label: String, selected: Boolean, onLongClick: (() -> Unit)? = null, onClick: () -> Unit) {
    val scheme = MaterialTheme.colorScheme
    // The label is centred in the 48 dp row like the "+" button next to it; the underline is pinned to the bottom.
    val click = if (onLongClick == null) Modifier.clickable(onClick = onClick) else Modifier.combinedClickable(onLongClick = onLongClick, onClick = onClick)
    Box(
        Modifier.clip(ControlShape).then(click).heightIn(min = 48.dp).padding(horizontal = 12.dp, vertical = 8.dp)
            .semantics { role = Role.Tab; this.selected = selected },
        contentAlignment = Alignment.Center,
    ) {
        Text(label, style = MaterialTheme.typography.titleMedium.copy(fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Medium), color = if (selected) scheme.onSurface else scheme.onSurfaceVariant)
        Box(
            Modifier.align(Alignment.BottomCenter).padding(bottom = 6.dp).width(20.dp).height(3.dp).clip(RoundedCornerShape(2.dp))
                .background(if (selected) scheme.primary else Color.Transparent),
        )
    }
}

@Composable
private fun ActionTile(icon: ImageVector, label: String, enabled: Boolean, destructive: Boolean = false, onClick: () -> Unit) {
    val tint = when { !enabled -> MaterialTheme.colorScheme.onSurface.copy(alpha = 0.38f); destructive -> MaterialTheme.colorScheme.error; else -> MaterialTheme.colorScheme.primary }
    Column(
        Modifier.clip(ControlShape).clickable(enabled = enabled, onClick = onClick).padding(horizontal = 18.dp, vertical = 6.dp).semantics { role = Role.Button },
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Surface(shape = CircleShape, color = if (enabled) (if (destructive) MaterialTheme.colorScheme.errorContainer else MaterialTheme.colorScheme.primaryContainer) else MaterialTheme.colorScheme.surfaceContainerHigh) {
            Box(Modifier.size(44.dp), contentAlignment = Alignment.Center) { Icon(icon, contentDescription = null, tint = tint, modifier = Modifier.size(22.dp)) }
        }
        Spacer(Modifier.height(4.dp))
        Text(label, style = MaterialTheme.typography.labelMedium, color = tint)
    }
}

/** A 40 dp outlined circle in a 48 dp touch target: the play and more buttons of a voice row share it so they stay one size. */
@Composable
private fun CircleButton(icon: ImageVector, label: String, tint: Color, border: Color, onClick: () -> Unit, playing: Boolean = false) {
    Box(
        Modifier.minimumInteractiveComponentSize().size(40.dp).clip(CircleShape).border(1.dp, border, CircleShape)
            .clickable(onClick = onClick, role = Role.Button).semantics { stateDescription = if (playing) "playing" else "" },
        contentAlignment = Alignment.Center,
    ) { Icon(icon, contentDescription = label, tint = tint, modifier = Modifier.size(22.dp)) }
}

/**
 * One voice as a track: its reference clip as bars, name and language, then play and a menu for
 * edit / move / delete. Tapping the row makes it the default voice; long-press starts multi-select.
 * [onMove] and [onDelete] are null where those actions make no sense (search results).
 */
@OptIn(ExperimentalFoundationApi::class)
@Composable
fun VoiceRow(
    voice: VoiceProfile, isDefault: Boolean, playing: Boolean, decode: (File) -> Pcm?,
    onClick: () -> Unit, onPlay: () -> Unit, onEdit: () -> Unit,
    onMove: (() -> Unit)? = null, onDelete: (() -> Unit)? = null, onLongClick: (() -> Unit)? = null,
    selecting: Boolean = false, checked: Boolean = false, highlight: String? = null,
) {
    val scheme = MaterialTheme.colorScheme
    var menuOpen by remember { mutableStateOf(false) }
    val peaks = rememberWavePeaks(voice.refAudioPath, decode)
    val railHeight by animateDpAsState(if (isDefault && !selecting) 40.dp else 0.dp, tween(200), label = "rail")
    val accent = if (isDefault) scheme.primary else scheme.secondary
    val meta = listOfNotNull(languageLabel(voice.language))

    Box(Modifier.fillMaxWidth()) {
        Box(Modifier.align(Alignment.CenterStart).padding(start = 4.dp).width(4.dp).height(railHeight).clip(RoundedCornerShape(2.dp)).background(scheme.primary))
        val click = if (selecting) Modifier.toggleable(value = checked, role = Role.Checkbox, onValueChange = { onClick() })
        else Modifier.combinedClickable(role = Role.Button, onLongClick = onLongClick, onClick = onClick)
        val defaultState = stringResource(R.string.home_default_state)
        Row(
            Modifier.fillMaxWidth().heightIn(min = 76.dp).then(click)
                .semantics(mergeDescendants = true) { if (isDefault && !selecting) stateDescription = defaultState }
                .padding(start = 20.dp, end = 12.dp, top = 10.dp, bottom = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            if (selecting) {
                Checkbox(checked = checked, onCheckedChange = null)
                Spacer(Modifier.width(12.dp))
            } else {
                Box(Modifier.size(width = 56.dp, height = 44.dp), contentAlignment = Alignment.Center) {
                    WaveformThumb(peaks, playing, modifier = Modifier.fillMaxSize(), color = accent, activeColor = scheme.primary)
                }
                Spacer(Modifier.width(14.dp))
            }
            Column(Modifier.weight(1f)) {
                Text(
                    highlightText(voice.name, highlight, MaterialTheme.typography.titleMedium, scheme.primaryContainer, scheme.onPrimaryContainer),
                    style = MaterialTheme.typography.titleMedium, maxLines = 1, overflow = TextOverflow.Ellipsis,
                )
                if (meta.isNotEmpty()) {
                    Spacer(Modifier.height(2.dp))
                    Text(meta.joinToString("  ·  "), style = MaterialTheme.typography.bodySmall, color = scheme.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
            }
            if (!selecting) {
                Spacer(Modifier.width(4.dp))
                CircleButton(
                    if (playing) AppIcons.Stop else Icons.Default.PlayArrow, stringResource(if (playing) R.string.home_stop_preview else R.string.home_preview, voice.name),
                    tint = scheme.primary, border = if (playing) scheme.primary else scheme.outline, onClick = onPlay, playing = playing,
                )
                Box {
                    CircleButton(Icons.Default.MoreVert, stringResource(R.string.home_more_options), tint = scheme.onSurfaceVariant, border = scheme.outline, onClick = { menuOpen = true })
                    DropdownMenu(expanded = menuOpen, onDismissRequest = { menuOpen = false }) {
                        DropdownMenuItem(text = { Text(stringResource(R.string.action_edit)) }, leadingIcon = { Icon(Icons.Default.Edit, null) }, onClick = { menuOpen = false; onEdit() })
                        onMove?.let { act -> DropdownMenuItem(text = { Text(stringResource(R.string.home_move_to_group)) }, leadingIcon = { Icon(AppIcons.Folder, null) }, onClick = { menuOpen = false; act() }) }
                        onDelete?.let { act -> DropdownMenuItem(text = { Text(stringResource(R.string.action_delete)) }, leadingIcon = { Icon(Icons.Default.Delete, null) }, onClick = { menuOpen = false; act() }) }
                    }
                }
            }
        }
        HorizontalDivider(Modifier.padding(start = 20.dp, end = 16.dp), color = scheme.outlineVariant)
    }
}

/** Marks every case-insensitive match of [query] inside [text]; the rest of the text keeps the base style. */
fun highlightText(text: String, query: String?, base: TextStyle, markColor: Color, onMark: Color): AnnotatedString {
    val q = query?.trim().orEmpty()
    val baseSpan = SpanStyle(fontFamily = base.fontFamily, fontSize = base.fontSize, fontWeight = base.fontWeight, letterSpacing = base.letterSpacing, fontFeatureSettings = base.fontFeatureSettings)
    return buildAnnotatedString {
        append(text)
        addStyle(baseSpan, 0, text.length)
        if (q.isNotEmpty()) {
            val lower = text.lowercase(Locale.ROOT); val ql = q.lowercase(Locale.ROOT)
            var i = 0
            while (true) {
                val at = lower.indexOf(ql, i)
                if (at < 0) break
                addStyle(SpanStyle(background = markColor, color = onMark), at, at + q.length)
                i = at + q.length
            }
        }
    }
}

@Composable
fun SearchScreen(vm: MainViewModel, onEdit: (String) -> Unit) {
    val voices by vm.voices.collectAsState()
    val defaultId by vm.defaultVoiceId.collectAsState()
    val playingKey by vm.playingKey.collectAsState()
    var query by rememberSaveable { mutableStateOf("") }
    val focus = remember { FocusRequester() }
    val decode = remember(vm) { { f: File -> vm.synth.refProcessor.decode(f) } }
    LaunchedEffect(Unit) { focus.requestFocus() }
    val q = query.trim().lowercase(Locale.ROOT)
    val shown = voices.filter {
        q.isEmpty() || it.name.lowercase(Locale.ROOT).contains(q) || it.language.lowercase(Locale.ROOT).contains(q)
    }

    Column(Modifier.fillMaxSize()) {
        OutlinedTextField(
            value = query, onValueChange = { query = it },
            modifier = Modifier.fillMaxWidth().padding(horizontal = ScreenPadding, vertical = 8.dp).focusRequester(focus),
            placeholder = { Text(stringResource(R.string.search_hint)) }, singleLine = true, shape = ControlShape,
            leadingIcon = { Icon(Icons.Default.Search, contentDescription = null) },
            trailingIcon = if (query.isNotEmpty()) ({ IconButton(onClick = { query = "" }) { Icon(Icons.Default.Close, contentDescription = stringResource(R.string.search_close)) } }) else null,
            keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
            colors = OutlinedTextFieldDefaults.colors(
                focusedContainerColor = MaterialTheme.colorScheme.surface, unfocusedContainerColor = MaterialTheme.colorScheme.surface,
                unfocusedBorderColor = MaterialTheme.colorScheme.outlineVariant,
            ),
        )
        Text(
            if (q.isEmpty()) stringResource(R.string.search_all, voices.size) else stringResource(R.string.search_count, shown.size, voices.size),
            style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.padding(start = ScreenPadding + 4.dp, end = ScreenPadding, top = 4.dp, bottom = 4.dp),
        )
        LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(bottom = 24.dp)) {
            if (shown.isEmpty()) {
                item {
                    EmptyState(
                        title = stringResource(R.string.search_no_result, query.trim()), body = stringResource(R.string.search_no_result_body),
                        action = { TextAction(stringResource(R.string.search_close), onClick = { query = "" }) },
                    )
                }
            }
            items(shown, key = { it.id }) { v ->
                VoiceRow(
                    voice = v, isDefault = v.id == defaultId, playing = playingKey == v.id, decode = decode, highlight = q.ifEmpty { null },
                    onClick = { if (v.id != defaultId) vm.setDefaultVoice(v.id) }, onPlay = { vm.audition(v) }, onEdit = { onEdit(v.id) },
                )
            }
        }
    }
}
