package com.catur.overlay

import android.content.ContentValues
import android.content.Context
import android.graphics.Bitmap
import android.graphics.Paint
import android.graphics.Rect
import android.media.MediaCodec
import android.media.MediaCodecInfo
import android.media.MediaFormat
import android.media.MediaMuxer
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.os.ParcelFileDescriptor
import android.provider.MediaStore
import android.view.Surface
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * Merekam layar menjadi video MP4 (H.264).
 * Frame diterima dari luar lewat [push] (bitmap hasil tangkap layar), digambar ke
 * Surface input encoder, lalu hasil encode ditulis ke file oleh MediaMuxer.
 * Video disimpan di galeri: Movies/CaturOverlay (Android 10+), atau folder aplikasi (Android 8-9).
 */
class ScreenRecorder(private val ctx: Context, private val srcW: Int, private val srcH: Int) {

    private val encW: Int
    private val encH: Int
    private val lock = Any()
    private val srcRect = Rect(0, 0, srcW, srcH)
    private val dstRect: Rect
    private val paint = Paint(Paint.FILTER_BITMAP_FLAG)

    private var codec: MediaCodec? = null
    private var surface: Surface? = null
    private var muxer: MediaMuxer? = null
    private var pfd: ParcelFileDescriptor? = null
    private var uri: Uri? = null
    private var file: File? = null
    private var drainThread: Thread? = null
    private var trackIndex = -1

    @Volatile private var muxerStarted = false
    @Volatile var active = false
        private set
    @Volatile private var frames = 0

    var outputName: String = ""
        private set

    init {
        val scale = if (srcW > 720) 720f / srcW else 1f
        encW = even((srcW * scale).toInt())
        encH = even((srcH * scale).toInt())
        dstRect = Rect(0, 0, encW, encH)
    }

    private fun even(v: Int): Int = if (v % 2 == 0) v else v - 1

    /** Mulai merekam. Melempar exception bila encoder atau penyimpanan gagal. */
    fun start() {
        val fmt = MediaFormat.createVideoFormat(MediaFormat.MIMETYPE_VIDEO_AVC, encW, encH)
        fmt.setInteger(MediaFormat.KEY_COLOR_FORMAT, MediaCodecInfo.CodecCapabilities.COLOR_FormatSurface)
        fmt.setInteger(MediaFormat.KEY_BIT_RATE, 4_000_000)
        fmt.setInteger(MediaFormat.KEY_FRAME_RATE, 30)
        fmt.setInteger(MediaFormat.KEY_I_FRAME_INTERVAL, 2)
        val c = MediaCodec.createEncoderByType(MediaFormat.MIMETYPE_VIDEO_AVC)
        c.configure(fmt, null, null, MediaCodec.CONFIGURE_FLAG_ENCODE)
        surface = c.createInputSurface()
        c.start()
        codec = c
        try {
            openMuxer()
        } catch (e: Exception) {
            try { c.stop() } catch (x: Exception) { }
            c.release()
            codec = null
            throw e
        }
        active = true
        val t = Thread { drain() }
        t.name = "catur-rec-drain"
        t.start()
        drainThread = t
    }

    private fun openMuxer() {
        val stamp = SimpleDateFormat("yyyyMMdd_HHmmss", Locale.US).format(Date())
        val name = "catur_$stamp.mp4"
        outputName = name
        if (Build.VERSION.SDK_INT >= 29) {
            val cv = ContentValues()
            cv.put(MediaStore.MediaColumns.DISPLAY_NAME, name)
            cv.put(MediaStore.MediaColumns.MIME_TYPE, "video/mp4")
            cv.put(MediaStore.MediaColumns.RELATIVE_PATH, Environment.DIRECTORY_MOVIES + "/CaturOverlay")
            cv.put(MediaStore.MediaColumns.IS_PENDING, 1)
            val u = ctx.contentResolver.insert(MediaStore.Video.Media.EXTERNAL_CONTENT_URI, cv)
                ?: throw IllegalStateException("Tidak bisa membuat berkas video")
            uri = u
            val p = ctx.contentResolver.openFileDescriptor(u, "w")
                ?: throw IllegalStateException("Tidak bisa membuka berkas video")
            pfd = p
            muxer = MediaMuxer(p.fileDescriptor, MediaMuxer.OutputFormat.MUXER_OUTPUT_MPEG_4)
        } else {
            val dir = File(ctx.getExternalFilesDir(Environment.DIRECTORY_MOVIES), "CaturOverlay")
            dir.mkdirs()
            val f = File(dir, name)
            file = f
            muxer = MediaMuxer(f.absolutePath, MediaMuxer.OutputFormat.MUXER_OUTPUT_MPEG_4)
        }
    }

    /** Gambar satu frame ke encoder. Aman dipanggil dari thread mana pun. */
    fun push(bmp: Bitmap) {
        synchronized(lock) {
            if (!active) return
            val s = surface ?: return
            try {
                val canvas = s.lockHardwareCanvas()
                try {
                    canvas.drawBitmap(bmp, srcRect, dstRect, paint)
                } finally {
                    s.unlockCanvasAndPost(canvas)
                }
                frames++
            } catch (e: Exception) {
                // frame dilewati
            }
        }
    }

    private fun drain() {
        val c = codec ?: return
        val info = MediaCodec.BufferInfo()
        var firstPts = -1L
        var idleAfterStop = 0
        while (true) {
            val idx = try {
                c.dequeueOutputBuffer(info, 10_000)
            } catch (e: Exception) {
                break
            }
            if (idx == MediaCodec.INFO_TRY_AGAIN_LATER) {
                if (!active) {
                    idleAfterStop++
                    if (idleAfterStop > 400) break      // sekitar 4 detik tanpa EOS: menyerah
                }
                continue
            }
            if (idx == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED) {
                val m = muxer ?: break
                trackIndex = m.addTrack(c.outputFormat)
                m.start()
                muxerStarted = true
                continue
            }
            if (idx < 0) continue
            val buf = c.getOutputBuffer(idx)
            if ((info.flags and MediaCodec.BUFFER_FLAG_CODEC_CONFIG) != 0) info.size = 0
            if (buf != null && info.size > 0 && muxerStarted) {
                if (firstPts < 0) firstPts = info.presentationTimeUs
                info.presentationTimeUs = info.presentationTimeUs - firstPts
                buf.position(info.offset)
                buf.limit(info.offset + info.size)
                try {
                    muxer?.writeSampleData(trackIndex, buf, info)
                } catch (e: Exception) {
                    // abaikan sampel bermasalah
                }
            }
            c.releaseOutputBuffer(idx, false)
            if ((info.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM) != 0) break
        }
    }

    /** Hentikan rekaman dan tutup berkas. Mengembalikan true bila ada video yang tersimpan. */
    fun stop(): Boolean {
        synchronized(lock) {
            if (!active) return false
            active = false
        }
        try { codec?.signalEndOfInputStream() } catch (e: Exception) { }
        try { drainThread?.join(6000) } catch (e: Exception) { }
        try { codec?.stop() } catch (e: Exception) { }
        try { codec?.release() } catch (e: Exception) { }
        codec = null
        val hasVideo = muxerStarted && frames > 0
        try { if (muxerStarted) muxer?.stop() } catch (e: Exception) { }
        try { muxer?.release() } catch (e: Exception) { }
        muxer = null
        try { surface?.release() } catch (e: Exception) { }
        surface = null
        try { pfd?.close() } catch (e: Exception) { }
        pfd = null
        val u = uri
        if (u != null) {
            if (hasVideo) {
                val cv = ContentValues()
                cv.put(MediaStore.MediaColumns.IS_PENDING, 0)
                try { ctx.contentResolver.update(u, cv, null, null) } catch (e: Exception) { }
            } else {
                try { ctx.contentResolver.delete(u, null, null) } catch (e: Exception) { }
            }
        }
        val f = file
        if (f != null && !hasVideo) f.delete()
        return hasVideo
    }
}
