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
import android.graphics.drawable.GradientDrawable;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.os.Environment;
import android.os.Message;
import android.text.InputType;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.view.Window;
import android.view.WindowInsets;
import android.view.WindowInsetsController;
import android.view.WindowManager;
import android.webkit.CookieManager;
import android.webkit.URLUtil;
import android.webkit.WebChromeClient;
import android.webkit.WebResourceRequest;
import android.webkit.WebResourceResponse;
import android.webkit.WebSettings;
import android.webkit.WebView;
import android.webkit.WebViewClient;
import android.widget.EditText;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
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
import java.util.Map;

public class MainActivity extends Activity {

    private static final String PREFS_NAME = "twixive_app_prefs";
    private static final String KEY_NATIVE_MODE = "native_mode";
    private static final String KEY_SOURCE_URL = "source_url";

    private static final String[] SOURCE_LABELS = new String[]{
            "Reels 连播",
            "24小时榜单",
            "周榜",
            "月榜"
    };
    private static final String[] SOURCE_URLS = new String[]{
            "https://twixive.net/reels",
            "https://twixive.net/ranking/24h",
            "https://twixive.net/ranking/week",
            "https://twixive.net/ranking/month"
    };

    private static final WebResourceResponse EMPTY_RESPONSE =
            new WebResourceResponse("text/plain", "UTF-8", 204, "No Content",
                    Collections.emptyMap(), new ByteArrayInputStream(new byte[0]));

    private SharedPreferences appPrefs;
    private FrameLayout rootLayout;

    // Native mode components (default — zero WebView rendering lag, zero web ads)
    private ReelsPlayerView reelsPlayer;
    private VideoFeedExtractor feedExtractor;
    private TextView statusPill;
    private LinearLayout nativeActionsCol;
    private TextView muteBtn;
    private TextView scaleBtn;
    private TextView emptyHintView;

    // Fallback WebView mode components (lazy-created only when user switches to web mode)
    private WebView webView;
    private ProgressBar webProgressBar;
    private View customVideoView;
    private WebChromeClient.CustomViewCallback customViewCallback;
    private ReelsWebChromeClient webChromeClient;

    private TextView menuButton;
    private AdBlocker adBlocker;
    private AppUpdater appUpdater;
    private String cosmeticJs = "";

    private boolean nativeMode = false;
    private boolean inFullscreenVideo = false;
    private String currentSourceUrl = SOURCE_URLS[0];
    private long lastBackPressMs = 0L;
    private boolean loadingMore = false;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);

        Window window = getWindow();
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
        window.setStatusBarColor(Color.BLACK);
        window.setNavigationBarColor(Color.BLACK);

        appPrefs = getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE);
        nativeMode = false;
        currentSourceUrl = appPrefs.getString(KEY_SOURCE_URL, SOURCE_URLS[0]);

        adBlocker = new AdBlocker(this);
        appUpdater = new AppUpdater(this);
        feedExtractor = new VideoFeedExtractor(this, adBlocker);
        cosmeticJs = loadAssetText("cosmetic.js");

        rootLayout = new FrameLayout(this);
        rootLayout.setBackgroundColor(Color.BLACK);
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            rootLayout.setOnApplyWindowInsetsListener((v, insets) -> {
                if (inFullscreenVideo) {
                    v.setPadding(0, 0, 0, 0);
                } else {
                    android.graphics.Insets sys = insets.getInsets(
                            WindowInsets.Type.systemBars() | WindowInsets.Type.displayCutout());
                    v.setPadding(sys.left, sys.top, sys.right, sys.bottom);
                }
                return insets;
            });
        }

        menuButton = buildCircleButton("⋮", 38, 19);
        menuButton.setAlpha(0.65f);
        setupDraggableMenuButton();

        setContentView(rootLayout);
        applySystemUiInsets();

        activateWebMode();

        appUpdater.checkOnStartupIfEnabled();
    }

    @SuppressLint("ClickableViewAccessibility")
    private void setupDraggableMenuButton() {
        final int touchSlop = android.view.ViewConfiguration.get(this).getScaledTouchSlop();
        final float[] startRaw = new float[2];
        final float[] startXY = new float[2];
        final boolean[] dragging = new boolean[]{false};

        menuButton.setOnTouchListener((v, event) -> {
            switch (event.getActionMasked()) {
                case android.view.MotionEvent.ACTION_DOWN:
                    startRaw[0] = event.getRawX();
                    startRaw[1] = event.getRawY();
                    startXY[0] = v.getX();
                    startXY[1] = v.getY();
                    dragging[0] = false;
                    v.setAlpha(0.95f);
                    return true;
                case android.view.MotionEvent.ACTION_MOVE:
                    float dx = event.getRawX() - startRaw[0];
                    float dy = event.getRawY() - startRaw[1];
                    if (!dragging[0] && (Math.abs(dx) > touchSlop || Math.abs(dy) > touchSlop)) {
                        dragging[0] = true;
                    }
                    if (dragging[0]) {
                        float maxX = Math.max(0, rootLayout.getWidth() - v.getWidth());
                        float maxY = Math.max(0, rootLayout.getHeight() - v.getHeight());
                        float nx = Math.max(0, Math.min(maxX, startXY[0] + dx));
                        float ny = Math.max(0, Math.min(maxY, startXY[1] + dy));
                        v.setX(nx);
                        v.setY(ny);
                    }
                    return true;
                case android.view.MotionEvent.ACTION_UP:
                case android.view.MotionEvent.ACTION_CANCEL:
                    v.setAlpha(0.65f);
                    if (!dragging[0]) {
                        showControlMenu();
                    } else {
                        // Snap cleanly to nearest horizontal edge and remember position
                        int parentW = rootLayout.getWidth();
                        int margin = dp(10);
                        float targetX = (v.getX() + v.getWidth() / 2f) < parentW / 2f
                                ? margin
                                : Math.max(margin, parentW - v.getWidth() - margin);
                        float targetY = v.getY();
                        v.animate().x(targetX).setDuration(140).start();
                        appPrefs.edit()
                                .putFloat("menu_btn_x", targetX)
                                .putFloat("menu_btn_y", targetY)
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

        if (appPrefs.contains("menu_btn_x") && appPrefs.contains("menu_btn_y")) {
            final float savedX = appPrefs.getFloat("menu_btn_x", -1f);
            final float savedY = appPrefs.getFloat("menu_btn_y", -1f);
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

    // ==================== NATIVE MODE ====================

    private void activateNativeMode() {
        nativeMode = true;
        appPrefs.edit().putBoolean(KEY_NATIVE_MODE, true).apply();

        if (webView != null) {
            webView.onPause();
            webView.setVisibility(View.GONE);
        }
        if (webProgressBar != null) {
            webProgressBar.setVisibility(View.GONE);
        }

        if (reelsPlayer == null) {
            buildNativeUi();
        }
        reelsPlayer.setVisibility(View.VISIBLE);
        statusPill.setVisibility(View.VISIBLE);
        nativeActionsCol.setVisibility(View.VISIBLE);
        attachMenuButton();

        if (reelsPlayer.getItemCount() == 0) {
            loadNativeFeed(currentSourceUrl);
        } else {
            reelsPlayer.resume();
        }
    }

    private void buildNativeUi() {
        reelsPlayer = new ReelsPlayerView(this);
        reelsPlayer.setListener(new ReelsPlayerView.Listener() {
            @Override
            public void onIndexChanged(int index, int total, ReelItem item) {
                statusPill.setText((index + 1) + " / " + total);
                emptyHintView.setVisibility(View.GONE);
            }

            @Override
            public void onNearEnd(int index, int total) {
                if (!loadingMore) {
                    loadingMore = true;
                    feedExtractor.loadMore(extractorListener);
                }
            }

            @Override
            public void onError(String message) {
                toast(message);
            }
        });
        rootLayout.addView(reelsPlayer, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));

        // Subtle empty/loading hint
        emptyHintView = new TextView(this);
        emptyHintView.setText("正在加载纯净原生视频流…");
        emptyHintView.setTextColor(Color.argb(200, 255, 255, 255));
        emptyHintView.setTextSize(TypedValue.COMPLEX_UNIT_SP, 14);
        emptyHintView.setGravity(Gravity.CENTER);
        emptyHintView.setPadding(dp(24), dp(12), dp(24), dp(12));
        rootLayout.addView(emptyHintView, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT, Gravity.CENTER));

        // Top-left status pill
        statusPill = new TextView(this);
        statusPill.setText("加载中…");
        statusPill.setTextColor(Color.WHITE);
        statusPill.setTextSize(TypedValue.COMPLEX_UNIT_SP, 12);
        statusPill.setPadding(dp(10), dp(5), dp(10), dp(5));
        GradientDrawable pillBg = new GradientDrawable();
        pillBg.setCornerRadius(dp(14));
        pillBg.setColor(Color.argb(140, 20, 20, 26));
        statusPill.setBackground(pillBg);
        statusPill.setOnClickListener(v -> showSourcePicker());
        FrameLayout.LayoutParams pillParams = new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT,
                Gravity.TOP | Gravity.START);
        pillParams.topMargin = dp(14);
        pillParams.leftMargin = dp(12);
        rootLayout.addView(statusPill, pillParams);

        // Right-side floating action rail
        nativeActionsCol = new LinearLayout(this);
        nativeActionsCol.setOrientation(LinearLayout.VERTICAL);
        nativeActionsCol.setGravity(Gravity.CENTER_HORIZONTAL);

        muteBtn = buildCircleButton("🔊", 42, 18);
        muteBtn.setOnClickListener(v -> {
            reelsPlayer.toggleMute();
            muteBtn.setText(reelsPlayer.isMuted() ? "🔇" : "🔊");
        });
        addActionButton(muteBtn);

        scaleBtn = buildCircleButton("⛶", 42, 18);
        scaleBtn.setOnClickListener(v -> {
            reelsPlayer.toggleScaleMode();
            toast(reelsPlayer.isCropToFill() ? "已切换：铺满裁剪" : "已切换：完整显示");
        });
        addActionButton(scaleBtn);

        TextView dlBtn = buildCircleButton("⬇", 42, 18);
        dlBtn.setOnClickListener(v -> {
            ReelItem cur = reelsPlayer.getCurrentItem();
            if (cur != null) {
                enqueueDownload(cur.videoUrl, null, null, "video/mp4");
            } else {
                toast("当前没有可下载的视频");
            }
        });
        addActionButton(dlBtn);

        TextView refreshBtn = buildCircleButton("↻", 42, 20);
        refreshBtn.setOnClickListener(v -> loadNativeFeed(currentSourceUrl));
        addActionButton(refreshBtn);

        FrameLayout.LayoutParams railParams = new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT,
                Gravity.BOTTOM | Gravity.END);
        railParams.rightMargin = dp(12);
        railParams.bottomMargin = dp(48);
        rootLayout.addView(nativeActionsCol, railParams);
    }

    private void addActionButton(View v) {
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(dp(42), dp(42));
        lp.bottomMargin = dp(14);
        nativeActionsCol.addView(v, lp);
    }

    private TextView buildCircleButton(String label, int sizeDp, int textSp) {
        TextView btn = new TextView(this);
        btn.setText(label);
        btn.setTextColor(Color.WHITE);
        btn.setTextSize(TypedValue.COMPLEX_UNIT_SP, textSp);
        btn.setGravity(Gravity.CENTER);
        btn.setAlpha(0.80f);
        GradientDrawable bg = new GradientDrawable();
        bg.setShape(GradientDrawable.OVAL);
        bg.setColor(Color.argb(145, 20, 20, 26));
        bg.setStroke(dp(1), Color.argb(85, 255, 255, 255));
        btn.setBackground(bg);
        return btn;
    }

    private final VideoFeedExtractor.Listener extractorListener = new VideoFeedExtractor.Listener() {
        @Override
        public void onVideosFound(List<ReelItem> newItems, int totalCount) {
            if (!nativeMode || reelsPlayer == null) return;
            emptyHintView.setVisibility(View.GONE);
            reelsPlayer.appendItems(newItems);
            if (reelsPlayer.getCurrentIndex() >= 0) {
                statusPill.setText((reelsPlayer.getCurrentIndex() + 1) + " / " + reelsPlayer.getItemCount());
            } else {
                statusPill.setText("已找到 " + totalCount + " 条");
            }
        }

        @Override
        public void onStatus(String message) {
            if (!nativeMode) return;
            if (reelsPlayer != null && reelsPlayer.getItemCount() == 0) {
                emptyHintView.setVisibility(View.VISIBLE);
                emptyHintView.setText(message);
                statusPill.setText(message);
            }
        }

        @Override
        public void onFinished(int totalCount, String errorMessage) {
            loadingMore = false;
            if (!nativeMode) return;
            if (totalCount == 0 && errorMessage != null) {
                emptyHintView.setVisibility(View.VISIBLE);
                emptyHintView.setText(errorMessage);
                statusPill.setText("暂无视频");
                new AlertDialog.Builder(MainActivity.this, android.R.style.Theme_DeviceDefault_Dialog_Alert)
                        .setTitle("未获取到视频直链")
                        .setMessage(errorMessage)
                        .setPositiveButton("切换到网页模式", (d, w) -> activateWebMode())
                        .setNeutralButton("换个榜单", (d, w) -> showSourcePicker())
                        .setNegativeButton("重试", (d, w) -> loadNativeFeed(currentSourceUrl))
                        .show();
            }
        }
    };

    private void loadNativeFeed(String sourceUrl) {
        currentSourceUrl = sourceUrl;
        appPrefs.edit().putString(KEY_SOURCE_URL, sourceUrl).apply();
        loadingMore = false;
        if (reelsPlayer != null) {
            reelsPlayer.clearItems();
        }
        emptyHintView.setVisibility(View.VISIBLE);
        emptyHintView.setText("正在解析无广告视频流…");
        statusPill.setText("解析中…");
        feedExtractor.loadFeed(sourceUrl, extractorListener);
    }

    // ==================== FALLBACK WEB MODE ====================

    private void activateWebMode() {
        nativeMode = false;
        appPrefs.edit().putBoolean(KEY_NATIVE_MODE, false).apply();

        feedExtractor.stop();
        if (reelsPlayer != null) {
            reelsPlayer.pause();
            reelsPlayer.setVisibility(View.GONE);
        }
        if (statusPill != null) statusPill.setVisibility(View.GONE);
        if (nativeActionsCol != null) nativeActionsCol.setVisibility(View.GONE);
        if (emptyHintView != null) emptyHintView.setVisibility(View.GONE);

        if (webView == null) {
            buildWebUi();
        }
        webView.setVisibility(View.VISIBLE);
        webView.onResume();
        if (webView.getUrl() == null || webView.getUrl().isEmpty()) {
            webView.loadUrl(currentSourceUrl);
        }
        attachMenuButton();
    }

    @SuppressLint("SetJavaScriptEnabled")
    private void buildWebUi() {
        webView = new WebView(this);
        webView.setBackgroundColor(Color.BLACK);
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

        CookieManager.getInstance().setAcceptCookie(true);
        CookieManager.getInstance().setAcceptThirdPartyCookies(webView, false);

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
                ViewGroup.LayoutParams.MATCH_PARENT, dp(3), Gravity.TOP));
    }

    private class AdBlockWebViewClient extends WebViewClient {
        @Override
        public WebResourceResponse shouldInterceptRequest(WebView view, WebResourceRequest request) {
            if (request != null && adBlocker.shouldBlock(request.getUrl())) {
                return EMPTY_RESPONSE;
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
            injectCosmeticScript();
        }

        @Override
        public void onPageFinished(WebView view, String url) {
            super.onPageFinished(view, url);
            injectCosmeticScript();
        }

        @Override
        public void onReceivedError(WebView view, WebResourceRequest request,
                                    android.webkit.WebResourceError error) {
            super.onReceivedError(view, request, error);
            if (request != null && request.isForMainFrame()) {
                toast("页面加载失败，可点击悬浮按钮刷新");
            }
        }

        @Override
        public boolean onRenderProcessGone(WebView view, android.webkit.RenderProcessGoneDetail detail) {
            toast("页面进程已恢复，正在重新加载…");
            if (webView != null) {
                ViewGroup parent = (ViewGroup) webView.getParent();
                if (parent != null) parent.removeView(webView);
                try {
                    webView.destroy();
                } catch (Exception ignored) {
                }
                webView = null;
            }
            activateWebMode();
            return true;
        }
    }

    private boolean isSocialHost(String host) {
        if (host == null) return false;
        String h = host.toLowerCase(java.util.Locale.ROOT);
        return h.equals("x.com") || h.endsWith(".x.com")
                || h.equals("twitter.com") || h.endsWith(".twitter.com")
                || h.equals("t.co");
    }

    private boolean isFirstPartyHost(String host) {
        if (host == null) return false;
        String h = host.toLowerCase(java.util.Locale.ROOT);
        return h.equals("twixive.net") || h.endsWith(".twixive.net");
    }

    private boolean handleNavigationUri(Uri uri, boolean hasGesture) {
        if (uri == null) return true;
        String scheme = uri.getScheme();
        if ("intent".equalsIgnoreCase(scheme)) {
            if (!hasGesture) return true;
            try {
                Intent intent = Intent.parseUri(uri.toString(), Intent.URI_INTENT_SCHEME);
                String pkg = intent.getPackage();
                String fallback = intent.getStringExtra("browser_fallback_url");
                if ("com.twitter.android".equals(pkg) && fallback != null && fallback.startsWith("https://")) {
                    openExternal(fallback);
                    return true;
                }
                if (fallback != null && fallback.startsWith("https://")) {
                    return handleNavigationUri(Uri.parse(fallback), true);
                }
            } catch (Exception ignored) {
            }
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
            // Internal navigation: load right inside the main WebView
            if (webView != null && uri.toString().startsWith("https://")) {
                return false;
            }
            return true;
        }
        if (isSocialHost(host)) {
            // User tapped an X/Twitter link — open in X app / system browser
            if (!hasGesture) return true;
            toast("正在打开 " + host + "…");
            openExternal(uri.toString());
            return true;
        }
        // Any other third-party domain
        if (!hasGesture) {
            return true;
        }
        showExternalLinkPrompt(uri);
        return true;
    }

    private class ReelsWebChromeClient extends WebChromeClient {
        @Override
        public boolean onCreateWindow(WebView view, boolean isDialog, boolean isUserGesture, Message resultMsg) {
            // Always block background / non-user-gesture popups and popunders
            if (!isUserGesture || resultMsg == null || !(resultMsg.obj instanceof WebView.WebViewTransport)) {
                return false;
            }
            // Route legitimate user-clicked target="_blank" links safely through handleNavigationUri
            final WebView tempWebView = new WebView(MainActivity.this);
            tempWebView.setWebViewClient(new WebViewClient() {
                private boolean handled = false;

                @Override
                public boolean shouldOverrideUrlLoading(WebView v, WebResourceRequest req) {
                    if (handled || req == null || req.getUrl() == null) return true;
                    handled = true;
                    Uri target = req.getUrl();
                    if (isFirstPartyHost(target.getHost()) && !adBlocker.shouldBlock(target)) {
                        if (webView != null) webView.loadUrl(target.toString());
                    } else {
                        handleNavigationUri(target, true);
                    }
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
                    Uri target = Uri.parse(url);
                    if (isFirstPartyHost(target.getHost()) && !adBlocker.shouldBlock(target)) {
                        if (webView != null) webView.loadUrl(target.toString());
                    } else {
                        handleNavigationUri(target, true);
                    }
                    v.stopLoading();
                    v.post(v::destroy);
                }
            });
            WebView.WebViewTransport transport = (WebView.WebViewTransport) resultMsg.obj;
            transport.setWebView(tempWebView);
            resultMsg.sendToTarget();
            return true;
        }

        @Override
        public void onProgressChanged(WebView view, int newProgress) {
            if (newProgress >= 20 && newProgress <= 60) {
                injectCosmeticScript();
            }
            if (webProgressBar == null) return;
            if (newProgress >= 100) {
                webProgressBar.setVisibility(View.GONE);
            } else {
                webProgressBar.setVisibility(View.VISIBLE);
                webProgressBar.setProgress(newProgress);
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
            menuButton.setVisibility(View.GONE);
            rootLayout.setPadding(0, 0, 0, 0);
            rootLayout.addView(view, new FrameLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
            enterImmersiveMode();
        }

        @Override
        public void onHideCustomView() {
            if (customVideoView == null) return;
            inFullscreenVideo = false;
            rootLayout.removeView(customVideoView);
            customVideoView = null;
            if (customViewCallback != null) {
                customViewCallback.onCustomViewHidden();
                customViewCallback = null;
            }
            webView.setVisibility(View.VISIBLE);
            menuButton.setVisibility(View.VISIBLE);
            rootLayout.requestApplyInsets();
            applySystemUiInsets();
        }
    }

    private void injectCosmeticScript() {
        if (webView != null && adBlocker.isEnabled() && cosmeticJs != null && !cosmeticJs.isEmpty()) {
            webView.evaluateJavascript(cosmeticJs, null);
        }
    }

    // ==================== MENUS & ACTIONS ====================

    private void refreshCurrentMode() {
        if (nativeMode) {
            loadNativeFeed(currentSourceUrl);
            toast("正在刷新原生视频流…");
        } else if (webView != null) {
            webView.reload();
            toast("正在刷新网页…");
        }
    }

    private void showSourcePicker() {
        new AlertDialog.Builder(this, android.R.style.Theme_DeviceDefault_Dialog_Alert)
                .setTitle("选择视频源 / 榜单")
                .setItems(SOURCE_LABELS, (d, which) -> {
                    currentSourceUrl = SOURCE_URLS[which];
                    appPrefs.edit().putString(KEY_SOURCE_URL, currentSourceUrl).apply();
                    if (nativeMode) {
                        loadNativeFeed(currentSourceUrl);
                    } else if (webView != null) {
                        webView.loadUrl(currentSourceUrl);
                    }
                })
                .setNegativeButton("取消", null)
                .show();
    }

    private void showControlMenu() {
        String currentVer = appUpdater.getCurrentVersionName();
        String strictStatus = adBlocker.isStrictMode()
                ? "严格去广告：已开启（已拦 " + adBlocker.getBlockedCount() + " 次）"
                : "严格去广告：已关闭";
        String[] items = new String[]{
                "刷新页面",
                "回到 Reels 首页",
                "切换页面 / 榜单",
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
                            refreshCurrentMode();
                            break;
                        case 1:
                            currentSourceUrl = SOURCE_URLS[0];
                            appPrefs.edit().putString(KEY_SOURCE_URL, currentSourceUrl).apply();
                            if (webView != null) webView.loadUrl(currentSourceUrl);
                            break;
                        case 2:
                            showSourcePicker();
                            break;
                        case 3:
                            boolean nextStrict = !adBlocker.isStrictMode();
                            adBlocker.setStrictMode(nextStrict);
                            toast(nextStrict ? "已开启严格去广告，正在刷新" : "已关闭严格去广告，正在刷新");
                            refreshCurrentMode();
                            break;
                        case 4:
                            showDomainInspectorDialog();
                            break;
                        case 5:
                            showCustomHostsDialog();
                            break;
                        case 6:
                            appUpdater.checkForUpdates(false);
                            break;
                        case 7:
                            appUpdater.showSettingsDialog();
                            break;
                        case 8:
                            String urlToCopy = webView != null ? webView.getUrl() : currentSourceUrl;
                            copyToClipboard(urlToCopy);
                            toast("已复制链接");
                            break;
                        case 9:
                            if (webView != null) webView.clearCache(true);
                            adBlocker.resetBlockedCount();
                            toast("已清理缓存并重置拦截计数");
                            break;
                        case 10:
                            openExternal(webView != null ? webView.getUrl() : currentSourceUrl);
                            break;
                    }
                })
                .setNegativeButton("关闭", null)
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
                    refreshCurrentMode();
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
                    refreshCurrentMode();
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
                    if (which == 0) {
                        enqueueDownload(url, null, null, null);
                    } else if (which == 1) {
                        copyToClipboard(url);
                        toast("已复制链接");
                    } else {
                        openExternal(url);
                    }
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
            while ((line = br.readLine()) != null) {
                sb.append(line).append('\n');
            }
        } catch (IOException ignored) {
        }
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
    public void onBackPressed() {
        if (customVideoView != null && webChromeClient != null) {
            webChromeClient.onHideCustomView();
            return;
        }
        if (!nativeMode && webView != null && webView.canGoBack()) {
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
        super.onPause();
        if (reelsPlayer != null) reelsPlayer.pause();
        if (webView != null) webView.onPause();
    }

    @Override
    protected void onResume() {
        super.onResume();
        if (nativeMode && reelsPlayer != null) reelsPlayer.resume();
        if (!nativeMode && webView != null) webView.onResume();
        if (appUpdater != null) appUpdater.onHostResume();
    }

    @Override
    protected void onDestroy() {
        feedExtractor.stop();
        if (reelsPlayer != null) reelsPlayer.release();
        if (webView != null) {
            webView.stopLoading();
            webView.destroy();
        }
        super.onDestroy();
    }
}
