#!/usr/bin/env bash
# Run privately, outside Actions. Never put key material into a checkout.
set -euo pipefail
umask 077
: "${KEY_DIR:?Private directory with the HyperOS keystore and password}"
: "${APKSIGNER_JAR:?Path to Android build-tools lib/apksigner.jar}"
: "${AAPT2:?Path to Android build-tools aapt2}"
cert=0a912084804243e2b8f7ecbd7d50a7ffea80542409d36afaaa971efb8d2f64b4
signer() { java -jar "$APKSIGNER_JAR" "$@"; }
info() { "$AAPT2" dump badging "$1" | sed -n '1p'; }
code() { info "$1" | sed -n "s/^package: name='me.kavishdevar.librepods' versionCode='\\([0-9]*\\)'.*/\\1/p"; }
verify() {
    signer verify --verbose --print-certs "$1" | grep -Fx "Signer #1 certificate SHA-256 digest: $cert"
}
test "$#" -eq 3 || { echo "usage: sign-hyperos.sh input-1.apk output.apk prior-signed.apk|-"; exit 2; }
v=$(code "$1")
test "$v" -gt 200000000
if [[ $3 != - ]]; then
    verify "$3"
    test "$v" -gt "$(code "$3")"
fi
test ! -e "$2"
signer sign --ks "$KEY_DIR/LibrePods-HyperOS.p12" --ks-key-alias hyperos \
    --ks-pass "file:$KEY_DIR/LibrePods-HyperOS-password.txt" \
    --v4-signing-enabled false --out "$2" "$1"
verify "$2"
test "$(code "$2")" = "$v"
info "$2"
sha256sum "$2"
