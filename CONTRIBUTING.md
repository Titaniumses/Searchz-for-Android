# Contributing to Searchz

The Android app and Mac companion extension live on the `android` branch. Open pull requests against that branch.

```sh
git clone --branch android https://github.com/Titaniumses/Searchz-for-Android.git
cd Searchz-for-Android
./gradlew :app:assembleDebug :app:lintRelease
```

Use a recent Stable Android System WebView when testing private tabs. Changes to Handoff should also pass `swift test` from `mac-handoff` on macOS with Xcode selected.

For a bug report, include the Searchz version, Android version, WebView version, and short steps using a test page where practical. Share only redacted screenshots and logs. See [security reporting](SECURITY.md) for suspected vulnerabilities.
