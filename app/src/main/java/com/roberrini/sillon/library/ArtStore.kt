package com.roberrini.sillon.library

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.net.Uri
import com.roberrini.sillon.net.Http
import java.io.ByteArrayOutputStream
import java.io.File
import java.security.MessageDigest

/** Keeps covers as files named after their content, so a whole album shares one. */
class ArtStore(private val context: Context) {
    private val dir = File(context.filesDir, "art").apply { mkdirs() }

    /** Saves [bytes] at most [MAX] pixels wide, and returns the file's path. */
    fun save(bytes: ByteArray): String? {
        val hash = MessageDigest.getInstance("SHA-1").digest(bytes).joinToString("") { "%02x".format(it) }
        val file = File(dir, "$hash.jpg")
        if (file.length() > 0) return file.path
        val jpeg = shrink(bytes) ?: return null
        file.writeBytes(jpeg)
        return file.path
    }

    fun save(uri: Uri): String? = context.contentResolver.openInputStream(uri)?.use { it.readBytes() }?.let(::save)

    /** Brings an online cover onto the phone. Anything already here is returned as it is. */
    fun keep(source: String?): String? = when {
        source == null -> null
        source.startsWith("http") -> save(Http.bytesBlocking(source))
        else -> source
    }

    private fun shrink(bytes: ByteArray): ByteArray? {
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeByteArray(bytes, 0, bytes.size, bounds)
        if (bounds.outWidth <= 0) return null
        var sample = 1
        while (maxOf(bounds.outWidth, bounds.outHeight) / (sample * 2) >= MAX) sample *= 2
        val bitmap = BitmapFactory.decodeByteArray(bytes, 0, bytes.size, BitmapFactory.Options().apply { inSampleSize = sample }) ?: return null
        val scale = MAX.toFloat() / maxOf(bitmap.width, bitmap.height)
        val fitted = if (scale < 1f) {
            Bitmap.createScaledBitmap(bitmap, (bitmap.width * scale).toInt(), (bitmap.height * scale).toInt(), true)
        } else {
            bitmap
        }
        return ByteArrayOutputStream().also { fitted.compress(Bitmap.CompressFormat.JPEG, 90, it) }.toByteArray()
    }

    private companion object {
        const val MAX = 1000
    }
}
