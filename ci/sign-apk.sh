#!/usr/bin/env bash
# The public certificate is tracked. Only the matching P-256 scalar lives in GitHub Secrets.
set -euo pipefail
umask 077
: "${MYWIDGETS_SIGNING_KEY:?Set the MYWIDGETS_SIGNING_KEY repository secret}"
key="${MYWIDGETS_SIGNING_KEY}"
unset MYWIDGETS_SIGNING_KEY
if [[ ! "$key" =~ ^[0-9a-fA-F]{64}$ ]]; then
    echo 'MYWIDGETS_SIGNING_KEY must contain exactly 64 hexadecimal characters.' >&2
    exit 1
fi

tools="${BUILD_TOOLS:-${ANDROID_HOME}/build-tools/35.0.0}"
src="${1:-app/build/outputs/apk/release/app-release-unsigned.apk}"
work="$(mktemp -d)"
trap 'rm -rf -- "$work"' EXIT
# SEC 1 ECPrivateKey with the named curve prime256v1, converted to PKCS#8 for apksigner.
printf '%s' "$key" | python3 -c '
import sys
scalar = sys.stdin.read()
sys.stdout.buffer.write(bytes.fromhex("30310201010420" + scalar + "a00a06082a8648ce3d030107"))
' | openssl pkcs8 -topk8 -nocrypt -inform DER -outform DER -out "$work/key.pk8"
unset key
openssl pkey -in "$work/key.pk8" -inform DER -pubout -out "$work/pk.pem"
openssl x509 -in ci/signer.pem -pubkey -noout -out "$work/expected.pem"
if ! cmp -s "$work/pk.pem" "$work/expected.pem"; then
    echo 'Signing key does not match the pinned public certificate. Refusing to publish.' >&2
    exit 1
fi
"$tools/zipalign" -f 4 "$src" "$work/aligned.apk"
"$tools/apksigner" sign --key "$work/key.pk8" --cert ci/signer.pem \
    --out "$work/mywidgets.apk" "$work/aligned.apk"
"$tools/apksigner" verify --verbose --print-certs "$work/mywidgets.apk" > "$work/verified.txt"
expected="$(openssl x509 -in ci/signer.pem -outform DER | sha256sum | cut -d' ' -f1)"
grep -Fx "Signer #1 certificate SHA-256 digest: $expected" "$work/verified.txt"
"$tools/zipalign" -c 4 "$work/mywidgets.apk"
"$tools/aapt2" dump badging "$work/mywidgets.apk" > "$work/manifest.txt"
grep -F "package: name='io.github.aleqsanbr.mywidgets' versionCode='${GITHUB_RUN_NUMBER:?}'" "$work/manifest.txt"
if grep -q '^application-debuggable' "$work/manifest.txt"; then
    echo 'Refusing to publish a debuggable APK' >&2
    exit 1
fi
mkdir -p out
cp "$work/mywidgets.apk" out/
(cd out && sha256sum mywidgets.apk | tee mywidgets.apk.sha256)
