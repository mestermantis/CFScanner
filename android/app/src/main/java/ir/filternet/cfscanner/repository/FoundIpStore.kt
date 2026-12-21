package ir.filternet.cfscanner.repository

import android.content.ContentValues
import android.content.Context
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.provider.MediaStore
import timber.log.Timber
import java.io.File
import java.io.IOException

object FoundIpStore {
    private const val FILE_NAME = "found_ips.txt"
    private const val DIRECTORY_NAME = "CFScanner"

    @Synchronized
    fun append(context: Context, ip: String) {
        val cleanIp = ip.trim()
        if (cleanIp.isEmpty()) return

        try {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                appendToPublicDownloads(context, cleanIp)
            } else {
                appendToAppDownloads(context, cleanIp)
            }
            Timber.i("FoundIpStore: saved $cleanIp")
        } catch (error: Exception) {
            Timber.e(error, "FoundIpStore: could not save $cleanIp")
            throw error
        }
    }

    private fun appendToPublicDownloads(context: Context, ip: String) {
        val resolver = context.contentResolver
        val relativePath = "${Environment.DIRECTORY_DOWNLOADS}/$DIRECTORY_NAME/"
        val collection = MediaStore.Downloads.getContentUri(MediaStore.VOLUME_EXTERNAL_PRIMARY)
        val projection = arrayOf(MediaStore.MediaColumns._ID)
        val selection = "${MediaStore.MediaColumns.DISPLAY_NAME}=? AND ${MediaStore.MediaColumns.RELATIVE_PATH}=?"
        val selectionArgs = arrayOf(FILE_NAME, relativePath)

        val cursor = resolver.query(
            collection,
            projection,
            selection,
            selectionArgs,
            null
        ) ?: throw IOException("MediaStore query failed for $relativePath$FILE_NAME")

        val existingUri: Uri? = cursor.use {
            if (it.moveToFirst()) {
                android.content.ContentUris.withAppendedId(
                    collection,
                    it.getLong(it.getColumnIndexOrThrow(MediaStore.MediaColumns._ID))
                )
            } else {
                null
            }
        }

        var fileUri = existingUri
        var isNewFile = false

        if (fileUri == null) {
            val values = ContentValues().apply {
                put(MediaStore.MediaColumns.DISPLAY_NAME, FILE_NAME)
                put(MediaStore.MediaColumns.MIME_TYPE, "text/plain")
                put(MediaStore.MediaColumns.RELATIVE_PATH, relativePath)
                put(MediaStore.MediaColumns.IS_PENDING, 1)
            }
            fileUri = resolver.insert(collection, values)
                ?: throw IOException("MediaStore could not create $relativePath$FILE_NAME")
            isNewFile = true
        }

        val targetUri = fileUri ?: throw IOException("MediaStore returned no file URI")
        try {
            val lines = if (isNewFile) {
                LinkedHashSet<String>()
            } else {
                resolver.openInputStream(targetUri)?.bufferedReader()?.use { reader ->
                    reader.readLines().filter { it.isNotBlank() }.toCollection(LinkedHashSet())
                } ?: throw IOException("MediaStore could not read existing file: $targetUri")
            }

            if (lines.add(ip)) {
                resolver.openOutputStream(targetUri, "wt")?.bufferedWriter()?.use { writer ->
                    lines.forEach { line ->
                        writer.append(line).append('\n')
                    }
                } ?: throw IOException("MediaStore could not open output stream for $targetUri")
            }

            val publishValues = ContentValues().apply {
                put(MediaStore.MediaColumns.IS_PENDING, 0)
            }
            if (resolver.update(targetUri, publishValues, null, null) <= 0) {
                throw IOException("MediaStore could not publish file: $targetUri")
            }
        } catch (error: Exception) {
            if (isNewFile) {
                try {
                    resolver.delete(targetUri, null, null)
                } catch (_: Exception) {
                }
            }
            throw error
        }
    }

    private fun appendToAppDownloads(context: Context, ip: String) {
        val baseDirectory = context.getExternalFilesDir(Environment.DIRECTORY_DOWNLOADS)
            ?: throw IOException("App-specific Downloads directory is unavailable")
        val directory = File(baseDirectory, DIRECTORY_NAME)
        if (!directory.exists() && !directory.mkdirs()) {
            throw IOException("Could not create directory: $directory")
        }

        val file = File(directory, FILE_NAME)
        val lines = if (file.exists()) {
            file.readLines().filter { it.isNotBlank() }.toCollection(LinkedHashSet())
        } else {
            LinkedHashSet()
        }

        if (lines.add(ip)) {
            file.writeText(lines.joinToString(separator = "\n", postfix = "\n"))
        }
        if (!file.exists() || !file.canRead()) {
            throw IOException("Saved file cannot be read: $file")
        }
    }
}
