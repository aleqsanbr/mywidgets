package io.github.aleqsanbr.mywidgets

import android.Manifest
import android.app.AlarmManager
import android.app.PendingIntent
import android.app.job.JobInfo
import android.app.job.JobParameters
import android.app.job.JobScheduler
import android.app.job.JobService
import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProvider
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.provider.CalendarContract
import android.util.Log
import java.time.ZonedDateTime
import java.util.concurrent.Executors

class AgendaWidget : AppWidgetProvider() {
    override fun onReceive(context: Context, intent: Intent) {
        when (intent.action) {
            REFRESH, Intent.ACTION_TIME_CHANGED, Intent.ACTION_TIMEZONE_CHANGED,
            Intent.ACTION_MY_PACKAGE_REPLACED, "android.intent.action.WALLPAPER_CHANGED" -> refreshAsync(context)
            else -> super.onReceive(context, intent)
        }
    }

    override fun onUpdate(context: Context, manager: AppWidgetManager, ids: IntArray) =
        refreshAsync(context)

    override fun onAppWidgetOptionsChanged(context: Context, manager: AppWidgetManager,
                                            id: Int, options: Bundle) {
        FrostedBackdrop.forget(context, id)
        refreshAsync(context)
    }

    override fun onDeleted(context: Context, ids: IntArray) {
        ids.forEach { FrostedBackdrop.forget(context, it) }
    }

    override fun onDisabled(context: Context) = refreshAsync(context)

    private fun refreshAsync(context: Context) {
        val token = goAsync()
        refresh(context) { token?.finish() }
    }

    companion object {
        const val REFRESH = "io.github.aleqsanbr.mywidgets.REFRESH"
        private const val JOB = 110
        private val executor = Executors.newSingleThreadExecutor()

        fun allowed(context: Context) = context.checkSelfPermission(Manifest.permission.READ_CALENDAR) ==
            PackageManager.PERMISSION_GRANTED

        fun refresh(context: Context, done: (Boolean) -> Unit = {}) {
            val app = context.applicationContext
            executor.execute {
                val ok = try {
                    update(app)
                } catch (e: RuntimeException) {
                    // Provider diagnostics can contain calendar data. Never log query arguments.
                    Log.w("mywidgets", "Refresh failed (${e.javaClass.simpleName})")
                    false
                }
                Handler(Looper.getMainLooper()).post { done(ok) }
            }
        }

        private fun update(app: Context): Boolean {
            FrostedBackdrop.removeLegacyImage(app)
            val manager = AppWidgetManager.getInstance(app)
            val ids = manager.getAppWidgetIds(ComponentName(app, AgendaWidget::class.java))
            FrostedBackdrop.watchWallpaper(app, ids.isNotEmpty())
            val scheduler = app.getSystemService(JobScheduler::class.java)!!
            val clock = app.getSystemService(AlarmManager::class.java)!!
            val alarm = PendingIntent.getBroadcast(app, 1, Intent(app, AgendaWidget::class.java)
                .setAction(REFRESH), PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
            var granted = allowed(app)
            if (ids.isEmpty() || !granted) {
                scheduler.cancel(JOB)
                clock.cancel(alarm)
                if (ids.isEmpty()) return true
            }
            val now = ZonedDateTime.now()
            val agenda = if (granted) try {
                AgendaRepository.load(app, now)
            } catch (_: SecurityException) {
                granted = false
                null
            } catch (_: RuntimeException) {
                null
            } else null
            for (id in ids) {
                val options = manager.getAppWidgetOptions(id)
                val width = options.getInt(AppWidgetManager.OPTION_APPWIDGET_MIN_WIDTH, 340)
                val height = options.getInt(AppWidgetManager.OPTION_APPWIDGET_MAX_HEIGHT, 144)
                manager.updateAppWidget(id, WidgetRenderer.render(app, id, now, agenda, granted, height, width))
            }
            if (granted) {
                val midnight = now.toLocalDate().plusDays(1).atStartOfDay(now.zone).toInstant().toEpochMilli()
                val current = now.toInstant().toEpochMilli()
                val edge = agenda?.events?.asSequence()?.flatMap { sequenceOf(it.begin, it.end) }
                    ?.filter { it > current }?.minOrNull()
                // Inexact refresh does not require the exact-alarm permission or wake a sleeping phone.
                clock.set(AlarmManager.RTC, minOf(edge ?: midnight, midnight), alarm)
                if (scheduler.getPendingJob(JOB) == null) scheduleChanges(app)
            }
            return granted && agenda != null
        }

        fun scheduleChanges(context: Context) {
            val scheduler = context.getSystemService(JobScheduler::class.java)!!
            val trigger = JobInfo.TriggerContentUri(CalendarContract.CONTENT_URI,
                JobInfo.TriggerContentUri.FLAG_NOTIFY_FOR_DESCENDANTS)
            val job = JobInfo.Builder(JOB, ComponentName(context, CalendarChangeJob::class.java))
                .addTriggerContentUri(trigger).setTriggerContentUpdateDelay(2000L)
                .setTriggerContentMaxDelay(15000L).build()
            scheduler.schedule(job)
        }
    }
}

class CalendarChangeJob : JobService() {
    override fun onStartJob(params: JobParameters): Boolean {
        // Content triggers fire once. Re-arm before reading to catch changes during the query.
        if (AgendaWidget.allowed(this)) AgendaWidget.scheduleChanges(this)
        AgendaWidget.refresh(this) { jobFinished(params, false) }
        return true
    }

    override fun onStopJob(params: JobParameters) = false
}
