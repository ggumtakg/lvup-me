# LvUp Me for iOS (무료 Apple ID 사이드로딩 & SideStore 가이드)

유료 Apple 개발자 계정($99/년)이나 개인 Mac 없이도, **GitHub 공개 저장소의 무료 `macos-15` 자동 빌드 워크플로우([.github/workflows/ios-build.yml](../.github/workflows/ios-build.yml))**로 무서명 `.ipa`를 생성하고 **무료 Apple ID**만으로 iPhone에 설치·사용할 수 있도록 설계된 순수 `Swift + SwiftUI` iOS 앱입니다.

---

## 1. 다운로드 파일 선택 (`GitHub Releases` 또는 `Actions`)

**[GitHub Releases 최신 페이지](https://github.com/ggumtakg/lvup-me/releases/latest)** 하단 **Assets**에서 바로 내려받을 수 있습니다:

| 파일명 | App ID 소모 | 추천 대상 및 특징 |
| --- | --- | --- |
| **`LvUpMe-iOS-FreeSideload.ipa` (권장)** | **1개** | 무료 Apple ID 사이드로딩 표준판 (확장 서명 충돌 없음, `파일` 앱 자동 백업 지원) |
| `LvUpMe-iOS-WithWidget.ipa` | 2개 | 홈·잠금화면 `WidgetKit` 위젯 포함판 (SideStore에서 무료 App ID 여유가 있을 때 선택) |

---

## 2. 방법 B: SideStore로 설치 & PC 없이 아이폰 단독 7일 갱신하기 (추천)

**SideStore**를 처음 1번만 Windows PC로 세팅해 두면, 그 뒤로는 **PC를 전혀 켜지 않고 아이폰 단독(Wi-Fi)** 으로 새 `.ipa` 설치와 7일 서명 연장을 모두 처리할 수 있습니다.

### ① 최초 1회 준비 (Windows PC + iPhone 케이블 연결)
1. **iPhone App Store**에서 무료 공식 터널 앱인 **[StosVPN](https://apps.apple.com/app/stosvpn/id6744003051)** 을 미리 설치합니다. *(과거의 복잡한 WireGuard 설정 파일을 완전히 대체한 공식 앱입니다.)*
2. **Windows PC**에 Apple 공식 **iTunes**를 설치한 뒤, SideStore 공식 설치 도구인 **`iloader`** 를 **[SideStore 공식 가이드(sidestore.io)](https://sidestore.io/)** 에서 내려받아 실행합니다.
3. iPhone을 USB 케이블로 PC에 연결하고 아이폰 화면에 뜨는 **`이 컴퓨터를 신뢰`** 를 누른 뒤 비밀번호를 입력합니다.
4. PC의 **`iloader`** 에서:
   - 본인 **무료 Apple ID**(이메일/비밀번호 및 2단계 인증코드)로 로그인하고 연결된 iPhone을 선택합니다.
   - **`Install SideStore (Stable)`** 를 실행하면 SideStore 앱 설치와 기기 페어링 파일 세팅이 함께 진행됩니다.
5. iPhone에서 최초 권한을 허용합니다:
   - **설정 → 일반 → VPN 및 기기 관리** → 개발자 앱 아래 본인 Apple ID 선택 → **`신뢰`**
   - **설정 → 개인정보 보호 및 보안** → 하단 **`개발자 모드`** 켜기 → 기기 재부팅 후 팝업에서 **`켜기`** 선택

### ② 아이폰에서 SideStore 초기 로그인 및 LvUp Me 설치 (이후 PC 불필요!)
1. iPhone이 **Wi-Fi**에 연결된 상태에서, 방금 앱스토어에서 받은 **`StosVPN` 앱을 열고 `Connect`(연결)** 를 켭니다.
2. 홈 화면에 설치된 **`SideStore` 앱**을 실행하고 **Settings 탭 → Sign In**에서 아까 사용한 **동일한 무료 Apple ID**로 로그인합니다.
3. 먼저 `SideStore` 하단 **`My Apps` 탭**에서 SideStore 옆의 **`7 DAYS`(갱신 버튼)** 를 한 번 눌러 SideStore 자체 서명이 정상 갱신되는지 확인합니다.
4. 이제 iPhone **Safari**로 **[LvUp Me 최신 릴리즈 페이지](https://github.com/ggumtakg/lvup-me/releases/latest)** 에 접속해 **`LvUpMe-iOS-FreeSideload.ipa`** 를 다운로드합니다.
5. `SideStore` → **`My Apps` 탭 좌측 상단 `+` 버튼**을 누르고 다운로드한 **`LvUpMe-iOS-FreeSideload.ipa`** 를 선택합니다.
   - *"Remove App Extensions"* 또는 *"Keep Extensions"* 팝업이 뜨면 어떤 것을 골라도 되지만(FreeSideload 버전은 이미 1슬롯 최적화됨), `WithWidget` 버전을 깔고 위젯까지 쓰려면 *Keep Extensions*를 선택합니다.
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

## 4. 데이터 안전 보호 & Android 백업 이동

- **7일 만료 시 절대 기존 앱을 삭제하지 마세요**: 혹시 깜빡하고 7일이 지나 앱이 열리지 않더라도 앱을 지우지 말고 SideStore나 Sideloadly로 다시 서명(재설치 덮어쓰기)하면 모든 데이터가 그대로 살아납니다.
- **파일 앱 실시간 자동 백업**: 학습할 때마다 iPhone **`파일(Files)` 앱 → `나의 iPhone` → `LvUp Me` → `lvupme_auto_backup.json`** 에 최신 백업이 자동 저장됩니다.
- **Android ↔ iOS 이동**: 앱 내 **설정 → 데이터 백업 & 복원**에서 Android `v1.7.x`의 `lvupme_backup.json`을 그대로 불러오거나 내보낼 수 있습니다.
