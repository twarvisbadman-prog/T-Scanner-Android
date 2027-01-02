package com.twarvis.tscanner

import android.content.Context
import android.graphics.*
import android.view.MotionEvent
import android.view.View

/** Photo with four draggable corners. Corners are kept in photo pixels. */
class CropView(context: Context, private val photo: Bitmap, var corners: FloatArray) : View(context) {
    private val d = resources.displayMetrics.density
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
    private var scale = 1f
    private var left0 = 0f
    private var top0 = 0f
    private var drag = -1

    override fun onDraw(canvas: Canvas) {
        val pad = 16 * d
        scale = minOf((width - 2 * pad) / photo.width, (height - 2 * pad) / photo.height)
        left0 = (width - photo.width * scale) / 2
        top0 = (height - photo.height * scale) / 2
        val area = RectF(left0, top0, left0 + photo.width * scale, top0 + photo.height * scale)
        paint.style = Paint.Style.FILL; paint.color = Color.WHITE
        canvas.drawBitmap(photo, null, area, paint)
        val shape = Path()
        for (i in 0..3) {
            val x = left0 + corners[i * 2] * scale
            val y = top0 + corners[i * 2 + 1] * scale
            if (i == 0) shape.moveTo(x, y) else shape.lineTo(x, y)
        }
        shape.close()
        val shade = Path(shape).apply { addRect(area, Path.Direction.CW); fillType = Path.FillType.EVEN_ODD }
        paint.color = Color.argb(140, 0, 0, 0)
        canvas.drawPath(shade, paint)
        paint.style = Paint.Style.STROKE; paint.strokeWidth = 2 * d; paint.color = ORANGE
        canvas.drawPath(shape, paint)
        for (i in 0..3) {
            val x = left0 + corners[i * 2] * scale
            val y = top0 + corners[i * 2 + 1] * scale
            paint.style = Paint.Style.FILL; paint.color = Color.WHITE
            canvas.drawCircle(x, y, 11 * d, paint)
            paint.style = Paint.Style.STROKE; paint.strokeWidth = 3 * d; paint.color = ORANGE
            canvas.drawCircle(x, y, 11 * d, paint)
        }
    }

    override fun onTouchEvent(e: MotionEvent): Boolean {
        val x = (e.x - left0) / scale
        val y = (e.y - top0) / scale
        when (e.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                var best = (40 * d / scale).let { it * it }
                drag = -1
                for (i in 0..3) {
                    val dx = corners[i * 2] - x
                    val dy = corners[i * 2 + 1] - y
                    if (dx * dx + dy * dy < best) { best = dx * dx + dy * dy; drag = i }
                }
            }
            MotionEvent.ACTION_MOVE -> if (drag >= 0) {
                corners[drag * 2] = x.coerceIn(0f, photo.width.toFloat())
                corners[drag * 2 + 1] = y.coerceIn(0f, photo.height.toFloat())
                invalidate()
            }
            else -> drag = -1
        }
        return true
    }

    companion object { val ORANGE = Color.rgb(255, 149, 0) }
}
