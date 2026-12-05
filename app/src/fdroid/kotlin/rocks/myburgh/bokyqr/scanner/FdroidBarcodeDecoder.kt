package rocks.myburgh.bokyqr.scanner

import android.content.Context
import android.graphics.Bitmap
import android.graphics.PointF
import androidx.camera.core.ImageProxy
import com.google.zxing.BarcodeFormat
import com.google.zxing.BinaryBitmap
import com.google.zxing.DecodeHintType
import com.google.zxing.LuminanceSource
import com.google.zxing.MultiFormatReader
import com.google.zxing.ResultPoint
import com.google.zxing.common.GlobalHistogramBinarizer
import com.google.zxing.common.HybridBinarizer

/**
 * Flavor factory for the fdroid build. ZXing only: no ML Kit, no Play Services, no Firebase, no
 * closed components at all. `/api/v1` never reaches this tree.
 */
fun createBarcodeDecoder(
    context: Context,
    onZoomSuggestion: ((Float) -> Boolean)? = null,
): BarcodeDecoder = ZxingBarcodeDecoder()

/**
 * Pure-JVM decode output used inside [ZxingBarcodeDecoder] before wrapping coordinates into
 * Android's [PointF], keeping the ZXing multi-format decode path directly testable on the JVM.
 */
internal data class RawDecodedBarcode(
    val payload: String,
    val format: CodeFormat,
    val points: List<Pair<Float, Float>>,
    val imageWidth: Int,
    val imageHeight: Int,
)

class ZxingBarcodeDecoder : BarcodeDecoder {

    /**
     * A [com.google.zxing.Reader] is stateful and `reset()` is part of its contract: it caches the
     * binarizer's bit matrix between calls. One reader per calling thread, each guarded, so the
     * analyzer executor and the gallery decode can never interleave inside one instance.
     *
     * [MultiFormatReader.setHints] pre-builds the child reader list once; calling
     * [MultiFormatReader.decodeWithState] reuses that list on every frame instead of recreating
     * every 1D/2D reader per call.
     */
    private val hints: Map<DecodeHintType, Any> = mapOf(
        DecodeHintType.POSSIBLE_FORMATS to SUPPORTED_FORMATS,
        DecodeHintType.TRY_HARDER to true,
    )

    private val frameReader = MultiFormatReader().apply { setHints(hints) }
    private val frameLock = Any()
    private var frameCounter: Int = 0
    private var frameGrayBuf = ByteArray(0)
    private var frameRotBuf = ByteArray(0)

    private val stillReader = MultiFormatReader().apply { setHints(hints) }
    private val stillLock = Any()

    override fun decodeFrame(image: ImageProxy): DecodedBarcode? {
        synchronized(frameLock) {
            val source = yuvLuminanceLocked(image) ?: return null
            // Try an inverted pass every 4th frame if normal decoding missed, so normal frames
            // stay fast while white-on-dark 1D and 2D codes decode within ~150 ms.
            val tryInverted = (frameCounter++ and 3) == 0
            // The luminance source is already upright, so its dimensions are the image size the
            // result points below are expressed in.
            return decodeRawLocked(
                source = source,
                reader = frameReader,
                tryGlobalFallback = false,
                tryInverted = tryInverted,
            )?.toDecodedBarcode()
        }
    }

    override fun decodeStill(bitmap: Bitmap): DecodedBarcode? {
        val width = bitmap.width
        val height = bitmap.height
        if (width <= 0 || height <= 0) return null
        val source = runCatching {
            val pixels = IntArray(width * height)
            bitmap.getPixels(pixels, 0, width, 0, 0, width, height)
            GrayLuminanceSource(argbToLuminance(pixels), width, height)
        }.getOrNull() ?: return null
        synchronized(stillLock) {
            return decodeRawLocked(
                source = source,
                reader = stillReader,
                tryGlobalFallback = true,
                tryInverted = true,
            )?.toDecodedBarcode()
        }
    }

    /** Pure-JVM entry point for decoding an upright grayscale buffer in unit tests. */
    internal fun decodeGray(gray: ByteArray, width: Int, height: Int): RawDecodedBarcode? {
        if (width <= 0 || height <= 0 || gray.size < width * height) return null
        synchronized(stillLock) {
            return decodeRawLocked(
                source = GrayLuminanceSource(gray, width, height),
                reader = stillReader,
                tryGlobalFallback = true,
                tryInverted = true,
            )
        }
    }

    private fun decodeRawLocked(
        source: LuminanceSource,
        reader: MultiFormatReader,
        tryGlobalFallback: Boolean,
        tryInverted: Boolean,
    ): RawDecodedBarcode? {
        val result = tryDecode(BinaryBitmap(HybridBinarizer(source)), reader)
            ?: (if (tryGlobalFallback) tryDecode(BinaryBitmap(GlobalHistogramBinarizer(source)), reader) else null)
            ?: (if (tryInverted) tryDecode(BinaryBitmap(HybridBinarizer(source.invert())), reader) else null)
            ?: (if (tryInverted && tryGlobalFallback) {
                tryDecode(BinaryBitmap(GlobalHistogramBinarizer(source.invert())), reader)
            } else {
                null
            })
            ?: return null
        val format = mapZxingFormat(result.barcodeFormat)
        return RawDecodedBarcode(
            payload = result.text,
            format = format,
            points = normalizeResultPoints(result.resultPoints, format),
            imageWidth = source.width,
            imageHeight = source.height,
        )
    }

    private fun tryDecode(bitmap: BinaryBitmap, reader: MultiFormatReader): com.google.zxing.Result? = try {
        reader.decodeWithState(bitmap)
    } catch (_: Exception) {
        null
    } finally {
        // Required by the Reader contract and cheap; without it a failed decode leaves a
        // stale bit matrix behind that the next attempt decodes against.
        runCatching { reader.reset() }
    }

    private fun RawDecodedBarcode.toDecodedBarcode(): DecodedBarcode = DecodedBarcode(
        payload = payload,
        format = format,
        corners = points.map { (x, y) -> PointF(x, y) },
        imageWidth = imageWidth,
        imageHeight = imageHeight,
    )

    /**
     * Copies the Y plane into reusable scratch buffers and rotates it upright for the decoder.
     * Must be called while holding [frameLock] because [frameGrayBuf] and [frameRotBuf] are shared.
     *
     * Returns null for any frame this cannot walk safely. `rowStride` and `pixelStride` come from
     * the device's camera HAL and are not guaranteed to describe the buffer as tightly as this
     * loop assumes, and the plane's `limit()` is not guaranteed to cover `height * rowStride`, so
     * every read is bounded rather than trusted. A short or oddly strided plane is "no code in
     * this frame", which is exactly what an undecodable frame already means.
     */
    private fun yuvLuminanceLocked(image: ImageProxy): LuminanceSource? = runCatching {
        val plane = image.planes[0]
        val buffer = plane.buffer
        val rowStride = plane.rowStride
        val pixelStride = plane.pixelStride
        val width = image.width
        val height = image.height
        if (width <= 0 || height <= 0 || rowStride <= 0 || pixelStride <= 0) return null
        val size = width * height
        if (frameGrayBuf.size != size) {
            frameGrayBuf = ByteArray(size)
        }
        val gray = frameGrayBuf
        val limit = buffer.limit()
        if (pixelStride == 1) {
            if (rowStride == width) {
                if (limit < size) return null
                buffer.duplicate().apply { position(0) }.get(gray, 0, size)
            } else {
                val neededEnd = (height - 1).toLong() * rowStride + width
                if (neededEnd < 0 || neededEnd > limit) return null
                val dup = buffer.duplicate()
                for (y in 0 until height) {
                    dup.position(y * rowStride)
                    dup.get(gray, y * width, width)
                }
            }
        } else {
            var index = 0
            for (y in 0 until height) {
                var offset = y.toLong() * rowStride
                for (x in 0 until width) {
                    if (offset < 0 || offset >= limit) return null
                    gray[index++] = buffer.get(offset.toInt())
                    offset += pixelStride
                }
            }
        }
        val degrees = image.imageInfo.rotationDegrees
        if (degrees == 90 || degrees == 180 || degrees == 270) {
            if (frameRotBuf.size != size) {
                frameRotBuf = ByteArray(size)
            }
            val rotated = rotateGrayInto(gray, frameRotBuf, width, height, degrees)
            GrayLuminanceSource(rotated.data, rotated.width, rotated.height)
        } else {
            GrayLuminanceSource(gray, width, height)
        }
    }.getOrNull()

    override fun close() = Unit

    companion object {
        /**
         * All standard 1D and 2D symbologies, matching the set enabled in the play flavor's ML Kit
         * scanner so both flavors recognize the same codes.
         */
        internal val SUPPORTED_FORMATS: List<BarcodeFormat> = listOf(
            BarcodeFormat.QR_CODE,
            BarcodeFormat.AZTEC,
            BarcodeFormat.DATA_MATRIX,
            BarcodeFormat.PDF_417,
            BarcodeFormat.CODE_128,
            BarcodeFormat.CODE_39,
            BarcodeFormat.CODE_93,
            BarcodeFormat.CODABAR,
            BarcodeFormat.EAN_13,
            BarcodeFormat.EAN_8,
            BarcodeFormat.ITF,
            BarcodeFormat.UPC_A,
            BarcodeFormat.UPC_E,
        )
    }
}

internal fun mapZxingFormat(format: BarcodeFormat?): CodeFormat = when (format) {
    BarcodeFormat.QR_CODE -> CodeFormat.QR_CODE
    BarcodeFormat.AZTEC -> CodeFormat.AZTEC
    BarcodeFormat.DATA_MATRIX -> CodeFormat.DATA_MATRIX
    BarcodeFormat.PDF_417 -> CodeFormat.PDF_417
    BarcodeFormat.CODE_128 -> CodeFormat.CODE_128
    BarcodeFormat.CODE_39 -> CodeFormat.CODE_39
    BarcodeFormat.CODE_93 -> CodeFormat.CODE_93
    BarcodeFormat.CODABAR -> CodeFormat.CODABAR
    BarcodeFormat.EAN_13 -> CodeFormat.EAN_13
    BarcodeFormat.EAN_8 -> CodeFormat.EAN_8
    BarcodeFormat.ITF -> CodeFormat.ITF
    BarcodeFormat.UPC_A -> CodeFormat.UPC_A
    BarcodeFormat.UPC_E -> CodeFormat.UPC_E
    else -> CodeFormat.UNKNOWN
}

/**
 * Converts ZXing's `ResultPoint[]` into overlay coordinates.
 *
 * Some ZXing readers (notably `PDF417Reader`) can return arrays containing `null` elements, and
 * report codeword column corners in non-cyclic order (`[TL, BL, TR, BR, ...]`). Filtering nulls
 * avoids losing a valid decode to an NPE, and boxing PDF417 or 5+-point results into clockwise
 * rectangle corners keeps the tracking overlay from drawing a self-intersecting bowtie.
 */
internal fun normalizeResultPoints(
    rawPoints: Array<ResultPoint?>?,
    format: CodeFormat,
): List<Pair<Float, Float>> {
    val points = rawPoints?.mapNotNull { it?.let { p -> p.x to p.y } }.orEmpty()
    if (points.size >= 3 && (format == CodeFormat.PDF_417 || points.size > 4)) {
        val minX = points.minOf { it.first }
        val maxX = points.maxOf { it.first }
        val minY = points.minOf { it.second }
        val maxY = points.maxOf { it.second }
        return listOf(
            minX to minY,
            maxX to minY,
            maxX to maxY,
            minX to maxY,
        )
    }
    return points
}

/**
 * Converts ARGB pixels into 8-bit grayscale luminance, compositing any transparent pixels over
 * white so transparent-background barcode PNGs do not collapse to solid black.
 */
internal fun argbToLuminance(pixels: IntArray): ByteArray {
    val out = ByteArray(pixels.size)
    for (i in pixels.indices) {
        val pixel = pixels[i]
        val a = (pixel ushr 24) and 0xFF
        val r = (pixel shr 16) and 0xFF
        val g = (pixel shr 8) and 0xFF
        val b = pixel and 0xFF
        val lum = if (a == 0xFF) {
            (r + (g shl 1) + b) shr 2
        } else {
            val invA = 255 - a
            val cr = (r * a + 255 * invA) / 255
            val cg = (g * a + 255 * invA) / 255
            val cb = (b * a + 255 * invA) / 255
            (cr + (cg shl 1) + cb) shr 2
        }
        out[i] = lum.toByte()
    }
    return out
}

/**
 * Tightly packed 8-bit grayscale [LuminanceSource] that supports 90° counter-clockwise rotation.
 *
 * Neither ZXing's `PlanarYUVLuminanceSource` nor its `RGBLuminanceSource` reports
 * `isRotateSupported() == true`, which prevents `OneDReader` from trying a 90° fallback pass when
 * a 1D barcode is held vertically. Supporting rotation here lets both live camera frames and
 * gallery images decode horizontal and vertical 1D barcodes while ZXing transforms the resulting
 * `ResultPoint`s back into upright image coordinates automatically.
 */
internal class GrayLuminanceSource(
    private val data: ByteArray,
    width: Int,
    height: Int,
) : LuminanceSource(width, height) {

    override fun getRow(y: Int, row: ByteArray?): ByteArray {
        require(y in 0 until height) { "Row $y outside 0 until $height" }
        val target = if (row == null || row.size < width) ByteArray(width) else row
        System.arraycopy(data, y * width, target, 0, width)
        return target
    }

    override fun getMatrix(): ByteArray = data

    override fun isRotateSupported(): Boolean = true

    override fun rotateCounterClockwise(): LuminanceSource {
        val rotated = rotateGray(data, width, height, 270)
        return GrayLuminanceSource(rotated.data, rotated.width, rotated.height)
    }
}

internal class GrayImage(val data: ByteArray, val width: Int, val height: Int)

internal fun rotateGray(src: ByteArray, width: Int, height: Int, degrees: Int): GrayImage = when (degrees) {
    90, 180, 270 -> rotateGrayInto(src, ByteArray(src.size), width, height, degrees)
    else -> GrayImage(src, width, height)
}

internal fun rotateGrayInto(
    src: ByteArray,
    dst: ByteArray,
    width: Int,
    height: Int,
    degrees: Int,
): GrayImage = when (degrees) {
    90 -> {
        for (u in 0 until height) {
            for (v in 0 until width) {
                dst[v * height + u] = src[(height - 1 - u) * width + v]
            }
        }
        GrayImage(dst, height, width)
    }
    180 -> {
        for (y in 0 until height) {
            for (x in 0 until width) {
                dst[y * width + x] = src[(height - 1 - y) * width + (width - 1 - x)]
            }
        }
        GrayImage(dst, width, height)
    }
    270 -> {
        for (u in 0 until height) {
            for (v in 0 until width) {
                dst[v * height + u] = src[u * width + (width - 1 - v)]
            }
        }
        GrayImage(dst, height, width)
    }
    else -> GrayImage(src, width, height)
}
