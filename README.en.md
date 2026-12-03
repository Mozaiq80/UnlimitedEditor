# TextEdit (T.E. / UnlimitedEditor) v1.2.3

A lightweight Android (and Samsung DeX) text & code editor app built with pure Kotlin and a custom `Canvas`.

## Key Features

- **Large-file virtualization & viewport syntax highlighting:** Incremental wrap caching (`lineWrapCache`, `prefixCounts`) and viewport-only token rendering
- **Samsung DeX & hardware keyboard shortcuts:** `Ctrl+Arrows`, `Ctrl+Shift+Arrows`, `Ctrl+Backspace/Delete`, `Esc/F10`, `F6`, `F1`
- **Notepad++-style session restoration:** Persistent open tabs, unsaved drafts (`session_drafts`), cursor, and scroll state
- **Regex search/replace & line filtering:** `Ctrl+F/H` (capture groups `$1`/`$2`) and `Ctrl+Shift+F` line filtering to a new tab
- **Side-by-side diff & merge (`DiffEngine`):** `Ctrl+D`, `Up/Down` block navigation, `Alt+Left/Right` merge, `Ctrl+Z/Y` undo/redo
- **SAF file open/save & encoding detection:** Standard Android SAF (`ACTION_OPEN_DOCUMENT` / `ACTION_CREATE_DOCUMENT`) with automatic charset detection
- **WebDAV sync & external publishing:** `Ctrl+Shift+O/U` remote browse/upload, `Ctrl+P` publish (WordPress, GitHub, Notion, HTML clipboard), and `ACTION_VIEW`/`EDIT`/`SEND` integration
- **Multi-language UI (7 languages):** `English`, `한국어`, `Español`, `Português`, `简体中文`, `繁體中文`, `日本語` (System Default tracking + manual selection in Settings)

## Build (PowerShell)

Run the following commands from the project root directory:

```powershell
# Debug APK
.\gradlew.bat assembleDebug --console=plain

# Release APK
.\gradlew.bat assembleRelease --console=plain
```

### Output APK
- **Debug:** `app\build\outputs\apk\debug\T.E.-v1.2.3-debug.apk`
- **Release:** `app\build\outputs\apk\release\T.E.-v1.2.3-release.apk`
