# Searchz Handoff in Search for Mac

1. Extract the package to a permanent folder. Keep the files inside `extension` together.
2. Open **Install Handoff.command** in the `extension` folder. This registers the bundled helper for the extension ID derived from that folder.
3. In Search, open **Settings → Extensions → Load an unpacked extension** and click **Choose…**. Select the `extension` folder, click **Load Extension** and confirm with **Add Extension**. Allow native messaging if Search asks.
4. Open **Searchz Handoff** from the Search toolbar. Connect Mac and Android to the same Wi-Fi, scan the QR code and confirm pairing in Searchz. Searchz also has a scanner under **Settings → Mac ↔ Android Handoff**.

The toolbar popup can show the pairing code and incoming pages. Enable **Send automatically** to offer the active regular tab from any Search profile in Searchz while Search is in front. If macOS requests permission for Searchz Handoff to control Search, allow it in **System Settings → Privacy & Security → Automation**. Search runs the bundled helper in the background.

To disconnect Android phones from this Mac, click **×** next to **Pair Android** and confirm. Pending pages are cleared and every phone needs the new pairing code.

If you move the package, run the installer again and add the extension from the new folder in Search. To uninstall, run **Remove Handoff.command** from the installed extension folder, then remove the extension in Search.

Searchz Handoff requires macOS 15.4 or newer.

## Установка на Mac

1. Распакуйте архив в постоянную папку. Храните все файлы внутри `extension` вместе.
2. Запустите **Install Handoff.command** в папке `extension`. Команда зарегистрирует встроенный служебный компонент.
3. В Search откройте **Settings → Extensions → Load an unpacked extension → Choose…**. Выберите папку `extension`, нажмите **Load Extension** и подтвердите через **Add Extension**. Если Search спросит, разрешите расширению связь со служебным компонентом.
4. Нажмите **Searchz Handoff** на панели Search. Подключите оба устройства к одной сети Wi-Fi. Отсканируйте QR-код и подтвердите сопряжение в Searchz. Встроенный сканер есть в **Настройки → Handoff между Mac и Android**.

Переключатель **Отправлять автоматически** предлагает в Searchz активную обычную вкладку из любого профиля, когда Search на переднем плане. Если macOS запросит разрешение **Автоматизация**, разрешите Searchz Handoff управлять Search. Браузер запускает встроенный служебный компонент в фоне.

Чтобы отвязать телефоны со стороны Mac, нажмите **×** рядом с **Подключить Android** и подтвердите действие. Ожидающие страницы удалятся, а каждому телефону потребуется новый код.

После перемещения папки повторите установку с нового пути. Для удаления запустите **Remove Handoff.command** и удалите расширение в Search.
