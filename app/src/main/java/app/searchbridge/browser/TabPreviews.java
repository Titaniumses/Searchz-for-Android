package app.searchbridge.browser;

import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Color;
import android.os.SystemClock;
import android.util.LruCache;
import android.view.View;

/** Small, process-local previews of regular tabs. All access happens on the UI thread. */
final class TabPreviews {
    private static final int WIDTH = 248;
    private static final int HEIGHT = 266;
    private static final int LIMIT_BYTES = 2 * 1024 * 1024;
    private static final long MIN_EAGER_RECAPTURE_MILLIS = 400;
    private static final long MIN_RECAPTURE_MILLIS = 500;

    private record Preview(String url, Bitmap bitmap, long capturedAt) { }

    private final LruCache<BrowserData.Tab, Preview> previews = new LruCache<>(LIMIT_BYTES) {
        @Override protected int sizeOf(BrowserData.Tab tab, Preview preview) {
            return preview.bitmap().getAllocationByteCount();
        }
    };

    /** Call while the tab's own WebView is attached, visible and showing its committed URL. */
    void capture(BrowserData.Tab tab, View webView, boolean refreshNow) {
        if (tab == null || tab.privateTab || !BrowserData.isPage(tab.url) || webView == null
                || !webView.isAttachedToWindow() || !webView.isShown()
                || webView.getWidth() <= 0 || webView.getHeight() <= 0) return;

        String url = tab.url;
        long now = SystemClock.elapsedRealtime();
        Preview previous = previews.get(tab);
        long interval = refreshNow ? MIN_EAGER_RECAPTURE_MILLIS : MIN_RECAPTURE_MILLIS;
        // Quickly reopening the grid can reuse the same page image without redrawing the WebView.
        if (previous != null && previous.url().equals(url) && now - previous.capturedAt() < interval) return;

        // The thumbnail is painted over white, so it does not need an alpha channel.
        Bitmap bitmap = Bitmap.createBitmap(WIDTH, HEIGHT, Bitmap.Config.RGB_565);
        Canvas canvas = new Canvas(bitmap);
        canvas.drawColor(Color.WHITE);
        float scale = Math.max((float) WIDTH / webView.getWidth(), (float) HEIGHT / webView.getHeight());
        canvas.translate((WIDTH - scale * webView.getWidth()) / 2f, 0f);
        canvas.scale(scale, scale);
        try {
            webView.draw(canvas);
        } catch (RuntimeException unsupportedDrawing) {
            // Some pages have hardware-only layers. Keep the existing preview or its placeholder.
            bitmap.recycle();
            return;
        }
        previews.put(tab, new Preview(url, bitmap, now));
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
        previews.evictAll();
    }
}
