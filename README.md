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

## Структура / Structure
- `app/` — Android-проект (WebView + служба воспроизведения), интерфейс — `app/src/main/assets/index.html`
- `web/` — веб-версия и картинки
- `docs/MANUAL_RU.txt` — руководство

## Лицензия / License
Код — MIT (см. `LICENSE`). Встроенный пиксельный шрифт может иметь собственную лицензию.
Проект не связан с Sony; «Walkman» — товарный знак Sony, использован только как описание стиля.
