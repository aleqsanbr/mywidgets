package io.github.aleqsanbr.mywidgets

import android.appwidget.AppWidgetManager
import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Rect
import android.hardware.display.DisplayManager
import android.util.AtomicFile
import android.util.DisplayMetrics
import android.view.Display
import android.view.View
import android.widget.RemoteViews
import java.io.File
import kotlin.math.roundToInt

/** Only a filtered, downsampled copy of the explicitly selected wallpaper is retained. */
object FrostedBackdrop {
    private const val PREFS = "widget_positions"
    private const val MARGIN_DP = 9
    private fun storage(context: Context) = AtomicFile(File(context.noBackupFilesDir, "frosted.png"))
    private fun positions(context: Context) = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)

    fun enabled(context: Context) = storage(context).baseFile.isFile

    @Synchronized
    fun install(context: Context, bitmap: Bitmap) {
        val file = storage(context)
        val out = file.startWrite()
        try {
            check(bitmap.compress(Bitmap.CompressFormat.PNG, 100, out))
            file.finishWrite(out)
        } catch (e: Exception) {
            file.failWrite(out)
            throw e
        }
        recalibrate(context)
    }

    @Synchronized
    fun clear(context: Context) {
        storage(context).delete()
        recalibrate(context)
    }

    fun recalibrate(context: Context) = positions(context).edit().clear().apply()
    fun forget(context: Context, id: Int) = positions(context).edit().remove(id.toString()).apply()

    @Synchronized
    fun preview(context: Context): Bitmap? {
        if (!enabled(context)) return null
        return runCatching { storage(context).openRead().use { BitmapFactory.decodeStream(it) } }.getOrNull()
    }

    @Suppress("DEPRECATION")
    private fun screen(context: Context): Rect {
        // AppWidgetProvider has a non-visual Context. Physical pixels match Intent.sourceBounds.
        val display = context.getSystemService(DisplayManager::class.java)?.getDisplay(Display.DEFAULT_DISPLAY)
        val metrics = if (display != null) DisplayMetrics().apply { display.getRealMetrics(this) }
            else context.resources.displayMetrics
        return Rect(0, 0, metrics.widthPixels, metrics.heightPixels)
    }

    private fun px(context: Context, dp: Int) = (context.resources.displayMetrics.density * dp).roundToInt()

    /** The date column spans the widget height except for the two insets. */
    fun captureDate(context: Context, id: Int, date: Rect?) {
        if (id == AppWidgetManager.INVALID_APPWIDGET_ID || date == null || date.isEmpty || !enabled(context)) return
        val screen = screen(context)
        if (!screen.contains(date) || screen.width() > screen.height()) return
        val manager = AppWidgetManager.getInstance(context)
        if (manager.getAppWidgetInfo(id)?.provider?.packageName != context.packageName) return
        val options = manager.getAppWidgetOptions(id)
        val width = px(context, options.getInt(AppWidgetManager.OPTION_APPWIDGET_MIN_WIDTH, 340))
        if (width <= 0 || date.width() > width) return
        val inset = px(context, MARGIN_DP)
        val rtl = context.resources.configuration.layoutDirection == View.LAYOUT_DIRECTION_RTL
        val left = if (rtl) date.right + inset - width else date.left - inset
        val area = Rect(left, date.top - inset, left + width, date.bottom + inset)
        if (!area.intersect(screen) || area.width() < date.width()) return
        val key = id.toString()
        val value = area.flattenToString()
        val store = positions(context)
        if (store.getString(key, null) != value) {
            store.edit().putString(key, value).apply()
            AgendaWidget.refresh(context)
        }
    }

    fun bind(context: Context, views: RemoteViews, widgetId: Int, widthDp: Int, heightDp: Int) {
        val image = if (enabled(context)) runCatching {
            val screen = screen(context)
            if (screen.width() > screen.height() || screen.isEmpty) return@runCatching null
            val saved = positions(context).getString(widgetId.toString(), null)?.let(Rect::unflattenFromString)
            val w = px(context, widthDp).coerceIn(1, screen.width())
            val h = px(context, heightDp).coerceIn(1, screen.height())
            val left = (screen.width() - w) / 2
            val top = (screen.height() - h) / 2
            val area = saved ?: Rect(left, top, left + w, top + h)
            preview(context)?.let { FrostedImage.crop(it, area, screen) }
        }.getOrNull() else null
        views.setImageViewBitmap(R.id.wallpaper, image)
        views.setViewVisibility(R.id.wallpaper, if (image != null) View.VISIBLE else View.GONE)
    }
}
