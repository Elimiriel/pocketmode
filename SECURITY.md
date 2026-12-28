# Security and privacy

This module runs in SystemUI, the system server and Sony PocketMode2. It relies on private Android interfaces. A firmware change or a hook failure may affect the lock screen. Keep a working PIN and a way to disable LSPosed modules before testing.

The module evaluates proximity readings and fingerprint callback state in memory. It does not read fingerprint images or templates, store biometric records or send telemetry. Initialization messages and exceptions can appear in local logs. The operating system controls biometric matching and lockout. Quiet Pocket is an accidental-input aid, not an authentication boundary.

## Reporting

Use the repository's private vulnerability reporting feature if enabled. Otherwise request a private contact channel without posting sensitive details. Include the module version, phone model, firmware, LSPosed version and minimal reproduction steps. Remove device identifiers, account names, tokens and unrelated log lines. Never attach private signing material.

## 한국어

이 모듈은 시스템 프로세스에서 실행되며 펌웨어 변경 시 잠금화면에 영향을 줄 수 있습니다. 지문 이미지와 템플릿을 읽지 않으며 근접 값과 콜백 상태를 메모리에서 처리합니다. 인증과 잠금 제한은 운영체제가 관리합니다.

보안 문제는 저장소의 비공개 신고 기능을 우선 사용하세요. 기능이 없으면 공개 이슈에 민감한 내용을 적지 말고 비공개 연락 방법만 요청하세요. 기기 식별자와 계정, 토큰, 개인 키는 공유하지 마세요.
