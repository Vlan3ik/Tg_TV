# Implementation status

Обновлено: 2026-12-05

## Завершено в текущем проходе

- Сессия Telegram живёт внутри `AndroidViewModel`; повторный запуск главного Activity использует `singleTask` и не создаёт второго владельца TDLib.
- Каталог загружается по выбранной папке, а связь `video_folders` сохраняет принадлежность одного сообщения нескольким папкам без дублирования прогресса.
- Синхронизация защищена поколением и выбранной папкой; ошибки `TdApi.Error` переводят каталог/историю/диапазон в завершаемое состояние.
- Диапазон Media3 проверяет левую и правую границы, смещение TDLib и EOF; добавлен unit-тест запроса до начала текущего окна.
- Видео не скачиваются целиком: плеер запрашивает временные диапазоны, превью идут отдельной последовательной очередью.
- Очистка медиакэша не угадывает `File.id` по имени; автоматическая политика лимита через `OptimizeStorage` пока не реализована.
- На ТВ проверены: сохранённая авторизация, обновление каталога, превью карточек, focus/scale, потоковое воспроизведение, seek, скрытие контролов первым Back и возврат в библиотеку вторым Back.

## Команды проверки

```text
wsl.exe bash -lc 'cd /mnt/c/Users/kiiy/Documents/tg_tv && export JAVA_HOME=$(dirname $(dirname $(readlink -f $(command -v java)))) && export ANDROID_HOME=/mnt/c/Users/kiiy/Documents/tg_tv/.tools/android-sdk && ./.tools/gradle-8.11.1/bin/gradle :app:testDebugUnitTest :app:assembleDebug --no-configuration-cache'
wsl.exe bash -lc 'cd /mnt/c/Users/kiiy/Documents/tg_tv && export JAVA_HOME=$(dirname $(dirname $(readlink -f $(command -v java)))) && export ANDROID_HOME=/mnt/c/Users/kiiy/Documents/tg_tv/.tools/android-sdk && ./.tools/gradle-8.11.1/bin/gradle :app:lintDebug --no-configuration-cache'
```

## Не считать доказанным без отдельного прогона

- Переключение между двумя папками с одним и тем же сообщением на чистой установке.
- Удаление/редактирование Telegram-сообщения после синхронизации.
- Альбомы `mediaAlbumId`, видео-документы, подборки и автопереход внутри подборки.
- Полный сценарий возврата после пользовательской паузы и все варианты ошибок сети/TDLib.
- Управляемая очистка кэша с лимитом свободного места (`OptimizeStorage`) — не реализовано.
- Поиск, голосовой ввод, скорость/качество и выход из аккаунта.
