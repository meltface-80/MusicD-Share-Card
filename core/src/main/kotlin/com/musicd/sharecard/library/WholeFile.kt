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
