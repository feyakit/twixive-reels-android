package com.personal.twixivereels;

import java.util.Objects;

public class ReelItem {
    public final String videoUrl;
    public final String sourcePage;
    public final String dedupeKey;

    public ReelItem(String videoUrl, String sourcePage) {
        this.videoUrl = videoUrl;
        this.sourcePage = sourcePage != null ? sourcePage : "";
        this.dedupeKey = buildDedupeKey(videoUrl);
    }

    public static String buildDedupeKey(String url) {
        if (url == null) return "";
        int q = url.indexOf('?');
        String clean = q >= 0 ? url.substring(0, q) : url;
        return clean.toLowerCase();
    }

    public static boolean isVideoUrl(String url) {
        if (url == null) return false;
        String lower = url.toLowerCase();
        if (!lower.startsWith("https://")) return false;
        if (lower.contains("video.twimg.com/") && (lower.contains(".mp4") || lower.contains(".m3u8"))) {
            return true;
        }
        String path = lower;
        int q = path.indexOf('?');
        if (q >= 0) path = path.substring(0, q);
        return path.endsWith(".mp4") || path.endsWith(".m3u8") || path.endsWith(".webm");
    }

    @Override
    public boolean equals(Object o) {
        if (this == o) return true;
        if (!(o instanceof ReelItem)) return false;
        ReelItem reelItem = (ReelItem) o;
        return Objects.equals(dedupeKey, reelItem.dedupeKey);
    }

    @Override
    public int hashCode() {
        return Objects.hash(dedupeKey);
    }
}
