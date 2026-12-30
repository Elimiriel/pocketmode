# QuietPocket 코드 읽기

[빌드 안내](../BUILD.md)를 따라 개발용 APK를 만듦.

## 모듈이 시작되는 지점

1. [java_init.list](../META-INF/xposed/java_init.list)는 LSPosed가 로드할 클래스를 지정, 앱의 실행 화면은 없다.
2. [module.prop](../META-INF/xposed/module.prop)은 API 101과 정적 범위를 선언한다. [scope.list](../META-INF/xposed/scope.list)의 system은 시스템 서버.
3. [Hook.java](../src/Hook.java)의 onSystemServerStarting과 onPackageReady로, 시스템 서버와 SystemUI는 서로 다른 메모리 공간을 사용하는 구조이므로 프로세스별 후크를 설치한다.
4. [PocketGate.java](../src/PocketGate.java)는 대상 객체 초기화가 끝난 뒤 설정과 화면 상태 변경을 감시한다. 이 단계에서는 모듈이 근접 센서를 상시 작동하지 않는다.

## AOD 더블터치 한 번 따라가기

PulsingGestureListener의 onDoubleTapEvent 후크가 먼저 실행된다. 포켓 설정이 꺼져 있거나 화면이 이미 대화형 상태라면 chain.proceed()로 기존 동작을 이어 간다. 검사 대상이면 처리됐다는 값을 반환하고 defer에 실제 동작을 맡긴다.

[Probe.java](../src/Probe.java)는 작업 스레드에서 근접 센서 이벤트를 요청한다. 값이 5와 센서 최대 범위 중 작은 쪽 이상이면 멀리로 본다. 가까움, 등록 실패 또는 시간 초과이면 깨우기를 진행하지 않는다. 첫 판정 후 측정용 CPU 웨이크락을 해제한다. 가까움이면 센서 구독을 유지해 열림 이벤트만 기다린다. 같은 입력을 다시 실행하지 않는다. 첫 판정이 멀리이거나 측정에 실패하면 구독을 해제한다. 멀리 판정을 받은 경우에도 메인 스레드에서 화면 상태, 설정 변경 세대 번호, 경과 시간을 다시 확인한다. 측정 도중 전원 버튼으로 화면이 켜졌다면 오래된 더블터치는 버린다. 유효한 요청만 원래 메서드로 전달한다.

## 지문 별도 처리

지문 수집 알림에서 측정을 시작하고 결과 콜백에서 최대 120ms 동안 멀리 판정을 확인한다. 시스템 서버에서 터치패널 키로 가려짐을 확인한 경우에는 SystemUI에 패키지 지정 알림을 보낸다. 수신 시 STATUS_BAR_SERVICE 권한을 요구하고 SystemUI가 자체 측정으로 상태를 확인한다. 두 프로세스에서 같은 근접 센서를 구독할 수 있다.

가려진 동안에는 shouldListenForFingerprint에서 false를 반환한다. 주기적으로 재시도하지 않는다. 센서가 열리면 등록을 해제하고 순정 조건을 재평가한다. 화면이나 설정이 바뀌면 대기 중인 측정을 취소하고 이전 콜백을 무효화한다. 지문 결과를 보관하거나 재사용하지 않는다.

## 검증파일

- [probe.sh](../tests/probe.sh): 센서 값, 무응답, 등록 실패, 지연 응답과 정리 등 실제 내부동작 관련
- [scope.sh](../tests/scope.sh): APK에 들어간 정적 범위와 진입점, API 설정을 검사
- [release.sh](../release.sh): 서명 인증서와 앱 ID 및 버전을 확인한 뒤 공개 파일만 묶음
