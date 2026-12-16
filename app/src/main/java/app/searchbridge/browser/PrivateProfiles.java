package app.searchbridge.browser;

import android.annotation.SuppressLint;
import android.webkit.WebView;

import androidx.webkit.Profile;
import androidx.webkit.ProfileStore;
import androidx.webkit.WebStorageCompat;
import androidx.webkit.WebViewCompat;
import androidx.webkit.WebViewFeature;

import java.util.ArrayList;
import java.util.Collections;
import java.util.HashSet;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

/** One named WebView profile per live private tab. Tab-to-profile ownership is only in memory. */
@SuppressLint("RequiresFeature") // Both required WebView features are checked at construction time.
final class PrivateProfiles {
    private static final String PREFIX = "search_private_";
    private static boolean swept;

    private static final class Session {
        final String name = PREFIX + UUID.randomUUID();
        Profile profile;
        boolean ready;
        Runnable pendingNavigation;
        volatile Set<String> exceptions = Collections.emptySet();
    }

    private final boolean available;
    private final ConcurrentHashMap<BrowserData.Tab, Session> sessions = new ConcurrentHashMap<>();

    PrivateProfiles() {
        boolean multiProfile = WebViewFeature.isFeatureSupported(WebViewFeature.MULTI_PROFILE);
        available = multiProfile && WebViewFeature.isFeatureSupported(WebViewFeature.DELETE_BROWSING_DATA);
        if (multiProfile && !swept) {
            swept = true;
            ProfileStore store = ProfileStore.getInstance();
            for (String saved : store.getAllProfileNames()) {
                if (saved.startsWith(PREFIX)) deleteProfile(saved);
            }
        }
    }

    boolean available() {
        return available;
    }

    boolean attach(BrowserData.Tab tab, WebView view) {
        if (!available || !tab.privateTab) return false;
        Session session = sessions.computeIfAbsent(tab, ignored -> new Session());
        try {
            WebViewCompat.setProfile(view, session.name);
            if (session.profile == null) {
                Profile fresh = WebViewCompat.getProfile(view);
                if (!session.name.equals(fresh.getName())) return false;
                session.profile = fresh;
                // Prepare the named WebView store before any page can use it.
                WebStorageCompat.deleteBrowsingData(fresh.getWebStorage(), () -> finishPreparation(tab, session));
            }
            return true;
        } catch (IllegalStateException | UnsupportedOperationException error) {
            // The caller destroys the view before closing the session.
            return false;
        }
    }

    void whenReady(BrowserData.Tab tab, Runnable task) {
        Session session = sessions.get(tab);
        if (session == null) return;
        if (session.ready) task.run();
        else session.pendingNavigation = task;
    }

    void cancelNavigation(BrowserData.Tab tab) {
        Session session = sessions.get(tab);
        if (session != null) session.pendingNavigation = null;
    }

    boolean ready(BrowserData.Tab tab) {
        Session session = sessions.get(tab);
        return session != null && session.ready;
    }

    private void finishPreparation(BrowserData.Tab tab, Session session) {
        if (sessions.get(tab) != session) return;
        session.ready = true;
        Runnable task = session.pendingNavigation;
        session.pendingNavigation = null;
        if (task != null) task.run();
    }

    boolean allowsAds(BrowserData.Tab tab, String host) {
        Session session = sessions.get(tab);
        return session != null && session.exceptions.contains(host);
    }

    void toggleAds(BrowserData.Tab tab, String host) {
        Session session = sessions.get(tab);
        if (session == null) return;
        Set<String> updated = new HashSet<>(session.exceptions);
        if (!updated.remove(host)) updated.add(host);
        session.exceptions = updated;
    }

    void close(BrowserData.Tab tab) {
        Session expired = sessions.remove(tab);
        if (expired == null) return;
        expired.pendingNavigation = null;
        String name = expired.name;
        if (deleteProfile(name) || expired.profile == null) return;

        // Some providers keep a used profile loaded. Erase that specific store now and
        // let the next cold start retry removing the unused profile directory if needed.
        try {
            WebStorageCompat.deleteBrowsingData(expired.profile.getWebStorage(), () -> deleteProfile(name));
        } catch (IllegalStateException | UnsupportedOperationException error) {
            // The profile is no longer reachable from any tab. The startup sweep can retry.
        }
    }

    void closeAll() {
        for (BrowserData.Tab tab : new ArrayList<>(sessions.keySet())) close(tab);
    }

    private static boolean deleteProfile(String name) {
        try {
            return ProfileStore.getInstance().deleteProfile(name);
        } catch (IllegalStateException | UnsupportedOperationException error) {
            return false;
        }
    }
}
