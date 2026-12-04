# TextEdit (T.E. / UnlimitedEditor) v1.4.0

순수 Kotlin과 커스텀 `Canvas` 기반으로 만든 초경량 안드로이드(및 삼성 DeX) 텍스트·코드 에디터입니다.

## 주요 기능

- **대용량 가상화 및 뷰포트 구문 강조:** `lineWrapCache`, `prefixCounts` 기반 증분 줄바꿈 및 뷰포트 전용 토큰 렌더링
- **삼성 DeX 및 키보드 단축키:** `Ctrl+방향키`, `Ctrl+Shift+방향키`, `Ctrl+Backspace/Delete`, `Esc/F10`, `F6`, `F1`
- **Notepad++ 스타일 세션 복원:** 열린 탭, 미저장 초안(`session_drafts`), 커서 및 스크롤 위치 영구 보존
- **정규식 검색/치환 및 줄 필터링:** `Ctrl+F/H` (`$1`/`$2` 캡처 치환) 및 `Ctrl+Shift+F` 줄 필터링/새 탭 추출
- **좌우 비교 및 병합 (`DiffEngine`):** `Ctrl+D`, `↑`/`↓` 블록 이동, `Alt+←/→` 병합, `Ctrl+Z/Y` 실행 취소
- **SAF 원본 파일 직접 열기 및 덮어쓰기:** 안드로이드 표준 SAF(`ACTION_OPEN_DOCUMENT` / `ACTION_CREATE_DOCUMENT`)를 통해 Google Drive, OneDrive, NAS 등 클라우드/외부 저장소 원본 파일 직접 열기·덮어쓰기 및 다국어 인코딩 자동 감지
- **NAS WebDAV 동기화 및 외부 발행:** `Ctrl+Shift+O/U` 원격 탐색·저장·업로드, `Ctrl+P` 외부 발행(WordPress, GitHub, Notion, HTML 클립보드 복사) 및 외부 파일 연결(`ACTION_VIEW`/`EDIT`/`SEND` + 외부 공유 타임스탬프 옵션)
- **다국어 지원 (7개 언어):** `English`, `한국어`, `Español`, `Português`, `简体中文`, `繁體中文`, `日本語` (시스템 기본값 자동 추적 및 설정 내 수동 전환 지원)
- **생체인증 / 기기 PIN 앱 잠금 (`BiometricPrompt`):** 앱 실행 및 백그라운드 복귀 시 잠금 화면 오버레이로 열린 탭과 메모 보호 (설정에서 On/Off 가능)
- **마크다운 필기 편의 & 초경량 미리보기:** `Enter` 스마트 리스트 자동 이어쓰기/탈출, 서식 단축키(`Ctrl+Shift+C` / `Ctrl+T` 체크박스, `Ctrl+1/2/3` 제목, `Ctrl+Shift+K` 코드 블록), `Ctrl+Shift+P` 내장 `WebView` 다크/라이트 테마 연동 미리보기
- **삼성 DeX 멀티윈도우 & 반창 반응형 레이아웃:** 자유 창 크기 조절 및 분할 화면(반창)에서도 끊김 없는 툴바/메뉴/에디터 반응형 UI
- **클립보드 자동 수집 스크랩 모드 & 드래그 앤 드롭:** 외부 복사 텍스트 자동 수집 스크랩 모드 및 드래그 앤 드롭 텍스트 수신 지원

버전별 세부 기능 명세는 `features/` 폴더를 참고하세요.

## 빌드 및 실행 (PowerShell)

프로젝트 루트 디렉터리에서 아래 명령으로 APK를 빌드합니다.

```powershell
# 디버그 APK 빌드
.\gradlew.bat assembleDebug --console=plain

# 릴리스 APK 빌드
.\gradlew.bat assembleRelease --console=plain
```

### 출력 APK 위치
- **디버그:** `app\build\outputs\apk\debug\T.E.-v1.4.0-debug.apk`
- **릴리스:** `app\build\outputs\apk\release\T.E.-v1.4.0-release.apk`
