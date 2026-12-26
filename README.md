# LvUp Me

AI 맞춤형 커리큘럼과 저용량·고반복 마이크로 학습을 결합한 **개인용 Android & iOS 모바일 학습 앱**입니다.  
Gemini API를 활용해 원하는 과목의 레벨 테스트·커리큘럼·퀴즈를 생성하고, 홈 위젯과 잠금화면 카드까지 연동해 일상 속 짧은 틈새 시간에 반복 학습할 수 있도록 설계했습니다.

> **📱 iOS 버전 지원 (`ios/`)**: 순수 `Swift + SwiftUI + WidgetKit`으로 구현된 iOS 버전과 GitHub Actions 무료 `macos-15` 자동 IPA 빌드 파이프라인이 포함되어 있습니다. Mac 없이 Windows에서 iPhone에 무료 설치하는 방법과 Android ↔ iOS 백업 이동 안내는 **[ios/README.md](ios/README.md)**를 참고하세요.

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

- **AI 온보딩 · 레벨 테스트 · 대화형 커리큘럼 재구성**:
  - AI와 대화하며 학습 과목·세부 주제를 정하고, 간단한 레벨 테스트를 거쳐 수준별 다단원 커리큘럼과 학습 카드를 자동 생성합니다.
  - 학습 도중 언제든 **AI와 커리큘럼 수정·재생성** 대화창을 열어, 이미 완료한 단원과 학습 기록은 그대로 보존한 채 **남은 미완료 단원들의 주제·난이도를 재설계하거나 전체 최대 단원 수를 유연하게 확장**할 수 있습니다.
- **고반복 퀴즈 루프 (5:1 / 7:3 전략)**
  - 현재 단원 학습과 과거 단원 복습을 기본 **5:1 비율**로 섞어 장기 기억을 유지합니다(설정에서 조정 가능).
  - 과거 복습 문제는 **오답률 × 경과 시간(장기 하한 보정) × SRS 연체 가중치**로 우선 출제되어 다단계 확장 후에도 초기 단원 연체 카드가 소외되지 않습니다.
  - **객관식(7) : 3단어 이내 단답형(3)** 비율로 가볍고 빠르게 풀 수 있으며(처음 보는 카드는 객관식부터 시작), 오답 시 해설 제공 및 반복 오답 시 AI 약점 보강 카드를 **백그라운드 비동기**로 자동 생성합니다.
- **학습 전 단원 이론 공부**: 퀴즈를 시작하기 전에 홈 카드(`이론`), 단원 목록 시트, 또는 학습 화면(새 단원 사전 안내 배너·`단원 이론` 버튼)에서 해당 단원의 핵심 개념 요약·상세 설명·실전 예시·TTS 발음을 빠르게 훑어보고 바로 문제 풀이로 넘어갈 수 있습니다(단원별 이론 확인 여부는 기기에 영구 저장).
- **단원 체크포인트 · 오답 노트 · 심화 응용문제**:
  - 단원 핵심 카드 숙달 100% 완료 화면에서 체크포인트 시험(카드당 1문항 우선·취약 카드 우선·보기 셔플)으로 다음 단원을 해금하고, 커리큘럼 단원 목록에서 완료한 과거 단원을 골라 기존 진도를 유지한 채 한 바퀴 집중 복습하거나 시험을 재응시할 수 있습니다.
  - 시험 단답형 경계 오답은 최종 점수 확정 전 **AI 의미 재채점**을 자동 수행하며, 종료 후 틀린 문제가 있으면 **틀린 문제 확인하기(오답 노트)**로 내 답·정답·해설을 바로 확인할 수 있습니다.
  - 해금된 전 범위를 균형 있게 출제하는 **AI 종합 모의시험**과 실전 상황 판단·함정 비교·복합 응용력을 점검하는 **AI 심화 응용문제 풀이**를 지원합니다.
- **다음 단계 커리큘럼 무한 확장 (레벨업)**: 현재 단계의 모든 단원을 완료하면 기존 학습 기록과 취약점을 이어받아 AI가 중복 없는 상위 수준의 새 단원 5~6개를 계속 생성하고 과목 레벨을 한 단계씩 승급합니다(이전 단원은 5:1 복습 및 단원 목록에 그대로 유지).
- **개별 단어 탭 TTS 발음 · 학습/성취 효과음(10종) · 통계 대시보드**
  - 예문·개념 설명뿐 아니라 **문제를 풀 때의 지문 속 개별 단어를 탭하면 해당 단어만 TTS로 발음**되며, 음성이 재생되는 동안 해당 단어가 **파란색 + 볼드 + 밑줄**로 실시간 강조됩니다. 객관식 보기에도 각 선지를 통째로 읽어주는 전용 스피커 버튼을 제공합니다.
  - 정답, 3+ 콤보, 오답, **취약 개념 극복**, **오늘의 일일 퀘스트 달성**, 단원 완료, 시험 합격·레벨업, **시험 100점 퍼펙트 클리어**, 시험·수준 테스트 중립 답안 제출('톡'), 커리큘럼 확장 등 핵심 순간마다 저지연 **`SoundPool` 효과음**과 전용 화면 축하 배너/배지를 제공하며, **설정**에서 켜기/끄기 및 미리 듣기를 제어할 수 있습니다.
  - 통계 탭에서 **오늘 학습량 · 연속 학습일 · 최근 정답률**, 과목별 진도율(탭하여 즉시 학습), 취약 개념 과목 필터, 시험 이력(`과목명 · 단원 · 응시 일시`)을 한눈에 확인할 수 있습니다.
- **홈 위젯 & 잠금화면 집중 모드**
  - 메인 과목 1개를 지정해 **홈 화면 Glance 위젯**, **잠금화면 알림 카드**, **전용 잠금화면 학습 화면**(화면 켜짐 3분 간격 자동 순환 + 미니 퀴즈)에서 바로 복습할 수 있습니다.
- **로컬 우선 설계 · 보안 · 최신 버전 알림**
  - Gemini API 키는 사용자가 앱 **설정**에서 직접 입력하며, **Android Keystore (AES-256-GCM)**로 기기 내부에만 암호화 저장됩니다.
  - 앱 실행 시(자동 확인 켜기/끄기 지원) 또는 **설정 → 앱 버전 & 최신 업데이트**에서 GitHub 공식 릴리즈 최신 버전을 확인하고, 변경 내역 조회 및 공식 브라우저 APK 다운로드를 바로 실행할 수 있습니다.
  - Wi-Fi 환경 백그라운드 프리페치(**다음 1~5단원 슬라이더 조절 및 최대 단원 수 초과 방지**), TTS 자동 발음/속도 조절, 다크/라이트/시스템 테마 전환, 스마트폰 기본 설정 스타일의 **카테고리형 설정창**, **JSON 학습 데이터 백업/복원(복원 전 확인 안내)**을 지원합니다.

---

## 기술 스택

| 영역 | Android (`app/`) | iOS (`ios/`) |
| --- | --- | --- |
| Language & UI | Kotlin, Jetpack Compose, Material 3 | Swift 5.10, SwiftUI (iOS 17+) |
| Database & Storage | Room (SQLite), DataStore, Android Keystore | Atomic JSON Store, iOS Keychain (`Security`) |
| Background & Widget | WorkManager, Jetpack Glance, Foreground Service | `WidgetKit` (홈 & 잠금화면 위젯), `AppIntents`, `UserNotifications` |
| AI & Network | Gemini REST API (`v1beta`), GitHub Releases API, OkHttp | Gemini REST API (`v1beta`), GitHub Releases API, `URLSession` |
| Audio & Speech | Android `SoundPool` (10종 WAV), `TextToSpeech` | `AVAudioPlayer` (10종 WAV), `AVSpeechSynthesizer` |
| Build & CI | Gradle (`minSdk 26` / `targetSdk 35`) | XcodeGen (`project.yml`) + GitHub Actions `macos-15` 무서명 `.ipa` |

---

## 프로젝트 구조

```text
app/src/main/java/com/lvupme/app/
├── LvUpMeApp.kt      # Application 진입점 및 수동 DI 컨테이너(AppContainer)
├── MainActivity.kt   # 단일 Activity 호스트 및 딥링크 라우팅
├── data/
│   ├── local/        # Room Entity, DAO, Database, KeystoreCrypto, SettingsRepository, BackupManager
│   ├── remote/       # GeminiClient, AppUpdateManager, AiDtos, GeminiResponseParser
│   └── repository/   # LearningRepository (커리큘럼·퀴즈·시험·약점 보강 오케스트레이션)
├── domain/           # SrsScheduler, AnswerGrader, SoundEffectManager, TtsHelper
├── lockscreen/       # LockScreenService, BootReceiver
├── notification/     # NotificationHelper, NotificationActionReceiver
├── ui/
│   ├── components/   # 공용 UI 컴포넌트 (TappableTtsText, UpdateAvailableDialog, CurriculumUnitsBottomSheet 등)
│   ├── home/         # 홈 대시보드 (일일 퀘스트, 과목 카드, 메인 과목 지정)
│   ├── onboarding/   # AI 온보딩 채팅, 레벨 테스트, AI 대화형 커리큘럼 수정(CurriculumEditScreen)
│   ├── study/        # 퀴즈 학습 루프 (객관식/단답형, 힌트/해설, TTS)
│   ├── exam/         # 단원 체크포인트, AI 종합 모의시험, AI 심화 응용문제
│   ├── stats/        # 학습 통계(정답률·진도율), 취약 개념 필터, 시험 이력
│   ├── settings/     # API 키·모델 선택, 학습 비율, 효과음·TTS, 위젯/잠금화면, 백업/복원
│   ├── lockscreen/   # LockScreenActivity (전용 잠금화면 학습 카드 + 미니 퀴즈)
│   ├── navigation/   # LvUpNavGraph (화면 라우팅)
│   ├── theme/        # Theme, GamifiedComponents (TactileButton, LvUpBackground 등)
│   └── viewmodel/    # 화면별 ViewModel 및 팩토리
├── widget/           # Jetpack Glance 홈 위젯 (LvUpWidget)
└── worker/           # PrefetchWorker, LockScreenCardWorker, ReminderWorker, WorkScheduler
```

---

## 빌드 및 실행 방법

### 1. 사전 준비
- JDK 17 이상 (JDK 21 호환)
- Android SDK (API 35)
- Google AI Studio에서 발급한 **Gemini API 키** (앱 설치 후 **설정** 화면에서 입력)

### 2. 디버그 빌드 & 테스트
```bash
./gradlew testDebugUnitTest assembleDebug
```

### 3. 릴리스 빌드 (서명 필요)
프로젝트 루트에 개인 키스토어와 `keystore.properties`(Git 추적 제외)를 준비한 뒤 빌드합니다.

```properties
# keystore.properties (예시 - Git에 커밋하지 마세요)
storeFile=lvupme-release.jks
storePassword=YOUR_STORE_PASSWORD
keyAlias=lvupme
keyPassword=YOUR_KEY_PASSWORD
```

```bash
./gradlew testDebugUnitTest assembleRelease
```

---

## 설치 및 초기 설정

1. [GitHub Releases](https://github.com/ggumtakg/lvup-me/releases)에서 최신 Release APK(`LvUpMe-v1.7.3-release.apk`)를 다운로드해 Android 기기에 설치합니다(앱 내부 **설정 → 앱 버전 & 최신 업데이트**에서도 최신 버전 알림 및 공식 APK 브라우저 다운로드를 지원).
2. 앱 실행 후 **설정 → Gemini API 설정**에서 본인의 API 키를 입력하고 **모델 목록 불러오기**로 사용할 모델(예: `gemini-2.5-flash`)을 선택합니다.
3. 홈 화면의 **새 과목 추가**를 눌러 AI와 함께 첫 학습 커리큘럼을 생성합니다.

---

## 라이선스

이 프로젝트는 [MIT License](LICENSE)로 배포됩니다.

