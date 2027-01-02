package com.twarvis.tscanner

import android.graphics.*
import android.net.Uri
import androidx.test.core.app.ActivityScenario
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File

@RunWith(AndroidJUnit4::class)
class SmokeTest {
    private val context = InstrumentationRegistry.getInstrumentation().targetContext

    @Test fun appOpens() {
        ActivityScenario.launch(MainActivity::class.java).use { it.onActivity { a -> assertFalse(a.isFinishing) } }
    }

    @Test fun scanBecomesPdfAndCanBeMerged() {
        val photo = Bitmap.createBitmap(600, 800, Bitmap.Config.ARGB_8888)
        Canvas(photo).apply { drawColor(Color.BLACK); drawRect(100f, 100f, 500f, 700f, Paint().apply { color = Color.WHITE }) }
        val corners = Scan.autoDetect(photo)
        assertEquals(100f, corners[0], 10f)
        assertEquals(700f, corners[5], 10f)

        val page = Scan.render(photo, Page(File("unused"), corners, "bw", 1), 1000, true)
        assertTrue(page.width > page.height)

        val first = File(context.cacheDir, "one.pdf")
        first.outputStream().use {
            PdfWriter(it).apply { addPage(jpeg(page, 60), page.width, page.height, 842f, 595f); finish() }
        }
        val merged = File(context.cacheDir, "two.pdf")
        val uri = Uri.fromFile(first)
        val count = merged.outputStream().use { rebuildPdfs(context, listOf(uri, uri), Level.SMALL, it) {} }
        assertEquals(2, count)
        assertTrue(merged.length() > 1000)
    }
}
