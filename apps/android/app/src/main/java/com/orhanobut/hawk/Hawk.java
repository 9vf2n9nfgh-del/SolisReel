package com.orhanobut.hawk;

import java.util.concurrent.ConcurrentHashMap;

/**
 * Lightweight Hawk compatibility facade for TVBox/Guard native spiders (e.g. libLoadNiMa.so)
 * that query Hawk.get("api_url", "") via JNI.
 */
public final class Hawk {
    private static final ConcurrentHashMap<String, Object> STORE = new ConcurrentHashMap<>();

    private Hawk() {}

    public static <T> boolean put(String key, T value) {
        if (key == null) return false;
        if (value == null) {
            STORE.remove(key);
        } else {
            STORE.put(key, value);
        }
        return true;
    }

    @SuppressWarnings("unchecked")
    public static <T> T get(String key) {
        if (key == null) return null;
        return (T) STORE.get(key);
    }

    @SuppressWarnings("unchecked")
    public static <T> T get(String key, T defaultValue) {
        if (key == null) return defaultValue;
        Object val = STORE.get(key);
        return val != null ? (T) val : defaultValue;
    }

    public static boolean contains(String key) {
        return key != null && STORE.containsKey(key);
    }

    public static boolean delete(String key) {
        if (key == null) return false;
        STORE.remove(key);
        return true;
    }
}
