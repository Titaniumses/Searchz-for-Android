package app.searchbridge.browser;

import android.graphics.Rect;
import android.view.View;
import android.view.ViewGroup;
import android.widget.FrameLayout;

/** Moves the live toolbar over the grid while its layout slot stays in the destination state. */
final class TabDockMotion {
    private final ViewGroup host;
    private final FrameLayout slot;
    private final View dock;
    private final boolean atTop, entering;
    private final float startReveal;
    private final Rect clip = new Rect();
    private float reveal;
    private int anchorInset, height, width, clipped = -1;
    private int dockAccessibility;
    private FrameLayout.LayoutParams dockParams;

    TabDockMotion(ViewGroup host, FrameLayout slot, View dock, boolean atTop, boolean entering,
                  float startReveal) {
        this.host = host;
        this.slot = slot;
        this.dock = dock;
        this.atTop = atTop;
        this.entering = entering;
        this.startReveal = startReveal;
        reveal = startReveal;
    }

    float reveal() {
        return reveal;
    }

    boolean attach(int imeOffset) {
        width = dock.getWidth();
        height = dock.getHeight();
        if (!slot.isShown() || width <= 0 || height <= 0 || dock.getParent() != slot) return false;
        anchorInset = atTop ? host.getPaddingTop() : host.getPaddingBottom();
        dockParams = (FrameLayout.LayoutParams) dock.getLayoutParams();
        dockAccessibility = dock.getImportantForAccessibility();
        dock.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO_HIDE_DESCENDANTS);
        if (entering) slot.setMinimumHeight(height);
        slot.setTranslationY(0f);
        host.getOverlay().add(dock);
        applyOffset(imeOffset);
        return true;
    }

    void frame(float cardProgress, int imeOffset) {
        float progress = entering ? phase(cardProgress, .38f, .62f) : phase(cardProgress, .08f, .82f);
        reveal = startReveal + ((entering ? 1f : 0f) - startReveal) * progress;
        applyOffset(imeOffset);
    }

    void applyOffset(int imeOffset) {
        if (dockParams == null) {
            slot.setTranslationY(imeOffset);
            return;
        }
        int hidden = Math.round(height * (1f - reveal));
        if (clipped != hidden) {
            clipped = hidden;
            clip.set(0, atTop ? hidden : 0, width, atTop ? height : height - hidden);
            dock.setClipBounds(clip);
        }
        int insetDelta = atTop ? host.getPaddingTop() - anchorInset : anchorInset - host.getPaddingBottom();
        dock.setTranslationY(imeOffset + insetDelta + (atTop ? -hidden : hidden));
        if (atTop) host.invalidate(0, 0, host.getWidth(), host.getPaddingTop());
    }

    void finish(int imeOffset) {
        if (dockParams != null) {
            host.getOverlay().remove(dock);
            dock.setClipBounds(null);
            dock.setTranslationY(0f);
            dock.setImportantForAccessibility(dockAccessibility);
            slot.addView(dock, dockParams);
            if (entering) slot.setMinimumHeight(0);
            dockParams = null;
        }
        slot.setTranslationY(imeOffset);
        host.invalidate();
    }

    private static float phase(float value, float start, float length) {
        return Math.max(0f, Math.min(1f, (value - start) / length));
    }
}
