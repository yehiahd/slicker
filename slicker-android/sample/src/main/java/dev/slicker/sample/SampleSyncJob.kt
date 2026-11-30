package dev.slicker.sample

import android.app.job.JobInfo
import android.app.job.JobParameters
import android.app.job.JobScheduler
import android.app.job.JobService
import android.content.ComponentName
import android.content.Context
import android.util.Log

/** A periodic "sync" job, so the Battery plugin has a job to list and run on demand. */
class SampleSyncJob : JobService() {
    override fun onStartJob(params: JobParameters): Boolean {
        Log.d("SlickerSample", "Sync job ran (id ${params.jobId})")
        return false
    }

    override fun onStopJob(params: JobParameters) = false

    companion object {
        const val ID = 42

        fun schedule(context: Context) {
            val scheduler = context.getSystemService(JobScheduler::class.java)
            if (scheduler.getPendingJob(ID) != null) return
            scheduler.schedule(
                JobInfo.Builder(ID, ComponentName(context, SampleSyncJob::class.java))
                    .setPeriodic(15 * 60 * 1000L)
                    .setRequiredNetworkType(JobInfo.NETWORK_TYPE_ANY)
                    .build(),
            )
        }
    }
}
