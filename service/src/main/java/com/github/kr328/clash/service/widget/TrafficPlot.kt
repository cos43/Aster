package com.github.kr328.clash.service.widget

import android.graphics.*

/** Same scale for both directions. Only draw the part of the window we observed. */
object TrafficPlot {
    fun draw(canvas: Canvas, width: Float, height: Float, history: TrafficHistory,
             down: Int, up: Int, unit: Float) {
        val paint = Paint(Paint.ANTI_ALIAS_FLAG)
        val left = 5 * unit
        val right = width - left
        val base = height - left
        val peak = history.peak().coerceAtLeast(1)
        val range = base - left
        if (range <= 0 || right <= left) return
        paint.color = (down and 0xffffff) or 0x1A000000
        paint.strokeWidth = unit
        canvas.drawLine(left, base, right, base, paint)
        val now = history.samples.lastOrNull()?.time ?: return
        fun series(color: Int, download: Boolean) {
            val line = Path()
            var x = 0f
            var y = 0f
            var start = 0f
            history.samples.forEachIndexed { i, sample ->
                val nextX = right - (right - left) * (now - sample.time) / TrafficHistory.WINDOW
                val nextY = base - range * (if (download) sample.down else sample.up) / peak
                if (i == 0) {
                    line.moveTo(nextX, nextY)
                    start = nextX
                } else {
                    val mid = (x + nextX) / 2
                    line.cubicTo(mid, y, mid, nextY, nextX, nextY)
                }
                x = nextX
                y = nextY
            }
            val area = Path(line).apply { lineTo(x, base); lineTo(start, base); close() }
            paint.shader = LinearGradient(0f, 0f, 0f, base, (color and 0xffffff) or 0x52000000,
                color and 0xffffff, Shader.TileMode.CLAMP)
            canvas.drawPath(area, paint)
            paint.shader = null
            paint.color = color
            paint.style = Paint.Style.STROKE
            paint.strokeWidth = 2 * unit
            paint.strokeCap = Paint.Cap.ROUND
            canvas.drawPath(line, paint)
            paint.style = Paint.Style.FILL
            paint.alpha = 48
            canvas.drawCircle(x, y, 5 * unit, paint)
            paint.alpha = 255
            canvas.drawCircle(x, y, 2.7f * unit, paint)
        }
        series(down, true)
        series(up, false)
    }

    fun thumbnail(history: TrafficHistory, height: Int, down: Int, up: Int): Bitmap {
        val bitmap = Bitmap.createBitmap(480, height, Bitmap.Config.ARGB_8888)
        draw(Canvas(bitmap), 480f, height.toFloat(), history, down, up, 1.7f)
        return bitmap
    }
}
