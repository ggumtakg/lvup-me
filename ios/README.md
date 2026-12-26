# LvUp Me for iOS (무료 Apple ID 사이드로딩 & SideStore 가이드)

유료 Apple 개발자 계정($99/년)이나 개인 Mac 없이도, **GitHub 공개 저장소의 무료 `macos-15` 자동 빌드 워크플로우([.github/workflows/ios-build.yml](../.github/workflows/ios-build.yml))**로 무서명 `.ipa`를 생성하고 **무료 Apple ID**만으로 iPhone에 설치·사용할 수 있도록 설계된 순수 `Swift + SwiftUI` iOS 앱입니다.

- **지원 OS**: iOS 17.0 이상 (iPhone / iPad)
- **외부 의존성**: 0개 (100% Apple 순수 네이티브 프레임워크: `SwiftUI`, `WidgetKit`, `AppIntents`, `AVFoundation`, `Security`, `UserNotifications`)
- **백업 호환**: Android `v1.7.x` `lvupme_backup.json`과 100% 양방향 호환

---

## 1. 다운로드 파일 선택 (`GitHub Releases` 또는 `Actions`)

**[GitHub Releases 최신 페이지](https://github.com/ggumtakg/lvup-me/releases/latest)** 하단 **Assets**에서 바로 내려받을 수 있습니다:

| 파일명 | App ID 소모 | 추천 대상 및 특징 |
| --- | --- | --- |
| **`LvUpMe-iOS-FreeSideload.ipa` (권장)** | **1개** | 무료 Apple ID 사이드로딩 표준판 (확장 서명 충돌 없음, `파일` 앱 자동 백업 지원) |
| `LvUpMe-iOS-WithWidget.ipa` | 2개 | 홈·잠금화면 `WidgetKit` 위젯 포함판 (SideStore에서 무료 App ID 여유가 있을 때 선택) |

---

## 2. 방법 B: SideStore로 설치 & PC 없이 아이폰 단독 7일 갱신하기 (추천)

**SideStore**를 처음 1번만 Windows PC로 세팅해 두면, 그 뒤로는 **PC를 전혀 켜지 않고 아이폰 단독(Wi-Fi)** 으로 새 `.ipa` 설치, 버전 업데이트, 7일 서명 연장을 모두 처리할 수 있습니다.

### ① 최초 1회 준비 (Windows PC + iPhone 케이블 연결)
1. **iPhone App Store**에서 무료 공식 터널 앱인 **[StosVPN](https://apps.apple.com/app/stosvpn/id6744003051)** 을 미리 설치합니다. *(과거의 복잡한 WireGuard 설정 파일을 완전히 대체한 SideStore 공식 앱입니다.)*
2. **Windows PC**에 Apple 공식 **iTunes**를 설치한 뒤, SideStore 공식 설치 도구인 **`iloader`** 를 **[SideStore 공식 가이드(sidestore.io)](https://sidestore.io/)** 에서 내려받아 실행합니다.
3. iPhone을 USB 케이블로 PC에 연결하고 아이폰 화면에 뜨는 **`이 컴퓨터를 신뢰`** 를 누른 뒤 비밀번호를 입력합니다.
4. PC의 **`iloader`** 에서:
   - 본인 **무료 Apple ID**(이메일/비밀번호 및 2단계 인증코드)로 로그인하고 연결된 iPhone을 선택합니다.
   - **`Install SideStore (Stable)`** 를 실행하면 SideStore 앱 설치와 기기 페어링 파일 세팅이 함께 진행됩니다.
5. iPhone에서 최초 권한을 허용합니다:
   - **설정 → 일반 → VPN 및 기기 관리** → 개발자 앱 아래 본인 Apple ID 선택 → **`신뢰`**
   - **설정 → 개인정보 보호 및 보안** → 하단 **`개발자 모드`** 켜기 → 기기 재부팅 후 팝업에서 **`켜기`** 선택

### ② 아이폰에서 SideStore 초기 로그인 및 LvUp Me 설치 (이후 PC 불필요!)
1. iPhone이 **Wi-Fi**에 연결된 상태에서, 앱스토어에서 받은 **`StosVPN` 앱을 열고 `Connect`(연결)** 를 켭니다.
2. 홈 화면의 **`SideStore` 앱**을 실행하고 **Settings 탭 → Sign In**에서 아까 사용한 **동일한 무료 Apple ID**로 로그인합니다.
3. 먼저 `SideStore` 하단 **`My Apps` 탭**에서 SideStore 옆의 **`7 DAYS`(갱신 버튼)** 를 한 번 눌러 SideStore 자체 서명이 정상 갱신되는지 확인합니다.
4. 이제 iPhone **Safari**로 **[LvUp Me 최신 릴리즈 페이지](https://github.com/ggumtakg/lvup-me/releases/latest)** 에 접속해 **`LvUpMe-iOS-FreeSideload.ipa`** 를 다운로드합니다.
5. `SideStore` → **`My Apps` 탭 좌측 상단 `+` 버튼**을 누르고 다운로드한 **`LvUpMe-iOS-FreeSideload.ipa`** 를 선택합니다. *(위젯 포함판인 `WithWidget.ipa`를 설치해 위젯을 쓰실 경우 확장 유지 팝업에서 `Keep Extensions`를 선택하세요.)*
6. 약 10~20초 뒤 홈 화면에 **`LvUp Me`** 가 설치됩니다!

### ③ 7일 서명 연장 방법 & 완전자동 갱신 꿀팁
- **수동 3초 갱신**: 7일이 지나기 전에 아무 때나(Wi-Fi 연결 상태) **`StosVPN` 켜기 → `SideStore` 열기 → `My Apps`에서 `Refresh All` 탭**만 누르면 PC 없이 즉시 **`7 DAYS`** 로 초기화됩니다.
- **iOS `단축어(Shortcuts)`로 완전 자동화**:
  1. 아이폰 기본 **`단축어`** 앱 → 하단 **`자동화`** → `+` → **`특정 시간`**(예: 매일 새벽 4시 또는 충전기 연결 시) → **`즉시 실행`** 선택
  2. 작업으로 **`StosVPN` 연결(Start/Connect)** → `대기 3초` → **`SideStore`의 `Refresh All Apps`** 를 순서대로 넣어 두면 **7일 기한을 신경 쓸 필요조차 없이 매일 자동으로 연장**됩니다!

---

## 3. 방법 A: Sideloadly로 설치하기 (PC 중심 간편 방식)

1. Windows PC에 웹 설치판 **iTunes + iCloud** 및 **[Sideloadly](https://sideloadly.io/)** 를 설치합니다.
2. iPhone을 USB로 연결하고 `LvUpMe-iOS-FreeSideload.ipa`와 무료 Apple ID를 입력한 뒤 **Start**를 클릭합니다.
3. Sideloadly의 `Auto Refresh`를 켜 두면 같은 Wi-Fi에 있을 때 PC가 자동으로 7일 기한을 갱신합니다.

---

## 4. iPhone 잠금화면·위젯·단축어 틈새 학습 활용법

1. **잠금화면 학습 카드 알림 (`FreeSideload` / `WithWidget` 공통)**:
   - 앱 내 **설정 → 홈·잠금화면 위젯 & 카드 알림**에서 알림 권한을 허용하고 주기를 설정하면(방해금지 시간 제외), 잠금화면에 핵심 요약·예문 카드가 표시되며 탭하면 해당 개념 문제로 즉시 이동합니다.
2. **홈 화면 & 잠금화면 위젯 (`WithWidget.ipa` 설치 시)**:
   - 아이폰 잠금화면 또는 홈 화면 빈 곳을 길게 눌러 **`위젯 추가 → LvUp Me`** 를 선택하면 시계 아래 잠금화면 위젯과 홈 화면 위젯(`다음 ↻` 버튼으로 카드 즉시 넘기기 지원)을 사용할 수 있습니다.
3. **단축어 자동 실행 루틴**:
   - 아이폰 **`단축어` 앱 → 자동화**에서 자주 여는 SNS/유튜브 앱을 열 때 또는 아침 알람 해제 시 **`앱 열기 → LvUp Me`** 를 지정하면 자연스러운 매일 학습 습관을 만들 수 있습니다.

---

## 5. 새 버전 업데이트 & 데이터 안전 보호

- **앱 업데이트 방법**: 새 버전이 나오면 앱 내 업데이트 알림창에서 **`⚡ SideStore로 바로 업데이트`** 를 누르거나(StosVPN 연결 상태), 새 `.ipa`를 받아 **기존 앱을 삭제하지 않은 채** SideStore / Sideloadly로 그대로 설치하면 모든 학습 기록과 Keychain API 키가 100% 유지됩니다.
- **7일 만료 시에도 앱 삭제 금지**: 혹시 7일이 지나 앱이 열리지 않더라도 앱을 삭제하지 말고 재서명하면 데이터가 그대로 복구됩니다.
- **파일 앱 실시간 자동 백업**: 학습할 때마다 iPhone **`파일(Files)` 앱 → `나의 iPhone` → `LvUp Me` → `lvupme_auto_backup.json`** 에 최신 백업이 자동 저장되어 언제든 복원 가능합니다.
- **Android ↔ iOS 백업 이동**: 앱 내 **설정 → 데이터 백업 & 복원**에서 Android `v1.7.x`의 `lvupme_backup.json`을 그대로 불러오거나 내보낼 수 있습니다.

---

## 6. 로컬 macOS에서 직접 빌드 및 테스트 (선택)

```bash
cd ios
brew install xcodegen
xcodegen generate
open LvUpMe.xcodeproj
```
