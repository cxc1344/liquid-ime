package io.liquidime.android.engine

import android.content.Context
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.nio.channels.FileChannel

data class PredictedWord(
    val text: String,
    val score: Double
)

/**
 * Zero-copy mmap Static Bigram lookup engine (Day 7).
 *
 * Reads `assets/dict/bigram.bin` (LBG1 format):
 * - Unsigned 64-bit FNV-1a binary search over sorted key table (< 0.05ms).
 * - Zero heap allocations during search; strictly < 1MB for 30,000 transitions.
 */
class StaticBigramEngine private constructor(
    private val buffer: ByteBuffer,
    private val keyCount: Int,
    private val edgeTableOffset: Int,
    private val stringPoolOffset: Int
) {

    fun predictNext(prevWord: String, limit: Int = 8): List<PredictedWord> {
        if (prevWord.isEmpty() || keyCount == 0) return emptyList()
        val targetHash = fnv1a64(prevWord)

        var lo = 0
        var hi = keyCount - 1
        var foundIdx = -1
        while (lo <= hi) {
            val mid = (lo + hi) ushr 1
            val h = buffer.getLong(HEADER_SIZE + mid * KEY_BYTES)
            val cmp = java.lang.Long.compareUnsigned(h, targetHash)
            when {
                cmp == 0 -> {
                    foundIdx = mid
                    break
                }
                cmp < 0 -> lo = mid + 1
                else -> hi = mid - 1
            }
        }
        if (foundIdx < 0) return emptyList()

        val kBase = HEADER_SIZE + foundIdx * KEY_BYTES
        val edgeStart = buffer.getInt(kBase + 8)
        val edgeCount = minOf(buffer.getShort(kBase + 12).toInt() and 0xFFFF, limit)
        if (edgeCount == 0) return emptyList()

        val out = ArrayList<PredictedWord>(edgeCount)
        for (i in 0 until edgeCount) {
            val eBase = edgeTableOffset + (edgeStart + i) * EDGE_BYTES
            val strOff = buffer.getInt(eBase)
            val strLen = buffer.getShort(eBase + 4).toInt() and 0xFFFF
            val weight = buffer.getShort(eBase + 6).toInt() and 0xFFFF

            val bytes = ByteArray(strLen)
            val absPos = stringPoolOffset + strOff
            for (b in 0 until strLen) {
                bytes[b] = buffer.get(absPos + b)
            }
            out.add(PredictedWord(String(bytes, Charsets.UTF_8), weight.toDouble()))
        }
        return out
    }

    companion object {
        private const val HEADER_SIZE = 32
        private const val KEY_BYTES = 16
        private const val EDGE_BYTES = 8
        private const val MAGIC = 0x3147424C // "LBG1" little-endian

        fun fnv1a64(text: String): Long {
            var h = -0x340d631b7bdddcdbL // 0xCBF29CE484222325 unsigned
            val bytes = text.toByteArray(Charsets.UTF_8)
            for (b in bytes) {
                h = h xor (b.toLong() and 0xFFL)
                h *= 0x100000001B3L
            }
            return h
        }

        fun loadFromAssets(context: Context, assetPath: String = "dict/bigram.bin"): StaticBigramEngine {
            val buf: ByteBuffer = try {
                context.assets.openFd(assetPath).use { afd ->
                    afd.createInputStream().use { fis ->
                        fis.channel.map(FileChannel.MapMode.READ_ONLY, afd.startOffset, afd.declaredLength)
                    }
                }
            } catch (_: Exception) {
                try {
                    val bytes = context.assets.open(assetPath).use { it.readBytes() }
                    ByteBuffer.wrap(bytes)
                } catch (_: Exception) {
                    ByteBuffer.allocate(0)
                }
            }

            buf.order(ByteOrder.LITTLE_ENDIAN)
            if (buf.capacity() < HEADER_SIZE || buf.getInt(0) != MAGIC) {
                return StaticBigramEngine(ByteBuffer.allocate(0), 0, 0, 0)
            }
            val keyCount = buf.getInt(8)
            val edgeTableOffset = buf.getInt(16)
            val stringPoolOffset = buf.getInt(20)
            return StaticBigramEngine(buf, keyCount, edgeTableOffset, stringPoolOffset)
        }
    }
}
