# RetroPlayers

Ретро-плеер в стиле кассетного Walkman для Android (и веб-версия в одном HTML-файле).
*Retro cassette-style music player for Android, plus a single-file web version.* — from KenziHimura

![preview](web/preview.png)

## Возможности / Features
- Дизайн Walkman с анимированной кассетой, 101 цветовая схема (кнопка COLOR)
- Эквалайзер, REPEAT, shuffle, таймер сна
- Выбор множества песен, альбомы (ссылки через MediaStore, файлы не копируются)
- Фоновое воспроизведение, уведомление, управление с гарнитуры и экрана блокировки
- Сохранение альбома, трека и позиции; русский мануал по кнопке `?`

## Запуск / Run
- **Web:** откройте `web/red_player.html` в браузере.
- **Android:** откройте папку в Android Studio, дождитесь синхронизации Gradle и нажмите Run.
  Приложение собрано и запускалось из Android Studio; часть новых функций проверена только в браузере.

## Самостоятельная сборка / Build it yourself

### Вариант 1. Android Studio
1. Установите [Android Studio](https://developer.android.com/studio) (JDK 17 входит в комплект).
2. `File → Open` и выберите папку проекта, дождитесь синхронизации Gradle.
3. Подключите телефон (включите «Отладку по USB») или запустите эмулятор и нажмите **Run**.
4. Готовый APK: `Build → Build Bundle(s) / APK(s) → Build APK(s)`, файл появится в `app/build/outputs/apk/debug/`.

### Вариант 2. Автоматически на GitHub (Actions)
В репозитории есть `.github/workflows/build.yml`. Откройте вкладку **Actions → Build APK → Run workflow**.
Через несколько минут внизу страницы запуска в разделе **Artifacts** появится `RetroPlayers-debug-apk` с APK.
При публикации релиза (**Releases → Draft a new release → Publish**) APK прикрепляется к нему автоматически.

### Вариант 3. Командная строка
Нужны JDK 17, Android SDK (платформа 34) и Gradle 8.7:

    gradle assembleDebug

### Установка APK
Скопируйте APK на телефон и откройте его. Android попросит разрешить установку из этого источника.
Это отладочная сборка, подписанная ключом отладки; для магазинов нужна отдельная подписанная release-сборка.

Требования: Android 7.0+ (minSdk 24).

## Структура / Structure
- `app/` — Android-проект (WebView + служба воспроизведения), интерфейс — `app/src/main/assets/index.html`
- `web/` — веб-версия и картинки
- `docs/MANUAL_RU.txt` — руководство

## Лицензия / License
Код — MIT (см. `LICENSE`). Встроенный пиксельный шрифт может иметь собственную лицензию.
Проект не связан с Sony; «Walkman» — товарный знак Sony, использован только как описание стиля.
