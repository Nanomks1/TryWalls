package az.pdr.wallaudition.live

import android.app.job.JobParameters
import android.app.job.JobService
import az.pdr.wallaudition.settings.AppSettingsStore
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch

/**
 * Internal JobService executing scheduled Home/Lock wallpaper rotations in
 * the background with zero network requirement and zero broad file permissions.
 */
class RotationJobService : JobService() {
    private val serviceScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private var runningJob: Job? = null

    override fun onStartJob(params: JobParameters): Boolean {
        val isBoundary = params.jobId == RotationScheduler.JOB_ID_PERIOD_BOUNDARY
        runningJob = serviceScope.launch {
            try {
                val config = AppSettingsStore.getInstance(applicationContext).current.rotation
                if (config.mode == RotationMode.STATIC_SCHEDULE) {
                    RotationExecutor.rotateCurrentPeriod(applicationContext, force = false)
                    if (isBoundary) {
                        RotationScheduler.scheduleNextBoundary(applicationContext, config)
                    }
                }
            } finally {
                jobFinished(params, false)
            }
        }
        return true
    }

    override fun onStopJob(params: JobParameters): Boolean {
        runningJob?.cancel()
        return true
    }

    override fun onDestroy() {
        super.onDestroy()
        serviceScope.cancel()
    }
}
