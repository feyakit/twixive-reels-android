package com.personal.twixivereels;

import android.content.Context;
import android.content.SharedPreferences;
import android.text.TextUtils;
import android.webkit.JavascriptInterface;

import org.json.JSONArray;

import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;

/**
 * Native SharedPreferences-backed store for watched video IDs so history survives
 * across app restarts, WebView cache clears, and www/non-www origin differences.
 */
public class WatchedStore {

    private static final String PREFS = "twixive_watched_prefs";
    private static final String KEY_IDS = "watched_ids_json";
    private static final int MAX_IDS = 3000;

    private final SharedPreferences prefs;
    private final Set<String> watchedSet = new LinkedHashSet<>();

    public WatchedStore(Context context) {
        this.prefs = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE);
        load();
    }

    private synchronized void load() {
        watchedSet.clear();
        String raw = prefs.getString(KEY_IDS, "[]");
        try {
            JSONArray arr = new JSONArray(raw);
            for (int i = 0; i < arr.length(); i++) {
                String id = arr.optString(i, "").trim();
                if (!id.isEmpty()) watchedSet.add(id);
            }
        } catch (Exception ignored) {
        }
    }

    private synchronized void save() {
        while (watchedSet.size() > MAX_IDS) {
            String first = watchedSet.iterator().next();
            watchedSet.remove(first);
        }
        JSONArray arr = new JSONArray();
        for (String id : watchedSet) {
            arr.put(id);
        }
        prefs.edit().putString(KEY_IDS, arr.toString()).apply();
    }

    public synchronized int count() {
        return watchedSet.size();
    }

    public synchronized void clear() {
        watchedSet.clear();
        prefs.edit().remove(KEY_IDS).apply();
    }

    public synchronized void add(String key) {
        if (TextUtils.isEmpty(key)) return;
        String norm = key.trim().toLowerCase();
        if (norm.isEmpty()) return;
        // Move to most-recent position
        watchedSet.remove(norm);
        watchedSet.add(norm);
        save();
    }

    public synchronized void importJson(String jsonArray) {
        if (TextUtils.isEmpty(jsonArray)) return;
        boolean changed = false;
        try {
            JSONArray arr = new JSONArray(jsonArray);
            for (int i = 0; i < arr.length(); i++) {
                String id = arr.optString(i, "").trim().toLowerCase();
                if (!id.isEmpty() && !watchedSet.contains(id)) {
                    watchedSet.add(id);
                    changed = true;
                }
            }
        } catch (Exception ignored) {
        }
        if (changed) save();
    }

    public synchronized String toJson() {
        JSONArray arr = new JSONArray();
        for (String id : watchedSet) arr.put(id);
        return arr.toString();
    }

    @JavascriptInterface
    public String getAllJson() {
        return toJson();
    }

    @JavascriptInterface
    public void addKey(String key) {
        add(key);
    }

    @JavascriptInterface
    public void mergeJson(String jsonArray) {
        importJson(jsonArray);
    }

    @JavascriptInterface
    public int getCount() {
        return count();
    }

    @JavascriptInterface
    public void clearAll() {
        clear();
    }

    private static final String KEY_RESUME_JSON = "resume_state_json";

    @JavascriptInterface
    public void saveResumeState(String json) {
        if (TextUtils.isEmpty(json)) return;
        prefs.edit().putString(KEY_RESUME_JSON, json).apply();
    }

    @JavascriptInterface
    public String getResumeStateJson() {
        return prefs.getString(KEY_RESUME_JSON, "");
    }

    @JavascriptInterface
    public void clearResumeState() {
        prefs.edit().remove(KEY_RESUME_JSON).apply();
    }
}
