package app.searchbridge.browser;

import android.content.res.AssetManager;
import android.net.Uri;
import android.util.Log;

import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

final class ContentBlocklist {
    // Source: Search-iOS Sources/Shield.swift, Copyright (c) 2026 Office Commun (MIT).
    private static final String[] BASE_DOMAINS = {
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
    };

    private static volatile ContentBlocklist cached;
    private final String[] blocked;
    private final String[] allowed;
    private final String[] guarded;
    private final String[] exactHosts;
    private final Map<String, List<PathRule>> paths;

    static {
        Arrays.sort(BASE_DOMAINS);
    }

    private ContentBlocklist(String[] blocked, String[] allowed, String[] guarded, String[] exactHosts,
                             Map<String, List<PathRule>> paths) {
        this.blocked = blocked;
        this.allowed = allowed;
        this.guarded = guarded;
        this.exactHosts = exactHosts;
        this.paths = paths;
        Arrays.sort(blocked);
        Arrays.sort(allowed);
        Arrays.sort(guarded);
        Arrays.sort(exactHosts);
    }

    // Called from WebView's request thread. The home screen and opt-out do not load the asset.
    static ContentBlocklist forRequests(AssetManager assets) {
        ContentBlocklist rules = cached;
        if (rules != null) return rules;
        synchronized (ContentBlocklist.class) {
            if (cached != null) return cached;
            try (InputStream easylist = assets.open("content-filters.txt");
                 InputStream adaway = assets.open("adaway-hosts.txt")) {
                cached = read(easylist, adaway);
            } catch (IOException error) {
                Log.w("SearchzContentBlocklist", "Bundled filter data could not be opened", error);
                cached = new ContentBlocklist(new String[0], new String[0], new String[0], new String[0],
                        Collections.emptyMap());
            }
            return cached;
        }
    }

    static ContentBlocklist read(InputStream easylist, InputStream adaway) throws IOException {
        ArrayList<String> blocked = new ArrayList<>();
        ArrayList<String> allowed = new ArrayList<>();
        ArrayList<String> guarded = new ArrayList<>();
        ArrayList<String> exactHosts = new ArrayList<>();
        Map<String, List<PathRule>> paths = new HashMap<>();
        try (BufferedReader reader = reader(easylist)) {
            String line;
            while ((line = reader.readLine()) != null) {
                if (line.isEmpty() || line.charAt(0) == '!') continue;
                if (line.charAt(0) == '@') {
                    allowed.add(line.substring(1));
                    continue;
                }
                if (line.charAt(0) == '~') {
                    guarded.add(line.substring(1));
                    continue;
                }
                int slash = line.indexOf('/');
                if (slash < 0) {
                    blocked.add(line);
                } else {
                    boolean boundary = line.endsWith("^");
                    String prefix = line.substring(slash, line.length() - (boundary ? 1 : 0));
                    paths.computeIfAbsent(line.substring(0, slash), ignored -> new ArrayList<>())
                            .add(new PathRule(prefix, boundary));
                }
            }
        }
        try (BufferedReader reader = reader(adaway)) {
            String line;
            while ((line = reader.readLine()) != null) {
                if (!line.isEmpty() && line.charAt(0) != '!') exactHosts.add(line);
            }
        }
        return new ContentBlocklist(blocked.toArray(new String[0]), allowed.toArray(new String[0]),
                guarded.toArray(new String[0]), exactHosts.toArray(new String[0]), paths);
    }

    private static BufferedReader reader(InputStream stream) {
        return new BufferedReader(new InputStreamReader(stream, StandardCharsets.UTF_8));
    }

    boolean blocks(String requestHost, String documentHost, Uri request) {
        boolean found = Arrays.binarySearch(exactHosts, requestHost) >= 0
                && !isSameOrChild(documentHost, requestHost);
        boolean baseline = false;
        boolean guardedDestination = false;
        String path = null;
        for (String domain = requestHost; !domain.isEmpty(); domain = parentDomain(domain)) {
            if (Arrays.binarySearch(allowed, domain) >= 0) return false;
            if (!baseline && Arrays.binarySearch(BASE_DOMAINS, domain) >= 0
                    && !isSameOrChild(documentHost, domain)) baseline = true;
            if (!guardedDestination && Arrays.binarySearch(guarded, domain) >= 0) guardedDestination = true;
            if (found || guardedDestination) continue;
            if (Arrays.binarySearch(blocked, domain) >= 0 && !isSameOrChild(documentHost, domain)) {
                found = true;
                continue;
            }
            List<PathRule> candidates = paths.get(domain);
            if (candidates == null) continue;
            if (path == null) {
                String encoded = request.getEncodedPath();
                path = encoded == null ? "" : encoded.toLowerCase(Locale.ROOT);
            }
            for (PathRule candidate : candidates) {
                if (!candidate.matches(path)) continue;
                found = true;
                break;
            }
        }
        return baseline || found && !guardedDestination;
    }

    private static String parentDomain(String host) {
        int next = host.indexOf('.');
        return next < 0 ? "" : host.substring(next + 1);
    }

    private static boolean isSameOrChild(String host, String domain) {
        return host.equals(domain) || host.endsWith("." + domain);
    }

    private record PathRule(String prefix, boolean boundary) {
        boolean matches(String path) {
            if (!path.startsWith(prefix)) return false;
            if (!boundary || path.length() == prefix.length()) return true;
            char next = path.charAt(prefix.length());
            return !(next >= 'a' && next <= 'z' || next >= '0' && next <= '9'
                    || next == '_' || next == '-' || next == '.' || next == '%');
        }
    }
}
