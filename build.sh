#!/bin/bash
set -euo pipefail
cd "$(dirname "$0")"
SDK="${ANDROID_SDK_ROOT:-/opt/homebrew/share/android-commandlinetools}"
JDK="${LUMA_JDK:-/opt/homebrew/opt/openjdk@17}"
BT="$SDK/build-tools/36.0.0"
ANDROID_JAR="$SDK/platforms/android-34/android.jar"
[ -f "$ANDROID_JAR" ] || ANDROID_JAR="$(ls -d "$SDK"/platforms/android-*/android.jar | sort -V | tail -n 1)"
export JAVA_HOME="$JDK"
export PATH="$JDK/bin:$PATH"
mkdir -p build/classes build/dex dist
rm -rf build/resources.zip build/resources.apk build/unsigned.apk build/overlay build/overlay.zip
# The Home greeting: LUMA_GREETING, else the first line of .local/greeting.txt, else "Hello".
GREETING="${LUMA_GREETING:-$(head -n 1 .local/greeting.txt 2>/dev/null || true)}"
GREETING="${GREETING:-Hello}"
mkdir -p build/overlay/values
python3 - "$GREETING" > build/overlay/values/greeting.xml <<'PY'
import sys, html
text = html.escape(sys.argv[1], quote=False)
for raw, escaped in (("\\", "\\\\"), ("'", "\\'"), ('"', '\\"'), ("@", "\\@"), ("?", "\\?")):
    text = text.replace(raw, escaped)
print('<resources><string name="greeting">' + text + '</string></resources>')
PY
# Translations: tools/i18n/<code>.json → build/overlay/raw/i18n_<code>.txt and values-<code>/strings.xml.
python3 tools/i18n.py build >/dev/null
# TiVì Launcher's name: the build uses copies of the sources that say it instead of Luma (tools/brand.py).
rm -rf build/branded build/classes build/generated && mkdir -p build/branded build/classes
cp -R src res AndroidManifest.xml build/branded/
python3 tools/brand.py build/branded build/overlay
"$BT/aapt2" compile --dir build/branded/res -o build/resources.zip
"$BT/aapt2" compile --dir build/overlay -o build/overlay.zip
# LUMA_VERSION=2.9:36 builds another version name and code (test builds of the updater) without editing the manifest.
VERSION_ARGS=()
if [ -n "${LUMA_VERSION:-}" ]; then VERSION_ARGS=(--version-name "${LUMA_VERSION%%:*}" --version-code "${LUMA_VERSION##*:}" --replace-version); fi
"$BT/aapt2" link -o build/resources.apk -I "$ANDROID_JAR" ${VERSION_ARGS[@]+"${VERSION_ARGS[@]}"} --manifest build/branded/AndroidManifest.xml --rename-manifest-package com.iptvapp.launcher --rename-resources-package com.iptvapp.launcher --java build/generated --auto-add-overlay build/resources.zip -R build/overlay.zip
find build/branded/src build/generated -name '*.java' > build/sources.txt
javac -encoding UTF-8 --release 8 -classpath "$ANDROID_JAR" -d build/classes @build/sources.txt
find build/classes -name '*.class' > build/classes.txt
"$BT/d8" --lib "$ANDROID_JAR" --min-api 26 --output build/dex @build/classes.txt
cp build/resources.apk build/unsigned.apk
(cd build/dex && zip -q -u ../unsigned.apk classes.dex)
"$BT/zipalign" -f -p 4 build/unsigned.apk build/aligned.apk
# LUMA_KEYSTORE picks another signing key, for example a release key: LUMA_KEYSTORE=.signing/release.keystore
KEYSTORE="${LUMA_KEYSTORE:-.signing/local.keystore}"
if [ ! -f .signing/local.keystore ] && [ "$KEYSTORE" = .signing/local.keystore ]; then
    mkdir -p .signing
    keytool -genkeypair -keystore .signing/local.keystore -storepass android -keypass android -alias luma-local -keyalg RSA -keysize 2048 -validity 10000 -dname 'CN=Luma TV, O=Local build'
fi
"$BT/apksigner" sign --ks "$KEYSTORE" --ks-pass "pass:${LUMA_KEYPASS:-android}" --ks-key-alias luma-local --out dist/tivi-launcher.apk build/aligned.apk
"$BT/apksigner" verify dist/tivi-launcher.apk
ls -lh dist/tivi-launcher.apk
