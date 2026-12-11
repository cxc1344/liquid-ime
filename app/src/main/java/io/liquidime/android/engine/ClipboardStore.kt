package io.liquidime.android.engine

import android.content.ClipboardManager
import android.content.Context
import org.json.JSONArray

/**
 * 100% Offline local clipboard history & quick phrases store (WeType-inspired).
 * Stores up to 24 recent clipboard snippets and customizable quick phrases in private SharedPreferences.
 */
class ClipboardStore(private val context: Context) {

    private val prefs = context.getSharedPreferences(PREF_NAME, Context.MODE_PRIVATE)
    private val clipboardManager = context.getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager

    private val clipItems = ArrayList<String>(MAX_CLIPS)
    private val phraseItems = ArrayList<String>(MAX_PHRASES)

    private val clipListener = ClipboardManager.OnPrimaryClipChangedListener {
        captureCurrentClipboard()
    }

    init {
        loadFromPrefs()
        captureCurrentClipboard()
        try {
            clipboardManager?.addPrimaryClipChangedListener(clipListener)
        } catch (_: Exception) {
        }
    }

    fun shutdown() {
        try {
            clipboardManager?.removePrimaryClipChangedListener(clipListener)
        } catch (_: Exception) {
        }
    }

    fun captureCurrentClipboard(): Boolean {
        val text = try {
            clipboardManager?.primaryClip
                ?.takeIf { it.itemCount > 0 }
                ?.getItemAt(0)
                ?.coerceToText(context)
                ?.toString()
                ?.trim()
        } catch (_: Exception) {
            null
        }
        if (text.isNullOrEmpty() || text.length > 500) return false
        if (clipItems.firstOrNull() == text) return false
        clipItems.remove(text)
        clipItems.add(0, text)
        while (clipItems.size > MAX_CLIPS) {
            clipItems.removeAt(clipItems.lastIndex)
        }
        saveList(KEY_CLIPS, clipItems)
        return true
    }

    fun getClipboardItems(): List<String> {
        captureCurrentClipboard()
        return clipItems.toList()
    }

    fun removeClipboardItem(index: Int) {
        if (index in clipItems.indices) {
            clipItems.removeAt(index)
            saveList(KEY_CLIPS, clipItems)
        }
    }

    fun clearClipboardHistory() {
        clipItems.clear()
        saveList(KEY_CLIPS, clipItems)
    }

    fun getPhrases(): List<String> = phraseItems.toList()

    fun addPhrase(text: String): Boolean {
        val trimmed = text.trim()
        if (trimmed.isEmpty() || trimmed.length > 200) return false
        phraseItems.remove(trimmed)
        phraseItems.add(0, trimmed)
        while (phraseItems.size > MAX_PHRASES) {
            phraseItems.removeAt(phraseItems.lastIndex)
        }
        saveList(KEY_PHRASES, phraseItems)
        return true
    }

    fun removePhrase(index: Int) {
        if (index in phraseItems.indices) {
            phraseItems.removeAt(index)
            saveList(KEY_PHRASES, phraseItems)
        }
    }

    private fun loadFromPrefs() {
        clipItems.clear()
        clipItems.addAll(readList(KEY_CLIPS))

        phraseItems.clear()
        val savedPhrases = readList(KEY_PHRASES)
        if (savedPhrases.isEmpty() && !prefs.getBoolean(KEY_PHRASES_INITIALIZED, false)) {
            phraseItems.addAll(DEFAULT_PHRASES)
            prefs.edit().putBoolean(KEY_PHRASES_INITIALIZED, true).apply()
            saveList(KEY_PHRASES, phraseItems)
        } else {
            phraseItems.addAll(savedPhrases)
        }
    }

    private fun readList(key: String): List<String> {
        val raw = prefs.getString(key, null) ?: return emptyList()
        return try {
            val arr = JSONArray(raw)
            List(arr.length()) { arr.getString(it) }
        } catch (_: Exception) {
            emptyList()
        }
    }

    private fun saveList(key: String, list: List<String>) {
        val arr = JSONArray()
        for (item in list) arr.put(item)
        prefs.edit().putString(key, arr.toString()).apply()
    }

    companion object {
        private const val PREF_NAME = "liquid_ime_clipboard_store"
        private const val KEY_CLIPS = "clips_json"
        private const val KEY_PHRASES = "phrases_json"
        private const val KEY_PHRASES_INITIALIZED = "phrases_init_v1"
        private const val MAX_CLIPS = 24
        private const val MAX_PHRASES = 24

        private val DEFAULT_PHRASES = listOf(
            "好的，收到！",
            "稍等一下，我马上处理",
            "辛苦了，谢谢！",
            "我在路上，一会儿就到",
            "方便发一下具体细节吗？",
            "没问题，按这个方案推进"
        )
    }
}
