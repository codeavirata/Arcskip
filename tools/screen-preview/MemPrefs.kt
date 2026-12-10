package android.content

/** Dev-only in-memory SharedPreferences for the screen renderer. */
object MemPrefs : SharedPreferences {
    private val m = HashMap<String, Any?>()
    override fun getString(key: String, def: String?): String? = m[key] as? String ?: def
    override fun getLong(key: String, def: Long): Long = m[key] as? Long ?: def
    override fun getInt(key: String, def: Int): Int = m[key] as? Int ?: def
    override fun getBoolean(key: String, def: Boolean): Boolean = m[key] as? Boolean ?: def
    @Suppress("UNCHECKED_CAST") override fun getStringSet(key: String, def: Set<String>?): Set<String>? = m[key] as? Set<String> ?: def
    override fun edit(): SharedPreferences.Editor = object : SharedPreferences.Editor {
        override fun putString(key: String, value: String?) = apply { m[key] = value }
        override fun putLong(key: String, value: Long) = apply { m[key] = value }
        override fun putInt(key: String, value: Int) = apply { m[key] = value }
        override fun putBoolean(key: String, value: Boolean) = apply { m[key] = value }
        override fun putStringSet(key: String, value: Set<String>?) = apply { m[key] = value }
        override fun remove(key: String) = apply { m.remove(key) }
        override fun apply() {}
    }
}
