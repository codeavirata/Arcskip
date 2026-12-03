package app.arcskip.replay

/**
 * A strict, tiny JSON reader for the replay schema: objects, arrays, strings without escapes other than
 * \" and \\, and integers. Anything else is a ParseException, which the verifier maps to REJECTED_SHAPE.
 * Objects keep insertion order in a LinkedHashMap; the verifier never iterates over them to decide anything.
 */
internal class ParseException(msg: String) : Exception(msg)

internal class MiniJson(private val s: String) {
    private var i = 0

    fun parse(): Any {
        val v = value()
        ws()
        if (i != s.length) throw ParseException("trailing data")
        return v
    }

    private fun ws() {
        while (i < s.length && (s[i] == ' ' || s[i] == '\n' || s[i] == '\r' || s[i] == '\t')) i++
    }

    private fun value(): Any {
        ws()
        if (i >= s.length) throw ParseException("eof")
        return when (val c = s[i]) {
            '{' -> obj()
            '[' -> arr()
            '"' -> str()
            '-', in '0'..'9' -> num()
            else -> throw ParseException("unexpected '$c'")
        }
    }

    private fun obj(): Map<String, Any> {
        val m = LinkedHashMap<String, Any>()
        i++
        ws()
        if (peek() == '}') { i++; return m }
        while (true) {
            ws()
            val k = str()
            ws()
            expect(':')
            if (m.containsKey(k)) throw ParseException("duplicate key")
            m[k] = value()
            ws()
            when (peek()) {
                ',' -> i++
                '}' -> { i++; return m }
                else -> throw ParseException("bad object")
            }
        }
    }

    private fun arr(): List<Any> {
        val l = ArrayList<Any>()
        i++
        ws()
        if (peek() == ']') { i++; return l }
        while (true) {
            l.add(value())
            ws()
            when (peek()) {
                ',' -> i++
                ']' -> { i++; return l }
                else -> throw ParseException("bad array")
            }
        }
    }

    private fun str(): String {
        if (peek() != '"') throw ParseException("expected string")
        i++
        val sb = StringBuilder()
        while (true) {
            if (i >= s.length) throw ParseException("unterminated string")
            val c = s[i++]
            if (c == '"') return sb.toString()
            if (c == '\\') {
                if (i >= s.length) throw ParseException("bad escape")
                val e = s[i++]
                if (e == '"' || e == '\\') sb.append(e) else throw ParseException("unsupported escape")
            } else {
                if (c < ' ') throw ParseException("control char")
                sb.append(c)
            }
        }
    }

    private fun num(): Long {
        val st = i
        if (peek() == '-') i++
        val d0 = i
        while (i < s.length && s[i] in '0'..'9') i++
        if (i == d0 || i - d0 > 12) throw ParseException("bad number")
        if (i - d0 > 1 && s[d0] == '0') throw ParseException("leading zero")
        return s.substring(st, i).toLong()
    }

    private fun peek(): Char = if (i < s.length) s[i] else '\u0000'

    private fun expect(c: Char) {
        if (peek() != c) throw ParseException("expected '$c'")
        i++
    }
}
