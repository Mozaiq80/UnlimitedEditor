# TextEdit (T.E. / UnlimitedEditor) v1.8.1

[![GitHub release](https://img.shields.io/github/v/release/Mozaiq80/UnlimitedEditor)](https://github.com/Mozaiq80/UnlimitedEditor/releases/latest)
[![GitHub all releases](https://img.shields.io/github/downloads/Mozaiq80/UnlimitedEditor/total)](https://github.com/Mozaiq80/UnlimitedEditor/releases)

순수 Kotlin과 커스텀 `Canvas` 기반으로 만든 초경량 안드로이드(및 삼성 DeX) 텍스트·코드 에디터입니다.  
외부 라이브러리 의존성을 최소화하고, 대용량 파일에서도 끊김 없는 $O(1)$ 줄바꿈 가상화와 데스크톱급 키보드·멀티윈도우 생산성을 제공합니다.

---

## 전체 주요 기능

### 1. 성능 및 렌더링
- **대용량 파일 가상화:** `lineWrapCache` 및 `prefixCounts` 기반 $O(1)$ 증분 줄바꿈 캐싱으로 대용량 텍스트·로그 파일도 빠르게 스크롤 및 편집
- **뷰포트 전용 구문 강조:** 현재 화면에 보이는 영역만 토큰화하여 렌더링 부하 최소화
- **문맥 인식 자동 괄호/따옴표 완성 (Auto-Pair):**
  - 코드 파일: 6종(`[]`, `()`, `{}`, `""`, `''`, `` `` ``) 자동 완성, 닫는 문자 덮어쓰기, 빈 쌍 동시 삭제 지원
  - 마크다운(`.md`, `.markdown`): 5종(`'` 제외) 지원
  - 일반 `.txt` 및 무제 탭: 자동 비활성화 (설정에서 On/Off 가능)
- **다국어 인코딩 자동 감지 (`CharsetDetector`):** UTF-8, EUC-KR 등 다양한 문자 인코딩 자동 판별

### 2. 테마 및 UI
- **6가지 컬러 테마:** `Jota Light`, `Mint Paper`, `Sepia`, `Dark`, `E-Ink`, `Console Chrome (Y2K)` 지원 (설정 및 단축키로 즉시 전환)
- **삼성 DeX 멀티윈도우 & 반창 반응형 레이아웃:** 자유 창 크기 조절 및 분할 화면(반창) 환경에서도 툴바, 메뉴, 에디터가 잘리거나 겹치지 않는 반응형 UI
- **7개 언어 지원 (i18n):** `English`, `한국어`, `Español`, `Português`, `简体中文`, `繁體中文`, `日本語` (시스템 기본값 자동 추적 및 설정 내 수동 전환)
- **도구 메뉴 & 사용자 가이드:** 4개 카테고리로 정리된 단축키 도움말(`F1`), 사용자 가이드 탭 열기, About & Support 다이얼로그 제공
- **통합 커맨드 팔레트 (`Ctrl+K`):** 한/영 키워드 및 단축키 실시간 검색, 방향키(`↑/↓`) 및 `Enter`로 즉시 실행
- **인터랙티브 하단 상태바:** `[줄/열 | 인코딩 | LF/CRLF | 구문 언어 | 테마]` 표시 및 각 영역 클릭 시 즉시 설정 팝업 연결 (반창 자동 축약 지원)
- **빈 화면(Empty State) 퀵 런처:** 열린 탭이 없을 때 새 파일, SAF 파일 열기, WebDAV 열기, 최근 파일 목록을 테마 색상으로 표시
- **접이식 파일 탐색기 사이드바 (`Ctrl+B`):** 로컬 SAF 폴더 및 WebDAV 원격 트리 탐색, DeX 전체화면(나란히)/반창(오버레이 드로어) 반응형 지원

### 3. 검색 및 Diff
- **정규식 검색/치환 (`Ctrl+F` / `Ctrl+H`):** `$1`/`$2` 캡처 그룹 치환 지원
- **줄 필터링 및 새 탭 추출 (`Ctrl+Shift+F`):** 조건에 맞는 줄만 필터링하여 새 탭으로 즉시 추출
- **좌우 비교 및 병합 (`DiffEngine`):** `Ctrl+D`로 실행, `↑`/`↓` 블록 이동, `Alt+←`/`→` 좌우 병합, `Ctrl+Z`/`Y` 실행 취소

### 4. 파일, 세션, WebDAV 및 외부 발행
- **Notepad++ 스타일 세션 복원:** 열린 탭, 미저장 초안(`session_drafts`), 커서 및 스크롤 위치 영구 보존
- **SAF 원본 파일 직접 열기 및 덮어쓰기:** 안드로이드 표준 SAF(`ACTION_OPEN_DOCUMENT` / `ACTION_CREATE_DOCUMENT`)를 통해 Google Drive, OneDrive, NAS 등 클라우드 및 외부 저장소 원본 파일 직접 열기·덮어쓰기
- **NAS WebDAV 동기화 (`Ctrl+Shift+O` / `U`):** 원격 디렉터리 탐색, 열기, 저장 및 업로드
- **외부 발행 (`Ctrl+P`):** WordPress, GitHub, Notion 발행 및 HTML 클립보드 복사
- **외부 파일/공유 연결 & 스크랩:**
  - `ACTION_VIEW` / `ACTION_EDIT` / `ACTION_SEND` 수신 및 외부 공유 수신 시 타임스탬프 자동 기록 옵션
  - 클립보드 자동 수집 스크랩 모드 및 드래그 앤 드롭 텍스트 수신 지원

### 5. 마크다운, 보안 및 DeX 단축키
- **마크다운 스마트 필기 & 초경량 미리보기:**
  - `Enter` 스마트 리스트 자동 이어쓰기/탈출(`- [ ] `, `- `, `* `, `1. `)
  - 서식 단축키: `Ctrl+Shift+C` / `Ctrl+T`(체크박스 토글), `Ctrl+1`/`2`/`3`(제목), `Ctrl+Shift+K`(코드 블록)
  - 내장 `WebView` 미리보기(`Ctrl+Shift+P`): 에디터 테마(다크/라이트)와 연동되는 0 KB 외부 의존성 미리보기
- **생체인증 / 기기 PIN 앱 잠금 (`BiometricPrompt`):**
  - 앱 실행 및 백그라운드 복귀 시 잠금 화면 오버레이로 열린 탭과 초안 보호 (설정에서 On/Off 가능)
  - 시스템 파일 선택기(SAF/사진 선택기) 복귀 예외 처리 및 화면 꺼짐(`ACTION_SCREEN_OFF`) 감지 보안 강화
- **삼성 DeX & 하드웨어 키보드 단축키:** `Ctrl+방향키`, `Ctrl+Shift+방향키`, `Ctrl+Backspace/Delete`, `F10`, `F6`, `F1` 등

---

## 버전별 업데이트 이력 (v1.0.0 ~ v1.8.1)

| 버전 | 주요 변경 사항 |
| :--- | :--- |
| **v1.8.1** | • **폰 터치 모드 하단 빠른 실행 바(`quickBar`) 1줄 2페이지 토글:** 1줄 높이를 유지한 채 맨 왼쪽 `[⌨]`(기본 액션 세트) ↔ `[⚡]`(방향키·`Tab`/`Esc`/`Home`/`End`·`` ` ``/`#`/`-`) 2페이지 즉시 전환 및 폰 화면 오판별 방지(`smallestScreenWidthDp < 600` 보정)<br>• **Notion 상하위 계층 트리 & 발행 상위 페이지 선택:** `parent.page_id` 매핑을 통한 루트·자식(`└ `) 트리 계층 정렬(불러오기/페이지 선택/발행 드롭다운 일괄 적용) 및 발행(`Ctrl+P`) 직전 대상 상위 폴더 선택 스피너 추가<br>• **Notion 기본 카테고리 폴더 자동 생성:** 계정 설정에 `[기본 폴더 생성 (단순 메모 / 할 일 / 쇼핑 리스트 / 위시리스트)]` 버튼 추가(기존 동일 제목 폴더 중복 생성 방지)<br>• **외부 발행 토큰·비밀번호 보안 강화 및 표준 TLS 전환:** GitHub/Notion 토큰 및 WordPress 비밀번호 UI 마스킹·저장 후 평문 비표시(`•••••••• (저장됨)` 힌트)·빈 칸 저장 시 기존 값 유지·미저장 시에만 Notion 클립보드 자동 입력 제한, Android `KeyStore`(`AES/GCM/NoPadding`) 암호화 저장 및 기존 평문 자동 마이그레이션 적용, `PublishManager` SSL 우회 제거 및 Android 표준 TLS 검증 적용<br>• **7개 언어 사용 설명서 및 리소스 동기화:** 7개 언어 HTML 가이드의 Notion 연동 절차 최신화 및 다중 기기 계정 공유·Play Protect 직접 설치 Q&A 추가, 7개 언어 `strings.xml` 동기화 |
| **v1.8.0** | • **폰 터치 / 삼성 DeX 하단 빠른 실행 바(`quickBar`) 모드 자동 분리:** Samsung DeX(`semDesktopModeEnabled`), 외부 디스플레이(`displayId != DEFAULT_DISPLAY`), 실제 하드웨어 키보드(`HARDKEYBOARDHIDDEN_NO`) 기준으로 정밀 판별(`scrcpy` 미러링 포함 일반 폰 화면 오판별 해결) 및 `onConfigurationChanged` 즉시 갱신<br>• **폰 터치 전용 퀵바 구성:** 방향키를 제외하고 `[💾 저장]`, `[↩ 실행취소]`, `[↪ 다시실행]`, `[⇥ 들여쓰기]`, `[🔍 찾기]`, `[👀 미리보기]`, `[🚀 발행]` 및 마크다운/코드 기호(`#`, `-`, `` ` ``, `[`, `]`, `(`, `)`, `{`, `}`, `*`) 배치<br>• **통합 저장 라우팅 (`Ctrl+S` / 저장 버튼):** 탭 출처 우선순위(`SAF → WebDAV → GitHub → Notion → 다른 이름으로 저장`)에 따라 원격 문서까지 일관되게 즉시 저장/업데이트<br>• **Notion 연결·발행 UX 개선:** 4단계 연결 가이드, 토큰/Page ID 클립보드 자동 입력, 연결된 페이지 목록 선택, 기존 페이지 덮어쓰기(100블록 청크 분할 및 404 폴백) / 새 페이지 발행 선택, 첫 발행 시 `.md` 자동 이름 변경 및 7개 언어 리소스/HTML 가이드 동기화 |
| **v1.7.1** | • Command Palette(`Ctrl + K`) 마크다운 미리보기(`Ctrl + Shift + P`) 및 외부 발행(`Ctrl + P`) 단축키 표기 수정<br>• '앱 정보 및 후원' 다이얼로그 버전 표기 단일화 (`TextEdit vX.Y.Z (BuildN)`)<br>• `F6` / `F10` UI 영역 포커스 순환 및 시각적 포커스 하이라이트 구현 (`Esc` 포커스 안내 제거)<br>• `Ctrl + Shift + K` 코드 블록 감싸기 후 `Ctrl + Z` 실행 취소 시 원본 텍스트 및 선택 영역 복원 수정<br>• Diff 뷰어(`Ctrl + D`) `F8` / `Esc` 닫기 단축키 지원<br>• `Y2K` 테마 안내 문구 추가 (7개 언어 `strings.xml`, HTML 사용 설명서, `FEATURES.md`) |
| **v1.7.0** | • **원격 문서 불러오기(Import/Pull):** 기존 외부 발행(`Ctrl+P`)에 등록된 GitHub 저장소 및 Notion 페이지 목록을 조회해 새 탭으로 내려받는 기능 추가 (`파일 → GitHub / Notion에서 불러오기...`)<br>• **원격 GitHub 파일 경로 추적 및 덮어쓰기 방지:** 새 글 발행 시 동일 파일명 충돌 방지(`-HHmmss` 접미사) 및 원격에서 불러온 GitHub 문서 수정 발행 시 원본 경로 업데이트 지원, 플랫폼별 발행 상태 라디오 버튼 분기 정비<br>• **오토페어(Auto-Pair) 설정 연동 및 복구:** 설정(`Ctrl+,`)의 오토페어 토글과 `LargeTextEditorView` 연동, 마크다운 및 코드 언어 괄호·따옴표 자동 닫힘 복구, 한글 IME 조합 보호<br>• **에디터·탐색·단축키 완성도 개선:** 열린 탭이 0개일 때 하단 언어(`PLAIN`) 버튼 선택 시 해당 확장자 새 탭 즉시 생성, 최소 글꼴 크기 하한 완화(`14px`), 사이드바 북마크 단축키(`F2`/`Ctrl+F2`) 동기화, `F1` 단축키 안내에 `Ctrl+B` 추가, 줄 필터링 및 줄 정리 도구 점검 |
| **v1.6.4** | • 확장자별 `Ctrl+Shift+P` 미리보기 분기 개선 (`.md` 마크다운 렌더링 / `.txt` 일반 텍스트 원문 / `.json` 및 코드 파일 고정폭 코드 블록)<br>• 내장 사용 가이드(`시작하기.txt` 및 HTML 사용 설명서 뷰) 개편과 도구 메뉴 · `Ctrl+K` 명령 팔레트 · `F1` 도움말 재오픈 지원<br>• Y2K 테마 구문 강조 및 사용 가이드 텍스트 가시성(전경/배경 대비) 개선<br>• 앱 정보 다이얼로그 내 데이터 무수집 투명형 GitHub Issues 버그 제보/기능 제안 연결 및 선택형 앱 버전 복사 기능 추가 |
| **v1.6.2** | • 앱 정보 및 설정 다이얼로그 내 현재 버전 번호(`BuildConfig.VERSION_NAME` / `VERSION_CODE`) 표시 추가<br>• `Ctrl+T` 테마 순환 고정 및 `Ctrl+Shift+C` 블록 선택 시 복사 충돌 해결·다중 줄 체크박스 일괄 토글 지원<br>• `Ctrl+Shift+K` 코드 블록 단축키 우선순위 정비 및 전체 핵심 기능 JUnit 통합 검증 스위트 추가 |
| **v1.6.1** | • 한글 IME 조합 직후 `*` 등 특수기호 입력 시 앞 한글이 사라지던 버그 수정 및 회귀 테스트 추가<br>• `Ctrl + Shift + P` 마크다운 미리보기 다이얼로그에서 `Enter`만으로 즉시 닫히고 에디터로 포커스 복귀하도록 개선 |
| **v1.6.0** | • 편집기 내 마크다운 인라인 구문 강조 및 자동 쌍 기호 간섭을 제거하여 한글·특수기호 입력 무결성 및 안정성 100% 확보<br>• 마크다운 미리보기(`Ctrl+Shift+P`) 기능 및 단축키 우선 처리 유지 |
| **v1.5.4** | • 마크다운 인라인 구문 강조 및 단축키(`Ctrl+Shift+P` 미리보기) 검증·릴리즈 빌드 갱신 |
| **v1.5.3** | • 마크다운 인라인 구문 강조(`**굵게**`, `*기울임*`, `~~취소선~~`, `` `코드` ``) 토큰화 분리 및 `0..len` 무결성 방어 루프·단위 테스트 추가 |
| **v1.5.2** | • 마크다운(`md`/`markdown`) 인라인 구문 강조(`**굵게**`, `*기울임*`, `` `코드` ``) 개선 및 비정형 문법 입력 시 인덱스 범위 방어 로직 추가 |
| **v1.5.1** | • 다른 이름으로 저장(Save As) 시 `.md`, `.c`, `.py` 등 지정한 확장자가 `.txt` 중복 없이 그대로 저장되도록 수정<br>• Samsung DeX 모드에서 앱 잠금 생체인증(`BiometricPrompt`) 시 휴대전화 본체 화면 안내 오버레이 표시 |
| **v1.5.0** | • 통합 커맨드 팔레트(`Ctrl+K`) 및 도구 메뉴 연동 추가<br>• 인터랙티브 하단 상태바(`[줄/열 \| 인코딩 \| LF/CRLF \| 구문 언어 \| 테마]`) 및 반창 자동 축약 지원<br>• 빈 화면(Empty State) 퀵 런처 추가<br>• 접이식 파일 탐색기 사이드바(`Ctrl+B`, 로컬 SAF 폴더 & WebDAV 트리) 반응형 구현 |
| **v1.4.0** | • 삼성 DeX 멀티윈도우 & 분할 화면(반창) 반응형 레이아웃 적용<br>• 클립보드 자동 수집 스크랩 모드 및 드래그 앤 드롭 텍스트 수신 지원<br>• 외부 공유(`ACTION_SEND`) 수신 시 타임스탬프 옵션 추가<br>• SAF 기반 Google Drive, OneDrive, NAS 원본 파일 직접 열기 및 덮어쓰기 지원 |
| **v1.3.2** | • 문맥 인식 Auto-Pair(코드 6종 / 마크다운 5종 / 일반 텍스트 미적용) 및 설정 토글 추가<br>• 도구 메뉴에 사용자 가이드(`User Guide`) 추가<br>• SAF/사진 선택기 복귀 시 App Lock 오작동 수정 및 화면 꺼짐 보안 유지 |
| **v1.3.1** | • 단축키 도움말(`F1`) 4개 카테고리 개편 및 도구 메뉴 순서 정리<br>• 7개국어 웰컴 탭 동기화 및 후원 링크(`Buy Me a Coffee`) 수정<br>• App Lock 화면 꺼짐(`ACTION_SCREEN_OFF`) 감지 보안 강화 |
| **v1.3.0** | • 생체인증 / 기기 PIN 앱 잠금(`BiometricPrompt`) 도입<br>• 마크다운 스마트 리스트, 서식 단축키(`Ctrl+Shift+C`, `Ctrl+1/2/3`, `Ctrl+Shift+K`) 및 내장 `WebView` 미리보기(`Ctrl+Shift+P`) 추가 |
| **v1.2.0 ~ v1.2.3** | • 7개 언어 다국어(i18n) 지원 및 `CharsetDetector` 인코딩 자동 감지 추가<br>• 외부 Intent(`ACTION_VIEW`/`EDIT`/`SEND`) 처리 및 About/Support 다이얼로그 추가<br>• 릴리스 서명 구성 및 미번역 UI 문자열 현지화 |
| **v1.0.0 ~ v1.1.0** | • 순수 Kotlin + 커스텀 `Canvas` 대용량 에디터 초기 릴리스<br>• 5가지 컬러 테마, Notepad++ 스타일 세션 복원, 정규식 검색/치환, `DiffEngine`, WebDAV 동기화 및 외부 발행 구현 |

전체 기능 명세 및 단축키 기준선은 [FEATURES.md](FEATURES.md)를 참고하세요.

---

## 빌드 및 실행 (PowerShell)

프로젝트 루트 디렉터리에서 아래 명령으로 APK를 빌드합니다.

```powershell
# 디버그 APK 빌드
.\gradlew.bat assembleDebug --console=plain

# 릴리스 APK 빌드
.\gradlew.bat assembleRelease --console=plain
```

### 출력 APK 위치
- **디버그:** `app\build\outputs\apk\debug\T.E.-v1.8.1-debug.apk`
- **릴리스:** `app\build\outputs\apk\release\T.E.-v1.8.1-release.apk`

---

## APK 직접 설치 시 Google Play Protect 안내

GitHub Releases에서 APK 파일을 직접 내려받아 설치(사이드로딩)할 때, 아직 Google Play 스토어에 등록되지 않은 오픈소스 앱의 특성상 기기에 따라 **"안전하지 않은 앱 차단됨 / 인식할 수 없는 개발자"** 안내가 표시될 수 있습니다.

- TextEdit은 광고·추적기·자체 서버가 전혀 없는 **100% 오픈소스 로컬 우선(Local-First)** 앱이며, 모든 소스코드는 이 저장소에 투명하게 공개되어 있습니다.
- 네트워크 권한은 사용자가 직접 WebDAV 또는 외부 발행(`Ctrl+P`)을 실행할 때만 표준 TLS(HTTPS)로 사용되며, 저장된 토큰·비밀번호는 Android `KeyStore`(`AES/GCM`)로 암호화됩니다.
- 안내 창이 표시될 경우 **세부정보 더보기 → 무시하고 설치**를 선택해 안전하게 설치할 수 있습니다.
