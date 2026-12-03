package app.arcskip.hud.draw

/** A reusable char buffer so per-frame text never creates a String. */
class TextBuf(capacity: Int = 64) {
    @JvmField val chars = CharArray(capacity)
    @JvmField var len = 0

    fun clear(): TextBuf {
        len = 0
        return this
    }

    fun add(c: Char): TextBuf {
        if (len < chars.size) chars[len++] = c
        return this
    }

    fun add(s: String): TextBuf {
        var i = 0
        while (i < s.length && len < chars.size) chars[len++] = s[i++]
        return this
    }

    /** Appends a non-negative decimal int (negatives show as 0). */
    fun add(value: Int): TextBuf {
        var v = if (value < 0) 0 else value
        var digits = 1
        var t = v
        while (t >= 10) { t /= 10; digits++ }
        if (len + digits > chars.size) return this
        var i = len + digits - 1
        while (i >= len) {
            chars[i--] = '0' + (v % 10)
            v /= 10
        }
        len += digits
        return this
    }
}
