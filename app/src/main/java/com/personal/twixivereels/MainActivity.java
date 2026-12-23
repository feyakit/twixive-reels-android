package com.personal.twixivereels;

import android.annotation.SuppressLint;
import android.app.Activity;
import android.app.AlertDialog;
import android.app.DownloadManager;
import android.content.ClipData;
import android.content.ClipboardManager;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.graphics.Bitmap;
import android.graphics.Color;
import android.graphics.Insets;
import android.graphics.drawable.GradientDrawable;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.os.Environment;
import android.os.Message;
import android.text.InputType;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewConfiguration;
import android.view.ViewGroup;
import android.view.Window;
import android.view.WindowInsets;
import android.view.WindowInsetsController;
import android.view.WindowManager;
import android.webkit.CookieManager;
import android.webkit.RenderProcessGoneDetail;
import android.webkit.URLUtil;
import android.webkit.WebChromeClient;
import android.webkit.WebResourceError;
import android.webkit.WebResourceRequest;
import android.webkit.WebResourceResponse;
import android.webkit.WebSettings;
import android.webkit.WebView;
import android.webkit.WebViewClient;
import android.widget.EditText;
import android.widget.FrameLayout;
import android.widget.ProgressBar;
import android.widget.TextView;
import android.widget.Toast;

import java.io.BufferedReader;
import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.util.Collections;
import java.util.List;
import java.util.Locale;
import java.util.Map;

public class MainActivity extends Activity {

    private static final int BG_SLATE_950 = 0xFF020617;
    private static final String PREFS_NAME = "twixive_app_prefs";
    private static final String KEY_SOURCE_URL = "source_url";
    private static final String KEY_GLOBAL_MUTE = "global_mute";
    private static final String KEY_PLAYBACK_SPEED = "playback_speed";
    private static final String KEY_HIDE_WATCHED = "hide_watched_enabled";
    private static final String KEY_RESUME_PLAYBACK = "resume_playback_enabled";
    private static final String KEY_MENU_X = "menu_btn_x";
    private static final String KEY_MENU_Y = "menu_btn_y";

    private static final float[] SPEED_STEPS = new float[]{0.75f, 1.0f, 1.25f, 1.5f, 2.0f};
    private static final String[] SPEED_LABELS = new String[]{"0.75×", "1.0×（正常）", "1.25×", "1.5×", "2.0×"};

    private static final String[] SOURCE_LABELS = new String[]{
            "Reels 连播",
            "24小时榜单",
            "3天榜单",
            "7天榜单",
            "热门视频",
            "热门博主",
            "最新视频",
            "下载器 / 首页",
            "收藏夹 (Archives)",
            "已隐藏 (Hidden)"
    };
    private static final String[] SOURCE_URLS = new String[]{
            "https://twixive.net/reels",
            "https://twixive.net/ranking/24h",
            "https://twixive.net/ranking/3days",
            "https://twixive.net/ranking/7days",
            "https://twixive.net/trend/videos",
            "https://twixive.net/trend/users",
            "https://twixive.net/new",
            "https://twixive.net/home",
            "https://twixive.net/archives",
            "https://twixive.net/hidden"
    };

    private static final WebResourceResponse EMPTY_RESPONSE =
            new WebResourceResponse("text/plain", "UTF-8", 204, "No Content",
                    Collections.emptyMap(), new ByteArrayInputStream(new byte[0]));

    private SharedPreferences appPrefs;
    private FrameLayout rootLayout;
    private WebView webView;
    private ProgressBar webProgressBar;
    private View customVideoView;
    private WebChromeClient.CustomViewCallback customViewCallback;
    private ReelsWebChromeClient webChromeClient;
    private TextView menuButton;

    private AdBlocker adBlocker;
    private WatchedStore watchedStore;
    private FeedFilter feedFilter;
    private AppUpdater appUpdater;
    private String cosmeticJs = "";

    private boolean inFullscreenVideo = false;
    private boolean globalMute = false;
    private float playbackSpeed = 1.0f;
    private boolean hideWatched = true;
    private boolean resumePlayback = true;
    private boolean earlyInjected = false;
    private String currentSourceUrl = SOURCE_URLS[0];
    private long lastBackPressMs = 0L;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);

        Window window = getWindow();
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
        window.setStatusBarColor(BG_SLATE_950);
        window.setNavigationBarColor(BG_SLATE_950);

        appPrefs = getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE);
        currentSourceUrl = appPrefs.getString(KEY_SOURCE_URL, SOURCE_URLS[0]);
        globalMute = appPrefs.getBoolean(KEY_GLOBAL_MUTE, false);
        playbackSpeed = appPrefs.getFloat(KEY_PLAYBACK_SPEED, 1.0f);
        hideWatched = appPrefs.getBoolean(KEY_HIDE_WATCHED, true);
        resumePlayback = appPrefs.getBoolean(KEY_RESUME_PLAYBACK, true);

        adBlocker = new AdBlocker(this);
        watchedStore = new WatchedStore(this);
        feedFilter = new FeedFilter(watchedStore);
        appUpdater = new AppUpdater(this);
        cosmeticJs = loadAssetText("cosmetic.js");

        rootLayout = new FrameLayout(this);
        rootLayout.setBackgroundColor(BG_SLATE_950);
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            rootLayout.setOnApplyWindowInsetsListener((v, insets) -> {
                if (inFullscreenVideo) {
                    v.setPadding(0, 0, 0, 0);
                } else {
                    Insets sys = insets.getInsets(
                            WindowInsets.Type.systemBars() | WindowInsets.Type.displayCutout());
                    v.setPadding(sys.left, sys.top, sys.right, sys.bottom);
                }
                return insets;
            });
        }

        menuButton = buildFloatingMenuButton();
        setupDraggableMenuButton();

        setContentView(rootLayout);
        applySystemUiInsets();
        initWebView();
        attachMenuButton();

        if (!handleShareIntent(getIntent())) {
            if (savedInstanceState != null) {
                webView.restoreState(savedInstanceState);
            } else {
                webView.loadUrl(currentSourceUrl);
            }
        }

        // Safety fallback: ensure WebView never stays invisible if progress stalls
        rootLayout.postDelayed(() -> {
            if (webView != null && webView.getAlpha() < 1f) {
                webView.animate().alpha(1f).setDuration(200).start();
            }
        }, 1200);

        // Delay update check so initial Reels load gets 100% of network & CPU
        rootLayout.postDelayed(() -> {
            if (!isFinishing() && !isDestroyed()) {
                appUpdater.checkOnStartupIfEnabled();
            }
        }, 4000);
    }

    @Override
    protected void onNewIntent(Intent intent) {
        super.onNewIntent(intent);
        setIntent(intent);
        handleShareIntent(intent);
    }

    private boolean handleShareIntent(Intent intent) {
        if (intent == null) return false;
        if (Intent.ACTION_SEND.equals(intent.getAction()) && "text/plain".equals(intent.getType())) {
            String shared = intent.getStringExtra(Intent.EXTRA_TEXT);
            if (shared != null && !shared.trim().isEmpty()) {
                copyToClipboard(shared.trim());
                toast("已复制分享链接，请在首页粘贴解析");
                if (webView != null) {
                    webView.loadUrl("https://twixive.net/home");
                }
                return true;
            }
        }
        return false;
    }

    private TextView buildFloatingMenuButton() {
        TextView btn = new TextView(this);
        btn.setText("⋮");
        btn.setTextColor(0xFFF8FAFC);
        btn.setTextSize(TypedValue.COMPLEX_UNIT_SP, 19);
        btn.setGravity(Gravity.CENTER);
        btn.setAlpha(0.60f);
        GradientDrawable bg = new GradientDrawable();
        bg.setShape(GradientDrawable.OVAL);
        bg.setColor(0xB30F172A);
        bg.setStroke(dp(1), 0x40FFFFFF);
        btn.setBackground(bg);
        return btn;
    }

    @SuppressLint("ClickableViewAccessibility")
    private void setupDraggableMenuButton() {
        final int touchSlop = ViewConfiguration.get(this).getScaledTouchSlop();
        final float[] startRaw = new float[2];
        final float[] startXY = new float[2];
        final boolean[] dragging = new boolean[]{false};

        menuButton.setOnTouchListener((v, event) -> {
            switch (event.getActionMasked()) {
                case MotionEvent.ACTION_DOWN:
                    startRaw[0] = event.getRawX();
                    startRaw[1] = event.getRawY();
                    startXY[0] = v.getX();
                    startXY[1] = v.getY();
                    dragging[0] = false;
                    v.animate()
                            .scaleX(0.90f)
                            .scaleY(0.90f)
                            .alpha(0.95f)
                            .setDuration(90)
                            .setInterpolator(new android.view.animation.DecelerateInterpolator())
                            .start();
                    return true;
                case MotionEvent.ACTION_MOVE:
                    float dx = event.getRawX() - startRaw[0];
                    float dy = event.getRawY() - startRaw[1];
                    if (!dragging[0] && (Math.abs(dx) > touchSlop || Math.abs(dy) > touchSlop)) {
                        dragging[0] = true;
                    }
                    if (dragging[0]) {
                        float maxX = Math.max(0, rootLayout.getWidth() - v.getWidth());
                        float maxY = Math.max(0, rootLayout.getHeight() - v.getHeight());
                        v.setX(Math.max(0, Math.min(maxX, startXY[0] + dx)));
                        v.setY(Math.max(0, Math.min(maxY, startXY[1] + dy)));
                    }
                    return true;
                case MotionEvent.ACTION_UP:
                case MotionEvent.ACTION_CANCEL:
                    v.animate()
                            .scaleX(1.0f)
                            .scaleY(1.0f)
                            .alpha(0.60f)
                            .setDuration(180)
                            .setInterpolator(new android.view.animation.OvershootInterpolator(1.6f))
                            .start();
                    if (!dragging[0]) {
                        showControlMenu();
                    } else {
                        int parentW = rootLayout.getWidth();
                        int margin = dp(10);
                        float targetX = (v.getX() + v.getWidth() / 2f) < parentW / 2f
                                ? margin
                                : Math.max(margin, parentW - v.getWidth() - margin);
                        float targetY = v.getY();
                        v.animate()
                                .x(targetX)
                                .setDuration(220)
                                .setInterpolator(new android.view.animation.DecelerateInterpolator(1.8f))
                                .start();
                        appPrefs.edit()
                                .putFloat(KEY_MENU_X, targetX)
                                .putFloat(KEY_MENU_Y, targetY)
                                .apply();
                    }
                    return true;
            }
            return false;
        });
    }

    private void attachMenuButton() {
        if (menuButton.getParent() != null) {
            ((ViewGroup) menuButton.getParent()).removeView(menuButton);
        }
        FrameLayout.LayoutParams btnParams = new FrameLayout.LayoutParams(
                dp(38), dp(38), Gravity.TOP | Gravity.END);
        btnParams.topMargin = dp(12);
        btnParams.rightMargin = dp(10);
        rootLayout.addView(menuButton, btnParams);

        if (appPrefs.contains(KEY_MENU_X) && appPrefs.contains(KEY_MENU_Y)) {
            final float savedX = appPrefs.getFloat(KEY_MENU_X, -1f);
            final float savedY = appPrefs.getFloat(KEY_MENU_Y, -1f);
            menuButton.post(() -> {
                if (savedX >= 0 && savedY >= 0) {
                    float maxX = Math.max(0, rootLayout.getWidth() - menuButton.getWidth());
                    float maxY = Math.max(0, rootLayout.getHeight() - menuButton.getHeight());
                    menuButton.setX(Math.min(savedX, maxX));
                    menuButton.setY(Math.min(savedY, maxY));
                }
            });
        }
    }

    @SuppressLint("SetJavaScriptEnabled")
    private void initWebView() {
        webView = new WebView(this);
        webView.setBackgroundColor(BG_SLATE_950);
        webView.setAlpha(0f);
        webView.setVerticalScrollBarEnabled(false);
        webView.setHorizontalScrollBarEnabled(false);
        webView.setOverScrollMode(View.OVER_SCROLL_NEVER);

        WebSettings settings = webView.getSettings();
        settings.setJavaScriptEnabled(true);
        settings.setDomStorageEnabled(true);
        settings.setDatabaseEnabled(true);
        settings.setMediaPlaybackRequiresUserGesture(false);
        settings.setLoadWithOverviewMode(true);
        settings.setUseWideViewPort(true);
        settings.setBuiltInZoomControls(false);
        settings.setDisplayZoomControls(false);
        settings.setSupportZoom(false);
        settings.setMixedContentMode(WebSettings.MIXED_CONTENT_NEVER_ALLOW);
        settings.setCacheMode(WebSettings.LOAD_DEFAULT);
        settings.setJavaScriptCanOpenWindowsAutomatically(false);
        settings.setSupportMultipleWindows(true);
        settings.setAllowFileAccess(false);
        settings.setAllowContentAccess(false);
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) {
            settings.setOffscreenPreRaster(true);
        }
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            webView.setRendererPriorityPolicy(WebView.RENDERER_PRIORITY_IMPORTANT, false);
        }

        CookieManager.getInstance().setAcceptCookie(true);
        CookieManager.getInstance().setAcceptThirdPartyCookies(webView, false);

        webView.addJavascriptInterface(watchedStore, "TxWatched");
        webView.setWebViewClient(new AdBlockWebViewClient());
        webChromeClient = new ReelsWebChromeClient();
        webView.setWebChromeClient(webChromeClient);
        webView.setDownloadListener((url, userAgent, contentDisposition, mimetype, contentLength) ->
                enqueueDownload(url, userAgent, contentDisposition, mimetype));
        webView.setOnLongClickListener(v -> {
            WebView.HitTestResult hit = webView.getHitTestResult();
            if (hit == null || hit.getExtra() == null) return false;
            int type = hit.getType();
            if (type == WebView.HitTestResult.SRC_ANCHOR_TYPE
                    || type == WebView.HitTestResult.SRC_IMAGE_ANCHOR_TYPE
                    || type == WebView.HitTestResult.IMAGE_TYPE) {
                showLinkActionDialog(hit.getExtra());
                return true;
            }
            return false;
        });

        rootLayout.addView(webView, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));

        webProgressBar = new ProgressBar(this, null, android.R.attr.progressBarStyleHorizontal);
        webProgressBar.setMax(100);
        webProgressBar.setProgress(0);
        webProgressBar.setVisibility(View.GONE);
        rootLayout.addView(webProgressBar, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, dp(2), Gravity.TOP));
    }

    private class AdBlockWebViewClient extends WebViewClient {
        @Override
        public WebResourceResponse shouldInterceptRequest(WebView view, WebResourceRequest request) {
            if (request != null && adBlocker.shouldBlock(request.getUrl())) {
                return EMPTY_RESPONSE;
            }
            if (feedFilter != null) {
                WebResourceResponse filtered = feedFilter.maybeFilter(request, hideWatched);
                if (filtered != null) {
                    return filtered;
                }
            }
            return super.shouldInterceptRequest(view, request);
        }

        @Override
        public boolean shouldOverrideUrlLoading(WebView view, WebResourceRequest request) {
            if (request == null || request.getUrl() == null) return true;
            return handleNavigationUri(request.getUrl(), request.hasGesture());
        }

        @Override
        public void onPageStarted(WebView view, String url, Bitmap favicon) {
            super.onPageStarted(view, url, favicon);
            earlyInjected = false;
            injectCosmeticAndVideoPrefs();
        }

        @Override
        public void onPageFinished(WebView view, String url) {
            super.onPageFinished(view, url);
            earlyInjected = true;
            injectCosmeticAndVideoPrefs();
            if (view != null && view.getAlpha() < 1f) {
                view.animate()
                        .alpha(1f)
                        .setDuration(200)
                        .setInterpolator(new android.view.animation.DecelerateInterpolator())
                        .start();
            }
        }

        @Override
        public void onReceivedError(WebView view, WebResourceRequest request, WebResourceError error) {
            super.onReceivedError(view, request, error);
            if (request != null && request.isForMainFrame()) {
                toast("页面加载失败，可点击悬浮按钮刷新");
            }
        }

        @Override
        public boolean onRenderProcessGone(WebView view, RenderProcessGoneDetail detail) {
            toast("页面进程已恢复，正在重新加载…");
            if (webView != null) {
                ViewGroup parent = (ViewGroup) webView.getParent();
                if (parent != null) parent.removeView(webView);
                try { webView.destroy(); } catch (Exception ignored) {}
                webView = null;
            }
            initWebView();
            attachMenuButton();
            webView.loadUrl(currentSourceUrl);
            return true;
        }
    }

    private boolean isSocialHost(String host) {
        if (host == null) return false;
        String h = host.toLowerCase(Locale.ROOT);
        return h.equals("x.com") || h.endsWith(".x.com")
                || h.equals("twitter.com") || h.endsWith(".twitter.com")
                || h.equals("t.co");
    }

    private boolean isFirstPartyHost(String host) {
        if (host == null) return false;
        String h = host.toLowerCase(Locale.ROOT);
        return h.equals("twixive.net") || h.endsWith(".twixive.net");
    }

    private boolean handleNavigationUri(Uri uri, boolean hasGesture) {
        if (uri == null) return true;
        String scheme = uri.getScheme();
        if ("intent".equalsIgnoreCase(scheme)) {
            if (!hasGesture) return true;
            try {
                Intent intent = Intent.parseUri(uri.toString(), Intent.URI_INTENT_SCHEME);
                String fallback = intent.getStringExtra("browser_fallback_url");
                if (fallback != null && fallback.startsWith("https://")) {
                    return handleNavigationUri(Uri.parse(fallback), true);
                }
            } catch (Exception ignored) {}
            return true;
        }
        if (!"https".equalsIgnoreCase(scheme) && !"http".equalsIgnoreCase(scheme)) {
            return true;
        }
        if (adBlocker.shouldBlock(uri)) {
            return true;
        }
        String host = uri.getHost();
        if (isFirstPartyHost(host)) {
            return !uri.toString().startsWith("https://");
        }
        if (isSocialHost(host)) {
            if (!hasGesture) return true;
            toast("正在打开 " + host + "…");
            openExternal(uri.toString());
            return true;
        }
        if (!hasGesture) return true;
        showExternalLinkPrompt(uri);
        return true;
    }

    private class ReelsWebChromeClient extends WebChromeClient {
        @Override
        public boolean onCreateWindow(WebView view, boolean isDialog, boolean isUserGesture, Message resultMsg) {
            if (!isUserGesture || resultMsg == null || !(resultMsg.obj instanceof WebView.WebViewTransport)) {
                return false;
            }
            final WebView tempWebView = new WebView(MainActivity.this);
            tempWebView.setWebViewClient(new WebViewClient() {
                private boolean handled = false;

                @Override
                public boolean shouldOverrideUrlLoading(WebView v, WebResourceRequest req) {
                    if (handled || req == null || req.getUrl() == null) return true;
                    handled = true;
                    routeNewWindowTarget(req.getUrl());
                    v.post(v::destroy);
                    return true;
                }

                @Override
                public void onPageStarted(WebView v, String url, Bitmap favicon) {
                    if (handled || url == null) {
                        v.post(v::destroy);
                        return;
                    }
                    handled = true;
                    routeNewWindowTarget(Uri.parse(url));
                    v.stopLoading();
                    v.post(v::destroy);
                }
            });
            WebView.WebViewTransport transport = (WebView.WebViewTransport) resultMsg.obj;
            transport.setWebView(tempWebView);
            resultMsg.sendToTarget();
            return true;
        }

        private void routeNewWindowTarget(Uri target) {
            if (isFirstPartyHost(target.getHost()) && !adBlocker.shouldBlock(target)) {
                if (webView != null) webView.loadUrl(target.toString());
            } else {
                handleNavigationUri(target, true);
            }
        }

        @Override
        public void onProgressChanged(WebView view, int newProgress) {
            if (!earlyInjected && newProgress >= 25) {
                earlyInjected = true;
                injectCosmeticAndVideoPrefs();
            }
            if (view != null && view.getAlpha() < 1f && newProgress >= 65) {
                view.animate()
                        .alpha(1f)
                        .setDuration(220)
                        .setInterpolator(new android.view.animation.DecelerateInterpolator())
                        .start();
            }
            if (webProgressBar == null) return;
            if (newProgress >= 100) {
                webProgressBar.setProgress(100);
                webProgressBar.animate()
                        .alpha(0f)
                        .setDuration(200)
                        .withEndAction(() -> {
                            if (webProgressBar != null) {
                                webProgressBar.setVisibility(View.GONE);
                                webProgressBar.setAlpha(1f);
                            }
                        })
                        .start();
            } else {
                webProgressBar.animate().cancel();
                webProgressBar.setAlpha(1f);
                webProgressBar.setVisibility(View.VISIBLE);
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.N) {
                    webProgressBar.setProgress(newProgress, true);
                } else {
                    webProgressBar.setProgress(newProgress);
                }
            }
        }

        @Override
        public void onShowCustomView(View view, CustomViewCallback callback) {
            if (customVideoView != null) {
                callback.onCustomViewHidden();
                return;
            }
            inFullscreenVideo = true;
            customVideoView = view;
            customViewCallback = callback;
            webView.setVisibility(View.GONE);
            menuButton.animate().alpha(0f).setDuration(140).withEndAction(() -> {
                if (inFullscreenVideo) menuButton.setVisibility(View.GONE);
            }).start();
            rootLayout.setPadding(0, 0, 0, 0);
            view.setAlpha(0f);
            rootLayout.addView(view, new FrameLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
            view.animate().alpha(1f).setDuration(200)
                    .setInterpolator(new android.view.animation.DecelerateInterpolator()).start();
            enterImmersiveMode();
        }

        @Override
        public void onHideCustomView() {
            if (customVideoView == null) return;
            inFullscreenVideo = false;
            final View closing = customVideoView;
            customVideoView = null;
            if (customViewCallback != null) {
                customViewCallback.onCustomViewHidden();
                customViewCallback = null;
            }
            webView.setVisibility(View.VISIBLE);
            webView.setAlpha(0f);
            webView.animate().alpha(1f).setDuration(180).start();
            menuButton.setVisibility(View.VISIBLE);
            menuButton.animate().alpha(0.60f).setDuration(180).start();
            closing.animate().alpha(0f).setDuration(160)
                    .withEndAction(() -> rootLayout.removeView(closing)).start();
            rootLayout.requestApplyInsets();
            applySystemUiInsets();
        }
    }

    private void injectCosmeticAndVideoPrefs() {
        if (webView == null) return;
        if (adBlocker.isEnabled() && cosmeticJs != null && !cosmeticJs.isEmpty()) {
            webView.evaluateJavascript(cosmeticJs, null);
        }
        applyVideoPrefsJs();
    }

    private void applyVideoPrefsJs() {
        if (webView == null) return;
        boolean needTimer = globalMute || Math.abs(playbackSpeed - 1.0f) > 0.05f;
        String js = String.format(Locale.ROOT,
                "(function(){"
                        + "window.__txMute=%s; window.__txSpeed=%.2f; window.__txHideWatched=%s; window.__txResumeEnabled=%s;"
                        + "function applyAll(){"
                        + "  if(document.hidden) return;"
                        + "  var vs=document.querySelectorAll('video');"
                        + "  for(var i=0;i<vs.length;i++){"
                        + "    try{"
                        + "      if(window.__txMute && !vs[i].muted){ vs[i].muted=true; }"
                        + "      if(Math.abs(vs[i].playbackRate-window.__txSpeed)>0.05){ vs[i].playbackRate=window.__txSpeed; }"
                        + "    }catch(e){}"
                        + "  }"
                        + "}"
                        + "applyAll();"
                        + "if(%s){ if(!window.__txVideoPrefTimer){ window.__txVideoPrefTimer=setInterval(applyAll,1500); } }"
                        + "else if(window.__txVideoPrefTimer){ clearInterval(window.__txVideoPrefTimer); window.__txVideoPrefTimer=null; }"
                        + "})();",
                globalMute ? "true" : "false",
                playbackSpeed,
                hideWatched ? "true" : "false",
                resumePlayback ? "true" : "false",
                needTimer ? "true" : "false"
        );
        webView.evaluateJavascript(js, null);
    }

    private void showControlMenu() {
        final int recorded = watchedStore != null ? watchedStore.videoCount() : 0;
        final int netFiltered = feedFilter != null ? feedFilter.getFilteredCount() : 0;
        if (webView == null) {
            openControlMenuDialog(recorded, netFiltered);
            return;
        }
        webView.evaluateJavascript(
                "(function(){ return window.__txGetSkippedCount ? window.__txGetSkippedCount() : 0; })();",
                val -> {
                    int skipped = 0;
                    if (val != null) {
                        try { skipped = Integer.parseInt(val.replace("\"", "").trim()); }
                        catch (Exception ignored) {}
                    }
                    openControlMenuDialog(recorded, netFiltered + skipped);
                }
        );
    }

    private void openControlMenuDialog(int watchedCount, int skippedCount) {
        String currentVer = appUpdater.getCurrentVersionName();
        String strictStatus = adBlocker.isStrictMode()
                ? "严格去广告：已开启（已拦 " + adBlocker.getBlockedCount() + " 次）"
                : "严格去广告：已关闭";
        String countSuffix = "（已看 " + watchedCount + " / 过滤 " + skippedCount + "）";
        String hideWatchedItem = hideWatched
                ? "隐藏已看视频：已开启" + countSuffix
                : "隐藏已看视频：已关闭" + countSuffix;
        String resumeItem = resumePlayback ? "后台返回自动续播：已开启" : "后台返回自动续播：已关闭";
        String muteItem = globalMute ? "取消全局静音" : "开启全局静音";
        String speedItem = String.format(Locale.ROOT, "播放倍速（当前 %.2f×）", playbackSpeed);
        String[] items = new String[]{
                "切换页面 / 榜单",
                "刷新当前页面",
                "回到 Reels 首页",
                hideWatchedItem,
                "清空已看记录",
                resumeItem,
                muteItem,
                speedItem,
                strictStatus,
                "查看请求域名（一键屏蔽/放行）",
                "自定义屏蔽域名",
                "检查更新（当前 v" + currentVer + "）",
                "在线更新设置",
                "复制当前链接",
                "清理缓存",
                "在外部浏览器打开"
        };

        new AlertDialog.Builder(this, android.R.style.Theme_DeviceDefault_Dialog_Alert)
                .setTitle("TwiXive Reels v" + currentVer)
                .setItems(items, (dialog, which) -> {
                    switch (which) {
                        case 0:
                            showSourcePicker();
                            break;
                        case 1:
                            if (feedFilter != null) feedFilter.clearCache();
                            webView.reload();
                            break;
                        case 2:
                            if (feedFilter != null) feedFilter.clearCache();
                            currentSourceUrl = SOURCE_URLS[0];
                            appPrefs.edit().putString(KEY_SOURCE_URL, currentSourceUrl).apply();
                            webView.loadUrl(currentSourceUrl);
                            break;
                        case 3:
                            hideWatched = !hideWatched;
                            appPrefs.edit().putBoolean(KEY_HIDE_WATCHED, hideWatched).apply();
                            if (feedFilter != null) {
                                feedFilter.clearCache();
                                if (!hideWatched) feedFilter.resetFilteredCount();
                            }
                            applyVideoPrefsJs();
                            toast(hideWatched ? "已开启：已看视频将在数据源头直接过滤" : "已关闭隐藏已看视频，正在刷新");
                            webView.reload();
                            break;
                        case 4:
                            if (watchedStore != null) watchedStore.clear();
                            if (feedFilter != null) {
                                feedFilter.clearCache();
                                feedFilter.resetFilteredCount();
                            }
                            webView.evaluateJavascript(
                                    "(function(){ if(window.__txClearWatched){ window.__txClearWatched(); } else { try{ localStorage.removeItem('__tx_watched_ids_v1'); localStorage.removeItem('twixive_reels_state'); }catch(e){} } })();",
                                    null);
                            toast("已清空已看记录，正在刷新");
                            webView.reload();
                            break;
                        case 5:
                            resumePlayback = !resumePlayback;
                            appPrefs.edit().putBoolean(KEY_RESUME_PLAYBACK, resumePlayback).apply();
                            if (!resumePlayback && watchedStore != null) {
                                watchedStore.clearResumeState();
                            }
                            applyVideoPrefsJs();
                            toast(resumePlayback ? "已开启后台返回自动续播" : "已关闭后台返回自动续播");
                            break;
                        case 6:
                            globalMute = !globalMute;
                            appPrefs.edit().putBoolean(KEY_GLOBAL_MUTE, globalMute).apply();
                            applyVideoPrefsJs();
                            toast(globalMute ? "已开启全局静音" : "已关闭全局静音（可在页面手动开声）");
                            break;
                        case 7:
                            showSpeedPicker();
                            break;
                        case 8:
                            boolean nextStrict = !adBlocker.isStrictMode();
                            adBlocker.setStrictMode(nextStrict);
                            toast(nextStrict ? "已开启严格去广告，正在刷新" : "已关闭严格去广告，正在刷新");
                            webView.reload();
                            break;
                        case 9:
                            showDomainInspectorDialog();
                            break;
                        case 10:
                            showCustomHostsDialog();
                            break;
                        case 11:
                            appUpdater.checkForUpdates(false);
                            break;
                        case 12:
                            appUpdater.showSettingsDialog();
                            break;
                        case 13:
                            copyToClipboard(webView.getUrl() != null ? webView.getUrl() : currentSourceUrl);
                            toast("已复制链接");
                            break;
                        case 14:
                            webView.clearCache(true);
                            adBlocker.resetBlockedCount();
                            toast("已清理缓存并重置拦截计数");
                            break;
                        case 15:
                            openExternal(webView.getUrl() != null ? webView.getUrl() : currentSourceUrl);
                            break;
                    }
                })
                .setNegativeButton("关闭", null)
                .show();
    }

    private void showSourcePicker() {
        new AlertDialog.Builder(this, android.R.style.Theme_DeviceDefault_Dialog_Alert)
                .setTitle("选择原站页面 / 榜单")
                .setItems(SOURCE_LABELS, (d, which) -> {
                    currentSourceUrl = SOURCE_URLS[which];
                    appPrefs.edit().putString(KEY_SOURCE_URL, currentSourceUrl).apply();
                    webView.loadUrl(currentSourceUrl);
                })
                .setNegativeButton("取消", null)
                .show();
    }

    private void showSpeedPicker() {
        new AlertDialog.Builder(this, android.R.style.Theme_DeviceDefault_Dialog_Alert)
                .setTitle("选择视频播放倍速")
                .setItems(SPEED_LABELS, (d, which) -> {
                    playbackSpeed = SPEED_STEPS[which];
                    appPrefs.edit().putFloat(KEY_PLAYBACK_SPEED, playbackSpeed).apply();
                    applyVideoPrefsJs();
                    toast("播放倍速已设为 " + SPEED_LABELS[which]);
                })
                .setNegativeButton("取消", null)
                .show();
    }

    private void showCustomHostsDialog() {
        final EditText input = new EditText(this);
        input.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_FLAG_MULTI_LINE);
        input.setMinLines(5);
        input.setMaxLines(12);
        input.setHint("每行一个域名，例如：\nexample-ad.com\npopup.example.net");
        input.setText(adBlocker.getCustomHostsText());
        input.setPadding(dp(16), dp(12), dp(16), dp(12));

        new AlertDialog.Builder(this, android.R.style.Theme_DeviceDefault_Dialog_Alert)
                .setTitle("自定义屏蔽域名")
                .setMessage("拦截规则立即生效（支持子域名自动匹配）")
                .setView(input)
                .setPositiveButton("保存并刷新", (d, w) -> {
                    adBlocker.setCustomHostsText(input.getText().toString());
                    toast("规则已保存");
                    webView.reload();
                })
                .setNegativeButton("取消", null)
                .show();
    }

    private void showDomainInspectorDialog() {
        final List<Map.Entry<String, Boolean>> entries = adBlocker.getRecentHostEntries();
        if (entries.isEmpty()) {
            toast("暂未记录到第三方域名请求");
            return;
        }
        final String[] labels = new String[entries.size()];
        final StringBuilder copyText = new StringBuilder();
        for (int i = 0; i < entries.size(); i++) {
            Map.Entry<String, Boolean> entry = entries.get(i);
            String prefix = entry.getValue() ? "[已拦截] " : "[已放行] ";
            labels[i] = prefix + entry.getKey();
            copyText.append(labels[i]).append('\n');
        }

        new AlertDialog.Builder(this, android.R.style.Theme_DeviceDefault_Dialog_Alert)
                .setTitle("第三方域名（点击切换屏蔽/放行）")
                .setItems(labels, (d, which) -> {
                    Map.Entry<String, Boolean> selected = entries.get(which);
                    String host = selected.getKey();
                    if (selected.getValue()) {
                        adBlocker.addAllowedHost(host);
                        toast("已放行 " + host + "，正在刷新");
                    } else {
                        adBlocker.addBlockedHost(host);
                        toast("已屏蔽 " + host + "，正在刷新");
                    }
                    webView.reload();
                })
                .setNeutralButton("复制全部", (d, w) -> {
                    copyToClipboard(copyText.toString().trim());
                    toast("已复制域名列表");
                })
                .setNegativeButton("关闭", null)
                .show();
    }

    private void showExternalLinkPrompt(Uri uri) {
        new AlertDialog.Builder(this, android.R.style.Theme_DeviceDefault_Dialog_Alert)
                .setTitle("已拦截外部跳转")
                .setMessage("目标域名：" + uri.getHost() + "\n\n是否使用系统浏览器打开？")
                .setPositiveButton("打开", (d, w) -> openExternal(uri.toString()))
                .setNeutralButton("加入屏蔽", (d, w) -> {
                    String host = uri.getHost();
                    if (host != null && !host.isEmpty()) {
                        adBlocker.addBlockedHost(host);
                        toast("已屏蔽 " + host);
                    }
                })
                .setNegativeButton("取消", null)
                .show();
    }

    private void showLinkActionDialog(String url) {
        new AlertDialog.Builder(this, android.R.style.Theme_DeviceDefault_Dialog_Alert)
                .setTitle("链接操作")
                .setMessage(url)
                .setItems(new String[]{"下载文件/视频", "复制链接", "在外部浏览器打开"}, (d, which) -> {
                    if (which == 0) enqueueDownload(url, null, null, null);
                    else if (which == 1) {
                        copyToClipboard(url);
                        toast("已复制链接");
                    } else openExternal(url);
                })
                .setNegativeButton("取消", null)
                .show();
    }

    private void enqueueDownload(String url, String userAgent, String contentDisposition, String mimeType) {
        try {
            DownloadManager.Request request = new DownloadManager.Request(Uri.parse(url));
            if (mimeType != null) request.setMimeType(mimeType);
            if (userAgent != null) request.addRequestHeader("User-Agent", userAgent);
            String cookies = CookieManager.getInstance().getCookie(url);
            if (cookies != null) request.addRequestHeader("Cookie", cookies);
            String fileName = URLUtil.guessFileName(url, contentDisposition, mimeType);
            request.setTitle(fileName);
            request.setDescription("正在下载…");
            request.setNotificationVisibility(DownloadManager.Request.VISIBILITY_VISIBLE_NOTIFY_COMPLETED);
            request.setDestinationInExternalPublicDir(Environment.DIRECTORY_DOWNLOADS, fileName);

            DownloadManager dm = (DownloadManager) getSystemService(Context.DOWNLOAD_SERVICE);
            if (dm != null) {
                dm.enqueue(request);
                toast("已开始下载：" + fileName);
            }
        } catch (Exception e) {
            toast("下载失败：" + e.getMessage());
        }
    }

    private void openExternal(String url) {
        if (url == null || url.isEmpty()) return;
        try {
            startActivity(new Intent(Intent.ACTION_VIEW, Uri.parse(url)));
        } catch (Exception e) {
            toast("无法打开链接");
        }
    }

    private void copyToClipboard(String text) {
        if (text == null || text.isEmpty()) return;
        ClipboardManager cm = (ClipboardManager) getSystemService(Context.CLIPBOARD_SERVICE);
        if (cm != null) {
            cm.setPrimaryClip(ClipData.newPlainText("url", text));
        }
    }

    private String loadAssetText(String name) {
        StringBuilder sb = new StringBuilder();
        try (InputStream is = getAssets().open(name);
             BufferedReader br = new BufferedReader(new InputStreamReader(is, StandardCharsets.UTF_8))) {
            String line;
            while ((line = br.readLine()) != null) sb.append(line).append('\n');
        } catch (IOException ignored) {}
        return sb.toString();
    }

    private void applySystemUiInsets() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            WindowInsetsController controller = getWindow().getInsetsController();
            if (controller != null) {
                controller.show(WindowInsets.Type.systemBars());
                controller.setSystemBarsAppearance(0,
                        WindowInsetsController.APPEARANCE_LIGHT_STATUS_BARS
                                | WindowInsetsController.APPEARANCE_LIGHT_NAVIGATION_BARS);
            }
        }
    }

    private void enterImmersiveMode() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            WindowInsetsController controller = getWindow().getInsetsController();
            if (controller != null) {
                controller.hide(WindowInsets.Type.systemBars());
                controller.setSystemBarsBehavior(
                        WindowInsetsController.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE);
            }
        }
    }

    private int dp(int value) {
        return Math.round(TypedValue.applyDimension(
                TypedValue.COMPLEX_UNIT_DIP, value, getResources().getDisplayMetrics()));
    }

    private void toast(String msg) {
        Toast.makeText(this, msg, Toast.LENGTH_SHORT).show();
    }

    @Override
    protected void onSaveInstanceState(Bundle outState) {
        super.onSaveInstanceState(outState);
        if (webView != null) webView.saveState(outState);
    }

    @Override
    public void onBackPressed() {
        if (customVideoView != null && webChromeClient != null) {
            webChromeClient.onHideCustomView();
            return;
        }
        if (webView != null && webView.canGoBack()) {
            webView.goBack();
            return;
        }
        long now = System.currentTimeMillis();
        if (now - lastBackPressMs < 1800) {
            super.onBackPressed();
        } else {
            lastBackPressMs = now;
            toast("再按一次退出");
        }
    }

    @Override
    protected void onPause() {
        if (webView != null) {
            webView.evaluateJavascript("if(window.__txOnAppPause){window.__txOnAppPause();}", null);
        }
        super.onPause();
        if (webView != null) webView.onPause();
    }

    @Override
    protected void onStop() {
        if (watchedStore != null) {
            watchedStore.flushSync();
        }
        super.onStop();
    }

    @Override
    protected void onResume() {
        super.onResume();
        if (webView != null) {
            webView.onResume();
            if (resumePlayback) {
                webView.postDelayed(() -> {
                    if (webView != null && !isFinishing() && !isDestroyed()) {
                        webView.evaluateJavascript(
                                "if(window.__txResumeActiveVideo){window.__txResumeActiveVideo();}", null);
                    }
                }, 180);
            }
        }
        if (appUpdater != null) appUpdater.onHostResume();
    }

    @Override
    protected void onDestroy() {
        if (watchedStore != null) {
            watchedStore.flushSync();
        }
        if (webView != null) {
            webView.stopLoading();
            webView.destroy();
        }
        super.onDestroy();
    }
}
