package app.vetroff.client

import android.content.ContentResolver
import android.graphics.ImageDecoder
import android.net.Uri
import com.google.zxing.BinaryBitmap
import com.google.zxing.DecodeHintType
import com.google.zxing.LuminanceSource
import com.google.zxing.RGBLuminanceSource
import com.google.zxing.ReaderException
import com.google.zxing.common.HybridBinarizer
import com.google.zxing.qrcode.QRCodeReader
import java.io.ByteArrayOutputStream
import java.io.IOException
import kotlin.math.max

internal object ProfileDocument {
    private const val MAX_BYTES = 1024 * 1024
    private const val MAX_EDGE = 1600

    fun read(resolver: ContentResolver, uri: Uri): String {
        if (resolver.getType(uri)?.startsWith("image/") == true) {
            val image = ImageDecoder.decodeBitmap(ImageDecoder.createSource(resolver, uri)) { decoder, info, _ ->
                decoder.allocator = ImageDecoder.ALLOCATOR_SOFTWARE
                decoder.setTargetSampleSize(max(1, (max(info.size.width, info.size.height) + MAX_EDGE - 1) / MAX_EDGE))
            }
            try {
                val pixels = IntArray(image.width * image.height)
                image.getPixels(pixels, 0, image.width, 0, 0, image.width, image.height)
                return decodeQr(RGBLuminanceSource(image.width, image.height, pixels))
                    ?: throw IOException("QR code not found")
            } finally {
                image.recycle()
            }
        }
        return readText(resolver, uri, MAX_BYTES)
    }

    fun readText(resolver: ContentResolver, uri: Uri, maxBytes: Int): String =
        resolver.openInputStream(uri)?.use { input ->
            val output = ByteArrayOutputStream()
            val buffer = ByteArray(8192)
            while (true) {
                val count = input.read(buffer)
                if (count < 0) break
                if (output.size() + count > maxBytes) throw IOException("Profile document too large")
                output.write(buffer, 0, count)
            }
            output.toByteArray().toString(Charsets.UTF_8)
        } ?: throw IOException("Could not read profile document")

    fun decodeQr(source: LuminanceSource): String? =
        decode(source) ?: decode(source.invert())

    private fun decode(source: LuminanceSource): String? = try {
        QRCodeReader().decode(BinaryBitmap(HybridBinarizer(source)), mapOf(DecodeHintType.TRY_HARDER to true)).text
    } catch (_: ReaderException) {
        null
    }
}
