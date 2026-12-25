#!/usr/bin/env bash
# Manual no-Gradle build: curl-resolved Maven deps + aapt2 + kotlinc + d8.
# Gradle's daemon needs a localhost TCP socket, which this sandbox blocks
# (and each random daemon port triggers a user approval card), so the APK
# is assembled with single-process tools only.
set -euo pipefail
cd "$(dirname "$0")"
source ~/workspace/tools/android-env.sh
export JAVA_HOME="$JAVA_HOME_17" LANG=C.UTF-8 LC_ALL=C.UTF-8
SDK="$HOME/workspace/tools/android-sdk"
BT="$SDK/build-tools/37.0.0"
ANDROID_JAR="$SDK/platforms/android-37.0/android.jar"
KOTLINC="$HOME/workspace/tools/kotlinc/bin/kotlinc"
WORK=manual-build/work
rm -rf "$WORK"
mkdir -p "$WORK"/{aar,flat,gen,classes,dex}

echo "== resolve dependencies (curl + POM parsing) =="
python3 manual-build/resolve_deps.py \
  com.google.android.material:material:1.12.0 \
  dev.rikka.shizuku:api:13.1.5 \
  dev.rikka.shizuku:provider:13.1.5 \
  org.jetbrains.kotlin:kotlin-stdlib:2.0.21 \
  junit:junit:4.13.2 > "$WORK/deps.txt"
cat "$WORK/deps.txt" | cut -f1

echo "== extract AARs, compile resources =="
python3 - "$WORK" <<'PY'
import os, re, subprocess, sys, zipfile
work = sys.argv[1]
bt = os.path.expandvars("$HOME/workspace/tools/android-sdk/build-tools/37.0.0")
deps = [line.split("\t") for line in open(f"{work}/deps.txt").read().splitlines()]
packages, flats, jars = [], [], []
for coord, path in deps:
    g, a, v, ext = coord.split(":")
    if ext == "jar":
        jars.append(path)
        continue
    dest = f"{work}/aar/{a}-{v}"
    os.makedirs(dest, exist_ok=True)
    with zipfile.ZipFile(path) as z:
        z.extractall(dest)
    man = open(f"{dest}/AndroidManifest.xml", encoding="utf-8", errors="replace").read()
    pkg = re.search(r'package="([^"]+)"', man)
    if pkg:
        packages.append(pkg.group(1))
    if os.path.exists(f"{dest}/classes.jar"):
        jars.append(f"{dest}/classes.jar")
    libs = f"{dest}/libs"
    if os.path.isdir(libs):
        jars += [f"{libs}/{n}" for n in sorted(os.listdir(libs)) if n.endswith(".jar")]
    if os.path.isdir(f"{dest}/res"):
        flat = f"{work}/flat/{a}-{v}.zip"
        subprocess.run([f"{bt}/aapt2", "compile", "--dir", f"{dest}/res", "-o", flat],
                       check=True)
        flats.append(flat)
subprocess.run([f"{bt}/aapt2", "compile", "--dir", "app/src/main/res",
                "-o", f"{work}/flat/app.zip"], check=True)
flats.append(f"{work}/flat/app.zip")
open(f"{work}/packages.txt", "w").write(":".join(packages))
open(f"{work}/flats.txt", "w").write("\n".join(flats))
open(f"{work}/jars.txt", "w").write("\n".join(jars))
print(f"{len(flats)} resource packages, {len(jars)} jars")
PY

echo "== merged manifest =="
python3 - "$WORK" <<'PY'
import re, sys
work = sys.argv[1]
src = open("app/src/main/AndroidManifest.xml").read()
# strip Gradle manifest-merger directives the app manifest carries
src = re.sub(r'\s*<uses-permission[^>]*tools:node="remove"/>', "", src)
src = src.replace(' xmlns:tools="http://schemas.android.com/tools"', "")
src = src.replace("${applicationId}", "vn.wafu.mobile")
src = src.replace(
    "<manifest ",
    '<manifest package="vn.wafu.mobile" android:versionCode="3" '
    'android:versionName="1.0.0" ', 1)
# library-merged pieces (androidx.core, startup, profileinstaller)
src = src.replace(
    " <queries>",
    ' <uses-sdk android:minSdkVersion="34" android:targetSdkVersion="34"/>\n'
    ' <permission android:name="vn.wafu.mobile.DYNAMIC_RECEIVER_NOT_EXPORTED_PERMISSION"'
    ' android:protectionLevel="signature"/>\n'
    ' <uses-permission android:name="vn.wafu.mobile.DYNAMIC_RECEIVER_NOT_EXPORTED_PERMISSION"/>\n'
    " <queries>", 1)
src = src.replace(
    'android:icon="@drawable/ic_cut">',
    'android:icon="@drawable/ic_cut"'
    ' android:appComponentFactory="androidx.core.app.CoreComponentFactory">', 1)
src = src.replace(
    " </application>",
    """  <provider android:name="androidx.startup.InitializationProvider" android:authorities="vn.wafu.mobile.androidx-startup" android:exported="false">
   <meta-data android:name="androidx.emoji2.text.EmojiCompatInitializer" android:value="androidx.startup"/>
   <meta-data android:name="androidx.lifecycle.ProcessLifecycleInitializer" android:value="androidx.startup"/>
   <meta-data android:name="androidx.profileinstaller.ProfileInstallerInitializer" android:value="androidx.startup"/>
  </provider>
  <receiver android:name="androidx.profileinstaller.ProfileInstallReceiver" android:directBootAware="false" android:enabled="true" android:exported="true" android:permission="android.permission.DUMP">
   <intent-filter><action android:name="androidx.profileinstaller.action.INSTALL_PROFILE"/></intent-filter>
   <intent-filter><action android:name="androidx.profileinstaller.action.SKIP_FILE"/></intent-filter>
   <intent-filter><action android:name="androidx.profileinstaller.action.SAVE_PROFILE"/></intent-filter>
   <intent-filter><action android:name="androidx.profileinstaller.action.BENCHMARK_OPERATION"/></intent-filter>
  </receiver>
 </application>""", 1)
open(f"{work}/AndroidManifest.xml", "w").write(src)
print("manifest written")
PY

echo "== aapt2 link =="
mapfile -t FLATS < "$WORK/flats.txt"
# -R overlay semantics: last conflicting resource wins, so libraries come
# first (material after appcompat) and the app's own resources last.
OVERLAYS=()
for f in "${FLATS[@]}"; do OVERLAYS+=(-R "$f"); done
"$BT/aapt2" link -o "$WORK/unsigned.apk" \
  -I "$ANDROID_JAR" \
  --manifest "$WORK/AndroidManifest.xml" \
  -A app/src/main/assets \
  --java "$WORK/gen" \
  --extra-packages "$(cat "$WORK/packages.txt")" \
  --auto-add-overlay \
  --min-sdk-version 34 --target-sdk-version 37 \
  --version-code 3 --version-name 1.0.0 \
  "${OVERLAYS[@]}"

echo "== compile Kotlin + Java =="
CP="$ANDROID_JAR:$(paste -sd: "$WORK/jars.txt")"
# shellcheck disable=SC2046
"$KOTLINC" -no-stdlib -jvm-target 17 -cp "$CP" -d "$WORK/classes" \
  $(find app/src/main/java "$WORK/gen" -name '*.kt' -o -name '*.java')
"$JAVA_HOME/bin/javac" -encoding UTF-8 -source 17 -target 17 -cp "$CP:$WORK/classes" -d "$WORK/classes" \
  $(find app/src/main/java "$WORK/gen" -name '*.java')

if [ "${1:-}" = "test" ]; then
  echo "== unit tests =="
  mkdir -p "$WORK/test-classes"
  # shellcheck disable=SC2046
  "$KOTLINC" -no-stdlib -jvm-target 17 -cp "$CP:$WORK/classes" -d "$WORK/test-classes" \
    $(find app/src/test/java -name '*.kt')
  "$JAVA_HOME/bin/java" -cp "$CP:$WORK/classes:$WORK/test-classes:app/src/test/resources" \
    org.junit.runner.JUnitCore \
    vn.wafu.mobile.SkirkTest vn.wafu.mobile.WafuComboTest vn.wafu.mobile.EngineTest
fi

echo "== dex =="
# runtime jars only: drop test/annotation-only jars
grep -vE 'junit|hamcrest|error_prone|annotations-13|resourceinspection|kotlin-stdlib-common|kotlin-stdlib-jdk' \
  "$WORK/jars.txt" > "$WORK/dex-jars.txt" || true
mapfile -t DEXJARS < "$WORK/dex-jars.txt"
"$JAVA_HOME/bin/jar" cf "$WORK/app-classes.jar" -C "$WORK/classes" .
"$BT/d8" --min-api 34 --lib "$ANDROID_JAR" --output "$WORK/dex" \
  "$WORK/app-classes.jar" "${DEXJARS[@]}"
ls -la "$WORK/dex"

echo "== package, align, sign =="
cp "$WORK/unsigned.apk" "$WORK/with-dex.apk"
(cd "$WORK/dex" && zip -q -j ../with-dex.apk classes*.dex)
"$BT/zipalign" -p -f 4 "$WORK/with-dex.apk" "$WORK/aligned.apk"
KEYSTORE=manual-build/debug.keystore
if [ ! -f "$KEYSTORE" ]; then
  "$JAVA_HOME/bin/keytool" -genkeypair -keystore "$KEYSTORE" -storepass android \
    -keypass android -alias androiddebugkey -keyalg RSA -keysize 2048 \
    -validity 10000 -dname "CN=Android Debug,O=Android,C=US"
fi
"$BT/apksigner" sign --ks "$KEYSTORE" --ks-pass pass:android \
  --key-pass pass:android --out cuttool-mobile-1.0.0-debug.apk "$WORK/aligned.apk"
"$BT/apksigner" verify --verbose cuttool-mobile-1.0.0-debug.apk | head -5
"$BT/aapt2" dump badging cuttool-mobile-1.0.0-debug.apk | head -5
ls -la cuttool-mobile-1.0.0-debug.apk
sha256sum cuttool-mobile-1.0.0-debug.apk
