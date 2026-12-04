package com.oforomar.radiorecorder.schedule

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import com.oforomar.radiorecorder.data.Repo
import com.oforomar.radiorecorder.data.ScheduleSync
import com.oforomar.radiorecorder.record.Notifier
import com.oforomar.radiorecorder.record.RecordRequest
import com.oforomar.radiorecorder.record.RecorderService
import java.time.LocalDate

/** Fires at a program's start time (or daily schedule sync): arms the next alarm, then executes. */
class AlarmReceiver : BroadcastReceiver() {
    override fun onReceive(ctx: Context, intent: Intent) {
        when (intent.action) {
            Scheduler.ACTION_FIRE -> handleFire(ctx, intent)
            Scheduler.ACTION_SYNC_SCHEDULE -> handleSyncSchedule(ctx)
        }
    }

    private fun handleFire(ctx: Context, intent: Intent) {
        val id = intent.getLongExtra(Scheduler.EXTRA_ID, -1L)
        val start = intent.getLongExtra(Scheduler.EXTRA_START, 0L)
        val end = intent.getLongExtra(Scheduler.EXTRA_END, 0L)
        val airDate = LocalDate.ofEpochDay(intent.getLongExtra(Scheduler.EXTRA_AIR_DATE, LocalDate.now().toEpochDay()))
        val program = Repo.program(id) ?: return

        // Arm the following airing first, so one failure never breaks the chain.
        Scheduler.schedule(ctx, program, catchUp = false, from = maxOf(start, System.currentTimeMillis()) + 1_000)

        if (!program.enabled || !program.airsOn(airDate)) return
        if (end - System.currentTimeMillis() < 60_000) {
            Notifier.missed(ctx, program.name)
            return
        }
        RecorderService.start(
            ctx,
            RecordRequest(
                programId = program.id, name = program.name, endAt = end, airDate = airDate,
                test = false, folderUri = program.folderUri,
            ),
        )
    }

    private fun handleSyncSchedule(ctx: Context) {
        val appCtx = ctx.applicationContext
        if (!Scheduler.hasSyncedPrograms()) {
            Scheduler.cancelDailySync(appCtx)
            return
        }
        // Arm tomorrow's sync first so a network error never breaks the daily chain.
        Scheduler.scheduleDailySync(appCtx)
        // Delegate network I/O to a network-aware JobService so offline devices retry when reconnected.
        ScheduleSyncJob.enqueue(appCtx)
    }
}

/** Reboot, app update, clock or time-zone change, exact-alarm permission granted: re-arm everything. */
class SystemEventsReceiver : BroadcastReceiver() {
    override fun onReceive(ctx: Context, intent: Intent) {
        Scheduler.rescheduleAll(ctx, catchUp = true)
        if (!Scheduler.hasSyncedPrograms()) return
        val appCtx = ctx.applicationContext
        val pending = goAsync()
        Repo.runIo {
            try {
                runCatching {
                    if (!ScheduleSync.hasCachedToday(appCtx)) {
                        ScheduleSyncJob.enqueue(appCtx)
                    }
                }
            } finally {
                pending.finish()
            }
        }
    }
}
