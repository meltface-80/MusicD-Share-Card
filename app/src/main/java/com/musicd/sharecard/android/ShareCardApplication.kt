package com.musicd.sharecard.android

import android.app.Application

/** The first of this app that Android runs, so a crash anywhere after it is recorded. */
class ShareCardApplication : Application() {

    override fun onCreate() {
        super.onCreate()
        CrashLog.install(this)
        AppLog.start(this)
    }
}
