package io.liquidime.android.engine

/**
 * Day 7–8: Unified Offline Next-Word Predictor ("本地读心术").
 *
 * Blends:
 * 1. Dynamic Self-Learning SQLite layer (time-decayed personal habits, highest weight).
 * 2. Static mmap Bigram table (top 30,000 high-frequency transitions, < 1MB).
 * 3. Context extraction from `InputConnection.getTextBeforeCursor()` (trailing 4/3/2/1-char probes).
 */
class NextWordPredictor(
    private val staticBigram: StaticBigramEngine,
    private val userDb: UserLearningDb
) {

    /**
     * Predicts the most likely next Chinese words given the raw text immediately before the cursor
     * and the most recently committed token.
     */
    fun predict(textBeforeCursor: CharSequence?, lastCommittedWord: String?, limit: Int = 10): List<PinyinCandidate> {
        val probes = extractContextProbes(textBeforeCursor, lastCommittedWord)
        if (probes.isEmpty()) return emptyList()

        val scores = LinkedHashMap<String, Double>(limit * 2)

        for ((probeIndex, token) in probes.withIndex()) {
            // Longer context tokens get a stronger specificity multiplier
            val contextBoost = when {
                token.length >= 4 -> 1.45
                token.length == 3 -> 1.30
                token.length == 2 -> 1.15
                else -> 1.0
            } * (1.0 - probeIndex * 0.08).coerceAtLeast(0.6)

            // 1. Personalized SQLite transitions (prioritized heavily over static defaults)
            val personal = userDb.predictNext(token, limit)
            for (p in personal) {
                val weighted = (80_000.0 + p.score * 12_000.0) * contextBoost
                val prev = scores[p.text] ?: 0.0
                if (weighted > prev) scores[p.text] = weighted
            }

            // 2. Static mmap Bigram transitions
            val staticHits = staticBigram.predictNext(token, limit)
            for (s in staticHits) {
                val weighted = s.score * contextBoost
                val prev = scores[s.text] ?: 0.0
                if (weighted > prev) scores[s.text] = weighted
            }
        }

        return scores.entries
            .sortedByDescending { it.value }
            .take(limit)
            .map { PinyinCandidate(text = it.key, consumedLen = 0, freq = it.value.toInt().coerceIn(1, 999_999)) }
    }

    /**
     * Re-ranks Pinyin Trie candidates using the user's personal unigram frequency history.
     */
    fun rerankWithUserHistory(candidates: List<PinyinCandidate>): List<PinyinCandidate> {
        if (candidates.size <= 1) return candidates
        return candidates.map { c ->
            val boost = userDb.getUnigramBoost(c.text)
            if (boost > 0) c.copy(freq = c.freq + boost) else c
        }.sortedWith(compareByDescending<PinyinCandidate> { it.consumedLen }.thenByDescending { it.freq })
    }

    fun recordCommit(prevWord: String?, committedWord: String) {
        userDb.recordCommitAsync(prevWord, committedWord)
    }

    private fun extractContextProbes(textBeforeCursor: CharSequence?, lastCommittedWord: String?): List<String> {
        val probes = ArrayList<String>(5)
        if (!lastCommittedWord.isNullOrBlank()) {
            probes.add(lastCommittedWord)
        }
        val raw = textBeforeCursor?.toString()?.trimEnd() ?: ""
        if (raw.isNotEmpty()) {
            // Collect trailing contiguous CJK characters up to length 4
            var start = raw.length
            while (start > 0 && raw.length - start < 4 && isCjk(raw[start - 1])) {
                start--
            }
            val tail = raw.substring(start)
            for (len in tail.length downTo 1) {
                val sub = tail.substring(tail.length - len)
                if (!probes.contains(sub)) probes.add(sub)
            }
        }
        return probes
    }

    private fun isCjk(ch: Char): Boolean = ch in '\u4E00'..'\u9FFF'
}
