package com.mustafa.vokalstudyo.dsp

import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

/**
 * TD-PSOLA (Time-Domain Pitch Synchronous Overlap-Add) perde kaydırıcı.
 * Ses yolunun rezonanslarını (formantları) korur; böylece ses doğal tınısını kaybetmez.
 */
object Psola {

    fun process(x: FloatArray, track: PitchTrack, ratioFrames: FloatArray): FloatArray {
        val n = x.size
        if (n == 0) return x
        val sr = track.sampleRate
        val unvoicedPeriod = sr / 200

        // --- 1) Analiz işaretleri (her perde periyodunda bir tepe noktası) ---
        val lp = x.copyOf()
        Biquad.lowPass(sr, 900.0).processInPlace(lp)
        Biquad.lowPass(sr, 900.0).processInPlace(lp)

        val marks = ArrayList<Int>(n / 100)
        val voicedMark = ArrayList<Boolean>(n / 100)
        var pos = 0
        var last = -1
        var prevVoiced = false
        while (pos < n) {
            val f = track.f0AtSample(pos.toDouble())
            if (f > 0f) {
                val t = sr / f
                val from: Int
                val to: Int
                if (prevVoiced && last >= 0) {
                    from = last + (0.7f * t).roundToInt()
                    to = last + (1.3f * t).roundToInt()
                } else {
                    from = pos
                    to = pos + t.roundToInt()
                }
                val a = max(from, last + 1)
                if (a >= n) break
                val b = max(a, min(to, n - 1))
                var m = a
                var best = -Float.MAX_VALUE
                for (k in a..b) if (lp[k] > best) { best = lp[k]; m = k }
                marks.add(m); voicedMark.add(true)
                last = m
                pos = m + t.roundToInt()
                prevVoiced = true
            } else {
                val m = if (last < 0) pos else max(pos, last + 1)
                if (m >= n) break
                marks.add(m); voicedMark.add(false)
                last = m
                pos = m + unvoicedPeriod
                prevVoiced = false
            }
        }
        val count = marks.size
        if (count < 2) return x.copyOf()
        val minP = sr / 1000
        val maxP = sr / 40
        val period = IntArray(count) { i ->
            val p = if (i + 1 < count) marks[i + 1] - marks[i] else marks[i] - marks[i - 1]
            p.coerceIn(minP, maxP)
        }

        // --- 2) Sentez: işaretleri yeni periyotla yerleştirip örtüşerek topla ---
        val out = FloatArray(n)
        val wsum = FloatArray(n)
        var s = marks[0].toDouble()
        var idx = 0
        while (s < n) {
            while (idx + 1 < count && abs(marks[idx + 1] - s) <= abs(marks[idx] - s)) idx++
            val a = marks[idx]
            val p = period[idx]
            val r = if (voicedMark[idx]) ratioAt(ratioFrames, track.hop, s) else 1f
            val center = s.roundToInt()
            val invP = PI / p
            for (j in -p until p) {
                val src = a + j
                val dst = center + j
                if (src < 0 || src >= n || dst < 0 || dst >= n) continue
                val w = (0.5 - 0.5 * cos(invP * (j + p))).toFloat()
                out[dst] += x[src] * w
                wsum[dst] += w
            }
            s += p / r
        }
        for (i in 0 until n) out[i] = out[i] / max(wsum[i], 0.25f)
        return out
    }

    private fun ratioAt(r: FloatArray, hop: Int, pos: Double): Float {
        val fp = pos / hop
        val i = fp.toInt()
        if (i < 0) return r.firstOrNull() ?: 1f
        if (i + 1 >= r.size) return r.lastOrNull() ?: 1f
        val t = (fp - i).toFloat()
        return r[i] + (r[i + 1] - r[i]) * t
    }
}
