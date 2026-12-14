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
            val id = intent.getLongExtra("eventId", -1)
            val now = System.currentTimeMillis()
            val uri = if (id > 0) ContentUris.withAppendedId(CalendarContract.Events.CONTENT_URI, id)
                else CalendarContract.CONTENT_URI.buildUpon().appendPath("time").appendPath(now.toString()).build()
            val view = Intent(Intent.ACTION_VIEW, uri)
            if (id > 0) {
                view.putExtra(CalendarContract.EXTRA_EVENT_BEGIN_TIME, intent.getLongExtra("begin", now))
                view.putExtra(CalendarContract.EXTRA_EVENT_END_TIME, intent.getLongExtra("end", now))
            }
            if (!open(Intent(view).setPackage("com.google.android.calendar")) && !open(view)) {
                Toast.makeText(this, R.string.no_app, Toast.LENGTH_SHORT).show()
            }
        } finally {
            finish()
        }
    }

    private fun open(target: Intent): Boolean = try {
        startActivity(target)
        true
    } catch (_: ActivityNotFoundException) {
        false
    } catch (_: SecurityException) {
        false
    }
}
