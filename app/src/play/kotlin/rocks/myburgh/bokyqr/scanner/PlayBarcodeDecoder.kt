package rocks.myburgh.bokyqr.scanner

import android.content.Context
import android.graphics.Bitmap
import android.graphics.PointF
import androidx.camera.core.ImageProxy
import com.google.android.gms.tasks.Tasks
import com.google.mlkit.vision.barcode.BarcodeScanner
import com.google.mlkit.vision.barcode.BarcodeScannerOptions
import com.google.mlkit.vision.barcode.BarcodeScanning
import com.google.mlkit.vision.barcode.ZoomSuggestionOptions
import com.google.mlkit.vision.barcode.common.Barcode
import com.google.mlkit.vision.common.InputImage
import java.util.concurrent.TimeUnit
import kotlin.math.hypot

/**
 * Flavor factory. The play flavor bundles ML Kit's on-device barcode model, so it works with no
 * Play Services installed and with no network access.
 *
 * It does still carry one Google runtime dependency: `play-services-tasks`, for
 * `com.google.android.gms.tasks.Tasks.await` below. That library is the Task API only, not the
 * Play Services runtime. Firebase and the ClearCut transport (datatransport) are forbidden on
 * this flavor, are excluded in app/build.gradle.kts, and are enforced by verifyPlayClasspath.
 *
 * Defined once per flavor on purpose: `main` refers to `createBarcodeDecoder` and each flavor
 * supplies exactly one.
 */
fun createBarcodeDecoder(
    context: Context,
    onZoomSuggestion: ((Float) -> Boolean)? = null,
): BarcodeDecoder = MlKitBarcodeDecoder(onZoomSuggestion)

class MlKitBarcodeDecoder(
    private val onZoomSuggestion: ((Float) -> Boolean)? = null,
) : BarcodeDecoder {

    @Volatile
    private var autoZoomEnabled: Boolean = true

    @Volatile
    private var closed: Boolean = false

    private val stillLock = Any()

    private val frameScanner: BarcodeScanner = BarcodeScanning.getClient(
        BarcodeScannerOptions.Builder()
            .setBarcodeFormats(Barcode.FORMAT_ALL_FORMATS)
            .apply {
                if (onZoomSuggestion != null) {
                    setZoomSuggestionOptions(
                        ZoomSuggestionOptions.Builder { suggestedRatio ->
                            if (!autoZoomEnabled) {
                                false
                            } else {
                                onZoomSuggestion.invoke(suggestedRatio)
                            }
                        }
                            .setMaxSupportedZoomRatio(5.0f)
                            .build(),
                    )
                }
            }
            .build(),
    )

    private val stillScanner: BarcodeScanner = BarcodeScanning.getClient(
        BarcodeScannerOptions.Builder()
            .setBarcodeFormats(Barcode.FORMAT_ALL_FORMATS)
            .build(),
    )

    override fun setAutoZoomEnabled(enabled: Boolean) {
        autoZoomEnabled = enabled
    }

    override fun decodeFrame(image: ImageProxy): DecodedBarcode? {
        if (closed) return null
        val mediaImage = image.image ?: return null
        val rotation = image.imageInfo.rotationDegrees
        // ML Kit reports barcode coordinates in the coordinate space of the input image as it is
        // meant to be displayed, i.e. after this rotation is applied. For a 90/270 frame that is
        // the upright image, whose width and height are the ImageProxy's the other way round.
        val rotated = rotation == 90 || rotation == 270
        val width = if (rotated) image.height else image.width
        val height = if (rotated) image.width else image.height
        return run(frameScanner, InputImage.fromMediaImage(mediaImage, rotation), width, height, 5)
    }

    override fun decodeStill(bitmap: Bitmap): DecodedBarcode? = synchronized(stillLock) {
        if (closed) return null
        run(stillScanner, InputImage.fromBitmap(bitmap, 0), bitmap.width, bitmap.height, 10)
    }

    private fun run(
        scanner: BarcodeScanner,
        input: InputImage,
        imageWidth: Int,
        imageHeight: Int,
        timeoutSeconds: Long,
    ): DecodedBarcode? {
        return try {
            val task = scanner.process(input)
            Tasks.await(task, timeoutSeconds, TimeUnit.SECONDS)
            val candidates = task.result?.filter { it.rawValue != null }.orEmpty()
            if (candidates.isEmpty()) return null
            val chosenIndex = selectClosestToCenterIndex(
                centers = candidates.map { candidate ->
                    candidate.boundingBox?.let { box ->
                        box.exactCenterX() to box.exactCenterY()
                    }
                },
                imageWidth = imageWidth,
                imageHeight = imageHeight,
            )
            val barcode = candidates.getOrNull(chosenIndex) ?: return null
            val payload = barcode.rawValue ?: return null
            DecodedBarcode(
                payload = payload,
                format = mapMlKitFormat(barcode.format),
                corners = barcode.corners(),
                imageWidth = imageWidth,
                imageHeight = imageHeight,
            )
        } catch (_: Exception) {
            // Any decode failure is simply "no code in this frame"; frames keep coming.
            null
        }
    }

    /**
     * The code's corners as [PointF], or its bounding box when ML Kit did not report corner
     * points. An empty list is "decoded but no geometry", which the overlay treats as "keep
     * searching" rather than drawing a shape at the origin.
     */
    private fun Barcode.corners(): List<PointF> {
        val points = cornerPoints
        if (points != null && points.isNotEmpty()) {
            return points.map { PointF(it.x.toFloat(), it.y.toFloat()) }
        }
        val box = boundingBox ?: return emptyList()
        return listOf(
            PointF(box.left.toFloat(), box.top.toFloat()),
            PointF(box.right.toFloat(), box.top.toFloat()),
            PointF(box.right.toFloat(), box.bottom.toFloat()),
            PointF(box.left.toFloat(), box.bottom.toFloat()),
        )
    }

    override fun close() {
        closed = true
        runCatching { frameScanner.close() }
        synchronized(stillLock) {
            runCatching { stillScanner.close() }
        }
    }
}

internal fun selectClosestToCenterIndex(
    centers: List<Pair<Float, Float>?>,
    imageWidth: Int,
    imageHeight: Int,
): Int {
    if (centers.isEmpty()) return -1
    val cx = imageWidth / 2f
    val cy = imageHeight / 2f
    var bestIndex = 0
    var bestDistance = Float.POSITIVE_INFINITY
    centers.forEachIndexed { index, center ->
        if (center != null) {
            val distance = hypot(center.first - cx, center.second - cy)
            if (distance < bestDistance) {
                bestDistance = distance
                bestIndex = index
            }
        }
    }
    return bestIndex
}

internal fun mapMlKitFormat(format: Int): CodeFormat = when (format) {
    Barcode.FORMAT_QR_CODE -> CodeFormat.QR_CODE
    Barcode.FORMAT_AZTEC -> CodeFormat.AZTEC
    Barcode.FORMAT_DATA_MATRIX -> CodeFormat.DATA_MATRIX
    Barcode.FORMAT_PDF417 -> CodeFormat.PDF_417
    Barcode.FORMAT_CODE_128 -> CodeFormat.CODE_128
    Barcode.FORMAT_CODE_39 -> CodeFormat.CODE_39
    Barcode.FORMAT_CODE_93 -> CodeFormat.CODE_93
    Barcode.FORMAT_CODABAR -> CodeFormat.CODABAR
    Barcode.FORMAT_EAN_13 -> CodeFormat.EAN_13
    Barcode.FORMAT_EAN_8 -> CodeFormat.EAN_8
    Barcode.FORMAT_ITF -> CodeFormat.ITF
    Barcode.FORMAT_UPC_A -> CodeFormat.UPC_A
    Barcode.FORMAT_UPC_E -> CodeFormat.UPC_E
    else -> CodeFormat.UNKNOWN
}
