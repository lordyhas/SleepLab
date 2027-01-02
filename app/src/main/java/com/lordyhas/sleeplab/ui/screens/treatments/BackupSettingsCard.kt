package com.lordyhas.sleeplab.ui.screens.treatments

import android.content.ActivityNotFoundException
import android.net.Uri
import android.provider.DocumentsContract
import android.text.format.Formatter
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.DeleteOutline
import androidx.compose.material.icons.filled.Restore
import androidx.compose.material.icons.filled.Save
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.lifecycle.viewmodel.compose.viewModel
import com.lordyhas.sleeplab.R
import com.lordyhas.sleeplab.data.backup.BackupFile
import com.lordyhas.sleeplab.data.backup.BackupFolder
import com.lordyhas.sleeplab.ui.components.GlassCard
import com.lordyhas.sleeplab.ui.components.IconBadge
import com.lordyhas.sleeplab.ui.theme.SleepTealAccent
import java.text.DateFormat
import java.util.Date

/** Where the folder picker opens: the phone's Documents. */
private val documentsFolder: Uri =
    DocumentsContract.buildDocumentUri("com.android.externalstorage.documents", "primary:Documents")

/** Backups in a folder of the user's: turn on, back up, restore, delete. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun BackupSettingsCard(viewModel: BackupViewModel = viewModel()) {
    val context = LocalContext.current
    val backup by viewModel.backup.collectAsState()
    val uiState by viewModel.uiState.collectAsState()
    val idle = uiState.work == null
    val folder = backup.folder

    // Survives the picker taking the app's place.
    var pickingToRestore by rememberSaveable { mutableStateOf(false) }
    var pendingRestore by remember { mutableStateOf<BackupFile?>(null) }
    var confirmDelete by remember { mutableStateOf(false) }

    val picker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocumentTree()) { uri ->
        if (uri != null) viewModel.onFolderPicked(uri, pickingToRestore)
    }
    fun pickFolder(toRestore: Boolean) {
        pickingToRestore = toRestore
        try {
            picker.launch(folder ?: documentsFolder)
        } catch (e: ActivityNotFoundException) {
            // No file picker on this device: nothing to offer.
        }
    }

    GlassCard(modifier = Modifier.fillMaxWidth()) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            IconBadge(icon = Icons.Default.Save, tint = SleepTealAccent)
            Spacer(Modifier.width(12.dp))
            Column(modifier = Modifier.weight(1f)) {
                Text(stringResource(R.string.backup_title), style = MaterialTheme.typography.titleSmall)
                Text(
                    stringResource(R.string.backup_desc),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
            Spacer(Modifier.width(8.dp))
            Switch(
                checked = folder != null,
                enabled = idle,
                onCheckedChange = { on -> if (on) pickFolder(toRestore = false) else viewModel.turnOff() }
            )
        }

        if (folder != null) {
            Spacer(Modifier.height(16.dp))
            HorizontalDivider(color = Color.White.copy(alpha = 0.06f))
            Spacer(Modifier.height(8.dp))
            Row(verticalAlignment = Alignment.CenterVertically) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(BackupFolder.label(folder), style = MaterialTheme.typography.bodyMedium)
                    Text(
                        if (backup.lastBackupAt == 0L) stringResource(R.string.backup_never)
                        else stringResource(
                            R.string.backup_last,
                            formatBackupDate(backup.lastBackupAt),
                            Formatter.formatShortFileSize(context, backup.lastBackupBytes)
                        ),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
                TextButton(onClick = { pickFolder(toRestore = false) }, enabled = idle) {
                    Text(stringResource(R.string.backup_change_folder))
                }
            }
            if (backup.failed) {
                Text(
                    stringResource(R.string.backup_failed),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.error
                )
            }
            Spacer(Modifier.height(8.dp))
            Row(verticalAlignment = Alignment.CenterVertically) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(stringResource(R.string.backup_clips), style = MaterialTheme.typography.bodyMedium)
                    Text(
                        stringResource(R.string.backup_clips_desc),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
                Spacer(Modifier.width(8.dp))
                Switch(checked = backup.includeClips, onCheckedChange = viewModel::setIncludeClips)
            }
        }

        Spacer(Modifier.height(8.dp))
        FlowRow(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
            if (folder != null) {
                TextButton(onClick = viewModel::backUpNow, enabled = idle) {
                    Text(stringResource(R.string.backup_now))
                }
            }
            TextButton(
                onClick = { if (folder != null) viewModel.showBackups() else pickFolder(toRestore = true) },
                enabled = idle
            ) { Text(stringResource(R.string.backup_restore)) }
            if (folder != null) {
                TextButton(onClick = { confirmDelete = true }, enabled = idle) {
                    Text(stringResource(R.string.backup_delete), color = MaterialTheme.colorScheme.error)
                }
            }
        }

        if (!idle) LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
        uiState.message?.let { message ->
            Text(
                stringResource(message),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
    }

    uiState.choices?.let { choices ->
        AlertDialog(
            onDismissRequest = viewModel::closeBackups,
            icon = { Icon(Icons.Default.Restore, contentDescription = null) },
            title = { Text(stringResource(R.string.backup_choose_title)) },
            text = {
                LazyColumn(modifier = Modifier.heightIn(max = 320.dp)) {
                    items(choices, key = { it.uri.toString() }) { file ->
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clickable {
                                    viewModel.closeBackups()
                                    pendingRestore = file
                                }
                                .padding(vertical = 14.dp)
                        ) {
                            Text(formatBackupDate(file.createdAt), modifier = Modifier.weight(1f))
                            Text(
                                Formatter.formatShortFileSize(context, file.sizeBytes),
                                color = MaterialTheme.colorScheme.outline
                            )
                        }
                    }
                }
            },
            confirmButton = {
                TextButton(onClick = viewModel::closeBackups) { Text(stringResource(R.string.cancel)) }
            }
        )
    }

    pendingRestore?.let { file ->
        ConfirmDialog(
            icon = Icons.Default.Restore,
            title = stringResource(R.string.backup_restore_title),
            message = stringResource(R.string.backup_restore_message, formatBackupDate(file.createdAt)),
            action = stringResource(R.string.backup_restore_confirm),
            onConfirm = { viewModel.restore(file) },
            onDismiss = { pendingRestore = null }
        )
    }

    if (confirmDelete) {
        ConfirmDialog(
            icon = Icons.Default.DeleteOutline,
            title = stringResource(R.string.backup_delete_title),
            message = stringResource(R.string.backup_delete_message),
            action = stringResource(R.string.delete),
            onConfirm = viewModel::deleteBackups,
            onDismiss = { confirmDelete = false }
        )
    }

    // Blocks the app: a night must not start while the data is being replaced.
    if (uiState.work == BackupWork.RESTORING) {
        AlertDialog(
            onDismissRequest = {},
            title = { Text(stringResource(R.string.backup_restoring)) },
            text = { LinearProgressIndicator(modifier = Modifier.fillMaxWidth()) },
            confirmButton = {}
        )
    }
}

@Composable
private fun ConfirmDialog(
    icon: ImageVector,
    title: String,
    message: String,
    action: String,
    onConfirm: () -> Unit,
    onDismiss: () -> Unit
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        icon = { Icon(icon, contentDescription = null) },
        title = { Text(title) },
        text = { Text(message) },
        confirmButton = {
            Button(
                onClick = {
                    onDismiss()
                    onConfirm()
                },
                colors = ButtonDefaults.buttonColors(
                    containerColor = MaterialTheme.colorScheme.error,
                    contentColor = MaterialTheme.colorScheme.onError
                )
            ) { Text(action) }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text(stringResource(R.string.cancel)) } }
    )
}

private fun formatBackupDate(millis: Long): String =
    DateFormat.getDateTimeInstance(DateFormat.MEDIUM, DateFormat.SHORT).format(Date(millis))
