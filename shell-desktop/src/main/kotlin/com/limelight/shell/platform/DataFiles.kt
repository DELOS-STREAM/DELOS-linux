package com.limelight.shell.platform

import java.io.File
import java.io.FileInputStream
import java.io.FileNotFoundException
import java.io.FileOutputStream
import java.io.IOException
import java.nio.file.Files
import java.nio.file.StandardCopyOption

/**
 * The members of Android's Uri the shell uses, parsed the way Android parses a hierarchical URI: [host] and [port] come from the
 * authority after `//` (the port is the digits after its last colon; -1 without one). [parse] never throws.
 */
class Uri private constructor(private val text: String) {
    val scheme: String? = text.indexOf(':').takeIf { it > 0 && text.substring(0, it).none { c -> c in "/?#" } }?.let { text.substring(0, it) }

    /** The part after `//` up to the path, query or fragment (`host:port`), undecoded as Android's getEncodedAuthority; null without `//`. */
    val authority: String? = run {
        val start = (scheme?.length?.plus(1) ?: 0)
        if (!text.startsWith("//", start)) return@run null
        val from = start + 2
        val end = (from until text.length).firstOrNull { text[it] in "/\\?#" } ?: text.length
        text.substring(from, end)
    }

    /** The first value of query parameter [key], decoded; null when the URI has no such parameter (Android's getQueryParameter). */
    fun getQueryParameter(key: String): String? {
        val query = text.substringAfter('?', "").substringBefore('#').takeIf { it.isNotEmpty() } ?: return null
        for (pair in query.split('&')) {
            val name = pair.substringBefore('=')
            if (decode(name) == key) return decode(pair.substringAfter('=', ""))
        }
        return null
    }

    val host: String? get() {
        val authority = authority ?: return null
        val at = authority.lastIndexOf('@')
        val port = portSeparator(authority)
        return decode(if (port < 0) authority.substring(at + 1) else authority.substring(at + 1, port))
    }

    val port: Int get() {
        val authority = authority ?: return -1
        val separator = portSeparator(authority)
        if (separator < 0) return -1
        return decode(authority.substring(separator + 1))?.toIntOrNull() ?: -1
    }

    override fun toString(): String = text
    override fun equals(other: Any?) = other is Uri && other.text == text
    override fun hashCode() = text.hashCode()

    companion object {
        @JvmStatic fun parse(uriString: String): Uri = Uri(uriString)

        /** Percent-encodes [s] as UTF-8, keeping letters, digits and `_-!.~'()*`, as Android's Uri.encode does. */
        @JvmStatic fun encode(s: String?): String? {
            if (s == null) return null
            val out = StringBuilder(s.length)
            for (b in s.toByteArray(Charsets.UTF_8)) {
                val c = b.toInt() and 0xFF
                if (c < 0x80 && (c.toChar().isLetterOrDigit() || c.toChar() in "_-!.~'()*")) out.append(c.toChar())
                else out.append('%').append("0123456789ABCDEF"[c shr 4]).append("0123456789ABCDEF"[c and 15])
            }
            return out.toString()
        }

        @JvmStatic fun decode(s: String?): String? = s?.let { runCatching { java.net.URLDecoder.decode(it.replace("+", "%2B"), Charsets.UTF_8) }.getOrDefault(it) }

        /** The colon before a port: the last colon with only digits after it. */
        private fun portSeparator(authority: String): Int {
            for (i in authority.indices.reversed()) {
                val c = authority[i]
                if (c == ':') return i
                if (c !in '0'..'9') return -1
            }
            return -1
        }
    }
}

/**
 * Android's AtomicFile for DELOS for Linux: a write goes to `<name>.new` and replaces [baseFile] in one rename when it is finished, so
 * a reader sees the old or the new content, never a half-written file.
 */
class AtomicFile(val baseFile: File) {
    private val newFile = File(baseFile.path + ".new")

    fun delete() {
        baseFile.delete()
        newFile.delete()
    }

    @Throws(IOException::class)
    fun startWrite(): FileOutputStream {
        baseFile.parentFile?.mkdirs()
        return try { FileOutputStream(newFile) } catch (e: FileNotFoundException) { throw IOException("Failed to create new file $newFile", e) }
    }

    fun finishWrite(str: FileOutputStream?) {
        if (str == null) return
        runCatching { str.fd.sync() }
        str.close()
        Files.move(newFile.toPath(), baseFile.toPath(), StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE)
    }

    fun failWrite(str: FileOutputStream?) {
        if (str == null) return
        runCatching { str.close() }
        newFile.delete()
    }

    @Throws(FileNotFoundException::class)
    fun openRead(): FileInputStream = FileInputStream(baseFile)

    @Throws(IOException::class)
    fun readFully(): ByteArray = openRead().use { it.readBytes() }
}
