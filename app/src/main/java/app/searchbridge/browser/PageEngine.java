package app.searchbridge.browser;

import android.annotation.SuppressLint;
import android.app.Activity;
import android.app.AlertDialog;
import android.content.ActivityNotFoundException;
import android.content.ClipData;
import android.content.ClipDescription;
import android.content.ClipboardManager;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.graphics.Bitmap;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.os.PersistableBundle;
import android.view.View;
import android.view.ViewGroup;
import android.view.inputmethod.EditorInfo;
import android.view.inputmethod.InputConnection;
import android.webkit.CookieManager;
import android.webkit.RenderProcessGoneDetail;
import android.webkit.WebChromeClient;
import android.webkit.WebResourceError;
import android.webkit.WebResourceRequest;
import android.webkit.WebResourceResponse;
import android.webkit.WebSettings;
import android.webkit.WebStorage;
import android.webkit.WebView;
import android.webkit.WebViewClient;
import android.widget.FrameLayout;

import androidx.webkit.WebSettingsCompat;
import androidx.webkit.WebStorageCompat;
import androidx.webkit.WebViewFeature;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.net.IDN;
import java.nio.charset.StandardCharsets;
import java.util.Arrays;
import java.util.Collections;
import java.util.Objects;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.Locale;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

final class PageEngine {
    private static final String BLOCKING = "blocking";
    private static final String REMOVE_CLICK_IDS = "remove_click_ids";
    private static final String UPGRADE_HTTP = "upgrade_http";
    interface Listener {
        void changed(BrowserData.Tab tab, boolean historyCommit);
        void progress(BrowserData.Tab tab, int percent);
        void openTab(String url);
        void linkMenu(String host, Runnable open, Runnable copy);
        void message(String text);
        void download(String url, String userAgent, String disposition, String mimeType);
    }

    private static boolean timersSuspended;
    private static final Pattern CHROMIUM_VERSION = Pattern.compile("Chrome/([0-9.]+)");
    private static final byte[] EMPTY_RESPONSE = new byte[0];
    // Source: Search-iOS Sources/Shield.swift, Copyright (c) 2026 Office Commun (MIT).
    private static final Set<String> BLOCKED = new HashSet<>(Arrays.asList(
            "doubleclick.net", "googlesyndication.com", "googleadservices.com",
            "googletagservices.com", "google-analytics.com", "googletagmanager.com",
            "adservice.google.com", "amazon-adsystem.com", "adnxs.com", "adsrvr.org",
            "criteo.com", "criteo.net", "taboola.com", "outbrain.com", "rubiconproject.com",
            "pubmatic.com", "openx.net", "casalemedia.com", "smartadserver.com",
            "sharethrough.com", "indexww.com", "bidswitch.net", "33across.com",
            "teads.tv", "moatads.com", "adroll.com", "scorecardresearch.com", "quantserve.com",
            "chartbeat.com", "hotjar.com", "mouseflow.com", "fullstory.com", "clarity.ms",
            "mixpanel.com", "amplitude.com", "segment.com", "segment.io", "branch.io",
            "appsflyer.com", "adjust.com", "analytics.tiktok.com", "connect.facebook.net",
            "ads-twitter.com", "analytics.twitter.com"
    ));

    private static final class Page {
        final BrowserData.Tab tab;
        WebView view;
        Bundle saved;
        volatile String documentHost = "";
        String displayedUrl = "";
        String failedUrl = "";
        int progress = 100;
        boolean reading;
        boolean desktop;
        int navigation;
        int document;

        Page(BrowserData.Tab tab) {
            this.tab = tab;
        }
    }

    private final Activity context;
    private final FrameLayout container;
    private final Listener listener;
    private final SharedPreferences preferences;
    private final PrivateProfiles privateProfiles;
    private final LinkedHashMap<BrowserData.Tab, Page> pages = new LinkedHashMap<>(16, 0.75f, true);
    private volatile boolean blocking;
    private volatile Set<String> exceptions;
    private BrowserData.Tab active;
    private boolean paused;
    private boolean backgrounded;
    private boolean pagePanelVisible = true;
    private AlertDialog externalPrompt;
    private final int liveTabLimit;
    private final int privateTabLimit;
    private boolean desktopDefault;
    private boolean darkenPages;
    private boolean allowAutoplay;
    private boolean blockThirdPartyCookies = true;
    private boolean removeClickIds;
    private boolean upgradeHttp;
    private boolean clearingSites;
    private int textZoom = 100;
    private String desktopUserAgent;
    private String readerScript;
    private String shieldScript;

    PageEngine(Activity context, FrameLayout container, Listener listener) {
        this(context, container, listener, null);
    }

    PageEngine(Activity context, FrameLayout container, Listener listener, PrivateProfiles retained) {
        this.context = context;
        this.container = container;
        this.listener = listener;
        android.app.ActivityManager manager = context.getSystemService(android.app.ActivityManager.class);
        boolean lowMemory = manager != null && manager.isLowRamDevice();
        liveTabLimit = lowMemory ? 2 : 6;
        privateTabLimit = lowMemory ? 1 : 2;
        preferences = savedSettings(context);
        blocking = preferences.getBoolean(BLOCKING, true);
        removeClickIds = preferences.getBoolean(REMOVE_CLICK_IDS, true);
        upgradeHttp = preferences.getBoolean(UPGRADE_HTTP, false);
        exceptions = new HashSet<>(preferences.getStringSet("blocking_exceptions", Collections.emptySet()));
        privateProfiles = retained == null ? new PrivateProfiles() : retained;
    }

    private static SharedPreferences savedSettings(Context context) {
        return context.getSharedPreferences("page_settings", Context.MODE_PRIVATE);
    }

    static boolean hasSavedSettings(Context context) {
        return !savedSettings(context).getAll().isEmpty();
    }

    static void setInitialPrivacy(Context context, boolean blockAds, boolean stripTrackers, boolean preferHttps) {
        savedSettings(context).edit().putBoolean(BLOCKING, blockAds)
                .putBoolean(REMOVE_CLICK_IDS, stripTrackers).putBoolean(UPGRADE_HTTP, preferHttps).apply();
    }

    PrivateProfiles privateProfiles() {
        return privateProfiles;
    }

    boolean privateAvailable() {
        return privateProfiles.available();
    }

    String displayedUrl(BrowserData.Tab tab) {
        Page page = pages.get(tab);
        return page != null && !page.displayedUrl.isEmpty() ? page.displayedUrl : tab.url;
    }

    View previewSurface(BrowserData.Tab tab) {
        if (tab == null || tab.privateTab || tab != active) return null;
        Page page = current();
        return page != null && page.view != null && tab.url.equals(page.displayedUrl) ? page.view : null;
    }

    void show(BrowserData.Tab tab) {
        Page previous = current();
        if (tab != active) invalidatePageActions(previous);
        if (previous != null && previous.view != null && active != tab) {
            previous.view.onPause();
            container.removeView(previous.view);
        }
        active = tab;
        if (tab == null) return;
        if (clearingSites && !tab.privateTab) return;

        if (isWeb(tab.url)) {
            Page page = pageFor(tab);
            if (page.view == null) {
                if (!createView(page)) return;
                navigate(page, prepareNavigation(tab.url, tab.privateTab), page.saved);
                page.saved = null;
            } else {
                applyDesktop(page, true);
            }
            attach(page);
            trimViews();
            listener.progress(tab, page.progress);
        } else {
            listener.progress(tab, 100);
        }
        listener.changed(tab, false);
    }

    void load(BrowserData.Tab tab, String url) {
        if (!isWeb(url)) {
            message(R.string.page_valid_url);
            return;
        }
        if (clearingSites && !tab.privateTab) {
            message(R.string.privacy_clearing_sites);
            return;
        }
        url = prepareNavigation(url, tab.privateTab);
        Page page = pageFor(tab);
        if (page.view == null && !createView(page)) return;
        if (!url.equals(tab.url)) tab.title = "";
        tab.url = url;
        page.saved = null;
        page.documentHost = host(Uri.parse(url));
        page.failedUrl = "";
        page.progress = 0;
        if (tab == active) attach(page);
        applyDesktop(page, false);
        navigate(page, url, null);
        listener.progress(tab, 0);
        listener.changed(tab, false);
        trimViews();
    }

    private void navigate(Page page, String url, Bundle saved) {
        WebView view = page.view;
        int navigation = ++page.navigation;
        invalidatePageActions(page);
        Runnable start = () -> {
            if (page.view != view || page.navigation != navigation) return;
            if (saved == null || view.restoreState(saved) == null) view.loadUrl(url);
        };
        if (page.tab.privateTab) privateProfiles.whenReady(page.tab, start);
        else start.run();
    }

    void close(BrowserData.Tab tab) {
        Page removed = pages.remove(tab);
        if (removed != null) {
            if (removed.view != null) removed.view.stopLoading();
            release(removed, false);
        }
        if (tab.privateTab) privateProfiles.close(tab);
        if (tab == active) active = null;
    }

    void destroy() {
        destroy(true);
    }

    java.util.Map<BrowserData.Tab, Bundle> retainTabStates() {
        java.util.Map<BrowserData.Tab, Bundle> states = new LinkedHashMap<>();
        for (Page page : pages.values()) {
            Bundle saved = page.saved;
            if (page.view != null) {
                Bundle snapshot = new Bundle();
                if (page.view.saveState(snapshot) != null) saved = snapshot;
            }
            if (saved != null) states.put(page.tab, saved);
        }
        return states;
    }

    void restoreTabStates(java.util.Map<BrowserData.Tab, Bundle> states) {
        states.forEach((tab, saved) -> pageFor(tab).saved = saved);
    }

    void destroy(boolean clearPrivate) {
        dismissExternalPrompt();
        for (Page page : pages.values()) {
            if (page.view != null) page.view.stopLoading();
            release(page, false);
        }
        pages.clear();
        active = null;
        if (clearPrivate) privateProfiles.closeAll();
    }

    void pause() {
        paused = true;
        invalidatePageActions(current());
        WebView view = currentView();
        if (view != null) view.onPause();
    }

    void resume() {
        paused = false;
        WebView view = currentView();
        if (view != null) view.onResume();
    }

    void setBackgrounded(boolean backgrounded) {
        this.backgrounded = backgrounded;
        for (Page page : pages.values()) {
            if (page.view != null) {
                syncTimers(page.view);
                break;
            }
        }
    }

    void setPagePanelVisible(boolean visible) {
        if (visible == pagePanelVisible) return;
        pagePanelVisible = visible;
        if (!visible) invalidatePageActions(current());
    }

    private void syncTimers(WebView view) {
        if (timersSuspended == backgrounded) return;
        if (backgrounded) view.pauseTimers();
        else view.resumeTimers();
        timersSuspended = backgrounded;
    }

    boolean canGoBack() {
        Page page = current();
        return page != null && page.view != null && (page.reading || page.view.canGoBack());
    }

    boolean canGoForward() {
        WebView view = currentView();
        return view != null && view.canGoForward();
    }

    boolean back() {
        Page page = current();
        if (page == null || page.view == null) return false;
        if (page.reading) {
            reload();
            return true;
        }
        if (!page.view.canGoBack()) return false;
        page.view.goBack();
        return true;
    }

    boolean forward() {
        WebView view = currentView();
        if (view == null || !view.canGoForward()) return false;
        view.goForward();
        return true;
    }

    void reload() {
        Page page = current();
        if (page != null && page.view != null) {
            if (page.tab.privateTab && !privateProfiles.ready(page.tab)) return;
            page.view.reload();
        } else if (active != null && isWeb(active.url)) {
            show(active);
        }
    }

    void reader() {
        Page page = current();
        if (page == null || page.view == null || page.progress < 100) {
            message(R.string.page_open_article);
            return;
        }
        if (page.reading) {
            reload();
            return;
        }
        if (readerScript == null) readerScript = readAsset("reader.js");
        if (readerScript.isEmpty()) {
            message(R.string.page_reading_unavailable);
            return;
        }
        WebView view = page.view;
        String startUrl = view.getUrl();
        view.evaluateJavascript(readerScript, result -> {
            if (page.view != view || page.tab != active || !Objects.equals(startUrl, view.getUrl())) return;
            page.reading = "\"read\"".equals(result);
            if (!page.reading) message(R.string.page_no_article);
            listener.changed(page.tab, false);
        });
    }

    void find(String query) {
        WebView view = currentView();
        if (view == null) return;
        if (query.isEmpty()) {
            view.clearMatches();
        } else {
            view.findAllAsync(query);
        }
    }

    void findNext(boolean forward) {
        WebView view = currentView();
        if (view != null) view.findNext(forward);
    }

    void clearFind() {
        WebView view = currentView();
        if (view != null) view.clearMatches();
    }

    void setDesktopDefault(boolean enabled) {
        if (desktopDefault == enabled) return;
        desktopDefault = enabled;
        Page page = current();
        if (page != null && page.view != null) applyDesktop(page, true);
    }

    void setTextZoom(int percent) {
        textZoom = Math.max(50, Math.min(percent, 200));
        for (Page page : pages.values()) {
            if (page.view != null) page.view.getSettings().setTextZoom(textZoom);
        }
    }

    boolean pageDarkAvailable() {
        return WebViewFeature.isFeatureSupported(WebViewFeature.ALGORITHMIC_DARKENING);
    }

    void setPageDark(boolean enabled) {
        darkenPages = enabled;
        for (Page page : pages.values()) {
            if (page.view != null) applyPageDark(page.view.getSettings());
        }
    }

    void setAllowAutoplay(boolean enabled) {
        if (allowAutoplay == enabled) return;
        allowAutoplay = enabled;
        for (Page page : pages.values()) {
            if (page.view != null) page.view.getSettings().setMediaPlaybackRequiresUserGesture(!enabled);
        }
    }

    void setBlockThirdPartyCookies(boolean blocked) {
        if (blockThirdPartyCookies == blocked) return;
        blockThirdPartyCookies = blocked;
        for (Page page : pages.values()) {
            if (page.view != null) applyCookiePolicy(page);
        }
    }

    private void applyCookiePolicy(Page page) {
        CookieManager.getInstance().setAcceptThirdPartyCookies(
                page.view, !blockThirdPartyCookies && !page.tab.privateTab);
    }

    String prepareNavigation(String url, boolean privateTab) {
        return NavigationPrivacy.prepare(url, privateTab || removeClickIds, upgradeHttp);
    }

    boolean removesClickIds() {
        return removeClickIds;
    }

    void setRemoveClickIds(boolean enabled) {
        removeClickIds = enabled;
        preferences.edit().putBoolean(REMOVE_CLICK_IDS, enabled).apply();
    }

    boolean upgradesHttp() {
        return upgradeHttp;
    }

    void setUpgradeHttp(boolean enabled) {
        upgradeHttp = enabled;
        preferences.edit().putBoolean(UPGRADE_HTTP, enabled).apply();
    }

    boolean canClearSiteData() {
        return WebViewFeature.isFeatureSupported(WebViewFeature.DELETE_BROWSING_DATA);
    }

    @SuppressLint("RequiresFeature") // canClearSiteData checks the required WebView feature.
    void clearSiteData() {
        if (clearingSites) return;
        boolean full = canClearSiteData();
        clearingSites = true;
        for (Page page : pages.values()) {
            if (!page.tab.privateTab && page.view != null) {
                page.view.stopLoading();
                release(page, true);
            }
        }
        Runnable finish = () -> {
            clearingSites = false;
            if (context.isDestroyed()) return;
            if (active != null && !active.privateTab) show(active);
            message(full ? R.string.privacy_sites_cleared : R.string.privacy_cookies_cleared);
        };
        if (full) {
            // Ordinary spaces share the default store. A private session uses a different store.
            WebStorageCompat.deleteBrowsingData(WebStorage.getInstance(), finish);
        } else {
            // Providers without browsing-data deletion cannot create our private profile.
            CookieManager manager = CookieManager.getInstance();
            manager.removeAllCookies(ignored -> {
                manager.flush();
                finish.run();
            });
        }
    }

    void clearResourceCache() {
        WebView view = currentView();
        if (view == null) {
            WebView temporary = new WebView(context);
            temporary.clearCache(true);
            temporary.destroy();
        } else {
            view.clearCache(true);
        }
        message(R.string.privacy_cache_cleared);
    }

    private void applyDesktop(Page page, boolean reloadCurrent) {
        if (page.desktop == desktopDefault) return;
        WebSettings settings = page.view.getSettings();
        if (desktopDefault && desktopUserAgent == null) {
            Matcher chromium = CHROMIUM_VERSION.matcher(WebSettings.getDefaultUserAgent(context));
            if (!chromium.find()) return;
            desktopUserAgent = "Mozilla/5.0 (X11; Linux x86_64) AppleWebKit/537.36 "
                    + "(KHTML, like Gecko) Chrome/" + chromium.group(1) + " Safari/537.36";
        }
        page.desktop = desktopDefault;
        boolean loaded = reloadCurrent && page.view.getUrl() != null && page.view.getProgress() == 100;
        settings.setUserAgentString(desktopDefault ? desktopUserAgent : null);
        if (loaded) page.view.reload();
    }

    private void applyPageDark(WebSettings settings) {
        if (WebViewFeature.isFeatureSupported(WebViewFeature.ALGORITHMIC_DARKENING)) {
            WebSettingsCompat.setAlgorithmicDarkeningAllowed(settings, darkenPages);
        }
    }

    boolean blocking() {
        return blocking;
    }

    void setBlocking(boolean enabled) {
        if (enabled == blocking) return;
        blocking = enabled;
        preferences.edit().putBoolean(BLOCKING, enabled).apply();
        reload();
    }

    boolean blockingCurrentSite() {
        return active != null && isWeb(active.url) &&
                blockedFor(active, host(Uri.parse(active.url)));
    }

    void toggleBlockingCurrentSite() {
        if (active == null || !isWeb(active.url)) return;
        String host = host(Uri.parse(active.url));
        if (active.privateTab) {
            privateProfiles.toggleAds(active, host);
        } else {
            Set<String> changed = new HashSet<>(exceptions);
            if (!changed.remove(host)) changed.add(host);
            exceptions = changed;
            preferences.edit().putStringSet("blocking_exceptions", changed).apply();
        }
        reload();
    }

    private boolean blockedFor(BrowserData.Tab tab, String documentHost) {
        return blocking && !documentHost.isEmpty() &&
                !(tab.privateTab ? privateProfiles.allowsAds(tab, documentHost) : exceptions.contains(documentHost));
    }

    private Page pageFor(BrowserData.Tab tab) {
        Page page = pages.get(tab);
        if (page == null) {
            page = new Page(tab);
            pages.put(tab, page);
        }
        return page;
    }

    private Page current() {
        return active == null ? null : pages.get(active);
    }

    private WebView currentView() {
        Page page = current();
        return page == null ? null : page.view;
    }

    private void attach(Page page) {
        WebView view = page.view;
        if (view.getParent() != container) {
            container.addView(view, new FrameLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
        }
        if (!paused) view.onResume();
    }

    private void trimViews() {
        int live = 0;
        int privateLive = 0;
        for (Page page : pages.values()) {
            if (page.view == null) continue;
            live++;
            if (page.tab.privateTab) privateLive++;
        }
        for (Page page : pages.values()) {
            if (privateLive <= privateTabLimit) break;
            if (page.view == null || !page.tab.privateTab || page.tab == active) continue;
            release(page, true);
            privateLive--;
            live--;
        }
        for (Page page : pages.values()) {
            if (live <= liveTabLimit) break;
            if (page.view == null || page.tab == active) continue;
            release(page, true);
            live--;
        }
    }

    void trimMemory() {
        for (Page page : pages.values()) {
            if (page.tab != active) release(page, true);
        }
    }

    private void release(Page page, boolean keepHistory) {
        WebView view = page.view;
        if (view == null) return;
        invalidatePageActions(page);
        page.view = null;
        if (page.tab.privateTab) privateProfiles.cancelNavigation(page.tab);
        if (view.getParent() == container) container.removeView(view);
        if (keepHistory) {
            Bundle history = new Bundle();
            if (view.saveState(history) != null) page.saved = history;
        }
        page.reading = false;
        page.desktop = false;
        page.progress = 100;
        page.displayedUrl = "";
        view.destroy();
    }

    @SuppressLint("SetJavaScriptEnabled")
    @SuppressWarnings("deprecation")
    private boolean createView(Page page) {
        WebView view = page.tab.privateTab ? new PrivateWebView(context) : new WebView(context);
        if (page.tab.privateTab && !privateProfiles.attach(page.tab, view)) {
            view.destroy();
            privateProfiles.close(page.tab);
            listener.progress(page.tab, 100);
            message(R.string.page_private_unavailable);
            return false;
        }
        page.view = view;
        syncTimers(view);
        view.setRendererPriorityPolicy(WebView.RENDERER_PRIORITY_IMPORTANT, true);
        if (isWeb(page.tab.url)) page.documentHost = host(Uri.parse(page.tab.url));
        WebSettings settings = view.getSettings();
        settings.setAllowFileAccess(false);
        settings.setAllowContentAccess(false);
        settings.setAllowFileAccessFromFileURLs(false);
        settings.setAllowUniversalAccessFromFileURLs(false);
        settings.setJavaScriptEnabled(true);
        settings.setDomStorageEnabled(true);
        settings.setSafeBrowsingEnabled(true);
        settings.setMixedContentMode(WebSettings.MIXED_CONTENT_NEVER_ALLOW);
        settings.setGeolocationEnabled(false);
        settings.setSupportMultipleWindows(false);
        settings.setJavaScriptCanOpenWindowsAutomatically(false);
        settings.setMediaPlaybackRequiresUserGesture(!allowAutoplay);
        settings.setLoadWithOverviewMode(true);
        settings.setUseWideViewPort(true);
        settings.setBuiltInZoomControls(true);
        settings.setDisplayZoomControls(false);
        settings.setTextZoom(textZoom);
        applyDesktop(page, false);
        applyPageDark(settings);
        if (page.tab.privateTab) {
            settings.setCacheMode(WebSettings.LOAD_NO_CACHE);
            settings.setDisabledActionModeMenuItems(WebSettings.MENU_ITEM_PROCESS_TEXT
                    | WebSettings.MENU_ITEM_SHARE | WebSettings.MENU_ITEM_WEB_SEARCH);
            view.setSaveEnabled(false);
            view.setImportantForAutofill(View.IMPORTANT_FOR_AUTOFILL_NO_EXCLUDE_DESCENDANTS);
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                view.setImportantForContentCapture(View.IMPORTANT_FOR_CONTENT_CAPTURE_NO_EXCLUDE_DESCENDANTS);
            }
        }
        applyCookiePolicy(page);

        view.setWebViewClient(new PageClient(page));
        view.setWebChromeClient(new WebChromeClient() {
            @Override
            public void onProgressChanged(WebView source, int percent) {
                if (page.view != source) return;
                page.progress = percent;
                listener.progress(page.tab, percent);
            }

            @Override
            public void onReceivedTitle(WebView source, String title) {
                if (page.view != source || !isWeb(source.getUrl()) || source.getUrl().equals(page.failedUrl)) return;
                page.tab.title = BrowserData.pageTitle(title);
                listener.changed(page.tab, false);
            }
        });
        view.setDownloadListener((url, agent, disposition, mime, size) -> {
            if (acceptsPageAction(page, view) && isWeb(url)) {
                if (page.tab.privateTab) message(R.string.page_private_download);
                else listener.download(url, agent, disposition, mime);
            }
        });
        view.setOnLongClickListener(item -> linkOptions(page, view));
        if (paused || page.tab != active) view.onPause();
        return true;
    }

    private static final class PrivateWebView extends WebView {
        PrivateWebView(Context context) {
            super(context);
        }

        @Override public InputConnection onCreateInputConnection(EditorInfo editor) {
            InputConnection connection = super.onCreateInputConnection(editor);
            if (connection != null) editor.imeOptions |= EditorInfo.IME_FLAG_NO_PERSONALIZED_LEARNING;
            return connection;
        }
    }

    private boolean linkOptions(Page page, WebView view) {
        if (!acceptsPageAction(page, view)) return false;
        WebView.HitTestResult result = view.getHitTestResult();
        if (result == null || result.getType() != WebView.HitTestResult.SRC_ANCHOR_TYPE ||
                !isWeb(result.getExtra())) return false;
        String url = result.getExtra();
        String source = view.getUrl();
        if (!isWeb(source)) return false;
        int document = page.document;
        listener.linkMenu(host(Uri.parse(url)), () -> {
            if (isCurrentDocument(page, view, source, document)) listener.openTab(url);
        }, () -> {
            if (!isCurrentDocument(page, view, source, document)) return;
            ClipboardManager clipboard = context.getSystemService(ClipboardManager.class);
            if (clipboard == null) return;
            ClipData clip = ClipData.newPlainText("Link", url);
            if (page.tab.privateTab && Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                PersistableBundle hint = new PersistableBundle();
                hint.putBoolean(ClipDescription.EXTRA_IS_SENSITIVE, true);
                clip.getDescription().setExtras(hint);
            }
            clipboard.setPrimaryClip(clip);
        });
        return true;
    }

    private boolean acceptsPageAction(Page page, WebView view) {
        return page.view == view && page.tab == active && pagePanelVisible && !paused && !backgrounded
                && view.isShown() && !context.isFinishing() && !context.isDestroyed();
    }

    private boolean isCurrentDocument(Page page, WebView view, String url, int document) {
        return acceptsPageAction(page, view) && page.document == document && url.equals(view.getUrl());
    }

    private void invalidatePageActions(Page page) {
        if (page == null) return;
        page.document++;
        if (page.tab == active) dismissExternalPrompt();
    }

    private static Intent externalIntent(Uri uri) {
        Uri destination = uri.normalizeScheme();
        String scheme = destination.getScheme();
        String argument = destination.getEncodedSchemeSpecificPart();
        if (scheme == null || !destination.isOpaque() || argument == null || argument.isEmpty()
                || destination.toString().chars().anyMatch(Character::isISOControl)) return null;
        return switch (scheme) {
            case "tel" -> new Intent(Intent.ACTION_DIAL, destination);
            case "mailto", "sms" -> new Intent(Intent.ACTION_SENDTO, destination);
            case "geo" -> new Intent(Intent.ACTION_VIEW, destination).addCategory(Intent.CATEGORY_BROWSABLE);
            default -> null;
        };
    }

    private void confirmExternal(Page page, WebView view, Uri uri) {
        if (externalPrompt != null || !acceptsPageAction(page, view)) return;
        String source = view.getUrl();
        if (!isWeb(source)) return;
        Intent destination = externalIntent(uri);
        if (destination == null) return;
        int document = page.document;
        AlertDialog prompt = new AlertDialog.Builder(context)
                .setMessage(R.string.page_confirm_external)
                .setNegativeButton(android.R.string.cancel, null)
                .setPositiveButton(R.string.page_open_external, (dialog, button) -> {
                    if (!isCurrentDocument(page, view, source, document)) return;
                    try {
                        context.startActivity(destination);
                    } catch (ActivityNotFoundException | SecurityException ignored) {
                        message(R.string.page_no_app);
                    }
                })
                .create();
        externalPrompt = prompt;
        prompt.setOnDismissListener(dialog -> {
            if (externalPrompt == prompt) externalPrompt = null;
        });
        prompt.show();
    }

    private void dismissExternalPrompt() {
        if (externalPrompt == null) return;
        externalPrompt.dismiss();
        externalPrompt = null;
    }

    private final class PageClient extends WebViewClient {
        private final Page page;

        PageClient(Page page) {
            this.page = page;
        }

        @Override
        public boolean shouldOverrideUrlLoading(WebView view, WebResourceRequest request) {
            if (page.view != view) return true;
            Uri url = request.getUrl();
            if (isWeb(url)) {
                if (request.isForMainFrame()) {
                    String requested = url.toString();
                    if (!BrowserData.isPage(requested)) return true;
                    if ("GET".equals(request.getMethod())) {
                        String destination = NavigationPrivacy.prepare(requested,
                                page.tab.privateTab || removeClickIds, upgradeHttp && !request.isRedirect());
                        if (!destination.equals(requested)) {
                            page.documentHost = host(Uri.parse(destination));
                            view.loadUrl(destination);
                            return true;
                        }
                    }
                    page.documentHost = host(url);
                }
                return false;
            }
            String scheme = url.getScheme();
            if (!request.isForMainFrame()) {
                return !("about".equals(scheme) || "blob".equals(scheme) || "data".equals(scheme));
            }
            if (request.hasGesture() && !request.isRedirect()) confirmExternal(page, view, url);
            return true;
        }

        @Override
        public WebResourceResponse shouldInterceptRequest(WebView view, WebResourceRequest request) {
            if (request.isForMainFrame()) {
                return isWeb(request.getUrl().toString()) ? null : emptyResponse(403, "Forbidden");
            }
            String top = page.documentHost;
            if (!blockedFor(page.tab, top)) return null;
            String domain = host(request.getUrl());
            for (String parent = domain; !parent.isEmpty(); parent = parentDomain(parent)) {
                if (BLOCKED.contains(parent) && !domainMatches(top, parent)) {
                    return emptyResponse(204, "No Content");
                }
            }
            return null;
        }

        @Override
        public void onPageStarted(WebView view, String url, Bitmap favicon) {
            if (page.view != view || !isWeb(url)) return;
            invalidatePageActions(page);
            page.documentHost = host(Uri.parse(url));
            page.failedUrl = "";
            page.reading = false;
            page.tab.url = url;
            listener.changed(page.tab, false);
        }

        @Override
        public void doUpdateVisitedHistory(WebView view, String url, boolean isReload) {
            if (page.view != view || !isWeb(url)) return;
            boolean sameDocument = view.getProgress() == 100 && !url.equals(page.tab.url);
            if (sameDocument && NavigationPrivacy.sameOrigin(url, page.displayedUrl)) page.displayedUrl = url;
            page.tab.url = url;
            page.documentHost = host(Uri.parse(url));
            listener.changed(page.tab, !page.tab.privateTab && sameDocument);
        }

        @Override
        public void onPageCommitVisible(WebView view, String url) {
            if (page.view != view || !isWeb(url)) return;
            page.displayedUrl = url;
            listener.changed(page.tab, false);
        }

        @Override
        public void onPageFinished(WebView view, String url) {
            if (page.view != view || !isWeb(url) || !url.equals(view.getUrl()) || url.equals(page.failedUrl)) return;
            page.tab.url = url;
            String title = view.getTitle();
            if (title != null && !title.isEmpty()) page.tab.title = BrowserData.pageTitle(title);
            listener.changed(page.tab, !page.tab.privateTab);
            if (blockedFor(page.tab, page.documentHost)) {
                if (shieldScript == null) shieldScript = readAsset("shield.js");
                if (!shieldScript.isEmpty()) view.evaluateJavascript(shieldScript, null);
            }
        }

        @Override
        public void onReceivedError(WebView view, WebResourceRequest request, WebResourceError error) {
            if (page.view != view || !request.isForMainFrame()) return;
            page.failedUrl = request.getUrl().toString();
            page.progress = 100;
            listener.progress(page.tab, 100);
            if (page.tab == active) message(R.string.page_load_error);
        }

        @Override
        public boolean onRenderProcessGone(WebView view, RenderProcessGoneDetail detail) {
            if (page.view == view) {
                release(page, false);
                if (page.tab == active) {
                    listener.progress(page.tab, 100);
                    listener.changed(page.tab, false);
                    message(R.string.page_renderer_error);
                }
            }
            return true;
        }
    }

    private void message(int resId) {
        listener.message(context.getString(resId));
    }

    private String readAsset(String name) {
        try (InputStream input = context.getAssets().open(name)) {
            ByteArrayOutputStream output = new ByteArrayOutputStream();
            byte[] buffer = new byte[8192];
            int count;
            while ((count = input.read(buffer)) != -1) output.write(buffer, 0, count);
            return new String(output.toByteArray(), StandardCharsets.UTF_8);
        } catch (IOException ignored) {
            return "";
        }
    }

    private static boolean isWeb(String url) {
        return BrowserData.isPage(url);
    }

    private static WebResourceResponse emptyResponse(int status, String reason) {
        return new WebResourceResponse("text/plain", "UTF-8", status, reason,
                Collections.emptyMap(), new ByteArrayInputStream(EMPTY_RESPONSE));
    }

    private static boolean isWeb(Uri url) {
        String scheme = url.getScheme();
        return ("https".equalsIgnoreCase(scheme) || "http".equalsIgnoreCase(scheme)) &&
                url.isHierarchical() && !host(url).isEmpty() && url.getUserInfo() == null;
    }

    private static String host(Uri uri) {
        String host = uri.getHost();
        if (host == null || host.isEmpty()) return "";
        try {
            for (int i = 0; i < host.length(); i++) {
                if (host.charAt(i) <= 127) continue;
                host = IDN.toASCII(host);
                break;
            }
        } catch (IllegalArgumentException notAHost) {
            return "";
        }
        host = host.toLowerCase(Locale.ROOT);
        return host.endsWith(".") ? host.substring(0, host.length() - 1) : host;
    }

    private static boolean domainMatches(String host, String domain) {
        return host.equals(domain) || host.endsWith("." + domain);
    }

    private static String parentDomain(String host) {
        int next = host.indexOf('.');
        return next < 0 ? "" : host.substring(next + 1);
    }
}
