# Privacy and storage

Searchz keeps its application settings and the browsing data described here on the device. It uses Android System WebView, which communicates with the websites you visit and provides its own browsing protections.

- The first-run wizard leaves browsing history off by default. Switch it on for regular history, recently closed regular tabs, and local history suggestions. Open regular tabs and bookmarked links are controlled by their own settings and actions.
- Each private tab uses its own WebView profile. Private pages are skipped by the app's history, saved session, and tab previews. Handoff and app-managed downloads are available from regular tabs.
- WebView can temporarily write private-profile data to device storage. Searchz requests cleanup after closing the tab and checks for leftover private profiles on a cold start. This is profile isolation within Android.
- Searching from the address bar sends the search term to the selected provider. Opening, sharing, or copying a link uses the corresponding website or Android service.
- Optional Handoff uses the paired Mac on the same local network. Searchz sends the title and address of the regular page you choose. The Mac extension can also offer its active regular page while the original Search browser is in front.

Android manages WebView updates and platform security. See [Android's WebView guide](https://developer.android.com/develop/ui/views/layout/webapps/managing-webview).
