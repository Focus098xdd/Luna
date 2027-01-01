package com.example.luna.feature.link

import android.content.ContentValues
import android.content.Context
import android.media.MediaScannerConnection
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.provider.MediaStore
import android.provider.OpenableColumns
import java.io.File
import java.io.IOException
import java.io.InputStream
import java.io.OutputStream
import java.util.concurrent.CompletableFuture
import java.util.concurrent.TimeUnit

/** Files on this device's side of a copy. */
internal object Downloads {
    private const val FOLDER = "LunaConnect"

    /** Saves what [write] writes as Download/LunaConnect/[name]. Unless it ends OK, nothing stays. */
    fun save(context: Context, name: String, write: (OutputStream) -> LinkResult): Pair<LinkResult, Uri?> {
        val clean = SharedFiles.cleanFileName(name)
        if (Build.VERSION.SDK_INT < 29) return saveOld(context, clean, write)
        val resolver = context.contentResolver
        val uri = resolver.insert(MediaStore.Downloads.EXTERNAL_CONTENT_URI, ContentValues().apply {
            put(MediaStore.MediaColumns.DISPLAY_NAME, clean)
            put(MediaStore.MediaColumns.RELATIVE_PATH, "${Environment.DIRECTORY_DOWNLOADS}/$FOLDER")
            put(MediaStore.MediaColumns.IS_PENDING, 1)
        }) ?: throw IOException("can't save")
        var result = LinkResult.FAILED
        try {
            result = resolver.openOutputStream(uri)!!.use(write)
            if (result == LinkResult.OK) resolver.update(uri, ContentValues().apply { put(MediaStore.MediaColumns.IS_PENDING, 0) }, null, null)
        } finally {
            if (result != LinkResult.OK) resolver.delete(uri, null, null)
        }
        return result to uri.takeIf { result == LinkResult.OK }
    }

    /** Before Android 10; needs the storage permission. */
    @Suppress("DEPRECATION")
    private fun saveOld(context: Context, name: String, write: (OutputStream) -> LinkResult): Pair<LinkResult, Uri?> {
        val folder = File(Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOWNLOADS), FOLDER).apply { mkdirs() }
        val file = SharedFiles.freeName(folder, name)
        var result = LinkResult.FAILED
        try { result = file.outputStream().use(write) } finally { if (result != LinkResult.OK) file.delete() }
        if (result != LinkResult.OK) return result to null
        val uri = CompletableFuture<Uri?>()
        MediaScannerConnection.scanFile(context, arrayOf(file.path), null) { _, found -> uri.complete(found) }
        return result to runCatching { uri.get(5, TimeUnit.SECONDS) }.getOrNull()
    }

    /** Opens a picked file with its name and size; one that doesn't tell its size is copied first. */
    fun open(context: Context, uri: Uri, use: (String, Long, InputStream) -> LinkResult): LinkResult {
        var name = "file"
        var size = -1L
        context.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME, OpenableColumns.SIZE), null, null, null)?.use {
            if (it.moveToFirst()) {
                name = it.getString(0) ?: name
                if (!it.isNull(1)) size = it.getLong(1)
            }
        }
        val input = context.contentResolver.openInputStream(uri) ?: throw IOException("can't open")
        if (size >= 0) return input.use { use(name, size, it) }
        val copy = File.createTempFile("send", null, context.cacheDir)
        try {
            input.use { from -> copy.outputStream().use(from::copyTo) }
            return copy.inputStream().use { use(name, copy.length(), it) }
        } finally {
            copy.delete()
        }
    }
}
