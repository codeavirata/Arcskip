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
