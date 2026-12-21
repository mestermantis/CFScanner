package ir.filternet.cfscanner.repository

import android.content.ContentValues
import android.content.Context
import android.os.Build
import android.os.Environment
import android.provider.MediaStore
import java.io.File

object FoundIpStore {
    private const val FILE_NAME = "found_ips.txt"
    private const val DIRECTORY_NAME = "CFScanner"

    @Synchronized
    fun append(context: Context, ip: String) {
        if (ip.isBlank()) return

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            appendToPublicDownloads(context, ip)
        } else {
            appendToAppDownloads(context, ip)
        }
    }

    private fun appendToPublicDownloads(context: Context, ip: String) {
        val resolver = context.contentResolver
        val relativePath = "${Environment.DIRECTORY_DOWNLOADS}/$DIRECTORY_NAME/"
        val collection = MediaStore.Downloads.getContentUri(MediaStore.VOLUME_EXTERNAL_PRIMARY)
        val projection = arrayOf(MediaStore.MediaColumns._ID)
        val selection = "${MediaStore.MediaColumns.DISPLAY_NAME}=? AND ${MediaStore.MediaColumns.RELATIVE_PATH}=?"
        val args = arrayOf(FILE_NAME, relativePath)

        var fileUri = resolver.query(collection, projection, selection, args, null)?.use { cursor ->
            if (cursor.moveToFirst()) {
                android.content.ContentUris.withAppendedId(collection, cursor.getLong(0))
            } else {
                null
            }
        }

        if (fileUri == null) {
            val values = ContentValues().apply {
                put(MediaStore.MediaColumns.DISPLAY_NAME, FILE_NAME)
                put(MediaStore.MediaColumns.MIME_TYPE, "text/plain")
                put(MediaStore.MediaColumns.RELATIVE_PATH, relativePath)
            }
            fileUri = resolver.insert(collection, values) ?: return
        }

        val existing = resolver.openInputStream(fileUri)?.bufferedReader()?.use { it.readLines().toHashSet() }
            ?: hashSetOf()
        if (existing.add(ip)) {
            resolver.openOutputStream(fileUri, "wa")?.bufferedWriter()?.use {
                it.append(ip).append('\n')
            }
        }
    }

    private fun appendToAppDownloads(context: Context, ip: String) {
        val directory = File(context.getExternalFilesDir(Environment.DIRECTORY_DOWNLOADS), DIRECTORY_NAME)
        if (!directory.exists() && !directory.mkdirs()) return

        val file = File(directory, FILE_NAME)
        val existing = if (file.exists()) file.readLines().toHashSet() else hashSetOf()
        if (existing.add(ip)) {
            file.appendText("$ip\n")
        }
    }
}
