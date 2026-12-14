package io.github.aleqsanbr.mywidgets

import android.content.Context
import android.content.res.ColorStateList
import android.content.res.Configuration
import android.graphics.Color
import android.widget.RemoteViews

data class Lucent(val background: Int, val ink: Int, val tile: Int, val onTile: Int, val accent: Int) {
    companion object {
        fun opacity(context: Context): Int {
            val prefs = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            val default = if (FrostedBackdrop.enabled(context)) 40 else 60
            return prefs.getInt("opacity", default).coerceIn(35, 95)
        }

        const val PREFS = "appearance"

        fun resolve(context: Context): Lucent {
            val prefs = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            val config = Configuration(context.resources.configuration)
            val night = when (prefs.getInt("mode", 0)) {
                1 -> false
                2 -> true
                else -> config.uiMode and Configuration.UI_MODE_NIGHT_MASK == Configuration.UI_MODE_NIGHT_YES
            }
            config.uiMode = (config.uiMode and Configuration.UI_MODE_NIGHT_MASK.inv()) or
                if (night) Configuration.UI_MODE_NIGHT_YES else Configuration.UI_MODE_NIGHT_NO
            val themed = context.createConfigurationContext(config)
            // Optional Nothing OS palette. No hidden APIs or settings permissions.
            val native = runCatching {
                val name = "container_frosted_backdrop"
                val pkg = "com.nothing.dynamiccolor"
                val local = themed.resources.getIdentifier(name, "color", pkg)
                if (local != 0) themed.getColor(local) else {
                    val remote = themed.createPackageContext(pkg, 0).createConfigurationContext(config)
                    remote.getColor(remote.resources.getIdentifier(name, "color", pkg))
                }
            }.getOrNull()
            val tone = native ?: if (night) Color.BLACK else Color.WHITE
            val opacity = opacity(context)
            val surface = Color.argb((opacity * 255 + 50) / 100, Color.red(tone), Color.green(tone), Color.blue(tone))
            fun color(day: Int, dark: Int) = themed.getColor(if (night) dark else day)
            return Lucent(
                surface,
                color(android.R.color.system_neutral1_900, android.R.color.system_neutral1_50),
                color(android.R.color.system_accent1_100, android.R.color.system_accent1_200),
                themed.getColor(android.R.color.system_accent1_900),
                color(android.R.color.system_accent1_800, android.R.color.system_accent1_100),
            )
        }
    }

    fun applyTo(views: RemoteViews) = with(views) {
        setColorStateList(R.id.surface, "setBackgroundTintList", ColorStateList.valueOf(background))
        setColorStateList(R.id.date_tile, "setBackgroundTintList", ColorStateList.valueOf(tile))
        listOf(R.id.weekday, R.id.day, R.id.month).forEach { setTextColor(it, onTile) }
    }
}
