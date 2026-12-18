package app.searchbridge.browser;

import android.animation.Animator;
import android.animation.AnimatorListenerAdapter;
import android.animation.ValueAnimator;
import android.graphics.Bitmap;
import android.graphics.BitmapShader;
import android.graphics.Canvas;
import android.graphics.ColorFilter;
import android.graphics.Matrix;
import android.graphics.Paint;
import android.graphics.PixelFormat;
import android.graphics.RectF;
import android.graphics.Shader;
import android.graphics.drawable.Drawable;
import android.os.SystemClock;
import android.view.View;
import android.view.animation.LinearInterpolator;
import android.view.animation.PathInterpolator;

/** Moves a tab thumbnail independently of the live WebView and the recycled tab grid. */
final class TabMorph extends Drawable {
    interface FrameListener { void onFrame(float progress); }
    interface Completion { void onFinish(boolean completed); }

    record Pose(RectF bounds, float radius) { }
    record Content(Bitmap bitmap, int fill, boolean home, int lockTint) { }

    private static final PathInterpolator MOVE = new PathInterpolator(.22f, 0f, .24f, 1f);
    private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG | Paint.FILTER_BITMAP_FLAG);
    private final Paint staleSnapshotFill;
    private final BitmapShader thumbnailShader;
    private final Matrix thumbnailTransform = new Matrix();
    private final RectF bounds = new RectF();
    private final RectF recentlyDrawnBounds = new RectF();
    private final RectF lockBounds;
    private final Paint lock;
    private final Pose start, end;
    private final Content content;
    private final boolean opensGrid;
    private final boolean blendFromPage;
    private final boolean reversingShrink, reversingLiveBlend;
    private final float animatedCorner;
    private final float startGridOpacity, startImageOpacity, startCardOpacity;
    private float radius, fraction = -1f, gridOpacity, cardOpacity;
    private float snapshotMix = 1f;
    private long recentBoundsAt;
    private int opacity = 255;
    private ValueAnimator animation;
    private Runnable cleanup;
    private boolean cancelled;

    TabMorph(Pose start, Pose end, Content content, boolean opensGrid, float animatedCorner,
             TabMorph previous, boolean blendFromPage, boolean fadeOldSnapshot) {
        this.start = start;
        this.end = end;
        this.content = content;
        this.opensGrid = opensGrid;
        this.blendFromPage = blendFromPage;
        reversingShrink = !opensGrid && previous != null && previous.opensGrid;
        reversingLiveBlend = reversingShrink && previous.isFadingFromLivePage();
        this.animatedCorner = animatedCorner;
        thumbnailShader = content.bitmap() == null ? null
                : new BitmapShader(content.bitmap(), Shader.TileMode.CLAMP, Shader.TileMode.CLAMP);
        paint.setColor(content.fill());
        paint.setShader(thumbnailShader);
        staleSnapshotFill = fadeOldSnapshot ? new Paint(Paint.ANTI_ALIAS_FLAG) : null;
        if (staleSnapshotFill != null) staleSnapshotFill.setColor(content.fill());
        if (content.lockTint() != 0) {
            lockBounds = new RectF();
            lock = new Paint(Paint.ANTI_ALIAS_FLAG);
            lock.setColor(content.lockTint());
            lock.setStyle(Paint.Style.STROKE);
            lock.setStrokeCap(Paint.Cap.ROUND);
            lock.setStrokeWidth(1.7f);
        } else {
            lockBounds = null;
            lock = null;
        }
        startGridOpacity = previous == null ? (opensGrid ? 0f : 1f) : previous.gridOpacity;
        startImageOpacity = previous == null ? (!opensGrid && (content.home() || thumbnailShader == null) ? 0f : 1f)
                : previous.opacity / 255f;
        startCardOpacity = previous == null ? 0f : previous.cardOpacity;
        setGeometry(0f, 0f);
    }

    Pose pose() {
        return new Pose(new RectF(bounds), radius);
    }

    Content content() {
        return content;
    }

    boolean isOpeningGrid() {
        return opensGrid;
    }

    boolean isFadingFromLivePage() {
        return blendFromPage && fraction == 0f;
    }

    boolean contains(float x, float y) {
        // A tap may arrive after the card has moved away from its last presented frame.
        return bounds.contains(x, y) || (gridOpacity < .55f
                && SystemClock.uptimeMillis() - recentBoundsAt <= 55
                && recentlyDrawnBounds.contains(x, y));
    }

    void start(View host, View grid, View preview, FrameListener frames, Completion onEnd, boolean newTab) {
        setBounds(0, 0, host.getWidth(), host.getHeight());
        host.getOverlay().add(this);
        float previewAlpha = preview == null ? 0f : preview.getAlpha();
        Object previewOwner = preview == null ? null : preview.getTag();
        cleanup = () -> {
            host.getOverlay().remove(this);
            if (preview != null && preview.getTag() == previewOwner) preview.setAlpha(previewAlpha);
            grid.setAlpha(opensGrid ? 1f : 0f);
            onEnd.onFinish(!cancelled);
        };
        animation = ValueAnimator.ofFloat(0f, 1f);
        animation.setInterpolator(new LinearInterpolator());
        animation.setDuration(duration(newTab));
        animation.addUpdateListener(value -> {
            float time = (float) value.getAnimatedValue();
            frames.onFrame(update(time, grid, preview, previewOwner, previewAlpha));
        });
        animation.addListener(new AnimatorListenerAdapter() {
            @Override public void onAnimationCancel(Animator value) { cancelled = true; }
            @Override public void onAnimationEnd(Animator value) { finish(); }
        });
        frames.onFrame(update(0f, grid, preview, previewOwner, previewAlpha));
        animation.start();
    }

    private long duration(boolean newTab) {
        if (reversingShrink) {
            float widthTravel = Math.abs(start.bounds().width() - end.bounds().width()) / end.bounds().width();
            float heightTravel = Math.abs(start.bounds().height() - end.bounds().height()) / end.bounds().height();
            return 155 + Math.round(215f * Math.min(1f, Math.max(widthTravel, heightTravel)));
        }
        return newTab ? 280 : opensGrid ? 315 : 340;
    }

    void cancel() {
        if (animation != null) animation.cancel();
        else finish();
    }

    private void finish() {
        animation = null;
        Runnable end = cleanup;
        cleanup = null;
        if (end != null) end.run();
    }

    private float update(float time, View grid, View preview, Object previewOwner, float previewAlpha) {
        float fadeFromPage = blendFromPage ? .18f : 0f;
        float motionTime = phase(time, fadeFromPage, 1f - fadeFromPage);
        float handoffAt = opensGrid ? .84f : .70f;
        float geometry = MOVE.getInterpolation(Math.min(1f, motionTime / handoffAt));
        float intro = blendFromPage ? smoothPhase(time, 0f, fadeFromPage)
                : reversingLiveBlend ? startImageOpacity
                : startImageOpacity + (1f - startImageOpacity) * smoothPhase(time, 0f, .16f);
        // Keep the grid behind the moving card. Geometry settles quickly, so using it
        // for opacity makes the background appear too early and too abruptly.
        float fade = opensGrid ? smoothPhase(motionTime, .10f, .83f)
                : smoothPhase(motionTime, .08f, handoffAt - .08f);
        float endGridOpacity = opensGrid ? 1f : 0f;
        gridOpacity = startGridOpacity + (endGridOpacity - startGridOpacity) * fade;
        float dissolve = reversingLiveBlend ? smoothPhase(time, 0f, 1f)
                : smoothPhase(motionTime, handoffAt, 1f - handoffAt);
        if (opensGrid) {
            // Once aligned, put the real card under the still-opaque snapshot.
            cardOpacity = motionTime >= handoffAt ? 1f : 0f;
            opacity = Math.round(intro * (1f - dissolve) * 255f);
        } else {
            // Hold the preview (or privacy lock) at full opacity until its bounds,
            // corners and the destination page line up. Only then reveal live content.
            cardOpacity = reversingShrink ? startCardOpacity * (1f - smoothPhase(time, 0f, .20f)) : 1f - intro;
            opacity = Math.round((1f - dissolve) * intro * 255f);
        }
        if (staleSnapshotFill != null) snapshotMix = 1f - smoothPhase(time, .06f, .44f);
        grid.setAlpha(gridOpacity);
        if (preview != null && preview.getTag() == previewOwner) preview.setAlpha(cardOpacity * previewAlpha);
        float roundIn = phase(motionTime, 0f, .22f);
        float roundOut = opensGrid ? phase(motionTime, .53f, .31f) : phase(motionTime, .44f, handoffAt - .44f);
        setGeometry(geometry, roundIn * (1f - roundOut));
        return geometry;
    }

    private static float phase(float time, float start, float length) {
        return Math.max(0f, Math.min(1f, (time - start) / length));
    }

    private static float smoothPhase(float time, float start, float length) {
        float t = phase(time, start, length);
        return t * t * (3f - 2f * t);
    }

    private void setGeometry(float amount, float rounding) {
        if (fraction != amount) {
            long now = SystemClock.uptimeMillis();
            if (opensGrid && (recentlyDrawnBounds.isEmpty() || now - recentBoundsAt >= 36)) {
                recentlyDrawnBounds.set(bounds);
                recentBoundsAt = now;
            }
            fraction = amount;
            RectF from = start.bounds();
            RectF to = end.bounds();
            bounds.set(lerp(from.left, to.left), lerp(from.top, to.top),
                    lerp(from.right, to.right), lerp(from.bottom, to.bottom));
            fitThumbnail();
        }
        float restingRadius = lerp(start.radius(), end.radius());
        radius = restingRadius + Math.max(0f, animatedCorner - restingRadius) * rounding;
        invalidateSelf();
    }

    private float lerp(float from, float to) {
        return from + (to - from) * fraction;
    }

    @Override public void draw(Canvas canvas) {
        if (opacity == 0) return;
        if (staleSnapshotFill != null && snapshotMix < 1f) {
            // Replace the stale texture before uncovering the live page. Preserve
            // the overall opacity while the two layers blend.
            float textureAlpha = opacity * snapshotMix;
            staleSnapshotFill.setAlpha(Math.round((opacity - textureAlpha) / (1f - textureAlpha / 255f)));
            canvas.drawRoundRect(bounds, radius, radius, staleSnapshotFill);
            paint.setAlpha(Math.round(textureAlpha));
        } else {
            paint.setAlpha(opacity);
        }
        if (paint.getAlpha() != 0) canvas.drawRoundRect(bounds, radius, radius, paint);
        if (lock != null) {
            float scale = Math.min(bounds.width(), bounds.height()) / 170f;
            int save = canvas.save();
            canvas.translate(bounds.centerX(), bounds.centerY());
            canvas.scale(scale, scale);
            lock.setAlpha(opacity);
            Glyph.drawLock(canvas, lockBounds, lock);
            canvas.restoreToCount(save);
        }
    }

    private void fitThumbnail() {
        if (thumbnailShader == null) return;
        Bitmap thumbnail = content.bitmap();
        float scale = Math.max(bounds.width() / thumbnail.getWidth(), bounds.height() / thumbnail.getHeight());
        float width = thumbnail.getWidth() * scale;
        float height = thumbnail.getHeight() * scale;
        float top = content.home() ? bounds.centerY() - height / 2f : bounds.top;
        thumbnailTransform.setScale(scale, scale);
        thumbnailTransform.postTranslate(bounds.centerX() - width / 2f, top);
        thumbnailShader.setLocalMatrix(thumbnailTransform);
    }

    @Override public void setAlpha(int value) { }
    @Override public void setColorFilter(ColorFilter filter) { }
    @SuppressWarnings("deprecation") @Override public int getOpacity() { return PixelFormat.TRANSLUCENT; }
}
