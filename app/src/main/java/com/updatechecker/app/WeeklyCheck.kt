package com.updatechecker.app

import android.Manifest
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.job.JobInfo
import android.app.job.JobParameters
import android.app.job.JobScheduler
import android.app.job.JobService
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import androidx.core.content.ContextCompat
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch

class WeeklyCheckService : JobService() {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    override fun onStartJob(params: JobParameters): Boolean {
        scope.launch {
            val again = try {
                !check(applicationContext)
            } catch (e: Exception) {
                true
            }
            jobFinished(params, again)
        }
        return true
    }

    override fun onStopJob(params: JobParameters): Boolean {
        scope.cancel()
        return true
    }

    /** False when no source answered at all. */
    private suspend fun check(context: Context): Boolean {
        val apps = Apps.load(context).filter { !it.isSystem }
        val answers = Checker.checkMany(context, apps, Settings.useAptoide(context))
        if (answers.values.all { it.failed }) return false
        Results.write(context, answers, System.currentTimeMillis())

        val updates = apps.count { app ->
            answers[app.packageName]?.latest?.let { isNewer(app.version, app.versionCode, it.version, it.code) } == true
        }
        if (updates > 0 && WeeklyCheck.canNotify(context)) notify(context, updates)
        return true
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
            Notification.Builder(context, "weekly")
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
    private const val JOB = 1

    fun canNotify(context: Context): Boolean =
        Build.VERSION.SDK_INT < 33 ||
            ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) ==
            PackageManager.PERMISSION_GRANTED

    fun set(context: Context, enabled: Boolean) {
        val jobs = context.getSystemService(JobScheduler::class.java)
        if (!enabled) {
            jobs.cancel(JOB)
        } else if (jobs.getPendingJob(JOB) == null) {
            // Runs on the last day of each week, when there is internet.
            jobs.schedule(
                JobInfo.Builder(JOB, ComponentName(context, WeeklyCheckService::class.java))
                    .setPeriodic(TimeUnit.DAYS.toMillis(7), TimeUnit.DAYS.toMillis(1))
                    .setRequiredNetworkType(JobInfo.NETWORK_TYPE_ANY)
                    .setPersisted(true)
                    .build()
            )
        }
    }
}

object Settings {
    fun prefs(context: Context) = context.getSharedPreferences("settings", Context.MODE_PRIVATE)
    fun useAptoide(context: Context) = prefs(context).getBoolean("aptoide", false)
}
