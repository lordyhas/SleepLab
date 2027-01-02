package com.lordyhas.sleeplab.service

import android.app.job.JobInfo
import android.app.job.JobParameters
import android.app.job.JobScheduler
import android.app.job.JobService
import android.content.ComponentName
import android.content.Context
import com.lordyhas.sleeplab.SleepLabApp
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch

/**
 * Backs up shortly after the data changed: a night ended, was rated, annotated or deleted.
 * A job, so that it completes even if the app is closed right after stopping the night.
 */
class BackupJobService : JobService() {
    private var work: Job? = null

    override fun onStartJob(params: JobParameters): Boolean {
        // A night just started; its end schedules the next backup.
        if (SleepTrackingService.trackingState.value.isTracking) return false
        val app = SleepLabApp.instance
        work = app.appScope.launch {
            app.backupRepository.backUp()
            jobFinished(params, false)
        }
        return true
    }

    override fun onStopJob(params: JobParameters): Boolean {
        work?.cancel()
        return true // try again later
    }

    companion object {
        private const val JOB_ID = 2001
        /** Long enough to gather the morning's rating and note into a single backup. */
        private const val DELAY_MS = 2 * 60_000L
        private const val DEADLINE_MS = 15 * 60_000L

        /** Each call pushes the pending backup back, so a series of edits makes only one. */
        fun schedule(context: Context) {
            val job = JobInfo.Builder(JOB_ID, ComponentName(context, BackupJobService::class.java))
                .setMinimumLatency(DELAY_MS)
                .setOverrideDeadline(DEADLINE_MS)
                .build()
            (context.getSystemService(Context.JOB_SCHEDULER_SERVICE) as JobScheduler).schedule(job)
        }
    }
}
