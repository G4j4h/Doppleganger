package com.doppelganger.clone.security

import java.util.Locale

/**
 * Sanitizes user-supplied clone labels and shortcut badge characters before persistence
 * or passing them into OS ShortcutInfo / UI surfaces.
 */
object CloneLabelSanitizer {
    const val MAX_LABEL_CODE_POINTS = 48
    const val MAX_SHORT_LABEL_CODE_POINTS = 24

    private val CONTROL_OR_FORMAT = Regex("[\\p{Cc}\\p{Cf}]")
    private val BADGE_CHAR_REGEX = Regex("^[A-Z0-9]$")

    fun label(raw: String?, maxCodePoints: Int = MAX_LABEL_CODE_POINTS): String? {
        if (raw == null || maxCodePoints <= 0) return null
        val cleaned = CONTROL_OR_FORMAT.replace(raw, "").trim()
        if (cleaned.isEmpty()) return null
        val capped = if (cleaned.codePointCount(0, cleaned.length) > maxCodePoints) {
            val endIndex = cleaned.offsetByCodePoints(0, maxCodePoints)
            cleaned.substring(0, endIndex).trimEnd()
        } else {
            cleaned
        }
        return capped.takeIf { it.isNotEmpty() }
    }

    fun badgeChar(raw: String?): String? {
        val normalized = raw?.trim()?.uppercase(Locale.ROOT) ?: return null
        return normalized.takeIf { BADGE_CHAR_REGEX.matches(it) }
    }
}
