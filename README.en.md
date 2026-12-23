# TextEdit (T.E. / UnlimitedEditor) v1.8.6

[![GitHub release](https://img.shields.io/github/v/release/Mozaiq80/UnlimitedEditor)](https://github.com/Mozaiq80/UnlimitedEditor/releases/latest)
[![GitHub all releases](https://img.shields.io/github/downloads/Mozaiq80/UnlimitedEditor/total)](https://github.com/Mozaiq80/UnlimitedEditor/releases)

A lightweight Android (and Samsung DeX) text & code editor built with pure Kotlin and a custom `Canvas`.  
Designed with minimal external dependencies, it delivers smooth $O(1)$ line-wrapping virtualization for large files alongside desktop-class keyboard and multi-window productivity.

---

## Key Features

### 1. Performance & Rendering
- **Large-File Virtualization:** $O(1)$ incremental wrap caching (`lineWrapCache`, `prefixCounts`) for smooth scrolling and editing on large text/log files
- **Viewport-Only Syntax Highlighting:** Tokenizes and renders only the visible viewport to minimize overhead
- **Context-Aware Auto-Pair:**
  - Code files: 6 pairs (`[]`, `()`, `{}`, `""`, `''`, `` `` ``) with closing-character overtype and empty-pair deletion
  - Markdown (`.md`, `.markdown`): 5 pairs (excluding `'`)
  - Plain `.txt` & untitled tabs: disabled automatically (toggleable in Settings)
- **Automatic Charset Detection (`CharsetDetector`):** Automatically detects UTF-8, EUC-KR, and other encodings

### 2. Themes & UI
- **6 Color Themes:** `Jota Light`, `Mint Paper`, `Sepia`, `Dark`, `E-Ink`, and `Console Chrome (Y2K)` (switchable via Settings or shortcut)
- **Samsung DeX Multi-Window & Split-Screen Responsive Layout:** Adaptive toolbar, menus, and editor layout for freeform windows and half-screen split view
- **Multi-language UI (7 Languages):** `English`, `한국어`, `Español`, `Português`, `简体中文`, `繁體中文`, `日本語` (System Default tracking + manual selection in Settings)
- **Tools Menu & User Guide:** 4-category Shortcut Help (`F1`), User Guide tab, and About & Support dialog
- **Command Palette (`Ctrl+K`):** VS Code-style modal search with real-time keyword/shortcut filtering, `↑/↓` + `Enter` execution, and shortcut badges
- **Interactive Status Bar:** Displays `[Ln/Col | Encoding | LF/CRLF | Syntax | Theme]` with click-to-configure popups and responsive compact mode on narrow screens
- **Empty State Quick Launcher:** Clean theme-aware start screen when no tabs are open (New File, Open SAF, Open WebDAV, Recent Files)
- **Collapsible 4-Mode File Explorer Sidebar (`Ctrl+\`):** Browse local SAF folders, WebDAV trees, GitHub repositories, and hierarchical Notion page trees with `[Open Account Settings]` CTA when unconfigured; side-by-side on DeX/tablets and overlay drawer on narrow screens

### 3. Search & Diff
- **Regex Search/Replace (`Ctrl+F` / `Ctrl+H`):** Supports `$1`/`$2` capture group replacement
- **Line Filtering & Extract to New Tab (`Ctrl+Shift+F`):** Filter matching lines into a new tab
- **Side-by-Side Diff & Merge (`DiffEngine`):** `Ctrl+D` to compare with inline diff highlighting, similar-line alignment, Ignore Whitespace / Ignore Blank Lines toggles, vertical location minimap (`Center` / `Left` / `Hide`), line-level inline editing (tap/`✎` to edit directly while viewing the opposite side, with unified Undo/Redo), `Up`/`Down` block navigation, `Alt+Left`/`Right` merge, `Ctrl+Z`/`Y` undo/redo

### 4. Files, Sessions, WebDAV & Publishing
- **Notepad++-style Session Restoration:** Persistent open tabs, unsaved drafts (`session_drafts`), cursor, and scroll state
- **SAF Direct Open & Overwrite:** Open and overwrite original files directly on Google Drive, OneDrive, NAS, and local storage via standard Android SAF (`ACTION_OPEN_DOCUMENT` / `ACTION_CREATE_DOCUMENT`)
- **NAS WebDAV Sync (`Ctrl+Shift+O` / `U`):** Remote directory browsing, opening, saving, and uploading
- **External Publishing (`Ctrl+P`):** Publish to WordPress, GitHub, Notion, or copy formatted HTML to clipboard
- **External Intents & Scrap Mode:**
  - `ACTION_VIEW` / `ACTION_EDIT` / `ACTION_SEND` handling with an optional timestamp on external share
  - Clipboard auto-collect scrap mode and drag-and-drop text support

### 5. Markdown, Security & DeX Shortcuts
- **Markdown Smart Note-Taking & Lightweight Preview:**
  - `Enter` smart list auto-continuation/exit (`- [ ] `, `- `, `* `, `1. `) and auto-expanding `[] ` / `[ ] ` → `- [ ] ` at start of line in Markdown mode
  - Formatting & theme shortcuts: `Ctrl+Shift+C` (checkbox toggle), `Ctrl+1`/`2`/`3` (headings), `Ctrl+Shift+K` (fenced code block), `Ctrl+T` (cycle theme)
  - Built-in `WebView` preview (`Ctrl+Shift+P`): zero-dependency preview synced with the editor's Light/Dark theme
- **Biometric / Device PIN App Lock (`BiometricPrompt`):**
  - Protects restored tabs and drafts on launch and resume with a lock overlay (toggleable in Settings)
  - Includes system picker (SAF/Photo Picker) return handling and `ACTION_SCREEN_OFF` security invalidation
- **Samsung DeX & Hardware Keyboard Shortcuts:** `Ctrl+Arrows`, `Ctrl+Shift+Arrows`, `Ctrl+Backspace/Delete`, `F10`, `F1`, and more

---

## Version History (v1.0.0 ~ v1.8.6)

| Version | Highlights |
| :--- | :--- |
| **v1.8.6** | • **Diff Viewer Line-Level Inline Editing:** Tap any left/right line (or `✎`) to edit directly in a bottom inline editor while viewing the opposite side (safe insertion on blank padding rows, real-time diff/inline highlight/minimap recalculation, and unified `Ctrl+Z`/`Y` Undo/Redo with merges)<br>• **Markdown Checkbox Auto-Expand:** Typing `[] ` or `[ ] ` at the start of a line in `Lang.MARKDOWN` automatically expands to `- [ ] ` (preserves indentation, single-step Undo, Hangul IME safe, leaves `Lang.PLAIN` and other modes untouched)<br>• **GitHub (`[G]`) & Notion (`[N]`) Tab Reload (`Ctrl+R`/`F5`) & Notion Publish UX:** Extends reload routing to remote GitHub/Notion tabs, prevents duplicate Notion publishes during active requests, shows accurate progress status, auto-dismisses the dialog on success, and distinguishes updated vs. newly created pages via Toast<br>• **Localized & Formatted Release Notes (`UpdateChecker`):** Automatically selects the matching locale section (`KR`/`EN`, etc.) from GitHub Releases, renders Markdown headings/bold/code/lists via `Spannable`, and wraps notes in a `ScrollView`<br>• **Soft Material / Zen Round UI Polish & 4-Stage Modularization:** Adds theme-aware pill active tabs, rounded chips/inputs, and soft `1dp` dividers across all 6 themes, and extracts `EditorDialogs`, `RemoteStorageController`, `TabSessionManager`, and `MainChromeController` from `MainActivity.kt` (7,799 → 3,416 lines)<br>• **Unified 4-Tab External Accounts Dialog & Adaptive Launcher Icon:** Consolidates `WebDAV · GitHub · Notion · WordPress` configuration into one 4-tab dialog (deduplicating `Tools` menu and `Ctrl+K`), and replaces the app launcher icon with a pure VectorDrawable adaptive icon (Concept 3 Diff & Paper Card, including monochrome) |
| **v1.8.5** | • **Zen Minimal 1-Line Unified Header & 4-Category Menu:** Merged top header and tab bar into a single line (left `≡` with DeX-only `8sp` `F10` caption underneath + full-width scrollable tab bar, removed duplicate right-side icons) and unified top-level menus into `File`, `Edit`, `Navigate`, and `Tools` (moved `Settings`, `Syntax Language`, and `Line Ending` into `Tools`, added `File Explorer` to `File`, added hover tooltips)<br>• **GitHub Releases Update Checker (`UpdateChecker`):** Added 24-hour automatic update check setting, skip-version option, and manual check button in About<br>• **`F1` Help Unification, `Ctrl+K` Palette Cleanup & Shortcut Fixes:** Unified `F1` dialog onto `R.string.shortcut_help_body` across 7 locales (explicit `\n` line breaks & bold section headers), cleaned up duplicate `Ctrl+K` entries (`webdav_open`, `find`/`replace`) and added 10 missing core commands, aligned `Ctrl+T` (cycle theme), `Ctrl+I / Ctrl+Shift+G` (stats), and `Ctrl+Shift+I` (Shift bitmask check), updated `F6`/`Shift+F6` focus cycling, and added a `Redo` button to the Diff viewer toolbar<br>• **DeX ↔ Phone Scale Fix & 7-Language Sync:** Added `reapplyDynamicBarMetrics()` to fix oversized `F10` caption (`8sp`) and status bar text (`12sp`/`11sp`) after switching modes, kept `syntaxText` visible on narrow portrait phones, synced all 7 `strings.xml` and HTML user guides, and added regression tests |
| **v1.8.4** | • **Notion Code Block Languages, Hierarchy Tree & Live Sync:** Preserves `mermaid` and common language tags across upload (`mapNotionCodeLang`) and download, paginates `POST /v1/search` with 32-char hex ID normalization, unifies 4-space + `└ ` tree indentation (`formatNotionTreePrefix`, capped at 5 levels), and adds optimistic sidebar cache updates + `800ms` delayed re-fetch after save/publish/rename/delete<br>• **Tab Bar Storage Source Badges:** Displays `[W]` (WebDAV), `[N]` (Notion), and `[G]` (GitHub) prefixes alongside `●` without mutating raw `tab.title` or truncating badges under `TruncateAt.MIDDLE`<br>• **4-Mode Sidebar Remote File Ops & Cross-Storage Save:** Adds rename/delete (`⋮` / long-press) across `SAF`, `WebDAV`, `GitHub`, and `Notion`, plus bottom `[Save to Selected Storage]` with cross-storage confirmation<br>• **IME, Editing & UI Polish:** Prevents deleted Hangul/English composing characters from resurrecting and protects Hangul before symbols, adds `Shift+Tab` outdent, `Shift+Click` range selection, Markdown blockquote (`>`) continuation, keeps `.txt`/extensionless tabs as `PLAIN`, adopts `DESIGN.md` semantic `EditorTheme` tokens with DeX/phone responsive polish, and syncs 7-language strings/guides |
| **v1.8.3** | • **4-Mode Sidebar Explorer (`Ctrl+B`):** Added `GitHub` and `Notion` remote browsing tabs alongside `SAF` (`Local`) and `WebDAV`, with top refresh (`↻`), `[Open Account Settings]` CTA when unconfigured, duplicate-tab prevention, and `Ctrl+S` origin binding<br>• **Two-Finger Pinch Zoom (`LargeTextEditorView`):** Added `ScaleGestureDetector`-based proportional font scaling (clamped to min/max bounds, `< 1px` jitter filtering, `EditorSettings` persistence, and full preservation of single-finger scroll, tap, and selection)<br>• **Slim Phone Touch `quickBar`:** Compacted phone horizontal padding/margins (`12sp`) with localized `contentDescription` on every button (Page 1 `[⌨]`: 11 slim action buttons; Page 2 `[⚡]`: `Home`, `End`, `←→↑↓` prioritized + `Tab`, `Esc`, `` ` ``, `#`, `-`)<br>• **Full 8-File i18n Extraction & 7-Language Sync:** Extracted all remaining hardcoded UI strings across 8 core Kotlin files (0 hardcoded Korean UI strings), synced **591 keys** across all 7 `strings.xml` locales and HTML user guides, cleaned up duplicate status bar refresh in `switchToTab()`, and added unit tests |
| **v1.8.2** | • **Inline Diff Highlighting:** Highlights only the actual changed segment between common prefix and common suffix on modified (`CHANGED`) lines with a deeper `BackgroundColorSpan`<br>• **Ignore Whitespace & Ignore Blank Lines Toggles:** Adds toolbar toggles in the Diff viewer to normalize whitespace or blank-line differences, rendering ignored rows in muted gray (`IGNORED`) and excluding them from block counts, `↑/↓` navigation, and merge operations<br>• **Align Similar Lines inside Diff Blocks:** Aligns high-similarity left/right lines (common prefix/suffix + LCS ratio) onto the same horizontal row within multi-line diff hunks using blank padding rows<br>• **Vertical Diff Location Minimap (`DiffLocationMinimapView`) & Position Toggle:** Draws a `16dp` vertical minimap showing modified (yellow), added (green), deleted (red), active block (blue outline), and live viewport overlay with instant touch/drag scrubbing, plus a toolbar toggle (`Center` → `Left` → `Hide`) persisted in `EditorSettings`<br>• **7-Language Sync & Unit Tests:** Synced 7-language `strings.xml` and HTML user guides and added unit tests covering inline ranges, whitespace/blank-line ignoring, similar-line alignment, and minimap Y-to-row mapping |
| **v1.8.1** | • **1-Row 2-Page Phone Touch Quick Bar Toggle:** Keeps single-row height on phones with a one-tap `[⌨]` (core actions) ↔ `[⚡]` (arrows, `Tab`/`Esc`/`Home`/`End`, `` ` ``/`#`/`-`) toggle and `smallestScreenWidthDp < 600` phone-mode guard against false hardware-keyboard triggers<br>• **Notion Parent-Child Tree & Target Parent Selection:** Maps `parent.page_id` into an indented (`└ `) hierarchy across import, page picker, and publish target dropdown; adds a Target Parent Page spinner in Publish (`Ctrl+P`)<br>• **Notion Default Category Folders:** Adds a one-tap button in Notion settings to create missing starter folders (`Quick Notes`, `To-Do`, `Shopping List`, `Wishlist`) without duplicating existing child pages<br>• **Credential Security, KeyStore Encryption & Standard TLS:** Masks GitHub/Notion tokens and WordPress App Password with empty-field + `•••••••• (Saved)` hint to block plaintext copying, preserves saved secrets on blank save, limits Notion clipboard auto-fill to unset tokens, encrypts stored tokens/passwords (including WebDAV) using Android `KeyStore` (`AES/GCM/NoPadding`) with automatic legacy plaintext migration, and removes permissive SSL bypass in `PublishManager` in favor of Android standard TLS verification<br>• **7-Language User Guides & Strings Sync:** Updated Notion setup flow and added multi-device token & Play Protect sideloading Q&A across all 7 HTML guides and synced `strings.xml` |
| **v1.8.0** | • **Phone Touch vs. Samsung DeX Quick Bar (`quickBar`) Mode Separation:** Accurately detects Samsung DeX (`semDesktopModeEnabled`), external displays (`displayId != DEFAULT_DISPLAY`), and active hardware keyboards (`HARDKEYBOARDHIDDEN_NO`) without false positives on standard phones or `scrcpy` mirroring, with immediate rebuild on `onConfigurationChanged`<br>• **Phone Touch Quick Bar Layout:** Excludes arrow keys and surfaces `[💾 Save]`, `[↩ Undo]`, `[↪ Redo]`, `[⇥ Indent]`, `[🔍 Find]`, `[👀 Preview]`, `[🚀 Publish]` followed by Markdown/code symbols (`#`, `-`, `` ` ``, `[`, `]`, `(`, `)`, `{`, `}`, `*`)<br>• **Unified Save Routing (`Ctrl+S` / Save button):** Routes saves consistently by tab origin priority (`SAF → WebDAV → GitHub → Notion → Save As`)<br>• **Notion Connection & Publishing UX Overhaul:** Added 4-step connection guide, clipboard auto-fill for tokens and Page ID URLs, connected page picker, update existing page (chunked PATCH >100 blocks & 404 fallback) vs. create new page selector, automatic `.md` rename on first publish, and synced 7-language strings & HTML guides |
| **v1.7.1** | • Fixed Command Palette (`Ctrl + K`) shortcut/label entries for Markdown Preview (`Ctrl + Shift + P`) and External Publish (`Ctrl + P`)<br>• Unified version display in About & Support dialog (`TextEdit vX.Y.Z (BuildN)`)<br>• Implemented `F6` / `F10` UI region focus cycling with visual focus highlights (removed `Esc` focus navigation tip)<br>• Fixed `Ctrl + Shift + K` fenced code block wrapping undo (`Ctrl + Z`) to restore original text and selection range atomically<br>• Added `F8` / `Esc` close shortcut support in Diff viewer (`Ctrl + D`) with editor focus restoration<br>• Added `Y2K` theme documentation across 7-language `strings.xml`, HTML user guides, and `FEATURES.md` |
| **v1.7.0** | • **Remote Document Import / Pull:** Browse and download files from configured GitHub repositories and Notion pages into new tabs (`File → Import from GitHub / Notion...`)<br>• **Remote GitHub Path Tracking & Overwrite Prevention:** Append `-HHmmss` suffix to prevent filename collisions on new posts, update original remote paths when re-publishing imported GitHub documents, and refine per-platform publish status radio buttons<br>• **Auto-Pair Settings Sync & Restoration:** Sync the Auto-Pair toggle in Settings (`Ctrl+,`) with `LargeTextEditorView`, restore bracket/quote auto-closing for Markdown and code languages, and protect Hangul IME composition<br>• **Editor, Navigation & Shortcut Polish:** Auto-create a new tab with matching extension when selecting a language (`PLAIN` button) with 0 open tabs, relax minimum font size floor (`14px`), sync sidebar bookmark shortcuts (`F2`/`Ctrl+F2`), add `Ctrl+B` to `F1` shortcut help, and verify line filtering & line cleanup tools |
| **v1.6.4** | • Extension-aware `Ctrl+Shift+P` preview (Markdown rendering for `.md`, plain text for `.txt`, monospace code block for `.json` and code files)<br>• Revamped built-in user guide (`시작하기.txt` & HTML User Guide WebView) with reopen support from Tools menu, `Ctrl+K` Command Palette, and `F1` Shortcut Help<br>• Improved Y2K theme syntax highlighting and user guide text contrast/readability<br>• Added privacy-safe GitHub Issues bug report / feature request dialog in About, with optional app version copy |
| **v1.6.2** | • Added current version display (`BuildConfig.VERSION_NAME` / `VERSION_CODE`) in About and Settings dialogs<br>• Fixed `Ctrl+T` for theme cycling, resolved `Ctrl+Shift+C` copy conflict, and added multi-line checkbox batch toggle<br>• Refined `Ctrl+Shift+K` code block shortcut priority and added full core-feature JUnit integration verification suite |
| **v1.6.1** | • Fixed Korean IME bug where preceding Hangul disappeared when typing symbols like `*` right after composition, and added regression tests<br>• Improved `Ctrl + Shift + P` Markdown preview dialog to close immediately on `Enter` and return focus to the editor |
| **v1.6.0** | • Removed in-editor Markdown inline syntax highlighting and auto-pair interference to guarantee 100% Korean/symbol input integrity and stability<br>• Preserved Markdown preview (`Ctrl+Shift+P`) and priority shortcut handling |
| **v1.5.4** | • Verified Markdown inline syntax highlighting & `Ctrl+Shift+P` preview shortcut and updated release build |
| **v1.5.3** | • Added `HighlightToken`-based Markdown inline tokenization (`**bold**`, `*italic*`, `~~strikethrough~~`, `` `code` ``) with `0..len` coverage guard and unit tests |
| **v1.5.2** | • Improved Markdown (`md`/`markdown`) inline syntax highlighting (`**bold**`, `*italic*`, `` `code` ``) and added bounds-safe scanning for malformed syntax |
| **v1.5.1** | • Fixed Save As to preserve custom extensions (`.md`, `.c`, `.py`, etc.) without appending `.txt`<br>• Added phone screen authentication guide overlay when `BiometricPrompt` runs in Samsung DeX mode |
| **v1.5.0** | • Added Command Palette (`Ctrl+K`) & Tools menu integration<br>• Interactive Status Bar (`[Ln/Col \| Encoding \| LF/CRLF \| Syntax \| Theme]`) with narrow-screen compact mode<br>• Added Empty State Quick Launcher<br>• Added Collapsible File Explorer Sidebar (`Ctrl+B`, Local SAF & WebDAV tree) with responsive layout |
| **v1.4.0** | • Samsung DeX multi-window & split-screen (half-window) responsive layout<br>• Clipboard auto-collect scrap mode & drag-and-drop text support<br>• Optional timestamp when receiving external shares (`ACTION_SEND`)<br>• SAF direct open & overwrite for Google Drive, OneDrive, and NAS |
| **v1.3.2** | • Context-aware Auto-Pair (6 pairs for code, 5 for Markdown, off for plain text) + Settings toggle<br>• Added **User Guide** to the Tools menu<br>• Fixed App Lock false trigger when returning from SAF/Photo Picker |
| **v1.3.1** | • Reorganized Shortcut Help (`F1`) into 4 categories & fixed Tools menu ordering<br>• Synced 7-language Welcome tab & fixed sponsor URL<br>• Hardened App Lock with `ACTION_SCREEN_OFF` detection |
| **v1.3.0** | • Added Biometric / Device PIN App Lock (`BiometricPrompt`)<br>• Added Markdown smart lists, formatting shortcuts (`Ctrl+Shift+C`, `Ctrl+1/2/3`, `Ctrl+Shift+K`), and `WebView` preview (`Ctrl+Shift+P`) |
| **v1.2.0 ~ v1.2.3** | • Added 7-language i18n support & `CharsetDetector` automatic encoding detection<br>• Added external Intent handling (`ACTION_VIEW`/`EDIT`/`SEND`) & About/Support dialog<br>• Configured release signing & localized remaining UI strings |
| **v1.0.0 ~ v1.1.0** | • Initial release: pure Kotlin + custom `Canvas` large-file editor<br>• 5 color themes, Notepad++-style session restoration, regex search/replace, `DiffEngine`, WebDAV sync, and external publishing |

See [FEATURES.md](FEATURES.md) for the complete feature and keyboard shortcut baseline.

---

## Build (PowerShell)

Run the following commands from the project root directory:

```powershell
# Debug APK
.\gradlew.bat assembleDebug --console=plain

# Release APK
.\gradlew.bat assembleRelease --console=plain
```

### Output APK
- **Debug:** `app\build\outputs\apk\debug\T.E.-v1.8.6-debug.apk`
- **Release:** `app\build\outputs\apk\release\T.E.-v1.8.6-release.apk`

---

## Google Play Protect Notice (Direct APK Sideloading)

When installing the release APK directly from GitHub Releases (outside the Google Play Store), Android's Google Play Protect may occasionally display an **"Unsafe app blocked / Unrecognized developer"** warning because the signing certificate is not yet registered on Google Play.

- TextEdit is **100% open-source, ad-free, tracker-free, and local-first** — every line of source code is publicly auditable in this repository.
- Network access occurs only when you explicitly invoke WebDAV or External Publish (`Ctrl+P`) over standard Android TLS (HTTPS), and saved tokens/passwords are encrypted via Android `KeyStore` (`AES/GCM`).
- If Play Protect prompts during installation, tap **More details → Install anyway** to proceed safely.
