package io.liquidime.android.ui

import android.app.Activity
import android.content.Intent
import android.content.res.Configuration
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.net.Uri
import android.os.Bundle
import android.os.PowerManager
import android.provider.Settings
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.view.inputmethod.InputMethodManager
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.SeekBar
import android.widget.TextView
import io.liquidime.android.shader.LiquidGlassPrefs
import io.liquidime.android.shader.OpticalProfile

/**
 * Taste-Engine v5.1 (`liquid-glass-ios27`) MainActivity:
 * - Architectural hairline backdrop so transparent Liquid Glass cards & keyboard genuinely
 *   reveal crisp content underneath.
 * - Floating iOS 27 glass capsules with directional specular rims & spring press feedback.
 * - Live Clear <-> Default <-> Tinted transparency slider synced with the IME keyboard.
 * - vivo / OriginOS readiness & anti-kill status pills.
 */
class MainActivity : Activity() {

    private lateinit var statusEnablePill: TextView
    private lateinit var statusDefaultPill: TextView
    private lateinit var statusBatteryPill: TextView
    private lateinit var tintValueLabel: TextView
    private var isDark = true

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        isDark = (resources.configuration.uiMode and Configuration.UI_MODE_NIGHT_MASK) ==
            Configuration.UI_MODE_NIGHT_YES

        val d = resources.displayMetrics.density
        val pad = (16 * d).toInt()

        val rootFrame = FrameLayout(this)

        // Architectural crisp backdrop behind the entire app (so transparent keyboard shines through!)
        val backdrop = object : View(this) {
            private val bg = Paint()
            private val line = Paint(Paint.ANTI_ALIAS_FLAG).apply { strokeWidth = 0.8f * d }
            private val accent = Paint(Paint.ANTI_ALIAS_FLAG)
            override fun onDraw(canvas: Canvas) {
                bg.color = if (isDark) 0xFF070B12.toInt() else 0xFFEEF2F8.toInt()
                canvas.drawRect(0f, 0f, width.toFloat(), height.toFloat(), bg)

                // Crisp diagonal & coordinate grid lines
                line.color = if (isDark) 0x16FFFFFF else 0x140F172A
                val step = 28f * d
                var x = step
                while (x < width) {
                    canvas.drawLine(x, 0f, x, height.toFloat(), line)
                    x += step
                }
                var y = step
                while (y < height) {
                    canvas.drawLine(0f, y, width.toFloat(), y, line)
                    y += step
                }
                // Crisp geometric accent bands at lower third (visible directly behind transparent IME!)
                accent.color = if (isDark) 0x262563EB else 0x243B82F6
                canvas.drawRect(0f, height * 0.64f, width * 0.55f, height * 0.72f, accent)
                accent.color = if (isDark) 0x2410B981 else 0x20059669
                canvas.drawRect(width * 0.42f, height * 0.78f, width.toFloat(), height * 0.84f, accent)
            }
        }
        rootFrame.addView(backdrop, FrameLayout.LayoutParams(
            FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.MATCH_PARENT
        ))

        val scroll = ScrollView(this).apply { isVerticalScrollBarEnabled = false }
        val content = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(pad, (44 * d).toInt(), pad, (28 * d).toInt())
        }

        // Header bar
        val title = TextView(this).apply {
            text = "LiquidIME"
            textSize = 26f
            typeface = Typeface.create("sans-serif-medium", Typeface.BOLD)
            setTextColor(if (isDark) 0xFFF8FAFC.toInt() else 0xFF0F172A.toInt())
        }
        val subtitle = TextView(this).apply {
            text = "v1.4 · 真·液态玻璃离线输入法 · 87,680 词库"
            textSize = 12.5f
            typeface = Typeface.MONOSPACE
            setTextColor(if (isDark) 0x9994A3B8.toInt() else 0x99475569.toInt())
            setPadding(0, (2 * d).toInt(), 0, (12 * d).toInt())
        }
        content.addView(title)
        content.addView(subtitle)

        // Hero Set Piece: Live AGSL Liquid Lens Playground
        val playground = LiquidLensPlaygroundView(this).apply {
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                (215 * d).toInt()
            ).apply {
                bottomMargin = (12 * d).toInt()
            }
        }
        content.addView(playground)

        // Quick Optics Action Pills
        val opticsRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            ).apply { bottomMargin = (12 * d).toInt() }
        }
        val themePill = createGlassPill("切换明/暗底图", d) { playground.toggleBackdropMode() }
        val presetPill = createGlassPill(OpticalProfile.ALL[LiquidGlassPrefs.getProfileIndex(this)].name, d) { btn ->
            btn.text = playground.cycleOpticalProfile()
        }
        opticsRow.addView(themePill, LinearLayout.LayoutParams(0, (42 * d).toInt(), 1f).apply { rightMargin = (8 * d).toInt() })
        opticsRow.addView(presetPill, LinearLayout.LayoutParams(0, (42 * d).toInt(), 1.2f))
        content.addView(opticsRow)

        // iOS 27 Continuous Transparency Slider Card (Clear <-> Default <-> Tinted)
        val sliderCard = createGlassCard(d).apply {
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            ).apply { bottomMargin = (12 * d).toInt() }
        }
        val sliderHeader = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
        val sliderTitle = TextView(this).apply {
            text = "键盘玻璃通透度 (Clear ↔ Tinted)"
            textSize = 13.5f
            typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)
            setTextColor(if (isDark) 0xFFE2E8F0.toInt() else 0xFF1E293B.toInt())
        }
        tintValueLabel = TextView(this).apply {
            textSize = 12.5f
            typeface = Typeface.MONOSPACE
            gravity = Gravity.END
            setTextColor(if (isDark) 0xFF7DD3FC.toInt() else 0xFF0284C7.toInt())
        }
        sliderHeader.addView(sliderTitle, LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f))
        sliderHeader.addView(tintValueLabel, LinearLayout.LayoutParams(LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT))
        sliderCard.addView(sliderHeader)

        val currentTint = LiquidGlassPrefs.getTint(this)
        updateTintLabel(currentTint)
        val tintSeek = SeekBar(this).apply {
            max = 100
            progress = (currentTint * 100).toInt()
            setPadding(0, (8 * d).toInt(), 0, (2 * d).toInt())
            setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
                override fun onProgressChanged(sb: SeekBar?, p: Int, fromUser: Boolean) {
                    val t = p / 100f
                    LiquidGlassPrefs.setTint(this@MainActivity, t)
                    updateTintLabel(t)
                }
                override fun onStartTrackingTouch(sb: SeekBar?) = Unit
                override fun onStopTrackingTouch(sb: SeekBar?) = Unit
            })
        }
        sliderCard.addView(tintSeek)
        content.addView(sliderCard)

        // vivo / OriginOS Readiness & Keep-Alive Glass Card
        val vivoCard = createGlassCard(d).apply {
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            ).apply { bottomMargin = (12 * d).toInt() }
        }
        val vivoTitle = TextView(this).apply {
            text = "vivo / OriginOS 主力就绪状态"
            textSize = 14f
            typeface = Typeface.create("sans-serif-medium", Typeface.BOLD)
            setTextColor(if (isDark) 0xFFF1F5F9.toInt() else 0xFF0F172A.toInt())
            setPadding(0, 0, 0, (8 * d).toInt())
        }
        vivoCard.addView(vivoTitle)

        statusEnablePill = createStatusRow(d)
        statusDefaultPill = createStatusRow(d)
        statusBatteryPill = createStatusRow(d)
        vivoCard.addView(statusEnablePill)
        vivoCard.addView(statusDefaultPill)
        vivoCard.addView(statusBatteryPill)

        val actionRow1 = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            setPadding(0, (10 * d).toInt(), 0, (6 * d).toInt())
        }
        actionRow1.addView(createGlassPill("1. 启用输入法", d) {
            startActivity(Intent(Settings.ACTION_INPUT_METHOD_SETTINGS))
        }, LinearLayout.LayoutParams(0, (40 * d).toInt(), 1f).apply { rightMargin = (8 * d).toInt() })
        actionRow1.addView(createGlassPill("2. 切换默认", d) {
            getSystemService(InputMethodManager::class.java)?.showInputMethodPicker()
        }, LinearLayout.LayoutParams(0, (40 * d).toInt(), 1f))
        vivoCard.addView(actionRow1)

        val actionRow2 = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
        actionRow2.addView(createGlassPill("3. 电池无限制", d) {
            startActivity(Intent(Settings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS))
        }, LinearLayout.LayoutParams(0, (40 * d).toInt(), 1f).apply { rightMargin = (8 * d).toInt() })
        actionRow2.addView(createGlassPill("4. OriginOS 锁后台", d) {
            startActivity(Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS).apply {
                data = Uri.parse("package:$packageName")
            })
        }, LinearLayout.LayoutParams(0, (40 * d).toInt(), 1f))
        vivoCard.addView(actionRow2)
        content.addView(vivoCard)

        // Glass Test Input Card
        val testInput = EditText(this).apply {
            hint = "点此唤起透明液态玻璃键盘，测试长句连打与透底效果..."
            minLines = 3
            gravity = Gravity.TOP or Gravity.START
            setTextColor(if (isDark) 0xFFF8FAFC.toInt() else 0xFF0F172A.toInt())
            setHintTextColor(if (isDark) 0x8094A3B8.toInt() else 0x80475569.toInt())
            background = createGlassDrawable(20f * d, isDark)
            setPadding((14 * d).toInt(), (12 * d).toInt(), (14 * d).toInt(), (12 * d).toInt())
        }
        content.addView(testInput, LinearLayout.LayoutParams(
            LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT
        ))

        scroll.addView(content)
        rootFrame.addView(scroll, FrameLayout.LayoutParams(
            FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.MATCH_PARENT
        ))
        setContentView(rootFrame)
    }

    override fun onResume() {
        super.onResume()
        refreshOriginOsChecklist()
    }

    private fun updateTintLabel(t: Float) {
        val label = when {
            t < 0.25f -> "Clear · ${(t * 100).toInt()}%"
            t < 0.70f -> "Default · ${(t * 100).toInt()}%"
            else -> "Tinted · ${(t * 100).toInt()}%"
        }
        tintValueLabel.text = label
    }

    private fun refreshOriginOsChecklist() {
        val imm = getSystemService(InputMethodManager::class.java)
        val isEnabled = imm?.enabledInputMethodList?.any { it.packageName == packageName } == true
        val defaultIme = Settings.Secure.getString(contentResolver, Settings.Secure.DEFAULT_INPUT_METHOD) ?: ""
        val isDefault = defaultIme.startsWith("$packageName/")
        val pm = getSystemService(PowerManager::class.java)
        val ignoringBattery = pm?.isIgnoringBatteryOptimizations(packageName) == true

        statusEnablePill.text = if (isEnabled) "● 已启用 LiquidIME 输入法" else "○ 未启用（请点击步骤 1）"
        statusEnablePill.setTextColor(if (isEnabled) 0xFF34D399.toInt() else 0xFFFBBF24.toInt())

        statusDefaultPill.text = if (isDefault) "● 已设为系统默认输入法" else "○ 未设为默认（请点击步骤 2）"
        statusDefaultPill.setTextColor(if (isDefault) 0xFF34D399.toInt() else 0xFFFBBF24.toInt())

        statusBatteryPill.text = if (ignoringBattery) "● 电池优化已放行（防杀后台）" else "○ 建议开启「无限制」防 OriginOS 杀后台"
        statusBatteryPill.setTextColor(if (ignoringBattery) 0xFF34D399.toInt() else 0xFFFBBF24.toInt())
    }

    private fun createStatusRow(d: Float): TextView = TextView(this).apply {
        textSize = 12.5f
        setPadding(0, (2 * d).toInt(), 0, (2 * d).toInt())
    }

    private fun createGlassCard(d: Float): LinearLayout = LinearLayout(this).apply {
        orientation = LinearLayout.VERTICAL
        background = createGlassDrawable(22f * d, isDark)
        setPadding((14 * d).toInt(), (12 * d).toInt(), (14 * d).toInt(), (12 * d).toInt())
    }

    private fun createGlassPill(label: String, d: Float, onClick: (TextView) -> Unit): TextView {
        return TextView(this).apply {
            text = label
            textSize = 13f
            typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)
            gravity = Gravity.CENTER
            setTextColor(if (isDark) 0xFFF1F5F9.toInt() else 0xFF0F172A.toInt())
            background = createGlassDrawable(999f * d, isDark)
            setOnTouchListener { v, ev ->
                when (ev.actionMasked) {
                    MotionEvent.ACTION_DOWN -> v.animate().scaleX(0.95f).scaleY(0.95f).setDuration(90).start()
                    MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> v.animate().scaleX(1f).scaleY(1f).setDuration(140).start()
                }
                false
            }
            setOnClickListener { onClick(this) }
        }
    }

    private fun createGlassDrawable(radiusPx: Float, dark: Boolean): GradientDrawable {
        return GradientDrawable(
            GradientDrawable.Orientation.TL_BR,
            if (dark) intArrayOf(0x38FFFFFF, 0x18FFFFFF) else intArrayOf(0xAAFFFFFF.toInt(), 0x77FFFFFF)
        ).apply {
            cornerRadius = radiusPx
            setStroke(2, if (dark) 0x44FFFFFF else 0x88FFFFFF.toInt())
        }
    }
}
