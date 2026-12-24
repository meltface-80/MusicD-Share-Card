package com.musicd.sharecard.settings

import com.musicd.sharecard.Log
import com.musicd.sharecard.library.replaceWith
import com.musicd.sharecard.library.unread
import com.musicd.sharecard.str
import org.json.JSONObject
import java.io.File
import java.security.SecureRandom

/**
 * The PIN another device changes settings with: six random digits, made once and kept.
 *
 * Versions up to 1.0.41 kept it in [old], beside addresses that let whoever has them post to
 * a Discord channel. The PIN is taken out of that file and the file is deleted.
 */
open class FilePin(private val file: File, private val old: File) {

    private var held: String? = null

    @Synchronized
    fun read(): String = held ?: (kept() ?: before() ?: made()).also { pin ->
        held = pin
        if (keep(pin) && old.exists()) Log.i(TAG, "deleted ${old.name}: ${old.delete()}")
    }

    private fun kept(): String? = attempt(file) { it.readText().trim() }

    private fun before(): String? = attempt(old) { JSONObject(it.readText()).str("pin") }

    private fun attempt(from: File, read: (File) -> String): String? = try {
        if (from.isFile) read(from).takeIf(::isPin) else null
    } catch (t: Throwable) {
        Log.w(TAG, from.unread(t))
        null
    }

    private fun made(): String {
        val random = SecureRandom()
        Log.i(TAG, "made a new PIN")
        return buildString { repeat(DIGITS) { append(random.nextInt(BASE)) } }
    }

    /** Whether it is on disk now. If not it still holds until the app restarts. */
    private fun keep(pin: String): Boolean = try {
        if (kept() != pin) file.replaceWith(pin)
        true
    } catch (t: Throwable) {
        Log.w(TAG, "could not write ${file.name}: $t")
        false
    }

    private companion object {
        /** Not "Pin", or `Secrets` would take the first word of every line for one. */
        const val TAG = "DevicePin"
        const val DIGITS = 6
        const val BASE = 10

        fun isPin(text: String) = text.length == DIGITS && text.all { it in '0'..'9' }
    }
}
