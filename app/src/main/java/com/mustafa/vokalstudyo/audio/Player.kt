package com.mustafa.vokalstudyo.audio

import android.media.AudioAttributes
import android.media.AudioFormat
import android.media.AudioTrack
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlin.concurrent.thread

/**
 * İki stereo kaynak (A = ham, B = işlenmiş) arasında çalarken anında geçiş yapılabilen oynatıcı.
 * B verilmezse yalnızca A çalınır.
 */
class Player(private val sampleRate: Int = 44100) {
    private var aL: FloatArray? = null
    private var aR: FloatArray? = null
    private var bL: FloatArray? = null
    private var bR: FloatArray? = null

    @Volatile var useB = true
    @Volatile private var playing = false
    @Volatile private var seekTo = -1

    private val _position = MutableStateFlow(0)
    val position: StateFlow<Int> = _position
    private val _isPlaying = MutableStateFlow(false)
    val isPlaying: StateFlow<Boolean> = _isPlaying

    private var worker: Thread? = null

    fun setSources(aL: FloatArray?, aR: FloatArray?, bL: FloatArray? = null, bR: FloatArray? = null, keepPosition: Boolean = false) {
        val wasPlaying = playing
        val pos = _position.value
        pause()
        this.aL = aL; this.aR = aR ?: aL
        this.bL = bL; this.bR = bR ?: bL
        _position.value = if (keepPosition) pos.coerceAtMost(length()) else 0
        if (keepPosition && wasPlaying) play()
    }

    private fun current(): Pair<FloatArray, FloatArray>? =
        if (useB && bL != null) bL!! to bR!! else aL?.let { it to aR!! }

    fun length(): Int = current()?.first?.size ?: 0

    fun seekFraction(f: Float) {
        val p = (length() * f.coerceIn(0f, 1f)).toInt()
        _position.value = p
        if (playing) seekTo = p
    }

    fun toggle() = if (playing) pause() else play()

    fun play() {
        if (playing || current() == null) return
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
        var ended = false
        try {
            track.play()
            while (playing) {
                if (seekTo >= 0) { pos = seekTo; seekTo = -1 }
                val (l, r) = current() ?: break
                if (pos >= l.size) { ended = true; break }
                val end = minOf(l.size, pos + frames)
                var k = 0
                for (i in pos until end) { buf[k++] = l[i]; buf[k++] = r[i] }
                track.write(buf, 0, k, AudioTrack.WRITE_BLOCKING)
                pos = end
                _position.value = pos
            }
        } finally {
            runCatching { track.stop() }
            track.release()
            if (ended) {
                playing = false
                _isPlaying.value = false
                _position.value = 0
            }
        }
    }

    fun release() = stop()
}
