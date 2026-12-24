package com.musicd.sharecard.library

import java.io.File

/** Written beside the file and moved into place, so a kill halfway leaves the old one whole. */
internal fun File.replaceWith(text: String) {
    parentFile?.mkdirs()
    val beside = File(parentFile, "$name.tmp")
    beside.writeText(text)
    if (!beside.renameTo(this)) {
        writeText(text)
        beside.delete()
    }
}

/**
 * What to log when a file with a credential in it cannot be read. Only what kind of fault it
 * was: Android's own words for damaged JSON quote all of the file.
 */
internal fun File.unread(fault: Throwable): String = "could not read $name: ${fault.javaClass.simpleName}"
