package android.content
open class Context {
    val filesDir: java.io.File = java.io.File(".")
    val resources: android.content.res.Resources = android.content.res.Resources()
    val applicationInfo: android.content.pm.ApplicationInfo = android.content.pm.ApplicationInfo()
    val applicationContext: Context get() = this
    val packageName: String = "app.arcskip"
    companion object { const val MODE_PRIVATE = 0 }
    fun getDrawable(id: Int): android.graphics.drawable.Drawable? = null
    fun getSharedPreferences(name: String, mode: Int): SharedPreferences = throw NotImplementedError()
}
interface SharedPreferences {
    fun getString(key: String, def: String?): String?
    fun getLong(key: String, def: Long): Long
    fun getInt(key: String, def: Int): Int
    fun getBoolean(key: String, def: Boolean): Boolean
    fun getStringSet(key: String, def: Set<String>?): Set<String>?
    fun edit(): Editor
    interface Editor {
        fun putString(key: String, value: String?): Editor
        fun putLong(key: String, value: Long): Editor
        fun putInt(key: String, value: Int): Editor
        fun putBoolean(key: String, value: Boolean): Editor
        fun putStringSet(key: String, value: Set<String>?): Editor
        fun remove(key: String): Editor
        fun apply()
    }
}
class Intent
