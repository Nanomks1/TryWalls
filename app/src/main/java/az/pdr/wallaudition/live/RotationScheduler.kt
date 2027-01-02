package az.pdr.wallaudition.live

import android.app.job.JobInfo
import android.app.job.JobScheduler
import android.content.ComponentName
import android.content.Context

/**
 * Schedules two independent persisted Android JobScheduler jobs (zero extra libraries):
 * - JOB_ID_PERIODIC_ROTATION: periodic rotation inside the active Day/Night window.
 * - JOB_ID_PERIOD_BOUNDARY: one-shot local-time Calendar trigger at the next Day/Night
 *   transition so DST and timezone shifts stay accurate.
 */
object RotationScheduler {
    const val JOB_ID_PERIODIC_ROTATION = 5101
    const val JOB_ID_PERIOD_BOUNDARY = 5102

    fun sync(context: Context, config: RotationConfig) {
        val scheduler = context.getSystemService(Context.JOB_SCHEDULER_SERVICE) as? JobScheduler ?: return
        if (config.mode != RotationMode.STATIC_SCHEDULE) {
            scheduler.cancel(JOB_ID_PERIODIC_ROTATION)
            scheduler.cancel(JOB_ID_PERIOD_BOUNDARY)
            return
        }
        val serviceComponent = ComponentName(context, RotationJobService::class.java)

        if (config.intervalMinutes > 0) {
            val intervalMs = (config.intervalMinutes.toLong() * 60_000L).coerceAtLeast(15 * 60_000L)
            val periodic = JobInfo.Builder(JOB_ID_PERIODIC_ROTATION, serviceComponent)
                .setPeriodic(intervalMs)
                .setPersisted(true)
                .setRequiredNetworkType(JobInfo.NETWORK_TYPE_NONE)
                .build()
            scheduler.schedule(periodic)
        } else {
            scheduler.cancel(JOB_ID_PERIODIC_ROTATION)
        }

        scheduleNextBoundary(context, config)
    }

    fun scheduleNextBoundary(context: Context, config: RotationConfig) {
        val scheduler = context.getSystemService(Context.JOB_SCHEDULER_SERVICE) as? JobScheduler ?: return
        if (config.mode != RotationMode.STATIC_SCHEDULE) {
            scheduler.cancel(JOB_ID_PERIOD_BOUNDARY)
            return
        }
        val delayMs = DayNightWindowMath.nextBoundaryDelayMs(
            nowMillis = System.currentTimeMillis(),
            dayStartMinute = config.dayStartMinuteOfDay,
            nightStartMinute = config.nightStartMinuteOfDay,
        )
        val serviceComponent = ComponentName(context, RotationJobService::class.java)
        val boundaryJob = JobInfo.Builder(JOB_ID_PERIOD_BOUNDARY, serviceComponent)
            .setMinimumLatency(delayMs)
            .setOverrideDeadline(delayMs + 5 * 60_000L)
            .setPersisted(true)
            .setRequiredNetworkType(JobInfo.NETWORK_TYPE_NONE)
            .build()
        scheduler.schedule(boundaryJob)
    }

    fun cancelAll(context: Context) {
        val scheduler = context.getSystemService(Context.JOB_SCHEDULER_SERVICE) as? JobScheduler ?: return
        scheduler.cancel(JOB_ID_PERIODIC_ROTATION)
        scheduler.cancel(JOB_ID_PERIOD_BOUNDARY)
    }
}
