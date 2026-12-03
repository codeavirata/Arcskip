package app.arcskip.wire

class JsonException(msg: String) : Exception(msg)

/**
 * A strict little JSON reader for the upload envelope and the server's replies. Integers only (no fractions, no
 * exponents), bounded depth, and it remembers where each TOP-LEVEL value starts and ends in the text, so the server can
 * hash and re-check the replay object byte for byte instead of re-serialising it.
 */
object Json {
    class Parsed(val root: Map<String, Any?>, val spans: Map<String, IntRange>) {
        /** Exact source text of a top-level value. */
        fun raw(text: String, key: String): String? = spans[key]?.let { text.substring(it.first, it.last + 1) }
    }

    fun parseObject(text: String, maxDepth: Int = 8): Parsed = Reader(text, maxDepth).readRoot()

    fun quote(s: String): String {
        val sb = StringBuilder(s.length + 2).append('"')
        for (c in s) when {
            c == '"' -> sb.append("\\\"")
            c == '\\' -> sb.append("\\\\")
            c == '\n' -> sb.append("\\n")
            c == '\r' -> sb.append("\\r")
            c == '\t' -> sb.append("\\t")
            c < ' ' -> sb.append("\\u").append(String.format("%04x", c.code))
            else -> sb.append(c)
        }
        return sb.append('"').toString()
    }

    private class Reader(private val s: String, private val maxDepth: Int) {
        private var i = 0
        private val spans = LinkedHashMap<String, IntRange>()

        fun readRoot(): Parsed {
            ws()
            if (peek() != '{') throw JsonException("object expected")
            val root = obj(0)
            ws()
            if (i != s.length) throw JsonException("trailing characters")
            return Parsed(root, spans)
        }

        private fun ws() { while (i < s.length && (s[i] == ' ' || s[i] == '\n' || s[i] == '\r' || s[i] == '\t')) i++ }
        private fun peek(): Char = if (i < s.length) s[i] else '\u0000'

        private fun value(depth: Int): Any? {
            if (depth > maxDepth) throw JsonException("too deep")
            ws()
            return when (val c = peek()) {
                '{' -> obj(depth)
                '[' -> arr(depth)
                '"' -> str()
                't' -> lit("true", true)
                'f' -> lit("false", false)
                'n' -> lit("null", null)
                else -> if (c == '-' || c in '0'..'9') num() else throw JsonException("unexpected '$c' at $i")
            }
        }

        private fun lit(w: String, v: Any?): Any? {
            if (!s.startsWith(w, i)) throw JsonException("bad literal at $i")
            i += w.length
            return v
        }

        private fun obj(depth: Int): Map<String, Any?> {
            i++ // {
            val m = LinkedHashMap<String, Any?>()
            ws()
            if (peek() == '}') { i++; return m }
            while (true) {
                ws()
                if (peek() != '"') throw JsonException("key expected at $i")
                val k = str()
                ws()
                if (peek() != ':') throw JsonException("':' expected at $i")
                i++
                ws()
                val start = i
                val v = value(depth + 1)
                if (depth == 0) {
                    if (spans.containsKey(k)) throw JsonException("duplicate key $k")
                    spans[k] = start until i
                }
                if (m.containsKey(k)) throw JsonException("duplicate key $k")
                m[k] = v
                ws()
                when (peek()) {
                    ',' -> i++
                    '}' -> { i++; return m }
                    else -> throw JsonException("',' or '}' expected at $i")
                }
            }
        }

        private fun arr(depth: Int): List<Any?> {
            i++ // [
            val l = ArrayList<Any?>()
            ws()
            if (peek() == ']') { i++; return l }
            while (true) {
                l.add(value(depth + 1))
                ws()
                when (peek()) {
                    ',' -> i++
                    ']' -> { i++; return l }
                    else -> throw JsonException("',' or ']' expected at $i")
                }
            }
        }

        private fun str(): String {
            i++ // opening quote
            val sb = StringBuilder()
            while (true) {
                if (i >= s.length) throw JsonException("unterminated string")
                val c = s[i++]
                when {
                    c == '"' -> return sb.toString()
                    c == '\\' -> {
                        if (i >= s.length) throw JsonException("bad escape")
                        when (val e = s[i++]) {
                            '"', '\\', '/' -> sb.append(e)
                            'n' -> sb.append('\n')
                            'r' -> sb.append('\r')
                            't' -> sb.append('\t')
                            'b' -> sb.append('\b')
                            'f' -> sb.append('\u000c')
                            'u' -> {
                                if (i + 4 > s.length) throw JsonException("bad \\u escape")
                                sb.append(s.substring(i, i + 4).toIntOrNull(16)?.toChar() ?: throw JsonException("bad \\u escape"))
                                i += 4
                            }
                            else -> throw JsonException("bad escape \\$e")
                        }
                    }
                    c < ' ' -> throw JsonException("control character in string")
                    else -> sb.append(c)
                }
            }
        }

        private fun num(): Long {
            val st = i
            if (peek() == '-') i++
            val ds = i
            while (i < s.length && s[i] in '0'..'9') i++
            if (i == ds || i - ds > 18) throw JsonException("bad integer at $st")
            if (s[ds] == '0' && i - ds > 1) throw JsonException("leading zero at $st")
            if (peek() == '.' || peek() == 'e' || peek() == 'E') throw JsonException("only integers are allowed")
            return s.substring(st, i).toLong()
        }
    }
}
