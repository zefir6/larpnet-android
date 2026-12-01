package pl.larpnet.android.ui.common

import android.annotation.SuppressLint
import android.content.ContentResolver
import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.ColorSpace
import android.graphics.ImageDecoder
import android.graphics.Matrix
import android.graphics.Paint
import android.net.Uri
import android.os.Build
import androidx.annotation.RequiresApi
import androidx.core.graphics.createBitmap
import java.io.ByteArrayOutputStream

/**
 * Turns a picked photo into the file we upload: upright, at most `maxSide` px, 8-bit sRGB.
 *
 * Why sRGB: Friendica re-encodes every upload with PHP GD, which drops the embedded colour
 * profile and treats the pixels as sRGB. Phone cameras shoot Display P3 (and HDR / Ultra HDR
 * with a gain map), so raw bytes sent as-is come out of the server with wrong, dull colours.
 * Drawing the decoded image into an sRGB ARGB_8888 bitmap converts the colours first, so what
 * the server sees matches what the phone shows. Same fix as the iOS app's UploadImageEncoder
 * (1.63). The output carries no EXIF (no camera location) and needs none: it is drawn upright.
 *
 * Animated GIFs and anything that isn't an image (videos from the compose picker) are not
 * touched -- re-encoding would drop the animation / can't decode them.
 */
object UploadImageEncoder {
    const val DEFAULT_MAX_SIDE = 3072
    private const val JPEG_QUALITY = 85

    class Encoded(val bytes: ByteArray, val mimeType: String, val fileName: String, val width: Int, val height: Int)

    /** True for the types [encode] converts; the rest are uploaded as they are. */
    fun handles(mimeType: String?): Boolean =
        mimeType == null || (mimeType.startsWith("image/") && mimeType != "image/gif")

    /** Upright, sRGB, at most [maxSide] px; JPEG, or PNG when the image has transparency.
     * Null when the image can't be decoded. */
    fun encode(contentResolver: ContentResolver, uri: Uri, maxSide: Int = DEFAULT_MAX_SIDE): Encoded? {
        val bitmap = decodeSrgb(contentResolver, uri, maxSide) ?: return null
        val png = bitmap.hasAlpha()
        val out = ByteArrayOutputStream()
        bitmap.compress(if (png) Bitmap.CompressFormat.PNG else Bitmap.CompressFormat.JPEG, JPEG_QUALITY, out)
        return Encoded(
            bytes = out.toByteArray(),
            mimeType = if (png) "image/png" else "image/jpeg",
            fileName = if (png) "upload.png" else "upload.jpg",
            width = bitmap.width,
            height = bitmap.height,
        ).also { bitmap.recycle() }
    }

    /** Decoded upright, scaled so the longer side is at most [maxSide], as an sRGB ARGB_8888
     * bitmap with no gain map. Also used by the avatar crop. */
    fun decodeSrgb(contentResolver: ContentResolver, uri: Uri, maxSide: Int = DEFAULT_MAX_SIDE): Bitmap? =
        runCatching {
            val decoded = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
                decodeWithImageDecoder(contentResolver, uri, maxSide)
            } else {
                decodeWithBitmapFactory(contentResolver, uri, maxSide)
            } ?: return@runCatching null
            toSrgb(decoded)
        }.getOrNull()

    /** `ImageDecoder` applies the EXIF orientation and downsamples while decoding. */
    @RequiresApi(Build.VERSION_CODES.P)
    private fun decodeWithImageDecoder(contentResolver: ContentResolver, uri: Uri, maxSide: Int): Bitmap =
        ImageDecoder.decodeBitmap(ImageDecoder.createSource(contentResolver, uri)) { decoder, info, _ ->
            val longest = maxOf(info.size.width, info.size.height)
            if (longest > maxSide) {
                val factor = maxSide.toFloat() / longest
                decoder.setTargetSize(
                    (info.size.width * factor).toInt().coerceAtLeast(1),
                    (info.size.height * factor).toInt().coerceAtLeast(1),
                )
            }
            decoder.allocator = ImageDecoder.ALLOCATOR_SOFTWARE
        }

    /** Android 8.x: power-of-two downsampling while decoding, then the rest of the scale and the
     * EXIF orientation applied by hand (BitmapFactory ignores EXIF). The platform ExifInterface
     * reads the orientation tag fine on API 26-27, the only place this runs, so no
     * androidx.exifinterface dependency. */
    @SuppressLint("ExifInterface")
    private fun decodeWithBitmapFactory(contentResolver: ContentResolver, uri: Uri, maxSide: Int): Bitmap? {
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        contentResolver.openInputStream(uri)?.use { BitmapFactory.decodeStream(it, null, bounds) }
        if (bounds.outWidth <= 0 || bounds.outHeight <= 0) return null
        var sample = 1
        while (maxOf(bounds.outWidth, bounds.outHeight) / (sample * 2) >= maxSide) sample *= 2
        val options = BitmapFactory.Options().apply { inSampleSize = sample }
        val bitmap = contentResolver.openInputStream(uri)?.use { BitmapFactory.decodeStream(it, null, options) }
            ?: return null
        val orientation = runCatching {
            contentResolver.openInputStream(uri)?.use {
                android.media.ExifInterface(it).getAttributeInt(android.media.ExifInterface.TAG_ORIENTATION, android.media.ExifInterface.ORIENTATION_NORMAL)
            }
        }.getOrNull() ?: android.media.ExifInterface.ORIENTATION_NORMAL
        val matrix = orientationMatrix(orientation)
        val scale = minOf(1f, maxSide.toFloat() / maxOf(bitmap.width, bitmap.height))
        if (scale < 1f) matrix.postScale(scale, scale)
        if (matrix.isIdentity) return bitmap
        return Bitmap.createBitmap(bitmap, 0, 0, bitmap.width, bitmap.height, matrix, true)
            .also { if (it !== bitmap) bitmap.recycle() }
    }

    @SuppressLint("ExifInterface")
    private fun orientationMatrix(orientation: Int) = Matrix().apply {
        when (orientation) {
            android.media.ExifInterface.ORIENTATION_FLIP_HORIZONTAL -> postScale(-1f, 1f)
            android.media.ExifInterface.ORIENTATION_ROTATE_180 -> postRotate(180f)
            android.media.ExifInterface.ORIENTATION_FLIP_VERTICAL -> postScale(1f, -1f)
            android.media.ExifInterface.ORIENTATION_TRANSPOSE -> { postRotate(90f); postScale(-1f, 1f) }
            android.media.ExifInterface.ORIENTATION_ROTATE_90 -> postRotate(90f)
            android.media.ExifInterface.ORIENTATION_TRANSVERSE -> { postRotate(-90f); postScale(-1f, 1f) }
            android.media.ExifInterface.ORIENTATION_ROTATE_270 -> postRotate(-90f)
        }
    }

    /** Draws [source] into a fresh sRGB ARGB_8888 bitmap. The canvas converts from whatever colour
     * space the decoder produced (Display P3, BT.2020, extended-range F16 from HDR photos); values
     * outside sRGB are clipped, like the iOS standard-range renderer. Drawing also drops the
     * Ultra HDR gain map, which the server can't use anyway. */
    private fun toSrgb(source: Bitmap): Bitmap {
        val srgb = ColorSpace.get(ColorSpace.Named.SRGB)
        val hasGainmap = Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE && source.hasGainmap()
        if (source.config == Bitmap.Config.ARGB_8888 && source.colorSpace == srgb && !hasGainmap) return source
        val target = createBitmap(source.width, source.height, Bitmap.Config.ARGB_8888, source.hasAlpha(), srgb)
        Canvas(target).drawBitmap(source, 0f, 0f, Paint(Paint.FILTER_BITMAP_FLAG))
        source.recycle()
        return target
    }
}

class UploadFile(val bytes: ByteArray, val mimeType: String, val fileName: String)

/** What to send for a picked [uri]: photos go through [UploadImageEncoder] (sRGB, upright,
 * scaled); GIFs, videos and anything that won't decode are sent as their original bytes.
 * Null only when the file can't be read at all. Call off the main thread. */
fun readUploadFile(context: Context, uri: Uri): UploadFile? {
    val resolver = context.contentResolver
    val mimeType = resolver.getType(uri)
    if (UploadImageEncoder.handles(mimeType)) {
        UploadImageEncoder.encode(resolver, uri)?.let { return UploadFile(it.bytes, it.mimeType, it.fileName) }
    }
    val bytes = runCatching { resolver.openInputStream(uri)?.use { it.readBytes() } }.getOrNull() ?: return null
    val type = mimeType ?: "image/jpeg"
    val ext = android.webkit.MimeTypeMap.getSingleton().getExtensionFromMimeType(type) ?: "jpg"
    return UploadFile(bytes, type, "upload.$ext")
}
