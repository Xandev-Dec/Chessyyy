package com.catur.overlay

import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import android.view.MotionEvent
import android.view.View
import com.catur.overlay.chess.Position

private val GLYPH = arrayOf(
    "", "♟︎", "♞︎", "♝︎", "♜︎", "♛︎", "♚︎"
)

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

/** Papan mini di dalam panel overlay. Ketuk dua kotak untuk memasukkan langkah manual. */
class BoardView(ctx: Context) : View(ctx) {
    var pos: Position = Position.start()
        set(value) { field = value; invalidate() }
    var flipped: Boolean = false
        set(value) { field = value; invalidate() }
    var lastFrom: Int = -1
    var lastTo: Int = -1
    var hintFrom: Int = -1
    var hintTo: Int = -1
    var selected: Int = -1
        set(value) { field = value; invalidate() }
    var onSquareTap: ((Int) -> Unit)? = null

    private val light = Paint().apply { color = Color.parseColor("#EEEED2") }
    private val dark = Paint().apply { color = Color.parseColor("#769656") }
    private val lastPaint = Paint().apply { color = Color.argb(110, 255, 235, 59) }
    private val selPaint = Paint().apply { color = Color.argb(150, 33, 150, 243) }
    private val fill = Paint(Paint.ANTI_ALIAS_FLAG).apply { textAlign = Paint.Align.CENTER }
    private val stroke = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        textAlign = Paint.Align.CENTER
        style = Paint.Style.STROKE
        color = Color.BLACK
    }
    private val arrow = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.argb(210, 0, 200, 83) }

    private fun cellOf(sq: Int): IntArray {
        val file = sq and 7
        val rank = sq shr 3
        val col = if (flipped) 7 - file else file
        val row = if (flipped) rank else 7 - rank
        return intArrayOf(col, row)
    }

    override fun onDraw(c: Canvas) {
        val cs = width / 8f
        fill.textSize = cs * 0.82f
        stroke.textSize = cs * 0.82f
        stroke.strokeWidth = cs * 0.04f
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
                if (v != 0) {
                    val t = Math.abs(v)
                    fill.color = if (v > 0) Color.WHITE else Color.parseColor("#111111")
                    val cy = y + cs / 2f - (fill.ascent() + fill.descent()) / 2f
                    c.drawText(GLYPH[t], x + cs / 2f, cy, stroke)
                    c.drawText(GLYPH[t], x + cs / 2f, cy, fill)
                }
            }
        }
        if (hintFrom >= 0 && hintTo >= 0) {
            val a = cellOf(hintFrom)
            val b = cellOf(hintTo)
            drawArrow(c, arrow, (a[0] + 0.5f) * cs, (a[1] + 0.5f) * cs,
                (b[0] + 0.5f) * cs, (b[1] + 0.5f) * cs, cs * 0.16f)
        }
    }

    override fun onTouchEvent(e: MotionEvent): Boolean {
        if (e.action == MotionEvent.ACTION_UP) {
            val cs = width / 8f
            val col = (e.x / cs).toInt().coerceIn(0, 7)
            val row = (e.y / cs).toInt().coerceIn(0, 7)
            val file = if (flipped) 7 - col else col
            val rank = if (flipped) row else 7 - row
            onSquareTap?.invoke(rank * 8 + file)
        }
        return true
    }
}

/** Lapisan layar penuh yang menggambar panah langkah terbaik di atas papan asli. */
class ArrowView(ctx: Context) : View(ctx) {
    var board: RectF? = null
        set(value) { field = value; invalidate() }
    var flipped: Boolean = false
        set(value) { field = value; invalidate() }
    var from: Int = -1
    var to: Int = -1
    var showGrid: Boolean = false
        set(value) { field = value; invalidate() }

    private val arrow = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.argb(190, 0, 200, 83) }
    private val ring = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.argb(190, 0, 200, 83)
        style = Paint.Style.STROKE
    }
    private val grid = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.argb(200, 255, 64, 129)
        style = Paint.Style.STROKE
        strokeWidth = 2f
    }

    fun setMove(f: Int, t: Int) {
        from = f
        to = t
        invalidate()
    }

    override fun onDraw(c: Canvas) {
        val r = board ?: return
        val loc = IntArray(2)
        getLocationOnScreen(loc)
        val ox = r.left - loc[0]
        val oy = r.top - loc[1]
        val cs = r.width() / 8f
        if (showGrid) {
            c.drawRect(ox, oy, ox + r.width(), oy + r.width(), grid)
            for (i in 1..7) {
                c.drawLine(ox + i * cs, oy, ox + i * cs, oy + r.width(), grid)
                c.drawLine(ox, oy + i * cs, ox + r.width(), oy + i * cs, grid)
            }
        }
        if (from < 0 || to < 0) return
        val fx = from and 7
        val fy = from shr 3
        val tx = to and 7
        val ty = to shr 3
        val fcol = if (flipped) 7 - fx else fx
        val frow = if (flipped) fy else 7 - fy
        val tcol = if (flipped) 7 - tx else tx
        val trow = if (flipped) ty else 7 - ty
        val x1 = ox + (fcol + 0.5f) * cs
        val y1 = oy + (frow + 0.5f) * cs
        val x2 = ox + (tcol + 0.5f) * cs
        val y2 = oy + (trow + 0.5f) * cs
        ring.strokeWidth = cs * 0.08f
        c.drawCircle(x1, y1, cs * 0.42f, ring)
        drawArrow(c, arrow, x1, y1, x2, y2, cs * 0.14f)
    }
}

/** Lapisan kalibrasi: pengguna menyeret kotak mengikuti papan di layar. */
class CalibrateView(ctx: Context, private val onDone: (RectF?) -> Unit) : View(ctx) {
    private var x0 = 0f
    private var y0 = 0f
    private var x1 = 0f
    private var y1 = 0f
    private var dragging = false

    private val dim = Paint().apply { color = Color.argb(120, 0, 0, 0) }
    private val line = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.parseColor("#00E676")
        style = Paint.Style.STROKE
        strokeWidth = 3f
    }
    private val txt = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.WHITE
        textSize = 42f
        textAlign = Paint.Align.CENTER
    }

    private fun square(): RectF {
        val left = Math.min(x0, x1)
        val top = Math.min(y0, y1)
        val size = (Math.abs(x1 - x0) + Math.abs(y1 - y0)) / 2f
        return RectF(left, top, left + size, top + size)
    }

    override fun onDraw(c: Canvas) {
        c.drawRect(0f, 0f, width.toFloat(), height.toFloat(), dim)
        c.drawText("KALIBRASI PAPAN", width / 2f, 150f, txt)
        c.drawText("Seret dari sudut kiri-atas ke kanan-bawah papan", width / 2f, 210f, txt)
        if (dragging) {
            val loc = IntArray(2)
            getLocationOnScreen(loc)
            val r = square()
            val ox = r.left - loc[0]
            val oy = r.top - loc[1]
            val cs = r.width() / 8f
            c.drawRect(ox, oy, ox + r.width(), oy + r.width(), line)
            for (i in 1..7) {
                c.drawLine(ox + i * cs, oy, ox + i * cs, oy + r.width(), line)
                c.drawLine(ox, oy + i * cs, ox + r.width(), oy + i * cs, line)
            }
        }
    }

    override fun onTouchEvent(e: MotionEvent): Boolean {
        when (e.action) {
            MotionEvent.ACTION_DOWN -> {
                x0 = e.rawX; y0 = e.rawY; x1 = x0; y1 = y0
                dragging = true
                invalidate()
            }
            MotionEvent.ACTION_MOVE -> {
                x1 = e.rawX; y1 = e.rawY
                invalidate()
            }
            MotionEvent.ACTION_UP -> {
                x1 = e.rawX; y1 = e.rawY
                dragging = false
                val r = square()
                onDone(if (r.width() < 200f) null else r)
            }
        }
        return true
    }
}
