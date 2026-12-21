package ir.filternet.cfscanner.repository

import android.content.ContentValues
import android.content.Context
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.provider.MediaStore
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.io.FileOutputStream
import java.io.OutputStream
import java.io.OutputStreamWriter
import java.nio.charset.StandardCharsets
import javax.inject.Inject
import javax.inject.Singleton

@Singleton
class FoundIpStore @Inject constructor(
    @ApplicationContext private val context: Context
) {
    private val lock = Any()
    private val preferences by lazy {
        context.getSharedPreferences("found_ip_store", Context.MODE_PRIVATE)
    }
    private var knownIps: MutableSet<String>? = null

    suspend fun append(ip: String) = withContext(Dispatchers.IO) {
        val normalized = ip.trim()
        if (normalized.isEmpty()) return@withContext

        synchronized(lock) {
            val known = knownIps ?: loadKnownIps().also { knownIps = it }
            if (normalized in known) return@synchronized

            val output = openAppendStream() ?: return@synchronized
            try {
                OutputStreamWriter(output, StandardCharsets.UTF_8).buffered().use {
                    it.append(normalized)
                    it.newLine()
                    it.flush()
                }
                known.add(normalized)
            } catch (e: Exception) {
                known.remove(normalized)
                throw e
            }
        }
    }

    private fun loadKnownIps(): MutableSet<String> {
        val result = mutableSetOf<String>()
        val input = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            preferences.getString("downloads_uri", null)?.let {
                runCatching { context.contentResolver.openInputStream(Uri.parse(it)) }.getOrNull()
            }
        } else {
            legacyFile().takeIf { it.exists() }?.inputStream()
        }

        input?.bufferedReader(StandardCharsets.UTF_8)?.useLines { lines ->
            lines.map(String::trim).filter(String::isNotEmpty).forEach(result::add)
        }
        return result
    }

    private fun openAppendStream(): OutputStream? {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            val resolver = context.contentResolver
            val savedUri = preferences.getString("downloads_uri", null)?.let(Uri::parse)
            if (savedUri != null) {
                runCatching { resolver.openOutputStream(savedUri, "wa") }.getOrNull()?.let { return it }
            }

            val values = ContentValues().apply {
                put(MediaStore.MediaColumns.DISPLAY_NAME, "found_ips.txt")
                put(MediaStore.MediaColumns.MIME_TYPE, "text/plain")
                put(
                    MediaStore.MediaColumns.RELATIVE_PATH,
                    Environment.DIRECTORY_DOWNLOADS + "/CFScanner"
                )
            }
            val uri = resolver.insert(MediaStore.Downloads.EXTERNAL_CONTENT_URI, values)
                ?: return null
            preferences.edit().putString("downloads_uri", uri.toString()).apply()
            return resolver.openOutputStream(uri, "wa")
        }

        val file = legacyFile()
        file.parentFile?.mkdirs()
        return FileOutputStream(file, true)
    }

    private fun legacyFile(): File {
        val base = context.getExternalFilesDir(Environment.DIRECTORY_DOWNLOADS)
            ?: context.filesDir
        return File(File(base, "CFScanner"), "found_ips.txt")
    }
}
