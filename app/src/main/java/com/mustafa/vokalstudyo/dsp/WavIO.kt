package com.mustafa.vokalstudyo.dsp

import java.io.File
import java.io.OutputStream
import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.math.roundToInt
import kotlin.random.Random

object WavIO {

    /** 16-bit PCM WAV yazar (TPDF dither ile). */
    fun write(out: OutputStream, channels: List<FloatArray>, sr: Int) {
        val ch = channels.size
        val n = channels[0].size
        val dataBytes = n * ch * 2
        val header = ByteBuffer.allocate(44).order(ByteOrder.LITTLE_ENDIAN)
        header.put("RIFF".toByteArray()); header.putInt(36 + dataBytes); header.put("WAVE".toByteArray())
        header.put("fmt ".toByteArray()); header.putInt(16); header.putShort(1); header.putShort(ch.toShort())
        header.putInt(sr); header.putInt(sr * ch * 2); header.putShort((ch * 2).toShort()); header.putShort(16)
        header.put("data".toByteArray()); header.putInt(dataBytes)
        out.write(header.array())
        val rnd = Random(1234)
        val chunk = 4096
        val buf = ByteBuffer.allocate(chunk * ch * 2).order(ByteOrder.LITTLE_ENDIAN)
        var i = 0
        while (i < n) {
            buf.clear()
            val end = minOf(n, i + chunk)
            for (k in i until end) for (c in 0 until ch) {
                val d = (rnd.nextFloat() - rnd.nextFloat()) / 32768f
                val v = ((channels[c][k] + d) * 32767f).roundToInt().coerceIn(-32768, 32767)
                buf.putShort(v.toShort())
            }
            out.write(buf.array(), 0, buf.position())
            i = end
        }
        out.flush()
    }

    fun write(file: File, channels: List<FloatArray>, sr: Int) = file.outputStream().buffered().use { write(it, channels, sr) }

    /** Basit WAV okuyucu (16/24/32-bit PCM, 32-bit float). Kanallar ortalanarak mono döner. */
    fun readMono(bytes: ByteArray): Pair<FloatArray, Int> {
        val bb = ByteBuffer.wrap(bytes).order(ByteOrder.LITTLE_ENDIAN)
        require(String(bytes, 0, 4) == "RIFF" && String(bytes, 8, 4) == "WAVE") { "WAV değil" }
        var pos = 12
        var fmt = 1; var ch = 1; var sr = 44100; var bits = 16
        while (pos + 8 <= bytes.size) {
            val id = String(bytes, pos, 4)
            val size = bb.getInt(pos + 4)
            val body = pos + 8
            if (id == "fmt ") {
                fmt = bb.getShort(body).toInt() and 0xffff
                ch = bb.getShort(body + 2).toInt()
                sr = bb.getInt(body + 4)
                bits = bb.getShort(body + 14).toInt()
                if (fmt == 0xFFFE) fmt = bb.getShort(body + 24).toInt() and 0xffff
            } else if (id == "data") {
                val bps = bits / 8
                val frames = minOf(size, bytes.size - body) / (bps * ch)
                val out = FloatArray(frames)
                for (f in 0 until frames) {
                    var s = 0f
                    for (c in 0 until ch) {
                        val o = body + (f * ch + c) * bps
                        s += when {
                            fmt == 3 && bits == 32 -> bb.getFloat(o)
                            bits == 16 -> bb.getShort(o) / 32768f
                            bits == 24 -> ((bytes[o].toInt() and 0xff) or ((bytes[o + 1].toInt() and 0xff) shl 8) or (bytes[o + 2].toInt() shl 16)) / 8388608f
                            bits == 32 -> bb.getInt(o) / 2147483648f
                            bits == 8 -> ((bytes[o].toInt() and 0xff) - 128) / 128f
                            else -> 0f
                        }
                    }
                    out[f] = s / ch
                }
                return out to sr
            }
            pos = body + size + (size and 1)
        }
        error("WAV veri bölümü bulunamadı")
    }
}
