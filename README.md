# FreeDpi

Android-приложение для обхода DPI и работы с подписками. Kotlin, Jetpack Compose,
Glance (виджет 3×1), Room, WorkManager, OkHttp, Coroutines.

## Что внутри

- `data.db` — Room: источники, метрики зеркал, ноды.
- `data.subscriptions` — зеркала, парсер, валидатор, пинг, менеджер, тест зеркал.
- `service` — `BypassVpnService` (Free VPN / Smart DNS / Anti-DPI и OFF),
  плитка быстрых настроек, шина состояния.
- `widget` — виджет Glance 3×1.
- `ui` — три вкладки: статус, подписки, настройки.
- `work` — обновление подписок раз в 6 часов при наличии сети.

## Локальная сборка

Нужны JDK 17 и Android SDK 34.

```bash
cp local.properties.example local.properties   # указать sdk.dir
./gradlew assembleDebug                        # app/build/outputs/apk/debug/app-debug.apk
./gradlew assembleRelease                      # app/build/outputs/apk/release/app-release.apk
```

Если `gradlew` или `gradle/wrapper/gradle-wrapper.jar` нет:

```bash
gradle wrapper --gradle-version 8.9 --distribution-type bin
```

## Подпись release

Значения читаются из окружения или `local.properties`:
`RELEASE_STORE_FILE`, `RELEASE_STORE_PASSWORD`, `RELEASE_KEY_ALIAS`,
`RELEASE_KEY_PASSWORD`.

Без ключа `assembleRelease` подписывает debug-ключом и пишет предупреждение в лог.

## Нативные ядра

- `app/libs/libbox.aar` и `app/libs/libv2ray.aar` — класть в `app/libs/`.
- `app/src/main/jniLibs/arm64-v8a/libbyedpi.so` и
  `app/src/main/jniLibs/armeabi-v7a/libbyedpi.so`.

Без них сборка работает: Free VPN и Anti-DPI показывают режим-заглушку и не
создают TUN.

## CI

`.github/workflows/build-apk.yml` собирает debug и release APK на каждый push и
pull request, кладёт их в артефакты, а по тегу `v*` публикует GitHub Release.

Секреты для подписи (необязательные): `RELEASE_KEYSTORE_BASE64`,
`RELEASE_STORE_PASSWORD`, `RELEASE_KEY_ALIAS`, `RELEASE_KEY_PASSWORD`.
