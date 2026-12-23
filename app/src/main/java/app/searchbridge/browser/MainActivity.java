package app.searchbridge.browser;

import android.animation.Animator;
import android.animation.AnimatorListenerAdapter;
import android.animation.ValueAnimator;
import android.app.Activity;
import android.app.DownloadManager;
import android.content.ActivityNotFoundException;
import android.content.ClipData;
import android.content.ClipDescription;
import android.content.ClipboardManager;
import android.content.Intent;
import android.content.res.ColorStateList;
import android.content.res.Configuration;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Paint;
import android.graphics.Rect;
import android.graphics.RectF;
import android.graphics.Typeface;
import android.graphics.drawable.ColorDrawable;
import android.graphics.drawable.Drawable;
import android.graphics.drawable.GradientDrawable;
import android.graphics.drawable.RippleDrawable;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.os.Environment;
import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;
import android.text.Editable;
import android.text.InputType;
import android.text.TextUtils;
import android.text.TextWatcher;
import android.view.Gravity;
import android.view.KeyEvent;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewConfiguration;
import android.view.WindowInsets;
import android.view.WindowManager;
import android.view.animation.PathInterpolator;
import android.view.inputmethod.EditorInfo;
import android.view.inputmethod.InputMethodManager;
import android.webkit.URLUtil;
import android.widget.EditText;
import android.widget.BaseAdapter;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.ListView;
import android.widget.ScrollView;
import android.widget.Space;
import android.widget.TextView;
import android.widget.Toast;

import androidx.core.view.OneShotPreDrawListener;
import androidx.core.view.ViewCompat;

import java.util.List;
import java.util.Map;

public final class MainActivity extends Activity implements PageEngine.Listener, BrowserIme.Listener {
    static final String EXTRA_OPEN_HANDOFF = "app.searchbridge.browser.OPEN_HANDOFF";
    private static final int SCAN_HANDOFF_REQUEST = 41;
    private static final int MATCH = LinearLayout.LayoutParams.MATCH_PARENT;
    private static final int WRAP = LinearLayout.LayoutParams.WRAP_CONTENT;
    private static final long HANDOFF_POLL_MILLIS = 18000;
    private static final long IME_START_TIMEOUT = 420;
    private static final PathInterpolator GROUP_SLIDE = new PathInterpolator(.25f, .10f, .22f, 1f);
    private static final PathInterpolator SEARCH_MOTION = new PathInterpolator(.2f, .8f, .2f, 1f);
    private enum Panel { PAGE, TABS, BOOKMARKS, HISTORY, SETTINGS }
    private enum Backdrop { HOME, PRIVATE_HOME, PAGE, PANEL }

    private record Retained(BrowserData data, PrivateProfiles privateProfiles,
                            Map<BrowserData.Tab, Bundle> tabStates, MacHandoff.Result pendingHandoff,
                            long pendingUntil, boolean automaticHandoff, String ignoredMacPage) { }

    private record NewTabOrigin(View control, RectF bounds) { }
    private record GridFrame(BrowserData.Tab tab, Bitmap bitmap) { }

    private BrowserData data;
    private AppSettings settings;
    private HomeTheme homeTheme;
    private MacHandoff handoff;
    private MacHandoff.Pair scanCandidate;
    private MacHandoff.Result handoffPage;
    private long handoffExpiresAt;
    private boolean automaticHandoff;
    private String ignoredMacPage;
    private long automaticProbeAfter;
    private PageEngine pages;
    private BrowserData.Tab shownTab;
    private boolean dark;
    private int paper, surface, field, line, ink, muted, accent, tint, ripple;
    private final ColorDrawable windowBackdrop = new ColorDrawable();
    private LinearLayout shell;
    private FrameLayout stage, landing, web, sheet, suggestions, dockControls, progressTrack;
    private FrameLayout dockSlot, locationSlot;
    private ScrollView suggestionScroll;
    private LinearLayout suggestionList;
    private List<BrowserData.Entry> shownSuggestions = java.util.Collections.emptyList();
    private View progressBar, landingWordmark, panelAnchor, locationField;
    private LinearLayout dock, normalDock, editDock;
    private TextView locationTitle, landingTitle, landingDetail;
    private Glyph newTabButton, tabsButton, menuButton, cancelSearchButton, addressIcon;
    private HomeSearchMark landingIcon;
    private EditText address;
    private ValueAnimator searchMotion, pagePlusMotion;
    private float searchExpansion, pagePlusAmount;
    private boolean pageHasPlus;
    private final Rect searchClip = new Rect();
    private boolean editing, privateTabList;
    private boolean imeSearchMotion, imeExpandingSearch;
    private int imeDockOffset;
    private float imeSearchStart;
    private final Runnable searchFallback = () -> startSearchMotion(editing);
    private HintBubble homeSearchHint;
    private boolean homeSearchHintScheduled;
    private HomeIconMotion homeIconMotion;
    private View departingPanel;
    private boolean departingPrivateGrid;
    private View tabFade;
    private ValueAnimator tabFadeMotion;
    private OneShotPreDrawListener pendingTabMorph;
    private OneShotPreDrawListener pendingTabDock;
    private TabMorph tabMorph;
    private BrowserData.Tab morphTouchTab;
    private boolean trackingMorphTouch;
    private float morphDownX, morphDownY;
    private GridFrame gridEntryFrame;
    private boolean holdGridSource;
    private TabDockMotion tabDockMotion;
    private BrowserData.Tab morphingTab;
    private boolean resumed;
    private View handoffOffer;
    private TextView handoffOfferTitle;
    private long handoffRetry = HANDOFF_POLL_MILLIS;
    private BrowserBack browserBack;
    private BrowserIme browserIme;
    private EditText findField;
    private EditText pendingKeyboard;
    private Backdrop shownBackdrop;
    private boolean backdropBlank, backdropPrivate, backdropTopDock;
    private TabGridView tabGrid, otherTabGrid;
    private FrameLayout tabGridHost;
    private float privateGridPosition;
    private TextView regularGroupButton, privateGroupButton;
    private View tabGroupPill;
    private Glyph tabGridPlus;
    private ValueAnimator tabGroupMotion;
    private long lastPrivateSegmentTap;
    private HintBubble privateTabShortcutHint;
    private final Runnable expirePrivateTabShortcutHint = this::dismissPrivateTabShortcutHint;
    private ScrollView settingsScroll;
    private final TabPreviews tabPreviews = new TabPreviews();
    private final Runnable idleTabPreview = this::captureTabPreview;
    private Runnable pendingGridCapture;
    private Boolean styledPrivate, secureRecents;
    private boolean releaseRecentsQueued;
    private final Handler uiHandler = new Handler(Looper.getMainLooper());
    private final Runnable saveBrowserState = () -> data.save();
    private final Runnable clearHistoryIfDue = this::scheduleHistoryAutoClear;
    private final Runnable pollHandoff = () -> receiveFromMac(false);
    private final Runnable expireHandoff = () -> {
        clearHandoffPage();
        scheduleHandoffPoll(1000);
    };
    private Panel panel = Panel.PAGE;
    private SettingsView.Category category = SettingsView.Category.HOME;
    private SettingsView.Category drawnCategory = SettingsView.Category.HOME;
    private boolean drawnPrivateGroup;

    @Override public void onCreate(Bundle state) {
        settings = new AppSettings(this);
        boolean firstRun = settings.needsFirstRun(this);
        dark = settings.isDark(getResources().getConfiguration());
        if (!firstRun) {
            setTheme(dark ? android.R.style.Theme_Material_NoActionBar : android.R.style.Theme_Material_Light_NoActionBar);
        }
        super.onCreate(state);
        if (firstRun) {
            windowBackdrop.setColor(AppSettings.chrome(AppSettings.Look.DARK, true).paper());
            getWindow().setBackgroundDrawable(windowBackdrop);
            openFirstRun(getIntent());
            return;
        }
        colors();
        windowBackdrop.setColor(paper);
        getWindow().setBackgroundDrawable(windowBackdrop);
        boolean openHandoff = getIntent().getBooleanExtra(EXTRA_OPEN_HANDOFF, false);
        getIntent().removeExtra(EXTRA_OPEN_HANDOFF);
        homeTheme = new HomeTheme(this);
        handoff = new MacHandoff(getApplicationContext());
        Retained retained = (Retained) getLastNonConfigurationInstance();
        data = retained == null
                ? new BrowserData(getApplicationContext(), settings.restoreTabs) : retained.data();
        data.setRecordHistory(settings.recordHistory);
        if (retained != null) {
            ignoredMacPage = retained.ignoredMacPage();
            if (retained.pendingUntil() > android.os.SystemClock.elapsedRealtime()) {
                handoffPage = retained.pendingHandoff();
                handoffExpiresAt = retained.pendingUntil();
                automaticHandoff = retained.automaticHandoff();
            }
        }
        createLayout();
        pages = new PageEngine(this, web, this, retained == null ? null : retained.privateProfiles());
        if (retained != null) pages.restoreTabStates(retained.tabStates());
        applyPageSettings();
        if (state != null) {
            panel = Panel.valueOf(state.getString("panel", Panel.PAGE.name()));
            category = SettingsView.Category.valueOf(state.getString("category", SettingsView.Category.HOME.name()));
            privateTabList = state.getBoolean("privateTabList") && pages.privateAvailable();
        }
        if (state != null || !openIntent(getIntent())) showActive();
        if (panel != Panel.PAGE && panel != Panel.TABS) showPanel(panel);
        if (state != null) restoreSettingsScroll(state.getInt("settings_scroll"));
        if (state == null && openHandoff && category != SettingsView.Category.HANDOFF) {
            openSettings(SettingsView.Category.HANDOFF);
        }
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            browserBack = new BrowserBack(this, this::backSurface, browserIme, this::focusedBackInput, keyboardHidden -> {
                if (!handleBack(!keyboardHidden)) finish();
            });
            syncBack();
        }
    }

    private void openFirstRun(Intent incoming) {
        Intent setup = new Intent(this, OnboardingActivity.class)
                .addFlags(Intent.FLAG_ACTIVITY_CLEAR_TOP | Intent.FLAG_ACTIVITY_SINGLE_TOP);
        if (Intent.ACTION_VIEW.equals(incoming.getAction())) setup.setData(incoming.getData());
        startActivity(setup);
        finish();
    }

    @Override public Object onRetainNonConfigurationInstance() {
        if (pages == null) return null;
        return new Retained(data, pages.privateProfiles(), pages.retainTabStates(),
                handoffPage, handoffExpiresAt, automaticHandoff, ignoredMacPage);
    }

    @Override protected void onSaveInstanceState(Bundle state) {
        super.onSaveInstanceState(state);
        state.putString("panel", panel.name());
        state.putString("category", category.name());
        state.putBoolean("privateTabList", privateTabList);
        if (settingsScroll != null) state.putInt("settings_scroll", settingsScroll.getScrollY());
    }

    @Override public void onConfigurationChanged(Configuration configuration) {
        super.onConfigurationChanged(configuration);
        clearTabMorph();
        clearPanelDeparture();
        if (settingsScroll == null || (category != SettingsView.Category.APPEARANCE
                && category != SettingsView.Category.THEMES)) return;
        int offset = settingsScroll.getScrollY();
        showPanel(Panel.SETTINGS);
        restoreSettingsScroll(offset);
    }

    private void restoreSettingsScroll(int offset) {
        ScrollView scroll = settingsScroll;
        if (scroll != null && offset > 0) {
            OneShotPreDrawListener.add(scroll, () -> scroll.scrollTo(0, offset));
        }
    }

    private void colors() {
        AppSettings.Chrome colors = settings.chrome(dark);
        paper = colors.paper();
        surface = colors.surface();
        field = colors.field();
        line = colors.line();
        ink = colors.ink();
        muted = colors.muted();
        accent = settings.accentColor(dark);
        tint = settings.tintColor(dark);
        ripple = (dark ? 0x30000000 : 0x20000000) | (accent & 0x00FFFFFF);
    }

    private void createLayout() {
        LinearLayout root = new LinearLayout(this) {
            private final Paint insetPaint = new Paint();

            @Override protected void onDraw(Canvas canvas) {
                super.onDraw(canvas);
                if (settings.toolbarAtTop && tabDockMotion != null) {
                    insetPaint.setColor(data.active().privateTab ? privateSurface() : surface);
                    insetPaint.setAlpha(Math.round(tabDockMotion.reveal() * 255f));
                    canvas.drawRect(0, 0, getWidth(), getPaddingTop(), insetPaint);
                } else if (hasTopDock()) {
                    insetPaint.setColor(windowBackdrop.getColor());
                    // Cover the inset sides of the toolbar as well as the area above it.
                    canvas.drawRect(0, 0, getWidth(), dockSlot.getBottom(), insetPaint);
                }
            }
        };
        root.setOrientation(LinearLayout.VERTICAL);
        root.setClipToPadding(false);
        root.setWillNotDraw(false);
        shell = root;
        root.setBackgroundColor(surface);
        root.setFocusableInTouchMode(true);

        stage = new FrameLayout(this);
        stage.setBackgroundColor(paper);
        root.addView(stage, new LinearLayout.LayoutParams(MATCH, 0, 1));
        landing = new FrameLayout(this) {
            @Override protected void onLayout(boolean changed, int left, int top, int right, int bottom) {
                super.onLayout(changed, left, top, right, bottom);
                positionHomeSearchHint();
            }
        };
        landing.setBackgroundColor(paper);
        stage.addView(landing, new FrameLayout.LayoutParams(MATCH, MATCH));

        LinearLayout wordmark = vertical();
        landingWordmark = wordmark;
        wordmark.setGravity(Gravity.CENTER_HORIZONTAL);
        landingIcon = new HomeSearchMark(this, accent, tint);
        wordmark.addView(landingIcon, new LinearLayout.LayoutParams(dp(58), dp(58)));
        homeIconMotion = new HomeIconMotion(landingIcon);
        landingTitle = label(getString(R.string.app_name), 43, ink);
        landingTitle.setTypeface(Typeface.create("serif", Typeface.NORMAL));
        landingTitle.setLetterSpacing(-0.035f);
        landingTitle.setGravity(Gravity.CENTER);
        LinearLayout.LayoutParams titleParams = new LinearLayout.LayoutParams(WRAP, WRAP);
        titleParams.topMargin = dp(8);
        wordmark.addView(landingTitle, titleParams);
        landingDetail = label(getString(R.string.private_note), 14, muted);
        landingDetail.setGravity(Gravity.CENTER);
        landingDetail.setMaxWidth(dp(282));
        landingDetail.setPadding(dp(13), dp(6), dp(13), 0);
        landingDetail.setVisibility(View.GONE);
        wordmark.addView(landingDetail, new LinearLayout.LayoutParams(WRAP, WRAP));
        landing.addView(wordmark, new FrameLayout.LayoutParams(WRAP, WRAP, Gravity.CENTER));
        wordmark.setOnClickListener(v -> beginEditing());
        wordmark.setContentDescription(getString(R.string.address));
        MotionUi.press(wordmark);

        web = new FrameLayout(this) {
            @Override protected void onMeasure(int width, int height) {
                if (panel != Panel.PAGE && getMeasuredWidth() > 0 && getMeasuredHeight() > 0) {
                    // The hidden page keeps its viewport while the tab grid takes over the stage.
                    width = MeasureSpec.makeMeasureSpec(getMeasuredWidth(), MeasureSpec.EXACTLY);
                    height = MeasureSpec.makeMeasureSpec(getMeasuredHeight(), MeasureSpec.EXACTLY);
                }
                super.onMeasure(width, height);
            }
        };
        FrameLayout.LayoutParams webParams = new FrameLayout.LayoutParams(MATCH, MATCH);
        if (settings.pageCard) {
            webParams.setMargins(dp(8), dp(8), dp(8), dp(8));
            web.setBackground(round(surface, 17, line));
            web.setClipToOutline(true);
            web.setVisibility(View.INVISIBLE);
        }
        stage.addView(web, webParams);
        sheet = new FrameLayout(this);
        sheet.setBackgroundColor(paper);
        sheet.setClickable(true);
        stage.addView(sheet, new FrameLayout.LayoutParams(MATCH, MATCH));
        sheet.setVisibility(View.GONE);
        suggestions = new FrameLayout(this);
        stage.addView(suggestions, new FrameLayout.LayoutParams(MATCH, MATCH));
        suggestions.setVisibility(View.GONE);
        createHandoffOffer();

        dock = vertical();
        dock.setBackgroundColor(surface);
        dockSlot = new FrameLayout(this);
        dockSlot.addView(dock, new FrameLayout.LayoutParams(MATCH, WRAP));
        root.addView(dockSlot, settings.toolbarAtTop ? 0 : root.getChildCount(),
                new LinearLayout.LayoutParams(MATCH, WRAP));
        progressTrack = new FrameLayout(this);
        progressBar = new View(this);
        progressBar.setBackgroundColor(accent);
        progressBar.setPivotX(0);
        progressBar.setScaleX(0);
        progressTrack.addView(progressBar, new FrameLayout.LayoutParams(MATCH, dp(2)));
        dock.addView(progressTrack, new LinearLayout.LayoutParams(MATCH, dp(2)));

        dockControls = new FrameLayout(this);
        dock.addView(dockControls, new LinearLayout.LayoutParams(MATCH, WRAP));
        normalDock = horizontal();
        normalDock.setPadding(dp(6), dp(5), dp(5), dp(6));
        dockControls.addView(normalDock, new FrameLayout.LayoutParams(MATCH, WRAP));

        locationSlot = new FrameLayout(this);
        normalDock.addView(locationSlot, new LinearLayout.LayoutParams(0, dp(48), 1));

        newTabButton = button("plus", R.string.new_tab, accent, v -> {
            if (!editing) newTab(data.active().privateTab || settings.newTabsPrivate);
        });
        newTabButton.setVisibility(View.INVISIBLE);

        LinearLayout location = horizontal();
        locationField = location;
        location.setGravity(Gravity.CENTER_VERTICAL);
        location.setPadding(dp(9), 0, dp(13), 0);
        location.setBackground(clickable(field, 17));
        location.setFocusable(true);
        addressIcon = new Glyph(this, "search", muted);
        location.addView(addressIcon, new LinearLayout.LayoutParams(dp(28), dp(28)));
        locationTitle = label(getString(R.string.address), 14, muted);
        locationTitle.setEllipsize(TextUtils.TruncateAt.START);
        locationTitle.setSingleLine(true);
        locationTitle.setTypeface(Typeface.create("sans-serif-medium", Typeface.NORMAL));
        location.addView(locationTitle, new LinearLayout.LayoutParams(0, WRAP, 1));
        FrameLayout.LayoutParams locationParams = new FrameLayout.LayoutParams(MATCH, dp(46), Gravity.CENTER_VERTICAL);
        locationParams.setMarginStart(dp(2));
        locationParams.setMarginEnd(dp(5));
        locationSlot.addView(location, locationParams);
        locationSlot.addView(newTabButton, new FrameLayout.LayoutParams(dp(48), dp(48), Gravity.START));
        location.addOnLayoutChangeListener((view, left, top, right, bottom,
                                            oldLeft, oldTop, oldRight, oldBottom) -> drawPagePlus());
        location.setOnClickListener(v -> beginEditing());
        location.setOnLongClickListener(v -> {
            showMenu();
            return true;
        });
        installLocationGestures(location);

        normalDock.addView(new Space(this), new LinearLayout.LayoutParams(dp(48), dp(48)));
        tabsButton = button("tabs", R.string.tabs, accent, v -> {
            if (editing) submit(address.getText().toString());
            else toggleTabs();
        });
        tabsButton.setId(View.generateViewId());
        tabsButton.setOnLongClickListener(v -> {
            if (editing) return false;
            newTab(data.active().privateTab || settings.newTabsPrivate);
            return true;
        });
        menuButton = button("more", R.string.menu, muted, v -> showMenu());
        menuButton.setAccessibilityTraversalAfter(tabsButton.getId());
        normalDock.addView(menuButton, new LinearLayout.LayoutParams(dp(48), dp(48)));

        editDock = horizontal();
        editDock.setGravity(Gravity.CENTER_VERTICAL);
        editDock.setPadding(dp(10), dp(5), dp(5), dp(6));
        dockControls.addView(editDock, new FrameLayout.LayoutParams(MATCH, WRAP));
        address = new EditText(this) {
            @Override public boolean onKeyPreIme(int keyCode, KeyEvent event) {
                if (Build.VERSION.SDK_INT < Build.VERSION_CODES.R && editing && keyCode == KeyEvent.KEYCODE_BACK) {
                    if (event.getAction() == KeyEvent.ACTION_UP && !event.isCanceled()) stopEditing();
                    return true;
                }
                return super.onKeyPreIme(keyCode, event);
            }
        };
        address.setTextColor(ink);
        address.setHintTextColor(muted);
        address.setTextSize(15);
        address.setBackground(round(field, 17, 0));
        address.setPadding(dp(14), 0, dp(14), 0);
        address.setHint(R.string.address);
        address.setSingleLine(true);
        address.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_VARIATION_URI);
        address.setImeOptions(EditorInfo.IME_ACTION_GO | EditorInfo.IME_FLAG_NO_PERSONALIZED_LEARNING);
        address.setSelectAllOnFocus(true);
        address.setImportantForAutofill(View.IMPORTANT_FOR_AUTOFILL_NO);
        address.setLayoutDirection(View.LAYOUT_DIRECTION_LTR);
        address.setOnEditorActionListener((view, action, event) -> {
            if (action == EditorInfo.IME_ACTION_GO) {
                submit(address.getText().toString());
                return true;
            }
            return false;
        });
        address.addTextChangedListener(watch(this::updateSuggestions));
        address.addOnLayoutChangeListener((view, left, top, right, bottom,
                                           oldLeft, oldTop, oldRight, oldBottom) -> {
            if (searchExpansion > 0f && searchExpansion < 1f) drawSearchMotion(searchExpansion);
        });
        editDock.addView(address, new LinearLayout.LayoutParams(0, dp(48), 1));
        editDock.addView(new Space(this), new LinearLayout.LayoutParams(dp(48), dp(48)));
        cancelSearchButton = button("close", R.string.cancel, muted, v -> stopEditing());
        cancelSearchButton.setAccessibilityTraversalAfter(tabsButton.getId());
        editDock.addView(cancelSearchButton, new LinearLayout.LayoutParams(dp(48), dp(48)));
        FrameLayout.LayoutParams tabsParams = new FrameLayout.LayoutParams(dp(48), dp(48), Gravity.TOP | Gravity.END);
        tabsParams.topMargin = dp(5);
        tabsParams.setMarginEnd(dp(5) + dp(48));
        dockControls.addView(tabsButton, tabsParams);
        editDock.setVisibility(View.INVISIBLE);
        if (settings.toolbarAtTop) dock.bringChildToFront(progressTrack);

        setContentView(root);
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            getWindow().setDecorFitsSystemWindows(false);
            applyCutoutMode();
            getWindow().setStatusBarContrastEnforced(false);
            getWindow().setNavigationBarContrastEnforced(true);
            browserIme = new BrowserIme(root, this);
            getWindow().setStatusBarColor(Color.TRANSPARENT);
            getWindow().setNavigationBarColor(Color.TRANSPARENT);
            root.post(this::applySystemBarAppearance);
        } else {
            applySystemBarAppearance();
            getWindow().setStatusBarColor(surface);
            getWindow().setNavigationBarColor(surface);
        }
        root.requestApplyInsets();
        root.requestFocus();
    }

    private void updateToolbarPosition() {
        clearTabMorph();
        int index = settings.toolbarAtTop ? 0 : shell.getChildCount() - 1;
        if (shell.indexOfChild(dockSlot) != index) {
            shell.removeView(dockSlot);
            shell.addView(dockSlot, index);
        }
        dock.bringChildToFront(settings.toolbarAtTop ? progressTrack : dockControls);
        dockSlot.setTranslationY(currentImeDockOffset());
        finishPagePlus();
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) applyCutoutMode();
        updateBackdrop(false);
    }

    @android.annotation.TargetApi(Build.VERSION_CODES.R)
    private void applyCutoutMode() {
        int mode = settings.toolbarAtTop
                ? WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_SHORT_EDGES
                : WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_DEFAULT;
        WindowManager.LayoutParams layout = getWindow().getAttributes();
        if (layout.layoutInDisplayCutoutMode == mode) return;
        layout.layoutInDisplayCutoutMode = mode;
        getWindow().setAttributes(layout);
    }

    @SuppressWarnings("deprecation")
    private void applySystemBarAppearance() {
        View decor = getWindow().getDecorView();
        int flags = View.SYSTEM_UI_FLAG_LIGHT_STATUS_BAR | View.SYSTEM_UI_FLAG_LIGHT_NAVIGATION_BAR;
        int prior = decor.getSystemUiVisibility();
        decor.setSystemUiVisibility(dark ? prior & ~flags : prior | flags);
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R && decor.getWindowInsetsController() != null) {
            int lightBars = android.view.WindowInsetsController.APPEARANCE_LIGHT_STATUS_BARS
                    | android.view.WindowInsetsController.APPEARANCE_LIGHT_NAVIGATION_BARS;
            decor.getWindowInsetsController().setSystemBarsAppearance(dark ? 0 : lightBars, lightBars);
        }
    }

    @Override protected void onNewIntent(Intent intent) {
        super.onNewIntent(intent);
        setIntent(intent);
        if (pages == null) {
            openFirstRun(intent);
            return;
        }
        openIntent(intent);
    }

    private boolean openIntent(Intent intent) {
        if (intent == null || !Intent.ACTION_VIEW.equals(intent.getAction())) return false;
        String link = intent.getDataString();
        if (MacHandoff.isPairScheme(intent.getScheme())) {
            if (intent == getIntent()) setIntent(new Intent(this, MainActivity.class));
            showActive();
            openPairing(link);
            return true;
        }
        if (!isWebUrl(link)) return false;
        link = pages.prepareNavigation(link, false);
        closeFind();
        stopEditing();
        showPanel(Panel.PAGE);
        BrowserData.Tab duplicate = settings.reuseExternalTabs ? data.findOpenRegularTab(link) : null;
        if (duplicate != null) {
            data.select(duplicate);
            showActive();
            return true;
        }
        BrowserData.Tab normal = data.normalTab();
        if (normal == null || isPage(normal)) {
            data.add(link, true);
        } else {
            data.select(normal);
            pages.load(normal, link);
        }
        showActive();
        return true;
    }

    private void showActive() {
        showActive(true);
    }

    private void showActive(boolean animate) {
        BrowserData.Tab tab = data.active();
        BrowserData.Tab previous = shownTab;
        if (previous != tab) cancelTabPreview();
        shownTab = tab;
        if (tab.privateTab) updateRecentsPrivacy();
        pages.show(tab);
        updateDock();
        if (animate && panel == Panel.PAGE && previous != tab) {
            if (!isPage(tab)) {
                MotionUi.pageIn(landingWordmark, 0, dp(12), false);
            } else if (previous != null) {
                int distance = 0;
                if (previous.privateTab == tab.privateTab) {
                    int from = data.tabs.indexOf(previous);
                    int to = data.tabs.indexOf(tab);
                    distance = to >= from ? dp(19) : -dp(19);
                }
                MotionUi.pageIn(web, distance, dp(4), false);
            }
        }
        if (panel == Panel.TABS) refreshTabGrid();
    }

    private void updateDock() {
        BrowserData.Tab tab = data.active();
        boolean localPrivate = tab.privateTab;
        if (styledPrivate == null || styledPrivate != localPrivate) {
            applyTabStyle(localPrivate);
            scheduleHandoffPoll(HANDOFF_POLL_MILLIS);
        }
        updateBackdrop(false);
        boolean hasPage = isPage(tab);
        updatePagePlus(hasPage);
        landing.setVisibility(hasPage ? View.GONE : View.VISIBLE);
        web.setVisibility(hasPage && (panel == Panel.PAGE || holdGridSource) ? View.VISIBLE : View.INVISIBLE);
        updateHomeSearchHint();
        updateHomeIconMotion();
        String prompt = getString(localPrivate ? R.string.private_tab : R.string.address);
        String visible = pages.displayedUrl(tab);
        boolean hasAddress = isWebUrl(visible);
        android.content.res.Configuration config = getResources().getConfiguration();
        boolean narrow = config.screenWidthDp < 360;
        boolean compactText = narrow && config.fontScale >= 1.3f;
        String title = hasAddress
                ? (settings.fullAddress && !compactText ? visible : addressHost(visible, !compactText))
                : prompt;
        locationTitle.setEllipsize(settings.fullAddress && !compactText
                ? TextUtils.TruncateAt.MIDDLE : TextUtils.TruncateAt.START);
        if (!TextUtils.equals(locationTitle.getText(), title)) locationTitle.setText(title);
        boolean http = hasAddress && visible.regionMatches(true, 0, "http://", 0, 7);
        boolean secure = hasAddress && pages.hasVerifiedHttps(tab);
        addressIcon.setShape(http ? "http" : secure ? "lock" : !hasAddress && localPrivate ? "private" : "search");
        locationTitle.setTextColor(hasAddress ? ink : muted);
        View location = (View) locationTitle.getParent();
        String description = hasAddress ? visible : prompt;
        if (!TextUtils.equals(location.getContentDescription(), description)) {
            location.setContentDescription(description);
        }
        ViewCompat.setStateDescription(location, http ? getString(R.string.address_insecure_http)
                : secure ? getString(R.string.address_secure_https) : null);
        String addTab = getString(localPrivate || settings.newTabsPrivate ? R.string.new_private_tab : R.string.new_tab);
        if (!TextUtils.equals(newTabButton.getContentDescription(), addTab)) {
            newTabButton.setContentDescription(addTab);
            newTabButton.setTooltipText(addTab);
        }
        updateSearchAction();
        updateRecentsPrivacy();
        updateHandoffOffer();
        syncBack();
    }

    private void applyTabStyle(boolean secret) {
        styledPrivate = secret;
        int privateInk = Color.parseColor(dark ? "#DAC5FB" : "#593E82");
        int privateField = privateField();
        dock.setBackgroundColor(secret ? privateSurface() : surface);
        int fieldColor = secret ? privateField : field;
        ((View) locationTitle.getParent()).setBackground(clickable(fieldColor, 17));
        address.setBackground(round(fieldColor, 17, 0));
        landingTitle.setText(secret ? R.string.private_tab : R.string.app_name);
        landingTitle.setTextSize(secret ? 34 : 43);
        landingIcon.setAppearance(secret, secret ? privateInk : accent, secret ? privateField : tint);
        landingDetail.setVisibility(secret ? View.VISIBLE : View.GONE);
        addressIcon.setTint(secret ? privateInk : muted);
        newTabButton.setTint(secret ? privateInk : accent);
        tabsButton.setTint(secret ? privateInk : accent);
        tabsButton.setPrivateBadge(secret);
    }

    private int privateField() {
        return dark ? 0xff443456 : 0xffe8dcf5;
    }

    private int privateSurface() {
        return dark ? 0xff30243e : 0xfff2ecf8;
    }

    private boolean hasTopDock() {
        return settings.toolbarAtTop && dockSlot != null && dockSlot.getVisibility() == View.VISIBLE;
    }

    private void refreshLandingTheme() {
        updateBackdrop(true);
    }

    private void updateBackdrop(boolean force) {
        BrowserData.Tab tab = data.active();
        boolean blank = !isPage(tab);
        settings.pageRefreshRate.apply(this, panel == Panel.PAGE && !blank);
        Backdrop backdrop = panel != Panel.PAGE ? Backdrop.PANEL : !blank ? Backdrop.PAGE
                : tab.privateTab ? Backdrop.PRIVATE_HOME : Backdrop.HOME;
        boolean topDock = hasTopDock();
        if (!force && shownBackdrop == backdrop && backdropBlank == blank
                && backdropPrivate == tab.privateTab && backdropTopDock == topDock) return;
        shownBackdrop = backdrop;
        backdropBlank = blank;
        backdropPrivate = tab.privateTab;
        backdropTopDock = topDock;
        int privatePaper = privateSurface();
        switch (backdrop) {
            case HOME -> {
                shell.setBackground(homeTheme.background(dark, paper));
                stage.setBackgroundColor(Color.TRANSPARENT);
                landing.setBackgroundColor(Color.TRANSPARENT);
            }
            case PRIVATE_HOME -> {
                shell.setBackgroundColor(privatePaper);
                stage.setBackgroundColor(Color.TRANSPARENT);
                landing.setBackgroundColor(Color.TRANSPARENT);
            }
            case PAGE, PANEL -> {
                shell.setBackgroundColor(backdrop == Backdrop.PANEL || settings.isAmoled(dark) ? paper : surface);
                stage.setBackgroundColor(paper);
                if (blank) landing.setBackground(tab.privateTab
                        ? new android.graphics.drawable.ColorDrawable(privatePaper) : homeTheme.background(dark, paper));
            }
        }
        int top;
        if (topDock) {
            top = tab.privateTab ? privatePaper : surface;
        } else {
            top = switch (backdrop) {
                case HOME -> homeTheme.topColor(dark, paper);
                case PRIVATE_HOME -> privatePaper;
                case PAGE -> settings.isAmoled(dark) ? paper : surface;
                case PANEL -> paper;
            };
        }
        // Match the canvas wherever Android shows the window background around the content.
        windowBackdrop.setColor(top);
        shell.invalidate();
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.R) getWindow().setStatusBarColor(top);
    }

    private boolean canCaptureTabPreview(BrowserData.Tab tab) {
        return resumed && panel == Panel.PAGE && tab == data.active() && !tab.privateTab && isPage(tab)
                && hasWindowFocus() && !editing && findField == null && tabMorph == null && departingPanel == null
                && !handoffOffer.isShown()
                && (getWindow().getAttributes().flags & WindowManager.LayoutParams.FLAG_SECURE) == 0;
    }

    private void scheduleTabPreview(BrowserData.Tab tab) {
        if (!resumed || panel != Panel.PAGE || tab.privateTab || !isPage(tab)) return;
        uiHandler.removeCallbacks(idleTabPreview);
        uiHandler.postDelayed(idleTabPreview, 540);
    }

    private void captureTabPreview() {
        BrowserData.Tab tab = data.active();
        View source = tabPreviewSource(tab);
        if (source != null) {
            int revision = pages.previewRevision(tab);
            tabPreviews.capture(getWindow(), tab, source, uiHandler,
                    () -> canCaptureTabPreview(tab) && pages.previewSurface(tab) == source
                            && pages.previewRevision(tab) == revision);
        }
    }

    private View tabPreviewSource(BrowserData.Tab tab) {
        if (!canCaptureTabPreview(tab)) return null;
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            WindowInsets insets = shell.getRootWindowInsets();
            if (insets != null && insets.isVisible(WindowInsets.Type.ime())) return null;
        }
        return pages.previewSurface(tab);
    }

    private void cancelTabPreview() {
        uiHandler.removeCallbacks(idleTabPreview);
        if (pendingGridCapture != null) {
            uiHandler.removeCallbacks(pendingGridCapture);
            pendingGridCapture = null;
        }
        tabPreviews.cancelCapture();
    }

    private boolean needsRecentsProtection() {
        return data.active().privateTab || departingPrivateGrid || panel == Panel.TABS
                && (privateTabList || otherTabGrid != null && otherTabGrid.getParent() != null);
    }

    private void updateRecentsPrivacy() {
        if (needsRecentsProtection()) {
            applyRecentsProtection(true);
            return;
        }
        if (!Boolean.TRUE.equals(secureRecents)) {
            applyRecentsProtection(false);
            return;
        }
        if (releaseRecentsQueued) return;
        releaseRecentsQueued = true;
        // Keep the last private frame protected until the replacement has been drawn.
        OneShotPreDrawListener.add(shell, () -> shell.postOnAnimation(() -> {
            releaseRecentsQueued = false;
            if (!isDestroyed() && !needsRecentsProtection()) applyRecentsProtection(false);
        }));
    }

    private void applyRecentsProtection(boolean secret) {
        if (secureRecents != null && secureRecents == secret) return;
        secureRecents = secret;
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            setRecentsScreenshotEnabled(!secret);
        }
        if (secret) {
            getWindow().addFlags(WindowManager.LayoutParams.FLAG_SECURE);
        } else {
            getWindow().clearFlags(WindowManager.LayoutParams.FLAG_SECURE);
        }
    }

    @android.annotation.SuppressLint("ClickableViewAccessibility") // Ordinary taps go to the listener above.
    private void installLocationGestures(View location) {
        int slop = Math.max(dp(12), android.view.ViewConfiguration.get(this).getScaledTouchSlop());
        location.setOnTouchListener(new View.OnTouchListener() {
            private float downX, downY;
            private BrowserData.Tab tabAtStart;
            private boolean tracking, horizontal, cancelled;

            @Override public boolean onTouch(View view, MotionEvent event) {
                switch (event.getActionMasked()) {
                    case MotionEvent.ACTION_DOWN -> {
                        downX = event.getRawX();
                        downY = event.getRawY();
                        tabAtStart = data.active();
                        tracking = false;
                        cancelled = false;
                    }
                    case MotionEvent.ACTION_MOVE -> {
                        if (cancelled) return true;
                        float dx = Math.abs(event.getRawX() - downX);
                        float dy = Math.abs(event.getRawY() - downY);
                        if (!tracking && Math.max(dx, dy) > slop) {
                            if (!view.isPressed() || event.getEventTime() - event.getDownTime()
                                    >= android.view.ViewConfiguration.getLongPressTimeout()) {
                                cancelled = true;
                            } else {
                                tracking = true;
                                horizontal = dx >= dy;
                            }
                            view.cancelLongPress();
                            view.setPressed(false);
                        }
                    }
                    case MotionEvent.ACTION_UP -> {
                        if (cancelled) return true;
                        if (!tracking) return false;
                        if (panel != Panel.PAGE || data.active() != tabAtStart) return true;
                        float dx = event.getRawX() - downX;
                        float dy = event.getRawY() - downY;
                        float opensTabs = settings.toolbarAtTop ? dy : -dy;
                        if (horizontal && Math.abs(dx) > dp(28) && Math.abs(dx) > Math.abs(dy)) {
                            switchTab(tabAtStart, dx < 0 ? 1 : -1);
                        } else if (!horizontal && opensTabs > dp(28) && opensTabs > Math.abs(dx)) {
                            toggleTabs();
                        }
                        return true;
                    }
                    case MotionEvent.ACTION_POINTER_DOWN, MotionEvent.ACTION_CANCEL -> {
                        cancelled = true;
                        view.cancelLongPress();
                        view.setPressed(false);
                    }
                    default -> { }
                }
                return tracking || cancelled;
            }
        });
    }

    private void switchTab(BrowserData.Tab current, int step) {
        List<BrowserData.Tab> group = data.tabsIn(current.privateTab);
        int from = group.indexOf(current);
        if (from < 0) return;
        int index = from + step;
        if (index >= 0 && index < group.size()) {
            data.select(group.get(index));
            showActive();
        }
    }

    private void newTab(boolean privateTab) {
        if (privateTab && !pages.privateAvailable()) {
            toast(R.string.private_unavailable);
            return;
        }
        closeFind();
        showPanel(Panel.PAGE);
        BrowserData.Tab current = data.active();
        if (current.privateTab != privateTab || isPage(current)) {
            data.add("", true, privateTab);
        }
        showActive();
        beginEditing();
    }

    private void newGridTab(boolean privateTab, View anchor) {
        if (panel != Panel.TABS) return;
        if (privateTab && !pages.privateAvailable()) {
            toast(R.string.private_unavailable);
            return;
        }
        // A tap can land on the empty-state row before its group has settled.
        finishGroupSlide();
        RectF bounds = null;
        if (MotionUi.enabled()) {
            bounds = morphBounds(anchor, false);
            if (bounds == null) {
                anchor = tabGridPlus;
                bounds = morphBounds(anchor);
            }
        }
        data.add("", true, privateTab);
        showPanel(Panel.PAGE, new NewTabOrigin(anchor, bounds));
    }

    private void closeTab(BrowserData.Tab tab) {
        if (!data.tabs.contains(tab)) return;
        if (gridEntryFrame != null && gridEntryFrame.tab() == tab) gridEntryFrame = null;
        clearTabMorph();
        boolean lastHome = panel == Panel.TABS && !tab.privateTab && data.active() == tab
                && !isPage(tab) && data.countTabsIn(false) == 1;
        tabPreviews.remove(tab);
        pages.close(tab);
        data.close(tab);
        if (lastHome) showPanel(Panel.PAGE);
        else afterClosingTabs(tab.privateTab);
    }

    private void closeTabGroup(boolean privateTab) {
        closeTabGroup(privateTab, true);
    }

    private void closeTabGroup(boolean privateTab, boolean includePins) {
        List<BrowserData.Tab> closing = data.tabsIn(privateTab);
        if (!includePins) closing.removeIf(tab -> tab.pinned);
        for (BrowserData.Tab tab : closing) {
            if (gridEntryFrame != null && gridEntryFrame.tab() == tab) gridEntryFrame = null;
            tabPreviews.remove(tab);
            pages.close(tab);
        }
        data.closeTabs(closing);
        afterClosingTabs(privateTab);
    }

    private void afterClosingTabs(boolean privateTab) {
        if (panel != Panel.TABS) {
            showActive();
            return;
        }
        updateDock();
        if (privateTab && privateTabList && data.countTabsIn(true) == 0) {
            resetTabGridShortcut();
            // A reversal during the automatic slide must not bring a closed tab back.
            refreshTabGrid();
            selectTabGroup(false);
        } else {
            refreshTabGrid();
        }
    }

    private void reopenClosedTab() {
        if (!settings.recordHistory) {
            toast(R.string.history_disabled);
            return;
        }
        if (data.reopenTab() == null) return;
        stopEditing();
        showPanel(Panel.PAGE);
        showActive();
    }

    private void addReopenItem(SearchMenu menu) {
        if (data.canReopenTab()) {
            menu.add("history", R.string.reopen_tab, this::reopenClosedTab);
        }
    }

    private void beginEditing() {
        if (!editing) {
            cancelTabPreview();
            if (canShowHomeSearchHint() && settings.shouldShowHomeSearchHint()) settings.markHomeSearchHintSeen();
            hideHomeSearchHint();
            if (panel != Panel.PAGE) showPanel(Panel.PAGE);
            if (tabDockMotion != null) {
                clearTabMorph();
                clearPanelDeparture();
            }
            editing = true;
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R && browserIme != null) browserIme.startAddressEditing();
            updateHomeIconMotion();
            updateHandoffOffer();
            animateSearch(true);
            address.setText(isPage(data.active()) ? data.active().url : "");
            address.selectAll();
        }
        syncBack();
        requestKeyboard(address);
    }

    private void requestKeyboard(EditText field) {
        field.requestFocus();
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R && field.getWindowInsetsController() != null) {
            field.getWindowInsetsController().show(WindowInsets.Type.ime());
        } else {
            pendingKeyboard = field;
            field.post(this::showPendingKeyboard);
        }
    }

    private void showPendingKeyboard() {
        EditText field = pendingKeyboard;
        if (field == null) return;
        if (!field.isAttachedToWindow() || !field.hasFocus() || isDestroyed()) {
            pendingKeyboard = null;
        } else if (field.hasWindowFocus()) {
            pendingKeyboard = null;
            getSystemService(InputMethodManager.class).showSoftInput(field, InputMethodManager.SHOW_IMPLICIT);
        }
    }

    private boolean canShowHomeSearchHint() {
        BrowserData.Tab tab = data.active();
        return panel == Panel.PAGE && !editing && !tab.privateTab && !isPage(tab);
    }

    private void updateHomeIconMotion() {
        if (homeIconMotion != null && data != null) {
            homeIconMotion.setActive(resumed && hasWindowFocus()
                    && canShowHomeSearchHint() && landing.getVisibility() == View.VISIBLE);
        }
    }

    private void updateHomeSearchHint() {
        if (!canShowHomeSearchHint()) {
            hideHomeSearchHint();
            return;
        }
        if (homeSearchHint != null || homeSearchHintScheduled || !settings.shouldShowHomeSearchHint()) return;
        homeSearchHintScheduled = true;
        OneShotPreDrawListener.add(landing, () -> {
            homeSearchHintScheduled = false;
            if (!canShowHomeSearchHint() || !settings.shouldShowHomeSearchHint() || !landing.isShown()) return;
            if (landing.getWidth() <= dp(24)) return;
            homeSearchHint = new HintBubble(this, R.string.home_search_hint, surface, accent, ink, ripple,
                    landingWordmark::performClick);
            homeSearchHint.setVisibility(View.INVISIBLE);
            landing.addView(homeSearchHint, new FrameLayout.LayoutParams(
                    Math.min(landing.getWidth() - dp(24), dp(248)), WRAP));
        });
    }

    private void positionHomeSearchHint() {
        if (homeSearchHint == null || homeSearchHint.getHeight() == 0) return;
        int margin = dp(8);
        int gap = dp(5);
        int anchorX = landingWordmark.getLeft() + landingIcon.getLeft() + landingIcon.getWidth() / 2;
        int anchorTop = landingWordmark.getTop() + landingIcon.getTop();
        int width = homeSearchHint.getWidth();
        int height = homeSearchHint.getHeight();
        boolean above = anchorTop - gap - height >= margin;
        int y = above ? anchorTop - gap - height : landingWordmark.getBottom() + gap;
        if (y + height > landing.getHeight() - margin) {
            homeSearchHint.setVisibility(View.INVISIBLE);
            return;
        }
        int x = Math.max(margin, Math.min(landing.getWidth() - width - margin, anchorX - width / 2));
        homeSearchHint.offsetLeftAndRight(x - homeSearchHint.getLeft());
        homeSearchHint.offsetTopAndBottom(y - homeSearchHint.getTop());
        homeSearchHint.setPointerBelow(above);
        homeSearchHint.setPointerCenter(anchorX - x);
        if (homeSearchHint.getVisibility() != View.VISIBLE) {
            homeSearchHint.setVisibility(View.VISIBLE);
            settings.markHomeSearchHintSeen();
            homeSearchHint.showIntro();
        }
    }

    private void hideHomeSearchHint() {
        if (homeSearchHint == null) return;
        landing.removeView(homeSearchHint);
        homeSearchHint = null;
    }

    private void stopEditing() {
        stopEditing(true);
    }

    private void stopEditing(boolean hideKeyboard) {
        if (!editing) return;
        editing = false;
        if (pendingKeyboard == address) pendingKeyboard = null;
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R && browserIme != null) browserIme.stopAddressEditing();
        updateHomeIconMotion();
        animateSearch(false);
        if (hideKeyboard) {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R && address.getWindowInsetsController() != null) {
                address.getWindowInsetsController().hide(WindowInsets.Type.ime());
            } else {
                getSystemService(InputMethodManager.class).hideSoftInputFromWindow(address.getWindowToken(), 0);
            }
        }
        address.clearFocus();
        hideSuggestions(true);
        shell.requestFocus();
        updateHandoffOffer();
        syncBack();
    }

    private void updatePagePlus(boolean show) {
        if (pageHasPlus == show) return;
        pageHasPlus = show;
        FrameLayout.LayoutParams params = (FrameLayout.LayoutParams) locationField.getLayoutParams();
        params.setMarginStart(dp(2) + (show ? dp(48) : 0));
        locationField.setLayoutParams(params);
        newTabButton.setEnabled(show);
        stopPagePlusMotion();
        if (!MotionUi.enabled() || panel != Panel.PAGE || !dock.isLaidOut()) {
            finishPagePlus();
            return;
        }
        newTabButton.setVisibility(View.VISIBLE);
        pagePlusMotion = ValueAnimator.ofFloat(pagePlusAmount, show ? 1f : 0f);
        pagePlusMotion.setDuration(205);
        pagePlusMotion.setInterpolator(SEARCH_MOTION);
        pagePlusMotion.addUpdateListener(animation -> {
            pagePlusAmount = (float) animation.getAnimatedValue();
            drawPagePlus();
        });
        pagePlusMotion.addListener(new AnimatorListenerAdapter() {
            @Override public void onAnimationEnd(Animator animation) {
                pagePlusMotion = null;
                finishPagePlus();
            }
        });
        pagePlusMotion.start();
    }

    private void drawPagePlus() {
        boolean rtl = normalDock.getLayoutDirection() == View.LAYOUT_DIRECTION_RTL;
        int direction = rtl ? 1 : -1;
        float amount = pagePlusAmount * (1f - searchExpansion);
        newTabButton.setTranslationX(direction * dp(56) * (1f - amount));
        newTabButton.setRotation(direction * 16f * (1f - amount));
        newTabButton.setAlpha(amount);

        // The layout changes once. Scale the field around its fixed end while the plus moves.
        int width = locationField.getWidth();
        if (width > 0) {
            int available = locationSlot.getWidth() - dp(2) - dp(5);
            float visible = Math.max(1f, available - dp(48) * amount);
            locationField.setPivotX(rtl ? 0f : width);
            locationField.setScaleX(visible / width);
        }
    }

    private void finishPagePlus() {
        stopPagePlusMotion();
        pagePlusAmount = pageHasPlus ? 1f : 0f;
        drawPagePlus();
        newTabButton.setVisibility(pageHasPlus ? View.VISIBLE : View.INVISIBLE);
    }

    private void stopPagePlusMotion() {
        if (pagePlusMotion == null) return;
        pagePlusMotion.removeAllListeners();
        pagePlusMotion.removeAllUpdateListeners();
        pagePlusMotion.cancel();
        pagePlusMotion = null;
    }

    private void animateSearch(boolean expand) {
        stopSearchMotion();
        prepareSearchMotion(expand);
        drawSearchMotion(searchExpansion);
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R && browserIme != null
                && MotionUi.enabled() && dock.isLaidOut()) {
            // A hardware keyboard or an IME with animations disabled might not send a transition.
            WindowInsets insets = shell.getRootWindowInsets();
            boolean keyboardVisible = insets != null && insets.isVisible(WindowInsets.Type.ime());
            shell.postDelayed(searchFallback, expand == keyboardVisible ? 0 : IME_START_TIMEOUT);
        } else {
            startSearchMotion(expand);
        }
    }

    private void prepareSearchMotion(boolean expand) {
        updateSearchAction();
        normalDock.setImportantForAccessibility(expand
                ? View.IMPORTANT_FOR_ACCESSIBILITY_NO_HIDE_DESCENDANTS : View.IMPORTANT_FOR_ACCESSIBILITY_AUTO);
        editDock.setImportantForAccessibility(expand
                ? View.IMPORTANT_FOR_ACCESSIBILITY_AUTO : View.IMPORTANT_FOR_ACCESSIBILITY_NO_HIDE_DESCENDANTS);
        locationField.setEnabled(!expand);
        menuButton.setEnabled(!expand);
        cancelSearchButton.setEnabled(expand);
        editDock.setVisibility(View.VISIBLE);
        normalDock.setVisibility(View.VISIBLE);
    }

    private void updateSearchAction() {
        boolean secret = data.active().privateTab;
        int count = data.countTabsIn(secret);
        tabsButton.setBadge(count > 99 ? "99+" : String.valueOf(count));
        String title;
        if (editing) {
            title = getString(R.string.go);
        } else {
            title = getString(secret ? R.string.private_count : R.string.tab_count, count);
        }
        if (!TextUtils.equals(tabsButton.getContentDescription(), title)) {
            tabsButton.setContentDescription(title);
            tabsButton.setTooltipText(editing ? title : getString(R.string.tabs));
        }
        tabsButton.setLongClickable(!editing);
    }

    private void startSearchMotion(boolean expand) {
        if (imeSearchMotion) return;
        float destination = expand ? 1f : 0f;
        if (searchExpansion == destination || !MotionUi.enabled() || !dock.isLaidOut()) {
            finishSearchMotion(expand);
            return;
        }
        searchMotion = ValueAnimator.ofFloat(searchExpansion, destination);
        searchMotion.setInterpolator(SEARCH_MOTION);
        searchMotion.setDuration(Math.max(80L, Math.round((expand ? 210 : 170)
                * Math.abs(destination - searchExpansion))));
        searchMotion.addUpdateListener(value -> drawSearchMotion((float) value.getAnimatedValue()));
        searchMotion.addListener(new AnimatorListenerAdapter() {
            @Override public void onAnimationEnd(Animator animation) {
                searchMotion = null;
                finishSearchMotion(expand);
            }
        });
        drawSearchMotion(searchExpansion);
        searchMotion.start();
    }

    private void drawSearchMotion(float progress) {
        searchExpansion = progress;
        drawPagePlus();
        boolean rtl = normalDock.getLayoutDirection() == View.LAYOUT_DIRECTION_RTL;
        int direction = rtl ? 1 : -1;
        locationField.setAlpha(1f - progress);
        float previewAlpha = Math.max(0f, 1f - progress / .38f);
        locationTitle.setAlpha(previewAlpha);
        addressIcon.setAlpha(previewAlpha);
        tabsButton.setTabToArrow(progress);
        menuButton.setAlpha(1f - progress);
        int width = address.getWidth();
        float scale = locationField.getScaleX();
        float locationLeft = locationSlot.getLeft() + locationField.getLeft()
                + locationField.getPivotX() * (1f - scale) - address.getLeft();
        float start = Math.max(0f, Math.min(width, locationLeft));
        float end = Math.max(start, Math.min(width, locationLeft + locationField.getWidth() * scale));
        searchClip.set(Math.round(start * (1f - progress)), 0,
                Math.round(end + (width - end) * progress), address.getHeight());
        address.setClipBounds(searchClip);
        address.setAlpha(Math.min(1f, Math.max(0f, (progress - .29f) / .55f)));
        cancelSearchButton.setAlpha(progress);
        cancelSearchButton.setTranslationX(-direction * dp(10) * (1f - progress));
    }

    private void finishSearchMotion(boolean expand) {
        drawSearchMotion(expand ? 1f : 0f);
        address.setClipBounds(null);
        normalDock.setVisibility(expand ? View.INVISIBLE : View.VISIBLE);
        editDock.setVisibility(expand ? View.VISIBLE : View.INVISIBLE);
    }

    private void stopSearchMotion() {
        if (shell != null) shell.removeCallbacks(searchFallback);
        if (searchMotion == null) return;
        searchMotion.removeAllListeners();
        searchMotion.removeAllUpdateListeners();
        searchMotion.cancel();
        searchMotion = null;
    }

    @Override public void imeStarted(boolean opening) {
        imeSearchMotion = MotionUi.enabled() && (opening ? editing : editing || searchExpansion > 0f);
        if (!imeSearchMotion) return;
        stopSearchMotion();
        prepareSearchMotion(editing);
        imeSearchStart = searchExpansion;
        imeExpandingSearch = opening;
    }

    @Override public void imeFrame(int offset, float progress) {
        imeDockOffset = offset;
        int bottomDockOffset = currentImeDockOffset();
        if (tabDockMotion == null) dockSlot.setTranslationY(bottomDockOffset);
        else tabDockMotion.applyOffset(bottomDockOffset);
        landing.setTranslationY(offset * .5f);
        suggestions.setTranslationY(bottomDockOffset);
        if (imeSearchMotion) {
            float end = imeExpandingSearch ? 1f : 0f;
            drawSearchMotion(imeSearchStart + (end - imeSearchStart) * progress);
        }
    }

    private int currentImeDockOffset() {
        return settings.toolbarAtTop ? 0 : imeDockOffset;
    }

    @Override public void imeSettled(boolean visible, boolean dismissed) {
        boolean wasFollowing = imeSearchMotion;
        imeSearchMotion = false;
        if (dismissed) {
            if (editing) stopEditing(false);
            else if (tabGrid != null) tabGrid.dismissSearch();
        }
        if (wasFollowing || dismissed && panel == Panel.PAGE || visible && editing) {
            stopSearchMotion();
            finishSearchMotion(editing);
        }
    }

    private void submit(String input) {
        String url = data.resolve(input, settings.siteShortcuts);
        if (url == null) toast(R.string.page_valid_url);
        else if (isWebUrl(url)) navigate(url);
    }

    private void navigate(String url) {
        boolean enteringPage = panel != Panel.PAGE || !isPage(data.active());
        stopEditing();
        showPanel(Panel.PAGE);
        pages.load(data.active(), url);
        showActive();
        if (enteringPage && isPage(data.active())) MotionUi.pageIn(web, 0, dp(8), false);
    }

    private void updateSuggestions() {
        if (!editing || data.active().privateTab || !settings.recordHistory || !settings.localSuggestions) {
            hideSuggestions(true);
            return;
        }
        List<BrowserData.Entry> matches = data.suggest(address.getText().toString());
        if (matches.isEmpty()) {
            hideSuggestions(false);
            return;
        }

        boolean wasVisible = suggestions.getVisibility() == View.VISIBLE;
        if (suggestionScroll == null) createSuggestionList();
        matches = matches.subList(0, Math.min(4, matches.size()));
        boolean changed = matches.size() != shownSuggestions.size();
        int count = matches.size();
        for (int i = 0; i < count; i++) {
            BrowserData.Entry entry = matches.get(i);
            if (i < shownSuggestions.size()) {
                BrowserData.Entry previous = shownSuggestions.get(i);
                if (previous.url.equals(entry.url) && previous.title.equals(entry.title)) continue;
                EntryRow row = (EntryRow) suggestionList.getChildAt(i);
                row.bind(entry.title, hostLabel(entry.url), () -> navigate(entry.url));
            } else {
                suggestionList.addView(entryRow(entry.title, hostLabel(entry.url), () -> navigate(entry.url)));
            }
            changed = true;
        }
        int extra = suggestionList.getChildCount() - count;
        if (extra > 0) suggestionList.removeViews(count, extra);
        if (changed) {
            shownSuggestions = new java.util.ArrayList<>(matches);
            suggestionScroll.scrollTo(0, 0);
        }
        int gravity = settings.toolbarAtTop ? Gravity.TOP : Gravity.BOTTOM;
        FrameLayout.LayoutParams box = (FrameLayout.LayoutParams) suggestionScroll.getLayoutParams();
        if (box.gravity != gravity) {
            box.gravity = gravity;
            suggestionScroll.setLayoutParams(box);
        }
        suggestions.setVisibility(View.VISIBLE);
        if (!wasVisible) MotionUi.appear(suggestionScroll, 0, dp(settings.toolbarAtTop ? -8 : 8), 165);
    }

    private void createSuggestionList() {
        suggestionList = vertical();
        suggestionList.setBackground(round(surface, 17, line));
        suggestionList.setPadding(dp(4), dp(4), dp(4), dp(4));
        suggestionScroll = new ScrollView(this);
        suggestionScroll.addView(suggestionList, new ScrollView.LayoutParams(MATCH, WRAP));
        FrameLayout.LayoutParams box = new FrameLayout.LayoutParams(MATCH, WRAP,
                settings.toolbarAtTop ? Gravity.TOP : Gravity.BOTTOM);
        box.setMargins(dp(10), dp(8), dp(10), dp(6));
        suggestions.addView(suggestionScroll, box);
    }

    private void hideSuggestions(boolean clear) {
        suggestions.setVisibility(View.GONE);
        if (suggestionList != null && !shownSuggestions.isEmpty() && clear) {
            suggestionList.removeAllViews();
            shownSuggestions = java.util.Collections.emptyList();
        }
    }

    private void toggleTabs() {
        stopEditing();
        closeFind();
        if (panel == Panel.TABS) {
            showPanel(Panel.PAGE);
            return;
        }
        if (pendingGridCapture != null) {
            pendingGridCapture.run();
            return;
        }
        BrowserData.Tab tab = data.active();
        privateTabList = tab.privateTab;
        // Android 14 moved the readback off the main thread. Keep the viewport on
        // screen until the copy completes, with a short deadline for slow renderers.
        View source = MotionUi.enabled() && Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE
                ? tabPreviewSource(tab) : null;
        if (source != null) {
            int revision = pages.previewRevision(tab);
            Runnable deadline = () -> openGridAfterCapture(tab, null);
            pendingGridCapture = deadline;
            if (tabPreviews.capture(getWindow(), tab, source, uiHandler,
                    () -> pendingGridCapture == deadline && canCaptureTabPreview(tab)
                            && pages.previewSurface(tab) == source && pages.previewRevision(tab) == revision,
                    frame -> {
                        if (pendingGridCapture == deadline) openGridAfterCapture(tab, frame);
                    })) {
                uiHandler.postDelayed(deadline, 40);
                return;
            }
        }
        showPanel(Panel.TABS);
    }

    private void openGridAfterCapture(BrowserData.Tab tab, Bitmap frame) {
        if (resumed && hasWindowFocus() && panel == Panel.PAGE && data.active() == tab && !editing) {
            showPanel(Panel.TABS, null, frame);
        } else {
            cancelTabPreview();
        }
    }

    private void showPanel(Panel next) {
        showPanel(next, null);
    }

    private void showPanel(Panel next, NewTabOrigin newTabOrigin) {
        showPanel(next, newTabOrigin, null);
    }

    private void showPanel(Panel next, NewTabOrigin newTabOrigin, Bitmap entryFrame) {
        cancelTabPreview();
        finishGroupSlide();
        if (next != Panel.PAGE) {
            stopEditing();
            closeFind();
            if (panel == Panel.PAGE && web.hasFocus()) {
                getSystemService(InputMethodManager.class).hideSoftInputFromWindow(web.getWindowToken(), 0);
                shell.requestFocus();
            }
        }
        Panel previous = panel;
        if (previous != Panel.TABS || next != Panel.TABS) resetTabGridShortcut();
        BrowserData.Tab tab = data.active();
        Bitmap returningFrame = previous == Panel.TABS && next == Panel.PAGE
                && gridEntryFrame != null && gridEntryFrame.tab() == tab ? gridEntryFrame.bitmap() : null;
        if (next != Panel.TABS) gridEntryFrame = null;
        else if (entryFrame != null) gridEntryFrame = new GridFrame(tab, entryFrame);
        boolean betweenPageAndTabs = previous == Panel.PAGE && next == Panel.TABS
                || previous == Panel.TABS && next == Panel.PAGE;
        TabMorph ongoing = tab == morphingTab && betweenPageAndTabs ? tabMorph : null;
        float dockReveal = tabDockMotion == null ? (previous == Panel.PAGE ? 1f : 0f) : tabDockMotion.reveal();
        clearTabMorph();
        boolean tabSearchFocused = previous == Panel.TABS && next == Panel.PAGE && tabGrid != null
                && tabGrid.dismissSearch();
        boolean morphAllowed = betweenPageAndTabs && MotionUi.enabled() && !tabSearchFocused
                && (previous != Panel.TABS || drawnPrivateGroup == tab.privateTab);
        boolean reversingShrink = morphAllowed && next == Panel.PAGE && ongoing != null && ongoing.isOpeningGrid();
        View pageSurface = isPage(tab) ? web : landing;
        RectF openingFrom = morphAllowed && previous == Panel.PAGE && next == Panel.TABS
                ? (ongoing != null ? ongoing.pose().bounds() : morphBounds(pageSurface)) : null;
        View closingPreview = newTabOrigin != null ? newTabOrigin.control()
                : morphAllowed && previous == Panel.TABS && next == Panel.PAGE && tabGrid != null
                        ? tabGrid.visiblePreview(tab) : null;
        RectF closingFrom = newTabOrigin != null ? newTabOrigin.bounds()
                : reversingShrink ? ongoing.pose().bounds() : morphBounds(closingPreview);
        Bitmap openingImage = null;
        if (openingFrom != null && ongoing == null) {
            openingImage = pageSurface == landing ? homeMotionPreview(tab.privateTab)
                    : entryFrame != null ? entryFrame : tabPreviews.forViewport(tab, pages.previewSurface(tab));
            holdGridSource = pageSurface == web && openingImage == null;
            if (holdGridSource && !tab.privateTab) tabPreviews.remove(tab);
        }
        boolean settingsChanged = next == Panel.SETTINGS && drawnCategory != category;
        int direction = shell.getLayoutDirection() == View.LAYOUT_DIRECTION_RTL ? -1 : 1;
        int slideX = previous == next && settingsChanged
                ? direction * dp(category == SettingsView.Category.HOME ? -22 : 22) : 0;
        int slideY = previous == next ? 0 : dp(settings.toolbarAtTop ? -20 : 20);
        boolean keepGrid = closingFrom != null && (!drawnPrivateGroup
                || tab.privateTab && (newTabOrigin == null || !tabGrid.hasTabs()));
        moveOutPanel(previous, next, settingsChanged, slideX, slideY, keepGrid);
        if (closingFrom != null && (newTabOrigin != null || reversingShrink) && departingPanel == null) {
            coverDepartingGrid();
        }
        if (betweenPageAndTabs && MotionUi.enabled()) startTabDockMotion(next == Panel.PAGE, dockReveal);
        panel = next;
        pages.setPagePanelVisible(next == Panel.PAGE);
        updateRecentsPrivacy();
        updateHomeSearchHint();
        updateHomeIconMotion();
        if (next != Panel.SETTINGS || category != SettingsView.Category.HANDOFF) scanCandidate = null;
        dockSlot.setVisibility(next == Panel.TABS || next == Panel.SETTINGS ? View.GONE : View.VISIBLE);
        web.setVisibility(isPage(tab) && (next == Panel.PAGE || holdGridSource) ? View.VISIBLE : View.INVISIBLE);
        updateBackdrop(false);
        updateHandoffOffer();
        syncBack();
        int importance = next == Panel.PAGE ? View.IMPORTANT_FOR_ACCESSIBILITY_AUTO
                : View.IMPORTANT_FOR_ACCESSIBILITY_NO_HIDE_DESCENDANTS;
        web.setImportantForAccessibility(importance);
        landing.setImportantForAccessibility(importance);
        sheet.removeAllViews();
        tabGrid = otherTabGrid = null;
        tabGridHost = null;
        regularGroupButton = privateGroupButton = null;
        tabGroupPill = null;
        tabGridPlus = null;
        settingsScroll = null;
        panelAnchor = null;
        sheet.setVisibility(next == Panel.PAGE ? View.GONE : View.VISIBLE);
        if (next == Panel.PAGE) {
            boolean changedTab = previous == Panel.TABS && shownTab != tab;
            if (changedTab) showActive(false);
            scheduleTabPreview(tab);
            if (closingFrom != null) {
                scheduleTabMorph(closingFrom, tab, departingPanel, closingPreview, returningFrame, false, ongoing,
                        newTabOrigin != null);
            } else if (betweenPageAndTabs) {
                fadeTabSurface(isPage(tab) ? web : landingWordmark,
                        newTabOrigin == null ? null : () -> editCreatedTab(tab));
            } else if (previous != Panel.PAGE && !changedTab) {
                View destination = isPage(tab) ? web : landingWordmark;
                MotionUi.pageIn(destination, 0, -slideY / 2f, false, previous == Panel.SETTINGS);
            }
            return;
        }

        LinearLayout body = new LinearLayout(this) {
            @Override protected void onMeasure(int width, int height) {
                int limit = dp(660);
                if (MeasureSpec.getMode(width) != MeasureSpec.UNSPECIFIED && MeasureSpec.getSize(width) > limit) {
                    width = MeasureSpec.makeMeasureSpec(limit, MeasureSpec.EXACTLY);
                }
                super.onMeasure(width, height);
            }
        };
        body.setOrientation(LinearLayout.VERTICAL);
        int sidePadding = dp(next == Panel.TABS ? 10 : 16);
        body.setPadding(sidePadding, dp(10), sidePadding, 0);
        body.setBackgroundColor(paper);
        sheet.addView(body, new FrameLayout.LayoutParams(MATCH, MATCH, Gravity.TOP | Gravity.CENTER_HORIZONTAL));
        if (openingFrom == null && (previous != next || settingsChanged)) {
            if (betweenPageAndTabs) {
                fadeTabSurface(body, null);
            } else {
                MotionUi.pageIn(body, slideX, slideY, true, previous == Panel.SETTINGS || next == Panel.SETTINGS);
            }
        }
        if (next == Panel.SETTINGS) drawnCategory = category;
        int title = switch (next) {
            case TABS -> R.string.tabs;
            case BOOKMARKS -> R.string.saved;
            case HISTORY -> R.string.history;
            case SETTINGS -> switch (category) {
                case GENERAL -> R.string.settings_general;
                case APPEARANCE -> R.string.settings_appearance;
                case THEMES -> R.string.settings_themes;
                case TABS -> R.string.tabs;
                case SPACES -> R.string.settings_spaces;
                case BROWSING -> R.string.settings_browsing;
                case PRIVACY -> R.string.settings_privacy;
                case HANDOFF -> R.string.handoff_title;
                case HOME -> R.string.settings;
            };
            default -> throw new IllegalStateException();
        };
        LinearLayout header = horizontal();
        header.setGravity(Gravity.CENTER_VERTICAL);
        if (next == Panel.SETTINGS && category != SettingsView.Category.HOME) {
            Glyph back = button("back", R.string.back, accent, v -> openSettings(SettingsView.Category.HOME));
            back.setBackground(clickable(surface, 15));
            LinearLayout.LayoutParams backSize = new LinearLayout.LayoutParams(dp(48), dp(48));
            backSize.setMarginEnd(dp(8));
            header.addView(back, backSize);
        }
        TextView heading = label(getString(title), 31, ink);
        heading.setTypeface(Typeface.create("serif", Typeface.NORMAL));
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) heading.setAccessibilityHeading(true);
        header.addView(heading, new LinearLayout.LayoutParams(0, WRAP, 1));
        if (next == Panel.TABS) {
            boolean newPrivate = privateTabList || settings.newTabsPrivate;
            tabGridPlus = button("plus", newPrivate ? R.string.new_private_tab : R.string.new_tab,
                    accent, v -> newGridTab(privateTabList || settings.newTabsPrivate, v));
            tabGridPlus.setBackground(clickable(tint, 15));
            header.addView(tabGridPlus, new LinearLayout.LayoutParams(dp(48), dp(48)));
            header.addView(button("more", R.string.tabs_menu, muted, this::showTabGroupMenu),
                    new LinearLayout.LayoutParams(dp(48), dp(48)));
        }
        panelAnchor = button("close", R.string.done, muted, v -> showPanel(Panel.PAGE));
        panelAnchor.setBackground(clickable(surface, 15));
        header.addView(panelAnchor, new LinearLayout.LayoutParams(dp(48), dp(48)));
        header.setMinimumHeight(dp(74));
        body.addView(header, new LinearLayout.LayoutParams(MATCH, WRAP));
        View divider = new View(this);
        divider.setBackgroundColor(line);
        divider.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);
        LinearLayout.LayoutParams dividerSize = new LinearLayout.LayoutParams(MATCH, dp(1));
        dividerSize.bottomMargin = dp(12);
        body.addView(divider, dividerSize);
        if (next == Panel.TABS) {
            addTabGroups(body);
            drawnPrivateGroup = privateTabList;
            fillTabGrid(body);
            if (openingFrom != null) {
                tabGrid.revealForTransition(tab);
                scheduleTabMorph(openingFrom, tab, body, null, openingImage, true, ongoing, false);
            }
            return;
        }
        if (next == Panel.HISTORY) {
            showEntries(body, data.history, true);
            return;
        }
        if (next == Panel.BOOKMARKS) {
            showEntries(body, data.bookmarks, false);
            return;
        }

        ThemeSettingsView themeEditor = next == Panel.SETTINGS && category == SettingsView.Category.THEMES
                ? new ThemeSettingsView(this, homeTheme, palette(), dark, paper, this::refreshLandingTheme)
                : null;
        Configuration config = getResources().getConfiguration();
        boolean pinPreview = themeEditor != null && config.orientation == Configuration.ORIENTATION_PORTRAIT
                && config.screenHeightDp >= 540 && config.fontScale < 1.7f;
        if (pinPreview) themeEditor.fillPreview(body);

        ScrollView scroll = new ScrollView(this);
        if (next == Panel.SETTINGS) {
            settingsScroll = scroll;
            if (category == SettingsView.Category.APPEARANCE || category == SettingsView.Category.THEMES) {
                scroll.setVerticalScrollBarEnabled(false);
            }
        }
        scroll.setClipToPadding(false);
        body.addView(scroll, new LinearLayout.LayoutParams(MATCH, 0, 1));
        LinearLayout list = vertical();
        list.setPadding(0, 0, 0, dp(12));
        scroll.addView(list, new ScrollView.LayoutParams(MATCH, WRAP));
        switch (next) {
            case SETTINGS -> {
                if (themeEditor == null) fillSettings(list);
                else if (pinPreview) themeEditor.fillChoices(list);
                else themeEditor.fill(list);
            }
            default -> { }
        }
    }

    private RectF morphBounds(View item) {
        return morphBounds(item, true);
    }

    private RectF morphBounds(View item, boolean requireFullSize) {
        if (item == null || !item.isShown() || requireFullSize && !item.isLaidOut()) return null;
        Rect bounds = new Rect();
        Rect scene = new Rect();
        if (!item.getGlobalVisibleRect(bounds) || !shell.getGlobalVisibleRect(scene)) return null;
        if (bounds.isEmpty() || requireFullSize
                && (bounds.width() < item.getWidth() * .75f || bounds.height() < item.getHeight() * .75f)) return null;
        bounds.offset(-scene.left, -scene.top);
        return new RectF(bounds);
    }

    private Bitmap homeMotionPreview(boolean privateTab) {
        int width = landing.getWidth();
        int height = landing.getHeight();
        if (width <= 0 || height <= 0) return null;
        float scale = Math.min(220f / width, 360f / height);
        Bitmap bitmap = Bitmap.createBitmap(Math.max(1, Math.round(width * scale)),
                Math.max(1, Math.round(height * scale)), Bitmap.Config.ARGB_8888);
        Canvas canvas = new Canvas(bitmap);
        canvas.scale(scale, scale);
        var background = privateTab ? new ColorDrawable(privateSurface()) : homeTheme.background(dark, paper);
        background.setBounds(0, 0, width, height);
        background.draw(canvas);
        canvas.translate(landingWordmark.getLeft(), landingWordmark.getTop());
        landingWordmark.draw(canvas);
        return bitmap;
    }

    private void scheduleTabMorph(RectF start, BrowserData.Tab tab, View gridBody, View closingPreview,
                                  Bitmap transitionImage, boolean opensGrid, TabMorph ongoing, boolean newTab) {
        pendingTabMorph = OneShotPreDrawListener.add(shell, () -> {
            pendingTabMorph = null;
            boolean home = !isPage(tab);
            View pageSurface = home ? landing : web;
            View preview = opensGrid ? tabGrid.visiblePreview(tab) : closingPreview;
            RectF end = morphBounds(opensGrid ? preview : pageSurface);
            if (end == null || gridBody == null || data.active() != tab) {
                hideGridSource();
                if (!opensGrid) clearPanelDeparture();
                fadeTabSurface(opensGrid ? gridBody : home ? landingWordmark : web,
                        newTab ? () -> editCreatedTab(tab) : null);
                return;
            }
            int cardRadius = dp(15);
            int pageRadius = !home && settings.pageCard ? dp(17) : 0;
            var from = ongoing != null ? ongoing.pose()
                    : new TabMorph.Pose(start, opensGrid ? pageRadius : cardRadius);
            var to = new TabMorph.Pose(end, opensGrid ? cardRadius : pageRadius);
            // Only app-owned home artwork may be drawn for private tabs. A private site
            // uses a vector lock throughout the morph and never enters the preview cache.
            TabMorph.Content content;
            if (ongoing != null) {
                content = ongoing.content();
            } else if (tab.privateTab && !home) {
                content = new TabMorph.Content(null, privateSurface(), false, dark ? 0xffdac5fb : 0xff593e82);
            } else {
                Bitmap image;
                if (opensGrid) {
                    image = transitionImage;
                } else if (home) {
                    image = homeMotionPreview(tab.privateTab);
                } else {
                    // The WebView may finish a fling while its grid is open.
                    Bitmap matching = tabPreviews.forViewport(tab, pages.previewSurface(tab));
                    image = matching != null && transitionImage != null ? transitionImage : matching;
                }
                content = new TabMorph.Content(image, tab.privateTab ? privateSurface() : paper, home, 0);
            }
            boolean reversing = !opensGrid && ongoing != null && ongoing.isOpeningGrid();
            boolean fadeOldSnapshot = reversing && !home && content.bitmap() != null
                    && tabPreviews.forViewport(tab, pages.previewSurface(tab)) == null;
            TabMorph motion = new TabMorph(from, to, content, opensGrid, dp(30), ongoing,
                    holdGridSource, fadeOldSnapshot);
            tabMorph = motion;
            morphingTab = tab;
            // The outgoing grid fades in the shell overlay. Keep the live page
            // drawing underneath a solid stage until the moving card covers it.
            boolean liveAlreadyVisible = reversing && ongoing.isFadingFromLivePage();
            ColorDrawable cover = opensGrid || liveAlreadyVisible ? null : new ColorDrawable(paper);
            if (cover != null) {
                cover.setBounds(0, 0, shell.getWidth(), shell.getHeight());
                stage.getOverlay().add(cover);
            }
            Drawable priorStageBackground = opensGrid && home ? stage.getBackground() : null;
            if (priorStageBackground != null) {
                landing.setAlpha(0f);
                stage.setBackground(tab.privateTab ? new ColorDrawable(privateSurface()) : homeTheme.background(dark, paper));
            }
            View gridSurface = opensGrid ? sheet : gridBody;
            motion.start(shell, gridSurface, preview, progress -> {
                if (cover != null && progress >= 1f) cover.setAlpha(0);
                if (holdGridSource && progress > 0f) hideGridSource();
                tabDockFrame(progress);
            }, completed -> {
                hideGridSource();
                if (cover != null) stage.getOverlay().remove(cover);
                if (priorStageBackground != null) {
                    landing.setAlpha(1f);
                    stage.setBackground(priorStageBackground);
                }
                if (tabMorph == motion) {
                    tabMorph = null;
                    morphingTab = null;
                    finishTabDockMotion();
                }
                if (!opensGrid) shell.postOnAnimation(() -> {
                    if (departingPanel == gridBody) clearPanelDeparture();
                    if (newTab && completed) editCreatedTab(tab);
                });
            }, newTab);
        });
    }

    private void coverDepartingGrid() {
        View cover = new View(this);
        cover.setBackgroundColor(paper);
        cover.layout(stage.getLeft(), stage.getTop(), stage.getRight(), stage.getBottom());
        shell.getOverlay().add(cover);
        departingPanel = cover;
    }

    private void startTabDockMotion(boolean entering, float reveal) {
        TabDockMotion motion = new TabDockMotion(shell, dockSlot, dock, settings.toolbarAtTop, entering, reveal);
        tabDockMotion = motion;
        if (entering) {
            pendingTabDock = OneShotPreDrawListener.add(shell, () -> {
                pendingTabDock = null;
                if (!motion.attach(currentImeDockOffset())) finishTabDockMotion();
            });
        } else if (!motion.attach(currentImeDockOffset())) {
            finishTabDockMotion();
        }
    }

    private void tabDockFrame(float progress) {
        if (tabDockMotion != null) tabDockMotion.frame(progress, currentImeDockOffset());
    }

    private void finishTabDockMotion() {
        if (pendingTabDock != null) {
            pendingTabDock.removeListener();
            pendingTabDock = null;
        }
        if (tabDockMotion != null) {
            TabDockMotion motion = tabDockMotion;
            tabDockMotion = null;
            motion.finish(currentImeDockOffset());
        }
    }

    private void editCreatedTab(BrowserData.Tab tab) {
        if (resumed && panel == Panel.PAGE && data.active() == tab) beginEditing();
    }

    private void fadeTabSurface(View surface, Runnable afterFade) {
        if (surface == null || !MotionUi.enabled()) {
            finishTabDockMotion();
            if (afterFade != null) afterFade.run();
            return;
        }
        tabFade = surface;
        surface.animate().cancel();
        surface.setTranslationX(0f);
        surface.setTranslationY(0f);
        fadeTabFrame(surface, 0f);
        tabFadeMotion = ValueAnimator.ofFloat(0f, 1f);
        tabFadeMotion.setDuration(200);
        tabFadeMotion.setInterpolator(SEARCH_MOTION);
        tabFadeMotion.addUpdateListener(value -> fadeTabFrame(surface, (float) value.getAnimatedValue()));
        tabFadeMotion.addListener(new AnimatorListenerAdapter() {
            @Override public void onAnimationEnd(Animator animation) {
                tabFade = null;
                tabFadeMotion = null;
                finishTabDockMotion();
                if (afterFade != null) afterFade.run();
            }
        });
        tabFadeMotion.start();
    }

    private void fadeTabFrame(View surface, float progress) {
        float scale = .95f + .05f * progress;
        surface.setScaleX(scale);
        surface.setScaleY(scale);
        surface.setAlpha(.46f + .54f * progress);
        tabDockFrame(progress);
    }

    private void clearTabMorph() {
        if (pendingTabMorph != null) {
            pendingTabMorph.removeListener();
            pendingTabMorph = null;
        }
        if (tabMorph != null) tabMorph.cancel();
        hideGridSource();
        if (tabFadeMotion != null) {
            tabFadeMotion.removeAllListeners();
            tabFadeMotion.cancel();
            tabFadeMotion = null;
            View surface = tabFade;
            tabFade = null;
            surface.setAlpha(1f);
            surface.setScaleX(1f);
            surface.setScaleY(1f);
        }
        finishTabDockMotion();
    }

    private void hideGridSource() {
        if (!holdGridSource) return;
        holdGridSource = false;
        if (panel != Panel.PAGE) web.setVisibility(View.INVISIBLE);
    }

    private void moveOutPanel(Panel previous, Panel next, boolean settingsChanged, int dx, int dy,
                              boolean morphingTab) {
        clearPanelDeparture();
        if (!MotionUi.enabled() || previous == Panel.PAGE || previous == Panel.TABS && !morphingTab
                || (previous == next && !settingsChanged)) return;
        View leaving = sheet.getChildAt(0);
        if (leaving == null || !leaving.isLaidOut() || !leaving.isShown()) return;

        // The overlay paints the outgoing content without intercepting touch or focus.
        leaving.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO_HIDE_DESCENDANTS);
        shell.getOverlay().add(leaving);
        departingPanel = leaving;
        departingPrivateGrid = previous == Panel.TABS && drawnPrivateGroup;
        if (morphingTab) return;
        Runnable finish = () -> {
            if (departingPanel == leaving) clearPanelDeparture();
        };
        if (previous == Panel.SETTINGS && next == Panel.PAGE) {
            OneShotPreDrawListener.add(shell, () -> {
                if (departingPanel == leaving) MotionUi.collapsePanel(leaving, menuButton, finish);
            });
        } else {
            float exitY = next == Panel.PAGE ? dy / 2f : -dy / 2f;
            MotionUi.pageOut(leaving, -dx / 2f, exitY, previous == Panel.SETTINGS || next == Panel.SETTINGS, finish);
        }
    }

    private void clearPanelDeparture() {
        if (departingPanel == null) return;
        View leaving = departingPanel;
        departingPanel = null;
        leaving.animate().cancel();
        shell.getOverlay().remove(leaving);
        if (departingPrivateGrid) {
            departingPrivateGrid = false;
            updateRecentsPrivacy();
        }
    }

    private void showEntries(LinearLayout body, List<BrowserData.Entry> entries, boolean browsingHistory) {
        List<BrowserData.Entry> snapshot = new java.util.ArrayList<>(entries);
        if (browsingHistory) addCard(body, actionLabel(R.string.clear_history, this::confirmClearHistory));
        FrameLayout content = new FrameLayout(this);
        body.addView(content, new LinearLayout.LayoutParams(MATCH, 0, 1));
        ListView list = new ListView(this);
        list.setSelector(android.R.color.transparent);
        list.setDivider(new android.graphics.drawable.ColorDrawable(paper));
        list.setDividerHeight(dp(6));
        list.setClipToPadding(false);
        list.setPadding(0, 0, 0, dp(12));
        content.addView(list, new FrameLayout.LayoutParams(MATCH, MATCH));
        int emptyText = !browsingHistory ? R.string.empty_bookmarks
                : settings.recordHistory ? R.string.empty_history : R.string.history_disabled;
        LinearLayout empty = vertical();
        empty.setGravity(Gravity.CENTER_HORIZONTAL);
        empty.setPadding(dp(18), dp(27), dp(18), dp(12));
        Glyph emptyIcon = new Glyph(this, browsingHistory ? "history" : "bookmark", accent);
        emptyIcon.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);
        emptyIcon.setBackground(round(tint, 17, 0));
        empty.addView(emptyIcon, new LinearLayout.LayoutParams(dp(52), dp(52)));
        TextView emptyLabel = section(emptyText);
        emptyLabel.setGravity(Gravity.CENTER);
        empty.addView(emptyLabel, new LinearLayout.LayoutParams(MATCH, WRAP));
        content.addView(empty, new FrameLayout.LayoutParams(MATCH, WRAP, Gravity.TOP));
        list.setEmptyView(empty);
        list.setAdapter(new BaseAdapter() {
            @Override public int getCount() { return snapshot.size(); }
            @Override public BrowserData.Entry getItem(int position) { return snapshot.get(position); }
            @Override public long getItemId(int position) { return position; }
            @Override public View getView(int position, View recycled, android.view.ViewGroup parent) {
                BrowserData.Entry entry = getItem(position);
                EntryRow row = recycled instanceof EntryRow existing ? existing : new EntryRow(surface);
                String title = row.bind(entry.title, hostLabel(entry.url), () -> navigate(entry.url));
                row.bindRemove(browsingHistory ? R.string.remove_history_entry : R.string.remove_named_bookmark,
                        title, () -> {
                            if (browsingHistory) data.removeHistory(entry.url);
                            else data.removeBookmark(entry.url);
                            snapshot.removeIf(candidate -> candidate.url.equals(entry.url));
                            notifyDataSetChanged();
                        });
                return row;
            }
        });
        list.setItemsCanFocus(true);
    }

    private void addTabGroups(LinearLayout body) {
        FrameLayout track = new FrameLayout(this);
        track.setBackground(round(field, 16, 0));
        View selection = new View(this);
        tabGroupPill = selection;
        selection.setBackground(round(surface, 12, 0));
        FrameLayout.LayoutParams selectionSize = new FrameLayout.LayoutParams(0, dp(48), Gravity.TOP | Gravity.LEFT);
        selectionSize.topMargin = dp(4);
        track.addView(selection, selectionSize);
        LinearLayout groups = horizontal();
        groups.setPadding(dp(4), dp(4), dp(4), dp(4));
        regularGroupButton = groupButton(R.string.tabs, !privateTabList, false);
        privateGroupButton = groupButton(R.string.private_group, privateTabList, true);
        groups.addView(regularGroupButton, new LinearLayout.LayoutParams(0, dp(48), 1));
        groups.addView(privateGroupButton, new LinearLayout.LayoutParams(0, dp(48), 1));
        track.addView(groups, new FrameLayout.LayoutParams(MATCH, WRAP));
        groups.addOnLayoutChangeListener((view, l, t, r, b, oldL, oldT, oldR, oldB) -> {
            if (selection != tabGroupPill || selectionSize.width == regularGroupButton.getWidth()) return;
            selectionSize.width = regularGroupButton.getWidth();
            selection.setLayoutParams(selectionSize);
            updateTabGroupSelector(privateTabList, false);
        });
        body.addView(track, new LinearLayout.LayoutParams(MATCH, WRAP));
        showPrivateTabShortcutHint(privateGroupButton);
    }

    private void updateTabGroupSelector(boolean secret, boolean animate) {
        TextView selected = secret ? privateGroupButton : regularGroupButton;
        TextView other = secret ? regularGroupButton : privateGroupButton;
        selected.setSelected(true);
        selected.setTextColor(accent);
        other.setSelected(false);
        other.setTextColor(muted);
        MotionUi.moveSelection(tabGroupPill, tabGroupPill.getTranslationX(), selected.getLeft(), animate);
        String label = getString(secret || settings.newTabsPrivate ? R.string.new_private_tab : R.string.new_tab);
        tabGridPlus.setContentDescription(label);
        tabGridPlus.setTooltipText(label);
    }

    private View spaceSelector() {
        LinearLayout row = horizontal();
        row.setGravity(Gravity.CENTER_VERTICAL);
        row.setPadding(0, 0, dp(9), 0);
        row.setBackground(clickable(Color.TRANSPARENT, 13));
        row.addView(new Glyph(this, "stack", muted), new LinearLayout.LayoutParams(dp(38), dp(40)));
        String title = data.currentSpace().displayName(this);
        TextView name = label(title, 14, ink);
        name.setSingleLine(true);
        name.setEllipsize(TextUtils.TruncateAt.END);
        row.addView(name, new LinearLayout.LayoutParams(0, WRAP, 1));
        row.addView(new Glyph(this, "down", muted), new LinearLayout.LayoutParams(dp(26), dp(40)));
        row.setContentDescription(getString(R.string.select_space) + ", " + title);
        row.setFocusable(true);
        row.setOnClickListener(view -> {
            if (!privateTabList) showSpacesMenu(view);
        });
        MotionUi.press(row);
        return row;
    }

    private void showSpacesMenu(View anchor) {
        SearchMenu menu = newMenu(R.string.select_space);
        for (BrowserData.Space space : data.spaces()) {
            boolean selected = space == data.currentSpace();
            menu.add(selected ? "check" : "stack", space.displayName(this), selected ? accent : ink, () -> {
                data.selectSpace(space);
                if (panel == Panel.TABS) showPanel(Panel.TABS);
                showActive();
            });
        }
        menu.add("settings", R.string.settings_spaces, () -> openSettings(SettingsView.Category.SPACES));
        menu.show(anchor);
    }

    private void showMoveTabMenu(BrowserData.Tab tab, View anchor) {
        SearchMenu menu = newMenu(R.string.move_to_space);
        for (BrowserData.Space space : data.spaces()) {
            if (space == data.spaceOf(tab)) continue;
            menu.add("stack", space.displayName(this), ink, () -> {
                if (data.moveTabToSpace(tab, space)) showActive();
            });
        }
        menu.show(anchor);
    }

    private TextView groupButton(int title, boolean selected, boolean secret) {
        TextView group = label(getString(title), 14, selected ? accent : muted);
        group.setTypeface(Typeface.create("sans-serif-medium", Typeface.NORMAL));
        group.setGravity(Gravity.CENTER);
        group.setSelected(selected);
        group.setFocusable(true);
        group.setBackground(clickable(Color.TRANSPARENT, 12));
        MotionUi.press(group);
        group.setOnClickListener(v -> {
            dismissPrivateTabShortcutHint();
            if (secret) {
                long now = SystemClock.uptimeMillis();
                if (lastPrivateSegmentTap != 0 && now - lastPrivateSegmentTap <= ViewConfiguration.getDoubleTapTimeout()) {
                    openPrivateTabShortcut(v);
                    return;
                }
                lastPrivateSegmentTap = now;
            } else {
                lastPrivateSegmentTap = 0;
            }
            selectTabGroup(secret);
        });
        if (secret && pages.privateAvailable()) {
            ViewCompat.addAccessibilityAction(group, getString(R.string.new_private_tab), (view, arguments) -> {
                openPrivateTabShortcut(view);
                return true;
            });
        }
        return group;
    }

    private void openPrivateTabShortcut(View anchor) {
        if (panel != Panel.TABS) return;
        resetTabGridShortcut();
        newGridTab(true, anchor);
    }

    private void selectTabGroup(boolean secret) {
        if (tabGrid == null || privateTabList == secret) return;
        clearTabMorph();
        stopGroupAnimator();
        float target = secret ? 1f : 0f;
        boolean animate = MotionUi.enabled() && tabGrid.isShown() && tabGridHost.getWidth() > 0;
        privateTabList = drawnPrivateGroup = secret;
        updateTabGroupSelector(secret, animate);
        // Keep both groups protected for the whole slide, including a mid-flight reversal.
        if (secret) updateRecentsPrivacy();
        TabGridView outgoing = tabGrid;
        outgoing.setForegroundGroup(false);
        tabGrid = otherTabGrid;
        otherTabGrid = outgoing;
        if (tabGrid == null) {
            tabGrid = createTabGrid(secret);
        } else if (tabGrid.getParent() == null) {
            tabGrid.restoreGroup(data.tabsIn(secret), data.active());
        } else {
            tabGrid.setTabs(data.tabsIn(secret), data.active());
        }
        tabGrid.setForegroundGroup(true);
        if (tabGrid.getParent() == null) {
            tabGridHost.addView(tabGrid, new FrameLayout.LayoutParams(MATCH, MATCH));
        } else {
            tabGrid.bringToFront();
        }

        if (!animate || privateGridPosition == target) {
            finishGroupSlide();
            return;
        }
        slideGroups(privateGridPosition);
        ValueAnimator motion = ValueAnimator.ofFloat(privateGridPosition, target);
        tabGroupMotion = motion;
        motion.setDuration(Math.max(60, Math.round(185 * Math.abs(target - privateGridPosition))));
        motion.setInterpolator(GROUP_SLIDE);
        motion.addUpdateListener(frame -> slideGroups((float) frame.getAnimatedValue()));
        motion.addListener(new AnimatorListenerAdapter() {
            @Override public void onAnimationEnd(Animator animation) {
                if (tabGroupMotion != animation) return;
                tabGroupMotion = null;
                finishGroupSlide();
            }
        });
        motion.start();
    }

    private void slideGroups(float position) {
        privateGridPosition = position;
        float width = tabGridHost.getWidth();
        if (tabGridHost.getLayoutDirection() == View.LAYOUT_DIRECTION_RTL) width = -width;
        boolean bothSearchable = tabGrid.hasTabs() && otherTabGrid.hasTabs();
        otherTabGrid.slide(position, width, bothSearchable);
        tabGrid.slide(position, width, bothSearchable);
    }

    private void stopGroupAnimator() {
        if (tabGroupMotion == null) return;
        tabGroupMotion.removeAllListeners();
        tabGroupMotion.removeAllUpdateListeners();
        tabGroupMotion.cancel();
        tabGroupMotion = null;
    }

    private void finishGroupSlide() {
        stopGroupAnimator();
        if (otherTabGrid == null || otherTabGrid.getParent() == null) return;
        slideGroups(privateTabList ? 1f : 0f);
        tabGridHost.removeView(otherTabGrid);
        otherTabGrid.park();
        if (!privateTabList) updateRecentsPrivacy();
    }

    private void showPrivateTabShortcutHint(View anchor) {
        if (!pages.privateAvailable() || !settings.takePrivateTabShortcutHint()) return;
        HintBubble hint = new HintBubble(this, R.string.private_tab_shortcut_hint, surface, accent, ink, ripple,
                this::dismissPrivateTabShortcutHint);
        privateTabShortcutHint = hint;
        hint.setPointerBelow(false);
        hint.setAccessibilityLiveRegion(View.ACCESSIBILITY_LIVE_REGION_POLITE);
        hint.setVisibility(View.INVISIBLE);
        int width = Math.min(dp(280), Math.max(dp(80), shell.getWidth() - dp(24)));
        sheet.addView(hint, new FrameLayout.LayoutParams(width, WRAP));
        OneShotPreDrawListener.add(sheet, () -> {
            if (privateTabShortcutHint != hint || !anchor.isAttachedToWindow()) return;
            Rect bounds = new Rect(0, 0, anchor.getWidth(), anchor.getHeight());
            sheet.offsetDescendantRectToMyCoords(anchor, bounds);
            int margin = dp(8);
            int x = Math.max(margin, Math.min(sheet.getWidth() - hint.getWidth() - margin,
                    bounds.centerX() - hint.getWidth() / 2));
            int y = Math.min(bounds.bottom + dp(5), sheet.getHeight() - hint.getHeight() - margin);
            hint.offsetLeftAndRight(x - hint.getLeft());
            hint.offsetTopAndBottom(y - hint.getTop());
            hint.setPointerCenter(bounds.centerX() - x);
            hint.postDelayed(() -> {
                if (privateTabShortcutHint != hint || !hint.isAttachedToWindow()) return;
                hint.setVisibility(View.VISIBLE);
                hint.showIntro();
                uiHandler.postDelayed(expirePrivateTabShortcutHint, 5500);
            }, MotionUi.enabled() ? 260 : 0);
        });
    }

    private void dismissPrivateTabShortcutHint() {
        HintBubble hint = privateTabShortcutHint;
        if (hint == null) return;
        privateTabShortcutHint = null;
        uiHandler.removeCallbacks(expirePrivateTabShortcutHint);
        if (hint.getVisibility() == View.VISIBLE && hint.isAttachedToWindow() && MotionUi.enabled()) {
            hint.animate().alpha(0f).setDuration(135).withEndAction(() -> sheet.removeView(hint)).start();
        } else {
            sheet.removeView(hint);
        }
    }

    private void resetTabGridShortcut() {
        lastPrivateSegmentTap = 0;
        uiHandler.removeCallbacks(expirePrivateTabShortcutHint);
        if (privateTabShortcutHint == null) return;
        sheet.removeView(privateTabShortcutHint);
        privateTabShortcutHint = null;
    }

    private void fillTabGrid(LinearLayout body) {
        tabGridHost = new FrameLayout(this);
        privateGridPosition = privateTabList ? 1f : 0f;
        tabGrid = createTabGrid(privateTabList);
        tabGridHost.addView(tabGrid, new FrameLayout.LayoutParams(MATCH, MATCH));
        body.addView(tabGridHost, new LinearLayout.LayoutParams(MATCH, 0, 1));
    }

    private TabGridView createTabGrid(boolean secret) {
        TabGridView view = new TabGridView(this, data.tabsIn(secret), data.active(), palette(), tabPreviews,
                spaceSelector(), secret,
                new TabGridView.Actions() {
                    @Override public View emptyState() { return emptyTabGroup(secret); }
                    @Override public void open(TabGridView source, BrowserData.Tab tab) {
                        if (tabGrid == source) openGridTab(tab);
                    }
                    @Override public void close(TabGridView source, BrowserData.Tab tab) {
                        if (tabGrid == source) closeTab(tab);
                    }
                    @Override public void menu(TabGridView source, BrowserData.Tab tab, View anchor) {
                        if (tabGrid == source) showTabMenu(tab, anchor);
                    }
                    @Override public void switchGroup(TabGridView source, boolean secret) {
                        if (tabGrid != source) return;
                        lastPrivateSegmentTap = 0;
                        dismissPrivateTabShortcutHint();
                        selectTabGroup(secret);
                    }
                });
        view.setCompact(settings.compactTabs);
        return view;
    }

    private View emptyTabGroup(boolean secret) {
        boolean available = !secret || pages.privateAvailable();
        ScrollView scroll = new ScrollView(this);
        LinearLayout empty = vertical();
        empty.addView(section(!secret ? R.string.no_tabs
                : available ? R.string.private_empty : R.string.private_unavailable));
        if (available) {
            boolean newPrivate = secret || settings.newTabsPrivate;
            addCard(empty, actionLabel(newPrivate ? R.string.new_private_tab
                    : R.string.new_tab, anchor -> {
                        if (privateTabList == secret) newGridTab(newPrivate, anchor);
                    }));
        }
        scroll.addView(empty);
        return scroll;
    }

    private void refreshTabGrid() {
        List<BrowserData.Tab> tabs = data.tabsIn(privateTabList);
        if (tabGrid != null) tabGrid.setTabs(tabs, data.active());
        else showPanel(Panel.TABS);
    }

    private void openGridTab(BrowserData.Tab tab) {
        if (panel != Panel.TABS || !data.tabs.contains(tab)) return;
        data.select(tab);
        showPanel(Panel.PAGE);
    }

    @Override public boolean dispatchTouchEvent(MotionEvent event) {
        int action = event.getActionMasked();
        if (action == MotionEvent.ACTION_DOWN) {
            trackingMorphTouch = false;
            morphTouchTab = null;
            if (panel == Panel.TABS && morphingTab != null && tabMorph != null && tabMorph.isOpeningGrid()) {
                int[] location = new int[2];
                shell.getLocationOnScreen(location);
                morphDownX = event.getRawX();
                morphDownY = event.getRawY();
                if (tabMorph.contains(morphDownX - location[0], morphDownY - location[1])) {
                    trackingMorphTouch = true;
                    morphTouchTab = morphingTab;
                }
            }
        }
        if (!trackingMorphTouch) return super.dispatchTouchEvent(event);

        int slop = ViewConfiguration.get(this).getScaledTouchSlop();
        if (action == MotionEvent.ACTION_POINTER_DOWN
                || Math.abs(event.getRawX() - morphDownX) > slop
                || Math.abs(event.getRawY() - morphDownY) > slop) {
            morphTouchTab = null;
        }
        if (action == MotionEvent.ACTION_CANCEL || action == MotionEvent.ACTION_UP) {
            BrowserData.Tab tapped = morphTouchTab;
            morphTouchTab = null;
            trackingMorphTouch = false;
            if (action == MotionEvent.ACTION_UP && tapped != null && panel == Panel.TABS
                    && privateTabList == tapped.privateTab
                    && event.getEventTime() - event.getDownTime() < ViewConfiguration.getLongPressTimeout()) {
                openGridTab(tapped);
            }
        }
        return true;
    }

    private void confirmClearHistory() {
        confirm(popupAnchor(), R.string.clear_history, getString(R.string.clear_history_prompt),
                "close", R.string.clear_history, () -> {
                    clearBrowsingHistory();
                    scheduleHistoryAutoClear();
                    toast(R.string.history_cleared);
                });
    }

    private void clearBrowsingHistory() {
        data.clearHistory();
        if (settings.historyAutoClear() != AppSettings.HistoryAutoClear.OFF) {
            settings.resetHistoryAutoClear(System.currentTimeMillis());
        }
        if (panel == Panel.HISTORY) showPanel(Panel.HISTORY);
        if (editing) updateSuggestions();
    }

    private void scheduleHistoryAutoClear() {
        uiHandler.removeCallbacks(clearHistoryIfDue);
        if (!resumed || settings.historyAutoClear() == AppSettings.HistoryAutoClear.OFF) return;
        long delay = settings.historyAutoClearDelay(System.currentTimeMillis());
        if (delay == 0) {
            clearBrowsingHistory();
            delay = settings.historyAutoClearDelay(System.currentTimeMillis());
        }
        uiHandler.postDelayed(clearHistoryIfDue, delay);
    }

    private void openSettings(SettingsView.Category target) {
        category = target;
        showPanel(Panel.SETTINGS);
    }

    private void applyPageSettings() {
        pages.setDesktopDefault(settings.desktopByDefault);
        pages.setTextZoom(settings.textZoom);
        pages.setPageDark(settings.darkPages);
        pages.setAllowAutoplay(settings.allowAutoplay);
        pages.setBlockThirdPartyCookies(settings.blockThirdPartyCookies);
    }

    private void fillSettings(LinearLayout list) {
        SettingsView.Palette palette = palette();
        if (category == SettingsView.Category.SPACES) {
            new SpacesSettingsView(this, data, palette, this::showActive).fill(list);
            return;
        }
        if (category == SettingsView.Category.HANDOFF) {
            fillHandoffSettings(list);
            fillHandoffGuide(list);
            return;
        }
        new SettingsView(this, settings, data, pages, palette, new SettingsView.Actions() {
            @Override public void open(SettingsView.Category target) { openSettings(target); }
            @Override public void appearanceChanged() {
                StartingScreen.remember(MainActivity.this, settings);
                recreate();
            }
            @Override public void toolbarPositionChanged() { updateToolbarPosition(); }
            @Override public void settingsChanged() {
                applyPageSettings();
                updateDock();
            }
            @Override public void historySettingsChanged() {
                data.setRecordHistory(settings.recordHistory);
                scheduleHistoryAutoClear();
            }
            @Override public void clearHistory() { confirmClearHistory(); }
            @Override public void confirmPrivacy(int title, int detail, Runnable action) {
                confirm(popupAnchor(), title, getString(detail), "shield", R.string.privacy_confirm_clear, () -> {
                    if (title == R.string.privacy_clear_sites || title == R.string.privacy_clear_cookies) {
                        tabPreviews.clear();
                    }
                    action.run();
                    showActive();
                });
            }
            @Override public void reopenTab() { reopenClosedTab(); }
            @Override public void about() {
                SearchMenu menu = newMenu(R.string.about).detail(getString(R.string.about_text));
                menu.add("check", R.string.done, () -> { });
                menu.show(popupAnchor());
            }
        }).fill(list, category);
    }

    private void fillHandoffSettings(LinearLayout list) {
        TextView detail = section(R.string.handoff_instructions);
        detail.setTextSize(15);
        addCard(list, detail);
        if (scanCandidate != null) {
            MacHandoff.Pair candidate = scanCandidate;
            TextView found = label(getString(R.string.handoff_scan_found,
                    candidate.host() + ":" + candidate.port()), 15, ink);
            found.setPadding(dp(13), dp(10), dp(13), dp(10));
            addCard(list, found);
            addCard(list, actionLabel(R.string.handoff_pair, () -> pairWithMac(candidate, () -> { })));
            addCard(list, actionLabel(R.string.cancel, () -> {
                scanCandidate = null;
                showPanel(Panel.SETTINGS);
            }));
            return;
        }
        addCard(list, actionLabel(R.string.handoff_scan, this::scanHandoff));
        if (handoff.pair() != null) {
            EntryRow paired = entryRow(getString(R.string.handoff_paired),
                    handoff.pair().host() + ":" + handoff.pair().port(), () -> receiveFromMac(true));
            paired.bindRemove(getString(R.string.handoff_disconnect), this::disconnectHandoff);
            addCard(list, paired);
            if (handoffPage != null) {
                addCard(list, actionLabel(R.string.handoff_open, this::openHandoffPage));
            } else {
                addCard(list, actionLabel(R.string.handoff_receive, () -> receiveFromMac(true)));
            }
            return;
        }
        EditText code = new EditText(this);
        code.setTextColor(ink);
        code.setHintTextColor(muted);
        code.setHint(R.string.handoff_code);
        code.setSingleLine(true);
        code.setLayoutDirection(View.LAYOUT_DIRECTION_LTR);
        code.setTextDirection(View.TEXT_DIRECTION_LTR);
        code.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_VARIATION_PASSWORD
                | InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS);
        code.setFilters(new android.text.InputFilter[]{ new android.text.InputFilter.LengthFilter(160) });
        code.setImeOptions(EditorInfo.IME_ACTION_DONE | EditorInfo.IME_FLAG_NO_PERSONALIZED_LEARNING);
        code.setImportantForAutofill(View.IMPORTANT_FOR_AUTOFILL_NO);
        code.setBackground(round(field, 16, 0));
        code.setPadding(dp(14), dp(12), dp(14), dp(12));
        addCard(list, code);
        addCard(list, actionLabel(R.string.handoff_pair, () -> pairWithMac(code)));
        code.setOnEditorActionListener((view, action, event) -> {
            if (action != EditorInfo.IME_ACTION_DONE) return false;
            pairWithMac(code);
            return true;
        });
    }

    private void disconnectHandoff() {
        handoff.setPair(null);
        handoff.close();
        handoff = new MacHandoff(getApplicationContext());
        clearHandoffPage();
        ignoredMacPage = null;
        scanCandidate = null;
        automaticProbeAfter = 0;
        handoffRetry = HANDOFF_POLL_MILLIS;
        uiHandler.removeCallbacks(pollHandoff);
        showPanel(Panel.SETTINGS);
        toast(R.string.handoff_disconnected);
    }

    private void fillHandoffGuide(LinearLayout list) {
        list.addView(section(R.string.handoff_guide));
        addHandoffStep(list, R.string.handoff_guide_setup, R.string.handoff_guide_setup_detail);
        addHandoffStep(list, R.string.handoff_guide_to_android, R.string.handoff_guide_to_android_detail);
        addHandoffStep(list, R.string.handoff_guide_to_mac, R.string.handoff_guide_to_mac_detail);
        addHandoffStep(list, R.string.handoff_guide_help, R.string.handoff_guide_help_detail);
    }

    private void addHandoffStep(LinearLayout list, int heading, int description) {
        LinearLayout card = vertical();
        card.setBackground(round(surface, 15, line));
        card.setPadding(dp(13), dp(10), dp(13), dp(12));
        TextView title = label(getString(heading), 15, ink);
        title.setTypeface(Typeface.create("sans-serif-medium", Typeface.NORMAL));
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) title.setAccessibilityHeading(true);
        card.addView(title);
        TextView detail = label(getString(description), 14, muted);
        detail.setPadding(0, dp(4), 0, 0);
        card.addView(detail);
        addCard(list, card);
    }

    private void pairWithMac(EditText input) {
        MacHandoff.Pair peer = MacHandoff.parseCode(input.getText().toString());
        if (peer == null) {
            toast(R.string.handoff_bad_code);
            return;
        }
        if (pairWithMac(peer, () -> input.setText(""))) {
            getSystemService(InputMethodManager.class).hideSoftInputFromWindow(input.getWindowToken(), 0);
            input.clearFocus();
        }
    }

    private boolean pairWithMac(MacHandoff.Pair peer, Runnable onSuccess) {
        boolean started = handoff.receive(peer, result -> {
            if (!result.connected()) {
                toast(R.string.handoff_connection_error);
                return;
            }
            handoff.setPair(peer);
            handoffRetry = HANDOFF_POLL_MILLIS;
            automaticProbeAfter = 0;
            ignoredMacPage = null;
            scanCandidate = null;
            clearHandoffPage();
            if ("page".equals(result.status())) holdHandoffPage(result, false);
            onSuccess.run();
            if (panel == Panel.SETTINGS && category == SettingsView.Category.HANDOFF) {
                showPanel(Panel.SETTINGS);
            }
            toast(R.string.handoff_paired);
            scheduleHandoffPoll(300);
        });
        if (!started) toast(R.string.handoff_working);
        return started;
    }

    private void scanHandoff() {
        Intent scanner = new Intent(this, HandoffScannerActivity.class)
                .putExtra(HandoffScannerActivity.EXTRA_DARK, dark);
        startActivityForResult(scanner, SCAN_HANDOFF_REQUEST);
    }

    @Override protected void onActivityResult(int requestCode, int resultCode, Intent incoming) {
        super.onActivityResult(requestCode, resultCode, incoming);
        if (requestCode == SCAN_HANDOFF_REQUEST && resultCode == RESULT_OK && incoming != null) {
            String code = incoming.getStringExtra(HandoffScannerActivity.EXTRA_QR_CONTENTS);
            if (code != null) openPairing(code);
        }
    }

    private void openPairing(String code) {
        MacHandoff.Pair peer = MacHandoff.parseCode(code);
        if (peer == null) {
            toast(R.string.handoff_bad_code);
            return;
        }
        stopEditing();
        MacHandoff.Pair known = handoff.pair();
        scanCandidate = known != null && known.code().equals(peer.code()) ? null : peer;
        openSettings(SettingsView.Category.HANDOFF);
        if (scanCandidate == null) scheduleHandoffPoll(300);
    }

    private void createHandoffOffer() {
        LinearLayout row = horizontal();
        handoffOffer = row;
        row.setGravity(Gravity.CENTER_VERTICAL);
        row.setPadding(dp(5), 0, dp(4), 0);
        row.setBackground(round(surface, 17, line));
        row.setElevation(dp(6));
        handoffOfferTitle = label(getString(R.string.handoff_open), 15, ink);
        handoffOfferTitle.setMaxLines(2);
        handoffOfferTitle.setEllipsize(TextUtils.TruncateAt.END);
        handoffOfferTitle.setGravity(Gravity.CENTER_VERTICAL);
        handoffOfferTitle.setPadding(dp(5), dp(5), dp(4), dp(5));
        handoffOfferTitle.setMinHeight(dp(48));
        handoffOfferTitle.setBackground(clickable(Color.TRANSPARENT, 13));
        handoffOfferTitle.setOnClickListener(v -> openHandoffPage());
        handoffOfferTitle.setFocusable(true);
        row.addView(new Glyph(this, "handoff", accent), new LinearLayout.LayoutParams(dp(42), dp(48)));
        row.addView(handoffOfferTitle, new LinearLayout.LayoutParams(0, WRAP, 1));
        row.addView(button("close", R.string.handoff_dismiss, muted, v -> dismissHandoffPage()),
                new LinearLayout.LayoutParams(dp(48), dp(48)));
        FrameLayout.LayoutParams frame = new FrameLayout.LayoutParams(MATCH, WRAP, Gravity.BOTTOM);
        frame.setMargins(dp(12), 0, dp(12), dp(12));
        stage.addView(row, frame);
        row.setVisibility(View.GONE);
    }

    private void updateHandoffOffer() {
        if (handoffOffer == null) return;
        boolean visible = handoffPage != null && panel == Panel.PAGE && !editing
                && !data.active().privateTab;
        if (!visible) {
            handoffOffer.setVisibility(View.GONE);
            return;
        }
        String title = handoffPage.title();
        if (TextUtils.isEmpty(title)) title = hostLabel(handoffPage.url());
        handoffOfferTitle.setText(getString(R.string.handoff_offer, title));
        if (handoffOffer.getVisibility() != View.VISIBLE) {
            handoffOffer.setVisibility(View.VISIBLE);
            MotionUi.appear(handoffOffer, 0, dp(10), 195);
        }
    }

    private void holdHandoffPage(MacHandoff.Result result, boolean automatic) {
        handoffPage = result;
        automaticHandoff = automatic;
        handoffExpiresAt = android.os.SystemClock.elapsedRealtime() + (automatic ? 45000 : 10 * 60 * 1000L);
        scheduleHandoffExpiry();
        updateHandoffOffer();
    }

    private void scheduleHandoffExpiry() {
        uiHandler.removeCallbacks(expireHandoff);
        if (!resumed || handoffPage == null) return;
        long remaining = handoffExpiresAt - android.os.SystemClock.elapsedRealtime();
        if (remaining > 0) uiHandler.postDelayed(expireHandoff, remaining);
        else expireHandoff.run();
    }

    private void dismissHandoffPage() {
        if (automaticHandoff && handoffPage != null) ignoredMacPage = handoffPage.url();
        clearHandoffPage();
        scheduleHandoffPoll(HANDOFF_POLL_MILLIS);
    }

    private void clearHandoffPage() {
        handoffPage = null;
        automaticHandoff = false;
        handoffExpiresAt = 0;
        uiHandler.removeCallbacks(expireHandoff);
        updateHandoffOffer();
    }

    private void openHandoffPage() {
        if (handoffPage == null) return;
        String url = handoffPage.url();
        dismissHandoffPage();
        openIntent(new Intent(Intent.ACTION_VIEW, Uri.parse(url)));
    }

    private void sendToMac(BrowserData.Tab tab) {
        if (tab.privateTab || data.active() != tab || !tab.url.equals(pages.displayedUrl(tab))) return;
        if (!handoff.send(tab.url, readableTitle(tab), result -> {
            int message = switch (result.status()) {
                case "ok" -> R.string.handoff_sent;
                case "busy" -> R.string.handoff_remote_busy;
                default -> R.string.handoff_connection_error;
            };
            toast(message);
        })) toast(R.string.handoff_working);
    }

    private void scheduleHandoffPoll(long delay) {
        uiHandler.removeCallbacks(pollHandoff);
        if (resumed && handoff.pair() != null && (handoffPage == null || automaticHandoff)
                && !data.active().privateTab) {
            uiHandler.postDelayed(pollHandoff, delay);
        }
    }

    private void receiveFromMac(boolean requested) {
        MacHandoff.Pair peer = handoff.pair();
        if (!resumed || peer == null || (!requested && data.active().privateTab)) return;
        if (handoffPage != null && (!automaticHandoff || requested)) {
            if (requested) showHandoffPagePrompt();
            return;
        }
        boolean started = handoff.receive(peer, result -> {
            if (handoff.pair() != peer) return;
            switch (result.status()) {
                case "page" -> {
                    handoffRetry = HANDOFF_POLL_MILLIS;
                    holdHandoffPage(result, false);
                    if (requested && resumed) showHandoffPagePrompt();
                }
                case "empty" -> {
                    handoffRetry = HANDOFF_POLL_MILLIS;
                    if (receiveCurrentMacPage(peer, requested)) return;
                    if (requested) toast(R.string.handoff_no_page);
                }
                default -> {
                    handoffRetry = Math.min(120000, handoffRetry * 2);
                    if (requested) toast(R.string.handoff_connection_error);
                }
            }
            scheduleHandoffPoll(handoffRetry);
        });
        if (!started) {
            if (requested) toast(R.string.handoff_working);
            scheduleHandoffPoll(HANDOFF_POLL_MILLIS);
        }
    }

    private boolean receiveCurrentMacPage(MacHandoff.Pair peer, boolean requested) {
        if (!resumed || (!requested && data.active().privateTab)
                || android.os.SystemClock.elapsedRealtime() < automaticProbeAfter) return false;
        return handoff.current(peer, result -> {
            if (handoff.pair() != peer) return;
            if ("page".equals(result.status())) {
                automaticProbeAfter = 0;
                if (!result.url().equals(ignoredMacPage)) ignoredMacPage = null;
                boolean alreadyOpen = result.url().equals(data.active().url);
                if (!alreadyOpen && ignoredMacPage == null && (requested || !data.active().privateTab)) {
                    holdHandoffPage(result, true);
                } else if (automaticHandoff) {
                    clearHandoffPage();
                }
            } else if ("empty".equals(result.status())) {
                ignoredMacPage = null;
                if (automaticHandoff) clearHandoffPage();
            } else {
                // Older companions support explicit sends but have no current-tab endpoint.
                automaticProbeAfter = android.os.SystemClock.elapsedRealtime() + 60000;
            }
            if (requested && resumed) {
                if (handoffPage != null) showHandoffPagePrompt();
                else toast(R.string.handoff_no_page);
            }
            scheduleHandoffPoll(HANDOFF_POLL_MILLIS);
        });
    }

    private void showHandoffPagePrompt() {
        if (handoffPage == null) return;
        String url = handoffPage.url();
        SearchMenu prompt = newMenu(R.string.handoff_received)
                .detail(hostLabel(url));
        prompt.add("forward", R.string.handoff_open, () -> {
            if (handoffPage != null && url.equals(handoffPage.url())) openHandoffPage();
        });
        prompt.add("close", R.string.cancel, () -> { });
        prompt.show(popupAnchor());
    }

    private View popupAnchor() {
        if (menuButton.isShown()) return menuButton;
        return panelAnchor != null ? panelAnchor : stage;
    }

    private SettingsView.Palette palette() {
        return new SettingsView.Palette(surface, field, line, ink, muted, accent, tint, ripple);
    }

    private SearchMenu newMenu(int title) {
        return newMenu(getString(title));
    }

    private SearchMenu newMenu(String title) {
        return new SearchMenu(this, title, surface, line, ink, muted, accent, ripple);
    }

    private void confirm(View anchor, int title, String detail, String icon, int action, Runnable run) {
        SearchMenu menu = newMenu(title).detail(detail);
        menu.add(icon, action, run);
        menu.add("close", R.string.cancel, () -> { });
        menu.show(anchor);
    }

    private void showMenu() {
        if (panel == Panel.TABS) {
            showTabGroupMenu(popupAnchor());
            return;
        }
        BrowserData.Tab tab = data.active();
        SearchMenu menu = newMenu(R.string.menu);
        menu.add("plus", R.string.new_tab, () -> newTab(false));
        menu.add("private", R.string.new_private_tab, () -> newTab(true));
        if (isPage(tab) && tab.url.equals(pages.displayedUrl(tab))) {
            boolean googleVerification = pages.showingGoogleSearchVerification();
            if (googleVerification) {
                menu.detail(getString(R.string.auth_google_verification_detail));
                if (!tab.privateTab) {
                    menu.add("forward", R.string.auth_google_verification_open, pages::openInAnotherBrowser);
                }
            }
            if (pages.canGoBack()) menu.add("back", R.string.back, () -> pages.back());
            if (pages.canGoForward()) menu.add("forward", R.string.forward, () -> pages.forward());
            menu.add("reload", R.string.reload, pages::reload);
            menu.add("reader", R.string.reader, pages::reader);
            menu.add("search", R.string.find, this::findInPage);
            if (!tab.privateTab) {
                if (!googleVerification) menu.add("forward", R.string.auth_open_browser, pages::openInAnotherBrowser);
                menu.add("pin", tab.pinned ? R.string.unpin : R.string.pin, () -> togglePin(tab));
                menu.add("bookmark", data.bookmarked(tab.url) ? R.string.remove_bookmark : R.string.save_bookmark,
                        () -> data.toggleBookmark(tab));
                if (handoff.pair() != null && MacHandoff.validUrl(tab.url)) {
                    menu.add("handoff", R.string.handoff_send, () -> sendToMac(tab));
                }
            }
            menu.add("share", R.string.share, () -> share(tab.url));
            menu.add("copy", R.string.copy_link, () -> copy(tab));
            if (pages.blocking()) {
                menu.add("shield", pages.blockingCurrentSite() ? R.string.allow_on_site : R.string.block_on_site,
                        pages::toggleBlockingCurrentSite);
            }
        }
        if (!tab.privateTab) {
            addReopenItem(menu);
            if (data.spaces().size() > 1) menu.add("stack", R.string.select_space, () -> showSpacesMenu(menuButton));
            if (handoff.pair() != null) {
                menu.add("handoff", R.string.handoff_receive, () -> receiveFromMac(true));
            }
            menu.add("bookmark", R.string.saved, () -> showPanel(Panel.BOOKMARKS));
            menu.add("history", R.string.history, () -> showPanel(Panel.HISTORY));
            menu.add("download", R.string.downloads, this::openDownloads);
        }
        menu.add("settings", R.string.settings, () -> openSettings(SettingsView.Category.HOME));
        menu.showOverflow(menuButton);
    }

    private void showTabGroupMenu(View anchor) {
        SearchMenu menu = newMenu(R.string.tabs_menu);
        menu.add("plus", R.string.new_tab, () -> newGridTab(false, anchor));
        menu.add("private", R.string.new_private_tab, () -> newGridTab(true, anchor));
        boolean group = privateTabList;
        if (!group) {
            addReopenItem(menu);
            menu.add("stack", R.string.select_space, () -> showSpacesMenu(anchor));
            List<BrowserData.Tab> regular = data.tabsIn(false);
            boolean hasPins = regular.stream().anyMatch(tab -> tab.pinned);
            boolean hasUnpinned = regular.stream().anyMatch(tab -> !tab.pinned);
            if (hasPins && hasUnpinned) {
                menu.add("close", R.string.close_unpinned_tabs,
                        () -> confirm(anchor, R.string.close_unpinned_tabs,
                                getString(R.string.close_unpinned_tabs_prompt), "close",
                                R.string.close_unpinned_tabs, () -> closeTabGroup(false, false)));
            }
        }
        if (!data.tabsIn(group).isEmpty()) {
            int close = group ? R.string.close_private_tabs : R.string.close_regular_tabs;
            int destructive = Color.parseColor(dark ? "#FFC0B4" : "#A23C37");
            menu.add("close", getString(close), destructive,
                    () -> confirm(anchor, close, getString(R.string.close_tab_group_prompt), "close",
                            close, () -> closeTabGroup(group)));
        }
        menu.add("settings", R.string.settings, () -> openSettings(SettingsView.Category.HOME));
        menu.showOverflow(anchor);
    }

    private void showTabMenu(BrowserData.Tab tab, View anchor) {
        SearchMenu menu = newMenu(R.string.tab_menu);
        menu.add("forward", R.string.open_tab, () -> openGridTab(tab));
        if (isPage(tab)) {
            if (!tab.privateTab) {
                menu.add("pin", tab.pinned ? R.string.unpin : R.string.pin, () -> togglePin(tab));
            }
            menu.add("copy", R.string.copy_link, () -> copy(tab));
        }
        if (!tab.privateTab && data.spaces().size() > 1) {
            menu.add("stack", R.string.move_to_space, () -> showMoveTabMenu(tab, anchor));
        }
        int destructive = Color.parseColor(dark ? "#FFC0B4" : "#A23C37");
        menu.add("close", getString(R.string.close_tab), destructive, () -> closeTab(tab));
        menu.showOverflow(anchor);
    }

    private void togglePin(BrowserData.Tab tab) {
        if (tab.privateTab) return;
        tab.pinned = !tab.pinned;
        data.save();
        if (panel == Panel.TABS) refreshTabGrid();
    }

    private void copy(BrowserData.Tab tab) {
        ClipData clip = ClipData.newPlainText(readableTitle(tab), tab.url);
        if (tab.privateTab && Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            android.os.PersistableBundle extras = new android.os.PersistableBundle();
            extras.putBoolean(ClipDescription.EXTRA_IS_SENSITIVE, true);
            clip.getDescription().setExtras(extras);
        }
        getSystemService(ClipboardManager.class).setPrimaryClip(clip);
    }

    private void openDownloads() {
        try {
            startActivity(new Intent(DownloadManager.ACTION_VIEW_DOWNLOADS));
        } catch (ActivityNotFoundException error) {
            toast(R.string.downloads_unavailable);
        }
    }

    private void findInPage() {
        if (findField != null || editing) return;
        showPanel(Panel.PAGE);
        LinearLayout row = horizontal();
        row.setGravity(Gravity.CENTER_VERTICAL);
        row.setPadding(dp(9), dp(6), dp(5), dp(3));
        EditText query = new EditText(this) {
            @Override public boolean onKeyPreIme(int keyCode, KeyEvent event) {
                if (Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU && keyCode == KeyEvent.KEYCODE_BACK) {
                    if (event.getAction() == KeyEvent.ACTION_UP && !event.isCanceled()) {
                        post(() -> {
                            if (findField == this) closeFind();
                        });
                    }
                    return true;
                }
                return super.onKeyPreIme(keyCode, event);
            }
        };
        query.setHint(R.string.find);
        query.setHintTextColor(muted);
        query.setTextColor(ink);
        query.setTextSize(15);
        query.setPadding(dp(13), 0, dp(13), 0);
        query.setSingleLine(true);
        query.setImportantForAutofill(View.IMPORTANT_FOR_AUTOFILL_NO);
        query.setImeOptions(EditorInfo.IME_ACTION_SEARCH | EditorInfo.IME_FLAG_NO_PERSONALIZED_LEARNING);
        query.setBackground(round(field, 16, 0));
        query.addTextChangedListener(watch(() -> pages.find(query.getText().toString())));
        query.setOnEditorActionListener((view, action, event) -> {
            if (action == EditorInfo.IME_ACTION_SEARCH) {
                pages.findNext(true);
                getSystemService(InputMethodManager.class).hideSoftInputFromWindow(query.getWindowToken(), 0);
                return true;
            }
            return false;
        });
        row.addView(query, new LinearLayout.LayoutParams(0, dp(48), 1));
        row.addView(button("up", R.string.previous_match, accent, v -> pages.findNext(false)),
                new LinearLayout.LayoutParams(dp(48), dp(48)));
        row.addView(button("down", R.string.next_match, accent, v -> pages.findNext(true)),
                new LinearLayout.LayoutParams(dp(48), dp(48)));
        row.addView(button("close", R.string.done, muted, v -> closeFind()),
                new LinearLayout.LayoutParams(dp(48), dp(48)));
        row.setTag("find");
        dock.addView(row, 1, new LinearLayout.LayoutParams(MATCH, WRAP));
        findField = query;
        syncBack();
        MotionUi.appear(row, 0, dp(7), 195);
        dockControls.setVisibility(View.GONE);
        requestKeyboard(query);
    }

    private boolean closeFind() {
        return closeFind(true);
    }

    private boolean closeFind(boolean hideKeyboard) {
        View row = dock.findViewWithTag("find");
        if (row == null) return false;
        if (pendingKeyboard == findField) pendingKeyboard = null;
        if (hideKeyboard) getSystemService(InputMethodManager.class).hideSoftInputFromWindow(row.getWindowToken(), 0);
        dock.removeView(row);
        findField = null;
        dockControls.setVisibility(View.VISIBLE);
        pages.clearFind();
        syncBack();
        return true;
    }

    private void share(String url) {
        Intent send = new Intent(Intent.ACTION_SEND)
                .setType("text/plain")
                .putExtra(Intent.EXTRA_TEXT, url);
        startActivity(Intent.createChooser(send, getString(R.string.share)));
    }

    @Override public void changed(BrowserData.Tab tab, boolean historyCommit) {
        if (!data.tabs.contains(tab)) return;
        if (!tab.privateTab) {
            uiHandler.removeCallbacks(saveBrowserState);
            if (!historyCommit || !data.visit(tab)) uiHandler.postDelayed(saveBrowserState, 300);
        }
        if (tab == data.active()) {
            updateDock();
            scheduleTabPreview(tab);
        }
        if (tabGrid != null) tabGrid.pageChanged(tab);
    }

    @Override public void progress(BrowserData.Tab tab, int percent) {
        if (tab != data.active()) return;
        if (settings.loadingLine) progressBar.setScaleX(percent > 0 && percent < 100 ? percent / 100f : 0f);
        if (percent == 100) scheduleTabPreview(tab);
    }

    @Override public void pageScrolled(BrowserData.Tab tab) {
        scheduleTabPreview(tab);
    }

    @Override public void openTab(String url) {
        if (!isWebUrl(url)) return;
        closeFind();
        stopEditing();
        showPanel(Panel.PAGE);
        data.add(url, true, data.active().privateTab);
        showActive();
    }

    @Override public void pageContextMenu(String host, PageEngine.ContextTarget link, PageEngine.ContextTarget image) {
        String title = data.active().privateTab ? getString(R.string.private_tab) : host;
        SearchMenu menu = newMenu(title);
        if (link != null) {
            menu.add("stack", R.string.page_open_in_tab, link.open());
            menu.add("copy", R.string.page_copy_link, link.copy());
        }
        if (image != null) {
            menu.add("themes", R.string.page_open_image_in_tab, image.open());
            menu.add("copy", R.string.page_copy_image_address, image.copy());
            if (image.download() != null) menu.add("download", R.string.page_download_image, image.download());
        }
        menu.showContext(popupAnchor());
    }

    @Override public void message(String text) {
        Toast.makeText(this, text, Toast.LENGTH_SHORT).show();
    }

    @Override public void download(String url, String userAgent, String disposition, String mimeType) {
        prepareDownload(url, userAgent, disposition, mimeType, false);
    }

    @Override public void downloadImage(String url, String userAgent) {
        prepareDownload(url, userAgent, null, null, true);
    }

    private void prepareDownload(String url, String userAgent, String disposition, String mimeType, boolean image) {
        BrowserData.Tab tab = data.active();
        if (!isWebUrl(url) || tab.privateTab || !resumed || panel != Panel.PAGE) return;
        String origin = pages.displayedUrl(tab);
        String cleaned = URLUtil.guessFileName(url, disposition, mimeType)
                .replaceAll("[\\\\/\\p{Cc}\\p{Cf}]", "_").trim();
        boolean reserved = cleaned.isEmpty() || cleaned.equals(".") || cleaned.equals("..");
        final String filename = reserved || cleaned.getBytes(java.nio.charset.StandardCharsets.UTF_8).length > 240
                ? "download" : cleaned;
        boolean imageNeedsType = image && Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q
                && filename.endsWith(".bin");
        Runnable start = () -> {
            if (resumed && panel == Panel.PAGE && data.active() == tab
                    && TextUtils.equals(origin, pages.displayedUrl(tab))) {
                if (imageNeedsType && Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                    String baseName = filename.substring(0, filename.length() - 4);
                    boolean started = ImageDownload.start(this, url, userAgent, baseName.isEmpty() ? "image" : baseName);
                    toast(started ? R.string.download_started : R.string.download_failed);
                } else {
                    startDownload(url, userAgent, mimeType, filename);
                }
            }
        };
        if (!settings.confirmDownloads) start.run();
        else confirm(popupAnchor(), R.string.download_action, imageNeedsType ? getString(R.string.page_download_image_prompt)
                        : getString(R.string.download_prompt, filename),
                "download", R.string.download_action, start);
    }

    private void startDownload(String url, String userAgent, String mimeType, String filename) {
        try {
            DownloadManager.Request request = new DownloadManager.Request(Uri.parse(url));
            request.setNotificationVisibility(DownloadManager.Request.VISIBILITY_VISIBLE_NOTIFY_COMPLETED);
            request.setTitle(filename);
            if (!TextUtils.isEmpty(userAgent)) request.addRequestHeader("User-Agent", userAgent);
            if (!TextUtils.isEmpty(mimeType)) request.setMimeType(mimeType);
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                request.setDestinationInExternalPublicDir(Environment.DIRECTORY_DOWNLOADS, filename);
            } else {
                request.setDestinationInExternalFilesDir(this, Environment.DIRECTORY_DOWNLOADS, filename);
            }
            getSystemService(DownloadManager.class).enqueue(request);
            toast(R.string.download_started);
        } catch (IllegalArgumentException | IllegalStateException | SecurityException error) {
            toast(R.string.download_failed);
        }
    }

    @Override protected void onPause() {
        super.onPause();
        resumed = false;
        gridEntryFrame = null;
        updateHomeIconMotion();
        clearTabMorph();
        clearPanelDeparture();
        finishGroupSlide();
        resetTabGridShortcut();
        cancelTabPreview();
        uiHandler.removeCallbacks(pollHandoff);
        uiHandler.removeCallbacks(expireHandoff);
        uiHandler.removeCallbacks(clearHistoryIfDue);
        if (pages != null) pages.pause();
        uiHandler.removeCallbacks(saveBrowserState);
        if (data != null) data.save();
    }

    @Override protected void onStop() {
        if (pages != null) pages.setBackgrounded(true);
        super.onStop();
    }

    @Override protected void onStart() {
        super.onStart();
        if (pages != null) pages.setBackgrounded(false);
    }

    @Override protected void onResume() {
        super.onResume();
        if (pages == null) return;
        StartingScreen.remember(this, settings);
        resumed = true;
        pages.resume();
        scheduleTabPreview(data.active());
        updateHomeIconMotion();
        scheduleHistoryAutoClear();
        scheduleHandoffExpiry();
        scheduleHandoffPoll(1000);
    }

    @Override public void onWindowFocusChanged(boolean hasFocus) {
        super.onWindowFocusChanged(hasFocus);
        if (hasFocus && pendingKeyboard != null) pendingKeyboard.post(this::showPendingKeyboard);
        if (hasFocus && pages != null) scheduleTabPreview(data.active());
        updateHomeIconMotion();
    }

    @Override protected void onDestroy() {
        stopSearchMotion();
        stopPagePlusMotion();
        if (homeIconMotion != null) homeIconMotion.setActive(false);
        clearTabMorph();
        clearPanelDeparture();
        finishGroupSlide();
        resetTabGridShortcut();
        uiHandler.removeCallbacks(idleTabPreview);
        uiHandler.removeCallbacks(saveBrowserState);
        uiHandler.removeCallbacks(clearHistoryIfDue);
        uiHandler.removeCallbacks(pollHandoff);
        uiHandler.removeCallbacks(expireHandoff);
        if (handoff != null) handoff.close();
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R && browserIme != null) browserIme.detach();
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU && browserBack != null) {
            browserBack.intercept(false, false);
        }
        if (pages != null) pages.destroy(!isChangingConfigurations());
        tabPreviews.clear();
        super.onDestroy();
    }

    @SuppressWarnings("deprecation")
    @Override public void onTrimMemory(int level) {
        super.onTrimMemory(level);
        if (level < android.content.ComponentCallbacks2.TRIM_MEMORY_RUNNING_LOW) return;
        gridEntryFrame = null;
        tabPreviews.clear();
        if (pages != null) pages.trimMemory();
        if (tabGrid != null) tabGrid.refreshPreviews();
    }

    // The platform dispatcher above handles Back on API 33 and newer.
    @android.annotation.SuppressLint("GestureBackNavigation")
    @SuppressWarnings("deprecation")
    @Override public void onBackPressed() {
        if (!handleBack()) super.onBackPressed();
    }

    private boolean handleBack() {
        return handleBack(true);
    }

    private boolean handleBack(boolean hideKeyboard) {
        if (pages == null) return false;
        if (closeFind(hideKeyboard)) return true;
        if (editing) {
            stopEditing(hideKeyboard);
            return true;
        }
        if (tabGrid != null && tabGrid.dismissSearch(hideKeyboard)) return true;
        if (tabGrid != null && !tabGrid.query().isEmpty()) {
            tabGrid.setQuery("");
            return true;
        }
        if (panel != Panel.PAGE) {
            if (panel == Panel.SETTINGS && category != SettingsView.Category.HOME) {
                openSettings(SettingsView.Category.HOME);
            } else {
                showPanel(Panel.PAGE);
            }
            return true;
        }
        if (pages.back()) return true;
        BrowserData.Tab tab = data.active();
        if (!isPage(tab)) return false;

        cancelTabPreview();
        clearTabMorph();
        clearPanelDeparture();
        if (tab.pinned) {
            // Going to the start page should not erase a pinned site's address.
            data.selectStartTabInCurrentSpace();
        } else {
            pages.returnToStart(tab);
            tabPreviews.remove(tab);
        }
        showActive(false);
        MotionUi.pageIn(landingWordmark, 0, dp(8), false);
        return true;
    }

    private void syncBack() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU && browserBack != null) {
            // Handle browser-owned fields before the IME. A cancelled predictive gesture
            // must leave focus, the current query and the keyboard together.
            boolean browserInput = editing || findField != null || panel == Panel.TABS;
            browserBack.intercept(browserInput || panel != Panel.PAGE || isPage(data.active()), browserInput);
        }
    }

    private View backSurface() {
        if (pendingGridCapture != null) cancelTabPreview();
        clearTabMorph();
        clearPanelDeparture();
        if (editing || (browserIme != null && browserIme.hasVisibleKeyboard() && focusedBackInput() != null)) {
            return null;
        }
        if (findField != null) return (View) findField.getParent();
        if (tabGrid != null && tabGrid.hasActiveSearch()) return tabGrid.searchSurface();
        if (panel == Panel.SETTINGS && category != SettingsView.Category.HOME) return sheet.getChildAt(0);
        if (panel != Panel.PAGE) return sheet;
        return isPage(data.active()) ? web : null;
    }

    private View focusedBackInput() {
        if (editing && address.hasFocus()) return address;
        if (findField != null && findField.hasFocus()) return findField;
        return tabGrid == null ? null : tabGrid.focusedSearch();
    }

    private EntryRow entryRow(String title, String subtitle, Runnable action) {
        EntryRow row = new EntryRow(Color.TRANSPARENT);
        row.bind(title, subtitle, action);
        return row;
    }

    private final class EntryRow extends LinearLayout {
        private final TextView badge, headline, detail;
        private Glyph remove;

        EntryRow(int background) {
            super(MainActivity.this);
            setGravity(Gravity.CENTER_VERTICAL);
            setMinimumHeight(dp(58));
            setPadding(dp(10), dp(7), dp(9), dp(7));
            if (background == Color.TRANSPARENT) {
                setBackground(clickable(background, 15));
            } else {
                setBackground(new RippleDrawable(ColorStateList.valueOf(ripple), round(background, 15, line),
                        round(Color.WHITE, 15, 0)));
            }
            setFocusable(true);
            MotionUi.press(this);

            badge = label("", 15, accent);
            badge.setTypeface(Typeface.create("sans-serif-medium", Typeface.NORMAL));
            badge.setGravity(Gravity.CENTER);
            badge.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);
            badge.setBackground(round(field, 10, 0));
            addView(badge, new LinearLayout.LayoutParams(dp(34), dp(34)));

            LinearLayout text = vertical();
            LinearLayout.LayoutParams textParams = new LinearLayout.LayoutParams(0, WRAP, 1);
            textParams.setMarginStart(dp(11));
            addView(text, textParams);
            headline = label("", 15, ink);
            headline.setTypeface(Typeface.create("sans-serif-medium", Typeface.NORMAL));
            headline.setSingleLine(true);
            headline.setEllipsize(TextUtils.TruncateAt.END);
            text.addView(headline);
            detail = label("", 12, muted);
            detail.setSingleLine(true);
            detail.setEllipsize(TextUtils.TruncateAt.MIDDLE);
            text.addView(detail);
        }

        String bind(String title, String subtitle, Runnable action) {
            String safeTitle = TextUtils.isEmpty(title) ? subtitle : title;
            String initial = safeTitle.isEmpty() ? "·" : safeTitle.substring(0, safeTitle.offsetByCodePoints(0, 1));
            badge.setText(initial.toUpperCase(java.util.Locale.ROOT));
            headline.setText(safeTitle);
            detail.setText(subtitle);
            detail.setVisibility(!TextUtils.isEmpty(subtitle) && !safeTitle.equals(subtitle) ? VISIBLE : GONE);
            setOnClickListener(v -> action.run());
            return safeTitle;
        }

        void bindRemove(int description, String title, Runnable action) {
            bindRemove(getString(description, title), action);
        }

        void bindRemove(String description, Runnable action) {
            if (remove == null) {
                remove = button("close", description, muted, v -> action.run());
                addView(remove, new LinearLayout.LayoutParams(dp(48), dp(48)));
            } else {
                remove.setOnClickListener(v -> action.run());
                remove.setContentDescription(description);
                remove.setTooltipText(description);
            }
        }
    }

    private TextView section(int text) {
        TextView label = label(getString(text), 14, muted);
        label.setTypeface(Typeface.create("sans-serif-medium", Typeface.NORMAL));
        label.setPadding(dp(4), dp(11), dp(4), dp(11));
        return label;
    }

    private TextView actionLabel(int text, Runnable action) {
        return actionLabel(text, view -> action.run());
    }

    private TextView actionLabel(int text, View.OnClickListener action) {
        TextView label = label(getString(text), 15, accent);
        label.setGravity(Gravity.CENTER_VERTICAL);
        label.setPadding(dp(14), 0, dp(14), 0);
        label.setMinHeight(dp(52));
        label.setBackground(clickable(surface, 15));
        label.setOnClickListener(action);
        MotionUi.press(label);
        return label;
    }

    private void addCard(LinearLayout list, View card) {
        LinearLayout.LayoutParams params = new LinearLayout.LayoutParams(MATCH, WRAP);
        params.bottomMargin = dp(6);
        list.addView(card, params);
    }

    private Glyph button(String shape, int description, int color, View.OnClickListener action) {
        return button(shape, getString(description), color, action);
    }

    private Glyph button(String shape, String description, int color, View.OnClickListener action) {
        Glyph button = new Glyph(this, shape, color);
        button.setContentDescription(description);
        button.setTooltipText(description);
        button.setBackground(clickable(Color.TRANSPARENT, 15));
        button.setFocusable(true);
        button.setOnClickListener(action);
        MotionUi.press(button);
        return button;
    }

    private static boolean isWebUrl(String raw) {
        return BrowserData.isPage(raw);
    }

    private static boolean isPage(BrowserData.Tab tab) {
        return tab != null && isWebUrl(tab.url);
    }

    private String readableTitle(BrowserData.Tab tab) {
        if (!isPage(tab)) return getString(tab.privateTab ? R.string.private_tab : R.string.new_tab);
        return TextUtils.isEmpty(tab.title) ? hostLabel(tab.url) : tab.title;
    }

    private static String hostLabel(String raw) {
        String host = addressHost(raw, true);
        return raw.regionMatches(true, 0, "http:", 0, 5) ? "http://" + host : host;
    }

    private static String addressHost(String raw, boolean includePort) {
        Uri url = Uri.parse(raw);
        String host = url.getHost();
        if (host == null) return raw;
        int port = includePort ? url.getPort() : -1;
        String scheme = url.getScheme();
        String portLabel = port < 0 || port == 443 && "https".equals(scheme)
                || port == 80 && "http".equals(scheme) ? "" : ":" + port;
        return host + portLabel;
    }

    private LinearLayout vertical() {
        LinearLayout layout = new LinearLayout(this);
        layout.setOrientation(LinearLayout.VERTICAL);
        return layout;
    }

    private LinearLayout horizontal() {
        return new LinearLayout(this);
    }

    private TextView label(String value, int size, int color) {
        TextView text = new TextView(this);
        text.setText(value);
        text.setTextSize(size);
        text.setTextColor(color);
        return text;
    }

    private GradientDrawable round(int fill, int radius, int stroke) {
        GradientDrawable background = new GradientDrawable();
        background.setColor(fill);
        background.setCornerRadius(dp(radius));
        if (stroke != 0) background.setStroke(dp(1), stroke);
        return background;
    }

    private RippleDrawable clickable(int fill, int radius) {
        return new RippleDrawable(ColorStateList.valueOf(ripple), round(fill, radius, 0),
                round(Color.WHITE, radius, 0));
    }

    private int dp(int value) {
        return Math.round(value * getResources().getDisplayMetrics().density);
    }

    private void toast(int message) {
        Toast.makeText(this, message, Toast.LENGTH_SHORT).show();
    }

    private static TextWatcher watch(Runnable action) {
        return new TextWatcher() {
            @Override public void beforeTextChanged(CharSequence s, int start, int count, int after) { }
            @Override public void onTextChanged(CharSequence s, int start, int before, int count) { }
            @Override public void afterTextChanged(Editable s) { action.run(); }
        };
    }
}
