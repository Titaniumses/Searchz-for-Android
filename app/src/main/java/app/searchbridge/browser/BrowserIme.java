package app.searchbridge.browser;

import android.annotation.TargetApi;
import android.graphics.Insets;
import android.os.Build;
import android.view.View;
import android.view.WindowInsets;
import android.view.WindowInsetsAnimation;

import java.util.List;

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
    private boolean addressOverlay;

    BrowserIme(View root, Listener listener) {
        this.root = root;
        this.listener = listener;
        root.setOnApplyWindowInsetsListener((view, insets) -> {
            target = insets;
            applyPadding(insets);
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
                if (animation == motion && target != null) {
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
                float fraction = distance == 0 ? motion.getInterpolatedFraction()
                        : (drawnBottom - startBottom) / (float) distance;
                // Move only the chrome during the inset animation. Address editing keeps the
                // viewport under the keyboard, while page fields resize to their destination.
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

    private void settleNow() {
        if (target == null || motion != null) return;
        drawnBottom = bottom(target);
        boolean visible = target.isVisible(WindowInsets.Type.ime());
        boolean dismissed = seen && !visible;
        seen = visible;
        if (dismissed) addressOverlay = false;
        applyPadding(target);
        listener.imeFrame(root.getPaddingBottom() - drawnBottom, 1f);
        listener.imeSettled(visible, dismissed);
    }

    void startAddressEditing() {
        addressOverlay = true;
        if (target == null) return;
        applyPadding(target);
        if (motion == null) listener.imeFrame(root.getPaddingBottom() - drawnBottom, 1f);
    }

    void stopAddressEditing() {
        if (motion == null && (target == null || !target.isVisible(WindowInsets.Type.ime()))) {
            addressOverlay = false;
        }
    }

    void detach() {
        root.removeCallbacks(settle);
        root.setOnApplyWindowInsetsListener(null);
        root.setWindowInsetsAnimationCallback(null);
        motion = null;
        target = null;
    }

    private void applyPadding(WindowInsets insets) {
        Insets bars = insets.getInsets(WindowInsets.Type.systemBars() | WindowInsets.Type.displayCutout());
        int bottom = addressOverlay ? bars.bottom
                : Math.max(bars.bottom, insets.getInsets(WindowInsets.Type.ime()).bottom);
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
