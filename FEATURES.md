# TextEdit (T.E. / UnlimitedEditor) 기능 정리

순수 Kotlin과 커스텀 `Canvas` 기반으로 제작된 초경량 안드로이드(및 삼성 DeX)용 텍스트·코드 에디터 **TextEdit(T.E.)**의 전체 기능 명세입니다.

---

## 1. 대용량 텍스트 편집 엔진 (`LargeTextEditorView`)
- **뷰포트 가상화 렌더링:** `lineWrapCache` 및 `prefixCounts` 기반의 증분 줄바꿈 계산을 통해 대용량 파일에서도 화면에 보이는 영역만 렌더링
- **편집 및 탐색:**
  - 하드웨어 키보드(IME 포함) 및 터치 입력 지원
  - 단어 단위 이동(`Ctrl+←/→`), 단어 단위 선택(`Ctrl+Shift+←/→`), 단어 단위 삭제(`Ctrl+Backspace/Delete`)
  - 문서 처음/끝 이동(`Ctrl+Home/End`), 줄 처음/끝 이동(`Home/End`), 페이지 이동(`PageUp/PageDown`)
  - 선택 모드 토글(`Ctrl+M`), 전체 선택(`Ctrl+A`), 복사/잘라내기/붙여넣기(`Ctrl+C/X/V`)
  - 실행 취소(`Ctrl+Z`) 및 다시 실행(`Ctrl+Y` 또는 `Ctrl+Shift+Z`) — `EditRecord` 스택 기반
- **들여쓰기 및 탭:** 자동 들여쓰기(`autoIndent`), 탭 너비 설정(`2~8`칸), 하드 탭(`\t`) / 스페이스 선택(`useHardTab`)
- **시각적 보조:** 줄번호 표시/숨김(`Ctrl+L`), 공백 문자 표시(`showWhitespace`), 글꼴 크기 확대/축소(`Ctrl+=/Ctrl+-`), 줄 간격(`lineSpacing`), 볼륨 키 스크롤(`volumeKeyScroll`)

---

## 2. 구문 강조 (`SyntaxHighlighter`)
- **뷰포트 전용 즉석 스캔:** 현재 화면에 보이는 줄(segment)만 스캔하여 `Canvas`에 직접 그리므로 추가 객체 할당을 최소화
- **지원 언어 및 확장자:**
  - **Kotlin / Java:** `.kt`, `.kts`, `.java`
  - **Python:** `.py`, `.pyw`
  - **JavaScript / TypeScript:** `.js`, `.jsx`, `.ts`, `.tsx`, `.mjs`
  - **C / C++ / C#:** `.c`, `.h`, `.cpp`, `.hpp`, `.cc`, `.cs`
  - **HTML / XML / SVG:** `.html`, `.htm`, `.xml`, `.svg`, `.xhtml`
  - **JSON:** `.json`, `.jsonc`
  - **SQL:** `.sql`
  - **Shell / PowerShell / Batch:** `.sh`, `.bash`, `.zsh`, `.ps1`, `.psm1`, `.bat`, `.cmd`
  - **Lua:** `.lua`
  - **Markdown:** `.md`, `.markdown`
  - 확장자가 없더라도 첫 비어 있지 않은 줄(`#!`, `<?xml`, `<!DOCTYPE`, `<html`, `{`, `[`, `# `, `## `)을 통해 언어 자동 감지

---

## 3. 멀티 탭 및 세션 복원 (`EditorSessionStore`, `MainActivity`)
- **멀티 탭 편집:** 새 탭 생성(`Ctrl+N`), 탭 전환(`Ctrl+Tab` / `Ctrl+Shift+Tab`), 탭 닫기(`Ctrl+W`), 최근 파일 목록(`Ctrl+R`)
- **Notepad++ 스타일 세션 복원 (`restoreTabsOnStart`):**
  - 열린 탭 목록, 미저장 초안(`session_drafts`), 커서 위치(`cursorLine`, `cursorCol`), 스크롤 위치(`scrollYOffset`) 및 북마크를 영구 보존
- **북마크 기능:** 현재 줄 북마크 토글(`Ctrl+B`), 북마크 목록 보기(`Ctrl+Shift+B`), 다음/이전 북마크 이동(`F2` / `Shift+F2`)
- **통계 보기:** 현재 문서의 글자 수, 단어 수, 줄 수 등 통계 확인(`Ctrl+I`)

---

## 4. 검색, 치환 및 줄 필터링
- **검색 및 치환 (`Ctrl+F` / `Ctrl+H`):** 일반 텍스트 및 정규식(Regex) 검색/치환, 캡처 그룹(`$1`, `$2` 등) 치환 지원
- **줄 필터링 (`Ctrl+Shift+F`):** 특정 패턴이나 정규식에 일치하는 줄만 필터링하여 새 탭으로 추출
- **줄 이동 (`Ctrl+G`):** 지정한 줄 번호로 즉시 점프

---

## 5. 좌우 비교 및 병합 (`DiffEngine`)
- **파일/탭 비교 (`Ctrl+D`):** 두 문서 또는 탭을 좌우로 나란히 비교
- **차이 탐색 및 병합:**
  - `↑` / `↓` 키로 변경 블록 간 이동
  - `Alt+←` / `Alt+→`로 좌우 블록 병합
  - Diff 모드 내 실행 취소(`Ctrl+Z`) 및 다시 실행(`Ctrl+Y`) 지원

---

## 6. 인코딩 감지 및 줄바꿈 처리 (`CharsetDetector`)
- **BOM 및 휴리스틱 자동 감지:**
  - `UTF-8`, `UTF-16LE`, `UTF-16BE`, `UTF-32LE`, `UTF-32BE` (BOM 유무 모두 감지)
  - `EUC-KR`, `MS949 (x-windows-949)`, `Shift_JIS`, `GBK`, `Big5`, `Windows-1252`, `ISO-8859-1`
- **인코딩 전환 (`Ctrl+E`):** 현재 문서의 인코딩 확인 및 변환
- **줄바꿈(EOL) 설정:** LF(`\n`) 및 CRLF(`\r\n`, `useCrLf`) 선택 가능

---

## 7. 마크다운 변환 및 외부 발행 (`MarkdownConverter`, `PublishManager`)
- **이미지 삽입:** 로컬 이미지 선택(`Ctrl+Shift+I`) 및 마크다운 이미지 문법(`![alt](path)`) 추출
- **HTML 변환:** 마크다운을 HTML 서식으로 변환 (제목, 인용문, 코드 블록, 링크, 이미지, 인라인 코드 등)
- **외부 플랫폼 발행 (`Ctrl+P`):**
  - **WordPress:** 이미지 자동 업로드 및 글 발행/임시저장
  - **GitHub 블로그:** 지정된 저장소/브랜치(`_posts`, `assets/images`)에 `.md` 파일 및 이미지 커밋
  - **Notion:** 지정된 상위 페이지 아래에 하위 문서 생성
  - **HTML 클립보드 복사:** 네이버 블로그, 티스토리 등에 바로 붙여넣기 가능한 HTML 서식으로 클립보드 복사

---

## 8. NAS WebDAV 원격 연동 (`WebDavClient`)
- **원격 파일 탐색 및 열기 (`Ctrl+Shift+O`):** Basic 인증을 통한 WebDAV 서버 디렉터리 탐색 및 파일 다운로드/열기
- **원격 저장 및 업로드 (`Ctrl+Shift+U`):** 편집한 문서를 WebDAV 서버에 직접 저장/업로드

---

## 9. 외부 앱 연동 (`AndroidManifest.xml`)
- **열기 / 편집 (`ACTION_VIEW`, `ACTION_EDIT`):**
  - `text/plain`, `text/*`
  - `application/json`, `application/xml`, `application/javascript`, `application/x-javascript`, `application/x-sh`, `application/yaml`, `application/x-yaml`, `application/sql`, `application/octet-stream`
- **공유 받기 (`ACTION_SEND`):** 다른 앱에서 공유된 `text/plain`, `text/*` 텍스트를 새 탭으로 수신

---

## 10. 테마 및 설정 (`EditorTheme`, `EditorSettings`)
- **5가지 내장 테마 (`Ctrl+T`로 순환):**
  1. `산뜻` (`JOTA_LIGHT`)
  2. `민트` (`MINT_PAPER`)
  3. `세피아` (`SEPIA`)
  4. `다크` (`DARK`)
  5. `전자잉크` (`EINK`)
- **주요 설정 (`Ctrl+,`):**
  - 글꼴(Sans / Monospace / Serif), 글꼴 크기, 줄 간격
  - 자동 줄바꿈(`wordWrap`), 줄번호 표시, 공백 표시, 구문 강조, 화면 켜짐 유지(`keepScreenOn`)
  - 퀵바 표시(`showQuickBar`), 볼륨 키 스크롤(`volumeKeyScroll`)
  - 기본 인코딩, CRLF 사용 여부, 시작 시 탭 복원
  - WebDAV 서버 및 외부 발행(WordPress, GitHub, Notion) 계정 정보

---

## 11. 키보드 단축키 일람 (삼성 DeX / 하드웨어 키보드)

| 단축키 | 기능 |
| :--- | :--- |
| `F1` | 단축키 도움말 보기 |
| `F2` / `Shift+F2` | 다음 / 이전 북마크로 이동 |
| `F6` | 포커스 영역 순환 (에디터 ↔ 메뉴바 ↔ 퀵바 ↔ 인코딩 표시) |
| `Esc` / `F10` | 메뉴바와 에디터 간 포커스 전환 |
| `Ctrl+N` | 새 빈 탭 만들기 |
| `Ctrl+O` | 로컬 파일 열기 |
| `Ctrl+Shift+O` | WebDAV 원격 파일 탐색 및 열기 |
| `Ctrl+S` | 현재 탭 빠른 저장 |
| `Ctrl+Shift+S` | 다른 이름으로 저장 |
| `Ctrl+Shift+U` | WebDAV 원격 저장 / 업로드 |
| `Ctrl+W` | 현재 탭 닫기 |
| `Ctrl+Q` | 앱 종료 |
| `Ctrl+Tab` / `Ctrl+Shift+Tab` | 다음 / 이전 탭 전환 |
| `Ctrl+R` | 최근 파일 목록 |
| `Ctrl+P` | 외부 발행 다이얼로그 (WordPress, GitHub, Notion, HTML 복사) |
| `Ctrl+Z` | 실행 취소 |
| `Ctrl+Y` / `Ctrl+Shift+Z` | 다시 실행 |
| `Ctrl+A` | 전체 선택 |
| `Ctrl+C` / `Ctrl+X` / `Ctrl+V` | 복사 / 잘라내기 / 붙여넣기 |
| `Ctrl+M` | 선택 모드 토글 |
| `Ctrl+F` / `Ctrl+H` | 검색 및 치환 |
| `Ctrl+Shift+F` | 줄 필터링 (새 탭 추출) |
| `Ctrl+G` | 지정한 줄로 이동 |
| `Ctrl+B` / `Ctrl+Shift+B` | 북마크 토글 / 북마크 목록 보기 |
| `Ctrl+D` | 좌우 비교 및 병합 (Diff) |
| `Ctrl+I` | 문서 통계 보기 |
| `Ctrl+Shift+I` | 이미지 삽입 |
| `Ctrl+E` | 인코딩 전환 |
| `Ctrl+T` | 테마 순환 변경 |
| `Ctrl+L` | 줄번호 표시/숨김 토글 |
| `Ctrl+=` / `Ctrl++` / `Ctrl+-` | 글꼴 크기 확대 / 축소 |
| `Ctrl+,` | 설정 열기 |
| `Ctrl+←` / `Ctrl+→` | 단어 단위 커서 이동 (`Shift` 추가 시 선택 확장) |
| `Ctrl+Backspace` / `Ctrl+Delete` | 단어 단위 앞/뒤 삭제 |
| `Ctrl+Home` / `Ctrl+End` | 문서 처음 / 끝으로 이동 |
