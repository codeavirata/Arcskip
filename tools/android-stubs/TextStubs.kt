package android.text
object InputType {
    const val TYPE_CLASS_TEXT = 1
    const val TYPE_TEXT_FLAG_CAP_SENTENCES = 0x4000
    const val TYPE_TEXT_FLAG_MULTI_LINE = 0x20000
    const val TYPE_TEXT_FLAG_NO_SUGGESTIONS = 0x80000
}
interface InputFilter {
    class LengthFilter(max: Int) : InputFilter
}
object TextUtils { enum class TruncateAt { START, MIDDLE, END, MARQUEE } }
interface Spanned {
    companion object { const val SPAN_EXCLUSIVE_EXCLUSIVE = 33 }
}
class SpannableString(private val s: CharSequence) : CharSequence by s, Spanned {
    fun setSpan(what: Any?, start: Int, end: Int, flags: Int) {}
}
