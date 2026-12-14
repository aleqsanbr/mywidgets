package io.github.aleqsanbr.mywidgets

import android.Manifest
import android.app.Activity
import android.appwidget.AppWidgetManager
import android.content.ActivityNotFoundException
import android.content.ComponentName
import android.content.ContentResolver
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
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.SeekBar
import android.widget.TextView
import android.widget.Toast
import java.util.concurrent.Executors
import kotlin.math.roundToInt

class MainActivity : Activity() {
    private companion object {
        const val PICK_WALLPAPER = 21
        // Keep writes and reads ordered even across configuration changes.
        val images = Executors.newSingleThreadExecutor()
    }

    private val prefs by lazy { getSharedPreferences(Lucent.PREFS, MODE_PRIVATE) }
    private val dark by lazy {
        resources.configuration.uiMode and Configuration.UI_MODE_NIGHT_MASK == Configuration.UI_MODE_NIGHT_YES
    }
    private val ink by lazy { if (dark) 0xfff1f1f1.toInt() else 0xff1a1b1d.toInt() }
    private val paper by lazy { if (dark) 0xff111113.toInt() else 0xfff5f5f5.toInt() }
    private val muted by lazy { if (dark) 0xff242427.toInt() else 0xffe6e6e8.toInt() }
    private lateinit var preview: View
    private lateinit var opacity: TextView
    private lateinit var action: Button
    private lateinit var refresh: Button
    private lateinit var wallpaper: ImageView
    private lateinit var chooseImage: Button
    private lateinit var alignImage: Button
    private lateinit var clearImage: Button
    private lateinit var imageHint: TextView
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
        wallpaper = ImageView(this).apply {
            scaleType = ImageView.ScaleType.CENTER_CROP
            importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO
        }
        sample.addView(wallpaper, FrameLayout.LayoutParams(-1, -1))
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
        val slider = SeekBar(this).apply {
            min = 35
            max = 95
            progress = prefs.getInt("opacity", Lucent.DEFAULT_OPACITY)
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
        addBackdropControls(page)
        page.place(label(R.string.permission_info, 14f).apply { alpha = 0.72f }, 18)
        action = button(R.string.grant, true) { primaryAction() }
        page.place(action, 16, 54)
        refresh = button(R.string.refresh) {
            AgendaWidget.refresh(this) { success ->
                if (!isDestroyed) toast(if (success) R.string.refreshed else R.string.error)
            }
        }
        page.place(refresh, 8, 48)
        updatePreview()
    }

    private fun addBackdropControls(page: LinearLayout) {
        val heading = LinearLayout(this).apply { gravity = Gravity.CENTER_VERTICAL }
        heading.addView(label(R.string.blur_title, 18f), LinearLayout.LayoutParams(0, -2, 1f))
        clearImage = button(R.string.blur_clear) {
            loadBackdrop { FrostedBackdrop.clear(applicationContext) }
        }.apply {
            background = null
            textSize = 14f
            visibility = View.GONE
        }
        heading.addView(clearImage, LinearLayout.LayoutParams(-2, dp(48)))
        page.place(heading, 8)
        imageHint = label(R.string.blur_intro, 14f).apply { alpha = 0.72f }
        page.place(imageHint, 4)
        val buttons = LinearLayout(this)
        chooseImage = button(R.string.blur_pick) { pickImage() }
        alignImage = button(R.string.blur_align) {
            loadBackdrop(R.string.blur_align_hint) { FrostedBackdrop.recalibrate(applicationContext) }
        }.apply { visibility = View.GONE }
        buttons.addView(chooseImage, LinearLayout.LayoutParams(0, dp(48), 1f))
        buttons.addView(alignImage, LinearLayout.LayoutParams(0, dp(48), 1.25f).apply {
            marginStart = dp(6)
        })
        page.place(buttons, 12)
        loadBackdrop()
    }

    @Suppress("DEPRECATION")
    private fun pickImage() {
        val request = Intent(Intent.ACTION_OPEN_DOCUMENT)
            .addCategory(Intent.CATEGORY_OPENABLE)
            .setType("image/*")
        try {
            startActivityForResult(request, PICK_WALLPAPER)
        } catch (_: ActivityNotFoundException) {
            toast(R.string.blur_unavailable)
        }
    }

    @Suppress("DEPRECATION", "OVERRIDE_DEPRECATION")
    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        super.onActivityResult(requestCode, resultCode, data)
        if (requestCode != PICK_WALLPAPER || resultCode != RESULT_OK) return
        val uri = data?.data
        if (uri == null || uri.scheme != ContentResolver.SCHEME_CONTENT) {
            toast(R.string.blur_error)
            return
        }
        loadBackdrop(R.string.blur_align_hint) {
            // Only the processed sample is retained. The picker grant is temporary.
            val bitmap = FrostedImage.prepare(this, uri)
            FrostedBackdrop.install(applicationContext, bitmap)
        }
    }

    private fun loadBackdrop(successHint: Int? = null, change: (() -> Unit)? = null) {
        val app = applicationContext
        val controls = listOf(chooseImage, alignImage, clearImage)
        controls.forEach { it.isEnabled = false }
        if (change != null) chooseImage.setText(R.string.blur_loading)
        images.execute {
            val result = runCatching {
                if (change != null) {
                    change()
                    AgendaWidget.refresh(app)
                }
                if (FrostedBackdrop.enabled(app)) FrostedBackdrop.preview(app) else null
            }
            runOnUiThread {
                if (isFinishing || isDestroyed) return@runOnUiThread
                controls.forEach { it.isEnabled = true }
                result.onSuccess { wallpaper.setImageBitmap(it) }
                val active = FrostedBackdrop.enabled(app)
                clearImage.visibility = if (active) View.VISIBLE else View.GONE
                alignImage.visibility = clearImage.visibility
                chooseImage.setText(if (active) R.string.blur_replace else R.string.blur_pick)
                imageHint.setText(if (active) R.string.blur_guide else R.string.blur_intro)
                if (result.isFailure) toast(R.string.blur_error)
                else if (successHint != null) toast(successHint)
            }
        }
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
        opacity.text = getString(R.string.opacity_value, prefs.getInt("opacity", Lucent.DEFAULT_OPACITY))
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
        val granted = AgendaWidget.allowed(this)
        action.setText(when {
            granted -> R.string.pin
            goToSettings() -> R.string.settings
            else -> R.string.grant
        })
        val pinned = AppWidgetManager.getInstance(this)
            .getAppWidgetIds(ComponentName(this, AgendaWidget::class.java)).isNotEmpty()
        refresh.visibility = if (granted && pinned) View.VISIBLE else View.GONE
        if (pinned) AgendaWidget.refresh(this)
    }
}
