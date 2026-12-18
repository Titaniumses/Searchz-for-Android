# Searchz for Android

A small native Android browser based on [Search](https://github.com/driceroland/Search) by Office Commun. It uses Android WebView and keeps the address bar, tabs, and browsing settings close at hand.

[Download APK](https://github.com/Titaniumses/Searchz-for-Android/releases/download/v0.7.15/Searchz-0.7.15.apk) · [Set up Mac Handoff](#handoff-on-macos) · [Releases](https://github.com/Titaniumses/Searchz-for-Android/releases) · [Русский](docs/README.ru.md)

Android 8.0+ · Version 0.7.15 · MIT

[![Searchz on a POCO phone, with a webpage and the tab overview](docs/media/social-preview.png)](docs/media/social-preview.png)

[![Searchz Appearance and Privacy settings side by side on a POCO phone](docs/media/settings.png)](docs/media/settings.png)

## Android demo

<img src="docs/media/searchz-demo.gif" width="480" height="1024" alt="Animated walkthrough of Searchz on Android">

## What it does

- Swipe along the address bar to switch tabs or open the grid to search and close them. Organize regular tabs into Spaces and keep frequently used pages pinned.
- Choose light, dark, or AMOLED colors, a new-tab background, and a top or bottom address bar.
- Use optional browsing history, tracker-link cleanup, third-party cookie blocking, and private tabs with separate website storage.
- Hand regular pages between Searchz on Android and the original Search browser on macOS with [Searchz Handoff](mac-handoff/README.md).

## Handoff on macOS

Use the original Search browser on macOS 15.4 or later and Searchz on Android.

1. Download the [Searchz Handoff ZIP](https://github.com/Titaniumses/Searchz-for-Android/releases/download/v0.7.15/Searchz-Handoff-macOS-0.7.4.zip) and extract it to a folder you plan to keep. Open `extension/Install Handoff.command` on the Mac.
2. In Search, go to **Settings → Extensions → Load an unpacked extension → Choose…**. Select the extracted `extension` folder that contains `manifest.json`, click **Load Extension**, then **Add Extension**. Allow native messaging if Search asks.
3. Connect both devices to the same Wi-Fi. Open **Searchz Handoff** from the Search toolbar, scan the QR code on the phone and confirm pairing in Searchz. You can also scan or paste the pairing code under **Settings → Mac ↔ Android Handoff** in Searchz.
4. Turn on **Send automatically** in the Mac extension. When Search is in front, its active regular tab appears in a banner at the bottom of the Searchz home screen. Tap the banner to open it. To send a page back, choose **Send to Mac** from a regular tab's menu in Searchz, then **Open in Search** in the extension.

If macOS asks for local network access or permission to control Search, allow it. See the [full Handoff guide](mac-handoff/README.md) for permissions and disconnecting.

## Install and build

Download the APK from [Releases](https://github.com/Titaniumses/Searchz-for-Android/releases). Android may ask you to allow installation from the app that opened the APK. Private tabs require Android System WebView with support for multiple profiles and browsing-data deletion. See [privacy and storage](docs/privacy.md) for what Searchz keeps on the device.

To build, install JDK 17, Android SDK Platform 36, and Build Tools 36.0.0, then run:

```sh
./gradlew :app:assembleDebug :app:lintRelease
```

The debug APK is written to `app/build/outputs/apk/debug/app-debug.apk`. `:app:assembleRelease` produces an unsigned APK. See [contributing](CONTRIBUTING.md) and [security reporting](SECURITY.md).

## Credits

Searchz is an unofficial Android fork. It credits macOS [Search at 408f613](https://github.com/driceroland/Search/tree/408f6139db60ff6a44c2737a88b90fee6425c070) and [Search for iPhone at d5d6271](https://github.com/driceroland/Search-iOS/tree/d5d62714c507be03523ccd5c2e9b19fad8a3de72), both by Office Commun. The `android` branch contains Searchz and the Mac companion extension. The upstream `main` branch preserves the macOS project. [MIT license](LICENSE) · [Dependency notices](app/src/main/assets/LICENSE-Android-dependencies.txt)
