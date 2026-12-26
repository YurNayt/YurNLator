package com.winlator.cmod.session

import android.app.Activity
import android.app.ActivityManager
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Intent
import android.os.IBinder
import android.util.Log
import androidx.core.app.NotificationCompat
import com.winlator.cmod.R
import com.winlator.cmod.XrActivity
import java.lang.ref.WeakReference

/** Keep a backgrounded Wine session alive. Only the owning activity may shut down its guest. */
class WineSessionService : Service() {
    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        try {
            getSystemService(NotificationManager::class.java)?.createNotificationChannel(
                NotificationChannel(CHANNEL, getString(R.string.wine_session), NotificationManager.IMPORTANCE_LOW)
            )
            val notification = NotificationCompat.Builder(this, CHANNEL)
                .setSmallIcon(R.drawable.winlator_mark)
                .setContentTitle(getString(R.string.app_name))
                .setContentText(getString(R.string.wine_session))
                .setOnlyAlertOnce(true)
                .setOngoing(true)
            owner.get()?.let { activity ->
                val resume = Intent(activity, activity.javaClass)
                    .addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_REORDER_TO_FRONT)
                notification.setContentIntent(PendingIntent.getActivity(this, ID, resume, PendingIntent.FLAG_IMMUTABLE))
            }
            startForeground(ID, notification.build())
        } catch (e: RuntimeException) {
            Log.w(CHANNEL, "Could not promote the session service", e)
            stopSelf(startId)
        }
        return START_NOT_STICKY
    }

    override fun onTaskRemoved(rootIntent: Intent?) {
        super.onTaskRemoved(rootIntent)
        val activity = owner.get() ?: return
        // Another task (e.g. a store) can be removed while a game is still in PiP.
        val removed = runCatching {
            getSystemService(ActivityManager::class.java)?.appTasks?.none { it.taskInfo.id == activity.taskId } == true
        }.getOrDefault(false)
        if (removed && !activity.isFinishing) activity.finish()
    }

    companion object {
        private const val CHANNEL = "wine_session"
        private const val ID = 7319
        private var owner = WeakReference<Activity>(null)

        @JvmStatic fun start(activity: Activity) {
            // VR runs in another process. Its activity owns the same file lease and cleanup path.
            if (activity is XrActivity) return
            owner = WeakReference(activity)
            try {
                activity.startForegroundService(Intent(activity, WineSessionService::class.java))
            } catch (e: RuntimeException) {
                Log.w(CHANNEL, "Session service unavailable", e)
            }
        }

        @JvmStatic fun stop(activity: Activity) {
            if (owner.get() !== activity) return
            owner.clear()
            activity.stopService(Intent(activity, WineSessionService::class.java))
        }
    }
}
