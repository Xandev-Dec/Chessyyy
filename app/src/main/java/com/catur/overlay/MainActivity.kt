package com.catur.overlay

import android.Manifest
import android.app.Activity
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Color
import android.graphics.drawable.GradientDrawable
import android.media.projection.MediaProjectionManager
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.provider.Settings
import android.view.Gravity
import android.view.View
import android.widget.Button
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import android.widget.Toast
import java.io.File

class MainActivity : Activity() {

    companion object {
        private const val REQ_OVERLAY = 41
        private const val REQ_PROJECTION = 42
        private const val REQ_NOTIF = 43
    }

    private lateinit var tvStatus: TextView
    private lateinit var etFen: EditText
    private var fromOverlay = false

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        buildUi()
        handleIntent(intent)
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        handleIntent(intent)
    }

    override fun onResume() {
        super.onResume()
        refreshStatus()
    }

    private fun handleIntent(i: Intent?) {
        if (i != null && i.getBooleanExtra("request_projection", false)) {
            fromOverlay = i.getBooleanExtra("from_overlay", false)
            i.removeExtra("request_projection")
            requestProjection()
        }
    }

    private fun dp(v: Int): Int = (v * resources.displayMetrics.density + 0.5f).toInt()

    private fun button(label: String, onClick: () -> Unit): Button {
        val b = Button(this)
        b.text = label
        b.isAllCaps = false
        b.setTextColor(Color.WHITE)
        val bg = GradientDrawable()
        bg.setColor(Color.parseColor("#37474F"))
        bg.cornerRadius = dp(10).toFloat()
        b.background = bg
        val lp = LinearLayout.LayoutParams(
            LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT
        )
        lp.setMargins(0, dp(6), 0, dp(6))
        b.layoutParams = lp
        b.setOnClickListener { onClick() }
        return b
    }

    private fun text(s: String, size: Float, color: String): TextView {
        val t = TextView(this)
        t.text = s
        t.textSize = size
        t.setTextColor(Color.parseColor(color))
        t.setPadding(0, dp(4), 0, dp(4))
        return t
    }

    private fun buildUi() {
        val root = LinearLayout(this)
        root.orientation = LinearLayout.VERTICAL
        root.setPadding(dp(20), dp(28), dp(20), dp(28))
        root.setBackgroundColor(Color.parseColor("#121417"))

        root.addView(text("♞ Catur Overlay", 28f, "#FFC107"))
        root.addView(
            text(
                "Asisten catur melayang: merekam langkah, menampilkan langkah terbaik, " +
                    "dan menjelaskan posisi (fase, pembukaan, ancaman, struktur, saran).", 14f, "#CFD8DC"
            )
        )
        tvStatus = text("", 13f, "#69F0AE")
        root.addView(tvStatus)

        root.addView(button("1. Izinkan tampil di atas aplikasi lain") { requestOverlayPermission() })
        root.addView(button("2. Mulai overlay") { startOverlay() })
        root.addView(text(
            "Setelah overlay tampil: buka aplikasi catur Anda, ketuk ikon ♞ kuning, tekan " +
                "\"Kalibrasi\" lalu seret kotak mengikuti papan. Tekan \"Auto ▶\" untuk merekam langkah " +
                "otomatis dari layar (posisi awal harus sama dengan posisi aplikasi).", 12f, "#90A4AE"
        ))

        root.addView(text("Atur posisi dari FEN (bila partai sudah berjalan):", 13f, "#CFD8DC"))
        etFen = EditText(this)
        etFen.setTextColor(Color.WHITE)
        etFen.setHintTextColor(Color.parseColor("#607D8B"))
        etFen.hint = "rnbqkbnr/pppppppp/8/8/8/8/PPPPPPPP/RNBQKBNR w KQkq - 0 1"
        etFen.textSize = 12f
        etFen.setSingleLine(false)
        root.addView(etFen)
        root.addView(button("Terapkan FEN ke overlay") { applyFen() })

        root.addView(button("Bagikan PGN terakhir") { sharePgn() })
        root.addView(button("Hentikan overlay") {
            val i = Intent(this, OverlayService::class.java)
            i.action = OverlayService.ACTION_STOP
            startService(i)
            refreshStatusLater()
        })

        root.addView(
            text(
                "Gunakan untuk analisis, latihan, melawan bot, dan mengulas partai sendiri. " +
                    "Jangan dipakai pada partai online berperingkat atau turnamen: itu melanggar " +
                    "aturan fair play situs catur dan dapat membuat akun diblokir.", 12f, "#FF8A65"
            )
        )

        val sv = ScrollView(this)
        sv.setBackgroundColor(Color.parseColor("#121417"))
        sv.addView(root)
        setContentView(sv)
    }

    private fun refreshStatusLater() {
        tvStatus.postDelayed({ refreshStatus() }, 600)
    }

    private fun refreshStatus() {
        val perm = if (Settings.canDrawOverlays(this)) "izin overlay: OK" else "izin overlay: BELUM"
        val svc = if (running) "overlay: AKTIF" else "overlay: mati"
        tvStatus.text = "$perm  ·  $svc"
    }

    private fun requestOverlayPermission() {
        if (Settings.canDrawOverlays(this)) {
            toast("Izin sudah diberikan")
            return
        }
        val i = Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION, Uri.parse("package:$packageName"))
        startActivityForResult(i, REQ_OVERLAY)
    }

    private fun startOverlay() {
        if (!Settings.canDrawOverlays(this)) {
            toast("Berikan izin overlay dulu (langkah 1)")
            return
        }
        if (Build.VERSION.SDK_INT >= 33 &&
            checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED
        ) {
            requestPermissions(arrayOf(Manifest.permission.POST_NOTIFICATIONS), REQ_NOTIF)
        }
        val i = Intent(this, OverlayService::class.java)
        i.action = OverlayService.ACTION_START
        startForegroundService(i)
        toast("Overlay dimulai. Cari ikon ♞ kuning di layar.")
        refreshStatusLater()
    }

    @Suppress("DEPRECATION")
    private fun requestProjection() {
        val mpm = getSystemService(Context.MEDIA_PROJECTION_SERVICE) as MediaProjectionManager
        startActivityForResult(mpm.createScreenCaptureIntent(), REQ_PROJECTION)
    }

    private fun applyFen() {
        val fen = etFen.text.toString().trim()
        if (fen.isEmpty()) {
            toast("Isi FEN dulu")
            return
        }
        val i = Intent(this, OverlayService::class.java)
        i.action = OverlayService.ACTION_SET_FEN
        i.putExtra("fen", fen)
        startForegroundService(i)
    }

    private fun sharePgn() {
        val dir = File(getExternalFilesDir(null), "games")
        val files = dir.listFiles()
        if (files == null || files.isEmpty()) {
            toast("Belum ada partai tersimpan")
            return
        }
        var latest = files[0]
        for (f in files) if (f.lastModified() > latest.lastModified()) latest = f
        val send = Intent(Intent.ACTION_SEND)
        send.type = "text/plain"
        send.putExtra(Intent.EXTRA_SUBJECT, latest.name)
        send.putExtra(Intent.EXTRA_TEXT, latest.readText())
        startActivity(Intent.createChooser(send, "Bagikan PGN"))
    }

    @Suppress("DEPRECATION")
    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        super.onActivityResult(requestCode, resultCode, data)
        if (requestCode == REQ_PROJECTION) {
            if (resultCode == RESULT_OK && data != null) {
                val i = Intent(this, OverlayService::class.java)
                i.action = OverlayService.ACTION_PROJECTION
                i.putExtra("code", resultCode)
                i.putExtra("data", data)
                startForegroundService(i)
            } else {
                toast("Izin tangkap layar ditolak")
            }
            if (fromOverlay) {
                fromOverlay = false
                finish()
            }
        }
        refreshStatusLater()
    }

    private fun toast(s: String) {
        Toast.makeText(this, s, Toast.LENGTH_SHORT).show()
    }
}
