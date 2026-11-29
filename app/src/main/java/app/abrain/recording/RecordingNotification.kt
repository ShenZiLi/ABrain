package app.abrain.recording

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.net.Uri
import app.abrain.MainActivity
import java.util.Locale

internal class RecordingNotification(private val context: Context) {
    private val manager = context.getSystemService(NotificationManager::class.java)

    init {
        manager.createNotificationChannel(
            NotificationChannel(CHANNEL, "静默倾听", NotificationManager.IMPORTANCE_LOW)
                .apply { setShowBadge(false) },
        )
    }

    fun show(id: String, label: String, seconds: Long, paused: Boolean = false) {
        manager.notify(ID, build(id, label, seconds, paused, running = !paused))
    }

    fun build(
        id: String,
        label: String,
        seconds: Long = 0,
        paused: Boolean = false,
        running: Boolean = false,
    ): Notification {
        val open = PendingIntent.getActivity(
            context, 0, Intent(context, MainActivity::class.java)
                .addFlags(Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP).putExtra("open_listening", true),
            PendingIntent.FLAG_IMMUTABLE,
        )
        return Notification.Builder(context, CHANNEL)
            .setSmallIcon(android.R.drawable.ic_btn_speak_now)
            .setContentTitle(label)
            .setContentText(if (running) null else duration(seconds))
            .setWhen(System.currentTimeMillis() - seconds * 1_000)
            .setShowWhen(running)
            .setUsesChronometer(running)
            .setContentIntent(open)
            .setOnlyAlertOnce(true)
            .setOngoing(true)
            .setVisibility(Notification.VISIBILITY_PUBLIC)
            .apply {
                addAction(Notification.Action.Builder(null, if (paused) "继续" else "暂停",
                    action(id, if (paused) RecordingService.RESUME else RecordingService.PAUSE)).build())
                addAction(Notification.Action.Builder(null, "结束", action(id, RecordingService.FINISH)).build())
            }
            .build()
    }

    private fun action(id: String, action: String): PendingIntent = PendingIntent.getService(
        context, 0, Intent(context, RecordingService::class.java).setAction(action)
            .setData(Uri.parse("abrain://recording/$id")).putExtra(RecordingService.SESSION_ID, id),
        PendingIntent.FLAG_IMMUTABLE,
    )

    companion object {
        const val CHANNEL = "silent_listening"
        const val ID = 1
    }
}

internal fun duration(seconds: Long): String =
    String.format(Locale.ROOT, "%02d:%02d:%02d", seconds / 3600, seconds / 60 % 60, seconds % 60)
