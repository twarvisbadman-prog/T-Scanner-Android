package com.twarvis.tscanner

import android.content.ContentValues
import android.content.Context
import android.graphics.*
import android.graphics.pdf.PdfRenderer
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.os.ParcelFileDescriptor
import android.provider.MediaStore
import androidx.exifinterface.media.ExifInterface
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.OutputStream

/** Size choices, same numbers as the website: longest side and JPEG quality. */
enum class Level(val label: String, val side: Int, val quality: Int) {
    SMALL("Smallest size", 1000, 40), MID("Balanced", 1400, 60), BEST("Best quality", 2000, 80)
}

fun jpeg(b: Bitmap, quality: Int): ByteArray = ByteArrayOutputStream().also { b.compress(Bitmap.CompressFormat.JPEG, quality, it) }.toByteArray()

fun cleanName(raw: String) = raw.trim().removeSuffix(".pdf").replace(Regex("[\\\\/:*?\"<>|]"), "_").ifBlank { "twarvis_doc" }

/** Reads a picked photo, turned the right way up and no bigger than needed. */
fun readPhoto(context: Context, uri: Uri, maxSide: Int = 2000): Bitmap? {
    val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
    context.contentResolver.openInputStream(uri)?.use { BitmapFactory.decodeStream(it, null, bounds) }
    if (bounds.outWidth <= 0) return null
    val opts = BitmapFactory.Options()
    opts.inSampleSize = 1
    while (maxOf(bounds.outWidth, bounds.outHeight) / (opts.inSampleSize * 2) >= maxSide) opts.inSampleSize *= 2
    val raw = context.contentResolver.openInputStream(uri)?.use { BitmapFactory.decodeStream(it, null, opts) } ?: return null
    val degrees = try {
        context.contentResolver.openInputStream(uri)?.use { ExifInterface(it).rotationDegrees } ?: 0
    } catch (_: Exception) { 0 }
    val k = minOf(1f, maxSide.toFloat() / maxOf(raw.width, raw.height))
    val m = Matrix().apply { postScale(k, k); postRotate(degrees.toFloat()) }
    return Bitmap.createBitmap(raw, 0, 0, raw.width, raw.height, m, true)
}

/** Draws every page of the given PDFs into one new PDF. Returns the page count. */
fun rebuildPdfs(context: Context, sources: List<Uri>, level: Level, out: OutputStream, progress: (Int) -> Unit): Int {
    val writer = PdfWriter(out)
    var done = 0
    sources.forEach { uri ->
        // Copy first: some file providers do not allow the random access PdfRenderer needs.
        val copy = File.createTempFile("input", ".pdf", context.cacheDir)
        try {
            context.contentResolver.openInputStream(uri)!!.use { input -> copy.outputStream().use { input.copyTo(it) } }
            ParcelFileDescriptor.open(copy, ParcelFileDescriptor.MODE_READ_ONLY).use { fd ->
                PdfRenderer(fd).use { pdf ->
                    for (i in 0 until pdf.pageCount) {
                        pdf.openPage(i).use { page ->
                            val k = level.side.toFloat() / maxOf(page.width, page.height)
                            val b = Bitmap.createBitmap(maxOf(1, (page.width * k).toInt()), maxOf(1, (page.height * k).toInt()), Bitmap.Config.ARGB_8888)
                            b.eraseColor(Color.WHITE)
                            page.render(b, null, null, PdfRenderer.Page.RENDER_MODE_FOR_PRINT)
                            writer.addPage(jpeg(b, level.quality), b.width, b.height, page.width.toFloat(), page.height.toFloat())
                            b.recycle()
                        }
                        progress(++done)
                    }
                }
            }
        } finally { copy.delete() }
    }
    writer.finish()
    return done
}

/** Android 10 and newer: save straight into Download/T-Scanner. */
fun saveToDownloads(context: Context, file: File, name: String): Uri {
    check(Build.VERSION.SDK_INT >= 29)
    val values = ContentValues().apply {
        put(MediaStore.Downloads.DISPLAY_NAME, "$name.pdf")
        put(MediaStore.Downloads.MIME_TYPE, "application/pdf")
        put(MediaStore.Downloads.RELATIVE_PATH, Environment.DIRECTORY_DOWNLOADS + "/T-Scanner")
    }
    val uri = context.contentResolver.insert(MediaStore.Downloads.EXTERNAL_CONTENT_URI, values) ?: error("Could not open Downloads")
    context.contentResolver.openOutputStream(uri)!!.use { out -> file.inputStream().use { it.copyTo(out) } }
    return uri
}
