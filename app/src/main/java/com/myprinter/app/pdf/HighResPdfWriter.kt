package com.myprinter.app.pdf

import java.io.BufferedInputStream
import java.io.BufferedOutputStream
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import java.io.OutputStream
import java.nio.charset.StandardCharsets
import java.util.Locale

data class PdfBox(
    val left: Float,
    val top: Float,
    val right: Float,
    val bottom: Float
) {
    val width: Float get() = right - left
    val height: Float get() = bottom - top
}

data class JpegImageMeta(
    val width: Int,
    val height: Int,
    val numComponents: Int,
    val bitsPerComponent: Int = 8
) {
    fun orientedWidth(rotationDegrees: Int): Int {
        val rot = ((rotationDegrees % 360) + 360) % 360
        return if (rot == 90 || rot == 270) height else width
    }

    fun orientedHeight(rotationDegrees: Int): Int {
        val rot = ((rotationDegrees % 360) + 360) % 360
        return if (rot == 90 || rot == 270) width else height
    }
}

data class PdfOcrLine(
    val text: String,
    val leftPt: Float,
    val baselineFromTopPt: Float,
    val fontSizePt: Float
)

data class PdfImagePlacement(
    val jpegFile: File,
    val meta: JpegImageMeta,
    val destRectTopDown: PdfBox,
    val rotationDegrees: Int = 0,
    val ocrLines: List<PdfOcrLine> = emptyList(),
    val deleteFileAfterWrite: Boolean = false
)

data class PdfSheetSpec(
    val pageWidthPt: Float,
    val pageHeightPt: Float,
    val placements: List<PdfImagePlacement>
)

/**
 * Direct ISO 32000-1 (PDF 1.4) writer that embeds full-resolution `600 DPI` (`4962 x 7014`, 34.8 MP)
 * JPEG streams directly as `/DCTDecode` Image `XObject`s without Canvas re-rasterization or pixel loss,
 * supporting lossless 90/180/270-degree PDF matrix rotation and invisible `3 Tr` selectable OCR text.
 */
object HighResPdfWriter {

    /**
     * Streams JPEG segment headers from [file] using minimal memory to extract exact dimensions
     * and color channel count (`1` = `/DeviceGray`, `3` = `/DeviceRGB`, `4` = `/DeviceCMYK`).
     */
    fun inspectJpegFile(file: File): JpegImageMeta? {
        if (!file.exists() || file.length() < 16L) return null
        return try {
            BufferedInputStream(FileInputStream(file), 16 * 1024).use { input ->
                val b0 = input.read()
                val b1 = input.read()
                if (b0 != 0xFF || b1 != 0xD8) return null

                var keepReading = true
                var foundMeta: JpegImageMeta? = null

                while (keepReading) {
                    var ch = input.read()
                    while (ch != -1 && ch != 0xFF) {
                        ch = input.read()
                    }
                    if (ch == -1) break

                    while (ch == 0xFF) {
                        ch = input.read()
                    }
                    if (ch == -1) break

                    val marker = ch and 0xFF
                    if (marker == 0xD9 || marker == 0xDA) {
                        keepReading = false
                    } else if (marker == 0x00 || marker == 0x01 || marker in 0xD0..0xD7) {
                        // Standalone marker with no length payload
                    } else {
                        val lenHi = input.read()
                        val lenLo = input.read()
                        if (lenHi == -1 || lenLo == -1) break
                        val segLen = (lenHi shl 8) or lenLo
                        if (segLen < 2) break

                        // SOF0 (Baseline), SOF1 (Extended Sequential), SOF2 (Progressive)
                        if (marker == 0xC0 || marker == 0xC1 || marker == 0xC2) {
                            if (segLen < 8) break
                            val precision = input.read()
                            val hHi = input.read()
                            val hLo = input.read()
                            val wHi = input.read()
                            val wLo = input.read()
                            val components = input.read()
                            if (components == -1) break
                            val height = (hHi shl 8) or hLo
                            val width = (wHi shl 8) or wLo
                            if (width > 0 && height > 0 && (components == 1 || components == 3 || components == 4)) {
                                foundMeta = JpegImageMeta(
                                    width = width,
                                    height = height,
                                    numComponents = components,
                                    bitsPerComponent = precision.coerceIn(1, 8)
                                )
                            }
                            keepReading = false
                        } else {
                            if (!skipFully(input, (segLen - 2).toLong())) break
                        }
                    }
                }
                foundMeta
            }
        } catch (_: Exception) {
            null
        }
    }

    /**
     * Computes the 6-element PDF `cm` affine matrix `[a b c d e f]` mapping the unit square `[0,1]x[0,1]`
     * into [destTopDown] on a page of height [pageHeightPt] with clockwise [rotationDegrees].
     */
    fun buildPdfImageMatrix(
        destTopDown: PdfBox,
        pageHeightPt: Float,
        rotationDegrees: Int
    ): FloatArray {
        val x = destTopDown.left
        val w = destTopDown.width
        val h = destTopDown.height
        val y = pageHeightPt - destTopDown.top - h
        return when (((rotationDegrees % 360) + 360) % 360) {
            90 -> floatArrayOf(0f, -h, w, 0f, x, y + h)
            180 -> floatArrayOf(-w, 0f, 0f, -h, x + w, y + h)
            270 -> floatArrayOf(0f, h, -w, 0f, x + w, y)
            else -> floatArrayOf(w, 0f, 0f, h, x, y)
        }
    }

    fun writePdf(outFile: File, sheets: List<PdfSheetSpec>) {
        require(sheets.isNotEmpty()) { "PDF must contain at least one page" }

        val needsOcrFont = sheets.any { s -> s.placements.any { it.ocrLines.isNotEmpty() } }

        // Pre-assign deterministic PDF object IDs:
        // 1 = Catalog, 2 = Pages, [3 = Helvetica Type1 Font if OCR present]
        var nextId = 3
        val fontObjId = if (needsOcrFont) nextId++ else null

        data class AssignedPlacement(
            val indexInPage: Int,
            val imageObjId: Int,
            val spec: PdfImagePlacement
        )

        data class AssignedSheet(
            val pageObjId: Int,
            val contentObjId: Int,
            val spec: PdfSheetSpec,
            val placements: List<AssignedPlacement>
        )

        val assignedSheets = sheets.map { sheet ->
            val assignedPlacements = sheet.placements.mapIndexed { idx, pl ->
                AssignedPlacement(indexInPage = idx, imageObjId = nextId++, spec = pl)
            }
            val contentId = nextId++
            val pageId = nextId++
            AssignedSheet(
                pageObjId = pageId,
                contentObjId = contentId,
                spec = sheet,
                placements = assignedPlacements
            )
        }

        val totalObjects = nextId // IDs 0 .. (nextId - 1)
        val offsets = LongArray(totalObjects)

        try {
            CountingOutputStream(BufferedOutputStream(FileOutputStream(outFile), 64 * 1024)).use { out ->
                // Binary PDF 1.4 header
                out.writeAscii("%PDF-1.4\n")
                out.write(byteArrayOf('%'.code.toByte(), 0xE2.toByte(), 0xE3.toByte(), 0xCF.toByte(), 0xD3.toByte(), '\n'.code.toByte()))

                // 1 0 obj: Catalog
                offsets[1] = out.bytesWritten
                out.writeAscii("1 0 obj\n<< /Type /Catalog /Pages 2 0 R >>\nendobj\n")

                // 2 0 obj: Pages root
                offsets[2] = out.bytesWritten
                val kidsRefs = assignedSheets.joinToString(" ") { "${it.pageObjId} 0 R" }
                out.writeAscii("2 0 obj\n<< /Type /Pages /Kids [ $kidsRefs ] /Count ${assignedSheets.size} >>\nendobj\n")

                // Optional 3 0 obj: Type1 Helvetica font for invisible selectable OCR layer
                if (fontObjId != null) {
                    offsets[fontObjId] = out.bytesWritten
                    out.writeAscii(
                        "$fontObjId 0 obj\n" +
                            "<< /Type /Font /Subtype /Type1 /BaseFont /Helvetica /Encoding /WinAnsiEncoding >>\n" +
                            "endobj\n"
                    )
                }

                // Write each sheet's full-resolution DCTDecode Image XObjects, Content stream, and Page dictionary
                for (sheet in assignedSheets) {
                    for (pl in sheet.placements) {
                        offsets[pl.imageObjId] = out.bytesWritten
                        val meta = pl.spec.meta
                        val colorSpace = when (meta.numComponents) {
                            1 -> "/DeviceGray"
                            4 -> "/DeviceCMYK"
                            else -> "/DeviceRGB"
                        }
                        val exactLen = pl.spec.jpegFile.length()
                        out.writeAscii(
                            "${pl.imageObjId} 0 obj\n" +
                                "<< /Type /XObject /Subtype /Image" +
                                " /Width ${meta.width}" +
                                " /Height ${meta.height}" +
                                " /ColorSpace $colorSpace" +
                                " /BitsPerComponent ${meta.bitsPerComponent}" +
                                " /Filter /DCTDecode" +
                                " /Length $exactLen >>\n" +
                                "stream\n"
                        )
                        val copied = streamFileToOutput(pl.spec.jpegFile, out)
                        check(copied == exactLen) {
                            "JPEG stream byte count mismatch (expected $exactLen, wrote $copied)"
                        }
                        out.writeAscii("\nendstream\nendobj\n")
                    }

                    // Build page content stream (image placements + optional 3 Tr invisible OCR text)
                    val contentBytes = buildSheetContentStream(sheet.spec, sheet.placements.map { it.indexInPage to it.spec })
                    offsets[sheet.contentObjId] = out.bytesWritten
                    out.writeAscii("${sheet.contentObjId} 0 obj\n<< /Length ${contentBytes.size} >>\nstream\n")
                    out.write(contentBytes)
                    out.writeAscii("\nendstream\nendobj\n")

                    // Page object
                    offsets[sheet.pageObjId] = out.bytesWritten
                    val xObjEntries = sheet.placements.joinToString(" ") { "/Im${it.indexInPage} ${it.imageObjId} 0 R" }
                    val fontRes = if (fontObjId != null && sheet.placements.any { it.spec.ocrLines.isNotEmpty() }) {
                        " /Font << /F1 $fontObjId 0 R >>"
                    } else {
                        ""
                    }
                    out.writeAscii(
                        "${sheet.pageObjId} 0 obj\n" +
                            "<< /Type /Page /Parent 2 0 R" +
                            " /MediaBox [0 0 ${fmt(sheet.spec.pageWidthPt)} ${fmt(sheet.spec.pageHeightPt)}]" +
                            " /Resources << /XObject << $xObjEntries >>$fontRes >>" +
                            " /Contents ${sheet.contentObjId} 0 R >>\n" +
                            "endobj\n"
                    )
                }

                // Cross-reference table (strict 20-byte entries per ISO 32000-1 Section 7.5.4)
                val xrefStart = out.bytesWritten
                out.writeAscii("xref\n0 $totalObjects\n")
                out.writeAscii("0000000000 65535 f \n")
                for (id in 1 until totalObjects) {
                    out.writeAscii(String.format(Locale.US, "%010d 00000 n \n", offsets[id]))
                }
                out.writeAscii(
                    "trailer\n" +
                        "<< /Size $totalObjects /Root 1 0 R >>\n" +
                        "startxref\n" +
                        "$xrefStart\n" +
                        "%%EOF\n"
                )
                out.flush()
            }
        } finally {
            sheets.forEach { s ->
                s.placements.forEach { pl ->
                    if (pl.deleteFileAfterWrite) {
                        runCatching { pl.jpegFile.delete() }
                    }
                }
            }
        }
    }

    private fun buildSheetContentStream(
        sheet: PdfSheetSpec,
        indexedPlacements: List<Pair<Int, PdfImagePlacement>>
    ): ByteArray {
        val sb = StringBuilder(512)
        // White page background fill
        sb.append("q 1 1 1 rg 0 0 ")
            .append(fmt(sheet.pageWidthPt)).append(' ')
            .append(fmt(sheet.pageHeightPt)).append(" re f Q\n")

        for ((idx, pl) in indexedPlacements) {
            val m = buildPdfImageMatrix(pl.destRectTopDown, sheet.pageHeightPt, pl.rotationDegrees)
            sb.append("q ")
                .append(fmt(m[0])).append(' ')
                .append(fmt(m[1])).append(' ')
                .append(fmt(m[2])).append(' ')
                .append(fmt(m[3])).append(' ')
                .append(fmt(m[4])).append(' ')
                .append(fmt(m[5])).append(" cm /Im").append(idx).append(" Do Q\n")

            if (pl.ocrLines.isNotEmpty()) {
                sb.append("BT\n3 Tr\n")
                for (line in pl.ocrLines) {
                    val escaped = escapePdfWinAnsiText(line.text)
                    if (escaped.isEmpty()) continue
                    val pdfY = (sheet.pageHeightPt - line.baselineFromTopPt).coerceIn(0f, sheet.pageHeightPt)
                    val x = line.leftPt.coerceIn(0f, sheet.pageWidthPt)
                    val sz = line.fontSizePt.coerceIn(4f, 64f)
                    sb.append("/F1 ").append(fmt(sz)).append(" Tf ")
                        .append("1 0 0 1 ").append(fmt(x)).append(' ').append(fmt(pdfY)).append(" Tm ")
                        .append('(').append(escaped).append(") Tj\n")
                }
                sb.append("ET\n")
            }
        }
        return sb.toString().toByteArray(StandardCharsets.ISO_8859_1)
    }

    private fun escapePdfWinAnsiText(raw: String): String {
        val sb = StringBuilder(raw.length + 8)
        for (ch in raw) {
            when {
                ch == '\\' -> sb.append("\\\\")
                ch == '(' -> sb.append("\\(")
                ch == ')' -> sb.append("\\)")
                ch == '\r' || ch == '\n' -> sb.append(' ')
                ch.code in 0x20..0x7E || ch.code in 0xA0..0xFF -> sb.append(ch)
                ch == '\u2018' || ch == '\u2019' -> sb.append('\'')
                ch == '\u201C' || ch == '\u201D' -> sb.append('"')
                ch == '\u2013' || ch == '\u2014' -> sb.append('-')
                ch == '\u2022' -> sb.append('*')
                else -> if (ch.isWhitespace()) sb.append(' ')
            }
        }
        return sb.toString().trim()
    }

    private fun fmt(v: Float): String = String.format(Locale.US, "%.2f", v)

    private fun streamFileToOutput(src: File, out: OutputStream): Long {
        var total = 0L
        val buf = ByteArray(32 * 1024)
        FileInputStream(src).use { fis ->
            while (true) {
                val r = fis.read(buf)
                if (r <= 0) break
                out.write(buf, 0, r)
                total += r
            }
        }
        return total
    }

    private fun skipFully(input: BufferedInputStream, bytesToSkip: Long): Boolean {
        var remaining = bytesToSkip
        while (remaining > 0L) {
            val skipped = input.skip(remaining)
            if (skipped > 0L) {
                remaining -= skipped
            } else {
                if (input.read() == -1) return false
                remaining--
            }
        }
        return true
    }

    private class CountingOutputStream(private val delegate: OutputStream) : OutputStream() {
        var bytesWritten: Long = 0L
            private set

        override fun write(b: Int) {
            delegate.write(b)
            bytesWritten += 1L
        }

        override fun write(b: ByteArray, off: Int, len: Int) {
            if (len > 0) {
                delegate.write(b, off, len)
                bytesWritten += len.toLong()
            }
        }

        fun writeAscii(text: String) {
            val bytes = text.toByteArray(StandardCharsets.US_ASCII)
            write(bytes, 0, bytes.size)
        }

        override fun flush() = delegate.flush()

        override fun close() = delegate.close()
    }
}
