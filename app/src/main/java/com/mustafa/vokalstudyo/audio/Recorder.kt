package com.mustafa.vokalstudyo.audio

import android.annotation.SuppressLint
import android.content.Context
import android.media.AudioAttributes
import android.media.AudioFormat
import android.media.AudioManager
import android.media.AudioRecord
import android.media.AudioTimestamp
import android.media.AudioTrack
import android.media.MediaRecorder
import com.mustafa.vokalstudyo.dsp.Beat
import com.mustafa.vokalstudyo.dsp.FloatArrayBuilder
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.isActive
import kotlinx.coroutines.withContext
import kotlin.concurrent.thread
import kotlin.coroutines.coroutineContext
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.roundToInt

/**
 * Bir kayıt denemesi.
 * @param beatOffset Vokalin 0. örneğinin beat'te denk geldiği örnek (beat yoksa 0).
 * @param measured   Gecikme cihazın zaman damgalarıyla ölçüldüyse true, tahminse false.
 */
class Take(val data: FloatArray, val beatOffset: Int, val measured: Boolean)

/** Mikrofon kaydı (44.1 kHz mono). Beat verilirse aynı anda kulaklıktan çalar ve gecikmeyi ölçer. */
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

    @SuppressLint("MissingPermission")
    suspend fun record(beat: Beat? = null): Take = withContext(Dispatchers.IO) {
        stopRequested = false
        _seconds.value = 0f
        val minBuf = AudioRecord.getMinBufferSize(sampleRate, AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_16BIT)
        val record = createRecord(max(minBuf, sampleRate / 5 * 2))
        val out = FloatArrayBuilder(sampleRate * 60)
        val chunk = ShortArray(1024)
        var track: AudioTrack? = null
        var player: Thread? = null
        var offset = 0
        var measured = false
        var recStartNs = 0L
        var playStartNs = 0L
        try {
            recStartNs = System.nanoTime()
            record.startRecording()
            if (beat != null) {
                track = createTrack()
                playStartNs = System.nanoTime()
                track.play()
                val t = track
                player = thread(name = "beat") {
                    val frames = 2048
                    val buf = FloatArray(frames * 2)
                    var pos = 0
                    while (!stopRequested && pos < beat.left.size) {
                        val end = minOf(beat.left.size, pos + frames)
                        var k = 0
                        for (i in pos until end) { buf[k++] = beat.left[i]; buf[k++] = beat.right[i] }
                        t.write(buf, 0, k, AudioTrack.WRITE_BLOCKING)
                        pos = end
                    }
                    if (pos >= beat.left.size) {
                        Thread.sleep(300)
                        stopRequested = true // beat bitti -> kayıt da biter
                    }
                }
            }
            val tsTrack = AudioTimestamp()
            val tsRec = AudioTimestamp()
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
                // Beat ile vokal arasındaki gecikmeyi cihaz zaman damgalarından ölç
                if (track != null && !measured && out.size > sampleRate / 2) {
                    if (track.getTimestamp(tsTrack) && tsTrack.framePosition > 0 &&
                        record.getTimestamp(tsRec, AudioTimestamp.TIMEBASE_MONOTONIC) == AudioRecord.SUCCESS
                    ) {
                        val beatT0 = tsTrack.nanoTime - tsTrack.framePosition * 1_000_000_000L / sampleRate
                        val recT0 = tsRec.nanoTime - tsRec.framePosition * 1_000_000_000L / sampleRate
                        val o = ((recT0 - beatT0) * sampleRate / 1e9).roundToInt()
                        if (abs(o) < sampleRate * 2) { offset = o; measured = true }
                    }
                }
                if (out.size > sampleRate * 60 * 10) break // en fazla 10 dakika
            }
        } finally {
            stopRequested = true
            player?.join(1000)
            track?.let { runCatching { it.pause(); it.flush(); it.stop() }; it.release() }
            runCatching { record.stop() }
            record.release()
            _level.value = 0f
        }
        if (beat != null && !measured) {
            // Tahmin: başlatma zamanları farkı - tipik toplam ses gecikmesi (~150 ms)
            offset = ((recStartNs - playStartNs) * sampleRate / 1e9).roundToInt() - (0.15f * sampleRate).toInt()
        }
        // Kaydın başındaki ilk 60 ms'yi at (tuş sesi / mikrofon açılma tıkırtısı)
        val all = out.toArray()
        val skip = minOf(all.size, (0.06f * sampleRate).toInt())
        Take(all.copyOfRange(skip, all.size), offset + skip, measured)
    }

    private fun createTrack(): AudioTrack {
        val minBuf = AudioTrack.getMinBufferSize(sampleRate, AudioFormat.CHANNEL_OUT_STEREO, AudioFormat.ENCODING_PCM_FLOAT)
        return AudioTrack.Builder()
            .setAudioAttributes(
                AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_MEDIA)
                    .setContentType(AudioAttributes.CONTENT_TYPE_MUSIC).build(),
            )
            .setAudioFormat(
                AudioFormat.Builder().setEncoding(AudioFormat.ENCODING_PCM_FLOAT).setSampleRate(sampleRate)
                    .setChannelMask(AudioFormat.CHANNEL_OUT_STEREO).build(),
            )
            .setBufferSizeInBytes(max(minBuf, 4096 * 8))
            .setTransferMode(AudioTrack.MODE_STREAM)
            .build()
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
