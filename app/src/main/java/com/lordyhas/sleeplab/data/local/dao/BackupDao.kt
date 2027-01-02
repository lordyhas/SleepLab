package com.lordyhas.sleeplab.data.local.dao

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.Query
import com.lordyhas.sleeplab.data.local.entity.FactorEntity
import com.lordyhas.sleeplab.data.local.entity.NoiseSampleEntity
import com.lordyhas.sleeplab.data.local.entity.SessionFactorCrossRef
import com.lordyhas.sleeplab.data.local.entity.SleepSessionEntity
import com.lordyhas.sleeplab.data.local.entity.SnoreEventEntity
import com.lordyhas.sleeplab.data.local.entity.TreatmentEntity

/** Whole-table reads and writes, to restore a backup with its ids intact. */
@Dao
interface BackupDao {
    @Query("SELECT * FROM treatments")
    suspend fun treatments(): List<TreatmentEntity>

    @Query("SELECT * FROM factors")
    suspend fun factors(): List<FactorEntity>

    @Query("SELECT * FROM sleep_sessions")
    suspend fun sessions(): List<SleepSessionEntity>

    @Query("SELECT * FROM session_factors")
    suspend fun sessionFactors(): List<SessionFactorCrossRef>

    @Query("SELECT COUNT(*) FROM sleep_sessions WHERE endTime > 0")
    suspend fun countFinishedNights(): Int

    @Insert
    suspend fun insertTreatments(rows: List<TreatmentEntity>)

    @Insert
    suspend fun insertFactors(rows: List<FactorEntity>)

    @Insert
    suspend fun insertSession(row: SleepSessionEntity)

    @Insert
    suspend fun insertEvents(rows: List<SnoreEventEntity>)

    @Insert
    suspend fun insertSamples(rows: List<NoiseSampleEntity>)

    @Insert
    suspend fun insertSessionFactors(rows: List<SessionFactorCrossRef>)

    /** Events, samples and factor links go with their night (foreign keys cascade). */
    @Query("DELETE FROM sleep_sessions")
    suspend fun deleteAllSessions()

    @Query("DELETE FROM treatments")
    suspend fun deleteAllTreatments()

    @Query("DELETE FROM factors")
    suspend fun deleteAllFactors()
}
