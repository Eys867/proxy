# app/libs — native AAR cores

The AAR files are **not** committed (see `.gitignore`). Get them with the script
in the repository root:

```bash
./tools/fetch-cores.sh
```

| File            | Core              | Source                                                    |
|-----------------|-------------------|-----------------------------------------------------------|
| `libbox.aar`    | sing-box          | JitPack `com.github.singbox-android:libbox:1.14.3`        |
| `libv2ray.aar`  | Xray / v2ray core | GitHub `2dust/AndroidLibXrayLite` release `v26.12.11`     |

Notes:
- Both AARs ship the gomobile runtime (`go/*` classes). The script removes that
  copy from `libv2ray.aar`, because the Android build rejects duplicate classes.
  `libbox.aar` keeps its copy and Xray uses it.
- ABIs in the APK: `arm64-v8a`, `armeabi-v7a` (see `abiFilters`).
- ByeDPI is not an AAR: its C sources are in `app/src/main/cpp/byedpi` and are
  built into `libbyedpi.so` by CMake.
