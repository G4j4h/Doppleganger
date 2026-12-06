package com.doppelganger.clone.security

import java.util.Locale

/**
 * Sanitizes user-supplied clone labels and shortcut badge characters before persistence
 * or passing them into OS ShortcutInfo / UI surfaces.
 */
object CloneLabelSanitizer {
    const val MAX_LABEL_CODE_POINTS = 48
    const val MAX_SHORT_LABEL_CODE_POINTS = 24

    private const val DANGLING_TRAILING_CHARS = "([{-–—/:;,•·"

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

    /**
     * Like [label], but a label longer than [maxCodePoints] ends with a clean ellipsis instead of being
     * cut mid-word, so the result is never longer than [maxCodePoints] code points.
     */
    fun ellipsizedLabel(raw: String?, maxCodePoints: Int = MAX_LABEL_CODE_POINTS): String? {
        val cleaned = label(raw, Int.MAX_VALUE) ?: return null
        return ellipsize(cleaned, maxCodePoints).takeIf { it.isNotEmpty() }
    }

    /**
     * Code-point-safe truncation of an already cleaned label. A multi-code-point glyph is never split,
     * an unfinished "(" group and dangling separators are dropped, and "…" marks the cut.
     */
    fun ellipsize(cleaned: String, maxCodePoints: Int): String {
        if (cleaned.isEmpty() || maxCodePoints <= 0) return cleaned
        if (cleaned.codePointCount(0, cleaned.length) <= maxCodePoints) return cleaned
        if (maxCodePoints == 1) {
            return String(Character.toChars(cleaned.codePointAt(0)))
        }

        val endIdx = cleaned.offsetByCodePoints(0, maxCodePoints - 1)
        var prefix = cleaned.substring(0, endIdx).trimEnd()
        // If truncation split an opening parenthesis (e.g. "App Name (Clo"), drop the incomplete group.
        val lastOpen = prefix.lastIndexOf('(')
        val lastClose = prefix.lastIndexOf(')')
        if (lastOpen > lastClose && lastOpen > 0) {
            val beforeParen = prefix.substring(0, lastOpen).trimEnd()
            if (beforeParen.isNotEmpty()) {
                prefix = beforeParen
            }
        }
        prefix = prefix.trimEnd { it.isWhitespace() || it in DANGLING_TRAILING_CHARS }
        if (prefix.isEmpty()) {
            prefix = cleaned.substring(0, endIdx).trimEnd()
        }
        return "$prefix…"
    }

    fun badgeChar(raw: String?): String? {
        val normalized = raw?.trim()?.uppercase(Locale.ROOT) ?: return null
        return normalized.takeIf { BADGE_CHAR_REGEX.matches(it) }
    }
}
