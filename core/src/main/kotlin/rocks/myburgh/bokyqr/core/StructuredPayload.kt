package rocks.myburgh.bokyqr.core

import java.nio.charset.StandardCharsets

/**
 * Read-only structured representations of common non-URL QR payloads.
 *
 * None of these grant any launch capability: `PayloadPolicy` still keeps them `DisplayOnly`, and
 * the UI only displays their fields safely with per-field Copy buttons.
 */
sealed interface StructuredPayload {
    data class Wifi(
        val ssid: String,
        val security: String,
        val password: String?,
        val hidden: Boolean,
    ) : StructuredPayload

    data class Contact(
        val name: String?,
        val org: String?,
        val title: String?,
        val phones: List<String>,
        val emails: List<String>,
        val urls: List<String>,
        val note: String?,
    ) : StructuredPayload

    data class OtpAuth(
        val otpType: String,
        val label: String,
        val issuer: String?,
        val secret: String?,
        val algorithm: String?,
        val digits: String?,
        val period: String?,
    ) : StructuredPayload

    data class Email(
        val to: String,
        val subject: String?,
        val body: String?,
    ) : StructuredPayload

    data class Phone(val number: String) : StructuredPayload

    data class Sms(
        val number: String,
        val message: String?,
    ) : StructuredPayload

    data class Geo(
        val latitude: String,
        val longitude: String,
        val query: String?,
    ) : StructuredPayload
}

enum class WifiSecurity(val code: String, val label: String) {
    WPA("WPA", "WPA/WPA2/WPA3"),
    WEP("WEP", "WEP"),
    NOPASS("nopass", "Open (no password)"),
}

object WifiQrFormatter {
    fun format(ssid: String, security: WifiSecurity, password: String, hidden: Boolean): String = buildString {
        append("WIFI:T:")
        append(security.code)
        append(";S:")
        append(escape(ssid))
        append(';')
        if (security != WifiSecurity.NOPASS && password.isNotEmpty()) {
            append("P:")
            append(escape(password))
            append(';')
        }
        if (hidden) {
            append("H:true;")
        }
        append(';')
    }

    private fun escape(value: String): String = buildString(value.length) {
        for (ch in value) {
            when (ch) {
                '\\', ';', ',', ':', '"' -> {
                    append('\\')
                    append(ch)
                }
                else -> append(ch)
            }
        }
    }
}

object StructuredPayloadParser {

    fun parse(raw: String): StructuredPayload? = runCatching {
        val trimmed = raw.trim()
        if (trimmed.isEmpty()) return null
        when {
            trimmed.startsWith("WIFI:", ignoreCase = true) -> parseWifi(trimmed)
            trimmed.startsWith("BEGIN:VCARD", ignoreCase = true) -> parseVCard(trimmed)
            trimmed.startsWith("MECARD:", ignoreCase = true) -> parseMeCard(trimmed)
            trimmed.startsWith("otpauth://", ignoreCase = true) -> parseOtpAuth(trimmed)
            trimmed.startsWith("mailto:", ignoreCase = true) -> parseMailto(trimmed)
            trimmed.startsWith("MATMSG:", ignoreCase = true) -> parseMatmsg(trimmed)
            trimmed.startsWith("tel:", ignoreCase = true) -> parseTel(trimmed)
            trimmed.startsWith("smsto:", ignoreCase = true) -> parseSmsTo(trimmed)
            trimmed.startsWith("sms:", ignoreCase = true) -> parseSms(trimmed)
            trimmed.startsWith("geo:", ignoreCase = true) -> parseGeo(trimmed)
            else -> null
        }
    }.getOrNull()

    private fun parseWifi(raw: String): StructuredPayload.Wifi? {
        val body = raw.substring(5)
        val tokens = splitEscaped(body, ';')
        var ssid: String? = null
        var security = "nopass"
        var password: String? = null
        var hidden = false
        for (token in tokens) {
            if (token.isEmpty()) continue
            val colon = token.indexOf(':')
            if (colon <= 0) continue
            val key = token.substring(0, colon).uppercase()
            val value = unescapeZxing(token.substring(colon + 1))
            when (key) {
                "S" -> ssid = value
                "T" -> security = value.ifBlank { "nopass" }
                "P" -> password = value
                "H" -> hidden = value.equals("true", ignoreCase = true)
            }
        }
        val finalSsid = ssid?.takeIf { it.isNotEmpty() } ?: return null
        return StructuredPayload.Wifi(
            ssid = finalSsid,
            security = security,
            password = password?.takeIf { it.isNotEmpty() },
            hidden = hidden,
        )
    }

    private fun parseVCard(raw: String): StructuredPayload.Contact? {
        val unfolded = raw.replace(Regex("\\r?\\n[ \\t]"), "")
        val lines = unfolded.split(Regex("\\r?\\n"))
        var fn: String? = null
        var nName: String? = null
        var org: String? = null
        var title: String? = null
        val phones = mutableListOf<String>()
        val emails = mutableListOf<String>()
        val urls = mutableListOf<String>()
        var note: String? = null

        for (line in lines) {
            if (line.isBlank()) continue
            val colon = indexOfUnescaped(line, ':')
            if (colon <= 0) continue
            val left = line.substring(0, colon)
            val rawValue = line.substring(colon + 1)
            val propName = left.substringBefore(';').substringAfterLast('.').uppercase()
            when (propName) {
                "BEGIN", "END", "VERSION" -> Unit
                "FN" -> fn = unescapeVCard(rawValue).ifBlank { fn }
                "N" -> {
                    val parts = splitEscaped(rawValue, ';').map { unescapeVCard(it).trim() }.filter { it.isNotEmpty() }
                    if (parts.isNotEmpty()) {
                        val given = parts.getOrNull(1).orEmpty()
                        val family = parts.getOrNull(0).orEmpty()
                        val combined = listOf(given, family).filter { it.isNotEmpty() }.joinToString(" ")
                        nName = combined.ifBlank { parts.joinToString(" ") }
                    }
                }
                "ORG" -> org = splitEscaped(rawValue, ';')
                    .map { unescapeVCard(it).trim() }
                    .filter { it.isNotEmpty() }
                    .joinToString(" · ")
                    .ifBlank { null }
                "TITLE" -> title = unescapeVCard(rawValue).ifBlank { null }
                "TEL" -> unescapeVCard(rawValue).trim().takeIf { it.isNotEmpty() }?.let { phones += it }
                "EMAIL" -> unescapeVCard(rawValue).trim().takeIf { it.isNotEmpty() }?.let { emails += it }
                "URL" -> unescapeVCard(rawValue).trim().takeIf { it.isNotEmpty() }?.let { urls += it }
                "NOTE" -> note = unescapeVCard(rawValue).ifBlank { null }
            }
        }
        val name = fn ?: nName
        if (name == null && org == null && phones.isEmpty() && emails.isEmpty() && urls.isEmpty() && note == null) {
            return null
        }
        return StructuredPayload.Contact(
            name = name,
            org = org,
            title = title,
            phones = phones,
            emails = emails,
            urls = urls,
            note = note,
        )
    }

    private fun parseMeCard(raw: String): StructuredPayload.Contact? {
        val body = raw.substring(7)
        val tokens = splitEscaped(body, ';')
        var name: String? = null
        var org: String? = null
        val phones = mutableListOf<String>()
        val emails = mutableListOf<String>()
        val urls = mutableListOf<String>()
        var note: String? = null
        for (token in tokens) {
            if (token.isEmpty()) continue
            val colon = token.indexOf(':')
            if (colon <= 0) continue
            val key = token.substring(0, colon).uppercase()
            val value = unescapeZxing(token.substring(colon + 1)).trim()
            if (value.isEmpty()) continue
            when (key) {
                "N" -> name = value.split(',').reversed().map { it.trim() }.filter { it.isNotEmpty() }.joinToString(" ").ifBlank { value }
                "ORG" -> org = value
                "TEL" -> phones += value
                "EMAIL" -> emails += value
                "URL" -> urls += value
                "NOTE" -> note = value
            }
        }
        if (name == null && org == null && phones.isEmpty() && emails.isEmpty() && urls.isEmpty() && note == null) {
            return null
        }
        return StructuredPayload.Contact(name, org, null, phones, emails, urls, note)
    }

    private fun parseOtpAuth(raw: String): StructuredPayload.OtpAuth? {
        val rest = raw.substring("otpauth://".length)
        val slash = rest.indexOf('/')
        if (slash <= 0) return null
        val type = rest.substring(0, slash).lowercase()
        if (type != "totp" && type != "hotp") return null

        val afterType = rest.substring(slash + 1)
        val qIdx = afterType.indexOf('?')
        val rawLabel = if (qIdx >= 0) afterType.substring(0, qIdx) else afterType
        val label = safeUrlDecode(rawLabel).ifBlank { return null }

        val query = if (qIdx >= 0) parseQuery(afterType.substring(qIdx + 1)) else emptyMap()
        val issuer = query["issuer"]?.ifBlank { null }
        val secret = query["secret"]?.ifBlank { null }
        val algorithm = query["algorithm"]?.ifBlank { null }
        val digits = query["digits"]?.ifBlank { null }
        val period = query["period"]?.ifBlank { null }
        return StructuredPayload.OtpAuth(
            otpType = type.uppercase(),
            label = label,
            issuer = issuer,
            secret = secret,
            algorithm = algorithm,
            digits = digits,
            period = period,
        )
    }

    private fun parseMailto(raw: String): StructuredPayload.Email? {
        val rest = raw.substring("mailto:".length)
        val qIdx = rest.indexOf('?')
        val to = safeUrlDecode(if (qIdx >= 0) rest.substring(0, qIdx) else rest).trim()
        val query = if (qIdx >= 0) parseQuery(rest.substring(qIdx + 1)) else emptyMap()
        val subject = query["subject"]?.ifBlank { null }
        val body = query["body"]?.ifBlank { null }
        if (to.isEmpty() && subject == null && body == null) return null
        return StructuredPayload.Email(to = to, subject = subject, body = body)
    }

    private fun parseMatmsg(raw: String): StructuredPayload.Email? {
        val body = raw.substring("MATMSG:".length)
        var to = ""
        var subject: String? = null
        var msgBody: String? = null
        for (token in splitEscaped(body, ';')) {
            if (token.isEmpty()) continue
            val colon = token.indexOf(':')
            if (colon <= 0) continue
            val key = token.substring(0, colon).uppercase()
            val value = unescapeZxing(token.substring(colon + 1))
            when (key) {
                "TO" -> to = value.trim()
                "SUB" -> subject = value.ifBlank { null }
                "BODY" -> msgBody = value.ifBlank { null }
            }
        }
        if (to.isEmpty() && subject == null && msgBody == null) return null
        return StructuredPayload.Email(to = to, subject = subject, body = msgBody)
    }

    private fun parseTel(raw: String): StructuredPayload.Phone? {
        val number = safeUrlDecode(raw.substring("tel:".length)).trim()
        return if (number.isNotEmpty()) StructuredPayload.Phone(number) else null
    }

    private fun parseSmsTo(raw: String): StructuredPayload.Sms? {
        val rest = raw.substring("smsto:".length)
        val colon = rest.indexOf(':')
        val number = (if (colon >= 0) rest.substring(0, colon) else rest).trim()
        val message = if (colon >= 0) rest.substring(colon + 1).ifBlank { null } else null
        if (number.isEmpty() && message == null) return null
        return StructuredPayload.Sms(number = number, message = message)
    }

    private fun parseSms(raw: String): StructuredPayload.Sms? {
        val rest = raw.substring("sms:".length)
        val qIdx = rest.indexOf('?')
        val number = safeUrlDecode(if (qIdx >= 0) rest.substring(0, qIdx) else rest).trim()
        val query = if (qIdx >= 0) parseQuery(rest.substring(qIdx + 1)) else emptyMap()
        val message = query["body"]?.ifBlank { null }
        if (number.isEmpty() && message == null) return null
        return StructuredPayload.Sms(number = number, message = message)
    }

    private fun parseGeo(raw: String): StructuredPayload.Geo? {
        val rest = raw.substring("geo:".length)
        val qIdx = rest.indexOf('?')
        val coordsPart = if (qIdx >= 0) rest.substring(0, qIdx) else rest
        val query = if (qIdx >= 0) parseQuery(rest.substring(qIdx + 1)) else emptyMap()
        val parts = coordsPart.split(',')
        if (parts.size < 2) return null
        val lat = parts[0].trim()
        val lon = parts[1].substringBefore(';').trim()
        if (lat.toDoubleOrNull() == null || lon.toDoubleOrNull() == null) return null
        return StructuredPayload.Geo(lat, lon, query["q"]?.ifBlank { null })
    }

    private fun parseQuery(query: String): Map<String, String> {
        val map = linkedMapOf<String, String>()
        for (pair in query.split('&')) {
            if (pair.isEmpty()) continue
            val eq = pair.indexOf('=')
            val key = safeUrlDecode(if (eq >= 0) pair.substring(0, eq) else pair).lowercase()
            val value = if (eq >= 0) safeUrlDecode(pair.substring(eq + 1)) else ""
            if (key.isNotEmpty() && key !in map) {
                map[key] = value
            }
        }
        return map
    }

    /** Percent-decoding that handles malformed `%` sequences as literal characters instead of throwing. */
    private fun safeUrlDecode(input: String): String {
        val out = java.io.ByteArrayOutputStream(input.length)
        var i = 0
        while (i < input.length) {
            val ch = input[i]
            when {
                ch == '%' && i + 2 < input.length -> {
                    val hi = Character.digit(input[i + 1], 16)
                    val lo = Character.digit(input[i + 2], 16)
                    if (hi >= 0 && lo >= 0) {
                        out.write((hi shl 4) or lo)
                        i += 3
                    } else {
                        out.write(ch.code)
                        i++
                    }
                }
                else -> {
                    val bytes = ch.toString().toByteArray(StandardCharsets.UTF_8)
                    out.write(bytes)
                    i++
                }
            }
        }
        return String(out.toByteArray(), StandardCharsets.UTF_8)
    }

    private fun splitEscaped(input: String, delimiter: Char): List<String> {
        val result = mutableListOf<String>()
        val current = StringBuilder()
        var i = 0
        while (i < input.length) {
            val ch = input[i]
            if (ch == '\\' && i + 1 < input.length) {
                current.append(ch)
                current.append(input[i + 1])
                i += 2
            } else if (ch == delimiter) {
                result += current.toString()
                current.setLength(0)
                i++
            } else {
                current.append(ch)
                i++
            }
        }
        if (current.isNotEmpty()) {
            result += current.toString()
        }
        return result
    }

    private fun indexOfUnescaped(input: String, target: Char): Int {
        var i = 0
        while (i < input.length) {
            val ch = input[i]
            if (ch == '\\' && i + 1 < input.length) {
                i += 2
            } else if (ch == target) {
                return i
            } else {
                i++
            }
        }
        return -1
    }

    private fun unescapeZxing(value: String): String {
        val out = StringBuilder(value.length)
        var i = 0
        while (i < value.length) {
            val ch = value[i]
            if (ch == '\\' && i + 1 < value.length) {
                out.append(value[i + 1])
                i += 2
            } else {
                out.append(ch)
                i++
            }
        }
        return out.toString()
    }

    private fun unescapeVCard(value: String): String {
        val out = StringBuilder(value.length)
        var i = 0
        while (i < value.length) {
            val ch = value[i]
            if (ch == '\\' && i + 1 < value.length) {
                when (val next = value[i + 1]) {
                    'n', 'N' -> out.append('\n')
                    else -> out.append(next)
                }
                i += 2
            } else {
                out.append(ch)
                i++
            }
        }
        return out.toString()
    }
}
