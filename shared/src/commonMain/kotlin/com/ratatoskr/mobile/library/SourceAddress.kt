package com.ratatoskr.mobile.library

private val WEB_ADDRESS = Regex("""https?://([^/?#]+)([/?#].*)?""", RegexOption.IGNORE_CASE)

/**
 * The address when the system browser may open it, or null when it stays text. An address with a user part is
 * refused, because `https://known.test@other.test` opens another host than the one it seems to name.
 */
internal fun openableSourceAddress(address: String): String? {
    if (address.any { it.isWhitespace() || it.isISOControl() || it == '\\' }) return null
    val authority = WEB_ADDRESS.matchEntire(address)?.groupValues?.get(1) ?: return null
    return address.takeUnless { '@' in authority || authority.startsWith(':') }
}
