package com.matinee.tv

import android.service.notification.NotificationListenerService

/**
 * Exists only so Android can grant Matinée access to active media sessions (Spotify's now-playing info).
 * It ignores every notification: no notification content is read or stored.
 */
class MediaListener : NotificationListenerService()
