package com.musicd.sharecard.android

import android.content.Context
import com.musicd.sharecard.meta.FileCacheStore
import com.musicd.sharecard.roon.FileTokenStore
import com.musicd.sharecard.settings.FilePin
import com.musicd.sharecard.settings.FileSettingsStore
import com.musicd.sharecard.spotify.FileSpotifyStore
import java.io.File

/*
 * Where the app's files are: its private storage, which no other app can read. What
 * is in them, and what happens to a damaged one, is in `:core`.
 */

/** What the metadata lookups found. */
class CacheFile(context: Context) : FileCacheStore(File(context.filesDir, "cache"))

/** The token Roon gave when the extension was enabled. */
class RoonTokenFile(context: Context) : FileTokenStore(File(context.filesDir, "roon.json"))

/** Which services, reviews and rooms are switched on. */
class SettingsFile(context: Context) : FileSettingsStore(File(context.filesDir, "settings.json"))

/** The PIN another device changes settings with, and the file an older version kept it in. */
class PinFile(context: Context) :
    FilePin(File(context.filesDir, "pin.txt"), old = File(context.filesDir, "webhooks.json"))

/** The sign-in to Spotify. Not backed up: whoever has it can use the account. */
class SpotifyFile(context: Context) : FileSpotifyStore(File(context.filesDir, "spotify.json"))
