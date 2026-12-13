# app/libs — native AAR cores

Put the prebuilt AAR files here. They are **not** committed (see `.gitignore`).

| File            | Core              | Source                                        |
|-----------------|-------------------|-----------------------------------------------|
| `libbox.aar`    | sing-box          | sing-box release `libbox.aar` (Android)       |
| `libv2ray.aar`  | Xray / v2ray core | 2dust AndroidLibXrayLite or v2rayNG release   |

The build picks up any of these files automatically (`app/build.gradle.kts`).
When no AAR is present, `assembleDebug` still succeeds and uses the stub engine
in `app/src/debug/java/.../StubTunnelEngine.kt`.

Notes:
- Use AARs built for `arm64-v8a` and `armeabi-v7a`.
- After adding an AAR, sync Gradle and check with `:app:dependencies`.
