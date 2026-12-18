# Searchz для Android

Нативный браузер для Android на системном WebView. Неофициальный порт [Search](https://github.com/driceroland/Search) от Office Commun.

[Скачать APK](https://github.com/Titaniumses/Searchz-for-Android/releases/download/v0.7.15/Searchz-0.7.15.apk) · [Настроить Handoff](#handoff-на-macos) · [Релизы](https://github.com/Titaniumses/Searchz-for-Android/releases) · [English](../README.md)

Android 8.0 и новее · Версия 0.7.15 · MIT

[![Открытая страница и сетка вкладок Searchz на телефоне POCO](media/social-preview.png)](media/social-preview.png)

[![Настройки оформления и приватности Searchz на телефоне POCO](media/settings.png)](media/settings.png)

## Демо на Android

<img src="media/searchz-demo.gif" width="480" height="1024" alt="Анимированное демо браузера Searchz на Android">

## Возможности

- Свайп по адресной строке переключает соседние вкладки той же группы. В сетке можно искать и закрывать вкладки. Обычные вкладки можно распределять по пространствам и закреплять.
- Светлые, тёмные и AMOLED-темы, фоны новой вкладки и адресная строка сверху или снизу.
- Необязательная история, удаление меток отслеживания, блокировка сторонних cookie и отдельные хранилища приватных вкладок.
- [Searchz Handoff](../mac-handoff/README.md) передаёт обычные страницы между Searchz на Android и оригинальным Search на Mac в локальной сети.

## Handoff на macOS

Понадобятся оригинальный Search на macOS 15.4 или новее и Searchz на Android.

1. Скачайте [архив Searchz Handoff](https://github.com/Titaniumses/Searchz-for-Android/releases/download/v0.7.15/Searchz-Handoff-macOS-0.7.4.zip) и распакуйте его в папку, где будете хранить расширение. На Mac запустите `extension/Install Handoff.command`.
2. В Search откройте **Settings → Extensions → Load an unpacked extension → Choose…**. Выберите распакованную папку `extension` с файлом `manifest.json`, нажмите **Load Extension**, затем **Add Extension**. Если Search спросит, разрешите связь со служебным компонентом.
3. Подключите оба устройства к одной сети Wi-Fi. Откройте **Searchz Handoff** на панели Search, отсканируйте QR-код телефоном и подтвердите сопряжение в Searchz. Сканер и поле для ручного ввода кода находятся в **Settings → Mac ↔ Android Handoff** в Searchz.
4. В расширении на Mac включите **Send automatically** («Отправлять автоматически»). Пока Search на переднем плане, его активная обычная вкладка будет предложена внизу главного экрана Searchz. Нажмите на баннер, чтобы её открыть. Для передачи в обратную сторону выберите **Send to Mac** в меню обычной вкладки в Searchz, затем **Open in Search** в расширении.

Если macOS запросит доступ к локальной сети или разрешение управлять Search, подтвердите запрос. Подробнее о разрешениях и отвязке устройств читайте в [инструкции Handoff](../mac-handoff/README.md).

## Установка и сборка

Скачайте APK со страницы [Releases](https://github.com/Titaniumses/Searchz-for-Android/releases). Android может попросить разрешить установку приложению, из которого открыт APK. Для приватных вкладок нужен Android System WebView с поддержкой отдельных профилей и очистки данных просмотра.

Для сборки нужны JDK 17, Android SDK Platform 36 и Build Tools 36.0.0.

```sh
./gradlew :app:assembleDebug :app:lintRelease
```

Отладочный APK появится в `app/build/outputs/apk/debug/app-debug.apk`. Задача `:app:assembleRelease` собирает неподписанный APK.

## Авторы и лицензия

В основе Android-порта [Search для macOS, 408f613](https://github.com/driceroland/Search/tree/408f6139db60ff6a44c2737a88b90fee6425c070) и [Search для iPhone, d5d6271](https://github.com/driceroland/Search-iOS/tree/d5d62714c507be03523ccd5c2e9b19fad8a3de72). Оба проекта созданы Office Commun. Ветка `android` содержит Searchz и расширение Handoff. Ветка `main` сохраняет оригинальный проект для Mac. [Лицензия MIT](../LICENSE)
