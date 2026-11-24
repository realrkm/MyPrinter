package com.myprinter.app.pdf

import android.content.ContentValues
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.ColorMatrix
import android.graphics.ColorMatrixColorFilter
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.Rect
import android.graphics.RectF
import android.graphics.Typeface
import android.graphics.pdf.PdfDocument
import android.graphics.pdf.PdfRenderer
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.os.ParcelFileDescriptor
import android.provider.MediaStore
import android.text.Layout
import android.text.StaticLayout
import android.text.TextPaint
import androidx.core.content.FileProvider
import androidx.core.text.HtmlCompat
import com.google.mlkit.vision.common.InputImage
import com.google.mlkit.vision.text.Text
import com.google.mlkit.vision.text.TextRecognition
import com.google.mlkit.vision.text.latin.TextRecognizerOptions
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.tasks.await
import kotlinx.coroutines.withContext
import java.io.File
import java.io.FileOutputStream
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import kotlin.math.roundToInt

enum class ScanFilter(val label: String) {
    ORIGINAL("Original Color"),
    MAGIC_COLOR("Crisp Color"),
    GRAYSCALE("Grayscale"),
    BW_DOCUMENT("B&W Document")
}

data class EditableScanPage(
    val id: String,
    val rawFilePath: String,
    val rotationDegrees: Int = 0,
    val cropNormalized: RectF = RectF(0f, 0f, 1f, 1f),
    val filter: ScanFilter = ScanFilter.ORIGINAL
)

data class GeneratedPdfResult(
    val pdfFile: File,
    val pageCount: Int,
    val extractedText: String,
    val hasOcr: Boolean
)

object DocumentProcessor {

    fun scansDirectory(context: Context): File {
        return File(context.filesDir, "scans").apply { mkdirs() }
    }

    fun tempPagesDirectory(context: Context): File {
        return File(context.cacheDir, "scan_pages").apply { mkdirs() }
    }

    fun allocateTempScanFile(context: Context): Pair<String, File> {
        val id = "${System.currentTimeMillis()}_${(1000..9999).random()}"
        val file = File(tempPagesDirectory(context), "page_$id.jpg")
        return id to file
    }

    fun saveTempBitmap(context: Context, bitmap: Bitmap): EditableScanPage {
        val (id, file) = allocateTempScanFile(context)
        FileOutputStream(file).use { out ->
            bitmap.compress(Bitmap.CompressFormat.JPEG, 90, out)
        }
        return EditableScanPage(id = id, rawFilePath = file.absolutePath)
    }

    fun loadProcessedPageBitmap(page: EditableScanPage, maxDimension: Int = 2480): Bitmap? {
        val opts = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeFile(page.rawFilePath, opts)
        if (opts.outWidth <= 0 || opts.outHeight <= 0) return null

        var sample = 1
        while (opts.outWidth / sample > maxDimension || opts.outHeight / sample > maxDimension) {
            sample *= 2
        }
        val decodeOpts = BitmapFactory.Options().apply { inSampleSize = sample }
        var bmp = BitmapFactory.decodeFile(page.rawFilePath, decodeOpts) ?: return null

        // 1. Apply rotation
        val normRot = ((page.rotationDegrees % 360) + 360) % 360
        if (normRot != 0) {
            val matrix = Matrix().apply { postRotate(normRot.toFloat()) }
            val rotated = Bitmap.createBitmap(bmp, 0, 0, bmp.width, bmp.height, matrix, true)
            if (rotated !== bmp) bmp.recycle()
            bmp = rotated
        }

        // 2. Apply normalized crop
        val c = page.cropNormalized
        if (c.left > 0.005f || c.top > 0.005f || c.right < 0.995f || c.bottom < 0.995f) {
            val left = (c.left.coerceIn(0f, 0.9f) * bmp.width).roundToInt()
            val top = (c.top.coerceIn(0f, 0.9f) * bmp.height).roundToInt()
            val right = (c.right.coerceIn(c.left + 0.08f, 1f) * bmp.width).roundToInt().coerceAtMost(bmp.width)
            val bottom = (c.bottom.coerceIn(c.top + 0.08f, 1f) * bmp.height).roundToInt().coerceAtMost(bmp.height)
            val w = (right - left).coerceAtLeast(1)
            val h = (bottom - top).coerceAtLeast(1)
            val cropped = Bitmap.createBitmap(bmp, left, top, w, h)
            if (cropped !== bmp) bmp.recycle()
            bmp = cropped
        }

        // 3. Apply visual filter
        if (page.filter != ScanFilter.ORIGINAL) {
            val filtered = applyFilter(bmp, page.filter)
            if (filtered !== bmp) bmp.recycle()
            bmp = filtered
        }
        return bmp
    }

    fun applyFilter(src: Bitmap, filter: ScanFilter): Bitmap {
        val out = Bitmap.createBitmap(src.width, src.height, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(out)
        val paint = Paint(Paint.ANTI_ALIAS_FLAG)
        val cm = when (filter) {
            ScanFilter.ORIGINAL -> ColorMatrix()
            ScanFilter.GRAYSCALE -> ColorMatrix().apply { setSaturation(0f) }
            ScanFilter.MAGIC_COLOR -> ColorMatrix(
                floatArrayOf(
                    1.28f, 0f, 0f, 0f, -22f,
                    0f, 1.28f, 0f, 0f, -22f,
                    0f, 0f, 1.28f, 0f, -22f,
                    0f, 0f, 0f, 1f, 0f
                )
            )
            ScanFilter.BW_DOCUMENT -> {
                val gray = ColorMatrix().apply { setSaturation(0f) }
                val contrast = ColorMatrix(
                    floatArrayOf(
                        2.3f, 0f, 0f, 0f, -150f,
                        0f, 2.3f, 0f, 0f, -150f,
                        0f, 0f, 2.3f, 0f, -150f,
                        0f, 0f, 0f, 1f, 0f
                    )
                )
                gray.postConcat(contrast)
                gray
            }
        }
        paint.colorFilter = ColorMatrixColorFilter(cm)
        canvas.drawBitmap(src, 0f, 0f, paint)
        return out
    }

    suspend fun generatePdfFromPages(
        context: Context,
        pages: List<EditableScanPage>,
        documentTitle: String,
        enableOcr: Boolean,
        idCardTwoSidedMode: Boolean = false,
        pageWidthPt: Int = 595,  // A4
        pageHeightPt: Int = 842
    ): GeneratedPdfResult = withContext(Dispatchers.IO) {
        val recognizer = if (enableOcr) {
            TextRecognition.getClient(TextRecognizerOptions.DEFAULT_OPTIONS)
        } else null

        val pdfDoc = PdfDocument()
        val allTextBuilder = StringBuilder()
        var outputPageNumber = 0

        try {
            if (idCardTwoSidedMode && pages.size >= 2) {
                // Group pairs of scans (Front + Back) onto single A4/Letter sheets
                for (pair in pages.chunked(2)) {
                    outputPageNumber++
                    val pageInfo = PdfDocument.PageInfo.Builder(pageWidthPt, pageHeightPt, outputPageNumber).create()
                    val pdfPage = pdfDoc.startPage(pageInfo)
                    val canvas = pdfPage.canvas
                    canvas.drawColor(Color.WHITE)

                    val margin = 48f
                    val slotW = pageWidthPt - margin * 2
                    val slotH = (pageHeightPt - margin * 3) / 2f

                    pair.forEachIndexed { idx, scanPage ->
                        val bmp = loadProcessedPageBitmap(scanPage, maxDimension = 1800)
                        if (bmp != null) {
                            val topOffset = margin + idx * (slotH + margin)
                            val dest = fitInsideRect(
                                bmp.width,
                                bmp.height,
                                RectF(margin, topOffset, margin + slotW, topOffset + slotH)
                            )
                            canvas.drawBitmap(bmp, null, dest, Paint(Paint.FILTER_BITMAP_FLAG))

                            if (recognizer != null) {
                                val ocr = runCatching {
                                    recognizer.process(InputImage.fromBitmap(bmp, 0)).await()
                                }.getOrNull()
                                if (ocr != null && ocr.text.isNotBlank()) {
                                    allTextBuilder.appendLine(ocr.text.trim())
                                    drawInvisibleOcrLayer(canvas, ocr, bmp.width, bmp.height, dest)
                                }
                            }
                            bmp.recycle()
                        }
                    }
                    pdfDoc.finishPage(pdfPage)
                }
            } else {
                val targetDim = if (enableOcr) 2000 else 1650
                for (scanPage in pages) {
                    val bmp = loadProcessedPageBitmap(scanPage, maxDimension = targetDim) ?: continue
                    outputPageNumber++
                    val pageInfo = PdfDocument.PageInfo.Builder(pageWidthPt, pageHeightPt, outputPageNumber).create()
                    val pdfPage = pdfDoc.startPage(pageInfo)
                    val canvas = pdfPage.canvas
                    canvas.drawColor(Color.WHITE)

                    val dest = fitInsideRect(
                        bmp.width,
                        bmp.height,
                        RectF(18f, 18f, pageWidthPt - 18f, pageHeightPt - 18f)
                    )
                    canvas.drawBitmap(bmp, null, dest, Paint(Paint.FILTER_BITMAP_FLAG))

                    if (recognizer != null) {
                        val ocr = runCatching {
                            recognizer.process(InputImage.fromBitmap(bmp, 0)).await()
                        }.getOrNull()
                        if (ocr != null && ocr.text.isNotBlank()) {
                            if (allTextBuilder.isNotEmpty()) allTextBuilder.append("\n\n--- Page $outputPageNumber ---\n")
                            allTextBuilder.append(ocr.text.trim())
                            drawInvisibleOcrLayer(canvas, ocr, bmp.width, bmp.height, dest)
                        }
                    }

                    pdfDoc.finishPage(pdfPage)
                    bmp.recycle()
                }
            }

            val safeName = sanitizeFilename(documentTitle).ifBlank {
                "Scan_" + SimpleDateFormat("yyyyMMdd_HHmmss", Locale.US).format(Date())
            }
            val outFile = File(scansDirectory(context), "$safeName.pdf")
            FileOutputStream(outFile).use { fos ->
                pdfDoc.writeTo(fos)
            }
            GeneratedPdfResult(
                pdfFile = outFile,
                pageCount = outputPageNumber.coerceAtLeast(1),
                extractedText = allTextBuilder.toString().trim(),
                hasOcr = enableOcr && allTextBuilder.isNotEmpty()
            )
        } finally {
            pdfDoc.close()
            recognizer?.close()
        }
    }

    private fun drawInvisibleOcrLayer(
        canvas: Canvas,
        ocr: Text,
        srcWidth: Int,
        srcHeight: Int,
        destRect: RectF
    ) {
        val scaleX = destRect.width() / srcWidth.toFloat()
        val scaleY = destRect.height() / srcHeight.toFloat()
        val textPaint = Paint().apply {
            color = Color.argb(1, 0, 0, 0) // Visually transparent, embedded as selectable PDF text
            typeface = Typeface.SANS_SERIF
        }
        for (block in ocr.textBlocks) {
            for (line in block.lines) {
                val box: Rect = line.boundingBox ?: continue
                val lineText = line.text.trim()
                if (lineText.isEmpty()) continue
                val targetHeight = (box.height() * scaleY).coerceIn(6f, 48f)
                textPaint.textSize = targetHeight * 0.85f
                val x = destRect.left + box.left * scaleX
                val y = destRect.top + box.bottom * scaleY
                canvas.drawText(lineText, x, y, textPaint)
            }
        }
    }

    private fun fitInsideRect(srcW: Int, srcH: Int, bounds: RectF): RectF {
        val scale = minOf(bounds.width() / srcW.toFloat(), bounds.height() / srcH.toFloat())
        val w = srcW * scale
        val h = srcH * scale
        val left = bounds.left + (bounds.width() - w) / 2f
        val top = bounds.top + (bounds.height() - h) / 2f
        return RectF(left, top, left + w, top + h)
    }

    /**
     * Converts Plain Text or HTML URI/String into a clean multi-page PDF for printing.
     */
    @Suppress("DEPRECATION")
    fun renderTextOrHtmlToPdf(context: Context, textContent: String, isHtml: Boolean, title: String): File {
        val plain = if (isHtml) {
            HtmlCompat.fromHtml(textContent, HtmlCompat.FROM_HTML_MODE_LEGACY).toString()
        } else {
            textContent
        }
        val pageW = 595
        val pageH = 842
        val margin = 44
        val contentW = pageW - margin * 2
        val contentH = pageH - margin * 2

        val textPaint = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.BLACK
            textSize = 11.5f
            typeface = Typeface.SANS_SERIF
        }
        val layout = StaticLayout.Builder
            .obtain(plain, 0, plain.length, textPaint, contentW)
            .setAlignment(Layout.Alignment.ALIGN_NORMAL)
            .setLineSpacing(2f, 1.15f)
            .build()

        val pdf = PdfDocument()
        var currentLine = 0
        var pageNum = 0
        val totalLines = layout.lineCount

        while (currentLine < totalLines || pageNum == 0) {
            pageNum++
            val page = pdf.startPage(PdfDocument.PageInfo.Builder(pageW, pageH, pageNum).create())
            val canvas = page.canvas
            canvas.drawColor(Color.WHITE)

            if (totalLines > 0) {
                val startTop = layout.getLineTop(currentLine)
                var endLine = currentLine
                while (endLine < totalLines && (layout.getLineBottom(endLine) - startTop) <= contentH) {
                    endLine++
                }
                if (endLine == currentLine) endLine = (currentLine + 1).coerceAtMost(totalLines)

                canvas.save()
                canvas.translate(margin.toFloat(), margin.toFloat() - startTop.toFloat())
                canvas.clipRect(0, startTop, contentW, layout.getLineBottom(endLine - 1))
                layout.draw(canvas)
                canvas.restore()
                currentLine = endLine
            }
            pdf.finishPage(page)
        }

        val out = File(context.cacheDir, "text_print_${sanitizeFilename(title)}.pdf")
        FileOutputStream(out).use { pdf.writeTo(it) }
        pdf.close()
        return out
    }

    /**
     * Generates a Diagnostic Print Quality & Alignment Test Page PDF.
     */
    fun createDiagnosticTestPagePdf(context: Context, printerName: String, ipAddress: String): File {
        val pdf = PdfDocument()
        val page = pdf.startPage(PdfDocument.PageInfo.Builder(595, 842, 1).create())
        val c = page.canvas
        c.drawColor(Color.WHITE)

        val titlePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.rgb(25, 65, 210)
            textSize = 22f
            typeface = Typeface.create(Typeface.SANS_SERIF, Typeface.BOLD)
        }
        val bodyPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.DKGRAY
            textSize = 12f
        }
        val strokePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.BLACK
            style = Paint.Style.STROKE
            strokeWidth = 1.5f
        }

        c.drawRect(36f, 36f, 559f, 806f, strokePaint)
        c.drawText("MyPrinter — Print Quality Diagnostic Page", 56f, 80f, titlePaint)
        c.drawText("Printer: $printerName", 56f, 110f, bodyPaint)
        c.drawText("LAN IP Address: $ipAddress", 56f, 130f, bodyPaint)
        c.drawText(
            "Generated: " + SimpleDateFormat("yyyy-MM-dd HH:mm:ss", Locale.US).format(Date()),
            56f,
            150f,
            bodyPaint
        )

        // CMYK + RGB Color Bars
        c.drawText("1. Cartridge Color & Nozzle Saturation Bars:", 56f, 195f, bodyPaint)
        val colors = listOf(
            Color.rgb(0, 174, 239) to "Cyan",
            Color.rgb(236, 0, 140) to "Magenta",
            Color.rgb(255, 242, 0) to "Yellow",
            Color.BLACK to "Black (K)",
            Color.rgb(220, 40, 40) to "Red",
            Color.rgb(30, 160, 70) to "Green",
            Color.rgb(41, 85, 231) to "Blue"
        )
        val barW = 62f
        colors.forEachIndexed { idx, (col, label) ->
            val left = 56f + idx * (barW + 8f)
            val fill = Paint().apply { color = col }
            c.drawRect(left, 210f, left + barW, 275f, fill)
            c.drawRect(left, 210f, left + barW, 275f, strokePaint)
            c.drawText(label, left + 4f, 292f, bodyPaint.apply { textSize = 10f })
        }

        // Grayscale Ramp
        bodyPaint.textSize = 12f
        c.drawText("2. Grayscale Linearity Step Wedge:", 56f, 335f, bodyPaint)
        for (i in 0..9) {
            val v = (i * 255) / 9
            val left = 56f + i * 48f
            c.drawRect(left, 350f, left + 48f, 395f, Paint().apply { color = Color.rgb(v, v, v) })
            c.drawRect(left, 350f, left + 48f, 395f, strokePaint)
        }

        // Alignment Grid & Crosshairs
        c.drawText("3. Printhead Alignment & Bidirectional Line Check:", 56f, 440f, bodyPaint)
        for (i in 0..16) {
            val x = 56f + i * 30f
            c.drawLine(x, 460f, x, 580f, strokePaint)
        }
        for (j in 0..4) {
            val y = 460f + j * 30f
            c.drawLine(56f, y, 536f, y, strokePaint)
        }

        c.drawText("4. Text Sharpness Check (8pt - 18pt):", 56f, 625f, bodyPaint)
        listOf(8f, 10f, 12f, 15f, 18f).forEachIndexed { i, sz ->
            val tp = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                color = Color.BLACK
                textSize = sz
            }
            c.drawText("The quick brown fox jumps over the lazy dog (0123456789) [${sz.toInt()}pt]", 56f, 650f + i * 26f, tp)
        }

        pdf.finishPage(page)
        val out = File(context.cacheDir, "diagnostic_test_page.pdf")
        FileOutputStream(out).use { pdf.writeTo(it) }
        pdf.close()
        return out
    }

    /**
     * Renders specific pages of a PDF file lazily as Bitmaps at target DPI for PWG-Raster printing or preview.
     */
    fun renderPdfPagesSequence(
        pdfFile: File,
        pageIndices: List<Int>?,
        dpi: Int = 150
    ): Pair<Int, Sequence<Bitmap>> {
        val pfd = ParcelFileDescriptor.open(pdfFile, ParcelFileDescriptor.MODE_READ_ONLY)
        val renderer = PdfRenderer(pfd)
        val allIndices = pageIndices?.filter { it in 0 until renderer.pageCount }
            ?.takeIf { it.isNotEmpty() }
            ?: (0 until renderer.pageCount).toList()

        val seq = sequence {
            try {
                for (pageIndex in allIndices) {
                    val page = renderer.openPage(pageIndex)
                    val widthPx = ((page.width / 72.0) * dpi).roundToInt().coerceAtLeast(1)
                    val heightPx = ((page.height / 72.0) * dpi).roundToInt().coerceAtLeast(1)
                    val bmp = Bitmap.createBitmap(widthPx, heightPx, Bitmap.Config.ARGB_8888)
                    bmp.eraseColor(Color.WHITE)
                    page.render(bmp, null, null, PdfRenderer.Page.RENDER_MODE_FOR_PRINT)
                    page.close()
                    yield(bmp)
                    bmp.recycle()
                }
            } finally {
                runCatching { renderer.close() }
                runCatching { pfd.close() }
            }
        }
        return allIndices.size to seq
    }

    fun getPdfPageCount(pdfFile: File): Int {
        return try {
            ParcelFileDescriptor.open(pdfFile, ParcelFileDescriptor.MODE_READ_ONLY).use { pfd ->
                PdfRenderer(pfd).use { it.pageCount }
            }
        } catch (_: Exception) {
            1
        }
    }

    fun renderPdfPreviewBitmap(pdfFile: File, pageIndex: Int = 0, maxWidthPx: Int = 900): Bitmap? {
        return try {
            ParcelFileDescriptor.open(pdfFile, ParcelFileDescriptor.MODE_READ_ONLY).use { pfd ->
                PdfRenderer(pfd).use { renderer ->
                    if (renderer.pageCount == 0) return null
                    val idx = pageIndex.coerceIn(0, renderer.pageCount - 1)
                    renderer.openPage(idx).use { page ->
                        val scale = maxWidthPx.toFloat() / page.width.coerceAtLeast(1).toFloat()
                        val w = maxWidthPx
                        val h = (page.height * scale).roundToInt().coerceAtLeast(1)
                        val bmp = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
                        bmp.eraseColor(Color.WHITE)
                        page.render(bmp, null, null, PdfRenderer.Page.RENDER_MODE_FOR_DISPLAY)
                        bmp
                    }
                }
            }
        } catch (_: Exception) {
            null
        }
    }

    fun decodeUriBitmap(context: Context, uri: Uri, maxDim: Int = 2400): Bitmap? {
        return try {
            val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
            context.contentResolver.openInputStream(uri)?.use { BitmapFactory.decodeStream(it, null, bounds) }
            if (bounds.outWidth <= 0 || bounds.outHeight <= 0) return null
            var sample = 1
            while (bounds.outWidth / sample > maxDim || bounds.outHeight / sample > maxDim) sample *= 2
            val opts = BitmapFactory.Options().apply { inSampleSize = sample }
            context.contentResolver.openInputStream(uri)?.use { BitmapFactory.decodeStream(it, null, opts) }
        } catch (_: Exception) {
            null
        }
    }

    suspend fun exportPdfToDownloads(context: Context, pdfFile: File): String? = withContext(Dispatchers.IO) {
        try {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                val values = ContentValues().apply {
                    put(MediaStore.Downloads.DISPLAY_NAME, pdfFile.name)
                    put(MediaStore.Downloads.MIME_TYPE, "application/pdf")
                    put(MediaStore.Downloads.RELATIVE_PATH, Environment.DIRECTORY_DOWNLOADS + "/MyPrinter")
                    put(MediaStore.Downloads.IS_PENDING, 1)
                }
                val resolver = context.contentResolver
                val uri = resolver.insert(MediaStore.Downloads.EXTERNAL_CONTENT_URI, values) ?: return@withContext null
                resolver.openOutputStream(uri)?.use { out ->
                    pdfFile.inputStream().use { it.copyTo(out) }
                }
                values.clear()
                values.put(MediaStore.Downloads.IS_PENDING, 0)
                resolver.update(uri, values, null, null)
                "Downloads/MyPrinter/${pdfFile.name}"
            } else {
                @Suppress("DEPRECATION")
                val dir = File(Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOWNLOADS), "MyPrinter").apply { mkdirs() }
                val dest = File(dir, pdfFile.name)
                pdfFile.copyTo(dest, overwrite = true)
                dest.absolutePath
            }
        } catch (_: Exception) {
            null
        }
    }

    fun sharePdfFile(context: Context, pdfFile: File) {
        val uri = FileProvider.getUriForFile(context, "${context.packageName}.fileprovider", pdfFile)
        val intent = Intent(Intent.ACTION_SEND).apply {
            type = "application/pdf"
            putExtra(Intent.EXTRA_STREAM, uri)
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        context.startActivity(Intent.createChooser(intent, "Share Scanned PDF").addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
    }

    fun openPdfExternally(context: Context, pdfFile: File): Boolean {
        return try {
            val uri = FileProvider.getUriForFile(context, "${context.packageName}.fileprovider", pdfFile)
            val intent = Intent(Intent.ACTION_VIEW).apply {
                setDataAndType(uri, "application/pdf")
                addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            context.startActivity(intent)
            true
        } catch (_: Exception) {
            false
        }
    }

    private fun sanitizeFilename(name: String): String {
        return name.trim().replace(Regex("[^a-zA-Z0-9._ -]"), "_").take(60).trim()
    }
}
