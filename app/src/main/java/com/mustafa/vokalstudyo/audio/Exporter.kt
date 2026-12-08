package com.mustafa.vokalstudyo.audio

import android.content.ContentValues
import android.content.Context
import android.content.Intent
import android.media.MediaCodec
import android.media.MediaCodecInfo
import android.media.MediaFormat
import android.media.MediaMuxer
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.provider.MediaStore
import androidx.core.content.FileProvider
import com.mustafa.vokalstudyo.dsp.WavIO
import java.io.File
import java.nio.ByteOrder
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import kotlin.math.roundToInt

enum class ExportFormat(val ext: String, val mime: String, val label: String) {
    WAV("wav", "audio/wav", "WAV (kayıpsız)"),
    M4A("m4a", "audio/mp4", "M4A (küçük boyut)"),
}

object Exporter {

    private fun baseName() = "Vokal_" + SimpleDateFormat("yyyyMMdd_HHmmss", Locale.US).format(Date())

    /** Uygulama önbelleğine dosya yazar (paylaşım için). */
    fun writeTemp(context: Context, l: FloatArray, r: FloatArray, sr: Int, fmt: ExportFormat, name: String = baseName()): File {
        val dir = File(context.cacheDir, "exports").apply { mkdirs() }
        dir.listFiles()?.forEach { it.delete() }
        val file = File(dir, "$name.${fmt.ext}")
        when (fmt) {
            ExportFormat.WAV -> WavIO.write(file, listOf(l, r), sr)
            ExportFormat.M4A -> encodeAac(file, l, r, sr)
        }
        return file
    }

    /** "Müzik/Vokal Stüdyo" klasörüne kaydeder; kullanıcıya gösterilecek konumu döndürür. */
    fun saveToMusic(context: Context, l: FloatArray, r: FloatArray, sr: Int, fmt: ExportFormat): String {
        val name = baseName()
        val tmp = writeTemp(context, l, r, sr, fmt, name)
        return if (Build.VERSION.SDK_INT >= 29) {
            val values = ContentValues().apply {
                put(MediaStore.Audio.Media.DISPLAY_NAME, "$name.${fmt.ext}")
                put(MediaStore.Audio.Media.MIME_TYPE, fmt.mime)
                put(MediaStore.Audio.Media.RELATIVE_PATH, Environment.DIRECTORY_MUSIC + "/Vokal Stüdyo")
                put(MediaStore.Audio.Media.IS_PENDING, 1)
            }
            val resolver = context.contentResolver
            val uri = resolver.insert(MediaStore.Audio.Media.EXTERNAL_CONTENT_URI, values) ?: error("Kaydedilemedi")
            resolver.openOutputStream(uri)!!.use { out -> tmp.inputStream().use { it.copyTo(out) } }
            values.clear(); values.put(MediaStore.Audio.Media.IS_PENDING, 0)
            resolver.update(uri, values, null, null)
            "Müzik/Vokal Stüdyo/$name.${fmt.ext}"
        } else {
            @Suppress("DEPRECATION")
            val dir = File(Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_MUSIC), "Vokal Stüdyo")
            val target = runCatching { dir.mkdirs(); File(dir, tmp.name).also { tmp.copyTo(it, true) } }
                .getOrElse { File(context.getExternalFilesDir(Environment.DIRECTORY_MUSIC), tmp.name).also { tmp.copyTo(it, true) } }
            target.absolutePath
        }
    }

    fun share(context: Context, l: FloatArray, r: FloatArray, sr: Int, fmt: ExportFormat) {
        val file = writeTemp(context, l, r, sr, fmt)
        val uri: Uri = FileProvider.getUriForFile(context, context.packageName + ".files", file)
        val intent = Intent(Intent.ACTION_SEND).apply {
            type = fmt.mime
            putExtra(Intent.EXTRA_STREAM, uri)
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
        context.startActivity(Intent.createChooser(intent, "Kaydı paylaş").addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
    }

    /** AAC-LC 256 kbps stereo M4A kodlayıcı. */
    private fun encodeAac(file: File, l: FloatArray, r: FloatArray, sr: Int) {
        val format = MediaFormat.createAudioFormat(MediaFormat.MIMETYPE_AUDIO_AAC, sr, 2).apply {
            setInteger(MediaFormat.KEY_AAC_PROFILE, MediaCodecInfo.CodecProfileLevel.AACObjectLC)
            setInteger(MediaFormat.KEY_BIT_RATE, 256_000)
            setInteger(MediaFormat.KEY_MAX_INPUT_SIZE, 16384)
        }
        val codec = MediaCodec.createEncoderByType(MediaFormat.MIMETYPE_AUDIO_AAC)
        codec.configure(format, null, null, MediaCodec.CONFIGURE_FLAG_ENCODE)
        codec.start()
        val muxer = MediaMuxer(file.absolutePath, MediaMuxer.OutputFormat.MUXER_OUTPUT_MPEG_4)
        var trackIdx = -1
        var muxerStarted = false
        val info = MediaCodec.BufferInfo()
        var pos = 0
        val n = l.size
        var inputDone = false
        var done = false
        try {
            while (!done) {
                if (!inputDone) {
                    val inIdx = codec.dequeueInputBuffer(10_000)
                    if (inIdx >= 0) {
                        val buf = codec.getInputBuffer(inIdx)!!.order(ByteOrder.nativeOrder())
                        buf.clear()
                        val frames = minOf(buf.capacity() / 4, n - pos)
                        val pts = pos * 1_000_000L / sr
                        if (frames <= 0) {
                            codec.queueInputBuffer(inIdx, 0, 0, pts, MediaCodec.BUFFER_FLAG_END_OF_STREAM)
                            inputDone = true
                        } else {
                            val sb = buf.asShortBuffer()
                            for (i in pos until pos + frames) {
                                sb.put((l[i] * 32767f).roundToInt().coerceIn(-32768, 32767).toShort())
                                sb.put((r[i] * 32767f).roundToInt().coerceIn(-32768, 32767).toShort())
                            }
                            codec.queueInputBuffer(inIdx, 0, frames * 4, pts, 0)
                            pos += frames
                        }
                    }
                }
                val outIdx = codec.dequeueOutputBuffer(info, 10_000)
                if (outIdx == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED) {
                    trackIdx = muxer.addTrack(codec.outputFormat)
                    muxer.start(); muxerStarted = true
                } else if (outIdx >= 0) {
                    val ob = codec.getOutputBuffer(outIdx)!!
                    if (info.flags and MediaCodec.BUFFER_FLAG_CODEC_CONFIG != 0) info.size = 0
                    if (info.size > 0 && muxerStarted) {
                        ob.position(info.offset); ob.limit(info.offset + info.size)
                        muxer.writeSampleData(trackIdx, ob, info)
                    }
                    codec.releaseOutputBuffer(outIdx, false)
                    if (info.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM != 0) done = true
                }
            }
        } finally {
            codec.stop(); codec.release()
            if (muxerStarted) muxer.stop()
            muxer.release()
        }
    }
}
