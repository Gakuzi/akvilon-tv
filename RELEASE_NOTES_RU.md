# Кандидат 0.7.36-beta.1 (code47) — только черновой PR

## Что изменено
- Название переносимого клиента: «Аквилон InHome · бета». Отдельные адаптивные/обычные иконки и Android TV banner, карточка «О приложении» с фактической версией и QR, экран обновлений с фокусом пульта.
- Каналы Stable/Beta/Dev. Стабильный по умолчанию, опубликованный подписанный GitHub stable допустим только для совпадающего package/signer. Закрытые Beta/Dev требуют разрешённого сервера; открытые исторические prerelease не выдаются за закрытую beta.
- Защищённое подключение в один клик без ручного ввода адреса/кода после отдельной настройки fixed public feed при сборке (`releaseFeedOrigin`); без неё Beta/Dev недоступны, никаких владельческих URL в публичном исходнике. Pending/denied/expired честные статусы. Публичный `.test` и приватная владельческая сборка имеют независимые package и не заменяют друг друга.

## Что добавлено
- `gosha-release-v2`: detached RSA/ECDSA manifest signature, exact package/repo/cert/channel, strictly higher versionCode, minSdk/ABI/SHA256/size, повторная проверка перед штатным PackageInstaller. P256 AndroidKeyStore pairing + AES-GCM scoped credential, ни одного GitHub токена на устройстве.
- Общий source-only модуль тихого уведомления и JobScheduler для следующей интеграции (`shared/update-notice`, пока **не активирован в APK**). 49 policy +26 local HTTPS fixture tests, SDK35 compile/icon AAPT2. Без пробуждения экрана, автоустановки, звука, захвата пульта.
- Owner-only ручная workflow проверки точного SHA/канала/глобального versionCode. Только unsigned сборка и отчёт, ни один push/PR/agent или CI job не создаёт или публикует release/AПK. Signing и публикация — отдельное решение владельца.

## Что исправлено
- Metadata check больше не требует остановки обычного просмотра; real call/profile/reset/maintenance остаются gate, загрузка/установка строго после завершения потоков и явного действия. Не показывать fake «актуально» или «установлено».
- Последовательность channel и nonce, entitlement/expiry, no downgrade, повторная проверка APK. Никакой скрытой замены старого `.test` signer.

## Фактические тесты
SDK35 AAPT2/ECJ/D8/zipalign, `.test47` unsigned SHA256 `3018987df7bb7c2c670520e4d2bd79ebbf6168dc661ecc3227c35fee83919c52`; 30 update policy, 17 idle +10 metadata, 527 Base64, 3 JS suites, 5 icon assertions, 49 notice policy, 26 actual loopback HTTPS network assertions, privacy gate 11 fixtures и 0 findings на reviewed tree. Gradle CI для данного exact commit ещё не запущена; физические TV уведомления, закрытая регистрация этого package, настоящие вызовы/голос/дверь не подтверждены. Старый `.test` постоянный signer не восстановлен; новый APK не подписан/не выпущен. Перед merge и release необходимо фактическое CI и owner review.

---
## История прежнего этапа beta2 (описание прошлого, не текущая политика)

# Кандидат автообновления на базе beta2 — не релиз

## Что изменено
- Настройки дополнены разделом «Обновления» с обычным Android D-pad меню. Стабильный канал по умолчанию, открытая бета по явному выбору, внутренний канал без обращений к публичному GitHub.
- Проверка в активном приложении только при включённом дисплее и фактическом отсутствии открытых/незавершённых сеансов, демонстрационного вызова, смены профиля и операций каталога. Обновление не останавливает сетку само; автозагрузка выключена по умолчанию.

## Что добавлено
- Получение опубликованных GitHub Releases без токена, ограниченный HTTPS download, обязательный SHA-256 asset, проверка точного пакета, сертификата и возрастающего versionCode. Смена канала не допускает downgrade. Отключение автоматической проверки не блокирует явное ручное действие.
- Штатный PackageInstaller с подтверждением пользователя; точный целевой номер в локальной maintenance защите. При отказе пользователь может отменить, сессионные записи камер не удаляются.
- CI build-check: Gradle 8.9, AGP 8.7.3, SDK35, проверенные SHA используемых Actions; отдельный шаблон защищённой сборки и создания черновика GitHub. Никакого автоматического Publish.

## Что исправлено
- Защита обновления учитывает реальных работников видеопотоков, все пять неизвестных/незавершённых сессий, уведомление демо, foreground и выключенный экран. Новый callback не запускает установщик сам.
- Рабочая личная версия другого package не получит публичный APK.

## Проверки и ограничения
Полный SDK35 ECJ/AAPT2/D8/zipalign — PASS, 50 Java source files. Неподписанный локальный APK 472754 байта, SHA-256 d9e0d1d412980e7abf3113c9f2a72c3bdc05d85f8dd1fd7441ed4a13f7e9549d, package ru.gosha.akvilontv.test, versionCode 45 оставлен для compile smoke, не предназначен для обновления. Публичный beta2 уже имеет тот же code; новый код резервируется глобально отдельно. Нативных .so нет. 30/30 policy, 17/17 idle, 19/19 catalogue loopback, 8/8 setup/QR/screen, bounded queue PASS, 3 JS suites PASS. Источник и APK проверены на известные 139 частных маркеров, поддомены посредника, приватные IP, ключи, owner debug bridge, чужой логотип — 0.
Gradle workflow ещё не запускался; отсутствующие lock/verification metadata генерируются только build-check для отдельного ревью. Подписанный релиз не готов и не создан, CI environment секреты и защита не настроены. Подпись не менялась, существующий ключ не использовался и не переносился. Реальный системный install/cancel/permission, D-pad меню на физическом ТВ, GitHub download Android и закрытый beta feed не проверены. Открытая бета не означает ограниченный круг; закрытым тестерам нужен отдельно утверждённый auth feed без общего токена. Реальный домофон/голос/дверь здесь не появились.

### Исправления по полному отчёту Android lint
17 нарушений API23: собственный CompatConsumer, Map fallback, атомарный ConcurrentHashMap putIfAbsent, чистый RFC4648 Base64 decoder. 527 тестов Base64 против JDK, 30 policy, 17 idle, 19 catalogue, 8 setup, AU queue, 3 JS suites — PASS локально; полный Java compile 52 исходников. Убран hardcoded debuggable, AGP release по умолчанию false. Единственное точечное исключение ExpiredTargetSdkVersion относится к требованиям Google Play, через который проект не распространяется; minSdk23 и targetSdk30 не изменены, все остальные lint checks активны. Новый Gradle run ожидается; нового выпуска нет.

### Подтверждённая сборка GitHub
Run 52482737148, 28.12/29.12.2026: SUCCESS, Gradle 8.9/JDK17/SDK35, :app:lintDebug, :app:assembleRelease, BUILD SUCCESSFUL 56 с, 35 предупреждений и 0 ошибок lint. Отдельная модельная CI также SUCCESS. [Run](https://github.com/Gakuzi/akvilon-tv/actions/runs/52482737148). Проверенный артефакт dependency-and-lint-review SHA-256 a01b60800eeffafd71a76f30a001860bf70901916f85caf3dca5c790d7ed3f03: 80 lock entries, 217 компонентов/377 артефактов SHA256, 0 bypass, нет динамических версий или приватных маркеров. ZXing 3.5.3 JAR checksum совпадает с отдельно проверенным локальным артефактом. Зафиксированы lock и verification XML от успешной сборки; следующий run проверяет их strict без обновления. Это не независимый аудит всех транзитивных зависимостей. Подписанный/публичный APK не создавался, PR остаётся draft.
