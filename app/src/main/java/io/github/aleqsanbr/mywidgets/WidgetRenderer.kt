package io.github.aleqsanbr.mywidgets

import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.text.format.DateFormat
import android.util.TypedValue
import android.view.View
import android.widget.RemoteViews
import java.time.ZonedDateTime
import java.time.format.DateTimeFormatter
import java.time.format.TextStyle

object WidgetRenderer {
    private const val MAX_EVENTS = 64 // Bound RemoteViews binder payload, including long event titles.
    private const val FIXED = PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT

    @JvmOverloads
    fun render(context: Context, widgetId: Int, now: ZonedDateTime, agenda: Agenda?,
               granted: Boolean, heightDp: Int, widthDp: Int = 340): RemoteViews {
        val locale = context.resources.configuration.locales[0]
        val colors = Lucent.resolve(context)
        val views = RemoteViews(context.packageName, R.layout.widget)
        colors.applyTo(views)
        FrostedBackdrop.bind(context, views, widgetId, widthDp, heightDp)
        val compact = widthDp < 270
        if (compact) {
            views.setViewLayoutWidth(R.id.date_tile, 60f, TypedValue.COMPLEX_UNIT_DIP)
            views.setTextViewTextSize(R.id.day, TypedValue.COMPLEX_UNIT_DIP, 35f)
        }
        val settings = PendingIntent.getActivity(context, 0, Intent(context, MainActivity::class.java), FIXED)
        val target = Intent(context, OpenCalendarActivity::class.java)
        val align = FrostedBackdrop.enabled(context)
        // The launcher adds sourceBounds only to a mutable PendingIntent. Fix its target and action.
        target.setAction("mywidgets.today").putExtra("widgetId", widgetId)
        val dateFlags = if (align) PendingIntent.FLAG_MUTABLE or PendingIntent.FLAG_UPDATE_CURRENT else FIXED
        val date = PendingIntent.getActivity(context, widgetId, target, dateFlags)
        with(views) {
            setTextViewText(R.id.weekday, now.dayOfWeek.getDisplayName(TextStyle.SHORT, locale)
                .trimEnd('.').replaceFirstChar { it.titlecase(locale) })
            setTextViewText(R.id.day, now.dayOfMonth.toString())
            setTextViewText(R.id.month, now.month.getDisplayName(TextStyle.SHORT_STANDALONE, locale).trimEnd('.'))
            setContentDescription(R.id.date_tile, context.getString(R.string.open_date, now.format(DateTimeFormatter.ofPattern("d MMMM", locale))))
            setOnClickPendingIntent(R.id.date_tile, if (granted) date else settings)
            setTextColor(R.id.headline, colors.ink)
            setTextColor(R.id.hint, colors.ink)
        }
        fun prompt(title: Int, hint: Int, pending: PendingIntent): RemoteViews = views.apply {
            setViewVisibility(R.id.events, View.GONE)
            setViewVisibility(R.id.message, View.VISIBLE)
            setTextViewText(R.id.headline, context.getString(title))
            setTextViewText(R.id.hint, context.getString(hint))
            setOnClickPendingIntent(R.id.message, pending)
            // Explicitly clear any previous sensitive rows on launcher re-apply.
            setRemoteAdapter(R.id.events, RemoteViews.RemoteCollectionItems.Builder().setViewTypeCount(1).build())
        }
        if (!granted) return prompt(R.string.access, R.string.access_hint, settings)
        if (agenda == null) {
            val retry = PendingIntent.getBroadcast(context, 0, Intent(context, AgendaWidget::class.java)
                .setAction(AgendaWidget.REFRESH), FIXED)
            return prompt(R.string.error, R.string.error_hint, retry)
        }
        if (!agenda.hasCalendars) return prompt(R.string.no_calendars, R.string.no_calendars_hint, date)
        if (agenda.events.isEmpty()) return prompt(R.string.empty, R.string.empty_hint, date)

        // Launcher fills in the occurrence when a row is tapped. Scope the mutable template to our own activity.
        val template = PendingIntent.getActivity(context, widgetId, Intent(context, OpenCalendarActivity::class.java)
            .setAction("mywidgets.event"), PendingIntent.FLAG_MUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
        val items = RemoteViews.RemoteCollectionItems.Builder().setViewTypeCount(1)
        val available = (heightDp - 18).coerceAtLeast(48)
        val minRow = maxOf(48, (38 * context.resources.configuration.fontScale + 8).toInt())
        val count = minOf(agenda.events.size, maxOf(1, available / minRow))
        val rowHeight = (available + count - 1) / count
        agenda.events.take(MAX_EVENTS).forEachIndexed { index, event ->
            items.addItem(index.toLong(), makeRow(context, now, event, rowHeight, colors, compact))
        }
        return views.apply {
            setViewVisibility(R.id.events, View.VISIBLE)
            setViewVisibility(R.id.message, View.GONE)
            setPendingIntentTemplate(R.id.events, template)
            setRemoteAdapter(R.id.events, items.build())
        }
    }

    private fun makeRow(context: Context, now: ZonedDateTime, event: AgendaEvent,
                        rowHeightDp: Int, colors: Lucent, compact: Boolean): RemoteViews {
        val locale = context.resources.configuration.locales[0]
        val current = !event.allDay && !event.start.isAfter(now)
        val day = when {
            compact && !current -> maxOf(event.start.toLocalDate(), now.toLocalDate())
                .dayOfWeek.getDisplayName(TextStyle.SHORT, locale).trimEnd('.').replaceFirstChar { it.titlecase(locale) }
            current -> context.getString(R.string.ongoing)
            !event.start.toLocalDate().isAfter(now.toLocalDate()) -> context.getString(R.string.today)
            event.start.toLocalDate() == now.toLocalDate().plusDays(1) -> context.getString(R.string.tomorrow)
            else -> event.start.format(DateTimeFormatter.ofPattern("EEE, d MMM", locale)).trimEnd('.')
        }
        val time = if (event.allDay) context.getString(R.string.all_day) else {
            val pattern = if (DateFormat.is24HourFormat(context)) "HH:mm" else "h:mm a"
            val clock = DateTimeFormatter.ofPattern(pattern, locale)
            val end = if (event.finish.toLocalDate() == event.start.toLocalDate()) event.finish.format(clock)
                else event.finish.format(DateTimeFormatter.ofPattern("d MMM, $pattern", locale))
            "${event.start.format(clock)}–$end"
        }
        val title = event.title.ifBlank { context.getString(R.string.untitled) }.take(160)
        return RemoteViews(context.packageName, R.layout.event).apply {
            if (compact) {
                setTextViewTextSize(R.id.title, TypedValue.COMPLEX_UNIT_SP, 14f)
                setTextViewTextSize(R.id.time, TypedValue.COMPLEX_UNIT_SP, 11f)
            }
            setTextViewText(R.id.title, title)
            setTextViewText(R.id.time, "$day · $time")
            setTextColor(R.id.title, colors.ink)
            setTextColor(R.id.time, if (current) colors.accent else colors.ink)
            setInt(R.id.event, "setMinimumHeight", (rowHeightDp * context.resources.displayMetrics.density).toInt())
            setOnClickFillInIntent(R.id.event, Intent().putExtra("eventId", event.id)
                .putExtra("begin", event.begin).putExtra("end", event.end))
        }
    }
}
