package com.mustafa.vokalstudyo.dsp

import kotlin.math.max
import kotlin.math.min

/** Bir efekt paketinin tüm parametreleri. */
data class PresetParams(
    val retuneMs: Float,
    val strength: Float,
    val humanize: Float,
    val reverb: Float,
    val presenceDb: Float = 2f,
    val airDb: Float = 3f,
    val mudCutDb: Float = -2f,
    val compRatio: Float = 3.5f,
    val compDepthDb: Float = 7f,
    val deEss: Float = 0.6f,
    val roomSize: Float = 0.7f,
    val damping: Float = 0.5f,
    val preDelayMs: Float = 30f,
    /** Üst armoni (dizide üçlü yukarı) seviyesi 0..1 */
    val harmony: Float = 0f,
    /** Alt armoni (dizide dörtlü aşağı) seviyesi 0..1 */
    val harmonyLow: Float = 0f,
    /** Ses katlama (doubler) seviyesi 0..1 */
    val doubler: Float = 0f,
    /** Eko (delay) seviyesi 0..1 */
    val echo: Float = 0f,
    /** Telefon / lo-fi efekti 0..1 */
    val lofi: Float = 0f,
)

/** Hazır efekt paketleri. */
enum class Preset(val label: String, val description: String, val p: PresetParams) {
    NATURAL("Doğal", "En doğal ses: sadece detonlar düzeltilir, vibrato ve kayışlar korunur",
        PresetParams(60f, 0.9f, 1.0f, 0.25f, 1.5f, 2.0f, -1.5f, 2.5f, 5f, 0.5f, 0.62f, 0.5f, 25f)),
    POP("Pop", "Parlak ve temiz; tam akort, yine de doğal",
        PresetParams(40f, 1.0f, 0.85f, 0.3f, 2.5f, 3.5f, -2.5f, 3.5f, 7f, 0.6f, 0.72f, 0.45f, 35f, doubler = 0.15f)),
    RAP("Rap / Trap", "Belirgin autotune, sıkı ve önde",
        PresetParams(15f, 1.0f, 0.4f, 0.18f, 3.0f, 3.0f, -3f, 5f, 9f, 0.7f, 0.5f, 0.6f, 15f, doubler = 0.2f, echo = 0.12f)),
    ROBOT("Robotik", "Bilerek robotik: klasik sert autotune efekti",
        PresetParams(0f, 1.0f, 0.0f, 0.3f, 2.0f, 3.0f, -2f, 4f, 8f, 0.6f, 0.7f, 0.5f, 30f)),
    HARMONY("Armoni", "Sesine otomatik üçlü armoni eklenir",
        PresetParams(35f, 1.0f, 0.8f, 0.32f, 2.5f, 3.5f, -2.5f, 3.5f, 7f, 0.6f, 0.75f, 0.45f, 35f, harmony = 0.45f, doubler = 0.25f)),
    CHOIR("Koro", "Geniş, katmanlı ve dolgun nakarat sesi",
        PresetParams(30f, 1.0f, 0.75f, 0.45f, 2.0f, 3.5f, -2.5f, 3f, 7f, 0.6f, 0.86f, 0.4f, 40f, harmony = 0.35f, harmonyLow = 0.3f, doubler = 0.5f)),
    ECHO("Eko (R&B)", "Tempoya uygun yankılar, yumuşak ve akıcı",
        PresetParams(35f, 1.0f, 0.8f, 0.3f, 2.0f, 3.0f, -2f, 3f, 6f, 0.6f, 0.7f, 0.55f, 30f, doubler = 0.15f, echo = 0.35f)),
    LOFI("Telefon / Lo-fi", "Eski radyo ya da telefon hattı sesi",
        PresetParams(40f, 1.0f, 0.75f, 0.12f, 1f, 0f, -1f, 4f, 8f, 0.3f, 0.5f, 0.6f, 15f, echo = 0.15f, lofi = 0.85f)),
}

data class ProcessSettings(
    val preset: Preset = Preset.NATURAL,
    /** null = otomatik ton tespiti (önce beat'ten, yoksa sesten). */
    val manualKey: MusicalKey? = null,
    val retuneMs: Float = preset.p.retuneMs,
    val strength: Float = preset.p.strength,
    val humanize: Float = preset.p.humanize,
    val reverb: Float = preset.p.reverb,
    val harmony: Float = max(preset.p.harmony, preset.p.harmonyLow),
    val doubler: Float = preset.p.doubler,
    val echo: Float = preset.p.echo,
    val noiseReduction: Boolean = true,
)

/** İşlenmiş (henüz master edilmemiş) stereo vokal ve analiz bilgileri. */
class VocalResult(
    val left: FloatArray,
    val right: FloatArray,
    val sampleRate: Int,
    val key: MusicalKey,
    val keySource: KeySource,
    val avgDeviationCents: Float,
    val noteCount: Int,
    val inMidi: FloatArray,
    val outMidi: FloatArray,
    val frameSeconds: Float,
    val noiseReduced: Boolean,
)

enum class KeySource(val label: String) { MANUAL("elle"), BEAT("beat'ten"), VOICE("sesten"), NONE("kromatik") }

/** Ham vokal kaydını analiz edip autotune + efekt zincirinden geçirir. */
object VocalProcessor {
    /** İşlenmiş vokalin mikse girmeden önceki ses yüksekliği. */
    const val VOCAL_LUFS = -16f

    fun process(
        input: FloatArray,
        sr: Int,
        settings: ProcessSettings,
        beat: Beat? = null,
        progress: (Float, String) -> Unit = { _, _ -> },
    ): VocalResult {
        require(input.isNotEmpty()) { "Boş kayıt" }
        val p = settings.preset.p

        progress(0.02f, "Kayıt hazırlanıyor…")
        var x = input.copyOf()
        Biquad.highPass(sr, 30.0).processInPlace(x)
        normalizePeak(x, -3f)

        var noiseReduced = false
        if (settings.noiseReduction) {
            progress(0.06f, "Arka plan gürültüsü temizleniyor…")
            val nr = NoiseReducer.process(x)
            noiseReduced = !nr.contentEquals(x)
            x = nr
        }

        progress(0.18f, "Ses perdesi analiz ediliyor…")
        val track = PitchDetector.detect(x, sr)
        progress(0.30f, "Şarkının tonu bulunuyor…")
        val (key, source) = when {
            settings.manualKey != null -> settings.manualKey to KeySource.MANUAL
            beat?.key != null -> beat.key to KeySource.BEAT
            else -> KeyDetector.detect(track)?.let { it to KeySource.VOICE } ?: (MusicalKey(0, ScaleType.CHROMATIC) to KeySource.NONE)
        }

        progress(0.35f, "Autotune uygulanıyor…")
        val corr = PitchCorrector.compute(
            track, key,
            TuneSettings(settings.retuneMs, settings.strength.coerceIn(0f, 1f), settings.humanize.coerceIn(0f, 1f)),
        )
        x = Psola.process(x, track, corr.ratio)

        progress(0.50f, "Ekolayzır ve netlik ayarlanıyor…")
        Gate.process(x, sr)
        Biquad.highPass(sr, 85.0, 0.7071).processInPlace(x)
        Biquad.peaking(sr, 320.0, 1.0, p.mudCutDb.toDouble()).processInPlace(x)
        Biquad.peaking(sr, 3200.0, 0.9, p.presenceDb.toDouble()).processInPlace(x)
        Biquad.highShelf(sr, 10000.0, p.airDb.toDouble()).processInPlace(x)
        DeEsser.process(x, sr, p.deEss)

        progress(0.56f, "Kompresör uygulanıyor…")
        val active = frameRmsDb(x, sr / 20).filter { it > -60f }.toFloatArray()
        val activeDb = if (active.isEmpty()) -20f else percentile(active, 0.6f)
        Compressor.process(x, sr, activeDb - p.compDepthDb + 3f, p.compRatio, 8f, 120f)
        VocalFx.lofi(x, sr, p.lofi)

        // Stereo: ana ses ortada
        val tailLen = (sr * (1.0f + 1.5f * p.roomSize)).toInt() + if (settings.echo > 0f) 2 * sr else 0
        val left = x.copyOf(x.size + tailLen)
        val right = x.copyOf(x.size + tailLen)

        // Armoni
        val harm = settings.harmony.coerceIn(0f, 1f)
        if (harm > 0.01f) {
            progress(0.62f, "Armoni sesleri oluşturuluyor…")
            val ref = max(p.harmony, p.harmonyLow)
            // Paket armoni içermiyorsa kaydırıcı yalnızca üçlü yukarı armoni ekler
            val hiLevel = if (ref <= 0f) harm else harm * p.harmony / ref
            val loLevel = if (ref <= 0f) 0f else harm * p.harmonyLow / ref
            if (hiLevel > 0.01f) {
                val up = VocalFx.harmony(x, track, corr, key, 2)
                VocalFx.mixInto(left, right, up, hiLevel * 0.8f, -0.35f)
                if (settings.doubler > 0.2f) {
                    val up2 = VocalFx.doubleTrack(up, PitchTrack(sr, track.hop, FloatArray(track.frames)), corr, 6f, 18f, 3)
                    VocalFx.mixInto(left, right, up2, hiLevel * 0.6f, 0.35f)
                }
            }
            if (loLevel > 0.01f) {
                val down = VocalFx.harmony(x, track, corr, key, -3)
                VocalFx.mixInto(left, right, down, loLevel * 0.8f, 0.3f)
            }
        }

        // Ses katlama
        val dbl = settings.doubler.coerceIn(0f, 1f)
        if (dbl > 0.01f) {
            progress(0.72f, "Ses katlanıyor…")
            val a = VocalFx.doubleTrack(x, track, corr, 9f, 17f, 1)
            val b = VocalFx.doubleTrack(x, track, corr, -8f, 27f, 2)
            VocalFx.mixInto(left, right, a, dbl * 0.55f, -0.9f)
            VocalFx.mixInto(left, right, b, dbl * 0.55f, 0.9f)
        }

        // Eko
        if (settings.echo > 0.01f) {
            progress(0.80f, "Eko ekleniyor…")
            val bpm = beat?.bpm?.takeIf { it > 40f } ?: 90f
            VocalFx.echo(left, right, sr, 0.75f * 60f / bpm, 0.38f, settings.echo.coerceIn(0f, 1f) * 0.9f)
        }

        // Reverb
        if (settings.reverb > 0.01f) {
            progress(0.86f, "Stüdyo reverb'ü ekleniyor…")
            val pre = (p.preDelayMs * 0.001f * sr).toInt()
            val send = FloatArray(left.size)
            for (i in left.indices) if (i - pre >= 0) send[i] = (left[i - pre] + right[i - pre]) * 0.5f
            Biquad.highPass(sr, 250.0).processInPlace(send)
            Biquad.lowPass(sr, 7500.0).processInPlace(send)
            val (wl, wr) = Reverb(sr, p.roomSize, p.damping).process(send)
            val wet = settings.reverb.coerceIn(0f, 1f) * 1.6f
            for (i in left.indices) { left[i] += wl[i] * wet; right[i] += wr[i] * wet }
        }

        progress(0.93f, "Seviyeler ayarlanıyor…")
        val lufs = Loudness.integrated(listOf(left, right), sr)
        val g = dbToGain(min(VOCAL_LUFS - lufs, 30f))
        for (i in left.indices) { left[i] *= g; right[i] *= g }
        val (l, r) = trimTail(left, right, input.size)
        return VocalResult(
            l, r, sr, key, source, corr.avgDeviationCents, corr.noteCount,
            corr.inMidi, corr.outMidi, track.hop.toFloat() / sr, noiseReduced,
        )
    }

    private fun normalizePeak(x: FloatArray, db: Float) {
        val pk = peak(x)
        if (pk < 1e-6f) return
        val g = dbToGain(db) / pk
        for (i in x.indices) x[i] *= g
    }

    private fun trimTail(l: FloatArray, r: FloatArray, minLen: Int): Pair<FloatArray, FloatArray> {
        val thr = dbToGain(-75f)
        var end = l.size
        while (end > minLen && max(kotlin.math.abs(l[end - 1]), kotlin.math.abs(r[end - 1])) < thr) end--
        return if (end == l.size) l to r else l.copyOf(end) to r.copyOf(end)
    }
}
