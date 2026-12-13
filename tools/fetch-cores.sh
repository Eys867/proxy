#!/usr/bin/env bash
# Downloads the two prebuilt native cores into app/libs.
# ByeDPI is not downloaded: its C sources are vendored in app/src/main/cpp/byedpi.
set -euo pipefail

cd "$(dirname "$0")/.."

LIBBOX_VERSION="${LIBBOX_VERSION:-1.14.3}"
LIBV2RAY_VERSION="${LIBV2RAY_VERSION:-v26.12.11}"

LIBBOX_URL="https://jitpack.io/com/github/singbox-android/libbox/${LIBBOX_VERSION}/libbox-${LIBBOX_VERSION}.aar"
LIBV2RAY_URL="https://github.com/2dust/AndroidLibXrayLite/releases/download/${LIBV2RAY_VERSION}/libv2ray.aar"

mkdir -p app/libs

fetch() {
    local url="$1" out="$2" min_size="$3"
    if [ -s "$out" ]; then
        echo "already present: $out ($(wc -c < "$out") bytes)"
    else
        echo "downloading $url"
        curl -fL --retry 3 -o "$out.part" "$url"
        mv "$out.part" "$out"
    fi
    local size
    size=$(wc -c < "$out")
    if [ "$size" -lt "$min_size" ]; then
        echo "ERROR: $out is too small ($size bytes). Remove it and retry." >&2
        exit 1
    fi
    echo "ok: $out ($size bytes)"
}

fetch "$LIBBOX_URL" app/libs/libbox.aar 50000000
fetch "$LIBV2RAY_URL" app/libs/libv2ray.aar 20000000

# Both AARs bundle the gomobile runtime (go.Seq, go.Universe, ...). Android
# rejects duplicate classes, so one copy is removed from libv2ray.aar. The
# classes are the same gomobile runtime, and libbox.aar keeps its copy.
python3 - <<'PY'
import os, shutil, zipfile

path = "app/libs/libv2ray.aar"
if not os.path.exists(path):
    raise SystemExit(0)

tmp = path + ".tmp"
with zipfile.ZipFile(path) as src, zipfile.ZipFile(tmp, "w", zipfile.ZIP_DEFLATED) as dst:
    for item in src.infolist():
        if item.filename == "classes.jar":
            jar_tmp = path + ".classes.jar"
            with src.open(item) as fin, open(jar_tmp, "wb") as fout:
                shutil.copyfileobj(fin, fout)
            with zipfile.ZipFile(jar_tmp) as jar_in, zipfile.ZipFile(jar_tmp + ".new", "w", zipfile.ZIP_DEFLATED) as jar_out:
                for entry in jar_in.infolist():
                    if entry.filename.startswith("go/"):
                        continue
                    jar_out.writestr(entry, jar_in.read(entry.filename))
            os.replace(jar_tmp + ".new", jar_tmp)
            dst.write(jar_tmp, "classes.jar")
            os.remove(jar_tmp)
        else:
            dst.writestr(item, src.read(item.filename))

os.replace(tmp, path)
print("stripped go/* from libv2ray.aar")
PY

echo
echo "SHA-256:"
( cd app/libs && sha256sum libbox.aar libv2ray.aar )
