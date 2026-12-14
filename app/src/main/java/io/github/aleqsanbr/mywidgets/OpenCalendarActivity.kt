package io.github.aleqsanbr.mywidgets

import android.Manifest
import android.app.Activity
import android.content.ActivityNotFoundException
import android.content.ContentUris
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Bundle
import android.provider.CalendarContract
import android.widget.Toast

/** Explicit private target for collection taps. Only construct typed calendar URIs here. */
class OpenCalendarActivity : Activity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        try {
            if (checkSelfPermission(Manifest.permission.READ_CALENDAR) != PackageManager.PERMISSION_GRANTED) {
                startActivity(Intent(this, MainActivity::class.java))
                return
            }
            if (intent.action == "mywidgets.today") {
                // Wallpaper alignment must never block the calendar launch.
                runCatching {
                    FrostedBackdrop.captureDate(this, intent.getIntExtra("widgetId", 0), intent.sourceBounds)
                }
            }
            if (!openCalendar()) {
                Toast.makeText(this, R.string.no_app, Toast.LENGTH_SHORT).show()
            }
        } finally {
            // Theme.NoDisplay requires finishing before the activity resumes.
            finish()
        }
    }

    private fun openCalendar(): Boolean {
        val id = if (intent.action == "mywidgets.event") intent.getLongExtra("eventId", -1L) else -1L
        val begin = intent.getLongExtra("begin", System.currentTimeMillis())
        if (id > 0) {
            val event = Intent(Intent.ACTION_VIEW).setDataAndType(
                ContentUris.withAppendedId(CalendarContract.Events.CONTENT_URI, id),
                "vnd.android.cursor.item/event",
            )
            // A recurring series shares an event ID. The original UTC interval
            // selects the tapped occurrence, including all-day occurrences.
            if (intent.hasExtra("begin") && intent.hasExtra("end")) {
                event.putExtra(CalendarContract.EXTRA_EVENT_BEGIN_TIME, begin)
                event.putExtra(CalendarContract.EXTRA_EVENT_END_TIME, intent.getLongExtra("end", begin))
            }
            if (viewInCalendar(event)) return true
        }

        // Some calendar apps handle dates but have no external event viewer.
        val day = CalendarContract.CONTENT_URI.buildUpon()
            .appendPath("time").appendPath(begin.toString()).build()
        if (viewInCalendar(Intent(Intent.ACTION_VIEW).setDataAndType(day, "time/epoch"))) return true

        val google = packageManager.getLaunchIntentForPackage(GOOGLE_CALENDAR)
        if (google != null && open(google)) return true
        return open(Intent.makeMainSelectorActivity(Intent.ACTION_MAIN, Intent.CATEGORY_APP_CALENDAR))
    }

    private fun viewInCalendar(view: Intent): Boolean =
        open(Intent(view).setPackage(GOOGLE_CALENDAR)) || open(view)

    private fun open(target: Intent): Boolean = try {
        startActivity(target)
        true
    } catch (_: ActivityNotFoundException) {
        false
    } catch (_: SecurityException) {
        false
    }

    private companion object {
        const val GOOGLE_CALENDAR = "com.google.android.calendar"
    }
}
