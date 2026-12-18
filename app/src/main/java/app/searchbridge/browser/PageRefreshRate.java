package app.searchbridge.browser;

import android.app.Activity;
import android.os.Build;
import android.view.Display;
import android.view.Window;
import android.view.WindowManager;

import java.util.ArrayList;
import java.util.List;

/** A window refresh-rate preference while a web page is visible. */
enum PageRefreshRate {
    SYSTEM(0, R.string.settings_refresh_rate_system),
    HZ_60(60, R.string.settings_refresh_rate_60),
    HZ_120(120, R.string.settings_refresh_rate_120);

    private static final float RATE_TOLERANCE = 0.5f;
    private final int hertz;
    final int label;

    PageRefreshRate(int hertz, int label) {
        this.hertz = hertz;
        this.label = label;
    }

    static List<PageRefreshRate> available(Activity activity) {
        List<PageRefreshRate> options = new ArrayList<>(3);
        options.add(SYSTEM);
        Display display = display(activity);
        if (display == null) return options;

        Display.Mode current = display.getMode();
        boolean has60 = false;
        boolean has120 = false;
        boolean hasAnotherRate = false;
        for (Display.Mode mode : display.getSupportedModes()) {
            if (!sameResolution(current, mode)) continue;
            float rate = mode.getRefreshRate();
            has60 |= close(rate, HZ_60.hertz);
            has120 |= close(rate, HZ_120.hertz);
            hasAnotherRate |= !close(rate, current.getRefreshRate());
        }
        if (hasAnotherRate) {
            if (has60) options.add(HZ_60);
            if (has120) options.add(HZ_120);
        }
        return options;
    }

    void apply(Activity activity, boolean showingPage) {
        Window window = activity.getWindow();
        WindowManager.LayoutParams attributes = window.getAttributes();
        int requested = showingPage ? hertz : 0;
        if (close(attributes.preferredRefreshRate, requested)) return;

        float supported = requested == 0 ? 0f : supportedRate(display(activity), requested);
        if (close(attributes.preferredRefreshRate, supported)) return;
        attributes.preferredRefreshRate = supported;
        window.setAttributes(attributes);
    }

    private static float supportedRate(Display display, int hertz) {
        if (display == null) return 0f;
        Display.Mode current = display.getMode();
        for (Display.Mode mode : display.getSupportedModes()) {
            if (sameResolution(current, mode) && close(mode.getRefreshRate(), hertz)) return mode.getRefreshRate();
        }
        return 0f;
    }

    private static boolean sameResolution(Display.Mode first, Display.Mode second) {
        return first.getPhysicalWidth() == second.getPhysicalWidth()
                && first.getPhysicalHeight() == second.getPhysicalHeight();
    }

    private static boolean close(float first, float second) {
        return Math.abs(first - second) < RATE_TOLERANCE;
    }

    @SuppressWarnings("deprecation")
    private static Display display(Activity activity) {
        return Build.VERSION.SDK_INT >= Build.VERSION_CODES.R
                ? activity.getDisplay() : activity.getWindowManager().getDefaultDisplay();
    }
}
