#!/data/user/0/com.tirex.coder/files/bin/bash
set -euo pipefail

PROJ="$(cd "$(dirname "$0")" && pwd)"
. "$HOME/tc/env.sh"

SRC="$PROJ/app/src/main"
BUILD="$HOME/pa-build"
KS="$HOME/.poweraux-debug.keystore"

rm -rf "$BUILD"
mkdir -p "$BUILD/dex" "$BUILD/tools"

# 1. resources
"$AAPT2" compile --dir "$SRC/res" -o "$BUILD/res.zip"
"$AAPT2" link -o "$BUILD/base.apk" -I "$ANDROID_JAR" \
    --manifest "$SRC/AndroidManifest.xml" \
    --min-sdk-version 26 --target-sdk-version 36 \
    --java "$BUILD/gen" \
    "$BUILD/res.zip"

# 2. java
mkdir -p "$BUILD/classes"
{ find "$SRC/java" -name '*.java'; find "$BUILD/gen" -name '*.java'; } | tr '\n' '\0' > "$BUILD/sources0"
xargs -0 "$J/javac" --release 8 -classpath "$ANDROID_JAR" -d "$BUILD/classes" < "$BUILD/sources0"

# 3. dex
"$J/jar" cf "$BUILD/classes.jar" -C "$BUILD/classes" .
"$J/java" -cp "$D8JAR" com.android.tools.r8.D8 --release --lib "$ANDROID_JAR" \
    --min-api 26 --output "$BUILD/dex" "$BUILD/classes.jar"

# 4. pack (resources.arsc stored + 4-byte aligned)
"$J/javac" -d "$BUILD/tools" "$PROJ/tools/ApkPack.java"
"$J/java" -cp "$BUILD/tools" ApkPack "$BUILD/base.apk" "$BUILD/dex/classes.dex" "$BUILD/unsigned.apk"

# 5. sign + verify
if [ ! -f "$KS" ]; then
    "$J/keytool" -genkeypair -keystore "$KS" -storepass android -keypass android \
        -alias poweraux -keyalg RSA -keysize 2048 -validity 10000 \
        -dname "CN=PowerAux Debug,O=Tirex,C=IN" </dev/null
fi
"$J/java" -jar "$APKSIGNER_JAR" sign --ks "$KS" --ks-key-alias poweraux \
    --ks-pass pass:android --key-pass pass:android \
    --min-sdk-version 26 --out "$BUILD/PowerAux.apk" "$BUILD/unsigned.apk"
"$J/java" -jar "$APKSIGNER_JAR" verify --verbose "$BUILD/PowerAux.apk"

cp -f "$BUILD/PowerAux.apk" "$PROJ/PowerAux.apk"
cp -f "$BUILD/PowerAux.apk" "/storage/emulated/0/Download/PowerAux.apk"
ls -la "$PROJ/PowerAux.apk" "/storage/emulated/0/Download/PowerAux.apk"
