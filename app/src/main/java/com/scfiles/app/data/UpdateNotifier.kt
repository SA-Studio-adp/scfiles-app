package com.scfiles.app.data

import android.Manifest
import android.annotation.SuppressLint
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
import com.scfiles.app.MainActivity
import com.scfiles.app.R

/** "SC Files x.y.z is available": one notification per new version; tapping it opens the app on the update dialog. */
object UpdateNotifier {
    private const val CHANNEL = "updates"
    private const val NOTIFICATION_ID = 4201

    private fun prefs(ctx: Context) = ctx.getSharedPreferences("app", Context.MODE_PRIVATE)

    private fun ensureChannel(ctx: Context) {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O) return
        val nm = ctx.getSystemService(NotificationManager::class.java) ?: return
        if (nm.getNotificationChannel(CHANNEL) == null) {
            nm.createNotificationChannel(
                NotificationChannel(CHANNEL, "App updates", NotificationManager.IMPORTANCE_DEFAULT).apply {
                    description = "Tells you when a new version of SC Files is available"
                },
            )
        }
    }

    fun canPost(ctx: Context): Boolean {
        if (Build.VERSION.SDK_INT >= 33 &&
            ContextCompat.checkSelfPermission(ctx, Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED
        ) return false
        return NotificationManagerCompat.from(ctx).areNotificationsEnabled()
    }

    @SuppressLint("MissingPermission")      // canPost() checks it
    fun notify(ctx: Context, info: UpdateInfo) {
        val app = ctx.applicationContext
        val sp = prefs(app)
        if (sp.getLong("notified_code", 0L) >= info.versionCode) return      // this version was already announced
        if (!canPost(app)) return                                            // asked again on the next check, once allowed
        ensureChannel(app)

        val open = PendingIntent.getActivity(
            app, 0,
            Intent(app, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )
        val notes = info.notes.ifBlank { "Bug fixes and improvements" }
        val n = NotificationCompat.Builder(app, CHANNEL)
            .setSmallIcon(R.drawable.ic_stat_update)
            .setContentTitle("SC Files ${info.versionName} is available")
            .setContentText("$notes · tap to update")
            .setStyle(NotificationCompat.BigTextStyle().bigText("$notes\n\nTap to open SC Files and update."))
            .setContentIntent(open)
            .setAutoCancel(true)
            .setPriority(NotificationCompat.PRIORITY_DEFAULT)
            .build()
        NotificationManagerCompat.from(app).notify(NOTIFICATION_ID, n)
        sp.edit().putLong("notified_code", info.versionCode).apply()
        AppLog.add("update", "notified about ${info.versionName}")
    }

    /** Called when the app is up to date again (after installing): removes the old notification. */
    fun cancel(ctx: Context) {
        NotificationManagerCompat.from(ctx.applicationContext).cancel(NOTIFICATION_ID)
    }
}
