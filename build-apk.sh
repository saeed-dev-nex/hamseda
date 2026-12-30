#!/bin/bash
# ساخت دستی APK بدون Gradle — همصدا
# استفاده: ./build-apk.sh [مسیر خروجی APK]
set -e
PROJ="$(cd "$(dirname "$0")" && pwd)"
TOOLS="${HAMSEDA_TOOLS:-$HOME/workspace/tools}"
export JAVA_HOME="${JAVA_HOME:-$TOOLS/jdk-17}"
export PATH="$JAVA_HOME/bin:$PATH"
BT=$TOOLS/android-sdk/build-tools/34.0.0
AJAR=$TOOLS/android-sdk/platforms/android-34/android.jar
OUT=$PROJ/build-manual
VERSION_CODE=10
VERSION_NAME=2.3.0
rm -rf "$OUT"; mkdir -p "$OUT/gen" "$OUT/dex"
for jar in okhttp okio; do
  if [ ! -f "$TOOLS/$jar.jar" ]; then
    case $jar in
      okhttp) url=https://repo1.maven.org/maven2/com/squareup/okhttp3/okhttp/4.12.0/okhttp-4.12.0.jar ;;
      okio)   url=https://repo1.maven.org/maven2/com/squareup/okio/okio-jvm/3.6.0/okio-jvm-3.6.0.jar ;;
    esac
    curl -sL -o "$TOOLS/$jar.jar" "$url"
  fi
done
echo "== aapt2 compile+link =="
"$BT/aapt2" compile --dir "$PROJ/app/src/main/res" -o "$OUT/res.zip"
"$BT/aapt2" link -o "$OUT/base.apk" -I "$AJAR" --manifest "$PROJ/app/src/main/AndroidManifest.xml" \
  --java "$OUT/gen" --min-sdk-version 29 --target-sdk-version 34 \
  --version-code $VERSION_CODE --version-name $VERSION_NAME "$OUT/res.zip"
echo "== kotlinc =="
"$TOOLS/kotlinc/bin/kotlinc" \
  "$PROJ"/app/src/main/java/com/geminidub/app/*.kt \
  "$OUT/gen/com/geminidub/app/R.java" \
  -classpath "$AJAR:$TOOLS/okhttp.jar:$TOOLS/okio.jar" \
  -include-runtime -d "$OUT/app-classes.jar"
if [ ! -f "$OUT/app-classes.jar" ]; then echo "KOTLINC FAILED"; exit 1; fi
echo "== d8 =="
"$BT/d8" --min-api 29 --lib "$AJAR" --output "$OUT/dex" "$OUT/app-classes.jar" "$TOOLS/okhttp.jar" "$TOOLS/okio.jar"
echo "== package+sign =="
cp "$OUT/base.apk" "$OUT/app-unsigned.apk"
cd "$OUT/dex" && zip -q "$OUT/app-unsigned.apk" classes.dex && cd - >/dev/null
"$BT/zipalign" -f -p 4 "$OUT/app-unsigned.apk" "$OUT/app-aligned.apk"
# کلید امضای پایدار پروژه؛ خارج از ریپو نگه داشته می‌شود
KS="${HAMSEDA_KEYSTORE:-$HOME/workspace/hamseda/hamseda-signing.keystore}"
if [ ! -f "$KS" ]; then
  keytool -genkeypair -keystore "$KS" -storepass hamseda -keypass hamseda -alias hamseda \
    -keyalg RSA -keysize 2048 -validity 10000 -dname "CN=Hamseda,O=Hamseda,C=IR" >/dev/null 2>&1
  echo "کلید امضای جدید ساخته شد: $KS"
fi
FINAL="${1:-$HOME/workspace/hamseda/Hamseda-$VERSION_NAME.apk}"
"$BT/apksigner" sign --ks "$KS" --ks-pass pass:hamseda --key-pass pass:hamseda \
  --out "$FINAL" "$OUT/app-aligned.apk"
"$BT/apksigner" verify --print-certs "$FINAL" | head -2
ls -lh "$FINAL"
echo "BUILD OK: $FINAL"
