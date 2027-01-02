package com.lordyhas.sleeplab.data.backup

import android.content.Context
import android.net.Uri
import androidx.core.content.edit
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import java.util.UUID

data class BackupState(
    /** Folder the user picked; null = backups are off. */
    val folder: Uri? = null,
    val includeClips: Boolean = false,
    /** 0 = never. */
    val lastBackupAt: Long = 0L,
    val lastBackupBytes: Long = 0L,
    /** The latest attempt failed (folder removed, access withdrawn, storage full…). */
    val failed: Boolean = false
)

/**
 * Where and how to back up. Kept in its own file, excluded from Android's backup: after a
 * reinstall the access to the folder is gone and the install id must be a new one.
 */
class BackupPreferences(context: Context) {
    private val prefs = context.getSharedPreferences("sleeplab_backup", Context.MODE_PRIVATE)

    /** Tells this install's backups from those of an earlier one or of another phone. */
    val installId: String by lazy {
        prefs.getString("install_id", null)
            ?: UUID.randomUUID().toString().take(6).also { id -> prefs.edit { putString("install_id", id) } }
    }

    private val _state = MutableStateFlow(
        BackupState(
            folder = prefs.getString("folder", null)?.let(Uri::parse),
            includeClips = prefs.getBoolean("include_clips", false),
            lastBackupAt = prefs.getLong("last_at", 0L),
            lastBackupBytes = prefs.getLong("last_bytes", 0L),
            failed = prefs.getBoolean("failed", false)
        )
    )
    val state: StateFlow<BackupState> = _state.asStateFlow()

    fun setFolder(folder: Uri?) =
        save(BackupState(folder = folder, includeClips = _state.value.includeClips))

    fun setIncludeClips(include: Boolean) = save(_state.value.copy(includeClips = include))

    fun setSucceeded(at: Long, bytes: Long) =
        save(_state.value.copy(lastBackupAt = at, lastBackupBytes = bytes, failed = false))

    fun setFailed() = save(_state.value.copy(failed = true))

    fun clearLastBackup() = save(_state.value.copy(lastBackupAt = 0L, lastBackupBytes = 0L, failed = false))

    private fun save(state: BackupState) {
        _state.value = state
        prefs.edit {
            putString("folder", state.folder?.toString())
            putBoolean("include_clips", state.includeClips)
            putLong("last_at", state.lastBackupAt)
            putLong("last_bytes", state.lastBackupBytes)
            putBoolean("failed", state.failed)
        }
    }
}
