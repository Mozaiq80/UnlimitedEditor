# UnlimitedEditor (TextEdit) — Implemented Features & Shortcuts Baseline

이 문서는 `UnlimitedEditor` (`TextEdit`) `v1.8.4` (`T.E.-v1.8.4-release.apk`)의 현재 구현된 모든 기능, UI 메뉴 구성, 키보드 단축키, DeX/멀티윈도우 기능을 고정하는 기준선(Baseline)입니다.

---

## 1. 핵심 아키텍처 및 모듈 구성

- `LargeTextEditorView.kt`: 커스텀 `Canvas` 기반 텍스트 렌더링, $O(1)$ 라인 래핑(Line-Wrap) 가상화, 스크롤/두 손가락 핀치 줌(`ScaleGestureDetector`), 커서/선택, Undo/Redo, 마크다운 스마트 리스트 및 단축키 처리
- `MainActivity.kt`: 멀티탭 관리, 메뉴바/툴바/상태바, Command Palette(`Ctrl+K`), 검색/치환, 줄 필터, 북마크, Diff 비교, 설정, 생체인증 앱 잠금, 드래그 앤 드롭, DeX 포커스/단축키(`dispatchKeyEvent`)
- `EditorSettings.kt`: `SharedPreferences` 기반 설정 영속화 (테마, 폰트, 글자 크기, 줄 간격, 줄바꿈, 줄번호, 공백 표시, 구문 강조, 자동 들여쓰기, 괄호 자동 닫기, 탭 너비, 인코딩, CRLF, 세션 복원, 언어, 앱 잠금, Diff 미니맵 위치, WebDAV, 외부 발행)
- `EditorModels.kt`: 탭(`EditorTab`), 북마크, 최근 파일 등 데이터 모델
- `SyntaxHighlighter.kt`: 확장자 기반 구문 강조 (Kotlin/Java/JS/TS/Python/JSON/XML/HTML/Markdown/C/C++ 등)
- `CharsetDetector.kt`: 다중 문자 인코딩 감지 및 변환 (UTF-8, UTF-16LE/BE, EUC-KR, CP949, Shift_JIS, ISO-8859-1 등)
- `DiffEngine.kt`: WinMerge 스타일 라인 단위 Diff 및 양방향 병합(Merge), 줄 내부 인라인 차이 강조, 공백/빈 줄 무시 토글, 유사 줄 자동 정렬, 세로 차이 위치 미니맵 바(`DiffLocationMinimapView`) 및 위치 전환(`가운데`/`좌측`/`숨김`)
- `WebDavClient.kt`: WebDAV 서버 파일 탐색, 열기, 저장/업로드
- `MarkdownConverter.kt`: 마크다운 HTML 변환 및 WebView 미리보기 (GFM 표·취소선·자동 URL·체크박스, GitHub/Obsidian 콜아웃, YAML Frontmatter, Mermaid 다이어그램 및 Colab/LaTeX 수식 조건부 렌더링)
- `PublishManager.kt`: 외부 플랫폼 발행 (WordPress, GitHub Pages/Repo, Notion, HTML 내보내기) 및 GitHub / Notion 원격 불러오기(Import/Pull)
- `FileExplorerSidebar.kt`: 4모드 사이드바 파일 탐색기 (`Ctrl+B` — `SAF` / `WebDAV` / `GitHub` / `Notion`)
- `CommandPalette.kt`: 명령 팔레트 (`Ctrl+K`)

---

## 2. UI 메뉴 및 툴바 구성

- **상단 메뉴바 (`menuBar`)**: 파일, 편집, 검색, 보기, 도구, 설정 등
- **빠른 실행 바 (`quickBar`)**: 폰 터치 모드 슬림 1줄 2페이지 토글(`[⌨]` 11개: 저장·실행취소·다시실행·선택·복사·붙여넣기·스크랩·찾기·미리보기·발행 ↔ `[⚡]` 12개: `Home`/`End`·`←→↑↓`·`Tab`/`Esc`·`` ` ``/`#`/`-`)과 DeX/외부 디스플레이/태블릿 하드웨어 키보드 모드 1줄 데스크톱 보조 키 구성 자동 분기 및 `onConfigurationChanged` 즉시 갱신
- **탭 바**: 멀티탭 전환, 닫기, 새 탭, 비저장 탭 세션 자동 유지/복원
- **사이드바**: 4모드 파일 탐색기 (`FileExplorerSidebar`: `SAF` / `WebDAV` / `GitHub` / `Notion`)
- **하단 상태바**: 현재 줄/열, 문자 인코딩(`encodingText`), 줄바꿈(LF/CRLF), 글자 수/줄 수 통계

---

## 3. 전체 키보드 단축키 표

### 3.1 전역 & DeX 포커스 / 탐색 (`MainActivity.dispatchKeyEvent`)

| 단축키 | 동작 |
| --- | --- |
| `F1` | 단축키 도움말 다이얼로그 표시 |
| `F10` | 에디터 ↔ 메뉴바 포커스 전환 |
| `Ctrl + ,` | 설정 다이얼로그 열기 |
| `Ctrl + K` | Command Palette 열기 |

### 3.2 파일, 탭 & 클라우드 (`MainActivity.dispatchKeyEvent`)

| 단축키 | 동작 |
| --- | --- |
| `Ctrl + N` | 새 빈 탭 |
| `Ctrl + O` | 파일 열기 |
| `Ctrl + Shift + O` | WebDAV 브라우저 열기 (불러오기) |
| `Ctrl + R` / `F5` | 디스크에서 다시 불러오기 (Reload) |
| `Ctrl + Shift + R` | 최근 파일 목록 |
| `Ctrl + S` | 저장 |
| `Ctrl + Shift + S` | 다른 이름으로 저장 |
| `Ctrl + Shift + U` | WebDAV 업로드 (저장) |
| `Ctrl + P` | 외부 발행 (WordPress / GitHub / Notion / HTML) |
| `Ctrl + Shift + P` | 마크다운 WebView 미리보기 |
| `Ctrl + W` | 현재 탭 닫기 |
| `Ctrl + Q` | 앱 종료 |
| `Ctrl + Tab` / `Ctrl + Shift + Tab` | 다음 탭 / 이전 탭 전환 |

### 3.3 편집, 검색 & 필터 (`MainActivity.dispatchKeyEvent`)

| 단축키 | 동작 |
| --- | --- |
| `Ctrl + Z` | 실행 취소 (Undo) |
| `Ctrl + Y` / `Ctrl + Shift + Z` | 다시 실행 (Redo) |
| `Ctrl + M` | 선택 모드 토글 |
| `Ctrl + A` / `C` / `X` / `V` | 전체 선택 / 복사 / 잘라내기 / 붙여넣기 |
| `Ctrl + Shift + I` | 이미지 삽입 (사진 선택기) |
| `Ctrl + F` / `Ctrl + H` | 찾기 및 바꾸기 (정규식 지원) |
| `Ctrl + Shift + F` | 줄 필터 (일치하는 줄 새 탭으로 추출) |
| `Ctrl + G` | 줄/열로 이동 |

### 3.4 북마크, Diff, 보기 & 도구 (`MainActivity.dispatchKeyEvent`)

| 단축키 | 동작 |
| --- | --- |
| `Ctrl + B` | 파일 탐색기 사이드바 토글 |
| `Ctrl + Shift + B` | 북마크 목록 다이얼로그 |
| `F2` / `Shift + F2` | 다음 / 이전 북마크 이동 |
| `Ctrl + D` | 나란히 Diff 비교 및 병합 |
| `Ctrl + I` | 문서 통계 |
| `Ctrl + E` | 문자 인코딩 전환 |
| `Ctrl + T` | 테마 순환 (Jota Light / Mint Paper / Sepia / Dark / E-Ink / Console Chrome Y2K) |
| `Ctrl + L` | 줄번호 표시 토글 |
| `Ctrl + =` / `Ctrl + +` / `Ctrl + Numpad +` | 글꼴 크기 확대 (`+4f`) |
| `Ctrl + -` / `Ctrl + Numpad -` | 글꼴 크기 축소 (`-4f`) |
| `Ctrl + 0` / `Ctrl + Numpad 0` | 글꼴 크기 기본값 초기화 (`42f`) |

### 3.5 에디터 내 커서/편집/마크다운 (`LargeTextEditorView.onKeyDown`)

| 단축키 | 동작 |
| --- | --- |
| `Ctrl + ←` / `Ctrl + →` | 단어 단위 커서 이동 (`Shift` 조합 시 선택 확장) |
| `Ctrl + Backspace` / `Ctrl + Delete` | 이전 단어 삭제 / 다음 단어 삭제 |
| `Ctrl + Home` / `Ctrl + End` | 문서 맨 처음 / 맨 끝 이동 (`Shift` 조합 시 선택 확장) |
| `Home` / `End` | 줄 처음 / 줄 끝 이동 (`Shift` 조합 시 선택 확장) |
| `PageUp` / `PageDown` | 페이지 단위 이동 (`Shift` 조합 시 선택 확장) |
| `Ctrl + Shift + C` | 마크다운 체크박스 토글 (`- [ ]` / `- [x]`) |
| `Ctrl + 1` / `2` / `3` | 마크다운 제목 토글 (`#` / `##` / `###`) |
| `Ctrl + Shift + K` | 선택 영역 코드 블록(```` ``` ````) 감싸기 |
| `Volume Up` / `Volume Down` | 볼륨 키 스크롤 (설정 활성화 시) |

### 3.6 Diff 뷰어 내 단축키 (`MainActivity`)

| 단축키 | 동작 |
| --- | --- |
| `↑` / `↓` | 이전 / 다음 Diff 블록 이동 |
| `←` / `→` | 활성 Diff 블록 병합 (오른쪽→왼쪽 / 왼쪽→오른쪽) |
| `Ctrl + Z` / `Ctrl + Y` | Diff 병합 실행 취소 / 다시 실행 |
| `F8` / `Esc` | Diff 뷰어 종료 / 닫기 |

---

## 4. DeX, 멀티윈도우 & 보안 기능

- **Samsung DeX 최적화**: 마우스 휠 스크롤, 우클릭 컨텍스트 메뉴, `F10` 에디터↔메뉴바 포커스 전환, 멀티윈도우 창 크기 조절 대응
- **화면 분할 스크랩 모드**: 외부 앱/텍스트 드래그 앤 드롭 수신 및 타임스탬프 추가 옵션
- **생체인증 앱 잠금**: `BiometricPrompt` / 기기 PIN 인증을 통한 탭/노트 보호
- **다국어 지원 (7개 언어)**: English(`values`), 한국어(`values-ko`), Español(`values-es`), Português(`values-pt`), 简体中文(`values-zh-rCN`), 繁體中文(`values-zh-rTW`), 日本語(`values-ja`)
- **6가지 컬러 테마**: `Jota Light`, `Mint Paper`, `Sepia`, `Dark`, `E-Ink`, `Console Chrome (Y2K)` (고대비 구문 강조 팔레트 포함)
- **내장 HTML 사용 설명서 (`WebView`) & `시작하기.txt` 재오픈**: 도구 메뉴, `Ctrl+K` 명령 팔레트, `F1` 단축키 도움말에서 언제든 호출 (7개 언어 현지화, 다크/라이트 테마 대응, `javaScriptEnabled = false`)
- **투명한 프라이버시 보호 피드백**: 앱 정보 다이얼로그 내 데이터 무수집 GitHub Issues 연결 및 선택형 앱 버전 복사
- **외부 발행 (`Ctrl+P`)**: WordPress, GitHub, Notion 직접 발행 (표준 TLS HTTPS 통신, Android `KeyStore` 기반 토큰/비밀번호 암호화 및 UI 마스킹 보호, 플랫폼별 동적 연결 테스트 및 입력 힌트/가이드 제공)

---

## 5. v1.8.4 변경 내역

- Notion 코드 블록 `language` 양방향 보존(`MarkdownConverter.mapNotionCodeLang`의 `mermaid`/주요 언어 매핑 및 `PublishManager.notionBlocksToMarkdown`의 `null`/`plain text` 방어 복원)
- Notion `POST /v1/search` 전체 페이지네이션(`has_more`/`next_cursor`, `archived`/`in_trash` 제외), 32자리 Hex ID 정규화, 순환 방지 `visited` 집합 및 4칸 공백+`└ ` 계층 트리(`formatNotionTreePrefix`, 최대 5단계) 전 표시부 통일
- Notion 저장·발행·이름 변경·삭제 직후 사이드바 낙관적 캐시 즉시 갱신(`applyOptimisticNotionUpsert`/`Delete`, `reconcileNotionPagesWithPending`) 및 `800ms` 지연 재조회 연결
- 상단 탭 바 저장소 출처 배지(`[W]` WebDAV / `[N]` Notion / `[G]` GitHub) 표시 전용 접두어 렌더링(`tab.title` 원본 불변, `TruncateAt.MIDDLE`에서도 배지·수정 표시 `●` 유지)
- 4모드 사이드바(`SAF`/`WebDAV`/`GitHub`/`Notion`) 원격 파일 이름 변경·삭제(`⋮`/롱클릭) 및 하단 `[현재 선택 저장소에 저장]`(교차 저장소 확인 다이얼로그) 지원
- 한글/영문 조합 삭제 후 재입력 부활 방지·특수기호 입력 보호, `Shift+Tab` 내어쓰기·`Shift+클릭` 범위 선택·마크다운 인용문(`>`) 자동 이어쓰기, `.txt`/무확장자 `PLAIN` 고정, `DESIGN.md` 기반 `EditorTheme` 시맨틱 컬러 토큰·DeX/폰 반응형 보정 및 7개 언어 리소스/가이드 동기화

## 6. v1.8.3 변경 내역

- `Ctrl + B` 사이드바 탐색기(`FileExplorerSidebar.kt`, `MainActivity.kt`)를 `SAF(로컬)` · `WebDAV` · `GitHub` · `Notion` 4개 탭으로 확장하고 상단 새로고침(`↻`), 미설정 시 `[계정 설정 열기]` 안내 버튼, GitHub/Notion 중복 탭 열기 방지 및 `Ctrl + S` 출처 바인딩 연결
- `LargeTextEditorView.kt`에 두 손가락 핀치 줌(`ScaleGestureDetector`, `1px` 미만 미세 떨림 무시, 최소/최대 크기 제한, `EditorSettings` 영속화, 한 손가락 스크롤/커서/선택 보존) 구현
- 폰 터치 모드 하단 `quickBar` 1·2페이지 슬림 배치(1페이지 `[⌨]` 11개 약어 버튼, 2페이지 `[⚡]` `Home`/`End`·`←→↑↓` 우선 배치, 전체 명칭 `contentDescription` 연결; DeX/하드웨어 키보드 모드 레이아웃 유지)
- 8개 핵심 Kotlin 파일(`MainActivity.kt`, `PublishManager.kt`, `DiffEngine.kt`, `EditorModels.kt`, `CharsetDetector.kt`, `LargeTextEditorView.kt`, `WebDavClient.kt`, `MarkdownConverter.kt`) 잔여 하드코딩 UI 문자열 전수 추출(하드코딩 UI 한글 0건) 및 7개 언어 `strings.xml` **591개 키** · HTML 가이드 동기화, `switchToTab()` 정리 및 단위 테스트 추가

## 7. v1.8.2 변경 내역

- Diff 뷰어(`Ctrl + D`) 수정(`CHANGED`) 행에서 공통 접두사·접미사 사이의 실제 변경 구간만 더 진한 배경색(`BackgroundColorSpan`)으로 강조하는 줄 내부 인라인 차이 하이라이트 적용
- Diff 상단 툴바에 `[공백 무시]` 및 `[빈 줄 무시]` 토글 추가 (정규화 후 해당 차이를 흐린 회색 `IGNORED` 행으로 표시하고 차이 블록 카운트·`↑/↓` 이동·병합 대상에서 제외)
- 다중 줄 차이 블록 내부에서 문자 유사도(공통 접두/접미 + LCS 비율)가 높은 좌·우 줄을 같은 수평 행에 맞물리도록 빈 패딩 줄을 배치하는 유사 줄 정렬(`Align Similar Lines`) 구현
- `16dp` 세로 차이 위치 미니맵 바(`DiffLocationMinimapView`, 수정=노랑/추가=초록/삭제=빨강/선택 블록=파랑 테두리 + 실시간 스크롤 뷰포트 + 터치/드래그 즉시 스크롤 이동) 및 상단 위치 전환 버튼(`가운데` → `좌측` → `숨김`, `EditorSettings` 저장) 구현
- 7개 언어 `strings.xml`·HTML 사용 설명서 동기화 및 `FullFeatureVerificationTest.kt`에 인라인 구간/공백·빈 줄 무시/유사 줄 정렬/미니맵 Y좌표 매핑 단위 테스트 추가
- 중복 포커스 단축키 `F6` 제거 및 `F10` 에디터↔메뉴바 단일 포커스 전환(복귀 시 테마 배경색 유지) 정리, `Esc`/`Back` 메인 화면 이탈 차단 및 `Ctrl+A` 선택 해제, 줄 이동(`Ctrl+G`) `Enter` 즉시 이동 수정
- `MarkdownConverter.kt` GitHub(GFM) 표·취소선·체크박스·자동 URL·콜아웃(`[!NOTE]`~`[!CAUTION]`)·YAML Frontmatter 및 `mermaid` 다이어그램·Colab/LaTeX 수식(`$$...$$`/`$...$`) 조건부 WebView 렌더링 지원 추가

## 8. v1.8.1 변경 내역

- 폰 터치 모드 하단 빠른 실행 바(`quickBar`) 1줄 2페이지 토글(`[⌨]` 액션 세트 ↔ `[⚡]` 방향키·`Tab`/`Esc`/`Home`/`End`·`` ` ``/`#`/`-` 세트) 구현 및 폰 화면 오판별 방지(`smallestScreenWidthDp < 600`) 보정
- Notion 상하위 계층(`parent.page_id`) 트리 정렬 표시(`└ ` 들여쓰기), 발행(`Ctrl+P`) 시 대상 상위 페이지 선택 드롭다운, 기본 카테고리 폴더 자동 생성 버튼 추가
- 외부 발행 토큰·비밀번호 UI 평문 노출/복사 차단(`•••••••• (저장됨)` 힌트, 빈 칸 저장 시 기존 값 유지, 미저장 시에만 Notion 클립보드 자동 입력), Android `KeyStore`(`AES/GCM/NoPadding`) 암호화 저장/자동 마이그레이션 적용, `PublishManager` SSL 우회 제거 및 Android 표준 TLS 검증 적용
- 7개 언어 HTML 사용 설명서(Notion 연동 절차 최신화, 다중 기기 계정 공유 및 GitHub APK 직접 설치 시 Play Protect 안내 Q&A) 및 `strings.xml` 동기화

## 9. v1.8.0 변경 내역

- 폰 터치 모드와 Samsung DeX / 외부 디스플레이 / 하드웨어 키보드 모드 간 하단 `quickBar` 자동 분리(`semDesktopModeEnabled`, `displayId != DEFAULT_DISPLAY`, `HARDKEYBOARDHIDDEN_NO`) 및 `onConfigurationChanged` 즉시 재빌드
- 통합 저장 라우팅(`Ctrl+S` / 저장 버튼): 탭 출처 우선순위(`SAF → WebDAV → GitHub → Notion → 다른 이름으로 저장`) 지원
- Notion 연결 및 발행 UX 개선: 4단계 연결 가이드, 토큰/Page ID 클립보드 자동 입력, 연결된 페이지 목록 선택, 기존 페이지 덮어쓰기(100블록 청크 분할 및 404 폴백) / 새 페이지 발행 선택, 첫 발행 시 `.md` 자동 이름 변경 및 7개 언어 리소스/HTML 가이드 동기화

## 10. v1.7.1 변경 내역

- Command Palette(`Ctrl + K`) 마크다운 미리보기(`Ctrl + Shift + P`) 및 외부 발행(`Ctrl + P`) 단축키 표기 수정
- '앱 정보 및 후원' 다이얼로그 버전 표기 단일화 (`TextEdit vX.Y.Z (BuildN)`)
- `F6` / `F10` UI 영역 포커스 순환 및 시각적 포커스 하이라이트 구현 (`Esc` 포커스 안내 제거)
- `Ctrl + Shift + K` 코드 블록 감싸기 후 `Ctrl + Z` 실행 취소 시 원본 텍스트 및 선택 영역 복원 수정
- Diff 뷰어(`Ctrl + D`) `F8` / `Esc` 닫기 단축키 지원
- `Y2K` 테마 안내 문구 추가 (7개 언어 `strings.xml`, HTML 사용 설명서, `FEATURES.md`)
