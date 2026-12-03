package com.myprinter.app.pdf

import android.content.ContentValues
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.BitmapRegionDecoder
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.Rect
import android.graphics.RectF
import android.graphics.Typeface
import android.graphics.pdf.PdfDocument
import android.graphics.pdf.PdfRenderer
import android.media.ExifInterface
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
import java.io.BufferedOutputStream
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

    // Precomputed 256-entry tone curves for instant document white-point cleanup & ink darkening
    private val CRISP_COLOR_LUT = IntArray(256) { v ->
        when {
            v <= 36 -> 0
            v >= 228 -> 255
            else -> (((v - 36) * 255 + 96) / 192).coerceIn(0, 255)
        }
    }

    private val GRAYSCALE_DOC_LUT = IntArray(256) { v ->
        when {
            v <= 18 -> 0
            v >= 238 -> 255
            else -> (((v - 18) * 255 + 110) / 220).coerceIn(0, 255)
        }
    }

    private val BW_DOC_LUT = IntArray(256) { v ->
        when {
            v <= 108 -> 0
            v >= 190 -> 255
            else -> (((v - 108) * 255 + 41) / 82).coerceIn(0, 255)
        }
    }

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
        BufferedOutputStream(FileOutputStream(file), 32 * 1024).use { out ->
            bitmap.compress(Bitmap.CompressFormat.JPEG, 95, out)
        }
        return EditableScanPage(id = id, rawFilePath = file.absolutePath)
    }

    fun isPageCropped(crop: RectF): Boolean {
        return crop.left > 0.005f || crop.top > 0.005f || crop.right < 0.995f || crop.bottom < 0.995f
    }

    private fun computeSafeHighResMaxDimension(): Int {
        val rt = Runtime.getRuntime()
        val usedBytes = rt.totalMemory() - rt.freeMemory()
        val availableHeadroom = rt.maxMemory() - usedBytes
        // Full 600 DPI A4 (4962 x 7014 ARGB_8888 = ~133 MB); use 7200 when >= 185 MB heap headroom exists
        return if (availableHeadroom >= 185L * 1024L * 1024L) 7200 else 4096
    }

    fun loadProcessedPageBitmap(page: EditableScanPage, maxDimension: Int = 3600): Bitmap? {
        return try {
            decodeAndProcessInternal(page, maxDimension)
        } catch (_: OutOfMemoryError) {
            System.gc()
            val fallbackDim = (maxDimension / 2).coerceAtLeast(1600)
            runCatching { decodeAndProcessInternal(page, fallbackDim) }.getOrNull()
        }
    }

    private fun decodeAndProcessInternal(page: EditableScanPage, maxDimension: Int): Bitmap? {
        val opts = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeFile(page.rawFilePath, opts)
        if (opts.outWidth <= 0 || opts.outHeight <= 0) return null

        val normRot = ((page.rotationDegrees % 360) + 360) % 360
        val hasCrop = isPageCropped(page.cropNormalized)

        // When unrotated and cropped, decode only the target crop region via BitmapRegionDecoder
        // so cropped text/IDs preserve full native 600 DPI sharpness.
        var croppedAlready = false
        var bmp: Bitmap? = null

        if (hasCrop && normRot == 0) {
            val c = page.cropNormalized
            val left = (c.left.coerceIn(0f, 0.9f) * opts.outWidth).roundToInt()
            val top = (c.top.coerceIn(0f, 0.9f) * opts.outHeight).roundToInt()
            val right = (c.right.coerceIn(c.left + 0.08f, 1f) * opts.outWidth).roundToInt().coerceAtMost(opts.outWidth)
            val bottom = (c.bottom.coerceIn(c.top + 0.08f, 1f) * opts.outHeight).roundToInt().coerceAtMost(opts.outHeight)
            val regW = (right - left).coerceAtLeast(1)
            val regH = (bottom - top).coerceAtLeast(1)
            var regSample = 1
            while (regW / regSample > maxDimension || regH / regSample > maxDimension) {
                regSample *= 2
            }
            bmp = runCatching {
                @Suppress("DEPRECATION")
                val decoder = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                    BitmapRegionDecoder.newInstance(page.rawFilePath)
                } else {
                    BitmapRegionDecoder.newInstance(page.rawFilePath, false)
                }
                decoder?.useDecoder { dec ->
                    val regOpts = BitmapFactory.Options().apply {
                        inSampleSize = regSample
                        inPreferredConfig = Bitmap.Config.ARGB_8888
                        inMutable = true
                    }
                    dec.decodeRegion(Rect(left, top, right, bottom), regOpts)
                }
            }.getOrNull()
            if (bmp != null) {
                croppedAlready = true
            }
        }

        if (bmp == null) {
            var sample = 1
            while (opts.outWidth / sample > maxDimension || opts.outHeight / sample > maxDimension) {
                sample *= 2
            }
            val decodeOpts = BitmapFactory.Options().apply {
                inSampleSize = sample
                inPreferredConfig = Bitmap.Config.ARGB_8888
                inMutable = true
            }
            bmp = BitmapFactory.decodeFile(page.rawFilePath, decodeOpts) ?: return null
        }

        var current = bmp!!

        // 1. Apply rotation
        if (normRot != 0) {
            val matrix = Matrix().apply { postRotate(normRot.toFloat()) }
            val rotated = Bitmap.createBitmap(current, 0, 0, current.width, current.height, matrix, true)
            if (rotated !== current) current.recycle()
            current = rotated
        }

        // 2. Apply normalized crop (if not already region-decoded above)
        if (hasCrop && !croppedAlready) {
            val c = page.cropNormalized
            val left = (c.left.coerceIn(0f, 0.9f) * current.width).roundToInt()
            val top = (c.top.coerceIn(0f, 0.9f) * current.height).roundToInt()
            val right = (c.right.coerceIn(c.left + 0.08f, 1f) * current.width).roundToInt().coerceAtMost(current.width)
            val bottom = (c.bottom.coerceIn(c.top + 0.08f, 1f) * current.height).roundToInt().coerceAtMost(current.height)
            val w = (right - left).coerceAtLeast(1)
            val h = (bottom - top).coerceAtLeast(1)
            val cropped = Bitmap.createBitmap(current, left, top, w, h)
            if (cropped !== current) current.recycle()
            current = cropped
        }

        // 3. Apply visual filter (in-place on mutable bitmap strips for zero duplicate heap allocation)
        if (page.filter != ScanFilter.ORIGINAL) {
            val filtered = applyFilter(current, page.filter)
            if (filtered !== current) current.recycle()
            current = filtered
        }
        return current
    }

    private inline fun <T> BitmapRegionDecoder.useDecoder(block: (BitmapRegionDecoder) -> T): T {
        return try {
            block(this)
        } finally {
            runCatching { recycle() }
        }
    }

    /**
     * Enhances document background whiteness, ink contrast, and glyph edge sharpness in-place
     * across 128-row horizontal strips so 600 DPI (34.8 MP) scans never allocate a second full Bitmap.
     */
    fun applyFilter(src: Bitmap, filter: ScanFilter): Bitmap {
        if (filter == ScanFilter.ORIGINAL) return src
        val target = if (src.isMutable && src.config == Bitmap.Config.ARGB_8888) {
            src
        } else {
            src.copy(Bitmap.Config.ARGB_8888, true)
        }
        applyStripFilterInPlace(target, filter)
        return target
    }

    private fun applyStripFilterInPlace(bmp: Bitmap, filter: ScanFilter) {
        val w = bmp.width
        val h = bmp.height
        if (w <= 0 || h <= 0) return

        // Step 1: Tone / white-point / contrast mapping in 128-row strips
        val stripRows = 128.coerceAtMost(h)
        val stripBuf = IntArray(w * stripRows)
        var startY = 0
        while (startY < h) {
            val rows = minOf(stripRows, h - startY)
            bmp.getPixels(stripBuf, 0, w, 0, startY, w, rows)
            val count = w * rows
            when (filter) {
                ScanFilter.MAGIC_COLOR -> {
                    for (i in 0 until count) {
                        val px = stripBuf[i]
                        val a = px and -0x1000000
                        val r = CRISP_COLOR_LUT[(px ushr 16) and 0xFF]
                        val g = CRISP_COLOR_LUT[(px ushr 8) and 0xFF]
                        val b = CRISP_COLOR_LUT[px and 0xFF]
                        // Subtle 1.12x chroma boost for stamps, signatures, and colored headers
                        val lum = (54 * r + 183 * g + 19 * b) shr 8
                        val nr = (lum + (((r - lum) * 286) shr 8)).coerceIn(0, 255)
                        val ng = (lum + (((g - lum) * 286) shr 8)).coerceIn(0, 255)
                        val nb = (lum + (((b - lum) * 286) shr 8)).coerceIn(0, 255)
                        stripBuf[i] = a or (nr shl 16) or (ng shl 8) or nb
                    }
                }
                ScanFilter.GRAYSCALE -> {
                    for (i in 0 until count) {
                        val px = stripBuf[i]
                        val r = (px ushr 16) and 0xFF
                        val g = (px ushr 8) and 0xFF
                        val b = px and 0xFF
                        val v = GRAYSCALE_DOC_LUT[(54 * r + 183 * g + 19 * b) shr 8]
                        stripBuf[i] = (px and -0x1000000) or (v shl 16) or (v shl 8) or v
                    }
                }
                ScanFilter.BW_DOCUMENT -> {
                    for (i in 0 until count) {
                        val px = stripBuf[i]
                        val r = (px ushr 16) and 0xFF
                        val g = (px ushr 8) and 0xFF
                        val b = px and 0xFF
                        val v = BW_DOC_LUT[(54 * r + 183 * g + 19 * b) shr 8]
                        stripBuf[i] = (px and -0x1000000) or (v shl 16) or (v shl 8) or v
                    }
                }
                ScanFilter.ORIGINAL -> Unit
            }
            bmp.setPixels(stripBuf, 0, w, 0, startY, w, rows)
            startY += rows
        }

        // Step 2: Noise-gated 3x3 luminance unsharp mask on Crisp Color & Grayscale for razor-sharp text edges
        if ((filter == ScanFilter.MAGIC_COLOR || filter == ScanFilter.GRAYSCALE) && w >= 4 && h >= 4) {
            applyNoiseGatedEdgeSharpenInPlace(bmp)
        }
    }

    private fun applyNoiseGatedEdgeSharpenInPlace(bmp: Bitmap) {
        val w = bmp.width
        val h = bmp.height
        val prevRow = IntArray(w)
        val currRow = IntArray(w)
        val nextRow = IntArray(w)
        val outRow = IntArray(w)

        bmp.getPixels(prevRow, 0, w, 0, 0, w, 1)
        bmp.getPixels(currRow, 0, w, 0, 1, w, 1)

        for (y in 1 until h - 1) {
            bmp.getPixels(nextRow, 0, w, 0, y + 1, w, 1)
            outRow[0] = currRow[0]
            outRow[w - 1] = currRow[w - 1]

            for (x in 1 until w - 1) {
                val c = currRow[x]
                val cr = (c ushr 16) and 0xFF
                val cg = (c ushr 8) and 0xFF
                val cb = c and 0xFF
                val cLum = (54 * cr + 183 * cg + 19 * cb) shr 8

                val l = currRow[x - 1]
                val r = currRow[x + 1]
                val t = prevRow[x]
                val b = nextRow[x]

                val nLumSum =
                    (((54 * ((l ushr 16) and 0xFF) + 183 * ((l ushr 8) and 0xFF) + 19 * (l and 0xFF)) shr 8) +
                        ((54 * ((r ushr 16) and 0xFF) + 183 * ((r ushr 8) and 0xFF) + 19 * (r and 0xFF)) shr 8) +
                        ((54 * ((t ushr 16) and 0xFF) + 183 * ((t ushr 8) and 0xFF) + 19 * (t and 0xFF)) shr 8) +
                        ((54 * ((b ushr 16) and 0xFF) + 183 * ((b ushr 8) and 0xFF) + 19 * (b and 0xFF)) shr 8))

                val laplacian = (cLum shl 2) - nLumSum
                // Gate out flat paper noise (< 36 sum diff ~ 9 gray levels) while sharpening genuine ink edges
                if (laplacian > 36 || laplacian < -36) {
                    val delta = (laplacian * 96) shr 10 // ~0.375 unsharp strength
                    val nr = (cr + delta).coerceIn(0, 255)
                    val ng = (cg + delta).coerceIn(0, 255)
                    val nb = (cb + delta).coerceIn(0, 255)
                    outRow[x] = (c and -0x1000000) or (nr shl 16) or (ng shl 8) or nb
                } else {
                    outRow[x] = c
                }
            }

            bmp.setPixels(outRow, 0, w, 0, y, w, 1)
            System.arraycopy(currRow, 0, prevRow, 0, w)
            System.arraycopy(nextRow, 0, currRow, 0, w)
        }
    }

    private data class PreparedPageJpeg(
        val file: File,
        val meta: JpegImageMeta,
        val pdfRotationDegrees: Int,
        val deleteAfterWrite: Boolean
    )

    private fun preparePageJpegForPdf(
        context: Context,
        page: EditableScanPage,
        maxFilteredDim: Int
    ): PreparedPageJpeg? {
        val rawFile = File(page.rawFilePath)
        if (!rawFile.exists()) return null

        val normRot = ((page.rotationDegrees % 360) + 360) % 360
        val hasCrop = isPageCropped(page.cropNormalized)

        // Zero-loss fast path: embed the scanner's native 600 DPI (34.8 MP / >8K) JPEG stream directly!
        // Even 90/180/270-degree rotations are applied losslessly via PDF coordinate transformation matrices.
        if (!hasCrop && page.filter == ScanFilter.ORIGINAL) {
            val directMeta = HighResPdfWriter.inspectJpegFile(rawFile)
            if (directMeta != null) {
                return PreparedPageJpeg(
                    file = rawFile,
                    meta = directMeta,
                    pdfRotationDegrees = normRot,
                    deleteAfterWrite = false
                )
            }
        }

        // High-resolution processed path (when cropped or filtered): preserve up to full 600 DPI
        val processedBmp = loadProcessedPageBitmap(page, maxDimension = maxFilteredDim) ?: return null
        val tempJpeg = File(tempPagesDirectory(context), "pdf_embed_${System.nanoTime()}.jpg")
        try {
            val encodeQuality = if (page.filter == ScanFilter.BW_DOCUMENT) 92 else 94
            BufferedOutputStream(FileOutputStream(tempJpeg), 64 * 1024).use { bos ->
                processedBmp.compress(Bitmap.CompressFormat.JPEG, encodeQuality, bos)
            }
        } finally {
            processedBmp.recycle()
        }

        val encodedMeta = HighResPdfWriter.inspectJpegFile(tempJpeg) ?: run {
            tempJpeg.delete()
            return null
        }
        return PreparedPageJpeg(
            file = tempJpeg,
            meta = encodedMeta,
            pdfRotationDegrees = 0,
            deleteAfterWrite = true
        )
    }

    suspend fun generatePdfFromPages(
        context: Context,
        pages: List<EditableScanPage>,
        documentTitle: String,
        enableOcr: Boolean,
        idCardTwoSidedMode: Boolean = false,
        pageWidthPt: Int = 595,  // A4 (210 mm)
        pageHeightPt: Int = 842  // A4 (297 mm)
    ): GeneratedPdfResult = withContext(Dispatchers.IO) {
        val recognizer = if (enableOcr) {
            TextRecognition.getClient(TextRecognizerOptions.DEFAULT_OPTIONS)
        } else null

        val allTextBuilder = StringBuilder()
        val sheets = mutableListOf<PdfSheetSpec>()
        val maxFilteredDim = computeSafeHighResMaxDimension()

        try {
            if (idCardTwoSidedMode && pages.size >= 2) {
                val sheetW = pageWidthPt.toFloat()
                val sheetH = pageHeightPt.toFloat()
                val margin = 36f
                val slotW = sheetW - margin * 2f
                val slotH = (sheetH - margin * 3f) / 2f

                for (pair in pages.chunked(2)) {
                    val placements = mutableListOf<PdfImagePlacement>()
                    pair.forEachIndexed { idx, scanPage ->
                        val prepared = preparePageJpegForPdf(context, scanPage, maxFilteredDim) ?: return@forEachIndexed
                        val orientedW = prepared.meta.orientedWidth(prepared.pdfRotationDegrees)
                        val orientedH = prepared.meta.orientedHeight(prepared.pdfRotationDegrees)
                        val topOffset = margin + idx * (slotH + margin)
                        val dest = fitInsideRect(
                            orientedW,
                            orientedH,
                            RectF(margin, topOffset, margin + slotW, topOffset + slotH)
                        )
                        val ocrLines = if (recognizer != null) {
                            extractPageOcrLines(recognizer, scanPage, dest, allTextBuilder, null)
                        } else emptyList()

                        placements.add(
                            PdfImagePlacement(
                                jpegFile = prepared.file,
                                meta = prepared.meta,
                                destRectTopDown = PdfBox(dest.left, dest.top, dest.right, dest.bottom),
                                rotationDegrees = prepared.pdfRotationDegrees,
                                ocrLines = ocrLines,
                                deleteFileAfterWrite = prepared.deleteAfterWrite
                            )
                        )
                    }
                    if (placements.isNotEmpty()) {
                        sheets.add(
                            PdfSheetSpec(
                                pageWidthPt = sheetW,
                                pageHeightPt = sheetH,
                                placements = placements
                            )
                        )
                    }
                }
            } else {
                val portraitW = minOf(pageWidthPt, pageHeightPt).toFloat()
                val portraitH = maxOf(pageWidthPt, pageHeightPt).toFloat()

                for (scanPage in pages) {
                    val prepared = preparePageJpegForPdf(context, scanPage, maxFilteredDim) ?: continue
                    val orientedW = prepared.meta.orientedWidth(prepared.pdfRotationDegrees)
                    val orientedH = prepared.meta.orientedHeight(prepared.pdfRotationDegrees)

                    val isLandscape = orientedW > orientedH
                    val sheetW = if (isLandscape) portraitH else portraitW
                    val sheetH = if (isLandscape) portraitW else portraitH

                    // Full-bleed 1:1 physical page fit (no artificial 18 pt border shrinkage)
                    val dest = fitInsideRect(
                        orientedW,
                        orientedH,
                        RectF(0f, 0f, sheetW, sheetH)
                    )

                    val nextPageNum = sheets.size + 1
                    val ocrLines = if (recognizer != null) {
                        extractPageOcrLines(recognizer, scanPage, dest, allTextBuilder, nextPageNum)
                    } else emptyList()

                    sheets.add(
                        PdfSheetSpec(
                            pageWidthPt = sheetW,
                            pageHeightPt = sheetH,
                            placements = listOf(
                                PdfImagePlacement(
                                    jpegFile = prepared.file,
                                    meta = prepared.meta,
                                    destRectTopDown = PdfBox(dest.left, dest.top, dest.right, dest.bottom),
                                    rotationDegrees = prepared.pdfRotationDegrees,
                                    ocrLines = ocrLines,
                                    deleteFileAfterWrite = prepared.deleteAfterWrite
                                )
                            )
                        )
                    )
                }
            }

            val safeName = sanitizeFilename(documentTitle).ifBlank {
                "Scan_" + SimpleDateFormat("yyyyMMdd_HHmmss", Locale.US).format(Date())
            }
            val outFile = File(scansDirectory(context), "$safeName.pdf")

            if (sheets.isNotEmpty()) {
                HighResPdfWriter.writePdf(outFile, sheets)
            } else {
                // Empty fallback sheet if every input file was unreadable
                val fallback = PdfDocument()
                val p = fallback.startPage(PdfDocument.PageInfo.Builder(pageWidthPt, pageHeightPt, 1).create())
                p.canvas.drawColor(Color.WHITE)
                fallback.finishPage(p)
                FileOutputStream(outFile).use { fallback.writeTo(it) }
                fallback.close()
            }

            GeneratedPdfResult(
                pdfFile = outFile,
                pageCount = sheets.size.coerceAtLeast(1),
                extractedText = allTextBuilder.toString().trim(),
                hasOcr = enableOcr && allTextBuilder.isNotEmpty()
            )
        } finally {
            recognizer?.close()
        }
    }

    private suspend fun extractPageOcrLines(
        recognizer: com.google.mlkit.vision.text.TextRecognizer,
        scanPage: EditableScanPage,
        destRect: RectF,
        allTextBuilder: StringBuilder,
        pageHeaderNumber: Int?
    ): List<PdfOcrLine> {
        // 2200 px is the accuracy/latency sweet spot for ML Kit Text Recognition while keeping the PDF image at full 600 DPI
        val ocrBmp = loadProcessedPageBitmap(scanPage, maxDimension = 2200) ?: return emptyList()
        return try {
            val ocr: Text? = runCatching {
                recognizer.process(InputImage.fromBitmap(ocrBmp, 0)).await()
            }.getOrNull()
            if (ocr == null || ocr.text.isBlank()) {
                emptyList()
            } else {
                if (pageHeaderNumber != null && allTextBuilder.isNotEmpty()) {
                    allTextBuilder.append("\n\n--- Page $pageHeaderNumber ---\n")
                } else if (pageHeaderNumber == null && allTextBuilder.isNotEmpty()) {
                    allTextBuilder.append('\n')
                }
                allTextBuilder.append(ocr.text.trim())

                val scaleX = destRect.width() / ocrBmp.width.toFloat()
                val scaleY = destRect.height() / ocrBmp.height.toFloat()
                val lines = mutableListOf<PdfOcrLine>()
                for (block in ocr.textBlocks) {
                    for (line in block.lines) {
                        val box: Rect = line.boundingBox ?: continue
                        val lineText = line.text.trim()
                        if (lineText.isEmpty()) continue
                        val fontSize = (box.height() * scaleY * 0.85f).coerceIn(5f, 48f)
                        lines.add(
                            PdfOcrLine(
                                text = lineText,
                                leftPt = destRect.left + box.left * scaleX,
                                baselineFromTopPt = destRect.top + box.bottom * scaleY,
                                fontSizePt = fontSize
                            )
                        )
                    }
                }
                lines
            }
        } finally {
            ocrBmp.recycle()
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

    fun decodeUriBitmap(context: Context, uri: Uri, maxDim: Int = 4962): Bitmap? {
        return try {
            val exifRotation = runCatching {
                context.contentResolver.openInputStream(uri)?.use { stream ->
                    when (ExifInterface(stream).getAttributeInt(ExifInterface.TAG_ORIENTATION, ExifInterface.ORIENTATION_NORMAL)) {
                        ExifInterface.ORIENTATION_ROTATE_90 -> 90f
                        ExifInterface.ORIENTATION_ROTATE_180 -> 180f
                        ExifInterface.ORIENTATION_ROTATE_270 -> 270f
                        else -> 0f
                    }
                } ?: 0f
            }.getOrDefault(0f)

            val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
            context.contentResolver.openInputStream(uri)?.use { BitmapFactory.decodeStream(it, null, bounds) }
            if (bounds.outWidth <= 0 || bounds.outHeight <= 0) return null
            var sample = 1
            while (bounds.outWidth / sample > maxDim || bounds.outHeight / sample > maxDim) sample *= 2
            val opts = BitmapFactory.Options().apply { inSampleSize = sample }
            val decoded = context.contentResolver.openInputStream(uri)?.use { BitmapFactory.decodeStream(it, null, opts) }
                ?: return null
            if (exifRotation != 0f) {
                val matrix = Matrix().apply { postRotate(exifRotation) }
                val rotated = Bitmap.createBitmap(decoded, 0, 0, decoded.width, decoded.height, matrix, true)
                if (rotated !== decoded) decoded.recycle()
                rotated
            } else {
                decoded
            }
        } catch (_: OutOfMemoryError) {
            if (maxDim > 2400) decodeUriBitmap(context, uri, maxDim = 2400) else null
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
