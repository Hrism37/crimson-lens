package com.crimsonlens.screen.service

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat
import com.crimsonlens.screen.MainActivity
import com.crimsonlens.screen.R

/** Notification channels and builders for the screen filter service and the boot reminder. */
object ScreenNotifications {

    const val CHANNEL_FILTER = "crimson_filter"
    const val CHANNEL_READY = "crimson_filter_ready"
    const val FILTER_NOTIFICATION_ID = 4201
    const val READY_NOTIFICATION_ID = 4202

    private const val REQUEST_CODE_OPEN_APP = 4210
    private const val REQUEST_CODE_ACTION = 4211
    private const val REQUEST_CODE_READY = 4212

    fun ensureFilterChannel(context: Context) {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O) return
        val manager = context.getSystemService(NotificationManager::class.java) ?: return
        if (manager.getNotificationChannel(CHANNEL_FILTER) != null) return
        val channel = NotificationChannel(
            CHANNEL_FILTER,
            "滤镜运行",
            NotificationManager.IMPORTANCE_LOW
        ).apply {
            description = "屏幕滤镜运行时的常驻通知"
            setShowBadge(false)
            enableLights(false)
            enableVibration(false)
        }
        manager.createNotificationChannel(channel)
    }

    fun ensureReadyChannel(context: Context) {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O) return
        val manager = context.getSystemService(NotificationManager::class.java) ?: return
        if (manager.getNotificationChannel(CHANNEL_READY) != null) return
        val channel = NotificationChannel(
            CHANNEL_READY,
            "开机启动提示",
            NotificationManager.IMPORTANCE_DEFAULT
        ).apply {
            description = "开机后提示打开屏幕滤镜（不会自动开始捕获）"
        }
        manager.createNotificationChannel(channel)
    }

    fun canPostNotifications(context: Context): Boolean {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            val granted = ContextCompat.checkSelfPermission(
                context,
                android.Manifest.permission.POST_NOTIFICATIONS
            ) == PackageManager.PERMISSION_GRANTED
            if (!granted) return false
        }
        return try {
            NotificationManagerCompat.from(context).areNotificationsEnabled()
        } catch (_: Throwable) {
            false
        }
    }

    fun notifyIfAllowed(context: Context, id: Int, notification: Notification) {
        if (!canPostNotifications(context)) return
        try {
            NotificationManagerCompat.from(context).notify(id, notification)
        } catch (_: Throwable) {
        }
    }

    fun buildFilterNotification(
        context: Context,
        paused: Boolean,
        starting: Boolean,
        presetName: String?
    ): Notification {
        ensureFilterChannel(context)
        val preset = presetName?.takeIf { it.isNotBlank() }
        val title = when {
            starting -> "正在启动屏幕滤镜…"
            paused -> "屏幕滤镜已暂停"
            else -> "赤曜屏幕滤镜运行中"
        }
        val text = if (starting) {
            "正在请求屏幕捕获…"
        } else {
            val mode = if (paused) "已暂停，真实画面显示中" else "运行中"
            "点击打开控制界面 · $mode" + (if (preset != null) " · 当前预设：$preset" else "")
        }

        val openIntent = Intent(context, MainActivity::class.java).apply {
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP)
        }
        val contentIntent = PendingIntent.getActivity(
            context,
            REQUEST_CODE_OPEN_APP,
            openIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        val builder = NotificationCompat.Builder(context, CHANNEL_FILTER)
            .setSmallIcon(R.drawable.ic_launcher)
            .setContentTitle(title)
            .setContentText(text)
            .setStyle(NotificationCompat.BigTextStyle().bigText(text))
            .setContentIntent(contentIntent)
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setShowWhen(false)
            .setSilent(true)
            .setCategory(NotificationCompat.CATEGORY_SERVICE)
            .setVisibility(NotificationCompat.VISIBILITY_SECRET)
            .setForegroundServiceBehavior(NotificationCompat.FOREGROUND_SERVICE_IMMEDIATE)

        if (!starting) {
            if (paused) {
                builder.addAction(
                    android.R.drawable.ic_media_play,
                    "恢复",
                    serviceActionIntent(context, ScreenFilterService.ACTION_RESUME, 4211)
                )
            } else {
                builder.addAction(
                    android.R.drawable.ic_media_pause,
                    "暂停",
                    serviceActionIntent(context, ScreenFilterService.ACTION_PAUSE, 4212)
                )
            }
            builder.addAction(
                android.R.drawable.ic_menu_close_clear_cancel,
                "停止",
                serviceActionIntent(context, ScreenFilterService.ACTION_STOP, 4213)
            )
        }
        return builder.build()
    }

    fun buildReadyNotification(context: Context): Notification {
        ensureReadyChannel(context)
        val openIntent = Intent(context, MainActivity::class.java).apply {
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP)
        }
        val contentIntent = PendingIntent.getActivity(
            context,
            REQUEST_CODE_READY,
            openIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        val text = "点击打开应用并授权屏幕捕获（Android 14+ 每次启动都需用户授权）"
        return NotificationCompat.Builder(context, CHANNEL_READY)
            .setSmallIcon(R.drawable.ic_launcher)
            .setContentTitle("赤曜屏幕滤镜")
            .setContentText(text)
            .setStyle(NotificationCompat.BigTextStyle().bigText(text))
            .setContentIntent(contentIntent)
            .setAutoCancel(true)
            .setCategory(NotificationCompat.CATEGORY_REMINDER)
            .setPriority(NotificationCompat.PRIORITY_DEFAULT)
            .build()
    }

    private fun serviceActionIntent(context: Context, action: String, requestCode: Int): PendingIntent {
        val intent = Intent(context, ScreenFilterService::class.java).setAction(action)
        return PendingIntent.getService(
            context,
            requestCode,
            intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
    }
}
