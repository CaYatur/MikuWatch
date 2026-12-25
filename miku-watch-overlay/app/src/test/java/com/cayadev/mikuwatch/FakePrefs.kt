package com.cayadev.mikuwatch

import android.content.SharedPreferences

/** In-memory SharedPreferences. [reopen] gives what a restarted process would read from disk. */
class FakePrefs(private val disk: MutableMap<String, Any?> = HashMap()) : SharedPreferences {
    private val map = HashMap(disk)
    private val listeners = LinkedHashSet<SharedPreferences.OnSharedPreferenceChangeListener>()

    fun reopen() = FakePrefs(disk)

    override fun getAll(): MutableMap<String, *> = HashMap(map)
    override fun getString(key: String, def: String?) = map[key] as String? ?: def
    @Suppress("UNCHECKED_CAST")
    override fun getStringSet(key: String, def: MutableSet<String>?) = map[key] as MutableSet<String>? ?: def
    override fun getInt(key: String, def: Int) = map[key] as Int? ?: def
    override fun getLong(key: String, def: Long) = map[key] as Long? ?: def
    override fun getFloat(key: String, def: Float) = map[key] as Float? ?: def
    override fun getBoolean(key: String, def: Boolean) = map[key] as Boolean? ?: def
    override fun contains(key: String) = map.containsKey(key)
    override fun registerOnSharedPreferenceChangeListener(l: SharedPreferences.OnSharedPreferenceChangeListener) { listeners.add(l) }
    override fun unregisterOnSharedPreferenceChangeListener(l: SharedPreferences.OnSharedPreferenceChangeListener) { listeners.remove(l) }

    override fun edit(): SharedPreferences.Editor = object : SharedPreferences.Editor {
        private val pending = LinkedHashMap<String, Any?>()
        override fun putString(k: String, v: String?) = also { pending[k] = v }
        override fun putStringSet(k: String, v: MutableSet<String>?) = also { pending[k] = v }
        override fun putInt(k: String, v: Int) = also { pending[k] = v }
        override fun putLong(k: String, v: Long) = also { pending[k] = v }
        override fun putFloat(k: String, v: Float) = also { pending[k] = v }
        override fun putBoolean(k: String, v: Boolean) = also { pending[k] = v }
        override fun remove(k: String) = also { pending[k] = null }
        override fun clear() = also { map.keys.forEach { k -> pending[k] = null } }
        private fun write() {
            for ((k, v) in pending) if (v == null) map.remove(k) else map[k] = v
            pending.keys.forEach { k -> listeners.forEach { it.onSharedPreferenceChanged(this@FakePrefs, k) } }
        }
        override fun commit(): Boolean { write(); disk.clear(); disk.putAll(map); return true }
        override fun apply() = write() // deliberately not on "disk" yet: the process may die first
    }
}
