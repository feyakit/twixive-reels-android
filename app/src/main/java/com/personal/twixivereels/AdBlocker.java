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
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicInteger;

public class AdBlocker {

    private static final String PREFS_NAME = "twixive_adblock_prefs";
    private static final String KEY_ENABLED = "adblock_enabled";
    private static final String KEY_STRICT_MODE = "strict_mode_enabled";
    private static final String KEY_CUSTOM_HOSTS = "custom_blocked_hosts";
    private static final String KEY_CUSTOM_ALLOW_HOSTS = "custom_allowed_hosts";
    private static final int MAX_LOGGED_HOSTS = 200;

    // Core site & X/Twitter media hosts — never blocked
    private static final Set<String> CORE_ALLOWLIST = new HashSet<>();
    // Safe non-ad web infrastructure CDNs allowed even in Strict Mode
    private static final Set<String> INFRA_ALLOWLIST = new HashSet<>();

    static {
        CORE_ALLOWLIST.add("twixive.net");
        CORE_ALLOWLIST.add("twimg.com");
        CORE_ALLOWLIST.add("x.com");
        CORE_ALLOWLIST.add("twitter.com");
        CORE_ALLOWLIST.add("t.co");

        INFRA_ALLOWLIST.add("fonts.googleapis.com");
        INFRA_ALLOWLIST.add("fonts.gstatic.com");
        INFRA_ALLOWLIST.add("cdnjs.cloudflare.com");
        INFRA_ALLOWLIST.add("cdn.jsdelivr.net");
        INFRA_ALLOWLIST.add("unpkg.com");
    }

    // Checked BEFORE CORE_ALLOWLIST because twixive.net proxies Bance DSP/SSP ads
    // through its own subdomains (api/data/assets.twixive.net).
    private static final String[] FIRST_PARTY_AD_PATTERNS = new String[]{
            "/api/partner-content/",
            "/partner-content/",
            "/proxy/dsp-image/",
            "/proxy/dsp-track/",
            "/proxy/ssp-track/",
            "/dsp-track/",
            "/ssp-track/",
            "/runtime/ad-delivery",
            "/ad-delivery-",
            "/insight/im-uid",
            "/insight/infomark",
            "/pc-runtime/insight/",
            "bnc_ad_",
            "mdomain=twixive.net"
    };

    private static final String[] BLOCKED_URL_PATTERNS = new String[]{
            "/pagead/",
            "/adsense/",
            "/adserver",
            "/popunder",
            "/pop.js",
            "/native-ad",
            "/banner/",
            "/banners/",
            "exoclick",
            "exosrv",
            "realsrv",
            "magsrv",
            "pemsrv",
            "orbsrv",
            "wpnsrv",
            "exdynsrv",
            "juicyads",
            "trafficjunky",
            "trafficstars",
            "trafficfactory",
            "tsyndicate",
            "adsterra",
            "highperformanceformat",
            "profitablegatecpm",
            "effectivegatecpm",
            "clickadu",
            "hilltopads",
            "monetag",
            "propellerads",
            "popads",
            "popcash",
            "admaven",
            "adskeeper",
            "bidgear",
            "clickaine",
            "galaksion",
            "doubleclick.net",
            "googlesyndication.com",
            "admax.shinobi.jp",
            "shinobi.jp",
            "i-mobile.co.jp",
            "ad-stir.com",
            "genieesspv.jp",
            "gmossp-sp.jp",
            "fam-ad.com",
            "a8.net",
            "accesstrade.net",
            "afi-b.com",
            "app-adforce.jp",
            "adlantis.jp",
            "dmm.com/ad",
            "widget-api.dmm.com",
            "bance.jp",
            "toptoon.jp",
            "cloudflareinsights.com",
            "stripchat",
            "chaturbate",
            "bongacams",
            "livejasmin",
            "camsoda",
            "cam4"
    };

    private final SharedPreferences prefs;
    private final Set<String> builtInHosts = new HashSet<>();
    private final Set<String> customHosts = new HashSet<>();
    private final Set<String> customAllowHosts = new HashSet<>();
    private final ConcurrentHashMap<String, Boolean> hostDecisionCache = new ConcurrentHashMap<>();
    private final AtomicInteger blockedCount = new AtomicInteger(0);
    private final Map<String, Boolean> recentHostDecisions =
            Collections.synchronizedMap(new LinkedHashMap<String, Boolean>(64, 0.75f, true) {
                @Override
                protected boolean removeEldestEntry(Map.Entry<String, Boolean> eldest) {
                    return size() > MAX_LOGGED_HOSTS;
                }
            });

    private volatile boolean enabled;
    private volatile boolean strictMode;

    public AdBlocker(Context context) {
        this.prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE);
        this.enabled = prefs.getBoolean(KEY_ENABLED, true);
        // Strict mode ON by default: blocks unknown third-party ad/tracker domains automatically
        this.strictMode = prefs.getBoolean(KEY_STRICT_MODE, true);
        loadBuiltInHosts(context);
        loadHostSet(KEY_CUSTOM_HOSTS, customHosts);
        loadHostSet(KEY_CUSTOM_ALLOW_HOSTS, customAllowHosts);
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

    private void loadHostSet(String key, Set<String> target) {
        target.clear();
        String saved = prefs.getString(key, "");
        if (!TextUtils.isEmpty(saved)) {
            for (String line : saved.split("\\r?\\n")) {
                String host = normalizeHost(line);
                if (!host.isEmpty()) {
                    target.add(host);
                }
            }
        }
    }

    private String joinSorted(Set<String> set) {
        List<String> sorted = new ArrayList<>(set);
        Collections.sort(sorted);
        return TextUtils.join("\n", sorted);
    }

    public boolean isEnabled() {
        return enabled;
    }

    public void setEnabled(boolean enabled) {
        this.enabled = enabled;
        hostDecisionCache.clear();
        prefs.edit().putBoolean(KEY_ENABLED, enabled).apply();
    }

    public boolean isStrictMode() {
        return strictMode;
    }

    public void setStrictMode(boolean strictMode) {
        this.strictMode = strictMode;
        hostDecisionCache.clear();
        prefs.edit().putBoolean(KEY_STRICT_MODE, strictMode).apply();
    }

    public int getBlockedCount() {
        return blockedCount.get();
    }

    public void resetBlockedCount() {
        blockedCount.set(0);
        recentHostDecisions.clear();
        hostDecisionCache.clear();
    }

    public String getCustomHostsText() {
        return joinSorted(customHosts);
    }

    public void setCustomHostsText(String rawText) {
        replaceHostSet(KEY_CUSTOM_HOSTS, customHosts, rawText);
    }

    public String getCustomAllowHostsText() {
        return joinSorted(customAllowHosts);
    }

    public void addBlockedHost(String rawHost) {
        String host = normalizeHost(rawHost);
        if (host.isEmpty()) return;
        customAllowHosts.remove(host);
        customHosts.add(host);
        hostDecisionCache.clear();
        prefs.edit()
                .putString(KEY_CUSTOM_HOSTS, joinSorted(customHosts))
                .putString(KEY_CUSTOM_ALLOW_HOSTS, joinSorted(customAllowHosts))
                .apply();
    }

    public void addAllowedHost(String rawHost) {
        String host = normalizeHost(rawHost);
        if (host.isEmpty()) return;
        customHosts.remove(host);
        customAllowHosts.add(host);
        hostDecisionCache.clear();
        prefs.edit()
                .putString(KEY_CUSTOM_HOSTS, joinSorted(customHosts))
                .putString(KEY_CUSTOM_ALLOW_HOSTS, joinSorted(customAllowHosts))
                .apply();
    }

    private void replaceHostSet(String key, Set<String> target, String rawText) {
        Set<String> updated = new HashSet<>();
        if (rawText != null) {
            for (String line : rawText.split("[\\r\\n,;\\s]+")) {
                String host = normalizeHost(line);
                if (!host.isEmpty()) {
                    updated.add(host);
                }
            }
        }
        hostDecisionCache.clear();
        target.clear();
        target.addAll(updated);
        prefs.edit().putString(key, joinSorted(target)).apply();
    }

    public List<Map.Entry<String, Boolean>> getRecentHostEntries() {
        List<Map.Entry<String, Boolean>> list;
        synchronized (recentHostDecisions) {
            list = new ArrayList<>(recentHostDecisions.entrySet());
        }
        Collections.reverse(list);
        return list;
    }

    public boolean isAllowedNavigationHost(String host) {
        if (TextUtils.isEmpty(host)) {
            return false;
        }
        String lower = host.toLowerCase(Locale.ROOT);
        return matchesDomainSet(lower, CORE_ALLOWLIST) || matchesDomainSet(lower, customAllowHosts);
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

        // Ultra-fast path for X/Twitter video & thumbnail CDN (zero string allocations, zero pattern scan)
        if (lowerHost.equals("video.twimg.com") || lowerHost.equals("pbs.twimg.com")
                || lowerHost.equals("abs.twimg.com") || lowerHost.endsWith(".twimg.com")) {
            return false;
        }

        // Core first-party domain: only check first-party proxied Bance ad paths on twixive.net
        boolean isFirstParty = lowerHost.equals("twixive.net") || lowerHost.endsWith(".twixive.net");
        if (isFirstParty) {
            String path = uri.getEncodedPath();
            String query = uri.getEncodedQuery();
            String target = (path != null ? path : "") + (query != null ? "?" + query : "");
            String lowerTarget = target.toLowerCase(Locale.ROOT);
            for (String pattern : FIRST_PARTY_AD_PATTERNS) {
                if (lowerTarget.contains(pattern)) {
                    blockedCount.incrementAndGet();
                    recordDecision(lowerHost, true);
                    return true;
                }
            }
            return false;
        }

        // Always allow other core site hosts (x.com, twitter.com, t.co)
        if (matchesDomainSet(lowerHost, CORE_ALLOWLIST)) {
            return false;
        }

        // O(1) cached host decision for repeated third-party hosts
        Boolean cachedDecision = hostDecisionCache.get(lowerHost);
        if (cachedDecision != null) {
            if (cachedDecision) blockedCount.incrementAndGet();
            return cachedDecision;
        }

        // User-defined custom allowlist overrides strict & built-in rules
        if (matchesDomainSet(lowerHost, customAllowHosts)) {
            hostDecisionCache.put(lowerHost, Boolean.FALSE);
            recordDecision(lowerHost, false);
            return false;
        }

        // Explicit blocklist (custom or built-in)
        if (matchesDomainSet(lowerHost, customHosts) || matchesDomainSet(lowerHost, builtInHosts)) {
            hostDecisionCache.put(lowerHost, Boolean.TRUE);
            blockedCount.incrementAndGet();
            recordDecision(lowerHost, true);
            return true;
        }

        // URL pattern match
        String fullUrl = uri.toString().toLowerCase(Locale.ROOT);
        for (String pattern : BLOCKED_URL_PATTERNS) {
            if (fullUrl.contains(pattern)) {
                blockedCount.incrementAndGet();
                recordDecision(lowerHost, true);
                return true;
            }
        }

        // Safe infrastructure CDNs
        if (matchesDomainSet(lowerHost, INFRA_ALLOWLIST)) {
            hostDecisionCache.put(lowerHost, Boolean.FALSE);
            recordDecision(lowerHost, false);
            return false;
        }

        // Strict Mode: block ALL other unknown third-party domains (catches rotating ad networks!)
        if (strictMode) {
            hostDecisionCache.put(lowerHost, Boolean.TRUE);
            blockedCount.incrementAndGet();
            recordDecision(lowerHost, true);
            return true;
        }

        hostDecisionCache.put(lowerHost, Boolean.FALSE);
        recordDecision(lowerHost, false);
        return false;
    }

    private void recordDecision(String host, boolean blocked) {
        if (!TextUtils.isEmpty(host)) {
            recentHostDecisions.put(host, blocked);
        }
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
