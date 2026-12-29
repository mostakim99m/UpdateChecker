package com.updatechecker.app

import android.Manifest
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import androidx.core.app.NotificationCompat
import androidx.core.content.ContextCompat
import androidx.work.Constraints
import androidx.work.CoroutineWorker
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.NetworkType
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

class WeeklyCheckWorker(context: Context, params: WorkerParameters) : CoroutineWorker(context, params) {

    override suspend fun doWork(): Result = withContext(Dispatchers.IO) {
        val context = applicationContext
        val apps = Apps.load(context).filter { !it.isSystem }
        val answers = Checker.checkMany(context, apps, Settings.useAptoide(context))
        if (answers.values.all { it.failed }) return@withContext Result.retry()
        Results.write(context, answers, System.currentTimeMillis())

        val updates = apps.count { app ->
            answers[app.packageName]?.latest?.let { isNewer(app.version, app.versionCode, it.version, it.code) } == true
        }
        if (updates > 0 && WeeklyCheck.canNotify(context)) notify(context, updates)
        Result.success()
    }

    private fun notify(context: Context, updates: Int) {
        val manager = context.getSystemService(NotificationManager::class.java)
        manager.createNotificationChannel(
            NotificationChannel("weekly", "Weekly check", NotificationManager.IMPORTANCE_DEFAULT)
        )
        val open = PendingIntent.getActivity(
            context, 0, Intent(context, MainActivity::class.java), PendingIntent.FLAG_IMMUTABLE
        )
        manager.notify(
            1,
            NotificationCompat.Builder(context, "weekly")
                .setSmallIcon(R.drawable.ic_apps)
                .setContentTitle(if (updates == 1) "1 update available" else "$updates updates available")
                .setContentText("Tap to see the list.")
                .setContentIntent(open)
                .setAutoCancel(true)
                .build()
        )
    }
}

object WeeklyCheck {
    private const val WORK = "weekly-check"

    fun canNotify(context: Context): Boolean =
        Build.VERSION.SDK_INT < 33 ||
            ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) ==
            PackageManager.PERMISSION_GRANTED

    fun set(context: Context, enabled: Boolean) {
        val manager = WorkManager.getInstance(context)
        if (!enabled) {
            manager.cancelUniqueWork(WORK)
            return
        }
        val request = PeriodicWorkRequestBuilder<WeeklyCheckWorker>(7, TimeUnit.DAYS)
            .setInitialDelay(7, TimeUnit.DAYS)
            .setConstraints(Constraints.Builder().setRequiredNetworkType(NetworkType.CONNECTED).build())
            .build()
        manager.enqueueUniquePeriodicWork(WORK, ExistingPeriodicWorkPolicy.KEEP, request)
    }
}

object Settings {
    fun prefs(context: Context) = context.getSharedPreferences("settings", Context.MODE_PRIVATE)
    fun useAptoide(context: Context) = prefs(context).getBoolean("aptoide", false)
}
