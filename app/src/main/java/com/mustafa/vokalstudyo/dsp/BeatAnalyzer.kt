package com.mustafa.vokalstudyo.dsp

import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.ln
import kotlin.math.max
import kotlin.math.roundToInt
import kotlin.math.sqrt

/** İçe aktarılan beat'lerin tonunu (kroma analizi) ve temposunu (BPM) bulur. */
object BeatAnalyzer {
    private const val N = 16384

    fun analyze(l: FloatArray, r: FloatArray, sr: Int, name: String): Beat {
        val mono = FloatArray(l.size) { (l[it] + r[it]) * 0.5f }
        return Beat(l, r, sr, detectBpm(mono, sr), detectKey(mono, sr), name)
    }

    fun detectKey(x: FloatArray, sr: Int): MusicalKey? = KeyDetector.fromHistogram(chroma(x, sr), audio = true)

    internal fun chroma(x: FloatArray, sr: Int): FloatArray {
        val fft = FFT(N)
        val win = DoubleArray(N) { 0.5 - 0.5 * cos(2 * PI * it / N) }
        val re = DoubleArray(N); val im = DoubleArray(N)
        val hist = FloatArray(12)
        val mag = DoubleArray(N / 2 + 2)
        val minBin = (35.0 * N / sr).toInt()
        val maxBin = (2000.0 * N / sr).toInt()
        val pc = IntArray(N / 2) { b ->
            if (b < minBin || b > maxBin) -1 else {
                val f = b.toDouble() * sr / N
                val midi = 69 + 12 * ln(f / 440.0) / ln(2.0)
                Math.floorMod(midi.roundToInt(), 12)
            }
        }
        // En fazla ~400 kare analiz et (hız için)
        val hop = max(N / 2, (x.size - N) / 250)
        var st = 0
        while (st + N <= x.size) {
            for (i in 0 until N) { re[i] = x[st + i] * win[i]; im[i] = 0.0 }
            fft.transform(re, im, false)
            for (b in minBin - 1..maxBin + 1) mag[b] = sqrt(re[b] * re[b] + im[b] * im[b])
            // Yalnızca spektral tepeler (tonal bileşenler) sayılır; gürültü ve davullar elenir
            var frameMax = 0.0
            for (b in minBin..maxBin) if (mag[b] > frameMax) frameMax = mag[b]
            for (b in minBin..maxBin) {
                val p = pc[b]
                if (p < 0 || mag[b] < mag[b - 1] || mag[b] < mag[b + 1] || mag[b] < frameMax * 0.05) continue
                // Bas bölge (< 260 Hz) tonu en iyi belirleyen bölgedir
                val w = if (b * sr.toDouble() / N < 260) 1.5 else 1.0
                hist[p] += (w * sqrt(mag[b])).toFloat()
            }
            st += hop
        }
        return hist
    }

    /** Başlangıç (onset) zarfının otokorelasyonu ile tempo tahmini. */
    fun detectBpm(x: FloatArray, sr: Int): Float {
        val hop = 512
        val frames = x.size / hop
        if (frames < 200) return 0f
        // Üç bantta (kick, snare, hi-hat) başlangıç gücü
        val bands = listOf(
            x.copyOf().also { Biquad.lowPass(sr, 150.0).processInPlace(it) },
            x.copyOf().also { Biquad.highPass(sr, 300.0).processInPlace(it); Biquad.lowPass(sr, 3000.0).processInPlace(it) },
            x.copyOf().also { Biquad.highPass(sr, 6000.0).processInPlace(it) },
        )
        val env = FloatArray(frames)
        for (b in bands) {
            var prev = 0f
            val be = FloatArray(frames)
            for (f in 0 until frames) {
                var e = 0f
                for (i in f * hop until (f + 1) * hop) e += b[i] * b[i]
                val v = ln(1e-7f + e)
                be[f] = max(0f, v - prev)
                prev = v
            }
            val m = be.average().toFloat().coerceAtLeast(1e-6f)
            for (f in 0 until frames) env[f] += be[f] / m
        }
        val fps = sr.toFloat() / hop
        var best = 0f; var bestLag = 0
        val minLag = (fps * 60 / 180).toInt(); val maxLag = (fps * 60 / 65).toInt()
        val use = minOf(frames, (fps * 60).toInt())
        fun ac(lag: Int): Float {
            var s = 0f
            for (i in 0 until use - lag) s += env[i] * env[i + lag]
            return s / (use - lag)
        }
        for (lag in minLag..maxLag) {
            val s = ac(lag) + 0.5f * ac(lag * 2) + 0.5f * ac(maxOf(1, lag / 2))
            // Orta tempolara hafif öncelik ver
            val bpm = 60f * fps / lag
            val w = 1f - 0.3f * kotlin.math.abs(ln(bpm / 110f))
            if (s * w > best) { best = s * w; bestLag = lag }
        }
        return if (bestLag == 0) 0f else (60f * fps / bestLag * 10).roundToInt() / 10f
    }
}
