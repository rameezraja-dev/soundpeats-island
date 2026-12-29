#!/bin/sh
# Compiles, tests, then builds build/soundpeats-island.apk without Gradle or
# downloads. Needs a JDK, Android build-tools 36.0.0 and platform 36, and
# kotlinc: on the PATH, set as KOTLINC, or the one inside Android Studio.
set -e
cd "$(dirname "$0")"
SDK="${ANDROID_HOME:-$HOME/Library/Android/sdk}"; T="$SDK/build-tools/36.0.0"; J="$SDK/platforms/android-36/android.jar"
[ -n "$KOTLINC" ] || KOTLINC="$(command -v kotlinc || ls -d /Applications/Android\ Studio*.app/Contents/plugins/Kotlin/kotlinc/bin/kotlinc | head -1)"
STDLIB="$(dirname "$(dirname "$KOTLINC")")/lib/kotlin-stdlib.jar"
rm -rf build && mkdir -p build/classes build/dex
sh "$KOTLINC" -jvm-target 17 -no-reflect -classpath "$J" -d build/classes src test
java -cp "build/classes:$STDLIB" com.soundpeatsmac.android.EarbudsTestKt
"$T/aapt2" compile --dir res -o build/res.zip
"$T/aapt2" link -I "$J" --manifest AndroidManifest.xml --min-sdk-version 34 --target-sdk-version 36 --version-code 3 --version-name 1.2 --proguard build/keep.txt -o build/base.apk build/res.zip
# R8 leaves out the tests and the unused parts of Kotlin's library.
printf -- "-dontobfuscate\n-dontwarn org.jetbrains.annotations.**\n" >> build/keep.txt
(cd build/classes && zip -qr ../app.jar com)
java -cp "$T/lib/d8.jar" com.android.tools.r8.R8 --release --min-api 34 --lib "$J" --pg-conf build/keep.txt --output build/dex build/app.jar "$STDLIB"
(cd build/dex && zip -q ../base.apk classes.dex)
"$T/zipalign" -f 4 build/base.apk build/soundpeats-island.apk
"$T/apksigner" sign --ks "$HOME/.android/debug.keystore" --ks-pass pass:android build/soundpeats-island.apk
echo "Built build/soundpeats-island.apk"
