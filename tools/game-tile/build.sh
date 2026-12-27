#!/bin/sh
# Rebuilds app/src/main/assets/tile_template.apk, the unsigned app that each game's app-screen tile is made from.
# Needs ANDROID_HOME with build-tools 35.0.0 and platform android-35. The app's own build doesn't run this.
set -e
cd "$(dirname "$0")"
BT="$ANDROID_HOME/build-tools/35.0.0"; JAR="$ANDROID_HOME/platforms/android-35/android.jar"
OUT=$(mktemp -d)
"$BT/aapt2" compile --dir res -o "$OUT/res.zip"
"$BT/aapt2" link -I "$JAR" --manifest AndroidManifest.xml -o "$OUT/t.apk" "$OUT/res.zip"
javac -source 8 -target 8 -classpath "$JAR" -d "$OUT/c" src/com/hcode91/bqtile/*.java
"$BT/d8" --release --min-api 26 --lib "$JAR" --output "$OUT" $(find "$OUT/c" -name '*.class')
(cd "$OUT" && zip -q t.apk classes.dex)
cp "$OUT/t.apk" ../../app/src/main/assets/tile_template.apk
