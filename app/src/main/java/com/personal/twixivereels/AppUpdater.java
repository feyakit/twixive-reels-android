package com.personal.twixivereels;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.content.pm.PackageInfo;
import android.net.Uri;
import android.os.Build;
import android.os.Handler;
import android.os.Looper;
import android.provider.Settings;
import android.text.InputType;
import android.text.TextUtils;
import android.widget.CheckBox;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.ProgressBar;
import android.widget.TextView;
import android.widget.Toast;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.BufferedInputStream;
import java.io.BufferedReader;
import java.io.File;
import java.io.FileOutputStream;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.net.HttpURLConnection;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import java.util.Locale;

/**
 * Checks GitHub Releases API for a newer APK version, downloads it with progress,
 * and launches the Android system package installer via {@link ApkFileProvider}.
 * Supports both public repos and private repos (via an optional GitHub token).
 */
public class AppUpdater {

    private static final String PREFS_NAME = "twixive_updater_prefs";
    private static final String KEY_REPO = "github_repo";
    private static final String KEY_TOKEN = "github_token";
    private static final String KEY_AUTO_CHECK = "auto_check_on_start";
    private static final String DEFAULT_REPO = "feyakit/twixive-reels-android";

    private final Activity activity;
    private final SharedPreferences prefs;
    private final Handler mainHandler = new Handler(Looper.getMainLooper());
    private volatile boolean pendingInstallAfterPermission = false;

    public static class ReleaseInfo {
        public final String tagName;
        public final String cleanVersion;
        public final String releaseNotes;
        public final String assetName;
        public final String browserDownloadUrl;
        public final String apiAssetUrl;
        public final long assetSizeBytes;

        public ReleaseInfo(String tagName, String cleanVersion, String releaseNotes,
                           String assetName, String browserDownloadUrl, String apiAssetUrl,
                           long assetSizeBytes) {
            this.tagName = tagName;
            this.cleanVersion = cleanVersion;
            this.releaseNotes = releaseNotes;
            this.assetName = assetName;
            this.browserDownloadUrl = browserDownloadUrl;
            this.apiAssetUrl = apiAssetUrl;
            this.assetSizeBytes = assetSizeBytes;
        }
    }

    public AppUpdater(Activity activity) {
        this.activity = activity;
        this.prefs = activity.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE);
    }

    public String getRepo() {
        String r = prefs.getString(KEY_REPO, DEFAULT_REPO);
        return TextUtils.isEmpty(r) ? DEFAULT_REPO : r.trim();
    }

    public String getToken() {
        return prefs.getString(KEY_TOKEN, "").trim();
    }

    public boolean isAutoCheckEnabled() {
        return prefs.getBoolean(KEY_AUTO_CHECK, true);
    }

    public String getCurrentVersionName() {
        try {
            PackageInfo info = activity.getPackageManager().getPackageInfo(activity.getPackageName(), 0);
            return info.versionName != null ? info.versionName : "1.0.0";
        } catch (Exception e) {
            return "1.0.0";
        }
    }

    public void checkOnStartupIfEnabled() {
        if (isAutoCheckEnabled()) {
            checkForUpdates(true);
        }
    }

    public void checkForUpdates(final boolean silent) {
        final String repo = getRepo();
        final String token = getToken();
        if (!silent) {
            toast("正在检查更新…");
        }

        new Thread(() -> {
            try {
                ReleaseInfo latest = fetchLatestRelease(repo, token);
                if (latest == null) {
                    if (!silent) {
                        post(() -> toast("未找到包含 APK 的 Release"));
                    }
                    return;
                }
                String current = getCurrentVersionName();
                if (compareVersions(latest.cleanVersion, current) > 0) {
                    post(() -> showUpdateDialog(latest, current));
                } else if (!silent) {
                    post(() -> toast("已是最新版本（v" + current + "）"));
                }
            } catch (Exception e) {
                if (!silent) {
                    final String msg = e.getMessage() != null ? e.getMessage() : "网络错误";
                    post(() -> showErrorDialog("检查更新失败", msg
                            + "\n\n如果仓库是私有仓库，请在「更新设置」中填入 GitHub Token（只读 Contents 权限即可），或将仓库设为公开。"));
                }
            }
        }).start();
    }

    private ReleaseInfo fetchLatestRelease(String repo, String token) throws Exception {
        String apiUrl = "https://api.github.com/repos/" + repo + "/releases/latest";
        HttpURLConnection conn = (HttpURLConnection) new URL(apiUrl).openConnection();
        conn.setRequestMethod("GET");
        conn.setConnectTimeout(15000);
        conn.setReadTimeout(15000);
        conn.setRequestProperty("Accept", "application/vnd.github+json");
        conn.setRequestProperty("User-Agent", "TwiXiveReels-Android");
        if (!token.isEmpty()) {
            conn.setRequestProperty("Authorization", "Bearer " + token);
        }

        int code = conn.getResponseCode();
        if (code == 404) {
            throw new Exception("HTTP 404：未找到 Release 或无权访问私有仓库");
        }
        if (code == 401 || code == 403) {
            throw new Exception("HTTP " + code + "：GitHub Token 无效或触发频率限制");
        }
        if (code < 200 || code >= 300) {
            throw new Exception("HTTP " + code);
        }

        StringBuilder sb = new StringBuilder();
        try (BufferedReader br = new BufferedReader(
                new InputStreamReader(conn.getInputStream(), StandardCharsets.UTF_8))) {
            String line;
            while ((line = br.readLine()) != null) {
                sb.append(line);
            }
        } finally {
            conn.disconnect();
        }

        JSONObject json = new JSONObject(sb.toString());
        String tagName = json.optString("tag_name", "").trim();
        String body = json.optString("body", "").trim();
        JSONArray assets = json.optJSONArray("assets");
        if (assets == null || assets.length() == 0) {
            return null;
        }

        for (int i = 0; i < assets.length(); i++) {
            JSONObject asset = assets.getJSONObject(i);
            String name = asset.optString("name", "");
            if (name.toLowerCase(Locale.ROOT).endsWith(".apk")) {
                return new ReleaseInfo(
                        tagName,
                        stripLeadingV(tagName),
                        body,
                        name,
                        asset.optString("browser_download_url", ""),
                        asset.optString("url", ""),
                        asset.optLong("size", -1L)
                );
            }
        }
        return null;
    }

    private void showUpdateDialog(ReleaseInfo info, String currentVersion) {
        if (activity.isFinishing() || activity.isDestroyed()) {
            return;
        }
        String sizeText = info.assetSizeBytes > 0
                ? String.format(Locale.ROOT, "\n安装包大小：%.2f MB", info.assetSizeBytes / (1024.0 * 1024.0))
                : "";
        String notes = info.releaseNotes.isEmpty() ? "（无更新说明）" : info.releaseNotes;
        String message = "当前版本：v" + currentVersion
                + "\n最新版本：" + info.tagName
                + sizeText
                + "\n\n更新内容：\n" + notes;

        new AlertDialog.Builder(activity, android.R.style.Theme_DeviceDefault_Dialog_Alert)
                .setTitle("发现新版本")
                .setMessage(message)
                .setPositiveButton("立即下载并安装", (d, w) -> downloadAndInstall(info))
                .setNeutralButton("更新设置", (d, w) -> showSettingsDialog())
                .setNegativeButton("稍后", null)
                .show();
    }

    private void downloadAndInstall(ReleaseInfo info) {
        final ProgressBar bar = new ProgressBar(activity, null, android.R.attr.progressBarStyleHorizontal);
        bar.setMax(100);
        bar.setProgress(0);
        final TextView status = new TextView(activity);
        status.setText("正在连接下载源…");
        status.setPadding(0, 0, 0, 16);

        LinearLayout box = new LinearLayout(activity);
        box.setOrientation(LinearLayout.VERTICAL);
        int pad = Math.round(20 * activity.getResources().getDisplayMetrics().density);
        box.setPadding(pad, pad / 2, pad, pad / 2);
        box.addView(status);
        box.addView(bar);

        final boolean[] cancelled = new boolean[]{false};
        final AlertDialog dialog = new AlertDialog.Builder(activity, android.R.style.Theme_DeviceDefault_Dialog_Alert)
                .setTitle("正在下载 " + info.tagName)
                .setView(box)
                .setCancelable(false)
                .setNegativeButton("取消", (d, w) -> cancelled[0] = true)
                .create();
        dialog.show();

        final String token = getToken();

        new Thread(() -> {
            File outFile = ApkFileProvider.getUpdateFile(activity);
            if (outFile.exists()) {
                //noinspection ResultOfMethodCallIgnored
                outFile.delete();
            }

            HttpURLConnection conn = null;
            try {
                boolean useApiAsset = !token.isEmpty() && !TextUtils.isEmpty(info.apiAssetUrl);
                String targetUrl = useApiAsset ? info.apiAssetUrl : info.browserDownloadUrl;
                conn = openFollowingRedirects(targetUrl, useApiAsset, token);

                int code = conn.getResponseCode();
                if (code < 200 || code >= 300) {
                    throw new Exception("下载失败：HTTP " + code);
                }

                long total = info.assetSizeBytes > 0 ? info.assetSizeBytes : conn.getContentLengthLong();
                long downloaded = 0L;
                byte[] buf = new byte[16 * 1024];

                try (InputStream is = new BufferedInputStream(conn.getInputStream());
                     FileOutputStream fos = new FileOutputStream(outFile)) {
                    int read;
                    int lastPercent = -1;
                    while ((read = is.read(buf)) != -1) {
                        if (cancelled[0]) {
                            //noinspection ResultOfMethodCallIgnored
                            outFile.delete();
                            post(dialog::dismiss);
                            return;
                        }
                        fos.write(buf, 0, read);
                        downloaded += read;
                        final long dNow = downloaded;
                        final int percent = total > 0 ? (int) Math.min(100, (dNow * 100) / total) : -1;
                        if (percent != lastPercent || total <= 0) {
                            lastPercent = percent;
                            post(() -> {
                                if (percent >= 0) {
                                    bar.setIndeterminate(false);
                                    bar.setProgress(percent);
                                    status.setText(String.format(Locale.ROOT,
                                            "%d%%  (%.2f / %.2f MB)",
                                            percent,
                                            dNow / (1024.0 * 1024.0),
                                            total / (1024.0 * 1024.0)));
                                } else {
                                    bar.setIndeterminate(true);
                                    status.setText(String.format(Locale.ROOT,
                                            "已下载 %.2f MB", dNow / (1024.0 * 1024.0)));
                                }
                            });
                        }
                    }
                    fos.flush();
                }

                post(() -> {
                    dialog.dismiss();
                    triggerInstall();
                });
            } catch (Exception e) {
                if (outFile.exists()) {
                    //noinspection ResultOfMethodCallIgnored
                    outFile.delete();
                }
                final String msg = e.getMessage() != null ? e.getMessage() : "下载异常";
                post(() -> {
                    dialog.dismiss();
                    showErrorDialog("下载失败", msg);
                });
            } finally {
                if (conn != null) {
                    conn.disconnect();
                }
            }
        }).start();
    }

    private HttpURLConnection openFollowingRedirects(String startUrl, boolean useApiAsset, String token) throws Exception {
        String currentUrl = startUrl;
        for (int i = 0; i < 6; i++) {
            HttpURLConnection conn = (HttpURLConnection) new URL(currentUrl).openConnection();
            conn.setInstanceFollowRedirects(false);
            conn.setConnectTimeout(15000);
            conn.setReadTimeout(30000);
            conn.setRequestProperty("User-Agent", "TwiXiveReels-Android");
            if (i == 0 && useApiAsset) {
                conn.setRequestProperty("Accept", "application/octet-stream");
                conn.setRequestProperty("Authorization", "Bearer " + token);
            }
            int code = conn.getResponseCode();
            if (code == HttpURLConnection.HTTP_MOVED_PERM
                    || code == HttpURLConnection.HTTP_MOVED_TEMP
                    || code == HttpURLConnection.HTTP_SEE_OTHER
                    || code == 307
                    || code == 308) {
                String location = conn.getHeaderField("Location");
                conn.disconnect();
                if (TextUtils.isEmpty(location)) {
                    throw new Exception("重定向地址为空");
                }
                currentUrl = location;
                continue;
            }
            return conn;
        }
        throw new Exception("重定向次数过多");
    }

    public void onHostResume() {
        if (!pendingInstallAfterPermission) {
            return;
        }
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O
                || activity.getPackageManager().canRequestPackageInstalls()) {
            File apk = ApkFileProvider.getUpdateFile(activity);
            if (apk.exists() && apk.length() > 0) {
                pendingInstallAfterPermission = false;
                triggerInstall();
            }
        }
    }

    private void triggerInstall() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O
                && !activity.getPackageManager().canRequestPackageInstalls()) {
            new AlertDialog.Builder(activity, android.R.style.Theme_DeviceDefault_Dialog_Alert)
                    .setTitle("需要允许安装未知应用")
                    .setMessage("安装包已下载完成。\n请在系统设置中允许「TwiXive Reels」安装应用，返回后将自动继续安装。")
                    .setPositiveButton("去设置", (d, w) -> {
                        pendingInstallAfterPermission = true;
                        try {
                            Intent intent = new Intent(Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES,
                                    Uri.parse("package:" + activity.getPackageName()));
                            activity.startActivity(intent);
                        } catch (Exception e) {
                            pendingInstallAfterPermission = false;
                            toast("无法打开系统设置");
                        }
                    })
                    .setNegativeButton("取消", (d, w) -> pendingInstallAfterPermission = false)
                    .show();
            return;
        }

        pendingInstallAfterPermission = false;
        try {
            Uri apkUri = ApkFileProvider.getUpdateUri();
            Intent installIntent = new Intent(Intent.ACTION_VIEW);
            installIntent.setDataAndType(apkUri, "application/vnd.android.package-archive");
            installIntent.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION);
            installIntent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
            activity.startActivity(installIntent);
        } catch (Exception e) {
            showErrorDialog("无法启动安装器", e.getMessage() != null ? e.getMessage() : "未知错误");
        }
    }

    public void showSettingsDialog() {
        int pad = Math.round(16 * activity.getResources().getDisplayMetrics().density);
        LinearLayout layout = new LinearLayout(activity);
        layout.setOrientation(LinearLayout.VERTICAL);
        layout.setPadding(pad, pad / 2, pad, pad / 2);

        TextView repoLabel = new TextView(activity);
        repoLabel.setText("GitHub 仓库（owner/repo）：");
        layout.addView(repoLabel);

        final EditText repoInput = new EditText(activity);
        repoInput.setSingleLine(true);
        repoInput.setText(getRepo());
        repoInput.setHint(DEFAULT_REPO);
        layout.addView(repoInput);

        TextView tokenLabel = new TextView(activity);
        tokenLabel.setText("\nGitHub Token（私有仓库必填，公开仓库留空）：");
        layout.addView(tokenLabel);

        final EditText tokenInput = new EditText(activity);
        tokenInput.setSingleLine(true);
        tokenInput.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_VARIATION_PASSWORD);
        tokenInput.setText(getToken());
        tokenInput.setHint("github_pat_...（仅需 Contents 只读权限）");
        layout.addView(tokenInput);

        final CheckBox autoCheck = new CheckBox(activity);
        autoCheck.setText("启动时自动检查更新");
        autoCheck.setChecked(isAutoCheckEnabled());
        layout.addView(autoCheck);

        new AlertDialog.Builder(activity, android.R.style.Theme_DeviceDefault_Dialog_Alert)
                .setTitle("在线更新设置")
                .setView(layout)
                .setPositiveButton("保存", (d, w) -> {
                    prefs.edit()
                            .putString(KEY_REPO, repoInput.getText().toString().trim())
                            .putString(KEY_TOKEN, tokenInput.getText().toString().trim())
                            .putBoolean(KEY_AUTO_CHECK, autoCheck.isChecked())
                            .apply();
                    toast("更新设置已保存");
                })
                .setNeutralButton("立即检查", (d, w) -> {
                    prefs.edit()
                            .putString(KEY_REPO, repoInput.getText().toString().trim())
                            .putString(KEY_TOKEN, tokenInput.getText().toString().trim())
                            .putBoolean(KEY_AUTO_CHECK, autoCheck.isChecked())
                            .apply();
                    checkForUpdates(false);
                })
                .setNegativeButton("取消", null)
                .show();
    }

    private void showErrorDialog(String title, String message) {
        if (activity.isFinishing() || activity.isDestroyed()) {
            return;
        }
        new AlertDialog.Builder(activity, android.R.style.Theme_DeviceDefault_Dialog_Alert)
                .setTitle(title)
                .setMessage(message)
                .setPositiveButton("确定", null)
                .setNeutralButton("更新设置", (d, w) -> showSettingsDialog())
                .show();
    }

    private void post(Runnable r) {
        mainHandler.post(r);
    }

    private void toast(String msg) {
        Toast.makeText(activity, msg, Toast.LENGTH_SHORT).show();
    }

    private static String stripLeadingV(String version) {
        String s = version.trim();
        if (s.startsWith("v") || s.startsWith("V")) {
            return s.substring(1);
        }
        return s;
    }

    static int compareVersions(String a, String b) {
        String[] pa = stripLeadingV(a).split("[^0-9]+");
        String[] pb = stripLeadingV(b).split("[^0-9]+");
        int max = Math.max(pa.length, pb.length);
        for (int i = 0; i < max; i++) {
            int va = (i < pa.length && !pa[i].isEmpty()) ? parseSafeInt(pa[i]) : 0;
            int vb = (i < pb.length && !pb[i].isEmpty()) ? parseSafeInt(pb[i]) : 0;
            if (va != vb) {
                return Integer.compare(va, vb);
            }
        }
        return 0;
    }

    private static int parseSafeInt(String s) {
        try {
            return Integer.parseInt(s);
        } catch (NumberFormatException e) {
            return 0;
        }
    }
}
