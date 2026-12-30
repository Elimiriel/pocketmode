#!/bin/bash
set -euo pipefail
cd "$(dirname "$0")"
export PATH="${ANDROID_HOME:-$HOME/Android/Sdk}/build-tools/${BUILD_TOOLS:-36.0.0}:$PATH"
export LC_ALL=C
read -r version code < <(python3 - <<'PY'
import xml.etree.ElementTree as E
a=E.parse("AndroidManifest.xml").getroot().attrib
print(*(a['{http://schemas.android.com/apk/res/android}version'+k] for k in ['Name','Code']))
PY
)
[[ "$version" =~ ^[0-9]+(\.[0-9]+)+$ && "$code" =~ ^[0-9]+$ ]]
base=XperiaQuietPocket-v$version
apk=${1:-build/$base.apk}
out=release/$version
if [[ -e "$out" ]]; then echo "Already packaged: $out" >&2; exit 1; fi
bash tests/probe.sh

tmp=$(mktemp -d)
trap 'rm -rf "$tmp"' EXIT
cp "$apk" "$tmp/$base.apk"
bash tests/scope.sh "$tmp/$base.apk"
cd "$tmp"
cert=$(apksigner verify --verbose --print-certs "$base.apk")
grep -Fxq 'Number of signers: 1' <<<"$cert"
grep -Fxq 'Signer #1 certificate SHA-256 digest: 9bd738a1b71ba9f0822efe2bc979aa43ccaca8436ff75fec993f8444f0d88b37' <<<"$cert"
zipalign -c 4 "$base.apk"
info=$(aapt dump badging "$base.apk")
grep -Fq "package: name='dev.hcy.quietpocket' versionCode='$code' versionName='$version'" <<<"$info"
cd - >/dev/null
docs=(README.md README.ko.md BUILD.md SECURITY.md CHANGELOG.md LICENSE)
cp "${docs[@]}" "$tmp/"
sed -i "s|\[code walkthrough\](docs/architectRev.md)|code walkthrough in the source repository|g; s|\[코드 해설\](docs/architectRev.md)|소스 저장소의 코드 해설|g" "$tmp/README.md" "$tmp/README.ko.md"
(
    cd "$tmp"
    sha256sum "$base.apk" "${docs[@]}" > SHA256SUMS
    zip -q "$base-release.zip" "$base.apk" "${docs[@]}" SHA256SUMS
    sha256sum -c SHA256SUMS
)
mkdir -p release
mkdir "$out"
cp "$tmp/"* "$out/"
echo "Release: $out"
