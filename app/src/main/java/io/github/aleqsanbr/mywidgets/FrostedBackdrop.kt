package io.github.aleqsanbr.mywidgets

import android.annotation.SuppressLint
import android.app.WallpaperManager
import android.appwidget.AppWidgetManager
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.Rect
import android.hardware.display.DisplayManager
import android.os.Environment
import android.os.Handler
import android.os.Looper
import android.util.AtomicFile
import android.util.DisplayMetrics
import android.view.Display
import android.view.View
import android.widget.RemoteViews
import java.io.File
import kotlin.math.roundToInt

object FrostedBackdrop {
    const val ELEMENT = "mywidgets.surface"
    private const val OPT_IN = "system_wallpaper_blur"
    private fun prefs(context: Context) = context.getSharedPreferences(Lucent.PREFS, Context.MODE_PRIVATE)
    private fun positions(context: Context) = context.getSharedPreferences("widget_bounds", Context.MODE_PRIVATE)

    // Run on the widget worker, including MY_PACKAGE_REPLACED with no active widgets.
    fun removeLegacyImage(context: Context) {
        val settings = prefs(context)
        if (settings.getBoolean("removed_picker", false)) return
        val file = AtomicFile(File(context.noBackupFilesDir, "frosted.png"))
        file.delete()
        context.deleteSharedPreferences("widget_positions")
        if (!file.baseFile.exists()) settings.edit().putBoolean("removed_picker", true).apply()
    }

    // A profile may have no mounted shared volume.
    fun hasAccess(): Boolean = try { Environment.isExternalStorageManager() } catch (_: RuntimeException) { false }

    fun enabled(context: Context) = prefs(context).getBoolean(OPT_IN, false) && hasAccess()

    fun setOptIn(context: Context, value: Boolean) {
        val active = value && hasAccess()
        if (prefs(context).getBoolean(OPT_IN, false) == active) return
        prefs(context).edit().putBoolean(OPT_IN, active).apply()
        if (!active) positions(context).edit().clear().apply()
    }

    // Wallpaper broadcasts are restricted on some launchers. While this process is alive,
    // listen for changes as well. Periodic widget updates cover changes while it was stopped.
    private var listener: WallpaperManager.OnColorsChangedListener? = null

    fun watchWallpaper(app: Context, pinned: Boolean) {
        val watch = pinned && enabled(app)
        if (watch == (listener != null)) return
        try {
            val manager = WallpaperManager.getInstance(app)
            if (watch) {
                val callback = WallpaperManager.OnColorsChangedListener { _, which ->
                    if ((which and WallpaperManager.FLAG_SYSTEM) != 0 && enabled(app)) AgendaWidget.refresh(app)
                }
                manager.addOnColorsChangedListener(callback, Handler(Looper.getMainLooper()))
                listener = callback
            } else {
                listener?.let(manager::removeOnColorsChangedListener)
                listener = null
            }
        } catch (_: RuntimeException) {
            // Not all Android profiles support the wallpaper service.
        }
    }

    fun isLive(context: Context): Boolean = runCatching {
        WallpaperManager.getInstance(context).wallpaperInfo != null
    }.getOrDefault(true)

    fun forget(context: Context, id: Int) = positions(context).edit().remove(id.toString()).apply()

    @Suppress("DEPRECATION")
    private fun screen(context: Context): Rect {
        // Widget updates use a non-visual Context. Use the same physical pixels as sourceBounds.
        val display = context.getSystemService(DisplayManager::class.java)?.getDisplay(Display.DEFAULT_DISPLAY)
        val metrics = if (display != null) DisplayMetrics().apply { display.getRealMetrics(this) }
            else context.resources.displayMetrics
        return Rect(0, 0, metrics.widthPixels, metrics.heightPixels)
    }

    private fun bounds(context: Context, id: Int, display: Rect): Rect? {
        val saved = positions(context).getString(id.toString(), null) ?: return null
        if (saved.substringBefore(':') != display.flattenToString()) return null
        return Rect.unflattenFromString(saved.substringAfter(':'))?.takeIf { !it.isEmpty && display.contains(it) }
    }

    fun hasPosition(context: Context): Boolean {
        val display = screen(context)
        return AppWidgetManager.getInstance(context).getAppWidgetIds(ComponentName(context, AgendaWidget::class.java))
            .any { bounds(context, it, display) != null }
    }

    // Only the launcher knows the position. Never substitute the screen center for a missing rect.
    @Suppress("DEPRECATION")
    fun capture(context: Context, intent: Intent) {
        if (!enabled(context)) return
        val id = intent.getIntExtra("widgetId", AppWidgetManager.INVALID_APPWIDGET_ID)
        if (id <= 0 || AppWidgetManager.getInstance(context).getAppWidgetInfo(id)?.provider !=
            ComponentName(context, AgendaWidget::class.java)) return
        val display = screen(context)
        val shared = intent.getBundleExtra(RemoteViews.EXTRA_SHARED_ELEMENT_BOUNDS)
            ?.getParcelable<Rect>(ELEMENT)
        val area = shared ?: when {
            intent.getBooleanExtra("body", false) -> {
                // A single event or empty state fills the entire right column (widget.xml).
                val rect = Rect(intent.sourceBounds ?: return)
                val density = context.resources.displayMetrics.density
                fun px(dp: Int) = (dp * density).roundToInt()
                val start = px(9) + px(if (intent.getBooleanExtra("compact", false)) 60 else 76) + px(15)
                val rtl = context.resources.configuration.layoutDirection == View.LAYOUT_DIRECTION_RTL
                rect.left -= if (rtl) px(14) else start
                rect.right += if (rtl) start else px(14)
                rect.top -= px(9)
                rect.bottom += px(9)
                rect
            }
            intent.action == "mywidgets.today" -> intent.sourceBounds ?: return
            // A scrolled row alone cannot identify the card. Wait for a surface tap.
            else -> return
        }
        if (area.isEmpty || !display.contains(area) || display.width() > display.height()) return
        val value = display.flattenToString() + ":" + area.flattenToString()
        val key = id.toString()
        if (positions(context).getString(key, null) != value) {
            positions(context).edit().putString(key, value).apply()
            AgendaWidget.refresh(context)
        }
    }

    @SuppressLint("MissingPermission") // The special app-op is explicitly checked by enabled().
    private fun load(context: Context, id: Int): Bitmap? {
        if (!enabled(context)) return null
        val display = screen(context)
        val area = bounds(context, id, display) ?: return null
        if (display.width() > display.height() || isLive(context)) return null
        val manager = WallpaperManager.getInstance(context)
        val wallpaper = manager.getWallpaperFile(WallpaperManager.FLAG_SYSTEM) ?: return null
        return wallpaper.use { FrostedImage.render(it, display, area) }
    }

    fun bind(context: Context, views: RemoteViews, widgetId: Int, granted: Boolean) {
        // Revocation and wallpaper changes can race a refresh. Clear stale pixels on re-apply.
        val image = if (granted) try { load(context, widgetId) } catch (_: Exception) { null } else null
        views.setImageViewBitmap(R.id.wallpaper, image)
        views.setViewVisibility(R.id.wallpaper, if (image == null) View.GONE else View.VISIBLE)
    }
}
