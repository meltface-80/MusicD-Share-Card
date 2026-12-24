package com.musicd.sharecard.android

import android.service.notification.NotificationListenerService

/**
 * Exists to be switched on. Android tells what is playing only to an app allowed to
 * read notifications. This reads none, and must stay empty.
 */
class MediaAccess : NotificationListenerService()
