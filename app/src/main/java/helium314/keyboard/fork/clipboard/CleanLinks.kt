// SPDX-License-Identifier: GPL-3.0-only
package helium314.keyboard.fork.clipboard

/**
 * Fork: strips tracking parameters (utm_source, fbclid, si and the like) from the links in a copied
 * text, before the keyboard keeps it or types it. Only parameters that never change where a link goes.
 */
object CleanLinks {
    private val URL = Regex("https?://[^\\s<>\"']+", RegexOption.IGNORE_CASE)
    private val ANYWHERE = setOf(
        "fbclid", "gclid", "dclid", "gbraid", "wbraid", "msclkid", "yclid", "twclid", "ttclid", "li_fat_id",
        "mc_cid", "mc_eid", "igshid", "igsh", "_hsenc", "_hsmi", "mkt_tok", "oly_anon_id", "oly_enc_id", "vero_id",
        "rb_clickid", "s_cid", "ref_src", "ref_url",
    )
    /** Short names that mean tracking only on these sites. */
    private val PER_SITE = mapOf(
        "youtube.com" to setOf("si", "feature", "pp"),
        "youtu.be" to setOf("si", "feature"),
        "spotify.com" to setOf("si", "context"),
        "x.com" to setOf("s", "t"),
        "twitter.com" to setOf("s", "t"),
        "instagram.com" to setOf("img_index"),
        "amazon.com" to setOf("ref", "pd_rd_r", "pd_rd_w", "pd_rd_wg", "pf_rd_p", "pf_rd_r", "psc"),
        "reddit.com" to setOf("share_id", "rdt"),
        "tiktok.com" to setOf("_r", "_t", "is_from_webapp", "sender_device"),
        "linkedin.com" to setOf("trk", "trackingId", "lipi"),
    )

    /** [text] with the tracking parameters taken out of each link in it. */
    fun clean(text: String): String {
        if (!text.contains("://")) return text
        return URL.replace(text) { match ->
            // a full stop or bracket right after a link ends the sentence, not the link
            val url = match.value.trimEnd('.', ',', ';', ':', '!', '?', ')')
            cleanUrl(url) + match.value.substring(url.length)
        }
    }

    private fun cleanUrl(url: String): String {
        val query = url.indexOf('?').takeIf { it >= 0 } ?: return url
        val fragment = url.indexOf('#', query).takeIf { it >= 0 } ?: url.length
        val host = url.substringAfter("://").substringBefore('/').substringBefore('?').substringBefore(':').lowercase()
        val siteParams = PER_SITE.entries.filter { (site, _) -> host == site || host.endsWith(".$site") }.flatMap { it.value }.toSet()
        val params = url.substring(query + 1, fragment).split('&')
        val kept = params.filter { param ->
            val name = param.substringBefore('=')
            name.isNotEmpty() && !name.startsWith("utm_", ignoreCase = true) && name.lowercase() !in ANYWHERE && name !in siteParams
        }
        if (kept.size == params.size) return url
        val rest = if (kept.isEmpty()) "" else "?" + kept.joinToString("&")
        return url.substring(0, query) + rest + url.substring(fragment)
    }
}
