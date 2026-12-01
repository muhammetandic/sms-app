package com.anttech.smsapp.data.local

/**
 * Canonical form of a phone number, used as the conversation key.
 *
 * Android reports the same number in several shapes: with and without a
 * country code, with spaces or dashes, and as a short code with no `+`. Grouping
 * threads by the raw string splits one person across several conversations, so
 * everything is normalized before it reaches the database.
 */
object AddressNormalizer {

    fun normalize(raw: String): String {
        val trimmed = raw.trim()
        if (trimmed.isEmpty()) return ""

        val hasPlus = trimmed.startsWith("+")
        val hasLetter = trimmed.any { it.isLetter() }
        // Alphanumeric sender IDs (e.g. "BANK-123", "SHOP-123") contain letters.
        // They must not be stripped to digits only, otherwise unrelated senders
        // like "BANK-123" and "SHOP-123" would both become "123" and collide.
        if (hasLetter) {
            return trimmed.lowercase()
        }

        val digits = buildString {
            for (character in trimmed) {
                if (character.isDigit()) append(character)
            }
        }
        if (digits.isEmpty()) return ""

        return if (hasPlus) "+$digits" else digits
    }

    /**
     * Alphanumeric sender ids used by OTPs and service providers have no digits
     * and no `+`, so they fall back to a trimmed, lowercased form.
     */
    fun conversationKey(raw: String): String {
        return normalize(raw)
    }

    /**
     * Conversation key for a set of participants.
     *
     * A single participant keeps its own conversation. Two or more form a group
     * that is its own conversation, keyed on the sorted normalized members so
     * the order a contact list happens to list them in is irrelevant to identity.
     */
    fun groupKey(members: List<String>): String {
        val normalized = members.map { conversationKey(it) }.distinct().sorted()
        return normalized.joinToString(separator = "+")
    }

    /** Splits a comma-joined recipient list back into members, for group sends. */
    fun membersOf(displayAddress: String): List<String> =
        displayAddress
            .split(',')
            .map { it.trim() }
            .filter { it.isNotBlank() }
}