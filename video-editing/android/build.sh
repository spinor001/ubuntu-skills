#!/usr/bin/env bash
set -euo pipefail
cd "$(dirname "$0")"
: "${SDK:?Set SDK to the Android tools directory}"
T=${TOOLS:-$SDK/android-14}
J=${ANDROID_JAR:-$SDK/android-34/android.jar}
K="$HOME/.local/share/xg-editor"
mkdir -p build/deps
install -d -m 700 "$K"
fetch_dep(){
 if ! [ -s "$1" ]; then curl -fsSL --retry 2 "$2" -o "$1.part"; mv "$1.part" "$1"; fi
 echo "$3  $1" | sha256sum -c -
}
fetch_dep build/deps/full.aar https://maven.aliyun.com/repository/central/com/arthenica/ffmpeg-kit-full-gpl/6.0-2/ffmpeg-kit-full-gpl-6.0-2.aar 87e37384ef5f8755d816212890775ba94d493a70d2eff4615a8d59780ac1fc5e
fetch_dep build/deps/smart.jar https://repo1.maven.org/maven2/com/arthenica/smart-exception-java/0.2.1/smart-exception-java-0.2.1.jar 5b96aaa5f191dedbef72fb0c38f1a2b01807920afc0d92a75a2acd6e0cc7703c
fetch_dep build/deps/common.jar https://repo1.maven.org/maven2/com/arthenica/smart-exception-common/0.2.1/smart-exception-common-0.2.1.jar 1cad0fb4dfa01755a014331b5ed199281d2c3fab5aca5c9d7abd0b41d0ec3f7b
if [ ! -f "$K/app.p12" ]; then
 (umask 077; openssl rand -hex 24 >"$K/password"; keytool -genkeypair -alias editor -keyalg RSA -keysize 3072 -validity 10000 -dname "CN=Spinor Editor" -keystore "$K/app.p12" -storepass:file "$K/password")
fi
cd build
rm -rf classes packaged
mkdir -p classes packaged/assets
unzip -p deps/full.aar classes.jar > deps/full.jar
unzip -oq deps/full.aar 'jni/arm64-v8a/*' 'jni/x86_64/*' 'res/raw/*' -d packaged
mv packaged/jni packaged/lib
mv packaged/res/raw packaged/assets/licenses
"$T/aapt" package -f -M ../AndroidManifest.xml -S ../res -A packaged/assets -I "$J" -F base.apk
javac --release 8 -encoding UTF-8 -cp "$J:deps/full.jar:deps/smart.jar:deps/common.jar" -d classes ../*.java
jar cf main.jar -C classes .
java -cp "$SDK/r8.jar" com.android.tools.r8.D8 --min-api 29 --lib "$J" --output . main.jar deps/full.jar deps/smart.jar deps/common.jar
zip -q base.apk classes.dex
for abi in arm64-v8a x86_64; do
 cp base.apk "$abi.apk"
 (cd packaged; zip -qr "../$abi.apk" "lib/$abi")
 "$T/zipalign" -f 4 "$abi.apk" aligned.apk
 "$T/apksigner" sign --ks "$K/app.p12" --ks-pass "file:$K/password" --out "XGEdit-$abi.apk" aligned.apk
 "$T/apksigner" verify "XGEdit-$abi.apk"
 ls -lh "XGEdit-$abi.apk"
done
