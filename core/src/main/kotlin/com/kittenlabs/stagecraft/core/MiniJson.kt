package com.kittenlabs.stagecraft.core

// Zero-dependency pure-Kotlin JSON parser/serializer for the :core JVM module.
sealed class JsonValue {
    open fun asObj(): JsonObj = throw IllegalStateException("Expected JSON object, got $this")
    open fun asArr(): JsonArr = throw IllegalStateException("Expected JSON array, got $this")
    open fun asStr(): String = throw IllegalStateException("Expected JSON string, got $this")
    open fun asNum(): Double = throw IllegalStateException("Expected JSON number, got $this")
    open fun asBool(): Boolean = throw IllegalStateException("Expected JSON boolean, got $this")
}

data class JsonObj(val map: Map<String, JsonValue>) : JsonValue() {
    override fun asObj(): JsonObj = this
    operator fun get(key: String): JsonValue? = map[key]
    fun str(key: String): String? = (map[key] as? JsonStr)?.value
    fun num(key: String): Double? = (map[key] as? JsonNum)?.value
    fun int(key: String): Int? = (map[key] as? JsonNum)?.value?.toInt()
    fun bool(key: String): Boolean? = (map[key] as? JsonBool)?.value
    fun obj(key: String): JsonObj? = map[key] as? JsonObj
    fun arr(key: String): JsonArr? = map[key] as? JsonArr
}

data class JsonArr(val items: List<JsonValue>) : JsonValue() {
    override fun asArr(): JsonArr = this
    val size: Int get() = items.size
    operator fun get(index: Int): JsonValue = items[index]
}

data class JsonStr(val value: String) : JsonValue() {
    override fun asStr(): String = value
}

data class JsonNum(val value: Double) : JsonValue() {
    override fun asNum(): Double = value
}

data class JsonBool(val value: Boolean) : JsonValue() {
    override fun asBool(): Boolean = value
}

object JsonNull : JsonValue()

object MiniJson {

    fun obj(vararg pairs: Pair<String, Any?>): JsonObj {
        val map = LinkedHashMap<String, JsonValue>(pairs.size)
        for ((k, v) in pairs) {
            map[k] = wrap(v)
        }
        return JsonObj(map)
    }

    fun arr(vararg items: Any?): JsonArr = JsonArr(items.map { wrap(it) })

    fun arrOf(items: Collection<Any?>): JsonArr = JsonArr(items.map { wrap(it) })

    fun wrap(v: Any?): JsonValue = when (v) {
        null -> JsonNull
        is JsonValue -> v
        is String -> JsonStr(v)
        is Boolean -> JsonBool(v)
        is Number -> JsonNum(v.toDouble())
        is Map<*, *> -> {
            val map = LinkedHashMap<String, JsonValue>(v.size)
            for ((k, inner) in v) {
                if (k != null) map[k.toString()] = wrap(inner)
            }
            JsonObj(map)
        }
        is Collection<*> -> JsonArr(v.map { wrap(it) })
        else -> JsonStr(v.toString())
    }

    fun stringify(value: JsonValue): String {
        val sb = StringBuilder(128)
        write(value, sb)
        return sb.toString()
    }

    private fun write(v: JsonValue, sb: StringBuilder) {
        when (v) {
            JsonNull -> sb.append("null")
            is JsonBool -> sb.append(if (v.value) "true" else "false")
            is JsonNum -> {
                val d = v.value
                if (d.isNaN() || d.isInfinite()) {
                    sb.append("null")
                } else if (d == kotlin.math.floor(d) && kotlin.math.abs(d) < 9e15) {
                    sb.append(d.toLong())
                } else {
                    sb.append(d.toString())
                }
            }
            is JsonStr -> writeEscapedString(v.value, sb)
            is JsonArr -> {
                sb.append('[')
                v.items.forEachIndexed { i, item ->
                    if (i > 0) sb.append(',')
                    write(item, sb)
                }
                sb.append(']')
            }
            is JsonObj -> {
                sb.append('{')
                var first = true
                for ((k, inner) in v.map) {
                    if (!first) sb.append(',')
                    first = false
                    writeEscapedString(k, sb)
                    sb.append(':')
                    write(inner, sb)
                }
                sb.append('}')
            }
        }
    }

    private fun writeEscapedString(s: String, sb: StringBuilder) {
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
                else -> if (ch.code < 0x20) {
                    sb.append("\\u").append(ch.code.toString(16).padStart(4, '0'))
                } else {
                    sb.append(ch)
                }
            }
        }
        sb.append('"')
    }

    fun parse(text: String): JsonValue {
        val parser = Parser(text)
        val result = parser.parseValue()
        parser.skipWs()
        if (!parser.eof()) {
            throw IllegalArgumentException("Unexpected trailing JSON content at index ${parser.pos}")
        }
        return result
    }

    private class Parser(private val src: String) {
        var pos = 0

        fun eof(): Boolean = pos >= src.length

        fun skipWs() {
            while (pos < src.length) {
                val c = src[pos]
                if (c == ' ' || c == '\n' || c == '\r' || c == '\t') pos++ else break
            }
        }

        fun parseValue(): JsonValue {
            skipWs()
            if (eof()) throw IllegalArgumentException("Unexpected end of JSON")
            return when (val c = src[pos]) {
                '{' -> parseObject()
                '[' -> parseArray()
                '"' -> JsonStr(parseString())
                't' -> expectLiteral("true", JsonBool(true))
                'f' -> expectLiteral("false", JsonBool(false))
                'n' -> expectLiteral("null", JsonNull)
                '-', in '0'..'9' -> parseNumber()
                else -> throw IllegalArgumentException("Unexpected char '$c' at index $pos")
            }
        }

        private fun parseObject(): JsonObj {
            pos++ // '{'
            skipWs()
            val map = LinkedHashMap<String, JsonValue>()
            if (!eof() && src[pos] == '}') {
                pos++
                return JsonObj(map)
            }
            while (true) {
                skipWs()
                if (eof() || src[pos] != '"') {
                    throw IllegalArgumentException("Expected object key string at index $pos")
                }
                val key = parseString()
                skipWs()
                if (eof() || src[pos] != ':') {
                    throw IllegalArgumentException("Expected ':' after key at index $pos")
                }
                pos++
                val value = parseValue()
                map[key] = value
                skipWs()
                if (eof()) throw IllegalArgumentException("Unterminated JSON object")
                when (src[pos]) {
                    ',' -> pos++
                    '}' -> {
                        pos++
                        return JsonObj(map)
                    }
                    else -> throw IllegalArgumentException("Expected ',' or '}' at index $pos")
                }
            }
        }

        private fun parseArray(): JsonArr {
            pos++ // '['
            skipWs()
            val list = ArrayList<JsonValue>()
            if (!eof() && src[pos] == ']') {
                pos++
                return JsonArr(list)
            }
            while (true) {
                list.add(parseValue())
                skipWs()
                if (eof()) throw IllegalArgumentException("Unterminated JSON array")
                when (src[pos]) {
                    ',' -> pos++
                    ']' -> {
                        pos++
                        return JsonArr(list)
                    }
                    else -> throw IllegalArgumentException("Expected ',' or ']' at index $pos")
                }
            }
        }

        private fun parseString(): String {
            pos++ // '"'
            val sb = StringBuilder()
            while (pos < src.length) {
                val c = src[pos++]
                if (c == '"') return sb.toString()
                if (c == '\\') {
                    if (pos >= src.length) throw IllegalArgumentException("Unterminated escape sequence")
                    when (val esc = src[pos++]) {
                        '"' -> sb.append('"')
                        '\\' -> sb.append('\\')
                        '/' -> sb.append('/')
                        'b' -> sb.append('\b')
                        'f' -> sb.append('\u000C')
                        'n' -> sb.append('\n')
                        'r' -> sb.append('\r')
                        't' -> sb.append('\t')
                        'u' -> {
                            if (pos + 4 > src.length) throw IllegalArgumentException("Incomplete unicode escape")
                            val hex = src.substring(pos, pos + 4)
                            sb.append(hex.toInt(16).toChar())
                            pos += 4
                        }
                        else -> throw IllegalArgumentException("Invalid escape '\\$esc'")
                    }
                } else {
                    sb.append(c)
                }
            }
            throw IllegalArgumentException("Unterminated JSON string")
        }

        private fun parseNumber(): JsonNum {
            val start = pos
            if (src[pos] == '-') pos++
            while (pos < src.length && src[pos] in '0'..'9') pos++
            if (pos < src.length && src[pos] == '.') {
                pos++
                while (pos < src.length && src[pos] in '0'..'9') pos++
            }
            if (pos < src.length && (src[pos] == 'e' || src[pos] == 'E')) {
                pos++
                if (pos < src.length && (src[pos] == '+' || src[pos] == '-')) pos++
                while (pos < src.length && src[pos] in '0'..'9') pos++
            }
            val token = src.substring(start, pos)
            val value = token.toDoubleOrNull()
                ?: throw IllegalArgumentException("Invalid number '$token' at index $start")
            return JsonNum(value)
        }

        private fun expectLiteral(lit: String, value: JsonValue): JsonValue {
            if (!src.startsWith(lit, pos)) {
                throw IllegalArgumentException("Expected '$lit' at index $pos")
            }
            pos += lit.length
            return value
        }
    }
}
