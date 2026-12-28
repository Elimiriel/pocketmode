#!/bin/bash
set -eu
cd "$(dirname "$0")/.."
python3 -I - "$@" <<'PY'
from zipfile import ZipFile
import sys
with ZipFile(sys.argv[1] if len(sys.argv) > 1 else 'build/XperiaQuietPocket-v3.1-debug.apk') as z:
    assert 'assets/xposed_init' not in z.namelist()
    def read(name):
        return z.read('META-INF/xposed/' + name).decode().splitlines()
    assert read('scope.list') == ['system','com.android.systemui','com.sonymobile.pocketmode2']
    assert read('java_init.list') == ['dev.hcy.quietpocket.Hook']
    assert read('module.prop') == ['minApiVersion=101','targetApiVersion=101','staticScope=true']
    assert b'de/robv/android/xposed' not in z.read('classes.dex')
    print('PASS static scope, modern entry point and API')
PY
