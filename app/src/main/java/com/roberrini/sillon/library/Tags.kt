package com.roberrini.sillon.library

import android.content.Context
import android.net.Uri
import com.kyant.taglib.Picture
import com.kyant.taglib.TagLib
import java.io.File

/** Writes a song's details into its own file, so they survive a reinstall and show in other apps. */
object Tags {
    /** Everyone who is credited, and whose album it is. Android only keeps the last name of a FLAC file. */
    fun names(context: Context, uri: Uri): Pair<String?, String?> = runCatching {
        val map = context.contentResolver.openFileDescriptor(uri, "r")?.use { TagLib.getMetadata(it.dup().detachFd(), readPictures = false)?.propertyMap }
        fun joined(key: String) = map?.get(key)?.map(String::trim)?.filter { it.isNotEmpty() }?.distinct()?.takeIf { it.isNotEmpty() }
            ?.let { if (it.size == 1) it[0] else it.dropLast(1).joinToString(", ") + " & " + it.last() }
        joined("ARTIST") to joined("ALBUMARTIST")
    }.getOrDefault(null to null)

    /** Throws SecurityException when the file belongs to another app and the user hasn't agreed yet. */
    fun write(context: Context, uri: Uri, title: String, artist: String, album: String?, coverPath: String?, number: Int? = null): Boolean {
        val pfd = context.contentResolver.openFileDescriptor(uri, "rw") ?: return false
        return pfd.use {
            // TagLib closes each descriptor it is given, so every call gets its own copy.
            val map = TagLib.getMetadata(it.dup().detachFd(), readPictures = false)?.propertyMap ?: HashMap()
            map["TITLE"] = arrayOf(title)
            map["ARTIST"] = arrayOf(artist)
            if (album != null) map["ALBUM"] = arrayOf(album) else map.remove("ALBUM")
            if (number != null) map["TRACKNUMBER"] = arrayOf("$number")
            val ok = TagLib.savePropertyMap(it.dup().detachFd(), map)
            val cover = coverPath?.let(::File)?.takeIf { f -> f.exists() }
            if (cover != null) {
                TagLib.savePictures(it.dup().detachFd(), arrayOf(Picture(cover.readBytes(), "", "Front Cover", "image/jpeg")))
            }
            ok
        }
    }
}
