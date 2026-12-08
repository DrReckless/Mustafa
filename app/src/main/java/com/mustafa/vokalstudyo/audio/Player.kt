package com.mustafa.vokalstudyo.audio

import android.media.AudioAttributes
import android.media.AudioFormat
import android.media.AudioTrack
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlin.concurrent.thread

/**
 * Önce/sonra (A/B) karşılaştırmalı oynatıcı. Çalarken kaynaklar arasında anında geçiş yapılabilir;
 * oynatma konumu korunur.
 */
class Player(private val sampleRate: Int = 44100) {
    private var original: FloatArray? = null
    private var processedL: FloatArray? = null
    private var processedR: FloatArray? = null

    @Volatile var useProcessed = true
    @Volatile private var playing = false
    @Volatile private var seekTo = -1

    private val _position = MutableStateFlow(0)
    val position: StateFlow<Int> = _position
    private val _isPlaying = MutableStateFlow(false)
    val isPlaying: StateFlow<Boolean> = _isPlaying

    private var worker: Thread? = null

    fun setSources(original: FloatArray?, left: FloatArray?, right: FloatArray?) {
        stop()
        this.original = original
        processedL = left
        processedR = right
        _position.value = 0
    }

    fun length(): Int = if (useProcessed && processedL != null) processedL!!.size else original?.size ?: 0

    fun seekFraction(f: Float) {
        val p = (length() * f.coerceIn(0f, 1f)).toInt()
        _position.value = p
        if (playing) seekTo = p
    }

    fun toggle() = if (playing) pause() else play()

    fun play() {
        if (playing || (original == null && processedL == null)) return
        if (_position.value >= length() - 100) _position.value = 0
        playing = true
        _isPlaying.value = true
        worker = thread(name = "player") { loop() }
    }

    fun pause() {
        playing = false
        worker?.join(500)
        worker = null
        _isPlaying.value = false
    }

    fun stop() {
        pause()
        _position.value = 0
    }

    private fun loop() {
        val minBuf = AudioTrack.getMinBufferSize(sampleRate, AudioFormat.CHANNEL_OUT_STEREO, AudioFormat.ENCODING_PCM_FLOAT)
        val track = AudioTrack.Builder()
            .setAudioAttributes(
                AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_MEDIA)
                    .setContentType(AudioAttributes.CONTENT_TYPE_MUSIC).build(),
            )
            .setAudioFormat(
                AudioFormat.Builder().setEncoding(AudioFormat.ENCODING_PCM_FLOAT).setSampleRate(sampleRate)
                    .setChannelMask(AudioFormat.CHANNEL_OUT_STEREO).build(),
            )
            .setBufferSizeInBytes(maxOf(minBuf, 4096 * 8))
            .setTransferMode(AudioTrack.MODE_STREAM)
            .build()
        val frames = 1024
        val buf = FloatArray(frames * 2)
        var pos = _position.value
        try {
            track.play()
            while (playing) {
                if (seekTo >= 0) { pos = seekTo; seekTo = -1 }
                val proc = useProcessed && processedL != null
                val len = if (proc) processedL!!.size else original?.size ?: 0
                if (pos >= len) break
                val end = minOf(len, pos + frames)
                var k = 0
                if (proc) {
                    val l = processedL!!; val r = processedR!!
                    for (i in pos until end) { buf[k++] = l[i]; buf[k++] = r[i] }
                } else {
                    // Ham kayıt, adil karşılaştırma için yaklaşık aynı seviyede çalınır
                    val o = original!!
                    for (i in pos until end) { val v = o[i] * rawGain; buf[k++] = v; buf[k++] = v }
                }
                track.write(buf, 0, k, AudioTrack.WRITE_BLOCKING)
                pos = end
                _position.value = pos
            }
        } finally {
            runCatching { track.stop() }
            track.release()
            if (playing) { // sona ulaşıldı
                playing = false
                _isPlaying.value = false
                _position.value = 0
            }
        }
    }

    /** Ham kaydın çalma kazancı (görüntüleyici tarafından seviye eşitleme için ayarlanır). */
    @Volatile var rawGain: Float = 1f

    fun release() = stop()
}
