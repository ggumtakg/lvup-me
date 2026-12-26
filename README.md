# LvUp Me

AI 맞춤형 커리큘럼과 저용량·고반복 마이크로 학습을 결합한 **개인용 Android & iOS 모바일 학습 앱**입니다.  
Gemini API를 활용해 원하는 과목의 레벨 테스트·커리큘럼·퀴즈를 생성하고, 홈 위젯과 잠금화면 카드·알림까지 연동해 일상 속 짧은 틈새 시간에 반복 학습할 수 있도록 설계했습니다.

> **📱 iOS 무료 사이드로딩 지원 (`ios/`)**: 유료 Apple 개발자 계정이나 개인 Mac 없이도 GitHub Actions 무료 `macos-15` 러너에서 자동 빌드된 `.ipa`를 **무료 Apple ID(SideStore / Sideloadly)**로 iPhone에 설치할 수 있습니다. 자세한 설치 및 7일 자동 서명 연장 방법은 **[ios/README.md](ios/README.md)**를 참고하세요.

---

## 스크린샷

<p align="center">
  <table>
    <tr>
      <th align="center">다크 모드 (Aurora Peaks)</th>
      <th align="center">라이트 모드 (Sunny Peaks)</th>
    </tr>
    <tr>
      <td align="center">
        <img src="docs/screenshots/home_dark.png" alt="LvUp Me 다크 모드 홈 화면" width="300" />
      </td>
      <td align="center">
        <img src="docs/screenshots/home_light.png" alt="LvUp Me 라이트 모드 홈 화면" width="300" />
      </td>
    </tr>
  </table>
</p>

---

## 주요 기능

- **AI 온보딩 · 레벨 테스트 · 대화형 커리큘럼 재구성**
  - AI 튜터와 짧은 대화를 나누며 학습 과목·세부 주제를 정하고, 6문항 수준 진단을 거쳐 수준별 다단원 커리큘럼과 첫 단원 학습 카드를 자동 생성합니다.
  - 학습 도중 언제든 **AI와 커리큘럼 수정·재생성** 대화창을 열어, 이미 완료한 단원과 학습 기록은 100% 보존한 채 **남은 미완료 단원들의 주제·난이도를 재설계하거나 전체 최대 단원 수를 유연하게 확장·압축**할 수 있습니다.
- **고반복 퀴즈 루프 (5:1 복습 / 7:3 문항 비율 / AI 재채점)**
  - 현재 단원 학습과 과거 단원 복습을 기본 **5:1 비율**로 섞어 장기 기억을 유지합니다(설정에서 조정 가능).
  - 과거 복습 문제는 **오답률 × 경과 시간(장기 하한 보정) × SRS 연체 가중치**로 우선 출제되어 다단계 확장 후에도 초기 단원 연체 카드가 소외되지 않습니다.
  - **객관식(7) : 3단어 이내 단답형(3)** 비율로 가볍고 빠르게 풀 수 있으며(처음 보는 카드는 항상 객관식부터 시작), 소수점·프로그래밍 기호를 보존하는 정밀 로컬 채점과 오답 시 원탭 **AI 의미상 정답 재채점**, 반복 오답 시 **백그라운드 비동기 AI 약점 보강 카드 생성**을 지원합니다.
- **학습 전 단원 핵심 이론 공부**
  - 퀴즈를 풀기 전 홈 카드(`이론`), 단원 목록 시트, 또는 학습 화면(미열람 단원 안내 배너·`단원 이론` 버튼)에서 해당 단원의 핵심 요약·상세 설명·실전 예시·TTS 발음을 한눈에 훑어볼 수 있습니다(단원별 이론 열람 여부는 백업 포함 영구 저장).
- **단원 체크포인트 · 오답 노트 · AI 모의시험 & 심화 응용문제**
  - 단원 핵심 카드 숙달 100% 달성 시 **단원 체크포인트 시험**(취약 카드 우선·보기 셔플·SRS 및 일일 학습량 즉시 반영)을 통해 다음 단원을 해금하며, 완료한 과거 단원도 진도 변경 없이 1회독 집중 복습하거나 재응시할 수 있습니다.
  - 시험 단답형 경계 오답은 점수 확정 전 **병렬 AI 의미 재채점**을 자동 거치며, 종료 후 **틀린 문제 확인하기(오답 노트)**로 내 답·정답·해설·단어 발음을 바로 복습할 수 있습니다.
  - 해금된 전 범위를 균형 출제하는 **AI 종합 모의시험(10문항)**과 함정·예외·복합 상황을 검증하는 **AI 심화 응용문제 풀이(8문항)**를 제공합니다.
- **다음 단계 커리큘럼 무한 확장 (레벨업)**
  - 현재 단계의 모든 단원을 마스터하면 전 단원 균형 복습 모드와 함께 기존 이력·취약점을 반영한 **상위 레벨의 새 심화 커리큘럼(5~6개 단원)**을 무한히 이어서 확장할 수 있습니다.
- **개별 단어 탭 TTS 발음 · 10종 성취 효과음 · 통계 대시보드**
  - 예문·개념 설명뿐 아니라 **문제 지문 속 개별 단어를 탭하면 조사와 분리된 해당 단어만 TTS로 발음**되며, 재생되는 동안 해당 단어가 **하늘색 + 볼드 + 밑줄**로 실시간 강조됩니다. 객관식 선지별 전용 스피커 버튼과 한·영/한·일 문맥 자동 음성 분기도 지원합니다.
  - 정답, 3+ 콤보, 오답, **취약 개념 극복**, **일일 퀘스트 달성**, 단원 완료, 시험 합격, **시험 100점 퍼펙트 클리어**, 답안 탭 등 핵심 순간마다 저지연 효과음(Android `SoundPool` / iOS `AVAudioPlayer`, 배경 음악 재생 방해 없음)과 축하 배너가 제공됩니다.
  - 통계 탭에서 **오늘 학습량 · 연속 학습일 · 최근 정답률**, 취약 개념 집중 복습 바로가기, 전체 시험 이력 및 오답 노트를 확인할 수 있습니다.
- **홈 위젯 & 잠금화면 틈새 학습 (플랫폼별 최적화)**
  - **Android**: 대표 과목을 지정해 **홈 화면 Glance 위젯**, **잠금화면 알림 카드**, **전용 잠금화면 학습 화면**(화면 켜짐 시 자동 순환 카드 + 미니 퀴즈)에서 즉시 복습할 수 있습니다.
  - **iOS**: **주기적 잠금화면·알림센터 학습 카드 알림**(방해금지 시간 지원, 탭 시 해당 카드로 즉시 딥링크), **iOS 17+ 홈·잠금화면 `WidgetKit` 위젯**(위젯 내 `다음 ↻` 인터랙티브 버튼 지원), iOS `단축어` 자동화 연동을 지원합니다.
- **로컬 우선 보안 · 선행 미리생성(1~5단원) · 크로스플랫폼 백업 · 업데이트 알림**
  - 사용자의 Gemini API 키는 백업 파일에 절대 포함되지 않으며, 기기 보안 영역(**Android Keystore AES-256-GCM** / **iOS Keychain**)에만 암호화 저장됩니다.
  - **다음 1~5단원 미리생성(Prefetch) 슬라이더**(과목 최대 단원 수 초과 방지), 발음 속도 조절, 다크/라이트/시스템 테마, 스마트폰 설정 앱 스타일의 **카테고리형 설정창**을 제공합니다.
  - **Android ↔ iOS 100% 양방향 호환 JSON 백업/복원(`lvupme_backup.json`)**을 지원하며, iOS에서는 무료 사이드로딩 7일 서명 만료에 대비해 iPhone `파일` 앱(`lvupme_auto_backup.json`) 실시간 자동 미러링 백업이 함께 동작합니다.
  - 앱 실행 시 또는 설정에서 GitHub 공식 릴리즈 최신 버전을 확인해 브라우저 다운로드(iOS는 SideStore/AltStore 원탭 업데이트 포함)를 실행할 수 있습니다.

---

## 기술 스택

| 영역 | Android (`app/`) | iOS (`ios/`) |
| --- | --- | --- |
| Language & UI | Kotlin, Jetpack Compose, Material 3 | Swift 5.10, SwiftUI (iOS 17+, 외부 의존성 0개) |
| Database & Storage | Room (SQLite), DataStore, Android Keystore (`AES-256-GCM`) | Atomic JSON Store, `UIFileSharing` 자동 백업, iOS Keychain |
| Background & Widget | WorkManager, Jetpack Glance, Foreground Service, BootReceiver | `WidgetKit` (홈 & 잠금화면 위젯), `AppIntents`, `UserNotifications` |
| AI & Network | Gemini REST API (`v1beta`), GitHub Releases API, OkHttp | Gemini REST API (`v1beta`), GitHub Releases API, `URLSession` |
| Audio & Speech | Android `SoundPool` (10종 WAV), `TextToSpeech` | `AVAudioPlayer` (10종 WAV), `AVSpeechSynthesizer` + TextKit 2 |
| Test & CI | JUnit 4 (62개 UX·단위 회귀 테스트), Gradle (`minSdk 26` / `targetSdk 35`) | `XCTest` (`LvUpMeTests`), XcodeGen + GitHub Actions `macos-15` |

---

## 프로젝트 구조

```text
lvup-me/
├── .github/workflows/
│   └── ios-build.yml         # 무료 macOS-15 러너 기반 iOS 시뮬레이터 테스트 & 무서명 IPA 자동 빌드/릴리즈 첨부
├── app/                      # Android 네이티브 앱 (Kotlin + Jetpack Compose)
│   └── src/
│       ├── main/java/com/lvupme/app/
│       │   ├── LvUpMeApp.kt          # Application 진입점 및 수동 DI 컨테이너(AppContainer)
│       │   ├── MainActivity.kt       # 단일 Activity 호스트 및 딥링크 라우팅
│       │   ├── data/                 # Room DB, KeystoreCrypto, SettingsRepository, BackupManager, GeminiClient, LearningRepository
│       │   ├── domain/               # SrsScheduler, AnswerGrader, SoundEffectManager, TtsHelper
│       │   ├── lockscreen/           # LockScreenService, BootReceiver
│       │   ├── notification/         # NotificationHelper, NotificationActionReceiver
│       │   ├── ui/                   # Peaks 테마, 공용 컴포넌트(TappableTtsText 등), 홈/온보딩/학습/시험/통계/설정/잠금화면
│       │   ├── widget/               # Jetpack Glance 홈 위젯 (LvUpWidget)
│       │   └── worker/               # PrefetchWorker, LockScreenCardWorker, ReminderWorker, WorkScheduler
│       └── test/java/com/lvupme/app/
│           └── ux/UxScenarioTestSuite.kt # 채점·SRS·TTS·파서·백업·프리페치 62개 시나리오 회귀 테스트
└── ios/                      # iOS 네이티브 앱 (Swift + SwiftUI + WidgetKit)
    ├── project.yml           # XcodeGen 선언형 프로젝트 스펙 (유료 전용 권한 0개, 무료 사이드로딩 최적화)
    ├── README.md             # iOS 무료 사이드로딩(SideStore / Sideloadly) 상세 설치 가이드
    ├── Shared/               # 본체 앱 & 위젯 공용 브리지(SharedWidgetBridge) 및 AppIntent
    ├── LvUpMe/               # 메인 iOS 앱 (Models, Keychain, LocalDatabase, LearningRepository, Domain, Network, Audio, SwiftUI 화면)
    ├── LvUpMeWidget/         # iOS 17+ 홈 화면 & 잠금화면 WidgetKit 확장
    └── LvUpMeTests/          # Android 패리티 & 백업 호환성 XCTest 스위트
```

---

## 설치 및 초기 설정

### 1. 사전 준비 (공통)
- [Google AI Studio](https://aistudio.google.com/app/apikey)에서 무료로 **Gemini API 키**를 발급받습니다.
- 앱 설치 후 **설정 → Gemini AI 설정**에서 API 키를 입력하고 모델을 선택(`gemini-2.5-flash` 기본 권장)하면 바로 사용할 수 있습니다.

### 2. Android 설치
1. [GitHub Releases](https://github.com/ggumtakg/lvup-me/releases/latest)에서 최신 **`LvUpMe-v1.7.3-release.apk`**를 다운로드해 설치합니다.
2. 잠금화면 카드 알림을 쓰려면 알림 권한을, 전원 켤 때 전용 잠금화면 학습 카드를 띄우려면 **설정 → 위젯 & 잠금화면** 안내에 따라 `다른 앱 위에 표시` 권한(선택)을 허용합니다.

### 3. iPhone (iOS) 무료 사이드로딩 설치
1. [GitHub Releases](https://github.com/ggumtakg/lvup-me/releases/latest)에서 **`LvUpMe-iOS-FreeSideload.ipa`**(기본 권장, App ID 1개 소모) 또는 **`LvUpMe-iOS-WithWidget.ipa`**(위젯 포함판, App ID 2개 소모)를 다운로드합니다.
2. 유료 개발자 계정 없이 **SideStore**(최초 1회 PC 세팅 후 아이폰 단독 7일 갱신) 또는 **Sideloadly**(PC Wi-Fi 자동 갱신)로 무료 Apple ID 서명 후 설치합니다.
3. 처음부터 끝까지 따라 할 수 있는 단계별 안내는 **[ios/README.md](ios/README.md)**에 정리되어 있습니다.

---

## 빌드 및 테스트 방법

### Android (Windows / macOS / Linux)
- **요구 사항**: JDK 17 이상 (JDK 21 호환), Android SDK (API 35)
- **단위 테스트 & 디버그 빌드**:
  ```bash
  ./gradlew testDebugUnitTest assembleDebug
  ```
- **서명된 릴리스 APK 빌드**: 프로젝트 루트에 개인 키스토어와 `keystore.properties`(Git 추적 제외)를 생성한 뒤 실행합니다.
  ```properties
  storeFile=lvupme-release.jks
  storePassword=YOUR_STORE_PASSWORD
  keyAlias=lvupme
  keyPassword=YOUR_KEY_PASSWORD
  ```
  ```bash
  ./gradlew testDebugUnitTest assembleRelease
  ```

### iOS (Mac 없이 GitHub Actions 또는 로컬 macOS)
- **Mac 없이 자동 빌드 (권장)**: `ios/` 코드를 GitHub에 푸시하거나 GitHub 저장소의 **Actions → `iOS Build & Unsigned IPA` → `Run workflow`**를 실행하면 무료 `macos-15` 러너가 시뮬레이터 단위 테스트(`LvUpMeTests`) 수행 후 무서명 `.ipa` 2종을 아티팩트(및 `v*` 태그 시 GitHub Release)로 자동 생성합니다.
- **로컬 macOS (Xcode 16+, iOS 17+ SDK)**:
  ```bash
  cd ios
  brew install xcodegen
  xcodegen generate
  open LvUpMe.xcodeproj
  ```

---

## 라이선스

이 프로젝트는 [MIT License](LICENSE)로 배포됩니다.
