package com.catur.overlay

import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Path
import android.view.MotionEvent
import android.view.View
import android.view.ViewConfiguration
import com.catur.overlay.chess.Move
import com.catur.overlay.chess.Position

private val GLYPH = arrayOf(
    "",
    "\u265f\ufe0e", // pion
    "\u265e\ufe0e", // kuda
    "\u265d\ufe0e", // gajah
    "\u265c\ufe0e", // benteng
    "\u265b\ufe0e", // menteri
    "\u265a\ufe0e"  // raja
)

/** Urutan pilihan promosi yang ditampilkan. */
private val PROMO_ORDER = intArrayOf(Position.Q, Position.R, Position.B, Position.N)

/** Menggambar panah dari (x1,y1) ke (x2,y2). */
fun drawArrow(c: Canvas, p: Paint, x1: Float, y1: Float, x2: Float, y2: Float, w: Float) {
    val dx = x2 - x1
    val dy = y2 - y1
    val len = Math.sqrt((dx * dx + dy * dy).toDouble()).toFloat()
    if (len < 1f) return
    val ux = dx / len
    val uy = dy / len
    val head = w * 2.6f
    p.style = Paint.Style.STROKE
    p.strokeWidth = w
    p.strokeCap = Paint.Cap.ROUND
    c.drawLine(x1, y1, x2 - ux * head * 0.6f, y2 - uy * head * 0.6f, p)
    val bx = x2 - ux * head
    val by = y2 - uy * head
    val path = Path()
    path.moveTo(x2, y2)
    path.lineTo(bx - uy * head * 0.6f, by + ux * head * 0.6f)
    path.lineTo(bx + uy * head * 0.6f, by - ux * head * 0.6f)
    path.close()
    p.style = Paint.Style.FILL
    c.drawPath(path, p)
}

/**
 * Papan analisis interaktif.
 *
 * - Seret bidak ke kotak tujuan, atau ketuk bidak lalu ketuk kotak tujuan.
 * - Titik hijau menandai langkah legal bidak yang dipilih (cincin = menangkap).
 * - Promosi: pilihan menteri/benteng/gajah/kuda muncul di kolom tujuan.
 * Hanya langkah legal yang diteruskan lewat [onMove].
 */
class BoardView(ctx: Context) : View(ctx) {
    private var legal: IntArray = Position.start().legal()

    var pos: Position = Position.start()
        set(value) {
            field = value
            legal = value.legal()
            selected = -1
            promoFrom = -1
            promoTo = -1
            dragging = false
            moved = false
            invalidate()
        }
    var flipped: Boolean = false
        set(value) { field = value; invalidate() }
    var lastFrom: Int = -1
    var lastTo: Int = -1
    var hintFrom: Int = -1
    var hintTo: Int = -1
    var selected: Int = -1
        set(value) { field = value; invalidate() }

    /** Dipanggil dengan langkah legal (sudah termasuk jenis promosi) saat pengguna melangkah. */
    var onMove: ((Int) -> Unit)? = null

    private var promoFrom = -1
    private var promoTo = -1
    private var dragging = false
    private var moved = false
    private var dragX = 0f
    private var dragY = 0f
    private var downX = 0f
    private var downY = 0f
    private val slop = ViewConfiguration.get(ctx).scaledTouchSlop

    private val light = Paint().apply { color = Color.parseColor("#EEEED2") }
    private val dark = Paint().apply { color = Color.parseColor("#769656") }
    private val lastPaint = Paint().apply { color = Color.argb(110, 255, 235, 59) }
    private val selPaint = Paint().apply { color = Color.argb(150, 33, 150, 243) }
    private val dim = Paint().apply { color = Color.argb(150, 0, 0, 0) }
    private val promoBg = Paint().apply { color = Color.argb(245, 250, 250, 250) }
    private val dot = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.argb(150, 20, 85, 30) }
    private val ring = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.argb(150, 20, 85, 30)
        style = Paint.Style.STROKE
    }
    private val fill = Paint(Paint.ANTI_ALIAS_FLAG).apply { textAlign = Paint.Align.CENTER }
    private val stroke = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        textAlign = Paint.Align.CENTER
        style = Paint.Style.STROKE
        color = Color.BLACK
    }
    private val arrow = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.argb(210, 0, 200, 83) }

    /** Kolom dan baris layar (0..7) untuk sebuah kotak, memperhitungkan orientasi papan. */
    private fun cellOf(sq: Int): IntArray {
        val file = sq and 7
        val rank = sq shr 3
        val col = if (flipped) 7 - file else file
        val row = if (flipped) rank else 7 - rank
        return intArrayOf(col, row)
    }

    private fun squareAt(x: Float, y: Float): Int {
        val cs = width / 8f
        val col = (x / cs).toInt().coerceIn(0, 7)
        val row = (y / cs).toInt().coerceIn(0, 7)
        val file = if (flipped) 7 - col else col
        val rank = if (flipped) row else 7 - row
        return rank * 8 + file
    }

    private fun drawPiece(c: Canvas, v: Int, cx: Float, cy: Float) {
        val t = Math.abs(v)
        fill.color = if (v > 0) Color.WHITE else Color.parseColor("#111111")
        val ty = cy - (fill.ascent() + fill.descent()) / 2f
        c.drawText(GLYPH[t], cx, ty, stroke)
        c.drawText(GLYPH[t], cx, ty, fill)
    }

    override fun onDraw(c: Canvas) {
        val cs = width / 8f
        fill.textSize = cs * 0.82f
        stroke.textSize = cs * 0.82f
        stroke.strokeWidth = cs * 0.04f
        ring.strokeWidth = cs * 0.08f

        for (row in 0..7) {
            for (col in 0..7) {
                val file = if (flipped) 7 - col else col
                val rank = if (flipped) row else 7 - row
                val sq = rank * 8 + file
                val isLight = (file + rank) % 2 == 1
                val x = col * cs
                val y = row * cs
                c.drawRect(x, y, x + cs, y + cs, if (isLight) light else dark)
                if (sq == lastFrom || sq == lastTo) c.drawRect(x, y, x + cs, y + cs, lastPaint)
                if (sq == selected) c.drawRect(x, y, x + cs, y + cs, selPaint)
                val v = pos.b[sq]
                val lifted = dragging && moved && sq == selected
                if (v != 0 && !lifted) drawPiece(c, v, x + cs / 2f, y + cs / 2f)
            }
        }

        // Titik langkah legal untuk bidak terpilih.
        if (selected >= 0 && promoTo < 0) {
            for (m in legal) {
                if (Move.from(m) != selected) continue
                val promo = Move.promo(m)
                if (promo != 0 && promo != Position.Q) continue // satu penanda saja untuk promosi
                val to = Move.to(m)
                val cell = cellOf(to)
                val cx = (cell[0] + 0.5f) * cs
                val cy = (cell[1] + 0.5f) * cs
                if (pos.b[to] != 0) c.drawCircle(cx, cy, cs * 0.46f, ring)
                else c.drawCircle(cx, cy, cs * 0.16f, dot)
            }
        }

        // Panah langkah terbaik dari mesin.
        if (hintFrom >= 0 && hintTo >= 0) {
            val a = cellOf(hintFrom)
            val b = cellOf(hintTo)
            drawArrow(c, arrow, (a[0] + 0.5f) * cs, (a[1] + 0.5f) * cs,
                (b[0] + 0.5f) * cs, (b[1] + 0.5f) * cs, cs * 0.16f)
        }

        // Bidak yang sedang diseret, diangkat sedikit agar tidak tertutup jari.
        if (dragging && moved && selected >= 0) {
            val v = pos.b[selected]
            if (v != 0) drawPiece(c, v, dragX, dragY - cs * 0.5f)
        }

        // Pemilih promosi.
        if (promoTo >= 0) {
            c.drawRect(0f, 0f, width.toFloat(), height.toFloat(), dim)
            val base = cellOf(promoTo)
            val dir = if (base[1] == 0) 1 else -1
            for (i in PROMO_ORDER.indices) {
                val x = base[0] * cs
                val y = (base[1] + dir * i) * cs
                c.drawRect(x, y, x + cs, y + cs, promoBg)
                drawPiece(c, pos.side * PROMO_ORDER[i], x + cs / 2f, y + cs / 2f)
            }
        }
    }

    /** Coba langkah dari -> ke. Kirim ke [onMove] bila legal, atau buka pemilih promosi. */
    private fun attempt(from: Int, to: Int) {
        if (from < 0) return
        var count = 0
        var single = -1
        for (m in legal) {
            if (Move.from(m) == from && Move.to(m) == to) {
                count++
                single = m
            }
        }
        if (count == 0) {
            selected = -1
            return
        }
        if (count == 1) {
            selected = -1
            onMove?.invoke(single)
            return
        }
        promoFrom = from
        promoTo = to
        invalidate()
    }

    private fun choosePromotion(x: Float, y: Float) {
        val cs = width / 8f
        val base = cellOf(promoTo)
        val dir = if (base[1] == 0) 1 else -1
        val col = (x / cs).toInt()
        val row = (y / cs).toInt()
        var chosen = -1
        if (col == base[0]) {
            val i = (row - base[1]) * dir
            if (i in PROMO_ORDER.indices) chosen = Move.make(promoFrom, promoTo, PROMO_ORDER[i])
        }
        promoFrom = -1
        promoTo = -1
        selected = -1
        invalidate()
        if (chosen >= 0) onMove?.invoke(chosen)
    }

    override fun onTouchEvent(e: MotionEvent): Boolean {
        when (e.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                if (promoTo >= 0) return true
                downX = e.x
                downY = e.y
                dragX = e.x
                dragY = e.y
                moved = false
                val sq = squareAt(e.x, e.y)
                val v = pos.b[sq]
                if (v != 0 && (v > 0) == (pos.side > 0)) {
                    selected = sq
                    dragging = true
                } else {
                    dragging = false
                }
            }
            MotionEvent.ACTION_MOVE -> {
                if (dragging) {
                    dragX = e.x
                    dragY = e.y
                    if (!moved && (Math.abs(e.x - downX) > slop || Math.abs(e.y - downY) > slop)) {
                        moved = true
                    }
                    invalidate()
                }
            }
            MotionEvent.ACTION_UP -> {
                if (promoTo >= 0) {
                    choosePromotion(e.x, e.y)
                    return true
                }
                val sq = squareAt(e.x, e.y)
                val wasDragging = dragging
                val wasMoved = moved
                dragging = false
                moved = false
                if (wasDragging) {
                    if (wasMoved && sq != selected) attempt(selected, sq) else invalidate()
                } else if (selected >= 0) {
                    attempt(selected, sq)
                }
            }
            MotionEvent.ACTION_CANCEL -> {
                dragging = false
                moved = false
                invalidate()
            }
        }
        return true
    }
}
