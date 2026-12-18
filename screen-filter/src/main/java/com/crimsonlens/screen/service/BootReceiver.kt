package com.crimsonlens.screen.service

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import com.crimsonlens.screen.Prefs

/**
 * Posts a "tap to start" notification after boot when the user enabled that preference.
 *
 * It never starts the MediaProjection session silently: Android 14+ requires a fresh user
 * consent for every capture session, so the only honest boot behavior is a reminder that opens
 * the app, where the user starts the filter themselves.
 */
class BootReceiver : BroadcastReceiver() {

    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action != Intent.ACTION_BOOT_COMPLETED) return
        val prefs = Prefs.get(context)
        if (!prefs.bootStartEnabled) return
        if (!ScreenNotifications.canPostNotifications(context)) return
        try {
            ScreenNotifications.ensureReadyChannel(context)
            val notification = ScreenNotifications.buildReadyNotification(context)
            ScreenNotifications.notifyIfAllowed(
                context,
                ScreenNotifications.READY_NOTIFICATION_ID,
                notification
            )
        } catch (_: Throwable) {
        }
    }
}
