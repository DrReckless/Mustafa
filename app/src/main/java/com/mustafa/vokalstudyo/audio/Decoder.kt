package com.mustafa.vokalstudyo.audio

import android.content.Context
import android.media.AudioFormat
import android.media.MediaCodec
import android.media.MediaExtractor
import android.media.MediaFormat
import android.net.Uri
import com.mustafa.vokalstudyo.dsp.FloatArrayBuilder
import java.nio.ByteOrder

/** Telefondaki ses dosyalarını (MP3, M4A, WAV, OGG, …) 44.1 kHz mono float'a çözer. */
object Decoder {
    const val TARGET_SR = 44100
    private const val MAX_SECONDS = 10 * 60

    /** Mono (vokal için). */
    fun decode(context: Context, uri: Uri): FloatArray {
        val (l, r) = decodeStereo(context, uri)
        return FloatArray(l.size) { (l[it] + r[it]) * 0.5f }
    }

    /** Stereo (beat için). Mono dosyalarda iki kanal aynıdır. */
    fun decodeStereo(context: Context, uri: Uri): Pair<FloatArray, FloatArray> {
        val ex = MediaExtractor()
        ex.setDataSource(context, uri, null)
        var track = -1
        var format: MediaFormat? = null
        for (i in 0 until ex.trackCount) {
            val f = ex.getTrackFormat(i)
            if (f.getString(MediaFormat.KEY_MIME)?.startsWith("audio/") == true) { track = i; format = f; break }
        }
        require(track >= 0 && format != null) { "Dosyada ses bulunamadı" }
        ex.selectTrack(track)
        val mime = format.getString(MediaFormat.KEY_MIME)!!
        val codec = MediaCodec.createDecoderByType(mime)
        codec.configure(format, null, null, 0)
        codec.start()

        var sr = format.getInteger(MediaFormat.KEY_SAMPLE_RATE)
        var channels = format.getInteger(MediaFormat.KEY_CHANNEL_COUNT)
        var floatPcm = false
        val outL = FloatArrayBuilder(TARGET_SR * 60)
        val outR = FloatArrayBuilder(TARGET_SR * 60)
        val info = MediaCodec.BufferInfo()
        var inputDone = false
        var outputDone = false
        try {
            while (!outputDone) {
                if (!inputDone) {
                    val inIdx = codec.dequeueInputBuffer(10_000)
                    if (inIdx >= 0) {
                        val buf = codec.getInputBuffer(inIdx)!!
                        val size = ex.readSampleData(buf, 0)
                        if (size < 0) {
                            codec.queueInputBuffer(inIdx, 0, 0, 0, MediaCodec.BUFFER_FLAG_END_OF_STREAM)
                            inputDone = true
                        } else {
                            codec.queueInputBuffer(inIdx, 0, size, ex.sampleTime, 0)
                            ex.advance()
                        }
                    }
                }
                val outIdx = codec.dequeueOutputBuffer(info, 10_000)
                when {
                    outIdx == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED -> {
                        val of = codec.outputFormat
                        sr = of.getInteger(MediaFormat.KEY_SAMPLE_RATE)
                        channels = of.getInteger(MediaFormat.KEY_CHANNEL_COUNT)
                        floatPcm = of.containsKey(MediaFormat.KEY_PCM_ENCODING) &&
                            of.getInteger(MediaFormat.KEY_PCM_ENCODING) == AudioFormat.ENCODING_PCM_FLOAT
                    }
                    outIdx >= 0 -> {
                        val buf = codec.getOutputBuffer(outIdx)!!.order(ByteOrder.nativeOrder())
                        buf.position(info.offset); buf.limit(info.offset + info.size)
                        if (floatPcm) {
                            val fb = buf.asFloatBuffer()
                            while (fb.remaining() >= channels) {
                                val a = fb.get()
                                val b = if (channels > 1) fb.get() else a
                                repeat(channels - 2) { fb.get() }
                                outL.add(a); outR.add(b)
                            }
                        } else {
                            val sb = buf.asShortBuffer()
                            while (sb.remaining() >= channels) {
                                val a = sb.get() / 32768f
                                val b = if (channels > 1) sb.get() / 32768f else a
                                repeat(channels - 2) { sb.get() }
                                outL.add(a); outR.add(b)
                            }
                        }
                        codec.releaseOutputBuffer(outIdx, false)
                        if (info.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM != 0) outputDone = true
                        if (outL.size > sr.toLong() * MAX_SECONDS) outputDone = true
                    }
                }
            }
        } finally {
            codec.stop(); codec.release(); ex.release()
        }
        val l = outL.toArray(); val r = outR.toArray()
        require(l.isNotEmpty()) { "Ses çözülemedi" }
        return if (sr == TARGET_SR) l to r else resample(l, sr, TARGET_SR) to resample(r, sr, TARGET_SR)
    }

    /** Kübik Hermite enterpolasyonlu yeniden örnekleme (gerekirse önce alçak geçiren filtre). */
    fun resample(x: FloatArray, from: Int, to: Int): FloatArray {
        val src = if (to < from) x.copyOf().also {
            com.mustafa.vokalstudyo.dsp.Biquad.lowPass(from, to * 0.45, 0.5412).processInPlace(it)
            com.mustafa.vokalstudyo.dsp.Biquad.lowPass(from, to * 0.45, 1.3066).processInPlace(it)
        } else x
        val n = (src.size.toLong() * to / from).toInt()
        val step = from.toDouble() / to
        return FloatArray(n) { i ->
            val p = i * step
            val k = p.toInt()
            val t = (p - k).toFloat()
            val y0 = src[(k - 1).coerceIn(0, src.size - 1)]
            val y1 = src[k.coerceIn(0, src.size - 1)]
            val y2 = src[(k + 1).coerceIn(0, src.size - 1)]
            val y3 = src[(k + 2).coerceIn(0, src.size - 1)]
            val c0 = y1
            val c1 = 0.5f * (y2 - y0)
            val c2 = y0 - 2.5f * y1 + 2f * y2 - 0.5f * y3
            val c3 = 0.5f * (y3 - y0) + 1.5f * (y1 - y2)
            ((c3 * t + c2) * t + c1) * t + c0
        }
    }
}
