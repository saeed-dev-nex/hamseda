package com.geminidub.app

import android.content.ContentValues
import android.content.Context
import android.media.MediaCodec
import android.media.MediaCodecInfo
import android.media.MediaFormat
import android.media.MediaMuxer
import android.net.Uri
import android.os.Environment
import android.provider.DocumentsContract
import android.provider.MediaStore
import java.io.File
import java.io.FileOutputStream
import java.io.OutputStream
import java.io.RandomAccessFile
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/** نگهداری ضبط صوت دوبله و زیرنویس سشن جاری + ذخیره WAV/M4A/SRT */
object SessionStore {
    const val SAMPLE_RATE = 24000
    @Volatile var pcmFile: File? = null
    @Volatile var durationMs: Long = 0
    @Volatile var peaks: FloatArray = FloatArray(0)
    @Volatile var sessionLabel: String = ""
    @Volatile var metaLabel: String = ""
    @Volatile var recording = false

    data class Caption(var startMs: Long, var endMs: Long, var text: String)
    private val captions = ArrayList<Caption>()

    private var raf: RandomAccessFile? = null
    private var samplesWritten: Long = 0

    @Synchronized
    fun begin(ctx: Context, label: String, meta: String) {
        closeRaf()
        val f = File(ctx.cacheDir, "hamseda_dub.pcm")
        try { if (f.exists()) f.delete() } catch (e: Exception) {}
        pcmFile = f
        raf = RandomAccessFile(f, "rw")
        samplesWritten = 0
        durationMs = 0
        peaks = FloatArray(0)
        sessionLabel = label
        metaLabel = meta
        recording = true
        synchronized(captions) { captions.clear() }
    }

    /** نوشتن PCM دوبله با حفظ تایم‌لاین (سکوت بین جمله‌ها پر می‌شود) */
    @Synchronized
    fun writePcm(shorts: ShortArray, elapsedMs: Long) {
        val r = raf ?: return
        try {
            val expected = elapsedMs * SAMPLE_RATE / 1000
            if (expected > samplesWritten) {
                var pad = expected - samplesWritten
                if (pad > SAMPLE_RATE * 120L) pad = SAMPLE_RATE * 120L // سقف ایمنی ۲ دقیقه سکوت
                val zeros = ByteArray(8192)
                var remain = pad * 2
                while (remain > 0) {
                    val n = minOf(remain, zeros.size.toLong()).toInt()
                    r.write(zeros, 0, n); remain -= n
                }
                samplesWritten += pad
            }
            val bytes = ByteArray(shorts.size * 2)
            for (i in shorts.indices) {
                bytes[i * 2] = (shorts[i].toInt() and 0xFF).toByte()
                bytes[i * 2 + 1] = ((shorts[i].toInt() shr 8) and 0xFF).toByte()
            }
            r.write(bytes)
            samplesWritten += shorts.size
            durationMs = samplesWritten * 1000 / SAMPLE_RATE
        } catch (e: Exception) {}
    }

    @Synchronized
    fun finish() {
        recording = false
        closeRaf()
        computePeaks()
    }

    private fun closeRaf() {
        try { raf?.close() } catch (e: Exception) {}
        raf = null
    }

    fun hasAudio(): Boolean {
        val f = pcmFile ?: return false
        return f.exists() && f.length() > SAMPLE_RATE // حداقل نیم ثانیه
    }

    fun pcmBytes(): Long = pcmFile?.length() ?: 0

    @Synchronized
    fun computePeaks(buckets: Int = 140) {
        val f = pcmFile ?: return
        if (!f.exists() || f.length() < 4) { peaks = FloatArray(0); return }
        try {
            val totalSamples = f.length() / 2
            val per = maxOf(1L, totalSamples / buckets)
            val out = FloatArray(buckets)
            RandomAccessFile(f, "r").use { r ->
                val buf = ByteArray(16384)
                var sampleIdx = 0L
                while (true) {
                    val n = r.read(buf)
                    if (n <= 0) break
                    var i = 0
                    while (i + 1 < n) {
                        val v = ((buf[i].toInt() and 0xFF) or ((buf[i + 1].toInt() and 0xFF) shl 8)).toShort()
                        val b = minOf(buckets - 1, (sampleIdx / per).toInt())
                        val a = kotlin.math.abs(v.toInt()) / 32768f
                        if (a > out[b]) out[b] = a
                        sampleIdx++; i += 2
                    }
                }
            }
            // نرمال‌سازی ملایم برای دیده‌شدن موج
            val max = out.maxOrNull() ?: 0f
            if (max > 0.05f) for (i in out.indices) out[i] = (out[i] / max * 0.92f).coerceAtLeast(0.06f)
            peaks = out
            durationMs = totalSamples * 1000 / SAMPLE_RATE
        } catch (e: Exception) {}
    }

    fun addCaption(elapsedMs: Long, raw: String) {
        val text = raw.trim()
        if (text.isEmpty()) return
        synchronized(captions) {
            val last = captions.lastOrNull()
            // بدون سقف طول/مدت، گفتار پیوسته یک زیرنویس غول‌پیکر برای کل فیلم می‌شود
            if (last != null && elapsedMs - last.endMs < 1600 &&
                elapsedMs - last.startMs < 7000 && last.text.length + text.length <= 100) {
                if (!last.text.endsWith(text)) {
                    last.text = if (last.text.isEmpty()) text else last.text + " " + text
                }
                last.endMs = elapsedMs + 1200
            } else {
                captions.add(Caption(elapsedMs, elapsedMs + 2500, text))
            }
        }
    }

    fun captionCount(): Int = synchronized(captions) { captions.size }

    private fun srtTime(ms: Long): String {
        val h = ms / 3600000; val m = (ms % 3600000) / 60000
        val s = (ms % 60000) / 1000; val milli = ms % 1000
        return String.format(Locale.US, "%02d:%02d:%02d,%03d", h, m, s, milli)
    }

    fun buildSrt(): String {
        synchronized(captions) {
            if (captions.isEmpty()) return ""
            val sb = StringBuilder()
            captions.forEachIndexed { idx, c ->
                var end = maxOf(c.endMs, c.startMs + 800)
                if (idx < captions.lastIndex) end = minOf(end, captions[idx + 1].startMs)
                if (end <= c.startMs) end = c.startMs + 400
                sb.append(idx + 1).append('\n')
                sb.append(srtTime(c.startMs)).append(" --> ").append(srtTime(end)).append('\n')
                sb.append(c.text).append("\n\n")
            }
            return sb.toString()
        }
    }

    // ---------- ذخیره‌سازی ----------
    data class SaveResult(val ok: Boolean, val message: String, val sizeBytes: Long = 0, val uri: String = "")

    private fun stamp(): String = SimpleDateFormat("yyyyMMdd-HHmmss", Locale.US).format(Date())

    /** خروجی را به مقصد انتخابی کاربر (SAF) یا Downloads/Hamseda می‌نویسد */
    private fun writeToDestination(ctx: Context, fileName: String, mime: String, writer: (OutputStream) -> Unit): SaveResult {
        val prefs = ctx.getSharedPreferences("gld", Context.MODE_PRIVATE)
        val tree = prefs.getString("saveTreeUri", "") ?: ""
        try {
            if (tree.isNotEmpty()) {
                val treeUri = Uri.parse(tree)
                val parent = DocumentsContract.buildDocumentUriUsingTree(treeUri, DocumentsContract.getTreeDocumentId(treeUri))
                val doc = DocumentsContract.createDocument(ctx.contentResolver, parent, mime, fileName)
                    ?: return SaveResult(false, "createDocument failed")
                var size = 0L
                ctx.contentResolver.openOutputStream(doc)?.use { out ->
                    val counting = object : OutputStream() {
                        override fun write(b: Int) { out.write(b); size++ }
                        override fun write(b: ByteArray, off: Int, len: Int) { out.write(b, off, len); size += len }
                        override fun flush() = out.flush()
                    }
                    writer(counting)
                } ?: return SaveResult(false, "openOutputStream failed")
                return SaveResult(true, fileName, size, doc.toString())
            }
        } catch (e: Exception) {
            // اگر پوشه انتخابی در دسترس نبود، به Downloads برگرد
        }
        // MediaStore Downloads/Hamseda (بدون مجوز اضافی، اندروید ۱۰+)
        val values = ContentValues().apply {
            put(MediaStore.Downloads.DISPLAY_NAME, fileName)
            put(MediaStore.Downloads.MIME_TYPE, mime)
            put(MediaStore.Downloads.RELATIVE_PATH, Environment.DIRECTORY_DOWNLOADS + "/Hamseda")
            put(MediaStore.Downloads.IS_PENDING, 1)
        }
        val uri = try {
            ctx.contentResolver.insert(MediaStore.Downloads.EXTERNAL_CONTENT_URI, values)
        } catch (e: Exception) { null } ?: return SaveResult(false, "MediaStore insert failed")
        var size = 0L
        try {
            val outStream = ctx.contentResolver.openOutputStream(uri)
                ?: throw IllegalStateException("openOutputStream failed")
            outStream.use { out ->
                val counting = object : OutputStream() {
                    override fun write(b: Int) { out.write(b); size++ }
                    override fun write(b: ByteArray, off: Int, len: Int) { out.write(b, off, len); size += len }
                    override fun flush() = out.flush()
                }
                writer(counting)
            }
        } catch (e: Exception) {
            try { ctx.contentResolver.delete(uri, null, null) } catch (ignored: Exception) {}
            return SaveResult(false, "write failed")
        }
        values.clear(); values.put(MediaStore.Downloads.IS_PENDING, 0)
        ctx.contentResolver.update(uri, values, null, null)
        return SaveResult(true, "Downloads/Hamseda/$fileName", size, uri.toString())
    }

    fun saveSrt(ctx: Context): SaveResult {
        val srt = buildSrt()
        if (srt.isEmpty()) return SaveResult(false, "empty")
        return writeToDestination(ctx, "hamseda-${stamp()}.srt", "application/x-subrip") { out ->
            out.write(srt.toByteArray(Charsets.UTF_8))
        }
    }

    fun saveAudio(ctx: Context, format: String): SaveResult {
        val f = pcmFile ?: return SaveResult(false, "empty")
        if (!hasAudio()) return SaveResult(false, "empty")
        return when (format) {
            "wav" -> writeToDestination(ctx, "hamseda-${stamp()}.wav", "audio/wav") { out -> writeWav(f, out) }
            else -> {
                // M4A: اول در فایل موقت انکد، بعد کپی به مقصد
                val tmp = File(ctx.cacheDir, "hamseda_tmp.m4a")
                try {
                    encodeM4a(f, tmp)
                    writeToDestination(ctx, "hamseda-${stamp()}.m4a", "audio/mp4") { out ->
                        tmp.inputStream().use { it.copyTo(out) }
                    }
                } finally {
                    try { tmp.delete() } catch (e: Exception) {}
                }
            }
        }
    }

    private fun writeWav(pcm: File, out: OutputStream) {
        val dataLen = pcm.length()
        val header = ByteArray(44)
        fun putStr(off: Int, s: String) { s.toByteArray(Charsets.US_ASCII).copyInto(header, off) }
        fun put32(off: Int, v: Long) { for (i in 0..3) header[off + i] = ((v shr (8 * i)) and 0xFF).toByte() }
        fun put16(off: Int, v: Int) { header[off] = (v and 0xFF).toByte(); header[off + 1] = ((v shr 8) and 0xFF).toByte() }
        putStr(0, "RIFF"); put32(4, 36 + dataLen); putStr(8, "WAVE"); putStr(12, "fmt ")
        put32(16, 16); put16(20, 1); put16(22, 1)
        put32(24, SAMPLE_RATE.toLong()); put32(28, SAMPLE_RATE * 2L); put16(32, 2); put16(34, 16)
        putStr(36, "data"); put32(40, dataLen)
        out.write(header)
        pcm.inputStream().use { it.copyTo(out) }
    }

    /** انکد AAC واقعی با MediaCodec + MediaMuxer */
    private fun encodeM4a(pcm: File, outFile: File) {
        val format = MediaFormat.createAudioFormat(MediaFormat.MIMETYPE_AUDIO_AAC, SAMPLE_RATE, 1).apply {
            setInteger(MediaFormat.KEY_AAC_PROFILE, MediaCodecInfo.CodecProfileLevel.AACObjectLC)
            setInteger(MediaFormat.KEY_BIT_RATE, 128000)
            setInteger(MediaFormat.KEY_MAX_INPUT_SIZE, 16384)
        }
        val codec = MediaCodec.createEncoderByType(MediaFormat.MIMETYPE_AUDIO_AAC)
        codec.configure(format, null, null, MediaCodec.CONFIGURE_FLAG_ENCODE)
        codec.start()
        val muxer = MediaMuxer(outFile.absolutePath, MediaMuxer.OutputFormat.MUXER_OUTPUT_MPEG_4)
        var track = -1
        var muxerStarted = false
        val info = MediaCodec.BufferInfo()
        val input = pcm.inputStream().buffered()
        var ptsUs = 0L
        var inputDone = false
        var idleLoops = 0
        try {
            while (true) {
                if (++idleLoops > 400) throw IllegalStateException("encoder stalled")
                if (!inputDone) {
                    val idx = codec.dequeueInputBuffer(10000)
                    if (idx >= 0) {
                        val buf = codec.getInputBuffer(idx)!!
                        buf.clear()
                        val chunk = ByteArray(buf.capacity())
                        val n = input.read(chunk)
                        if (n < 0) {
                            codec.queueInputBuffer(idx, 0, 0, ptsUs, MediaCodec.BUFFER_FLAG_END_OF_STREAM)
                            inputDone = true
                        } else {
                            buf.put(chunk, 0, n)
                            codec.queueInputBuffer(idx, 0, n, ptsUs, 0)
                            idleLoops = 0
                            ptsUs += n / 2 * 1000000L / SAMPLE_RATE
                        }
                    }
                }
                val outIdx = codec.dequeueOutputBuffer(info, 10000)
                when {
                    outIdx == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED -> {
                        idleLoops = 0
                        track = muxer.addTrack(codec.outputFormat)
                        muxer.start(); muxerStarted = true
                    }
                    outIdx >= 0 -> {
                        idleLoops = 0
                        val buf = codec.getOutputBuffer(outIdx)!!
                        if (info.size > 0 && muxerStarted && (info.flags and MediaCodec.BUFFER_FLAG_CODEC_CONFIG) == 0) {
                            buf.position(info.offset); buf.limit(info.offset + info.size)
                            muxer.writeSampleData(track, buf, info)
                        }
                        val eos = (info.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM) != 0
                        codec.releaseOutputBuffer(outIdx, false)
                        if (eos) break
                    }
                }
            }
        } finally {
            try { input.close() } catch (e: Exception) {}
            try { codec.stop() } catch (e: Exception) {}
            codec.release()
            if (muxerStarted) try { muxer.stop() } catch (e: Exception) {}
            muxer.release()
        }
    }
}
