package io.github.langkurst.ruru.android.media

import android.service.notification.NotificationListenerService

/**
 * Does nothing itself. Android only lets an app list other apps' media sessions (what is playing) when the
 * person has switched on "notification access" for it, and that switch is for a listener service; Ruru reads
 * no notifications. See [AndroidNowPlaying].
 */
class RuruMediaListenerService : NotificationListenerService()
