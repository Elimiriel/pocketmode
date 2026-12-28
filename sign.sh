#!/bin/bash
# Called with an aligned unsigned APK and the final file name.
set -euo pipefail
umask 077
key=${QP_KEY:-$HOME/.local/share/quietpocket/release.p12}
expected=9bd738a1b71ba9f0822efe2bc979aa43ccaca8436ff75fec993f8444f0d88b37
test -f "$key" || { echo "Missing QuietPocket signing key" >&2; exit 1; }
signed="$1.signed"
args=(sign --ks "$key" --ks-key-alias pocket --v4-signing-enabled false --out "$signed" "$1")
if [[ -n ${QP_KEY:-} ]]; then
    apksigner "${args[@]}"
else
    secret-tool lookup application dev.hcy.quietpocket usage release-signing |
        apksigner "${args[@]}"
fi
cert=$(LC_ALL=C apksigner verify --verbose --print-certs "$signed")
grep -Fxq "Signer #1 certificate SHA-256 digest: $expected" <<<"$cert" || { echo "Wrong signing certificate" >&2; exit 1; }
grep -Fxq 'Number of signers: 1' <<<"$cert"
zipalign -c 4 "$signed"
mv "$signed" "$2"
echo "Verified $2 ($expected)"
