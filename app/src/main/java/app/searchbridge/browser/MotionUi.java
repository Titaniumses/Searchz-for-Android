package app.searchbridge.browser;

import android.animation.AnimatorSet;
import android.animation.ObjectAnimator;
import android.animation.StateListAnimator;
import android.animation.ValueAnimator;
import android.graphics.Outline;
import android.view.View;
import android.view.ViewGroup;
import android.view.ViewOutlineProvider;
import android.view.animation.PathInterpolator;
import android.transition.ChangeBounds;
import android.transition.Fade;
import android.transition.TransitionManager;
import android.transition.TransitionSet;

final class MotionUi {
    private static final PathInterpolator ARRIVE = new PathInterpolator(.18f, .82f, .24f, 1f);
    private static final PathInterpolator LEAVE = new PathInterpolator(.38f, 0f, .8f, .32f);

    private MotionUi() { }

    static boolean enabled() {
        return ValueAnimator.areAnimatorsEnabled();
    }

    static void appear(View view, float dx, float dy, long millis) {
        view.animate().cancel();
        if (!enabled()) {
            view.setAlpha(1f);
            view.setTranslationX(0f);
            view.setTranslationY(0f);
            return;
        }
        view.setAlpha(.12f);
        view.setTranslationX(dx);
        view.setTranslationY(dy);
        view.animate().alpha(1f).translationX(0f).translationY(0f)
                .setStartDelay(0).setDuration(millis).setInterpolator(ARRIVE).start();
    }

    static void pageIn(View view, float dx, float dy, boolean panel) {
        pageIn(view, dx, dy, panel, false);
    }

    static void pageIn(View view, float dx, float dy, boolean panel, boolean settingsTransition) {
        view.animate().cancel();
        if (!enabled()) {
            view.setAlpha(1f);
            view.setTranslationX(0f);
            view.setTranslationY(0f);
            view.setScaleX(1f);
            view.setScaleY(1f);
            return;
        }
        float scale = panel ? .986f : 1f;
        view.setAlpha(panel ? .46f : .76f);
        view.setTranslationX(dx);
        view.setTranslationY(dy);
        view.setScaleX(scale);
        view.setScaleY(scale);
        long duration = settingsTransition ? 210 : 255;
        if (panel) duration = settingsTransition ? 245 : 295;
        view.animate().alpha(1f).translationX(0f).translationY(0f).scaleX(1f).scaleY(1f)
                .setStartDelay(0).setDuration(duration).setInterpolator(ARRIVE).start();
    }

    static void pageOut(View view, float dx, float dy, boolean settingsTransition, Runnable end) {
        view.animate().cancel();
        if (!enabled()) {
            end.run();
            return;
        }
        view.animate().alpha(0f).translationXBy(dx).translationYBy(dy)
                .setStartDelay(0).setDuration(settingsTransition ? 155 : 225).setInterpolator(LEAVE)
                .withEndAction(end).start();
    }

    static void collapsePanel(View panel, View control, Runnable end) {
        if (!enabled() || !control.isShown() || control.getWidth() == 0 || control.getHeight() == 0) {
            pageOut(panel, 0, 0, true, end);
            return;
        }
        panel.animate().cancel();
        int[] from = new int[2];
        int[] to = new int[2];
        panel.getLocationOnScreen(from);
        control.getLocationOnScreen(to);
        float width = panel.getWidth();
        float height = panel.getHeight();
        float dx = to[0] + control.getWidth() / 2f - (from[0] + width * panel.getScaleX() / 2f);
        float dy = to[1] + control.getHeight() / 2f - (from[1] + height * panel.getScaleY() / 2f);
        float scale = Math.min(control.getWidth() / width, control.getHeight() / height);
        float corner = 27f * panel.getResources().getDisplayMetrics().density;
        panel.setOutlineProvider(new ViewOutlineProvider() {
            @Override public void getOutline(View view, Outline outline) {
                outline.setRoundRect(0, 0, view.getWidth(), view.getHeight(), corner);
            }
        });
        panel.setClipToOutline(true);
        panel.animate().alpha(0f).scaleX(scale).scaleY(scale).translationXBy(dx).translationYBy(dy)
                .setStartDelay(0).setDuration(245).setInterpolator(ARRIVE).withEndAction(end).start();
    }

    static void expand(ViewGroup container, View content, boolean expanded) {
        if (enabled() && container.isLaidOut()) {
            TransitionManager.endTransitions(container);
            TransitionSet transition = new TransitionSet();
            transition.addTransition(new ChangeBounds());
            transition.addTransition(new Fade());
            transition.setDuration(190);
            transition.setInterpolator(ARRIVE);
            TransitionManager.beginDelayedTransition(container, transition);
        }
        content.setVisibility(expanded ? View.VISIBLE : View.GONE);
    }

    static void moveSelection(View selected, float from, float to, boolean animate) {
        selected.animate().cancel();
        if (!animate || !enabled()) {
            selected.setTranslationX(to);
            return;
        }
        selected.setTranslationX(from);
        selected.animate().translationX(to).setStartDelay(0).setDuration(125).setInterpolator(ARRIVE).start();
    }

    static void press(View view) {
        if (!enabled()) return;
        StateListAnimator states = new StateListAnimator();
        states.addState(new int[]{android.R.attr.state_pressed, android.R.attr.state_enabled},
                scale(view, .976f, 85));
        states.addState(new int[0], scale(view, 1f, 165));
        view.setStateListAnimator(states);
    }

    private static AnimatorSet scale(View view, float value, long millis) {
        AnimatorSet set = new AnimatorSet();
        set.playTogether(ObjectAnimator.ofFloat(view, View.SCALE_X, value),
                ObjectAnimator.ofFloat(view, View.SCALE_Y, value));
        set.setDuration(millis);
        set.setInterpolator(ARRIVE);
        return set;
    }

    static void popupIn(View view, float dy) {
        if (!enabled()) return;
        view.setScaleX(.968f);
        view.setScaleY(.968f);
        view.setTranslationY(dy);
        view.setAlpha(.12f);
        view.animate().scaleX(1f).scaleY(1f).translationY(0f).alpha(1f)
                .setDuration(215).setInterpolator(ARRIVE).start();
    }

    static void popupOut(View view, Runnable end) {
        if (!enabled()) {
            end.run();
            return;
        }
        view.animate().cancel();
        view.animate().scaleX(.98f).scaleY(.98f).alpha(0f)
                .setDuration(115).setInterpolator(LEAVE).withEndAction(end).start();
    }
}
