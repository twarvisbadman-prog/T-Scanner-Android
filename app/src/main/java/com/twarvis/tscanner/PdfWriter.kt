package com.twarvis.tscanner

import java.io.OutputStream
import java.util.Locale

/** A very small PDF writer that stores each page as a JPEG, so files stay small. */
class PdfWriter(out: OutputStream) {
    private val out = out.buffered()
    private var position = 0L
    private val offsets = sortedMapOf<Int, Long>()
    private val pageIds = mutableListOf<Int>()
    private var nextId = 3 // 1 = catalog, 2 = page list

    init { text("%PDF-1.4\n") }

    /** Sizes are in PDF points. The picture is centred inside the margin. */
    fun addPage(jpeg: ByteArray, imageW: Int, imageH: Int, pageW: Float, pageH: Float, margin: Float = 0f) {
        val image = nextId++
        val content = nextId++
        val page = nextId++
        val scale = minOf((pageW - 2 * margin) / imageW, (pageH - 2 * margin) / imageH)
        val w = imageW * scale
        val h = imageH * scale
        begin(image)
        text("<< /Type /XObject /Subtype /Image /Width $imageW /Height $imageH /ColorSpace /DeviceRGB /BitsPerComponent 8 /Filter /DCTDecode /Length ${jpeg.size} >>\nstream\n")
        bytes(jpeg)
        text("\nendstream\nendobj\n")
        val draw = String.format(Locale.US, "q %.2f 0 0 %.2f %.2f %.2f cm /Im0 Do Q", w, h, (pageW - w) / 2, (pageH - h) / 2)
        begin(content)
        text("<< /Length ${draw.length} >>\nstream\n$draw\nendstream\nendobj\n")
        begin(page)
        text(String.format(Locale.US, "<< /Type /Page /Parent 2 0 R /MediaBox [0 0 %.2f %.2f] ", pageW, pageH))
        text("/Resources << /XObject << /Im0 $image 0 R >> >> /Contents $content 0 R >>\nendobj\n")
        pageIds.add(page)
    }

    fun finish() {
        begin(1)
        text("<< /Type /Catalog /Pages 2 0 R >>\nendobj\n")
        begin(2)
        text("<< /Type /Pages /Count ${pageIds.size} /Kids [${pageIds.joinToString(" ") { "$it 0 R" }}] >>\nendobj\n")
        val xref = position
        text("xref\n0 $nextId\n0000000000 65535 f \n")
        offsets.values.forEach { text(String.format(Locale.US, "%010d 00000 n \n", it)) }
        text("trailer\n<< /Size $nextId /Root 1 0 R >>\nstartxref\n$xref\n%%EOF\n")
        out.flush()
    }

    private fun begin(id: Int) { offsets[id] = position; text("$id 0 obj\n") }
    private fun text(s: String) = bytes(s.toByteArray(Charsets.US_ASCII))
    private fun bytes(b: ByteArray) { out.write(b); position += b.size }
}
