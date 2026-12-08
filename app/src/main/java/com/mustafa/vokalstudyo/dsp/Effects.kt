package com.mustafa.vokalstudyo.dsp

import kotlin.math.abs
import kotlin.math.log10
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow
import kotlin.math.sqrt

/** Spektral kapılama ile arka plan gürültüsü azaltma. */
object NoiseReducer {
    private const val N = 2048
    private const val H = 512

    /** @return gürültü azaltılmış sinyal; belirgin bir gürültü tabanı bulunamazsa girişin kopyası. */
    fun process(x: FloatArray, maxReductionDb: Float = 14f): FloatArray {
        val n = x.size
        if (n < N * 4) return x.copyOf()
        val window = DoubleArray(N) { 0.5 - 0.5 * kotlin.math.cos(2 * Math.PI * it / N) }
        val fft = FFT(N)
        val bins = N / 2 + 1

        // 1) Kare enerjileri -> en sessiz kareler gürültü örneği
        val starts = ArrayList<Int>()
        var t = 0
        while (t + N <= n) { starts.add(t); t += H }
        val energy = FloatArray(starts.size) { k ->
            var e = 0.0
            val st = starts[k]
            for (i in st until st + N) e += x[i] * x[i]
            (10 * log10(max(e / N, 1e-14))).toFloat()
        }
        val valid = energy.filter { it > -95f }.toFloatArray()
        if (valid.size < 10) return x.copyOf()
        val quietThr = percentile(valid, 0.10f)
        val median = percentile(valid, 0.5f)
        val loud = percentile(valid, 0.95f)
        // Sessiz bölüm ile konuşma arasında yeterli fark yoksa gürültü profili güvenilmez
        if (loud - quietThr < 15f) return x.copyOf()
        val noise = DoubleArray(bins)
        var noiseFrames = 0
        val re = DoubleArray(N)
        val im = DoubleArray(N)
        for (k in starts.indices) {
            if (energy[k] > quietThr || energy[k] <= -95f) continue
            if (noiseFrames >= 300) break
            val st = starts[k]
            for (i in 0 until N) { re[i] = x[st + i] * window[i]; im[i] = 0.0 }
            fft.transform(re, im, false)
            for (b in 0 until bins) noise[b] += sqrt(re[b] * re[b] + im[b] * im[b])
            noiseFrames++
        }
        if (noiseFrames == 0) return x.copyOf()
        for (b in 0 until bins) noise[b] /= noiseFrames.toDouble()
        val strength = if (median - quietThr < 10f) 1.3 else 2.0

        // 2) STFT ile işle
        val floor = 10.0.pow(-maxReductionDb / 20.0)
        val out = FloatArray(n)
        val gain = DoubleArray(bins)
        val prevGain = DoubleArray(bins) { 1.0 }
        val sm = DoubleArray(bins)
        var st = -N + H
        while (st < n) {
            for (i in 0 until N) {
                val idx = st + i
                re[i] = if (idx in 0 until n) x[idx] * window[i] else 0.0
                im[i] = 0.0
            }
            fft.transform(re, im, false)
            for (b in 0 until bins) {
                val mag = sqrt(re[b] * re[b] + im[b] * im[b])
                gain[b] = max(floor, 1.0 - strength * noise[b] / (mag + 1e-12))
            }
            for (b in 0 until bins) {
                val l = gain[max(0, b - 1)]; val r = gain[min(bins - 1, b + 1)]
                var g = 0.25 * l + 0.5 * gain[b] + 0.25 * r
                if (g < prevGain[b]) g = 0.55 * prevGain[b] + 0.45 * g // yavaş kapanma (müzikal gürültüyü azaltır)
                sm[b] = g
                prevGain[b] = g
            }
            for (b in 0 until bins) {
                re[b] *= sm[b]; im[b] *= sm[b]
                if (b in 1 until N / 2) { re[N - b] *= sm[b]; im[N - b] *= sm[b] }
            }
            fft.transform(re, im, true)
            for (i in 0 until N) {
                val idx = st + i
                if (idx in 0 until n) out[idx] += (re[i] * window[i] / 1.5).toFloat()
            }
            st += H
        }
        return out
    }
}

/** Aşağı yönlü genişletici (noise gate): cümle aralarındaki uğultu ve nefes sesini kısar. */
object Gate {
    fun process(x: FloatArray, sr: Int, rangeDb: Float = 18f) {
        val frames = frameRmsDb(x, sr / 100)
        val active = frames.filter { it > -80f }.toFloatArray()
        if (active.isEmpty()) return
        val p10 = percentile(active, 0.1f)
        val p50 = percentile(active, 0.5f)
        val thr = min(p10 + 10f, p50 - 18f)
        val atk = timeCoef(2f, sr)
        val rel = timeCoef(120f, sr)
        val open = timeCoef(1f, sr)
        val close = timeCoef(60f, sr)
        var env = 0f
        var g = 1f
        for (i in x.indices) {
            val a = abs(x[i])
            env += (a - env) * (if (a > env) atk else rel)
            val envDb = gainToDb(env)
            val targetDb = if (envDb < thr) max(-(thr - envDb), -rangeDb) else 0f
            val target = dbToGain(targetDb)
            g += (target - g) * (if (target > g) open else close)
            x[i] *= g
        }
    }
}

/** Sert "s / ş" seslerini yumuşatır. */
object DeEsser {
    fun process(x: FloatArray, sr: Int, amount: Float) {
        if (amount <= 0f) return
        val hi = x.copyOf()
        Biquad.highPass(sr, 5500.0).processInPlace(hi)
        val maxRedDb = 4f + 8f * amount
        val thr = 0.38f
        val atk = timeCoef(0.5f, sr)
        val rel = timeCoef(40f, sr)
        val gs = timeCoef(2f, sr)
        var eHi = 0f
        var eAll = 0f
        var g = 1f
        val absMin = dbToGain(-48f)
        for (i in x.indices) {
            val h = abs(hi[i]); val a = abs(x[i])
            eHi += (h - eHi) * (if (h > eHi) atk else rel)
            eAll += (a - eAll) * (if (a > eAll) atk else rel)
            val ratio = eHi / (eAll + 1e-9f)
            val target = if (ratio > thr && eHi > absMin) {
                val red = min(maxRedDb, (ratio - thr) / (1f - thr) * maxRedDb * 1.6f)
                dbToGain(-red)
            } else 1f
            g += (target - g) * gs
            val low = x[i] - hi[i]
            x[i] = low + hi[i] * g
        }
    }
}

/** Yumuşak dizli, RMS algılamalı kompresör. */
object Compressor {
    fun process(x: FloatArray, sr: Int, thresholdDb: Float, ratio: Float, attackMs: Float, releaseMs: Float, kneeDb: Float = 6f) {
        val atk = timeCoef(attackMs, sr)
        val rel = timeCoef(releaseMs, sr)
        var env = 0f
        for (i in x.indices) {
            val p = x[i] * x[i]
            env += (p - env) * (if (p > env) atk else rel)
            val lev = 10f * log10(max(env, 1e-12f))
            val over = lev - thresholdDb
            val grDb = when {
                over <= -kneeDb / 2 -> 0f
                over >= kneeDb / 2 -> over * (1f - 1f / ratio)
                else -> {
                    val t = over + kneeDb / 2
                    (1f - 1f / ratio) * t * t / (2f * kneeDb)
                }
            }
            x[i] *= dbToGain(-grDb)
        }
    }
}

/** Freeverb tabanlı stereo stüdyo reverb'ü. */
class Reverb(sr: Int, roomSize: Float, damping: Float) {
    private val scale = sr / 44100f
    private val combTune = intArrayOf(1116, 1188, 1277, 1356, 1422, 1491, 1557, 1617)
    private val apTune = intArrayOf(556, 441, 341, 225)
    private val spread = 23
    private val feedback = roomSize * 0.28f + 0.7f
    private val damp = damping * 0.4f

    private inner class Comb(size: Int) {
        val buf = FloatArray(max(1, size)); var idx = 0; var store = 0f
        fun process(inp: Float): Float {
            val out = buf[idx]
            store = out * (1 - damp) + store * damp
            buf[idx] = inp + store * feedback
            if (++idx >= buf.size) idx = 0
            return out
        }
    }

    private class AllPass(size: Int) {
        val buf = FloatArray(max(1, size)); var idx = 0
        fun process(inp: Float): Float {
            val bo = buf[idx]
            val out = -inp + bo
            buf[idx] = inp + bo * 0.5f
            if (++idx >= buf.size) idx = 0
            return out
        }
    }

    private val combL = combTune.map { Comb((it * scale).toInt()) }
    private val combR = combTune.map { Comb(((it + spread) * scale).toInt()) }
    private val apL = apTune.map { AllPass((it * scale).toInt()) }
    private val apR = apTune.map { AllPass(((it + spread) * scale).toInt()) }

    /** Mono girişi işleyip ıslak (wet) stereo sinyali döndürür. */
    fun process(input: FloatArray): Pair<FloatArray, FloatArray> {
        val l = FloatArray(input.size)
        val r = FloatArray(input.size)
        for (i in input.indices) {
            val inp = input[i] * 0.015f
            var ol = 0f; var or = 0f
            for (c in combL) ol += c.process(inp)
            for (c in combR) or += c.process(inp)
            for (a in apL) ol = a.process(ol)
            for (a in apR) or = a.process(or)
            l[i] = ol; r[i] = or
        }
        return l to r
    }
}

/** ITU-R BS.1770 ses yüksekliği ölçümü (LUFS). */
object Loudness {
    fun integrated(channels: List<FloatArray>, sr: Int): Float {
        val n = channels[0].size
        val block = (0.4 * sr).toInt()
        val step = block / 4
        if (n < block) return -70f
        val sq = channels.map { ch ->
            val k = ch.copyOf()
            Biquad.highShelf(sr, 1681.974450955533, 3.999843853973347, 0.7071752369554196).processInPlace(k)
            Biquad.highPass(sr, 38.13547087602444, 0.5003270373238773).processInPlace(k)
            // önek toplam (prefix sum) ile hızlı blok enerjisi
            val ps = DoubleArray(n + 1)
            for (i in 0 until n) ps[i + 1] = ps[i] + k[i].toDouble() * k[i]
            ps
        }
        val blocks = ArrayList<Double>()
        var s = 0
        while (s + block <= n) {
            var z = 0.0
            for (ps in sq) z += (ps[s + block] - ps[s]) / block
            blocks.add(z)
            s += step
        }
        fun lufs(z: Double) = -0.691 + 10 * log10(max(z, 1e-12))
        val abs = blocks.filter { lufs(it) > -70.0 }
        if (abs.isEmpty()) return -70f
        val relThr = lufs(abs.average()) - 10.0
        val rel = abs.filter { lufs(it) > relThr }
        if (rel.isEmpty()) return -70f
        return lufs(rel.average()).toFloat()
    }
}

/** İleriyi gören (look-ahead) tepe sınırlayıcı. Çıkış asla [ceilingDb] değerini aşmaz. */
object Limiter {
    fun process(l: FloatArray, r: FloatArray, sr: Int, ceilingDb: Float = -1f, releaseMs: Float = 80f) {
        val n = l.size
        val ceil = dbToGain(ceilingDb)
        val req = FloatArray(n) { i ->
            val p = max(abs(l[i]), abs(r[i]))
            if (p > ceil) ceil / p else 1f
        }
        val la = max(1, (0.003f * sr).toInt())
        // Kayan minimum (±la)
        val held = slidingMin(req, la)
        // Kayan ortalama (±la): her örnek için kazanç <= gerekli kazanç garantilidir
        val ps = DoubleArray(n + 1)
        for (i in 0 until n) ps[i + 1] = ps[i] + held[i]
        val rel = timeCoef(releaseMs, sr)
        var g = 1f
        for (i in 0 until n) {
            val a = max(0, i - la); val b = min(n, i + la + 1)
            val smooth = ((ps[b] - ps[a]) / (b - a)).toFloat()
            val relaxed = g + (1f - g) * rel
            g = min(smooth, relaxed)
            l[i] *= g; r[i] *= g
            // sayısal güvenlik
            if (abs(l[i]) > ceil) l[i] = if (l[i] > 0) ceil else -ceil
            if (abs(r[i]) > ceil) r[i] = if (r[i] > 0) ceil else -ceil
        }
    }

    private fun slidingMin(x: FloatArray, radius: Int): FloatArray {
        val n = x.size
        val out = FloatArray(n)
        val dq = IntArray(n)
        var head = 0; var tail = 0
        var next = 0
        for (i in 0 until n) {
            val hi = min(n - 1, i + radius)
            while (next <= hi) {
                while (tail > head && x[dq[tail - 1]] >= x[next]) tail--
                dq[tail++] = next
                next++
            }
            while (dq[head] < i - radius) head++
            out[i] = x[dq[head]]
        }
        return out
    }
}
