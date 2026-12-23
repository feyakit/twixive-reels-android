package com.personal.twixivereels;

import android.net.Uri;
import android.text.TextUtils;
import android.webkit.WebResourceRequest;
import android.webkit.WebResourceResponse;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.InputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import java.util.Collections;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

/**
 * Native network-layer feed filter for TwiXive ranking/trend JSON endpoints.
 * Strips previously watched videos BEFORE React/Next.js receives the feed so
 * watched videos never flash or reappear on /reels or ranking pages after restart.
 */
public class FeedFilter {

    private static final long RAW_CACHE_TTL_MS = 25_000L;
    private static final int MAX_CACHE_ENTRIES = 6;
    private static final String DEFAULT_ORIGIN = "https://twixive.net";
    private static final String DEFAULT_UA =
            "Mozilla/5.0 (Linux; Android 14; Mobile) AppleWebKit/537.36 "
                    + "(KHTML, like Gecko) Chrome/126.0.0.0 Mobile Safari/537.36";

    private static final class CacheEntry {
        final String body;
        final long fetchedAt;

        CacheEntry(String body, long fetchedAt) {
            this.body = body;
            this.fetchedAt = fetchedAt;
        }
    }

    private final WatchedStore watchedStore;
    private final Set<String> filteredIdsSession = Collections.synchronizedSet(new HashSet<>());
    private final LinkedHashMap<String, CacheEntry> rawCache = new LinkedHashMap<String, CacheEntry>(8, 0.75f, true) {
        @Override
        protected boolean removeEldestEntry(Map.Entry<String, CacheEntry> eldest) {
            return size() > MAX_CACHE_ENTRIES;
        }
    };

    public FeedFilter(WatchedStore watchedStore) {
        this.watchedStore = watchedStore;
    }

    public int getFilteredCount() {
        return filteredIdsSession.size();
    }

    public void resetFilteredCount() {
        filteredIdsSession.clear();
    }

    public synchronized void clearCache() {
        rawCache.clear();
    }

    public boolean isTargetFeedUrl(Uri uri) {
        if (uri == null) return false;
        String host = uri.getHost();
        String path = uri.getPath();
        if (host == null || path == null) return false;
        String h = host.toLowerCase(Locale.ROOT);
        String p = path.toLowerCase(Locale.ROOT);

        if ("data.twixive.net".equals(h)) {
            return p.startsWith("/ranking/")
                    && p.endsWith(".json")
                    && !p.contains("ban-refresh")
                    && !p.contains("user-trend");
        }
        if ("api.twixive.net".equals(h)) {
            return "/api/rankings/video".equals(p);
        }
        return false;
    }

    /**
     * Intercepts TwiXive video feed JSON requests and removes watched items at the source.
     * Returns null on any error or when filtering is disabled so WebView handles normally.
     */
    public WebResourceResponse maybeFilter(WebResourceRequest request, boolean hideWatched) {
        if (!hideWatched || request == null || watchedStore == null) return null;
        String method = request.getMethod();
        if (method != null && !"GET".equalsIgnoreCase(method)) return null;

        Uri uri = request.getUrl();
        if (!isTargetFeedUrl(uri)) return null;

        Set<String> watchedSnapshot = watchedStore.snapshotKeys();
        if (watchedSnapshot.isEmpty()) return null;

        String requestUrl = uri.toString();
        String fetchUrl = upgradeInitialFeedUrl(uri, requestUrl);

        Map<String, String> reqHeaders = request.getRequestHeaders();
        String origin = resolveAllowedOrigin(reqHeaders);
        String ua = (reqHeaders != null && !TextUtils.isEmpty(reqHeaders.get("User-Agent")))
                ? reqHeaders.get("User-Agent")
                : DEFAULT_UA;

        String rawJson = fetchJsonWithCache(fetchUrl, ua, origin);
        if (rawJson == null && !fetchUrl.equals(requestUrl)) {
            // Fallback to original -initial.json if full .json failed
            rawJson = fetchJsonWithCache(requestUrl, ua, origin);
        }
        if (rawJson == null) return null;

        String filteredJson = filterFeedJson(rawJson, watchedSnapshot);
        if (filteredJson == null) return null;

        byte[] bytes = filteredJson.getBytes(StandardCharsets.UTF_8);
        Map<String, String> respHeaders = new HashMap<>();
        respHeaders.put("Access-Control-Allow-Origin", origin);
        respHeaders.put("Vary", "Origin");
        respHeaders.put("Cache-Control", "no-store, no-cache, must-revalidate");
        respHeaders.put("Pragma", "no-cache");
        respHeaders.put("Content-Type", "application/json; charset=utf-8");

        return new WebResourceResponse(
                "application/json",
                "UTF-8",
                200,
                "OK",
                respHeaders,
                new ByteArrayInputStream(bytes)
        );
    }

    /**
     * Upgrades data.twixive.net/ranking/*-initial.json (50 items) to full *.json (~1000 items)
     * so filtering out watched videos still yields full 50-item pages for infinite pagination.
     */
    private static String upgradeInitialFeedUrl(Uri uri, String originalUrl) {
        String host = uri.getHost();
        String path = uri.getPath();
        if (host != null && "data.twixive.net".equalsIgnoreCase(host)
                && path != null && path.endsWith("-initial.json")) {
            String fullPath = path.substring(0, path.length() - "-initial.json".length()) + ".json";
            return uri.buildUpon().path(fullPath).build().toString();
        }
        return originalUrl;
    }

    private static String resolveAllowedOrigin(Map<String, String> reqHeaders) {
        if (reqHeaders != null) {
            for (Map.Entry<String, String> e : reqHeaders.entrySet()) {
                if ("origin".equalsIgnoreCase(e.getKey()) && e.getValue() != null) {
                    String val = e.getValue().trim();
                    if (val.equals("https://twixive.net") || val.endsWith(".twixive.net")) {
                        return val;
                    }
                }
            }
        }
        return DEFAULT_ORIGIN;
    }

    private String fetchJsonWithCache(String urlStr, String userAgent, String origin) {
        long now = System.currentTimeMillis();
        synchronized (this) {
            CacheEntry cached = rawCache.get(urlStr);
            if (cached != null && (now - cached.fetchedAt) < RAW_CACHE_TTL_MS) {
                return cached.body;
            }
        }

        HttpURLConnection conn = null;
        try {
            conn = (HttpURLConnection) new URL(urlStr).openConnection();
            conn.setRequestMethod("GET");
            conn.setConnectTimeout(8000);
            conn.setReadTimeout(10000);
            conn.setInstanceFollowRedirects(true);
            conn.setRequestProperty("User-Agent", userAgent);
            conn.setRequestProperty("Origin", origin);
            conn.setRequestProperty("Accept", "application/json");

            int code = conn.getResponseCode();
            if (code != 200) return null;

            String body = readStreamUtf8(conn.getInputStream());
            if (body == null || body.isEmpty()) return null;

            synchronized (this) {
                rawCache.put(urlStr, new CacheEntry(body, System.currentTimeMillis()));
            }
            return body;
        } catch (Exception ignored) {
            return null;
        } finally {
            if (conn != null) {
                try { conn.disconnect(); } catch (Exception ignored) {}
            }
        }
    }

    private static String readStreamUtf8(InputStream is) {
        if (is == null) return null;
        try (InputStream in = is; ByteArrayOutputStream out = new ByteArrayOutputStream()) {
            byte[] buf = new byte[8192];
            int n;
            while ((n = in.read(buf)) != -1) {
                out.write(buf, 0, n);
            }
            return out.toString("UTF-8");
        } catch (Exception ignored) {
            return null;
        }
    }

    /**
     * Parses feed JSON and removes any item matching watchedSnapshot.
     * Safety guard: never returns an empty items array if the raw feed had items,
     * preventing blank/empty screens if all items in a feed were already watched.
     */
    String filterFeedJson(String rawJson, Set<String> watchedSnapshot) {
        try {
            JSONObject root = new JSONObject(rawJson);
            JSONArray items = root.optJSONArray("items");
            if (items == null || items.length() == 0) {
                return rawJson;
            }

            JSONArray kept = new JSONArray();
            int removed = 0;

            for (int i = 0; i < items.length(); i++) {
                JSONObject item = items.optJSONObject(i);
                if (item == null) {
                    kept.put(items.opt(i));
                    continue;
                }
                JSONObject video = item.optJSONObject("video");
                JSONObject target = video != null ? video : item;

                String id = target.optString("id", "");
                String postId = target.optString("postId", "");
                String url = target.optString("url", "");
                String thumbnail = target.optString("thumbnail", "");

                if (WatchedStore.isFeedItemWatched(watchedSnapshot, id, postId, url, thumbnail)) {
                    removed++;
                    String dedupKey = !id.isEmpty() ? id : (!postId.isEmpty() ? postId : url);
                    if (!dedupKey.isEmpty()) {
                        filteredIdsSession.add(dedupKey);
                    }
                } else {
                    kept.put(item);
                }
            }

            // Safety guard: never leave the feed completely empty
            if (kept.length() == 0) {
                return rawJson;
            }
            if (removed == 0) {
                return rawJson;
            }

            root.put("items", kept);
            return root.toString();
        } catch (Exception ignored) {
            return null;
        }
    }
}
