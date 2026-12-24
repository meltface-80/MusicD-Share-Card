package com.musicd.sharecard.roon

import com.musicd.sharecard.Log
import com.musicd.sharecard.library.unread
import com.musicd.sharecard.strOrNull
import org.json.JSONObject
import java.io.File

/**
 * [TokenStore] as one small JSON file. Deleting the file unpairs the app.
 *
 * A file that cannot be read or written costs one more approval in Roon, and never the
 * connection.
 */
open class FileTokenStore(private val file: File) : TokenStore {

    private val lock = Any()

    private fun read(): JSONObject = synchronized(lock) {
        try {
            if (file.isFile) JSONObject(file.readText()) else JSONObject()
        } catch (e: Exception) {
            Log.w(TAG, file.unread(e))
            JSONObject()
        }
    }

    private fun write(json: JSONObject) = synchronized(lock) {
        try {
            file.parentFile?.mkdirs()
            file.writeText(json.toString())
        } catch (e: Exception) {
            Log.w(TAG, "could not write ${file.name}: ${e.message}")
        }
    }

    override fun tokenFor(coreId: String): String? =
        read().optJSONObject("tokens")?.strOrNull(coreId)

    override fun saveToken(coreId: String, token: String) {
        val json = read()
        val tokens = json.optJSONObject("tokens") ?: JSONObject()
        tokens.put(coreId, token)
        write(json.put("tokens", tokens))
        Log.i(TAG, "paired with Roon core $coreId")
    }

    override fun lastCore(): Pair<String, Int>? {
        val json = read()
        val host = json.strOrNull("host") ?: return null
        val port = json.optInt("port", 0)
        return if (port > 0) host to port else null
    }

    override fun saveLastCore(host: String, port: Int) {
        write(read().put("host", host).put("port", port))
    }

    override fun forgetLastCore() {
        write(read().put("host", "").put("port", 0))
    }

    private companion object {
        const val TAG = "RoonToken"
    }
}
