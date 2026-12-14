package io.github.aleqsanbr.mywidgets

import android.Manifest
import android.app.Activity
import android.app.AlertDialog
import android.appwidget.AppWidgetManager
import android.content.ActivityNotFoundException
import android.content.ComponentName
import android.content.Intent
import android.content.res.ColorStateList
import android.content.res.Configuration
import android.graphics.drawable.GradientDrawable
import android.graphics.drawable.RippleDrawable
import android.net.Uri
import android.os.Bundle
import android.provider.Settings
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.view.WindowInsets
import android.view.WindowInsetsController
import android.widget.Button
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.SeekBar
import android.widget.TextView
import android.widget.Toast
import kotlin.math.roundToInt

class MainActivity : Activity() {
    private var awaitingBlurAccess = false
    private val prefs by lazy { getSharedPreferences(Lucent.PREFS, MODE_PRIVATE) }
    private val dark by lazy {
        resources.configuration.uiMode and Configuration.UI_MODE_NIGHT_MASK == Configuration.UI_MODE_NIGHT_YES
    }
    private val ink by lazy { if (dark) 0xfff1f1f1.toInt() else 0xff1a1b1d.toInt() }
    private val paper by lazy { if (dark) 0xff111113.toInt() else 0xfff5f5f5.toInt() }
    private val muted by lazy { if (dark) 0xff242427.toInt() else 0xffe6e6e8.toInt() }
    private lateinit var preview: View
    private lateinit var opacity: TextView
    private lateinit var slider: SeekBar
    private lateinit var action: Button
    private lateinit var refresh: Button
    private lateinit var blurAction: Button
    private lateinit var blurStatus: TextView
    private lateinit var manageAccess: Button
    private val modes = mutableListOf<Button>()
    private fun dp(value: Int) = (value * resources.displayMetrics.density).roundToInt()

    private fun rounded(fill: Int, radius: Int) = GradientDrawable().apply {
        setColor(fill)
        cornerRadius = dp(radius).toFloat()
    }

    private fun label(id: Int, size: Float, color: Int = ink) = TextView(this).apply {
        text = getString(id)
        textSize = size
        setTextColor(color)
        includeFontPadding = false
        setLineSpacing(dp(2).toFloat(), 1f)
    }

    private fun Button.style(selected: Boolean) {
        setTextColor(if (selected) paper else ink)
        background = RippleDrawable(ColorStateList.valueOf(0x407F7F7F),
            rounded(if (selected) ink else muted, 28), null)
        isSelected = selected
    }

    private fun button(id: Int, primary: Boolean = false, listener: () -> Unit) = Button(this).apply {
        setText(id)
        isAllCaps = false
        textSize = 15f
        minWidth = 0
        minimumWidth = 0
        setPadding(dp(6), 0, dp(6), 0)
        elevation = 0f
        stateListAnimator = null
        style(primary)
        setOnClickListener { listener() }
    }

    private fun LinearLayout.place(child: View, top: Int, height: Int = 0) {
        addView(child, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT,
            if (height == 0) ViewGroup.LayoutParams.WRAP_CONTENT else dp(height)).apply { topMargin = dp(top) })
    }

    override fun onCreate(state: Bundle?) {
        super.onCreate(state)
        awaitingBlurAccess = state?.getBoolean("awaitingBlurAccess") == true
        @Suppress("DEPRECATION")
        if (android.os.Build.VERSION.SDK_INT < 35) window.setDecorFitsSystemWindows(false)
        val light = WindowInsetsController.APPEARANCE_LIGHT_STATUS_BARS or
            WindowInsetsController.APPEARANCE_LIGHT_NAVIGATION_BARS
        val scroll = ScrollView(this).apply {
            setBackgroundColor(paper)
            isFillViewport = true
            setOnApplyWindowInsetsListener { view, insets ->
                val bars = insets.getInsets(WindowInsets.Type.systemBars() or WindowInsets.Type.displayCutout())
                view.setPadding(bars.left, bars.top, bars.right, bars.bottom)
                insets
            }
        }
        val page = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(20), dp(20), dp(20), dp(28))
        }
        scroll.addView(page)
        setContentView(scroll)
        window.insetsController?.setSystemBarsAppearance(if (dark) 0 else light, light)
        page.place(label(R.string.app_name, 34f).apply { letterSpacing = -0.045f }, 0)
        page.place(label(R.string.calendar, 18f), 18)
        page.place(label(R.string.intro, 14f).apply { alpha = 0.72f }, 6)

        val sample = FrameLayout(this).apply {
            background = GradientDrawable(GradientDrawable.Orientation.TL_BR, intArrayOf(
                getColor(android.R.color.system_accent1_400), getColor(android.R.color.system_accent3_200),
                getColor(android.R.color.system_accent2_500)
            )).apply { cornerRadius = dp(38).toFloat() }
            clipToOutline = true
            contentDescription = getString(R.string.preview)
        }
        preview = layoutInflater.inflate(R.layout.widget_preview, sample, false)
        sample.addView(preview, FrameLayout.LayoutParams(-1, -1).apply {
            setMargins(dp(12), dp(16), dp(12), dp(16))
        })
        page.place(sample, 20, 176)
        page.place(label(R.string.preview, 12f).apply { alpha = 0.64f; gravity = Gravity.CENTER }, 6)

        page.place(label(R.string.style, 18f), 20)
        val choices = LinearLayout(this)
        listOf(R.string.system, R.string.light, R.string.dark).forEachIndexed { index, id ->
            val choice = button(id) {
                prefs.edit().putInt("mode", index).apply()
                updatePreview()
                AgendaWidget.refresh(this)
            }
            choices.addView(choice, LinearLayout.LayoutParams(0, dp(48), 1f).apply {
                if (index > 0) marginStart = dp(6)
            })
            modes.add(choice)
        }
        page.place(choices, 12)
        val line = LinearLayout(this)
        line.addView(label(R.string.opacity, 15f), LinearLayout.LayoutParams(0, -2, 1f))
        opacity = TextView(this).apply { setTextColor(ink); textSize = 15f }
        line.addView(opacity)
        page.place(line, 20)
        slider = SeekBar(this).apply {
            min = 35
            max = 95
            progress = Lucent.opacity(this@MainActivity)
            contentDescription = getString(R.string.opacity)
            progressTintList = ColorStateList.valueOf(ink)
            thumbTintList = ColorStateList.valueOf(ink)
        }
        val applySlider = Runnable { AgendaWidget.refresh(this) }
        slider.setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
            override fun onProgressChanged(view: SeekBar, value: Int, fromUser: Boolean) {
                if (!fromUser) return
                prefs.edit().putInt("opacity", value).apply()
                updatePreview()
                view.removeCallbacks(applySlider)
                view.postDelayed(applySlider, 300)
            }
            override fun onStartTrackingTouch(view: SeekBar) = Unit
            override fun onStopTrackingTouch(view: SeekBar) = Unit
        })
        page.place(slider, 0, 48)
        page.place(label(R.string.permission_info, 14f).apply { alpha = 0.72f }, 18)
        action = button(R.string.grant, true) { primaryAction() }
        page.place(action, 16, 54)
        refresh = button(R.string.refresh) {
            AgendaWidget.refresh(this) { success ->
                if (!isDestroyed) toast(if (success) R.string.refreshed else R.string.error)
            }
        }
        page.place(refresh, 8, 48)
        addBlurControls(page)
    }

    private fun addBlurControls(page: LinearLayout) {
        val row = LinearLayout(this).apply { gravity = Gravity.CENTER_VERTICAL }
        row.addView(label(R.string.blur_title, 18f), LinearLayout.LayoutParams(0, -2, 1f))
        blurAction = button(R.string.blur_enable) {
            if (FrostedBackdrop.enabled(this)) {
                FrostedBackdrop.setOptIn(this, false)
                updateBlurStatus()
                AgendaWidget.refresh(this)
            } else {
                explainBlurAccess()
            }
        }.apply { setPadding(dp(16), 0, dp(16), 0) }
        row.addView(blurAction, LinearLayout.LayoutParams(-2, dp(48)))
        page.place(row, 20)
        blurStatus = label(R.string.blur_optional, 14f).apply { alpha = 0.72f }
        page.place(blurStatus, 6)
        manageAccess = button(R.string.blur_manage) { openFileAccessSettings() }.apply {
            visibility = View.GONE
            textSize = 14f
        }
        page.place(manageAccess, 8, 48)
    }

    private fun updateBlurStatus() {
        val access = FrostedBackdrop.hasAccess()
        val active = FrostedBackdrop.enabled(this)
        slider.progress = Lucent.opacity(this)
        updatePreview()
        blurAction.setText(if (active) R.string.blur_disable else R.string.blur_enable)
        blurStatus.setText(when {
            !active && access -> R.string.blur_access_left
            !active -> R.string.blur_optional
            FrostedBackdrop.isLive(this) -> R.string.blur_live
            !FrostedBackdrop.hasPosition(this) -> R.string.blur_position
            else -> R.string.blur_active
        })
        manageAccess.visibility = if (access) View.VISIBLE else View.GONE
    }

    private fun explainBlurAccess() {
        val access = FrostedBackdrop.hasAccess()
        AlertDialog.Builder(this)
            .setTitle(R.string.blur_title)
            .setMessage(R.string.blur_disclosure)
            .setNegativeButton(android.R.string.cancel, null)
            .setPositiveButton(if (access) R.string.blur_enable else R.string.blur_settings) { _, _ ->
                if (FrostedBackdrop.hasAccess()) {
                    FrostedBackdrop.setOptIn(this, true)
                    updateBlurStatus()
                    AgendaWidget.refresh(this)
                } else {
                    awaitingBlurAccess = openFileAccessSettings()
                }
            }.show()
    }

    private fun openFileAccessSettings(): Boolean {
        val app = Intent(Settings.ACTION_MANAGE_APP_ALL_FILES_ACCESS_PERMISSION, Uri.parse("package:$packageName"))
        // Some Android builds provide only the list of apps with special access.
        for (intent in listOf(app, Intent(Settings.ACTION_MANAGE_ALL_FILES_ACCESS_PERMISSION))) {
            try {
                startActivity(intent)
                return true
            } catch (_: ActivityNotFoundException) {
                continue
            } catch (_: SecurityException) {
                continue
            }
        }
        toast(R.string.blur_unavailable)
        return false
    }

    override fun onSaveInstanceState(outState: Bundle) {
        outState.putBoolean("awaitingBlurAccess", awaitingBlurAccess)
        super.onSaveInstanceState(outState)
    }

    private fun updatePreview() {
        val theme = Lucent.resolve(this)
        preview.background = rounded(theme.background, 28)
        preview.findViewById<View>(R.id.date_tile).background = rounded(theme.tile, 20)
        for (id in listOf(R.id.weekday, R.id.day, R.id.month)) {
            preview.findViewById<TextView>(id).setTextColor(theme.onTile)
        }
        for (id in listOf(R.id.sample_title_1, R.id.sample_title_2, R.id.sample_time_1, R.id.sample_time_2)) {
            preview.findViewById<TextView>(id).setTextColor(theme.ink)
        }
        opacity.text = getString(R.string.opacity_value, Lucent.opacity(this))
        modes.forEachIndexed { i, b -> b.style(i == prefs.getInt("mode", 0)) }
    }

    private fun goToSettings() = prefs.getBoolean("asked", false) &&
        !shouldShowRequestPermissionRationale(Manifest.permission.READ_CALENDAR)

    private fun primaryAction() {
        if (AgendaWidget.allowed(this)) {
            val manager = AppWidgetManager.getInstance(this)
            if (!manager.isRequestPinAppWidgetSupported ||
                !manager.requestPinAppWidget(ComponentName(this, AgendaWidget::class.java), null, null)) {
                toast(R.string.manual_pin)
            }
        } else if (goToSettings()) {
            startActivity(Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.parse("package:$packageName")))
        } else {
            prefs.edit().putBoolean("asked", true).apply()
            requestPermissions(arrayOf(Manifest.permission.READ_CALENDAR), 1)
        }
    }

    private fun toast(id: Int) = Toast.makeText(this, id, Toast.LENGTH_LONG).show()

    override fun onResume() {
        super.onResume()
        val returning = awaitingBlurAccess
        awaitingBlurAccess = false
        val access = FrostedBackdrop.hasAccess()
        // A system grant alone never enables blur without the in-app confirmation.
        if (returning || !access) FrostedBackdrop.setOptIn(this, returning && access)
        updateBlurStatus()
        val granted = AgendaWidget.allowed(this)
        action.setText(when {
            granted -> R.string.pin
            goToSettings() -> R.string.settings
            else -> R.string.grant
        })
        val pinned = AppWidgetManager.getInstance(this)
            .getAppWidgetIds(ComponentName(this, AgendaWidget::class.java)).isNotEmpty()
        refresh.visibility = if (granted && pinned) View.VISIBLE else View.GONE
        if (pinned || returning) AgendaWidget.refresh(this)
    }
}
