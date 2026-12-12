package android.app
import android.content.Context
open class Dialog { fun show() {}; fun dismiss() {} }
class AlertDialog private constructor() : Dialog() {
    class Builder(context: Context) {
        fun setTitle(t: CharSequence?): Builder = this
        fun setMessage(t: CharSequence?): Builder = this
        fun setView(v: android.view.View?): Builder = this
        fun setPositiveButton(t: CharSequence?, l: android.content.DialogInterface.OnClickListener?): Builder = this
        fun setNegativeButton(t: CharSequence?, l: android.content.DialogInterface.OnClickListener?): Builder = this
        fun setNeutralButton(t: CharSequence?, l: android.content.DialogInterface.OnClickListener?): Builder = this
        fun setOnCancelListener(l: android.content.DialogInterface.OnCancelListener?): Builder = this
        fun setCancelable(b: Boolean): Builder = this
        fun create(): AlertDialog = AlertDialog()
        fun show(): AlertDialog = AlertDialog()
    }
}
