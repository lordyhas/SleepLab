package com.lordyhas.sleeplab.data.backup

import java.text.ParsePosition
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/** What a backup's file name says about it. */
data class BackupName(val createdAt: Long, val day: String, val installId: String)

/**
 * File names of backups, `sleeplab-backup-<yyyyMMdd>-<HHmmss>-<install>.zip`, and which old ones to
 * drop. The install id changes when the app is reinstalled, so a fresh install that reuses the
 * folder never rotates away the backups made before it. Pure Kotlin.
 */
object BackupNames {
    /** Backups kept per install, one per day. */
    const val KEEP_DAYS = 3

    // File providers add " (1)" when a name is already taken.
    private val pattern = Regex("""sleeplab-backup-(\d{8})-(\d{6})-([0-9a-f]{6})(?: \(\d+\))?\.zip""")

    private fun format() = SimpleDateFormat("yyyyMMdd-HHmmss", Locale.US).apply { isLenient = false }

    fun create(now: Long, installId: String): String =
        "sleeplab-backup-${format().format(Date(now))}-$installId.zip"

    /** Null for anything that is not one of our backups. */
    fun parse(fileName: String): BackupName? {
        val (day, time, install) = pattern.matchEntire(fileName)?.destructured ?: return null
        val createdAt = format().parse("$day-$time", ParsePosition(0))?.time ?: return null
        return BackupName(createdAt, day, install)
    }

    /**
     * Files to delete once [current] is safely written: this install's earlier backups of the same
     * day, and its days beyond [KEEP_DAYS]. Other files and other installs are never touched.
     */
    fun outdated(fileNames: List<String>, current: String): List<String> {
        val install = parse(current)?.installId ?: return emptyList()
        val newestPerDay = fileNames
            .mapNotNull { name -> parse(name)?.takeIf { it.installId == install }?.let { name to it } }
            .sortedWith(compareByDescending<Pair<String, BackupName>> { it.first == current }.thenByDescending { it.second.createdAt })
            .groupBy { it.second.day }
        val keep = newestPerDay.toSortedMap(reverseOrder()).values.take(KEEP_DAYS).map { it.first().first } + current
        return newestPerDay.values.flatten().map { it.first }.filter { it !in keep }
    }
}
