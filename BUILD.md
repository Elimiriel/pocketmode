# Build Quiet Pocket 3.2

## 개발용 빌드 / Development

Linux or a compatible Bash environment needs a JDK supporting `javac --release 8` (JDK 17 or later recommended), Python 3, curl, zip, unzip, sha256sum and the Android SDK. No Gradle wrapper is required.

기본 SDK 경로는 `$HOME/Android/Sdk`입니다. 설치된 플랫폼 이름이 다르면 실제 폴더 이름을 사용하세요. 아래 명령은 프로젝트 루트에서 실행합니다.

```bash
export ANDROID_HOME="${ANDROID_HOME:-$HOME/Android/Sdk}"
export ANDROID_PLATFORM=android-37.0
export BUILD_TOOLS=36.0.0
bash tests/probe.sh
bash build.sh debug
bash tests/scope.sh build/XperiaQuietPocket-v3.2-debug.apk
```

The first build fetches `io.github.libxposed:api:101.0.1` from Maven Central. The script checks the AAR and classes.jar SHA-256 before compilation. Later builds validate and reuse the JAR under `build/deps/`. If verification fails, inspect the source of the mismatch before replacing the cache.

| Command | Output under build/ | Identity |
| --- | --- | --- |
| `bash build.sh` | XperiaQuietPocket-v3.2-debug.apk | dev.hcy.quietpocket.debug |
| `bash build.sh unsigned` | XperiaQuietPocket-v3.2-unsigned.apk | dev.hcy.quietpocket, unsigned |
| `bash build.sh release` | XperiaQuietPocket-v3.2.apk | dev.hcy.quietpocket, maintainer signature |

Debug signing material is generated under `${XDG_DATA_HOME:-$HOME/.local/share}/quietpocket-debug/`. It is only for local development. Keep the directory to install debug updates. The debug and release modules target the same system processes. Disable one before enabling the other.

개발용 APK는 정식 서명 키가 없어도 생성됩니다. unsigned 빌드는 직접 설치할 수 없습니다. 센서 모의 테스트는 실제 단말의 인증, 전력 소비, 후크 호환성을 검증하지 않습니다.

## Maintainer release

1. Update versionCode and versionName in AndroidManifest.xml for a new app version. Update the changelog and documentation.
2. Use `bash build.sh release`. The default signing key is `~/.local/share/quietpocket/release.p12` with alias `pocket`. The default workflow reads its password from the desktop Secret Service using secret-tool. To sign interactively with the same key, set `QP_KEY` to its absolute path. The signing step verifies the release certificate. Keep both the keystore and its recovery password outside the repository.
3. Test an upgrade and a fresh install on a compatible test phone. Verify exposed and covered AOD taps, screen-off taps, fingerprint recovery and the physical power button. Check the module-disabled baseline.
4. Run `bash release.sh` or `bash release.sh /absolute/path/to/already-signed.apk`. Use the existing signed APK to preserve the exact bytes of a previous release. The command checks the package, version, scope, signature and alignment. An existing release directory is never overwritten.
5. Inspect `release/3.2/`. Attach the release ZIP or APK and checksum list to the corresponding GitHub Release. Keep binary assets out of Git. This script does not publish anything.

정식 배포 전에는 개발용 모듈을 끄고 기존 앱 업데이트와 신규 설치를 모두 확인합니다. 원본 APK를 다시 빌드하면 ZIP 메타데이터 등의 차이로 전체 파일 해시가 달라질 수 있습니다.
