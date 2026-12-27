# U.E. (UnlimitedEditor) v2.0.2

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
- **접이식 4모드 파일 탐색기 사이드바 (`Ctrl+\`):** 로컬 SAF 폴더, WebDAV 원격 트리, GitHub 저장소 디렉터리, Notion 계층형 페이지 트리 탐색 및 미설정 시 `[계정 설정 열기]` 버튼 지원 (DeX 전체화면 나란히/반창 오버레이 반응형)

### 3. 검색 및 Diff
- **정규식 검색/치환 (`Ctrl+F` / `Ctrl+H`):** `$1`/`$2` 캡처 그룹 치환 지원
- **줄 필터링 및 새 탭 추출 (`Ctrl+Shift+F`):** 조건에 맞는 줄만 필터링하여 새 탭으로 즉시 추출
- **좌우 비교 및 병합 (`DiffEngine`):** `Ctrl+D`로 실행, 줄 내부 인라인 차이 강조, 유사 줄 자동 정렬, 공백/빈 줄 무시 토글, 세로 차이 위치 미니맵(`가운데`/`좌측`/`숨김` 전환), 줄 단위 인라인 편집(`✎`/탭으로 반대쪽을 보며 즉시 수정 및 통합 Undo/Redo), `↑`/`↓` 블록 이동, `Alt+←`/`→` 좌우 병합, `Ctrl+Z`/`Y` 실행 취소

### 4. 파일, 세션, WebDAV 및 외부 발행
- **Notepad++ 스타일 세션 복원:** 열린 탭, 미저장 초안(`session_drafts`), 커서 및 스크롤 위치 영구 보존
- **SAF 원본 파일 직접 열기 및 덮어쓰기:** 안드로이드 표준 SAF(`ACTION_OPEN_DOCUMENT` / `ACTION_CREATE_DOCUMENT`)를 통해 Google Drive, OneDrive, NAS 등 클라우드 및 외부 저장소 원본 파일 직접 열기·덮어쓰기
- **NAS WebDAV 동기화 (`Ctrl+Shift+O` / `U`):** 원격 디렉터리 탐색, 열기, 저장 및 업로드
- **인쇄 / 내보내기 / 발행 (`Ctrl+P`):** Android 기본 인쇄 / PDF 저장, WordPress 발행 및 서식 포함 HTML 클립보드 복사
- **외부 파일/공유 연결 & 스크랩:**
  - `ACTION_VIEW` / `ACTION_EDIT` / `ACTION_SEND` 수신 및 외부 공유 수신 시 타임스탬프 자동 기록 옵션
  - 클립보드 자동 수집 스크랩 모드 및 드래그 앤 드롭 텍스트 수신 지원

### 5. 마크다운, 보안 및 DeX 단축키
- **마크다운 스마트 필기 & 초경량 미리보기:**
  - `Enter` 스마트 리스트 자동 이어쓰기/탈출(`- [ ] `, `- `, `* `, `1. `) 및 마크다운 줄 맨 앞 `[] ` / `[ ] ` 입력 시 `- [ ] ` 자동 체크박스 치환
  - 서식·테마 단축키: `Ctrl+Shift+C`(체크박스 토글), `Ctrl+1`/`2`/`3`(제목), `Ctrl+Shift+K`(코드 블록), `Ctrl+T`(테마 순환)
  - 내장 `WebView` 미리보기(`Ctrl+Shift+P`): 에디터 테마(다크/라이트)와 연동되는 0 KB 외부 의존성 미리보기
- **생체인증 / 기기 PIN 앱 잠금 (`BiometricPrompt`):**
  - 앱 실행 및 백그라운드 복귀 시 잠금 화면 오버레이로 열린 탭과 초안 보호 (설정에서 On/Off 가능)
  - 시스템 파일 선택기(SAF/사진 선택기) 복귀 예외 처리 및 화면 꺼짐(`ACTION_SCREEN_OFF`) 감지 보안 강화
- **삼성 DeX & 하드웨어 키보드 단축키:** `Ctrl+방향키`, `Ctrl+Shift+방향키`, `Ctrl+Backspace/Delete`, `F10`, `F1` 등

---

## 버전별 업데이트 이력 (v1.0.0 ~ v2.0.2)

| 버전 | 주요 변경 사항 |
| :--- | :--- |
| **v2.0.2** | • **`Ctrl+P` 인쇄 / PDF 저장 도입 & 다이얼로그 정비:** `PrintManager` + `WebView` 기반 인쇄/PDF 저장을 추가하고 `Print / Export / Publish` 메뉴를 3종(인쇄/PDF · WordPress · HTML 클립보드 복사)으로 정리<br>• **인쇄 무반응 및 `Can print only from an activity` 오류 수정:** Detached `WebView`의 `view.post` 미실행을 메인 `Looper` 게시(`Handler(Looper.getMainLooper()).post`)로 수정하고, 비시스템 언어(`createConfigurationContext`) 환경에서 `MainActivity.getSystemService(Context.PRINT_SERVICE)`를 원본 Activity 컨텍스트로 위임 및 `ContextWrapper` 언래핑(`resolveActivity`)·예외/미지원 원인 알림 추가<br>• **인쇄/PDF 잘림 방지 CSS & `PrintAttributes` 보강:** `@page { margin: 15mm; }`, `@media print` 흰 배경(`#ffffff`)/검은 글씨(`#111111`) 강제, 긴 코드·텍스트·URL 줄바꿈(`pre-wrap`, `overflow-wrap: anywhere`, `word-break: break-word`) 및 `table-layout: fixed`·이미지 `max-width: 100%` 적용, 표준 여백(`591 mils`) 및 로케일 기반 A4/Letter 자동 선택<br>• **4탭 외부 계정/서버 설정 테스트 연동 & 동기화:** `WebDAV · GitHub · Notion · WordPress` 실시간 연결 테스트와 사이드바 미설정 탭 연동, 7개 언어 `strings.xml`/HTML 가이드 동기화 및 회귀 테스트 확충 |
| **v2.0.1** | • **월간일정표 영문 일정 조기 등록 버그 수정:** 마크다운 월간일정표(`te-mode: monthly`) 상단 표 입력 시 띄어쓰기·짧은 멈춤(650ms 디바운스)만으로 일정이 조기 등록·링크 치환되던 문제를 수정(Enter·셀/줄 이탈·저장/미리보기 시점에만 동기화, 하단 상세 400ms 디바운스 유지) |
| **v2.0.0** | • **앱 표시 이름 `U.E.` 리브랜딩 & 어댑티브 아이콘 개편:** 7개 언어 `strings.xml`·HTML 사용 설명서·`AndroidManifest.xml` 표시 이름을 `U.E.`로 통일(`applicationId` 및 `T.E.-vX.Y.Z-release.apk` 파일명 규칙 유지)하고 어댑티브 런처 아이콘을 개선<br>• **8종 스마트 마크다운 템플릿 (`MarkdownTemplates.kt`) & 인터랙티브 미리보기:** 빈 화면 빠른 시작·`파일 > 템플릿으로 새 파일...`·`Ctrl+K`에서 `일기장`(D-Day 자동 계산)·`주간일정표`(행 확장+클릭 취소선)·`월간일정표`(달력 요약 링크)·`회의록`(`@담당자` 액션 아이템 양방향 동기화)·`독서노트`(진행률·완독일·별점)·`회고`(KPT+자가 점검 평균/SVG 차트)·`체크리스트`(필수 게이트 `READY`)·`포모도로`(60분 블록/세션/시계·고양이 SVG) 지원 및 미리보기 `[원문 편집]`·YAML `te-sync: true` 숨김 지원<br>• **슬래시 명령 팝업 (`SlashCommandProvider.kt` / `/`):** `MARKDOWN`(`/h1`~`/h3`, `/todo`, `/note`, `/tip`, `/warn`, `/table`, `/code`, `/date`) · `KOTLIN_JAVA`(`/fun`, `/class`, `/if`, `/for`, `/try`) · `JSON`(`/obj`, `/arr`) · `HTML_XML`(`/div`, `/a`, `/img`, `/table`) 4개 언어에서 `/` 단독 입력 시 즉시 스니펫 삽입 (`PLAIN` 및 기타 언어 비개입)<br>• **UI·편집·Diff 반응형 고도화:** 600dp 이하 Diff 세로 상하 분할(동기화 스크롤) 및 Diff 키보드 탐색/편집 강화, 언어별 동적 폰 터치 퀵바(주석 토글·타임스탬프·괄호 쌍), 도구 그리드 메뉴 개편, 탭 이름 변경 시 확장자/문법 빠른 선택 추가<br>• **원격 저장 충돌 방지 & 인코딩 데이터 보호:** Notion 미지원/중첩 블록 포함 시 덮어쓰기 차단, GitHub 원격 충돌 및 WebDAV HTTP `412` 충돌 감지, WebDAV 비암호화 HTTP 경고, 저장 인코딩으로 표현 불가 문자 감지 시 UTF-8 전환 안내 다이얼로그 추가<br>• **7개 언어 리소스·가이드 동기화 & 회귀 테스트 대폭 확충:** 7개 언어 `strings.xml`·`guide_*.html` 전면 동기화(하드코딩 UI 한글 0건) 및 `FullFeatureVerificationTest.kt` 단위 테스트 대폭 보강 |
| **v1.8.6** | • **Diff 뷰어 줄 단위 인라인 편집:** 좌/우 줄 탭(또는 `✎`)으로 반대쪽을 보며 하단 인라인 편집 바에서 즉시 수정(빈 패딩 줄 삽입 안전 처리, 차이·인라인 하이라이트·미니맵 실시간 재계산, 병합 작업과 통합된 `Ctrl+Z`/`Y` Undo/Redo)<br>• **마크다운 체크박스 자동 치환:** `Lang.MARKDOWN` 모드에서 줄 맨 앞 `[] ` / `[ ] ` 입력 시 `- [ ] `로 자동 치환(들여쓰기 보존, 단일 Undo, 한글 IME 조합 보호, `Lang.PLAIN` 등 타 언어 미개입)<br>• **GitHub(`[G]`) · Notion(`[N]`) 탭 새로고침(`Ctrl+R`/`F5`) 및 Notion 발행 UX 개선:** 원격 탭 원본 재로딩 분기 지원, Notion 발행(`Ctrl+P`) 버튼 연타 중복 방지·진행 문구 정확화·성공 시 다이얼로그 즉시 닫힘 및 업데이트/신규 발행 구분 토스트 표시<br>• **`UpdateChecker` 언어별 릴리즈 노트 & 마크다운 서식 렌더링:** 앱 언어별 섹션(`KR`/`EN` 등) 자동 추출, 헤더·굵게·인라인 코드·리스트 `Spannable` 변환 및 `ScrollView` 스크롤 지원<br>• **Soft Material / Zen Round UI 다듬기 & 4단계 모듈 분리:** 6종 테마 호환 알약형 활성 탭·둥근 칩/입력창·부드러운 `1dp` 구분선 적용 및 `MainActivity.kt`를 `EditorDialogs` · `RemoteStorageController` · `TabSessionManager` · `MainChromeController`로 분리(7,799줄 → 3,416줄)<br>• **외부 계정 / 서버 설정 4탭 통합 & 어댑티브 런처 아이콘:** `WebDAV · GitHub · Notion · WordPress` 계정을 단일 4탭 다이얼로그로 통합(`도구` 메뉴·`Ctrl+K` 중복 제거)하고, 순수 VectorDrawable 기반 어댑티브 런처 아이콘(시안 3 Diff & Paper Card, 모노크롬 포함) 적용 |
| **v1.8.5** | • **Zen Minimal 1줄 통합 헤더 & 4분류 통합 메뉴:** 상단 헤더와 탭 바를 1줄로 병합(좌측 `≡` + DeX 전용 하단 초소형 `8sp` `F10` 캡션 + 중앙 가변 전체 폭 가로 스크롤 멀티탭 바, 우측 중복 아이콘 제거)하고 최상위 메뉴를 `파일`·`편집`·`탐색`·`도구` 4분류로 통일(`설정`·`구문 강조 언어`·`줄바꿈 변환`을 `도구`에 편입, `파일 탐색기`를 `파일`에 편입, 호버 툴팁 적용)<br>• **GitHub Releases 업데이트 확인 (`UpdateChecker`):** 24시간 주기 자동 업데이트 확인 설정·특정 버전 건너뛰기 및 앱 정보 내 수동 업데이트 확인 추가<br>• **`F1` 도움말 단일화·`Ctrl+K` 팔레트 정리·단축키 정합성 수정:** `F1` 다이얼로그를 7개 언어 `R.string.shortcut_help_body`(명시적 `\n` 줄바꿈·굵은 섹션 헤더)로 단일화, `Ctrl+K` 중복(`webdav_open`, `find`/`replace`) 정리 및 핵심 10종 추가, `Ctrl+T`(테마 순환)·`Ctrl+I / Ctrl+Shift+G`(문서 통계)·`Ctrl+Shift+I`(비트마스크 검사) 통일, `F6`/`Shift+F6` 포커스 순환 및 Diff 상단 툴바 `다시 실행(Redo)` 버튼 추가<br>• **DeX ↔ 폰 전환 스케일 버그 수정 & 7개 언어 동기화:** `reapplyDynamicBarMetrics()`로 모드 전환 시 `F10` 캡션(`8sp`)·하단 상태바(`12sp`/`11sp`) 글자 확대 버그 수정, 폰 세로 화면 상태바 `syntaxText` 상시 노출, 7개 언어 `strings.xml`·HTML 사용 설명서 동기화 및 회귀 테스트 보강 |
| **v1.8.4** | • **Notion 코드 블록 언어 보존 & 계층 트리·실시간 동기화:** 업로드(`mapNotionCodeLang`)·다운로드 양방향 `mermaid`/주요 언어 태그 보존, `POST /v1/search` 전체 페이지네이션 및 32자리 Hex ID 정규화, 4칸 공백+`└ ` 계층 트리(`formatNotionTreePrefix`, 최대 5단계) 통일, 저장·발행·이름 변경·삭제 직후 사이드바 낙관적 캐시 즉시 반영 및 `800ms` 지연 재조회<br>• **상단 탭 바 저장소 출처 배지:** WebDAV(`[W]`), Notion(`[N]`), GitHub(`[G]`) 배지를 `tab.title` 원본 변경 없이 표시 전용 접두어로 렌더링(`TruncateAt.MIDDLE`에서도 배지·수정 표시 `●` 유지)<br>• **4모드 사이드바 원격 파일 관리 & 교차 저장소 저장:** `SAF`·`WebDAV`·`GitHub`·`Notion` 파일 이름 변경·삭제(`⋮`/롱클릭) 및 하단 `[현재 선택 저장소에 저장]`(교차 저장소 확인 다이얼로그) 지원<br>• **IME·편집·UI 완성도 개선:** 한글/영문 조합 삭제 후 재입력 부활 방지 및 특수기호 입력 보호, `Shift+Tab` 내어쓰기·`Shift+클릭` 범위 선택·마크다운 인용문(`>`) 자동 이어쓰기, `.txt`/무확장자 `PLAIN` 고정, `DESIGN.md` 기반 `EditorTheme` 시맨틱 컬러 토큰·DeX/폰 반응형 보정 및 7개 언어 리소스/가이드 동기화 |
| **v1.8.3** | • **4모드 사이드바 탐색기 (`Ctrl+B`):** 기존 `SAF(로컬)` · `WebDAV`에 `GitHub` · `Notion` 원격 탐색 탭을 추가하고 새로고침(`↻`), 미설정 시 `[계정 설정 열기]` 안내 버튼, GitHub/Notion 중복 탭 열기 방지 및 `Ctrl+S` 출처 바인딩 연결<br>• **에디터 본문 두 손가락 핀치 줌 (`LargeTextEditorView`):** `ScaleGestureDetector` 기반 부드러운 글꼴 확대/축소(`1px` 미만 미세 떨림 무시, 최소/최대 크기 제한 및 `EditorSettings` 저장, 단일 손가락 터치·스크롤·선택 보존)<br>• **폰 터치 모드 하단 `quickBar` 슬림 배치:** 한 화면 폭에 맞추어 슬림 패딩/마진(`12sp`) 및 전체 명칭 `contentDescription` 적용 (1페이지 `[⌨]` 11개 액션 약어 버튼, 2페이지 `[⚡]` `Home`/`End`·`←→↑↓` 우선 배치)<br>• **전역 다국어(i18n) 리소스 전수 추출 및 7개 언어 동기화:** 8개 핵심 Kotlin 파일의 하드코딩 UI 문자열을 `strings.xml`로 일괄 치환(하드코딩 UI 한글 **0건**), 7개 언어 `strings.xml` **591개 키** 및 HTML 가이드 동기화, `switchToTab()` 정리 및 회귀 단위 테스트 추가 |
| **v1.8.2** | • **Diff 줄 내부 인라인 차이 하이라이트:** 수정(`CHANGED`) 행에서 공통 접두사·공통 접미사 사이의 실제 변경 구간만 더 진한 배경색(`BackgroundColorSpan`)으로 추가 강조<br>• **Diff 공백 무시 & 빈 줄 무시 토글:** 상단 툴바에 `[공백 무시]` / `[빈 줄 무시]` 토글을 추가하고, 활성화 시 해당 차이를 흐린 회색(`IGNORED`)으로 표시하며 차이 블록 카운트·`↑/↓` 이동·병합 대상에서 제외<br>• **차이 블록 내 유사 줄 자동 정렬 (`Align Similar Lines`):** 다중 줄 변경 블록 내부에서 문자 유사도(공통 접두/접미 + LCS 비율)가 높은 좌·우 줄끼리 같은 수평 행에 맞물리도록 빈 패딩 줄 배치<br>• **세로 차이 위치 미니맵 바 (`DiffLocationMinimapView`) 및 위치 전환:** 전체 정렬 행 대비 수정(노랑)·추가(초록)·삭제(빨강)·선택 블록(파랑 테두리)과 실시간 스크롤 뷰포트를 `16dp` 세로 막대로 렌더링하고 터치/드래그로 즉시 이동, 상단 버튼으로 위치(`가운데` → `좌측` → `숨김`) 전환 및 `EditorSettings` 저장<br>• **7개 언어 리소스·가이드 동기화 및 회귀 테스트 추가:** 7개 언어 `strings.xml` / HTML 사용 설명서 동기화 및 인라인 구간·공백/빈 줄 무시·유사 줄 정렬·미니맵 Y좌표 매핑 단위 테스트 추가 |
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
- **디버그:** `app\build\outputs\apk\debug\T.E.-v2.0.2-debug.apk`
- **릴리스:** `app\build\outputs\apk\release\T.E.-v2.0.2-release.apk`

---

## APK 직접 설치 시 Google Play Protect 안내

GitHub Releases에서 APK 파일을 직접 내려받아 설치(사이드로딩)할 때, 아직 Google Play 스토어에 등록되지 않은 오픈소스 앱의 특성상 기기에 따라 **"안전하지 않은 앱 차단됨 / 인식할 수 없는 개발자"** 안내가 표시될 수 있습니다.

- U.E.는 광고·추적기·자체 서버가 전혀 없는 **100% 오픈소스 로컬 우선(Local-First)** 앱이며, 모든 소스코드는 이 저장소에 투명하게 공개되어 있습니다.
- 네트워크 권한은 사용자가 직접 WebDAV 또는 외부 발행(`Ctrl+P`)을 실행할 때만 표준 TLS(HTTPS)로 사용되며, 저장된 토큰·비밀번호는 Android `KeyStore`(`AES/GCM`)로 암호화됩니다.
- 안내 창이 표시될 경우 **세부정보 더보기 → 무시하고 설치**를 선택해 안전하게 설치할 수 있습니다.
