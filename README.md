# Searchz

A small native Android browser based on [Search](https://github.com/driceroland/Search) by Office Commun. It uses Android WebView and keeps the address bar, tabs, and browsing settings close at hand.

[Download APK](https://github.com/Titaniumses/Searchz/releases/download/v0.7.2/Searchz-0.7.2.apk) · [Releases](https://github.com/Titaniumses/Searchz/releases) · [Русский](docs/README.ru.md)

Android 8.0+ · Version 0.7.2 · MIT

<p>
  <a href="docs/media/page.png"><img src="docs/media/page.png" width="248" alt="A webpage open in Searchz on a POCO phone"></a>
  <a href="docs/media/tabs.png"><img src="docs/media/tabs.png" width="248" alt="Searchz tab grid with previews of three pages"></a>
  <a href="docs/media/themes.png"><img src="docs/media/themes.png" width="248" alt="Themes settings with the live new-tab preview on POCO"></a>
</p>

[Watch the Android demo](https://github.com/Titaniumses/Searchz/releases/download/v0.7.2/Searchz-demo.mp4) · [Appearance](docs/media/appearance.png) · [Privacy settings](docs/media/privacy.png)

<a href="docs/media/settings.png"><img src="docs/media/settings.png" width="800" alt="Searchz Appearance and Privacy settings side by side, captured on POCO"></a>

## What it does

- Swipe along the address bar to switch tabs or open the grid to search and close them. Organize regular tabs into Spaces and keep frequently used pages pinned.
- Choose light, dark, or AMOLED colors, a new-tab background, and a top or bottom address bar.
- Use optional browsing history, tracker-link cleanup, third-party cookie blocking, and private tabs with separate website storage.
- Hand regular pages between Searchz on Android and the original Search browser on macOS with [Searchz Handoff](mac-handoff/README.md).

## Install and build

Download the APK from [Releases](https://github.com/Titaniumses/Searchz/releases). Android may ask you to allow installation from the app that opened the APK. Private tabs require Android System WebView with support for multiple profiles and browsing-data deletion. See [privacy and storage](docs/privacy.md) for what Searchz keeps on the device.

To build, install JDK 17, Android SDK Platform 36, and Build Tools 36.0.0, then run:

```sh
./gradlew :app:assembleDebug :app:lintRelease
```

The debug APK is written to `app/build/outputs/apk/debug/app-debug.apk`. `:app:assembleRelease` produces an unsigned APK. See [contributing](CONTRIBUTING.md) and [security reporting](SECURITY.md).

## Credits

Searchz is an unofficial Android fork. It credits macOS [Search at 408f613](https://github.com/driceroland/Search/tree/408f6139db60ff6a44c2737a88b90fee6425c070) and [Search for iPhone at d5d6271](https://github.com/driceroland/Search-iOS/tree/d5d62714c507be03523ccd5c2e9b19fad8a3de72), both by Office Commun. The `android` branch contains Searchz and the Mac companion extension. The upstream `main` branch preserves the macOS project. [MIT license](LICENSE) · [Dependency notices](app/src/main/assets/LICENSE-Android-dependencies.txt)
