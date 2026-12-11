package com.litegram.app;

import android.content.Context;
import android.graphics.Color;
import android.graphics.Matrix;
import android.graphics.SurfaceTexture;
import android.media.AudioAttributes;
import android.media.MediaPlayer;
import android.net.Uri;
import android.view.Gravity;
import android.view.Surface;
import android.view.TextureView;
import android.view.View;
import android.widget.FrameLayout;
import android.widget.ImageView;
import java.util.Collections;
import java.util.Map;

/**
 * Hardware-accelerated native video player (TextureView + MediaPlayer/MediaCodec).
 * ponytail: uses Android built-in MediaPlayer for progressive MP4s (0 KB deps);
 * swap in Media3 ExoPlayer if adaptive DASH or disk video caching is needed later.
 */
public final class NativeVideoView extends FrameLayout implements TextureView.SurfaceTextureListener {
    private final TextureView textureView;
    private final ImageView posterView;
    private MediaPlayer player;
    private MediaPlayer nextPlayer;
    private String nextUrl;
    private boolean nextPrepared;
    private int nextVideoW;
    private int nextVideoH;
    private Surface surface;
    private String currentUrl;
    private boolean muted;
    private boolean centerCrop;
    private boolean prepared;
    private boolean wantPlay;
    private int videoW;
    private int videoH;

    public NativeVideoView(Context ctx) {
        super(ctx);
        setBackgroundColor(Color.BLACK);

        textureView = new TextureView(ctx);
        textureView.setSurfaceTextureListener(this);
        addView(textureView, new LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT, Gravity.CENTER));

        posterView = new ImageView(ctx);
        posterView.setScaleType(ImageView.ScaleType.CENTER_CROP);
        addView(posterView, new LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT));
    }

    public ImageView getPosterView() {
        return posterView;
    }

    public void setCenterCrop(boolean crop) {
        this.centerCrop = crop;
        posterView.setScaleType(crop ? ImageView.ScaleType.CENTER_CROP : ImageView.ScaleType.FIT_CENTER);
        updateTransform();
    }

    public void play(String url, boolean startMuted) {
        this.muted = startMuted;
        this.wantPlay = true;
        if (url == null || url.isEmpty()) {
            release();
            return;
        }
        if (url.equals(currentUrl) && player != null) {
            setMuted(startMuted);
            if (prepared && !player.isPlaying()) {
                player.start();
            }
            return;
        }
        releasePlayerOnly();
        currentUrl = url;
        posterView.setVisibility(View.VISIBLE);

        // Instant handoff if this URL was preloaded into nextPlayer
        if (url.equals(nextUrl) && nextPlayer != null) {
            player = nextPlayer;
            prepared = nextPrepared;
            videoW = nextVideoW;
            videoH = nextVideoH;
            nextPlayer = null;
            nextUrl = null;
            nextPrepared = false;
            attachHandlers(player);
            float v = muted ? 0f : 1f;
            try {
                player.setVolume(v, v);
                if (surface != null) {
                    player.setSurface(surface);
                    updateTransform();
                    if (prepared && wantPlay) {
                        player.start();
                    }
                }
                return;
            } catch (Exception ignored) {
                releasePlayerOnly();
            }
        }

        if (textureView.isAvailable() && surface != null) {
            prepareInternal();
        }
    }

    /**
     * Pre-buffers and prepares the next video's start in the background so switching is instant.
     */
    public void preloadNext(String url) {
        if (url == null || url.isEmpty() || url.equals(currentUrl) || url.equals(nextUrl)) return;
        releaseNextPlayer();
        nextUrl = url;
        nextPrepared = false;
        nextVideoW = 0;
        nextVideoH = 0;
        try {
            MediaPlayer mp = new MediaPlayer();
            mp.setAudioAttributes(new AudioAttributes.Builder()
                    .setUsage(AudioAttributes.USAGE_MEDIA)
                    .setContentType(AudioAttributes.CONTENT_TYPE_MOVIE)
                    .build());
            Map<String, String> headers = Collections.singletonMap("User-Agent", IgApi.USER_AGENT);
            mp.setDataSource(getContext(), Uri.parse(url), headers);
            mp.setLooping(true);
            mp.setVolume(0f, 0f);
            mp.setOnPreparedListener(p -> {
                if (p == nextPlayer) {
                    nextPrepared = true;
                    nextVideoW = p.getVideoWidth();
                    nextVideoH = p.getVideoHeight();
                } else if (p == player) {
                    prepared = true;
                    videoW = p.getVideoWidth();
                    videoH = p.getVideoHeight();
                    updateTransform();
                    if (wantPlay && surface != null) {
                        p.start();
                    }
                }
            });
            mp.setOnErrorListener((p, what, extra) -> {
                if (p == nextPlayer) releaseNextPlayer();
                return true;
            });
            nextPlayer = mp;
            mp.prepareAsync();
        } catch (Exception e) {
            releaseNextPlayer();
        }
    }

    public void setMuted(boolean m) {
        this.muted = m;
        if (player != null) {
            float v = m ? 0f : 1f;
            try {
                player.setVolume(v, v);
            } catch (Exception ignored) {
            }
        }
    }

    public boolean isMuted() {
        return muted;
    }

    public boolean toggleMute() {
        setMuted(!muted);
        return muted;
    }

    public void pause() {
        wantPlay = false;
        if (player != null && prepared) {
            try {
                if (player.isPlaying()) player.pause();
            } catch (Exception ignored) {
            }
        }
    }

    public void resume() {
        wantPlay = true;
        if (player != null && prepared) {
            try {
                if (!player.isPlaying()) player.start();
            } catch (Exception ignored) {
            }
        } else if (currentUrl != null && textureView.isAvailable() && surface != null) {
            prepareInternal();
        }
    }

    public void togglePlayPause() {
        if (player != null && prepared) {
            if (player.isPlaying()) {
                pause();
            } else {
                resume();
            }
        }
    }

    public void release() {
        wantPlay = false;
        currentUrl = null;
        releasePlayerOnly();
        releaseNextPlayer();
        posterView.setVisibility(View.VISIBLE);
    }

    private void releaseNextPlayer() {
        nextPrepared = false;
        nextUrl = null;
        if (nextPlayer != null) {
            try {
                nextPlayer.release();
            } catch (Exception ignored) {
            }
            nextPlayer = null;
        }
    }

    private void attachHandlers(MediaPlayer mp) {
        mp.setOnVideoSizeChangedListener((p, w, h) -> {
            if (p != player) return;
            videoW = w;
            videoH = h;
            updateTransform();
        });
        mp.setOnInfoListener((p, what, extra) -> {
            if (p == player && what == MediaPlayer.MEDIA_INFO_VIDEO_RENDERING_START) {
                posterView.setVisibility(View.INVISIBLE);
            }
            return false;
        });
        mp.setOnPreparedListener(p -> {
            if (p != player) return;
            prepared = true;
            videoW = p.getVideoWidth();
            videoH = p.getVideoHeight();
            updateTransform();
            if (wantPlay) {
                p.start();
            }
        });
        mp.setOnErrorListener((p, what, extra) -> true);
    }

    private void releasePlayerOnly() {
        prepared = false;
        if (player != null) {
            try {
                player.stop();
            } catch (Exception ignored) {
            }
            try {
                player.release();
            } catch (Exception ignored) {
            }
            player = null;
        }
    }

    private void prepareInternal() {
        if (currentUrl == null || surface == null) return;
        releasePlayerOnly();
        final String targetUrl = currentUrl;
        try {
            MediaPlayer mp = new MediaPlayer();
            mp.setAudioAttributes(new AudioAttributes.Builder()
                    .setUsage(AudioAttributes.USAGE_MEDIA)
                    .setContentType(AudioAttributes.CONTENT_TYPE_MOVIE)
                    .build());
            Map<String, String> headers = Collections.singletonMap("User-Agent", IgApi.USER_AGENT);
            mp.setDataSource(getContext(), Uri.parse(targetUrl), headers);
            mp.setSurface(surface);
            mp.setLooping(true);
            float v = muted ? 0f : 1f;
            mp.setVolume(v, v);
            mp.setOnVideoSizeChangedListener((p, w, h) -> {
                videoW = w;
                videoH = h;
                updateTransform();
            });
            mp.setOnInfoListener((p, what, extra) -> {
                if (what == MediaPlayer.MEDIA_INFO_VIDEO_RENDERING_START) {
                    posterView.setVisibility(View.INVISIBLE);
                }
                return false;
            });
            mp.setOnPreparedListener(p -> {
                if (p != player) return;
                prepared = true;
                videoW = p.getVideoWidth();
                videoH = p.getVideoHeight();
                updateTransform();
                if (wantPlay) {
                    p.start();
                }
            });
            mp.setOnErrorListener((p, what, extra) -> true);
            player = mp;
            mp.prepareAsync();
        } catch (Exception e) {
            releasePlayerOnly();
        }
    }

    private void updateTransform() {
        int viewW = textureView.getWidth();
        int viewH = textureView.getHeight();
        if (viewW <= 0 || viewH <= 0 || videoW <= 0 || videoH <= 0) return;

        float sx = (float) videoW / viewW;
        float sy = (float) videoH / viewH;
        float scaleX, scaleY;
        if (centerCrop) {
            float min = Math.min(sx, sy);
            scaleX = sx / min;
            scaleY = sy / min;
        } else {
            float max = Math.max(sx, sy);
            scaleX = sx / max;
            scaleY = sy / max;
        }
        Matrix m = new Matrix();
        m.setScale(scaleX, scaleY, viewW / 2f, viewH / 2f);
        textureView.setTransform(m);
    }

    @Override
    public void onSurfaceTextureAvailable(SurfaceTexture st, int width, int height) {
        if (surface != null) surface.release();
        surface = new Surface(st);
        updateTransform();
        if (wantPlay && currentUrl != null && player == null) {
            prepareInternal();
        }
    }

    @Override
    public void onSurfaceTextureSizeChanged(SurfaceTexture st, int width, int height) {
        updateTransform();
    }

    @Override
    public boolean onSurfaceTextureDestroyed(SurfaceTexture st) {
        releasePlayerOnly();
        if (surface != null) {
            surface.release();
            surface = null;
        }
        return true;
    }

    @Override
    public void onSurfaceTextureUpdated(SurfaceTexture st) {
    }

    @Override
    protected void onDetachedFromWindow() {
        super.onDetachedFromWindow();
        releasePlayerOnly();
        releaseNextPlayer();
    }
}
