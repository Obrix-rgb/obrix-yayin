#!/bin/sh
# Gömülecek libtor.so'ları resmî Orbot APK'sından çıkarır.
#
# Kullanım:  sh tools/libtor-indir.sh
# Sonuç:     app/src/main/jniLibs/{arm64-v8a,armeabi-v7a}/libtor.so
#
# libtor.so'lar repoda tutulmuyor (~14 MB). Kaynak lisansı: LICENSE-TOR.
set -eu

SURUM="17.9.9-RC-2-tor-0.4.9.18.1"
TABAN="https://github.com/guardianproject/orbot-android/releases/download/$SURUM"
KOK=$(cd "$(dirname "$0")/.." && pwd)
GECICI=$(mktemp -d)
trap 'rm -rf "$GECICI"' EXIT

indir() {
  abi="$1"
  dosya="Orbot-$SURUM-fullperm-play-$abi-release.apk"
  echo "-> $abi"
  curl -fsSL --retry 3 -o "$GECICI/$abi.apk" "$TABAN/$dosya"
  mkdir -p "$KOK/app/src/main/jniLibs/$abi"
  unzip -o -q -j "$GECICI/$abi.apk" "lib/$abi/libtor.so" -d "$KOK/app/src/main/jniLibs/$abi"
  chmod 755 "$KOK/app/src/main/jniLibs/$abi/libtor.so"
  ls -l "$KOK/app/src/main/jniLibs/$abi/libtor.so"
}

indir arm64-v8a
indir armeabi-v7a

echo
echo "bitti. surum: $SURUM (Tor 0.4.9.18)"
