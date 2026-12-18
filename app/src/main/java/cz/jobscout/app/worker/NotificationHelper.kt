package cz.jobscout.app.worker

import android.Manifest
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat
import cz.jobscout.app.R
import cz.jobscout.app.ui.MainActivity

object NotificationHelper {
    const val CHANNEL_DAILY = "jobscout_daily_summary"
    const val CHANNEL_IMMEDIATE = "jobscout_immediate"
    private const val ID_DAILY = 1001
    private const val ID_IMMEDIATE = 1002

    fun ensureChannels(context: Context) {
        val manager = context.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        val daily = NotificationChannel(
            CHANNEL_DAILY,
            "Denní souhrn nabídek",
            NotificationManager.IMPORTANCE_DEFAULT
        ).apply {
            description = "Jednou denně přehled nových vyhovujících nabídek práce"
        }
        val immediate = NotificationChannel(
            CHANNEL_IMMEDIATE,
            "Okamžité nové shody",
            NotificationManager.IMPORTANCE_DEFAULT
        ).apply {
            description = "Upozornění ihned po nalezení nové vyhovující nabídky"
        }
        manager.createNotificationChannel(daily)
        manager.createNotificationChannel(immediate)
    }

    fun showDailySummary(context: Context, unreadCount: Int) {
        if (unreadCount <= 0) return
        if (!canPostNotifications(context)) return
        ensureChannels(context)

        val title = "Ranní přehled: $unreadCount ${czechJobsWord(unreadCount)}"
        val text = "Klepněte pro zobrazení nových nabídek odpovídajících vašim filtrům."

        postNotification(context, CHANNEL_DAILY, ID_DAILY, title, text)
    }

    fun showImmediateMatch(context: Context, newCount: Int) {
        if (newCount <= 0) return
        if (!canPostNotifications(context)) return
        ensureChannels(context)

        val title = "Nová shoda: $newCount ${czechJobsWord(newCount)}"
        val text = "Hledač práce právě našel nové vyhovující nabídky."

        postNotification(context, CHANNEL_IMMEDIATE, ID_IMMEDIATE, title, text)
    }

    private fun postNotification(
        context: Context,
        channelId: String,
        notificationId: Int,
        title: String,
        text: String
    ) {
        val intent = Intent(context, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP
        }
        val pendingIntent = PendingIntent.getActivity(
            context,
            notificationId,
            intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        val notification = NotificationCompat.Builder(context, channelId)
            .setSmallIcon(R.drawable.ic_launcher_foreground)
            .setContentTitle(title)
            .setContentText(text)
            .setPriority(NotificationCompat.PRIORITY_DEFAULT)
            .setContentIntent(pendingIntent)
            .setAutoCancel(true)
            .build()

        NotificationManagerCompat.from(context).notify(notificationId, notification)
    }

    private fun canPostNotifications(context: Context): Boolean {
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            ContextCompat.checkSelfPermission(
                context,
                Manifest.permission.POST_NOTIFICATIONS
            ) == PackageManager.PERMISSION_GRANTED
        } else {
            true
        }
    }

    private fun czechJobsWord(count: Int): String = when {
        count == 1 -> "nová nabídka"
        count in 2..4 -> "nové nabídky"
        else -> "nových nabídek"
    }
}
