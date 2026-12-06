package com.anttech.smsapp.notify

import android.app.Application
import android.app.Notification
import android.app.NotificationManager
import android.content.Context
import android.content.Intent
import androidx.test.core.app.ApplicationProvider
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config

/**
 * The launcher badge's carrier notification.
 *
 * Android has no direct badge API, so the count only reaches the launcher
 * through an active notification's number on a badge-enabled channel. A test on
 * the notification is therefore the test of the badge.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [33])
class UnreadBadgeNotifierTest {

    private lateinit var application: Application
    private lateinit var context: Context
    private lateinit var manager: NotificationManager

    @Before
    fun setUp() {
        context = ApplicationProvider.getApplicationContext()
        application = context as Application
        manager = context.getSystemService(NotificationManager::class.java)
    }

    private fun posted(): Notification? =
        shadowOf(manager).getNotification(NotificationIds.UNREAD_BADGE)

    private fun grantNotifications() {
        shadowOf(application).grantPermissions(android.Manifest.permission.POST_NOTIFICATIONS)
    }

    @Test
    fun `unread messages post a badge carrying the count`() {
        grantNotifications()

        UnreadBadgeNotifier(context).update(3)

        val notification = requireNotNull(posted()) { "no badge notification posted" }
        assertEquals(3, notification.number)
        assertEquals(
            "3 unread messages",
            notification.extras.getCharSequence(Notification.EXTRA_TITLE).toString(),
        )
        assertEquals(NotificationChannels.UNREAD_BADGE, notification.channelId)
    }

    /**
     * A single unread message reads as a sentence, not "1 unread messages"; the
     * plural resource is the only place that distinction can live.
     */
    @Test
    fun `one unread message uses the singular title`() {
        grantNotifications()

        UnreadBadgeNotifier(context).update(1)

        assertEquals(
            "1 unread message",
            posted()?.extras?.getCharSequence(Notification.EXTRA_TITLE).toString(),
        )
    }

    @Test
    fun `the badge is silent and ongoing so it cannot alert or be swiped stale`() {
        grantNotifications()

        UnreadBadgeNotifier(context).update(2)

        val notification = requireNotNull(posted())
        assertTrue(notification.flags and Notification.FLAG_ONGOING_EVENT != 0)
        assertTrue(notification.flags and Notification.FLAG_ONLY_ALERT_ONCE != 0)
        assertNull("a badge must not carry a sound", notification.sound)
        assertNull("a badge must not vibrate", notification.vibrate)
    }

    @Test
    fun `zero unread cancels the badge`() {
        grantNotifications()
        UnreadBadgeNotifier(context).update(4)
        assertNotNull(posted())

        UnreadBadgeNotifier(context).update(0)

        assertNull(posted())
    }

    @Test
    fun `the badge updates rather than stacking`() {
        grantNotifications()
        val notifier = UnreadBadgeNotifier(context)

        notifier.update(2)
        notifier.update(5)

        assertEquals(5, posted()?.number)
        assertEquals(1, shadowOf(manager).size())
    }

    /**
     * The channel is what makes a launcher render the badge at all, so its
     * badge flag and silent importance are part of the contract.
     */
    @Test
    fun `the badge channel allows badges and stays silent`() {
        grantNotifications()
        NotificationChannels.ensure(context)

        val channel = requireNotNull(manager.getNotificationChannel(NotificationChannels.UNREAD_BADGE))
        assertTrue(channel.canShowBadge())
        assertEquals(NotificationManager.IMPORTANCE_LOW, channel.importance)
    }

    /**
     * No POST_NOTIFICATIONS grant means `notify` would be a silent no-op on API
     * 33+, so the notifier must not even try; the badge simply cannot exist.
     */
    @Test
    fun `without notification permission no badge is posted`() {
        shadowOf(application).denyPermissions(android.Manifest.permission.POST_NOTIFICATIONS)

        UnreadBadgeNotifier(context).update(3)

        assertNull(posted())
    }

    @Test
    fun `the badge tap opens the inbox`() {
        grantNotifications()

        UnreadBadgeNotifier(context).update(1)

        val intent = requireNotNull(shadowOf(requireNotNull(posted()).contentIntent).savedIntent) {
            "badge carried no content intent"
        }
        assertEquals(Intent.ACTION_VIEW, intent.action)
    }
}
