package com.personal.twixivereels;

import android.content.Context;
import android.content.SharedPreferences;
import android.text.TextUtils;
import android.webkit.JavascriptInterface;

import org.json.JSONArray;

import java.util.HashSet;
import java.util.LinkedHashSet;
import java.util.Locale;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Native SharedPreferences-backed store for watched video IDs so history survives
 * across app restarts, WebView cache clears, and www/non-www origin differences.
 * Used by both JS (via TxWatched bridge) and native FeedFilter (network-layer JSON filtering).
 */
public class WatchedStore {

    private static final String PREFS = "twixive_watched_prefs";
    private static final String KEY_IDS = "watched_ids_json";
    private static final String KEY_CANONICAL_IDS = "watched_canonical_json";
    private static final String KEY_RESUME_JSON = "resume_state_json";
    private static final int MAX_KEYS = 12000;
    private static final int MAX_CANONICAL = 4000;

    private static final Pattern THUMB_MEDIA_ID = Pattern.compile(
            "(?:amplify_video_thumb|ext_tw_video_thumb|tweet_video_thumb)/(\\d{8,25})");

    private final SharedPreferences prefs;
    private final Set<String> watchedSet = new LinkedHashSet<>();
    private final Set<String> canonicalSet = new LinkedHashSet<>();

    public WatchedStore(Context context) {
        this.prefs = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE);
        load();
    }

    private synchronized void load() {
        watchedSet.clear();
        canonicalSet.clear();
        loadArrayIntoSet(prefs.getString(KEY_IDS, "[]"), watchedSet);
        loadArrayIntoSet(prefs.getString(KEY_CANONICAL_IDS, "[]"), canonicalSet);
        // Backfill canonical set from legacy watchedSet if upgrading from earlier versions
        if (canonicalSet.isEmpty() && !watchedSet.isEmpty()) {
            for (String k : watchedSet) {
                if (k.startsWith("reels:") || k.startsWith("tweet:") || k.startsWith("https://")) {
                    canonicalSet.add(k);
                }
            }
        }
    }

    private static void loadArrayIntoSet(String raw, Set<String> out) {
        try {
            JSONArray arr = new JSONArray(raw);
            for (int i = 0; i < arr.length(); i++) {
                String id = arr.optString(i, "").trim().toLowerCase(Locale.ROOT);
                if (!id.isEmpty()) out.add(id);
            }
        } catch (Exception ignored) {
        }
    }

    private synchronized void trimSets() {
        while (watchedSet.size() > MAX_KEYS) {
            String first = watchedSet.iterator().next();
            watchedSet.remove(first);
        }
        while (canonicalSet.size() > MAX_CANONICAL) {
            String first = canonicalSet.iterator().next();
            canonicalSet.remove(first);
        }
    }

    private synchronized void save(boolean sync) {
        trimSets();
        JSONArray keysArr = new JSONArray();
        for (String id : watchedSet) keysArr.put(id);
        JSONArray canonArr = new JSONArray();
        for (String id : canonicalSet) canonArr.put(id);
        SharedPreferences.Editor ed = prefs.edit()
                .putString(KEY_IDS, keysArr.toString())
                .putString(KEY_CANONICAL_IDS, canonArr.toString());
        if (sync) {
            ed.commit();
        } else {
            ed.apply();
        }
    }

    public synchronized void flushSync() {
        save(true);
    }

    public synchronized int count() {
        return watchedSet.size();
    }

    public synchronized int videoCount() {
        if (!canonicalSet.isEmpty()) return canonicalSet.size();
        return watchedSet.size();
    }

    public synchronized Set<String> snapshotKeys() {
        return new HashSet<>(watchedSet);
    }

    public synchronized void clear() {
        watchedSet.clear();
        canonicalSet.clear();
        prefs.edit()
                .remove(KEY_IDS)
                .remove(KEY_CANONICAL_IDS)
                .remove(KEY_RESUME_JSON)
                .commit();
    }

    public synchronized void add(String key) {
        if (TextUtils.isEmpty(key)) return;
        String norm = key.trim().toLowerCase(Locale.ROOT);
        if (norm.isEmpty()) return;
        watchedSet.remove(norm);
        watchedSet.add(norm);
        save(false);
    }

    public synchronized void importJson(String jsonArray) {
        if (TextUtils.isEmpty(jsonArray)) return;
        boolean changed = false;
        try {
            JSONArray arr = new JSONArray(jsonArray);
            for (int i = 0; i < arr.length(); i++) {
                String id = arr.optString(i, "").trim().toLowerCase(Locale.ROOT);
                if (!id.isEmpty() && !watchedSet.contains(id)) {
                    watchedSet.add(id);
                    changed = true;
                }
            }
        } catch (Exception ignored) {
        }
        if (changed) save(false);
    }

    public synchronized void recordVideo(String primaryKey, String allKeysJson) {
        boolean changed = false;
        if (!TextUtils.isEmpty(primaryKey)) {
            String pNorm = primaryKey.trim().toLowerCase(Locale.ROOT);
            if (!pNorm.isEmpty()) {
                if (!canonicalSet.contains(pNorm)) {
                    canonicalSet.add(pNorm);
                    changed = true;
                }
                if (!watchedSet.contains(pNorm)) {
                    watchedSet.add(pNorm);
                    changed = true;
                }
            }
        }
        if (!TextUtils.isEmpty(allKeysJson)) {
            try {
                JSONArray arr = new JSONArray(allKeysJson);
                for (int i = 0; i < arr.length(); i++) {
                    String k = arr.optString(i, "").trim().toLowerCase(Locale.ROOT);
                    if (!k.isEmpty() && !watchedSet.contains(k)) {
                        watchedSet.add(k);
                        changed = true;
                    }
                }
            } catch (Exception ignored) {
            }
        }
        if (changed) save(false);
    }

    /**
     * Fast O(1) match of a feed JSON video object against a snapshot of watched keys.
     */
    public static boolean isFeedItemWatched(
            Set<String> keysSnapshot,
            String id,
            String postId,
            String videoUrl,
            String thumbnailUrl) {
        if (keysSnapshot == null || keysSnapshot.isEmpty()) return false;

        if (!TextUtils.isEmpty(id)) {
            String nid = id.trim().toLowerCase(Locale.ROOT);
            if (keysSnapshot.contains("reels:" + nid)
                    || keysSnapshot.contains("id:" + nid)
                    || keysSnapshot.contains("tweet:" + nid)) {
                return true;
            }
        }
        if (!TextUtils.isEmpty(postId)) {
            String np = postId.trim().toLowerCase(Locale.ROOT);
            if (keysSnapshot.contains("tweet:" + np)
                    || keysSnapshot.contains("id:" + np)
                    || keysSnapshot.contains("reels:" + np)) {
                return true;
            }
        }
        if (!TextUtils.isEmpty(thumbnailUrl)) {
            String cleanThumb = stripQueryLower(thumbnailUrl);
            if (!cleanThumb.isEmpty() && keysSnapshot.contains("poster:" + cleanThumb)) {
                return true;
            }
            Matcher m = THUMB_MEDIA_ID.matcher(thumbnailUrl);
            if (m.find() && keysSnapshot.contains("media:" + m.group(1))) {
                return true;
            }
        }
        if (!TextUtils.isEmpty(videoUrl)) {
            String cleanUrl = stripQueryLower(videoUrl);
            if (!cleanUrl.isEmpty() && keysSnapshot.contains(cleanUrl)) {
                return true;
            }
        }
        return false;
    }

    private static String stripQueryLower(String url) {
        if (url == null) return "";
        String trimmed = url.trim();
        int q = trimmed.indexOf('?');
        String base = q >= 0 ? trimmed.substring(0, q) : trimmed;
        return base.toLowerCase(Locale.ROOT);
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
    public void markVideo(String primaryKey, String allKeysJson) {
        recordVideo(primaryKey, allKeysJson);
    }

    @JavascriptInterface
    public int getCount() {
        return videoCount();
    }

    @JavascriptInterface
    public void clearAll() {
        clear();
    }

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
