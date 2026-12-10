package io.liquidime.android.engine

import android.content.Context
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.nio.channels.FileChannel
import kotlin.math.ln

data class PinyinCandidate(
    val text: String,
    val consumedLen: Int,
    val freq: Int
)

/**
 * Zero-copy mmap Compact Static Trie Pinyin lookup engine (v1.3).
 *
 * Reads `assets/dict/pinyin_trie.bin` (LIME v1 format):
 * - Cold start < 5ms via direct FileChannel.map(READ_ONLY) on uncompressed APK asset.
 * - Single lookup < 0.1ms with binary search over contiguous 12-byte Trie nodes.
 * - Log-probability DP Viterbi sentence decoder for optimal multi-word Chinese segmentation.
 * - Bounded initial-letter (简拼) fallback for fast 2-4 letter abbreviations (e.g. "zg", "srf").
 */
class PinyinTrieEngine private constructor(
    private val buffer: ByteBuffer,
    val nodeCount: Int,
    val entryCount: Int,
    private val entryTableOffset: Int,
    private val stringPoolOffset: Int
) {

    fun isReady(): Boolean = nodeCount > 0

    fun lookupExact(pinyin: String, limit: Int = 20): List<PinyinCandidate> {
        if (pinyin.isEmpty() || nodeCount == 0) return emptyList()
        val nodeIdx = traverse(pinyin)
        if (nodeIdx < 0) return emptyList()
        return readNodeEntries(nodeIdx, pinyin.length, limit)
    }

    fun decode(rawPinyin: String, limit: Int = 48): List<PinyinCandidate> {
        if (rawPinyin.isEmpty() || nodeCount == 0) return emptyList()
        val results = ArrayList<PinyinCandidate>(limit)
        val seen = HashSet<String>(limit * 2)

        fun addUnique(c: PinyinCandidate) {
            if (results.size < limit && seen.add(c.text)) {
                results.add(c)
            }
        }

        // 1. Exact match on entire input
        val exact = lookupExact(rawPinyin, limit)
        for (c in exact) addUnique(c)

        // 2. DP Viterbi optimal multi-word sentence composition
        if (rawPinyin.length >= 2) {
            val composed = composeSentenceViterbi(rawPinyin)
            if (composed != null) {
                addUnique(composed)
            }
        }

        // 3. Fast bounded initials (简拼) fallback when input looks like an abbreviation (2..4 letters)
        if (exact.isEmpty() && rawPinyin.length in 2..4) {
            val initialHits = lookupInitials(rawPinyin, minOf(8, limit - results.size))
            for (c in initialHits) addUnique(c)
        }

        // 4. Longest prefix matches so user can pick phrases word-by-word
        for (len in (rawPinyin.length - 1) downTo 1) {
            if (results.size >= limit) break
            val sub = rawPinyin.substring(0, len)
            val nodeIdx = traverse(sub)
            if (nodeIdx >= 0) {
                val entries = readNodeEntries(nodeIdx, len, minOf(10, limit - results.size))
                for (c in entries) addUnique(c)
            }
        }

        // 5. Mid-syllable prefix completions
        if (results.size < limit) {
            val prefixNode = traverse(rawPinyin)
            if (prefixNode >= 0) {
                collectSubtreeTop(prefixNode, rawPinyin.length, limit - results.size).forEach { addUnique(it) }
            }
        }

        return results
    }

    /**
     * Bounded initial-letter (简拼) search: matches 2-4 letter consonant abbreviations like
     * "zg" -> 中国, "nh" -> 你好, "srf" -> 输入法 by expanding each initial through common finals.
     * Strictly capped at 180 node visits to guarantee < 0.25ms latency on 120Hz devices.
     */
    private fun lookupInitials(initials: String, limit: Int): List<PinyinCandidate> {
        if (limit <= 0) return emptyList()
        val found = ArrayList<PinyinCandidate>(limit * 2)
        var visits = 0
        val maxVisits = 180

        fun dfs(nodeIdx: Int, initPos: Int, depthSinceMatch: Int) {
            if (visits >= maxVisits || found.size >= limit * 3) return
            visits++

            if (initPos == initials.length) {
                // Reached final initial: collect words in a shallow subtree (depth <= 4)
                val ec = getEntryCount(nodeIdx)
                if (ec > 0) {
                    val start = getEntryStart(nodeIdx)
                    for (i in 0 until minOf(ec, 2)) {
                        val c = readSingleEntry(start + i, initials.length)
                        if (c.text.length == initials.length) found.add(c)
                    }
                }
                if (depthSinceMatch < 4) {
                    val base = HEADER_SIZE + nodeIdx * NODE_BYTES
                    val firstChild = buffer.getInt(base)
                    val cc = ((buffer.getShort(base + 8).toInt() and 0xFFFF) ushr 8) and 0xFF
                    for (i in 0 until cc) {
                        dfs(firstChild + i, initPos, depthSinceMatch + 1)
                    }
                }
                return
            }

            val targetCh = initials[initPos].code
            // If we've consumed at least 1 char of the previous syllable, try starting the next initial here
            if (depthSinceMatch >= 1) {
                val nextInitNode = findChild(nodeIdx, targetCh)
                if (nextInitNode >= 0) {
                    dfs(nextInitNode, initPos + 1, 1)
                }
            }
            // Or continue expanding current syllable's vowel/final (up to 4 chars)
            if (depthSinceMatch < 4) {
                val base = HEADER_SIZE + nodeIdx * NODE_BYTES
                val firstChild = buffer.getInt(base)
                val cc = ((buffer.getShort(base + 8).toInt() and 0xFFFF) ushr 8) and 0xFF
                for (i in 0 until minOf(cc, 6)) {
                    dfs(firstChild + i, initPos, depthSinceMatch + 1)
                }
            }
        }

        val firstNode = findChild(0, initials[0].code)
        if (firstNode >= 0) {
            dfs(firstNode, 1, 1)
        }
        found.sortByDescending { it.freq }
        return if (found.size > limit) found.subList(0, limit) else found
    }

    private fun composeSentenceViterbi(rawPinyin: String): PinyinCandidate? {
        val n = rawPinyin.length
        val bestScore = DoubleArray(n + 1) { Double.NEGATIVE_INFINITY }
        val prevPos = IntArray(n + 1) { -1 }
        val chosenWord = arrayOfNulls<String>(n + 1)
        val segCount = IntArray(n + 1)

        bestScore[0] = 0.0

        for (start in 0 until n) {
            val baseScore = bestScore[start]
            if (baseScore == Double.NEGATIVE_INFINITY) continue

            var nodeIdx = 0
            val maxEnd = minOf(n, start + 24)
            for (end in (start + 1)..maxEnd) {
                val next = findChild(nodeIdx, rawPinyin[end - 1].code)
                if (next < 0) break
                nodeIdx = next

                val ec = getEntryCount(nodeIdx)
                if (ec > 0) {
                    val top = readSingleEntry(getEntryStart(nodeIdx), end - start)
                    val logProb = ln((top.freq.coerceAtLeast(1)) / 65536.0)
                    val transitionScore = baseScore + logProb - 3.5
                    if (transitionScore > bestScore[end]) {
                        bestScore[end] = transitionScore
                        prevPos[end] = start
                        chosenWord[end] = top.text
                        segCount[end] = segCount[start] + 1
                    }
                }
            }
        }

        var targetEnd = n
        while (targetEnd > 0 && bestScore[targetEnd] == Double.NEGATIVE_INFINITY) {
            targetEnd--
        }
        if (targetEnd <= 0 || segCount[targetEnd] <= 1) return null

        val parts = ArrayList<String>(segCount[targetEnd])
        var cur = targetEnd
        while (cur > 0) {
            val w = chosenWord[cur] ?: return null
            parts.add(w)
            cur = prevPos[cur]
        }
        parts.reverse()

        return PinyinCandidate(
            text = parts.joinToString(""),
            consumedLen = targetEnd,
            freq = 60_000
        )
    }

    private fun traverse(key: String): Int {
        var nodeIdx = 0
        for (i in 0 until key.length) {
            val next = findChild(nodeIdx, key[i].code)
            if (next < 0) return -1
            nodeIdx = next
        }
        return nodeIdx
    }

    private fun findChild(nodeIdx: Int, targetChar: Int): Int {
        val base = HEADER_SIZE + nodeIdx * NODE_BYTES
        val firstChild = buffer.getInt(base)
        val packedMeta = buffer.getShort(base + 8).toInt() and 0xFFFF
        val childCount = (packedMeta ushr 8) and 0xFF
        if (childCount == 0) return -1

        var lo = 0
        var hi = childCount - 1
        while (lo <= hi) {
            val mid = (lo + hi) ushr 1
            val cIdx = firstChild + mid
            val cMeta = buffer.getShort(HEADER_SIZE + cIdx * NODE_BYTES + 8).toInt() and 0xFFFF
            val cCode = cMeta and 0xFF
            when {
                cCode == targetChar -> return cIdx
                cCode < targetChar -> lo = mid + 1
                else -> hi = mid - 1
            }
        }
        return -1
    }

    private fun getEntryStart(nodeIdx: Int): Int =
        buffer.getInt(HEADER_SIZE + nodeIdx * NODE_BYTES + 4)

    private fun getEntryCount(nodeIdx: Int): Int =
        buffer.getShort(HEADER_SIZE + nodeIdx * NODE_BYTES + 10).toInt() and 0xFFFF

    private fun readSingleEntry(entryIndex: Int, consumedLen: Int): PinyinCandidate {
        val eBase = entryTableOffset + entryIndex * ENTRY_BYTES
        val strOff = buffer.getInt(eBase)
        val strLen = buffer.getShort(eBase + 4).toInt() and 0xFFFF
        val freq = buffer.getShort(eBase + 6).toInt() and 0xFFFF

        val bytes = ByteArray(strLen)
        val absPos = stringPoolOffset + strOff
        for (i in 0 until strLen) {
            bytes[i] = buffer.get(absPos + i)
        }
        return PinyinCandidate(String(bytes, Charsets.UTF_8), consumedLen, freq)
    }

    private fun readNodeEntries(nodeIdx: Int, consumedLen: Int, limit: Int): List<PinyinCandidate> {
        val count = minOf(getEntryCount(nodeIdx), limit)
        if (count == 0) return emptyList()
        val start = getEntryStart(nodeIdx)
        val out = ArrayList<PinyinCandidate>(count)
        for (i in 0 until count) {
            out.add(readSingleEntry(start + i, consumedLen))
        }
        return out
    }

    private fun collectSubtreeTop(startNode: Int, consumedLen: Int, limit: Int): List<PinyinCandidate> {
        val collected = ArrayList<PinyinCandidate>(limit * 2)
        val queue = ArrayDeque<Int>(32)
        queue.add(startNode)
        var visited = 0

        while (queue.isNotEmpty() && visited < 48) {
            val cur = queue.removeFirst()
            visited++
            if (cur != startNode) {
                val ec = getEntryCount(cur)
                if (ec > 0) {
                    val start = getEntryStart(cur)
                    for (i in 0 until minOf(ec, 3)) {
                        collected.add(readSingleEntry(start + i, consumedLen))
                    }
                }
            }
            val base = HEADER_SIZE + cur * NODE_BYTES
            val firstChild = buffer.getInt(base)
            val packedMeta = buffer.getShort(base + 8).toInt() and 0xFFFF
            val cc = (packedMeta ushr 8) and 0xFF
            for (i in 0 until cc) {
                queue.add(firstChild + i)
            }
        }
        collected.sortByDescending { it.freq }
        return if (collected.size > limit) collected.subList(0, limit) else collected
    }

    companion object {
        private const val HEADER_SIZE = 32
        private const val NODE_BYTES = 12
        private const val ENTRY_BYTES = 8
        private const val MAGIC = 0x454D494C // "LIME" little-endian

        fun loadFromAssets(context: Context, assetPath: String = "dict/pinyin_trie.bin"): PinyinTrieEngine {
            val buf: ByteBuffer = try {
                context.assets.openFd(assetPath).use { afd ->
                    afd.createInputStream().use { fis ->
                        fis.channel.map(FileChannel.MapMode.READ_ONLY, afd.startOffset, afd.declaredLength)
                    }
                }
            } catch (_: Exception) {
                val bytes = context.assets.open(assetPath).use { it.readBytes() }
                ByteBuffer.wrap(bytes)
            }

            buf.order(ByteOrder.LITTLE_ENDIAN)
            if (buf.capacity() < HEADER_SIZE || buf.getInt(0) != MAGIC) {
                return PinyinTrieEngine(ByteBuffer.allocate(0), 0, 0, 0, 0)
            }
            val nodeCount = buf.getInt(8)
            val entryCount = buf.getInt(12)
            val entryTableOffset = buf.getInt(16)
            val stringPoolOffset = buf.getInt(20)
            return PinyinTrieEngine(buf, nodeCount, entryCount, entryTableOffset, stringPoolOffset)
        }
    }
}
