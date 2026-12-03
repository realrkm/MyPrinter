package com.myprinter.app.pdf

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import kotlin.math.max

data class JpegHeaderInfo(
    val width: Int,
    val height: Int,
    val sosDataOffset: Int
)

data class LiveScanFrame(
    val stripBitmap: Bitmap?,
    val progressFraction: Float,
    val pageAspectRatio: Float,
    val bytesReceived: Long,
    val statusMessage: String
)

/**
 * Inspects and progressively decodes incoming Baseline Sequential JPEG chunks streamed
 * from an eSCL flatbed scanner (/NextDocument) as the physical CIS carriage moves down the glass.
 */
object ProgressiveScanDecoder {

    /**
     * Walks JPEG markers (SOI -> SOF0/SOF1/SOF2 -> SOS) to determine exact full-page pixel
     * dimensions and the byte offset where entropy-coded top-to-bottom MCU scanlines begin.
     */
    fun inspectJpegHeader(bytes: ByteArray, length: Int): JpegHeaderInfo? {
        if (length < 16) return null
        if ((bytes[0].toInt() and 0xFF) != 0xFF || (bytes[1].toInt() and 0xFF) != 0xD8) {
            return null
        }

        var pos = 2
        var imgWidth = 0
        var imgHeight = 0

        while (pos + 1 < length) {
            if ((bytes[pos].toInt() and 0xFF) != 0xFF) {
                pos++
                continue
            }
            while (pos < length && (bytes[pos].toInt() and 0xFF) == 0xFF) {
                pos++
            }
            if (pos >= length) return null
            val marker = bytes[pos].toInt() and 0xFF
            pos++

            // Standalone markers without a 2-byte length field
            if (marker == 0xD8 || marker == 0xD9 || marker == 0x01 || marker in 0xD0..0xD7) {
                continue
            }
            if (pos + 1 >= length) return null
            val segLen = ((bytes[pos].toInt() and 0xFF) shl 8) or (bytes[pos + 1].toInt() and 0xFF)
            if (segLen < 2 || pos + segLen > length) return null

            if (marker == 0xC0 || marker == 0xC1 || marker == 0xC2) {
                if (pos + 6 < length) {
                    imgHeight = ((bytes[pos + 3].toInt() and 0xFF) shl 8) or (bytes[pos + 4].toInt() and 0xFF)
                    imgWidth = ((bytes[pos + 5].toInt() and 0xFF) shl 8) or (bytes[pos + 6].toInt() and 0xFF)
                }
            } else if (marker == 0xDA) {
                val sosEnd = pos + segLen
                if (imgWidth > 0 && imgHeight > 0 && sosEnd < length) {
                    return JpegHeaderInfo(
                        width = imgWidth,
                        height = imgHeight,
                        sosDataOffset = sosEnd
                    )
                }
                return null
            }

            pos += segLen
        }
        return null
    }

    /**
     * Appends a byte-stuffing-safe EOI marker (0x00, 0xFF, 0xD9) to a partial JPEG prefix so
     * libjpeg-turbo / SkJpegCodec decodes all complete MCU scanline rows received so far.
     */
    fun buildTerminatedPartialJpeg(prefix: ByteArray, length: Int): ByteArray {
        val terminated = ByteArray(length + 3)
        System.arraycopy(prefix, 0, terminated, 0, length)
        // If prefix[length - 1] happened to be 0xFF, 0x00 completes it as a stuffed literal 0xFF00
        // before the genuine 0xFF 0xD9 EOI marker.
        terminated[length] = 0x00
        terminated[length + 1] = 0xFF.toByte()
        terminated[length + 2] = 0xD9.toByte()
        return terminated
    }

    /**
     * Decodes only the genuinely scanned top portion [0 .. decodedRows) of an in-progress JPEG stream,
     * stripping undecoded bottom fill rows so the UI can reveal the scanned document smoothly top-to-bottom.
     */
    fun decodePartialPreview(
        prefixBytes: ByteArray,
        length: Int,
        previousFraction: Float,
        applyBwFilter: Boolean,
        targetPreviewWidthPx: Int = 1080,
        statusPrefix: String = "Scanning flatbed"
    ): LiveScanFrame? {
        val header = inspectJpegHeader(prefixBytes, length) ?: return null
        if (length < header.sosDataOffset + 640) {
            return LiveScanFrame(
                stripBitmap = null,
                progressFraction = max(0.02f, previousFraction),
                pageAspectRatio = (header.width.toFloat() / header.height.toFloat()).coerceIn(0.4f, 1.8f),
                bytesReceived = length.toLong(),
                statusMessage = "Starting scan..."
            )
        }

        var sample = 1
        while (header.width / (sample * 2) >= targetPreviewWidthPx) {
            sample *= 2
        }

        val opts = BitmapFactory.Options().apply {
            inSampleSize = sample
            inPreferredConfig = Bitmap.Config.ARGB_8888
            inMutable = true
        }

        // Decode directly from [0, length) with zero array copying first (AOSP SkJpegCodec supports kIncompleteInput),
        // falling back to an EOI-terminated copy only if the platform codec requires a trailing 0xFFD9 marker.
        val fullDecoded = BitmapFactory.decodeByteArray(prefixBytes, 0, length, opts)
            ?: run {
                val terminated = buildTerminatedPartialJpeg(prefixBytes, length)
                BitmapFactory.decodeByteArray(terminated, 0, terminated.size, opts)
            }
            ?: return null

        val w = fullDecoded.width
        val h = fullDecoded.height
        if (w <= 0 || h <= 2) {
            fullDecoded.recycle()
            return null
        }

        val decodedRows = findLastDecodedRow(fullDecoded)
        if (decodedRows <= 2) {
            fullDecoded.recycle()
            return LiveScanFrame(
                stripBitmap = null,
                progressFraction = max(0.03f, previousFraction),
                pageAspectRatio = (header.width.toFloat() / header.height.toFloat()).coerceIn(0.4f, 1.8f),
                bytesReceived = length.toLong(),
                statusMessage = "Scanning top margin..."
            )
        }

        val clampedFraction = max(previousFraction, (decodedRows.toFloat() / h.toFloat()).coerceIn(0.03f, 0.99f))
        val targetCropRows = (clampedFraction * h).toInt().coerceIn(1, h)

        var strip = if (targetCropRows == h) {
            fullDecoded
        } else {
            val cropped = Bitmap.createBitmap(fullDecoded, 0, 0, w, targetCropRows)
            if (cropped !== fullDecoded) fullDecoded.recycle()
            cropped
        }

        if (applyBwFilter) {
            val bw = DocumentProcessor.applyFilter(strip, ScanFilter.BW_DOCUMENT)
            if (bw !== strip) strip.recycle()
            strip = bw
        }

        val pct = (clampedFraction * 100).toInt().coerceIn(1, 99)
        return LiveScanFrame(
            stripBitmap = strip,
            progressFraction = clampedFraction,
            pageAspectRatio = (header.width.toFloat() / header.height.toFloat()).coerceIn(0.4f, 1.8f),
            bytesReceived = length.toLong(),
            statusMessage = "$statusPrefix • $pct%"
        )
    }

    /**
     * Detects where decoded JPEG MCU scanlines end by comparing upward against the undecoded
     * bottom row (h - 1) using bulk row pixel reads (`getPixels`) instead of per-pixel JNI calls.
     */
    private fun findLastDecodedRow(bmp: Bitmap): Int {
        val w = bmp.width
        val h = bmp.height
        val sampleCount = minOf(64, w)
        val stepX = (w / sampleCount).coerceAtLeast(1)

        val bottomRow = IntArray(w)
        bmp.getPixels(bottomRow, 0, w, 0, h - 1, w, 1)

        val rowBuf = IntArray(w)
        var y = h - 2
        while (y >= 0) {
            bmp.getPixels(rowBuf, 0, w, 0, y, w, 1)
            var differsFromBottomFill = false
            var i = 0
            while (i < sampleCount) {
                val x = (i * stepX).coerceAtMost(w - 1)
                if (rowBuf[x] != bottomRow[x]) {
                    differsFromBottomFill = true
                    break
                }
                i++
            }
            if (differsFromBottomFill) {
                return (y + 1).coerceAtMost(h)
            }
            y--
        }
        return 0
    }
}
