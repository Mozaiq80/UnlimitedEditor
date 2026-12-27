# UnlimitedEditor (U.E.) — Regression Baseline (`FEATURES.md`)

> 목적: `UnlimitedEditor` (`U.E.`) **`v2.0.0`** (`T.E.-v2.0.0-release.apk`)의 현재 구현된 기능, UI 구조, 키보드 단축키를 고정하는 **내부 회귀 방지 기준선(Baseline)**입니다.  
> 수정 작업 전후로 기존 항목이 삭제·변형되거나 지시 외 기능이 임의 추가되지 않았는지 대조하는 용도로만 사용합니다.

---

## 1. 핵심 아키텍처 및 모듈

- **`LargeTextEditorView.kt`**: 커스텀 `Canvas` 렌더링, $O(1)$ 라인 래핑 가상화(`lineWrapCache`, `prefixCounts`), 두 손가락 핀치 줌(`ScaleGestureDetector`, `11sp`~`36sp` 범위 · 변화 임계 `1.0px`), 커서/선택, Undo/Redo, 줄 도구(오름/내림차순 정렬 · 중복 줄 제거 · 후행 공백/빈 줄 정리), 마크다운 스마트 리스트·인용문(`>`) 자동 이어쓰기, 마크다운 `[] `/`[ ] ` → `- [ ] ` 자동 치환, 오토-페어(`PLAIN` 비활성 / `MARKDOWN` `*` 제외 / 코드 언어 활성)
- **`MainActivity.kt`**: 멀티탭 진입점, 단축키(`dispatchKeyEvent`), 클립보드 스크랩 모드(포커스 복귀 시 자동 인용 삽입), Diff/미리보기/잠금/드래그 앤 드롭 조정 (4개 모듈로 분리: `EditorDialogs.kt`, `RemoteStorageController.kt`, `TabSessionManager.kt`, `MainChromeController.kt`)
- **`EditorSettings.kt`**: `SharedPreferences` 설정 영속화 + Android `KeyStore`(`AES/GCM/NoPadding`) 토큰/비밀번호 암호화
- **`EditorModels.kt`**: 탭(`TabSession`), 북마크, 최근 파일 모델
- **`SyntaxHighlighter.kt`**: 뷰포트 전용 구문 강조 (`Kotlin/Java`, `Python`, `JS/TS`, `C/C++/C#`, `HTML/XML/SVG`, `JSON`, `SQL`, `Shell/PowerShell/Batch`, `Lua`, `Markdown`; `.txt`/무확장자는 `PLAIN` 고정)
- **`CharsetDetector.kt`**: 다중 인코딩 자동 감지 및 변환 (`UTF-8`, `UTF-16LE/BE`, `UTF-32LE/BE`, `EUC-KR`, `MS949`, `Shift_JIS`, `GBK`, `Big5`, `Windows-1252`, `ISO-8859-1`, `LF/CRLF`)
- **`DiffEngine.kt`**: WinMerge 스타일 라인 비교 및 양방향 병합, 줄 단위 인라인 편집 및 통합 Undo/Redo, 줄 내부 인라인 강조, 공백/빈 줄 무시, 유사 줄 정렬, 세로 미니맵(`DiffLocationMinimapView`: `가운데`/`좌측`/`숨김`), 600dp 이하 세로 상하 분할(동기화 스크롤)
- **`UpdateChecker.kt`**: GitHub Releases 업데이트 확인, 언어별 릴리즈 노트 자동 분기 및 마크다운 서식 렌더링(`ScrollView`)
- **`WebDavClient.kt`**: WebDAV 탐색, 열기, 저장, `MOVE`/`DELETE`
- **`MarkdownConverter.kt`**: 확장자별 WebView 미리보기 (`.md` GFM 표·취소선·체크박스·콜아웃·YAML Frontmatter(`te-sync: true` 완전 숨김)·Mermaid·LaTeX·포모도로/회고 인라인 SVG·독서 별점·주간일정표 셀 클릭 취소선 / `.txt` 원문 / 코드 `<pre><code>`)
- **`MarkdownTemplates.kt`**: 8종 고유 자동화 마크다운 템플릿 (`daily` D-Day 카운터, `weekly` 행 확장+클릭 취소선, `monthly` 달력 요약 링크, `meeting` `@담당자` 액션 아이템 수집/동기화, `reading` 쪽수 진행률·완독일 자동 기입·별점, `retro` KPT+자가 점검 평균/SVG 차트, `checklist` 필수 게이트 `READY`, `pomodoro` 60분 블록/세션/시계·고양이 SVG)
- **`PublishManager.kt`**: WordPress, GitHub(고유 파일명 누적/업데이트), Notion(전체 페이지네이션, 계층 트리, `language` 보존, 낙관적 캐시+`800ms` 재조회), HTML 내보내기
- **`FileExplorerSidebar.kt`**: 4모드 파일 탐색기 (`SAF` / `WebDAV` / `GitHub` / `Notion`) — 전체 모드 이름 변경·삭제(`⋮`/롱클릭) 및 하단 `[현재 선택 저장소에 저장]`
- **`CommandPalette.kt`**: 명령 팔레트 (`Ctrl+K`)

---

## 2. UI 구성 체크리스트

- **상단 1줄 통합 헤더 & 탭 바**: 좌측 삼선(`≡`) 통합 메뉴(`File`/`Edit`/`Navigate`/`Tools` 4분류, `Tools` 내 설정·언어 선택·줄바꿈 포함, `File` 내 탐색기 토글 포함) + 중앙 가변 전체 폭 가로 스크롤 멀티탭 바(우측 중복 아이콘 제거, 비저장 세션 자동 유지/복원, 알약형 활성 탭·둥근 칩/버튼 Soft Material / Zen Round 적용(6종 테마 호환), 저장소 출처 배지(`[W]`, `[N]`, `[G]`) 표시 전용 접두어 — `tab.title` 불변, `TruncateAt.MIDDLE` 유지)
- **사이드바 (`Ctrl+\`)**: `SAF` / `WebDAV` / `GitHub` / `Notion` 4모드 통합 파일 탐색기 (북마크는 거터 탭 / `Ctrl+B` / `Ctrl+Shift+B` 목록 다이얼로그 / `F2`·`Shift+F2`로 관리)
- **빠른 실행 바 (`quickBar`)**:
  - **폰 터치 모드**: 1줄 2페이지 토글 (`[⌨]` 핵심 편집·스크랩·미리보기·발행 ↔ `[⚡]` 정밀 커서키 + 언어별 동적 기호/괄호 쌍/주석 토글/타임스탬프, 가로·높이 320dp 이하 IME 시 자동 숨김)
  - **DeX / 외부 디스플레이 / 하드웨어 키보드 모드**: 1줄 데스크톱 보조키 바
  - `onConfigurationChanged` 시 즉시 재구성
- **하단 상태바**: 줄/열, 인코딩, 줄바꿈(`LF`/`CRLF`, 480dp 미만 숨김), 구문 강조 언어(`syntaxText`, 폰 세로 화면 상시 노출), 테마, 키보드
- **알림**: 짧은 확인은 Toast, 장문·오류 메시지는 다이얼로그 표시

---

## 3. 키보드 단축키 기준선

### 3.1 전역 & 포커스 / 탐색
| 단축키 | 동작 |
| --- | --- |
| `F1` | 단축키 도움말 및 내장 HTML 사용 설명서 열기 |
| `F6` / `Shift + F6` | UI 영역 순환 포커스 (순방향 / 역방향: `editorView` → `≡` 버튼 → 탭 바 → `quickBar`) |
| `F10` | 상단 통합 메뉴(`≡`) 열기 (닫힘 시 에디터 포커스 복귀) |
| `Esc` | 팝업·슬래시 팝업·다이얼로그·사이드바 닫기 / 선택 해제 |
| `Ctrl + ,` | 설정 다이얼로그 열기 |
| `Ctrl + K` | Command Palette 열기 |

### 3.2 파일, 탭 & 원격 저장소
| 단축키 | 동작 |
| --- | --- |
| `Ctrl + N` | 새 빈 탭 |
| `Ctrl + O` | 로컬/SAF 파일 열기 |
| `Ctrl + Shift + O` | 원격 저장소(WebDAV · GitHub · Notion) 불러오기 |
| `Ctrl + R` / `F5` | 원본에서 다시 불러오기 (로컬 · WebDAV · GitHub · Notion) |
| `Ctrl + Shift + R` | 최근 파일 목록 |
| `Ctrl + S` | 통합 저장 (`SAF → WebDAV → GitHub → Notion → 다른 이름으로 저장`) |
| `Ctrl + Shift + S` | 다른 이름으로 저장 |
| `Ctrl + Shift + U` | 다른 원격 저장소에 저장/업로드 |
| `Ctrl + P` | 외부 발행 (WordPress / GitHub / Notion / HTML) |
| `Ctrl + Shift + P` | 확장자별 미리보기 (WebView) |
| `Ctrl + W` | 현재 탭 닫기 |
| `Ctrl + Q` | 앱 종료 |
| `Ctrl + Tab` / `Ctrl + Shift + Tab` | 다음 탭 / 이전 탭 |

### 3.3 편집, 검색 & 필터
| 단축키 | 동작 |
| --- | --- |
| `Ctrl + Z` | 실행 취소 (Undo) |
| `Ctrl + Y` / `Ctrl + Shift + Z` | 다시 실행 (Redo) |
| `Ctrl + M` | 선택 모드 토글 |
| `Ctrl + A` / `C` / `X` / `V` | 전체 선택 / 복사 / 잘라내기 / 붙여넣기 |
| `Ctrl + Shift + I` | 이미지 삽입 |
| `Ctrl + F` / `Ctrl + H` | 찾기 및 바꾸기 (정규식 지원, 순차 찾기 시 `findInput` 유지) |
| `Ctrl + Shift + F` | 줄 필터 (일치/반전 줄 새 탭 추출) |
| `Ctrl + G` | 줄/열로 이동 |

### 3.4 사이드바, 북마크, Diff, 보기 & 도구
| 단축키 | 동작 |
| --- | --- |
| `Ctrl + \` | 파일 탐색기 사이드바 토글 |
| `Ctrl + B` | 북마크 토글 |
| `Ctrl + Shift + B` | 북마크 목록 다이얼로그 |
| `F2` / `Shift + F2` | 다음 / 이전 북마크 이동 |
| `Ctrl + D` | 나란히 Diff 비교 및 병합 |
| `Ctrl + I` / `Ctrl + Shift + G` | 문서 통계 |
| `Ctrl + E` | 문자 인코딩 및 줄바꿈 전환 |
| `Ctrl + T` | 테마 순환 (6종 시맨틱 `EditorTheme` 토큰) |
| `Ctrl + L` | 줄번호 표시 토글 |
| `Ctrl + =` / `+` / `Numpad +` | 글꼴 크기 확대 |
| `Ctrl + -` / `Numpad -` | 글꼴 크기 축소 |
| `Ctrl + 0` / `Numpad 0` | 글꼴 크기 기본값 초기화 |

### 3.5 에디터 내 커서 / 편집 / 마크다운
| 단축키 | 동작 |
| --- | --- |
| `Ctrl + ←` / `→` | 단어 단위 이동 (`Shift` 조합 시 선택 확장) |
| `Ctrl + Backspace` / `Delete` | 이전 / 다음 단어 삭제 |
| `Ctrl + Home` / `End` | 문서 맨 처음 / 끝 이동 (`Shift` 조합 시 선택 확장) |
| `Home` / `End` / `PageUp` / `PageDown` | 줄/페이지 이동 (`Shift` 조합 시 선택 확장) |
| `Tab` / `Shift + Tab` | 들여쓰기 / 내어쓰기 (공백/하드 탭 모두 커서 유지) |
| `Shift + 클릭` | 이전 커서부터 범위 선택 확장 |
| `Ctrl + Shift + C` | 마크다운 체크박스 토글 (마크다운 전용, 단일/다중 줄, `Ctrl+C`보다 우선) |
| `Ctrl + 1` / `2` / `3` | 마크다운 제목 토글 (마크다운 전용, `#` / `##` / `###`) |
| `Ctrl + Shift + K` | 선택 영역 코드 블록 감싸기 (단일 Undo 원자적 복원) |
| `/` (단독 입력) | 슬래시 명령 팝업 (`↑`/`↓` 선택 · `Enter` 삽입 · `Esc` 닫기; `MARKDOWN`: `/h1`~`/h3`, `/todo`, `/note`, `/tip`, `/warn`, `/table`, `/code`, `/date` · `KOTLIN_JAVA`: `/fun`, `/class`, `/if`, `/for`, `/try` · `JSON`: `/obj`, `/arr` · `HTML_XML`: `/div`, `/a`, `/img`, `/table` · `MARKDOWN`, `KOTLIN_JAVA`, `JSON`, `HTML_XML` 4개 언어만 지원, 나머지 언어는 빈 목록 반환) |
| `Volume Up` / `Down` | 볼륨 키 스크롤 (설정 활성화 시) |

### 3.6 Diff 뷰어 내 단축키
| 단축키 | 동작 |
| --- | --- |
| `↑` / `↓` | 한 줄 단위 커서 이동 (탐색 모드) |
| `Shift + ↑` / `↓` | 이전 / 다음 Diff 블록 이동 |
| `Alt + ↑` / `↓` 또는 `Ctrl + ↑` / `↓` | 탐색 모드 이전 / 다음 Diff 블록 이동 |
| `F6` | 좌 / 우 문서 패널 전환 |
| `Enter` | 현재 줄 하단 편집칸 진입 |
| `Tab` | 하단 편집칸 들여쓰기 삽입 |
| `Esc` | 편집칸에서 탐색 모드 복귀 / Diff 뷰어 닫기 |
| `Alt + ←` / `→` 또는 `Ctrl + ←` / `→` | 활성 블록 양방향 병합 |
| `Ctrl + Z` / `Ctrl + Y` / `Ctrl + Shift + Z` | 병합·편집 실행 취소 / 다시 실행 |
| `Ctrl + T` | 앱 테마 순환 실시간 반영 |
| `F8` | Diff 뷰어 닫기 |

---

## 4. 품질 · 보안 · 다국어 불변 항목

- **7개 언어 100% 동기화**: `values`(en), `values-ko`, `values-es`, `values-pt`, `values-zh-rCN`, `values-zh-rTW`, `values-ja` (`strings.xml` + `assets/guide_*.html`), `.kt` 하드코딩 UI 한글 0건
- **6종 테마**: `Jota Light`, `Mint Paper`, `Sepia`, `Dark`, `E-Ink`, `Console Chrome (Y2K)` — `DESIGN.md` 시맨틱 토큰 기반
- **중복 열기 방지**: 동일 `SAF URI` / `WebDAV` / `GitHub` / `Notion` 탭 재열기 시 기존 탭 전환(수정 중일 때만 경고)
- **대용량 ANR 방지**: 비동기 로딩, 10,000줄 초과 시 지연 줄바꿈, 512KB 초과 탭 `session_drafts` 본문 직렬화 생략
- **보안**: Android `KeyStore`(`AES/GCM/NoPadding`) 암호화, UI 평문 노출 차단, 표준 TLS 검증, `BiometricPrompt` 앱 잠금(DeX 외부 디스플레이 안내 `Presentation` 유지)