package com.gathin.tvhome;

import android.service.notification.NotificationListenerService;

/**
 * Exists only so Home may read the media sessions for Now Playing (Alchemist fork): Android lets an app list other
 * apps' sessions when one of its notification listeners is enabled. It reads no notifications. Enabled once with
 * {@code adb shell cmd notification allow_listener com.gathin.tvhome/com.gathin.tvhome.MediaListener}.
 */
public class MediaListener extends NotificationListenerService {
}
