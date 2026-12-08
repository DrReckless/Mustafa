package com.mustafa.vokalstudyo.dsp

import kotlin.math.abs
import kotlin.math.ln
import kotlin.math.roundToInt
import kotlin.math.sqrt

val NOTE_NAMES = arrayOf("Do", "Do#", "Re", "Re#", "Mi", "Fa", "Fa#", "Sol", "Sol#", "La", "La#", "Si")

enum class ScaleType(val label: String, val intervals: IntArray) {
    MAJOR("Majör", intArrayOf(0, 2, 4, 5, 7, 9, 11)),
    MINOR("Minör", intArrayOf(0, 2, 3, 5, 7, 8, 10)),
    CHROMATIC("Kromatik", IntArray(12) { it }),
}

data class MusicalKey(val root: Int, val scale: ScaleType) {
    private val allowed = BooleanArray(12).also { a -> scale.intervals.forEach { a[(root + it) % 12] = true } }

    val displayName: String
        get() = if (scale == ScaleType.CHROMATIC) "Kromatik (tüm notalar)" else "${NOTE_NAMES[root]} ${scale.label}"

    fun contains(midiNote: Int): Boolean = allowed[((midiNote % 12) + 12) % 12]

    /** Verilen (ondalıklı) MIDI perdesine en yakın, dizide bulunan nota. */
    fun nearestNote(midi: Float): Int {
        val r = midi.roundToInt()
        var best = r
        var bestD = Float.MAX_VALUE
        for (c in r - 2..r + 2) {
            if (!contains(c)) continue
            val d = abs(midi - c)
            if (d < bestD) { bestD = d; best = c }
        }
        return best
    }
}

fun hzToMidi(f: Float): Float = 69f + 12f * (ln(f / 440f) / ln(2f))

/** Krumhansl-Schmuckler ton tespiti. */
object KeyDetector {
    private val MAJOR_PROFILE = floatArrayOf(6.35f, 2.23f, 3.48f, 2.33f, 4.38f, 4.09f, 2.52f, 5.19f, 2.39f, 3.66f, 2.29f, 2.88f)
    private val MINOR_PROFILE = floatArrayOf(6.33f, 2.68f, 3.52f, 5.38f, 2.60f, 3.53f, 2.54f, 4.75f, 3.98f, 2.69f, 3.34f, 3.17f)

    fun detect(track: PitchTrack): MusicalKey? {
        val hist = FloatArray(12)
        var voiced = 0
        for (f in track.f0) {
            if (f <= 0f) continue
            val m = hzToMidi(f)
            val r = m.roundToInt()
            val closeness = 1f - 2f * abs(m - r) // nota merkezine yakın kareler daha ağırlıklı
            hist[((r % 12) + 12) % 12] += 0.25f + closeness
            voiced++
        }
        if (voiced < 40) return null
        var bestKey: MusicalKey? = null
        var bestScore = -2f
        for (root in 0 until 12) {
            for ((scale, profile) in listOf(ScaleType.MAJOR to MAJOR_PROFILE, ScaleType.MINOR to MINOR_PROFILE)) {
                val rotated = FloatArray(12) { profile[((it - root) % 12 + 12) % 12] }
                val score = correlation(hist, rotated)
                if (score > bestScore) { bestScore = score; bestKey = MusicalKey(root, scale) }
            }
        }
        return bestKey
    }

    private fun correlation(a: FloatArray, b: FloatArray): Float {
        val ma = a.average().toFloat(); val mb = b.average().toFloat()
        var num = 0f; var da = 0f; var db = 0f
        for (i in a.indices) {
            val x = a[i] - ma; val y = b[i] - mb
            num += x * y; da += x * x; db += y * y
        }
        return if (da <= 0f || db <= 0f) 0f else num / sqrt(da * db)
    }
}
