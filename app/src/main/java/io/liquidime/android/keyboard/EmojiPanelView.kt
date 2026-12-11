package io.liquidime.android.keyboard

import android.content.Context
import android.content.res.Configuration
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.Typeface
import android.view.MotionEvent
import android.view.View
import io.liquidime.android.shader.LiquidGlassPrefs
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.roundToInt

/**
 * WeType-inspired 8-column Native Emoji Panel (100% offline, zero dependencies).
 * Matches 1000329869.jpg: category header, scrollable 8-column emoji grid, bottom bar with
 * accent Back pill (`←`), category tabs, and Backspace (`⌫`).
 */
class EmojiPanelView(context: Context) : View(context) {

    interface Listener {
        fun onEmojiSelected(emoji: String)
        fun onEmojiBackspace()
        fun onEmojiClose()
    }

    var listener: Listener? = null

    private val density = resources.displayMetrics.density
    private val prefs = context.getSharedPreferences("liquid_ime_recent_emoji", Context.MODE_PRIVATE)

    private var activeCategory = 0
    private var scrollYOffset = 0f
    private var maxScrollY = 0f
    private var downX = 0f
    private var downY = 0f
    private var lastMoveY = 0f
    private var isDragging = false

    private val recentEmojis = ArrayList<String>(32)

    private val bgPaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val bottomBarPaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val backPillPaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val activeTabPaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val headerPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)
        textSize = 12f * density
    }
    private val emojiPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        textAlign = Paint.Align.CENTER
        textSize = 24f * density
    }
    private val tabTextPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        textAlign = Paint.Align.CENTER
        textSize = 15f * density
        typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)
    }
    private val backTextPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        textAlign = Paint.Align.CENTER
        textSize = 18f * density
        typeface = Typeface.create("sans-serif-medium", Typeface.BOLD)
        color = Color.WHITE
    }
    private val rectF = RectF()

    private val headerH = 26f * density
    private val bottomBarH = 44f * density
    private val cols = 8
    private val rowH = 42f * density

    private val isDarkTheme: Boolean
        get() = (resources.configuration.uiMode and Configuration.UI_MODE_NIGHT_MASK) ==
            Configuration.UI_MODE_NIGHT_YES

    init {
        setWillNotDraw(false)
        loadRecentEmojis()
        applyThemeColors()
    }

    fun refreshGlassPreferences() {
        applyThemeColors()
        invalidate()
    }

    private fun applyThemeColors() {
        val tint = LiquidGlassPrefs.getTint(context)
        if (isDarkTheme) {
            val bgAlpha = (46 + tint * 124).roundToInt().coerceIn(40, 185)
            bgPaint.color = Color.argb(bgAlpha, 14, 18, 28)
            bottomBarPaint.color = Color.argb((bgAlpha + 24).coerceAtMost(215), 18, 22, 34)
            backPillPaint.color = Color.argb(215, 38, 124, 255)
            activeTabPaint.color = Color.argb(72, 255, 255, 255)
            headerPaint.color = Color.argb(175, 200, 212, 232)
            tabTextPaint.color = Color.argb(220, 228, 236, 248)
        } else {
            val bgAlpha = (64 + tint * 130).roundToInt().coerceIn(55, 205)
            bgPaint.color = Color.argb(bgAlpha, 232, 238, 248)
            bottomBarPaint.color = Color.argb((bgAlpha + 22).coerceAtMost(225), 220, 228, 242)
            backPillPaint.color = Color.argb(225, 28, 114, 245)
            activeTabPaint.color = Color.argb(120, 255, 255, 255)
            headerPaint.color = Color.argb(175, 58, 70, 92)
            tabTextPaint.color = Color.argb(225, 32, 42, 60)
        }
    }

    private fun currentList(): List<String> {
        return if (activeCategory == 0) recentEmojis else CATEGORY_EMOJIS[activeCategory]
    }

    private fun recomputeScrollBounds() {
        val list = currentList()
        val rows = (list.size + cols - 1) / cols
        val contentH = rows * rowH + 10f * density
        val viewportH = (height - headerH - bottomBarH).coerceAtLeast(1f)
        maxScrollY = max(0f, contentH - viewportH)
        scrollYOffset = scrollYOffset.coerceIn(0f, maxScrollY)
    }

    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
        val h = (LiquidGlassPrefs.getKeyboardHeightDp(context) * density).toInt()
        setMeasuredDimension(MeasureSpec.getSize(widthMeasureSpec), h)
    }

    override fun onSizeChanged(w: Int, h: Int, oldw: Int, oldh: Int) {
        super.onSizeChanged(w, h, oldw, oldh)
        recomputeScrollBounds()
    }

    override fun onDraw(canvas: Canvas) {
        if (width <= 0 || height <= 0) return
        canvas.drawRect(0f, 0f, width.toFloat(), height.toFloat(), bgPaint)

        // Category label
        canvas.drawText(CATEGORY_NAMES[activeCategory], 14f * density, 18f * density, headerPaint)

        // Scrollable 8-column emoji grid
        val gridTop = headerH
        val gridBottom = height - bottomBarH
        val cellW = width.toFloat() / cols
        val list = currentList()

        canvas.save()
        canvas.clipRect(0f, gridTop, width.toFloat(), gridBottom)
        val fm = emojiPaint.fontMetrics
        val textOffsetY = -(fm.ascent + fm.descent) * 0.5f
        for (i in list.indices) {
            val r = i / cols
            val c = i % cols
            val cy = gridTop + r * rowH + rowH * 0.5f - scrollYOffset
            if (cy + rowH < gridTop || cy - rowH > gridBottom) continue
            val cx = c * cellW + cellW * 0.5f
            canvas.drawText(list[i], cx, cy + textOffsetY, emojiPaint)
        }
        canvas.restore()

        // Bottom bar: [ ← ] [ 🕒 ] [ 😀 ] [ 👋 ] [ ❤️ ] [ 🎉 ] [ ✨ ] [ ⌫ ]
        val barTop = height - bottomBarH
        canvas.drawRect(0f, barTop, width.toFloat(), height.toFloat(), bottomBarPaint)

        val totalSlots = CATEGORY_ICONS.size + 2 // back + 6 tabs + backspace
        val slotW = width.toFloat() / totalSlots
        val pad = 4f * density
        val radius = 10f * density
        val tabFm = tabTextPaint.fontMetrics
        val tabCy = barTop + bottomBarH * 0.5f - (tabFm.ascent + tabFm.descent) * 0.5f

        // Slot 0: Back pill
        rectF.set(pad + 4f * density, barTop + pad + 2f * density, slotW - pad, height - pad - 2f * density)
        canvas.drawRoundRect(rectF, radius, radius, backPillPaint)
        val bFm = backTextPaint.fontMetrics
        val bCy = rectF.centerY() - (bFm.ascent + bFm.descent) * 0.5f
        canvas.drawText("←", rectF.centerX(), bCy, backTextPaint)

        // Slots 1..6: Category tabs
        for (i in CATEGORY_ICONS.indices) {
            val left = (i + 1) * slotW
            if (i == activeCategory) {
                rectF.set(left + pad, barTop + pad + 2f * density, left + slotW - pad, height - pad - 2f * density)
                canvas.drawRoundRect(rectF, radius, radius, activeTabPaint)
            }
            canvas.drawText(CATEGORY_ICONS[i], left + slotW * 0.5f, tabCy, tabTextPaint)
        }

        // Last slot: Backspace
        val bsLeft = (totalSlots - 1) * slotW
        canvas.drawText("⌫", bsLeft + slotW * 0.5f, tabCy, tabTextPaint)
    }

    override fun onTouchEvent(event: MotionEvent): Boolean {
        val barTop = height - bottomBarH
        when (event.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                downX = event.x
                downY = event.y
                lastMoveY = event.y
                isDragging = false
                return true
            }
            MotionEvent.ACTION_MOVE -> {
                if (downY < barTop && maxScrollY > 0f) {
                    val dy = event.y - lastMoveY
                    lastMoveY = event.y
                    if (!isDragging && abs(event.y - downY) > 8f * density) {
                        isDragging = true
                    }
                    if (isDragging) {
                        scrollYOffset = (scrollYOffset - dy).coerceIn(0f, maxScrollY)
                        invalidate()
                    }
                }
                return true
            }
            MotionEvent.ACTION_UP -> {
                if (isDragging) {
                    isDragging = false
                    return true
                }
                if (event.y >= barTop) {
                    val totalSlots = CATEGORY_ICONS.size + 2
                    val slot = ((event.x / width.coerceAtLeast(1)) * totalSlots).toInt().coerceIn(0, totalSlots - 1)
                    when {
                        slot == 0 -> listener?.onEmojiClose()
                        slot == totalSlots - 1 -> listener?.onEmojiBackspace()
                        else -> {
                            activeCategory = slot - 1
                            scrollYOffset = 0f
                            recomputeScrollBounds()
                            invalidate()
                        }
                    }
                    return true
                }
                if (event.y >= headerH) {
                    val cellW = width.toFloat() / cols
                    val c = (event.x / cellW).toInt().coerceIn(0, cols - 1)
                    val r = ((event.y - headerH + scrollYOffset) / rowH).toInt()
                    val idx = r * cols + c
                    val list = currentList()
                    if (idx in list.indices) {
                        val picked = list[idx]
                        recordRecent(picked)
                        listener?.onEmojiSelected(picked)
                    }
                }
                return true
            }
        }
        return super.onTouchEvent(event)
    }

    private fun loadRecentEmojis() {
        recentEmojis.clear()
        val saved = prefs.getString("recent", null)
        if (!saved.isNullOrEmpty()) {
            saved.split("|").filter { it.isNotEmpty() }.forEach { recentEmojis.add(it) }
        }
        if (recentEmojis.isEmpty()) {
            recentEmojis.addAll(DEFAULT_RECENT)
        }
    }

    private fun recordRecent(emoji: String) {
        recentEmojis.remove(emoji)
        recentEmojis.add(0, emoji)
        while (recentEmojis.size > 32) recentEmojis.removeAt(recentEmojis.lastIndex)
        prefs.edit().putString("recent", recentEmojis.joinToString("|")).apply()
    }

    companion object {
        private val CATEGORY_NAMES = arrayOf("常用", "笑脸", "手势", "心形", "日常", "符号")
        private val CATEGORY_ICONS = arrayOf("🕒", "☺", "👌", "♡", "★", "#")

        private val DEFAULT_RECENT = listOf(
            "😂", "🤣", "😊", "🥰", "😍", "🥺", "😭", "👍",
            "🙏", "🔥", "❤️", "✨", "🎉", "🤔", "😅", "😎",
            "🤝", "👌", "👏", "💯", "🥳", "🤗", "😴", "🤯"
        )

        private val CATEGORY_EMOJIS: List<List<String>> = listOf(
            DEFAULT_RECENT,
            listOf(
                "😀", "😃", "😄", "😁", "😆", "😅", "🤣", "😂",
                "🙂", "🙃", "😉", "😊", "😇", "🥰", "😍", "🤩",
                "😘", "😗", "😚", "😋", "😛", "😜", "🤪", "😝",
                "🤑", "🤗", "🤭", "🤫", "🤔", "🤐", "🤨", "😐",
                "😑", "😶", "😏", "😒", "🙄", "😬", "😌", "😔",
                "😪", "😴", "😷", "🤒", "🤕", "🤢", "🤧", "🥵",
                "🥶", "🥴", "😵", "🤯", "🤠", "🥳", "😎", "🤓",
                "🧐", "😕", "😟", "🙁", "😮", "😯", "😲", "😳",
                "🥺", "😦", "😧", "😨", "😰", "😥", "😢", "😭",
                "😱", "😖", "😣", "😞", "😓", "😩", "😫", "😤",
                "😡", "😠", "🤬", "😈", "💀", "🤡", "👻", "👽"
            ),
            listOf(
                "👋", "🤚", "🖐️", "✋", "🖖", "👌", "🤏", "✌️",
                "🤞", "🤟", "🤘", "🤙", "👈", "👉", "👆", "👇",
                "☝️", "👍", "👎", "✊", "👊", "🤛", "🤜", "👏",
                "🙌", "👐", "🤲", "🤝", "🙏", "💪", "🫡", "🫶"
            ),
            listOf(
                "❤️", "🧡", "💛", "💚", "💙", "💜", "🖤", "🤍",
                "🤎", "💔", "❣️", "💕", "💞", "💓", "💗", "💖",
                "💘", "💝", "💟", "❤️‍🔥", "❤️‍🩹", "💯", "💢", "💥",
                "💫", "💦", "💨", "💬", "💭", "💤", "✨", "🌟"
            ),
            listOf(
                "🎉", "🎊", "🎁", "🎈", "🏆", "🥇", "🎯", "🎮",
                "🎵", "🎶", "🎧", "📱", "💻", "⌨️", "📷", "🎬",
                "☕", "🍵", "🧋", "🍺", "🥂", "🍰", "🍕", "🍜",
                "🚗", "✈️", "🚀", "🏠", "🌈", "☀️", "🌙", "⚡"
            ),
            listOf(
                "✅", "❌", "⭕", "❗", "❓", "⚠️", "⛔", "🚫",
                "➕", "➖", "✖️", "➗", "♾️", "💲", "💱", "©️",
                "®️", "™️", "🔴", "🟠", "🟡", "🟢", "🔵", "🟣",
                "⬆️", "⬇️", "⬅️", "➡️", "↗️", "↘️", "🔄", "📌"
            )
        )
    }
}
