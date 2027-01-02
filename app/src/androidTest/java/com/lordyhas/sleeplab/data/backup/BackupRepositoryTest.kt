package com.lordyhas.sleeplab.data.backup

import android.content.Context
import android.content.ContextWrapper
import android.content.SharedPreferences
import androidx.room.Room
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.lordyhas.sleeplab.data.local.AppDatabase
import com.lordyhas.sleeplab.data.local.entity.FactorEntity
import com.lordyhas.sleeplab.data.local.entity.NoiseSampleEntity
import com.lordyhas.sleeplab.data.local.entity.SessionFactorCrossRef
import com.lordyhas.sleeplab.data.local.entity.SleepSessionEntity
import com.lordyhas.sleeplab.data.local.entity.SnoreEventEntity
import com.lordyhas.sleeplab.data.local.entity.TreatmentEntity
import com.lordyhas.sleeplab.data.repository.SettingsRepository
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import java.io.ByteArrayOutputStream
import java.io.File
import java.util.zip.ZipEntry
import java.util.zip.ZipInputStream
import java.util.zip.ZipOutputStream

/** Works on its own databases, files and preferences: the nights on the phone are never touched. */
@RunWith(AndroidJUnit4::class)
class BackupRepositoryTest {

    /** Keeps the test's preferences and cache away from the app's. */
    private class IsolatedContext(base: Context) : ContextWrapper(base) {
        override fun getApplicationContext(): Context = this
        override fun getSharedPreferences(name: String, mode: Int): SharedPreferences =
            super.getSharedPreferences("test_$name", mode)
        override fun getCacheDir(): File = File(super.getCacheDir(), "backup-test").apply { mkdirs() }
        override fun getDatabasePath(name: String): File = super.getDatabasePath("test_$name")
    }

    private val context = IsolatedContext(InstrumentationRegistry.getInstrumentation().targetContext)
    private val clipsRoot = File(context.cacheDir, "live-clips")
    private lateinit var db: AppDatabase
    private lateinit var settings: SettingsRepository
    private var recording = false
    private lateinit var repository: BackupRepository

    @Before
    fun setUp() {
        cleanUp()
        db = Room.databaseBuilder(context, AppDatabase::class.java, "backup").build()
        settings = SettingsRepository(context)
        repository = BackupRepository(context, db, settings, BackupPreferences(context), clipsRoot) { recording }
    }

    @After
    fun tearDown() {
        db.close()
        cleanUp()
    }

    private fun cleanUp() {
        listOf("backup", "backup_import").forEach { name ->
            android.database.sqlite.SQLiteDatabase.deleteDatabase(context.getDatabasePath(name))
        }
        context.cacheDir.deleteRecursively()
        listOf("sleeplab_settings", "sleeplab_backup").forEach { name ->
            context.getSharedPreferences(name, 0).edit().clear().commit()
            context.baseContext.deleteSharedPreferences("test_$name")
        }
    }

    private fun clip(path: String) = File(clipsRoot, path)

    private fun seed() = runBlocking {
        db.backupDao().insertTreatments(listOf(TreatmentEntity(3, "Orthosis", 1000, true)))
        db.backupDao().insertFactors(listOf(FactorEntity(id = 40, name = "Tea")))
        db.backupDao().insertSession(
            SleepSessionEntity(id = 7, startTime = 1000, endTime = 9000, treatmentId = 3, note = "été", morningRating = 4)
        )
        clip("7/2000.m4a").apply { parentFile!!.mkdirs() }.writeText("audio")
        db.backupDao().insertEvents(
            listOf(
                SnoreEventEntity(11, 7, 2000, 61f, 3, clip("7/2000.m4a").absolutePath),
                SnoreEventEntity(12, 7, 3000, 55f, 2, null)
            )
        )
        db.backupDao().insertSamples(listOf(NoiseSampleEntity(21, 7, 2000, 40f, 52f)))
        db.backupDao().insertSessionFactors(listOf(SessionFactorCrossRef(7, 40)))
        // A night still being recorded.
        db.backupDao().insertSession(SleepSessionEntity(id = 8, startTime = 20_000, endTime = 0))
        db.backupDao().insertSamples(listOf(NoiseSampleEntity(22, 8, 21_000, 40f, 52f)))
    }

    private fun export(includeClips: Boolean): ByteArray = runBlocking {
        ByteArrayOutputStream().also { out -> repository.export(includeClips) { out } }.toByteArray()
    }

    private fun import(bytes: ByteArray) = runBlocking { repository.import(bytes.inputStream()) }

    private fun assertRefused(problem: RestoreProblem, bytes: ByteArray) {
        try {
            import(bytes)
            fail("Should have been refused")
        } catch (e: RestoreException) {
            assertEquals(problem, e.problem)
        }
    }

    @Test
    fun restoresEverythingAfterAWipe() = runBlocking {
        seed()
        settings.setStartDelayMinutes(25)
        settings.setThresholdDb(47.5f)
        val before = db.backupDao().sessions().first { it.id == 7 }
        val eventsBefore = db.snoreEventDao().getEventsForSessionDirect(7)
        val samplesBefore = db.noiseSampleDao().getSamplesForSession(7)
        val factorsBefore = db.backupDao().factors()
        val backup = export(includeClips = true)

        db.backupDao().deleteAllSessions()
        db.backupDao().deleteAllTreatments()
        db.backupDao().insertSession(SleepSessionEntity(id = 99, startTime = 1, endTime = 2))
        clipsRoot.deleteRecursively()
        settings.setStartDelayMinutes(0)
        settings.setThresholdDb(60f)
        import(backup)

        assertEquals(listOf(before), db.backupDao().sessions()) // not 99, not the open night
        assertEquals(eventsBefore, db.snoreEventDao().getEventsForSessionDirect(7))
        assertEquals(samplesBefore, db.noiseSampleDao().getSamplesForSession(7))
        assertEquals(factorsBefore, db.backupDao().factors())
        assertEquals(listOf(SessionFactorCrossRef(7, 40)), db.backupDao().sessionFactors())
        assertEquals("Orthosis", db.backupDao().treatments().single().name)
        assertEquals("audio", clip("7/2000.m4a").readText())
        assertEquals(25, settings.startDelayMinutes.value)
        assertEquals(47.5f, settings.thresholdDb.value)
    }

    @Test
    fun exportLeavesTheAppUntouched() = runBlocking {
        seed()
        export(includeClips = false)
        assertEquals(2, db.backupDao().sessions().size)
        assertEquals(clip("7/2000.m4a").absolutePath, db.snoreEventDao().getEventsForSessionDirect(7).first().clipPath)
        assertTrue(clip("7/2000.m4a").exists())
    }

    @Test
    fun recordingsAreLeftOutUnlessAskedFor() = runBlocking {
        seed()
        val backup = export(includeClips = false)
        val names = ZipInputStream(backup.inputStream()).use { zip -> generateSequence { zip.nextEntry?.name }.toList() }
        assertEquals(listOf("manifest.json", "database.db"), names)

        import(backup)
        assertNull(db.snoreEventDao().getEventsForSessionDirect(7).first().clipPath)
    }

    @Test
    fun damagedOrForeignFilesChangeNothing() = runBlocking {
        seed()
        val backup = export(includeClips = true)
        assertRefused(RestoreProblem.INVALID, "not a zip".toByteArray())
        assertRefused(RestoreProblem.INVALID, backup.copyOf(backup.size / 2))
        assertRefused(RestoreProblem.INVALID, zip("manifest.json" to MANIFEST, "database.db" to "garbage"))
        assertRefused(RestoreProblem.NEWER_VERSION, zip("manifest.json" to """{"format":2}"""))
        assertEquals(2, db.backupDao().sessions().size)
        assertTrue(clip("7/2000.m4a").exists())
    }

    @Test
    fun anArchiveCannotWriteOutsideItsFolder() {
        val target = File(context.cacheDir, "out")
        fun read(vararg entries: Pair<String, String>) = BackupArchive.read(
            zip("manifest.json" to MANIFEST, "database.db" to "x", *entries).inputStream(),
            database = File(target, "db"),
            clipsDir = File(target, "clips")
        )
        read("clips/notes.txt" to "x", "other/1.m4a" to "x", "clips/1/2.m4a" to "ok")
        try {
            read("clips/../../evil.m4a" to "x")
        } catch (e: RestoreException) {
            // Android 14+ refuses such an archive by itself; before that the entry is ignored.
        }
        assertEquals(
            setOf("db", "2.m4a"),
            context.cacheDir.walkTopDown().filter { it.isFile }.map { it.name }.toSet()
        )
    }

    @Test
    fun refusesToRestoreWhileRecording() = runBlocking {
        seed()
        val backup = export(includeClips = true)
        recording = true
        assertRefused(RestoreProblem.RECORDING, backup)
        assertEquals(2, db.backupDao().sessions().size)
        assertFalse(context.getDatabasePath("backup_import").exists())
    }

    private fun zip(vararg entries: Pair<String, String>): ByteArray = ByteArrayOutputStream().also { out ->
        ZipOutputStream(out).use { zip ->
            entries.forEach { (name, text) ->
                zip.putNextEntry(ZipEntry(name))
                zip.write(text.toByteArray())
                zip.closeEntry()
            }
        }
    }.toByteArray()

    private companion object {
        const val MANIFEST = """{"format":1,"nights":1,"settings":{}}"""
    }
}
