package app.searchbridge.browser;

import android.content.Context;
import android.content.SharedPreferences;
import android.icu.text.IDNA;
import android.net.Uri;

import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

import java.net.URI;
import java.net.URISyntaxException;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;

/**
 * Local browser state. Address parsing and history ranking adapt Search for iPhone
 * (Copyright 2026 Office Commun, MIT License).
 */
final class BrowserData {
    static final String DEFAULT_ENGINE = "DuckDuckGo";
    private static final int HISTORY_LIMIT = 400;
    private static final int CLOSED_TAB_LIMIT = 12;
    private static final int SUGGESTION_LIMIT = 3;
    private static final int TITLE_LIMIT = 512;
    static final int SPACE_NAME_LIMIT = 40;
    private static final String DEFAULT_SPACE_ID = "default";
    private static final double DAY_MILLIS = 86_400_000.0;
    private static final IDNA DOMAINS = IDNA.getUTS46Instance(
            IDNA.USE_STD3_RULES | IDNA.CHECK_BIDI | IDNA.CHECK_CONTEXTJ
                    | IDNA.NONTRANSITIONAL_TO_ASCII);

    static final class Tab {
        String url;
        String title = "";
        boolean pinned;
        final boolean privateTab;
        private Space space;

        Tab(String url) {
            this(url, false);
        }

        Tab(String url, boolean privateTab) {
            this.url = isPage(url) ? url : "";
            this.privateTab = privateTab;
        }
    }

    static final class Space {
        private final String id;
        private String name;
        private Tab selected;

        private Space(String id, String name) {
            this.id = id;
            this.name = name;
        }

        String displayName(Context context) {
            return name.isEmpty() ? context.getString(R.string.space_personal) : name;
        }
    }

    static final class Entry {
        final String title;
        final String url;
        private final long last;
        private int visits;

        Entry(String title, String url, long last, int visits) {
            this.title = pageTitle(title);
            this.url = url;
            this.last = last;
            this.visits = visits;
        }
    }

    private record ClosedTab(Tab tab, int position, Tab placeholder) { }
    private record RankedSuggestion(Entry entry, double score, int keyLength) { }

    private final Context context;
    private final SharedPreferences preferences;
    final ArrayList<Tab> tabs = new ArrayList<>();
    final List<Entry> history = new ArrayList<>();
    final List<Entry> bookmarks = new ArrayList<>();
    private final ArrayDeque<ClosedTab> closedTabs = new ArrayDeque<>();
    private final ArrayList<Space> spaces = new ArrayList<>();
    private final Space defaultSpace = new Space(DEFAULT_SPACE_ID, "");
    private Map<String, Entry> suggestionCandidates;
    private Space currentSpace;
    private Tab active;
    private boolean recordHistory = true;
    private boolean historyChanged;
    String engine;

    BrowserData(Context context) {
        this(context, true);
    }

    BrowserData(Context context, boolean restoreTabs) {
        this.context = context.getApplicationContext();
        preferences = preferences(context);
        Map<String, Space> byId = new LinkedHashMap<>();
        Map<Space, Integer> selected = new LinkedHashMap<>();
        JSONArray savedSpaces = array(preferences.getString("spaces", "[]"));
        for (int i = 0; i < savedSpaces.length(); i++) {
            JSONObject item = savedSpaces.optJSONObject(i);
            if (item == null) continue;
            String id = item.optString("id");
            String name = trim(item.optString("name"));
            if (id.isEmpty() || byId.containsKey(id)
                    || (!DEFAULT_SPACE_ID.equals(id) && name.isEmpty())) continue;
            Space space = DEFAULT_SPACE_ID.equals(id) ? defaultSpace : new Space(id, name);
            space.name = name;
            spaces.add(space);
            byId.put(id, space);
            selected.put(space, item.optInt("selected", -1));
        }
        if (!byId.containsKey(DEFAULT_SPACE_ID)) {
            spaces.add(0, defaultSpace);
            byId.put(DEFAULT_SPACE_ID, defaultSpace);
            selected.put(defaultSpace, preferences.getInt("selected", 0));
        }
        currentSpace = byId.getOrDefault(preferences.getString("current_space", ""), defaultSpace);
        JSONArray savedTabs = array(preferences.getString("tabs", "[]"));
        for (int i = 0; i < savedTabs.length(); i++) {
            JSONObject item = savedTabs.optJSONObject(i);
            if (item == null || (!restoreTabs && !item.optBoolean("pinned"))) continue;
            Tab tab = new Tab(item.optString("url", ""));
            tab.title = tab.url.isEmpty() ? "" : pageTitle(item.optString("title", ""));
            tab.pinned = item.optBoolean("pinned");
            tab.space = byId.getOrDefault(item.optString("space"), defaultSpace);
            tabs.add(tab);
            if (restoreTabs && (tab.space.selected == null || selected.get(tab.space) == i)) {
                tab.space.selected = tab;
            }
        }
        for (Space space : spaces) if (space.selected == null) space.selected = addBlank(space);
        active = currentSpace.selected;
        engine = preferences.getString("engine", DEFAULT_ENGINE);
        readEntries("history", history, HISTORY_LIMIT);
        readEntries("bookmarks", bookmarks, Integer.MAX_VALUE);
    }

    static SharedPreferences preferences(Context context) {
        return context.getSharedPreferences("browser", Context.MODE_PRIVATE);
    }

    static void setInitialEngine(Context context, String engine) {
        preferences(context).edit().putString("engine", engine).apply();
    }

    Tab active() {
        return active;
    }

    List<Space> spaces() {
        return new ArrayList<>(spaces);
    }

    Space currentSpace() {
        return currentSpace;
    }

    Space spaceOf(Tab tab) {
        return tab.space;
    }

    boolean isDefaultSpace(Space space) {
        return space == defaultSpace;
    }

    void selectSpace(Space space) {
        if (spaces.contains(space)) select(space.selected);
    }

    Space createSpace(String name) {
        String clean = availableName(name, null);
        if (clean == null) return null;
        Space space = new Space(UUID.randomUUID().toString(), clean);
        space.selected = addBlank(space);
        spaces.add(space);
        save();
        return space;
    }

    boolean renameSpace(Space space, String name) {
        if (!spaces.contains(space)) return false;
        String clean = availableName(name, space);
        if (clean == null) return false;
        space.name = clean;
        save();
        return true;
    }

    boolean moveSpace(Space space, int step) {
        int from = spaces.indexOf(space);
        int to = from + step;
        if (from < 0 || from == to || to < 0 || to >= spaces.size()) return false;
        spaces.remove(from);
        spaces.add(to, space);
        save();
        return true;
    }

    boolean removeSpace(Space space) {
        if (space == defaultSpace || !spaces.remove(space)) return false;
        for (Tab tab : tabs) if (tab.space == space) tab.space = defaultSpace;
        closedTabs.removeIf(closed -> closed.tab().space == space);
        if (space == currentSpace) {
            currentSpace = defaultSpace;
            if (!active.privateTab) setActive(active);
        }
        space.selected = null;
        save();
        return true;
    }

    boolean moveTabToSpace(Tab tab, Space destination) {
        if (tab.privateTab || tab.space == destination || !spaces.contains(destination)) return false;
        int index = tabs.indexOf(tab);
        if (index < 0) return false;
        Space source = tab.space;
        tabs.remove(index);
        if (source.selected == tab) {
            Tab replacement = neighbor(index, source, false);
            source.selected = replacement == null ? addBlank(source) : replacement;
            if (active == tab) setActive(source.selected);
        }
        tab.space = destination;
        tabs.add(tab);
        save();
        return true;
    }

    int tabCount(Space space, boolean pinnedOnly) {
        int count = 0;
        for (Tab tab : tabs) if (tab.space == space && (!pinnedOnly || tab.pinned)) count++;
        return count;
    }

    private String availableName(String name, Space updating) {
        String clean = trim(name);
        if (clean.isEmpty() || clean.length() > SPACE_NAME_LIMIT
                || clean.chars().anyMatch(Character::isISOControl)) return null;
        for (Space space : spaces) {
            if (space != updating && space.displayName(context).equalsIgnoreCase(clean)) return null;
        }
        return clean;
    }

    private Tab addBlank(Space space) {
        Tab tab = new Tab("");
        tab.space = space;
        tabs.add(tab);
        return tab;
    }

    Tab add(String url, boolean select) {
        return add(url, select, false);
    }

    Tab add(String url, boolean select, boolean privateTab) {
        Tab previous = active();
        Tab tab = new Tab(url, privateTab);
        if (!privateTab) tab.space = currentSpace;
        tabs.add(tab);
        setActive(select ? tab : previous);
        if (!privateTab) save();
        return tab;
    }

    void selectStartTabInCurrentSpace() {
        for (Tab tab : tabs) {
            if (inSpace(tab, currentSpace, false) && !tab.pinned && tab.url.isEmpty()) {
                select(tab);
                return;
            }
        }
        add("", true);
    }

    void close(Tab tab) {
        if (removeTab(tab) && !tab.privateTab) save();
    }

    void closeTabs(List<Tab> closing) {
        boolean regularChanged = false;
        for (Tab tab : closing) {
            if (removeTab(tab) && !tab.privateTab) regularChanged = true;
        }
        if (regularChanged) save();
    }

    private boolean removeTab(Tab tab) {
        int index = tabs.indexOf(tab);
        if (index < 0) return false;
        Space owner = tab.space;
        boolean remember = recordHistory && !tab.privateTab && isPage(tab.url);
        int position = 0;
        if (remember) {
            for (int i = 0; i < index; i++) {
                if (inSpace(tabs.get(i), owner, false)) position++;
            }
        }
        Tab placeholder = null;
        tabs.remove(index);
        if (owner != null && owner.selected == tab) {
            owner.selected = neighbor(index, owner, false);
            if (owner.selected == null) {
                placeholder = addBlank(owner);
                owner.selected = placeholder;
            }
        }
        if (tab == active) {
            Tab next = tab.privateTab ? neighbor(index, null, true) : owner.selected;
            setActive(next == null ? normalTab() : next);
        }
        if (remember) {
            if (closedTabs.size() == CLOSED_TAB_LIMIT) closedTabs.removeFirst();
            closedTabs.addLast(new ClosedTab(tab, position, placeholder));
        }
        return true;
    }

    boolean canReopenTab() {
        return recordHistory && lastClosedTab() != null;
    }

    Tab reopenTab() {
        if (!recordHistory) return null;
        ClosedTab closed = lastClosedTab();
        if (closed == null) return null;
        closedTabs.remove(closed);
        Tab placeholder = closed.placeholder();
        if (placeholder != null && placeholder.space == currentSpace
                && !placeholder.pinned && placeholder.url.isEmpty()) {
            tabs.remove(placeholder);
        }
        Tab reopened = closed.tab();
        List<Tab> local = tabsIn(false);
        int index = closed.position() < local.size() ? tabs.indexOf(local.get(closed.position())) : tabs.size();
        tabs.add(index, reopened);
        setActive(reopened);
        save();
        return reopened;
    }

    private ClosedTab lastClosedTab() {
        var records = closedTabs.descendingIterator();
        while (records.hasNext()) {
            ClosedTab closed = records.next();
            if (closed.tab().space == currentSpace) return closed;
        }
        return null;
    }

    private Tab neighbor(int index, Space space, boolean privateTab) {
        for (int i = index; i < tabs.size(); i++) {
            if (inSpace(tabs.get(i), space, privateTab)) return tabs.get(i);
        }
        for (int i = index - 1; i >= 0; i--) {
            if (inSpace(tabs.get(i), space, privateTab)) return tabs.get(i);
        }
        return null;
    }

    Tab normalTab() {
        return currentSpace.selected;
    }

    Tab findOpenRegularTab(String url) {
        String key = externalTabKey(url);
        if (key == null) return null;
        for (Tab tab : tabs) {
            if (inSpace(tab, currentSpace, false) && key.equals(externalTabKey(tab.url))) return tab;
        }
        return null;
    }

    private static String externalTabKey(String url) {
        URI uri = webUri(url);
        if (uri == null) return null;
        String scheme = uri.getScheme();
        String authority = uri.getRawAuthority();
        int port = uri.getPort();
        if (("http".equals(scheme) && port == 80) || ("https".equals(scheme) && port == 443)) {
            authority = authority.substring(0, authority.lastIndexOf(':'));
        }
        String path = uri.getRawPath();
        if (path == null || path.isEmpty()) path = "/";
        String query = uri.getRawQuery();
        String fragment = uri.getRawFragment();
        return scheme + "://" + authority + path + (query == null ? "" : "?" + query)
                + (fragment == null ? "" : "#" + fragment);
    }

    List<Tab> tabsIn(boolean privateTab) {
        return tabsIn(currentSpace, privateTab);
    }

    int countTabsIn(boolean privateTab) {
        int count = 0;
        for (Tab tab : tabs) if (inSpace(tab, currentSpace, privateTab)) count++;
        return count;
    }

    private List<Tab> tabsIn(Space space, boolean privateTab) {
        List<Tab> group = new ArrayList<>();
        for (Tab tab : tabs) if (inSpace(tab, space, privateTab)) group.add(tab);
        return group;
    }

    private static boolean inSpace(Tab tab, Space space, boolean privateTab) {
        return tab.privateTab == privateTab && (privateTab || tab.space == space);
    }

    void select(Tab tab) {
        if (tabs.contains(tab) && tab != active()) {
            setActive(tab);
            if (!tab.privateTab) save();
        }
    }

    private void setActive(Tab tab) {
        active = tab;
        if (!tab.privateTab) {
            currentSpace = tab.space;
            currentSpace.selected = tab;
        }
    }

    void save() {
        JSONArray savedTabs = new JSONArray();
        Map<Space, Integer> chosen = new LinkedHashMap<>();
        for (Tab tab : tabs) {
            if (tab.privateTab) continue;
            if (tab == tab.space.selected) chosen.put(tab.space, savedTabs.length());
            boolean page = isPage(tab.url);
            savedTabs.put(object("url", page ? tab.url : "", "title", page ? tab.title : "",
                    "pinned", tab.pinned, "space", tab.space.id));
        }
        JSONArray savedSpaces = new JSONArray();
        for (Space space : spaces) {
            savedSpaces.put(object("id", space.id, "name", space.name, "selected", chosen.getOrDefault(space, 0)));
        }
        SharedPreferences.Editor editor = preferences.edit()
                .putString("tabs", savedTabs.toString())
                .putInt("selected", chosen.getOrDefault(defaultSpace, 0))
                .putString("spaces", savedSpaces.toString())
                .putString("current_space", currentSpace.id)
                .putString("engine", engine);
        if (historyChanged) editor.putString("history", entries(history).toString());
        historyChanged = false;
        editor.apply();
    }

    void setRecordHistory(boolean record) {
        recordHistory = record;
        if (!record) closedTabs.clear();
    }

    boolean visit(Tab tab) {
        if (!recordHistory || tab.privateTab || !isPage(tab.url)) return false;
        Entry previous = find(history, tab.url);
        int visits = previous == null ? 1 : previous.visits + 1;
        String title = tab.title;
        if ((title == null || title.isEmpty()) && previous != null) {
            title = previous.title;
        }
        history.remove(previous);
        history.add(0, new Entry(title, tab.url, System.currentTimeMillis(), visits));
        if (history.size() > HISTORY_LIMIT) {
            history.remove(history.size() - 1);
        }
        suggestionCandidates = null;
        historyChanged = true;
        save();
        return true;
    }

    List<Entry> suggest(String query) {
        if (!recordHistory) return Collections.emptyList();
        String needle = addressKey(trim(query));
        if (needle.isEmpty()) {
            return Collections.emptyList();
        }
        if (suggestionCandidates == null) suggestionCandidates = buildSuggestionCandidates();
        long now = System.currentTimeMillis();
        List<RankedSuggestion> ranked = new ArrayList<>();
        for (Map.Entry<String, Entry> candidate : suggestionCandidates.entrySet()) {
            String key = candidate.getKey();
            Entry entry = candidate.getValue();
            double match = rank(key, entry, needle);
            if (match > 0) ranked.add(new RankedSuggestion(entry, score(key, entry, match, now), key.length()));
        }
        ranked.sort(Comparator.comparingDouble(RankedSuggestion::score).reversed()
                .thenComparingInt(RankedSuggestion::keyLength));
        List<Entry> results = new ArrayList<>();
        for (RankedSuggestion candidate : ranked.subList(0, Math.min(SUGGESTION_LIMIT, ranked.size()))) {
            results.add(candidate.entry());
        }
        return results;
    }

    private Map<String, Entry> buildSuggestionCandidates() {
        Map<String, Entry> candidates = new LinkedHashMap<>();
        for (Entry entry : history) {
            URI url = webUri(entry.url);
            if (url == null) {
                continue;
            }
            String host = addressKey(url.getRawAuthority());
            String path = url.getRawPath();
            if (path == null || path.isEmpty() || "/".equals(path)) {
                collect(candidates, host, entry.title, entry.url, entry);
            } else {
                collect(candidates, host + path.toLowerCase(Locale.ROOT), entry.title, entry.url, entry);
                collect(candidates, host, "", url.getScheme() + "://" + url.getRawAuthority() + "/", entry);
            }
        }
        return candidates;
    }

    boolean bookmarked(String url) {
        return find(bookmarks, url) != null;
    }

    void toggleBookmark(Tab tab) {
        if (tab.privateTab || !isPage(tab.url)) {
            return;
        }
        Entry saved = find(bookmarks, tab.url);
        if (saved == null) {
            bookmarks.add(0, new Entry(tab.title, tab.url, System.currentTimeMillis(), 0));
        } else {
            bookmarks.remove(saved);
        }
        saveBookmarks();
    }

    void clearHistory() {
        closedTabs.clear();
        history.clear();
        suggestionCandidates = null;
        preferences.edit().remove("history").apply();
    }

    void removeHistory(String url) {
        closedTabs.removeIf(closed -> closed.tab().url.equals(url));
        if (history.removeIf(entry -> entry.url.equals(url))) {
            suggestionCandidates = null;
            preferences.edit().putString("history", entries(history).toString()).apply();
        }
    }

    void removeBookmark(String url) {
        if (bookmarks.removeIf(entry -> entry.url.equals(url))) {
            saveBookmarks();
        }
    }

    private void saveBookmarks() {
        preferences.edit().putString("bookmarks", entries(bookmarks).toString()).apply();
    }

    String resolve(String input) {
        return resolve(input, false);
    }

    String resolve(String input, boolean siteShortcuts) {
        String text = trim(input);
        if (text.isEmpty()) {
            return "";
        }
        URI place = destination(text);
        if (place != null) {
            return place.toASCIIString();
        }
        if (resemblesAddress(text)) return null;
        if (siteShortcuts) {
            String shortcut = searchShortcut(text);
            if (shortcut != null) return shortcut;
        }
        String prefix;
        switch (engine) {
            case "Google":
                prefix = "https://www.google.com/search?q=";
                break;
            case "Bing":
                prefix = "https://www.bing.com/search?q=";
                break;
            case "Brave":
                prefix = "https://search.brave.com/search?q=";
                break;
            case "Yandex":
                prefix = "https://yandex.com/search/?text=";
                break;
            default:
                prefix = "https://duckduckgo.com/?q=";
                break;
        }
        return prefix + Uri.encode(text);
    }

    private static String searchShortcut(String text) {
        int split = 0;
        while (split < text.length() && !space(text.charAt(split))) split++;
        if (split == text.length()) return null;
        String term = trim(text.substring(split));
        if (term.isEmpty()) return null;
        String website = switch (text.substring(0, split).toLowerCase(Locale.ROOT)) {
            case "yt" -> "https://www.youtube.com/results?search_query=";
            case "wiki" -> "https://" + wikipediaLanguage() + ".wikipedia.org/w/index.php?search=";
            case "gh" -> "https://github.com/search?q=";
            case "maps" -> "https://www.google.com/maps/search/";
            case "reddit" -> "https://www.reddit.com/search/?q=";
            default -> null;
        };
        return website == null ? null : website + Uri.encode(term);
    }

    private static String wikipediaLanguage() {
        String language = Locale.getDefault().getLanguage();
        return language.matches("[a-z]{2,3}") ? language : "en";
    }

    static boolean isPage(String url) {
        return webUri(url) != null;
    }

    static String pageTitle(String title) {
        if (title == null) return "";
        if (title.length() <= TITLE_LIMIT) return title;
        int end = Character.isHighSurrogate(title.charAt(TITLE_LIMIT - 1)) ? TITLE_LIMIT - 1 : TITLE_LIMIT;
        return title.substring(0, end);
    }

    private static boolean resemblesAddress(String text) {
        String low = text.toLowerCase(Locale.ROOT);
        if (low.startsWith("http:") || low.startsWith("https:") || low.startsWith("//")
                || low.startsWith("file:") || low.startsWith("content:") || low.startsWith("javascript:")
                || low.startsWith("intent:") || low.startsWith("data:")) return true;
        int colon = text.indexOf("://");
        if (colon > 0 && text.substring(0, colon).matches("[a-zA-Z][a-zA-Z0-9+.-]*")) return true;
        int at = text.indexOf('@');
        return at > 0 && text.substring(0, at).indexOf(':') >= 0
                && text.substring(0, at).chars().noneMatch(BrowserData::space);
    }

    static URI webUri(String url) {
        if (url == null) {
            return null;
        }
        String lower = url.toLowerCase(Locale.ROOT);
        return lower.startsWith("http://") || lower.startsWith("https://") ? destination(url) : null;
    }

    private static URI destination(String text) {
        String lower = text.toLowerCase(Locale.ROOT);
        boolean explicit = lower.startsWith("https://") || lower.startsWith("http://");
        int offset = explicit ? text.indexOf("://") + 3 : 0;
        if (text.indexOf('\\') >= 0 || text.chars().anyMatch(value -> space(value) || Character.isISOControl(value))) {
            return null;
        }
        try {
            URI parts = new URI("https://" + text.substring(offset));
            String authority = parts.getRawAuthority();
            if (authority == null || authority.indexOf('@') >= 0 || authority.indexOf('%') >= 0) {
                return null;
            }
            String host;
            String port;
            if (authority.startsWith("[")) {
                int end = authority.indexOf(']') + 1;
                host = authority.substring(0, end).toLowerCase(Locale.ROOT);
                port = authority.substring(end);
            } else {
                int colon = authority.indexOf(':');
                String name = colon < 0 ? authority : authority.substring(0, colon);
                host = asciiHost(name);
                port = colon < 0 ? "" : authority.substring(colon);
            }
            if (host == null || !validPort(port) || (!explicit && !looksLikeHost(host))) {
                return null;
            }
            String scheme = explicit ? lower.substring(0, offset - 3) : (isLocal(host) ? "http" : "https");
            return new URI(scheme + "://" + host + port + text.substring(offset + authority.length()));
        } catch (IllegalArgumentException | URISyntaxException malformed) {
            return null;
        }
    }

    private static String asciiHost(String host) {
        IDNA.Info info = new IDNA.Info();
        String ascii = DOMAINS.nameToASCII(host, new StringBuilder(), info).toString();
        return info.hasErrors() ? null : ascii.toLowerCase(Locale.ROOT);
    }

    private static boolean validPort(String suffix) {
        if (suffix.isEmpty()) {
            return true;
        }
        return suffix.length() >= 2 && suffix.length() <= 6 && suffix.charAt(0) == ':'
                && suffix.substring(1).chars().allMatch(value -> value >= '0' && value <= '9')
                && Integer.parseInt(suffix.substring(1)) <= 65535;
    }

    private static boolean looksLikeHost(String host) {
        if (host.startsWith("[") || isLocal(host) || ipv4(host) != null) {
            return true;
        }
        String name = host.endsWith(".") ? host.substring(0, host.length() - 1) : host;
        int dot = name.lastIndexOf('.');
        if (dot < 1) {
            return false;
        }
        String tld = name.substring(dot + 1);
        return tld.startsWith("xn--")
                || (tld.length() >= 2 && tld.chars().allMatch(value -> value >= 'a' && value <= 'z'));
    }

    static boolean isLocal(String host) {
        if (host.equals("[::1]") || host.equals("[::]")) {
            return true;
        }
        String name = host.endsWith(".") ? host.substring(0, host.length() - 1) : host;
        for (String local : new String[]{"localhost", "local", "lan", "home", "home.arpa", "localdomain", "internal"}) {
            if (name.equals("localhost") || name.endsWith("." + local)) {
                return true;
            }
        }
        int[] numbers = ipv4(name);
        return numbers != null && (numbers[0] == 10 || numbers[0] == 127
                || (numbers[0] == 192 && numbers[1] == 168)
                || (numbers[0] == 172 && numbers[1] >= 16 && numbers[1] <= 31)
                || (numbers[0] == 169 && numbers[1] == 254)
                || (numbers[0] == 0 && numbers[1] == 0 && numbers[2] == 0 && numbers[3] == 0));
    }

    private static int[] ipv4(String host) {
        String[] parts = host.split("\\.", -1);
        if (parts.length != 4) {
            return null;
        }
        int[] bytes = new int[4];
        for (int i = 0; i < parts.length; i++) {
            String part = parts[i];
            if (part.isEmpty() || part.length() > 3 || (part.length() > 1 && part.charAt(0) == '0')
                    || !part.chars().allMatch(value -> value >= '0' && value <= '9')) {
                return null;
            }
            bytes[i] = Integer.parseInt(part);
            if (bytes[i] > 255) {
                return null;
            }
        }
        return bytes;
    }

    private static String trim(String input) {
        if (input == null || input.isEmpty()) {
            return "";
        }
        int first = 0;
        int last = input.length();
        while (first < last && space(input.charAt(first))) {
            first++;
        }
        while (last > first && space(input.charAt(last - 1))) {
            last--;
        }
        return input.substring(first, last);
    }

    private static boolean space(int value) {
        return Character.isWhitespace(value) || Character.isSpaceChar(value);
    }

    private static String addressKey(String address) {
        String key = address.toLowerCase(Locale.ROOT);
        if (key.startsWith("https://")) {
            key = key.substring(8);
        } else if (key.startsWith("http://")) {
            key = key.substring(7);
        }
        return key.startsWith("www.") ? key.substring(4) : key;
    }

    private static void collect(Map<String, Entry> candidates, String key, String title,
                                String url, Entry source) {
        Entry previous = candidates.get(key);
        if (previous != null) {
            int visits = previous.visits + source.visits;
            if (previous.title.isEmpty() && !title.isEmpty()) {
                candidates.put(key, new Entry(title, previous.url, previous.last, visits));
            } else {
                previous.visits = visits;
            }
            return;
        }
        candidates.put(key, new Entry(title, url, source.last, source.visits));
    }

    private static double rank(String key, Entry entry, String needle) {
        if (key.startsWith(needle)) {
            return 6;
        }
        int slash = key.indexOf('/');
        String host = slash < 0 ? key : key.substring(0, slash);
        int dot = host.indexOf('.');
        if (dot >= 0 && host.startsWith(needle, dot + 1)) {
            return 3;
        }
        if (needle.length() >= 2 && host.contains(needle)) {
            return 2;
        }
        return needle.length() >= 2 && entry.title.toLowerCase(Locale.ROOT).contains(needle) ? 1 : 0;
    }

    private static double score(String key, Entry entry, double match, long now) {
        double days = Math.max(0, (now - entry.last) / DAY_MILLIS);
        double root = key.indexOf('/') < 0 ? 1.5 : 0;
        return match + entry.visits * Math.exp(-days / 30) + root;
    }

    private static Entry find(List<Entry> values, String url) {
        for (Entry entry : values) {
            if (entry.url.equals(url)) {
                return entry;
            }
        }
        return null;
    }

    private void readEntries(String key, List<Entry> destination, int limit) {
        JSONArray stored = array(preferences.getString(key, "[]"));
        for (int i = 0; i < stored.length() && destination.size() < limit; i++) {
            JSONObject item = stored.optJSONObject(i);
            if (item != null && isPage(item.optString("url"))) {
                destination.add(new Entry(item.optString("title"), item.optString("url"),
                        item.optLong("last"), item.optInt("visits", 1)));
            }
        }
    }

    private static JSONArray entries(List<Entry> list) {
        JSONArray result = new JSONArray();
        for (Entry entry : list) {
            result.put(object("url", entry.url, "title", entry.title, "last", entry.last,
                    "visits", entry.visits));
        }
        return result;
    }

    private static JSONArray array(String json) {
        try {
            return new JSONArray(json);
        } catch (JSONException malformed) {
            return new JSONArray();
        }
    }

    private static JSONObject object(Object... fields) {
        JSONObject result = new JSONObject();
        try {
            for (int i = 0; i < fields.length; i += 2) {
                result.put((String) fields[i], fields[i + 1]);
            }
        } catch (JSONException invalidValue) {
            throw new IllegalStateException(invalidValue);
        }
        return result;
    }
}
