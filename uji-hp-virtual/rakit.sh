#!/bin/bash
# Merakit aplikasi tamu kecil: satu layar biasa, satu layar terlindungi (FLAG_SECURE).
set -e
cd "$(dirname "$0")/app"
BT=$(ls -d "$ANDROID_HOME"/build-tools/* | sort -V | tail -1)
PF=$(ls -d "$ANDROID_HOME"/platforms/android-3[4-9] | sort -V | head -1)/android.jar
mkdir -p /tmp/tamu/classes
"$BT/aapt2" link -o /tmp/tamu/a.apk -I "$PF" --manifest AndroidManifest.xml
javac -source 11 -target 11 -cp "$PF" -d /tmp/tamu/classes $(find src -name '*.java')
"$BT/d8" --lib "$PF" --output /tmp/tamu $(find /tmp/tamu/classes -name '*.class')
(cd /tmp/tamu && zip -q a.apk classes.dex)
"$BT/zipalign" -f 4 /tmp/tamu/a.apk /tmp/tamu/b.apk
keytool -genkeypair -keystore /tmp/tamu/k.jks -storepass android -alias k -keyalg RSA -dname CN=uji >/dev/null 2>&1
"$BT/apksigner" sign --ks /tmp/tamu/k.jks --ks-pass pass:android --out /tmp/tamu/tamu.apk /tmp/tamu/b.apk
