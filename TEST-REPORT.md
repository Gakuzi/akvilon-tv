# Проверка переносимой beta2

- Основа: точный архив предыдущей тестовой версии 0.7.23-test, SHA256
  f255a8d2e3f007c62e68cd644a92360b508fc0f0e8a31559316efa804a1d9d7f.
- Android Java-компиляция ECJ: PASS, предупреждения API/deprecation, ошибок нет.
- AAPT2/D8/zipalign/apksigner: PASS; подписи APK v1/v2/v3 проверены.
- Пакет ru.gosha.akvilontv.test, версия 0.7.35-test-beta2, код45;
  LEANBACK launcher ru.gosha.akvilontv.MainActivity, Android INTERNET permission only.
- Каталог: 19/19 синтетических loopback assertions на тех же классах, которые вошли в APK.
- CLEVERB parser/локальный QR автора/screen-policy: 8/8 assertions.
- Историческая отдельная разрешённая реальная проверка wire: 69 уникальных
  камер и один подписанный detail с точным ID/name; никакого видео.
- Source+APK (все entries, включая DEX) static scan: 0 совпадений
  с известными частными camera IDs, именами, хостами и owner debug bridge.
- APK certificate SHA256: c219254eb24ad36de9ecabd38e8be226ad698e6195156b8103c88d60cf59356b.

Никаких запросов к реальному провайдеру, установки на ТВ или публикации этой
редакции не выполнялось. UI компиляцией проверен, физическая совместимость
и полный сценарий нового пользователя ещё требуют теста.

Редакция с уведомлениями: добавлены точные наследованные MIT и ZXing LICENSE/NOTICE, сохранены Google Material Icons Apache notices. Исходный DEX и ресурсы не изменены; APK перепакован и подписан прежним ключом.
