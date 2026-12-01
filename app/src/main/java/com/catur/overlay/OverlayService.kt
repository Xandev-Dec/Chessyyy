package com.catur.overlay

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.content.res.Configuration
import android.graphics.Bitmap
import android.graphics.Color
import android.graphics.PixelFormat
import android.graphics.drawable.GradientDrawable
import android.hardware.display.DisplayManager
import android.hardware.display.VirtualDisplay
import android.media.ImageReader
import android.media.projection.MediaProjection
import android.media.projection.MediaProjectionManager
import android.os.Build
import android.os.Handler
import android.os.HandlerThread
import android.os.IBinder
import android.os.Looper
import android.provider.Settings
import android.util.DisplayMetrics
import android.view.Display
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.view.ViewConfiguration
import android.view.WindowManager
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import android.widget.Toast
import com.catur.overlay.chess.Analyzer
import com.catur.overlay.chess.Engine
import com.catur.overlay.chess.Game
import com.catur.overlay.chess.Insight
import com.catur.overlay.chess.Move
import com.catur.overlay.chess.Position
import com.catur.overlay.chess.UciEngine
import java.io.File
import java.util.Locale
import java.util.concurrent.Executors

/**
 * Overlay papan analisis: papan mini yang bisa digerakkan langsung (seret bidak atau ketuk dua kotak),
 * dianalisis Stockfish setiap posisi berubah. Tidak perlu kalibrasi dan tidak membaca layar aplikasi lain.
 * Perekaman layar ke video tetap tersedia.
 */
class OverlayService : Service() {

    companion object {
        const val ACTION_START = "com.catur.overlay.START"
        const val ACTION_PROJECTION = "com.catur.overlay.PROJECTION"
        const val ACTION_SET_FEN = "com.catur.overlay.SET_FEN"
        const val ACTION_STOP = "com.catur.overlay.STOP"
        const val CHANNEL = "catur_overlay"
        const val NOTIF_ID = 77
    }

    private lateinit var wm: WindowManager
    private lateinit var prefs: Prefs
    private val handler = Handler(Looper.getMainLooper())
    private val executor = Executors.newSingleThreadExecutor()
    private var currentEngine: Analyzer? = null
    private var analysisToken = 0
    @Volatile private var uci: UciEngine? = null
    @Volatile private var engineName = "Mesin Java (cadangan)"

    private var game = Game()

    // ---- UI
    private var uiCreated = false
    private lateinit var bubble: TextView
    private lateinit var bubbleLp: WindowManager.LayoutParams
    private lateinit var panel: LinearLayout
    private lateinit var panelLp: WindowManager.LayoutParams
    private lateinit var rightCol: LinearLayout
    private lateinit var insightScroll: ScrollView
    private lateinit var boardView: BoardView
    private lateinit var tvBest: TextView
    private lateinit var tvLines: TextView
    private lateinit var tvInsight: TextView
    private lateinit var tvStatus: TextView
    private lateinit var btnRec: TextView
    private lateinit var btnArrow: TextView
    private lateinit var btnTime: TextView
    private lateinit var btnSide: TextView
    private var panelVisible = false

    // ---- Tangkap layar (hanya untuk merekam video)
    private var projection: MediaProjection? = null
    private var virtualDisplay: VirtualDisplay? = null
    private var imageReader: ImageReader? = null
    private var capturing = false
    private var captureThread: HandlerThread? = null
    @Volatile private var captureHandler: Handler? = null
    @Volatile private var recorder: ScreenRecorder? = null
    @Volatile private var frameBmp: Bitmap? = null
    @Volatile private var lastPushNs = 0L
    private var capW = 0
    private var capH = 0

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onCreate() {
        super.onCreate()
        wm = getSystemService(Context.WINDOW_SERVICE) as WindowManager
        prefs = Prefs(this)
        startStockfishAsync()
    }

    override fun onConfigurationChanged(newConfig: Configuration) {
        super.onConfigurationChanged(newConfig)
        if (uiCreated) {
            applyPanelSizes()
            try {
                wm.updateViewLayout(panel, panelLp)
            } catch (e: Exception) {
                // panel belum terpasang
            }
        }
    }

    @Suppress("DEPRECATION")
    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        val action = intent?.action ?: ACTION_START
        if (action == ACTION_STOP) {
            stopSelf()
            return START_NOT_STICKY
        }
        if (action == ACTION_PROJECTION) {
            goForeground(true)
        } else {
            goForeground(false)
        }
        if (!Settings.canDrawOverlays(this)) {
            toast("Izin overlay belum diberikan")
            stopSelf()
            return START_NOT_STICKY
        }
        if (!uiCreated) createUi()
        when (action) {
            ACTION_PROJECTION -> {
                val data = intent?.getParcelableExtra<Intent>("data")
                val code = intent?.getIntExtra("code", 0) ?: 0
                if (data != null) {
                    startCapture(code, data)
                    if (intent.getBooleanExtra("record", false)) startRecording()
                }
            }
            ACTION_SET_FEN -> {
                val fen = intent?.getStringExtra("fen") ?: ""
                try {
                    game = Game(fen)
                    onPositionChanged()
                    toast("Posisi diatur dari FEN")
                } catch (e: Exception) {
                    toast("FEN tidak valid")
                }
            }
        }
        running = true
        return START_NOT_STICKY
    }

    override fun onDestroy() {
        running = false
        stopCapture()
        executor.shutdownNow()
        currentEngine?.stop()
        uci?.close()
        handler.removeCallbacksAndMessages(null)
        if (uiCreated) {
            safeRemove(bubble)
            safeRemove(panel)
        }
        super.onDestroy()
    }

    // ------------------------------------------------------------ foreground

    private fun goForeground(withProjection: Boolean) {
        val nm = getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        nm.createNotificationChannel(
            NotificationChannel(CHANNEL, "Catur Overlay", NotificationManager.IMPORTANCE_LOW)
        )
        val n = Notification.Builder(this, CHANNEL)
            .setSmallIcon(android.R.drawable.ic_menu_compass)
            .setContentTitle("Catur Overlay aktif")
            .setContentText("Ketuk ikon ♞ yang melayang untuk membuka papan analisis")
            .setOngoing(true)
            .build()
        if (Build.VERSION.SDK_INT >= 34) {
            var type = ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE
            if (withProjection) type = type or ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PROJECTION
            startForeground(NOTIF_ID, n, type)
        } else if (withProjection && Build.VERSION.SDK_INT >= 29) {
            startForeground(NOTIF_ID, n, ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PROJECTION)
        } else {
            startForeground(NOTIF_ID, n)
        }
    }

    // -------------------------------------------------------------------- UI

    private fun dp(v: Int): Int = (v * resources.displayMetrics.density + 0.5f).toInt()

    private fun toast(s: String) {
        Toast.makeText(applicationContext, s, Toast.LENGTH_SHORT).show()
    }

    private fun safeRemove(v: View) {
        try {
            wm.removeView(v)
        } catch (e: Exception) {
            // sudah dilepas
        }
    }

    private fun rounded(color: Int, radiusDp: Int): GradientDrawable {
        val d = GradientDrawable()
        d.setColor(color)
        d.cornerRadius = dp(radiusDp).toFloat()
        return d
    }

    private fun overlayLp(w: Int, h: Int, flags: Int): WindowManager.LayoutParams {
        val lp = WindowManager.LayoutParams(
            w, h, WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY, flags, PixelFormat.TRANSLUCENT
        )
        lp.gravity = Gravity.TOP or Gravity.START
        return lp
    }

    private fun makeButton(label: String, onClick: () -> Unit): TextView {
        val b = TextView(this)
        b.text = label
        b.textSize = 10.5f
        b.setTextColor(Color.WHITE)
        b.gravity = Gravity.CENTER
        b.setPadding(dp(2), dp(7), dp(2), dp(7))
        b.background = rounded(Color.parseColor("#37474F"), 6)
        val lp = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
        lp.setMargins(dp(2), dp(2), dp(2), dp(2))
        b.layoutParams = lp
        b.setOnClickListener { onClick() }
        return b
    }

    private fun row(vararg views: View): LinearLayout {
        val r = LinearLayout(this)
        r.orientation = LinearLayout.HORIZONTAL
        for (v in views) r.addView(v)
        return r
    }

    private fun attachDrag(
        handle: View, target: View, lp: WindowManager.LayoutParams, onClick: (() -> Unit)?
    ) {
        var sx = 0
        var sy = 0
        var tx = 0f
        var ty = 0f
        var moved = false
        val slop = ViewConfiguration.get(this).scaledTouchSlop
        handle.setOnTouchListener { _, e ->
            when (e.action) {
                MotionEvent.ACTION_DOWN -> {
                    sx = lp.x; sy = lp.y; tx = e.rawX; ty = e.rawY; moved = false
                }
                MotionEvent.ACTION_MOVE -> {
                    val dx = e.rawX - tx
                    val dy = e.rawY - ty
                    if (!moved && (Math.abs(dx) > slop || Math.abs(dy) > slop)) moved = true
                    if (moved) {
                        lp.x = sx + dx.toInt()
                        lp.y = sy + dy.toInt()
                        wm.updateViewLayout(target, lp)
                    }
                }
                MotionEvent.ACTION_UP -> {
                    if (!moved) onClick?.invoke()
                }
            }
            true
        }
    }

    /** Ukuran papan (px): dibuat sebesar mungkin supaya bidak mudah digeser. */
    private fun boardPx(): Int {
        val dm = resources.displayMetrics
        val maxW = dm.widthPixels - dp(16)
        val b = minOf(dp(270), dm.heightPixels - dp(40), (maxW * 0.55f).toInt())
        return maxOf(b, dp(150))
    }

    /** Lebar kolom informasi di sebelah kanan papan (px). */
    private fun rightPx(board: Int): Int {
        val dm = resources.displayMetrics
        val maxW = dm.widthPixels - dp(16)
        return maxOf(minOf(dp(230), maxW - board - dp(24)), dp(140))
    }

    private fun applyPanelSizes() {
        val b = boardPx()
        boardView.layoutParams = LinearLayout.LayoutParams(b, b)
        val rp = LinearLayout.LayoutParams(rightPx(b), LinearLayout.LayoutParams.WRAP_CONTENT)
        rp.leftMargin = dp(8)
        rightCol.layoutParams = rp
        val sh = maxOf(dp(48), minOf(dp(110), b - dp(150)))
        insightScroll.layoutParams = LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, sh)
    }

    private fun createUi() {
        uiCreated = true
        val notFocus = WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE

        // --- gelembung
        bubble = TextView(this)
        bubble.text = "♞︎"
        bubble.textSize = 26f
        bubble.gravity = Gravity.CENTER
        bubble.setTextColor(Color.BLACK)
        bubble.background = rounded(Color.parseColor("#FFC107"), 28)
        bubbleLp = overlayLp(dp(52), dp(52), notFocus)
        bubbleLp.x = dp(8)
        bubbleLp.y = dp(160)
        wm.addView(bubble, bubbleLp)
        attachDrag(bubble, bubble, bubbleLp) { togglePanel() }

        // --- panel (horizontal: papan di kiri, info + tombol di kanan)
        panel = LinearLayout(this)
        panel.orientation = LinearLayout.HORIZONTAL
        panel.setPadding(dp(8), dp(6), dp(8), dp(8))
        panel.background = rounded(Color.parseColor("#F2181C1F"), 12)

        boardView = BoardView(this)
        boardView.flipped = prefs.playBlack
        boardView.onMove = { m -> onUserMove(m) }
        panel.addView(boardView)

        rightCol = LinearLayout(this)
        rightCol.orientation = LinearLayout.VERTICAL
        panel.addView(rightCol)

        // header: judul (seret di sini) + tombol sembunyikan + tombol tutup
        val title = TextView(this)
        title.text = "\u265e Papan Analisis  (seret)"
        title.setTextColor(Color.parseColor("#FFC107"))
        title.textSize = 12f
        title.setPadding(0, dp(4), 0, dp(4))
        title.layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
        val btnHide = TextView(this)
        btnHide.text = "\u2013"
        btnHide.textSize = 16f
        btnHide.setTextColor(Color.WHITE)
        btnHide.gravity = Gravity.CENTER
        btnHide.setPadding(dp(12), dp(1), dp(12), dp(1))
        btnHide.background = rounded(Color.parseColor("#37474F"), 6)
        btnHide.setOnClickListener { togglePanel() }
        val btnClose = TextView(this)
        btnClose.text = "\u2715"
        btnClose.textSize = 14f
        btnClose.setTextColor(Color.WHITE)
        btnClose.gravity = Gravity.CENTER
        btnClose.setPadding(dp(10), dp(3), dp(10), dp(3))
        btnClose.background = rounded(Color.parseColor("#B71C1C"), 6)
        val closeLp = LinearLayout.LayoutParams(
            LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT
        )
        closeLp.leftMargin = dp(4)
        btnClose.layoutParams = closeLp
        btnClose.setOnClickListener { stopSelf() }
        rightCol.addView(row(title, btnHide, btnClose))

        tvStatus = TextView(this)
        tvStatus.setTextColor(Color.parseColor("#90A4AE"))
        tvStatus.textSize = 10f
        tvStatus.text = "Siap. Seret bidak atau ketuk dua kotak."
        rightCol.addView(tvStatus)

        tvBest = TextView(this)
        tvBest.setTextColor(Color.parseColor("#69F0AE"))
        tvBest.textSize = 14f
        tvBest.setPadding(0, dp(3), 0, dp(2))
        rightCol.addView(tvBest)

        tvLines = TextView(this)
        tvLines.setTextColor(Color.parseColor("#CFD8DC"))
        tvLines.textSize = 10.5f
        rightCol.addView(tvLines)

        tvInsight = TextView(this)
        tvInsight.setTextColor(Color.WHITE)
        tvInsight.textSize = 11f
        insightScroll = ScrollView(this)
        insightScroll.setPadding(0, dp(3), 0, dp(3))
        insightScroll.addView(tvInsight)
        rightCol.addView(insightScroll)

        btnSide = makeButton("Putar") { toggleSide() }
        btnArrow = makeButton("Panah: ON") { toggleArrow() }
        btnTime = makeButton("2.0s") { cycleTime() }
        btnRec = makeButton("Rekam \u25cf") { onRecordClicked() }
        rightCol.addView(row(
            makeButton("\u21b6 Undo") { onUndo() },
            makeButton("Reset") { onReset() },
            btnRec
        ))
        rightCol.addView(row(btnSide, btnArrow, btnTime))

        applyPanelSizes()

        panelLp = overlayLp(WindowManager.LayoutParams.WRAP_CONTENT, WindowManager.LayoutParams.WRAP_CONTENT, notFocus)
        panelLp.x = dp(8)
        panelLp.y = dp(8)
        panel.visibility = View.GONE
        wm.addView(panel, panelLp)
        attachDrag(title, panel, panelLp, null)

        refreshButtons()
        onPositionChanged()
    }

    private fun togglePanel() {
        panelVisible = !panelVisible
        panel.visibility = if (panelVisible) View.VISIBLE else View.GONE
    }

    private fun refreshButtons() {
        btnSide.text = if (prefs.playBlack) "Bawah: Hitam" else "Bawah: Putih"
        btnArrow.text = if (prefs.showArrow) "Panah: ON" else "Panah: OFF"
        btnTime.text = String.format(Locale.US, "\u23f1 %.1fs", prefs.thinkMs / 1000.0)
        btnRec.text = if (recorder != null) "Rekam \u25a0" else "Rekam \u25cf"
    }

    // ------------------------------------------------------------- tombol

    private fun toggleSide() {
        prefs.playBlack = !prefs.playBlack
        boardView.flipped = prefs.playBlack
        refreshButtons()
    }

    private fun toggleArrow() {
        prefs.showArrow = !prefs.showArrow
        refreshButtons()
        if (!prefs.showArrow) {
            boardView.hintFrom = -1
            boardView.hintTo = -1
            boardView.invalidate()
        } else {
            onPositionChanged()
        }
    }

    private fun cycleTime() {
        prefs.thinkMs = when (prefs.thinkMs) {
            1000L -> 2000L
            2000L -> 5000L
            else -> 1000L
        }
        refreshButtons()
        onPositionChanged()
    }

    private fun onUndo() {
        if (game.undo()) onPositionChanged()
    }

    private fun onReset() {
        game = Game()
        onPositionChanged()
        toast("Papan direset ke posisi awal")
    }

    /** Dipanggil BoardView dengan langkah legal yang sudah dipilih pengguna. */
    private fun onUserMove(m: Int) {
        if (game.play(m)) onPositionChanged()
    }

    // ------------------------------------------------------------- analisis

    private fun onPositionChanged() {
        val p = game.current()
        boardView.pos = p
        boardView.flipped = prefs.playBlack
        val lm = game.lastMove()
        boardView.lastFrom = if (lm >= 0) Move.from(lm) else -1
        boardView.lastTo = if (lm >= 0) Move.to(lm) else -1
        boardView.hintFrom = -1
        boardView.hintTo = -1
        boardView.invalidate()
        val status = game.statusText()
        if (status.isNotEmpty()) {
            tvBest.text = status
            tvLines.text = ""
            tvInsight.text = "Partai selesai."
            currentEngine?.stop()
            analysisToken++
            return
        }
        tvBest.text = "Menganalisis…"
        tvStatus.text = "Langkah ke-" + game.moveCount() + (if (capturing) " · merekam layar" else "")
        startAnalysis()
    }

    private fun startAnalysis() {
        analysisToken++
        val token = analysisToken
        currentEngine?.stop()
        val u = uci
        val eng: Analyzer = if (u != null && u.isAlive) u else Engine()
        engineName = if (eng is UciEngine) eng.name else "Mesin Java (cadangan)"
        currentEngine = eng
        val pos = game.current()
        val hist = game.history()
        val ms = prefs.thinkMs
        executor.execute {
            try {
                val res = eng.analyze(pos, 14, ms, 3)
                handler.post { if (token == analysisToken) showResult(pos, res, hist) }
            } catch (e: Exception) {
                handler.post { if (token == analysisToken) tvBest.text = "Analisis gagal" }
            }
        }
    }

    private fun pvText(pos: Position, pv: List<Int>, max: Int): String {
        val sb = StringBuilder()
        var q = pos
        var n = 0
        for (m in pv) {
            if (n >= max) break
            if (!q.legal().contains(m)) break
            sb.append(q.san(m)).append(' ')
            q = q.play(m)
            n++
        }
        return sb.toString().trim()
    }

    private fun showResult(pos: Position, res: Engine.Result, hist: String) {
        val best = res.best() ?: return
        val san = pos.san(best.move)
        val score = Engine.scoreText(best.score, pos.side)
        val who = if (pos.side == 1) "Putih" else "Hitam"
        tvBest.text = "Terbaik untuk $who: $san  ($score)"
        val sb = StringBuilder()
        for ((i, l) in res.lines.withIndex()) {
            sb.append(i + 1).append(". ").append(Engine.scoreText(l.score, pos.side)).append("  ")
                .append(pvText(pos, l.pv, 5)).append('\n')
        }
        tvLines.text = sb.toString().trimEnd()
        val notes = Insight.describe(pos, res, hist)
        tvInsight.text = notes.joinToString("\n") { "• $it" }
        tvStatus.text = engineName + " · d" + res.depth + " · " + res.nodes / 1000 + "k node" +
            (if (capturing) " · merekam layar" else "")
        if (prefs.showArrow) {
            boardView.hintFrom = Move.from(best.move)
            boardView.hintTo = Move.to(best.move)
        } else {
            boardView.hintFrom = -1
            boardView.hintTo = -1
        }
        boardView.invalidate()
    }

    // --------------------------------------------------------------- Stockfish

    /** Jalankan Stockfish (libstockfish.so dari paket APK) di thread terpisah. */
    private fun startStockfishAsync() {
        val dir = applicationInfo.nativeLibraryDir
        Thread {
            try {
                val path = "$dir/libstockfish.so"
                if (!File(path).exists()) throw java.io.IOException("libstockfish.so tidak ada")
                val cores = Runtime.getRuntime().availableProcessors()
                val threads = Math.max(1, Math.min(4, cores - 1))
                val e = UciEngine.start(path, threads, 64)
                uci = e
                engineName = e.name
                handler.post {
                    if (uiCreated) {
                        toast("Mesin: " + e.name)
                        onPositionChanged()
                    }
                }
            } catch (ex: Exception) {
                engineName = "Mesin Java (cadangan)"
                handler.post { if (uiCreated) toast("Stockfish tidak tersedia, memakai mesin cadangan") }
            }
        }.start()
    }

    // ------------------------------------------------- tangkap layar & rekam video

    @Suppress("DEPRECATION")
    private fun startCapture(code: Int, data: Intent) {
        stopCapture()
        try {
            val mpm = getSystemService(Context.MEDIA_PROJECTION_SERVICE) as MediaProjectionManager
            val proj = mpm.getMediaProjection(code, data)
            proj.registerCallback(object : MediaProjection.Callback() {
                override fun onStop() {
                    handler.post {
                        stopRecording(true)
                        stopCapture()
                        if (uiCreated) refreshButtons()
                    }
                }
            }, handler)
            projection = proj

            val dm = DisplayMetrics()
            val display = (getSystemService(Context.DISPLAY_SERVICE) as DisplayManager)
                .getDisplay(Display.DEFAULT_DISPLAY)
            display.getRealMetrics(dm)
            capW = dm.widthPixels
            capH = dm.heightPixels

            val ct = HandlerThread("catur-capture")
            ct.start()
            captureThread = ct
            val ch = Handler(ct.looper)
            captureHandler = ch

            val reader = ImageReader.newInstance(capW, capH, PixelFormat.RGBA_8888, 3)
            imageReader = reader
            reader.setOnImageAvailableListener({ r -> onImage(r) }, ch)
            virtualDisplay = proj.createVirtualDisplay(
                "catur-capture", capW, capH, dm.densityDpi,
                DisplayManager.VIRTUAL_DISPLAY_FLAG_AUTO_MIRROR, reader.surface, null, null
            )
            capturing = true
            ch.postDelayed(heartbeat, 500)
            refreshButtons()
        } catch (e: Exception) {
            capturing = false
            toast("Gagal memulai tangkap layar")
        }
    }

    private fun stopCapture() {
        stopRecording(false)
        capturing = false
        captureHandler?.removeCallbacksAndMessages(null)
        try { imageReader?.setOnImageAvailableListener(null, null) } catch (e: Exception) { }
        try { virtualDisplay?.release() } catch (e: Exception) { }
        try { imageReader?.close() } catch (e: Exception) { }
        try { projection?.stop() } catch (e: Exception) { }
        try { captureThread?.quitSafely() } catch (e: Exception) { }
        virtualDisplay = null
        imageReader = null
        projection = null
        captureThread = null
        captureHandler = null
        frameBmp = null
    }

    private fun onRecordClicked() {
        if (recorder != null) {
            stopRecording(true)
            stopCapture() // lepaskan izin tangkap layar agar indikator rekam layar hilang
            refreshButtons()
            return
        }
        if (!capturing) {
            val i = Intent(this, MainActivity::class.java)
            i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP)
            i.putExtra("request_projection", true)
            i.putExtra("from_overlay", true)
            i.putExtra("start_record", true)
            startActivity(i)
            return
        }
        startRecording()
    }

    private fun startRecording() {
        if (recorder != null || !capturing) return
        try {
            val r = ScreenRecorder(this, capW, capH)
            r.start()
            lastPushNs = 0L
            recorder = r
            if (uiCreated) refreshButtons()
            toast("Merekam layar. Ketuk Rekam ■ untuk berhenti.")
        } catch (e: Exception) {
            recorder = null
            toast("Gagal memulai rekaman: " + (e.message ?: "kesalahan encoder"))
        }
    }

    private fun stopRecording(announce: Boolean) {
        val r = recorder ?: return
        recorder = null
        val name = r.outputName
        val saved = r.stop()
        if (uiCreated) refreshButtons()
        if (announce) {
            toast(if (saved) "Video tersimpan: Movies/CaturOverlay/$name" else "Rekaman kosong, tidak disimpan")
        }
    }

    /** Penerimaan frame layar (thread tangkap): hanya diteruskan ke perekam video. */
    private fun onImage(r: ImageReader) {
        val img: android.media.Image? = try {
            r.acquireLatestImage()
        } catch (e: Exception) {
            null
        }
        if (img == null) return
        try {
            val rec = recorder
            if (rec != null && rec.active) {
                val now = System.nanoTime()
                if (now - lastPushNs >= 60_000_000L) {
                    val plane = img.planes[0]
                    val bw = plane.rowStride / plane.pixelStride
                    var bmp = frameBmp
                    if (bmp == null || bmp.width != bw || bmp.height != img.height) {
                        bmp = Bitmap.createBitmap(bw, img.height, Bitmap.Config.ARGB_8888)
                        frameBmp = bmp
                    }
                    val buf = plane.buffer
                    buf.rewind()
                    bmp.copyPixelsFromBuffer(buf)
                    rec.push(bmp)
                    lastPushNs = now
                }
            }
        } catch (e: Exception) {
            // abaikan frame bermasalah
        } finally {
            img.close()
        }
    }

    /** Layar statis tidak mengirim frame baru: ulangi frame terakhir agar video tetap berjalan. */
    private val heartbeat = object : Runnable {
        override fun run() {
            val rec = recorder
            val bmp = frameBmp
            if (rec != null && rec.active && bmp != null) {
                val now = System.nanoTime()
                if (now - lastPushNs > 500_000_000L) {
                    rec.push(bmp)
                    lastPushNs = now
                }
            }
            captureHandler?.postDelayed(this, 500)
        }
    }
}

/** Dipakai MainActivity untuk menampilkan status layanan. */
var running: Boolean = false
