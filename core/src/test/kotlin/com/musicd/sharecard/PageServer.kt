package com.musicd.sharecard

import com.musicd.sharecard.api.Assets
import java.io.File
import java.nio.file.Files

/**
 * The real page and the real routes on a desk, for a browser to drive.
 *
 * NOT A BUILD OF THE APP. It is in the test sources, so it is in no APK, and it
 * keeps everything in memory. It exists because nothing else here can open the
 * page: no test renders it, and there is no device. Restart it after changing an
 * asset, because the server remembers what it has hashed.
 *
 *     ./gradlew :core:page -Psharecard.coreOnly=true
 */
fun main() {
    Log.sink = object : Log.Sink {
        override fun write(level: Char, tag: String, message: String, error: Throwable?) {
            println("$level $tag $message" + (error?.let { ": " + describe(it) } ?: ""))
        }
    }
    val bundle = File(System.getProperty("sharecard.assets"))
    val app = ShareCardApp(
        assets = Assets { path -> File(bundle, path).takeIf { it.isFile }?.readBytes() },
        version = "page",
        updateInstaller = ShareCardApp.UpdateInstaller(
            downloadDir = File(Files.createTempDirectory("share-card-page").toFile(), "updates"),
            install = { apk -> println("would hand ${apk.name} to Android") }
        ),
        // There is no phone here to ask, and the page is to be seen with every service on it.
        isInstalled = { true }
    )
    app.start()
    println("http://127.0.0.1:${app.port}")
    Thread.currentThread().join()
}
