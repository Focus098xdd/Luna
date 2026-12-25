package com.example.luna.feature.link

import java.io.EOFException
import java.io.File
import java.io.IOException
import java.io.InputStream
import java.io.OutputStream
import org.json.JSONArray
import org.json.JSONObject

/** A file or folder on a linked device. */
class RemoteFile(@JvmField val name: String, @JvmField val isFolder: Boolean, @JvmField val size: Long, @JvmField val changed: Long)

/** The files under [root], as other devices may use them: they can look, copy and add, never replace or delete. */
internal class SharedFiles(root: File) {
    private val root = root.canonicalFile

    /** What [path] ("Download/a.txt") stands for, or an exception when it leads out of the root, also by a link. */
    fun find(path: String): File {
        val file = File(root, path).canonicalFile
        if (file != root && !file.path.startsWith(root.path + File.separator)) throw IOException("outside")
        return file
    }

    fun list(path: String): ByteArray {
        val files = find(path).listFiles() ?: throw IOException("no folder")
        return JSONArray(files.filter { !it.name.startsWith(".") }.map {
            JSONObject().put("name", it.name).put("folder", it.isDirectory).put("size", it.length()).put("changed", it.lastModified())
        }).toString().toByteArray()
    }

    /** Saves [size] bytes as a new file in [folder] and returns its name. A broken transfer leaves nothing. */
    fun receive(folder: String, name: String, size: Long, from: InputStream): String {
        val directory = find(folder)
        if (!directory.isDirectory && !directory.mkdirs()) throw IOException("no folder")
        if (size < 0 || size > directory.usableSpace) throw IOException("no space")
        val part = File.createTempFile(".lunalink", ".part", directory)
        try {
            part.outputStream().use { copyExactly(from, it, size) {} }
            val file = freeName(directory, cleanFileName(name))
            if (!part.renameTo(file)) throw IOException("can't save")
            return file.name
        } finally {
            part.delete() // already gone after the rename
        }
    }

    companion object {
        fun parse(list: ByteArray): List<RemoteFile> {
            val items = JSONArray(String(list))
            return (0 until items.length()).map { items.getJSONObject(it) }
                .map { RemoteFile(it.getString("name"), it.optBoolean("folder"), it.optLong("size"), it.optLong("changed")) }
                .sortedWith(compareBy({ !it.isFolder }, { it.name.lowercase() }))
        }

        /** "a.txt", or "a (1).txt" when that exists. */
        fun freeName(folder: File, name: String): File {
            val dot = name.lastIndexOf('.').takeIf { it > 0 } ?: name.length
            return generateSequence(0) { it + 1 }
                .map { File(folder, if (it == 0) name else "${name.substring(0, dot)} ($it)${name.substring(dot)}") }
                .first { !it.exists() }
        }

        /** A name from another device that is only a name: no folders, not hidden. */
        fun cleanFileName(name: String): String =
            name.filterNot { it.isISOControl() || it in "/\\:*?\"<>|" }.trim().trimStart('.').takeLast(120).ifEmpty { "file" }

        fun copyExactly(from: InputStream, to: OutputStream, size: Long, progress: (Long) -> Unit) {
            val buffer = ByteArray(64 * 1024)
            var left = size
            while (left > 0) {
                val count = from.read(buffer, 0, minOf(left, buffer.size.toLong()).toInt())
                if (count < 0) throw EOFException()
                to.write(buffer, 0, count)
                left -= count
                progress(size - left)
            }
            to.flush()
        }
    }
}
