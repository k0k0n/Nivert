package app.nivert.launcher

import android.app.job.JobInfo
import android.app.job.JobParameters
import android.app.job.JobScheduler
import android.app.job.JobService
import android.content.ComponentName
import android.content.Context

/** Sprawdza wydania także wtedy, gdy na ekranie jest inna aplikacja. O nowej wersji mówi powiadomienie. */
class UpdateCheckJob : JobService() {
    override fun onStartJob(params: JobParameters): Boolean {
        if (params.jobId == READY_JOB_ID) {
            OtaHub.installIfScreenIsOff(this) { jobFinished(params, false) }
            return true
        }
        // System uruchamia zadanie co do minuty różnie, więc nie wymagamy pełnego odstępu od ostatniego razu.
        OtaHub.checkSilentlyIfDue(this, minAgeMs = OtaHub.CHECK_INTERVAL_MS / 2) { jobFinished(params, false) }
        return true
    }

    /** Pobieranie, które ktoś ogląda w oknie, nie może się przerwać razem z zadaniem. */
    override fun onStopJob(params: JobParameters): Boolean = false

    companion object {
        private const val JOB_ID = 2302
        private const val READY_JOB_ID = 2303
        private const val LOOK_AGAIN_MS = 15L * 60L * 1000L

        /** Pobrana wersja czeka na zgaszony ekran, więc zagląda do niej częściej niż do GitHuba. */
        fun lookAgainSoon(context: Context, afterMs: Long = 0L) {
            context.getSystemService(JobScheduler::class.java)?.schedule(
                JobInfo.Builder(READY_JOB_ID, ComponentName(context, UpdateCheckJob::class.java))
                    .setMinimumLatency(maxOf(LOOK_AGAIN_MS, afterMs))
                    .setRequiresBatteryNotLow(true)
                    .build()
            )
        }

        /** Launcher startuje razem z telefonem, więc zadanie nie musi samo przetrwać wyłączenia. */
        fun schedule(context: Context) {
            val scheduler = context.getSystemService(JobScheduler::class.java) ?: return
            if (!OtaHub.isAutoCheckEnabled(context)) {
                scheduler.cancel(JOB_ID)
                scheduler.cancel(READY_JOB_ID)
                return
            }
            // Ponowne zlecenie zaczynałoby odliczanie od nowa.
            if (scheduler.getPendingJob(JOB_ID)?.intervalMillis == OtaHub.CHECK_INTERVAL_MS) return
            scheduler.schedule(
                JobInfo.Builder(JOB_ID, ComponentName(context, UpdateCheckJob::class.java))
                    .setPeriodic(OtaHub.CHECK_INTERVAL_MS)
                    .setRequiredNetworkType(JobInfo.NETWORK_TYPE_ANY)
                    .setRequiresBatteryNotLow(true)
                    .build()
            )
        }
    }
}
