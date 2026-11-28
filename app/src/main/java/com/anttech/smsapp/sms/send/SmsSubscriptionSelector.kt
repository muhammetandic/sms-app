package com.anttech.smsapp.sms.send

/**
 * Decides which subscription a send goes out on.
 *
 * The stored preference wins when it names an active subscription; otherwise the
 * platform's default SMS subscription stands. The active-id predicate is supplied
 * at send time so a removed SIM cannot remain pinned by a stale preference.
 *
 * The validity rule is kept here rather than calling
 * `SubscriptionManager.isValidSubscriptionId`: platform implementations of that
 * helper disagree about id 0 across API levels, and ids here come from
 * `SubscriptionManager.activeSubscriptionInfoList`, which are always positive.
 */
object SmsSubscriptionSelector {

    fun effectiveSubscriptionId(
        preferred: Int?,
        default: Int,
        isActive: (Int) -> Boolean = ::isValidSubscriptionId,
    ): Int =
        if (preferred != null && isValidSubscriptionId(preferred) && isActive(preferred)) {
            preferred
        } else {
            default
        }

    fun isValidSubscriptionId(subscriptionId: Int): Boolean = subscriptionId > 0
}
