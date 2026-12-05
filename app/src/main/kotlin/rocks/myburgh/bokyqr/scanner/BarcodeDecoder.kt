package rocks.myburgh.bokyqr.scanner

import android.graphics.Bitmap
import android.graphics.PointF
import androidx.camera.core.ImageProxy

/**
 * Display-only label for the symbology a scanner decoded.
 *
 * Like [DecodedBarcode.corners], this is purely informational metadata for the result sheet:
 * everything that happens after a decode is still decided solely by `:core.PayloadPolicy`, never
 * by the decoder or the barcode format.
 */
enum class CodeFormat(val label: String) {
    QR_CODE("QR code"),
    AZTEC("Aztec"),
    DATA_MATRIX("Data Matrix"),
    PDF_417("PDF417"),
    CODE_128("Code 128"),
    CODE_39("Code 39"),
    CODE_93("Code 93"),
    CODABAR("Codabar"),
    EAN_13("EAN-13"),
    EAN_8("EAN-8"),
    ITF("ITF"),
    UPC_A("UPC-A"),
    UPC_E("UPC-E"),
    UNKNOWN("Barcode"),
}

/**
 * A decoded QR or barcode payload together with its symbology and the geometry it was found at.
 *
 * [corners] and the image size exist for one reason only: drawing a tracking overlay on the
 * camera preview. [format] exists only to label what was scanned on the result sheet. None of
 * these are persisted, and none of them grant any launch capability.
 *
 * The payload is still just "the text that was in the code": everything that happens after a
 * decode is decided by `:core.PayloadPolicy`, never by the decoder.
 */
data class DecodedBarcode(
    val payload: String,
    val format: CodeFormat = CodeFormat.UNKNOWN,
    val corners: List<PointF>,
    val imageWidth: Int,
    val imageHeight: Int,
)

/**
 * The barcode decoding seam.
 *
 * This interface lives in `main`; a real implementation is provided once per product flavor:
 *
 *  * `src/play`  — bundled ML Kit (`com.google.mlkit:barcode-scanning`).
 *  * `src/fdroid` — ZXing (`com.google.zxing:core`) only, no ML Kit, no Play Services, no Firebase.
 *
 * Both implementations decode QR codes as well as standard 1D and 2D barcodes (Aztec, Data Matrix,
 * PDF417, EAN-13, EAN-8, UPC-A, UPC-E, Code 128, Code 39, Code 93, Codabar, ITF). The scanner
 * still hands the rest of the app nothing actionable beyond the raw payload text, because
 * everything that happens next is decided by `:core.PayloadPolicy`, never by the decoder.
 */
interface BarcodeDecoder {

    /**
     * Decodes the first QR code or barcode in a live camera frame, or null when the frame holds no
     * code. Runs on the single background analyzer executor, never on the main thread.
     * Implementations block until they have an answer but must never touch the network. Corner
     * points are in the coordinate space of the upright image [imageWidth] x [imageHeight]
     * describe.
     */
    fun decodeFrame(image: ImageProxy): DecodedBarcode?

    /** Decodes the first QR code or barcode in a still image from the gallery, or null. */
    fun decodeStill(bitmap: Bitmap): DecodedBarcode?

    /** Enables or suppresses hardware auto-zoom suggestions when supported by the flavor decoder. */
    fun setAutoZoomEnabled(enabled: Boolean) {}

    /** Releases native resources. Safe to call once. */
    fun close()
}
