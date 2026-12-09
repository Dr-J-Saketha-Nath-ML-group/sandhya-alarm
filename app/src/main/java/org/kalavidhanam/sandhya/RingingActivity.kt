package org.kalavidhanam.sandhya

import android.app.Activity
import android.content.Intent
import android.graphics.Color
import android.graphics.Typeface
import android.os.Build
import android.os.Bundle
import android.util.TypedValue
import android.view.Gravity
import android.view.ViewGroup.LayoutParams.MATCH_PARENT
import android.view.ViewGroup.LayoutParams.WRAP_CONTENT
import android.view.WindowManager
import android.widget.Button
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import java.lang.ref.WeakReference

/** Full-screen page shown while an alarm rings: event name as the title, then the shloka. */
class RingingActivity : Activity() {
    companion object {
        private var current: WeakReference<RingingActivity>? = null
        fun finishCurrent() {
            current?.get()?.finish()
            current = null
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O_MR1) {
            setShowWhenLocked(true)
            setTurnScreenOn(true)
        } else {
            @Suppress("DEPRECATION")
            window.addFlags(WindowManager.LayoutParams.FLAG_SHOW_WHEN_LOCKED or WindowManager.LayoutParams.FLAG_TURN_SCREEN_ON)
        }
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        current = WeakReference(this)
        render(intent)
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        render(intent)
    }

    override fun onDestroy() {
        if (current?.get() === this) current = null
        super.onDestroy()
    }

    private fun sp(v: Float) = TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_SP, v, resources.displayMetrics)
    private fun dp(v: Int) = (v * resources.displayMetrics.density).toInt()

    private fun text(s: String, size: Float, color: Int, bold: Boolean = false) = TextView(this).apply {
        text = s
        setTextSize(TypedValue.COMPLEX_UNIT_SP, size)
        setTextColor(color)
        gravity = Gravity.CENTER_HORIZONTAL
        if (bold) setTypeface(typeface, Typeface.BOLD)
        setLineSpacing(0f, 1.25f)
        layoutParams = LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT).apply { topMargin = dp(14) }
    }

    private fun render(intent: Intent) {
        val event = SandhyaEvent.byKey(intent.getStringExtra(Scheduler.EXTRA_EVENT)) ?: run { finish(); return }
        val time = intent.getLongExtra(Scheduler.EXTRA_TIME, System.currentTimeMillis())
        val shloka = Shlokas.get(this, event.key)

        val gold = Color.rgb(0xF6, 0xC3, 0x5B)
        val cream = Color.rgb(0xFF, 0xF4, 0xE0)
        val muted = Color.rgb(0xC9, 0xB8, 0x9C)

        val column = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(24), dp(32), dp(24), dp(24))
            gravity = Gravity.CENTER_HORIZONTAL
        }
        val lang = Prefs(this).lang
        column.addView(text(event.title(lang), 30f, gold, bold = true))
        val subtitle = if (lang == AppLang.EN) AlarmService.timeText(time) else "${event.titleEn} · ${AlarmService.timeText(time)}"
        column.addView(text(subtitle, 16f, muted))
        if (shloka != null) {
            column.addView(text(shloka.text(lang), 25f, cream).apply {
                (layoutParams as LinearLayout.LayoutParams).topMargin = dp(36)
            })
            column.addView(text(shloka.source, 14f, gold))
            column.addView(text(shloka.meaning(lang), 17f, muted).apply { gravity = Gravity.START })
        }

        val scroll = ScrollView(this).apply {
            addView(column)
            layoutParams = LinearLayout.LayoutParams(MATCH_PARENT, 0, 1f)
        }
        val stop = Button(this).apply {
            text = Prefs(this@RingingActivity).lang.stop
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 22f)
            layoutParams = LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT).apply {
                setMargins(dp(24), dp(8), dp(24), dp(24))
            }
            minHeight = sp(64f).toInt()
            setOnClickListener {
                startService(Intent(this@RingingActivity, AlarmService::class.java).setAction(AlarmService.ACTION_STOP))
                finish()
            }
        }
        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundColor(Color.rgb(0x1E, 0x13, 0x0A))
            addView(scroll)
            addView(stop)
        }
        ViewCompat.setOnApplyWindowInsetsListener(root) { v, insets ->
            val bars = insets.getInsets(WindowInsetsCompat.Type.systemBars())
            v.setPadding(bars.left, bars.top, bars.right, bars.bottom)
            insets
        }
        setContentView(root)
    }
}
