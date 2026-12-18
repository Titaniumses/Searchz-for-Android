package app.searchbridge.browser;

import android.animation.ValueAnimator;
import android.app.Activity;
import android.app.role.RoleManager;
import android.content.ActivityNotFoundException;
import android.content.Intent;
import android.content.res.ColorStateList;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.graphics.drawable.RippleDrawable;
import android.os.Build;
import android.provider.Settings;
import android.text.TextUtils;
import android.view.Gravity;
import android.view.View;
import android.view.accessibility.AccessibilityNodeInfo;
import android.view.animation.PathInterpolator;
import android.widget.LinearLayout;
import android.widget.TextView;
import android.widget.Toast;

import java.util.List;
import java.util.function.Consumer;
import java.util.function.IntConsumer;

/** Phone settings adapted from Search for macOS. Copyright 2026 Office Commun, MIT. */
final class SettingsView {
    enum Category { HOME, GENERAL, APPEARANCE, THEMES, TABS, SPACES, BROWSING, PRIVACY, HANDOFF }

    record Palette(int surface, int field, int line, int ink, int muted, int accent, int tint, int ripple) { }

    interface Actions {
        void open(Category category);
        void appearanceChanged();
        void toolbarPositionChanged();
        void settingsChanged();
        void historySettingsChanged();
        void clearHistory();
        void confirmPrivacy(int title, int detail, Runnable action);
        void reopenTab();
        void about();
    }

    private static final int MATCH = LinearLayout.LayoutParams.MATCH_PARENT;
    private static final int WRAP = LinearLayout.LayoutParams.WRAP_CONTENT;
    static final String[] ENGINES = {"DuckDuckGo", "Google", "Bing", "Brave", "Yandex"};
    private static final int[] ZOOM_LEVELS = {85, 100, 115, 130};

    private final Activity context;
    private final AppSettings settings;
    private final BrowserData data;
    private final PageEngine pages;
    private final Palette colors;
    private final Actions actions;

    SettingsView(Activity context, AppSettings settings, BrowserData data, PageEngine pages,
                 Palette colors, Actions actions) {
        this.context = context;
        this.settings = settings;
        this.data = data;
        this.pages = pages;
        this.colors = colors;
        this.actions = actions;
    }

    void fill(LinearLayout list, Category category) {
        switch (category) {
            case HOME -> {
                LinearLayout browser = card(list);
                addRow(browser, category("settings", R.string.settings_general, R.string.settings_general_summary,
                        () -> actions.open(Category.GENERAL)));
                addRow(browser, category("appearance", R.string.settings_appearance, R.string.settings_appearance_summary,
                        () -> actions.open(Category.APPEARANCE)));
                addRow(browser, category("themes", R.string.settings_themes, R.string.settings_themes_summary,
                        () -> actions.open(Category.THEMES)));
                addRow(browser, category("stack", R.string.tabs, R.string.settings_tabs_summary,
                        () -> actions.open(Category.TABS)));
                addRow(browser, category("pin", R.string.settings_spaces, R.string.settings_spaces_summary,
                        () -> actions.open(Category.SPACES)));

                LinearLayout features = card(list);
                addRow(features, category("browsing", R.string.settings_browsing, R.string.settings_browsing_summary,
                        () -> actions.open(Category.BROWSING)));
                addRow(features, category("shield", R.string.settings_privacy, R.string.privacy_summary,
                        () -> actions.open(Category.PRIVACY)));
                addRow(features, category("handoff", R.string.handoff_title, R.string.handoff_summary,
                        () -> actions.open(Category.HANDOFF)));
                add(list, action(R.string.about, 0, actions::about));
            }
            case GENERAL -> fillGeneral(list);
            case APPEARANCE -> fillAppearance(list);
            case TABS -> fillTabs(list);
            case BROWSING -> fillBrowsing(list);
            case PRIVACY -> fillPrivacy(list);
            case THEMES, SPACES, HANDOFF -> throw new IllegalStateException("Dedicated settings view");
        }
    }

    private void fillGeneral(LinearLayout list) {
        section(list, R.string.settings_browser);
        add(list, action(R.string.settings_default_browser, R.string.settings_default_browser_detail, this::defaultBrowser));
        List<PageRefreshRate> rates = PageRefreshRate.available(context);
        if (rates.size() > 1) {
            String[] labels = new String[rates.size()];
            for (int i = 0; i < rates.size(); i++) labels[i] = context.getString(rates.get(i).label);
            int current = Math.max(0, rates.indexOf(settings.pageRefreshRate));
            add(list, picker(R.string.settings_page_refresh_rate, labels[current], labels, index -> {
                settings.pageRefreshRate = rates.get(index);
                saveGeneral();
            }));
        }
        section(list, R.string.downloads);
        add(list, toggle(R.string.settings_confirm_download, R.string.settings_confirm_download_detail,
                settings.confirmDownloads, settings::setConfirmDownloads));
    }

    private void fillTabs(LinearLayout list) {
        section(list, R.string.settings_tab_session);
        LinearLayout session = card(list);
        addRow(session, toggle(R.string.settings_restore_tabs, R.string.settings_restore_tabs_detail, settings.restoreTabs, on -> {
            settings.restoreTabs = on;
            saveGeneral();
        }));
        if (!settings.recordHistory || data.canReopenTab()) {
            int detail = settings.recordHistory ? R.string.settings_reopen_tab_detail : R.string.history_disabled;
            addRow(session, action(R.string.reopen_tab, detail, actions::reopenTab));
        }
    }

    private void fillBrowsing(LinearLayout list) {
        section(list, R.string.settings_search);
        LinearLayout search = card(list);
        addRow(search, picker(R.string.search_engine, data.engine, ENGINES, index -> {
            data.engine = ENGINES[index];
            data.save();
        }));
        addRow(search, toggle(R.string.settings_site_shortcuts, R.string.settings_site_shortcuts_detail,
                settings.siteShortcuts, on -> {
                    settings.siteShortcuts = on;
                    saveGeneral();
                }));
        addRow(search, toggle(R.string.settings_reuse_links, R.string.settings_reuse_links_detail,
                settings.reuseExternalTabs, on -> {
                    settings.reuseExternalTabs = on;
                    saveGeneral();
                }));

        section(list, R.string.settings_pages);
        LinearLayout page = card(list);
        addRow(page, toggle(R.string.settings_desktop, R.string.settings_desktop_detail, settings.desktopByDefault, on -> {
            settings.desktopByDefault = on;
            saveGeneral();
        }));
        String[] scales = new String[ZOOM_LEVELS.length];
        for (int i = 0; i < ZOOM_LEVELS.length; i++) scales[i] = scaleLabel(ZOOM_LEVELS[i]);
        addRow(page, picker(R.string.settings_page_text_size, scaleLabel(settings.textZoom), scales, index -> {
            settings.textZoom = ZOOM_LEVELS[index];
            saveGeneral();
        }));
        addRow(page, toggle(R.string.settings_media_autoplay, R.string.settings_media_autoplay_detail,
                settings.allowAutoplay, on -> {
                    settings.allowAutoplay = on;
                    saveGeneral();
                }));
    }

    private void fillPrivacy(LinearLayout list) {
        section(list, R.string.privacy_protection);
        LinearLayout protection = card(list);
        addRow(protection, toggle(R.string.block_ads, R.string.privacy_ads_detail, pages.blocking(), pages::setBlocking));
        addRow(protection, toggle(R.string.settings_third_party_cookies, R.string.settings_third_party_cookies_detail,
                settings.blockThirdPartyCookies, on -> {
                    settings.blockThirdPartyCookies = on;
                    saveGeneral();
                }));
        addRow(protection, toggle(R.string.privacy_click_ids, R.string.privacy_click_ids_detail,
                pages.removesClickIds(), pages::setRemoveClickIds));
        addRow(protection, toggle(R.string.privacy_https, R.string.privacy_https_detail,
                pages.upgradesHttp(), pages::setUpgradeHttp));

        section(list, R.string.privacy_activity);
        LinearLayout activity = card(list);
        if (pages.privateAvailable()) {
            addRow(activity, toggle(R.string.settings_new_tabs_private, R.string.settings_new_tabs_private_detail,
                    settings.newTabsPrivate, on -> {
                        settings.newTabsPrivate = on;
                        saveGeneral();
                    }));
        }
        addRow(activity, toggle(R.string.privacy_record_history, R.string.privacy_record_history_detail,
                settings.recordHistory, on -> {
                    settings.recordHistory = on;
                    settings.save();
                    actions.historySettingsChanged();
                }));
        addRow(activity, toggle(R.string.settings_local_suggestions, R.string.settings_local_suggestions_detail,
                settings.localSuggestions, on -> {
                    settings.localSuggestions = on;
                    saveGeneral();
                }));

        section(list, R.string.privacy_browsing_data);
        AppSettings.HistoryAutoClear[] periods = AppSettings.HistoryAutoClear.values();
        String[] periodLabels = new String[periods.length];
        for (int i = 0; i < periods.length; i++) periodLabels[i] = context.getString(periods[i].label);
        add(list, picker(R.string.privacy_auto_clear_history, context.getString(settings.historyAutoClear().label),
                periodLabels, index -> {
                    settings.setHistoryAutoClear(periods[index], System.currentTimeMillis());
                    actions.historySettingsChanged();
                }));
        TextView detail = text(context.getString(R.string.privacy_auto_clear_detail), 13, colors.muted);
        detail.setPaddingRelative(dp(8), dp(2), dp(8), dp(7));
        add(list, detail);
        LinearLayout clearing = card(list);
        addRow(clearing, action(R.string.clear_history, 0, actions::clearHistory));
        boolean fullSiteData = pages.canClearSiteData();
        int siteTitle = fullSiteData ? R.string.privacy_clear_sites : R.string.privacy_clear_cookies;
        int siteDetail = fullSiteData ? R.string.privacy_clear_sites_detail : R.string.privacy_clear_cookies_detail;
        int sitePrompt = fullSiteData ? R.string.privacy_clear_sites_prompt : R.string.privacy_clear_cookies_prompt;
        addRow(clearing, action(siteTitle, siteDetail, () -> actions.confirmPrivacy(siteTitle, sitePrompt,
                pages::clearSiteData)));
        addRow(clearing, action(R.string.privacy_clear_cache, R.string.privacy_clear_cache_detail,
                () -> actions.confirmPrivacy(R.string.privacy_clear_cache, R.string.privacy_clear_cache_prompt,
                        pages::clearResourceCache)));
    }

    private void fillAppearance(LinearLayout list) {
        boolean dark = settings.isDark(context.getResources().getConfiguration());
        add(list, new SegmentedOptions(R.string.look_light, R.string.look_dark, !dark, light -> {
            settings.setAppearanceMode(!light);
            saveAppearance();
        }));
        LinearLayout modeSettings = card(list);
        addRow(modeSettings, toggle(R.string.settings_follow_system_theme, 0, settings.followsSystem(), follow -> {
            settings.setFollowSystem(follow, dark);
            saveAppearance();
        }));
        if (pages.pageDarkAvailable()) {
            addRow(modeSettings, toggle(R.string.settings_darken_pages, R.string.settings_darken_pages_detail,
                    settings.darkPages, on -> {
                        settings.darkPages = on;
                        saveGeneral();
                    }));
        }
        section(list, R.string.settings_theme);
        add(list, lookChoices(dark));

        section(list, R.string.settings_accent);
        add(list, accentChoices());

        section(list, R.string.settings_layout);
        LinearLayout placement = column();
        placement.setBackground(rounded(colors.surface, 16, colors.line));
        placement.setPadding(dp(12), dp(10), dp(12), dp(10));
        TextView positionTitle = heading(context.getString(R.string.settings_toolbar_position), 15, colors.ink);
        placement.addView(positionTitle);
        SegmentedOptions position = new SegmentedOptions(R.string.settings_toolbar_top,
                R.string.settings_toolbar_bottom, settings.toolbarAtTop, this::setToolbarPosition);
        LinearLayout.LayoutParams positionParams = new LinearLayout.LayoutParams(MATCH, WRAP);
        positionParams.topMargin = dp(7);
        placement.addView(position, positionParams);
        add(list, placement);
        LinearLayout layoutOptions = card(list);
        addRow(layoutOptions, toggle(R.string.settings_compact_tabs, R.string.settings_compact_tabs_detail,
                settings.compactTabs, on -> {
                    settings.compactTabs = on;
                    saveAppearance();
                }));
        addRow(layoutOptions, toggle(R.string.settings_page_card, R.string.settings_page_card_detail, settings.pageCard, on -> {
            settings.pageCard = on;
            saveAppearance();
        }));
        addRow(layoutOptions, toggle(R.string.settings_full_address, R.string.settings_full_address_detail, settings.fullAddress, on -> {
            settings.fullAddress = on;
            saveAppearance();
        }));
        addRow(layoutOptions, toggle(R.string.settings_loading_line, 0, settings.loadingLine, on -> {
            settings.loadingLine = on;
            saveAppearance();
        }));
    }

    private LinearLayout lookChoices(boolean dark) {
        boolean stacked = largeTextOnNarrowScreen();
        android.content.res.Configuration config = context.getResources().getConfiguration();
        int columns = config.screenWidthDp >= 460 && config.fontScale < 1.55f ? 3 : 2;
        LinearLayout choices = column();
        LinearLayout row = null;
        AppSettings.Look active = settings.activeLook(dark);
        int count = 0;
        for (AppSettings.Look look : AppSettings.Look.values()) {
            if (look == AppSettings.Look.SYSTEM || look.usesDark(false) != dark) continue;
            if (!stacked && count % columns == 0) {
                row = horizontal();
                add(choices, row);
            }
            boolean current = look == active;
            LinearLayout tile = stacked ? horizontal() : column();
            tile.setGravity(stacked ? Gravity.CENTER_VERTICAL : Gravity.CENTER_HORIZONTAL);
            tile.setPadding(dp(7), dp(8), dp(7), dp(8));
            tile.setBackground(appearanceTile(current));
            tile.setFocusable(true);
            tile.setContentDescription(context.getString(look.label));
            tile.setSelected(current);
            MotionUi.press(tile);
            View sample = new LookPreview(look, current);
            sample.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);
            tile.addView(sample, new LinearLayout.LayoutParams(stacked ? dp(92) : MATCH, dp(52)));
            TextView label = text(context.getString(look.label), 13, current ? colors.accent : colors.ink);
            label.setGravity(Gravity.CENTER);
            label.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);
            LinearLayout.LayoutParams labelParams = new LinearLayout.LayoutParams(stacked ? 0 : WRAP, WRAP,
                    stacked ? 1 : 0);
            if (stacked) labelParams.setMarginStart(dp(10));
            else labelParams.topMargin = dp(7);
            tile.addView(label, labelParams);
            tile.setOnClickListener(v -> {
                if (look == active) return;
                settings.selectLook(look);
                saveAppearance();
            });
            if (stacked) add(choices, tile);
            else addWeighted(row, tile);
            count++;
        }
        if (!stacked) completeRow(row, count, columns);
        return choices;
    }

    private LinearLayout accentChoices() {
        android.content.res.Configuration config = context.getResources().getConfiguration();
        int columns = config.fontScale >= 1.65f ? 2
                : config.screenWidthDp < 365 || config.fontScale >= 1.4f ? 3 : 4;
        LinearLayout choices = column();
        LinearLayout row = null;
        boolean dark = settings.isDark(config);
        AppSettings.Accent[] accents = AppSettings.Accent.values();
        for (int i = 0; i < accents.length; i++) {
            if (i % columns == 0) {
                row = horizontal();
                add(choices, row);
            }
            AppSettings.Accent accent = accents[i];
            boolean current = accent == settings.accent;
            LinearLayout tile = column();
            tile.setGravity(Gravity.CENTER);
            tile.setPadding(dp(4), dp(9), dp(4), dp(8));
            tile.setBackground(appearanceTile(current));
            tile.setFocusable(true);
            tile.setSelected(current);
            tile.setContentDescription(context.getString(accent.label));
            MotionUi.press(tile);
            View dot = current ? glyph("check", colors.surface, 28) : new View(context);
            dot.setBackground(rounded(dark ? accent.darkInk : accent.lightInk, 9, 0));
            dot.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);
            tile.addView(dot, new LinearLayout.LayoutParams(dp(28), dp(28)));
            TextView caption = text(context.getString(accent.label), 12, current ? colors.accent : colors.ink);
            caption.setGravity(Gravity.CENTER);
            caption.setSingleLine(true);
            caption.setEllipsize(TextUtils.TruncateAt.END);
            caption.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);
            LinearLayout.LayoutParams captionParams = new LinearLayout.LayoutParams(MATCH, WRAP);
            captionParams.topMargin = dp(5);
            tile.addView(caption, captionParams);
            tile.setOnClickListener(v -> {
                if (accent == settings.accent) return;
                settings.accent = accent;
                saveAppearance();
            });
            addWeighted(row, tile);
        }
        completeRow(row, accents.length, columns);
        return choices;
    }

    private void completeRow(LinearLayout row, int items, int columns) {
        int missing = (columns - items % columns) % columns;
        for (int i = 0; i < missing; i++) addWeighted(row, new android.widget.Space(context));
    }

    private RippleDrawable appearanceTile(boolean selected) {
        if (!selected) return clickable(colors.surface, colors.line);
        GradientDrawable fill = rounded(colors.tint, 16, colors.accent);
        fill.setOrientation(GradientDrawable.Orientation.TL_BR);
        fill.setColors(new int[] {colors.tint, colors.surface});
        return new RippleDrawable(ColorStateList.valueOf(colors.ripple), fill,
                rounded(0xffffffff, 16, 0));
    }

    private boolean largeTextOnNarrowScreen() {
        android.content.res.Configuration config = context.getResources().getConfiguration();
        return config.screenWidthDp < 385 && config.fontScale >= 1.6f;
    }

    private void setToolbarPosition(boolean atTop) {
        settings.toolbarAtTop = atTop;
        settings.save();
        actions.toolbarPositionChanged();
    }

    private LinearLayout category(String icon, int title, int detail, Runnable action) {
        LinearLayout row = row();
        Glyph figure = glyph(icon, colors.accent, 38);
        figure.setBackground(rounded(colors.tint, 11, 0));
        LinearLayout.LayoutParams figureParams = new LinearLayout.LayoutParams(dp(38), dp(38));
        figureParams.setMarginEnd(dp(11));
        row.addView(figure, figureParams);
        describe(row, context.getString(title), context.getString(detail));
        addArrow(row);
        makeAction(row, title, action);
        return row;
    }

    private LinearLayout action(int title, int detail, Runnable action) {
        LinearLayout row = row();
        describe(row, context.getString(title), detail == 0 ? null : context.getString(detail));
        addArrow(row);
        makeAction(row, title, action);
        return row;
    }

    private LinearLayout picker(int title, String value, String[] choices, IntConsumer changed) {
        LinearLayout group = column();
        group.setBackground(rounded(colors.surface, 16, colors.line));

        LinearLayout opener = horizontal();
        opener.setGravity(Gravity.CENTER_VERTICAL);
        opener.setMinimumHeight(dp(53));
        opener.setPadding(dp(13), dp(4), dp(9), dp(4));
        opener.setBackground(clickable(0, 0));
        TextView label = heading(context.getString(title), 15, colors.ink);
        opener.addView(label, new LinearLayout.LayoutParams(0, WRAP, 1));
        TextView currentValue = heading(value, 13, colors.accent);
        currentValue.setPadding(dp(4), 0, dp(2), 0);
        opener.addView(currentValue, new LinearLayout.LayoutParams(WRAP, WRAP));
        Glyph chevron = glyph("down", colors.muted, 28);
        opener.addView(chevron, new LinearLayout.LayoutParams(dp(28), dp(28)));
        group.addView(opener, new LinearLayout.LayoutParams(MATCH, WRAP));
        opener.setFocusable(true);
        opener.setContentDescription(context.getString(title) + ", " + value);
        MotionUi.press(opener);

        LinearLayout entries = column();
        entries.setVisibility(View.GONE);
        entries.setPadding(dp(7), 0, dp(7), dp(7));
        group.addView(entries, new LinearLayout.LayoutParams(MATCH, WRAP));
        opener.setOnClickListener(v -> updatePicker(group, entries, chevron, entries.getVisibility() != View.VISIBLE));
        for (int i = 0; i < choices.length; i++) {
            int index = i;
            String name = choices[i];
            TextView option = text(name, 14, colors.ink);
            option.setGravity(Gravity.CENTER_VERTICAL);
            option.setMinHeight(dp(48));
            option.setPadding(dp(10), 0, dp(10), 0);
            formatChoice(option, value.equals(name));
            entries.addView(option, new LinearLayout.LayoutParams(MATCH, WRAP));
            option.setFocusable(true);
            MotionUi.press(option);
            option.setOnClickListener(v -> {
                for (int j = 0; j < entries.getChildCount(); j++) {
                    formatChoice((TextView) entries.getChildAt(j), j == index);
                }
                currentValue.setText(name);
                opener.setContentDescription(context.getString(title) + ", " + name);
                updatePicker(group, entries, chevron, false);
                opener.requestFocus();
                changed.accept(index);
            });
        }
        return group;
    }

    private void updatePicker(LinearLayout container, View entries, View arrow, boolean expanded) {
        LinearLayout transitionRoot = container.getParent() instanceof LinearLayout parent ? parent : container;
        MotionUi.expand(transitionRoot, entries, expanded);
        arrow.animate().cancel();
        if (MotionUi.enabled()) arrow.animate().rotation(expanded ? 180 : 0).setDuration(185).start();
        else arrow.setRotation(expanded ? 180 : 0);
    }

    private void formatChoice(TextView option, boolean selected) {
        option.setSelected(selected);
        option.setTextColor(selected ? colors.accent : colors.ink);
        option.setBackground(clickable(selected ? colors.tint : 0, 0));
    }

    private LinearLayout toggle(int title, int detail, boolean value, Consumer<Boolean> change) {
        ToggleRow row = new ToggleRow(value);
        styleRow(row);
        String description = detail == 0 ? null : context.getString(detail);
        describe(row, context.getString(title), description);
        ToggleTrack track = new ToggleTrack(value);
        LinearLayout.LayoutParams trackParams = new LinearLayout.LayoutParams(dp(42), dp(26));
        trackParams.setMarginStart(dp(11));
        row.addView(track, trackParams);
        row.setContentDescription(context.getString(title) + (description == null ? "" : ", " + description));
        row.setFocusable(true);
        MotionUi.press(row);
        row.setOnClickListener(v -> {
            row.checked = !row.checked;
            track.setChecked(row.checked);
            change.accept(row.checked);
        });
        return row;
    }

    private void defaultBrowser() {
        try {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                RoleManager roles = context.getSystemService(RoleManager.class);
                if (roles != null && roles.isRoleAvailable(RoleManager.ROLE_BROWSER)
                        && !roles.isRoleHeld(RoleManager.ROLE_BROWSER)) {
                    context.startActivityForResult(roles.createRequestRoleIntent(RoleManager.ROLE_BROWSER), 31031);
                    return;
                }
            }
            context.startActivity(new Intent(Settings.ACTION_MANAGE_DEFAULT_APPS_SETTINGS));
        } catch (ActivityNotFoundException ex) {
            Toast.makeText(context, R.string.settings_default_browser_unavailable, Toast.LENGTH_SHORT).show();
        }
    }

    private void saveGeneral() {
        settings.save();
        actions.settingsChanged();
    }

    private void saveAppearance() {
        settings.save();
        actions.appearanceChanged();
    }

    private String scaleLabel(int percent) {
        return context.getString(R.string.settings_percent, percent);
    }

    private void section(LinearLayout list, int title) {
        TextView label = heading(context.getString(title), 13, colors.muted);
        label.setPaddingRelative(dp(7), dp(14), dp(7), dp(8));
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) label.setAccessibilityHeading(true);
        list.addView(label, new LinearLayout.LayoutParams(MATCH, WRAP));
    }

    private LinearLayout card(LinearLayout list) {
        LinearLayout card = column();
        card.setBackground(rounded(colors.surface, 18, colors.line));
        card.setPadding(dp(1), dp(1), dp(1), dp(1));
        card.setClipToOutline(true);
        add(list, card);
        return card;
    }

    private void addRow(LinearLayout card, View child) {
        if (card.getChildCount() > 0) {
            View separator = new View(context);
            separator.setBackgroundColor(colors.line);
            separator.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);
            LinearLayout.LayoutParams divider = new LinearLayout.LayoutParams(MATCH, dp(1));
            divider.setMarginStart(dp(14));
            divider.setMarginEnd(dp(14));
            card.addView(separator, divider);
        }
        child.setBackground(clickable(0, 0));
        card.addView(child, new LinearLayout.LayoutParams(MATCH, WRAP));
    }

    private void add(LinearLayout list, View child) {
        LinearLayout.LayoutParams params = new LinearLayout.LayoutParams(MATCH, WRAP);
        params.bottomMargin = dp(8);
        list.addView(child, params);
    }

    private void addWeighted(LinearLayout list, View child) {
        LinearLayout.LayoutParams params = new LinearLayout.LayoutParams(0, WRAP, 1);
        if (list.getChildCount() != 0) params.setMarginStart(dp(6));
        list.addView(child, params);
    }

    private LinearLayout row() {
        LinearLayout row = horizontal();
        styleRow(row);
        return row;
    }

    private void styleRow(LinearLayout row) {
        row.setGravity(Gravity.CENTER_VERTICAL);
        row.setMinimumHeight(dp(58));
        row.setBackground(clickable(colors.surface, colors.line));
        row.setPaddingRelative(dp(14), dp(9), dp(12), dp(9));
    }

    private void describe(LinearLayout row, String name, String detail) {
        LinearLayout labels = column();
        labels.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO_HIDE_DESCENDANTS);
        labels.addView(heading(name, 15, colors.ink), new LinearLayout.LayoutParams(MATCH, WRAP));
        if (detail != null) {
            TextView caption = text(detail, 12, colors.muted);
            LinearLayout.LayoutParams params = new LinearLayout.LayoutParams(MATCH, WRAP);
            params.topMargin = dp(3);
            labels.addView(caption, params);
        }
        row.addView(labels, new LinearLayout.LayoutParams(0, WRAP, 1));
    }

    private void addArrow(LinearLayout row) {
        row.addView(glyph("forward", colors.muted, 25), new LinearLayout.LayoutParams(dp(25), dp(25)));
    }

    private void makeAction(LinearLayout row, int title, Runnable action) {
        row.setContentDescription(context.getString(title));
        row.setFocusable(true);
        MotionUi.press(row);
        row.setOnClickListener(v -> action.run());
    }

    private Glyph glyph(String icon, int color, int size) {
        Glyph glyph = new Glyph(context, icon, color);
        glyph.setMinimumWidth(dp(size));
        glyph.setMinimumHeight(dp(size));
        glyph.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);
        return glyph;
    }

    private TextView heading(String label, int size, int color) {
        TextView view = text(label, size, color);
        view.setTypeface(Typeface.create("sans-serif-medium", Typeface.NORMAL));
        return view;
    }

    private TextView text(String label, int size, int color) {
        TextView view = new TextView(context);
        view.setText(label);
        view.setTextSize(size);
        view.setTextColor(color);
        return view;
    }

    private LinearLayout horizontal() {
        LinearLayout row = new LinearLayout(context);
        row.setBaselineAligned(false);
        return row;
    }

    private LinearLayout column() {
        LinearLayout view = new LinearLayout(context);
        view.setOrientation(LinearLayout.VERTICAL);
        return view;
    }

    private GradientDrawable rounded(int fill, int radius, int stroke) {
        GradientDrawable shape = new GradientDrawable();
        shape.setColor(fill);
        shape.setCornerRadius(dp(radius));
        if (stroke != 0) shape.setStroke(dp(1), stroke);
        return shape;
    }

    private RippleDrawable clickable(int fill, int stroke) {
        return new RippleDrawable(ColorStateList.valueOf(colors.ripple), rounded(fill, 16, stroke),
                rounded(0xffffffff, 16, 0));
    }

    private int dp(int size) {
        return Math.round(size * context.getResources().getDisplayMetrics().density);
    }

    private final class SegmentedOptions extends LinearLayout {
        private final Paint indicator = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final TextView first;
        private final TextView second;
        private final Consumer<Boolean> change;
        private boolean firstSelected;
        private float position;
        private ValueAnimator animation;

        SegmentedOptions(int firstLabel, int secondLabel, boolean firstSelected, Consumer<Boolean> change) {
            super(context);
            this.change = change;
            this.firstSelected = firstSelected;
            position = firstSelected ? 0f : 1f;
            setWillNotDraw(false);
            setPadding(dp(4), dp(4), dp(4), dp(4));
            setBackground(rounded(colors.field, 17, colors.line));
            first = choice(firstLabel, true);
            second = choice(secondLabel, false);
            updateSelection();
        }

        private TextView choice(int label, boolean leading) {
            TextView button = heading(context.getString(label), 14, colors.ink);
            button.setGravity(Gravity.CENTER);
            button.setMinHeight(dp(48));
            button.setFocusable(true);
            button.setPaddingRelative(dp(8), dp(4), dp(8), dp(4));
            button.setBackground(clickable(0, 0));
            button.setOnClickListener(v -> choose(leading));
            MotionUi.press(button);
            addWeighted(this, button);
            return button;
        }

        private void choose(boolean leading) {
            if (firstSelected == leading) return;
            firstSelected = leading;
            updateSelection();
            if (animation != null) animation.cancel();
            float target = leading ? 0f : 1f;
            if (MotionUi.enabled() && isLaidOut()) {
                animation = ValueAnimator.ofFloat(position, target);
                animation.setDuration(220);
                animation.setInterpolator(new PathInterpolator(.18f, .82f, .24f, 1f));
                animation.addUpdateListener(value -> {
                    position = (float) value.getAnimatedValue();
                    invalidate();
                });
                animation.start();
            } else {
                position = target;
                invalidate();
            }
            change.accept(leading);
        }

        private void updateSelection() {
            first.setSelected(firstSelected);
            second.setSelected(!firstSelected);
            first.setTextColor(firstSelected ? colors.accent : colors.ink);
            second.setTextColor(firstSelected ? colors.ink : colors.accent);
        }

        @Override protected void onDraw(Canvas canvas) {
            float left = first.getLeft() + (second.getLeft() - first.getLeft()) * position;
            float right = first.getRight() + (second.getRight() - first.getRight()) * position;
            float radius = dp(13);
            indicator.setColor(colors.tint);
            canvas.drawRoundRect(left, getPaddingTop(), right, getHeight() - getPaddingBottom(),
                    radius, radius, indicator);
        }

        @Override protected void onDetachedFromWindow() {
            if (animation != null) animation.cancel();
            animation = null;
            position = firstSelected ? 0f : 1f;
            super.onDetachedFromWindow();
        }
    }

    private final class ToggleRow extends LinearLayout {
        boolean checked;

        ToggleRow(boolean checked) {
            super(context);
            this.checked = checked;
        }

        @Override public void onInitializeAccessibilityNodeInfo(AccessibilityNodeInfo info) {
            super.onInitializeAccessibilityNodeInfo(info);
            info.setClassName("android.widget.Switch");
            info.setCheckable(true);
            info.setChecked(checked);
        }
    }

    private final class ToggleTrack extends View {
        private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final boolean dark = settings.isDark(context.getResources().getConfiguration());
        private float position;
        private ValueAnimator animation;

        ToggleTrack(boolean checked) {
            super(context);
            position = checked ? 1f : 0f;
            setImportantForAccessibility(IMPORTANT_FOR_ACCESSIBILITY_NO);
        }

        void setChecked(boolean checked) {
            if (animation != null) animation.cancel();
            float target = checked ? 1f : 0f;
            if (!MotionUi.enabled()) {
                position = target;
                invalidate();
                return;
            }
            animation = ValueAnimator.ofFloat(position, target);
            animation.setDuration(225);
            animation.setInterpolator(new PathInterpolator(.18f, .82f, .24f, 1f));
            animation.addUpdateListener(value -> {
                position = (float) value.getAnimatedValue();
                invalidate();
            });
            animation.start();
        }

        @Override protected void onDetachedFromWindow() {
            if (animation != null) animation.cancel();
            super.onDetachedFromWindow();
        }

        @Override protected void onDraw(Canvas canvas) {
            float radius = getHeight() / 2f;
            paint.setColor(mix(colors.field, colors.accent));
            canvas.drawRoundRect(0, 0, getWidth(), getHeight(), radius, radius, paint);
            if (position < 1f) {
                float edge = dp(1);
                paint.setColor(colors.line);
                paint.setAlpha(Math.round(255 * (1f - position)));
                paint.setStyle(Paint.Style.STROKE);
                paint.setStrokeWidth(edge);
                canvas.drawRoundRect(edge, edge, getWidth() - edge, getHeight() - edge, radius, radius, paint);
                paint.setStyle(Paint.Style.FILL);
            }
            boolean rtl = getLayoutDirection() == LAYOUT_DIRECTION_RTL;
            float center = radius + (rtl ? 1f - position : position) * (getWidth() - 2f * radius);
            paint.setColor(mix(colors.muted, dark ? 0xff172822 : 0xffffffff));
            canvas.drawCircle(center, radius, radius - dp(4), paint);
        }

        private int mix(int from, int to) {
            return 0xff000000
                    | mixChannel((from >> 16) & 255, (to >> 16) & 255) << 16
                    | mixChannel((from >> 8) & 255, (to >> 8) & 255) << 8
                    | mixChannel(from & 255, to & 255);
        }

        private int mixChannel(int from, int to) {
            return from + Math.round((to - from) * position);
        }
    }

    private final class LookPreview extends View {
        private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final AppSettings.Look look;
        private final boolean selected;

        LookPreview(AppSettings.Look look, boolean selected) {
            super(context);
            this.look = look;
            this.selected = selected;
        }

        @Override protected void onDraw(Canvas canvas) {
            float width = getWidth();
            float height = getHeight();
            float corner = dp(7);
            sample(canvas, width, height, corner, look.usesDark(false));
        }

        private void sample(Canvas canvas, float width, float height, float radius, boolean dark) {
            AppSettings.Chrome sample = AppSettings.chrome(look, dark);
            paint.setColor(sample.paper());
            canvas.drawRoundRect(0, 0, width, height, radius, radius, paint);
            paint.setColor(sample.field());
            canvas.drawRoundRect(width * .12f, height * .16f, width * .88f, height * .67f,
                    radius / 2f, radius / 2f, paint);
            int accent = settings.accentColor(dark);
            paint.setColor(accent);
            canvas.drawRoundRect(width * .22f, height * .78f, width * .78f, height * .88f,
                    radius / 3f, radius / 3f, paint);
            if (selected) {
                boolean rtl = getLayoutDirection() == LAYOUT_DIRECTION_RTL;
                float x = rtl ? dp(13) : width - dp(13);
                float y = dp(13);
                canvas.drawCircle(x, y, dp(9), paint);
                paint.setColor(sample.paper());
                paint.setStrokeWidth(dp(2));
                paint.setStrokeCap(Paint.Cap.ROUND);
                canvas.drawLine(x - dp(4), y, x - dp(1), y + dp(3), paint);
                canvas.drawLine(x - dp(1), y + dp(3), x + dp(4), y - dp(3), paint);
            }
        }
    }
}
