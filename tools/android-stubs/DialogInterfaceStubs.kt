package android.content
interface DialogInterface {
    fun dismiss()
    fun interface OnClickListener { fun onClick(dialog: DialogInterface, which: Int) }
    fun interface OnCancelListener { fun onCancel(dialog: DialogInterface) }
}
