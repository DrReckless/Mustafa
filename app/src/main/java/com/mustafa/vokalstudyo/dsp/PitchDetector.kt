package com.mustafa.vokalstudyo.dsp

import kotlin.math.abs
import kotlin.math.ln
import kotlin.math.log10
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt
import kotlin.math.sqrt

/**
 * Kare kare temel frekans (f0) izi. f0 == 0 ise o kare sessiz / perdesiz (ünsüz, nefes vb.).
 * Kare i, orijinal sinyalde i * hop numaralı örneğe denk gelir.
 */
class PitchTrack(val sampleRate: Int, val hop: Int, val f0: FloatArray) {
    val frames: Int get() = f0.size

    /** Örnek konumundaki f0 (iki komşu kare de sesliyse doğrusal enterpolasyon). */
    fun f0AtSample(pos: Double): Float {
        val fpos = pos / hop
        val i = fpos.toInt()
        if (i < 0 || i >= frames) return 0f
        val a = f0[i]
        if (i + 1 >= frames) return a
        val b = f0[i + 1]
        val t = (fpos - i).toFloat()
        return when {
            a > 0f && b > 0f -> a + (b - a) * t
            t < 0.5f -> a
            else -> b
        }
    }
}

/** YIN algoritması ile vokal perde tespiti. */
object PitchDetector {

    fun detect(
        x: FloatArray,
        sr: Int,
        hop: Int = 512,
        fMin: Float = 70f,
        fMax: Float = 1000f,
        threshold: Float = 0.15f,
    ): PitchTrack {
        // Hesap yükünü azaltmak için ~11 kHz'e indir (vokal temel frekansı için fazlasıyla yeterli).
        val d = max(1, (sr / 11025.0).roundToInt())
        val y: FloatArray
        if (d > 1) {
            val tmp = x.copyOf()
            val fc = sr / d * 0.42
            Biquad.lowPass(sr, fc, 0.5412).processInPlace(tmp)
            Biquad.lowPass(sr, fc, 1.3066).processInPlace(tmp)
            y = FloatArray(tmp.size / d) { tmp[it * d] }
        } else {
            y = x
        }
        val srd = sr.toFloat() / d
        val hopD = hop.toFloat() / d
        val w = (0.024f * srd).roundToInt()
        val tauMin = max(2, (srd / fMax).toInt())
        val tauMax = (srd / fMin).toInt() + 2
        val span = w + tauMax

        val frames = x.size / hop + 1
        val f0 = FloatArray(frames)
        val rmsDb = FloatArray(frames)
        val diff = FloatArray(tauMax + 2)
        val cmnd = FloatArray(tauMax + 2)

        for (fi in 0 until frames) {
            // Enerji (orijinal sinyalde, kare merkezinde ~23 ms)
            val c = fi * hop
            var e = 0.0
            var cnt = 0
            for (i in max(0, c - 512) until min(x.size, c + 512)) { e += x[i] * x[i]; cnt++ }
            rmsDb[fi] = if (cnt == 0) -120f else (10 * log10(max(e / cnt, 1e-12))).toFloat()

            val start = (fi * hopD - span / 2f).roundToInt()
            if (start < 0 || start + span >= y.size) continue

            // Fark fonksiyonu
            for (tau in 1..tauMax) {
                var s = 0f
                var j = start
                val end = start + w
                while (j < end) {
                    val dlt = y[j] - y[j + tau]
                    s += dlt * dlt
                    j++
                }
                diff[tau] = s
            }
            // Birikimli ortalama ile normalize edilmiş fark (CMNDF)
            cmnd[0] = 1f
            var running = 0f
            for (tau in 1..tauMax) {
                running += diff[tau]
                cmnd[tau] = if (running > 0f) diff[tau] * tau / running else 1f
            }
            var best = -1
            var tau = tauMin
            while (tau <= tauMax) {
                if (cmnd[tau] < threshold) {
                    while (tau + 1 <= tauMax && cmnd[tau + 1] < cmnd[tau]) tau++
                    best = tau
                    break
                }
                tau++
            }
            if (best < 0) {
                var minV = Float.MAX_VALUE
                for (t in tauMin..tauMax) if (cmnd[t] < minV) { minV = cmnd[t]; best = t }
                if (minV > 0.3f) continue // periyodik değil
            }
            var refined = best.toFloat()
            if (best > tauMin && best < tauMax) {
                val a = cmnd[best - 1]; val b = cmnd[best]; val cc = cmnd[best + 1]
                val den = a - 2 * b + cc
                if (abs(den) > 1e-9f) refined += (0.5f * (a - cc) / den).coerceIn(-1f, 1f)
            }
            val f = srd / refined
            if (f in fMin..fMax) f0[fi] = f
        }

        // Sessiz kareleri ele (çok düşük enerji -> perdesiz)
        val maxDb = rmsDb.maxOrNull() ?: -120f
        val gate = max(-55f, maxDb - 45f)
        for (i in 0 until frames) if (rmsDb[i] < gate) f0[i] = 0f

        postProcess(f0)
        return PitchTrack(sr, hop, f0)
    }

    private fun postProcess(f0: FloatArray) {
        val n = f0.size
        // 1) Oktav hatalarını düzelt (komşuların medyanına göre)
        val src = f0.copyOf()
        val nb = ArrayList<Float>(16)
        for (i in 0 until n) {
            if (src[i] <= 0f) continue
            nb.clear()
            for (j in max(0, i - 6)..min(n - 1, i + 6)) if (j != i && src[j] > 0f) nb.add(src[j])
            if (nb.size < 4) continue
            nb.sort()
            val med = nb[nb.size / 2]
            val r = ln(src[i] / med) / ln(2f)
            if (abs(r - 1f) < 0.2f) f0[i] = src[i] / 2f
            else if (abs(r + 1f) < 0.2f) f0[i] = src[i] * 2f
        }
        // 2) Log alanda 5'li medyan filtresi
        val tmp = f0.copyOf()
        val win = FloatArray(5)
        for (i in 0 until n) {
            if (tmp[i] <= 0f) continue
            var k = 0
            for (j in max(0, i - 2)..min(n - 1, i + 2)) if (tmp[j] > 0f) win[k++] = tmp[j]
            if (k >= 3) {
                win.sort(0, k)
                f0[i] = win[k / 2]
            }
        }
        // 3) Kısa perdesiz boşlukları (<= 2 kare) doldur
        var i = 0
        while (i < n) {
            if (f0[i] <= 0f) {
                var j = i
                while (j < n && f0[j] <= 0f) j++
                if (i > 0 && j < n && j - i <= 2) {
                    val a = f0[i - 1]; val b = f0[j]
                    if (abs(ln(a / b)) < 0.2f) for (k in i until j) {
                        val t = (k - i + 1f) / (j - i + 1f)
                        f0[k] = a + (b - a) * t
                    }
                }
                i = j
            } else i++
        }
        // 4) Çok kısa sesli bölümleri (< 4 kare ≈ 46 ms) sil
        i = 0
        while (i < n) {
            if (f0[i] > 0f) {
                var j = i
                while (j < n && f0[j] > 0f) j++
                if (j - i < 4) for (k in i until j) f0[k] = 0f
                i = j
            } else i++
        }
    }

    internal fun rms(x: FloatArray): Float {
        var s = 0.0
        for (v in x) s += v * v
        return sqrt(s / max(1, x.size)).toFloat()
    }
}
