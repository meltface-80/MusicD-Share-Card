package com.musicd.sharecard.log

import com.musicd.sharecard.Log
import java.io.File
import java.io.FileOutputStream
import java.io.PrintWriter
import java.io.StringWriter
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * What this app did, kept on disk: the newest [maxBytes] of it and no more.
 *
 * It is written in parts. When one is full the next is begun, and when all of
 * them together would pass the limit the oldest is deleted, so nothing is ever
 * rewritten to make room.
 *
 * It may never break what it is recording. A full disk costs the line.
 */
class EventLog(
    private val dir: File,
    private val maxBytes: Long = MAX_BYTES,
    private val now: () -> Long = System::currentTimeMillis
) : Log.Sink {

    private val partBytes = maxBytes / PARTS
    private val stamp = SimpleDateFormat("yyyy-MM-dd HH:mm:ss.SSS", Locale.UK)
    private var out: FileOutputStream? = null
    private var written = 0L

    override fun write(level: Char, tag: String, message: String, error: Throwable?) {
        try {
            append(level, tag, message, error)
        } catch (expected: Throwable) {
            // Nowhere to say so: this is the place things are said.
            synchronized(this) {
                runCatching { out?.close() }
                out = null
            }
        }
    }

    @Synchronized
    private fun append(level: Char, tag: String, message: String, error: Throwable?) {
        val text = buildString {
            append(stamp.format(Date(now()))).append(' ').append(level).append(' ').append(tag).append(": ")
            append(message.take(MAX_LINE))
            if (error != null) append('\n').append(trace(error))
        }
        // Whatever a line carries, only its own first line starts at the margin.
        val line = Secrets.hide(text.trimEnd().replace("\n", "\n    ")).toByteArray() + '\n'.code.toByte()
        val open = out?.takeIf { written + line.size <= partBytes } ?: nextPart(line.size)
        open.write(line)
        written += line.size
    }

    private fun trace(error: Throwable): String =
        StringWriter().also { error.printStackTrace(PrintWriter(it)) }.toString().take(MAX_TRACE)

    /** Goes on with the newest part if this process has just started and it has room. */
    private fun nextPart(needed: Int): FileOutputStream {
        dir.mkdirs()
        val kept = parts()
        val newest = kept.lastOrNull()
        val resuming = out == null && newest != null && newest.length() + needed <= partBytes
        out?.close()
        val part = if (resuming) newest!! else File(dir, NAME.format(newest.number() + 1))
        if (!resuming) kept.dropLast(PARTS - 1).forEach { it.delete() }
        written = if (resuming) part.length() else 0
        return FileOutputStream(part, true).also { out = it }
    }

    private fun File?.number(): Long = this?.name?.filter { it.isDigit() }?.toLongOrNull() ?: 0

    private fun parts(): List<File> =
        dir.listFiles { file -> file.name.startsWith(PREFIX) }.orEmpty().sortedBy { it.number() }

    /** The newest [limit] bytes at most, oldest line first, and only whole lines. */
    @Synchronized
    fun tail(limit: Long = maxBytes): ByteArray {
        var room = limit
        val pieces = ArrayDeque<ByteArray>()
        for (part in parts().asReversed()) {
            val bytes = part.readBytes()
            if (bytes.size > room) {
                val from = bytes.size - room.toInt()
                // Up to and including the line break before the first whole line.
                val start = (from - 1).coerceAtLeast(0).let { at -> bytes.indexOfFrom(at) + 1 }
                pieces.addFirst(bytes.copyOfRange(start, bytes.size))
                break
            }
            pieces.addFirst(bytes)
            room -= bytes.size
        }
        return pieces.fold(ByteArray(0)) { all, piece -> all + piece }
    }

    private fun ByteArray.indexOfFrom(at: Int): Int =
        (at until size).firstOrNull { this[it] == '\n'.code.toByte() } ?: (size - 1)

    companion object {
        const val MAX_BYTES = 4L * 1024 * 1024

        /** The oldest goes one part at a time, so a full log holds at least 7/8 of the limit. */
        private const val PARTS = 8
        private const val PREFIX = "events-"
        private const val NAME = "$PREFIX%09d.txt"

        /** One answer from a speaker can be very long, and would push out a day. */
        private const val MAX_LINE = 4_000
        private const val MAX_TRACE = 6_000
    }
}
