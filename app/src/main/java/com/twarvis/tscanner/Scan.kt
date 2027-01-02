package com.twarvis.tscanner

import android.graphics.*

/** One scanned page. The photo lives in a file; edits are only applied when shown or exported. */
data class Page(val file: java.io.File, var corners: FloatArray, var filter: String, var turns: Int = 0)

/** Same image steps as the website: edge finding, straightening, filters, site name. */
object Scan {
    const val WATERMARK = "tscanner.cc.cd"

    fun whole(w: Int, h: Int) = floatArrayOf(0f, 0f, w.toFloat(), 0f, w.toFloat(), h.toFloat(), 0f, h.toFloat())

    /** Finds the bright paper area against a darker background. */
    fun autoDetect(src: Bitmap): FloatArray {
        val w = minOf(240, src.width)
        val h = maxOf(1, src.height * w / src.width)
        val px = IntArray(w * h)
        Bitmap.createScaledBitmap(src, w, h, true).getPixels(px, 0, w, 0, 0, w, h)
        val gray = IntArray(w * h) { (Color.red(px[it]) * 299 + Color.green(px[it]) * 587 + Color.blue(px[it]) * 114) / 1000 }
        val hist = IntArray(256)
        gray.forEach { hist[it]++ }
        var sum = 0.0
        for (i in 0..255) sum += i.toDouble() * hist[i]
        var wb = 0.0; var sb = 0.0; var best = 0.0; var threshold = 128
        for (i in 0..255) {
            wb += hist[i]
            if (wb == 0.0) continue
            val wf = w * h - wb
            if (wf == 0.0) break
            sb += i.toDouble() * hist[i]
            val d = sb / wb - (sum - sb) / wf
            if (wb * wf * d * d > best) { best = wb * wf * d * d; threshold = i }
        }
        val rows = IntArray(h); val cols = IntArray(w)
        for (y in 0 until h) for (x in 0 until w) if (gray[y * w + x] > threshold) { rows[y]++; cols[x]++ }
        fun range(a: IntArray, n: Int): Pair<Int, Int> {
            var lo = 0; var hi = a.size - 1
            while (lo < hi && a[lo] < n * 0.3) lo++
            while (hi > lo && a[hi] < n * 0.3) hi--
            return lo to hi
        }
        var (y0, y1) = range(rows, w)
        var (x0, x1) = range(cols, h)
        if ((x1 - x0) * (y1 - y0) < w * h * 0.25) {
            x0 = (w * 0.06).toInt(); x1 = (w * 0.94).toInt(); y0 = (h * 0.06).toInt(); y1 = (h * 0.94).toInt()
        }
        val sx = src.width.toFloat() / w
        val sy = src.height.toFloat() / h
        val l = maxOf(0f, x0 * sx - src.width * 0.005f)
        val r = minOf(src.width.toFloat(), (x1 + 1) * sx + src.width * 0.005f)
        val t = maxOf(0f, y0 * sy - src.height * 0.005f)
        val b = minOf(src.height.toFloat(), (y1 + 1) * sy + src.height * 0.005f)
        return floatArrayOf(l, t, r, t, r, b, l, b)
    }

    fun render(src: Bitmap, page: Page, side: Int, stamp: Boolean): Bitmap {
        val q = page.corners
        fun dist(a: Int, b: Int) = kotlin.math.hypot(q[a * 2] - q[b * 2], q[a * 2 + 1] - q[b * 2 + 1])
        val fullW = (dist(0, 1) + dist(3, 2)) / 2
        val fullH = (dist(0, 3) + dist(1, 2)) / 2
        val k = minOf(1f, side / maxOf(fullW, fullH, 1f))
        val w = maxOf(8, Math.round(fullW * k))
        val h = maxOf(8, Math.round(fullH * k))
        var out = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
        val straighten = Matrix()
        straighten.setPolyToPoly(q, 0, whole(w, h), 0, 4)
        Canvas(out).apply { drawColor(Color.WHITE); drawBitmap(src, straighten, Paint(Paint.FILTER_BITMAP_FLAG)) }
        if (page.turns % 4 != 0) {
            val turn = Matrix().apply { postRotate(90f * (page.turns % 4)) }
            out = Bitmap.createBitmap(out, 0, 0, w, h, turn, true)
        }
        if (!out.isMutable) out = out.copy(Bitmap.Config.ARGB_8888, true)
        applyFilter(out, page.filter)
        if (stamp) {
            val size = maxOf(9f, out.width * 0.017f)
            val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply { textSize = size; textAlign = Paint.Align.RIGHT; color = Color.argb(190, 110, 110, 110) }
            Canvas(out).drawText(WATERMARK, out.width - size * 0.9f, out.height - size * 0.9f, paint)
        }
        return out
    }

    private fun applyFilter(image: Bitmap, mode: String) {
        if (mode == "original") return
        val level = IntArray(256) { (((it - 15) / 230f) * 255).toInt().coerceIn(0, 255) }
        val row = IntArray(image.width)
        for (y in 0 until image.height) {
            image.getPixels(row, 0, image.width, 0, y, image.width, 1)
            for (i in row.indices) {
                val c = row[i]
                row[i] = if (mode == "color") Color.rgb(level[Color.red(c)], level[Color.green(c)], level[Color.blue(c)]) else {
                    var n = level[(Color.red(c) * 299 + Color.green(c) * 587 + Color.blue(c) * 114) / 1000]
                    if (mode == "bw") n = if (n < 120) 0 else 255
                    Color.rgb(n, n, n)
                }
            }
            image.setPixels(row, 0, image.width, 0, y, image.width, 1)
        }
    }
}
