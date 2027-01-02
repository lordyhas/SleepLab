package com.lordyhas.sleeplab.ui.screens.treatments

import android.net.Uri
import android.util.Log
import androidx.annotation.StringRes
import androidx.lifecycle.ViewModel
import com.lordyhas.sleeplab.R
import com.lordyhas.sleeplab.SleepLabApp
import com.lordyhas.sleeplab.data.backup.BackupFile
import com.lordyhas.sleeplab.data.backup.BackupState
import com.lordyhas.sleeplab.data.backup.RestoreException
import com.lordyhas.sleeplab.data.backup.RestoreProblem
import com.lordyhas.sleeplab.service.bedtime.BedtimeReminder
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

enum class BackupWork { SAVING, RESTORING, OTHER }

data class BackupUiState(
    val work: BackupWork? = null,
    /** Backups to choose from; null = the list is not shown. */
    val choices: List<BackupFile>? = null,
    /** Outcome of the last action. */
    @StringRes val message: Int? = null
)

class BackupViewModel : ViewModel() {
    private val app = SleepLabApp.instance
    private val repository = app.backupRepository

    val backup: StateFlow<BackupState> = app.backupPreferences.state

    private val _uiState = MutableStateFlow(BackupUiState())
    val uiState: StateFlow<BackupUiState> = _uiState.asStateFlow()

    /**
     * Uses the picked folder. If the user came to restore, or the app is still empty and the
     * folder holds backups (a reinstall), offers those; otherwise makes a first backup.
     */
    fun onFolderPicked(folder: Uri, toRestore: Boolean) = run(BackupWork.OTHER) {
        repository.useFolder(folder)
        val hasNights = repository.hasNights()
        val found = repository.list()
        when {
            found.isNotEmpty() && (toRestore || !hasNights) -> _uiState.update { it.copy(choices = found) }
            toRestore -> show(R.string.backup_none_found)
            hasNights -> save()
        }
    }

    fun backUpNow() = run(BackupWork.SAVING) { save() }

    private suspend fun save() {
        _uiState.update { it.copy(work = BackupWork.SAVING) }
        // A failure is shown by the card itself, from the saved state.
        if (repository.backUp()) {
            show(if (repository.hasNights()) R.string.backup_done else R.string.backup_nothing_yet)
        }
    }

    fun showBackups() = run(BackupWork.OTHER) {
        val found = repository.list()
        if (found.isEmpty()) show(R.string.backup_none_found) else _uiState.update { it.copy(choices = found) }
    }

    fun closeBackups() = _uiState.update { it.copy(choices = null) }

    fun restore(file: BackupFile) = run(BackupWork.RESTORING) {
        repository.restore(file)
        BedtimeReminder.sync(app)
        show(R.string.backup_restored)
    }

    fun deleteBackups() = run(BackupWork.OTHER) {
        repository.deleteAll()
        show(R.string.backup_deleted)
    }

    fun setIncludeClips(include: Boolean) = app.backupPreferences.setIncludeClips(include)

    fun turnOff() {
        repository.forgetFolder()
        _uiState.update { it.copy(message = null) }
    }

    private fun show(@StringRes message: Int) = _uiState.update { it.copy(message = message) }

    /** Runs in the app's scope: leaving the screen must not cut a backup or a restore short. */
    private fun run(work: BackupWork, block: suspend () -> Unit) {
        if (_uiState.value.work != null) return
        _uiState.update { BackupUiState(work = work) }
        app.appScope.launch {
            try {
                block()
            } catch (e: RestoreException) {
                Log.w("BackupViewModel", "Restore refused", e)
                show(
                    when (e.problem) {
                        RestoreProblem.INVALID -> R.string.backup_error_invalid
                        RestoreProblem.NEWER_VERSION -> R.string.backup_error_newer
                        RestoreProblem.RECORDING -> R.string.backup_error_recording
                    }
                )
            } catch (e: Exception) {
                Log.e("BackupViewModel", "Backup action failed", e)
                show(R.string.backup_error_folder)
            } finally {
                _uiState.update { it.copy(work = null) }
            }
        }
    }
}
