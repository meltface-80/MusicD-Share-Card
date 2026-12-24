package com.musicd.sharecard

/**
 * Where everything in this app reports what it did.
 *
 * This module is plain JVM and has no Android log, so lines go to [sink]. The
 * app sets that at startup; the tests leave it alone.
 */
object Log {

    fun interface Sink {
        fun write(level: Char, tag: String, message: String, error: Throwable?)
    }

    /** Null discards everything. */
    @Volatile
    var sink: Sink? = null

    /** What was asked and answered, which is most of the log. Off unless switched on. */
    @Volatile
    var debug: Boolean = false

    fun d(tag: String, message: String) {
        if (debug) sink?.write('D', tag, message, null)
    }

    fun i(tag: String, message: String) {
        sink?.write('I', tag, message, null)
    }

    fun w(tag: String, message: String, error: Throwable? = null) {
        sink?.write('W', tag, message, error)
    }

    fun e(tag: String, message: String, error: Throwable? = null) {
        sink?.write('E', tag, message, error)
    }
}

/** Deep enough for any real chain of causes, and an end to one that loops. */
private const val MAX_CAUSES = 5

/**
 * A throwable as one line that says what went wrong.
 *
 * The causes are walked because the top one often says nothing: a class that
 * will not load is "ExceptionInInitializerError: null". The frame named is the
 * first in this app's own code.
 */
fun describe(t: Throwable): String =
    generateSequence(t) { it.cause }.take(MAX_CAUSES).joinToString(" <- ") { cause ->
        val message = cause.message?.takeIf { it.isNotBlank() }?.let { ": $it" }.orEmpty()
        val at = cause.stackTrace.firstOrNull { it.className.startsWith("com.musicd.sharecard") }
            ?.let { " at ${it.className.substringAfterLast('.')}.${it.methodName}:${it.lineNumber}" }
            .orEmpty()
        cause.javaClass.simpleName + message + at
    }
