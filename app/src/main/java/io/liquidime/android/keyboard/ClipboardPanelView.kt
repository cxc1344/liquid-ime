package io.liquidime.android.keyboard

import android.content.Context
import android.content.res.Configuration
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.text.TextUtils
import android.view.Gravity
import android.view.View
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import io.liquidime.android.engine.ClipboardStore
import io.liquidime.android.shader.LiquidGlassPrefs
import kotlin.math.roundToInt

/**
 * WeType-inspired Clipboard History & Quick Phrases Drawer (1000329867.jpg).
 * - Segmented pill switcher: `剪贴板` | `常用语`
 * - Tap any glass card to insert immediately; tap `✕` to remove; tap `+ 存常用` to pin top clipboard item.
 */
class ClipboardPanelView(
    context: Context,
    private val store: ClipboardStore
) : LinearLayout(context) {

    interface Listener {
        fun onClipboardInsert(text: String)
        fun onClipboardClose()
    }

    var listener: Listener? = null

    private val density = resources.displayMetrics.density
    private var showPhrasesTab = false

    private val tabClipBtn = TextView(context)
    private val tabPhraseBtn = TextView(context)
    private val actionBtn = TextView(context)
    private val backBtn = TextView(context)
    private val listContainer = LinearLayout(context).apply {
        orientation = VERTICAL
        setPadding((12 * density).toInt(), (4 * density).toInt(), (12 * density).toInt(), (10 * density).toInt())
    }
    private val scrollView = ScrollView(context).apply {
        isVerticalScrollBarEnabled = false
        addView(listContainer, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT))
    }

    private val isDarkTheme: Boolean
        get() = (resources.configuration.uiMode and Configuration.UI_MODE_NIGHT_MASK) ==
            Configuration.UI_MODE_NIGHT_YES

    init {
        orientation = VERTICAL
        buildHeader()
        addView(scrollView, LayoutParams(LayoutParams.MATCH_PARENT, 0, 1f))
        refreshGlassPreferences()
    }

    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
        val h = (LiquidGlassPrefs.getKeyboardHeightDp(context) * density).toInt()
        super.onMeasure(
            widthMeasureSpec,
            MeasureSpec.makeMeasureSpec(h, MeasureSpec.EXACTLY)
        )
    }

    fun openTab(phrases: Boolean) {
        showPhrasesTab = phrases
        refreshContent()
    }

    fun refreshGlassPreferences() {
        val tint = LiquidGlassPrefs.getTint(context)
        val bgColor = if (isDarkTheme) {
            Color.argb((46 + tint * 124).roundToInt().coerceIn(40, 185), 14, 18, 28)
        } else {
            Color.argb((64 + tint * 130).roundToInt().coerceIn(55, 205), 232, 238, 248)
        }
        setBackgroundColor(bgColor)
        refreshContent()
    }

    private fun buildHeader() {
        val header = LinearLayout(context).apply {
            orientation = HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding((12 * density).toInt(), (6 * density).toInt(), (12 * density).toInt(), (6 * density).toInt())
        }

        backBtn.apply {
            text = "⌃"
            textSize = 17f
            gravity = Gravity.CENTER
            setOnClickListener { listener?.onClipboardClose() }
        }
        header.addView(backBtn, LayoutParams((34 * density).toInt(), (30 * density).toInt()))

        val spacerL = View(context)
        header.addView(spacerL, LayoutParams(0, 1, 1f))

        val pillGroup = LinearLayout(context).apply {
            orientation = HORIZONTAL
            gravity = Gravity.CENTER
            setPadding((3 * density).toInt(), (3 * density).toInt(), (3 * density).toInt(), (3 * density).toInt())
        }
        tabClipBtn.apply {
            text = "剪贴板"
            textSize = 13f
            typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)
            gravity = Gravity.CENTER
            setPadding((14 * density).toInt(), (5 * density).toInt(), (14 * density).toInt(), (5 * density).toInt())
            setOnClickListener {
                showPhrasesTab = false
                refreshContent()
            }
        }
        tabPhraseBtn.apply {
            text = "常用语"
            textSize = 13f
            typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)
            gravity = Gravity.CENTER
            setPadding((14 * density).toInt(), (5 * density).toInt(), (14 * density).toInt(), (5 * density).toInt())
            setOnClickListener {
                showPhrasesTab = true
                refreshContent()
            }
        }
        pillGroup.addView(tabClipBtn)
        pillGroup.addView(tabPhraseBtn)
        header.addView(pillGroup)

        val spacerR = View(context)
        header.addView(spacerR, LayoutParams(0, 1, 1f))

        actionBtn.apply {
            textSize = 12f
            typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)
            gravity = Gravity.CENTER
            setPadding((10 * density).toInt(), (5 * density).toInt(), (10 * density).toInt(), (5 * density).toInt())
            setOnClickListener {
                if (showPhrasesTab) {
                    val latest = store.getClipboardItems().firstOrNull()
                    if (!latest.isNullOrEmpty()) {
                        store.addPhrase(latest)
                        refreshContent()
                    }
                } else {
                    store.clearClipboardHistory()
                    refreshContent()
                }
            }
        }
        header.addView(actionBtn, LayoutParams(LayoutParams.WRAP_CONTENT, (30 * density).toInt()))
        addView(header, LayoutParams(LayoutParams.MATCH_PARENT, (42 * density).toInt()))
    }

    fun refreshContent() {
        val textPrimary = if (isDarkTheme) Color.argb(245, 244, 248, 255) else Color.argb(240, 20, 26, 38)
        val textMuted = if (isDarkTheme) Color.argb(165, 195, 208, 228) else Color.argb(165, 72, 84, 108)
        val cardFill = if (isDarkTheme) Color.argb(72, 255, 255, 255) else Color.argb(165, 255, 255, 255)
        val cardStroke = if (isDarkTheme) Color.argb(64, 255, 255, 255) else Color.argb(140, 255, 255, 255)
        val activePill = if (isDarkTheme) Color.argb(95, 255, 255, 255) else Color.argb(215, 255, 255, 255)

        backBtn.setTextColor(textPrimary)
        backBtn.background = makeGlassPill(cardFill, cardStroke, 15f * density)

        tabClipBtn.setTextColor(if (!showPhrasesTab) textPrimary else textMuted)
        tabClipBtn.background = if (!showPhrasesTab) makeGlassPill(activePill, cardStroke, 14f * density) else null
        tabPhraseBtn.setTextColor(if (showPhrasesTab) textPrimary else textMuted)
        tabPhraseBtn.background = if (showPhrasesTab) makeGlassPill(activePill, cardStroke, 14f * density) else null

        actionBtn.text = if (showPhrasesTab) "+ 存剪贴" else "清空"
        actionBtn.setTextColor(if (isDarkTheme) Color.argb(220, 125, 200, 255) else Color.argb(230, 24, 102, 224))
        actionBtn.background = makeGlassPill(cardFill, cardStroke, 14f * density)

        listContainer.removeAllViews()
        val items = if (showPhrasesTab) store.getPhrases() else store.getClipboardItems()

        if (items.isEmpty()) {
            val emptyTv = TextView(context).apply {
                text = if (showPhrasesTab) "暂无常用语 · 复制文本后点右上角「+ 存剪贴」" else "剪贴板为空 · 复制任意文本后自动离线收录"
                textSize = 13f
                setTextColor(textMuted)
                gravity = Gravity.CENTER
                setPadding(0, (48 * density).toInt(), 0, 0)
            }
            listContainer.addView(emptyTv)
            return
        }

        items.forEachIndexed { idx, content ->
            val row = LinearLayout(context).apply {
                orientation = HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
                background = makeGlassPill(cardFill, cardStroke, 12f * density)
                setPadding((14 * density).toInt(), (10 * density).toInt(), (8 * density).toInt(), (10 * density).toInt())
                setOnClickListener {
                    listener?.onClipboardInsert(content)
                }
            }
            val tv = TextView(context).apply {
                text = content.replace('\n', ' ')
                textSize = 14f
                maxLines = 2
                ellipsize = TextUtils.TruncateAt.END
                setTextColor(textPrimary)
            }
            row.addView(tv, LayoutParams(0, LayoutParams.WRAP_CONTENT, 1f))

            val delBtn = TextView(context).apply {
                text = "✕"
                textSize = 13f
                gravity = Gravity.CENTER
                setTextColor(textMuted)
                setOnClickListener {
                    if (showPhrasesTab) store.removePhrase(idx) else store.removeClipboardItem(idx)
                    refreshContent()
                }
            }
            row.addView(delBtn, LayoutParams((32 * density).toInt(), (32 * density).toInt()))

            val lp = LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT).apply {
                bottomMargin = (7 * density).toInt()
            }
            listContainer.addView(row, lp)
        }
    }

    private fun makeGlassPill(fill: Int, stroke: Int, radiusPx: Float): GradientDrawable {
        return GradientDrawable().apply {
            shape = GradientDrawable.RECTANGLE
            cornerRadius = radiusPx
            setColor(fill)
            setStroke((0.8f * density).toInt().coerceAtLeast(1), stroke)
        }
    }
}
