package app.searchbridge.browser;

import android.Manifest;
import android.app.Activity;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.content.res.ColorStateList;
import android.graphics.Color;
import android.graphics.Insets;
import android.graphics.Rect;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.graphics.drawable.RippleDrawable;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.provider.Settings;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.view.WindowInsets;
import android.view.WindowInsetsController;
import android.view.WindowManager;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.TextView;

import com.google.zxing.BarcodeFormat;
import com.journeyapps.barcodescanner.BarcodeResult;
import com.journeyapps.barcodescanner.BarcodeView;
import com.journeyapps.barcodescanner.CameraPreview;
import com.journeyapps.barcodescanner.DefaultDecoderFactory;

import java.util.Collections;

/** A portrait-first, on-device QR scanner for Mac Handoff pairing. */
public final class HandoffScannerActivity extends Activity {
    static final String EXTRA_QR_CONTENTS = "app.searchbridge.browser.HANDOFF_QR_CONTENTS";
    static final String EXTRA_DARK = "app.searchbridge.browser.HANDOFF_SCANNER_DARK";
    private static final String ASKED_FOR_CAMERA = "asked_for_camera";
    private static final int CAMERA_PERMISSION = 1;
    private static final int MATCH = ViewGroup.LayoutParams.MATCH_PARENT;
    private static final int WRAP = ViewGroup.LayoutParams.WRAP_CONTENT;

    private AppSettings.Chrome colors;
    private int accent;
    private BarcodeView preview;
    private HandoffViewfinder viewfinder;
    private TextView status;
    private TextView cameraAction;
    private boolean hasCamera;
    private boolean askedForCamera;
    private boolean resumed;
    private boolean scanning;

    @Override protected void onCreate(Bundle state) {
        AppSettings settings = new AppSettings(this);
        boolean dark = getIntent().getBooleanExtra(EXTRA_DARK, settings.isDark(getResources().getConfiguration()));
        setTheme(dark ? android.R.style.Theme_Material_NoActionBar : android.R.style.Theme_Material_Light_NoActionBar);
        super.onCreate(state);
        colors = settings.chrome(dark);
        accent = settings.accentColor(dark);
        hasCamera = getPackageManager().hasSystemFeature(PackageManager.FEATURE_CAMERA_ANY);
        askedForCamera = state != null && state.getBoolean(ASKED_FOR_CAMERA);
        getWindow().addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
        FrameLayout root = createLayout();
        setContentView(root);
        applySystemBars(root, dark);
    }

    private FrameLayout createLayout() {
        FrameLayout root = new FrameLayout(this);
        root.setBackgroundColor(colors.paper());

        LinearLayout content = new LinearLayout(this) {
            @Override protected void onMeasure(int width, int height) {
                super.onMeasure(MeasureSpec.makeMeasureSpec(Math.min(dp(540), MeasureSpec.getSize(width)),
                        MeasureSpec.EXACTLY), height);
            }
        };
        content.setOrientation(LinearLayout.VERTICAL);
        content.setPaddingRelative(dp(18), dp(12), dp(18), dp(16));
        root.addView(content, new FrameLayout.LayoutParams(MATCH, MATCH, Gravity.CENTER));

        LinearLayout header = new LinearLayout(this);
        header.setGravity(Gravity.CENTER_VERTICAL);
        LinearLayout titleGroup = new LinearLayout(this);
        titleGroup.setOrientation(LinearLayout.VERTICAL);
        TextView title = label(R.string.handoff_scan_title, 25, colors.ink());
        title.setTypeface(Typeface.create("serif", Typeface.NORMAL));
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) title.setAccessibilityHeading(true);
        titleGroup.addView(title);
        titleGroup.addView(label(R.string.handoff_title, 13, colors.muted()));
        header.addView(titleGroup, new LinearLayout.LayoutParams(0, WRAP, 1));
        Glyph close = new Glyph(this, "close", accent);
        close.setContentDescription(getString(R.string.cancel));
        close.setTooltipText(getString(R.string.cancel));
        close.setFocusable(true);
        close.setBackground(clickable(colors.surface(), 15));
        close.setOnClickListener(v -> finish());
        MotionUi.press(close);
        LinearLayout.LayoutParams closeSize = new LinearLayout.LayoutParams(dp(48), dp(48));
        closeSize.setMarginStart(dp(8));
        header.addView(close, closeSize);
        content.addView(header, new LinearLayout.LayoutParams(MATCH, WRAP));

        FrameLayout cameraPanel = new FrameLayout(this);
        cameraPanel.setBackground(rounded(0xff141b19, 20));
        cameraPanel.setClipToOutline(true);
        preview = createPreview();
        cameraPanel.addView(preview, new FrameLayout.LayoutParams(MATCH, MATCH));
        viewfinder = new HandoffViewfinder(this, preview, accent);
        cameraPanel.addView(viewfinder, new FrameLayout.LayoutParams(MATCH, MATCH));
        LinearLayout.LayoutParams panelSize = new LinearLayout.LayoutParams(MATCH, 0, 1);
        panelSize.topMargin = dp(14);
        panelSize.bottomMargin = dp(12);
        content.addView(cameraPanel, panelSize);

        LinearLayout statusPanel = new LinearLayout(this);
        statusPanel.setOrientation(LinearLayout.VERTICAL);
        statusPanel.setPaddingRelative(dp(14), dp(12), dp(14), dp(12));
        statusPanel.setBackground(rounded(colors.surface(), 17));
        status = label(R.string.handoff_scan_starting, 15, colors.ink());
        status.setAccessibilityLiveRegion(View.ACCESSIBILITY_LIVE_REGION_POLITE);
        statusPanel.addView(status, new LinearLayout.LayoutParams(MATCH, WRAP));
        cameraAction = label(R.string.handoff_scan_allow_camera, 15, accent);
        cameraAction.setGravity(Gravity.CENTER);
        cameraAction.setMinHeight(dp(48));
        cameraAction.setFocusable(true);
        cameraAction.setBackground(clickable(colors.field(), 13));
        cameraAction.setVisibility(View.GONE);
        MotionUi.press(cameraAction);
        LinearLayout.LayoutParams actionSize = new LinearLayout.LayoutParams(MATCH, WRAP);
        actionSize.topMargin = dp(8);
        statusPanel.addView(cameraAction, actionSize);
        content.addView(statusPanel, new LinearLayout.LayoutParams(MATCH, WRAP));
        return root;
    }

    private BarcodeView createPreview() {
        BarcodeView camera = new BarcodeView(this) {
            @Override protected Rect calculateFramingRect(Rect container, Rect surface) {
                Rect frame = super.calculateFramingRect(container, surface);
                int side = Math.min(dp(300), Math.min(frame.width(), frame.height()));
                int left = frame.centerX() - side / 2;
                int top = frame.centerY() - side / 2;
                frame.set(left, top, left + side, top + side);
                return frame;
            }
        };
        camera.setUseTextureView(true);
        camera.setBackgroundColor(Color.TRANSPARENT);
        camera.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO_HIDE_DESCENDANTS);
        camera.setDecoderFactory(new DefaultDecoderFactory(Collections.singletonList(BarcodeFormat.QR_CODE)));
        camera.addStateListener(new CameraPreview.StateListener() {
            @Override public void previewSized() { viewfinder.invalidate(); }
            @Override public void previewStopped() { viewfinder.invalidate(); }
            @Override public void cameraClosed() { }

            @Override public void previewStarted() {
                if (scanning) setStatus(R.string.handoff_scan_prompt, 0, null);
            }

            @Override public void cameraError(Exception error) {
                scanning = false;
                if (resumed && !isFinishing()) {
                    setStatus(R.string.handoff_scan_camera_error, R.string.handoff_scan_retry, HandoffScannerActivity.this::startCamera);
                }
            }
        });
        return camera;
    }

    @SuppressWarnings("deprecation")
    private void applySystemBars(View root, boolean dark) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            getWindow().setDecorFitsSystemWindows(false);
            getWindow().setStatusBarColor(Color.TRANSPARENT);
            getWindow().setNavigationBarColor(Color.TRANSPARENT);
            getWindow().setStatusBarContrastEnforced(false);
            getWindow().setNavigationBarContrastEnforced(false);
            root.setOnApplyWindowInsetsListener((view, insets) -> {
                Insets edges = insets.getInsets(WindowInsets.Type.systemBars() | WindowInsets.Type.displayCutout());
                view.setPadding(edges.left, edges.top, edges.right, edges.bottom);
                return insets;
            });
            root.requestApplyInsets();
            WindowInsetsController controller = getWindow().getInsetsController();
            if (controller != null) {
                int lightBars = WindowInsetsController.APPEARANCE_LIGHT_STATUS_BARS
                        | WindowInsetsController.APPEARANCE_LIGHT_NAVIGATION_BARS;
                controller.setSystemBarsAppearance(dark ? 0 : lightBars, lightBars);
            }
        } else {
            getWindow().setStatusBarColor(colors.paper());
            getWindow().setNavigationBarColor(colors.paper());
            int lightBars = View.SYSTEM_UI_FLAG_LIGHT_STATUS_BAR | View.SYSTEM_UI_FLAG_LIGHT_NAVIGATION_BAR;
            getWindow().getDecorView().setSystemUiVisibility(dark ? 0 : lightBars);
        }
    }

    @Override protected void onResume() {
        super.onResume();
        resumed = true;
        if (!hasCamera) {
            setStatus(R.string.handoff_scan_camera_unavailable, 0, null);
        } else if (hasCameraPermission()) {
            startCamera();
        } else {
            showPermissionStatus();
            if (!askedForCamera) requestCamera();
        }
    }

    @Override protected void onPause() {
        resumed = false;
        stopCamera();
        super.onPause();
    }

    @Override protected void onSaveInstanceState(Bundle state) {
        super.onSaveInstanceState(state);
        state.putBoolean(ASKED_FOR_CAMERA, askedForCamera);
    }

    @Override public void onRequestPermissionsResult(int requestCode, String[] permissions, int[] results) {
        super.onRequestPermissionsResult(requestCode, permissions, results);
        if (requestCode != CAMERA_PERMISSION) return;
        if (hasCameraPermission()) startCamera();
        else showPermissionStatus();
    }

    private boolean hasCameraPermission() {
        return checkSelfPermission(Manifest.permission.CAMERA) == PackageManager.PERMISSION_GRANTED;
    }

    private void showPermissionStatus() {
        setStatus(R.string.handoff_scan_camera_permission, R.string.handoff_scan_allow_camera, this::requestCamera);
    }

    private void requestCamera() {
        if (hasCameraPermission()) {
            startCamera();
            return;
        }
        if (askedForCamera && !shouldShowRequestPermissionRationale(Manifest.permission.CAMERA)) {
            startActivity(new Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.fromParts("package", getPackageName(), null)));
            return;
        }
        askedForCamera = true;
        requestPermissions(new String[]{Manifest.permission.CAMERA}, CAMERA_PERMISSION);
    }

    private void startCamera() {
        if (!resumed || isFinishing() || scanning || !hasCameraPermission()) return;
        scanning = true;
        setStatus(R.string.handoff_scan_starting, 0, null);
        preview.decodeContinuous(this::handleCode);
        preview.resume();
    }

    private void stopCamera() {
        if (!scanning) return;
        scanning = false;
        preview.stopDecoding();
        preview.pause();
    }

    private void handleCode(BarcodeResult result) {
        if (!scanning || !resumed || isFinishing()) return;
        String text = result.getText();
        if (MacHandoff.parseCode(text) == null) {
            if (!status.getText().equals(getText(R.string.handoff_scan_invalid_qr))) {
                setStatus(R.string.handoff_scan_invalid_qr, 0, null);
            }
            return;
        }
        stopCamera();
        setResult(RESULT_OK, new Intent().putExtra(EXTRA_QR_CONTENTS, text));
        finish();
    }

    private void setStatus(int text, int action, Runnable listener) {
        status.setText(text);
        cameraAction.setVisibility(action == 0 ? View.GONE : View.VISIBLE);
        if (action != 0) cameraAction.setText(action);
        cameraAction.setOnClickListener(listener == null ? null : v -> listener.run());
    }

    private TextView label(int text, int size, int color) {
        TextView label = new TextView(this);
        label.setText(text);
        label.setTextSize(size);
        label.setTextColor(color);
        return label;
    }

    private GradientDrawable rounded(int color, int radius) {
        GradientDrawable shape = new GradientDrawable();
        shape.setColor(color);
        shape.setCornerRadius(dp(radius));
        return shape;
    }

    private RippleDrawable clickable(int background, int radius) {
        return new RippleDrawable(ColorStateList.valueOf(0x28000000 | (accent & 0x00ffffff)),
                rounded(background, radius), rounded(Color.WHITE, radius));
    }

    private int dp(int value) {
        return Math.round(value * getResources().getDisplayMetrics().density);
    }
}
