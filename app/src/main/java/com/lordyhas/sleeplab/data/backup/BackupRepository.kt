package com.lordyhas.sleeplab.data.backup

import android.content.Context
import android.database.sqlite.SQLiteDatabase
import android.database.sqlite.SQLiteException
import android.net.Uri
import android.util.Log
import androidx.room.Room
import androidx.room.withTransaction
import com.lordyhas.sleeplab.data.local.ALL_MIGRATIONS
import com.lordyhas.sleeplab.data.local.AppDatabase
import com.lordyhas.sleeplab.data.repository.SettingsRepository
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.io.File
import java.io.InputStream
import java.io.OutputStream

/**
 * Backs up everything to files in a folder of the user's, which outlive the app, and restores
 * them. Backups are made by `BackupJobService` after the data changes.
 */
class BackupRepository(
    private val context: Context,
    private val database: AppDatabase,
    private val settings: SettingsRepository,
    private val preferences: BackupPreferences,
    private val clipsRoot: File,
    private val isRecording: () -> Boolean
) {
    /** One backup or restore at a time. */
    private val mutex = Mutex()
    private val workDir = File(context.cacheDir, "backup")

    suspend fun hasNights(): Boolean = database.backupDao().countFinishedNights() > 0

    /** Starts using a folder, in place of the previous one. */
    fun useFolder(tree: Uri) {
        BackupFolder(context, tree).keepAccess()
        val previous = preferences.state.value.folder
        preferences.setFolder(tree)
        if (previous != null && previous != tree) BackupFolder(context, previous).releaseAccess()
    }

    /** Turns backups off. The files already made stay in the folder. */
    fun forgetFolder() {
        preferences.state.value.folder?.let { BackupFolder(context, it).releaseAccess() }
        preferences.setFolder(null)
    }

    suspend fun list(): List<BackupFile> = withContext(Dispatchers.IO) { folder()?.list().orEmpty() }

    /** Writes a new backup, then drops the outdated ones. Returns false (and says so in the state) on failure. */
    suspend fun backUp(): Boolean = withContext(Dispatchers.IO) {
        mutex.withLock {
            val folder = folder() ?: return@withLock false
            // An empty app has nothing to save.
            if (!hasNights()) return@withLock true
            try {
                val now = System.currentTimeMillis()
                val name = BackupNames.create(now, preferences.installId)
                val archive = File(workDir, "backup.zip")
                try {
                    export(preferences.state.value.includeClips) { archive.outputStream() }
                    folder.create(name) { out -> archive.inputStream().use { it.copyTo(out) } }
                    preferences.setSucceeded(now, archive.length())
                } finally {
                    workDir.deleteRecursively()
                }
                removeOutdated(folder, name)
                true
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Log.e(TAG, "Backup failed", e)
                preferences.setFailed()
                false
            }
        }
    }

    private fun removeOutdated(folder: BackupFolder, current: String) {
        try {
            val files = folder.list()
            val outdated = BackupNames.outdated(files.map { it.fileName }, current).toSet()
            files.filter { it.fileName in outdated }.forEach { folder.delete(it.uri) }
        } catch (e: Exception) {
            Log.w(TAG, "Could not remove old backups", e) // the new one is safe, try again next time
        }
    }

    /** Deletes every backup in the folder, whichever install made it. */
    suspend fun deleteAll() = withContext(Dispatchers.IO) {
        mutex.withLock {
            val folder = folder() ?: return@withLock
            folder.list().forEach { folder.delete(it.uri) }
            preferences.clearLastBackup()
        }
    }

    /** Replaces everything in the app with a backup, or throws and changes nothing. */
    suspend fun restore(file: BackupFile) = withContext(Dispatchers.IO) {
        mutex.withLock {
            val folder = folder() ?: throw RestoreException(RestoreProblem.INVALID)
            folder.open(file).use { import(it) }
        }
    }

    private fun folder(): BackupFolder? = preferences.state.value.folder?.let { BackupFolder(context, it) }

    /** Writes the backup archive. The night being recorded, if any, is left out. */
    internal suspend fun export(includeClips: Boolean, open: () -> OutputStream) {
        workDir.mkdirs()
        val snapshot = File(workDir, "snapshot.db")
        try {
            copyDatabase(snapshot)
            val (nights, clips) = prepareSnapshot(snapshot, includeClips)
            BackupArchive.write(open(), BackupManifest(nights, settings.export()), snapshot, clipsRoot, clips)
        } finally {
            SQLiteDatabase.deleteDatabase(snapshot)
        }
    }

    /**
     * Copies the live database with its write-ahead log. Inside a transaction nobody else can
     * write or checkpoint, so the two files match.
     */
    private suspend fun copyDatabase(target: File) {
        val source = context.getDatabasePath(database.openHelper.databaseName)
        SQLiteDatabase.deleteDatabase(target)
        database.withTransaction {
            source.copyTo(target, overwrite = true)
            val wal = File(source.path + "-wal")
            if (wal.exists()) wal.copyTo(File(target.path + "-wal"), overwrite = true)
        }
    }

    /** Folds the log into the file, drops the open night and makes clip paths portable. */
    private fun prepareSnapshot(file: File, includeClips: Boolean): Pair<Int, List<String>> {
        val clips = mutableListOf<String>()
        val nights: Int
        SQLiteDatabase.openDatabase(file.path, null, SQLiteDatabase.OPEN_READWRITE).use { db ->
            db.rawQuery("PRAGMA journal_mode=DELETE", null).use { it.moveToFirst() }
            listOf("snore_events", "noise_samples", "session_factors").forEach { table ->
                db.execSQL("DELETE FROM $table WHERE sessionId IN (SELECT id FROM sleep_sessions WHERE endTime = 0)")
            }
            db.execSQL("DELETE FROM sleep_sessions WHERE endTime = 0")

            val paths = db.rawQuery("SELECT id, clipPath FROM snore_events WHERE clipPath IS NOT NULL", null).use { c ->
                buildMap { while (c.moveToNext()) put(c.getInt(0), c.getString(1)) }
            }
            paths.forEach { (id, path) ->
                val relative = relativeClipPath(path).takeIf { includeClips && File(clipsRoot, it).isFile }
                db.execSQL("UPDATE snore_events SET clipPath = ? WHERE id = ?", arrayOf<Any?>(relative, id))
                relative?.let(clips::add)
            }
            nights = db.rawQuery("SELECT COUNT(*) FROM sleep_sessions", null).use { it.moveToFirst(); it.getInt(0) }
            // Deleted nights must not linger in the file's free pages.
            db.execSQL("VACUUM")
        }
        return nights to clips.filter(BackupArchive::isClipPath)
    }

    private fun relativeClipPath(path: String): String = File(path).let { "${it.parentFile?.name}/${it.name}" }

    /** Reads a backup archive and replaces the app's data with it. */
    internal suspend fun import(input: InputStream) {
        val importFile = context.getDatabasePath(IMPORT_DB)
        val stagedClips = File(workDir, "clips")
        try {
            workDir.deleteRecursively()
            SQLiteDatabase.deleteDatabase(importFile)
            val manifest = BackupArchive.read(input, importFile, stagedClips)
            checkVersion(importFile)

            // Opening it with Room brings an older backup up to date through the usual migrations.
            val imported = Room.databaseBuilder(context, AppDatabase::class.java, IMPORT_DB)
                .addMigrations(*ALL_MIGRATIONS)
                .build()
            try {
                // SQLite replaces a file it finds corrupt with an empty one: never restore that.
                if (imported.backupDao().sessions().size != manifest.nights) {
                    throw RestoreException(RestoreProblem.INVALID)
                }
                withContext(NonCancellable) {
                    replaceRows(imported, stagedClips)
                    replaceClips(stagedClips)
                    settings.import(manifest.settings)
                }
            } finally {
                imported.close()
            }
        } catch (e: SQLiteException) {
            throw RestoreException(RestoreProblem.INVALID, e)
        } catch (e: IllegalStateException) {
            // Room: the schema is not ours.
            if (e is CancellationException) throw e
            throw RestoreException(RestoreProblem.INVALID, e)
        } finally {
            SQLiteDatabase.deleteDatabase(importFile)
            workDir.deleteRecursively()
        }
    }

    private fun checkVersion(file: File) {
        val version = SQLiteDatabase.openDatabase(file.path, null, SQLiteDatabase.OPEN_READWRITE).use { it.version }
        if (version > database.openHelper.readableDatabase.version) {
            throw RestoreException(RestoreProblem.NEWER_VERSION)
        }
    }

    /** All or nothing: a failure leaves the current data as it was. */
    private suspend fun replaceRows(from: AppDatabase, stagedClips: File) {
        val source = from.backupDao()
        val target = database.backupDao()
        database.withTransaction {
            if (isRecording()) throw RestoreException(RestoreProblem.RECORDING)
            target.deleteAllSessions()
            target.deleteAllTreatments()
            target.deleteAllFactors()

            target.insertTreatments(source.treatments())
            target.insertFactors(source.factors())
            // Night by night: a year of samples would not fit comfortably in memory.
            source.sessions().forEach { session ->
                target.insertSession(session)
                target.insertEvents(
                    from.snoreEventDao().getEventsForSessionDirect(session.id).map { event ->
                        val clip = event.clipPath?.takeIf { BackupArchive.isClipPath(it) && File(stagedClips, it).isFile }
                        event.copy(clipPath = clip?.let { File(clipsRoot, it).absolutePath })
                    }
                )
                target.insertSamples(from.noiseSampleDao().getSamplesForSession(session.id))
            }
            target.insertSessionFactors(source.sessionFactors())
        }
    }

    private fun replaceClips(staged: File) {
        clipsRoot.deleteRecursively()
        if (staged.isDirectory && !staged.renameTo(clipsRoot)) staged.copyRecursively(clipsRoot, overwrite = true)
    }

    private companion object {
        const val TAG = "BackupRepository"
        const val IMPORT_DB = "backup_import"
    }
}
