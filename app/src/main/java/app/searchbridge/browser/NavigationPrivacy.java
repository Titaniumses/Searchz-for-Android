package app.searchbridge.browser;

import java.net.URI;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;

/** Navigation preferences adapted from Search for macOS. Copyright 2026 Office Commun, MIT. */
final class NavigationPrivacy {
    private static final Set<String> CLICK_IDS = new HashSet<>(Arrays.asList(
            "fbclid", "gclid", "dclid", "gbraid", "wbraid", "msclkid", "yclid",
            "twclid", "ttclid", "mc_eid", "igshid", "igsh", "_hsenc", "_hsmi", "mkt_tok"));
    private static final Set<String> SIGNATURES = new HashSet<>(Arrays.asList(
            "x-amz-signature", "x-goog-signature", "signature", "sig"));

    private NavigationPrivacy() { }

    static boolean sameOrigin(String first, String second) {
        URI a = BrowserData.webUri(first);
        URI b = BrowserData.webUri(second);
        return a != null && b != null && a.getHost() != null && a.getHost().equals(b.getHost())
                && a.getScheme().equals(b.getScheme()) && originPort(a) == originPort(b);
    }

    private static int originPort(URI origin) {
        int port = origin.getPort();
        if (port != -1) return port;
        return "https".equals(origin.getScheme()) ? 443 : 80;
    }

    static String prepare(String url, boolean removeClickIds, boolean upgradeHttp) {
        if (url == null || ((!removeClickIds || url.indexOf('?') < 0)
                && (!upgradeHttp || !url.regionMatches(true, 0, "http://", 0, 7)))) return url;
        URI address = BrowserData.webUri(url);
        if (address == null) return url;
        List<String> retained = null;
        String query = address.getRawQuery();
        if (query != null && !query.isEmpty()) {
            String[] fields = query.split("&", -1);
            List<String> kept = new ArrayList<>(fields.length);
            for (String field : fields) {
                String name = queryName(field);
                if (SIGNATURES.contains(name)) return url;
                if (!removeClickIds || !CLICK_IDS.contains(name)) kept.add(field);
            }
            if (kept.size() != fields.length) retained = kept;
        }
        String result = retained == null ? url : replaceQuery(url, retained);
        if (upgradeHttp && "http".equals(address.getScheme()) && isStandardPublicAddress(address)) {
            int authorityEnd = 7;
            while (authorityEnd < result.length() && "/?#".indexOf(result.charAt(authorityEnd)) < 0) {
                authorityEnd++;
            }
            // An explicit :80 belongs to HTTP, not to the HTTPS destination.
            result = "https://" + address.getHost() + result.substring(authorityEnd);
        }
        return result;
    }

    private static boolean isStandardPublicAddress(URI address) {
        if (address.getPort() != -1 && address.getPort() != 80) return false;
        String host = address.getHost();
        if (host == null || host.indexOf(':') >= 0 || BrowserData.isLocal(host)) return false;
        String name = host.endsWith(".") ? host.substring(0, host.length() - 1) : host;
        int next = name.lastIndexOf('.');
        if (next < 1) return false;
        String tld = name.substring(next + 1);
        return !tld.equals("test") && !tld.equals("onion")
                && (tld.startsWith("xn--")
                || (tld.length() >= 2 && tld.chars().allMatch(c -> c >= 'a' && c <= 'z')));
    }

    private static String queryName(String field) {
        int equals = field.indexOf('=');
        String name = equals < 0 ? field : field.substring(0, equals);
        if (name.indexOf('%') < 0) return name.toLowerCase(Locale.ROOT);
        // These names are ASCII. Decode valid percent escapes without normalizing the URL.
        StringBuilder decoded = new StringBuilder(name.length());
        for (int i = 0; i < name.length(); i++) {
            char current = name.charAt(i);
            if (current == '%' && i + 2 < name.length()) {
                int high = Character.digit(name.charAt(i + 1), 16);
                int low = Character.digit(name.charAt(i + 2), 16);
                if (high >= 0 && low >= 0) {
                    current = (char) (high * 16 + low);
                    i += 2;
                }
            }
            decoded.append(current);
        }
        return decoded.toString().toLowerCase(Locale.ROOT);
    }

    private static String replaceQuery(String url, List<String> fields) {
        int mark = url.indexOf('?');
        int fragment = url.indexOf('#', mark + 1);
        return url.substring(0, mark) + (fields.isEmpty() ? "" : "?" + String.join("&", fields))
                + (fragment < 0 ? "" : url.substring(fragment));
    }
}
