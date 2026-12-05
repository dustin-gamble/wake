package com.codex.waterrowerdiagnostic;

import android.content.Context;
import android.content.res.AssetFileDescriptor;
import android.graphics.SurfaceTexture;
import android.graphics.drawable.GradientDrawable;
import android.media.MediaPlayer;
import android.view.Gravity;
import android.view.Surface;
import android.view.TextureView;
import android.view.View;
import android.widget.FrameLayout;

/**
 * The preview box at the top of a game's popup: a looping, muted clip of the game from
 * {@code assets/previews/<id>.mp4}, letterboxed on the card's tinted backdrop.
 *
 * <p>When there is no clip, or it fails to play, the card's own {@link GameIconView} is drawn large
 * and animating instead. Nothing here can crash on a missing asset: the clip is probed once with
 * {@code openFd}, and any failure - missing, compressed in the APK, or a decoder error - leaves the
 * icon showing.
 *
 * <p>The box is sized to the clips' 2.28:1 (the game area only, as recorded); the video itself is
 * fitted to the width and height the player reports, never cropped. The player is released when
 * the view leaves the window or the window is hidden, and restarted when it is shown again.
 */
final class GamePreviewView extends FrameLayout implements TextureView.SurfaceTextureListener {

    /**
     * Width over height of the box before the clip reports its size: the recorded game area,
     * 1840 x 830. Once the player reports the real size the box takes the clip's own aspect, so
     * there are no bars at the sides.
     */
    static final float ASPECT = 1840f / 830f;

    private final String asset;
    private final GameIconView icon;
    private final TextureView texture;
    private MediaPlayer player;
    private Surface surface;
    private int videoW;
    private int videoH;
    private boolean failed;

    GamePreviewView(Context context, GameIconView.Kind kind, int color, String asset) {
        super(context);
        this.asset = asset;
        GradientDrawable backdrop = new GradientDrawable(GradientDrawable.Orientation.TOP_BOTTOM,
                new int[]{mix(color, 0xFF0A0E14, 0.30f), mix(color, 0xFF0A0E14, 0.10f)});
        backdrop.setCornerRadius(10 * getResources().getDisplayMetrics().density);
        setBackground(backdrop);

        icon = new GameIconView(context, kind, color);
        addView(icon, new LayoutParams(0, 0, Gravity.CENTER));

        if (hasClip(context, asset)) {
            texture = new TextureView(context);
            texture.setSurfaceTextureListener(this);
            texture.setOpaque(false);
            addView(texture, new LayoutParams(0, 0, Gravity.CENTER));
        } else {
            texture = null;
        }
    }

    /** True when the clip exists and can be opened as a file descriptor (stored uncompressed). */
    static boolean hasClip(Context context, String asset) {
        AssetFileDescriptor afd = null;
        try {
            afd = context.getAssets().openFd(asset);
            return afd.getLength() > 0;
        } catch (Exception e) {
            return false;
        } finally {
            if (afd != null) {
                try {
                    afd.close();
                } catch (Exception ignored) {
                    // nothing to do
                }
            }
        }
    }

    private static int mix(int a, int b, float share) {
        int ar = (a >> 16) & 0xFF, ag = (a >> 8) & 0xFF, ab = a & 0xFF;
        int br = (b >> 16) & 0xFF, bg = (b >> 8) & 0xFF, bb = b & 0xFF;
        return 0xFF000000
                | (Math.round(br + (ar - br) * share) << 16)
                | (Math.round(bg + (ag - bg) * share) << 8)
                | Math.round(bb + (ab - bb) * share);
    }

    @Override
    protected void onMeasure(int widthMeasureSpec, int heightMeasureSpec) {
        // The clip's own aspect once known, so the box and the video match exactly.
        float boxAspect = videoW > 0 && videoH > 0 ? videoW / (float) videoH : ASPECT;
        int w = MeasureSpec.getSize(widthMeasureSpec);
        int h = Math.round(w / boxAspect);
        if (MeasureSpec.getMode(heightMeasureSpec) == MeasureSpec.EXACTLY) {
            h = MeasureSpec.getSize(heightMeasureSpec);
        } else if (MeasureSpec.getMode(heightMeasureSpec) == MeasureSpec.AT_MOST) {
            h = Math.min(h, MeasureSpec.getSize(heightMeasureSpec));
        }
        if (MeasureSpec.getMode(widthMeasureSpec) == MeasureSpec.UNSPECIFIED) {
            w = Math.round(h * boxAspect);
        }
        setMeasuredDimension(w, h);
        int s = Math.round(Math.min(w, h) * 0.78f);
        icon.measure(MeasureSpec.makeMeasureSpec(s, MeasureSpec.EXACTLY),
                MeasureSpec.makeMeasureSpec(s, MeasureSpec.EXACTLY));
        if (texture != null) {
            // Fit the clip inside the box at the size the player reports - letterboxed, never cropped.
            float aspect = videoW > 0 && videoH > 0 ? videoW / (float) videoH : ASPECT;
            int tw = w;
            int th = Math.round(w / aspect);
            if (th > h) {
                th = h;
                tw = Math.round(h * aspect);
            }
            texture.measure(MeasureSpec.makeMeasureSpec(tw, MeasureSpec.EXACTLY),
                    MeasureSpec.makeMeasureSpec(th, MeasureSpec.EXACTLY));
        }
    }

    /* ---------- playback ---------- */

    @Override
    public void onSurfaceTextureAvailable(SurfaceTexture st, int width, int height) {
        surface = new Surface(st);
        startPlayer();
    }

    @Override
    public void onSurfaceTextureSizeChanged(SurfaceTexture st, int width, int height) {
        // The player renders at the clip's own size; the view scales it.
    }

    @Override
    public boolean onSurfaceTextureDestroyed(SurfaceTexture st) {
        releasePlayer();
        if (surface != null) {
            surface.release();
            surface = null;
        }
        return true;
    }

    @Override
    public void onSurfaceTextureUpdated(SurfaceTexture st) {
        // Frames arriving: nothing to do per frame.
    }

    private void startPlayer() {
        if (failed || player != null || surface == null || texture == null
                || getWindowVisibility() != VISIBLE) {
            return;
        }
        AssetFileDescriptor afd = null;
        try {
            afd = getContext().getAssets().openFd(asset);
            final MediaPlayer mp = new MediaPlayer();
            player = mp;
            mp.setDataSource(afd.getFileDescriptor(), afd.getStartOffset(), afd.getLength());
            mp.setSurface(surface);
            mp.setLooping(true);
            mp.setVolume(0f, 0f);
            mp.setOnPreparedListener(m -> {
                if (m == player) {
                    m.start();
                    // If the decoder never reports its first frame, hand over anyway.
                    postDelayed(() -> {
                        if (m == player) {
                            showVideo();
                        }
                    }, 600);
                }
            });
            mp.setOnVideoSizeChangedListener((m, vw, vh) -> {
                if (m == player && vw > 0 && vh > 0 && (vw != videoW || vh != videoH)) {
                    videoW = vw;
                    videoH = vh;
                    requestLayout();
                }
            });
            mp.setOnInfoListener((m, what, extra) -> {
                if (m == player && what == MediaPlayer.MEDIA_INFO_VIDEO_RENDERING_START) {
                    showVideo();
                }
                return false;
            });
            mp.setOnErrorListener((m, what, extra) -> {
                fail();
                return true;
            });
            mp.prepareAsync();
        } catch (Exception e) {
            fail();
        } finally {
            if (afd != null) {
                try {
                    afd.close();
                } catch (Exception ignored) {
                    // the player holds its own duplicate of the descriptor
                }
            }
        }
    }

    /** The clip is playing: hide the icon so its animation stops costing anything. */
    private void showVideo() {
        if (texture != null && !failed) {
            texture.setAlpha(1f);
            icon.setVisibility(View.INVISIBLE);
        }
    }

    /** No clip after all: the animated icon is the preview. */
    private void fail() {
        failed = true;
        releasePlayer();
        if (texture != null) {
            texture.setVisibility(View.GONE);
        }
        icon.setVisibility(View.VISIBLE);
    }

    private void releasePlayer() {
        MediaPlayer mp = player;
        player = null;
        if (mp != null) {
            try {
                mp.setOnPreparedListener(null);
                mp.setOnInfoListener(null);
                mp.setOnErrorListener(null);
                mp.setOnVideoSizeChangedListener(null);
                mp.reset();
            } catch (Exception ignored) {
                // releasing regardless
            }
            mp.release();
        }
    }

    /** Stop and free the player; the popup calls this as it closes. */
    void release() {
        releasePlayer();
    }

    @Override
    protected void onWindowVisibilityChanged(int visibility) {
        super.onWindowVisibilityChanged(visibility);
        if (visibility == VISIBLE) {
            startPlayer();
        } else {
            releasePlayer();
        }
    }

    @Override
    protected void onDetachedFromWindow() {
        releasePlayer();
        super.onDetachedFromWindow();
    }
}
