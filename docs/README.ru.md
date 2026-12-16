# Searchz

Нативный браузер для Android на системном WebView. Неофициальный порт [Search](https://github.com/driceroland/Search) от Office Commun.

[Скачать APK](https://github.com/Titaniumses/Searchz/releases/download/v0.7.2/Searchz-0.7.2.apk) · [Релизы](https://github.com/Titaniumses/Searchz/releases) · [English](../README.md)

Android 8.0 и новее · Версия 0.7.2 · MIT

<p>
  <a href="media/home.png"><img src="media/home.png" width="216" alt="Главный экран Searchz"></a>
  <a href="media/tabs.png"><img src="media/tabs.png" width="216" alt="Сетка вкладок Searchz с превью страниц"></a>
  <a href="media/themes.png"><img src="media/themes.png" width="216" alt="Темы с живым предпросмотром"></a>
</p>

[Демо с телефона](https://github.com/Titaniumses/Searchz/releases/download/v0.7.2/Searchz-demo.mp4) · [Мастер первого запуска](media/onboarding.png)

## Возможности

- Свайп по адресной строке переключает соседние вкладки той же группы. В сетке можно искать и закрывать вкладки. Обычные вкладки можно распределять по пространствам и закреплять.
- Светлые, тёмные и AMOLED-темы, фоны новой вкладки и адресная строка сверху или снизу.
- Необязательная история, удаление меток отслеживания, блокировка сторонних cookie и отдельные хранилища приватных вкладок.
- [Searchz Handoff](../mac-handoff/README.md) передаёт обычные страницы между Searchz на Android и оригинальным Search на Mac в локальной сети.

## Установка и сборка

Скачайте APK со страницы [Releases](https://github.com/Titaniumses/Searchz/releases). Android может попросить разрешить установку приложению, из которого открыт APK. Для приватных вкладок нужен Android System WebView с поддержкой отдельных профилей и очистки данных просмотра.

Для сборки нужны JDK 17, Android SDK Platform 36 и Build Tools 36.0.0.

```sh
./gradlew :app:assembleDebug :app:lintRelease
```

Отладочный APK появится в `app/build/outputs/apk/debug/app-debug.apk`. Задача `:app:assembleRelease` собирает неподписанный APK.

## Авторы и лицензия

В основе Android-порта [Search для macOS, 408f613](https://github.com/driceroland/Search/tree/408f6139db60ff6a44c2737a88b90fee6425c070) и [Search для iPhone, d5d6271](https://github.com/driceroland/Search-iOS/tree/d5d62714c507be03523ccd5c2e9b19fad8a3de72). Оба проекта созданы Office Commun. Ветка `android` содержит Searchz и расширение Handoff. Ветка `main` сохраняет оригинальный проект для Mac. [Лицензия MIT](../LICENSE)
