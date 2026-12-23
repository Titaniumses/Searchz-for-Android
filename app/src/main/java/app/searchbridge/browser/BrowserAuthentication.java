package app.searchbridge.browser;

import android.Manifest;
import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.content.pm.ResolveInfo;
import android.net.Uri;
import android.os.Build;
import android.webkit.WebSettings;

import androidx.webkit.WebSettingsCompat;
import androidx.webkit.WebViewFeature;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

final class BrowserAuthentication {
    static final Uri GOOGLE_ACCOUNTS = Uri.parse("https://accounts.google.com/");
    static final Uri GOOGLE_SEARCH_HOME = Uri.parse("https://www.google.com/");

    record Browser(CharSequence label, ComponentName component) { }

    private BrowserAuthentication() { }

    static void enablePasskeys(Context context, WebSettings settings) {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.UPSIDE_DOWN_CAKE
                || context.checkSelfPermission(Manifest.permission.CREDENTIAL_MANAGER_SET_ORIGIN)
                        != PackageManager.PERMISSION_GRANTED) return;
        // The system credential provider independently authorizes the browser's signing identity.
        if (WebViewFeature.isFeatureSupported(WebViewFeature.WEB_AUTHENTICATION)) {
            try {
                WebSettingsCompat.setWebAuthenticationSupport(settings,
                        WebSettingsCompat.WEB_AUTHENTICATION_SUPPORT_FOR_BROWSER);
            } catch (UnsupportedOperationException | SecurityException ignored) {
                // Older or restricted WebView builds can decline browser mode.
            }
        }
    }

    static String pageAddress(String address) {
        return address != null && isGoogleAccounts(Uri.parse(address)) ? GOOGLE_ACCOUNTS.toString() : address;
    }

    static boolean isGoogleAccounts(Uri url) {
        String host = url.getHost();
        if (!"accounts.google.com".equalsIgnoreCase(host) && !"accounts.google.com.".equalsIgnoreCase(host)) {
            return false;
        }
        String scheme = url.getScheme();
        int port = url.getPort();
        return ("https".equalsIgnoreCase(scheme) && (port == -1 || port == 443))
                || ("http".equalsIgnoreCase(scheme) && (port == -1 || port == 80));
    }

    static boolean isGoogleSearchVerification(Uri url) {
        if (!"https".equalsIgnoreCase(url.getScheme())) return false;
        String authority = url.getEncodedAuthority();
        if (!"www.google.com".equalsIgnoreCase(authority) && !"www.google.com:443".equalsIgnoreCase(authority)
                && !"google.com".equalsIgnoreCase(authority) && !"google.com:443".equalsIgnoreCase(authority)) {
            return false;
        }
        String path = url.getEncodedPath();
        return path != null && (path.equals("/sorry") || path.startsWith("/sorry/"));
    }

    static List<Browser> browsers(Context context, Uri address) {
        PackageManager manager = context.getPackageManager();
        List<Browser> browsers = new ArrayList<>();
        Set<String> packages = new HashSet<>();
        // A generic address keeps domain-specific App Link handlers out of the browser picker.
        Uri genericAddress = Uri.parse(address.getScheme() + "://browser-selection.invalid/");
        int flags = PackageManager.MATCH_ALL | PackageManager.MATCH_DEFAULT_ONLY | PackageManager.GET_RESOLVED_FILTER;
        for (ResolveInfo candidate : manager.queryIntentActivities(webIntent(genericAddress), flags)) {
            if (candidate.activityInfo == null || candidate.filter == null
                    || candidate.filter.countDataAuthorities() != 0) continue;
            String name = candidate.activityInfo.packageName;
            if (context.getPackageName().equals(name) || !packages.add(name)) continue;
            browsers.add(new Browser(candidate.loadLabel(manager),
                    new ComponentName(name, candidate.activityInfo.name)));
        }
        return browsers;
    }

    static Intent webIntent(Uri address) {
        return new Intent(Intent.ACTION_VIEW, address).addCategory(Intent.CATEGORY_BROWSABLE);
    }
}
