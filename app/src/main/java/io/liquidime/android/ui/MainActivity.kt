package io.liquidime.android.ui

import android.app.Activity
import android.content.Intent
import android.graphics.Color
import android.net.Uri
import android.os.Bundle
import android.os.PowerManager
import android.provider.Settings
import android.view.Gravity
import android.view.inputmethod.InputMethodManager
import android.widget.Button
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView

/**
 * LiquidIME v1.1 Launcher Activity:
 * - Live AGSL Liquid Lens Playground + 120Hz FPS HUD + Optical Preset Switcher.
 * - vivo / OriginOS Daily-Driver Readiness & Keep-Alive Checklist (IME enabled, default IME,
 *   battery optimization whitelist, and App Info shortcut for OriginOS background lock).
 */
class MainActivity : Activity() {

    private lateinit var statusText: TextView

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        val d = resources.displayMetrics.density
        val pad = (16 * d).toInt()

        val scroll = ScrollView(this)
        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(pad, (38 * d).toInt(), pad, pad)
        }

        val header = TextView(this).apply {
            text = "LiquidIME v1.1 • 主力级液态玻璃输入法"
            textSize = 20f
        }
        root.addView(header)

        val playground = LiquidLensPlaygroundView(this).apply {
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                (240 * d).toInt()
            ).apply {
                topMargin = (10 * d).toInt()
                bottomMargin = (10 * d).toInt()
            }
        }
        root.addView(playground)

        val row1 = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        val toggleThemeBtn = Button(this).apply {
            text = "明/暗背景"
            setOnClickListener { playground.toggleBackdropMode() }
        }
        val presetBtn = Button(this).apply {
            text = "切换光学预设"
            setOnClickListener { text = playground.cycleOpticalProfile() }
        }
        row1.addView(toggleThemeBtn)
        row1.addView(presetBtn)
        root.addView(row1)

        // vivo / OriginOS readiness & anti-kill card
        statusText = TextView(this).apply {
            textSize = 13f
            setBackgroundColor(Color.argb(22, 100, 140, 220))
            setPadding((12 * d).toInt(), (10 * d).toInt(), (12 * d).toInt(), (10 * d).toInt())
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            ).apply {
                topMargin = (8 * d).toInt()
                bottomMargin = (8 * d).toInt()
            }
        }
        root.addView(statusText)

        val row2 = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        val enableImeBtn = Button(this).apply {
            text = "1. 启用输入法"
            setOnClickListener { startActivity(Intent(Settings.ACTION_INPUT_METHOD_SETTINGS)) }
        }
        val switchImeBtn = Button(this).apply {
            text = "2. 切换默认"
            setOnClickListener {
                getSystemService(InputMethodManager::class.java)?.showInputMethodPicker()
            }
        }
        row2.addView(enableImeBtn)
        row2.addView(switchImeBtn)
        root.addView(row2)

        val row3 = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        val batteryBtn = Button(this).apply {
            text = "3. 防杀后台(电池)"
            setOnClickListener {
                startActivity(Intent(Settings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS))
            }
        }
        val appInfoBtn = Button(this).apply {
            text = "4. OriginOS详情"
            setOnClickListener {
                val intent = Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS).apply {
                    data = Uri.parse("package:$packageName")
                }
                startActivity(intent)
            }
        }
        row3.addView(batteryBtn)
        row3.addView(appInfoBtn)
        root.addView(row3)

        val testInput = EditText(this).apply {
            hint = "点击测试长句连打（如 jintianxiawuwomenyiqiquchifan）、候选翻页（⌄）、退格左滑清空、空格滑行光标..."
            minLines = 3
            gravity = Gravity.TOP or Gravity.START
            setBackgroundColor(Color.argb(24, 128, 128, 128))
            setPadding((12 * d).toInt(), (12 * d).toInt(), (12 * d).toInt(), (12 * d).toInt())
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            ).apply {
                topMargin = (10 * d).toInt()
            }
        }
        root.addView(testInput)

        scroll.addView(root)
        setContentView(scroll)
    }

    override fun onResume() {
        super.onResume()
        refreshOriginOsChecklist()
    }

    private fun refreshOriginOsChecklist() {
        val imm = getSystemService(InputMethodManager::class.java)
        val isEnabled = imm?.enabledInputMethodList?.any { it.packageName == packageName } == true
        val defaultIme = Settings.Secure.getString(contentResolver, Settings.Secure.DEFAULT_INPUT_METHOD) ?: ""
        val isDefault = defaultIme.startsWith("$packageName/")
        val pm = getSystemService(PowerManager::class.java)
        val ignoringBattery = pm?.isIgnoringBatteryOptimizations(packageName) == true

        statusText.text = buildString {
            appendLine("vivo / OriginOS 主力自检：")
            appendLine("• 输入法已启用：${if (isEnabled) "✅ 是" else "⚠️ 否（点下方 1）"}")
            appendLine("• 已设为默认：${if (isDefault) "✅ 是" else "⚠️ 否（点下方 2）"}")
            appendLine("• 电池白名单：${if (ignoringBattery) "✅ 已忽略优化" else "⚠️ 建议设为「无限制」防杀后台（点下方 3）"}")
            append("• 提示：OriginOS 建议在「i管家 → 耗电管理」开启允许后台高耗电，并在多任务界面下拉锁定。")
        }
    }
}
