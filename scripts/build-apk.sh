#!/usr/bin/env bash
set -euo pipefail

ROOT_DIR="$(cd "$(dirname "${BASH_SOURCE[0]}")/.." && pwd)"
cd "$ROOT_DIR"

KEYSTORE="${GANLU_KEYSTORE:-$ROOT_DIR/build/ganlu-debug.jks}"
if [[ ! -f "$KEYSTORE" ]]; then
  mkdir -p "$(dirname "$KEYSTORE")"
  keytool -genkeypair -v \
    -keystore "$KEYSTORE" \
    -storepass ganlu123 -keypass ganlu123 \
    -alias ganlu -keyalg RSA -keysize 2048 -validity 10000 \
    -dname "CN=Ganlu,OU=Personal,O=qianxunslimg,L=CN,S=CN,C=CN" >/dev/null 2>&1
fi

gradle --no-daemon assembleRelease

mkdir -p "$ROOT_DIR/dist"
cp "$ROOT_DIR/app/build/outputs/apk/release/app-release.apk" "$ROOT_DIR/dist/ganlu.apk"
ls -lh "$ROOT_DIR/dist/ganlu.apk"
