package com.solisreel.bridge;

import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

/**
 * Android AOSP org.json compatibility helpers.
 * AOSP JSONObject.getString/JSONArray.getString coerce numbers and booleans to String,
 * whereas standard org.json:json throws JSONException if the value is not already a String.
 */
public final class AndroidJsonCompat {
    private AndroidJsonCompat() {
    }

    public static String getString(JSONObject obj, String key) throws JSONException {
        if (obj == null) {
            throw new JSONException("JSONObject is null.");
        }
        Object val = obj.get(key);
        if (val == null || val == JSONObject.NULL) {
            throw new JSONException("JSONObject[" + JSONObject.quote(key) + "] is null.");
        }
        if (val instanceof JSONObject || val instanceof JSONArray) {
            throw new JSONException("JSONObject[" + JSONObject.quote(key) + "] not a string.");
        }
        return String.valueOf(val);
    }

    public static String getString(JSONArray arr, int index) throws JSONException {
        if (arr == null) {
            throw new JSONException("JSONArray is null.");
        }
        Object val = arr.get(index);
        if (val == null || val == JSONObject.NULL) {
            throw new JSONException("JSONArray[" + index + "] is null.");
        }
        if (val instanceof JSONObject || val instanceof JSONArray) {
            throw new JSONException("JSONArray[" + index + "] not a string.");
        }
        return String.valueOf(val);
    }
}
