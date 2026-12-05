package rocks.myburgh.bokyqr.core

data class HistoryRecord(
    val payload: String,
    val formatName: String,
    val timestampMillis: Long,
)

/**
 * Pure-Kotlin JSON codec and list operations for opt-in encrypted local scan history and batch CSV
 * export. Zero third-party or Android dependencies so `:core:test` covers every edge case on JVM.
 */
object HistoryCodec {

    fun appendRecord(
        existing: List<HistoryRecord>,
        incoming: HistoryRecord,
        maxItems: Int = MAX_HISTORY_ITEMS,
    ): List<HistoryRecord> {
        if (maxItems <= 0) return emptyList()
        val dedupedTail = if (existing.isNotEmpty() &&
            existing[0].payload == incoming.payload &&
            existing[0].formatName == incoming.formatName
        ) {
            existing.drop(1)
        } else {
            existing
        }
        return (listOf(incoming) + dedupedTail).take(maxItems)
    }

    fun formatBatchCsv(items: List<Pair<String, String>>): String = buildString {
        append("format,payload\n")
        for ((format, payload) in items) {
            append(csvEscape(format))
            append(',')
            append(csvEscape(payload))
            append('\n')
        }
    }

    private fun csvEscape(value: String): String {
        val needsQuotes = value.any { it == ',' || it == '"' || it == '\n' || it == '\r' }
        if (!needsQuotes) return value
        return buildString(value.length + 4) {
            append('"')
            for (ch in value) {
                if (ch == '"') append("\"\"") else append(ch)
            }
            append('"')
        }
    }

    fun encode(records: List<HistoryRecord>): String = buildString {
        append('[')
        records.forEachIndexed { index, record ->
            if (index > 0) append(',')
            append("{\"p\":")
            appendJsonString(this, record.payload)
            append(",\"f\":")
            appendJsonString(this, record.formatName)
            append(",\"t\":")
            append(record.timestampMillis)
            append('}')
        }
        append(']')
    }

    fun decode(json: String): List<HistoryRecord> = runCatching {
        if (json.isBlank()) return emptyList()
        Parser(json).parseArray()
    }.getOrDefault(emptyList())

    private fun appendJsonString(out: StringBuilder, value: String) {
        out.append('"')
        for (ch in value) {
            when (ch) {
                '"' -> out.append("\\\"")
                '\\' -> out.append("\\\\")
                '\b' -> out.append("\\b")
                '\u000C' -> out.append("\\f")
                '\n' -> out.append("\\n")
                '\r' -> out.append("\\r")
                '\t' -> out.append("\\t")
                else -> if (ch.code < 0x20) {
                    out.append("\\u")
                    out.append(ch.code.toString(16).padStart(4, '0'))
                } else {
                    out.append(ch)
                }
            }
        }
        out.append('"')
    }

    private class Parser(private val s: String) {
        private var pos = 0

        fun parseArray(): List<HistoryRecord> {
            skipWs()
            expect('[')
            skipWs()
            val list = mutableListOf<HistoryRecord>()
            if (peek() == ']') {
                pos++
                skipWs()
                require(pos == s.length)
                return list
            }
            while (true) {
                list += parseObject()
                skipWs()
                when (peek()) {
                    ',' -> {
                        pos++
                        skipWs()
                    }
                    ']' -> {
                        pos++
                        break
                    }
                    else -> error("Expected ',' or ']' at $pos")
                }
            }
            skipWs()
            require(pos == s.length)
            return list
        }

        private fun parseObject(): HistoryRecord {
            skipWs()
            expect('{')
            skipWs()
            var payload: String? = null
            var formatName: String? = null
            var timestamp: Long? = null
            if (peek() != '}') {
                while (true) {
                    val key = parseString()
                    skipWs()
                    expect(':')
                    skipWs()
                    when (key) {
                        "p" -> payload = parseString()
                        "f" -> formatName = parseString()
                        "t" -> timestamp = parseLong()
                        else -> skipValue()
                    }
                    skipWs()
                    when (peek()) {
                        ',' -> {
                            pos++
                            skipWs()
                        }
                        '}' -> break
                        else -> error("Expected ',' or '}' at $pos")
                    }
                }
            }
            expect('}')
            return HistoryRecord(
                payload = payload ?: error("Missing payload"),
                formatName = formatName ?: error("Missing format"),
                timestampMillis = timestamp ?: error("Missing timestamp"),
            )
        }

        private fun parseString(): String {
            expect('"')
            val sb = StringBuilder()
            while (pos < s.length) {
                val ch = s[pos++]
                when (ch) {
                    '"' -> return sb.toString()
                    '\\' -> {
                        require(pos < s.length)
                        when (val esc = s[pos++]) {
                            '"' -> sb.append('"')
                            '\\' -> sb.append('\\')
                            '/' -> sb.append('/')
                            'b' -> sb.append('\b')
                            'f' -> sb.append('\u000C')
                            'n' -> sb.append('\n')
                            'r' -> sb.append('\r')
                            't' -> sb.append('\t')
                            'u' -> {
                                require(pos + 4 <= s.length)
                                val hex = s.substring(pos, pos + 4)
                                sb.append(hex.toInt(16).toChar())
                                pos += 4
                            }
                            else -> error("Invalid escape \\$esc")
                        }
                    }
                    else -> sb.append(ch)
                }
            }
            error("Unterminated string")
        }

        private fun parseLong(): Long {
            val start = pos
            if (pos < s.length && s[pos] == '-') pos++
            while (pos < s.length && s[pos].isDigit()) pos++
            require(pos > start)
            return s.substring(start, pos).toLong()
        }

        private fun skipValue() {
            skipWs()
            when (peek()) {
                '"' -> parseString()
                '{' -> {
                    pos++
                    skipWs()
                    if (peek() == '}') {
                        pos++
                        return
                    }
                    while (true) {
                        parseString()
                        skipWs()
                        expect(':')
                        skipValue()
                        skipWs()
                        when (peek()) {
                            ',' -> {
                                pos++
                                skipWs()
                            }
                            '}' -> {
                                pos++
                                return
                            }
                            else -> error("Bad object")
                        }
                    }
                }
                '[' -> {
                    pos++
                    skipWs()
                    if (peek() == ']') {
                        pos++
                        return
                    }
                    while (true) {
                        skipValue()
                        skipWs()
                        when (peek()) {
                            ',' -> {
                                pos++
                                skipWs()
                            }
                            ']' -> {
                                pos++
                                return
                            }
                            else -> error("Bad array")
                        }
                    }
                }
                't' -> {
                    require(s.startsWith("true", pos))
                    pos += 4
                }
                'f' -> {
                    require(s.startsWith("false", pos))
                    pos += 5
                }
                'n' -> {
                    require(s.startsWith("null", pos))
                    pos += 4
                }
                else -> {
                    val start = pos
                    while (pos < s.length && (s[pos].isDigit() || s[pos] in "-+.eE")) pos++
                    require(pos > start)
                }
            }
        }

        private fun skipWs() {
            while (pos < s.length && s[pos].isWhitespace()) pos++
        }

        private fun peek(): Char {
            require(pos < s.length)
            return s[pos]
        }

        private fun expect(expected: Char) {
            require(pos < s.length && s[pos] == expected) { "Expected '$expected' at $pos" }
            pos++
        }
    }
}
