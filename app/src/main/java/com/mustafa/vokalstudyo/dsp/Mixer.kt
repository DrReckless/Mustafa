package com.mustafa.vokalstudyo.dsp

import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min
import kotlin.math.tanh

/** Son mastering karakterleri. */
enum class MasterStyle(val label: String, val description: String) {
    BALANCED("Dengeli", "Doğal ve dengeli; her türe uyar"),
    WARM("Sıcak", "Yumuşak tizler, dolgun alt frekanslar"),
    BRIGHT("Parlak", "Net, açık ve havadar"),
    PUNCHY("Güçlü", "Daha yüksek ses, vurucu ve sıkı"),
}

data class MixSettings(
    /** Vokal seviyesi (dB, 0 = varsayılan denge). */
    val vocalDb: Float = 0f,
    /** Beat seviyesi (dB, 0 = varsayılan denge). */
    val beatDb: Float = 0f,
    /** Elle senkron düzeltmesi (ms). Pozitif = vokal daha geç. */
    val offsetMs: Float = 0f,
    val style: MasterStyle = MasterStyle.BALANCED,
    /** Mastering yoğunluğu 0..1 */
    val intensity: Float = 0.6f,
)

class MixResult(val left: FloatArray, val right: FloatArray, val lufs: Float)

/** Vokal + beat miksi ve son mastering. */
object Mixer {
    /** Beat'in vokale göre varsayılan seviyesi: vokal ~3 dB önde. */
    private const val BEAT_LUFS = -19f

    /**
     * @param vocalL/vocalR  vokal (işlenmiş ya da ham), [VocalProcessor.VOCAL_LUFS] seviyesinde
     * @param recordOffset   beat üzerine kayıtta ölçülen gecikme (örnek): vokalin 0. örneği beat'in bu örneğine denk gelir
     */
    fun render(
        vocalL: FloatArray,
        vocalR: FloatArray,
        beat: Beat?,
        recordOffset: Int,
        sr: Int,
        mix: MixSettings,
    ): MixResult {
        val l: FloatArray
        val r: FloatArray
        if (beat == null) {
            val g = dbToGain(mix.vocalDb)
            l = FloatArray(vocalL.size) { vocalL[it] * g }
            r = FloatArray(vocalR.size) { vocalR[it] * g }
        } else {
            val off = recordOffset + (mix.offsetMs * 0.001f * sr).toInt()
            val vocalEnd = off + vocalL.size
            // Vokal bittikten sonra beat'i 4 sn daha çal ve yavaşça kıs
            val len = max(1, min(beat.left.size, vocalEnd + 4 * sr))
            l = FloatArray(len); r = FloatArray(len)
            val beatLufs = beatLoudness(beat)
            val gb = dbToGain(BEAT_LUFS - beatLufs + mix.beatDb)
            for (i in 0 until len) { l[i] = beat.left[i] * gb; r[i] = beat.right[i] * gb }
            val gv = dbToGain(mix.vocalDb)
            for (k in vocalL.indices) {
                val i = k + off
                if (i < 0) continue
                if (i >= len) break
                l[i] += vocalL[k] * gv; r[i] += vocalR[k] * gv
            }
            if (len < beat.left.size) {
                val fade = min(len, 3 * sr)
                for (j in 0 until fade) {
                    val g = j.toFloat() / fade
                    l[len - 1 - j] *= g; r[len - 1 - j] *= g
                }
            }
        }
        val lufs = master(l, r, sr, mix.style, mix.intensity.coerceIn(0f, 1f))
        return MixResult(l, r, lufs)
    }

    private var cachedBeat: Beat? = null
    private var cachedLufs = 0f

    @Synchronized
    private fun beatLoudness(beat: Beat): Float {
        if (cachedBeat !== beat) {
            cachedLufs = Loudness.integrated(listOf(beat.left, beat.right), beat.sampleRate)
            cachedBeat = beat
        }
        return cachedLufs
    }

    /** Mastering zinciri: bus kompresör → karakter EQ → (sıcak) doyum → LUFS → limiter. */
    fun master(l: FloatArray, r: FloatArray, sr: Int, style: MasterStyle, k: Float): Float {
        Biquad.highPass(sr, 28.0).let { a -> Biquad.highPass(sr, 28.0).let { b -> a.processInPlace(l); b.processInPlace(r) } }

        // Bağlı (stereo) bus kompresör: parçaları birbirine "yapıştırır"
        val pre = Loudness.integrated(listOf(l, r), sr)
        val ratio = if (style == MasterStyle.PUNCHY) 2.5f + 1.5f * k else 1.6f + 0.8f * k
        busCompress(l, r, sr, pre + 4f, ratio, if (style == MasterStyle.PUNCHY) 15f else 30f, 200f)

        fun eq(make: () -> Biquad) { val a = make(); val b = make(); a.processInPlace(l); b.processInPlace(r) }
        when (style) {
            MasterStyle.BALANCED -> {
                eq { Biquad.highShelf(sr, 10000.0, 1.0 * k) }
                eq { Biquad.peaking(sr, 250.0, 0.8, -0.8 * k) }
            }
            MasterStyle.WARM -> {
                eq { Biquad.lowShelf(sr, 140.0, 2.5 * k) }
                eq { Biquad.highShelf(sr, 8000.0, -1.8 * k) }
                val drive = 1f + 0.8f * k
                for (i in l.indices) { l[i] = sat(l[i], drive); r[i] = sat(r[i], drive) }
            }
            MasterStyle.BRIGHT -> {
                eq { Biquad.highShelf(sr, 7500.0, 3.0 * k) }
                eq { Biquad.peaking(sr, 3000.0, 0.8, 1.2 * k) }
                eq { Biquad.lowShelf(sr, 100.0, -1.0 * k) }
            }
            MasterStyle.PUNCHY -> {
                eq { Biquad.lowShelf(sr, 80.0, 2.0 * k) }
                eq { Biquad.peaking(sr, 400.0, 0.9, -1.2 * k) }
                eq { Biquad.highShelf(sr, 10000.0, 1.8 * k) }
            }
        }
        val target = if (style == MasterStyle.PUNCHY) -14f + 3f * k else -14f
        var lufs = Loudness.integrated(listOf(l, r), sr)
        repeat(2) {
            val g = dbToGain(min(target - lufs, 30f))
            for (i in l.indices) { l[i] *= g; r[i] *= g }
            Limiter.process(l, r, sr, -1f)
            lufs = Loudness.integrated(listOf(l, r), sr)
            if (lufs > target - 0.7f) return lufs
        }
        return lufs
    }

    /** Hafif tüp/bant doyumu (seviye korunur). */
    private fun sat(x: Float, drive: Float): Float = tanh(x * drive) / drive

    private fun busCompress(l: FloatArray, r: FloatArray, sr: Int, thrDb: Float, ratio: Float, atkMs: Float, relMs: Float) {
        val atk = timeCoef(atkMs, sr); val rel = timeCoef(relMs, sr)
        var env = 0f
        for (i in l.indices) {
            val p = max(l[i] * l[i], r[i] * r[i])
            env += (p - env) * (if (p > env) atk else rel)
            val lev = 10f * kotlin.math.log10(max(env, 1e-12f))
            val over = lev - thrDb
            if (over > 0f) {
                val g = dbToGain(-over * (1f - 1f / ratio))
                l[i] *= g; r[i] *= g
            }
        }
    }

    /** Görselleştirme için: sinyaldeki en yüksek mutlak değer. */
    fun peakOf(l: FloatArray, r: FloatArray): Float {
        var p = 0f
        for (i in l.indices) { val a = max(abs(l[i]), abs(r[i])); if (a > p) p = a }
        return p
    }
}
