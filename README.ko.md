<div align="center">

# StudyOnTV · 안드로이드 TV / 태블릿 / 휴대폰 학습 & 화면 시간 관리

### 먼저 배우고 나중에 보기 · 아이의 모든 성장을 눈에 보이게

**Learn first. Watch later.** · **안드로이드 TV / 구글 TV 자녀 보호**, **어린이 TV 시청 시간 제한**, **퀴즈 풀고 TV 보기**를 지원하는 **오프라인 학습 앱**입니다. 별도 서버 없이 기기 자체에서 동작하며, EU **로컬 전용 프라이버시 버전** 빌드도 제공합니다.

[![Stars](https://img.shields.io/github/stars/chadyi/StudyOnTV?style=for-the-badge&logo=github&label=Stars)](https://github.com/chadyi/StudyOnTV/stargazers)
[![Release](https://img.shields.io/github/v/release/chadyi/StudyOnTV?style=for-the-badge&label=Release)](https://github.com/chadyi/StudyOnTV/releases/latest)
[![Website](https://img.shields.io/badge/공식%20사이트-온라인%20체험-d8f45c?style=for-the-badge)](https://chadyi.github.io/StudyOnTV/en/)
[![Platform](https://img.shields.io/badge/Android-5.0%2B-3DDC84?style=for-the-badge&logo=android)](https://github.com/chadyi/StudyOnTV)
[![License](https://img.shields.io/badge/license-Personal%20Use%20Only-orange?style=for-the-badge)](./LICENSE)

</div>

---

[简体中文](./README.md) · [繁體中文](./README.zh-TW.md) · [English](./README.en.md) · [Tiếng Việt](./README.vi.md) · [日本語](./README.ja.md) · **한국어** · [Español](./README.es.md) · [Français](./README.fr.md) · [Deutsch](./README.de.md) · [Русский](./README.ru.md) · [ไทย](./README.th.md) · [Bahasa Indonesia](./README.id.md)

---

## 다운로드 및 설치

기기 환경에 맞는 APK를 설치하세요 (모든 기기가 동일한 문제 은행과 규칙 형식을 사용합니다):

- [**GitHub Releases 다운로드 (전체 APK 제공)**](https://github.com/chadyi/StudyOnTV/releases/latest)
- [**설치 및 TV 디버깅 가이드 → docs/install.md**](./docs/install.md)

**기기별 설치 방법**:
- **아이용 스마트폰 / 태블릿**: Mobile APK를 다운로드하여 바로 설치하세요.
- **스마트 TV / 안드로이드 TV / 구글 TV / 셋톱박스**:
  - **Android 보호자 휴대폰**이 있다면 **StudyOnTV 보호자 앱(Parent APK)** 을 설치한 뒤, TV에서 개발자 옵션과 네트워크 디버깅(ADB)을 켜면 같은 Wi-Fi에서 USB나 PC 없이 **무선으로 TV에 앱 설치 및 권한 설정**을 한 번에 마칠 수 있습니다.
  - USB 메모리 또는 PC의 ADB를 통한 설치도 지원합니다.
- **iPhone / PC 보호자**: 별도 앱을 설치할 필요 없이 기기 화면의 QR 코드를 스캔하거나 브라우저에서 로컬 네트워크 주소(`http://<기기IP>:8099/admin/`)로 접속해 관리할 수 있습니다.
- **EU 로컬 전용 프라이버시 버전 (`-PlocalOnly=true`)**: 외부 네트워크 통신, 자동 업데이트 확인, 온라인 문제 은행, 클라우드 AI/TTS를 완전히 차단한 순수 오프라인/LAN 전용 빌드도 지원합니다.

처음 실행 시 관리자 비밀번호를 설정하고 필요한 권한을 허용하세요. 권한 없이 **순수 학습 모드**로 먼저 시작할 수도 있습니다. 업데이트 시에는 기존 앱을 삭제하지 말고 덮어쓰기 설치하세요.

---

## 주요 기능

아이가 **퀴즈 풀고 TV 보기** 과제를 완료해야 기기 사용 시간이 열리며, 시간이 다 되면 자동으로 다음 학습 화면이 표시됩니다. 태블릿·휴대폰에서는 터치, 수식, 음성 입력, 손글씨를 지원하고, TV에서는 리모컨 방향키만으로 모든 조작이 가능합니다. 문제 은행, 규칙, 사용 기록, 추가 연습 문제는 모두 기기 로컬에 저장됩니다.

- **다양한 문제 유형**: 단일 선택, 복수 선택, O/X, 빈칸 채우기, 서술형 문제를 지원하며 내장 KaTeX로 **오프라인 학습 앱** 환경에서도 LaTeX 수식을 선명하게 렌더링합니다.
- **유연한 학습 모드**: 라운드별 도전, 연속 정답, 자유 연습을 지원하며 목표 정답률과 문제 수를 설정할 수 있습니다. 시간 규칙은 **「허용 시간대에만 사용 가능」** 또는 **「특정 시간대에만 퀴즈 필수(나머지 시간 자유 시청)」** 중 선택할 수 있어 가족 생활 패턴에 맞게 **어린이 TV 시청 시간 제한**을 적용할 수 있습니다.
- **난이도별 시간 보상**: 1~5성 난이도마다 서로 다른 시청 시간 보상을 설정할 수 있으며 일일 최대 시청 한도가 우선 적용됩니다.
- **누적 오답 추가 연습**: 오답이 누적 기준에 도달하면 추가 연습 문제가 쌓이고, 날짜가 바뀌거나 재부팅되어도 유지되며, 추가 연습 문제를 맞혀야 차감됩니다.
- **간격 반복 플래시카드**: 에빙하우스 망각 곡선 기반의 **간격 반복 플래시카드** 모드를 켜면 복습 시기가 된 문제를 우선 출제하고 숙달도에 따라 다음 복습 간격을 자동 조정합니다.
- **서술형 자동/수동 채점**: 보호자 직접 채점, 인증된 Agent 연동, 또는 OpenAI 호환 AI API(DeepSeek, OpenAI, 로컬 Ollama 등)를 통한 자동 채점을 지원합니다. 손글씨 답안은 비전 지원 모델 또는 보호자 검토로 채점할 수 있습니다.
- **안드로이드 TV / 구글 TV 리모컨 최적화**: 방향키와 확인(OK) 버튼만으로 선택, 입력, 업데이트까지 완료할 수 있습니다. 학습 화면이 뜰 때 재생 중인 영상/오디오를 자동으로 일시정지하거나 음소거하며, 학습 종료 후 원래 상태로 복원합니다.
- **보호자 관리 및 잠금 보호**: 로컬 HTTP 관리 패널에서 다자녀 프로필 분리, 주간 시간표 및 공휴일 설정, 시스템 설정 진입 차단(보호자 비밀번호 인증 시 2분간 허용), 선택적 기기 관리자 기반 삭제 방지, 런처 아이콘 숨기기 등을 제어할 수 있습니다.
- **12개 언어 기본 내장**: TV, 모바일, 보호자 앱, 웹 관리 패널 모두 시스템 언어를 자동 감지하며(한국어, 영어, 중국어, 일본어, 베트남어 등 12개 언어) 설정에서 언제든 수동 전환할 수 있습니다.

[플레이 가이드](./docs/gameplay.md) · [문제 형식 레퍼런스](./docs/question-format.md) · [예시 문제 은행](./data/banks/open-play.json) · [AI 및 문제 은행 API](./docs/ai-api.md) · [Home Assistant 연동](./docs/home-assistant.md)

---

## 스크린샷

<div align="center">
<img src="./docs/screenshots/ko/tablet-hub.png" width="780" alt="자율 학습 허브"><br><sub>자율 학습 허브 · 기억 복습, 오답 먼저 외우고 풀기, 플래시카드 암기 및 퀴즈 도전</sub><br><br>
<img src="./docs/screenshots/ko/tablet-quiz.png" width="780" alt="태블릿 학습 화면"><br><sub>태블릿 학습 · 수식, 음성 및 텍스트 입력</sub><br><br>
<img src="./docs/screenshots/ko/tablet-handwriting.png" width="780" alt="태블릿 손글씨 답안"><br><sub>화면 내 손글씨 패드 · 보호자, Agent 또는 비전 AI 모델로 채점</sub><br><br>

<table><tr>
<td align="center"><img src="./docs/screenshots/ko/phone-quiz.png" width="260" alt="휴대폰 학습"><br><sub>휴대폰 학습 · 태블릿과 동일한 문제 은행 및 규칙</sub></td>
<td align="center"><img src="./docs/screenshots/ko/parent-home.png" width="260" alt="보호자 홈 및 임시 잠금 해제"><br><sub>보호자 홈 · 원터치 임시 해제 및 최근 기록</sub></td>
<td align="center"><img src="./docs/screenshots/ko/parent-review.png" width="260" alt="보호자 채점 및 AI 설정"><br><sub>보호자 채점 및 AI 자동 채점</sub></td>
</tr></table>

<br>

<table><tr>
<td align="center"><img src="./docs/screenshots/ko/parent-wrongbook.png" width="260" alt="오답 노트 및 추가 연습"><br><sub>오답 노트 · 추가 연습 풀에 바로 담기</sub></td>
<td align="center"><img src="./docs/screenshots/ko/parent-ai-generate.png" width="260" alt="AI 유사 문제 출제"><br><sub>AI 스마트 출제 · 오답 기반 유사 문제 생성</sub></td>
<td align="center"><img src="./docs/screenshots/ko/parent-log.png" width="260" alt="학습 분석 및 과목별 숙달도"><br><sub>학습 진단 · 기억 성숙도 및 과목별 숙달도</sub></td>
</tr></table>

<br>

<img src="./docs/screenshots/ko/parent-desktop.png" width="780" alt="PC 보호자 관리 패널"><br><sub>PC 관리 패널 · 규칙, 문제 은행, 채점 및 학습 분석 한눈에 보기</sub><br><br>
<img src="./docs/screenshots/ko/tv-quiz.png" width="780" alt="TV 퀴즈 화면"><br><sub>TV 퀴즈 · 리모컨 방향키 조작 및 문제 음성 읽어주기 지원</sub><br><br>
<img src="./docs/screenshots/ko/tv-flashcard.png" width="780" alt="TV 간격 반복 플래시카드"><br><sub>간격 반복 플래시카드 · 정답·해설 확인 및 숙달도 기반 복습 일정 자동 계산</sub>

</div>

---

## 보호자 설정 항목

| 설정 항목 | 설명 |
|---|---|
| 일일 최대 시청 시간 | 한도 도달 시 당일 잠금, 자정 이후 초기화 |
| 라운드당 보상 시간 | 한 라운드 완료 시 잠금 해제되는 시청 시간(분) |
| 라운드당 문제 수 | 한 번에 풀어야 하는 문제 수 |
| 통과 정답률 | 라운드 통과에 필요한 최소 정답 비율(%) |
| 일일 최대 라운드 수 | 하루 최대 보상 라운드 제한 |
| 시간 규칙 | 요일별 30분 단위 허용 시간표, 야간 시간대, 공휴일(일요일 시간 적용), 시간대(Timezone) 지정 |
| 시스템 설정 보호 | 제한 시간 중 기기 설정 진입 차단(보호자 비밀번호로 2분간 임시 허용) |
| 간격 반복 | 복습 예정 문제를 우선 출제한 뒤 새 문제 보충 |
| 오답 우선 | 틀린 문제를 우선 출제하고 추가 연습 풀에 반영 |
| 난이도별 보상 | 1~5성 문제별 추가 시청 시간 설정 |
| 서술형 채점 | 보호자 / Agent 또는 AI API 채점, 통과 점수 및 채점 기준 설정 |

---

## 작동 원리

```text
피관리 기기 앱 (휴대폰/태블릿용 Mobile APK, 전용 TV APK)
├── 내장 웹 화면: 퀴즈 / 잠금 / QR 연결 페이지 (완전 오프라인 동작)
├── 내장 HTTP 서버: 로컬 네트워크 8099 포트
└── 로컬 SQLite: 규칙 + 문제 은행 + 학습/사용 기록

보호자 기기
└── QR 코드 스캔 → http://<기기IP>:8099/admin/ → 관리자 비밀번호 입력
```

관리자 비밀번호는 최초 실행 시 설정하며, 관리 패널과 모든 API 요청은 인증이 필요합니다. 프로젝트 자체 클라우드 서버나 계정 시스템이 없어 가정 내 개인정보가 외부로 유출되지 않습니다.

---

## 자주 묻는 질문 (FAQ)

**Q: 아이가 앱을 강제 종료하면 어떻게 되나요?**
A: 기기 환경에 맞춰「다른 앱 위에 표시」및「접근성 서비스」권한을 켜고 백그라운드 실행을 허용하세요. 시스템 설정에서 강제 중지하거나 권한을 해제하면 관리가 일시 중단될 수 있으며, 앱을 다시 열면 보호자 설정에서 권한 상태를 복구할 수 있습니다.

**Q: TV 전원을 켜면 자동으로 시작되나요?**
A: Android 부팅 완료 및 주요 빠른 부팅 브로드캐스트를 수신해 자동 복구를 시도합니다. 다만 일부 스마트 TV는 리모컨 대기 모드 전환 시 부팅 브로드캐스트를 보내지 않거나 백그라운드를 정리할 수 있으므로, 기기 설정에서 자동 실행 및 백그라운드 유지를 허용한 뒤 실제 기기에서 확인하는 것을 권장합니다.

**Q: 어떤 기기를 지원하나요?**
A: Android 5.0 이상의 스마트폰, 태블릿, 안드로이드 TV / 구글 TV / TV 박스를 지원합니다.

**Q: 학습 데이터가 외부 서버로 전송되나요?**
A: 문제 은행과 학습 기록은 기기 내부에만 저장됩니다. AI 자동 채점이나 출제를 켠 경우에만 문제·답안 텍스트가 보호자가 직접 설정한 AI 제공업체(또는 로컬 Ollama)로 전송됩니다. **로컬 전용 프라이버시 버전**(`-PlocalOnly=true`)을 사용하면 모든 외부 네트워크 요청이 원천 차단됩니다.

👉 **[전체 공식 FAQ 보기 → StudyOnTV Website](https://chadyi.github.io/StudyOnTV/en/faq/)**

---

## 기술 스택

| 계층 | 기술 |
|---|---|
| Android 네이티브 | Kotlin (외부 런타임 의존성 없음) |
| 학습 화면 | 순수 ES5 + CSS (구형 WebView 완벽 호환) |
| 보호자 관리 패널 | React + shadcn/ui |
| 로컬 저장소 | SQLite (Android 내장) |
| 로컬 네트워크 통신 | Kotlin ServerSocket, HTTP/1.1 |

---

## 라이선스

소스 코드는 열람 가능하며 **개인 및 가정 내 비상업적 용도로만** 사용할 수 있습니다([LICENSE](./LICENSE)). 상업적 이용 및 재배포는 금지됩니다. 서드파티 컴포넌트의 라이선스는 [THIRD_PARTY_NOTICES.md](./THIRD_PARTY_NOTICES.md)를 참고하세요.
