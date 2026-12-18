package app.searchbridge.browser;

import android.graphics.Bitmap;
import android.graphics.Rect;
import android.os.Handler;
import android.os.SystemClock;
import android.util.LruCache;
import android.view.PixelCopy;
import android.view.View;
import android.view.Window;

import java.util.function.BooleanSupplier;
import java.util.function.Consumer;

/** Small, process-local previews of regular tabs. All access happens on the UI thread. */
final class TabPreviews {
    private static final int WIDTH = 288;
    private static final int HEIGHT = 480;
    private static final int MOTION_WIDTH = 540;
    private static final int MOTION_HEIGHT = 960;
    private static final int LIMIT_BYTES = 2 * 1024 * 1024;
    private static final long MIN_RECAPTURE_MILLIS = 1_000;
    private int generation;
    private boolean copying;

    private record Preview(String url, Bitmap bitmap, long capturedAt, int scrollX, int scrollY,
                           int width, int height) { }

    private final LruCache<BrowserData.Tab, Preview> previews = new LruCache<>(LIMIT_BYTES) {
        @Override protected int sizeOf(BrowserData.Tab tab, Preview preview) {
            return preview.bitmap().getAllocationByteCount();
        }
    };

    void capture(Window window, BrowserData.Tab tab, View webView, Handler ui, BooleanSupplier stillCurrent) {
        capture(window, tab, webView, ui, stillCurrent, null);
    }

    boolean capture(Window window, BrowserData.Tab tab, View webView, Handler ui,
                    BooleanSupplier stillCurrent, Consumer<Bitmap> motionFrame) {
        if (copying || tab.privateTab || !webView.isShown()) return false;
        int sourceWidth = webView.getWidth();
        int sourceHeight = webView.getHeight();
        int scrollX = webView.getScrollX();
        int scrollY = webView.getScrollY();
        if (sourceWidth <= 0 || sourceHeight <= 0) return false;
        String url = tab.url;
        long now = SystemClock.elapsedRealtime();
        Preview previous = previews.get(tab);
        if (motionFrame == null && previous != null && previous.url().equals(url)
                && matches(previous, webView) && now - previous.capturedAt() < MIN_RECAPTURE_MILLIS) return false;

        int[] location = new int[2];
        webView.getLocationInWindow(location);
        Rect bounds = new Rect(location[0], location[1], location[0] + sourceWidth, location[1] + sourceHeight);
        float previewScale = Math.min((float) WIDTH / sourceWidth, (float) HEIGHT / sourceHeight);
        float captureScale = motionFrame == null ? previewScale
                : Math.min(1f, Math.min((float) MOTION_WIDTH / sourceWidth, (float) MOTION_HEIGHT / sourceHeight));
        int previewWidth = Math.max(1, Math.round(previewScale * sourceWidth));
        int previewHeight = Math.max(1, Math.round(previewScale * sourceHeight));
        Bitmap bitmap = Bitmap.createBitmap(Math.max(1, Math.round(captureScale * sourceWidth)),
                Math.max(1, Math.round(captureScale * sourceHeight)), Bitmap.Config.ARGB_8888);
        int capture = generation;
        copying = true;
        try {
            PixelCopy.request(window, bounds, bitmap, result -> {
                copying = false;
                webView.getLocationInWindow(location);
                int currentX = webView.getScrollX();
                int currentY = webView.getScrollY();
                if (result == PixelCopy.SUCCESS && generation == capture && url.equals(tab.url)
                        && location[0] == bounds.left && location[1] == bounds.top
                        && webView.getWidth() == sourceWidth && webView.getHeight() == sourceHeight
                        // The renderer can advance a fling while copying the last visible frame.
                        && (motionFrame != null || (currentX == scrollX && currentY == scrollY))
                        && stillCurrent.getAsBoolean()) {
                    Bitmap preview = motionFrame == null ? bitmap
                            : Bitmap.createScaledBitmap(bitmap, previewWidth, previewHeight, true);
                    previews.put(tab, new Preview(url, preview, now, scrollX, scrollY, sourceWidth, sourceHeight));
                    if (motionFrame != null) {
                        bitmap.prepareToDraw();
                        motionFrame.accept(bitmap);
                    }
                } else {
                    bitmap.recycle();
                    if (motionFrame != null) motionFrame.accept(null);
                }
            }, ui);
            return true;
        } catch (IllegalArgumentException | IllegalStateException unavailable) {
            copying = false;
            bitmap.recycle();
            return false;
        }
    }

    Bitmap forViewport(BrowserData.Tab tab, View webView) {
        if (tab.privateTab || webView == null) return null;
        Preview preview = previews.get(tab);
        return preview != null && preview.url().equals(tab.url) && matches(preview, webView)
                ? preview.bitmap() : null;
    }

    private static boolean matches(Preview preview, View webView) {
        return preview.scrollX() == webView.getScrollX() && preview.scrollY() == webView.getScrollY()
                && preview.width() == webView.getWidth() && preview.height() == webView.getHeight();
    }

    void cancelCapture() {
        generation++;
    }

    Bitmap get(BrowserData.Tab tab) {
        if (tab == null || tab.privateTab) return null;
        Preview preview = previews.get(tab);
        if (preview == null) return null;
        if (preview.url().equals(tab.url)) return preview.bitmap();
        previews.remove(tab);
        return null;
    }

    void remove(BrowserData.Tab tab) {
        if (tab != null) previews.remove(tab);
    }

    void clear() {
        cancelCapture();
        previews.evictAll();
    }
}
