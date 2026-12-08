package com.mustafa.vokalstudyo.audio

import android.annotation.SuppressLint
import android.content.Context
import android.media.AudioFormat
import android.media.AudioManager
import android.media.AudioRecord
import android.media.MediaRecorder
import com.mustafa.vokalstudyo.dsp.FloatArrayBuilder
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.isActive
import kotlinx.coroutines.withContext
import kotlin.coroutines.coroutineContext
import kotlin.math.abs
import kotlin.math.max

/** Mikrofon kaydı: 44.1 kHz, mono, otomatik kazanç kontrolü olmadan (mümkünse). */
class Recorder(private val context: Context) {
    val sampleRate = 44100

    private val _level = MutableStateFlow(0f)
    val level: StateFlow<Float> = _level

    private val _seconds = MutableStateFlow(0f)
    val seconds: StateFlow<Float> = _seconds

    @Volatile
    private var stopRequested = false

    fun stop() {
        stopRequested = true
    }

    /** Durdurulana kadar kayıt yapar ve kaydı döndürür. Coroutine iptal edilirse de durur. */
    @SuppressLint("MissingPermission")
    suspend fun record(): FloatArray = withContext(Dispatchers.IO) {
        stopRequested = false
        _seconds.value = 0f
        val minBuf = AudioRecord.getMinBufferSize(sampleRate, AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_16BIT)
        val bufSize = max(minBuf, sampleRate / 5 * 2)
        val record = createRecord(bufSize)
        val out = FloatArrayBuilder(sampleRate * 60)
        val chunk = ShortArray(1024)
        try {
            record.startRecording()
            while (!stopRequested && coroutineContext.isActive) {
                val read = record.read(chunk, 0, chunk.size)
                if (read <= 0) continue
                var pk = 0f
                for (i in 0 until read) {
                    val v = chunk[i] / 32768f
                    out.add(v)
                    val a = abs(v)
                    if (a > pk) pk = a
                }
                _level.value = max(pk, _level.value * 0.85f)
                _seconds.value = out.size.toFloat() / sampleRate
                if (out.size > sampleRate * 60 * 10) break // en fazla 10 dakika
            }
        } finally {
            runCatching { record.stop() }
            record.release()
            _level.value = 0f
        }
        // Kaydın başındaki ilk 60 ms'yi at (tuş sesi / mikrofon açılma tıkırtısı)
        val all = out.toArray()
        val skip = minOf(all.size, (0.06f * sampleRate).toInt())
        all.copyOfRange(skip, all.size)
    }

    @SuppressLint("MissingPermission")
    private fun createRecord(bufSize: Int): AudioRecord {
        val am = context.getSystemService(Context.AUDIO_SERVICE) as AudioManager
        val unprocessed = am.getProperty(AudioManager.PROPERTY_SUPPORT_AUDIO_SOURCE_UNPROCESSED) == "true"
        val sources = buildList {
            if (unprocessed) add(MediaRecorder.AudioSource.UNPROCESSED)
            add(MediaRecorder.AudioSource.VOICE_RECOGNITION)
            add(MediaRecorder.AudioSource.MIC)
        }
        for (src in sources) {
            val r = AudioRecord(src, sampleRate, AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_16BIT, bufSize)
            if (r.state == AudioRecord.STATE_INITIALIZED) return r
            r.release()
        }
        error("Mikrofon açılamadı")
    }
}
