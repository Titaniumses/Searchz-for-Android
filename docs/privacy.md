# Privacy and storage

Searchz keeps its application settings and the browsing data described here on the device. It uses Android System WebView, which communicates with the websites you visit and provides its own browsing protections.

- The first-run wizard leaves browsing history off by default. Switch it on for regular history, recently closed regular tabs, and local history suggestions. Open regular tabs and bookmarked links are controlled by their own settings and actions.
- Each private tab uses its own WebView profile. Private pages are skipped by the app's history, saved session, and tab previews. Handoff and app-managed downloads are available from regular tabs.
- WebView can temporarily write private-profile data to device storage. Searchz requests cleanup after closing the tab and checks for leftover private profiles on a cold start. This is profile isolation within Android.
- Searching from the address bar sends the search term to the selected provider. Opening, sharing, or copying a link uses the corresponding website or Android service.
- **Settings → Privacy → Block ads** is on by default and respects the choices made in the first-run wizard. In regular and private tabs, Searchz checks third-party resource domains and specific resource paths against bundled rules and hides common ad containers. You can turn blocking off from the page menu for an individual site. The checks run locally using the app's copy of the rules.
- Optional Handoff uses the paired Mac on the same local network. Searchz sends the title and address of the regular page you choose. The Mac extension can also offer its active regular page while the original Search browser is in front.

Android manages WebView updates and platform security. See [Android's WebView guide](https://developer.android.com/develop/ui/views/layout/webapps/managing-webview).

The bundled [filter data](../app/src/main/assets/content-filters.txt) adapts EasyList and EasyPrivacy rules by [the EasyList authors](https://easylist.to/) under [CC BY-SA 3.0](https://creativecommons.org/licenses/by-sa/3.0/). The separate [AdAway hosts data](../app/src/main/assets/adaway-hosts.txt) adapts the [list from AdAway](https://adaway.org/hosts.txt) under [CC BY 3.0](https://creativecommons.org/licenses/by/3.0/). The assets record their pinned source revisions and transformations.
