package app.searchbridge.browser;

import android.app.Activity;
import android.content.Context;
import android.content.SharedPreferences;
import android.content.res.Configuration;

final class AppSettings {
    private static final String DOWNLOAD_CONFIRMATION = "download_confirmation";
    private static final String LOOK = "look";
    private static final String LIGHT_LOOK = "light_look";
    private static final String DARK_LOOK = "dark_look";
    private static final String HISTORY_AUTO_CLEAR = "history_auto_clear";
    private static final String HISTORY_CLEAR_AT = "history_clear_at";
    private static final String FIRST_RUN_FINISHED = "first_run_finished";
    private static final String HOME_SEARCH_HINT_SEEN = "home_search_hint_seen";
    private static final String PRIVATE_TAB_SHORTCUT_HINT_SEEN = "private_tab_shortcut_hint_seen";

    enum Look {
        SYSTEM(0), LIGHT(R.string.look_default), DARK(R.string.look_default),
        PARCHMENT(R.string.look_parchment), TERRACOTTA(R.string.look_terracotta),
        ROSEWOOD(R.string.look_rosewood), SAGE(R.string.look_sage), FOREST(R.string.look_forest),
        GLACIER(R.string.look_glacier), OCEAN(R.string.look_ocean), TWILIGHT(R.string.look_twilight),
        LAVENDER(R.string.look_lavender), AUBERGINE(R.string.look_aubergine), AMOLED(R.string.look_amoled);

        final int label;

        Look(int label) {
            this.label = label;
        }

        boolean usesDark(boolean systemDark) {
            return switch (this) {
                case DARK, ROSEWOOD, FOREST, OCEAN, TWILIGHT, AUBERGINE, AMOLED -> true;
                case LIGHT, PARCHMENT, TERRACOTTA, SAGE, GLACIER, LAVENDER -> false;
                case SYSTEM -> systemDark;
            };
        }
    }

    enum HistoryAutoClear {
        OFF(R.string.privacy_auto_clear_off, 0),
        HOUR(R.string.privacy_auto_clear_hour, 1),
        DAY(R.string.privacy_auto_clear_day, 24),
        WEEK(R.string.privacy_auto_clear_week, 7 * 24),
        MONTH(R.string.privacy_auto_clear_month, 30 * 24);

        final int label;
        final long intervalMillis;

        HistoryAutoClear(int label, int hours) {
            this.label = label;
            intervalMillis = java.util.concurrent.TimeUnit.HOURS.toMillis(hours);
        }
    }

    enum Accent {
        GRAPHITE(R.string.accent_graphite, 0xff41566a, 0xffb7cede, 0xffe2eaf0, 0xff2e3c49),
        BRICK(R.string.accent_brick, 0xff8c362f, 0xfff1aaa0, 0xfffae3df, 0xff482d2b),
        CORAL(R.string.accent_coral, 0xff954137, 0xfff5b6a9, 0xfffce5dd, 0xff4c312d),
        COPPER(R.string.accent_copper, 0xff894722, 0xffefb69a, 0xfff8e8dc, 0xff483228),
        AMBER(R.string.accent_amber, 0xff8d5216, 0xfff2c983, 0xfffaecd7, 0xff493820),
        OLIVE(R.string.accent_olive, 0xff4f5c25, 0xffccd590, 0xfff1efd9, 0xff393e26),
        MOSS(R.string.accent_moss, 0xff3e5b30, 0xffbbd9a4, 0xffe9f0e1, 0xff323e2c),
        EMERALD(R.string.accent_emerald, 0xff155b44, 0xff97dfbf, 0xffddf1e8, 0xff1d3d34),
        SEARCH(R.string.accent_search, 0xff22634e, 0xffa8d9c3, 0xffddeee3, 0xff263f36),
        TEAL(R.string.accent_teal, 0xff185e59, 0xff91dad1, 0xffdff1ed, 0xff1b3c38),
        AQUA(R.string.accent_aqua, 0xff15636d, 0xff96dde3, 0xffdef1f2, 0xff1b3b40),
        COBALT(R.string.accent_cobalt, 0xff3358a3, 0xffa8bef5, 0xffe5ecfb, 0xff253551),
        INDIGO(R.string.accent_indigo, 0xff58478b, 0xffd0c3f1, 0xffebe4f9, 0xff3d3453),
        LILAC(R.string.accent_lilac, 0xff68488a, 0xffdcc3f3, 0xfff1e8fa, 0xff3d304a),
        PLUM(R.string.accent_plum, 0xff723f72, 0xffe6b7e2, 0xfff4e7f4, 0xff442d45),
        ROSE(R.string.accent_rose, 0xff884e5c, 0xffe9bdc7, 0xfff6e4e9, 0xff4b343b);

        final int label;
        final int lightInk, darkInk, lightWash, darkWash;

        Accent(int label, int lightInk, int darkInk, int lightWash, int darkWash) {
            this.label = label;
            this.lightInk = lightInk;
            this.darkInk = darkInk;
            this.lightWash = lightWash;
            this.darkWash = darkWash;
        }
    }

    record Chrome(int paper, int surface, int field, int line, int ink, int muted) { }

    private static final Chrome LIGHT_CHROME = new Chrome(0xfff2f5f2, 0xfffcfdfb, 0xffe8eeea,
            0xffdce6df, 0xff182923, 0xff536a60);
    private static final Chrome DARK_CHROME = new Chrome(0xff151c1b, 0xff192220, 0xff273431,
            0xff364542, 0xfff0f6f2, 0xffb3c5bd);
    private static final Chrome AMOLED_CHROME = new Chrome(0xff000000, 0xff0a0a0a, 0xff161616,
            0xff292929, 0xfff3f5f4, 0xffb0b8b2);
    private static final Chrome PARCHMENT_CHROME = new Chrome(0xfffaf3e8, 0xfffff9f1, 0xffeedec8,
            0xffdcc9ac, 0xff2d241d, 0xff625447);
    private static final Chrome TERRACOTTA_CHROME = new Chrome(0xfff9eee9, 0xfffffaf7, 0xfff0d9cf,
            0xffe5cbbf, 0xff38261f, 0xff6e5046);
    private static final Chrome ROSEWOOD_CHROME = new Chrome(0xff24191c, 0xff2e2024, 0xff483037,
            0xff563e45, 0xfffaeef1, 0xffc8abb3);
    private static final Chrome SAGE_CHROME = new Chrome(0xffedf4e9, 0xfff8fbf5, 0xffdfebd8,
            0xffd1dfc8, 0xff243123, 0xff53654e);
    private static final Chrome FOREST_CHROME = new Chrome(0xff111e16, 0xff192820, 0xff263b2d,
            0xff354b3c, 0xffedf6ee, 0xffa6c1af);
    private static final Chrome GLACIER_CHROME = new Chrome(0xffeaf3f7, 0xfff8fbfd, 0xffdcebf2,
            0xffc7dce8, 0xff182d39, 0xff4b6877);
    private static final Chrome OCEAN_CHROME = new Chrome(0xff0c1722, 0xff122333, 0xff20384d,
            0xff294559, 0xffedf5ff, 0xffaebfd0);
    private static final Chrome TWILIGHT_CHROME = new Chrome(0xff161827, 0xff1c2033, 0xff2e344e,
            0xff3f4665, 0xffeff0ff, 0xffb6bdd7);
    private static final Chrome LAVENDER_CHROME = new Chrome(0xfff3eff8, 0xfffcf9ff, 0xffe9e0f3,
            0xffddd2ee, 0xff2e243e, 0xff655571);
    private static final Chrome AUBERGINE_CHROME = new Chrome(0xff22182a, 0xff2c2035, 0xff412e4f,
            0xff553d65, 0xfff8edff, 0xffcbb6d5);

    private final SharedPreferences preferences;
    private Look look;
    private Look lightLook;
    private Look darkLook;
    Accent accent;
    boolean toolbarAtTop;
    boolean compactTabs;
    boolean fullAddress;
    boolean pageCard;
    boolean loadingLine;
    boolean restoreTabs;
    boolean confirmDownloads;
    boolean desktopByDefault;
    boolean darkPages;
    boolean newTabsPrivate;
    boolean recordHistory;
    boolean localSuggestions;
    boolean siteShortcuts;
    boolean reuseExternalTabs;
    boolean allowAutoplay;
    boolean blockThirdPartyCookies;
    int textZoom;
    PageRefreshRate pageRefreshRate;
    private HistoryAutoClear historyAutoClear;
    private long historyClearAt;

    AppSettings(Activity activity) {
        preferences = activity.getSharedPreferences("app_settings", Context.MODE_PRIVATE);
        look = readChoice(LOOK, Look.SYSTEM);
        lightLook = readLook(LIGHT_LOOK, Look.LIGHT, false);
        darkLook = readLook(DARK_LOOK, Look.DARK, true);
        // The legacy key also carries explicitly chosen themes from earlier releases.
        if (look != Look.SYSTEM) selectLook(look);
        accent = readChoice("accent", Accent.SEARCH);
        toolbarAtTop = preferences.getBoolean("toolbar_at_top", false);
        compactTabs = preferences.getBoolean("compact_tabs", false);
        fullAddress = preferences.getBoolean("full_address", false);
        pageCard = preferences.getBoolean("page_card", false);
        loadingLine = preferences.getBoolean("loading_line", true);
        restoreTabs = preferences.getBoolean("restore_tabs", true);
        // The legacy key also held defaults during unrelated settings changes.
        confirmDownloads = preferences.getBoolean(DOWNLOAD_CONFIRMATION, false);
        desktopByDefault = preferences.getBoolean("desktop_by_default", false);
        darkPages = preferences.getBoolean("dark_pages", false);
        newTabsPrivate = preferences.getBoolean("new_tabs_private", false);
        recordHistory = preferences.getBoolean("record_history", true);
        historyAutoClear = readChoice(HISTORY_AUTO_CLEAR, HistoryAutoClear.OFF);
        historyClearAt = preferences.getLong(HISTORY_CLEAR_AT, 0L);
        localSuggestions = preferences.getBoolean("local_suggestions", true);
        siteShortcuts = preferences.getBoolean("site_shortcuts", true);
        reuseExternalTabs = preferences.getBoolean("reuse_external_tabs", true);
        allowAutoplay = preferences.getBoolean("allow_autoplay", false);
        blockThirdPartyCookies = preferences.getBoolean("block_third_party_cookies", true);
        PageRefreshRate defaultRate = PageRefreshRate.available(activity).contains(PageRefreshRate.HZ_120)
                ? PageRefreshRate.HZ_120 : PageRefreshRate.SYSTEM;
        pageRefreshRate = readChoice("page_refresh_rate", defaultRate);
        int savedZoom = preferences.getInt("text_zoom", 100);
        textZoom = savedZoom == 85 || savedZoom == 115 || savedZoom == 130 ? savedZoom : 100;
    }

    boolean needsFirstRun(Context context) {
        if (!preferences.contains(FIRST_RUN_FINISHED)) {
            // Existing installations already wrote browser state or preferences before setup was introduced.
            boolean existing = !preferences.getAll().isEmpty() || !BrowserData.preferences(context).getAll().isEmpty()
                    || PageEngine.hasSavedSettings(context) || MacHandoff.hasSavedPairing(context);
            SharedPreferences.Editor migration = preferences.edit().putBoolean(FIRST_RUN_FINISHED, existing);
            if (existing) migration.putBoolean(HOME_SEARCH_HINT_SEEN, true);
            migration.apply();
        }
        return !preferences.getBoolean(FIRST_RUN_FINISHED, false);
    }

    void finishFirstRun() {
        editSettings().putBoolean(FIRST_RUN_FINISHED, true).apply();
    }

    boolean shouldShowHomeSearchHint() {
        return !preferences.getBoolean(HOME_SEARCH_HINT_SEEN, false);
    }

    void markHomeSearchHintSeen() {
        preferences.edit().putBoolean(HOME_SEARCH_HINT_SEEN, true).apply();
    }

    boolean takePrivateTabShortcutHint() {
        if (preferences.getBoolean(PRIVATE_TAB_SHORTCUT_HINT_SEEN, false)) return false;
        preferences.edit().putBoolean(PRIVATE_TAB_SHORTCUT_HINT_SEEN, true).apply();
        return true;
    }

    boolean isDark(Configuration configuration) {
        return look.usesDark((configuration.uiMode & Configuration.UI_MODE_NIGHT_MASK)
                == Configuration.UI_MODE_NIGHT_YES);
    }

    boolean followsSystem() {
        return look == Look.SYSTEM;
    }

    Look activeLook(boolean dark) {
        return followsSystem() ? rememberedLook(dark) : look;
    }

    void setAppearanceMode(boolean dark) {
        look = rememberedLook(dark);
    }

    void setFollowSystem(boolean follow, boolean dark) {
        look = follow ? Look.SYSTEM : rememberedLook(dark);
    }

    void selectLook(Look choice) {
        if (choice.usesDark(false)) darkLook = choice;
        else lightLook = choice;
        if (!followsSystem()) look = choice;
    }

    boolean isAmoled(boolean dark) {
        return activeLook(dark) == Look.AMOLED;
    }

    Chrome chrome(boolean dark) {
        return chrome(activeLook(dark), dark);
    }

    static Chrome chrome(Look appearance, boolean dark) {
        return switch (appearance) {
            case AMOLED -> AMOLED_CHROME;
            case PARCHMENT -> PARCHMENT_CHROME;
            case TERRACOTTA -> TERRACOTTA_CHROME;
            case ROSEWOOD -> ROSEWOOD_CHROME;
            case SAGE -> SAGE_CHROME;
            case FOREST -> FOREST_CHROME;
            case GLACIER -> GLACIER_CHROME;
            case OCEAN -> OCEAN_CHROME;
            case TWILIGHT -> TWILIGHT_CHROME;
            case LAVENDER -> LAVENDER_CHROME;
            case AUBERGINE -> AUBERGINE_CHROME;
            default -> dark ? DARK_CHROME : LIGHT_CHROME;
        };
    }

    int accentColor(boolean dark) {
        return dark ? accent.darkInk : accent.lightInk;
    }

    int tintColor(boolean dark) {
        return dark ? accent.darkWash : accent.lightWash;
    }

    void setConfirmDownloads(boolean enabled) {
        confirmDownloads = enabled;
        preferences.edit().putBoolean(DOWNLOAD_CONFIRMATION, enabled).apply();
    }

    HistoryAutoClear historyAutoClear() {
        return historyAutoClear;
    }

    void setHistoryAutoClear(HistoryAutoClear interval, long now) {
        if (historyAutoClear == interval) return;
        historyAutoClear = interval;
        resetHistoryAutoClear(now);
    }

    long historyAutoClearDelay(long now) {
        long interval = historyAutoClear.intervalMillis;
        if (interval == 0) return Long.MAX_VALUE;
        if (historyClearAt == 0L || historyClearAt > now + interval) resetHistoryAutoClear(now);
        return Math.max(0L, historyClearAt - now);
    }

    void resetHistoryAutoClear(long now) {
        long interval = historyAutoClear.intervalMillis;
        historyClearAt = interval == 0 ? 0 : now + interval;
        preferences.edit().putString(HISTORY_AUTO_CLEAR, historyAutoClear.name())
                .putLong(HISTORY_CLEAR_AT, historyClearAt).apply();
    }

    void save() {
        editSettings().apply();
    }

    private SharedPreferences.Editor editSettings() {
        return preferences.edit()
                .putString(LOOK, look.name())
                .putString(LIGHT_LOOK, lightLook.name())
                .putString(DARK_LOOK, darkLook.name())
                .putString("accent", accent.name())
                .putBoolean("toolbar_at_top", toolbarAtTop)
                .putBoolean("compact_tabs", compactTabs)
                .putBoolean("full_address", fullAddress)
                .putBoolean("page_card", pageCard)
                .putBoolean("loading_line", loadingLine)
                .putBoolean("restore_tabs", restoreTabs)
                .putBoolean("desktop_by_default", desktopByDefault)
                .putBoolean("dark_pages", darkPages)
                .putBoolean("new_tabs_private", newTabsPrivate)
                .putBoolean("record_history", recordHistory)
                .putBoolean("local_suggestions", localSuggestions)
                .putBoolean("site_shortcuts", siteShortcuts)
                .putBoolean("reuse_external_tabs", reuseExternalTabs)
                .putBoolean("allow_autoplay", allowAutoplay)
                .putBoolean("block_third_party_cookies", blockThirdPartyCookies)
                .putString("page_refresh_rate", pageRefreshRate.name())
                .putInt("text_zoom", textZoom);
    }

    private Look rememberedLook(boolean dark) {
        return dark ? darkLook : lightLook;
    }

    private Look readLook(String key, Look fallback, boolean dark) {
        Look saved = readChoice(key, fallback);
        return saved != Look.SYSTEM && saved.usesDark(false) == dark ? saved : fallback;
    }

    private <T extends Enum<T>> T readChoice(String key, T fallback) {
        try {
            return Enum.valueOf(fallback.getDeclaringClass(), preferences.getString(key, fallback.name()));
        } catch (IllegalArgumentException ignored) {
            return fallback;
        }
    }
}
