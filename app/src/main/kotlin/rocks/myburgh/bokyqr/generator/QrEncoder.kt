package rocks.myburgh.bokyqr.generator

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Color
import android.net.Uri
import androidx.core.content.FileProvider
import com.google.zxing.BarcodeFormat
import com.google.zxing.EncodeHintType
import com.google.zxing.qrcode.QRCodeWriter
import com.google.zxing.qrcode.decoder.ErrorCorrectionLevel
import java.io.File
import java.io.FileOutputStream

/**
 * Pure offline QR code bitmap encoder and `FileProvider` cache writer.
 *
 * Uses ZXing's `QRCodeWriter` (available in `main` on both `fdroid` and `play` flavors) and never
 * touches the network.
 */
object QrEncoder {

    private const val SHARE_DIR = "shared_qr"
    private const val SHARE_FILE = "bokyqr_code.png"

    fun encodeQrBitmap(content: String, sizePx: Int = 768): Bitmap? {
        if (content.isBlank() || sizePx <= 0) return null
        return runCatching {
            val hints = mapOf(
                EncodeHintType.CHARACTER_SET to "UTF-8",
                EncodeHintType.MARGIN to 2,
                EncodeHintType.ERROR_CORRECTION to ErrorCorrectionLevel.M,
            )
            val matrix = QRCodeWriter().encode(content, BarcodeFormat.QR_CODE, sizePx, sizePx, hints)
            val width = matrix.width
            val height = matrix.height
            val pixels = IntArray(width * height)
            for (y in 0 until height) {
                val offset = y * width
                for (x in 0 until width) {
                    pixels[offset + x] = if (matrix[x, y]) Color.BLACK else Color.WHITE
                }
            }
            Bitmap.createBitmap(pixels, width, height, Bitmap.Config.RGB_565)
        }.getOrNull()
    }

    fun writeSharePng(context: Context, bitmap: Bitmap): Uri? = runCatching {
        val dir = File(context.cacheDir, SHARE_DIR).apply { mkdirs() }
        val file = File(dir, SHARE_FILE)
        FileOutputStream(file).use { out ->
            check(bitmap.compress(Bitmap.CompressFormat.PNG, 100, out))
        }
        FileProvider.getUriForFile(context, "${context.packageName}.fileprovider", file)
    }.getOrNull()

    fun clearSharedCache(context: Context) {
        runCatching {
            File(context.cacheDir, SHARE_DIR).deleteRecursively()
        }
    }
}
