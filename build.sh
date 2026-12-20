#!/bin/sh
# Obrix Dublaj derleme hattı — Gradle yok: aapt2 + javac + d8 (R8.jar) + zipalign + apksigner.
# ONNX Runtime (Android AAR) Maven'dan indirilir; yalnız arm64-v8a kütüphaneleri APK'ya girer.
set -e
cd "$(dirname "$0")"

ANDROID_JAR=${ANDROID_JAR_PATH:-/opt/sdk/platforms/android-34-ext12/android.jar}
R8_JAR=${R8_JAR:-/opt/and/r8.jar}
AAPT2=$(command -v aapt2)
ZIPALIGN=$(command -v zipalign)
APKSIGNER=$(command -v apksigner)

SURUM=$(sed -n 's/.*android:versionName="\([^"]*\)".*/\1/p' app/AndroidManifest.xml | head -1)
KOD=$(sed -n 's/.*android:versionCode="\([^"]*\)".*/\1/p' app/AndroidManifest.xml | head -1)
CIKTI=${1:-/home/agora/ObrixDublaj-$SURUM.apk}

ORT_AAR=${ORT_AAR:-yap/ort/ort.aar}
ORT_URL=https://repo1.maven.org/maven2/com/microsoft/onnxruntime/onnxruntime-android/1.19.2/onnxruntime-android-1.19.2.aar

rm -rf yap/compiled yap/gen yap/classes yap/dex yap/base.apk yap/unsigned.apk yap/aligned.apk
mkdir -p yap/compiled yap/gen yap/classes yap/dex yap/ort

if [ ! -f "$ORT_AAR" ]; then
  echo "==> ONNX Runtime Android AAR indiriliyor"
  curl -sL -o "$ORT_AAR" "$ORT_URL"
fi
if [ ! -f yap/ort/classes.jar ]; then
  ( cd yap/ort && unzip -o -q ort.aar classes.jar 'jni/arm64-v8a/*' )
fi

echo "==> aapt2 compile"
"$AAPT2" compile --dir app/res -o yap/compiled/res.zip

echo "==> aapt2 link"
"$AAPT2" link \
  -o yap/base.apk \
  -I "$ANDROID_JAR" \
  --manifest app/AndroidManifest.xml \
  -A app/assets \
  --java yap/gen \
  --min-sdk-version 29 \
  --target-sdk-version 34 \
  --version-code "$KOD" \
  --version-name "$SURUM" \
  --auto-add-overlay \
  yap/compiled/res.zip

echo "==> javac"
find app/src yap/gen -name '*.java' > yap/kaynaklar.txt
set +e
javac -nowarn -encoding UTF-8 -source 17 -target 17 \
  -classpath "$ANDROID_JAR:yap/ort/classes.jar" \
  -d yap/classes @yap/kaynaklar.txt > yap/javac.log 2>&1
JAVAC_KOD=$?
set -e
grep -v "^Note:" yap/javac.log | head -40 || true
if [ "$JAVAC_KOD" -ne 0 ]; then
  echo "!! javac başarısız (kod $JAVAC_KOD) — yap/javac.log"
  exit 1
fi
for c in MainActivity Kopru Isci Dublaj Mdx Fft Wav SesCoz SesYaz Guncelleme Model DublajServisi; do
  if [ ! -f "yap/classes/dev/obrix/dublaj/$c.class" ]; then
    echo "!! eksik sınıf: $c"
    exit 1
  fi
done

echo "==> d8 (dex)"
find yap/classes -name '*.class' > yap/siniflar.txt
echo yap/ort/classes.jar >> yap/siniflar.txt
java -cp "$R8_JAR" com.android.tools.r8.D8 \
  --release --lib "$ANDROID_JAR" --min-api 29 \
  --output yap/dex @yap/siniflar.txt > yap/d8.log 2>&1 || { tail -20 yap/d8.log; exit 1; }
# kapı: ONNX Runtime sınıfları dex'e girmiş olmalı (yoksa cihazda NoClassDefFoundError)
if ! strings yap/dex/*.dex | grep -q 'Lai/onnxruntime/OrtEnvironment;'; then
  echo "!! dex içinde ai.onnxruntime sınıfları yok"
  exit 1
fi
ls -la yap/dex/classes.dex

echo "==> paketle"
cp yap/base.apk yap/unsigned.apk
( cd yap/dex && zip -q -X ../unsigned.apk classes.dex )
mkdir -p yap/lib/arm64-v8a
cp yap/ort/jni/arm64-v8a/libonnxruntime.so yap/ort/jni/arm64-v8a/libonnxruntime4j_jni.so yap/lib/arm64-v8a/
( cd yap && zip -q -X -0 unsigned.apk lib/arm64-v8a/libonnxruntime.so lib/arm64-v8a/libonnxruntime4j_jni.so )

# --- kapılar ---
for g in assets/ui/index.html classes.dex lib/arm64-v8a/libonnxruntime.so lib/arm64-v8a/libonnxruntime4j_jni.so; do
  if ! unzip -l yap/unsigned.apk | grep -q "$g"; then
    echo "!! APK içinde eksik: $g"
    exit 1
  fi
done
if unzip -l yap/unsigned.apk | grep -q 'assets/.*\.onnx'; then
  echo "!! model APK'ya gömülmüş (gömülmemeli)"
  exit 1
fi
BOYUT=$(unzip -l yap/unsigned.apk | grep 'assets/ui/index.html' | awk '{print $1}')
echo "   index.html: $BOYUT bayt"

"$ZIPALIGN" -p -f 4 yap/unsigned.apk yap/aligned.apk

echo "==> imzala"
if [ ! -f keys/dublaj.jks ]; then
  keytool -genkeypair -keystore keys/dublaj.jks \
    -storepass dublaj2026 -keypass dublaj2026 -alias dublaj \
    -keyalg RSA -keysize 2048 -validity 10950 \
    -dname "CN=Obrix Dublaj, OU=Obrix, O=Obrix, L=Adana, C=TR" 2>&1 | tail -3
fi

"$APKSIGNER" sign --ks keys/dublaj.jks --ks-pass pass:dublaj2026 \
  --key-pass pass:dublaj2026 --ks-key-alias dublaj \
  --v1-signing-enabled true --v2-signing-enabled true --v3-signing-enabled true \
  --out "$CIKTI" yap/aligned.apk

"$APKSIGNER" verify --print-certs "$CIKTI" | head -4
echo
echo "APK: $CIKTI ($(stat -c%s "$CIKTI") bayt) sürüm $SURUM ($KOD)"
