package com.twarvis.tscanner

import android.Manifest
import android.content.ContentValues
import android.content.pm.PackageManager
import android.graphics.*
import android.graphics.pdf.PdfDocument
import android.os.Bundle
import android.provider.MediaStore
import android.view.Gravity
import android.view.View
import android.widget.*
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AppCompatActivity
import androidx.camera.core.*
import androidx.camera.lifecycle.ProcessCameraProvider
import androidx.camera.view.PreviewView
import androidx.core.content.ContextCompat
import com.google.mlkit.vision.common.InputImage
import com.google.mlkit.vision.text.TextRecognition
import com.google.mlkit.vision.text.latin.TextRecognizerOptions
import java.io.OutputStream
import java.text.SimpleDateFormat
import java.util.*
import java.util.concurrent.ExecutorService
import java.util.concurrent.Executors

class MainActivity : AppCompatActivity() {
    private lateinit var preview: PreviewView
    private lateinit var cameraExecutor: ExecutorService
    private var imageCapture: ImageCapture? = null
    private val pages = mutableListOf<Bitmap>()
    private lateinit var count: TextView
    private lateinit var status: TextView
    private var filter = "Original"
    private val picker = registerForActivityResult(ActivityResultContracts.GetMultipleContents()) { uris ->
        uris?.forEach { uri -> try { contentResolver.openInputStream(uri)?.use { input -> BitmapFactory.decodeStream(input)?.let { pages.add(it.copy(Bitmap.Config.ARGB_8888, true)) } } } catch (_: Exception) {} }
        refresh()
    }
    private val cameraPermission = registerForActivityResult(ActivityResultContracts.RequestPermission()) { granted -> if (granted) startCamera() else message("Camera permission is needed to scan.") }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        cameraExecutor = Executors.newSingleThreadExecutor()
        buildUi()
        if (ContextCompat.checkSelfPermission(this, Manifest.permission.CAMERA) == PackageManager.PERMISSION_GRANTED) startCamera() else cameraPermission.launch(Manifest.permission.CAMERA)
    }

    private fun buildUi() {
        val root = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setBackgroundColor(Color.rgb(9,9,10)); setPadding(18, 12, 18, 12) }
        val brand = TextView(this).apply { text = "T-SCANNER"; textSize = 23f; setTextColor(Color.WHITE); typeface = Typeface.create("sans-serif-black", Typeface.BOLD); gravity = Gravity.CENTER; setPadding(0,12,0,4) }
        val subtitle = TextView(this).apply { text = "Scan • Enhance • Create PDF"; textSize=13f; setTextColor(Color.LTGRAY); gravity=Gravity.CENTER; setPadding(0,0,0,12) }
        preview = PreviewView(this).apply { implementationMode = PreviewView.ImplementationMode.COMPATIBLE }
        root.addView(brand); root.addView(subtitle)
        root.addView(preview, LinearLayout.LayoutParams(-1,0,1f))
        status = TextView(this).apply { text="Ready — scans stay on this phone"; setTextColor(Color.LTGRAY); textSize=12f; gravity=Gravity.CENTER; setPadding(4,10,4,6) }
        root.addView(status)
        val row1 = LinearLayout(this).apply { gravity=Gravity.CENTER; orientation=LinearLayout.HORIZONTAL }
        row1.addView(button("CAPTURE", true) { capture() }, weighted())
        row1.addView(button("GALLERY", false) { picker.launch("image/*") }, weighted())
        row1.addView(button("PDF", false) { createPdf() }, weighted())
        root.addView(row1)
        val row2 = LinearLayout(this).apply { gravity=Gravity.CENTER; orientation=LinearLayout.HORIZONTAL }
        row2.addView(button("FILTER", false) { cycleFilter() }, weighted())
        row2.addView(button("OCR TEXT", false) { extractText() }, weighted())
        row2.addView(button("UNDO", false) { if (pages.isNotEmpty()) pages.removeAt(pages.lastIndex); refresh() }, weighted())
        root.addView(row2)
        count = TextView(this).apply { text="0 pages"; setTextColor(Color.rgb(255,149,0)); gravity=Gravity.CENTER; textSize=13f; setPadding(0,10,0,4) }
        root.addView(count)
        setContentView(root)
    }

    private fun weighted() = LinearLayout.LayoutParams(0, 52, 1f).apply { setMargins(4,5,4,5) }
    private fun button(label: String, primary: Boolean, action: () -> Unit) = Button(this).apply {
        text=label; textSize=11f; isAllCaps=false; setTextColor(Color.WHITE)
        backgroundTintList=android.content.res.ColorStateList.valueOf(if(primary) Color.rgb(239,75,63) else Color.rgb(35,35,39))
        setOnClickListener { action() }
    }

    private fun startCamera() {
        val future = ProcessCameraProvider.getInstance(this)
        future.addListener({
            val provider = future.get()
            val p = Preview.Builder().build().also { it.setSurfaceProvider(preview.surfaceProvider) }
            imageCapture = ImageCapture.Builder().setCaptureMode(ImageCapture.CAPTURE_MODE_MINIMIZE_LATENCY).build()
            try { provider.unbindAll(); provider.bindToLifecycle(this, CameraSelector.DEFAULT_BACK_CAMERA, p, imageCapture) }
            catch (e: Exception) { message("Camera unavailable: ${e.localizedMessage}") }
        }, ContextCompat.getMainExecutor(this))
    }

    private fun capture() {
        val capture = imageCapture ?: run { message("Camera is starting. Try again."); return }
        capture.takePicture(cameraExecutor, object : ImageCapture.OnImageCapturedCallback() {
            override fun onCaptureSuccess(image: ImageProxy) {
                val bitmap = imageProxyToBitmap(image); image.close()
                runOnUiThread { bitmap?.let { pages.add(applyFilter(it)); refresh(); message("Page scanned") } ?: message("Could not read image") }
            }
            override fun onError(exception: ImageCaptureException) { runOnUiThread { message(exception.message ?: "Capture failed") } }
        })
    }

    private fun imageProxyToBitmap(image: ImageProxy): Bitmap? {
        val buffer = image.planes[0].buffer; val bytes = ByteArray(buffer.remaining()); buffer.get(bytes)
        val raw = BitmapFactory.decodeByteArray(bytes,0,bytes.size) ?: return null
        val rotation = image.imageInfo.rotationDegrees
        if (rotation == 0) return raw
        val matrix = Matrix().apply { postRotate(rotation.toFloat()) }
        return Bitmap.createBitmap(raw,0,0,raw.width,raw.height,matrix,true)
    }

    private fun applyFilter(source: Bitmap): Bitmap {
        if (filter == "Original") return source
        val result = Bitmap.createBitmap(source.width, source.height, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(result); val paint = Paint(Paint.ANTI_ALIAS_FLAG)
        val matrix = if (filter == "B&W") ColorMatrix().apply { setSaturation(0f) } else ColorMatrix(floatArrayOf(1.25f,0f,0f,0f,0f, 0f,1.25f,0f,0f,0f, 0f,0f,1.25f,0f,0f, 0f,0f,0f,1f,0f))
        paint.colorFilter = ColorMatrixColorFilter(matrix); canvas.drawBitmap(source,0f,0f,paint); return result
    }
    private fun cycleFilter() { filter = when(filter) { "Original" -> "B&W"; "B&W" -> "Enhanced"; else -> "Original" }; status.text="Filter: $filter (applies to next scan)" }

    private fun refresh() { count.text="${pages.size} page(s)"; status.text=if(pages.isEmpty()) "Ready — scans stay on this phone" else "${pages.size} page(s) ready to export" }

    private fun createPdf() {
        if (pages.isEmpty()) { message("Scan or import at least one page first."); return }
        try {
            val doc = PdfDocument()
            pages.forEachIndexed { index, bitmap ->
                val pageInfo = PdfDocument.PageInfo.Builder(595,842,index+1).create()
                val page = doc.startPage(pageInfo)
                val rect = RectF(24f,24f,571f,818f)
                val scale = minOf(rect.width()/bitmap.width, rect.height()/bitmap.height)
                val w=bitmap.width*scale; val h=bitmap.height*scale
                val dst=RectF((595-w)/2, (842-h)/2, (595+w)/2, (842+h)/2)
                page.canvas.drawColor(Color.WHITE); page.canvas.drawBitmap(bitmap,null,dst,Paint(Paint.FILTER_BITMAP_FLAG)); doc.finishPage(page)
            }
            val name="TScanner_${SimpleDateFormat("yyyyMMdd_HHmmss",Locale.US).format(Date())}.pdf"
            val values=ContentValues().apply { put(MediaStore.Downloads.DISPLAY_NAME,name); put(MediaStore.Downloads.MIME_TYPE,"application/pdf"); put(MediaStore.Downloads.RELATIVE_PATH,"Download/T-Scanner") }
            val uri=contentResolver.insert(MediaStore.Downloads.EXTERNAL_CONTENT_URI,values) ?: throw Exception("Storage provider unavailable")
            contentResolver.openOutputStream(uri)?.use { doc.writeTo(it) } ?: throw Exception("Cannot write PDF")
            doc.close(); message("PDF saved in Downloads/T-Scanner")
        } catch(e: Exception) { message("PDF failed: ${e.localizedMessage}") }
    }

    private fun extractText() {
        if (pages.isEmpty()) { message("Scan a page first."); return }
        val recognizer=TextRecognition.getClient(TextRecognizerOptions.DEFAULT_OPTIONS)
        status.text="Reading text offline…"
        recognizer.process(InputImage.fromBitmap(pages.last(),0))
            .addOnSuccessListener { result ->
                val text=result.text.ifBlank { "No text detected." }
                val dialog=androidx.appcompat.app.AlertDialog.Builder(this).setTitle("Extracted text").setMessage(text).setPositiveButton("Copy") { _,_ -> val cm=getSystemService(CLIPBOARD_SERVICE) as android.content.ClipboardManager; cm.setPrimaryClip(android.content.ClipData.newPlainText("Scanned text",text)); message("Text copied") }.setNegativeButton("Close",null).create()
                dialog.show(); status.text="Text extraction complete"
            }.addOnFailureListener { status.text="OCR unavailable"; message(it.localizedMessage ?: "OCR failed") }
    }

    private fun message(text: String) { Toast.makeText(this,text,Toast.LENGTH_SHORT).show() }
    override fun onDestroy() { super.onDestroy(); cameraExecutor.shutdown() }
}
