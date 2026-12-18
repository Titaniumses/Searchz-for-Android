package app.searchbridge.browser;

import android.animation.ValueAnimator;
import android.app.Activity;
import android.content.res.ColorStateList;
import android.content.res.Configuration;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.ColorFilter;
import android.graphics.Insets;
import android.graphics.Paint;
import android.graphics.PixelFormat;
import android.graphics.Typeface;
import android.graphics.drawable.Drawable;
import android.graphics.drawable.GradientDrawable;
import android.graphics.drawable.RippleDrawable;
import android.graphics.drawable.TransitionDrawable;
import android.os.Build;
import android.os.Bundle;
import android.text.SpannableString;
import android.text.Spanned;
import android.text.style.ForegroundColorSpan;
import android.text.style.RelativeSizeSpan;
import android.view.Gravity;
import android.view.View;
import android.view.WindowInsets;
import android.view.WindowInsetsController;
import android.widget.CheckBox;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.RadioButton;
import android.widget.RadioGroup;
import android.widget.ScrollView;
import android.widget.Space;
import android.widget.Switch;
import android.widget.TextView;

import androidx.webkit.WebViewFeature;

import java.util.List;
import java.util.function.Consumer;
import java.util.function.IntFunction;

import static android.view.ViewGroup.LayoutParams.MATCH_PARENT;
import static android.view.ViewGroup.LayoutParams.WRAP_CONTENT;

final class OnboardingView extends FrameLayout {
    interface Listener {
        void finish(Choices choices, boolean setUpHandoff);
    }

    record Choices(boolean recordHistory, boolean dark, String searchEngine, boolean blockAds,
                   boolean blockThirdPartyCookies, boolean removeClickTrackers, boolean preferHttps,
                   AppSettings.Look look, AppSettings.Accent accent, boolean darkPages, boolean toolbarAtTop,
                   boolean newTabsPrivate, PageRefreshRate pageRefreshRate) { }

    private enum Step {
        HISTORY(R.string.welcome_title), APPEARANCE(R.string.settings_appearance),
        SEARCH(R.string.search_engine), PRIVACY(R.string.settings_privacy), HANDOFF(R.string.handoff_title);

        final int title;

        Step(int title) {
            this.title = title;
        }
    }

    private static final Step[] STEPS = Step.values();
    private static final AppSettings.Look[] DARK_LOOKS = {
            AppSettings.Look.DARK, AppSettings.Look.OCEAN, AppSettings.Look.AMOLED
    };
    private static final AppSettings.Look[] LIGHT_LOOKS = {
            AppSettings.Look.LIGHT, AppSettings.Look.PARCHMENT, AppSettings.Look.GLACIER
    };
    private static final AppSettings.Accent[] ACCENTS = {
            AppSettings.Accent.SEARCH, AppSettings.Accent.GRAPHITE,
            AppSettings.Accent.INDIGO, AppSettings.Accent.COPPER
    };
    private static final Typeface SERIF = Typeface.create("serif", Typeface.NORMAL);
    private static final Typeface MEDIUM = Typeface.create("sans-serif-medium", Typeface.NORMAL);

    private final Listener listener;
    private final LinearLayout column;
    private final boolean chooseRefreshRate;
    private ScrollView scroll;
    private AppSettings.Chrome colors;
    private int accentInk, accentWash, page, animatedChoice;
    private AppSettings.Look lightLook = AppSettings.Look.LIGHT;
    private AppSettings.Look darkLook = AppSettings.Look.DARK;
    private AppSettings.Accent accent = AppSettings.Accent.SEARCH;
    private boolean dark = true;
    private boolean darkPages = true;
    private boolean toolbarAtTop;
    private PageRefreshRate pageRefreshRate;
    private boolean recordHistory;
    private String engine = BrowserData.DEFAULT_ENGINE;
    private boolean blockAds = true;
    private boolean blockThirdPartyCookies = true;
    private boolean removeClickTrackers = true;
    private boolean preferHttps = true;
    private boolean newTabsPrivate;
    private boolean finished;

    OnboardingView(Activity context, Bundle restored, Listener listener) {
        super(context);
        this.listener = listener;
        List<PageRefreshRate> rates = PageRefreshRate.available(context);
        chooseRefreshRate = rates.contains(PageRefreshRate.HZ_60) && rates.contains(PageRefreshRate.HZ_120);
        pageRefreshRate = rates.contains(PageRefreshRate.HZ_120) ? PageRefreshRate.HZ_120 : PageRefreshRate.SYSTEM;
        restore(restored);
        column = new LinearLayout(context) {
            @Override protected void onMeasure(int width, int height) {
                super.onMeasure(MeasureSpec.makeMeasureSpec(Math.min(dp(568), MeasureSpec.getSize(width)),
                        MeasureSpec.EXACTLY), height);
            }
        };
        column.setOrientation(LinearLayout.VERTICAL);
        column.setPaddingRelative(dp(24), 0, dp(24), 0);
        addView(column, new FrameLayout.LayoutParams(MATCH_PARENT, MATCH_PARENT, Gravity.CENTER_HORIZONTAL));

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            setOnApplyWindowInsetsListener((view, insets) -> {
                Insets edges = insets.getInsets(WindowInsets.Type.systemBars() | WindowInsets.Type.displayCutout());
                view.setPadding(edges.left, edges.top, edges.right, edges.bottom);
                return insets;
            });
        }
        render(0, 0);
    }

    @Override protected void onAttachedToWindow() {
        super.onAttachedToWindow();
        requestApplyInsets();
        updateSystemBarIcons();
    }

    boolean isDark() {
        return dark;
    }

    boolean goBack() {
        if (page == 0) return false;
        page--;
        render(-1, 0);
        return true;
    }

    Bundle state() {
        Bundle state = new Bundle();
        state.putInt("step", page);
        state.putBoolean("dark", dark);
        state.putBoolean("dark_pages", darkPages);
        state.putBoolean("toolbar_at_top", toolbarAtTop);
        state.putBoolean("use_60_hz", pageRefreshRate == PageRefreshRate.HZ_60);
        state.putInt("light_look", lightLook.ordinal());
        state.putInt("dark_look", darkLook.ordinal());
        state.putInt("accent", accent.ordinal());
        state.putBoolean("record_history", recordHistory);
        state.putString("engine", engine);
        state.putBoolean("block_ads", blockAds);
        state.putBoolean("block_cookies", blockThirdPartyCookies);
        state.putBoolean("strip_trackers", removeClickTrackers);
        state.putBoolean("https", preferHttps);
        state.putBoolean("new_tabs_private", newTabsPrivate);
        return state;
    }

    private void restore(Bundle state) {
        if (state == null) return;
        page = Math.max(0, Math.min(STEPS.length - 1, state.getInt("step")));
        dark = state.getBoolean("dark", dark);
        darkPages = state.getBoolean("dark_pages", darkPages);
        toolbarAtTop = state.getBoolean("toolbar_at_top", toolbarAtTop);
        if (chooseRefreshRate && state.getBoolean("use_60_hz")) pageRefreshRate = PageRefreshRate.HZ_60;
        lightLook = AppSettings.Look.values()[state.getInt("light_look", lightLook.ordinal())];
        darkLook = AppSettings.Look.values()[state.getInt("dark_look", darkLook.ordinal())];
        accent = AppSettings.Accent.values()[state.getInt("accent", accent.ordinal())];
        recordHistory = state.getBoolean("record_history", recordHistory);
        engine = state.getString("engine", engine);
        blockAds = state.getBoolean("block_ads", blockAds);
        blockThirdPartyCookies = state.getBoolean("block_cookies", blockThirdPartyCookies);
        removeClickTrackers = state.getBoolean("strip_trackers", removeClickTrackers);
        preferHttps = state.getBoolean("https", preferHttps);
        newTabsPrivate = state.getBoolean("new_tabs_private", newTabsPrivate);
    }

    private AppSettings.Look look() {
        return dark ? darkLook : lightLook;
    }

    private void finish(boolean setUpHandoff) {
        if (finished) return;
        finished = true;
        listener.finish(new Choices(recordHistory, dark, engine, blockAds, blockThirdPartyCookies,
                removeClickTrackers, preferHttps, look(), accent, darkPages, toolbarAtTop, newTabsPrivate,
                pageRefreshRate),
                setUpHandoff);
    }

    private void next() {
        if (page == STEPS.length - 1) {
            finish(false);
        } else {
            page++;
            render(1, 0);
        }
    }

    private void repaint(int selectedLabel) {
        animatedChoice = selectedLabel;
        render(0, scroll.getScrollY());
        animatedChoice = 0;
    }

    private void render(int direction, int offset) {
        colors = AppSettings.chrome(look(), dark);
        accentInk = dark ? accent.darkInk : accent.lightInk;
        accentWash = dark ? accent.darkWash : accent.lightWash;
        setBackgroundColor(colors.paper());
        if (isAttachedToWindow()) updateSystemBarIcons();
        column.removeAllViews();

        column.addView(header(), new LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT));
        scroll = new ScrollView(getContext());
        scroll.setVerticalScrollBarEnabled(false);
        scroll.setFillViewport(true);
        LinearLayout content = vertical();
        content.setPadding(0, dp(23), 0, dp(18));
        scroll.addView(content, new ScrollView.LayoutParams(MATCH_PARENT, WRAP_CONTENT));
        column.addView(scroll, new LinearLayout.LayoutParams(MATCH_PARENT, 0, 1));
        Step current = STEPS[page];
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) scroll.setAccessibilityPaneTitle(getResources().getText(current.title));
        TextView title = text(getResources().getText(current.title), 34, colors.ink());
        title.setTypeface(SERIF);
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) title.setAccessibilityHeading(true);
        add(content, title, 0);
        switch (current) {
            case HISTORY -> history(content);
            case APPEARANCE -> appearance(content);
            case SEARCH -> search(content);
            case PRIVACY -> privacy(content);
            case HANDOFF -> handoff(content);
        }
        column.addView(footer(), new LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT));
        if (offset > 0) {
            ScrollView currentScroll = scroll;
            currentScroll.post(() -> currentScroll.scrollTo(0, offset));
        } else if (direction != 0) {
            int sign = getLayoutDirection() == LAYOUT_DIRECTION_RTL ? -direction : direction;
            MotionUi.appear(content, dp(15 * sign), 0, 205);
        }
    }

    private LinearLayout header() {
        LinearLayout header = vertical();
        header.setPadding(0, dp(12), 0, dp(7));
        LinearLayout brand = horizontal();
        ImageView mark = new ImageView(getContext());
        mark.setImageResource(R.mipmap.ic_searchz);
        mark.setImportantForAccessibility(IMPORTANT_FOR_ACCESSIBILITY_NO);
        brand.addView(mark, new LinearLayout.LayoutParams(dp(35), dp(35)));
        TextView name = text(getResources().getText(R.string.app_name), 20, colors.ink());
        name.setTypeface(MEDIUM);
        LinearLayout.LayoutParams nameParams = new LinearLayout.LayoutParams(0, WRAP_CONTENT, 1);
        nameParams.setMarginStart(dp(8));
        brand.addView(name, nameParams);
        TextView count = text(getResources().getString(R.string.welcome_step, page + 1, STEPS.length), 13, colors.muted());
        count.setGravity(Gravity.END);
        brand.addView(count, new LinearLayout.LayoutParams(WRAP_CONTENT, WRAP_CONTENT));
        add(header, brand, 0);

        LinearLayout progress = horizontal();
        progress.setImportantForAccessibility(IMPORTANT_FOR_ACCESSIBILITY_NO);
        for (int i = 0; i < STEPS.length; i++) {
            View markProgress = new View(getContext());
            markProgress.setBackground(shape(i <= page ? accentInk : colors.line(), 2));
            LinearLayout.LayoutParams params = new LinearLayout.LayoutParams(0, dp(3), 1);
            if (i > 0) params.setMarginStart(dp(5));
            progress.addView(markProgress, params);
        }
        add(header, progress, 10);
        return header;
    }

    private LinearLayout footer() {
        LinearLayout footer = horizontal();
        footer.setGravity(Gravity.BOTTOM);
        footer.setPadding(0, dp(8), 0, dp(14));
        boolean rtl = getLayoutDirection() == LAYOUT_DIRECTION_RTL;
        if (page > 0) {
            LinearLayout previous = action(R.string.back, rtl ? "forward" : "back", true, false, this::goBack);
            footer.addView(previous, new LinearLayout.LayoutParams(0, WRAP_CONTENT, 1));
        }
        LinearLayout forward = action(page == STEPS.length - 1 ? R.string.welcome_finish : R.string.welcome_next,
                rtl ? "back" : "forward", false, true, this::next);
        LinearLayout.LayoutParams next = new LinearLayout.LayoutParams(0, WRAP_CONTENT, 1);
        if (page > 0) next.setMarginStart(dp(9));
        footer.addView(forward, next);
        return footer;
    }

    private void history(LinearLayout content) {
        description(content, R.string.welcome_history_summary);
        check(content, R.string.privacy_record_history, R.string.welcome_history_detail,
                recordHistory, checked -> recordHistory = checked);
        if (chooseRefreshRate) {
            section(content, R.string.settings_page_refresh_rate);
            LinearLayout rates = segmentedRow();
            option(rates, R.string.settings_refresh_rate_60, pageRefreshRate == PageRefreshRate.HZ_60,
                    () -> choosePageRefreshRate(PageRefreshRate.HZ_60));
            option(rates, R.string.settings_refresh_rate_120, pageRefreshRate == PageRefreshRate.HZ_120,
                    () -> choosePageRefreshRate(PageRefreshRate.HZ_120));
            add(content, rates, 0);
        }
    }

    private void choosePageRefreshRate(PageRefreshRate rate) {
        if (pageRefreshRate == rate) return;
        pageRefreshRate = rate;
        repaint(rate.label);
    }

    private void appearance(LinearLayout content) {
        description(content, R.string.welcome_appearance_summary);
        LinearLayout preview = horizontal();
        preview.setPaddingRelative(dp(13), 0, dp(12), 0);
        preview.setMinimumHeight(dp(52));
        preview.setBackground(card(colors.field(), colors.line()));
        preview.setImportantForAccessibility(IMPORTANT_FOR_ACCESSIBILITY_NO_HIDE_DESCENDANTS);
        Glyph loupe = new Glyph(getContext(), "search", accentInk);
        preview.addView(loupe, new LinearLayout.LayoutParams(dp(30), dp(37)));
        TextView hint = text(getResources().getText(R.string.address), 14, colors.muted());
        preview.addView(hint, new LinearLayout.LayoutParams(0, WRAP_CONTENT, 1));
        add(content, preview, 17);

        section(content, R.string.settings_toolbar_position);
        LinearLayout placement = segmentedRow();
        option(placement, R.string.settings_toolbar_top, toolbarAtTop, () -> chooseToolbarPosition(true));
        option(placement, R.string.settings_toolbar_bottom, !toolbarAtTop, () -> chooseToolbarPosition(false));
        add(content, placement, 0);

        LinearLayout modeCard = vertical();
        modeCard.setBackground(card(colors.surface(), colors.line()));
        modeCard.setPaddingRelative(dp(7), dp(7), dp(7), dp(3));
        LinearLayout modes = segmentedRow();
        option(modes, R.string.look_light, !dark, () -> chooseMode(false));
        option(modes, R.string.look_dark, dark, () -> chooseMode(true));
        add(modeCard, modes, 0);
        add(modeCard, switchOption(R.string.settings_darken_pages, R.string.settings_darken_pages_detail,
                darkPages, true, value -> darkPages = value), 1);
        add(content, modeCard, 13);

        section(content, R.string.settings_theme);
        Configuration config = getResources().getConfiguration();
        int availableWidth = Math.min(config.screenWidthDp, 568) - 48;
        boolean narrow = availableWidth < 242 || config.fontScale >= 1.55f;
        int themeColumns = narrow ? 1 : availableWidth >= 309 * config.fontScale ? 3 : 2;
        AppSettings.Look[] looks = dark ? DARK_LOOKS : LIGHT_LOOKS;
        addPaletteGrid(content, looks.length, themeColumns, index -> {
            AppSettings.Look choice = looks[index];
            return paletteTile(choice.label, look() == choice, themeColumns == 1, themeSample(choice),
                    () -> chooseLook(choice));
        });
        section(content, R.string.settings_accent);
        boolean inlineAccents = narrow || availableWidth >= 382 * config.fontScale;
        addPaletteGrid(content, ACCENTS.length, narrow ? 1 : 2, index -> {
            AppSettings.Accent choice = ACCENTS[index];
            View sample = new View(getContext());
            sample.setBackground(card(dark ? choice.darkInk : choice.lightInk, colors.line()));
            return paletteTile(choice.label, choice == accent, inlineAccents, sample, () -> {
                if (accent == choice) return;
                accent = choice;
                repaint(choice.label);
            });
        });
    }

    private void chooseToolbarPosition(boolean atTop) {
        if (toolbarAtTop == atTop) return;
        toolbarAtTop = atTop;
        repaint(atTop ? R.string.settings_toolbar_top : R.string.settings_toolbar_bottom);
    }

    private void chooseLook(AppSettings.Look choice) {
        if (look() == choice) return;
        if (dark) darkLook = choice;
        else lightLook = choice;
        repaint(choice.label);
    }

    private void addPaletteGrid(LinearLayout content, int count, int columns, IntFunction<View> tileAt) {
        for (int first = 0; first < count; first += columns) {
            LinearLayout row = horizontal();
            row.setGravity(Gravity.TOP);
            for (int columnIndex = 0; columnIndex < columns; columnIndex++) {
                int index = first + columnIndex;
                View tile = index < count ? tileAt.apply(index) : new Space(getContext());
                LinearLayout.LayoutParams params = new LinearLayout.LayoutParams(0, MATCH_PARENT, 1);
                if (columnIndex != 0) params.setMarginStart(dp(8));
                row.addView(tile, params);
            }
            add(content, row, first == 0 ? 0 : 8);
        }
    }

    private View themeSample(AppSettings.Look appearance) {
        AppSettings.Chrome palette = AppSettings.chrome(appearance, appearance.usesDark(dark));
        LinearLayout sample = vertical();
        sample.setGravity(Gravity.CENTER_VERTICAL);
        sample.setPaddingRelative(dp(8), dp(6), dp(8), dp(6));
        sample.setBackground(card(palette.paper(), palette.line()));
        View addressBar = new View(getContext());
        addressBar.setBackground(shape(palette.field(), 3));
        sample.addView(addressBar, new LinearLayout.LayoutParams(MATCH_PARENT, dp(8)));
        View heading = new View(getContext());
        heading.setBackground(shape(palette.ink(), 2));
        LinearLayout.LayoutParams headingSize = new LinearLayout.LayoutParams(dp(20), dp(3));
        headingSize.topMargin = dp(7);
        sample.addView(heading, headingSize);
        View detail = new View(getContext());
        detail.setBackground(shape(palette.muted(), 2));
        LinearLayout.LayoutParams detailSize = new LinearLayout.LayoutParams(dp(27), dp(2));
        detailSize.topMargin = dp(4);
        sample.addView(detail, detailSize);
        return sample;
    }

    private View paletteTile(int label, boolean selected, boolean inline, View sample, Runnable run) {
        LinearLayout tile = inline ? horizontal() : vertical();
        tile.setGravity(inline ? Gravity.CENTER_VERTICAL : Gravity.CENTER_HORIZONTAL);
        tile.setPaddingRelative(dp(9), dp(11), dp(9), dp(11));
        choiceBackground(tile, label, selected, false);
        tile.setFocusable(true);
        tile.setSelected(selected);
        tile.setContentDescription(getResources().getText(label));
        tile.setOnClickListener(v -> run.run());
        MotionUi.press(tile);
        sample.setImportantForAccessibility(IMPORTANT_FOR_ACCESSIBILITY_NO_HIDE_DESCENDANTS);
        tile.addView(sample, new LinearLayout.LayoutParams(dp(52), dp(52)));
        TextView caption = text(getResources().getText(label), 14, selected ? accentInk : colors.ink());
        caption.setGravity(inline ? Gravity.START : Gravity.CENTER);
        caption.setImportantForAccessibility(IMPORTANT_FOR_ACCESSIBILITY_NO);
        LinearLayout.LayoutParams captionSize = new LinearLayout.LayoutParams(inline ? 0 : MATCH_PARENT, WRAP_CONTENT,
                inline ? 1 : 0);
        if (inline) captionSize.setMarginStart(dp(12));
        else captionSize.topMargin = dp(7);
        tile.addView(caption, captionSize);
        return tile;
    }

    private void chooseMode(boolean darkMode) {
        if (dark == darkMode) return;
        dark = darkMode;
        repaint(darkMode ? R.string.look_dark : R.string.look_light);
    }

    private void search(LinearLayout content) {
        description(content, R.string.welcome_search_summary);
        RadioGroup engines = new RadioGroup(getContext());
        engines.setOrientation(LinearLayout.VERTICAL);
        for (String provider : SettingsView.ENGINES) {
            RadioButton radio = new RadioButton(getContext());
            radio.setId(View.generateViewId());
            radio.setText(provider);
            radio.setTextColor(colors.ink());
            radio.setTextSize(16);
            radio.setPaddingRelative(dp(12), dp(4), dp(12), dp(4));
            radio.setMinHeight(dp(55));
            radio.setButtonTintList(choiceTint());
            radio.setBackground(clickable(colors.surface(), colors.line()));
            RadioGroup.LayoutParams params = new RadioGroup.LayoutParams(MATCH_PARENT, WRAP_CONTENT);
            if (engines.getChildCount() != 0) params.topMargin = dp(7);
            engines.addView(radio, params);
            if (provider.equals(engine)) engines.check(radio.getId());
            radio.setOnClickListener(v -> engine = provider);
        }
        add(content, engines, 17);
    }

    private void privacy(LinearLayout content) {
        description(content, R.string.welcome_privacy_summary);
        check(content, R.string.block_ads, R.string.welcome_ads_detail, blockAds, value -> blockAds = value);
        check(content, R.string.settings_third_party_cookies, R.string.welcome_cookies_detail,
                blockThirdPartyCookies, value -> blockThirdPartyCookies = value);
        check(content, R.string.privacy_click_ids, R.string.welcome_trackers_detail,
                removeClickTrackers, value -> removeClickTrackers = value);
        check(content, R.string.privacy_https, R.string.privacy_https_detail, preferHttps, value -> preferHttps = value);
        boolean privateAvailable = WebViewFeature.isFeatureSupported(WebViewFeature.MULTI_PROFILE)
                && WebViewFeature.isFeatureSupported(WebViewFeature.DELETE_BROWSING_DATA);
        if (!privateAvailable) newTabsPrivate = false;
        Switch privateTabs = switchOption(R.string.settings_new_tabs_private,
                privateAvailable ? R.string.settings_new_tabs_private_detail : R.string.page_private_unavailable,
                newTabsPrivate, false, value -> newTabsPrivate = value);
        privateTabs.setEnabled(privateAvailable);
        add(content, privateTabs, 10);
    }

    private void handoff(LinearLayout content) {
        description(content, R.string.welcome_handoff_summary);
        LinearLayout card = horizontal();
        card.setBackground(card(colors.surface(), colors.line()));
        card.setPaddingRelative(dp(14), dp(12), dp(14), dp(12));
        Glyph icon = new Glyph(getContext(), "handoff", accentInk);
        icon.setImportantForAccessibility(IMPORTANT_FOR_ACCESSIBILITY_NO);
        icon.setBackground(shape(accentWash, 13));
        card.addView(icon, new LinearLayout.LayoutParams(dp(43), dp(43)));
        LinearLayout.LayoutParams detailParams = new LinearLayout.LayoutParams(0, WRAP_CONTENT, 1);
        detailParams.setMarginStart(dp(11));
        card.addView(text(getResources().getText(R.string.welcome_handoff_pairing), 15, colors.ink()), detailParams);
        add(content, card, 19);
        add(content, action(R.string.welcome_handoff_setup, "handoff", true, false, () -> finish(true)), 13);
    }

    private void check(LinearLayout content, int name, int summary, boolean checked,
                       Consumer<Boolean> action) {
        CheckBox option = new CheckBox(getContext());
        option.setText(preferenceText(name, summary));
        option.setTextColor(colors.ink());
        option.setTextSize(16);
        option.setLineSpacing(dp(2), 1f);
        option.setChecked(checked);
        option.setButtonTintList(null);
        option.setButtonDrawable(new CheckMark(accentInk, colors.paper(), colors.muted(), checked));
        option.setGravity(Gravity.CENTER_VERTICAL | Gravity.START);
        option.setPaddingRelative(0, dp(12), dp(14), dp(12));
        option.setMinHeight(dp(62));
        option.setBackground(clickable(colors.surface(), colors.line()));
        option.setOnCheckedChangeListener((button, value) -> action.accept(value));
        add(content, option, 10);
    }

    private Switch switchOption(int name, int summary, boolean checked, boolean grouped, Consumer<Boolean> action) {
        Switch option = new Switch(getContext());
        option.setShowText(false);
        option.setSwitchMinWidth(dp(46));
        option.setSwitchPadding(dp(13));
        option.setThumbTintList(choiceTint());
        option.setTrackTintList(choiceTint());
        option.setText(preferenceText(name, summary));
        option.setTextColor(colors.ink());
        option.setTextSize(16);
        option.setLineSpacing(dp(2), 1f);
        option.setGravity(Gravity.CENTER_VERTICAL | Gravity.START);
        option.setPaddingRelative(dp(grouped ? 7 : 14), dp(12), dp(grouped ? 7 : 14), dp(12));
        option.setMinHeight(dp(62));
        option.setBackground(grouped ? clickable(Color.TRANSPARENT, Color.TRANSPARENT)
                : clickable(colors.surface(), colors.line()));
        option.setChecked(checked);
        option.setOnCheckedChangeListener((button, value) -> action.accept(value));
        return option;
    }

    private CharSequence preferenceText(int name, int summary) {
        CharSequence title = getResources().getText(name);
        SpannableString label = new SpannableString(title + "\n" + getResources().getText(summary));
        label.setSpan(new ForegroundColorSpan(colors.muted()), title.length() + 1, label.length(), Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
        label.setSpan(new RelativeSizeSpan(.86f), title.length() + 1, label.length(), Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
        return label;
    }

    private ColorStateList choiceTint() {
        return new ColorStateList(new int[][] { { android.R.attr.state_checked }, {} },
                new int[] { accentInk, colors.muted() });
    }

    private void option(LinearLayout row, int label, boolean selected, Runnable run) {
        TextView view = text(getResources().getText(label), 14, selected ? accentInk : colors.ink());
        view.setGravity(Gravity.CENTER);
        view.setTypeface(MEDIUM);
        view.setMinHeight(dp(48));
        view.setPadding(dp(9), dp(7), dp(9), dp(7));
        view.setSelected(selected);
        view.setFocusable(true);
        choiceBackground(view, label, selected, true);
        view.setOnClickListener(v -> run.run());
        MotionUi.press(view);
        LinearLayout.LayoutParams params = new LinearLayout.LayoutParams(0, WRAP_CONTENT, 1);
        if (row.getChildCount() != 0) params.setMarginStart(dp(5));
        row.addView(view, params);
    }

    private LinearLayout segmentedRow() {
        LinearLayout row = horizontal();
        row.setPadding(dp(4), dp(4), dp(4), dp(4));
        row.setBackground(card(colors.field(), colors.line()));
        return row;
    }

    private void choiceBackground(View item, int label, boolean selected, boolean segment) {
        int normalFill = segment ? Color.TRANSPARENT : colors.surface();
        int normalLine = segment ? Color.TRANSPARENT : colors.line();
        GradientDrawable normal = card(normalFill, normalLine);
        GradientDrawable active = card(accentWash, accentInk);
        if (selected && animatedChoice == label && MotionUi.enabled()) {
            TransitionDrawable fade = new TransitionDrawable(new Drawable[] {normal, active});
            fade.setCrossFadeEnabled(true);
            item.setBackground(ripple(fade));
            item.postOnAnimation(() -> fade.startTransition(195));
        } else {
            item.setBackground(ripple(selected ? active : normal));
        }
    }

    private LinearLayout action(int label, String icon, boolean iconFirst, boolean primary, Runnable run) {
        LinearLayout row = horizontal();
        row.setGravity(Gravity.CENTER);
        row.setMinimumHeight(dp(49));
        row.setPaddingRelative(dp(10), dp(6), dp(10), dp(6));
        row.setBackground(clickable(primary ? accentWash : colors.surface(), primary ? accentInk : colors.line()));
        row.setFocusable(true);
        row.setOnClickListener(v -> run.run());
        MotionUi.press(row);
        int color = primary ? accentInk : colors.ink();
        Glyph glyph = new Glyph(getContext(), icon, color);
        glyph.setImportantForAccessibility(IMPORTANT_FOR_ACCESSIBILITY_NO);
        TextView name = text(getResources().getText(label), 15, color);
        name.setTypeface(MEDIUM);
        name.setGravity(Gravity.CENTER);
        row.setContentDescription(name.getText());
        name.setImportantForAccessibility(IMPORTANT_FOR_ACCESSIBILITY_NO);
        if (iconFirst) row.addView(glyph, new LinearLayout.LayoutParams(dp(26), dp(34)));
        row.addView(name, new LinearLayout.LayoutParams(0, WRAP_CONTENT, 1));
        if (!iconFirst) row.addView(glyph, new LinearLayout.LayoutParams(dp(26), dp(34)));
        return row;
    }

    private void description(LinearLayout content, int label) {
        TextView text = text(getResources().getText(label), 16, colors.muted());
        text.setLineSpacing(dp(3), 1f);
        add(content, text, 7);
    }

    private void section(LinearLayout content, int label) {
        TextView name = text(getResources().getText(label), 14, colors.muted());
        name.setTypeface(MEDIUM);
        name.setPadding(0, 0, 0, dp(5));
        add(content, name, 13);
    }

    private TextView text(CharSequence text, int size, int color) {
        TextView label = new TextView(getContext());
        label.setText(text);
        label.setTextSize(size);
        label.setTextColor(color);
        return label;
    }

    private LinearLayout vertical() {
        LinearLayout row = new LinearLayout(getContext());
        row.setOrientation(LinearLayout.VERTICAL);
        return row;
    }

    private LinearLayout horizontal() {
        LinearLayout row = new LinearLayout(getContext());
        row.setGravity(Gravity.CENTER_VERTICAL);
        return row;
    }

    private void add(LinearLayout parent, View item, int gap) {
        LinearLayout.LayoutParams params = new LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT);
        params.topMargin = dp(gap);
        parent.addView(item, params);
    }

    private GradientDrawable shape(int color, int radius) {
        GradientDrawable drawable = new GradientDrawable();
        drawable.setColor(color);
        drawable.setCornerRadius(dp(radius));
        return drawable;
    }

    private GradientDrawable card(int background, int outline) {
        GradientDrawable drawable = shape(background, 15);
        drawable.setStroke(dp(1), outline);
        return drawable;
    }

    private RippleDrawable clickable(int background, int outline) {
        return ripple(card(background, outline));
    }

    private RippleDrawable ripple(Drawable content) {
        int ripple = (dark ? 0x30000000 : 0x1f000000) | (accentInk & 0x00ffffff);
        return new RippleDrawable(ColorStateList.valueOf(ripple), content, shape(Color.WHITE, 15));
    }

    @SuppressWarnings("deprecation")
    private void updateSystemBarIcons() {
        if (!(getContext() instanceof Activity activity)) return;
        View decor = activity.getWindow().getDecorView();
        int legacy = View.SYSTEM_UI_FLAG_LIGHT_STATUS_BAR | View.SYSTEM_UI_FLAG_LIGHT_NAVIGATION_BAR;
        int flags = decor.getSystemUiVisibility();
        decor.setSystemUiVisibility(dark ? flags & ~legacy : flags | legacy);
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R && decor.getWindowInsetsController() != null) {
            int modern = WindowInsetsController.APPEARANCE_LIGHT_STATUS_BARS | WindowInsetsController.APPEARANCE_LIGHT_NAVIGATION_BARS;
            decor.getWindowInsetsController().setSystemBarsAppearance(dark ? 0 : modern, modern);
        }
    }

    private int dp(int value) {
        return Math.round(value * getResources().getDisplayMetrics().density);
    }

    private final class CheckMark extends Drawable {
        private final Paint ink = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final int fill, mark, border;
        private boolean checked;
        private float fraction;
        private ValueAnimator animation;
        private int opacity = 255;

        CheckMark(int fill, int mark, int border, boolean checked) {
            this.fill = fill;
            this.mark = mark;
            this.border = border;
            this.checked = checked;
            fraction = checked ? 1f : 0f;
        }

        @Override public int getIntrinsicWidth() { return dp(55); }
        @Override public int getIntrinsicHeight() { return dp(28); }
        @Override public boolean isStateful() { return true; }
        @Override public boolean onLayoutDirectionChanged(int direction) { return true; }

        @Override protected boolean onStateChange(int[] states) {
            boolean next = false;
            for (int state : states) if (state == android.R.attr.state_checked) next = true;
            if (next == checked) return false;
            checked = next;
            if (animation != null) animation.cancel();
            float target = checked ? 1f : 0f;
            if (getCallback() == null || !MotionUi.enabled()) {
                fraction = target;
                invalidateSelf();
                return true;
            }
            animation = ValueAnimator.ofFloat(fraction, target);
            animation.setDuration(180);
            animation.addUpdateListener(animator -> {
                fraction = (float) animator.getAnimatedValue();
                invalidateSelf();
            });
            animation.start();
            return true;
        }

        @Override public void jumpToCurrentState() {
            if (animation != null) animation.end();
        }

        @Override public void draw(Canvas canvas) {
            float side = dp(28);
            float left = getLayoutDirection() == LAYOUT_DIRECTION_RTL
                    ? getBounds().right - dp(14) - side : getBounds().left + dp(14);
            float top = getBounds().top;
            float halfStroke = dp(1) / 2f;
            ink.setStyle(Paint.Style.STROKE);
            ink.setColor(border);
            ink.setStrokeWidth(dp(1));
            ink.setAlpha(Math.round(opacity * (1f - fraction)));
            canvas.drawRoundRect(left + halfStroke, top + halfStroke, left + side - halfStroke,
                    top + side - halfStroke, dp(8), dp(8), ink);
            if (fraction <= 0f) return;
            int animatedOpacity = Math.round(opacity * fraction);
            ink.setStyle(Paint.Style.FILL);
            ink.setColor(fill);
            ink.setAlpha(animatedOpacity);
            canvas.drawRoundRect(left, top, left + side, top + side, dp(8), dp(8), ink);
            ink.setColor(mark);
            ink.setAlpha(animatedOpacity);
            ink.setStrokeWidth(dp(2));
            ink.setStrokeCap(Paint.Cap.ROUND);
            canvas.drawLine(left + side * .27f, top + side * .51f, left + side * .43f, top + side * .66f, ink);
            canvas.drawLine(left + side * .43f, top + side * .66f, left + side * .74f, top + side * .36f, ink);
        }

        @Override public void setAlpha(int alpha) {
            opacity = alpha;
            invalidateSelf();
        }

        @Override public void setColorFilter(ColorFilter filter) {
            ink.setColorFilter(filter);
            invalidateSelf();
        }

        @SuppressWarnings("deprecation")
        @Override public int getOpacity() { return PixelFormat.TRANSLUCENT; }
    }
}
