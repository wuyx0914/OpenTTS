package dev.wuyx.opentts.ui.screens

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.filled.Search
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExtendedFloatingActionButton
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Switch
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
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import dev.wuyx.opentts.R
import dev.wuyx.opentts.data.Rule
import dev.wuyx.opentts.engine.PronunciationRules
import dev.wuyx.opentts.ui.MainViewModel
import kotlinx.coroutines.launch

private const val SAMPLE = "(?i)repo"
private val MonoField = TextStyle(fontFamily = FontFamily.Monospace)

/** Ordered regex → replacement rules: search, a switch per rule, editing in a sheet, import/export as text. */
@Composable
fun RulesScreen(vm: MainViewModel) {
    val rules by vm.rules.collectAsState()
    var query by rememberSaveable { mutableStateOf("") }
    var editing by remember { mutableStateOf<Rule?>(null) }
    var adding by remember { mutableStateOf(false) }
    var menu by remember { mutableStateOf(false) }
    val scope = rememberCoroutineScope()
    val ctx = LocalContext.current
    val scheme = MaterialTheme.colorScheme
    val exporter = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("text/plain")) { uri ->
        uri?.let { u -> scope.launch { vm.exportRules(u); vm.showMessage(ctx.getString(R.string.io_export_done, u.lastPathSegment ?: "?")) } }
    }
    val importer = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        uri?.let { u -> scope.launch { runCatching { vm.importRules(u) }.onSuccess { vm.showMessage(ctx.getString(R.string.rules_imported, it)) } } }
    }
    val q = query.trim().lowercase()
    val shown = rules.filter { q.isEmpty() || it.pattern.lowercase().contains(q) || it.replacement.lowercase().contains(q) }

    Box(Modifier.fillMaxSize()) {
        Column(Modifier.fillMaxSize()) {
            Row(Modifier.fillMaxWidth().padding(start = ScreenPadding, end = 8.dp, top = 8.dp, bottom = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                OutlinedTextField(
                    value = query, onValueChange = { query = it }, singleLine = true, shape = ControlShape, placeholder = { Text(stringResource(R.string.rules_search)) },
                    leadingIcon = { Icon(Icons.Default.Search, contentDescription = null) },
                    trailingIcon = if (query.isNotEmpty()) ({ IconButton(onClick = { query = "" }) { Icon(Icons.Default.Close, contentDescription = stringResource(R.string.search_close)) } }) else null,
                    colors = OutlinedTextFieldDefaults.colors(focusedContainerColor = scheme.surface, unfocusedContainerColor = scheme.surface, unfocusedBorderColor = scheme.outlineVariant),
                    modifier = Modifier.weight(1f),
                )
                Box {
                    IconButton(onClick = { menu = true }) { Icon(Icons.Default.MoreVert, contentDescription = stringResource(R.string.home_more_options)) }
                    DropdownMenu(expanded = menu, onDismissRequest = { menu = false }) {
                        DropdownMenuItem(text = { Text(stringResource(R.string.rules_import_file)) }, leadingIcon = { Icon(dev.wuyx.opentts.ui.icons.AppIcons.Download, null) }, onClick = { menu = false; importer.launch(arrayOf("text/plain", "*/*")) })
                        DropdownMenuItem(text = { Text(stringResource(R.string.rules_export_file)) }, leadingIcon = { Icon(dev.wuyx.opentts.ui.icons.AppIcons.Upload, null) }, onClick = { menu = false; exporter.launch("opentts-rules.txt") })
                    }
                }
            }
            Text(
                stringResource(R.string.rules_count, rules.size) + "  ·  " + stringResource(R.string.rules_body),
                style = MaterialTheme.typography.bodySmall, color = scheme.onSurfaceVariant, modifier = Modifier.padding(horizontal = ScreenPadding + 4.dp, vertical = 6.dp),
            )
            LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(bottom = 96.dp)) {
                if (shown.isEmpty()) {
                    item {
                        EmptyState(
                            title = stringResource(if (rules.isEmpty()) R.string.rules_empty_title else R.string.rules_search_no_result), body = stringResource(R.string.rules_empty_body),
                            action = if (rules.isEmpty()) ({ PrimaryButton(stringResource(R.string.rules_add), onClick = { adding = true }, icon = Icons.Default.Add) }) else null,
                        )
                    }
                }
                items(shown, key = { it.pattern + it.replacement }) { r ->
                    RuleRow(r, onToggle = { on -> vm.saveRules(rules.map { if (it == r) it.copy(enabled = on) else it }) }, onEdit = { editing = r }, onDelete = { vm.saveRules(rules - r) })
                }
            }
        }
        if (rules.isNotEmpty()) {
            ExtendedFloatingActionButton(
                text = { Text(stringResource(R.string.rules_add), style = MaterialTheme.typography.labelLarge) }, icon = { Icon(Icons.Default.Add, contentDescription = null) },
                onClick = { adding = true }, shape = ControlShape, containerColor = scheme.primary, contentColor = scheme.onPrimary,
                modifier = Modifier.align(Alignment.BottomEnd).padding(16.dp),
            )
        }
        if (adding || editing != null) {
            RuleSheet(
                initial = editing, title = stringResource(if (editing == null) R.string.rules_add else R.string.rules_edit),
                onDismiss = { adding = false; editing = null },
                onSave = { newRule ->
                    val old = editing
                    val list = if (old == null) rules + newRule else rules.map { if (it == old) newRule else it }
                    vm.saveRules(list)
                    adding = false; editing = null
                },
            )
        }
    }
}

@Composable
private fun RuleRow(rule: Rule, onToggle: (Boolean) -> Unit, onEdit: () -> Unit, onDelete: () -> Unit) {
    val scheme = MaterialTheme.colorScheme
    var menu by remember { mutableStateOf(false) }
    val ink = if (rule.enabled) scheme.onSurface else scheme.onSurface.copy(alpha = 0.5f)
    Column(Modifier.fillMaxWidth()) {
        Row(Modifier.fillMaxWidth().heightIn(min = 64.dp), verticalAlignment = Alignment.CenterVertically) {
            Column(
                Modifier.weight(1f).clickable(onClick = onEdit).padding(horizontal = 16.dp, vertical = 10.dp),
            ) {
                Text(rule.pattern, style = MaterialTheme.typography.titleSmall.copy(fontFamily = FontFamily.Monospace), color = ink, maxLines = 1, overflow = TextOverflow.Ellipsis)
                Text("→ ${rule.replacement}", style = MaterialTheme.typography.bodyMedium.copy(fontFamily = FontFamily.Monospace), color = if (rule.enabled) scheme.onSurfaceVariant else ink, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
            Switch(checked = rule.enabled, onCheckedChange = onToggle)
            Box {
                IconButton(onClick = { menu = true }) { Icon(Icons.Default.MoreVert, contentDescription = stringResource(R.string.home_more_options), tint = scheme.onSurfaceVariant) }
                DropdownMenu(expanded = menu, onDismissRequest = { menu = false }) {
                    DropdownMenuItem(text = { Text(stringResource(R.string.action_edit)) }, leadingIcon = { Icon(Icons.Default.Edit, null) }, onClick = { menu = false; onEdit() })
                    DropdownMenuItem(text = { Text(stringResource(R.string.action_delete)) }, leadingIcon = { Icon(Icons.Default.Delete, null) }, onClick = { menu = false; onDelete() })
                }
            }
            Spacer(Modifier.width(4.dp))
        }
        HorizontalDivider(Modifier.padding(start = 16.dp), color = scheme.outlineVariant)
    }
}

@Composable
private fun RuleSheet(initial: Rule?, title: String, onDismiss: () -> Unit, onSave: (Rule) -> Unit) {
    var pattern by remember { mutableStateOf(initial?.pattern ?: SAMPLE) }
    val ctx = LocalContext.current
    var replacement by remember { mutableStateOf(initial?.replacement ?: ctx.getString(R.string.rules_sample_replacement)) }
    val error = PronunciationRules.validate(pattern).takeIf { pattern.isNotEmpty() }
    FormSheet(
        title = title, onDismiss = onDismiss, confirmLabel = stringResource(R.string.action_save),
        onConfirm = { if (error == null && pattern.isNotEmpty()) onSave(Rule(pattern, replacement, initial?.enabled ?: true)) },
        confirmEnabled = error == null && pattern.isNotEmpty(),
    ) {
        OutlinedTextField(
            pattern, { pattern = it }, label = { Text(stringResource(R.string.rules_pattern)) }, textStyle = MonoField, singleLine = true, shape = ControlShape,
            isError = error != null, supportingText = error?.let { { Text(stringResource(R.string.rules_invalid), color = MaterialTheme.colorScheme.error) } }, modifier = Modifier.fillMaxWidth(),
        )
        OutlinedTextField(replacement, { replacement = it }, label = { Text(stringResource(R.string.rules_replacement)) }, textStyle = MonoField, singleLine = true, shape = ControlShape, modifier = Modifier.fillMaxWidth())
        Text(stringResource(R.string.rules_body), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}
