package id.sky70.skyagent.util

import android.content.ContentUris
import android.content.ContentValues
import android.content.Context
import android.os.Build
import android.os.Environment
import android.provider.MediaStore
import java.io.File
import java.io.FileOutputStream

/**
 * Appends diagnostic records to Download/sky-agent-log.txt — the file
 * the user can send back for an exact reader fix. Callers must only
 * pass page/reader diagnostics — never cookies, tokens, or session
 * data.
 *
 * API 29+: MediaStore Downloads collection (append mode "wa").
 * API 26-28: legacy public Downloads dir (WRITE_EXTERNAL_STORAGE).
 */
object AppLog {
    const val FILE_NAME = "sky-agent-log.txt"

    @Synchronized
    fun append(c: Context, record: String) {
        try {
            if (Build.VERSION.SDK_INT >= 29) appendMediaStore(c, record)
            else appendLegacy(record)
        } catch (e: Exception) {
            // Logging must never break a refresh.
        }
    }

    private fun appendMediaStore(c: Context, record: String) {
        val cr = c.contentResolver
        val collection = MediaStore.Downloads.EXTERNAL_CONTENT_URI
        var uri = cr.query(
            collection, arrayOf(MediaStore.Downloads._ID),
            MediaStore.Downloads.DISPLAY_NAME + "=?", arrayOf(FILE_NAME), null
        )?.use { cur ->
            if (cur.moveToFirst()) ContentUris.withAppendedId(collection, cur.getLong(0)) else null
        }
        val out = if (uri != null) {
            cr.openOutputStream(uri, "wa")
        } else {
            val v = ContentValues().apply {
                put(MediaStore.Downloads.DISPLAY_NAME, FILE_NAME)
                put(MediaStore.Downloads.MIME_TYPE, "text/plain")
                put(MediaStore.Downloads.RELATIVE_PATH, Environment.DIRECTORY_DOWNLOADS)
            }
            uri = cr.insert(collection, v) ?: return
            cr.openOutputStream(uri)
        } ?: return
        out.use { it.write(record.toByteArray(Charsets.UTF_8)) }
    }

    @Suppress("DEPRECATION")
    private fun appendLegacy(record: String) {
        val dir = Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOWNLOADS)
        if (dir != null && !dir.exists()) dir.mkdirs()
        FileOutputStream(File(dir, FILE_NAME), true).use {
            it.write(record.toByteArray(Charsets.UTF_8))
        }
    }
}
