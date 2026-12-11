package io.liquidime.android.ime

import android.content.Intent
import android.graphics.Color
import android.graphics.drawable.ColorDrawable
import android.inputmethodservice.InputMethodService
import android.view.Gravity
import android.view.KeyEvent
import android.view.View
import android.view.WindowManager
import android.view.inputmethod.EditorInfo
import io.liquidime.android.engine.ClipboardStore
import io.liquidime.android.engine.NextWordPredictor
import io.liquidime.android.engine.PinyinCandidate
import io.liquidime.android.engine.PinyinSegmenter
import io.liquidime.android.engine.PinyinTrieEngine
import io.liquidime.android.engine.StaticBigramEngine
import io.liquidime.android.engine.UserLearningDb
import io.liquidime.android.keyboard.CandidateBarView
import io.liquidime.android.keyboard.CandidateGridView
import io.liquidime.android.keyboard.ClipboardPanelView
import io.liquidime.android.keyboard.EmojiPanelView
import io.liquidime.android.keyboard.KeyCode
import io.liquidime.android.keyboard.KeyItem
import io.liquidime.android.keyboard.LiquidEditPanelView
import io.liquidime.android.keyboard.LiquidInputContainerView
import io.liquidime.android.keyboard.LiquidKeyboardView
import io.liquidime.android.keyboard.ShiftState
import io.liquidime.android.keyboard.ToolPanelView
import io.liquidime.android.shader.LiquidGlassPrefs
import io.liquidime.android.ui.MainActivity
import kotlin.math.abs

/**
 * v1.4.0 InputMethodService for LiquidIME (WeType-inspired UX + Forgiving Pinyin Engine):
 * - WeType-level fuzzy pinyin & multi-strategy typo correction (打反/多打/邻键误触/简拼混拼).
 * - Offline Emoji Panel, Clipboard & Quick Phrases Drawer, 4x2 Tool Grid, Cursor Edit Pad,
 *   One-Handed Mode (Full/Right/Left), and 3-step Keyboard Height Tuner.
 * - Strictly localized `setBackgroundBlurRadius(48)` on WRAP_CONTENT bottom window (OriginOS safe).
 */
class LiquidImeService : InputMethodService(),
    LiquidKeyboardView.OnKeyActionListener,
    CandidateBarView.OnCandidateListener,
    CandidateGridView.OnGridActionListener,
    EmojiPanelView.Listener,
    ClipboardPanelView.Listener,
    ToolPanelView.Listener,
    LiquidEditPanelView.Listener {

    private lateinit var hapticEngine: HapticEngine
    private lateinit var pinyinEngine: PinyinTrieEngine
    private lateinit var staticBigram: StaticBigramEngine
    private lateinit var userLearningDb: UserLearningDb
    private lateinit var predictor: NextWordPredictor
    private lateinit var clipboardStore: ClipboardStore

    private var containerView: LiquidInputContainerView? = null
    private var currentImeAction: Int = EditorInfo.IME_ACTION_NONE

    private val composingPinyin = StringBuilder(48)
    private var currentCandidates: List<PinyinCandidate> = emptyList()
    private var isPredictionMode: Boolean = false
    private var lastCommittedWord: String? = null
    private var isChineseMode: Boolean = true
    private var lastEnglishSpaceMs: Long = 0L

    override fun onCreate() {
        super.onCreate()
        hapticEngine = HapticEngine(this)
        pinyinEngine = PinyinTrieEngine.loadFromAssets(this)
        staticBigram = StaticBigramEngine.loadFromAssets(this)
        userLearningDb = UserLearningDb(this)
        predictor = NextWordPredictor(staticBigram, userLearningDb)
        clipboardStore = ClipboardStore(this)
    }

    override fun onDestroy() {
        super.onDestroy()
        if (::userLearningDb.isInitialized) userLearningDb.shutdown()
        if (::clipboardStore.isInitialized) clipboardStore.shutdown()
    }

    override fun onEvaluateFullscreenMode(): Boolean = false

    override fun onCreateInputView(): View {
        configureGlassImeWindow()
        val view = LiquidInputContainerView(this, clipboardStore).apply {
            keyboardView.listener = this@LiquidImeService
            candidateBar.listener = this@LiquidImeService
            candidateGrid.listener = this@LiquidImeService
            emojiPanel.listener = this@LiquidImeService
            clipboardPanel.listener = this@LiquidImeService
            toolPanel.listener = this@LiquidImeService
            editPanel.listener = this@LiquidImeService
            onOneHandModeChanged = {
                hapticEngine.performModifierTap()
                setActivePanel(activePanel)
            }
        }
        containerView = view
        return view
    }

    override fun onStartInputView(info: EditorInfo?, restarting: Boolean) {
        super.onStartInputView(info, restarting)
        configureGlassImeWindow()
        clipboardStore.captureCurrentClipboard()
        containerView?.refreshGlassPreferences()
        containerView?.setActivePanel(LiquidInputContainerView.ActivePanel.KEYBOARD)
        currentImeAction = info?.imeOptions?.and(EditorInfo.IME_MASK_ACTION) ?: EditorInfo.IME_ACTION_NONE
        containerView?.keyboardView?.setImeAction(currentImeAction)
        lastCommittedWord = null
        lastEnglishSpaceMs = 0L
        clearComposing(refreshPrediction = true)
    }

    private fun configureGlassImeWindow() {
        val w = window?.window ?: return
        w.clearFlags(WindowManager.LayoutParams.FLAG_BLUR_BEHIND)
        w.clearFlags(WindowManager.LayoutParams.FLAG_DIM_BEHIND)
        w.setLayout(WindowManager.LayoutParams.MATCH_PARENT, WindowManager.LayoutParams.WRAP_CONTENT)
        w.setGravity(Gravity.BOTTOM)
        w.setBackgroundDrawable(ColorDrawable(Color.TRANSPARENT))
        w.setBackgroundBlurRadius(48)
    }

    override fun onFinishInputView(finishingInput: Boolean) {
        super.onFinishInputView(finishingInput)
        clearComposing(refreshPrediction = false)
    }

    override fun onKeyPressFeedback(isModifier: Boolean) {
        if (isModifier) hapticEngine.performModifierTap() else hapticEngine.performKeyTap()
    }

    override fun onEdgeBounceFeedback() {
        hapticEngine.performEdgeBounce()
    }

    override fun onCandidateHoverHaptic() {
        hapticEngine.performKeyTap()
    }

    override fun onGridTapHaptic() {
        hapticEngine.performKeyTap()
    }

    override fun onToggleExpandCandidates() {
        val container = containerView ?: return
        hapticEngine.performModifierTap()
        container.setGridExpanded(!container.isGridExpanded)
    }

    override fun onGridCollapseRequested() {
        containerView?.setGridExpanded(false)
    }

    override fun onClearComposingRequested() {
        hapticEngine.performModifierTap()
        onClearComposingGesture()
    }

    override fun onGridClearComposingRequested() {
        hapticEngine.performModifierTap()
        onClearComposingGesture()
    }

    override fun onClearComposingGesture() {
        if (composingPinyin.isNotEmpty()) {
            clearComposing(refreshPrediction = false)
        } else {
            containerView?.setActivePanel(LiquidInputContainerView.ActivePanel.KEYBOARD)
            clearPredictions()
        }
    }

    override fun onToolbarAction(action: CandidateBarView.ToolbarAction) {
        val container = containerView ?: return
        hapticEngine.performModifierTap()
        when (action) {
            CandidateBarView.ToolbarAction.TOOLS -> togglePanel(LiquidInputContainerView.ActivePanel.TOOLS)
            CandidateBarView.ToolbarAction.EMOJI -> togglePanel(LiquidInputContainerView.ActivePanel.EMOJI)
            CandidateBarView.ToolbarAction.CLIPBOARD -> {
                container.clipboardPanel.openTab(phrases = false)
                togglePanel(LiquidInputContainerView.ActivePanel.CLIPBOARD)
            }
            CandidateBarView.ToolbarAction.EDIT_PAD -> togglePanel(LiquidInputContainerView.ActivePanel.EDIT_PAD)
            CandidateBarView.ToolbarAction.ONE_HAND -> cycleOneHandMode()
            CandidateBarView.ToolbarAction.HIDE_KEYBOARD -> requestHideSelf(0)
        }
    }

    override fun onEmojiKeyPressed() {
        if (composingPinyin.isNotEmpty()) {
            commitTopCandidateOrRaw()
        }
        togglePanel(LiquidInputContainerView.ActivePanel.EMOJI)
    }

    override fun onEmojiSelected(emoji: String) {
        hapticEngine.performKeyTap()
        currentInputConnection?.commitText(emoji, 1)
        lastCommittedWord = null
    }

    override fun onEmojiBackspace() {
        hapticEngine.performKeyTap()
        deleteOneCommittedUnit()
    }

    override fun onEmojiClose() {
        hapticEngine.performModifierTap()
        containerView?.setActivePanel(LiquidInputContainerView.ActivePanel.KEYBOARD)
    }

    override fun onClipboardInsert(text: String) {
        hapticEngine.performModifierTap()
        currentInputConnection?.commitText(text, 1)
        lastCommittedWord = null
        containerView?.setActivePanel(LiquidInputContainerView.ActivePanel.KEYBOARD)
    }

    override fun onClipboardClose() {
        hapticEngine.performModifierTap()
        containerView?.setActivePanel(LiquidInputContainerView.ActivePanel.KEYBOARD)
    }

    override fun onToolAction(action: ToolPanelView.ToolAction) {
        val container = containerView ?: return
        hapticEngine.performModifierTap()
        when (action) {
            ToolPanelView.ToolAction.OPEN_EMOJI -> container.setActivePanel(LiquidInputContainerView.ActivePanel.EMOJI)
            ToolPanelView.ToolAction.OPEN_CLIPBOARD -> {
                container.clipboardPanel.openTab(phrases = false)
                container.setActivePanel(LiquidInputContainerView.ActivePanel.CLIPBOARD)
            }
            ToolPanelView.ToolAction.OPEN_PHRASES -> {
                container.clipboardPanel.openTab(phrases = true)
                container.setActivePanel(LiquidInputContainerView.ActivePanel.CLIPBOARD)
            }
            ToolPanelView.ToolAction.OPEN_EDIT_PAD -> container.setActivePanel(LiquidInputContainerView.ActivePanel.EDIT_PAD)
            ToolPanelView.ToolAction.CYCLE_ONE_HAND -> {
                cycleOneHandMode()
                container.toolPanel.rebuildGrid()
            }
            ToolPanelView.ToolAction.CYCLE_HEIGHT -> {
                val next = (LiquidGlassPrefs.getHeightPreset(this) + 1) % 3
                LiquidGlassPrefs.setHeightPreset(this, next)
                container.refreshGlassPreferences()
            }
            ToolPanelView.ToolAction.TOGGLE_FUZZY_TYPO -> {
                val next = !LiquidGlassPrefs.isFuzzyCorrectionEnabled(this)
                LiquidGlassPrefs.setFuzzyCorrectionEnabled(this, next)
                container.toolPanel.rebuildGrid()
            }
            ToolPanelView.ToolAction.OPEN_SETTINGS -> {
                val intent = Intent(this, MainActivity::class.java).apply {
                    addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                }
                startActivity(intent)
                requestHideSelf(0)
            }
            ToolPanelView.ToolAction.CLOSE_PANEL -> container.setActivePanel(LiquidInputContainerView.ActivePanel.KEYBOARD)
        }
    }

    override fun onEditAction(action: LiquidEditPanelView.EditAction) {
        val ic = currentInputConnection ?: return
        hapticEngine.performKeyTap()
        when (action) {
            LiquidEditPanelView.EditAction.LEFT -> sendDpad(KeyEvent.KEYCODE_DPAD_LEFT)
            LiquidEditPanelView.EditAction.RIGHT -> sendDpad(KeyEvent.KEYCODE_DPAD_RIGHT)
            LiquidEditPanelView.EditAction.UP -> sendDpad(KeyEvent.KEYCODE_DPAD_UP)
            LiquidEditPanelView.EditAction.DOWN -> sendDpad(KeyEvent.KEYCODE_DPAD_DOWN)
            LiquidEditPanelView.EditAction.SELECT_ALL -> ic.performContextMenuAction(android.R.id.selectAll)
            LiquidEditPanelView.EditAction.COPY -> ic.performContextMenuAction(android.R.id.copy)
            LiquidEditPanelView.EditAction.PASTE -> ic.performContextMenuAction(android.R.id.paste)
            LiquidEditPanelView.EditAction.CUT -> ic.performContextMenuAction(android.R.id.cut)
            LiquidEditPanelView.EditAction.BACKSPACE -> deleteOneCommittedUnit()
            LiquidEditPanelView.EditAction.CLOSE -> containerView?.setActivePanel(LiquidInputContainerView.ActivePanel.KEYBOARD)
        }
    }

    private fun togglePanel(target: LiquidInputContainerView.ActivePanel) {
        val container = containerView ?: return
        val next = if (container.activePanel == target) {
            LiquidInputContainerView.ActivePanel.KEYBOARD
        } else {
            target
        }
        container.setActivePanel(next)
    }

    private fun cycleOneHandMode() {
        val next = (LiquidGlassPrefs.getOneHandMode(this) + 1) % 3
        LiquidGlassPrefs.setOneHandMode(this, next)
        containerView?.applyOneHandLayout()
        containerView?.setActivePanel(containerView?.activePanel ?: LiquidInputContainerView.ActivePanel.KEYBOARD)
    }

    private fun sendDpad(keyCode: Int) {
        val ic = currentInputConnection ?: return
        ic.sendKeyEvent(KeyEvent(KeyEvent.ACTION_DOWN, keyCode))
        ic.sendKeyEvent(KeyEvent(KeyEvent.ACTION_UP, keyCode))
    }

    override fun onLanguageModeChanged(isChineseMode: Boolean) {
        this.isChineseMode = isChineseMode
        lastEnglishSpaceMs = 0L
        if (!isChineseMode && composingPinyin.isNotEmpty()) {
            currentInputConnection?.commitText(composingPinyin.toString(), 1)
            clearComposing(refreshPrediction = false)
        } else if (isChineseMode && composingPinyin.isEmpty()) {
            refreshNextWordPredictions()
        } else if (!isChineseMode) {
            containerView?.setCandidatesState("", emptyList())
        }
    }

    override fun onCursorMove(deltaSteps: Int) {
        if (composingPinyin.isNotEmpty()) return
        val keyCode = if (deltaSteps > 0) KeyEvent.KEYCODE_DPAD_RIGHT else KeyEvent.KEYCODE_DPAD_LEFT
        repeat(abs(deltaSteps)) { sendDpad(keyCode) }
        refreshNextWordPredictions()
    }

    override fun onCommitDigit(digit: Char) {
        val ic = currentInputConnection ?: return
        if (composingPinyin.isNotEmpty()) {
            commitTopCandidateOrRaw()
        }
        ic.commitText(digit.toString(), 1)
        lastCommittedWord = null
        clearPredictions()
    }

    override fun onCommitKey(key: KeyItem, shiftState: ShiftState, isChineseMode: Boolean) {
        this.isChineseMode = isChineseMode
        val ic = currentInputConnection ?: return
        if (key.code != KeyCode.SPACE) lastEnglishSpaceMs = 0L

        when (key.code) {
            KeyCode.CHAR -> {
                val ch = key.primaryChar
                if (isChineseMode && ch in 'a'..'z' && shiftState == ShiftState.OFF) {
                    composingPinyin.append(ch)
                    updateComposingAndCandidates()
                } else {
                    if (composingPinyin.isNotEmpty()) {
                        commitTopCandidateOrRaw()
                    }
                    val outChar = if (ch in 'a'..'z' && shiftState != ShiftState.OFF) ch.uppercaseChar() else ch
                    ic.commitText(outChar.toString(), 1)
                    lastCommittedWord = null
                    clearPredictions()
                }
            }
            KeyCode.COMMA -> {
                if (composingPinyin.isNotEmpty()) commitTopCandidateOrRaw()
                ic.commitText(if (isChineseMode) "，" else ",", 1)
                lastCommittedWord = null
                clearPredictions()
            }
            KeyCode.PERIOD -> {
                if (composingPinyin.isNotEmpty()) commitTopCandidateOrRaw()
                ic.commitText(if (isChineseMode) "。" else ".", 1)
                lastCommittedWord = null
                clearPredictions()
            }
            KeyCode.SPACE -> {
                if (composingPinyin.isNotEmpty()) {
                    commitTopCandidateOrRaw()
                } else if (!isChineseMode) {
                    val now = System.currentTimeMillis()
                    val before = ic.getTextBeforeCursor(2, 0)?.toString() ?: ""
                    if (now - lastEnglishSpaceMs < 320L && before.length == 2 && before[1] == ' ' && before[0].isLetterOrDigit()) {
                        ic.deleteSurroundingText(1, 0)
                        ic.commitText(". ", 1)
                        lastEnglishSpaceMs = 0L
                    } else {
                        ic.commitText(" ", 1)
                        lastEnglishSpaceMs = now
                    }
                    lastCommittedWord = null
                    clearPredictions()
                } else {
                    ic.commitText(" ", 1)
                    lastCommittedWord = null
                    clearPredictions()
                }
            }
            KeyCode.BACKSPACE -> {
                if (composingPinyin.isNotEmpty()) {
                    composingPinyin.deleteCharAt(composingPinyin.length - 1)
                    if (composingPinyin.isEmpty()) {
                        clearComposing(refreshPrediction = true)
                    } else {
                        updateComposingAndCandidates()
                    }
                } else {
                    deleteOneCommittedUnit()
                    lastCommittedWord = null
                    refreshNextWordPredictions()
                }
            }
            KeyCode.ENTER -> {
                if (composingPinyin.isNotEmpty()) {
                    ic.commitText(composingPinyin.toString(), 1)
                    clearComposing(refreshPrediction = false)
                } else {
                    handleEnterAction()
                    lastCommittedWord = null
                    clearPredictions()
                }
            }
            else -> Unit
        }
    }

    override fun onBackspaceRepeat() {
        hapticEngine.performKeyTap()
        if (composingPinyin.isNotEmpty()) {
            composingPinyin.deleteCharAt(composingPinyin.length - 1)
            if (composingPinyin.isEmpty()) {
                clearComposing(refreshPrediction = true)
            } else {
                updateComposingAndCandidates()
            }
        } else {
            deleteOneCommittedUnit()
            lastCommittedWord = null
        }
    }

    override fun onGridCandidateSelected(candidate: PinyinCandidate) {
        containerView?.setGridExpanded(false)
        onCandidateSelected(candidate)
    }

    override fun onCandidateSelected(candidate: PinyinCandidate) {
        val ic = currentInputConnection ?: return
        hapticEngine.performModifierTap()
        ic.commitText(candidate.text, 1)

        predictor.recordCommit(lastCommittedWord, candidate.text)
        lastCommittedWord = candidate.text

        if (isPredictionMode || candidate.consumedLen == 0) {
            refreshNextWordPredictions()
            return
        }

        val consumed = candidate.consumedLen.coerceIn(0, composingPinyin.length)
        if (consumed >= composingPinyin.length) {
            clearComposing(refreshPrediction = true)
        } else {
            composingPinyin.delete(0, consumed)
            updateComposingAndCandidates()
        }
    }

    private fun commitTopCandidateOrRaw() {
        val top = currentCandidates.firstOrNull()
        if (top != null && !isPredictionMode) {
            onCandidateSelected(top)
        } else {
            currentInputConnection?.commitText(composingPinyin.toString(), 1)
            clearComposing(refreshPrediction = false)
        }
    }

    private fun updateComposingAndCandidates() {
        val ic = currentInputConnection
        if (composingPinyin.isEmpty()) {
            clearComposing(refreshPrediction = true)
            return
        }

        isPredictionMode = false
        val raw = composingPinyin.toString()
        val formatted = PinyinSegmenter.formatDisplay(raw)
        ic?.setComposingText(formatted, 1)

        val fuzzyOn = LiquidGlassPrefs.isFuzzyCorrectionEnabled(this)
        val decoded = pinyinEngine.decode(raw, limit = 64, fuzzyAndTypoEnabled = fuzzyOn)
        currentCandidates = predictor.rerankWithUserHistory(decoded)
        containerView?.setCandidatesState(formatted, currentCandidates)
    }

    private fun refreshNextWordPredictions() {
        if (!isChineseMode || composingPinyin.isNotEmpty()) return
        val before = currentInputConnection?.getTextBeforeCursor(16, 0)
        val preds = predictor.predict(before, lastCommittedWord, limit = 12)
        if (preds.isNotEmpty()) {
            isPredictionMode = true
            currentCandidates = preds
            containerView?.setCandidatesState("✦ 预测", preds)
        } else {
            clearPredictions()
        }
    }

    private fun clearPredictions() {
        isPredictionMode = false
        currentCandidates = emptyList()
        containerView?.setCandidatesState("", emptyList())
    }

    private fun clearComposing(refreshPrediction: Boolean) {
        composingPinyin.setLength(0)
        currentInputConnection?.finishComposingText()
        containerView?.setActivePanel(LiquidInputContainerView.ActivePanel.KEYBOARD)
        if (refreshPrediction) {
            refreshNextWordPredictions()
        } else {
            clearPredictions()
        }
    }

    private fun deleteOneCommittedUnit() {
        val ic = currentInputConnection ?: return
        val selected = ic.getSelectedText(0)
        if (!selected.isNullOrEmpty()) {
            ic.commitText("", 1)
        } else {
            ic.deleteSurroundingText(1, 0)
        }
    }

    private fun handleEnterAction() {
        val ic = currentInputConnection ?: return
        val handled = when (currentImeAction) {
            EditorInfo.IME_ACTION_SEARCH,
            EditorInfo.IME_ACTION_GO,
            EditorInfo.IME_ACTION_SEND,
            EditorInfo.IME_ACTION_NEXT,
            EditorInfo.IME_ACTION_DONE -> ic.performEditorAction(currentImeAction)
            else -> false
        }
        if (!handled) {
            ic.sendKeyEvent(KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_ENTER))
            ic.sendKeyEvent(KeyEvent(KeyEvent.ACTION_UP, KeyEvent.KEYCODE_ENTER))
        }
    }
}
