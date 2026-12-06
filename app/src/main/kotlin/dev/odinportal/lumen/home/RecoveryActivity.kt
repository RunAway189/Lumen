package dev.odinportal.lumen.home

import android.app.Activity
import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.graphics.drawable.StateListDrawable
import android.os.Bundle
import android.provider.Settings
import android.util.TypedValue
import android.view.Gravity
import android.view.KeyEvent
import android.view.View
import android.view.ViewGroup
import android.widget.Button
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import dev.odinportal.lumen.core.recovery.CrashGuard
import java.io.File
import kotlin.math.max
import kotlin.math.roundToInt

/**
 * Crash-loop recovery (ADR-0014): plain Views only. No Compose, no database, no images, no Shizuku,
 * so it keeps working when the code paths most likely to crash are broken.
 */
class RecoveryActivity : Activity() {
    private var pxPerSu = 1f
    private lateinit var status: TextView
    private lateinit var regular: Typeface
    private lateinit var semiBold: Typeface

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val bounds = windowManager.currentWindowMetrics.bounds
        pxPerSu = UI_SCALE * minOf(bounds.width(), bounds.height()) / CANVAS_HEIGHT_SU
        regular = resources.getFont(R.font.noto_sans_regular)
        semiBold = resources.getFont(R.font.noto_sans_semibold)
        setContentView(buildContent())
    }

    private fun su(value: Float): Int = max(1, (value * pxPerSu).roundToInt())

    private fun buildContent(): View {
        val column = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(su(110f), su(80f), su(110f), su(80f))
        }
        column.addView(text("Lumen keeps stopping", 40f, regular, 1f))
        column.addView(
            text(
                "Your games and the system launcher are untouched.",
                17f,
                regular,
                0.75f,
            ).also { it.setPadding(0, su(12f), 0, su(28f)) },
        )
        val first = actionButton("Open system launcher", ::openSystemLauncher)
        column.addView(first)
        column.addView(actionButton("Change default home app") { open(Intent(Settings.ACTION_HOME_SETTINGS)) })
        column.addView(actionButton("Reset Lumen settings", ::resetSettings))
        column.addView(actionButton("Try again", ::tryAgain))
        status = text("", 15f, regular, 0.6f).also { it.setPadding(0, su(18f), 0, 0) }
        column.addView(status)
        CrashGuard(this).lastCrashSummary()?.let { summary ->
            column.addView(text("Last crash", 15f, semiBold, 0.55f).also { it.setPadding(0, su(28f), 0, su(6f)) })
            column.addView(text(summary, 12f, regular, 0.6f))
        }

        val scroll = ScrollView(this).apply {
            isFillViewport = true
            background = GradientDrawable(
                GradientDrawable.Orientation.TL_BR,
                intArrayOf(Color.rgb(0x17, 0x24, 0x4A), Color.rgb(0x0C, 0x14, 0x2C), Color.rgb(0x05, 0x08, 0x0F)),
            )
            addView(column, ViewGroup.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))
        }
        first.post { first.requestFocus() }
        return scroll
    }

    private fun text(value: String, sizeSu: Float, typeface: Typeface, alpha: Float): TextView = TextView(this).apply {
        text = value
        this.typeface = typeface
        setTextSize(TypedValue.COMPLEX_UNIT_PX, sizeSu * pxPerSu * TEXT_MULTIPLIER)
        setTextColor(Color.argb((alpha * 255).roundToInt(), 255, 255, 255))
        includeFontPadding = false
    }

    private fun actionButton(label: String, onClick: () -> Unit): Button = Button(this).apply {
        text = label
        isAllCaps = false
        typeface = semiBold
        gravity = Gravity.CENTER_VERTICAL or Gravity.START
        setTextSize(TypedValue.COMPLEX_UNIT_PX, 21f * pxPerSu * TEXT_MULTIPLIER)
        setTextColor(Color.WHITE)
        stateListAnimator = null
        setPadding(su(26f), su(18f), su(24f), su(18f))
        background = rowBackground()
        isFocusable = true
        isFocusableInTouchMode = true
        setOnClickListener { onClick() }
        layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply {
            bottomMargin = su(8f)
        }
    }

    private fun rowBackground(): StateListDrawable {
        val glass = Color.argb((0.86f * 255).roundToInt(), 0x14, 0x18, 0x1F)
        fun shape(focused: Boolean) = GradientDrawable().apply {
            cornerRadius = su(16f).toFloat()
            setColor(glass)
            setStroke(su(2f), if (focused) Color.WHITE else Color.TRANSPARENT)
        }
        return StateListDrawable().apply {
            addState(intArrayOf(android.R.attr.state_focused), shape(focused = true))
            addState(intArrayOf(android.R.attr.state_pressed), shape(focused = true))
            addState(intArrayOf(), shape(focused = false))
        }
    }

    override fun dispatchKeyEvent(event: KeyEvent): Boolean {
        if (event.keyCode == KeyEvent.KEYCODE_BUTTON_A) {
            if (event.action == KeyEvent.ACTION_UP) currentFocus?.performClick()
            return true
        }
        return super.dispatchKeyEvent(event)
    }

    private fun openSystemLauncher() {
        val launcher3 = Intent(Intent.ACTION_MAIN)
            .addCategory(Intent.CATEGORY_HOME)
            .setPackage(LAUNCHER3_PACKAGE)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        if (launcher3.resolveActivity(packageManager) != null) {
            open(launcher3)
            return
        }
        val chooser = Intent.createChooser(
            Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_HOME),
            "Open launcher",
        )
        open(chooser)
    }

    private fun resetSettings() {
        val dataStoreDir = File(filesDir, "datastore")
        val dataStoreCleared = !dataStoreDir.exists() || dataStoreDir.deleteRecursively()
        val prefsCleared = deleteSharedPreferences(SharedPrefsShellPreferences.FILE_NAME)
        status.text = if (dataStoreCleared) {
            "Lumen settings were reset${if (prefsCleared) "" else " (controller preferences were already default)"}."
        } else {
            "Could not delete ${dataStoreDir.absolutePath}. Clear Lumen's storage in Android settings."
        }
    }

    private fun tryAgain() {
        CrashGuard(this).reset()
        startActivity(
            Intent(this, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK),
        )
        finish()
    }

    private fun open(intent: Intent) {
        try {
            startActivity(intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
        } catch (error: ActivityNotFoundException) {
            status.text = "Could not open that screen: ${error.message}"
        }
    }

    companion object {
        private const val LAUNCHER3_PACKAGE = "com.android.launcher3"
        private const val UI_SCALE = 1.25f
        private const val TEXT_MULTIPLIER = 1.15f
        private const val CANVAS_HEIGHT_SU = 1080f

        fun intent(context: Context): Intent =
            Intent(context, RecoveryActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK)
    }
}
