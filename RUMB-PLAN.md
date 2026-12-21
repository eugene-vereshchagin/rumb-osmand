# Rumb для Android — план форка OsmAnd

Перенесено из `PLAN-desktop.md` (раздел «Этап 11», 19.12.2026) и дополнено решениями автора.
Мотивы — в `README.md` проекта (`/mnt/projects/ai-code/osmand/README.md`). Решённое здесь не
обсуждать заново.

## Что делаем

Upstream OsmAnd для телефона и магнитолы (README: «Изменения минимальные»), в котором:
- вместо облака OsmAnd — наш git-репозиторий (`rumb-data`);
- быстрая отметка одним нажатием, без диалогов;
- «Был тут?» по записанным трекам;
- настройки устройства — из репозитория.

Всё остальное — как в upstream, чтобы обновляться без боли.

## Раскладка (решение автора 19.12.2026)

ПК и Android живут в разных репозиториях, в соседних папках `/mnt/projects/ai-code/osmand/`.
Общий у них только формат данных и синхронизации:

```
rumb-core/      формат (FORMAT.md) и его реализация на Kotlin/JVM: точки, группы, треки,
                статусы, хранилище-git (JGit), синхронизация, «Был тут?». Свой репозиторий.
rumb-desktop/   приложение для ПК (Compose). Свой репозиторий.
rumb-android/   этот репозиторий: форк OsmAnd, ветка rumb поверх upstream.
resources       ссылка на OsmAnd-resources: сборка OsmAnd берёт ../../resources
```

- Remotes: `upstream` — https://github.com/osmandapp/OsmAnd.git, `local-clone` — локальный клон
  `OsmAnd/`, из которого сделан этот. Push в обоих отключён (`pushurl = no-push`): GitHub-форк и
  push — только с «да» автора.
- Клон неглубокий. Перед первым обновлением из upstream догрузить историю
  (`git fetch --unshallow upstream`), иначе rebase не найдёт общего предка.
- Наш код — пакет `net.osmand.plus.rumb`:
  - `OsmAnd/src/.../rumb/` — код без rumb-core, виден во всех версиях;
  - `OsmAnd/src-rumb/.../rumb/` — код с rumb-core, только во flavor `rumb`.
- Правки в чужих файлах — точечные и с пометкой `// rumb:`, все находятся через
  `git grep "rumb:"`.
- rumb-core подключён через `includeBuild('../rumb-core')` в `settings.gradle`, зависимость
  `rumbImplementation "rumb:rumb-core"`. Формат меняется только в rumb-core.

## Своя версия приложения (решение автора 19.12.2026: «конечно свой»)

Flavor `rumb` (`OsmAnd/build.gradle`, манифест `OsmAnd/AndroidManifest-rumb.xml`):
- applicationId `net.osmand.rumb`, имя «Rumb»; ставится рядом с обычным OsmAnd и не трогает
  его данные. Свой FileProvider `net.osmand.rumb.fileprovider`, разрешение
  `${applicationId}.SERVICE_PERMISSION` у upstream уже своё.
- Исходники как у `androidFull` (`src-google`, `src-osmand`, `src-nogplay`) плюс `src-rumb`.
- `Version.isDeveloperBuild()` возвращает true и для нашей сборки (`Rumb.isRumbBuild()`).
  Все возможности открыты, как у GPL-сборки «OsmAnd~», но без «~» в имени.
- minSdk 26 (Android 8): нужно JGit 7 (`java.nio.file`). Магнитола автора — Android 10 или 11,
  подходит.

## Сборка

```
cd rumb-android
ANDROID_HOME=~/Android/Sdk ./gradlew -x :OsmAnd-java:test :OsmAnd:assembleRumbOpenglArm64Debug
# APK: OsmAnd/build/outputs/apk/rumbOpenglArm64/debug/OsmAnd-rumb-opengl-arm64-debug.apk
```

- `sdk.dir` — в `local.properties` (не в git).
- `-x :OsmAnd-java:test`: тестам upstream нужны данные, которых в клоне нет (60 из 399 падают).
- Память: `-Dorg.gradle.jvmargs=-Xmx3g -Dorg.gradle.workers.max=4`, запускать через `nice`.
- Gradle 8.14.9 (upstream — 8.11.1): этого требует Kotlin Gradle Plugin 2.5 в rumb-core.
- Kotlin в OsmAnd — 2.1.20. Поэтому rumb-core собирается с языком и API Kotlin 2.2 (ниже Kotlin 2.5
  не умеет), stdlib 2.2.0, kotlinx-serialization 1.9.0 и байткодом Java 17. Новее нельзя: в
  Android придёт новая stdlib, и Kotlin-код OsmAnd перестанет собираться.
- Ядро OpenGL приходит готовым AAR (`net.osmand:OsmAndCore_android:master-snapshot`).
- Старое ядро (`libosmand.so`, `old-ndk-build.sh`) без NDK не собирается: скрипт молча
  пропускает.
- Устройство для проверки (дал автор 20.12.2026): телефон Redmi Note 12 (`tapas`), Android 15,
  arm64, по USB, adb-серийник `9bfbd474`. На нём же стоит обычный OsmAnd+ (`net.osmand.plus`) —
  его не трогать. Xiaomi: «Установка через USB» в настройках разработчика, каждую установку
  подтверждают на экране. Разрешения (уведомления, место) на экране нажимает автор.
  Планшет умного дома `10.0.0.83` в adb не трогать вообще.
- Самопроверка rumb-core на устройстве (отладочная сборка, итог в журнале с меткой
  `RumbSelfTest`):
  `adb shell am broadcast -n net.osmand.rumb/net.osmand.plus.rumb.RumbSelfTest [--es https <адрес>]`.

## Шаги

### Шаг 1. Облако OsmAnd выключено — сделано 19.12.2026

README: «ни входа, ни паролей, ни кнопок». Пакет `net.osmand.plus.backup` целиком не удаляем: на
нём держатся экспорт и импорт настроек (`settings/backend/backup/*`, `ExportType`) и учёт
изменений в базах (`BackupUtils`, `*DbHelper`). Отключены входы и сеть:
- выключатель `net.osmand.plus.rumb.Rumb.CLOUD_DISABLED`;
- `backup/BackupHelper.isRegistered()` всегда возвращает false. Вслед за ним молчат
  `AutoBackupHelper` (автобэкап по таймеру и при `MapActivity.onResume`) и проверки входа;
- меню: пункт «Резервное копирование» (`activities/MapActivityActions`,
  `DRAWER_BACKUP_RESTORE_ID`). На его место потом встанет «Синхронизация»;
- настройки: `settings/fragments/MainSettingsFragment` (`BACKUP_AND_RESTORE`), карточка
  «бесплатный бэкап» в `ConfigureProfileFragment`;
- «Мои места»: карточки «OsmAnd Cloud» в `myplaces/favorites/dialogs/FavoritesFreeBackupCard`,
  `FavoritesTreeFragment` и `myplaces/tracks/dialogs/TracksFreeBackupCard`;
- первый запуск: «Восстановить из OsmAnd Cloud» в `firstusage/FirstUsageActionsBottomSheet`;
- `chooseplan/TroubleshootingCard`: «промокод» (это вход в аккаунт облака);
- интенты: вход по ссылке из письма и `OPEN_BACKUP_AUTH` в `helpers/IntentHelper`.

Не проверено: нет ли сетевых запросов облака, не завязанных на `isRegistered()`. Проверить на
устройстве по журналу сети.

### Шаг 2. rumb-core на Android

Подключение сделано 19.12.2026: rumb-core и JGit 7 собираются и попадают в APK. Проверка —
`src-rumb/.../RumbCore.kt`. Работа JGit на устройстве ещё не проверена. Дальше:
- вынести за интерфейс то, чего на Android нет (отдельными коммитами в rumb-core, с тестами):
  - `gpx/GpxReader.kt` читает через StAX (`javax.xml.stream`). Перейти на XmlPullParser: на
    Android он встроен, на JVM — `kxml2` (OsmAnd уже тянет `net.sf.kxml:kxml2`);
  - `store/Photos.kt` использует AWT (`java.awt`, `javax.imageio`). Сжатие и поворот фото
    отдать платформе через интерфейс: на ПК AWT, на Android `BitmapFactory` / `ExifInterface`;
- проба на устройстве: `DataStore` в папке приложения, коммит, `StoreSync` с локальным и
  HTTPS-репозиторием. Запасной путь, если JGit 7 не заработает, — JGit 5.13 (Java 8), API почти
  тот же;
- вход: токен GitHub (как на ПК), позже device flow (`GitHub.CLIENT_ID` от автора). Хранить в
  приватных настройках приложения, в git не класть.

### Шаг 3. Мост «хранилище ↔ OsmAnd»

README: изменения применяются через внутренние механизмы OsmAnd, файлы снаружи не
подкладываются.
- Точки — `myplaces/favorites/FavouritesHelper`:
  - методы `addFavourite`, `editFavouriteName`, `editFavourite`,
    `deleteFavourite(p, save, journal)`, `ensureFavoriteGroup`, `saveCurrentPointsIntoFile`;
  - наш `id` точки — расширение GPX `rumb:id` в `FavouritePoint.amenityExtensions` (OsmAnd
    сохраняет неизвестные расширения);
  - статус ↔ форма значка (`BackgroundType`), как в rumb-core `PointStatus` (20.12.2026):
    круг — по умолчанию, квадрат — «был», восьмиугольник — особая, руками; форма пишется у
    каждой точки (форма группы не наследуется);
  - точки трека (`source.trackId`) — обычное избранное; в GPX трека, который кладём в OsmAnd,
    их `<wpt>` не писать, чтобы на карте не было двойных.
- Треки:
  - файлы — в папке треков OsmAnd; учёт через `track/helpers/GpxDbHelper` (`add`, `rename`,
    `remove`, `updateDataItem`), показанные треки — через `GpxSelectionHelper`;
  - имя и папка — из `tracks/<id>.json`, файл — `<имя>.gpx`, пробелы не портить.
  - начало и конец трека — свои понятные значки, как на десктопе (зелёный «▶», клетчатый
    финиш): значки OsmAnd автору непонятны.
- В обратную сторону: слушатели `FavoritesListener` и сохранение трека
  (`plugins/monitoring/SavingTrackHelper`) → запись в `DataStore` → локальный коммит.
- Защита (README, «Автосинхронизация»):
  - перед приёмом входящих изменений — свой коммит;
  - если входящее удаляет больше 20 точек или любой трек — остановиться и спросить.

Сделано 21.12.2026 (точки и группы):
- id точки — `rumb_id` в `amenityExtensions` (в GPX — `osmand:rumb_id`), переживает перезапуск;
- сверка после загрузки избранного (`trustOsmAnd = false`) правок OsmAnd не берёт: OsmAnd при
  чтении GPX сам меняет незнакомые значки (`location` из Яндекса → свой). Правку, сделанную за
  3 с до закрытия приложения, мост может не успеть забрать;
- высота и время из OsmAnd в хранилище не идут; скрытие точки в OsmAnd статус не меняет;
- одинаковое имя в группе OsmAnd не принимает — точке добавляется « (2)»;
- больше 20 удалений за раз — сверка останавливается (пока только запись в журнал, без вопроса).

Сделано 21.12.2026 (треки): сверка — `TracksBridge` в rumb-core (база — `files/rumb/tracks-base.json`),
на Android — `src-rumb/.../TracksSync.kt`: после открытия хранилища, при выходе приложения на
экран и уходе с него. Файл — `tracks/<папка>/<имя>.gpx`, занято — «<имя> (2)». Перенос и
удаление — `FileUtils.renameGpxFile` / `removeGpxFile` (как «Мои места»); записанный файл OsmAnd
перечитывает сам по времени изменения. Из OsmAnd: переименование и перенос (узнаётся по
содержимому), удаление (пометка, больше 3 за раз — стоп), новые файлы (новый трек, `<wpt>` —
точками в «Импорт»), правка содержимого — только у планов. `<wpt>` треков с точками в файл не
пишутся. Значки начала и конца — свои (`rumb-scripts/make-track-icons.py` → `res-rumb`, поверх
`map_track_point_*`). Телефон: 260 треков (329 МБ) — 17 с; повторная сверка — 0,2–0,6 с.

Осталось: свойства групп из OsmAnd в хранилище; вопрос человеку при остановке (с шагом 4).

Хранилище на телефон для проверки — копией с ПК папкой (tar в `files/rumb/store`, затем
`RumbSelfTest --ez reindex true`) или клоном: голый репозиторий в `files/rumb/seed.git`
(`adb push` теряет пустые `refs/heads`, `refs/tags` — создать), затем `--es clone <путь>`; если
хранилище уже есть — клон во временную папку, проверка. Клон хранилища целиком — 60 с.

JGit на Android: `InflaterCache` заменён своим (без кэша) — `src-rumb/org/eclipse/jgit/lib`, а из
jar JGit исходный вырезан (`jgitForAndroid` в `OsmAnd/build.gradle`). Причина: на Android
`InflaterInputStream.close()` закрывает и чужой Inflater, а JGit после чтения большого объекта
(больше 50 МБ, у нас GPX до 72 МБ) возвращает его в кэш — следующее чтение падало с
`Inflater has been closed`. При обновлении JGit — версия в `build.gradle` та же, что в rumb-core.

Xiaomi: первая установка по adb часто отменяется (`INSTALL_FAILED_USER_RESTRICTED`) — повторять
и проверять `dumpsys package net.osmand.rumb | grep lastUpdateTime`. После `force-stop` MIUI не
будит приложение командой `am broadcast` — сначала открыть приложение.

### Шаг 4. Синхронизация в интерфейсе

- Пункт меню «Синхронизация» на месте облака.
- Статус: «синхронизировано 2 мин назад», «3 изменения ждут сети».
- Кнопки «Синхронизировать» и «Пауза до лучших времён».
- Автообмен: при открытии и закрытии приложения и при появлении сети (WorkManager с условием
  сети).

Сделано 21.12.2026 (`src-rumb/.../RumbSync.kt`, `RumbSyncActivity.kt`):
- пункт главного меню «Синхронизация» (`Rumb.syncMenuTitle` / `openSync` в `MapActivityActions`),
  экран: состояние («синхронизировано 5 мин назад», «изменений ждут отправки: 3», пауза, ошибка),
  «Синхронизировать», «Пауза до лучших времён», «Обмениваться самому», подключение по адресу и
  токену («Создать токен» — страница GitHub с правом repo). Строки — ru и en (`res-rumb`);
- подключение: GitHub — токен настоящий и с правом repo, репозиторий приватный и с правом записи
  (`GitHubCheck` в rumb-core); хранилища нет — получить клоном, есть — задать сервер;
- обмен: свои правки из OsmAnd — в хранилище (мосты), получить → слить → отправить, принятое —
  перечитать хранилище и мосты в OsmAnd. Автообмен: открытие хранилища, выход на экран, уход с
  экрана, появление сети (если есть что отправить или прошлый раз не вышло);
- защита: входящее удаляет больше 20 точек или любой трек — слияние отменяется до отправки
  (`DeleteGuard` в rumb-core), на экране «Принять удаления» / «Не принимать (пауза)»; конфликт —
  «Оставить мою» / «Взять с сервера»;
- токен — в `shared_prefs/rumb_sync.xml` (приватная папка приложения).
Проверено на телефоне с «сервером» в папке приложения: подключение, отправка, приём правки (дошла
до избранного), остановка на 21 удалении, «не принимать». После проверки хранилище телефона
заменено свежей копией с ПК.

Важно: копия хранилища с ПК несёт адрес `rumb-data` (remote `origin`) — с токеном телефон сразу
обменялся бы с GitHub. В копии на телефоне сервер отключён («Отключить»); подключает автор сам.
Пока нет: обмена при закрытом приложении (WorkManager в OsmAnd не подключён).

### Шаг 5. Быстрая отметка

- Своё быстрое действие (`quickaction/QuickActionIds`, по образцу
  `quickaction/actions/FavoriteAction`).
- Точка ставится по **GPS** (`OsmAndLocationProvider.getLastKnownLocation`), а не по центру
  карты; время и точность — в журнал точки; без диалогов.
- Пресеты «быстро с магнитолы» и «быстро с телефона» (группа, значок, статус).
- Кнопка на карте — через `quickaction/MapButtonsHelper`.

### Шаг 6. «Был тут?» на телефоне

- `Visits` из rumb-core по записанному треку (после `SavingTrackHelper.saveDataToGpx`).
- Список предложений с галочками; без автора ничего не меняется.

### Шаг 7. Настройки из репозитория

- `settings/<устройство>/` — распакованным JSON через `settings/backend/backup/SettingsHelper`
  и `ExportType`: то же, что OsmAnd пишет в облако и в `.osf`.
- Карты — только списком, что скачать заново; пароли и токены — нет.
- «Восстановить из профиля…» на новом устройстве.

## Ход работ

- 19.12.2026, `0e922bd`: облако OsmAnd выключено (шаг 1).
- 19.12.2026, `0361bc3`: flavor `rumb` (`net.osmand.rumb`, minSdk 26).
- 19.12.2026, `6c3c9b4`: подключён rumb-core, Gradle 8.14.9. В rumb-core — `5cac550`: язык Kotlin
  2.2 и байткод Java 17 для Android.
- Сборка `assembleRumbOpenglArm64Debug` проходит, APK ~216 МБ. На устройстве не проверялось.
- 20.12.2026: APK пересобран с rumb-core формата 20.12 (`3d2df08`) — собирается, ~231 МБ.
- 20.12.2026, rumb-core `ad4cc62` и форк `f285a21`: фото сжимает `ImageCodec` (ПК — AWT,
  Android — `AndroidImageCodec`), `RumbCore.init` при запуске.
- 20.12.2026: первый запуск на телефоне — без падений. Самопроверка на Android 15 прошла: GPX, фото
  (1280×960, поворот по EXIF), `DataStore` (коммит, повторное открытие), `StoreSync` через сервер в
  папке, `ls-remote` по https к GitHub. JGit 7 на Android работает, запасной JGit 5.13 не нужен.
- 20.12.2026: свой значок — роза ветров, как у ПК (`rumb-scripts/make-icon.py` → `OsmAnd/res-rumb`).
- 20.12.2026, rumb-core: `DataStore` переносит незнакомые поля при перезаписи. Шаг 2 закончен.
- 20.12.2026, rumb-core `568a102`: GPX читается XmlPullParser (kxml2) вместо StAX. В APK kxml2 без
  `org.xmlpull` (то же правило upstream, что для OsmAnd-shared). Сверено на архиве — как было.

- 21.12.2026: мост «хранилище ↔ избранное» (шаг 3, точки и группы) работает на телефоне: 926 точек
  из хранилища в OsmAnd, перезапуски — без ложных правок. Сверка — `FavoritesBridge` в rumb-core
  (трёхсторонняя по полям, база — `files/rumb/favorites-base.json`), применение —
  `src-rumb/.../FavoritesSync.kt`. Подробности и что осталось — в шаге 3.

## Статус на 20.12.2026 и с чего начать после перезапуска

С 19.12 форк не двигался: работа шла над десктопом и форматом. На устройстве не запускался ни
разу; после изменений rumb-core 20.12 (`3d2df08`, формат 20.12.2026) APK не пересобирался.

Формат 20.12.2026 (подробно — `rumb-core/FORMAT.md`), что учесть в мосте:
- папка (группа) — одна на точку, значок и цвет, вложенность через «/»; метки — простые слова;
- статус → форма: круг по умолчанию, квадрат — «был» (`VERIFIED`, старое `SEEN` читается так
  же), восьмиугольник — особый, руками; форму группы не наследовать, писать у каждой точки;
- `Point.source {trackId, url, from}`: точки трека — обычное избранное, в GPX трека их `<wpt>`
  не писать (без двойных на карте);
- начало и конец трека — свои значки (зелёный «▶», клетчатый финиш), как на десктопе.

Очередь (решено с автором 20.12.2026: идти по порядку, без телефона — что проверяется на ПК):
1. ~~Пересобрать APK с rumb-core 20.12~~ — сделано 20.12.2026.
2. Шаг 2 в rumb-core, отдельными коммитами с тестами:
   - ~~`gpx/GpxReader.kt`: StAX → XmlPullParser~~ — сделано 20.12.2026 (`568a102`);
   - ~~`store/Photos.kt`: сжатие и поворот фото — за интерфейс платформы~~ — сделано 20.12.2026;
   - ~~`DataStore` не должен терять незнакомые поля при перезаписи~~ — сделано 20.12.2026
     (rumb-core `KeepUnknown`).
3. Шаг 3 — мост «хранилище ↔ OsmAnd» (код; проверка — только на устройстве).
4. Шаг 4 — «Синхронизация» на месте облака, автообмен при появлении сети.
5. Шаги 5–7. Устройство есть (см. «Сборка»); JGit на нём проверен 20.12.2026. Осталось
   проверить отправку в настоящий приватный репозиторий с токеном — когда дойдёт до входа.
