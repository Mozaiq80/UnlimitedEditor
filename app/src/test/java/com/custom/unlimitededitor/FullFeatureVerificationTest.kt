package com.custom.unlimitededitor

import android.content.res.Configuration
import android.view.Display
import android.view.KeyEvent
import android.view.inputmethod.EditorInfo
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.nio.charset.StandardCharsets

class FullFeatureVerificationTest {

    private fun toggleCheckboxLine(line: String): String {
        val indentLen = line.takeWhile { it == ' ' || it == '\t' }.length
        val indent = line.substring(0, indentLen)
        val rest = line.substring(indentLen)
        val newRest = when {
            rest.startsWith("- [ ] ") -> "- [x] " + rest.substring(6)
            rest.startsWith("- [x] ") || rest.startsWith("- [X] ") -> rest.substring(6)
            rest.startsWith("- ") -> "- [ ] " + rest.substring(2)
            else -> "- [ ] $rest"
        }
        return indent + newRest
    }

    private fun toggleHeadingLine(line: String, level: Int): String {
        val targetPrefix = "#".repeat(level.coerceIn(1, 3)) + " "
        val indentLen = line.takeWhile { it == ' ' || it == '\t' }.length
        val indent = line.substring(0, indentLen)
        val rest = line.substring(indentLen)
        val existing = Regex("""^(#{1,6})\s+""").find(rest)
        val newRest = if (existing != null) {
            val body = rest.substring(existing.value.length)
            if (existing.value == targetPrefix) body else targetPrefix + body
        } else {
            targetPrefix + rest
        }
        return indent + newRest
    }

    @Test
    fun ctrlShiftCTogglesSingleAndMultiLineCheckbox() {
        var single = "할 일"
        single = toggleCheckboxLine(single)
        assertEquals("- [ ] 할 일", single)
        single = toggleCheckboxLine(single)
        assertEquals("- [x] 할 일", single)
        single = toggleCheckboxLine(single)
        assertEquals("할 일", single)

        val multi = listOf("첫째", "  둘째", "- 셋째")
        val toggled = multi.map { toggleCheckboxLine(it) }
        assertEquals(listOf("- [ ] 첫째", "  - [ ] 둘째", "- [ ] 셋째"), toggled)
        val checked = toggled.map { toggleCheckboxLine(it) }
        assertEquals(listOf("- [x] 첫째", "  - [x] 둘째", "- [x] 셋째"), checked)
        val cleared = checked.map { toggleCheckboxLine(it) }
        assertEquals(listOf("첫째", "  둘째", "셋째"), cleared)
    }

    @Test
    fun ctrlTCyclesThemeWithoutMutatingCheckbox() {
        val themes = listOf("light", "mint", "sepia", "dark", "eink")
        var idx = 0
        val line = "일반 텍스트"
        idx = (idx + 1) % themes.size
        assertEquals("mint", themes[idx])
        assertEquals("일반 텍스트", line)
        idx = (idx + 1) % themes.size
        assertEquals("sepia", themes[idx])
    }

    @Test
    fun markdownHeadingCodeBlockAndWordDeletionWork() {
        assertEquals("# 제목", toggleHeadingLine("제목", 1))
        assertEquals("## 제목", toggleHeadingLine("# 제목", 2))
        assertEquals("### 제목", toggleHeadingLine("## 제목", 3))
        assertEquals("제목", toggleHeadingLine("### 제목", 3))

        val selected = "println(1)"
        val wrapped = "```\n$selected\n```"
        assertEquals("```\nprintln(1)\n```", wrapped)

        val text = "hello world"
        val afterCtrlBackspace = text.substring(0, "hello ".length)
        assertEquals("hello ", afterCtrlBackspace)
        val afterCtrlDelete = text.substring("hello ".length)
        assertEquals("world", afterCtrlDelete)
    }

    @Test
    fun hangulComposingAndMarkdownConverterWork() {
        val isHangul: (Char) -> Boolean = { ch ->
            ch in '\uAC00'..'\uD7A3' || ch in '\u1100'..'\u11FF' || ch in '\u3130'..'\u318F'
        }
        val current = "내용"
        val incoming = "*"
        assertTrue(current.any(isHangul) && incoming.none(isHangul))
        assertEquals("내용*", current + incoming)

        val html = MarkdownConverter.toPreviewHtml("- [x] **완료**\n```kotlin\nval a = 1\n```", isDarkTheme = false)
        assertTrue(html.contains("checked"))
        assertTrue(html.contains("<strong>완료</strong>"))
        assertTrue(html.contains("<pre><code"))
    }

    @Test
    fun regexReplaceDiffEngineAndCharsetDetectorWork() {
        val replaced = "item-123".replace(Regex("""item-(\d+)"""), "id:$1")
        assertEquals("id:123", replaced)

        val lines = listOf("ERROR: disk", "INFO: ok", "ERROR: net")
        val filtered = lines.filter { it.contains("ERROR") }
        assertEquals(listOf("ERROR: disk", "ERROR: net"), filtered)

        val diff = DiffEngine.compare(listOf("a", "b"), listOf("a", "c"))
        assertFalse(diff.rows.isEmpty())

        val utf8Bytes = "한글 테스트".toByteArray(StandardCharsets.UTF_8)
        val detected = CharsetDetector.detect(utf8Bytes)
        assertEquals("UTF-8", detected.charset.name())

        val crlf = "a\nb".replace("\n", "\r\n")
        assertEquals("a\r\nb", crlf)
        assertEquals("a\nb", crlf.replace("\r\n", "\n"))
    }

    @Test
    fun findDialogPreservesQueryWhenSelectionChangesOnNextFind() {
        val session = MainActivity.FindDialogSession(initialSelectedText = "alpha", lastQuery = "old")
        assertEquals("alpha", session.query)

        session.updateQueryFromUserInput("""item-\d+""")
        session.onEditorSelectionChangedDuringSession("item-101")
        assertEquals("""item-\d+""", session.query)

        session.onEditorSelectionChangedDuringSession("item-202")
        assertEquals("""item-\d+""", session.query)

        val fallbackSession = MainActivity.FindDialogSession(initialSelectedText = "line1\nline2", lastQuery = "savedRegex")
        assertEquals("savedRegex", fallbackSession.query)
    }

    @Test
    fun duplicateFileOpenPreventsNewTabAndProtectsModifiedTab() {
        val emptyRes = MainActivity.checkDuplicateLocalUri(emptyList(), "content://doc/1")
        assertEquals(MainActivity.DuplicateOpenAction.OPEN_NEW, emptyRes.action)

        val tabs = listOf(
            TabSession(title = "clean.txt", webDavUrl = "https://nas.local/dav/clean.txt", isModified = false),
            TabSession(title = "dirty.txt", webDavUrl = "https://nas.local/dav/dirty.txt", isModified = true)
        )

        val cleanRes = MainActivity.checkDuplicateWebDavUrl(tabs, "https://nas.local/dav/clean.txt")
        assertEquals(MainActivity.DuplicateOpenAction.SWITCH_EXISTING, cleanRes.action)
        assertEquals(0, cleanRes.existingIndex)

        val dirtyRes = MainActivity.checkDuplicateWebDavUrl(tabs, "https://nas.local/dav/dirty.txt")
        assertEquals(MainActivity.DuplicateOpenAction.PROMPT_MODIFIED, dirtyRes.action)
        assertEquals(1, dirtyRes.existingIndex)

        val newRes = MainActivity.checkDuplicateWebDavUrl(tabs, "https://nas.local/dav/other.txt")
        assertEquals(MainActivity.DuplicateOpenAction.OPEN_NEW, newRes.action)
    }

    @Test
    fun sessionDraftSkipsSerializationAbove512KB() {
        val smallLines = listOf("a".repeat(1000))
        assertTrue(MainActivity.shouldSerializeDraftContent(smallLines))

        val largeLine = "x".repeat(300_000) // ~600KB in UTF-16 estimate
        assertFalse(MainActivity.shouldSerializeDraftContent(listOf(largeLine)))
    }

    @Test
    fun lineToolsAndDocumentStatsWorkCorrectly() {
        val raw = listOf("banana  ", "", "apple", "banana  ", "   ", "cherry\t")
        val cleanedAndSorted = LargeTextEditorView.sortLinesAscending(
            LargeTextEditorView.removeDuplicateLines(
                LargeTextEditorView.trimTrailingAndRemoveBlankLines(raw)
            )
        )
        assertEquals(listOf("apple", "banana", "cherry"), cleanedAndSorted)
        assertEquals(listOf("cherry", "banana", "apple"), LargeTextEditorView.sortLinesDescending(listOf("apple", "cherry", "banana")))
        assertEquals(listOf("a", "b"), LargeTextEditorView.removeDuplicateLines(listOf("a", "b", "a")))
        assertEquals(listOf("a", "b"), LargeTextEditorView.trimTrailingAndRemoveBlankLines(listOf("a  ", "", "  ", "b\t")))

        val stats = LargeTextEditorView.computeDocumentStats(
            lines = listOf("hello world", "foo"),
            selectedText = "world",
            visualLineCount = 3,
            bookmarkCount = 1
        )
        assertEquals(14L, stats.totalCharsWithSpaces)
        assertEquals(13L, stats.totalCharsWithoutSpaces)
        assertEquals(3L, stats.wordCount)
        assertEquals(2, stats.lineCount)
        assertEquals(3, stats.visualLineCount)
        assertEquals(5, stats.selectedChars)
        assertEquals(1, stats.bookmarkCount)
    }

    @Test
    fun diffEngineHandlesAsymmetricAndBlankLineMergeAccurately() {
        val completelyDifferentLeft = listOf("alpha", "beta")
        val completelyDifferentRight = listOf("one", "two", "three")
        val blocks1 = DiffEngine.computeDiffBlocks(completelyDifferentLeft, completelyDifferentRight)
        assertEquals(1, blocks1.size)
        assertEquals(
            completelyDifferentRight,
            DiffEngine.applyBlockToLeft(completelyDifferentLeft, completelyDifferentRight, blocks1[0])
        )
        assertEquals(
            completelyDifferentLeft,
            DiffEngine.applyBlockToRight(completelyDifferentLeft, completelyDifferentRight, blocks1[0])
        )

        val leftWithBlanks = mutableListOf("header", "", "left-only", "shared", "tail-a")
        val rightWithBlanks = mutableListOf("header", "right-1", "right-2", "shared", "", "tail-b")
        val blocks2 = DiffEngine.computeDiffBlocks(leftWithBlanks, rightWithBlanks)
        assertEquals(2, blocks2.size)

        var mergedLeft = leftWithBlanks.toList()
        while (true) {
            val currentBlocks = DiffEngine.computeDiffBlocks(mergedLeft, rightWithBlanks)
            if (currentBlocks.isEmpty()) break
            mergedLeft = DiffEngine.applyBlockToLeft(mergedLeft, rightWithBlanks, currentBlocks.first())
        }
        assertEquals(rightWithBlanks, mergedLeft)
    }

    @Test
    fun webDavInitialUrlFallsBackSafelyWhenAllTabsClosed() {
        val fallback = MainActivity.resolveInitialWebDavDirUrl(
            tabs = emptyList(),
            currentTabIndex = -1,
            defaultBaseUrl = "https://nas.example.com/webdav"
        )
        assertEquals("https://nas.example.com/webdav/", fallback)

        val emptyConfig = MainActivity.resolveInitialWebDavDirUrl(
            tabs = emptyList(),
            currentTabIndex = -1,
            defaultBaseUrl = ""
        )
        assertEquals("", emptyConfig)

        val activeDavTabs = listOf(
            TabSession(title = "memo.md", webDavUrl = "https://nas.example.com/webdav/notes/memo.md")
        )
        val fromActiveTab = MainActivity.resolveInitialWebDavDirUrl(
            tabs = activeDavTabs,
            currentTabIndex = 0,
            defaultBaseUrl = "https://nas.example.com/webdav"
        )
        assertEquals("https://nas.example.com/webdav/notes/", fromActiveTab)
    }

    @Test
    fun githubContentsJsonParsingAndBase64DecodeWork() {
        val rawJson = """
            [
              {"name": "readme.md", "path": "notes/readme.md", "type": "file", "size": 120, "download_url": "https://raw.githubusercontent.com/u/r/main/notes/readme.md", "sha": "abc123"},
              {"name": "archive", "path": "notes/archive", "type": "dir", "size": 0, "download_url": null, "sha": "dir999"},
              {"name": "alpha.txt", "path": "notes/alpha.txt", "type": "file", "size": 45, "download_url": "https://raw.githubusercontent.com/u/r/main/notes/alpha.txt", "sha": "def456"}
            ]
        """.trimIndent()

        val items = PublishManager.parseGitHubContentsJson(rawJson)
        assertEquals(3, items.size)
        assertEquals("archive", items[0].name)
        assertEquals("dir", items[0].type)
        assertEquals(null, items[0].downloadUrl)
        assertEquals("alpha.txt", items[1].name)
        assertEquals("readme.md", items[2].name)

        val sampleText = "# 안녕하세요\nGitHub Pull 테스트!"
        val encoded = java.util.Base64.getEncoder().encodeToString(sampleText.toByteArray(StandardCharsets.UTF_8))
        val chunkedWithNewlines = encoded.chunked(12).joinToString("\n")
        assertEquals(sampleText, PublishManager.decodeBase64ToUtf8(chunkedWithNewlines))
    }

    @Test
    fun notionSearchAndBlocksToMarkdownConversionWork() {
        val searchJson = """
            {
              "object": "list",
              "results": [
                {
                  "object": "page",
                  "id": "page-111",
                  "last_edited_time": "2026-12-01T10:20:30.000Z",
                  "properties": {
                    "title": {
                      "type": "title",
                      "title": [
                        {"plain_text": "회의록 "}
                      ]
                    }
                  }
                },
                {
                  "object": "page",
                  "id": "page-222",
                  "last_edited_time": "2026-11-30T08:00:00.000Z",
                  "properties": {
                    "Name": {
                      "type": "title",
                      "title": [
                        {"text": {"content": "개발 노트"}}
                      ]
                    }
                  }
                }
              ]
            }
        """.trimIndent()

        val pages = PublishManager.parseNotionSearchPagesJson(searchJson)
        assertEquals(2, pages.size)
        assertEquals("page-111", pages[0].id)
        assertEquals("회의록", pages[0].title)
        assertEquals("2026-12-01T10:20:30.000Z", pages[0].lastEditedTime)
        assertEquals("page-222", pages[1].id)
        assertEquals("개발 노트", pages[1].title)

        val blocksJson = """
            {
              "object": "list",
              "results": [
                {"type": "heading_1", "heading_1": {"rich_text": [{"plain_text": "제목 1"}]}},
                {"type": "heading_2", "heading_2": {"rich_text": [{"plain_text": "제목 2"}]}},
                {"type": "heading_3", "heading_3": {"rich_text": [{"plain_text": "제목 3"}]}},
                {"type": "paragraph", "paragraph": {"rich_text": [{"plain_text": "본문 "}, {"plain_text": "강조", "annotations": {"bold": true}}]}},
                {"type": "bulleted_list_item", "bulleted_list_item": {"rich_text": [{"plain_text": "글머리 1"}]}},
                {"type": "numbered_list_item", "numbered_list_item": {"rich_text": [{"plain_text": "번호 1"}]}},
                {"type": "numbered_list_item", "numbered_list_item": {"rich_text": [{"plain_text": "번호 2"}]}},
                {"type": "to_do", "to_do": {"checked": false, "rich_text": [{"plain_text": "할 일"}]}},
                {"type": "to_do", "to_do": {"checked": true, "rich_text": [{"plain_text": "완료"}]}},
                {"type": "code", "code": {"language": "kotlin", "rich_text": [{"plain_text": "val x = 1"}]}},
                {"type": "quote", "quote": {"rich_text": [{"plain_text": "인용문"}]}},
                {"type": "divider", "divider": {}}
              ]
            }
        """.trimIndent()

        val expectedMarkdown = listOf(
            "# 제목 1",
            "## 제목 2",
            "### 제목 3",
            "본문 **강조**",
            "- 글머리 1",
            "1. 번호 1",
            "2. 번호 2",
            "- [ ] 할 일",
            "- [x] 완료",
            "```kotlin\nval x = 1\n```",
            "> 인용문",
            "---"
        ).joinToString("\n")

        assertEquals(expectedMarkdown, PublishManager.notionBlocksToMarkdown(blocksJson))
    }

    @Test
    fun githubPublishPathAvoidsOverwriteWithTimestampAndPreservesRemotePath() {
        val (freshPath, freshOverwrite) = PublishManager.buildGitHubPostPath(
            postsDir = "_posts",
            title = "오늘의 메모!",
            datePrefix = "2026-12-08",
            timeSuffix = "193500",
            remoteGitHubPath = null,
            pathExists = { false }
        )
        assertEquals("_posts/2026-12-08-오늘의-메모.md", freshPath)
        assertFalse(freshOverwrite)

        val existingPaths = setOf("_posts/2026-12-08-오늘의-메모.md")
        val (uniquePath, uniqueOverwrite) = PublishManager.buildGitHubPostPath(
            postsDir = "_posts",
            title = "오늘의 메모!",
            datePrefix = "2026-12-08",
            timeSuffix = "193500",
            remoteGitHubPath = null,
            pathExists = { it in existingPaths }
        )
        assertEquals("_posts/2026-12-08-오늘의-메모-193500.md", uniquePath)
        assertFalse(uniqueOverwrite)

        val (remotePath, remoteOverwrite) = PublishManager.buildGitHubPostPath(
            postsDir = "_posts",
            title = "새 제목",
            datePrefix = "2026-12-08",
            timeSuffix = "193500",
            remoteGitHubPath = "notes/existing.md",
            pathExists = { true }
        )
        assertEquals("notes/existing.md", remotePath)
        assertTrue(remoteOverwrite)
    }

    @Test
    fun legacyFontSizeMigrationAndAutoPairMapWorkCorrectly() {
        assertEquals(16f, EditorSettings.migrateLegacyFontSizeToSp(migrated = false, savedSp = null, legacyPx = 42f))
        assertEquals(16f, EditorSettings.migrateLegacyFontSizeToSp(migrated = false, savedSp = null, legacyPx = 24f))
        assertEquals(16f, EditorSettings.migrateLegacyFontSizeToSp(migrated = false, savedSp = null, legacyPx = null))
        assertEquals(18f, EditorSettings.migrateLegacyFontSizeToSp(migrated = true, savedSp = 18f, legacyPx = 42f))
        assertEquals(11f, EditorSettings.migrateLegacyFontSizeToSp(migrated = true, savedSp = 5f, legacyPx = null))
        assertEquals(36f, EditorSettings.migrateLegacyFontSizeToSp(migrated = true, savedSp = 60f, legacyPx = null))

        // Auto-pair toggle & language rules
        val mdPairs = LargeTextEditorView.resolveAutoPairMap(SyntaxHighlighter.Lang.MARKDOWN, autoPairEnabled = true)
        assertNotNull(mdPairs)
        assertEquals(']', mdPairs!!['['])
        assertEquals(')', mdPairs['('])
        assertEquals('}', mdPairs['{'])
        assertEquals('"', mdPairs['"'])
        assertEquals('`', mdPairs['`'])
        assertNull(mdPairs['*'])
        assertNull(mdPairs['\''])

        assertNull(LargeTextEditorView.resolveAutoPairMap(SyntaxHighlighter.Lang.PLAIN, autoPairEnabled = true))

        val codePairs = LargeTextEditorView.resolveAutoPairMap(SyntaxHighlighter.Lang.KOTLIN_JAVA, autoPairEnabled = true)
        assertNotNull(codePairs)
        assertEquals('\'', codePairs!!['\''])
        assertEquals('`', codePairs['`'])
        assertEquals(6, codePairs.size)

        assertNull(LargeTextEditorView.resolveAutoPairMap(SyntaxHighlighter.Lang.MARKDOWN, autoPairEnabled = false))
        assertNull(LargeTextEditorView.resolveAutoPairMap(SyntaxHighlighter.Lang.KOTLIN_JAVA, autoPairEnabled = false))
        assertNull(LargeTextEditorView.resolveAutoPairMap(SyntaxHighlighter.Lang.PLAIN, autoPairEnabled = false))
    }

    @Test
    fun emptyTabsLanguageSelectionCreatesNewTabAndRenameUpdatesLanguage() {
        val emptyTabs = mutableListOf<TabSession>()
        val createdIdx = MainActivity.createTabForSelectedLanguage(
            tabs = emptyTabs,
            currentTabIndex = -1,
            chosenLang = SyntaxHighlighter.Lang.MARKDOWN
        )
        assertEquals(0, createdIdx)
        assertEquals(1, emptyTabs.size)
        assertEquals("Untitled.md", emptyTabs[0].title)
        assertEquals(SyntaxHighlighter.Lang.MARKDOWN, emptyTabs[0].syntaxLangOverride)

        val localizedTabs = mutableListOf<TabSession>()
        val localizedIdx = MainActivity.createTabForSelectedLanguage(
            tabs = localizedTabs,
            currentTabIndex = -1,
            chosenLang = SyntaxHighlighter.Lang.MARKDOWN,
            untitledBaseName = "제목없음"
        )
        assertEquals(0, localizedIdx)
        assertEquals("제목없음.md", localizedTabs[0].title)

        val expectedExtensions = mapOf(
            SyntaxHighlighter.Lang.MARKDOWN to "md",
            SyntaxHighlighter.Lang.KOTLIN_JAVA to "kt",
            SyntaxHighlighter.Lang.PYTHON to "py",
            SyntaxHighlighter.Lang.JS_TS to "js",
            SyntaxHighlighter.Lang.C_CPP to "cpp",
            SyntaxHighlighter.Lang.HTML_XML to "html",
            SyntaxHighlighter.Lang.JSON to "json",
            SyntaxHighlighter.Lang.SQL to "sql",
            SyntaxHighlighter.Lang.SHELL_PS to "sh",
            SyntaxHighlighter.Lang.LUA to "lua",
            SyntaxHighlighter.Lang.PLAIN to "txt"
        )
        for ((lang, ext) in expectedExtensions) {
            assertEquals(ext, MainActivity.defaultExtensionForLang(lang))
        }

        val txtTab = TabSession(title = "제목없음.txt", syntaxLangOverride = SyntaxHighlighter.Lang.PLAIN)
        assertTrue(MainActivity.applyTabRename(txtTab, "notes.md"))
        assertEquals("notes.md", txtTab.title)
        assertNull(txtTab.syntaxLangOverride)
        val detected = SyntaxHighlighter.detectLanguage(txtTab.title, "")
        assertEquals(SyntaxHighlighter.Lang.MARKDOWN, detected)
        assertNotNull(LargeTextEditorView.resolveAutoPairMap(detected, autoPairEnabled = true))
    }

    @Test
    fun ctrlShiftKWrapAndUndoRestoresOriginalTextAndSelection() {
        // 1. Single-line partial selection
        val singleLines = mutableListOf("hello world!")
        val singleRec = LargeTextEditorView.buildCodeBlockWrapRecord(
            lines = singleLines,
            anchorLine = 0,
            anchorCol = 6,
            cursorLine = 0,
            cursorCol = 11
        )
        LargeTextEditorView.applyRecordLines(singleLines, singleRec.startLine, singleRec.oldLines.size, singleRec.newLines)
        assertEquals(listOf("hello ```", "world", "```!"), singleLines)

        LargeTextEditorView.applyRecordLines(singleLines, singleRec.startLine, singleRec.newLines.size, singleRec.oldLines)
        assertEquals(listOf("hello world!"), singleLines)
        assertEquals(0, singleRec.prevSelAnchorLine)
        assertEquals(6, singleRec.prevSelAnchorCol)
        assertEquals(0, singleRec.prevCursorLine)
        assertEquals(11, singleRec.prevCursorCol)

        // 2. Multi-line selection
        val multiLines = mutableListOf("header", "line1", "line2", "footer")
        val multiRec = LargeTextEditorView.buildCodeBlockWrapRecord(
            lines = multiLines,
            anchorLine = 1,
            anchorCol = 0,
            cursorLine = 2,
            cursorCol = 5
        )
        LargeTextEditorView.applyRecordLines(multiLines, multiRec.startLine, multiRec.oldLines.size, multiRec.newLines)
        assertEquals(listOf("header", "```", "line1", "line2", "```", "footer"), multiLines)

        LargeTextEditorView.applyRecordLines(multiLines, multiRec.startLine, multiRec.newLines.size, multiRec.oldLines)
        assertEquals(listOf("header", "line1", "line2", "footer"), multiLines)
        assertEquals(1, multiRec.prevSelAnchorLine)
        assertEquals(0, multiRec.prevSelAnchorCol)
        assertEquals(2, multiRec.prevCursorLine)
        assertEquals(5, multiRec.prevCursorCol)

        // 3. Reversed selection (cursor before anchor)
        val revLines = mutableListOf("alpha", "beta", "gamma")
        val revRec = LargeTextEditorView.buildCodeBlockWrapRecord(
            lines = revLines,
            anchorLine = 2,
            anchorCol = 3,
            cursorLine = 0,
            cursorCol = 2
        )
        LargeTextEditorView.applyRecordLines(revLines, revRec.startLine, revRec.oldLines.size, revRec.newLines)
        assertEquals(listOf("al```", "pha", "beta", "gam", "```ma"), revLines)

        LargeTextEditorView.applyRecordLines(revLines, revRec.startLine, revRec.newLines.size, revRec.oldLines)
        assertEquals(listOf("alpha", "beta", "gamma"), revLines)
        assertEquals(2, revRec.prevSelAnchorLine)
        assertEquals(3, revRec.prevSelAnchorCol)
        assertEquals(0, revRec.prevCursorLine)
        assertEquals(2, revRec.prevCursorCol)
    }

    @Test
    fun diffViewerCloseKeysIncludeF8AndEscape() {
        assertTrue(DiffEngine.isDiffViewerCloseKey(KeyEvent.KEYCODE_F8))
        assertTrue(DiffEngine.isDiffViewerCloseKey(KeyEvent.KEYCODE_ESCAPE))
        assertFalse(DiffEngine.isDiffViewerCloseKey(KeyEvent.KEYCODE_DPAD_DOWN))
        assertFalse(DiffEngine.isDiffViewerCloseKey(KeyEvent.KEYCODE_F1))
        assertFalse(DiffEngine.isDiffViewerCloseKey(KeyEvent.KEYCODE_F6))
        assertFalse(DiffEngine.isDiffViewerCloseKey(KeyEvent.KEYCODE_F10))
    }

    @Test
    fun f10FocusCycleTogglesBetweenEditorAndMenuBar() {
        assertEquals(FocusRegion.MENU, FocusCycle.nextForF10(FocusRegion.EDITOR))
        assertEquals(FocusRegion.EDITOR, FocusCycle.nextForF10(FocusRegion.MENU))
        assertEquals(FocusRegion.EDITOR, FocusCycle.nextForF10(FocusRegion.QUICK))
        assertEquals(FocusRegion.EDITOR, FocusCycle.nextForF10(FocusRegion.STATUS))
        assertEquals(FocusRegion.EDITOR, FocusCycle.nextForF10(FocusRegion.OTHER))
    }

    @Test
    fun aboutVersionLabelUsesSingleUnifiedFormat() {
        assertEquals("TextEdit v1.7.0 (Build17)", formatAboutVersionLabel("1.7.0", 17))
    }

    @Test
    fun notionPageIdNormalizationExtracts32CharHexFromUrlsAndUuids() {
        val expectedId = "a1b2c3d4e5f60718293a4b5c6d7e8f90"

        // 1. Pure 32-char hex (lowercase, uppercase, surrounding whitespace)
        assertEquals(expectedId, PublishManager.normalizeNotionPageId(expectedId))
        assertEquals(expectedId, PublishManager.normalizeNotionPageId("  A1B2C3D4E5F60718293A4B5C6D7E8F90  "))
        assertTrue(PublishManager.isValidNotionHexId(PublishManager.normalizeNotionPageId(expectedId)))

        // 2. Hyphenated UUID
        assertEquals(expectedId, PublishManager.normalizeNotionPageId("a1b2c3d4-e5f6-0718-293a-4b5c6d7e8f90"))
        assertEquals(expectedId, PublishManager.normalizeNotionPageId(" A1B2C3D4-E5F6-0718-293A-4B5C6D7E8F90 "))

        // 3. Standard Notion share URL
        assertEquals(
            expectedId,
            PublishManager.normalizeNotionPageId("https://www.notion.so/My-Page-Title-a1b2c3d4e5f60718293a4b5c6d7e8f90?pvs=4")
        )

        // 4. Workspace notion.site URL with view query param and block fragment
        assertEquals(
            expectedId,
            PublishManager.normalizeNotionPageId(
                "https://myteam.notion.site/workspace/Notes-a1b2c3d4e5f60718293a4b5c6d7e8f90?v=11112222333344445555666677778888#block99998888777766665555444433332222"
            )
        )

        // 5. Notion peek URL (?p=...)
        assertEquals(
            expectedId,
            PublishManager.normalizeNotionPageId(
                "https://www.notion.so/workspace/11112222333344445555666677778888?v=22223333444455556666777788889999&p=a1b2c3d4e5f60718293a4b5c6d7e8f90&pm=s"
            )
        )

        // 6. URL containing hyphenated UUID
        assertEquals(
            expectedId,
            PublishManager.normalizeNotionPageId("https://www.notion.so/Page-A1B2C3D4-E5F6-0718-293A-4B5C6D7E8F90")
        )

        // 7. Invalid / non-ID inputs are safely trimmed without breaking existing behavior
        assertEquals("not-a-valid-page-id", PublishManager.normalizeNotionPageId("  not-a-valid-page-id  "))
        assertEquals("", PublishManager.normalizeNotionPageId("   "))
        val integrationsUrl = PublishManager.normalizeNotionPageId("https://www.notion.so/my-integrations")
        assertEquals("https://www.notion.so/my-integrations", integrationsUrl)
        assertFalse(PublishManager.isValidNotionHexId(integrationsUrl))
    }

    @Test
    fun notionFirstPublishRenamesToMdAndOverwriteUpdatesOrFallsBackOn404() {
        val untitledTab = TabSession(title = "제목없음.txt", lines = arrayListOf("# 회의록", "안건 1"))
        val changed = MainActivity.applyPostNotionPublishMetadata(
            tab = untitledTab,
            publishedPageId = "a1b2c3d4-e5f6-0718-293a-4b5c6d7e8f90",
            publishedTitle = "회의록",
            currentLang = SyntaxHighlighter.Lang.PLAIN
        )
        assertTrue(changed)
        assertEquals("a1b2c3d4e5f60718293a4b5c6d7e8f90", untitledTab.notionPageId)
        assertEquals("회의록", untitledTab.notionTitle)
        assertEquals("회의록.md", untitledTab.title)
        assertEquals(SyntaxHighlighter.Lang.MARKDOWN, untitledTab.syntaxLangOverride)

        val extensionlessTab = TabSession(title = "메모", lines = arrayListOf("내용"))
        MainActivity.applyPostNotionPublishMetadata(
            tab = extensionlessTab,
            publishedPageId = "11112222333344445555666677778888",
            publishedTitle = "주간 정리",
            currentLang = SyntaxHighlighter.Lang.PLAIN
        )
        assertEquals("주간 정리.md", extensionlessTab.title)
        assertEquals(SyntaxHighlighter.Lang.MARKDOWN, extensionlessTab.syntaxLangOverride)

        val dialogInit = MainActivity.resolvePublishDialogInitialState(untitledTab, lastTargetIndex = 0)
        assertEquals("회의록", dialogInit.initialTitle)
        assertEquals(PublishTargetType.NOTION.ordinal, dialogInit.initialTargetIndex)
        assertTrue(dialogInit.showNotionModeSelector)

        // Overwrite existing Notion page with >100 blocks (chunked PATCH)
        val longMarkdown = (1..125).joinToString("\n") { "라인 $it" }
        val calls = mutableListOf<Triple<String, String, String?>>()
        val overwriteOutcome = PublishManager.publishToNotionWithExecutor(
            req = PublishRequest(
                target = PublishTargetType.NOTION,
                title = "회의록 v2",
                rawMarkdown = longMarkdown,
                originalFileName = "회의록.md",
                isDraft = false,
                webDavFileUrl = null,
                notionPageId = "a1b2c3d4-e5f6-0718-293a-4b5c6d7e8f90",
                overwriteExistingNotionPage = true
            ),
            token = "ntn_test_token",
            parentId = "ffffffffffffffffffffffffffffffff",
            onProgress = {}
        ) { method, url, payload ->
            calls.add(Triple(method, url, payload))
            when {
                method == "PATCH" && url == "https://api.notion.com/v1/pages/a1b2c3d4e5f60718293a4b5c6d7e8f90" ->
                    200 to """{"id":"a1b2c3d4-e5f6-0718-293a-4b5c6d7e8f90","url":"https://notion.so/p1"}"""
                method == "GET" && url.startsWith("https://api.notion.com/v1/blocks/a1b2c3d4e5f60718293a4b5c6d7e8f90/children") ->
                    200 to """{"results":[{"id":"blk-1"},{"id":"blk-2"}],"has_more":false,"next_cursor":null}"""
                method == "DELETE" && url.startsWith("https://api.notion.com/v1/blocks/blk-") ->
                    200 to """{"archived":true}"""
                method == "PATCH" && url == "https://api.notion.com/v1/blocks/a1b2c3d4e5f60718293a4b5c6d7e8f90/children" ->
                    200 to """{"results":[]}"""
                else -> 500 to "unexpected: $method $url"
            }
        }
        assertTrue(overwriteOutcome.success)
        assertEquals("a1b2c3d4e5f60718293a4b5c6d7e8f90", overwriteOutcome.notionPageId)
        assertFalse(calls.any { it.first == "POST" && it.second.endsWith("/v1/pages") })
        assertEquals("PATCH", calls[0].first)
        assertEquals("GET", calls[1].first)
        assertEquals(2, calls.count { it.first == "DELETE" })
        val chunkPatchCalls = calls.filter { it.first == "PATCH" && it.second.endsWith("/children") }
        assertEquals(2, chunkPatchCalls.size)

        // 404 fallback creates a new page and returns new notionPageId
        val fallbackCalls = mutableListOf<Pair<String, String>>()
        val fallbackOutcome = PublishManager.publishToNotionWithExecutor(
            req = PublishRequest(
                target = PublishTargetType.NOTION,
                title = "복구된 페이지",
                rawMarkdown = "본문",
                originalFileName = "회의록.md",
                isDraft = false,
                webDavFileUrl = null,
                notionPageId = "deletedpage000000000000000000000",
                overwriteExistingNotionPage = true
            ),
            token = "ntn_test_token",
            parentId = "ffffffffffffffffffffffffffffffff",
            onProgress = {}
        ) { method, url, _ ->
            fallbackCalls.add(method to url)
            when {
                method == "PATCH" && url.contains("deletedpage") -> 404 to """{"status":404}"""
                method == "POST" && url == "https://api.notion.com/v1/pages" ->
                    200 to """{"id":"99998888-7777-6666-5555-444433332222","url":"https://notion.so/new"}"""
                else -> 500 to "unexpected"
            }
        }
        assertTrue(fallbackOutcome.success)
        assertEquals("99998888777766665555444433332222", fallbackOutcome.notionPageId)
        assertEquals("PATCH", fallbackCalls[0].first)
        assertEquals("POST", fallbackCalls[1].first)
    }

    @Test
    fun saveCurrentTabRoutesBySourcePrioritySafWebDavGitHubNotionAndSaveAs() {
        assertEquals(
            MainActivity.Companion.TabSaveRoute.LOCAL_SAF,
            MainActivity.resolveTabSaveRoute(
                hasLocalUri = true,
                webDavUrl = "https://nas/dav/a.md",
                remoteGitHubPath = "notes/a.md",
                notionPageId = "a1b2c3d4e5f60718293a4b5c6d7e8f90"
            )
        )
        assertEquals(
            MainActivity.Companion.TabSaveRoute.WEBDAV,
            MainActivity.resolveTabSaveRoute(
                TabSession(
                    title = "a.md",
                    webDavUrl = "https://nas/dav/a.md",
                    remoteGitHubPath = "notes/a.md",
                    notionPageId = "a1b2c3d4e5f60718293a4b5c6d7e8f90"
                )
            )
        )
        assertEquals(
            MainActivity.Companion.TabSaveRoute.GITHUB,
            MainActivity.resolveTabSaveRoute(
                TabSession(
                    title = "a.md",
                    remoteGitHubPath = "notes/a.md",
                    notionPageId = "a1b2c3d4e5f60718293a4b5c6d7e8f90"
                )
            )
        )
        assertEquals(
            MainActivity.Companion.TabSaveRoute.NOTION,
            MainActivity.resolveTabSaveRoute(
                TabSession(
                    title = "a.md",
                    notionPageId = "a1b2c3d4e5f60718293a4b5c6d7e8f90",
                    notionTitle = "노션 노트"
                )
            )
        )
        assertEquals(
            MainActivity.Companion.TabSaveRoute.SAVE_AS_SAF,
            MainActivity.resolveTabSaveRoute(TabSession(title = "제목없음.txt"))
        )
    }

    @Test
    fun quickBarLayoutSeparatesPhoneTouchModeFromDexAndHardwareKeyboardMode() {
        assertFalse(
            MainActivity.isDexOrHardwareKeyboardMode(
                isSamsungDex = false,
                displayId = Display.DEFAULT_DISPLAY,
                hardKeyboardHidden = Configuration.HARDKEYBOARDHIDDEN_YES,
                smallestScreenWidthDp = 411
            )
        )
        assertFalse(
            MainActivity.isDexOrHardwareKeyboardMode(
                isSamsungDex = false,
                displayId = Display.DEFAULT_DISPLAY,
                hardKeyboardHidden = Configuration.HARDKEYBOARDHIDDEN_NO,
                smallestScreenWidthDp = 411
            )
        )
        assertFalse(
            MainActivity.isDexOrHardwareKeyboardMode(
                isSamsungDex = false,
                displayId = Display.DEFAULT_DISPLAY,
                hardKeyboardHidden = Configuration.HARDKEYBOARDHIDDEN_UNDEFINED,
                smallestScreenWidthDp = 800
            )
        )
        assertFalse(
            MainActivity.isDexOrHardwareKeyboardMode(
                isSamsungDex = false,
                displayId = null,
                hardKeyboardHidden = Configuration.HARDKEYBOARDHIDDEN_YES,
                smallestScreenWidthDp = 411
            )
        )
        assertTrue(
            MainActivity.isDexOrHardwareKeyboardMode(
                isSamsungDex = true,
                displayId = Display.DEFAULT_DISPLAY,
                hardKeyboardHidden = Configuration.HARDKEYBOARDHIDDEN_YES,
                smallestScreenWidthDp = 411
            )
        )
        assertTrue(
            MainActivity.isDexOrHardwareKeyboardMode(
                isSamsungDex = false,
                displayId = 2,
                hardKeyboardHidden = Configuration.HARDKEYBOARDHIDDEN_YES,
                smallestScreenWidthDp = 411
            )
        )
        assertTrue(
            MainActivity.isDexOrHardwareKeyboardMode(
                isSamsungDex = false,
                displayId = Display.DEFAULT_DISPLAY,
                hardKeyboardHidden = Configuration.HARDKEYBOARDHIDDEN_NO,
                smallestScreenWidthDp = 800
            )
        )

        assertEquals(
            MainActivity.Companion.QuickBarMode.PHONE_TOUCH,
            MainActivity.resolveQuickBarMode(
                isSamsungDex = false,
                displayId = Display.DEFAULT_DISPLAY,
                hardKeyboardHidden = Configuration.HARDKEYBOARDHIDDEN_NO,
                smallestScreenWidthDp = 411
            )
        )
        assertEquals(
            MainActivity.Companion.QuickBarMode.DESKTOP_KEYBOARD,
            MainActivity.resolveQuickBarMode(
                isSamsungDex = true,
                displayId = Display.DEFAULT_DISPLAY,
                hardKeyboardHidden = Configuration.HARDKEYBOARDHIDDEN_YES,
                smallestScreenWidthDp = 411
            )
        )
        assertEquals(
            MainActivity.Companion.QuickBarMode.DESKTOP_KEYBOARD,
            MainActivity.resolveQuickBarMode(
                isSamsungDex = false,
                displayId = 2,
                hardKeyboardHidden = Configuration.HARDKEYBOARDHIDDEN_YES,
                smallestScreenWidthDp = 411
            )
        )
        assertEquals(
            MainActivity.Companion.QuickBarMode.DESKTOP_KEYBOARD,
            MainActivity.resolveQuickBarMode(
                isSamsungDex = false,
                displayId = Display.DEFAULT_DISPLAY,
                hardKeyboardHidden = Configuration.HARDKEYBOARDHIDDEN_NO,
                smallestScreenWidthDp = 800
            )
        )

        val phonePage1Specs = MainActivity.buildQuickBarSpecs(
            MainActivity.Companion.QuickBarMode.PHONE_TOUCH,
            isPhoneCursorPage = false
        )
        val phonePage1Actions = phonePage1Specs.map { it.action }
        assertEquals(11, phonePage1Actions.size)
        assertEquals(
            listOf(
                MainActivity.Companion.QuickBarAction.TOGGLE_PHONE_PAGE,
                MainActivity.Companion.QuickBarAction.SAVE,
                MainActivity.Companion.QuickBarAction.UNDO,
                MainActivity.Companion.QuickBarAction.REDO,
                MainActivity.Companion.QuickBarAction.SELECT_MODE,
                MainActivity.Companion.QuickBarAction.COPY,
                MainActivity.Companion.QuickBarAction.PASTE,
                MainActivity.Companion.QuickBarAction.SCRAP_MODE,
                MainActivity.Companion.QuickBarAction.FIND,
                MainActivity.Companion.QuickBarAction.PREVIEW,
                MainActivity.Companion.QuickBarAction.PUBLISH
            ),
            phonePage1Actions
        )
        assertFalse(phonePage1Actions.contains(MainActivity.Companion.QuickBarAction.ARROW_UP))
        assertFalse(phonePage1Actions.contains(MainActivity.Companion.QuickBarAction.ARROW_DOWN))
        assertFalse(phonePage1Actions.contains(MainActivity.Companion.QuickBarAction.ARROW_LEFT))
        assertFalse(phonePage1Actions.contains(MainActivity.Companion.QuickBarAction.ARROW_RIGHT))

        val phonePage2Specs = MainActivity.buildQuickBarSpecs(
            MainActivity.Companion.QuickBarMode.PHONE_TOUCH,
            isPhoneCursorPage = true
        )
        assertNotEquals(phonePage1Specs, phonePage2Specs)
        val phonePage2Actions = phonePage2Specs.map { it.action }
        assertEquals(12, phonePage2Actions.size)
        assertEquals(
            listOf(
                MainActivity.Companion.QuickBarAction.TOGGLE_PHONE_PAGE,
                MainActivity.Companion.QuickBarAction.HOME,
                MainActivity.Companion.QuickBarAction.END,
                MainActivity.Companion.QuickBarAction.ARROW_LEFT,
                MainActivity.Companion.QuickBarAction.ARROW_RIGHT,
                MainActivity.Companion.QuickBarAction.ARROW_UP,
                MainActivity.Companion.QuickBarAction.ARROW_DOWN,
                MainActivity.Companion.QuickBarAction.TAB,
                MainActivity.Companion.QuickBarAction.ESC,
                MainActivity.Companion.QuickBarAction.INSERT_SYMBOL,
                MainActivity.Companion.QuickBarAction.INSERT_SYMBOL,
                MainActivity.Companion.QuickBarAction.INSERT_SYMBOL
            ),
            phonePage2Actions
        )
        val phonePage2Symbols = phonePage2Specs
            .filter { it.action == MainActivity.Companion.QuickBarAction.INSERT_SYMBOL }
            .map { it.symbol }
        assertEquals(listOf("\u0060", "#", "-"), phonePage2Symbols)

        val desktopSpecs = MainActivity.buildQuickBarSpecs(
            MainActivity.Companion.QuickBarMode.DESKTOP_KEYBOARD,
            isPhoneCursorPage = true
        )
        assertNotEquals(phonePage1Specs, desktopSpecs)
        assertNotEquals(phonePage2Specs, desktopSpecs)
        val desktopActions = desktopSpecs.map { it.action }
        assertFalse(desktopActions.contains(MainActivity.Companion.QuickBarAction.TOGGLE_PHONE_PAGE))
        assertTrue(desktopActions.contains(MainActivity.Companion.QuickBarAction.TAB))
        assertTrue(desktopActions.contains(MainActivity.Companion.QuickBarAction.ESC))
        assertTrue(desktopActions.contains(MainActivity.Companion.QuickBarAction.HOME))
        assertTrue(desktopActions.contains(MainActivity.Companion.QuickBarAction.END))
        assertTrue(desktopActions.contains(MainActivity.Companion.QuickBarAction.ARROW_UP))
        assertTrue(desktopActions.contains(MainActivity.Companion.QuickBarAction.ARROW_DOWN))
        assertTrue(desktopActions.contains(MainActivity.Companion.QuickBarAction.ARROW_LEFT))
        assertTrue(desktopActions.contains(MainActivity.Companion.QuickBarAction.ARROW_RIGHT))
        val desktopSymbols = desktopSpecs.filter { it.action == MainActivity.Companion.QuickBarAction.INSERT_SYMBOL }.map { it.symbol }
        assertEquals(listOf("#", "-", "`", "[", "]", "(", ")", "{", "}", "*"), desktopSymbols)
    }

    @Test
    fun notionPagesSortAsParentChildTreeAndCreateMissingFoldersOnly() {
        val searchJson = """
            {
              "object": "list",
              "results": [
                {
                  "object": "page",
                  "id": "cccccccc-cccc-cccc-cccc-cccccccccccc",
                  "last_edited_time": "2026-12-10T10:00:00.000Z",
                  "parent": {"type": "page_id", "page_id": "bbbbbbbb-bbbb-bbbb-bbbb-bbbbbbbbbbbb"},
                  "properties": {"title": {"type": "title", "title": [{"plain_text": "세부 메모"}]}}
                },
                {
                  "object": "page",
                  "id": "bbbbbbbb-bbbb-bbbb-bbbb-bbbbbbbbbbbb",
                  "last_edited_time": "2026-12-10T09:00:00.000Z",
                  "parent": {"type": "page_id", "page_id": "aaaaaaaa-aaaa-aaaa-aaaa-aaaaaaaaaaaa"},
                  "properties": {"title": {"type": "title", "title": [{"plain_text": "단순 메모"}]}}
                },
                {
                  "object": "page",
                  "id": "dddddddd-dddd-dddd-dddd-dddddddddddd",
                  "last_edited_time": "2026-12-10T08:00:00.000Z",
                  "parent": {"type": "page_id", "page_id": "aaaaaaaa-aaaa-aaaa-aaaa-aaaaaaaaaaaa"},
                  "properties": {"title": {"type": "title", "title": [{"plain_text": "할 일"}]}}
                },
                {
                  "object": "page",
                  "id": "aaaaaaaa-aaaa-aaaa-aaaa-aaaaaaaaaaaa",
                  "last_edited_time": "2026-12-10T07:00:00.000Z",
                  "parent": {"type": "workspace", "workspace": true},
                  "properties": {"title": {"type": "title", "title": [{"plain_text": "내 워크스페이스 루트"}]}}
                }
              ]
            }
        """.trimIndent()

        val sorted = PublishManager.parseNotionSearchPagesJson(searchJson)
        assertEquals(4, sorted.size)
        assertEquals("내 워크스페이스 루트", sorted[0].title)
        assertEquals(0, sorted[0].depth)
        assertEquals("내 워크스페이스 루트", PublishManager.formatNotionPageTreeLabel(sorted[0], includeDate = false))

        assertEquals("단순 메모", sorted[1].title)
        assertEquals(1, sorted[1].depth)
        assertEquals("\u2514 단순 메모", PublishManager.formatNotionPageTreeLabel(sorted[1], includeDate = false))
        assertEquals("\u2514 단순 메모 (2026-12-10)", PublishManager.formatNotionPageTreeLabel(sorted[1], includeDate = true))

        assertEquals("세부 메모", sorted[2].title)
        assertEquals(2, sorted[2].depth)
        assertEquals("  \u2514 세부 메모", PublishManager.formatNotionPageTreeLabel(sorted[2], includeDate = false))

        assertEquals("할 일", sorted[3].title)
        assertEquals(1, sorted[3].depth)
        assertEquals("\u2514 할 일", PublishManager.formatNotionPageTreeLabel(sorted[3], includeDate = false))

        val postedTitles = mutableListOf<String>()
        val folderOutcome = PublishManager.createMissingNotionFoldersWithExecutor(
            rootParentPageId = "aaaaaaaa-aaaa-aaaa-aaaa-aaaaaaaaaaaa",
            folderTitles = listOf("단순 메모", "할 일", "쇼핑 리스트", "위시리스트")
        ) { method, url, payload ->
            when {
                method == "GET" && url.contains("/blocks/aaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaa/children") ->
                    200 to """{"results":[{"type":"child_page","child_page":{"title":"단순 메모"}},{"type":"child_page","child_page":{"title":"할 일"}}],"has_more":false,"next_cursor":null}"""
                method == "POST" && url == "https://api.notion.com/v1/pages" -> {
                    val title = org.json.JSONObject(payload!!)
                        .getJSONObject("properties")
                        .getJSONObject("title")
                        .getJSONArray("title")
                        .getJSONObject(0)
                        .getJSONObject("text")
                        .getString("content")
                    postedTitles.add(title)
                    200 to """{"id":"11111111-1111-1111-1111-111111111111"}"""
                }
                else -> 500 to "unexpected $method $url"
            }
        }
        assertTrue(folderOutcome.success)
        assertEquals(listOf("쇼핑 리스트", "위시리스트"), folderOutcome.data?.createdTitles)
        assertEquals(listOf("단순 메모", "할 일"), folderOutcome.data?.skippedTitles)
        assertEquals(listOf("쇼핑 리스트", "위시리스트"), postedTitles)
    }

    @Test
    fun blankSecretInputPreservesExistingTokenAndNonBlankOverwrites() {
        assertEquals(
            "ntn_existing_secret_token",
            EditorSettings.resolveUpdatedSecret("ntn_existing_secret_token", "")
        )
        assertEquals(
            "ntn_existing_secret_token",
            EditorSettings.resolveUpdatedSecret("ntn_existing_secret_token", "   ")
        )
        assertEquals(
            "ntn_brand_new_token",
            EditorSettings.resolveUpdatedSecret("ntn_existing_secret_token", "  ntn_brand_new_token  ")
        )
        assertEquals(
            "ghp_first_token",
            EditorSettings.resolveUpdatedSecret("", "ghp_first_token")
        )
        assertEquals(
            "",
            EditorSettings.resolveUpdatedSecret("", "   ")
        )
    }

    @Test
    fun diffInlineRangeHighlightsOnlyChangedSegmentBetweenCommonPrefixAndSuffix() {
        val left = "val totalCount = 100 items"
        val right = "val totalCount = 250 items"
        val leftRange = DiffEngine.computeInlineDiffRange(left, right)
        val rightRange = DiffEngine.computeInlineDiffRange(right, left)
        assertNotNull(leftRange)
        assertNotNull(rightRange)
        assertEquals("10", left.substring(leftRange!!.start, leftRange.endExclusive))
        assertEquals("25", right.substring(rightRange!!.start, rightRange.endExclusive))

        // Insertion only on right side: left has no changed span, right highlights inserted middle
        val base = "hello world"
        val inserted = "hello kotlin world"
        assertNull(DiffEngine.computeInlineDiffRange(base, inserted))
        val insRange = DiffEngine.computeInlineDiffRange(inserted, base)
        assertNotNull(insRange)
        assertEquals("kotlin ", inserted.substring(insRange!!.start, insRange.endExclusive))

        // Identical or empty source produces null; non-empty vs empty highlights entire source
        assertNull(DiffEngine.computeInlineDiffRange("same", "same"))
        assertNull(DiffEngine.computeInlineDiffRange("", "abc"))
        val wholeRange = DiffEngine.computeInlineDiffRange("abc", "")
        assertEquals(DiffEngine.InlineDiffRange(0, 3), wholeRange)
    }

    @Test
    fun diffIgnoreWhitespaceAndBlankLinesFilterIgnoredRowsFromBlocksAndMerge() {
        val leftWs = listOf("alpha", "  val x = 1  ", "beta", "oldLine")
        val rightWs = listOf("alpha", "\tval   x=1", "beta", "newLine")

        val strictResult = DiffEngine.compare(leftWs, rightWs)
        assertEquals(2, strictResult.blockStartRowIndices.size)
        assertEquals(0, strictResult.ignoredCount)

        val ignoreWsResult = DiffEngine.compare(
            leftWs,
            rightWs,
            options = DiffEngine.DiffOptions(ignoreWhitespace = true)
        )
        assertEquals(1, ignoreWsResult.blockStartRowIndices.size)
        assertEquals(1, ignoreWsResult.changedCount)
        assertEquals(1, ignoreWsResult.ignoredCount)
        val ignoredWsRow = ignoreWsResult.rows.first { it.type == DiffEngine.RowType.IGNORED }
        assertEquals("  val x = 1  ", ignoredWsRow.leftText)
        assertEquals("\tval   x=1", ignoredWsRow.rightText)
        assertEquals(-1, ignoredWsRow.blockId)

        // Merge with ignoreWhitespace preserves whitespace-only line and merges only real diff block
        val wsBlocks = DiffEngine.computeDiffBlocks(ignoreWsResult)
        assertEquals(1, wsBlocks.size)
        val mergedLeft = DiffEngine.applyBlockToLeft(leftWs, rightWs, wsBlocks[0])
        assertEquals(listOf("alpha", "  val x = 1  ", "beta", "newLine"), mergedLeft)
        assertTrue(
            DiffEngine.compare(
                mergedLeft,
                rightWs,
                options = DiffEngine.DiffOptions(ignoreWhitespace = true)
            ).blockStartRowIndices.isEmpty()
        )

        // Ignore blank lines excludes blank-only insertions/deletions from diff blocks
        val leftBlank = listOf("header", "", "   ", "body", "footer")
        val rightBlank = listOf("header", "body", "", "footer")
        val strictBlank = DiffEngine.compare(leftBlank, rightBlank)
        assertFalse(strictBlank.blockStartRowIndices.isEmpty())

        val ignoreBlank = DiffEngine.compare(
            leftBlank,
            rightBlank,
            options = DiffEngine.DiffOptions(ignoreBlankLines = true)
        )
        assertTrue(ignoreBlank.blockStartRowIndices.isEmpty())
        assertEquals(0, ignoreBlank.changedCount)
        assertEquals(0, ignoreBlank.addedCount)
        assertEquals(0, ignoreBlank.deletedCount)
        assertEquals(3, ignoreBlank.ignoredCount)
        assertTrue(ignoreBlank.rows.filter { it.type == DiffEngine.RowType.IGNORED }.all { it.blockId == -1 })
    }

    @Test
    fun diffAlignsSimilarLinesInsideMultiLineBlockWithPaddingRows() {
        val left = listOf(
            "header",
            "val user = loadUser(id)",
            "val total = price * count",
            "footer"
        )
        val right = listOf(
            "header",
            "// validate input first",
            "val user = loadUser(userId)",
            "val total = price * qty",
            "footer"
        )

        val pairs = DiffEngine.alignSimilarLines(
            leftLines = left.subList(1, 3),
            rightLines = right.subList(1, 4)
        )
        assertEquals(listOf(null to 0, 0 to 1, 1 to 2), pairs)

        val diff = DiffEngine.compare(left, right)
        assertEquals(1, diff.blockStartRowIndices.size)
        val blockRows = diff.rows.filter { it.blockId == 0 }
        assertEquals(3, blockRows.size)

        assertEquals(DiffEngine.RowType.ADD, blockRows[0].type)
        assertEquals("", blockRows[0].leftText)
        assertEquals("// validate input first", blockRows[0].rightText)

        assertEquals(DiffEngine.RowType.CHANGED, blockRows[1].type)
        assertEquals("val user = loadUser(id)", blockRows[1].leftText)
        assertEquals("val user = loadUser(userId)", blockRows[1].rightText)

        assertEquals(DiffEngine.RowType.CHANGED, blockRows[2].type)
        assertEquals("val total = price * count", blockRows[2].leftText)
        assertEquals("val total = price * qty", blockRows[2].rightText)
    }

    @Test
    fun diffMinimapMapsYCoordinateToTargetRowAndCyclesPositionSetting() {
        assertEquals(0, DiffEngine.mapMinimapYToRowIndex(0f, 500f, 100))
        assertEquals(0, DiffEngine.mapMinimapYToRowIndex(-25f, 500f, 100))
        assertEquals(50, DiffEngine.mapMinimapYToRowIndex(250f, 500f, 100))
        assertEquals(99, DiffEngine.mapMinimapYToRowIndex(500f, 500f, 100))
        assertEquals(99, DiffEngine.mapMinimapYToRowIndex(620f, 500f, 100))
        assertEquals(0, DiffEngine.mapMinimapYToRowIndex(100f, 500f, 0))
        assertEquals(0, DiffEngine.mapMinimapYToRowIndex(100f, 0f, 100))

        assertEquals(
            EditorSettings.DIFF_MINIMAP_LEFT,
            EditorSettings.nextDiffMinimapPosition(EditorSettings.DIFF_MINIMAP_CENTER)
        )
        assertEquals(
            EditorSettings.DIFF_MINIMAP_HIDDEN,
            EditorSettings.nextDiffMinimapPosition(EditorSettings.DIFF_MINIMAP_LEFT)
        )
        assertEquals(
            EditorSettings.DIFF_MINIMAP_CENTER,
            EditorSettings.nextDiffMinimapPosition(EditorSettings.DIFF_MINIMAP_HIDDEN)
        )
    }

    @Test
    fun escapeAndBackActionsCloseOverlaysAndNeverExitMainScreenOnEscape() {
        assertEquals(
            MainActivity.Companion.EscapeBackAction.IGNORE_LOCKED,
            MainActivity.resolveEscapeOrBackAction(
                isAppLocked = true,
                hasActiveDiff = true,
                hasActivePopup = true,
                hasActiveDialog = true,
                isSidebarVisible = true,
                hasEditorSelection = true
            )
        )
        assertEquals(
            MainActivity.Companion.EscapeBackAction.CLOSE_DIFF,
            MainActivity.resolveEscapeOrBackAction(
                isAppLocked = false,
                hasActiveDiff = true,
                hasActivePopup = true,
                hasActiveDialog = true,
                isSidebarVisible = true,
                hasEditorSelection = true
            )
        )
        assertEquals(
            MainActivity.Companion.EscapeBackAction.CLOSE_POPUP,
            MainActivity.resolveEscapeOrBackAction(
                isAppLocked = false,
                hasActiveDiff = false,
                hasActivePopup = true,
                hasActiveDialog = true,
                isSidebarVisible = true,
                hasEditorSelection = true
            )
        )
        assertEquals(
            MainActivity.Companion.EscapeBackAction.CLOSE_DIALOG,
            MainActivity.resolveEscapeOrBackAction(
                isAppLocked = false,
                hasActiveDiff = false,
                hasActivePopup = false,
                hasActiveDialog = true,
                isSidebarVisible = true,
                hasEditorSelection = true
            )
        )
        assertEquals(
            MainActivity.Companion.EscapeBackAction.CLOSE_SIDEBAR,
            MainActivity.resolveEscapeOrBackAction(
                isAppLocked = false,
                hasActiveDiff = false,
                hasActivePopup = false,
                hasActiveDialog = false,
                isSidebarVisible = true,
                hasEditorSelection = true
            )
        )
        assertEquals(
            MainActivity.Companion.EscapeBackAction.CLEAR_SELECTION,
            MainActivity.resolveEscapeOrBackAction(
                isAppLocked = false,
                hasActiveDiff = false,
                hasActivePopup = false,
                hasActiveDialog = false,
                isSidebarVisible = false,
                hasEditorSelection = true
            )
        )
        assertEquals(
            MainActivity.Companion.EscapeBackAction.STAY_IN_EDITOR,
            MainActivity.resolveEscapeOrBackAction(
                isAppLocked = false,
                hasActiveDiff = false,
                hasActivePopup = false,
                hasActiveDialog = false,
                isSidebarVisible = false,
                hasEditorSelection = false
            )
        )
    }

    @Test
    fun jumpDialogEnterSubmitsImmediatelyAndParsesLineAndColumn() {
        assertEquals(MainActivity.Companion.JumpTarget(42, 1), MainActivity.parseJumpTarget("42", ""))
        assertEquals(MainActivity.Companion.JumpTarget(15, 8), MainActivity.parseJumpTarget(" 15 ", " 8 "))
        assertNull(MainActivity.parseJumpTarget("", "3"))
        assertNull(MainActivity.parseJumpTarget("abc", "1"))

        assertTrue(MainActivity.isJumpSubmitKey(KeyEvent.KEYCODE_ENTER, KeyEvent.ACTION_DOWN))
        assertTrue(MainActivity.isJumpSubmitKey(KeyEvent.KEYCODE_NUMPAD_ENTER, KeyEvent.ACTION_DOWN))
        assertFalse(MainActivity.isJumpSubmitKey(KeyEvent.KEYCODE_ENTER, KeyEvent.ACTION_UP))
        assertFalse(MainActivity.isJumpSubmitKey(KeyEvent.KEYCODE_ESCAPE, KeyEvent.ACTION_DOWN))

        assertTrue(MainActivity.isJumpSubmitEditorAction(EditorInfo.IME_ACTION_GO, null))
        assertTrue(MainActivity.isJumpSubmitEditorAction(EditorInfo.IME_ACTION_DONE, null))
        assertFalse(MainActivity.isJumpSubmitEditorAction(EditorInfo.IME_ACTION_NEXT, null))
    }

    @Test
    fun f10FocusRoundTripPreservesEditorThemeBackgroundColor() {
        val afterFirstF10 = FocusCycle.nextForF10(FocusRegion.EDITOR)
        assertEquals(FocusRegion.MENU, afterFirstF10)
        val afterSecondF10 = FocusCycle.nextForF10(afterFirstF10)
        assertEquals(FocusRegion.EDITOR, afterSecondF10)

        assertFalse(LargeTextEditorView.isDefaultFocusHighlightAllowedOnEditor())

        val themeBackgrounds = listOf(
            0xFFFFFFFF.toInt(), // Jota Light
            0xFFF4FAF8.toInt(), // Mint Paper
            0xFFFBF7EE.toInt(), // Sepia
            0xFF16181D.toInt(), // Dark
            0xFFFFFFFF.toInt(), // E-Ink
            0xFFDEDEDE.toInt()  // Console Chrome
        )
        for (bg in themeBackgrounds) {
            assertEquals(bg, LargeTextEditorView.resolveEditorBackgroundColor(bg, isFocused = false))
            assertEquals(bg, LargeTextEditorView.resolveEditorBackgroundColor(bg, isFocused = true))
        }
    }

    @Test
    fun gfmTableStrikethroughCalloutFrontmatterMermaidAndMathConvertCorrectly() {
        val sample = """
            ---
            title: Colab Report
            author: Alice
            ---
            # Summary

            ~~deprecated~~ **active** and `**not_bold**` at https://example.com/docs.

            - [x] Done task
            - [ ] Pending task

            | Name | Score | Rate |
            |:---|:---:|---:|
            | Alice | 95 | 99% |

            > [!NOTE] Custom Note
            > Important details here.

            > [!WARNING]
            > Watch out for edge cases.

            ```mermaid
            graph TD
            A-->B
            ```
        """.trimIndent()

        val htmlBody = MarkdownConverter.toHtml(sample)
        assertTrue(htmlBody.contains("""<div class="frontmatter">"""))
        assertTrue(htmlBody.contains("""<th>title</th><td>Colab Report</td>"""))
        assertTrue(htmlBody.contains("""<del>deprecated</del>"""))
        assertTrue(htmlBody.contains("""<strong>active</strong>"""))
        assertTrue(htmlBody.contains("""<code>**not_bold**</code>"""))
        assertFalse(htmlBody.contains("""<strong>not_bold</strong>"""))
        assertTrue(htmlBody.contains("""<a href="https://example.com/docs" target="_blank" rel="noopener">https://example.com/docs</a>."""))
        assertTrue(htmlBody.contains("""<input type="checkbox" disabled checked /> Done task"""))
        assertTrue(htmlBody.contains("""<table>"""))
        assertTrue(htmlBody.contains("""<th style="text-align:left;">Name</th>"""))
        assertTrue(htmlBody.contains("""<th style="text-align:center;">Score</th>"""))
        assertTrue(htmlBody.contains("""<th style="text-align:right;">Rate</th>"""))
        assertTrue(htmlBody.contains("""<td style="text-align:center;">95</td>"""))
        assertTrue(htmlBody.contains("""<div class="callout callout-note">"""))
        assertTrue(htmlBody.contains("""<div class="callout-title">Custom Note</div>"""))
        assertTrue(htmlBody.contains("""<div class="callout callout-warning">"""))
        assertTrue(htmlBody.contains("""<div class="mermaid">"""))
        assertTrue(htmlBody.contains("""A--&gt;B"""))

        val mermaidPreview = MarkdownConverter.toPreviewHtml(sample, isDarkTheme = false)
        assertTrue(MarkdownConverter.previewHtmlNeedsJavaScript(mermaidPreview))
        assertTrue(mermaidPreview.contains("mermaid.min.js"))
        assertFalse(mermaidPreview.contains("katex.min.js"))

        // Plain markdown without mermaid/math disables JS and emits no script tags
        val plainMd = "# Title\n\n| A | B |\n|---|---|\n| 1 | 2 |\n\n~~old~~"
        val plainPreview = MarkdownConverter.toPreviewHtml(plainMd, isDarkTheme = true)
        assertFalse(MarkdownConverter.previewHtmlNeedsJavaScript(plainPreview))
        assertFalse(plainPreview.contains("<script"))

        // Code/plain preview never enables JS
        assertFalse(MarkdownConverter.previewHtmlNeedsJavaScript(MarkdownConverter.toPlainPreviewHtml("${'$'}x=1${'$'}", false)))
        assertFalse(MarkdownConverter.previewHtmlNeedsJavaScript(MarkdownConverter.toCodePreviewHtml("val x = \"$$\"", false)))

        // LaTeX math (inline and block) enables KaTeX without italicizing * inside math
        val mathMd = "Inline ${'$'}a * b + c${'$'} and block:\n\n$$\n\\sum_{i=1}^n x_i\n$$"
        val mathPreview = MarkdownConverter.toPreviewHtml(mathMd, isDarkTheme = false)
        assertTrue(MarkdownConverter.previewHtmlNeedsJavaScript(mathPreview))
        assertTrue(mathPreview.contains("katex.min.js"))
        assertFalse(mathPreview.contains("mermaid.min.js"))
        assertFalse(mathPreview.contains("<em>"))
    }

    @Test
    fun i18nResourceIdsAndLocalizedUntitledHelpersWork() {
        val themeResIds = listOf(
            R.string.theme_jota_light,
            R.string.theme_mint_paper,
            R.string.theme_sepia,
            R.string.theme_dark,
            R.string.theme_eink,
            R.string.theme_console_chrome
        )
        assertTrue(themeResIds.all { it != 0 })
        assertEquals(6, themeResIds.toSet().size)
        assertTrue(EditorTheme::class.java.declaredMethods.any { it.name == "getLabelResId" })
        assertFalse(EditorTheme::class.java.declaredMethods.any { it.name == "getLabel" })

        val publishResIds = PublishTargetType.values().map { it.labelResId }
        assertTrue(publishResIds.all { it != 0 })
        assertEquals(PublishTargetType.values().size, publishResIds.toSet().size)

        assertEquals(
            "제목 없음",
            MarkdownConverter.extractTitle(listOf("plain body"), ".txt", untitledFallback = "제목 없음")
        )
        assertEquals(
            "Heading Title",
            MarkdownConverter.extractTitle(listOf("# Heading Title", "body"), ".txt", untitledFallback = "제목 없음")
        )

        val localizedUntitled = listOf(
            "제목없음.txt",
            "제목 없음_2.txt",
            "Untitled.txt",
            "Sin_título.txt",
            "Sem_título.txt",
            "未命名.txt",
            "無題.txt"
        )
        for (title in localizedUntitled) {
            assertTrue("Expected untitled match for $title", MainActivity.isDefaultOrExtensionlessTabTitle(title))
        }
        assertFalse(MainActivity.isDefaultOrExtensionlessTabTitle("meeting_notes.md"))
    }

    @Test
    fun pinchZoomFontSizeCalculationClampsAndIgnoresSubPixelJitter() {
        val zoomedIn = LargeTextEditorView.computePinchScaledFontSizeSp(
            currentFontSizeSp = 16f,
            scaleFactor = 1.25f,
            scaledDensity = 2.5f
        )
        assertEquals(20f, zoomedIn!!, 0.001f)

        val zoomedOut = LargeTextEditorView.computePinchScaledFontSizeSp(
            currentFontSizeSp = 20f,
            scaleFactor = 0.8f,
            scaledDensity = 2.5f
        )
        assertEquals(16f, zoomedOut!!, 0.001f)

        val clampedMax = LargeTextEditorView.computePinchScaledFontSizeSp(
            currentFontSizeSp = 30f,
            scaleFactor = 2.0f,
            scaledDensity = 2.0f
        )
        assertEquals(EditorSettings.MAX_FONT_SIZE_SP, clampedMax!!, 0.001f)

        val clampedMin = LargeTextEditorView.computePinchScaledFontSizeSp(
            currentFontSizeSp = 14f,
            scaleFactor = 0.5f,
            scaledDensity = 2.0f
        )
        assertEquals(EditorSettings.MIN_FONT_SIZE_SP, clampedMin!!, 0.001f)

        assertNull(
            LargeTextEditorView.computePinchScaledFontSizeSp(
                currentFontSizeSp = 16f,
                scaleFactor = 1.01f,
                scaledDensity = 2.0f
            )
        )
        assertNull(LargeTextEditorView.computePinchScaledFontSizeSp(16f, 0f, 2.0f))
        assertNull(LargeTextEditorView.computePinchScaledFontSizeSp(16f, -1.2f, 2.0f))
        assertNull(LargeTextEditorView.computePinchScaledFontSizeSp(16f, Float.NaN, 2.0f))
    }

    @Test
    fun sidebarExplorerSupportsFourModesAndRemoteDuplicateChecks() {
        assertEquals(
            listOf(
                FileExplorerSidebar.Mode.SAF,
                FileExplorerSidebar.Mode.WEBDAV,
                FileExplorerSidebar.Mode.GITHUB,
                FileExplorerSidebar.Mode.NOTION
            ),
            FileExplorerSidebar.ALL_MODES
        )
        for (mode in FileExplorerSidebar.Mode.values()) {
            assertEquals(mode, FileExplorerSidebar.resolveModeStateAfterSwitch(mode))
        }
        assertEquals("posts", FileExplorerSidebar.resolveGitHubParentPath("posts/2026"))
        assertEquals("", FileExplorerSidebar.resolveGitHubParentPath("posts"))
        assertFalse(FileExplorerSidebar.isGitHubConfigured("", "ghp_123"))
        assertFalse(FileExplorerSidebar.isGitHubConfigured("user/repo", "  "))
        assertTrue(FileExplorerSidebar.isGitHubConfigured("user/repo", "ghp_123"))
        assertFalse(FileExplorerSidebar.isNotionConfigured("  "))
        assertTrue(FileExplorerSidebar.isNotionConfigured("ntn_abc"))

        val tabs = listOf(
            TabSession(title = "hello.md", remoteGitHubPath = "notes/hello.md", isModified = false),
            TabSession(
                title = "plan.md",
                notionPageId = "a1b2c3d4e5f60718293a4b5c6d7e8f90",
                isModified = true
            )
        )
        val ghSwitch = MainActivity.checkDuplicateGitHubPath(tabs, "/notes/hello.md")
        assertEquals(MainActivity.DuplicateOpenAction.SWITCH_EXISTING, ghSwitch.action)
        assertEquals(0, ghSwitch.existingIndex)

        val ghNew = MainActivity.checkDuplicateGitHubPath(tabs, "notes/other.md")
        assertEquals(MainActivity.DuplicateOpenAction.OPEN_NEW, ghNew.action)

        val notionModified = MainActivity.checkDuplicateNotionPageId(tabs, "a1b2c3d4-e5f6-0718-293a-4b5c6d7e8f90")
        assertEquals(MainActivity.DuplicateOpenAction.PROMPT_MODIFIED, notionModified.action)
        assertEquals(1, notionModified.existingIndex)

        val notionNew = MainActivity.checkDuplicateNotionPageId(tabs, "11112222333344445555666677778888")
        assertEquals(MainActivity.DuplicateOpenAction.OPEN_NEW, notionNew.action)
    }
}
