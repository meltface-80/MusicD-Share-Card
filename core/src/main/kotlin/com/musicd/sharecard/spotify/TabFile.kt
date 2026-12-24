package com.musicd.sharecard.spotify

import com.musicd.sharecard.Log
import com.musicd.sharecard.library.replaceWith
import java.io.File

/**
 * Rows of [fields] words each, a line to a row, in a [file] that can be added to. Tens of thousands
 * of rows are read in a moment, and one more does not mean writing all of them again. Without a
 * file, or with one that fails, nothing is remembered.
 */
internal class TabFile(private val file: File?, private val fields: Int) {

    /** Up to the first damaged line, such as one the app was stopped in. What follows that is let go. */
    @Synchronized
    fun read(): List<List<String>> = quietly(emptyList()) { file ->
        if (!file.isFile) return@quietly emptyList()
        val lines = file.readLines()
        val rows = lines.map { it.split(TAB) }.takeWhile { it.size == fields }
        if (rows.size < lines.size) write(rows)
        rows
    }

    @Synchronized
    fun write(rows: List<List<String>>) = quietly(Unit) { it.replaceWith(rows.joinToString("", transform = ::line)) }

    @Synchronized
    fun add(rows: List<List<String>>) = quietly(Unit) { file ->
        file.parentFile?.mkdirs()
        file.appendText(rows.joinToString("", transform = ::line))
    }

    @Synchronized
    fun delete() {
        file?.delete()
    }

    private fun line(row: List<String>) = row.joinToString(TAB, postfix = "\n") { it.replace(BREAKS, " ") }

    private fun <T> quietly(otherwise: T, act: (File) -> T): T = try {
        file?.let(act) ?: otherwise
    } catch (t: Throwable) {
        Log.w("Library", "could not use ${file?.name}: $t")
        otherwise
    }

    private companion object {
        const val TAB = "\t"
        val BREAKS = Regex("[\\t\\r\\n\\u2028\\u2029\\u0085\\u000B\\u000C]")
    }
}
