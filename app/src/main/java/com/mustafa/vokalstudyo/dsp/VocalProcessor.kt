package com.mustafa.vokalstudyo.dsp

import kotlin.math.max
import kotlin.math.min
import kotlin.math.sqrt

/** Ton ve dinamik karakterini belirleyen hazır ayarlar. */
enum class Preset(
    val label: String,
    val description: String,
    val retuneMs: Float,
    val strength: Float,
    val humanize: Float,
    val reverb: Float,
    val presenceDb: Float,
    val airDb: Float,
    val mudCutDb: Float,
    val compRatio: Float,
    val compDepthDb: Float,
    val deEss: Float,
    val roomSize: Float,
    val damping: Float,
    val preDelayMs: Float,
) {
    NATURAL("Doğal", "En doğal ses: sadece detonlar düzeltilir, vibrato ve kayışlar korunur", 60f, 0.9f, 1.0f, 0.25f, 1.5f, 2.0f, -1.5f, 2.5f, 5f, 0.5f, 0.62f, 0.5f, 25f),
    POP("Pop", "Parlak ve temiz; tam akort, yine de doğal", 40f, 1.0f, 0.85f, 0.3f, 2.5f, 3.5f, -2.5f, 3.5f, 7f, 0.6f, 0.72f, 0.45f, 35f),
    RAP("Rap / Trap", "Belirgin autotune, sıkı ve önde", 15f, 1.0f, 0.4f, 0.18f, 3.0f, 3.0f, -3f, 5f, 9f, 0.7f, 0.5f, 0.6f, 15f),
    ROBOT("Robotik", "Bilerek robotik: T-Pain efekti", 0f, 1.0f, 0.0f, 0.3f, 2.0f, 3.0f, -2f, 4f, 8f, 0.6f, 0.7f, 0.5f, 30f),
}

data class ProcessSettings(
    val preset: Preset = Preset.NATURAL,
    /** null = otomatik ton tespiti. */
    val manualKey: MusicalKey? = null,
    val retuneMs: Float = preset.retuneMs,
    val strength: Float = preset.strength,
    val humanize: Float = preset.humanize,
    val reverb: Float = preset.reverb,
    val noiseReduction: Boolean = true,
    val targetLufs: Float = -14f,
)

class ProcessResult(
    val left: FloatArray,
    val right: FloatArray,
    val sampleRate: Int,
    val key: MusicalKey,
    val keyWasDetected: Boolean,
    val avgDeviationCents: Float,
    val noteCount: Int,
    val inMidi: FloatArray,
    val outMidi: FloatArray,
    val frameSeconds: Float,
    val loudnessLufs: Float,
    val noiseReduced: Boolean,
)

/** Ham vokal kaydını analiz edip autotune + mastering zincirinden geçirir. */
object VocalProcessor {

    fun process(
        input: FloatArray,
        sr: Int,
        settings: ProcessSettings,
        progress: (Float, String) -> Unit = { _, _ -> },
    ): ProcessResult {
        require(input.isNotEmpty()) { "Boş kayıt" }
        val p = settings.preset

        // 0) DC temizliği + ön seviye ayarı
        progress(0.02f, "Kayıt hazırlanıyor…")
        var x = input.copyOf()
        Biquad.highPass(sr, 30.0).processInPlace(x)
        normalizePeak(x, -3f)

        // 1) Gürültü azaltma
        var noiseReduced = false
        if (settings.noiseReduction) {
            progress(0.08f, "Arka plan gürültüsü temizleniyor…")
            val nr = NoiseReducer.process(x)
            noiseReduced = nr !== x && !nr.contentEquals(x)
            x = nr
        }

        // 2) Perde analizi + ton tespiti
        progress(0.25f, "Ses perdesi analiz ediliyor…")
        val track = PitchDetector.detect(x, sr)
        progress(0.40f, "Şarkının tonu bulunuyor…")
        val detected = KeyDetector.detect(track)
        val key = settings.manualKey ?: detected ?: MusicalKey(0, ScaleType.CHROMATIC)

        // 3) Autotune
        progress(0.45f, "Autotune uygulanıyor…")
        val corr = PitchCorrector.compute(
            track, key,
            TuneSettings(settings.retuneMs, settings.strength.coerceIn(0f, 1f), settings.humanize.coerceIn(0f, 1f)),
        )
        x = Psola.process(x, track, corr.ratio)

        // 4) EQ
        progress(0.62f, "Ekolayzır ve netlik ayarlanıyor…")
        Gate.process(x, sr)
        Biquad.highPass(sr, 85.0, 0.7071).processInPlace(x)
        Biquad.peaking(sr, 320.0, 1.0, p.mudCutDb.toDouble()).processInPlace(x)
        Biquad.peaking(sr, 3200.0, 0.9, p.presenceDb.toDouble()).processInPlace(x)
        Biquad.highShelf(sr, 10000.0, p.airDb.toDouble()).processInPlace(x)

        // 5) De-esser
        progress(0.70f, "Sert 's' sesleri yumuşatılıyor…")
        DeEsser.process(x, sr, p.deEss)

        // 6) Kompresör (eşik, sesin aktif seviyesine göre otomatik)
        progress(0.76f, "Kompresör uygulanıyor…")
        val active = frameRmsDb(x, sr / 20).filter { it > -60f }.toFloatArray()
        val activeDb = if (active.isEmpty()) -20f else percentile(active, 0.6f)
        Compressor.process(x, sr, activeDb - p.compDepthDb + 3f, p.compRatio, 8f, 120f)

        // 7) Reverb (stereo)
        progress(0.82f, "Stüdyo reverb'ü ekleniyor…")
        val tail = if (settings.reverb > 0.01f) (sr * (1.0f + 1.5f * p.roomSize)).toInt() else 0
        val dry = x.copyOf(x.size + tail)
        val left: FloatArray
        val right: FloatArray
        if (settings.reverb > 0.01f) {
            val pre = (p.preDelayMs * 0.001f * sr).toInt()
            val send = FloatArray(dry.size)
            for (i in dry.indices) if (i - pre >= 0) send[i] = dry[i - pre]
            Biquad.highPass(sr, 250.0).processInPlace(send)
            Biquad.lowPass(sr, 7500.0).processInPlace(send)
            val (wl, wr) = Reverb(sr, p.roomSize, p.damping).process(send)
            val wet = settings.reverb.coerceIn(0f, 1f) * 1.6f
            left = FloatArray(dry.size) { dry[it] + wl[it] * wet }
            right = FloatArray(dry.size) { dry[it] + wr[it] * wet }
        } else {
            left = dry
            right = dry.copyOf()
        }

        // 8) Ses yüksekliği (LUFS) + limiter
        progress(0.90f, "Mastering: ses yüksekliği ayarlanıyor…")
        var lufs = Loudness.integrated(listOf(left, right), sr)
        repeat(2) {
            val gainDb = min(settings.targetLufs - lufs, 30f)
            val g = dbToGain(gainDb)
            for (i in left.indices) { left[i] *= g; right[i] *= g }
            Limiter.process(left, right, sr, -1f)
            lufs = Loudness.integrated(listOf(left, right), sr)
            if (lufs > settings.targetLufs - 0.7f) return@repeat
        }

        val (l, r) = trimTail(left, right, input.size)
        progress(1f, "Tamamlandı")
        return ProcessResult(
            l, r, sr, key, settings.manualKey == null && detected != null,
            corr.avgDeviationCents, corr.noteCount, corr.inMidi, corr.outMidi,
            track.hop.toFloat() / sr, lufs, noiseReduced,
        )
    }

    private fun normalizePeak(x: FloatArray, db: Float) {
        val pk = peak(x)
        if (pk < 1e-6f) return
        val g = dbToGain(db) / pk
        for (i in x.indices) x[i] *= g
    }

    /** Reverb kuyruğundaki tamamen sessiz kısmı kırp. */
    private fun trimTail(l: FloatArray, r: FloatArray, minLen: Int): Pair<FloatArray, FloatArray> {
        val thr = dbToGain(-70f)
        var end = l.size
        while (end > minLen && max(kotlin.math.abs(l[end - 1]), kotlin.math.abs(r[end - 1])) < thr) end--
        if (end == l.size) return l to r
        // kısa bir yumuşak bitiş
        val out = end
        return l.copyOf(out) to r.copyOf(out)
    }

    internal fun rms(x: FloatArray): Float {
        var s = 0.0
        for (v in x) s += v.toDouble() * v
        return sqrt(s / max(1, x.size)).toFloat()
    }
}
