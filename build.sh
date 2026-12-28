#!/usr/bin/env bash
set -euo pipefail
cd "$(dirname "$0")"
mode=${1:-debug}
case "$mode" in
    debug|release|unsigned) ;;
    *) echo "Usage: bash build.sh [debug|release|unsigned]" >&2; exit 2 ;;
esac
sdk=${ANDROID_HOME:-$HOME/Android/Sdk}
export PATH="$sdk/build-tools/${BUILD_TOOLS:-36.0.0}:$PATH"
android="$sdk/platforms/${ANDROID_PLATFORM:-android-37.0}/android.jar"
[[ -f "$android" ]] || { echo "Missing SDK platform: $android" >&2; exit 1; }
umask 077
out=$(mktemp -d)
trap 'rm -rf "$out"' EXIT
mkdir -p "$out/classes" "$out/dex" build/deps
api=build/deps/libxposed-101.0.1.jar
if [[ ! -f "$api" ]]; then
    curl -fsS --proto '=https' --retry 2 --max-time 90 \
        https://repo.maven.apache.org/maven2/io/github/libxposed/api/101.0.1/api-101.0.1.aar \
        -o "$out/api.aar"
    echo "31ef4bd9d8e783354c0706ec29e5bd421011e73d20dbb01e08e9cf2658ba6047  $out/api.aar" | sha256sum -c -
    unzip -p "$out/api.aar" classes.jar > "$out/api.jar"
    mv "$out/api.jar" "$api"
fi
echo "2421b40ad9a0015731a1399fd547c7132ad73491a6b6864ce9c9f3d1bbf0a120  $api" | sha256sum -c -
javac -encoding UTF-8 --release 8 -cp "$api:$android" -d "$out/classes" src/*.java
d8 --min-api 28 --lib "$android" --classpath "$api" --output "$out/dex" "$out"/classes/dev/hcy/quietpocket/*.class
aapt2 compile --dir res -o "$out/res.zip"
version=$(python3 - "$mode" "$out/AndroidManifest.xml" <<'PY'
import sys, xml.etree.ElementTree as E
ns = 'http://schemas.android.com/apk/res/android'
E.register_namespace('android', ns)
tree = E.parse('AndroidManifest.xml')
root = tree.getroot()
if sys.argv[1] == 'debug':
    root.set('package', 'dev.hcy.quietpocket.debug')
    root.find('application').set('{%s}label' % ns, 'Xperia Quiet Pocket (Debug)')
tree.write(sys.argv[2], encoding='utf-8')
print(root.attrib['{%s}versionName' % ns])
PY
)
[[ "$version" =~ ^[0-9]+(\.[0-9]+)+$ ]]
manifest=AndroidManifest.xml
if [[ "$mode" == debug ]]; then manifest="$out/AndroidManifest.xml"; fi
aapt2 link -I "$android" --manifest "$manifest" -o "$out/base.apk" "$out/res.zip"
(cd "$out/dex" && zip -q ../base.apk classes.dex)
zip -q "$out/base.apk" META-INF/xposed/{java_init.list,module.prop,scope.list}
zipalign -f 4 "$out/base.apk" "$out/aligned.apk"
base="build/XperiaQuietPocket-v$version"
case "$mode" in
    release) apk="$base.apk"; bash sign.sh "$out/aligned.apk" "$apk" ;;
    unsigned) apk="$base-unsigned.apk"; mv "$out/aligned.apk" "$apk" ;;
    debug)
        apk="$base-debug.apk"
        dir="${XDG_DATA_HOME:-$HOME/.local/share}/quietpocket-debug"
        mkdir -p "$dir"
        if [[ ! -e "$dir/debug.p12" ]]; then
            if [[ ! -e "$dir/debug.pass" ]]; then
                (set -C; python3 -c 'import secrets; print(secrets.token_hex(32))' > "$dir/debug.pass")
            fi
            keytool -genkeypair -alias debug -keystore "$dir/debug.p12" -storetype PKCS12 \
                -storepass:file "$dir/debug.pass" -keyalg RSA -keysize 2048 -validity 3650 -dname CN=QuietPocketDebug
        fi
        apksigner sign --ks "$dir/debug.p12" --ks-pass "file:$dir/debug.pass" --ks-key-alias debug \
            --v4-signing-enabled false --out "$out/debug.apk" "$out/aligned.apk"
        apksigner verify "$out/debug.apk"
        mv "$out/debug.apk" "$apk"
        ;;
esac
bash tests/scope.sh "$apk"
echo "Built $apk"
