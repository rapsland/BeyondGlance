package de.rapsland.huaweiwatch.service

// WhatsApp wraps phone numbers in bidi controls and non-breaking spaces.
internal fun cleanNotificationLabel(value: String) =
    value.filterNot { it.category == CharCategory.FORMAT && it != '\u200D' }.trim()

internal fun looksLikePhoneNumber(text: String): Boolean {
    val value = cleanNotificationLabel(text)
    return value.count { it.isDigit() } >= 4 &&
        value.all { it.isDigit() || it.isWhitespace() || it in "+-().*/#\u2011" }
}

internal fun chatTitle(title: String, sender: String?, group: Boolean, lookup: (String) -> String?): String {
    val original = cleanNotificationLabel(title)
    val candidate = cleanNotificationLabel(sender.orEmpty())
    if (original.isNotEmpty() && !looksLikePhoneNumber(original)) return original
    if (!group && candidate.isNotEmpty() && !looksLikePhoneNumber(candidate)) return candidate
    val number = original.ifEmpty { candidate }
    if (!looksLikePhoneNumber(number)) return number
    return lookup(number)?.takeUnless { it.isBlank() || looksLikePhoneNumber(it) } ?: number
}
