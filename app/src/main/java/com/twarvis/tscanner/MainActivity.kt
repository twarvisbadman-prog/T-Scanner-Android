package com.twarvis.tscanner

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.content.res.ColorStateList
import android.graphics.*
import android.graphics.drawable.GradientDrawable
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.provider.OpenableColumns
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.*
import androidx.activity.OnBackPressedCallback
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AlertDialog
import androidx.appcompat.app.AppCompatActivity
import androidx.camera.core.*
import androidx.camera.lifecycle.ProcessCameraProvider
import androidx.camera.view.PreviewView
import androidx.core.content.ContextCompat
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import java.io.File
import java.util.concurrent.Executors

class MainActivity : AppCompatActivity() {
    private val bg = Color.rgb(9, 9, 10)
    private val card = Color.rgb(19, 19, 21)
    private val line = Color.rgb(38, 38, 43)
    private val mute = Color.rgb(154, 154, 163)
    private val orange = CropView.ORANGE
    private val red = Color.rgb(239, 75, 63)
    private val amber = Color.rgb(242, 154, 56)

    private val worker = Executors.newSingleThreadExecutor()
    private val scans = mutableListOf<Page>()
    private val photos = mutableListOf<Page>()
    private var pages = scans
    private val fromPhotos get() = pages === photos
    private var current = 0
    private var lastFilter = "original"
    private var screen = "home"
    private val pdfs = mutableListOf<Uri>()
    private var merging = true
    private var level = Level.MID
    private var a4 = false
    private var siteName = true
    private var docName = "twarvis_doc"
    private var pendingSave: File? = null
    private var busy: AlertDialog? = null
    private var busyText: TextView? = null
    private var drawing = 0

    private val askCamera = registerForActivityResult(ActivityResultContracts.RequestPermission()) { ok ->
        if (ok) showCamera() else say("Allow the camera to scan. You can still add photos from your gallery.")
    }
    private val pickPhotos = registerForActivityResult(ActivityResultContracts.GetMultipleContents()) { addPhotos(it) }
    private val pickPdfs = registerForActivityResult(ActivityResultContracts.OpenMultipleDocuments()) { uris ->
        if (uris.isNotEmpty()) {
            if (!merging) pdfs.clear()
            pdfs.addAll(if (merging) uris else uris.take(1))
            showPdfTool()
        }
    }
    private val saveAs = registerForActivityResult(ActivityResultContracts.CreateDocument("application/pdf")) { uri ->
        val file = pendingSave
        if (uri != null && file != null) work("Saving...", {
            contentResolver.openOutputStream(uri)!!.use { out -> file.inputStream().use { it.copyTo(out) } }
        }) { saved(uri) }
    }

    override fun onCreate(state: Bundle?) {
        super.onCreate(state)
        File(filesDir, "pages").apply { deleteRecursively(); mkdirs() }
        onBackPressedDispatcher.addCallback(this, object : OnBackPressedCallback(true) {
            override fun handleOnBackPressed() {
                when (screen) {
                    "home" -> finish()
                    "crop" -> showReview()
                    "review" -> if (fromPhotos) showHome() else showCamera()
                    else -> showHome()
                }
            }
        })
        showHome()
    }

    override fun onDestroy() { busy?.dismiss(); worker.shutdown(); super.onDestroy() }

    // ---------- small building blocks, styled like the website ----------

    private fun dp(v: Int) = (v * resources.displayMetrics.density).toInt()
    private val fonts = HashMap<String, Typeface>()
    private fun font(name: String) = fonts.getOrPut(name) { Typeface.createFromAsset(assets, "fonts/$name.ttf") }

    private fun label(s: String, size: Float, colour: Int = Color.WHITE, face: String = "inter_400") =
        TextView(this).apply { text = s; textSize = size; setTextColor(colour); typeface = font(face) }

    private fun shape(fill: Int, radius: Int, stroke: Int? = null) = GradientDrawable().apply {
        setColor(fill); cornerRadius = dp(radius).toFloat()
        if (stroke != null) setStroke(dp(1), stroke)
    }

    private fun column() = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
    private fun row() = LinearLayout(this).apply { gravity = Gravity.CENTER_VERTICAL }
    private fun lp(w: Int = -1, h: Int = -2, weight: Float = 0f, top: Int = 0, side: Int = 0) =
        LinearLayout.LayoutParams(w, h, weight).apply { setMargins(dp(side), dp(top), dp(side), 0) }

    private fun chip(s: String, on: Boolean = false, icon: Int = 0, action: () -> Unit) =
        label(s, 13f, if (on) orange else Color.WHITE, "inter_600").apply {
            gravity = Gravity.CENTER
            setPadding(dp(8), dp(11), dp(8), dp(11))
            background = shape(Color.rgb(34, 34, 38), 8, if (on) orange else line)
            if (icon != 0) {
                val d = ContextCompat.getDrawable(context, icon)!!.mutate()
                d.setBounds(0, 0, dp(16), dp(16)); setCompoundDrawables(d, null, null, null); compoundDrawablePadding = dp(6)
            }
            setOnClickListener { action() }
        }

    private fun bigButton(s: String, filled: Boolean = true, action: () -> Unit) =
        label(s, 15f, Color.WHITE, "inter_600").apply {
            gravity = Gravity.CENTER
            setPadding(dp(16), dp(14), dp(16), dp(14))
            background = if (filled) GradientDrawable(GradientDrawable.Orientation.TL_BR, intArrayOf(red, amber)).apply { cornerRadius = dp(30).toFloat() }
            else shape(Color.TRANSPARENT, 30, line)
            setOnClickListener { action() }
        }

    private fun roundButton(icon: Int, what: String, action: () -> Unit) = ImageButton(this).apply {
        setImageResource(icon); contentDescription = what
        background = shape(Color.argb(46, 255, 255, 255), 24)
        setOnClickListener { action() }
    }

    private fun header(title: String, leftText: String, left: () -> Unit, rightText: String = "", right: () -> Unit = {}) = row().apply {
        setPadding(dp(16), dp(10), dp(16), dp(10))
        addView(label(leftText, 14f, mute, "inter_600").apply { setOnClickListener { left() }; setPadding(0, dp(6), 0, dp(6)) }, lp(dp(78)))
        addView(label(title, 16f, Color.WHITE, "inter_600").apply { gravity = Gravity.CENTER }, lp(0, -2, 1f))
        addView(label(rightText, 14f, orange, "inter_600").apply { gravity = Gravity.END; setOnClickListener { right() }; setPadding(0, dp(6), 0, dp(6)) }, lp(dp(78)))
    }

    private fun show(name: String, view: View) {
        if (screen == "camera") ProcessCameraProvider.getInstance(this).let { f -> f.addListener({ if (screen != "camera") f.get().unbindAll() }, ContextCompat.getMainExecutor(this)) }
        screen = name
        drawing++
        val frame = FrameLayout(this).apply { setBackgroundColor(bg); addView(view, FrameLayout.LayoutParams(-1, -1)) }
        ViewCompat.setOnApplyWindowInsetsListener(frame) { v, insets ->
            val i = insets.getInsets(WindowInsetsCompat.Type.systemBars() or WindowInsetsCompat.Type.ime())
            v.setPadding(i.left, i.top, i.right, i.bottom); insets
        }
        setContentView(frame)
        ViewCompat.requestApplyInsets(frame)
    }

    private fun say(s: String) = Toast.makeText(this, s, Toast.LENGTH_LONG).show()

    /** Runs slow work off the screen thread, with a plain "please wait" box. */
    private fun <T> work(message: String, job: () -> T, done: (T) -> Unit) {
        val text = label(message, 15f).apply { setPadding(dp(24), dp(24), dp(24), dp(24)) }
        busyText = text
        busy = AlertDialog.Builder(this).setView(text).setCancelable(false).show()
        worker.execute {
            val result = try { Result.success(job()) } catch (e: Throwable) { Result.failure(e) }
            runOnUiThread {
                if (isDestroyed) return@runOnUiThread
                busy?.dismiss(); busy = null
                result.fold(done) { e ->
                    say(when (e) {
                        is SecurityException -> "That PDF is locked with a password, so it can't be opened."
                        is OutOfMemoryError -> "That was too big for this phone. Try fewer pages or a smaller size."
                        else -> "Something went wrong. Please try again."
                    })
                }
            }
        }
    }

    private fun progress(s: String) = runOnUiThread { busyText?.text = s }

    // ---------- home ----------

    private fun showHome() {
        val page = column().apply { setPadding(dp(20), dp(12), dp(20), dp(28)) }
        page.addView(label("TWARVIS-SCANNER", 18f, Color.WHITE, "sora_800"))
        page.addView(label("Your free\ndocument toolkit", 32f, Color.WHITE, "sora_800"), lp(top = 28))
        page.addView(label("Scan paper with your camera, turn photos into PDFs, merge files and shrink them to a size you can send anywhere. Nothing leaves your phone.", 15f, mute), lp(top = 12))
        page.addView(bigButton("Open live scanner") { showCamera() }, lp(top = 20))
        page.addView(bigButton("Upload images", false) { choosePhotos() }, lp(top = 10))
        page.addView(label("Free  ·  No account  ·  Works offline", 12f, mute).apply { gravity = Gravity.CENTER }, lp(top = 12))
        fun tool(icon: Int, title: String, about: String, action: () -> Unit) {
            val box = row().apply { setPadding(dp(16), dp(16), dp(16), dp(16)); background = shape(card, 16, line); setOnClickListener { action() } }
            box.addView(ImageView(this).apply { setImageResource(icon); imageTintList = ColorStateList.valueOf(amber) }, lp(dp(26), dp(26)))
            val words = column().apply { setPadding(dp(14), 0, 0, 0) }
            words.addView(label(title, 16f, Color.WHITE, "sora_700"))
            words.addView(label(about, 13f, mute))
            box.addView(words, lp(0, -2, 1f))
            page.addView(box, lp(top = 12))
        }
        page.addView(label("Ready to use", 22f, Color.WHITE, "sora_800"), lp(top = 30))
        tool(R.drawable.ic_camera, "Scan document", "Full-screen camera, adjustable crop, clean pages.") { showCamera() }
        tool(R.drawable.ic_gallery, "Photos to PDF", "Pick images, set the order, make one small PDF.") { choosePhotos() }
        tool(R.drawable.ic_merge, "Merge PDFs", "Combine several PDF files into a single document.") { pdfs.clear(); merging = true; showPdfTool() }
        tool(R.drawable.ic_compress, "Compress PDF", "Make a file smaller so it sends on any network.") { pdfs.clear(); merging = false; showPdfTool() }
        page.addView(label("Built by Twarvis Davinc", 13f, mute).apply { gravity = Gravity.CENTER }, lp(top = 28))
        show("home", ScrollView(this).apply { addView(page) })
    }

    private fun choosePhotos() { pages = photos; pickPhotos.launch("image/*") }

    // ---------- camera ----------

    private fun showCamera() {
        pages = scans
        if (ContextCompat.checkSelfPermission(this, Manifest.permission.CAMERA) != PackageManager.PERMISSION_GRANTED) {
            askCamera.launch(Manifest.permission.CAMERA); return
        }
        val root = FrameLayout(this)
        val preview = PreviewView(this).apply { implementationMode = PreviewView.ImplementationMode.COMPATIBLE }
        root.addView(preview, FrameLayout.LayoutParams(-1, -1))
        val top = row().apply { setPadding(dp(16), dp(14), dp(16), dp(14)) }
        top.addView(label("T-Scanner", 18f, Color.WHITE, "inter_700"), lp(0, -2, 1f))
        top.addView(label("Home", 14f, Color.WHITE, "inter_600").apply { setPadding(dp(12), dp(6), 0, dp(6)); setOnClickListener { showHome() } }, lp(-2))
        root.addView(top, FrameLayout.LayoutParams(-1, -2, Gravity.TOP))
        val flash = View(this).apply { setBackgroundColor(Color.WHITE); alpha = 0f }
        root.addView(flash, FrameLayout.LayoutParams(-1, -1))
        val bar = row().apply { setPadding(dp(28), dp(18), dp(28), dp(22)) }
        val badge = label("${scans.size}", 11f, Color.BLACK, "inter_700").apply {
            gravity = Gravity.CENTER; background = shape(orange, 10); minWidth = dp(20)
            visibility = if (scans.isEmpty()) View.GONE else View.VISIBLE
        }
        var capture: ImageCapture? = null
        var taking = false
        val shutter = View(this).apply {
            contentDescription = "Take photo"
            background = GradientDrawable().apply { shape = GradientDrawable.OVAL; setColor(Color.WHITE); setStroke(dp(5), Color.DKGRAY) }
            setOnClickListener {
                val c = capture ?: return@setOnClickListener
                if (taking) return@setOnClickListener
                taking = true
                c.takePicture(worker, object : ImageCapture.OnImageCapturedCallback() {
                    override fun onCaptureSuccess(image: ImageProxy) {
                        val page = try {
                            val raw = image.toBitmap()
                            val r = image.cropRect
                            val k = minOf(1f, 1800f / maxOf(r.width(), r.height()))
                            val m = Matrix().apply { postScale(k, k); postRotate(image.imageInfo.rotationDegrees.toFloat()) }
                            newPage(Bitmap.createBitmap(raw, r.left, r.top, r.width(), r.height(), m, true), lastFilter, true)
                        } catch (e: Throwable) { null } finally { image.close() }
                        runOnUiThread {
                            taking = false
                            if (page == null) { say("That photo didn't save. Try again."); return@runOnUiThread }
                            scans.add(page)
                            badge.text = "${scans.size}"; badge.visibility = View.VISIBLE
                            flash.alpha = 0.8f; flash.animate().alpha(0f).setDuration(250).start()
                            say("Page ${scans.size} saved")
                        }
                    }
                    override fun onError(e: ImageCaptureException) { runOnUiThread { taking = false; say("The camera couldn't take that one. Try again.") } }
                })
            }
        }
        bar.addView(roundButton(R.drawable.ic_gallery, "Choose photos") { pickPhotos.launch("image/*") }, lp(dp(48), dp(48)))
        bar.addView(View(this), lp(0, 1, 1f))
        bar.addView(shutter, lp(dp(72), dp(72)))
        bar.addView(View(this), lp(0, 1, 1f))
        val stack = FrameLayout(this)
        stack.addView(roundButton(R.drawable.ic_pages, "Review pages") { if (scans.isEmpty()) say("No pages yet") else { current = scans.size - 1; showReview() } }, FrameLayout.LayoutParams(dp(48), dp(48), Gravity.CENTER))
        stack.addView(badge, FrameLayout.LayoutParams(-2, dp(20), Gravity.TOP or Gravity.END))
        bar.addView(stack, lp(dp(56), dp(56)))
        root.addView(bar, FrameLayout.LayoutParams(-1, -2, Gravity.BOTTOM))
        show("camera", root)
        val shown = drawing
        preview.post {
            val future = ProcessCameraProvider.getInstance(this)
            future.addListener({
                if (shown != drawing || isDestroyed) return@addListener
                try {
                    val provider = future.get()
                    val view = Preview.Builder().build().also { it.setSurfaceProvider(preview.surfaceProvider) }
                    val still = ImageCapture.Builder().build()
                    val group = UseCaseGroup.Builder().addUseCase(view).addUseCase(still)
                    preview.viewPort?.let { group.setViewPort(it) } // capture exactly what is on screen
                    provider.unbindAll()
                    val selector = if (provider.hasCamera(CameraSelector.DEFAULT_BACK_CAMERA)) CameraSelector.DEFAULT_BACK_CAMERA else CameraSelector.DEFAULT_FRONT_CAMERA
                    provider.bindToLifecycle(this, selector, group.build())
                    capture = still
                } catch (e: Exception) { say("No camera is available. You can still add photos.") }
            }, ContextCompat.getMainExecutor(this))
        }
    }

    // ---------- pages ----------

    private fun newPage(b: Bitmap, filter: String, detect: Boolean): Page {
        val file = File.createTempFile("page", ".jpg", File(filesDir, "pages"))
        file.writeBytes(jpeg(b, 85))
        return Page(file, if (detect) Scan.autoDetect(b) else Scan.whole(b.width, b.height), filter)
    }

    private fun addPhotos(uris: List<Uri>) {
        if (uris.isEmpty()) return
        val scanning = !fromPhotos
        val filter = if (scanning) lastFilter else "original"
        work("Adding photos...", {
            uris.mapNotNull { u -> try { readPhoto(this, u)?.let { newPage(it, filter, scanning) } } catch (e: Exception) { null } }
        }) { added ->
            if (added.size < uris.size) say("${uris.size - added.size} photo(s) couldn't be opened.")
            if (added.isNotEmpty()) { current = pages.size; pages.addAll(added); showReview() }
        }
    }

    private fun load(p: Page): Bitmap = BitmapFactory.decodeFile(p.file.path)

    private fun showReview() {
        if (pages.isEmpty()) { if (fromPhotos) showHome() else showCamera(); return }
        current = current.coerceIn(0, pages.size - 1)
        val page = pages[current]
        val root = column()
        root.addView(header("Page ${current + 1} of ${pages.size}", if (fromPhotos) "Add photo" else "Add page",
            { if (fromPhotos) pickPhotos.launch("image/*") else showCamera() }, "Home") { showHome() })
        val thumbs = row()
        val strip = HorizontalScrollView(this).apply { addView(thumbs); setPadding(dp(16), 0, dp(16), dp(8)) }
        val thumbViews = pages.mapIndexed { i, _ ->
            ImageView(this).apply {
                scaleType = ImageView.ScaleType.CENTER_CROP
                contentDescription = "Page ${i + 1}"
                background = shape(card, 6, if (i == current) orange else line)
                setPadding(dp(2), dp(2), dp(2), dp(2))
                setOnClickListener { current = i; showReview() }
                thumbs.addView(this, LinearLayout.LayoutParams(dp(56), dp(76)).apply { marginEnd = dp(8) })
            }
        }
        root.addView(strip)
        val big = ImageView(this).apply { background = shape(Color.BLACK, 8) }
        root.addView(big, lp(h = 0, weight = 1f, side = 16))

        val panel = column().apply { setPadding(dp(16), dp(4), dp(16), dp(14)); setBackgroundColor(Color.rgb(27, 27, 29)) }
        fun chips(vararg views: View) {
            val r = row()
            views.forEachIndexed { i, v -> r.addView(v, LinearLayout.LayoutParams(0, -2, 1f).apply { if (i > 0) marginStart = dp(8) }) }
            panel.addView(r, lp(top = 8))
        }
        fun filterChip(title: String, id: String) = chip(title, page.filter == id) { page.filter = id; if (!fromPhotos) lastFilter = id; showReview() }
        chips(filterChip("Natural", "original"), filterChip("Color", "color"), filterChip("Gray", "scan"), filterChip("B & W", "bw"))
        chips(chip("Edges", icon = R.drawable.ic_crop) { showCrop() },
            chip("Rotate", icon = R.drawable.ic_rotate) { page.turns++; showReview() },
            chip("Delete", icon = R.drawable.ic_delete) { pages.removeAt(current).file.delete(); showReview() })
        fun move(by: Int) {
            val to = current + by
            if (to in pages.indices) { java.util.Collections.swap(pages, current, to); current = to; showReview() }
        }
        if (pages.size > 1) chips(chip("Move earlier") { move(-1) }, chip("Move later") { move(1) })
        val name = EditText(this).apply {
            setText(docName); hint = "File name"; setSingleLine(); textSize = 15f
            setTextColor(Color.WHITE); setHintTextColor(mute); typeface = font("inter_400")
            background = shape(Color.rgb(16, 16, 18), 8, line); setPadding(dp(12), dp(9), dp(12), dp(9))
        }
        name.addTextChangedListener(object : android.text.TextWatcher {
            override fun beforeTextChanged(s: CharSequence?, a: Int, b: Int, c: Int) {}
            override fun onTextChanged(s: CharSequence?, a: Int, b: Int, c: Int) { docName = s.toString() }
            override fun afterTextChanged(s: android.text.Editable?) {}
        })
        chips(name, chip(level.label) { level = Level.values()[(level.ordinal + 1) % 3]; showReview() })
        if (fromPhotos) chips(chip(if (a4) "A4 with margins" else "Same as image") { a4 = !a4; showReview() },
            chip(if (siteName) "Site name: on" else "Site name: off") { siteName = !siteName; showReview() })
        panel.addView(bigButton("Create PDF") { createPdf() }, lp(top = 10))
        root.addView(panel, lp(top = 8))
        show("review", root)

        // Fill in the pictures in the background.
        val shown = drawing
        val list = pages.map { it.copy(corners = it.corners.clone()) }
        val selected = current
        val stamp = !fromPhotos || siteName
        worker.execute {
            fun draw(i: Int, side: Int, view: ImageView) {
                if (shown != drawing) return
                try {
                    val b = Scan.render(load(list[i]), list[i], side, stamp)
                    runOnUiThread { view.setImageBitmap(b) }
                } catch (_: Throwable) {}
            }
            draw(selected, 1200, big)
            list.indices.forEach { draw(it, 160, thumbViews[it]) }
        }
    }

    private fun showCrop() {
        val page = pages[current]
        val photo = load(page)
        val crop = CropView(this, photo, page.corners.clone())
        val root = column()
        root.addView(header("Adjust edges", "Cancel", { showReview() }, "Done") { page.corners = crop.corners; showReview() })
        root.addView(crop, lp(h = 0, weight = 1f))
        root.addView(label("Drag the corners so only the paper is inside", 12f, mute).apply { gravity = Gravity.CENTER })
        val bar = row().apply { gravity = Gravity.CENTER; setPadding(dp(16), dp(12), dp(16), dp(14)) }
        bar.addView(chip("Auto detect") { crop.corners = Scan.autoDetect(photo); crop.invalidate() }, lp(0, -2, 1f, side = 5))
        bar.addView(chip("Whole photo") { crop.corners = Scan.whole(photo.width, photo.height); crop.invalidate() }, lp(0, -2, 1f, side = 5))
        root.addView(bar)
        show("crop", root)
    }

    // ---------- making and saving PDFs ----------

    private fun createPdf() {
        val list = pages.map { it.copy(corners = it.corners.clone()) }
        val chosen = level
        val margins = fromPhotos && a4
        val stamp = !fromPhotos || siteName
        work("Making your PDF...", {
            val file = File(cacheDir, "result.pdf")
            file.outputStream().use { out ->
                val writer = PdfWriter(out)
                list.forEachIndexed { i, p ->
                    progress("Page ${i + 1} of ${list.size}...")
                    val b = Scan.render(load(p), p, chosen.side, stamp)
                    val wide = b.width > b.height
                    val pw = if (wide) 842f else 595f
                    val ph = if (margins) (if (wide) 595f else 842f) else pw * b.height / b.width
                    writer.addPage(jpeg(b, chosen.quality), b.width, b.height, pw, ph, if (margins) 24f else 0f)
                    b.recycle()
                }
                writer.finish()
            }
            file
        }) { save(it, cleanName(docName)) }
    }

    private fun save(file: File, name: String) {
        if (Build.VERSION.SDK_INT >= 29) work("Saving...", { saveToDownloads(this, file, name) }) { saved(it) }
        else { pendingSave = file; saveAs.launch("$name.pdf") } // older phones: you pick the folder
    }

    private fun saved(uri: Uri) {
        if (screen == "review") { // like the website: start fresh once the PDF is made
            pages.forEach { it.file.delete() }
            pages.clear()
            current = 0
            if (fromPhotos) showHome() else showCamera()
        }
        val bytes = fileSize(uri)
        val size = if (bytes > 1024 * 1024) String.format("%.1f MB", bytes / 1048576.0) else "${bytes / 1024} KB"
        val where = if (Build.VERSION.SDK_INT >= 29) "It's in Downloads, in the T-Scanner folder." else "It's where you chose to keep it."
        AlertDialog.Builder(this).setTitle("PDF saved").setMessage("$where ($size)")
            .setPositiveButton("Share") { _, _ -> open(Intent(Intent.ACTION_SEND).setType("application/pdf").putExtra(Intent.EXTRA_STREAM, uri), uri) }
            .setNeutralButton("Open") { _, _ -> open(Intent(Intent.ACTION_VIEW).setDataAndType(uri, "application/pdf"), uri) }
            .setNegativeButton("Done", null).show()
    }

    private fun fileSize(uri: Uri): Long = try {
        contentResolver.openFileDescriptor(uri, "r")?.use { it.statSize } ?: 0
    } catch (e: Exception) { 0 }

    private fun open(intent: Intent, uri: Uri) {
        intent.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        intent.clipData = android.content.ClipData.newRawUri("PDF", uri)
        try { startActivity(Intent.createChooser(intent, null).addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)) }
        catch (e: Exception) { say("No app on this phone can open that.") }
    }

    // ---------- merge and compress ----------

    private fun fileName(uri: Uri): String = contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)
        ?.use { if (it.moveToFirst()) it.getString(0) else null } ?: "PDF"

    private fun showPdfTool() {
        val title = if (merging) "Merge PDFs" else "Compress PDF"
        val root = column()
        root.addView(header(title, "Home", { showHome() }))
        val body = column().apply { setPadding(dp(20), dp(8), dp(20), dp(24)) }
        body.addView(label(if (merging) "Pick two or more PDFs. They are joined in the order listed." else "Pick one PDF to make smaller.", 14f, mute))
        pdfs.forEachIndexed { i, uri ->
            val r = row().apply { background = shape(card, 10, line); setPadding(dp(14), dp(12), dp(14), dp(12)) }
            r.addView(label("${i + 1}.  ${fileName(uri)}", 14f), lp(0, -2, 1f))
            r.addView(label("Remove", 13f, orange, "inter_600").apply { setPadding(dp(10), 0, 0, 0); setOnClickListener { pdfs.removeAt(i); showPdfTool() } }, lp(-2))
            body.addView(r, lp(top = 10))
        }
        body.addView(bigButton(if (pdfs.isEmpty()) "Choose PDF" else if (merging) "Add more" else "Choose another", false) { pickPdfs.launch(arrayOf("application/pdf")) }, lp(top = 16))
        body.addView(chip(level.label) { level = Level.values()[(level.ordinal + 1) % 3]; showPdfTool() }, lp(top = 12))
        body.addView(label("Pages are saved as pictures, so text in the new file can't be selected.", 12f, mute), lp(top = 8))
        if (pdfs.size >= (if (merging) 2 else 1)) body.addView(bigButton(title) { runPdfTool() }, lp(top = 14))
        root.addView(ScrollView(this).apply { addView(body) }, lp(h = 0, weight = 1f))
        show("pdf", root)
    }

    private fun runPdfTool() {
        val sources = pdfs.toList()
        val chosen = level
        val join = merging
        work("Working...", {
            val file = File(cacheDir, "result.pdf")
            file.outputStream().use { out -> rebuildPdfs(this, sources, chosen, out) { progress("Page $it...") } }
            val before = if (join) 0L else fileSize(sources[0])
            file to (before > 0 && file.length() >= before)
        }) { (file, noGain) ->
            if (noGain) say("This PDF is already small, so nothing new was saved. Try Smallest size.")
            else save(file, if (join) "merged" else "compressed")
        }
    }
}
