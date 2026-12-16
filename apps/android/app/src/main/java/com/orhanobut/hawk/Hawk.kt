package com.orhanobut.hawk

import java.util.concurrent.ConcurrentHashMap

/**
 * Lightweight Hawk compatibility facade for TVBox/Guard native spiders (e.g. libLoadNiMa.so)
 * that query Hawk.get("api_url", "") via JNI.
 */
object Hawk {
    private val store = ConcurrentHashMap<String, Any>()

    @JvmStatic
    fun <T> put(key: String?, value: T?): Boolean {
        if (key == null) return false
        if (value == null) {
            store.remove(key)
        } else {
            store[key] = value
        }
        return true
    }

    @JvmStatic
    @Suppress("UNCHECKED_CAST")
    fun <T> get(key: String?): T? {
        if (key == null) return null
        return store[key] as? T
    }

    @JvmStatic
    @Suppress("UNCHECKED_CAST")
    fun <T> get(key: String?, defaultValue: T): T {
        if (key == null) return defaultValue
        return (store[key] as? T) ?: defaultValue
    }

    @JvmStatic
    fun contains(key: String?): Boolean = key != null && store.containsKey(key)

    @JvmStatic
    fun delete(key: String?): Boolean {
        if (key == null) return false
        store.remove(key)
        return true
    }
}
