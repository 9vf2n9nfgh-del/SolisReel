package android.content;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import com.google.gson.JsonPrimitive;

import java.io.File;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.StandardCopyOption;
import java.util.LinkedHashSet;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;

public interface SharedPreferences {
    Map<String, ?> getAll();
    String getString(String key, String defValue);
    Set<String> getStringSet(String key, Set<String> defValues);
    int getInt(String key, int defValue);
    long getLong(String key, long defValue);
    float getFloat(String key, float defValue);
    boolean getBoolean(String key, boolean defValue);
    boolean contains(String key);
    Editor edit();

    interface Editor {
        Editor putString(String key, String value);
        Editor putStringSet(String key, Set<String> values);
        Editor putInt(String key, int value);
        Editor putLong(String key, long value);
        Editor putFloat(String key, float value);
        Editor putBoolean(String key, boolean value);
        Editor remove(String key);
        Editor clear();
        boolean commit();
        void apply();
    }

    final class InMemory implements SharedPreferences {
        private final Map<String, Object> data = new ConcurrentHashMap<>();

        @Override public Map<String, ?> getAll() { return data; }
        @Override public String getString(String key, String defValue) { Object v = data.get(key); return v instanceof String ? (String) v : defValue; }
        @SuppressWarnings("unchecked")
        @Override public Set<String> getStringSet(String key, Set<String> defValues) { Object v = data.get(key); return v instanceof Set ? (Set<String>) v : defValues; }
        @Override public int getInt(String key, int defValue) { Object v = data.get(key); return v instanceof Number ? ((Number) v).intValue() : defValue; }
        @Override public long getLong(String key, long defValue) { Object v = data.get(key); return v instanceof Number ? ((Number) v).longValue() : defValue; }
        @Override public float getFloat(String key, float defValue) { Object v = data.get(key); return v instanceof Number ? ((Number) v).floatValue() : defValue; }
        @Override public boolean getBoolean(String key, boolean defValue) { Object v = data.get(key); return v instanceof Boolean ? (Boolean) v : defValue; }
        @Override public boolean contains(String key) { return data.containsKey(key); }

        @Override
        public Editor edit() {
            return new Editor() {
                @Override public Editor putString(String k, String v) { if (v == null) data.remove(k); else data.put(k, v); return this; }
                @Override public Editor putStringSet(String k, Set<String> v) { if (v == null) data.remove(k); else data.put(k, v); return this; }
                @Override public Editor putInt(String k, int v) { data.put(k, v); return this; }
                @Override public Editor putLong(String k, long v) { data.put(k, v); return this; }
                @Override public Editor putFloat(String k, float v) { data.put(k, v); return this; }
                @Override public Editor putBoolean(String k, boolean v) { data.put(k, v); return this; }
                @Override public Editor remove(String k) { data.remove(k); return this; }
                @Override public Editor clear() { data.clear(); return this; }
                @Override public boolean commit() { return true; }
                @Override public void apply() {}
            };
        }
    }

    final class DiskBacked implements SharedPreferences {
        private final File file;
        private final Map<String, Object> data = new ConcurrentHashMap<>();
        private final Object lock = new Object();

        public DiskBacked(File file) {
            this.file = file;
            load();
        }

        private void load() {
            if (file == null || !file.isFile()) {
                return;
            }
            try {
                String raw = Files.readString(file.toPath(), StandardCharsets.UTF_8);
                if (raw == null || raw.trim().isEmpty()) {
                    return;
                }
                JsonElement el = JsonParser.parseString(raw);
                if (!el.isJsonObject()) {
                    return;
                }
                JsonObject obj = el.getAsJsonObject();
                for (Map.Entry<String, JsonElement> entry : obj.entrySet()) {
                    String k = entry.getKey();
                    JsonElement v = entry.getValue();
                    if (k == null || v == null || v.isJsonNull()) {
                        continue;
                    }
                    if (v.isJsonPrimitive()) {
                        JsonPrimitive p = v.getAsJsonPrimitive();
                        if (p.isBoolean()) {
                            data.put(k, p.getAsBoolean());
                        } else if (p.isNumber()) {
                            data.put(k, p.getAsNumber());
                        } else {
                            data.put(k, p.getAsString());
                        }
                    } else if (v.isJsonArray()) {
                        Set<String> set = new LinkedHashSet<>();
                        for (JsonElement item : v.getAsJsonArray()) {
                            if (item != null && !item.isJsonNull()) {
                                set.add(item.getAsString());
                            }
                        }
                        data.put(k, set);
                    }
                }
            } catch (Throwable ignored) {
            }
        }

        private boolean persist() {
            if (file == null) {
                return false;
            }
            synchronized (lock) {
                try {
                    File parent = file.getParentFile();
                    if (parent != null && !parent.exists()) {
                        parent.mkdirs();
                    }
                    JsonObject obj = new JsonObject();
                    for (Map.Entry<String, Object> entry : data.entrySet()) {
                        String k = entry.getKey();
                        Object v = entry.getValue();
                        if (k == null || v == null) {
                            continue;
                        }
                        if (v instanceof Boolean) {
                            obj.addProperty(k, (Boolean) v);
                        } else if (v instanceof Number) {
                            obj.addProperty(k, (Number) v);
                        } else if (v instanceof Set) {
                            JsonArray arr = new JsonArray();
                            for (Object item : (Set<?>) v) {
                                if (item != null) {
                                    arr.add(String.valueOf(item));
                                }
                            }
                            obj.add(k, arr);
                        } else {
                            obj.addProperty(k, String.valueOf(v));
                        }
                    }
                    String json = obj.toString();
                    File tmp = new File(parent, file.getName() + ".tmp");
                    Files.writeString(tmp.toPath(), json, StandardCharsets.UTF_8);
                    try {
                        Files.move(tmp.toPath(), file.toPath(), StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE);
                    } catch (Throwable atomicErr) {
                        try {
                            Files.move(tmp.toPath(), file.toPath(), StandardCopyOption.REPLACE_EXISTING);
                        } catch (Throwable moveErr) {
                            Files.writeString(file.toPath(), json, StandardCharsets.UTF_8);
                        }
                    }
                    return true;
                } catch (Throwable ignored) {
                    return false;
                }
            }
        }

        @Override public Map<String, ?> getAll() { return data; }
        @Override public String getString(String key, String defValue) { Object v = data.get(key); return v instanceof String ? (String) v : defValue; }
        @SuppressWarnings("unchecked")
        @Override public Set<String> getStringSet(String key, Set<String> defValues) { Object v = data.get(key); return v instanceof Set ? (Set<String>) v : defValues; }
        @Override public int getInt(String key, int defValue) { Object v = data.get(key); return v instanceof Number ? ((Number) v).intValue() : defValue; }
        @Override public long getLong(String key, long defValue) { Object v = data.get(key); return v instanceof Number ? ((Number) v).longValue() : defValue; }
        @Override public float getFloat(String key, float defValue) { Object v = data.get(key); return v instanceof Number ? ((Number) v).floatValue() : defValue; }
        @Override public boolean getBoolean(String key, boolean defValue) { Object v = data.get(key); return v instanceof Boolean ? (Boolean) v : defValue; }
        @Override public boolean contains(String key) { return data.containsKey(key); }

        @Override
        public Editor edit() {
            final Map<String, Object> pending = new ConcurrentHashMap<>();
            final Set<String> removals = ConcurrentHashMap.newKeySet();
            final boolean[] clearAll = {false};
            return new Editor() {
                @Override public Editor putString(String k, String v) { if (v == null) { removals.add(k); pending.remove(k); } else { removals.remove(k); pending.put(k, v); } return this; }
                @Override public Editor putStringSet(String k, Set<String> v) { if (v == null) { removals.add(k); pending.remove(k); } else { removals.remove(k); pending.put(k, new LinkedHashSet<>(v)); } return this; }
                @Override public Editor putInt(String k, int v) { removals.remove(k); pending.put(k, v); return this; }
                @Override public Editor putLong(String k, long v) { removals.remove(k); pending.put(k, v); return this; }
                @Override public Editor putFloat(String k, float v) { removals.remove(k); pending.put(k, v); return this; }
                @Override public Editor putBoolean(String k, boolean v) { removals.remove(k); pending.put(k, v); return this; }
                @Override public Editor remove(String k) { pending.remove(k); removals.add(k); return this; }
                @Override public Editor clear() { pending.clear(); removals.clear(); clearAll[0] = true; return this; }
                @Override public boolean commit() {
                    if (clearAll[0]) data.clear();
                    for (String r : removals) data.remove(r);
                    data.putAll(pending);
                    return persist();
                }
                @Override public void apply() { commit(); }
            };
        }
    }
}
