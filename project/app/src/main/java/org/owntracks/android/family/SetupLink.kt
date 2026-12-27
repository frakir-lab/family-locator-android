package org.owntracks.android.family

import java.net.URI

/**
 * Family Locator setup links look like `https://<family site>/setup/<32-character token>`. Only links
 * to the family's own site are accepted, so a link from anywhere else can't point the app at another
 * server.
 */
object SetupLink {
  private val TOKEN = Regex("^[A-Za-z0-9_-]{32}$")
  private val HTTPS_URL = Regex("https://\\S+", RegexOption.IGNORE_CASE)

  /**
   * The setup token in [text], or null. [text] may be the link itself or a pasted message that
   * contains it.
   */
  fun token(text: String?, allowedHost: String): String? {
    val candidate = text?.trim()?.let { HTTPS_URL.find(it)?.value } ?: return null
    val uri =
        try {
          URI(candidate.trimEnd('.', ',', ')', '!', '?'))
        } catch (_: Exception) {
          return null
        }
    if (!uri.scheme.equals("https", ignoreCase = true)) return null
    if (!uri.host.equals(allowedHost, ignoreCase = true)) return null
    if (uri.port != -1 && uri.port != 443) return null
    val parts = uri.path?.trim('/')?.split('/') ?: return null
    if (parts.size != 2 || parts[0] != "setup") return null
    return parts[1].takeIf { TOKEN.matches(it) }
  }
}
