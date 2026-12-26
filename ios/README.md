# LvUp Me for iOS (무료 Apple ID 사이드로딩 기준)

유료 Apple 개발자 계정($99/년)이나 개인 Mac 없이도, **GitHub 공개 저장소의 무료 `macos-15` 자동 빌드 워크플로우([.github/workflows/ios-build.yml](../.github/workflows/ios-build.yml))**로 무서명 `.ipa`를 생성하고 **무료 Apple ID**만으로 iPhone에 설치·사용할 수 있도록 설계된 순수 `Swift + SwiftUI` iOS 앱입니다.

---

## 1. 무료 Apple ID 사이드로딩 맞춤 설계 포인트

1. **유료 전용 권한(Entitlement) 0개**: 무료 Apple ID에서 서명 오류를 유발하는 유료 전용 권한(원격 Push `aps-environment`, iCloud/CloudKit 등)을 일절 사용하지 않고, 100% 무료 계정 호환 API(`Security` Keychain, 로컬 `UNUserNotificationCenter`, 로컬 파일 백업)만 사용합니다.
2. **무료 계정 App ID 슬롯 절약형 기본 IPA (`LvUpMe-iOS-FreeSideload.ipa`)**:
   - 무료 Apple ID는 주간 App ID 생성 개수(10개) 및 동시 설치 앱 수(3개) 제한이 있습니다.
   - 워크플로우가 기본 생성하는 **`LvUpMe-iOS-FreeSideload.ipa`**는 확장 타겟을 분리해 **App ID를 단 1개만** 사용하므로 Sideloadly / SideStore / AltStore에서 프로비저닝 충돌 없이 즉시 설치됩니다.
   - 주간 무료 App ID 여유가 있는 SideStore/AltStore 사용자를 위해 홈·잠금화면 `WidgetKit` 확장이 포함된 **`LvUpMe-iOS-WithWidget.ipa`**도 함께 빌드됩니다.
3. **7일 서명 만료 대비 실시간 자동 백업 (`UIFileSharingEnabled`)**:
   - 학습을 진행할 때마다 iPhone **`파일(Files)` 앱 → `나의 iPhone` → `LvUp Me` → `lvupme_auto_backup.json`**(및 PC iTunes 파일 공유)에 최신 백업이 자동 저장됩니다.
   - 7일 서명 기한이 지나 앱이 열리지 않더라도 기존 앱을 삭제하지 않고 재서명하면 데이터가 그대로 유지되며, 혹시 앱을 재설치하더라도 `파일` 앱의 `lvupme_auto_backup.json`으로 100% 복원할 수 있습니다.
4. **Android ↔ iOS 100% 양방향 JSON 백업 호환**:
   - Android `v1.7.x`에서 내보낸 `lvupme_backup.json`을 iPhone에서 그대로 복원하거나 반대로 옮길 수 있습니다.

---

## 2. IPA 다운로드 및 iPhone 무료 설치 방법 (Windows + Sideloadly / SideStore)

### Step 1. GitHub Actions에서 `.ipa` 다운로드
1. GitHub 저장소 상단 **[Actions 탭 → `iOS Build & Unsigned IPA`](https://github.com/ggumtakg/lvup-me/actions/workflows/ios-build.yml)**의 가장 최신 초록색(성공) 빌드를 클릭합니다.
2. 하단 **Artifacts**에서 `LvUpMe-iOS-FreeSideload-IPA` zip을 내려받아 압축을 풀고 **`LvUpMe-iOS-FreeSideload.ipa`**를 준비합니다. (버전 태그 릴리즈 시에는 **Releases** 페이지에서도 직접 다운로드 가능)

### Step 2. Windows에서 Sideloadly로 첫 설치
1. Windows PC에 Apple 공식 웹 설치판 **iTunes**와 **iCloud**, 그리고 **[Sideloadly](https://sideloadly.io/)**를 설치합니다.
2. iPhone을 USB로 연결하고 Sideloadly에 **`LvUpMe-iOS-FreeSideload.ipa`**와 본인 **무료 Apple ID**를 입력한 뒤 **Start**를 클릭합니다.
3. 첫 설치 후 iPhone에서:
   - **설정 → 일반 → VPN 및 기기 관리** → 본인 Apple ID 선택 → **신뢰**
   - **설정 → 개인정보 보호 및 보안 → 개발자 모드** 켜기 (최초 1회 재부팅)

### Step 3. 7일 서명 자동 연장 팁
- **방법 A (Sideloadly Wi-Fi 자동 갱신)**: Sideloadly의 `Auto Refresh`를 켜 두면 같은 Wi-Fi에 있을 때 PC가 백그라운드에서 7일 만료 전 자동으로 서명을 갱신합니다.
- **방법 B (SideStore 온디바이스 갱신)**: iPhone에 [SideStore](https://sidestore.io/)를 설치해 두면 PC 없이 iPhone 단독으로 7일 서명 연장 및 앱 내 **`⚡ SideStore로 바로 업데이트`** 원탭 업데이트가 가능합니다.
