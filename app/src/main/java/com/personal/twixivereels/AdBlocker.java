package com.personal.twixivereels;

import android.content.Context;
import android.content.SharedPreferences;
import android.net.Uri;
import android.text.TextUtils;

import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.concurrent.atomic.AtomicInteger;

public class AdBlocker {

    private static final String PREFS_NAME = "twixive_adblock_prefs";
    private static final String KEY_ENABLED = "adblock_enabled";
    private static final String KEY_CUSTOM_HOSTS = "custom_blocked_hosts";

    private static final Set<String> ALLOWLIST_HOSTS = new HashSet<>();

    static {
        ALLOWLIST_HOSTS.add("twixive.net");
        ALLOWLIST_HOSTS.add("twimg.com");
        ALLOWLIST_HOSTS.add("x.com");
        ALLOWLIST_HOSTS.add("twitter.com");
        ALLOWLIST_HOSTS.add("t.co");
    }

    private static final String[] BLOCKED_URL_PATTERNS = new String[]{
            "/pagead/",
            "/adsense/",
            "/adserver",
            "/popunder",
            "/pop.js",
            "exoclick",
            "juicyads",
            "trafficjunky",
            "trafficstars",
            "adsterra",
            "highperformanceformat",
            "profitablegatecpm",
            "clickadu",
            "doubleclick.net",
            "googlesyndication.com",
            "admax.shinobi.jp"
    };

    private final SharedPreferences prefs;
    private final Set<String> builtInHosts = new HashSet<>();
    private final Set<String> customHosts = new HashSet<>();
    private final AtomicInteger blockedCount = new AtomicInteger(0);
    private volatile boolean enabled;

    public AdBlocker(Context context) {
        this.prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE);
        this.enabled = prefs.getBoolean(KEY_ENABLED, true);
        loadBuiltInHosts(context);
        loadCustomHosts();
    }

    private void loadBuiltInHosts(Context context) {
        try (InputStream is = context.getAssets().open("adblock_hosts.txt");
             BufferedReader br = new BufferedReader(new InputStreamReader(is, StandardCharsets.UTF_8))) {
            String line;
            while ((line = br.readLine()) != null) {
                String host = normalizeHost(line);
                if (!host.isEmpty()) {
                    builtInHosts.add(host);
                }
            }
        } catch (IOException ignored) {
        }
    }

    private void loadCustomHosts() {
        customHosts.clear();
        String saved = prefs.getString(KEY_CUSTOM_HOSTS, "");
        if (!TextUtils.isEmpty(saved)) {
            for (String line : saved.split("\\r?\\n")) {
                String host = normalizeHost(line);
                if (!host.isEmpty()) {
                    customHosts.add(host);
                }
            }
        }
    }

    public boolean isEnabled() {
        return enabled;
    }

    public void setEnabled(boolean enabled) {
        this.enabled = enabled;
        prefs.edit().putBoolean(KEY_ENABLED, enabled).apply();
    }

    public int getBlockedCount() {
        return blockedCount.get();
    }

    public void resetBlockedCount() {
        blockedCount.set(0);
    }

    public String getCustomHostsText() {
        List<String> sorted = new ArrayList<>(customHosts);
        Collections.sort(sorted);
        return TextUtils.join("\n", sorted);
    }

    public void setCustomHostsText(String rawText) {
        Set<String> updated = new HashSet<>();
        if (rawText != null) {
            for (String line : rawText.split("[\\r\\n,;\\s]+")) {
                String host = normalizeHost(line);
                if (!host.isEmpty()) {
                    updated.add(host);
                }
            }
        }
        customHosts.clear();
        customHosts.addAll(updated);
        prefs.edit().putString(KEY_CUSTOM_HOSTS, getCustomHostsText()).apply();
    }

    public boolean isAllowedNavigationHost(String host) {
        if (TextUtils.isEmpty(host)) {
            return false;
        }
        String lower = host.toLowerCase(Locale.ROOT);
        if (matchesDomainSet(lower, ALLOWLIST_HOSTS)) {
            return true;
        }
        return false;
    }

    public boolean shouldBlock(Uri uri) {
        if (!enabled || uri == null) {
            return false;
        }
        String host = uri.getHost();
        if (TextUtils.isEmpty(host)) {
            return false;
        }
        String lowerHost = host.toLowerCase(Locale.ROOT);

        // Never block core site or X/Twitter video CDN hosts
        if (matchesDomainSet(lowerHost, ALLOWLIST_HOSTS)) {
            return false;
        }

        if (matchesDomainSet(lowerHost, customHosts) || matchesDomainSet(lowerHost, builtInHosts)) {
            blockedCount.incrementAndGet();
            return true;
        }

        String fullUrl = uri.toString().toLowerCase(Locale.ROOT);
        for (String pattern : BLOCKED_URL_PATTERNS) {
            if (fullUrl.contains(pattern)) {
                blockedCount.incrementAndGet();
                return true;
            }
        }

        return false;
    }

    private boolean matchesDomainSet(String host, Set<String> domainSet) {
        if (domainSet.isEmpty()) {
            return false;
        }
        String current = host;
        while (!current.isEmpty()) {
            if (domainSet.contains(current)) {
                return true;
            }
            int dot = current.indexOf('.');
            if (dot == -1) {
                break;
            }
            current = current.substring(dot + 1);
        }
        return false;
    }

    private static String normalizeHost(String raw) {
        if (raw == null) {
            return "";
        }
        String s = raw.trim().toLowerCase(Locale.ROOT);
        if (s.isEmpty() || s.startsWith("#")) {
            return "";
        }
        if (s.startsWith("http://") || s.startsWith("https://")) {
            Uri uri = Uri.parse(s);
            if (uri.getHost() != null) {
                s = uri.getHost().toLowerCase(Locale.ROOT);
            }
        }
        if (s.startsWith("||")) {
            s = s.substring(2);
        }
        int caret = s.indexOf('^');
        if (caret != -1) {
            s = s.substring(0, caret);
        }
        int slash = s.indexOf('/');
        if (slash != -1) {
            s = s.substring(0, slash);
        }
        if (s.startsWith("www.")) {
            s = s.substring(4);
        }
        return s.trim();
    }
}
