#!/bin/bash
# Builds the APK with open-source tools only: aapt2, zipalign, apksigner and android-framework-res (Debian/Ubuntu packages), plus the R8/D8
# and Android framework jars from Maven. TOOLS is the folder holding those two jars.
set -e
cd "$(dirname "$0")"
TOOLS=${TOOLS:-../tools}; FW=$(ls $TOOLS/android-all-*.jar); R8=$(ls $TOOLS/r8-*.jar); B=build; OUT=${1:-../release/countermand-2.0.0.apk}
rm -rf $B; mkdir -p $B/gen $B/classes $B/assets "$(dirname "$OUT")"
cp ../dist/index.html $B/assets/
aapt2 compile --dir res -o $B/res.zip
aapt2 link -I ${RES:-/usr/share/android-framework-res/framework-res.apk} --manifest AndroidManifest.xml -A $B/assets --java $B/gen --min-sdk-version 26 --target-sdk-version 35 -o $B/base.apk $B/res.zip
javac -nowarn --release 11 -cp $FW -d $B/classes $(find src $B/gen -name '*.java')
java -cp $R8 com.android.tools.r8.D8 --release --min-api 26 --lib $FW --output $B $(find $B/classes -name '*.class')
(cd $B && zip -q -j base.apk classes.dex)
zipalign -f -p 4 $B/base.apk $B/aligned.apk
KEY=${KEY:-countermand.keystore}
[ -f $KEY ] || keytool -genkeypair -keystore $KEY -storepass "${KEYPASS:-countermand}" -keypass "${KEYPASS:-countermand}" -alias countermand -keyalg RSA -keysize 3072 -validity 20000 -dname "CN=Countermand"
apksigner sign --ks $KEY --ks-pass pass:"${KEYPASS:-countermand}" --out "$OUT" $B/aligned.apk
apksigner verify --print-certs "$OUT" | head -2; ls -la "$OUT"
