package com.catur.overlay

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.graphics.Color
import android.graphics.PixelFormat
import android.graphics.RectF
import android.graphics.drawable.GradientDrawable
import android.hardware.display.DisplayManager
import android.hardware.display.VirtualDisplay
import android.media.ImageReader
import android.media.projection.MediaProjection
import android.media.projection.MediaProjectionManager
import android.os.Build
import android.os.Handler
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
import com.catur.overlay.chess.Engine
import com.catur.overlay.chess.Game
import com.catur.overlay.chess.Insight
import com.catur.overlay.chess.Move
import com.catur.overlay.chess.MoveDetector
import com.catur.overlay.chess.Position
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.concurrent.Executors

class OverlayService : Service() {

    companion object {
        const val ACTION_START = "com.catur.overlay.START"
        const val ACTION_PROJECTION = "com.catur.overlay.PROJECTION"
        const val ACTION_SET_FEN = "com.catur.overlay.SET_FEN"
        const val ACTION_STOP = "com.catur.overlay.STOP"
        const val CHANNEL = "catur_overlay"
        const val NOTIF_ID = 77
        private const val SAMPLES = 5            // titik sampel per sisi kotak
        private const val CAPTURE_MS = 350L
    }

    private lateinit var wm: WindowManager
    private lateinit var prefs: Prefs
    private val handler = Handler(Looper.getMainLooper())
    private val executor = Executors.newSingleThreadExecutor()
    private var currentEngine: Engine? = null
    private var analysisToken = 0

    private var game = Game()
    private var savedFinished = false

    // ---- UI
    private var uiCreated = false
    private lateinit var bubble: TextView
    private lateinit var bubbleLp: WindowManager.LayoutParams
    private lateinit var panel: LinearLayout
    private lateinit var panelLp: WindowManager.LayoutParams
    private lateinit var boardView: BoardView
    private lateinit var tvBest: TextView
    private lateinit var tvLines: TextView
    private lateinit var tvInsight: TextView
    private lateinit var tvStatus: TextView
    private lateinit var btnAuto: TextView
    private lateinit var btnArrow: TextView
    private lateinit var btnTime: TextView
    private lateinit var btnSide: TextView
    private var arrowView: ArrowView? = null
    private var arrowLp: WindowManager.LayoutParams? = null
    private var calibrateView: CalibrateView? = null
    private var panelVisible = false

    // ---- Tangkap layar
    private var projection: MediaProjection? = null
    private var virtualDisplay: VirtualDisplay? = null
    private var imageReader: ImageReader? = null
    private var baseline: IntArray? = null
    private var lastFrame: IntArray? = null
    private var stableFrames = 0
    private var unmatched = 0
    private var skipDetect = false
    private var capturing = false

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onCreate() {
        super.onCreate()
        wm = getSystemService(Context.WINDOW_SERVICE) as WindowManager
        prefs = Prefs(this)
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
                if (data != null) startCapture(code, data)
            }
            ACTION_SET_FEN -> {
                val fen = intent?.getStringExtra("fen") ?: ""
                try {
                    game = Game(fen)
                    savedFinished = false
                    resyncBaseline()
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
        if (game.moveCount() > 0 && !savedFinished) saveGame()
        executor.shutdownNow()
        currentEngine?.stop()
        handler.removeCallbacksAndMessages(null)
        if (uiCreated) {
            safeRemove(bubble)
            safeRemove(panel)
        }
        arrowView?.let { safeRemove(it) }
        calibrateView?.let { safeRemove(it) }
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
            .setContentText("Ketuk ikon ♞ yang melayang untuk membuka panel analisis")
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
        b.textSize = 11f
        b.setTextColor(Color.WHITE)
        b.gravity = Gravity.CENTER
        b.setPadding(dp(2), dp(8), dp(2), dp(8))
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

        // --- panel
        panel = LinearLayout(this)
        panel.orientation = LinearLayout.VERTICAL
        panel.setPadding(dp(8), dp(6), dp(8), dp(8))
        panel.background = rounded(Color.parseColor("#F2181C1F"), 12)

        val header = TextView(this)
        header.text = "♞ Catur Overlay   (seret di sini)"
        header.setTextColor(Color.parseColor("#FFC107"))
        header.textSize = 13f
        header.setPadding(0, dp(4), 0, dp(6))
        panel.addView(header)

        boardView = BoardView(this)
        boardView.layoutParams = LinearLayout.LayoutParams(dp(272), dp(272))
        boardView.flipped = prefs.playBlack
        boardView.onSquareTap = { sq -> onManualTap(sq) }
        panel.addView(boardView)

        tvStatus = TextView(this)
        tvStatus.setTextColor(Color.parseColor("#90A4AE"))
        tvStatus.textSize = 10f
        tvStatus.text = "Siap. Ketuk dua kotak untuk memasukkan langkah."
        panel.addView(tvStatus)

        tvBest = TextView(this)
        tvBest.setTextColor(Color.parseColor("#69F0AE"))
        tvBest.textSize = 15f
        tvBest.setPadding(0, dp(4), 0, dp(2))
        panel.addView(tvBest)

        tvLines = TextView(this)
        tvLines.setTextColor(Color.parseColor("#CFD8DC"))
        tvLines.textSize = 11f
        panel.addView(tvLines)

        tvInsight = TextView(this)
        tvInsight.setTextColor(Color.WHITE)
        tvInsight.textSize = 11.5f
        val sv = ScrollView(this)
        sv.layoutParams = LinearLayout.LayoutParams(dp(272), dp(130))
        sv.setPadding(0, dp(4), 0, dp(4))
        sv.addView(tvInsight)
        panel.addView(sv)

        btnSide = makeButton("Saya: Putih") { toggleSide() }
        btnAuto = makeButton("Auto ▶") { onAutoClicked() }
        btnArrow = makeButton("Panah: ON") { toggleArrow() }
        btnTime = makeButton("1.5s") { cycleTime() }
        panel.addView(row(
            makeButton("↶ Undo") { onUndo() },
            makeButton("Reset") { onReset() },
            makeButton("Simpan") { toast(saveGame() ?: "Belum ada langkah") },
            makeButton("Tutup") { stopSelf() }
        ))
        panel.addView(row(btnSide, makeButton("Kalibrasi") { startCalibration() }, btnAuto))
        panel.addView(row(btnArrow, btnTime))

        panelLp = overlayLp(WindowManager.LayoutParams.WRAP_CONTENT, WindowManager.LayoutParams.WRAP_CONTENT, notFocus)
        panelLp.x = dp(8)
        panelLp.y = dp(60)
        panel.visibility = View.GONE
        wm.addView(panel, panelLp)
        attachDrag(header, panel, panelLp, null)

        refreshButtons()
        onPositionChanged()
    }

    private fun togglePanel() {
        panelVisible = !panelVisible
        panel.visibility = if (panelVisible) View.VISIBLE else View.GONE
    }

    private fun refreshButtons() {
        btnSide.text = if (prefs.playBlack) "Saya: Hitam" else "Saya: Putih"
        btnArrow.text = if (prefs.showArrow) "Panah: ON" else "Panah: OFF"
        btnTime.text = String.format(Locale.US, "Analisis %.1fs", prefs.thinkMs / 1000.0)
        btnAuto.text = if (capturing) "Auto ■" else "Auto ▶"
    }

    // ------------------------------------------------------------- tombol

    private fun toggleSide() {
        prefs.playBlack = !prefs.playBlack
        boardView.flipped = prefs.playBlack
        arrowView?.flipped = prefs.playBlack
        refreshButtons()
        onPositionChanged()
    }

    private fun toggleArrow() {
        prefs.showArrow = !prefs.showArrow
        refreshButtons()
        if (!prefs.showArrow) clearArrow() else onPositionChanged()
    }

    private fun cycleTime() {
        prefs.thinkMs = when (prefs.thinkMs) {
            500L -> 1500L
            1500L -> 4000L
            else -> 500L
        }
        refreshButtons()
        onPositionChanged()
    }

    private fun onUndo() {
        if (game.undo()) {
            savedFinished = false
            resyncBaseline()
            onPositionChanged()
        }
    }

    private fun onReset() {
        if (game.moveCount() > 0) saveGame()
        game = Game()
        savedFinished = false
        resyncBaseline()
        onPositionChanged()
        toast("Partai baru dimulai")
    }

    private fun onAutoClicked() {
        if (capturing) {
            stopCapture()
            refreshButtons()
            toast("Auto-rekam dihentikan")
            return
        }
        if (!prefs.hasBoard) {
            toast("Kalibrasi papan dulu")
            startCalibration()
            return
        }
        val i = Intent(this, MainActivity::class.java)
        i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP)
        i.putExtra("request_projection", true)
        i.putExtra("from_overlay", true)
        startActivity(i)
    }

    private fun onManualTap(sq: Int) {
        val p = game.current()
        val sel = boardView.selected
        val mine = p.b[sq] != 0 && (p.b[sq] > 0) == (p.side > 0)
        if (sel < 0) {
            if (mine) boardView.selected = sq
            return
        }
        if (mine) {
            boardView.selected = sq
            return
        }
        var chosen = -1
        for (m in p.legal()) {
            if (Move.from(m) == sel && Move.to(m) == sq) {
                if (Move.promo(m) == 0 || Move.promo(m) == Position.Q) chosen = m
            }
        }
        boardView.selected = -1
        if (chosen >= 0 && game.play(chosen)) {
            resyncBaseline()
            onPositionChanged()
        }
    }

    // ---------------------------------------------------------- kalibrasi

    private fun startCalibration() {
        if (calibrateView != null) return
        panel.visibility = View.GONE
        bubble.visibility = View.GONE
        val cv = CalibrateView(this) { rect -> finishCalibration(rect) }
        calibrateView = cv
        val lp = overlayLp(
            WindowManager.LayoutParams.MATCH_PARENT, WindowManager.LayoutParams.MATCH_PARENT,
            WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN or WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS
        )
        if (Build.VERSION.SDK_INT >= 28) {
            lp.layoutInDisplayCutoutMode = WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_SHORT_EDGES
        }
        wm.addView(cv, lp)
    }

    private fun finishCalibration(rect: RectF?) {
        calibrateView?.let { safeRemove(it) }
        calibrateView = null
        bubble.visibility = View.VISIBLE
        panel.visibility = if (panelVisible) View.VISIBLE else View.GONE
        if (rect == null) {
            toast("Kalibrasi dibatalkan (area terlalu kecil)")
            return
        }
        prefs.boardLeft = rect.left
        prefs.boardTop = rect.top
        prefs.boardSize = rect.width()
        val av = ensureArrowView()
        av.board = rect
        av.showGrid = true
        skipDetect = true
        handler.postDelayed({
            av.showGrid = false
            skipDetect = true
        }, 2500)
        toast("Papan tersimpan. Garis merah muda = grid yang dibaca.")
        resyncBaseline()
    }

    // ------------------------------------------------------------- panah

    private fun ensureArrowView(): ArrowView {
        val existing = arrowView
        if (existing != null) return existing
        val av = ArrowView(this)
        av.flipped = prefs.playBlack
        val lp = overlayLp(
            WindowManager.LayoutParams.MATCH_PARENT, WindowManager.LayoutParams.MATCH_PARENT,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE or
                WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN or WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS
        )
        if (Build.VERSION.SDK_INT >= 28) {
            lp.layoutInDisplayCutoutMode = WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_SHORT_EDGES
        }
        wm.addView(av, lp)
        arrowView = av
        arrowLp = lp
        if (prefs.hasBoard) {
            av.board = RectF(
                prefs.boardLeft, prefs.boardTop,
                prefs.boardLeft + prefs.boardSize, prefs.boardTop + prefs.boardSize
            )
        }
        return av
    }

    private fun setArrow(from: Int, to: Int) {
        if (!prefs.hasBoard) return
        val av = ensureArrowView()
        if (av.from != from || av.to != to) skipDetect = true
        av.setMove(from, to)
    }

    private fun clearArrow() {
        val av = arrowView ?: return
        if (av.from >= 0) skipDetect = true
        av.setMove(-1, -1)
    }

    // ------------------------------------------------------------- analisis

    private fun myTurn(p: Position): Boolean = (p.side == 1) != prefs.playBlack

    private fun onPositionChanged() {
        val p = game.current()
        boardView.pos = p
        boardView.flipped = prefs.playBlack
        val lm = game.lastMove()
        boardView.lastFrom = if (lm >= 0) Move.from(lm) else -1
        boardView.lastTo = if (lm >= 0) Move.to(lm) else -1
        boardView.hintFrom = -1
        boardView.hintTo = -1
        boardView.selected = -1
        boardView.invalidate()
        clearArrow()
        val status = game.statusText()
        if (status.isNotEmpty()) {
            tvBest.text = status
            tvLines.text = ""
            tvInsight.text = "Partai selesai. PGN tersimpan otomatis."
            currentEngine?.stop()
            analysisToken++
            if (!savedFinished) {
                savedFinished = true
                saveGame()
            }
            return
        }
        tvBest.text = "Menganalisis…"
        tvStatus.text = "Langkah ke-" + game.moveCount() + (if (capturing) " · auto-rekam aktif" else "")
        startAnalysis()
    }

    private fun startAnalysis() {
        analysisToken++
        val token = analysisToken
        currentEngine?.stop()
        val eng = Engine()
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
        val mine = myTurn(pos)
        val san = pos.san(best.move)
        val score = Engine.scoreText(best.score, pos.side)
        tvBest.text = (if (mine) "Langkah terbaik: " else "Lawan kemungkinan: ") + san + "  (" + score + ")"
        val sb = StringBuilder()
        for ((i, l) in res.lines.withIndex()) {
            sb.append(i + 1).append(". ").append(Engine.scoreText(l.score, pos.side)).append("  ")
                .append(pvText(pos, l.pv, 6)).append('\n')
        }
        tvLines.text = sb.toString().trimEnd()
        val notes = Insight.describe(pos, res, hist)
        tvInsight.text = notes.joinToString("\n") { "• $it" }
        tvStatus.text = "Kedalaman " + res.depth + " · " + res.nodes / 1000 + "k node · " +
            res.millis + " ms" + (if (capturing) " · auto-rekam aktif" else "")
        boardView.hintFrom = if (mine) Move.from(best.move) else -1
        boardView.hintTo = if (mine) Move.to(best.move) else -1
        boardView.invalidate()
        if (mine && prefs.showArrow) setArrow(Move.from(best.move), Move.to(best.move)) else clearArrow()
    }

    // ------------------------------------------------------------ simpan PGN

    private fun saveGame(): String? {
        if (game.moveCount() == 0) return null
        return try {
            val dir = File(getExternalFilesDir(null), "games")
            dir.mkdirs()
            val stamp = SimpleDateFormat("yyyyMMdd_HHmmss", Locale.US).format(Date())
            val f = File(dir, "partai_$stamp.pgn")
            val white = if (prefs.playBlack) "Lawan" else "Saya"
            val black = if (prefs.playBlack) "Saya" else "Lawan"
            f.writeText(game.toPgn(white, black, "Catur Overlay"))
            "Disimpan: " + f.name
        } catch (e: Exception) {
            "Gagal menyimpan PGN"
        }
    }

    // --------------------------------------------------- tangkap layar & deteksi

    @Suppress("DEPRECATION")
    private fun startCapture(code: Int, data: Intent) {
        stopCapture()
        try {
            val mpm = getSystemService(Context.MEDIA_PROJECTION_SERVICE) as MediaProjectionManager
            val proj = mpm.getMediaProjection(code, data)
            proj.registerCallback(object : MediaProjection.Callback() {
                override fun onStop() {
                    handler.post {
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
            val reader = ImageReader.newInstance(dm.widthPixels, dm.heightPixels, PixelFormat.RGBA_8888, 2)
            imageReader = reader
            virtualDisplay = proj.createVirtualDisplay(
                "catur-capture", dm.widthPixels, dm.heightPixels, dm.densityDpi,
                DisplayManager.VIRTUAL_DISPLAY_FLAG_AUTO_MIRROR, reader.surface, null, handler
            )
            capturing = true
            baseline = null
            lastFrame = null
            stableFrames = 0
            unmatched = 0
            skipDetect = true
            handler.postDelayed(captureTick, CAPTURE_MS)
            refreshButtons()
            toast("Auto-rekam aktif. Pastikan papan di layar sesuai posisi saat ini.")
        } catch (e: Exception) {
            capturing = false
            toast("Gagal memulai tangkap layar")
        }
    }

    private fun stopCapture() {
        capturing = false
        handler.removeCallbacks(captureTick)
        try { virtualDisplay?.release() } catch (e: Exception) { }
        try { imageReader?.close() } catch (e: Exception) { }
        try { projection?.stop() } catch (e: Exception) { }
        virtualDisplay = null
        imageReader = null
        projection = null
        baseline = null
        lastFrame = null
    }

    private fun resyncBaseline() {
        baseline = null
        lastFrame = null
        stableFrames = 0
        unmatched = 0
        skipDetect = true
    }

    private val captureTick = object : Runnable {
        override fun run() {
            if (!capturing) return
            try {
                processFrame()
            } catch (e: Exception) {
                // abaikan frame bermasalah
            }
            handler.postDelayed(this, CAPTURE_MS)
        }
    }

    /** Tanda tangan visual: luminansi SAMPLES x SAMPLES titik di tiap kotak layar. */
    private fun computeSignature(img: android.media.Image): IntArray? {
        if (!prefs.hasBoard) return null
        val plane = img.planes[0]
        val buf = plane.buffer
        val rowStride = plane.rowStride
        val pixStride = plane.pixelStride
        val cs = prefs.boardSize / 8f
        val out = IntArray(64 * SAMPLES * SAMPLES)
        var k = 0
        for (r in 0..7) {
            for (c in 0..7) {
                for (j in 0 until SAMPLES) {
                    for (i in 0 until SAMPLES) {
                        val x = (prefs.boardLeft + c * cs + (i + 0.5f) * cs / SAMPLES).toInt()
                        val y = (prefs.boardTop + r * cs + (j + 0.5f) * cs / SAMPLES).toInt()
                        var lum = 0
                        if (x >= 0 && y >= 0 && x < img.width && y < img.height) {
                            val idx = y * rowStride + x * pixStride
                            val rr = buf.get(idx).toInt() and 0xFF
                            val gg = buf.get(idx + 1).toInt() and 0xFF
                            val bb = buf.get(idx + 2).toInt() and 0xFF
                            lum = (299 * rr + 587 * gg + 114 * bb) / 1000
                        }
                        out[k++] = lum
                    }
                }
            }
        }
        return out
    }

    private fun cellToSquare(r: Int, c: Int): Int {
        return if (prefs.playBlack) r * 8 + (7 - c) else (7 - r) * 8 + c
    }

    private fun meanDiff(a: IntArray, b: IntArray): Double {
        var s = 0L
        for (i in a.indices) s += Math.abs(a[i] - b[i])
        return s.toDouble() / a.size
    }

    private fun squareDiffs(a: IntArray, b: IntArray): DoubleArray {
        val per = SAMPLES * SAMPLES
        val d = DoubleArray(64)
        for (r in 0..7) {
            for (c in 0..7) {
                val cell = r * 8 + c
                var s = 0
                for (i in 0 until per) s += Math.abs(a[cell * per + i] - b[cell * per + i])
                d[cellToSquare(r, c)] = s.toDouble() / per
            }
        }
        return d
    }

    private fun processFrame() {
        val reader = imageReader ?: return
        val img = reader.acquireLatestImage() ?: return
        val sig: IntArray? = try {
            computeSignature(img)
        } finally {
            img.close()
        }
        if (sig == null) return

        val base = baseline
        val prev = lastFrame
        lastFrame = sig
        if (base == null) {
            baseline = sig
            stableFrames = 0
            return
        }
        if (prev == null || meanDiff(sig, prev) > 2.0) {
            stableFrames = 0       // masih bergerak / animasi
            return
        }
        stableFrames++
        if (stableFrames < 2) return

        val d = squareDiffs(base, sig)
        var maxD = 0.0
        for (v in d) if (v > maxD) maxD = v
        if (skipDetect) {          // panah/grid kita sendiri baru berubah: ambil baseline baru
            skipDetect = false
            baseline = sig
            return
        }
        if (maxD < 20.0) {
            baseline = sig         // hanya drift kecil
            unmatched = 0
            return
        }
        val m = MoveDetector.detect(game.current(), d, 25.0)
        if (m >= 0) {
            val san = game.current().san(m)
            if (game.play(m)) {
                baseline = sig
                unmatched = 0
                onPositionChanged()
                tvStatus.text = "Terdeteksi: $san"
            }
        } else {
            unmatched++
            if (unmatched >= 6) {
                baseline = sig
                unmatched = 0
                tvStatus.text = "Perubahan layar tidak cocok dengan langkah legal. Gunakan Undo atau ketuk langkah manual."
            }
        }
    }
}

/** Dipakai MainActivity untuk menampilkan status layanan. */
var running: Boolean = false
