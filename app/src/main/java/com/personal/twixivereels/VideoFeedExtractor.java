package com.personal.twixivereels;

import android.annotation.SuppressLint;
import android.content.Context;
import android.net.Uri;
import android.os.Handler;
import android.os.Looper;
import android.webkit.CookieManager;
import android.webkit.WebChromeClient;
import android.webkit.WebResourceRequest;
import android.webkit.WebResourceResponse;
import android.webkit.WebSettings;
import android.webkit.WebView;
import android.webkit.WebViewClient;

import java.io.BufferedReader;
import java.io.ByteArrayInputStream;
import java.io.InputStreamReader;
import java.net.HttpURLConnection;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Extracts direct native video URLs (.mp4 / .m3u8) from TwiXive pages using:
 * 1) Fast direct HTTPS HTML scan (instant, zero WebView overhead)
 * 2) Automatic hidden headless WebView sniffer fallback (for JS/SPA rendered feeds),
 *    with strict ad blocking so zero ads are ever loaded or shown.
 */
public class VideoFeedExtractor {

    public interface Listener {
        void onVideosFound(List<ReelItem> newItems, int totalCount);
        void onStatus(String message);
        void onFinished(int totalCount, String errorMessage);
    }

    private static final String MOBILE_UA =
            "Mozilla/5.0 (Linux; Android 14; Pixel 8) AppleWebKit/537.36 "
                    + "(KHTML, like Gecko) Chrome/126.0.0.0 Mobile Safari/537.36";

    private static final WebResourceResponse EMPTY_RESPONSE =
            new WebResourceResponse("text/plain", "UTF-8", 204, "No Content",
                    Collections.emptyMap(), new ByteArrayInputStream(new byte[0]));

    private static final Pattern TWIMG_MP4_PATTERN = Pattern.compile(
            "https://video\\.twimg\\.com/[A-Za-z0-9_./\\-%]+\\.(?:mp4|m3u8)(?:\\?[A-Za-z0-9_=&%\\-]*)?");
    private static final Pattern GENERIC_VIDEO_PATTERN = Pattern.compile(
            "https://[A-Za-z0-9._\\-]+/[A-Za-z0-9_./\\-%]+\\.(?:mp4|m3u8)(?:\\?[A-Za-z0-9_=&%\\-]*)?");

    private static final String JS_SNIFFER_SCRIPT =
            "(function() {"
                    + "  var out = [];"
                    + "  function add(u) {"
                    + "    if (!u || typeof u !== 'string') return;"
                    + "    if (u.indexOf('https://') === 0 && (u.indexOf('.mp4') !== -1 || u.indexOf('.m3u8') !== -1)) {"
                    + "      out.push(u);"
                    + "    }"
                    + "  }"
                    + "  var vs = document.querySelectorAll('video, video source');"
                    + "  for (var i = 0; i < vs.length; i++) {"
                    + "    add(vs[i].currentSrc || vs[i].src || vs[i].getAttribute('src') || vs[i].getAttribute('data-src'));"
                    + "  }"
                    + "  var html = document.documentElement ? document.documentElement.innerHTML : '';"
                    + "  var re = /https:\\/\\/video\\.twimg\\.com\\/[A-Za-z0-9_.\\/-]+\\.(?:mp4|m3u8)(?:\\?[A-Za-z0-9_=&%-]*)?/g;"
                    + "  var m;"
                    + "  while ((m = re.exec(html)) !== null) { add(m[0]); }"
                    + "  window.scrollBy(0, window.innerHeight * 0.9);"
                    + "  return JSON.stringify(out);"
                    + "})();";

    private final Context context;
    private final AdBlocker adBlocker;
    private final Handler mainHandler = new Handler(Looper.getMainLooper());
    private final Set<String> seenKeys = Collections.synchronizedSet(new LinkedHashSet<>());

    private WebView hiddenSniffer;
    private Runnable sniffPollRunnable;
    private int generation = 0;
    private int sniffTicks = 0;
    private String currentSourceUrl = "";

    public VideoFeedExtractor(Context context, AdBlocker adBlocker) {
        this.context = context.getApplicationContext();
        this.adBlocker = adBlocker;
    }

    public void stop() {
        generation++;
        mainHandler.post(this::destroySniffer);
    }

    public void loadFeed(final String pageUrl, final Listener listener) {
        stop();
        final int myGen = generation;
        currentSourceUrl = pageUrl;
        seenKeys.clear();

        mainHandler.post(() -> listener.onStatus("正在解析视频流…"));

        new Thread(() -> {
            List<ReelItem> directItems = new ArrayList<>();
            try {
                String html = fetchHtml(pageUrl);
                if (myGen != generation) return;
                directItems = parseVideosFromText(html, pageUrl);
                if (!directItems.isEmpty()) {
                    final List<ReelItem> foundSnapshot = directItems;
                    mainHandler.post(() -> {
                        if (myGen != generation) return;
                        listener.onVideosFound(foundSnapshot, seenKeys.size());
                    });
                }
            } catch (Exception ignored) {
                // Fall through to headless WebView sniffer
            }

            if (myGen != generation) return;

            final boolean hasAny = !directItems.isEmpty();
            if (directItems.size() >= 6) {
                mainHandler.post(() -> {
                    if (myGen != generation) return;
                    listener.onFinished(seenKeys.size(), null);
                });
            } else {
                // Need JS execution / dynamic feed loading via hidden WebView sniffer
                mainHandler.post(() -> {
                    if (myGen != generation) return;
                    listener.onStatus(!hasAny
                            ? "正在后台抓取视频直链…"
                            : "已找到 " + seenKeys.size() + " 条，继续加载更多…");
                    startHeadlessSniffer(pageUrl, myGen, listener);
                });
            }
        }).start();
    }

    public void loadMore(final Listener listener) {
        if (currentSourceUrl == null || currentSourceUrl.isEmpty()) {
            return;
        }
        final int myGen = generation;
        mainHandler.post(() -> {
            if (hiddenSniffer != null) {
                runJsSniffTick(myGen, listener, 4);
            } else {
                startHeadlessSniffer(currentSourceUrl, myGen, listener);
            }
        });
    }

    private String fetchHtml(String urlStr) throws Exception {
        HttpURLConnection conn = (HttpURLConnection) new URL(urlStr).openConnection();
        conn.setRequestMethod("GET");
        conn.setConnectTimeout(12000);
        conn.setReadTimeout(12000);
        conn.setInstanceFollowRedirects(true);
        conn.setRequestProperty("User-Agent", MOBILE_UA);
        conn.setRequestProperty("Accept", "text/html,application/xhtml+xml,application/xml;q=0.9,*/*;q=0.8");
        conn.setRequestProperty("Accept-Language", "ja,en;q=0.9,zh-CN;q=0.8");
        String cookie = CookieManager.getInstance().getCookie(urlStr);
        if (cookie != null && !cookie.isEmpty()) {
            conn.setRequestProperty("Cookie", cookie);
        }
        try {
            int code = conn.getResponseCode();
            if (code < 200 || code >= 300) {
                throw new Exception("HTTP " + code);
            }
            StringBuilder sb = new StringBuilder();
            try (BufferedReader br = new BufferedReader(
                    new InputStreamReader(conn.getInputStream(), StandardCharsets.UTF_8))) {
                String line;
                while ((line = br.readLine()) != null) {
                    sb.append(line).append('\n');
                }
            }
            return sb.toString();
        } finally {
            conn.disconnect();
        }
    }

    private List<ReelItem> parseVideosFromText(String raw, String sourcePage) {
        List<ReelItem> found = new ArrayList<>();
        if (raw == null || raw.isEmpty()) {
            return found;
        }
        String normalized = raw
                .replace("\\/", "/")
                .replace("\\u0026", "&")
                .replace("&amp;", "&");

        collectMatches(TWIMG_MP4_PATTERN.matcher(normalized), sourcePage, found);
        if (found.isEmpty()) {
            collectMatches(GENERIC_VIDEO_PATTERN.matcher(normalized), sourcePage, found);
        }
        return found;
    }

    private void collectMatches(Matcher matcher, String sourcePage, List<ReelItem> out) {
        while (matcher.find()) {
            String url = matcher.group();
            addIfNew(url, sourcePage, out);
        }
    }

    private void addIfNew(String url, String sourcePage, List<ReelItem> out) {
        if (!ReelItem.isVideoUrl(url)) return;
        String lower = url.toLowerCase(Locale.ROOT);
        if (lower.contains("exoclick") || lower.contains("juicyads") || lower.contains("adsterra")) {
            return;
        }
        String key = ReelItem.buildDedupeKey(url);
        if (seenKeys.add(key)) {
            out.add(new ReelItem(url, sourcePage));
        }
    }

    @SuppressLint("SetJavaScriptEnabled")
    private void startHeadlessSniffer(final String pageUrl, final int myGen, final Listener listener) {
        destroySniffer();
        sniffTicks = 0;

        hiddenSniffer = new WebView(context);
        WebSettings settings = hiddenSniffer.getSettings();
        settings.setJavaScriptEnabled(true);
        settings.setDomStorageEnabled(true);
        settings.setDatabaseEnabled(true);
        settings.setMediaPlaybackRequiresUserGesture(false);
        settings.setLoadsImagesAutomatically(false);
        settings.setBlockNetworkImage(true);
        settings.setUserAgentString(MOBILE_UA);
        settings.setMixedContentMode(WebSettings.MIXED_CONTENT_NEVER_ALLOW);
        settings.setSupportMultipleWindows(false);

        CookieManager.getInstance().setAcceptCookie(true);
        CookieManager.getInstance().setAcceptThirdPartyCookies(hiddenSniffer, false);

        hiddenSniffer.setWebChromeClient(new WebChromeClient());
        hiddenSniffer.setWebViewClient(new WebViewClient() {
            @Override
            public WebResourceResponse shouldInterceptRequest(WebView view, WebResourceRequest request) {
                if (myGen != generation || request == null || request.getUrl() == null) {
                    return EMPTY_RESPONSE;
                }
                Uri uri = request.getUrl();
                String urlStr = uri.toString();

                // Intercept discovered video URLs straight into native player!
                if (ReelItem.isVideoUrl(urlStr)) {
                    List<ReelItem> added = new ArrayList<>();
                    addIfNew(urlStr, pageUrl, added);
                    if (!added.isEmpty()) {
                        mainHandler.post(() -> {
                            if (myGen != generation) return;
                            listener.onVideosFound(added, seenKeys.size());
                        });
                    }
                    // Don't waste bandwidth downloading the video inside the hidden WebView
                    return EMPTY_RESPONSE;
                }

                // Block ads, trackers, and fonts inside the hidden sniffer
                if (adBlocker.shouldBlock(uri)) {
                    return EMPTY_RESPONSE;
                }
                String lower = urlStr.toLowerCase(Locale.ROOT);
                if (lower.endsWith(".jpg") || lower.endsWith(".jpeg") || lower.endsWith(".png")
                        || lower.endsWith(".webp") || lower.endsWith(".gif") || lower.endsWith(".woff2")) {
                    return EMPTY_RESPONSE;
                }
                return super.shouldInterceptRequest(view, request);
            }

            @Override
            public boolean shouldOverrideUrlLoading(WebView view, WebResourceRequest request) {
                if (request == null || request.getUrl() == null) return true;
                String host = request.getUrl().getHost();
                return !adBlocker.isAllowedNavigationHost(host);
            }

            @Override
            public void onPageFinished(WebView view, String url) {
                if (myGen != generation) return;
                runJsSniffTick(myGen, listener, 8);
            }
        });

        hiddenSniffer.loadUrl(pageUrl);

        // Also start a gentle polling loop in case SPA keeps rendering
        scheduleSniffPoll(myGen, listener, 10, 1400);
    }

    private void runJsSniffTick(final int myGen, final Listener listener, final int maxTicks) {
        if (myGen != generation || hiddenSniffer == null) return;
        hiddenSniffer.evaluateJavascript(JS_SNIFFER_SCRIPT, value -> {
            if (myGen != generation) return;
            if (value != null && value.length() > 4 && !"null".equals(value)) {
                List<ReelItem> added = parseVideosFromText(value, currentSourceUrl);
                if (!added.isEmpty()) {
                    listener.onVideosFound(added, seenKeys.size());
                }
            }
            sniffTicks++;
            if (sniffTicks >= maxTicks) {
                cancelSniffPoll();
                listener.onFinished(seenKeys.size(),
                        seenKeys.isEmpty() ? "未自动抓取到视频直链，可尝试切换网页模式或换一个榜单" : null);
            }
        });
    }

    private void scheduleSniffPoll(final int myGen, final Listener listener, final int maxTicks, final long delayMs) {
        cancelSniffPoll();
        sniffPollRunnable = new Runnable() {
            @Override
            public void run() {
                if (myGen != generation || hiddenSniffer == null) return;
                runJsSniffTick(myGen, listener, maxTicks);
                if (sniffTicks < maxTicks && myGen == generation) {
                    mainHandler.postDelayed(this, delayMs);
                }
            }
        };
        mainHandler.postDelayed(sniffPollRunnable, delayMs);
    }

    private void cancelSniffPoll() {
        if (sniffPollRunnable != null) {
            mainHandler.removeCallbacks(sniffPollRunnable);
            sniffPollRunnable = null;
        }
    }

    public void destroySniffer() {
        cancelSniffPoll();
        if (hiddenSniffer != null) {
            hiddenSniffer.stopLoading();
            hiddenSniffer.destroy();
            hiddenSniffer = null;
        }
    }
}
