package com.anttech.smsapp.notify

import android.Manifest
import android.annotation.SuppressLint
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import androidx.core.app.NotificationCompat
import androidx.core.content.ContextCompat
import com.anttech.smsapp.MainActivity
import com.anttech.smsapp.R

/**
 * Keeps the app icon's badge in step with the unread count.
 *
 * Android exposes no API that sets a launcher badge directly. Launchers derive
 * the badge from active notifications on a channel that allows badges, so this
 * posts one silent, ongoing notification whose number is the store's total
 * unread count. Pixel-style launchers show the dot; Samsung, Xiaomi and others
 * render the number from [NotificationCompat.Builder.setNumber].
 *
 * The entry is cancelled the moment the count reaches zero, and it never alerts:
 * the per-conversation alerts on [NotificationChannels.INCOMING_MESSAGES] are
 * what interrupt the user. Because it is ongoing it cannot be swiped away while
 * that would leave the badge stale, but the user can still silence the whole
 * channel in system settings if they want neither.
 */
class UnreadBadgeNotifier(context: Context) {

    private val appContext = context.applicationContext

    /**
     * Posts, updates or clears the badge for [unreadCount].
     *
     * Clearing happens before the permission guard: a count that drops to zero
     * must remove a badge posted earlier even if notifications were revoked
     * since (the system removes it too, and the cancel is harmless).
     */
    @SuppressLint("NotificationPermission")
    fun update(unreadCount: Int) {
        val manager = appContext.getSystemService(NotificationManager::class.java) ?: return
        if (unreadCount <= 0) {
            manager.cancel(NotificationIds.UNREAD_BADGE)
            return
        }

        // Same runtime guard as the other notifiers - POST_NOTIFICATIONS does
        // not exist below API 33, where it reports as denied and would suppress
        // every badge on Android 11 and 12.
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
            appContext.checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) !=
            PackageManager.PERMISSION_GRANTED
        ) {
            return
        }

        if (!NotificationChannels.canPostNotifications(appContext)) return

        NotificationChannels.ensure(appContext)

        val contentIntent = PendingIntent.getActivity(
            appContext,
            NotificationIds.UNREAD_BADGE_REQUEST,
            Intent(appContext, MainActivity::class.java).apply {
                action = Intent.ACTION_VIEW
                flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP
            },
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )

        val title = appContext.resources.getQuantityString(
            R.plurals.notification_unread_badge_title,
            unreadCount,
            unreadCount,
        )

        val notification = NotificationCompat.Builder(appContext, NotificationChannels.UNREAD_BADGE)
            .setSmallIcon(R.drawable.ic_notification)
            .setColor(ContextCompat.getColor(appContext, R.color.notification_accent))
            .setContentTitle(title)
            .setContentText(appContext.getString(R.string.notification_unread_badge_text))
            // What launchers that support numeric badges read. The dot-only ones
            // ignore it and show the presence of an active notification instead.
            .setNumber(unreadCount)
            .setCategory(NotificationCompat.CATEGORY_STATUS)
            .setPriority(NotificationCompat.PRIORITY_LOW)
            // The count is not message content, but it is still the user's mail:
            // keep it off the lock screen.
            .setVisibility(NotificationCompat.VISIBILITY_SECRET)
            .setOnlyAlertOnce(true)
            .setSilent(true)
            .setOngoing(true)
            .setShowWhen(false)
            .setContentIntent(contentIntent)
            .build()

        manager.notify(NotificationIds.UNREAD_BADGE, notification)
    }
}
