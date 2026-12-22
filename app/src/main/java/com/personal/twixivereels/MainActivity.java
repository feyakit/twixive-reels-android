package com.personal.twixivereels;

import android.annotation.SuppressLint;
import android.app.Activity;
import android.app.AlertDialog;
import android.app.DownloadManager;
import android.content.ClipData;
import android.content.ClipboardManager;
import android.content.Context;
import android.content.Intent;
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
import android.webkit.DownloadListener;
import android.webkit.URLUtil;
import android.webkit.WebChromeClient;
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

public class MainActivity extends Activity {

    private static final String HOME_URL = "https://twixive.net/reels";
    private static final WebResourceResponse EMPTY_RESPONSE =
            new WebResourceResponse("text/plain", "UTF-8", 204, "No Content",
                    Collections.emptyMap(), new ByteArrayInputStream(new byte[0]));

    private FrameLayout rootLayout;
    private WebView webView;
    private ProgressBar progressBar;
    private TextView menuButton;
    private View customVideoView;
    private WebChromeClient.CustomViewCallback customViewCallback;

    private AdBlocker adBlocker;
    private AppUpdater appUpdater;
    private String cosmeticJs = "";
    private long lastBackPressMs = 0L;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);

        Window window = getWindow();
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
        window.setStatusBarColor(Color.BLACK);
        window.setNavigationBarColor(Color.BLACK);

        adBlocker = new AdBlocker(this);
        appUpdater = new AppUpdater(this);
        cosmeticJs = loadAssetText("cosmetic.js");

        rootLayout = new FrameLayout(this);
        rootLayout.setBackgroundColor(Color.BLACK);

        webView = new WebView(this);
        webView.setBackgroundColor(Color.BLACK);
        webView.setVerticalScrollBarEnabled(false);
        webView.setHorizontalScrollBarEnabled(false);
        webView.setOverScrollMode(View.OVER_SCROLL_NEVER);
        configureWebView(webView);

        FrameLayout.LayoutParams webParams = new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.MATCH_PARENT
        );
        rootLayout.addView(webView, webParams);

        progressBar = new ProgressBar(this, null, android.R.attr.progressBarStyleHorizontal);
        progressBar.setMax(100);
        progressBar.setProgress(0);
        progressBar.setVisibility(View.GONE);
        FrameLayout.LayoutParams progressParams = new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                dp(3),
                Gravity.TOP
        );
        rootLayout.addView(progressBar, progressParams);

        menuButton = buildFloatingMenuButton();
        FrameLayout.LayoutParams btnParams = new FrameLayout.LayoutParams(
                dp(36),
                dp(36),
                Gravity.TOP | Gravity.END
        );
        btnParams.topMargin = dp(12);
        btnParams.rightMargin = dp(12);
        rootLayout.addView(menuButton, btnParams);

        setContentView(rootLayout);
        applySystemUiInsets();

        if (savedInstanceState != null) {
            webView.restoreState(savedInstanceState);
        } else {
            webView.loadUrl(HOME_URL);
            appUpdater.checkOnStartupIfEnabled();
        }
    }

    private TextView buildFloatingMenuButton() {
        TextView btn = new TextView(this);
        btn.setText("⋮");
        btn.setTextColor(Color.WHITE);
        btn.setTextSize(TypedValue.COMPLEX_UNIT_SP, 18);
        btn.setGravity(Gravity.CENTER);
        btn.setAlpha(0.55f);

        GradientDrawable bg = new GradientDrawable();
        bg.setShape(GradientDrawable.OVAL);
        bg.setColor(Color.argb(150, 20, 20, 24));
        bg.setStroke(dp(1), Color.argb(90, 255, 255, 255));
        btn.setBackground(bg);

        btn.setOnClickListener(v -> showControlMenu());
        btn.setOnLongClickListener(v -> {
            webView.reload();
            toast("正在刷新…");
            return true;
        });
        return btn;
    }

    @SuppressLint("SetJavaScriptEnabled")
    private void configureWebView(WebView wv) {
        WebSettings settings = wv.getSettings();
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
        CookieManager.getInstance().setAcceptThirdPartyCookies(wv, false);

        wv.setWebViewClient(new AdBlockWebViewClient());
        wv.setWebChromeClient(new ReelsWebChromeClient());

        wv.setDownloadListener(new DownloadListener() {
            @Override
            public void onDownloadStart(String url, String userAgent, String contentDisposition,
                                        String mimetype, long contentLength) {
                enqueueDownload(url, userAgent, contentDisposition, mimetype);
            }
        });

        wv.setOnLongClickListener(v -> {
            WebView.HitTestResult hit = wv.getHitTestResult();
            if (hit == null || hit.getExtra() == null) {
                return false;
            }
            int type = hit.getType();
            String extra = hit.getExtra();
            if (type == WebView.HitTestResult.SRC_ANCHOR_TYPE
                    || type == WebView.HitTestResult.SRC_IMAGE_ANCHOR_TYPE
                    || type == WebView.HitTestResult.IMAGE_TYPE) {
                showLinkActionDialog(extra);
                return true;
            }
            return false;
        });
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
            if (request == null || request.getUrl() == null) {
                return true;
            }
            Uri uri = request.getUrl();
            String scheme = uri.getScheme();
            if (!"https".equalsIgnoreCase(scheme)) {
                // Block non-HTTPS schemes (intent://, market://, app deep links from ads)
                return true;
            }
            String host = uri.getHost();
            if (adBlocker.shouldBlock(uri)) {
                return true;
            }
            if (adBlocker.isAllowedNavigationHost(host)) {
                return false;
            }
            // Drop background / non-user-gesture redirects to unknown external domains
            if (!request.hasGesture()) {
                return true;
            }
            showExternalLinkPrompt(uri);
            return true;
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
    }

    private class ReelsWebChromeClient extends WebChromeClient {
        @Override
        public boolean onCreateWindow(WebView view, boolean isDialog, boolean isUserGesture, Message resultMsg) {
            // Block all popup / popunder windows
            return false;
        }

        @Override
        public void onProgressChanged(WebView view, int newProgress) {
            if (newProgress >= 100) {
                progressBar.setVisibility(View.GONE);
            } else {
                progressBar.setVisibility(View.VISIBLE);
                progressBar.setProgress(newProgress);
            }
        }

        @Override
        public void onShowCustomView(View view, CustomViewCallback callback) {
            if (customVideoView != null) {
                callback.onCustomViewHidden();
                return;
            }
            customVideoView = view;
            customViewCallback = callback;
            webView.setVisibility(View.GONE);
            menuButton.setVisibility(View.GONE);
            rootLayout.addView(view, new FrameLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT,
                    ViewGroup.LayoutParams.MATCH_PARENT
            ));
            enterImmersiveMode();
        }

        @Override
        public void onHideCustomView() {
            if (customVideoView == null) {
                return;
            }
            rootLayout.removeView(customVideoView);
            customVideoView = null;
            if (customViewCallback != null) {
                customViewCallback.onCustomViewHidden();
                customViewCallback = null;
            }
            webView.setVisibility(View.VISIBLE);
            menuButton.setVisibility(View.VISIBLE);
            applySystemUiInsets();
        }
    }

    private void injectCosmeticScript() {
        if (adBlocker.isEnabled() && cosmeticJs != null && !cosmeticJs.isEmpty()) {
            webView.evaluateJavascript(cosmeticJs, null);
        }
    }

    private void showControlMenu() {
        String adStatus = adBlocker.isEnabled()
                ? "关闭去广告（已拦截 " + adBlocker.getBlockedCount() + " 次）"
                : "开启去广告";
        String strictStatus = adBlocker.isStrictMode()
                ? "严格模式：已开启（屏蔽未知第三方域名）"
                : "严格模式：已关闭";
        String currentVer = appUpdater.getCurrentVersionName();
        String[] items = new String[]{
                "刷新页面",
                "回到 Reels 首页",
                adStatus,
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
                            webView.reload();
                            break;
                        case 1:
                            webView.loadUrl(HOME_URL);
                            break;
                        case 2:
                            boolean next = !adBlocker.isEnabled();
                            adBlocker.setEnabled(next);
                            toast(next ? "已开启去广告，正在刷新" : "已关闭去广告，正在刷新");
                            webView.reload();
                            break;
                        case 3:
                            boolean nextStrict = !adBlocker.isStrictMode();
                            adBlocker.setStrictMode(nextStrict);
                            toast(nextStrict ? "已开启严格模式，正在刷新" : "已关闭严格模式，正在刷新");
                            webView.reload();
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
                            copyToClipboard(webView.getUrl());
                            toast("已复制链接");
                            break;
                        case 9:
                            webView.clearCache(true);
                            adBlocker.resetBlockedCount();
                            toast("已清理缓存并重置拦截计数");
                            break;
                        case 10:
                            openExternal(webView.getUrl());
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
                    webView.reload();
                })
                .setNegativeButton("取消", null)
                .show();
    }

    private void showDomainInspectorDialog() {
        final java.util.List<java.util.Map.Entry<String, Boolean>> entries = adBlocker.getRecentHostEntries();
        if (entries.isEmpty()) {
            toast("暂未记录到第三方域名请求");
            return;
        }
        final String[] labels = new String[entries.size()];
        final StringBuilder copyText = new StringBuilder();
        for (int i = 0; i < entries.size(); i++) {
            java.util.Map.Entry<String, Boolean> entry = entries.get(i);
            String prefix = entry.getValue() ? "[已拦截] " : "[已放行] ";
            labels[i] = prefix + entry.getKey();
            copyText.append(labels[i]).append('\n');
        }

        new AlertDialog.Builder(this, android.R.style.Theme_DeviceDefault_Dialog_Alert)
                .setTitle("第三方域名（点击切换屏蔽/放行）")
                .setItems(labels, (d, which) -> {
                    java.util.Map.Entry<String, Boolean> selected = entries.get(which);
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
                    if (which == 0) {
                        enqueueDownload(url, webView.getSettings().getUserAgentString(), null, null);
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
            if (mimeType != null) {
                request.setMimeType(mimeType);
            }
            if (userAgent != null) {
                request.addRequestHeader("User-Agent", userAgent);
            }
            String cookies = CookieManager.getInstance().getCookie(url);
            if (cookies != null) {
                request.addRequestHeader("Cookie", cookies);
            }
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
            Intent intent = new Intent(Intent.ACTION_VIEW, Uri.parse(url));
            startActivity(intent);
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
    protected void onSaveInstanceState(Bundle outState) {
        super.onSaveInstanceState(outState);
        webView.saveState(outState);
    }

    @Override
    public void onBackPressed() {
        if (customVideoView != null) {
            new ReelsWebChromeClient().onHideCustomView();
            return;
        }
        if (webView.canGoBack()) {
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
        webView.onPause();
    }

    @Override
    protected void onResume() {
        super.onResume();
        webView.onResume();
    }

    @Override
    protected void onDestroy() {
        if (webView != null) {
            webView.stopLoading();
            webView.destroy();
        }
        super.onDestroy();
    }
}
