package app.searchbridge.browser;

import android.app.Activity;
import android.content.Intent;
import android.graphics.Color;
import android.graphics.drawable.ColorDrawable;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.window.OnBackInvokedDispatcher;

/** First-run setup stays outside the browser so it cannot load pages before the user chooses. */
public final class OnboardingActivity extends Activity {
    private static final String DRAFT = "first_run_draft";
    private OnboardingView wizard;

    @Override protected void onCreate(Bundle state) {
        setTheme(android.R.style.Theme_Material_NoActionBar);
        super.onCreate(state);
        getWindow().setBackgroundDrawable(new ColorDrawable(AppSettings.chrome(AppSettings.Look.DARK, true).paper()));
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            getWindow().setDecorFitsSystemWindows(false);
            getWindow().setStatusBarColor(Color.TRANSPARENT);
            getWindow().setNavigationBarColor(Color.TRANSPARENT);
            getWindow().setStatusBarContrastEnforced(false);
            getWindow().setNavigationBarContrastEnforced(false);
        }
        wizard = new OnboardingView(this, state == null ? null : state.getBundle(DRAFT), this::finishSetup);
        setContentView(wizard);
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            getOnBackInvokedDispatcher().registerOnBackInvokedCallback(
                    OnBackInvokedDispatcher.PRIORITY_DEFAULT, this::goBack);
        }
    }

    @Override protected void onNewIntent(Intent intent) {
        super.onNewIntent(intent);
        if (intent.getData() != null) setIntent(intent);
    }

    @Override protected void onResume() {
        super.onResume();
        StartingScreen.rememberDefault(this);
    }

    @Override protected void onSaveInstanceState(Bundle state) {
        super.onSaveInstanceState(state);
        state.putBundle(DRAFT, wizard.state());
    }

    @android.annotation.SuppressLint("GestureBackNavigation")
    @SuppressWarnings("deprecation")
    @Override public void onBackPressed() {
        goBack();
    }

    private void goBack() {
        if (!wizard.goBack()) finish();
    }

    private void finishSetup(OnboardingView.Choices choices, boolean setUpHandoff) {
        if (isFinishing()) return;
        AppSettings settings = new AppSettings(this);
        settings.recordHistory = choices.recordHistory();
        settings.blockThirdPartyCookies = choices.blockThirdPartyCookies();
        settings.newTabsPrivate = choices.newTabsPrivate();
        settings.darkPages = choices.darkPages();
        settings.toolbarAtTop = choices.toolbarAtTop();
        settings.pageRefreshRate = choices.pageRefreshRate();
        settings.setAppearanceMode(choices.dark());
        settings.selectLook(choices.look());
        settings.accent = choices.accent();
        BrowserData.setInitialEngine(this, choices.searchEngine());
        PageEngine.setInitialPrivacy(this, choices.blockAds(), choices.removeClickTrackers(), choices.preferHttps());
        settings.finishFirstRun();
        StartingScreen.remember(this, settings);

        Intent browser = new Intent(this, MainActivity.class);
        Uri pending = getIntent().getData();
        if (pending != null) browser.setAction(Intent.ACTION_VIEW).setData(pending);
        if (setUpHandoff) browser.putExtra(MainActivity.EXTRA_OPEN_HANDOFF, true);
        startActivity(browser);
        finish();
    }
}
