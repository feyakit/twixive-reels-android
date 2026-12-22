package com.personal.twixivereels;

import android.content.Context;
import android.graphics.Color;
import android.graphics.Matrix;
import android.graphics.SurfaceTexture;
import android.media.AudioAttributes;
import android.media.MediaPlayer;
import android.os.Handler;
import android.os.Looper;
import android.view.Gravity;
import android.view.MotionEvent;
import android.view.Surface;
import android.view.TextureView;
import android.view.VelocityTracker;
import android.view.ViewConfiguration;
import android.view.animation.DecelerateInterpolator;
import android.widget.FrameLayout;
import android.widget.ProgressBar;
import android.widget.TextView;

import java.util.ArrayList;
import java.util.List;

/**
 * Pure native vertical Reels video player built on dual TextureView + MediaPlayer slots.
 * Preloads the next video off-screen so swiping up feels instantaneous with zero WebView lag.
 */
public class ReelsPlayerView extends FrameLayout {

    public interface Listener {
        void onIndexChanged(int index, int total, ReelItem item);
        void onNearEnd(int index, int total);
        void onError(String message);
    }

    private static class PlayerSlot {
        final FrameLayout container;
        final TextureView textureView;
        Surface surface;
        MediaPlayer player;
        String url;
        int videoWidth;
        int videoHeight;
        boolean prepared;
        boolean shouldPlay;
        boolean textureReady;

        PlayerSlot(Context ctx) {
            container = new FrameLayout(ctx);
            container.setBackgroundColor(Color.BLACK);
            textureView = new TextureView(ctx);
            container.addView(textureView, new LayoutParams(
                    LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT, Gravity.CENTER));
        }

        void releasePlayer() {
            prepared = false;
            url = null;
            videoWidth = 0;
            videoHeight = 0;
            if (player != null) {
                try {
                    player.reset();
                } catch (Exception ignored) {
                }
                try {
                    player.release();
                } catch (Exception ignored) {
                }
                player = null;
            }
        }
    }

    private final List<ReelItem> items = new ArrayList<>();
    private final PlayerSlot[] slots = new PlayerSlot[2];
    private int activeSlotIdx = 0;
    private int currentIndex = -1;

    private final ProgressBar bufferingSpinner;
    private final ProgressBar seekProgress;
    private final TextView pauseBadge;

    private final Handler mainHandler = new Handler(Looper.getMainLooper());
    private final DecelerateInterpolator snapInterpolator = new DecelerateInterpolator(1.8f);
    private final int touchSlop;
    private final int minFlingVelocity;

    private VelocityTracker velocityTracker;
    private float downY;
    private float lastDeltaY;
    private boolean dragging;
    private boolean animating;
    private boolean muted = false;
    private boolean cropToFill = false;
    private boolean userPaused = false;
    private boolean activityPaused = false;

    private Listener listener;

    private final Runnable progressTick = new Runnable() {
        @Override
        public void run() {
            PlayerSlot slot = activeSlot();
            if (slot.player != null && slot.prepared) {
                try {
                    int dur = slot.player.getDuration();
                    int pos = slot.player.getCurrentPosition();
                    if (dur > 0) {
                        seekProgress.setProgress((int) ((pos * 1000L) / dur));
                    }
                } catch (Exception ignored) {
                }
            }
            mainHandler.postDelayed(this, 120);
        }
    };

    public ReelsPlayerView(Context context) {
        super(context);
        setBackgroundColor(Color.BLACK);

        ViewConfiguration vc = ViewConfiguration.get(context);
        touchSlop = vc.getScaledTouchSlop();
        minFlingVelocity = vc.getScaledMinimumFlingVelocity() * 3;

        for (int i = 0; i < 2; i++) {
            final int slotIdx = i;
            PlayerSlot slot = new PlayerSlot(context);
            slots[i] = slot;
            addView(slot.container, new LayoutParams(
                    LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT));
            slot.textureView.setSurfaceTextureListener(new TextureView.SurfaceTextureListener() {
                @Override
                public void onSurfaceTextureAvailable(SurfaceTexture st, int width, int height) {
                    slot.textureReady = true;
                    slot.surface = new Surface(st);
                    if (slot.player != null) {
                        try {
                            slot.player.setSurface(slot.surface);
                        } catch (Exception ignored) {
                        }
                    } else if (slot.url != null) {
                        prepareSlot(slot, slot.url, slot.shouldPlay);
                    }
                    applyVideoTransform(slot);
                }

                @Override
                public void onSurfaceTextureSizeChanged(SurfaceTexture st, int width, int height) {
                    applyVideoTransform(slot);
                }

                @Override
                public boolean onSurfaceTextureDestroyed(SurfaceTexture st) {
                    slot.textureReady = false;
                    slot.releasePlayer();
                    if (slot.surface != null) {
                        slot.surface.release();
                        slot.surface = null;
                    }
                    return true;
                }

                @Override
                public void onSurfaceTextureUpdated(SurfaceTexture st) {
                }
            });
        }

        bufferingSpinner = new ProgressBar(context);
        bufferingSpinner.setVisibility(GONE);
        LayoutParams spinParams = new LayoutParams(LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT, Gravity.CENTER);
        addView(bufferingSpinner, spinParams);

        pauseBadge = new TextView(context);
        pauseBadge.setText("▶");
        pauseBadge.setTextColor(Color.argb(210, 255, 255, 255));
        pauseBadge.setTextSize(54);
        pauseBadge.setVisibility(GONE);
        addView(pauseBadge, new LayoutParams(LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT, Gravity.CENTER));

        seekProgress = new ProgressBar(context, null, android.R.attr.progressBarStyleHorizontal);
        seekProgress.setMax(1000);
        seekProgress.setProgress(0);
        int barH = Math.round(2.5f * getResources().getDisplayMetrics().density);
        addView(seekProgress, new LayoutParams(LayoutParams.MATCH_PARENT, barH, Gravity.BOTTOM));

        mainHandler.post(progressTick);
    }

    public void setListener(Listener listener) {
        this.listener = listener;
    }

    public boolean isMuted() {
        return muted;
    }

    public boolean isCropToFill() {
        return cropToFill;
    }

    public int getCurrentIndex() {
        return currentIndex;
    }

    public int getItemCount() {
        return items.size();
    }

    public ReelItem getCurrentItem() {
        if (currentIndex >= 0 && currentIndex < items.size()) {
            return items.get(currentIndex);
        }
        return null;
    }

    public void clearItems() {
        items.clear();
        currentIndex = -1;
        userPaused = false;
        pauseBadge.setVisibility(GONE);
        seekProgress.setProgress(0);
        slots[0].releasePlayer();
        slots[1].releasePlayer();
        slots[0].container.setTranslationY(0);
        slots[1].container.setTranslationY(getHeight() > 0 ? getHeight() : 2000);
    }

    public void appendItems(List<ReelItem> newItems) {
        if (newItems == null || newItems.isEmpty()) return;
        items.addAll(newItems);

        if (currentIndex == -1 && !items.isEmpty()) {
            showIndex(0, true);
        } else {
            preloadNextIfNeeded();
            if (listener != null && currentIndex >= 0) {
                listener.onIndexChanged(currentIndex, items.size(), items.get(currentIndex));
            }
        }
    }

    public void toggleMute() {
        muted = !muted;
        float vol = muted ? 0f : 1f;
        for (PlayerSlot s : slots) {
            if (s.player != null && s.prepared) {
                try {
                    s.player.setVolume(vol, vol);
                } catch (Exception ignored) {
                }
            }
        }
    }

    public void toggleScaleMode() {
        cropToFill = !cropToFill;
        applyVideoTransform(slots[0]);
        applyVideoTransform(slots[1]);
    }

    public void togglePlayPause() {
        PlayerSlot slot = activeSlot();
        if (slot.player == null || !slot.prepared) return;
        try {
            if (slot.player.isPlaying()) {
                slot.player.pause();
                userPaused = true;
                pauseBadge.setVisibility(VISIBLE);
            } else {
                slot.player.start();
                userPaused = false;
                pauseBadge.setVisibility(GONE);
            }
        } catch (Exception ignored) {
        }
    }

    public void pause() {
        activityPaused = true;
        PlayerSlot slot = activeSlot();
        if (slot.player != null && slot.prepared) {
            try {
                if (slot.player.isPlaying()) {
                    slot.player.pause();
                }
            } catch (Exception ignored) {
            }
        }
    }

    public void resume() {
        activityPaused = false;
        PlayerSlot slot = activeSlot();
        if (slot.player != null && slot.prepared && !userPaused) {
            try {
                slot.player.start();
            } catch (Exception ignored) {
            }
        }
    }

    public void release() {
        mainHandler.removeCallbacksAndMessages(null);
        slots[0].releasePlayer();
        slots[1].releasePlayer();
    }

    private PlayerSlot activeSlot() {
        return slots[activeSlotIdx];
    }

    private PlayerSlot standbySlot() {
        return slots[1 - activeSlotIdx];
    }

    private void showIndex(int index, boolean resetBoth) {
        if (index < 0 || index >= items.size()) return;
        currentIndex = index;
        userPaused = false;
        pauseBadge.setVisibility(GONE);
        seekProgress.setProgress(0);

        int h = getHeight() > 0 ? getHeight() : getResources().getDisplayMetrics().heightPixels;

        if (resetBoth) {
            activeSlotIdx = 0;
            activeSlot().container.setTranslationY(0);
            standbySlot().container.setTranslationY(h);
            prepareSlot(activeSlot(), items.get(index).videoUrl, true);
            preloadNextIfNeeded();
        } else {
            PlayerSlot cur = activeSlot();
            cur.container.setTranslationY(0);
            if (cur.url == null || !cur.url.equals(items.get(index).videoUrl)) {
                prepareSlot(cur, items.get(index).videoUrl, true);
            } else {
                cur.shouldPlay = true;
                if (cur.prepared && cur.player != null && !activityPaused) {
                    try {
                        float vol = muted ? 0f : 1f;
                        cur.player.setVolume(vol, vol);
                        cur.player.start();
                        bufferingSpinner.setVisibility(GONE);
                    } catch (Exception ignored) {
                    }
                } else {
                    bufferingSpinner.setVisibility(VISIBLE);
                }
            }
            standbySlot().container.setTranslationY(h);
            preloadNextIfNeeded();
        }

        if (listener != null) {
            listener.onIndexChanged(currentIndex, items.size(), items.get(currentIndex));
            if (currentIndex >= items.size() - 3) {
                listener.onNearEnd(currentIndex, items.size());
            }
        }
    }

    private void preloadNextIfNeeded() {
        int nextIdx = currentIndex + 1;
        PlayerSlot next = standbySlot();
        if (nextIdx >= 0 && nextIdx < items.size()) {
            String nextUrl = items.get(nextIdx).videoUrl;
            if (!nextUrl.equals(next.url)) {
                prepareSlot(next, nextUrl, false);
            }
        } else {
            next.releasePlayer();
        }
    }

    private void prepareSlot(final PlayerSlot slot, final String url, final boolean autoPlay) {
        slot.releasePlayer();
        slot.url = url;
        slot.shouldPlay = autoPlay;

        if (autoPlay) {
            bufferingSpinner.setVisibility(VISIBLE);
        }

        if (!slot.textureReady || slot.surface == null) {
            return;
        }

        try {
            MediaPlayer mp = new MediaPlayer();
            slot.player = mp;
            mp.setAudioAttributes(new AudioAttributes.Builder()
                    .setContentType(AudioAttributes.CONTENT_TYPE_MOVIE)
                    .setUsage(AudioAttributes.USAGE_MEDIA)
                    .build());
            mp.setSurface(slot.surface);
            mp.setLooping(true);
            mp.setDataSource(url);

            mp.setOnPreparedListener(player -> {
                if (slot.player != player) return;
                slot.prepared = true;
                slot.videoWidth = player.getVideoWidth();
                slot.videoHeight = player.getVideoHeight();
                applyVideoTransform(slot);
                float vol = muted ? 0f : 1f;
                try {
                    player.setVolume(vol, vol);
                } catch (Exception ignored) {
                }
                if (slot == activeSlot() && slot.shouldPlay && !userPaused && !activityPaused) {
                    try {
                        player.start();
                    } catch (Exception ignored) {
                    }
                    bufferingSpinner.setVisibility(GONE);
                }
            });

            mp.setOnInfoListener((player, what, extra) -> {
                if (slot != activeSlot()) return false;
                if (what == MediaPlayer.MEDIA_INFO_BUFFERING_START) {
                    bufferingSpinner.setVisibility(VISIBLE);
                } else if (what == MediaPlayer.MEDIA_INFO_BUFFERING_END
                        || what == MediaPlayer.MEDIA_INFO_VIDEO_RENDERING_START) {
                    bufferingSpinner.setVisibility(GONE);
                }
                return false;
            });

            mp.setOnErrorListener((player, what, extra) -> {
                if (slot.player != player) return true;
                if (slot == activeSlot()) {
                    bufferingSpinner.setVisibility(GONE);
                    if (listener != null) {
                        listener.onError("该视频无法解码或已失效，滑动切换下一个");
                    }
                }
                return true;
            });

            mp.prepareAsync();
        } catch (Exception e) {
            if (slot == activeSlot()) {
                bufferingSpinner.setVisibility(GONE);
                if (listener != null) {
                    listener.onError("播放初始化失败");
                }
            }
        }
    }

    private void applyVideoTransform(PlayerSlot slot) {
        if (slot.videoWidth <= 0 || slot.videoHeight <= 0) return;
        float viewW = slot.textureView.getWidth();
        float viewH = slot.textureView.getHeight();
        if (viewW <= 0 || viewH <= 0) return;

        float ratioX = (float) slot.videoWidth / viewW;
        float ratioY = (float) slot.videoHeight / viewH;

        float scaleX;
        float scaleY;
        if (cropToFill) {
            float scale = Math.min(ratioX, ratioY);
            scaleX = ratioX / scale;
            scaleY = ratioY / scale;
        } else {
            float scale = Math.max(ratioX, ratioY);
            scaleX = ratioX / scale;
            scaleY = ratioY / scale;
        }

        Matrix matrix = new Matrix();
        matrix.setScale(scaleX, scaleY, viewW / 2f, viewH / 2f);
        slot.textureView.setTransform(matrix);
    }

    @Override
    protected void onSizeChanged(int w, int h, int oldw, int oldh) {
        super.onSizeChanged(w, h, oldw, oldh);
        activeSlot().container.setTranslationY(0);
        standbySlot().container.setTranslationY(h);
        applyVideoTransform(slots[0]);
        applyVideoTransform(slots[1]);
    }

    @Override
    public boolean onTouchEvent(MotionEvent event) {
        if (items.isEmpty() || animating) {
            return true;
        }
        int h = getHeight() > 0 ? getHeight() : 1;

        switch (event.getActionMasked()) {
            case MotionEvent.ACTION_DOWN:
                downY = event.getRawY();
                lastDeltaY = 0;
                dragging = false;
                if (velocityTracker != null) velocityTracker.recycle();
                velocityTracker = VelocityTracker.obtain();
                velocityTracker.addMovement(event);
                return true;

            case MotionEvent.ACTION_MOVE:
                if (velocityTracker != null) velocityTracker.addMovement(event);
                float dy = event.getRawY() - downY;
                if (!dragging && Math.abs(dy) > touchSlop) {
                    dragging = true;
                }
                if (dragging) {
                    // Add slight edge resistance if no prev/next item
                    if ((dy < 0 && currentIndex >= items.size() - 1)
                            || (dy > 0 && currentIndex <= 0)) {
                        dy *= 0.25f;
                    }
                    lastDeltaY = dy;
                    activeSlot().container.setTranslationY(dy);
                    if (dy < 0 && currentIndex < items.size() - 1) {
                        standbySlot().container.setTranslationY(h + dy);
                    }
                }
                return true;

            case MotionEvent.ACTION_UP:
            case MotionEvent.ACTION_CANCEL:
                float vy = 0;
                if (velocityTracker != null) {
                    velocityTracker.addMovement(event);
                    velocityTracker.computeCurrentVelocity(1000);
                    vy = velocityTracker.getYVelocity();
                    velocityTracker.recycle();
                    velocityTracker = null;
                }
                if (!dragging) {
                    performClick();
                    togglePlayPause();
                    return true;
                }
                handleRelease(lastDeltaY, vy, h);
                return true;
        }
        return super.onTouchEvent(event);
    }

    private void handleRelease(float dy, float vy, int h) {
        boolean goNext = currentIndex < items.size() - 1 && (dy < -h * 0.16f || vy < -minFlingVelocity);
        boolean goPrev = currentIndex > 0 && (dy > h * 0.16f || vy > minFlingVelocity);

        animating = true;
        if (goNext) {
            final PlayerSlot oldCur = activeSlot();
            final PlayerSlot oldNext = standbySlot();
            oldCur.container.animate().translationY(-h).setDuration(220).setInterpolator(snapInterpolator).start();
            oldNext.container.animate().translationY(0).setDuration(220).setInterpolator(snapInterpolator)
                    .withEndAction(() -> {
                        if (oldCur.player != null && oldCur.prepared) {
                            try {
                                oldCur.player.pause();
                            } catch (Exception ignored) {
                            }
                        }
                        oldCur.shouldPlay = false;
                        activeSlotIdx = 1 - activeSlotIdx;
                        animating = false;
                        showIndex(currentIndex + 1, false);
                    }).start();
        } else if (goPrev) {
            final PlayerSlot cur = activeSlot();
            cur.container.animate().translationY(h * 0.35f).setDuration(140).setInterpolator(snapInterpolator)
                    .withEndAction(() -> {
                        animating = false;
                        cur.container.setTranslationY(0);
                        showIndex(currentIndex - 1, true);
                    }).start();
        } else {
            activeSlot().container.animate().translationY(0).setDuration(180).setInterpolator(snapInterpolator)
                    .withEndAction(() -> animating = false).start();
            if (currentIndex < items.size() - 1) {
                standbySlot().container.animate().translationY(h).setDuration(180).setInterpolator(snapInterpolator).start();
            }
        }
    }

    @Override
    public boolean performClick() {
        return super.performClick();
    }
}
