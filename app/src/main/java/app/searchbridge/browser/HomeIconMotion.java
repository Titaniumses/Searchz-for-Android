package app.searchbridge.browser;

import android.animation.Animator;
import android.animation.AnimatorListenerAdapter;
import android.animation.AnimatorSet;
import android.animation.ObjectAnimator;
import android.animation.ValueAnimator;
import android.view.View;
import android.view.animation.AccelerateDecelerateInterpolator;
import android.view.animation.PathInterpolator;

/** Brief, independent motion cues while the public homepage is visible. */
final class HomeIconMotion {
    private static final long FIRST_GLYPH_PAUSE = 610;
    private static final long GLYPH_PAUSE = 11_000;
    private static final long GLYPH_DURATION = 720;
    private static final long FIRST_CONTOUR_PAUSE = 4_800;
    private static final long CONTOUR_PAUSE = 18_000;
    private static final long CONTOUR_DURATION = 820;
    private static final PathInterpolator MORPH = new PathInterpolator(.45f, 0f, .22f, 1f);

    private final HomeSearchMark mark;
    private final Glyph glyph;
    private final Runnable glyphCue = this::playGlyph;
    private final Runnable contourCue = this::morphContour;
    private AnimatorSet glyphMotion;
    private ValueAnimator contourMotion;
    private HomeSearchMark.Shape shape = HomeSearchMark.Shape.SQUIRCLE;
    private boolean active;
    private int nextCue;

    HomeIconMotion(HomeSearchMark mark) {
        this.mark = mark;
        glyph = mark.glyph();
        mark.addOnAttachStateChangeListener(new View.OnAttachStateChangeListener() {
            @Override public void onViewAttachedToWindow(View view) { }

            @Override public void onViewDetachedFromWindow(View view) {
                setActive(false);
            }
        });
    }

    void setActive(boolean active) {
        boolean enabled = active && MotionUi.enabled();
        if (this.active == enabled) return;
        this.active = enabled;
        if (enabled) {
            mark.postDelayed(glyphCue, FIRST_GLYPH_PAUSE);
            mark.postDelayed(contourCue, FIRST_CONTOUR_PAUSE);
            return;
        }
        mark.removeCallbacks(glyphCue);
        mark.removeCallbacks(contourCue);
        if (glyphMotion != null) {
            glyphMotion.removeAllListeners();
            glyphMotion.cancel();
            glyphMotion = null;
        }
        if (contourMotion != null) {
            contourMotion.removeAllListeners();
            contourMotion.removeAllUpdateListeners();
            contourMotion.cancel();
            contourMotion = null;
        }
        glyph.setScaleX(1f);
        glyph.setScaleY(1f);
        glyph.setRotation(0f);
        glyph.setTranslationX(0f);
        glyph.setTranslationY(0f);
        shape = HomeSearchMark.Shape.SQUIRCLE;
        mark.setContour(shape, shape, 0f);
    }

    private boolean canPlay() {
        return active && MotionUi.enabled() && mark.isShown();
    }

    private void playGlyph() {
        if (!canPlay()) return;
        if (contourMotion != null) {
            mark.postDelayed(glyphCue, CONTOUR_DURATION);
            return;
        }
        float density = glyph.getResources().getDisplayMetrics().density;
        AnimatorSet motion = new AnimatorSet();
        switch (nextCue) {
            case 0 -> motion.playTogether(
                    ObjectAnimator.ofFloat(glyph, View.SCALE_X, 1f, 1.14f, 1f),
                    ObjectAnimator.ofFloat(glyph, View.SCALE_Y, 1f, 1.14f, 1f));
            case 1 -> motion.playTogether(
                    ObjectAnimator.ofFloat(glyph, View.ROTATION, 0f, -16f, 6f, 0f),
                    ObjectAnimator.ofFloat(glyph, View.TRANSLATION_Y, 0f, -2f * density, 0f));
            default -> motion.playTogether(
                    ObjectAnimator.ofFloat(glyph, View.TRANSLATION_X, 0f, -2f * density, density, 0f),
                    ObjectAnimator.ofFloat(glyph, View.TRANSLATION_Y, 0f, -3f * density, 0f));
        }
        nextCue = (nextCue + 1) % 3;
        motion.setDuration(GLYPH_DURATION);
        motion.setInterpolator(new AccelerateDecelerateInterpolator());
        motion.addListener(new AnimatorListenerAdapter() {
            @Override public void onAnimationEnd(Animator animation) {
                glyphMotion = null;
                if (canPlay()) mark.postDelayed(glyphCue, GLYPH_PAUSE);
            }
        });
        glyphMotion = motion;
        motion.start();
    }

    private void morphContour() {
        if (!canPlay()) return;
        if (glyphMotion != null) {
            mark.postDelayed(contourCue, GLYPH_DURATION);
            return;
        }
        HomeSearchMark.Shape from = shape;
        HomeSearchMark.Shape to = switch (from) {
            case SQUIRCLE -> HomeSearchMark.Shape.CIRCLE;
            case CIRCLE -> HomeSearchMark.Shape.SOFT_GEAR;
            case SOFT_GEAR -> HomeSearchMark.Shape.SQUIRCLE;
        };
        ValueAnimator motion = ValueAnimator.ofFloat(0f, 1f);
        motion.setDuration(CONTOUR_DURATION);
        motion.setInterpolator(MORPH);
        motion.addUpdateListener(value -> mark.setContour(from, to, (float) value.getAnimatedValue()));
        motion.addListener(new AnimatorListenerAdapter() {
            @Override public void onAnimationEnd(Animator animation) {
                shape = to;
                contourMotion = null;
                if (canPlay()) mark.postDelayed(contourCue, CONTOUR_PAUSE);
            }
        });
        contourMotion = motion;
        motion.start();
    }
}
