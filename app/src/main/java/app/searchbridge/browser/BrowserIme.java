package app.searchbridge.browser;

import android.animation.Animator;
import android.animation.AnimatorListenerAdapter;
import android.animation.ValueAnimator;
import android.annotation.TargetApi;
import android.graphics.Insets;
import android.os.Build;
import android.os.CancellationSignal;
import android.view.View;
import android.view.WindowInsets;
import android.view.WindowInsetsAnimation;
import android.view.WindowInsetsAnimationControlListener;
import android.view.WindowInsetsAnimationController;
import android.view.WindowInsetsController;
import android.view.animation.PathInterpolator;

import java.util.List;
import java.util.function.Consumer;
import java.util.function.Supplier;

@TargetApi(Build.VERSION_CODES.R)
final class BrowserIme {
    interface Listener {
        void imeStarted(boolean opening);
        void imeFrame(int offset, float progress);
        void imeSettled(boolean visible, boolean dismissed);
    }

    private final View root;
    private final Listener listener;
    private WindowInsetsAnimation motion;
    private WindowInsets target;
    private int drawnBottom;
    private int startBottom;
    private int endBottom;
    private boolean seen;
    private boolean addressEditing;
    private boolean addressOverlay;
    private BackMotion backMotion;

    BrowserIme(View root, Listener listener) {
        this.root = root;
        this.listener = listener;
        root.setOnApplyWindowInsetsListener((view, insets) -> {
            target = insets;
            if (backMotion == null || backMotion.onCommit != null) applyPadding(insets);
            if (motion == null) {
                root.removeCallbacks(settle);
                root.post(settle);
            }
            return insets;
        });
        root.setWindowInsetsAnimationCallback(new WindowInsetsAnimation.Callback(
                WindowInsetsAnimation.Callback.DISPATCH_MODE_CONTINUE_ON_SUBTREE) {
            @Override public void onPrepare(WindowInsetsAnimation animation) {
                if ((animation.getTypeMask() & WindowInsets.Type.ime()) == 0) return;
                motion = animation;
                startBottom = drawnBottom;
                root.removeCallbacks(settle);
            }

            @Override public WindowInsetsAnimation.Bounds onStart(WindowInsetsAnimation animation,
                                                                  WindowInsetsAnimation.Bounds bounds) {
                if (animation == motion && target != null && backMotion == null) {
                    endBottom = bottom(target);
                    boolean opening = target.isVisible(WindowInsets.Type.ime());
                    seen |= opening;
                    listener.imeStarted(opening);
                    listener.imeFrame(root.getPaddingBottom() - startBottom, 0f);
                }
                return bounds;
            }

            @Override public WindowInsets onProgress(WindowInsets insets, List<WindowInsetsAnimation> running) {
                if (motion == null || !running.contains(motion)) return insets;
                drawnBottom = bottom(insets);
                int distance = endBottom - startBottom;
                float fraction = backMotion != null ? backMotion.closingProgress()
                        : distance == 0 ? motion.getInterpolatedFraction()
                                : (drawnBottom - startBottom) / (float) distance;
                // The dock tracks the drawn keyboard edge while the page remains behind it.
                listener.imeFrame(root.getPaddingBottom() - drawnBottom,
                        Math.max(0f, Math.min(1f, fraction)));
                return insets;
            }

            @Override public void onEnd(WindowInsetsAnimation animation) {
                if (animation != motion) return;
                motion = null;
                settle.run();
            }
        });
    }

    private final Runnable settle = this::settleNow;
    private final Runnable confirmAddressDismissal = this::confirmAddressDismissal;

    private void confirmAddressDismissal() {
        if (target == null || hasVisibleKeyboard() || !addressEditing || backMotion != null) return;
        listener.imeSettled(false, true);
    }

    private void settleNow() {
        if (target == null || motion != null || backMotion != null) return;
        drawnBottom = bottom(target);
        boolean visible = target.isVisible(WindowInsets.Type.ime());
        boolean dismissed = seen && !visible;
        seen = visible;
        if (visible) root.removeCallbacks(confirmAddressDismissal);
        if (dismissed && addressEditing) {
            // Some IMEs briefly dispatch a hidden layout between editors. Give the
            // new keyboard request a frame to take over before closing its field.
            root.removeCallbacks(confirmAddressDismissal);
            root.postDelayed(confirmAddressDismissal, 110);
            dismissed = false;
        }
        if (!visible && !addressEditing) addressOverlay = false;
        applyPadding(target);
        listener.imeFrame(root.getPaddingBottom() - drawnBottom, 1f);
        listener.imeSettled(visible, dismissed);
    }

    void startAddressEditing() {
        root.removeCallbacks(confirmAddressDismissal);
        // A hide already in progress belongs to the previous input (e.g. Find).
        // Its final inset must not dismiss the newly focused address field.
        if (motion != null) seen = false;
        addressEditing = true;
        addressOverlay = true;
        if (target == null) return;
        applyPadding(target);
        if (motion == null) listener.imeFrame(root.getPaddingBottom() - drawnBottom, 1f);
    }

    void stopAddressEditing() {
        root.removeCallbacks(confirmAddressDismissal);
        addressEditing = false;
        if (motion == null && (target == null || !target.isVisible(WindowInsets.Type.ime()))) {
            addressOverlay = false;
        }
    }

    void detach() {
        BackMotion gesture = backMotion;
        if (gesture != null) {
            gesture.release();
            gesture.cancellation.cancel();
        }
        root.removeCallbacks(settle);
        root.removeCallbacks(confirmAddressDismissal);
        root.setOnApplyWindowInsetsListener(null);
        root.setWindowInsetsAnimationCallback(null);
        motion = null;
        target = null;
    }

    boolean hasVisibleKeyboard() {
        return target != null && target.isVisible(WindowInsets.Type.ime());
    }

    void startBack(View input) {
        WindowInsetsController controls = root.getWindowInsetsController();
        if (backMotion != null || input == null || controls == null || motion != null
                || !hasVisibleKeyboard() || target.getInsets(WindowInsets.Type.ime()).bottom == 0) return;
        BackMotion gesture = new BackMotion(input);
        backMotion = gesture;
        controls.controlWindowInsetsAnimation(WindowInsets.Type.ime(), -1, null, gesture.cancellation, gesture);
    }

    void progressBack(float progress) {
        if (backMotion != null && backMotion.onCommit == null) {
            backMotion.draw(Math.max(0f, Math.min(1f, progress)) * .10f);
        }
    }

    void cancelBack() {
        BackMotion gesture = backMotion;
        if (gesture == null || gesture.onCommit != null) return;
        if (gesture.control == null) gesture.restoreWhenReady = true;
        else gesture.control.finish(true);
    }

    boolean commitBack(Supplier<View> focusedInput, Consumer<Boolean> commit) {
        BackMotion gesture = backMotion;
        if (gesture == null) return false;
        if (gesture.onCommit != null) return true;
        if (gesture.control == null || focusedInput.get() != gesture.input) {
            if (gesture.control == null) gesture.cancellation.cancel();
            else gesture.control.finish(true);
            return false;
        }
        gesture.onCommit = hidden -> {
            if (root.hasWindowFocus() && focusedInput.get() == gesture.input) commit.accept(hidden);
        };
        gesture.close();
        return true;
    }

    private final class BackMotion implements WindowInsetsAnimationControlListener {
        private final View input;
        private final CancellationSignal cancellation = new CancellationSignal();
        private WindowInsetsAnimationController control;
        private ValueAnimator animator;
        private Consumer<Boolean> onCommit;
        private boolean restoreWhenReady;
        private float fraction;
        private float closeFrom;

        BackMotion(View input) {
            this.input = input;
        }

        @Override public void onReady(WindowInsetsAnimationController controller, int types) {
            if (backMotion != this || restoreWhenReady) {
                controller.finish(true);
                return;
            }
            control = controller;
            draw(fraction);
        }

        void draw(float progress) {
            fraction = progress;
            if (control == null || !control.isReady()) return;
            Insets shown = control.getShownStateInsets();
            Insets hidden = control.getHiddenStateInsets();
            int bottom = Math.round(shown.bottom + (hidden.bottom - shown.bottom) * progress);
            control.setInsetsAndAlpha(Insets.of(shown.left, shown.top, shown.right, bottom), 1f, progress);
        }

        float closingProgress() {
            return onCommit == null ? 0f : (fraction - closeFrom) / (1f - closeFrom);
        }

        void close() {
            closeFrom = fraction;
            // Lay out the page at its final height once. The dock continues to
            // track the drawn inset, without a gap as the keyboard moves down.
            if (target != null) applyPadding(target);
            listener.imeStarted(false);
            listener.imeFrame(root.getPaddingBottom() - drawnBottom, 0f);
            animator = ValueAnimator.ofFloat(fraction, 1f);
            animator.setDuration(155);
            animator.setInterpolator(new PathInterpolator(.3f, 0f, .8f, 1f));
            animator.addUpdateListener(value -> draw((float) value.getAnimatedValue()));
            animator.addListener(new AnimatorListenerAdapter() {
                @Override public void onAnimationEnd(Animator value) { control.finish(false); }
            });
            animator.start();
        }

        @Override public void onFinished(WindowInsetsAnimationController controller) { complete(true); }

        @Override public void onCancelled(WindowInsetsAnimationController controller) { complete(false); }

        private void complete(boolean finished) {
            if (backMotion != this) return;
            Consumer<Boolean> commit = onCommit;
            release();
            // Handle focus only after control is released. The final dispatch can
            // still see the temporary hidden layout, even after finish(true).
            if (finished) seen = false;
            root.post(() -> {
                if (target == null) return;
                if (commit != null) commit.accept(finished);
                settleNow();
            });
        }

        private void release() {
            backMotion = null;
            if (animator != null) {
                animator.removeAllListeners();
                animator.removeAllUpdateListeners();
                animator.cancel();
                animator = null;
            }
        }
    }

    private void applyPadding(WindowInsets insets) {
        Insets bars = insets.getInsets(WindowInsets.Type.systemBars() | WindowInsets.Type.displayCutout());
        int bottom = addressOverlay ? bars.bottom
                : Math.max(bars.bottom, insets.getInsets(WindowInsets.Type.ime()).bottom);
        if (motion != null && !addressOverlay) {
            // Shrinking to the final inset early exposes the root between the page and the
            // moving dock. Keep the larger viewport until the keyboard reaches its destination.
            bottom = Math.max(bars.bottom, Math.min(bottom, root.getPaddingBottom()));
        }
        if (root.getPaddingLeft() != bars.left || root.getPaddingTop() != bars.top
                || root.getPaddingRight() != bars.right || root.getPaddingBottom() != bottom) {
            root.setPadding(bars.left, bars.top, bars.right, bottom);
        }
    }

    private static int bottom(WindowInsets insets) {
        return Math.max(insets.getInsets(WindowInsets.Type.systemBars() | WindowInsets.Type.displayCutout()).bottom,
                insets.getInsets(WindowInsets.Type.ime()).bottom);
    }
}
