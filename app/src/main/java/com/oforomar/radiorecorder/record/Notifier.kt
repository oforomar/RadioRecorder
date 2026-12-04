package com.oforomar.radiorecorder.record

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import com.oforomar.radiorecorder.R
import com.oforomar.radiorecorder.model.RecStatus
import com.oforomar.radiorecorder.model.Recording
import com.oforomar.radiorecorder.ui.MainActivity
import com.oforomar.radiorecorder.util.Ar

object Notifier {
    private const val CH_DONE = "done"
    private const val CH_PROBLEM = "problem"
    const val EXTRA_OPEN_PROGRAM = "open_program"

    fun createChannels(ctx: Context) {
        val nm = ctx.getSystemService(NotificationManager::class.java)
        nm.createNotificationChannels(
            listOf(
                NotificationChannel(CH_DONE, "تم التحميل", NotificationManager.IMPORTANCE_DEFAULT),
                NotificationChannel(CH_PROBLEM, "مشكلة في التحميل", NotificationManager.IMPORTANCE_HIGH),
            ),
        )
    }

    private fun openApp(ctx: Context, programId: Long?): PendingIntent {
        val intent = Intent(ctx, MainActivity::class.java)
            .addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP)
        if (programId != null && programId >= 0) intent.putExtra(EXTRA_OPEN_PROGRAM, programId)
        return PendingIntent.getActivity(
            ctx, (programId ?: 0L).toInt() + 10_000, intent,
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )
    }

    fun done(ctx: Context, r: Recording) {
        val text = when (r.status) {
            RecStatus.PARTIAL -> "${Ar.size(r.bytes)} · انقطع البث ${Ar.minutes(maxOf(1, r.gapSec / 60))} تقريباً"
            else -> Ar.size(r.bytes)
        }
        post(
            ctx, r.programId,
            NotificationCompat.Builder(ctx, CH_DONE)
                .setSmallIcon(R.drawable.ic_notification)
                .setContentTitle("تم حفظ «${r.programName}» ✓")
                .setContentText(text)
                .setStyle(NotificationCompat.BigTextStyle().bigText(if (r.note.isEmpty()) text else "$text\n${r.note}"))
                .setAutoCancel(true)
                .setContentIntent(openApp(ctx, r.programId))
                .build(),
        )
    }

    fun failed(ctx: Context, programId: Long, name: String, reason: String) {
        post(
            ctx, programId,
            NotificationCompat.Builder(ctx, CH_PROBLEM)
                .setSmallIcon(R.drawable.ic_notification)
                .setContentTitle("تعذّر تحميل «$name»")
                .setContentText(reason)
                .setStyle(NotificationCompat.BigTextStyle().bigText(reason))
                .setPriority(NotificationCompat.PRIORITY_HIGH)
                .setAutoCancel(true)
                .setContentIntent(openApp(ctx, programId))
                .build(),
        )
    }

    private fun post(ctx: Context, programId: Long, n: Notification) {
        try {
            NotificationManagerCompat.from(ctx).notify(1_000 + programId.toInt(), n)
        } catch (e: SecurityException) {
            // Notifications not allowed; fail silently.
        }
    }
}
