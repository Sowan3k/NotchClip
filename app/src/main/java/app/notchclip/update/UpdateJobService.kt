package app.notchclip.update

import android.app.job.JobInfo
import android.app.job.JobParameters
import android.app.job.JobScheduler
import android.app.job.JobService
import android.content.ComponentName
import android.content.Context
import app.notchclip.NotchClipApp
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch

/** Android runs this a few times a day, when the phone is online, to look for a new version. */
class UpdateJobService : JobService() {
    private var work: Job? = null

    override fun onStartJob(params: JobParameters): Boolean {
        val graph = (application as NotchClipApp).graph
        work = graph.appScope.launch {
            try {
                graph.updates.run(UpdatePolicy.Trigger.BACKGROUND)
            } finally {
                jobFinished(params, false)
            }
        }
        return true
    }

    override fun onStopJob(params: JobParameters): Boolean {
        work?.cancel()
        return true // try again later
    }

    companion object {
        private const val JOB_ID = 7100

        /** Schedules (or cancels) the periodic check to match the Updates settings. */
        fun sync(context: Context, enabled: Boolean, wifiOnly: Boolean) {
            val js = context.getSystemService(JobScheduler::class.java) ?: return
            if (!enabled) { js.cancel(JOB_ID); return }
            val network = if (wifiOnly) JobInfo.NETWORK_TYPE_UNMETERED else JobInfo.NETWORK_TYPE_ANY
            val existing = js.getPendingJob(JOB_ID)
            if (existing != null && existing.networkType == network) return
            val job = JobInfo.Builder(JOB_ID, ComponentName(context, UpdateJobService::class.java))
                .setPeriodic(6 * UpdateManager.HOUR, 2 * UpdateManager.HOUR)
                .setRequiredNetworkType(network)
                .setPersisted(true)
                .build()
            runCatching { js.schedule(job) }
        }
    }
}
