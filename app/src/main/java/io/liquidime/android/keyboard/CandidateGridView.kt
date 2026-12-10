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
import io.liquidime.android.engine.PinyinCandidate
import kotlin.math.ceil

/**
 * Multi-row paginated Candidate Grid Drawer (replaces keyboard area when `⌄` is tapped,
 * keeping exact 244dp IME height so the host app never jumps).
 * Supports 4-column grid + Prev/Next page buttons + Collapse (`⌃`) + Clear (`清空`).
 */
class CandidateGridView(context: Context) : View(context) {

    interface OnGridActionListener {
        fun onGridCandidateSelected(candidate: PinyinCandidate)
        fun onGridCollapseRequested()
        fun onGridClearComposingRequested()
        fun onGridTapHaptic()
    }

    var listener: OnGridActionListener? = null

    private val density = resources.displayMetrics.density
    private var candidates: List<PinyinCandidate> = emptyList()
    private var currentPage = 0
    private val pageSize = 16 // 4 columns x 4 rows per page

    private val cellRects = Array(pageSize) { RectF() }
    private val prevBtnRect = RectF()
    private val nextBtnRect = RectF()
    private val clearBtnRect = RectF()
    private val closeBtnRect = RectF()

    private val bgPaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val cellPaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val btnPaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val textPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        textAlign = Paint.Align.CENTER
        textSize = 18f * density
        typeface = Typeface.create("sans-serif", Typeface.NORMAL)
    }
    private val btnTextPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        textAlign = Paint.Align.CENTER
        textSize = 14f * density
        typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)
    }

    private val isDarkTheme: Boolean
        get() = (resources.configuration.uiMode and Configuration.UI_MODE_NIGHT_MASK) ==
            Configuration.UI_MODE_NIGHT_YES

    init {
        applyTheme()
    }

    private fun applyTheme() {
        if (isDarkTheme) {
            bgPaint.color = Color.argb(236, 18, 20, 26)
            cellPaint.color = Color.argb(140, 56, 62, 74)
            btnPaint.color = Color.argb(165, 38, 43, 54)
            textPaint.color = Color.argb(245, 244, 246, 250)
            btnTextPaint.color = Color.argb(225, 210, 218, 232)
        } else {
            bgPaint.color = Color.argb(236, 232, 236, 244)
            cellPaint.color = Color.argb(215, 255, 255, 255)
            btnPaint.color = Color.argb(195, 208, 214, 226)
            textPaint.color = Color.argb(240, 20, 24, 32)
            btnTextPaint.color = Color.argb(220, 44, 50, 62)
        }
    }

    fun setCandidates(list: List<PinyinCandidate>) {
        candidates = list
        currentPage = 0
        invalidate()
    }

    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
        setMeasuredDimension(MeasureSpec.getSize(widthMeasureSpec), (244f * density).toInt())
    }

    override fun onSizeChanged(w: Int, h: Int, oldw: Int, oldh: Int) {
        super.onSizeChanged(w, h, oldw, oldh)
        val pad = 8f * density
        val gap = 6f * density
        val footerH = 42f * density
        val gridH = (h - pad * 2 - footerH - gap).coerceAtLeast(1f)
        val cellW = (w - pad * 2 - gap * 3) / 4f
        val cellH = (gridH - gap * 3) / 4f

        for (r in 0 until 4) {
            for (c in 0 until 4) {
                val left = pad + c * (cellW + gap)
                val top = pad + r * (cellH + gap)
                cellRects[r * 4 + c].set(left, top, left + cellW, top + cellH)
            }
        }

        val btnTop = h - pad - footerH
        val btnW = (w - pad * 2 - gap * 3) / 4f
        prevBtnRect.set(pad, btnTop, pad + btnW, h - pad)
        nextBtnRect.set(pad + (btnW + gap), btnTop, pad + btnW * 2 + gap, h - pad)
        clearBtnRect.set(pad + (btnW + gap) * 2, btnTop, pad + btnW * 3 + gap * 2, h - pad)
        closeBtnRect.set(pad + (btnW + gap) * 3, btnTop, w - pad, h - pad)
    }

    override fun onConfigurationChanged(newConfig: Configuration?) {
        super.onConfigurationChanged(newConfig)
        applyTheme()
        invalidate()
    }

    override fun onDraw(canvas: Canvas) {
        canvas.drawRect(0f, 0f, width.toFloat(), height.toFloat(), bgPaint)
        val corner = 10f * density
        val totalPages = maxOf(1, ceil(candidates.size / pageSize.toDouble()).toInt())
        val start = currentPage * pageSize
        val fm = textPaint.fontMetrics
        val yOff = -(fm.ascent + fm.descent) * 0.5f

        for (i in 0 until pageSize) {
            val idx = start + i
            if (idx >= candidates.size) break
            val rect = cellRects[i]
            canvas.drawRoundRect(rect, corner, corner, cellPaint)
            canvas.drawText(candidates[idx].text, rect.centerX(), rect.centerY() + yOff, textPaint)
        }

        val bfm = btnTextPaint.fontMetrics
        val byOff = -(bfm.ascent + bfm.descent) * 0.5f

        canvas.drawRoundRect(prevBtnRect, corner, corner, btnPaint)
        canvas.drawText("◀ 上一页", prevBtnRect.centerX(), prevBtnRect.centerY() + byOff, btnTextPaint)

        canvas.drawRoundRect(nextBtnRect, corner, corner, btnPaint)
        canvas.drawText("下一页 (${currentPage + 1}/$totalPages)", nextBtnRect.centerX(), nextBtnRect.centerY() + byOff, btnTextPaint)

        canvas.drawRoundRect(clearBtnRect, corner, corner, btnPaint)
        canvas.drawText("清空拼音", clearBtnRect.centerX(), clearBtnRect.centerY() + byOff, btnTextPaint)

        canvas.drawRoundRect(closeBtnRect, corner, corner, btnPaint)
        canvas.drawText("收起 ⌃", closeBtnRect.centerX(), closeBtnRect.centerY() + byOff, btnTextPaint)
    }

    override fun onTouchEvent(event: MotionEvent): Boolean {
        if (event.actionMasked != MotionEvent.ACTION_UP) return event.actionMasked == MotionEvent.ACTION_DOWN
        val x = event.x
        val y = event.y
        val totalPages = maxOf(1, ceil(candidates.size / pageSize.toDouble()).toInt())
        val start = currentPage * pageSize

        for (i in 0 until pageSize) {
            val idx = start + i
            if (idx < candidates.size && cellRects[i].contains(x, y)) {
                listener?.onGridTapHaptic()
                listener?.onGridCandidateSelected(candidates[idx])
                return true
            }
        }
        when {
            prevBtnRect.contains(x, y) -> {
                listener?.onGridTapHaptic()
                if (currentPage > 0) {
                    currentPage--
                    invalidate()
                }
            }
            nextBtnRect.contains(x, y) -> {
                listener?.onGridTapHaptic()
                if (currentPage + 1 < totalPages) {
                    currentPage++
                    invalidate()
                }
            }
            clearBtnRect.contains(x, y) -> {
                listener?.onGridTapHaptic()
                listener?.onGridClearComposingRequested()
            }
            closeBtnRect.contains(x, y) -> {
                listener?.onGridTapHaptic()
                listener?.onGridCollapseRequested()
            }
        }
        return true
    }
}
