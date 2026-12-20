package dev.jtrack.app.data

import android.graphics.Bitmap
import android.util.Base64
import java.io.ByteArrayOutputStream

private const val JPEG_QUALITY = 80

/** The picture as a JPEG data URL, the form the history file keeps a round's still in. */
fun stillUrl(picture: Bitmap): String {
    val bytes = ByteArrayOutputStream().also { picture.compress(Bitmap.CompressFormat.JPEG, JPEG_QUALITY, it) }
    return "data:image/jpeg;base64," + Base64.encodeToString(bytes.toByteArray(), Base64.NO_WRAP)
}
