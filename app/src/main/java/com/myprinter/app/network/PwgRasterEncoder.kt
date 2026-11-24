package com.myprinter.app.network

import android.graphics.Bitmap
import android.graphics.Color
import java.io.ByteArrayOutputStream
import java.io.DataOutputStream
import java.io.OutputStream
import kotlin.math.roundToInt

/**
 * Spec-compliant PWG 5102.4 (image/pwg-raster) encoder ("RaS2").
 * Supported universally by AirPrint, Mopria, and IPP Everywhere Wi-Fi printers,
 * including HP DeskJet 2700 All-in-One series.
 */
object PwgRasterEncoder {

    private val SYNC_WORD = byteArrayOf(0x52, 0x61, 0x53, 0x32) // "RaS2"

    data class PageConfig(
        val dpi: Int = 150,
        val color: Boolean = true,
        val pageWidthPoints: Int = 595,   // A4 = 595x842, Letter = 612x792
        val pageHeightPoints: Int = 842,
        val copies: Int = 1,
        val duplex: Boolean = false
    )

    fun writeDocument(
        pages: Sequence<Bitmap>,
        totalPageCount: Int,
        config: PageConfig,
        output: OutputStream
    ) {
        output.write(SYNC_WORD)
        pages.forEach { bitmap ->
            writePage(bitmap, totalPageCount, config, output)
        }
        output.flush()
    }

    private fun writePage(
        sourceBitmap: Bitmap,
        totalPages: Int,
        config: PageConfig,
        output: OutputStream
    ) {
        val targetWidthPx = ((config.pageWidthPoints / 72.0) * config.dpi).roundToInt().coerceAtLeast(1)
        val targetHeightPx = ((config.pageHeightPoints / 72.0) * config.dpi).roundToInt().coerceAtLeast(1)

        val scaled = if (sourceBitmap.width == targetWidthPx && sourceBitmap.height == targetHeightPx) {
            sourceBitmap
        } else {
            fitBitmapOnWhitePage(sourceBitmap, targetWidthPx, targetHeightPx)
        }

        val bytesPerPixel = if (config.color) 3 else 1
        val bytesPerLine = targetWidthPx * bytesPerPixel
        val header = buildPageHeader(
            widthPx = targetWidthPx,
            heightPx = targetHeightPx,
            bytesPerLine = bytesPerLine,
            totalPages = totalPages,
            config = config
        )
        output.write(header)

        val pixels = IntArray(targetWidthPx)
        var prevLine: ByteArray? = null
        var repeatCount = 0

        for (y in 0 until targetHeightPx) {
            scaled.getPixels(pixels, 0, targetWidthPx, 0, y, targetWidthPx, 1)
            val currentLine = ByteArray(bytesPerLine)
            if (config.color) {
                var idx = 0
                for (x in 0 until targetWidthPx) {
                    val c = pixels[x]
                    currentLine[idx++] = Color.red(c).toByte()
                    currentLine[idx++] = Color.green(c).toByte()
                    currentLine[idx++] = Color.blue(c).toByte()
                }
            } else {
                for (x in 0 until targetWidthPx) {
                    val c = pixels[x]
                    val lum = (Color.red(c) * 299 + Color.green(c) * 587 + Color.blue(c) * 114) / 1000
                    currentLine[x] = lum.toByte()
                }
            }

            if (prevLine != null && prevLine.contentEquals(currentLine) && repeatCount < 255) {
                repeatCount++
            } else {
                if (prevLine != null) {
                    output.write(repeatCount)
                    encodeScanlinePixels(prevLine, bytesPerPixel, output)
                }
                prevLine = currentLine
                repeatCount = 0
            }
        }

        if (prevLine != null) {
            output.write(repeatCount)
            encodeScanlinePixels(prevLine, bytesPerPixel, output)
        }

        if (scaled !== sourceBitmap) {
            scaled.recycle()
        }
    }

    private fun fitBitmapOnWhitePage(src: Bitmap, pageW: Int, pageH: Int): Bitmap {
        val out = Bitmap.createBitmap(pageW, pageH, Bitmap.Config.ARGB_8888)
        val canvas = android.graphics.Canvas(out)
        canvas.drawColor(Color.WHITE)
        val scale = minOf(pageW.toFloat() / src.width.toFloat(), pageH.toFloat() / src.height.toFloat())
        val drawW = (src.width * scale).roundToInt().coerceAtLeast(1)
        val drawH = (src.height * scale).roundToInt().coerceAtLeast(1)
        val left = (pageW - drawW) / 2f
        val top = (pageH - drawH) / 2f
        val dest = android.graphics.RectF(left, top, left + drawW, top + drawH)
        val paint = android.graphics.Paint(android.graphics.Paint.FILTER_BITMAP_FLAG)
        canvas.drawBitmap(src, null, dest, paint)
        return out
    }

    /**
     * PWG 5102.4 Section 4.3 PackBits-like pixel run-length encoding:
     * - Repeat run of identical pixels (1..128): control byte = (count - 1) [0..127], followed by 1 pixel
     * - Literal run of differing pixels (2..129): control byte = (257 - count) [128..255], followed by `count` pixels
     */
    private fun encodeScanlinePixels(line: ByteArray, bpp: Int, output: OutputStream) {
        val totalPixels = line.size / bpp
        var i = 0
        while (i < totalPixels) {
            // Check how many identical pixels repeat starting at i
            var runLen = 1
            while (i + runLen < totalPixels && runLen < 128 && pixelsEqual(line, i, i + runLen, bpp)) {
                runLen++
            }
            if (runLen >= 2 || i + 1 == totalPixels) {
                output.write(runLen - 1)
                output.write(line, i * bpp, bpp)
                i += runLen
            } else {
                // Collect literal differing pixels up to 128
                var litLen = 1
                while (i + litLen < totalPixels && litLen < 128) {
                    if (i + litLen + 1 < totalPixels && pixelsEqual(line, i + litLen, i + litLen + 1, bpp)) {
                        break
                    }
                    litLen++
                }
                output.write(257 - litLen)
                output.write(line, i * bpp, litLen * bpp)
                i += litLen
            }
        }
    }

    private fun pixelsEqual(buf: ByteArray, p1: Int, p2: Int, bpp: Int): Boolean {
        val o1 = p1 * bpp
        val o2 = p2 * bpp
        for (k in 0 until bpp) {
            if (buf[o1 + k] != buf[o2 + k]) return false
        }
        return true
    }

    /**
     * Builds exact 1796-byte PwgRasterPageHeader2 (big-endian).
     */
    private fun buildPageHeader(
        widthPx: Int,
        heightPx: Int,
        bytesPerLine: Int,
        totalPages: Int,
        config: PageConfig
    ): ByteArray {
        val header = ByteArray(1796)
        writeFixedString(header, 0, 64, "PwgRaster") // PwgRaster marker

        fun putInt(offset: Int, value: Int) {
            header[offset] = ((value ushr 24) and 0xFF).toByte()
            header[offset + 1] = ((value ushr 16) and 0xFF).toByte()
            header[offset + 2] = ((value ushr 8) and 0xFF).toByte()
            header[offset + 3] = (value and 0xFF).toByte()
        }

        // Offsets per PWG 5102.4 Table 1 (CUPS/PWG Page Header v2):
        // 0..63: MediaColor, 64..127: MediaType, 128..191: PrintContentOptimize,
        // 192..203: Reserved, 204: CutMedia, 208: Duplex, 212..219: HWResolution[2],
        // 220..235: Reserved, 236: InsertSheet, 240: Jog, 244: LeadingEdge,
        // 248..259: Reserved, 260: MediaPosition, 264: MediaWeightMetric,
        // 268..275: Reserved, 276: NumCopies, 280: Orientation, 284: Reserved,
        // 288..295: PageSize[2], 296..303: Reserved, 304: Tumble,
        // 308: Width, 312: Height, 316: Reserved, 320: BitsPerColor, 324: BitsPerPixel,
        // 328: BytesPerLine, 332: ColorOrder, 336: ColorSpace, 340..355: Reserved,
        // 356: NumColors, 360..387: Reserved, 388: TotalPageCount,
        // 392: CrossFeedTransform, 396: FeedTransform
        writeFixedString(header, 0, 64, "") // MediaColor
        writeFixedString(header, 64, 64, "stationery") // MediaType
        writeFixedString(header, 128, 64, "auto") // PrintContentOptimize

        putInt(208, if (config.duplex) 1 else 0) // Duplex
        putInt(212, config.dpi) // HWResolution X
        putInt(216, config.dpi) // HWResolution Y
        putInt(276, config.copies.coerceAtLeast(1)) // NumCopies
        putInt(280, 0) // Portrait
        putInt(288, config.pageWidthPoints)
        putInt(292, config.pageHeightPoints)
        putInt(304, 0) // Tumble
        putInt(308, widthPx)
        putInt(312, heightPx)
        putInt(320, 8) // BitsPerColor = 8
        putInt(324, if (config.color) 24 else 8) // BitsPerPixel
        putInt(328, bytesPerLine)
        putInt(332, 0) // Chunky color order (RGBRGB...)
        putInt(336, if (config.color) 19 else 18) // 19 = sRGB, 18 = sGray
        putInt(356, if (config.color) 3 else 1) // NumColors
        putInt(388, totalPages.coerceAtLeast(1))
        putInt(392, 1) // CrossFeedTransform = 1
        putInt(396, 1) // FeedTransform = 1
        putInt(420, 4) // PrintQuality = Normal (4)
        putInt(432, widthPx) // PageSizeName / RenderingIntent area stays 0 except safe fields
        // Clear 432 back to 0 (432..495 is RenderingIntent string)
        putInt(432, 0)
        writeFixedString(header, 432, 64, "auto")
        val mediaName = if (config.pageWidthPoints == 612) "na_letter_8.5x11in" else "iso_a4_210x297mm"
        writeFixedString(header, 496, 64, mediaName)
        return header
    }

    private fun writeFixedString(buf: ByteArray, offset: Int, length: Int, text: String) {
        for (i in 0 until length) buf[offset + i] = 0
        val bytes = text.toByteArray(Charsets.US_ASCII)
        val count = minOf(bytes.size, length - 1)
        System.arraycopy(bytes, 0, buf, offset, count)
    }
}
