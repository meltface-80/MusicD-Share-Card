package com.musicd.sharecard

import java.io.File

/**
 * The app's own source, as the tests that read it see it.
 *
 * Some faults cannot be reproduced on a JVM (no browser, no WebView, no Android
 * here), so a few tests read the source instead. They ask for a part of the app
 * rather than a file, so splitting a file never leaves a test reading nothing.
 */
internal object SourceText {

    private const val WEB = "app/src/main/assets/web"
    private const val CORE = "core/src/main/kotlin/com/musicd/sharecard"
    private const val SHELL = "app/src/main/java/com/musicd/sharecard/android"

    fun file(path: String): File = File("../$path").also {
        check(it.exists()) { "cannot find $path at ${it.absolutePath}" }
    }

    fun read(path: String): String = file(path).readText()

    /** Every script the page loads, the vendored card drawing included. */
    fun page(): String = joined(WEB, "js")

    fun styles(): String = joined(WEB, "css")

    fun html(): String = read("$WEB/index.html")

    /** One package of `:core`: "api", "roon". */
    fun core(pkg: String): String = joined("$CORE/$pkg", "kt")

    fun shell(): String = joined(SHELL, "kt")

    private fun joined(dir: String, extension: String): String {
        val files = file(dir).walkTopDown()
            .filter { it.isFile && it.extension == extension }.sortedBy { it.path }.toList()
        check(files.isNotEmpty()) { "no .$extension files under $dir" }
        return files.joinToString("\n") { it.readText() }
    }

    /** Code without its comments: a scan must read code, not prose. */
    fun code(text: String): String =
        Regex("""/\*.*?\*/""", RegexOption.DOT_MATCHES_ALL).replace(text, "")
            .lines().filterNot { it.trimStart().startsWith("//") }.joinToString("\n")

    /**
     * The function [name] of [text] (Kotlin or JavaScript), from its first line to
     * the brace that closes it at the same indent; a one-expression function ends
     * at the next blank line.
     */
    fun function(text: String, name: String): String {
        val lines = text.lines()
        val opens = Regex("""^(\s*)(?:[a-z]+ )*(?:fun|function) (?:[\w.<>]+\.)?${Regex.escape(name)}\s*\(""")
        val at = lines.indexOfFirst { opens.containsMatchIn(it) }
        check(at >= 0) { "there is no function $name" }
        val indent = opens.find(lines[at])!!.groupValues[1]
        // The line its parameters close on says which kind it is: "{" or "= ...".
        val balanced = lines[at].count { it == '(' } <= lines[at].count { it == ')' }
        val signed = if (balanced) at else at + 1 +
            lines.drop(at + 1).indexOfFirst { it.startsWith("$indent)") }
        val body = lines.drop(signed + 1)
        val length = if (lines[signed].trimEnd().endsWith("{")) {
            body.indexOfFirst { it.startsWith("$indent}") } + 1
        } else {
            body.indexOfFirst { it.isBlank() }
        }
        check(length >= 0) { "$name never ends" }
        return lines.subList(at, signed + 1 + length).joinToString("\n")
    }
}
