package rocks.myburgh.bokyqr.core

/**
 * Offline security anatomy of an [ScanDecision.OpenableUrl].
 *
 * Pure JVM, no network, no side effects. Highlights cleartext HTTP, subdomain spoofing around the
 * registrable domain, known URL shorteners, and optional tracking-parameter stripping.
 */
data class UrlSecurityInfo(
    val isCleartextHttp: Boolean,
    val registrableDomain: String,
    val subdomainPrefix: String?,
    val isShortener: Boolean,
    val shortenerHost: String?,
    val cleanedUrl: String?,
    val strippedParams: List<String>,
)

object UrlInspector {

    private val TWO_LABEL_PUBLIC_SUFFIXES = setOf(
        "co.uk", "org.uk", "ac.uk", "gov.uk",
        "com.au", "net.au", "org.au", "gov.au",
        "co.nz", "co.za", "gov.za",
        "co.jp", "ne.jp", "or.jp",
        "com.br", "com.mx", "com.cn", "com.hk", "com.sg", "com.tw",
        "co.kr", "co.in", "co.il",
        "com.tr", "com.ar", "com.ua", "com.pl",
        "co.id", "com.my", "com.ph", "com.vn", "com.sa", "com.eg", "com.ng", "co.ke",
    )

    private val KNOWN_SHORTENERS = setOf(
        "bit.ly", "bitly.com", "tinyurl.com", "t.co", "goo.gl", "ow.ly", "is.gd", "v.gd",
        "buff.ly", "rb.gy", "cutt.ly", "rebrand.ly", "shorturl.at", "tiny.cc", "qrco.de",
        "qr.ae", "lnkd.in", "amzn.to", "youtu.be", "s.id", "shrtco.de", "clck.ru", "bl.ink",
        "t.ly", "x.co", "dlvr.it", "ift.tt", "wp.me", "aka.ms", "g.co", "goo.su", "dub.sh",
        "dub.co", "short.io", "linktr.ee", "scan.me", "me-qr.com", "qr-code-generator.com",
        "qrfy.com", "flowcode.com",
    )

    private val TRACKING_PREFIXES = listOf("utm_", "hsa_", "mtm_", "pk_", "oly_")

    private val TRACKING_KEYS = setOf(
        "mc_cid", "mc_eid", "fbclid", "gclid", "gbraid", "wbraid", "dclid", "msclkid",
        "twclid", "ttclid", "yclid", "igshid", "igsh", "si", "ref_src", "ref_url", "spm",
        "_ga", "_gl", "_hsenc", "_hsmi", "mkt_tok", "vero_id", "wickedid", "epik", "scid",
        "s_kwcid", "irclickid", "gclsrc", "srsltid",
    )

    private val IPV4_PATTERN = Regex("^\\d{1,3}(?:\\.\\d{1,3}){3}$")

    fun inspect(openable: ScanDecision.OpenableUrl): UrlSecurityInfo {
        val isCleartextHttp = openable.url.startsWith("http://", ignoreCase = true)
        val (prefix, registrable) = splitHost(openable.hostUnicode, openable.hostAscii)
        val normalizedHost = openable.hostAscii.lowercase().removePrefix("www.")
        val shortenerHost = normalizedHost.takeIf { it in KNOWN_SHORTENERS }
        val (cleanedUrl, strippedParams) = stripTrackingParams(openable.url)
        return UrlSecurityInfo(
            isCleartextHttp = isCleartextHttp,
            registrableDomain = registrable,
            subdomainPrefix = prefix,
            isShortener = shortenerHost != null,
            shortenerHost = shortenerHost,
            cleanedUrl = cleanedUrl,
            strippedParams = strippedParams,
        )
    }

    internal fun splitHost(hostUnicode: String, hostAscii: String): Pair<String?, String> {
        if (hostAscii.startsWith("[") || IPV4_PATTERN.matches(hostAscii)) {
            return null to hostUnicode
        }
        val unicodeLabels = hostUnicode.split('.').filter { it.isNotEmpty() }
        val asciiLabels = hostAscii.lowercase().split('.').filter { it.isNotEmpty() }
        if (unicodeLabels.size < 2 || unicodeLabels.size != asciiLabels.size) {
            return null to hostUnicode
        }

        val lastTwoAscii = "${asciiLabels[asciiLabels.size - 2]}.${asciiLabels.last()}"
        val registrableCount = if (lastTwoAscii in TWO_LABEL_PUBLIC_SUFFIXES && unicodeLabels.size >= 3) {
            3
        } else {
            2
        }

        val splitIndex = unicodeLabels.size - registrableCount
        val prefix = if (splitIndex > 0) {
            unicodeLabels.subList(0, splitIndex).joinToString(".")
        } else {
            null
        }
        val registrable = unicodeLabels.subList(splitIndex, unicodeLabels.size).joinToString(".")
        return prefix to registrable
    }

    internal fun stripTrackingParams(url: String): Pair<String?, List<String>> {
        val hashIndex = url.indexOf('#')
        val withoutFragment = if (hashIndex >= 0) url.substring(0, hashIndex) else url
        val fragment = if (hashIndex >= 0) url.substring(hashIndex) else ""

        val queryIndex = withoutFragment.indexOf('?')
        if (queryIndex < 0) return null to emptyList()

        val base = withoutFragment.substring(0, queryIndex)
        val rawQuery = withoutFragment.substring(queryIndex + 1)
        if (rawQuery.isEmpty()) return null to emptyList()

        val kept = mutableListOf<String>()
        val stripped = mutableListOf<String>()
        for (part in rawQuery.split('&')) {
            if (part.isEmpty()) continue
            val eqIndex = part.indexOf('=')
            val rawKey = if (eqIndex >= 0) part.substring(0, eqIndex) else part
            val lowerKey = rawKey.lowercase()
            val isTracker = lowerKey in TRACKING_KEYS || TRACKING_PREFIXES.any { lowerKey.startsWith(it) }
            if (isTracker) {
                stripped += rawKey
            } else {
                kept += part
            }
        }
        if (stripped.isEmpty()) return null to emptyList()

        val candidate = buildString {
            append(base)
            if (kept.isNotEmpty()) {
                append('?')
                append(kept.joinToString("&"))
            }
            append(fragment)
        }
        if (PayloadPolicy.classify(candidate) !is ScanDecision.OpenableUrl) {
            return null to emptyList()
        }
        return candidate to stripped
    }
}
