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

Один скрипт скачивает ядра и кладёт их на место:

```bash
./tools/fetch-cores.sh
```

Куда что попадает:

| Файл | Что внутри | Откуда |
|------|------------|--------|
| `app/libs/libbox.aar` | sing-box (SFA SDK), ~118 МБ | JitPack: `singbox-android/libbox` 1.14.3 |
| `app/libs/libv2ray.aar` | Xray-core, ~62 МБ | GitHub: `2dust/AndroidLibXrayLite` v26.12.11 |
| `app/src/main/cpp/byedpi/` | исходники ciadpi (ByeDPI), MIT | GitHub: `hufrea/byedpi` |

`libbyedpi.so` не скачивается: он собирается из исходников в `byedpi/` через
CMake и NDK (`app/src/main/cpp/CMakeLists.txt`). Готовый файл попадает в APK
автоматически.

Оба AAR содержат рантайм gomobile (`go.Seq`). Скрипт убирает эту копию из
`libv2ray.aar`, иначе сборка падает на дублирующихся классах.

Для сборки нужны NDK `27.2.12479018` и CMake `3.22.1`:

```bash
sdkmanager "ndk;27.2.12479018" "cmake;3.22.1"
```

Как работают режимы:

- **Free VPN** — sing-box для hysteria2/tuic, Xray для vless/vmss/trojan.
  Ядро само создаёт TUN через сервис приложения.
- **Anti-DPI** — ciadpi (ByeDPI) слушает `127.0.0.1:1081`, sing-box переносит
  пакеты между TUN и этим портом.
- **Smart DNS** — только DNS через DoH, без сторонних ядер.

Без AAR сборка не соберётся: заглушек больше нет.

## CI

`.github/workflows/build-apk.yml` собирает debug и release APK на каждый push и
pull request, кладёт их в артефакты, а по тегу `v*` публикует GitHub Release.

Секреты для подписи (необязательные): `RELEASE_KEYSTORE_BASE64`,
`RELEASE_STORE_PASSWORD`, `RELEASE_KEY_ALIAS`, `RELEASE_KEY_PASSWORD`.
