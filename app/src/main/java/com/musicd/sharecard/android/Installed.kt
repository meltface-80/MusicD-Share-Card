package com.musicd.sharecard.android

import android.content.Context

/** Whether this phone has an app that can be opened. The ones asked about are `ServicesHere.ASKED`. */
internal fun Context.hasApp(name: String): Boolean = packageManager.getLaunchIntentForPackage(name) != null
