package com.anttech.smsapp.ui

import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale

/**
 * Timestamp formatting for the conversation list and thread view.
 *
 * Timezone-aware and locale-aware via [java.time], so this stays correct
 * regardless of the device locale. Deliberately free of Android types so the
 * formatting rules can be tested on the JVM.
 */
object TimeFormat {

    private fun timeOfDay(locale: Locale): DateTimeFormatter = DateTimeFormatter.ofPattern("HH:mm", locale)
    private fun dayAndMonth(locale: Locale): DateTimeFormatter = DateTimeFormatter.ofPattern("d MMM", locale)
    private fun dayAndYear(locale: Locale): DateTimeFormatter = DateTimeFormatter.ofPattern("d MMM yyyy", locale)

    /**
     * The device zone, read once by a caller that formats a batch of timestamps.
     *
     * [ZoneId.systemDefault] is not free: it resolves and copies the default
     * `TimeZone` on every call, and a thread or inbox formats one timestamp per
     * row. Callers that loop resolve it here once and pass it in as `zone`, so
     * the whole batch shares one lookup instead of one per row.
     */
    fun defaultZone(): ZoneId = ZoneId.systemDefault()

    /**
     * The device locale, read once by a caller that formats a batch of timestamps.
     *
     * The locale can change while the process is alive (e.g. system language
     * switch). Callers that loop resolve it here once and pass it in as `locale`,
     * so the whole batch shares one lookup and respects the current locale.
     */
    fun defaultLocale(): Locale = Locale.getDefault()

    /**
     * Short label for a conversation row: time today, otherwise a date.
     *
     * [todayLabel] overrides the time-of-day shown for today when a caller wants
     * the "Today" word instead; [yesterdayLabel] is the localised form of the
     * hardcoded default and is what the conversation lists pass in, so a Turkish
     * device reads "Dün" rather than "Yesterday". The defaults keep plain-JVM
     * tests working without a resource context. [zone] defaults to the device
     * zone for a single call; a caller formatting a whole list passes one in.
     * [locale] defaults to the device locale for a single call; a caller formatting
     * a whole list passes one in.
     */
    fun conversationTimestamp(
        timestampMillis: Long,
        nowMillis: Long = System.currentTimeMillis(),
        todayLabel: String? = null,
        yesterdayLabel: String = "Yesterday",
        zone: ZoneId = ZoneId.systemDefault(),
        locale: Locale = Locale.getDefault(),
    ): String {
        val moment = Instant.ofEpochMilli(timestampMillis).atZone(zone)
        val today = Instant.ofEpochMilli(nowMillis).atZone(zone).toLocalDate()

        return when (moment.toLocalDate()) {
            today -> todayLabel ?: timeOfDay(locale).format(moment)
            today.minusDays(1) -> yesterdayLabel
            else -> if (moment.year == today.year) {
                dayAndMonth(locale).format(moment)
            } else {
                dayAndYear(locale).format(moment)
            }
        }
    }

    /** Full timestamp shown inside a thread. */
    fun messageTimestamp(
        timestampMillis: Long,
        nowMillis: Long = System.currentTimeMillis(),
        zone: ZoneId = ZoneId.systemDefault(),
        locale: Locale = Locale.getDefault(),
    ): String {
        val moment = Instant.ofEpochMilli(timestampMillis).atZone(zone)
        val now = Instant.ofEpochMilli(nowMillis).atZone(zone)

        return if (moment.toLocalDate() == now.toLocalDate()) {
            timeOfDay(locale).format(moment)
        } else {
            "${dayAndMonth(locale).format(moment)}, ${timeOfDay(locale).format(moment)}"
        }
    }

    /**
     * Label for a date separator row in a thread or conversation list.
     *
     * [todayLabel] and [yesterdayLabel] come from string resources in the caller
     * so the strings are localised. The default values keep plain-JVM tests
     * working without a resource context.
     */
    fun dateSeparator(
        timestampMillis: Long,
        nowMillis: Long = System.currentTimeMillis(),
        todayLabel: String = "Today",
        yesterdayLabel: String = "Yesterday",
        zone: ZoneId = ZoneId.systemDefault(),
        locale: Locale = Locale.getDefault(),
    ): String {
        val date = Instant.ofEpochMilli(timestampMillis).atZone(zone).toLocalDate()
        val today = Instant.ofEpochMilli(nowMillis).atZone(zone).toLocalDate()

        return when {
            date == today -> todayLabel
            date == today.minusDays(1) -> yesterdayLabel
            date.year == today.year -> dayAndMonth(locale).format(date)
            else -> dayAndYear(locale).format(date)
        }
    }

    /** True when the message is recent enough to group under a single day header. */
    fun isSameDay(
        firstMillis: Long,
        secondMillis: Long,
        zone: ZoneId = ZoneId.systemDefault(),
    ): Boolean {
        val first = Instant.ofEpochMilli(firstMillis).atZone(zone).toLocalDate()
        val second = Instant.ofEpochMilli(secondMillis).atZone(zone).toLocalDate()
        return first == second
    }
}