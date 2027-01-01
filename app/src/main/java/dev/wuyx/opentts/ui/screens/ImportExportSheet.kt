package dev.wuyx.opentts.ui.screens

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import dev.wuyx.opentts.R
import dev.wuyx.opentts.ui.MainViewModel
import dev.wuyx.opentts.ui.icons.AppIcons
import kotlinx.coroutines.launch

/** Voice pack sheet: export every voice as one zip, or import a pack (merge or replace). */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ImportExportSheet(vm: MainViewModel, onDismiss: () -> Unit) {
    val voices by vm.voices.collectAsState()
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    var pendingImport by remember { mutableStateOf<android.net.Uri?>(null) }
    val scheme = MaterialTheme.colorScheme

    val exporter = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/zip")) { uri ->
        uri ?: return@rememberLauncherForActivityResult
        scope.launch {
            if (vm.exportVoicePack(uri)) vm.showMessage(ctx.getString(R.string.io_export_done, uri.lastPathSegment ?: "?"))
            onDismiss()
        }
    }
    val importer = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        uri ?: return@rememberLauncherForActivityResult
        pendingImport = uri
    }

    ModalBottomSheet(onDismissRequest = onDismiss, sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true), shape = SheetShape, containerColor = scheme.surface) {
        Column(Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).padding(horizontal = 24.dp).padding(bottom = 16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Text(stringResource(R.string.io_title), style = MaterialTheme.typography.headlineSmall)
            Text(stringResource(R.string.io_voice_pack_body), style = MaterialTheme.typography.bodyMedium, color = scheme.onSurfaceVariant)
            Spacer(Modifier.height(4.dp))
            OutlinedAppButton(stringResource(R.string.action_export) + " · " + stringResource(R.string.io_voice_count, voices.size), onClick = { exporter.launch("opentts-voices.zip") }, icon = AppIcons.Upload, enabled = voices.isNotEmpty(), modifier = Modifier.fillMaxWidth())
            OutlinedAppButton(stringResource(R.string.action_import), onClick = { importer.launch(arrayOf("application/zip", "application/octet-stream")) }, icon = AppIcons.Download, modifier = Modifier.fillMaxWidth())
            TextAction(stringResource(R.string.action_cancel), onClick = onDismiss, modifier = Modifier.align(Alignment.End))
        }
    }

    pendingImport?.let { uri ->
        ModalBottomSheet(onDismissRequest = { pendingImport = null }, sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true), shape = SheetShape, containerColor = scheme.surface) {
            Column(Modifier.fillMaxWidth().padding(horizontal = 24.dp).padding(bottom = 24.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Text(stringResource(R.string.action_import), style = MaterialTheme.typography.headlineSmall)
                Text(stringResource(R.string.io_import_body), style = MaterialTheme.typography.bodyMedium)
                Spacer(Modifier.height(4.dp))
                TonalButton(stringResource(R.string.io_merge), onClick = { scope.launch { runImport(vm, uri, true); pendingImport = null; onDismiss() } }, icon = AppIcons.Download, modifier = Modifier.fillMaxWidth())
                OutlinedAppButton(stringResource(R.string.io_replace), onClick = { scope.launch { runImport(vm, uri, false); pendingImport = null; onDismiss() } }, icon = Icons.Default.Delete, modifier = Modifier.fillMaxWidth())
                TextAction(stringResource(R.string.action_cancel), onClick = { pendingImport = null }, modifier = Modifier.align(Alignment.End))
            }
        }
    }
}

private suspend fun runImport(vm: MainViewModel, uri: android.net.Uri, merge: Boolean) {
    runCatching { vm.restoreBackup(uri, merge) }
        .onSuccess { vm.showMessage(vm.getMessage(R.string.io_restore_done, it)) }
        .onFailure { vm.showMessage(vm.getMessage(R.string.io_import_failed, it.message ?: "?")) }
}
