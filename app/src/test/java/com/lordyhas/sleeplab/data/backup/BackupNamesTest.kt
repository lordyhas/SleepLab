package com.lordyhas.sleeplab.data.backup

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class BackupNamesTest {

    private fun name(day: String, time: String = "080000", install: String = "a1b2c3") =
        "sleeplab-backup-$day-$time-$install.zip"

    @Test
    fun createdNameParsesBack() {
        val now = 1_800_000_000_000L
        val parsed = BackupNames.parse(BackupNames.create(now, "a1b2c3"))!!
        assertEquals(now, parsed.createdAt)
        assertEquals("a1b2c3", parsed.installId)
    }

    @Test
    fun otherFilesAreNotBackups() {
        assertNull(BackupNames.parse("holiday.zip"))
        assertNull(BackupNames.parse("sleeplab-backup-20270101-080000-a1b2c3.zip.exe"))
        assertNull(BackupNames.parse("sleeplab-backup-20271399-080000-a1b2c3.zip"))
    }

    @Test
    fun nameDeduplicatedByTheProviderStillParses() {
        assertEquals("20270101", BackupNames.parse("sleeplab-backup-20270101-080000-a1b2c3 (1).zip")?.day)
    }

    @Test
    fun keepsOneBackupPerDayForThreeDays() {
        val files = listOf(
            name("20270101"), name("20270102"), name("20270103"),
            name("20270104", "080000"), name("20270104", "081500")
        )
        assertEquals(
            setOf(name("20270101"), name("20270104", "080000")),
            BackupNames.outdated(files, current = name("20270104", "081500")).toSet()
        )
    }

    @Test
    fun neverTouchesOtherInstallsOrOtherFiles() {
        val files = listOf("holiday.zip", name("20260101", install = "ffffff"), name("20270104"))
        assertEquals(emptyList<String>(), BackupNames.outdated(files, current = name("20270104")))
    }

    @Test
    fun theNewBackupSurvivesAClockSetBack() {
        val files = listOf(name("20270102"), name("20270103"), name("20270104"), name("20200101"))
        assertEquals(emptyList<String>(), BackupNames.outdated(files, current = name("20200101")))
    }
}
