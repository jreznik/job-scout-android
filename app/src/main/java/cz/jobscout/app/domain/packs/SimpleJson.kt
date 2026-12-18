package cz.jobscout.app.domain.packs

/**
 * Lightweight, dependency-free RFC 8259 JSON parser & canonical serializer.
 * Pure Kotlin (GPLv3-safe, works identically on Android runtime and JVM unit tests).
 */
sealed class JsonValue {
    data class Obj(val entries: Map<String, JsonValue>) : JsonValue() {
        fun string(key: String): String? = (entries[key] as? Str)?.value
        fun int(key: String): Int? = (entries[key] as? Num)?.value?.toInt()
        fun long(key: String): Long? = (entries[key] as? Num)?.value?.toLong()
        fun double(key: String): Double? = (entries[key] as? Num)?.value
        fun bool(key: String): Boolean? = (entries[key] as? Bool)?.value
        fun obj(key: String): Obj? = entries[key] as? Obj
        fun arr(key: String): Arr? = entries[key] as? Arr
        fun stringList(key: String): List<String> =
            (entries[key] as? Arr)?.items?.mapNotNull { (it as? Str)?.value } ?: emptyList()
        fun stringMap(key: String): Map<String, String> {
            val o = entries[key] as? Obj ?: return emptyMap()
            return o.entries.mapNotNull { (k, v) ->
                when (v) {
                    is Str -> k to v.value
                    is Num -> k to (if (v.value % 1.0 == 0.0) v.value.toLong().toString() else v.value.toString())
                    is Bool -> k to v.value.toString()
                    else -> null
                }
            }.toMap()
        }
    }

    data class Arr(val items: List<JsonValue>) : JsonValue()
    data class Str(val value: String) : JsonValue()
    data class Num(val value: Double) : JsonValue()
    data class Bool(val value: Boolean) : JsonValue()
    data object Null : JsonValue()

    fun toCanonicalJson(excludeTopLevelKey: String? = null): String = buildString {
        appendCanonical(this@JsonValue, this, excludeTopLevelKey, isTopLevel = true)
    }

    companion object {
        private fun appendCanonical(
            value: JsonValue,
            sb: StringBuilder,
            excludeTopLevelKey: String?,
            isTopLevel: Boolean
        ) {
            when (value) {
                is Obj -> {
                    sb.append('{')
                    val keys = value.entries.keys
                        .filter { !(isTopLevel && it == excludeTopLevelKey) }
                        .sorted()
                    keys.forEachIndexed { idx, k ->
                        if (idx > 0) sb.append(',')
                        appendEscapedString(k, sb)
                        sb.append(':')
                        appendCanonical(value.entries.getValue(k), sb, excludeTopLevelKey, false)
                    }
                    sb.append('}')
                }
                is Arr -> {
                    sb.append('[')
                    value.items.forEachIndexed { idx, item ->
                        if (idx > 0) sb.append(',')
                        appendCanonical(item, sb, excludeTopLevelKey, false)
                    }
                    sb.append(']')
                }
                is Str -> appendEscapedString(value.value, sb)
                is Num -> {
                    if (value.value % 1.0 == 0.0 && value.value >= Long.MIN_VALUE && value.value <= Long.MAX_VALUE) {
                        sb.append(value.value.toLong())
                    } else {
                        sb.append(value.value)
                    }
                }
                is Bool -> sb.append(value.value)
                is Null -> sb.append("null")
            }
        }

        private fun appendEscapedString(s: String, sb: StringBuilder) {
            sb.append('"')
            for (ch in s) {
                when (ch) {
                    '"' -> sb.append("\\\"")
                    '\\' -> sb.append("\\\\")
                    '\b' -> sb.append("\\b")
                    '\u000C' -> sb.append("\\f")
                    '\n' -> sb.append("\\n")
                    '\r' -> sb.append("\\r")
                    '\t' -> sb.append("\\t")
                    else -> {
                        if (ch.code < 0x20) {
                            sb.append(String.format("\\u%04x", ch.code))
                        } else {
                            sb.append(ch)
                        }
                    }
                }
            }
            sb.append('"')
        }
    }
}

class JsonParseException(message: String) : IllegalArgumentException(message)

object SimpleJson {
    fun parse(input: String): JsonValue {
        val parser = Parser(input)
        val result = parser.parseValue()
        parser.skipWhitespace()
        if (!parser.isAtEnd()) {
            throw JsonParseException("Unexpected trailing character at index ${parser.pos}")
        }
        return result
    }

    fun parseObjectOrNull(input: String): JsonValue.Obj? =
        runCatching { parse(input) as? JsonValue.Obj }.getOrNull()

    private class Parser(private val s: String) {
        var pos = 0

        fun isAtEnd(): Boolean = pos >= s.length

        fun skipWhitespace() {
            while (pos < s.length && s[pos].isWhitespace()) pos++
        }

        fun parseValue(): JsonValue {
            skipWhitespace()
            if (isAtEnd()) throw JsonParseException("Unexpected end of JSON")
            return when (val ch = s[pos]) {
                '{' -> parseObject()
                '[' -> parseArray()
                '"' -> JsonValue.Str(parseString())
                't', 'f' -> parseBoolean()
                'n' -> parseNull()
                '-', in '0'..'9' -> parseNumber()
                else -> throw JsonParseException("Unexpected character '$ch' at index $pos")
            }
        }

        private fun parseObject(): JsonValue.Obj {
            pos++ // '{'
            skipWhitespace()
            val map = LinkedHashMap<String, JsonValue>()
            if (pos < s.length && s[pos] == '}') {
                pos++
                return JsonValue.Obj(map)
            }
            while (true) {
                skipWhitespace()
                if (isAtEnd() || s[pos] != '"') {
                    throw JsonParseException("Expected string key at index $pos")
                }
                val key = parseString()
                skipWhitespace()
                if (isAtEnd() || s[pos] != ':') {
                    throw JsonParseException("Expected ':' after key '$key' at index $pos")
                }
                pos++
                val value = parseValue()
                map[key] = value
                skipWhitespace()
                if (isAtEnd()) throw JsonParseException("Unterminated object")
                when (s[pos]) {
                    ',' -> pos++
                    '}' -> {
                        pos++
                        return JsonValue.Obj(map)
                    }
                    else -> throw JsonParseException("Expected ',' or '}' at index $pos")
                }
            }
        }

        private fun parseArray(): JsonValue.Arr {
            pos++ // '['
            skipWhitespace()
            val list = ArrayList<JsonValue>()
            if (pos < s.length && s[pos] == ']') {
                pos++
                return JsonValue.Arr(list)
            }
            while (true) {
                list.add(parseValue())
                skipWhitespace()
                if (isAtEnd()) throw JsonParseException("Unterminated array")
                when (s[pos]) {
                    ',' -> pos++
                    ']' -> {
                        pos++
                        return JsonValue.Arr(list)
                    }
                    else -> throw JsonParseException("Expected ',' or ']' at index $pos")
                }
            }
        }

        private fun parseString(): String {
            pos++ // '"'
            val sb = StringBuilder()
            while (pos < s.length) {
                val ch = s[pos++]
                when (ch) {
                    '"' -> return sb.toString()
                    '\\' -> {
                        if (isAtEnd()) throw JsonParseException("Unterminated escape sequence")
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
                                if (pos + 4 > s.length) throw JsonParseException("Invalid unicode escape")
                                val hex = s.substring(pos, pos + 4)
                                val code = hex.toIntOrNull(16)
                                    ?: throw JsonParseException("Invalid unicode hex: $hex")
                                sb.append(code.toChar())
                                pos += 4
                            }
                            else -> throw JsonParseException("Unknown escape \\$esc")
                        }
                    }
                    else -> sb.append(ch)
                }
            }
            throw JsonParseException("Unterminated string")
        }

        private fun parseBoolean(): JsonValue.Bool {
            return if (s.startsWith("true", pos)) {
                pos += 4
                JsonValue.Bool(true)
            } else if (s.startsWith("false", pos)) {
                pos += 5
                JsonValue.Bool(false)
            } else {
                throw JsonParseException("Invalid boolean at index $pos")
            }
        }

        private fun parseNull(): JsonValue.Null {
            if (s.startsWith("null", pos)) {
                pos += 4
                return JsonValue.Null
            }
            throw JsonParseException("Invalid null at index $pos")
        }

        private fun parseNumber(): JsonValue.Num {
            val start = pos
            if (s[pos] == '-') pos++
            while (pos < s.length && s[pos] in '0'..'9') pos++
            if (pos < s.length && s[pos] == '.') {
                pos++
                while (pos < s.length && s[pos] in '0'..'9') pos++
            }
            if (pos < s.length && (s[pos] == 'e' || s[pos] == 'E')) {
                pos++
                if (pos < s.length && (s[pos] == '+' || s[pos] == '-')) pos++
                while (pos < s.length && s[pos] in '0'..'9') pos++
            }
            val raw = s.substring(start, pos)
            val num = raw.toDoubleOrNull()
                ?: throw JsonParseException("Invalid number '$raw' at index $start")
            return JsonValue.Num(num)
        }
    }
}
