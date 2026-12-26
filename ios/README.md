# LvUp Me for iOS (SwiftUI + WidgetKit)

Windows PC 환경에서도 Mac 없이 **GitHub 공개 저장소의 무료 `macos-15` GitHub Actions 러너**를 통해 자동 테스트·빌드·IPA 패키징이 이루어지는 순수 네이티브 **Swift + SwiftUI** iOS 버전입니다.

---

## 1. 주요 특징 및 Android 버전과의 호환성

- **순수 Apple 네이티브 프레임워크 (외부 서드파티 의존성 0개)**: `SwiftUI`, `WidgetKit`, `AppIntents`, `AVFoundation`(`AVSpeechSynthesizer` & `AVAudioPlayer`), `Security`(iOS Keychain), `UserNotifications`만 사용하여 빠르고 가볍게 동작합니다.
- **Android v1.7.x ↔ iOS 100% JSON 백업 호환**:
  - Android 앱의 **설정 → 데이터 백업/복원**에서 내보낸 `lvupme_backup.json`을 iPhone에서 그대로 복원하거나, 반대로 iPhone의 학습 기록을 Android로 옮길 수 있습니다.
- **핵심 학습 기능 패리티**:
  - Gamified Peaks 테마 (**Aurora Peaks 다크 모드** / **Sunny Peaks 라이트 모드**) 및 3D 택타일 버튼
  - iOS **Keychain 암호화** 기반 Gemini API 키 보관
  - AI 온보딩 대화 · 6문항 수준 진단 · **AI 대화형 남은 커리큘럼 재설계(최대 단원 수 유연 확장)** · **다음 단계 커리큘럼 무한 레벨업 확장**
  - **5:1 현재 진도 : 과거 복습**, **70:30 객관식 : 3단어 이하 단답형 주관식**, SM-2 간격 반복 및 비동기 AI 약점 보강 카드 생성
  - **다음 1~5단원 미리생성(Prefetch) 슬라이더** (최대 단원 수 초과 방지 적용)
  - **개별 단어 탭 TTS 발음** (`TappableTtsText` — 지문·이론·예문·오답노트의 개별 단어를 탭하면 해당 단어만 발음하며 재생 중 **하늘색 + 볼드 + 밑줄** 실시간 하이라이트)
  - 10종 커스텀 WAV 축하/피드백 효과음 (배경 음악을 끊지 않으며 iPhone 무음 스위치 존중)
  - **iOS 17+ 홈 화면 & 잠금화면 위젯 (`WidgetKit`)**: 시계 아래 잠금화면 위젯(`accessoryRectangular`, `accessoryInline`)과 홈 화면 위젯(`systemSmall`, `systemMedium`, 위젯 내 **`다음 ↻`** 인터랙티브 버튼 지원)

---

## 2. Mac 없이 iPhone에 무료 설치하는 방법 (Windows + Sideloadly / SideStore)

GitHub Actions가 매 빌드마다 **2가지 종류의 무서명 IPA**를 아티팩트(또는 GitHub Release)로 생성합니다:

| 파일명 | 구성 | 추천 대상 |
| --- | --- | --- |
| `LvUpMe-iOS-unsigned.ipa` | 본체 앱 + 홈·잠금화면 `WidgetKit` 확장 포함 | 무료 Apple ID의 주간 App ID 여유 슬롯이 2개 이상이거나 유료 개발자 계정 사용자 |
| `LvUpMe-iOS-sideload-1slot.ipa` | 본체 앱 단독 (App ID **1개만** 사용) | 무료 Apple ID의 3개 App ID 제한이 빠듯한 사용자 |

### Windows에서 Sideloadly로 설치하기
1. GitHub 저장소의 **Actions → `iOS Build & Unsigned IPA`** 최신 성공 실행(또는 **Releases**)에서 원하는 `.ipa` 파일을 다운로드합니다.
2. Windows PC에 Apple 공식 **iTunes**(Microsoft Store 버전이 아닌 웹 설치판)와 **iCloud**, 그리고 **[Sideloadly](https://sideloadly.io/)**를 설치합니다.
3. iPhone을 USB로 연결하고 Sideloadly에 `.ipa` 파일과 본인 **Apple ID**(무료 계정 가능)를 입력한 뒤 **Start**를 누릅니다.
4. 첫 설치 시 iPhone에서:
   - **설정 → 일반 → VPN 및 기기 관리** → 본인 Apple ID 선택 → **신뢰**
   - (iOS 16 이상 첫 사이드로딩 시) **설정 → 개인정보 보호 및 보안 → 개발자 모드** 켜기 후 재부팅
5. 무료 Apple ID는 7일마다 서명이 만료되므로 Sideloadly의 **Wi-Fi 자동 갱신 데몬** 또는 **[SideStore](https://sidestore.io/)**를 함께 설정해 두면 학습 데이터 손실 없이 자동 연장됩니다.

---

## 3. 로컬 Mac에서 Xcode로 직접 열기 (선택)

```bash
cd ios
brew install xcodegen
xcodegen generate
open LvUpMe.xcodeproj
```
