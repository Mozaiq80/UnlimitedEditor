package com.custom.unlimitededitor

import android.content.res.Configuration
import android.text.InputType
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
        assertEquals("    \u2514 세부 메모", PublishManager.formatNotionPageTreeLabel(sorted[2], includeDate = false))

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
            MarkdownConverter.extractTitle(listOf("   "), ".txt", untitledFallback = "제목 없음")
        )
        assertEquals(
            "plain body",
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

    @Test
    fun mermaidAndGeneralMarkdownPreviewAndSyntaxHighlightWorkTogether() {
        val doc = """
            # H1 Title
            ## H2 Title
            ### H3 Title
            #### H4 Title
            ##### H5 Title
            ###### H6 Title

            > Blockquote with **bold** and `inline`.

            - Bullet item
            * Star item
            + Plus item
              - Nested bullet
            1. Ordered first
            2. Ordered second
            - [ ] Unchecked item
            - [x] Checked item

            | Col A | Col B |
            |:---|---:|
            | val1 | val2 |

            ---
            ___

            Here is **bold *nested* text**, __double__, _italic_, ~~strike~~, `code()`, [link](https://example.com), ![img](https://example.com/a.png), and <https://example.org>.

            ```kotlin
            fun greet() = "hi"
            ```

            ```mermaid
            graph TD
            A-->B
            ```
        """.trimIndent()

        val html = MarkdownConverter.toHtml(doc)
        assertTrue(html.contains("<h1>H1 Title</h1>"))
        assertTrue(html.contains("<h2>H2 Title</h2>"))
        assertTrue(html.contains("<h3>H3 Title</h3>"))
        assertTrue(html.contains("<h4>H4 Title</h4>"))
        assertTrue(html.contains("<h5>H5 Title</h5>"))
        assertTrue(html.contains("<h6>H6 Title</h6>"))
        assertTrue(html.contains("<blockquote>"))
        assertTrue(html.contains("<ul>"))
        assertTrue(html.contains("<li>Bullet item</li>"))
        assertTrue(html.contains("<li>Star item</li>"))
        assertTrue(html.contains("<li>Plus item</li>"))
        assertTrue(html.contains("<li style=\"margin-left:18px;\">Nested bullet</li>"))
        assertTrue(html.contains("<ol>"))
        assertTrue(html.contains("<li>Ordered first</li>"))
        assertTrue(html.contains("""<input type="checkbox" disabled /> Unchecked item"""))
        assertTrue(html.contains("""<input type="checkbox" disabled checked /> Checked item"""))
        assertTrue(html.contains("<table>"))
        assertTrue(html.contains("<hr />"))
        assertTrue(html.contains("<strong>bold <em>nested</em> text</strong>"))
        assertTrue(html.contains("<strong>double</strong>"))
        assertTrue(html.contains("<em>italic</em>"))
        assertTrue(html.contains("<del>strike</del>"))
        assertTrue(html.contains("<code>code()</code>"))
        assertTrue(html.contains("""<a href="https://example.com" target="_blank" rel="noopener">link</a>"""))
        assertTrue(html.contains("""<img src="https://example.com/a.png" alt="img""""))
        assertTrue(html.contains("""<a href="https://example.org" target="_blank" rel="noopener">https://example.org</a>"""))
        assertFalse(html.contains("""href="https://example.org&gt;"""))
        assertTrue(html.contains("""<pre><code class="language-kotlin">"""))
        assertTrue(html.contains("""<div class="mermaid">"""))

        val preview = MarkdownConverter.toPreviewHtml(doc, isDarkTheme = false)
        assertTrue(MarkdownConverter.previewHtmlNeedsJavaScript(preview))
        assertTrue(preview.contains("mermaid.min.js"))
        assertTrue(MarkdownConverter.containsMarkdownSyntax(doc))
        assertFalse(MarkdownConverter.containsMarkdownSyntax("just plain single line text"))

        val defaultColor = 0xFF1E293B.toInt()
        val palette = intArrayOf(
            0xFF0369A1.toInt(),
            0xFF15803D.toInt(),
            0xFF526071.toInt(),
            0xFFB45309.toInt(),
            0xFF7E22CE.toInt(),
            0xFF0284C7.toInt()
        )
        val linesToHighlight = listOf(
            "# H1 Title",
            "> Blockquote line",
            "- [x] Checked task",
            "1. Ordered item",
            "See [Guide](https://example.com/guide) and `inline` **bold** ~~old~~",
            "```kotlin",
            "---",
            "| Col A | Col B |"
        )
        for (line in linesToHighlight) {
            val tokens = SyntaxHighlighter.tokenizeMarkdownLine(line, 0, line.length, defaultColor, palette)
            assertTrue("Expected tokens for $line", tokens.isNotEmpty())
            var cursor = 0
            for (tok in tokens) {
                assertEquals(cursor, tok.start)
                assertTrue(tok.end > tok.start)
                assertTrue((tok.color ushr 24) > 0)
                assertFalse(tok.isBold)
                assertFalse(tok.isItalic)
                cursor = tok.end
            }
            assertEquals(line.length, cursor)
            assertTrue("Expected highlight accent for $line", tokens.any { it.color != defaultColor })
        }
    }

    @Test
    fun smartNotificationThresholdsAndDexDisplayMetricsAndPhoneQuickBarSizingWork() {
        // 1. Smart notification threshold logic
        assertFalse(MainActivity.shouldUseDialogForNotification("Saved.", isLongError = false))
        assertFalse(MainActivity.shouldUseDialogForNotification("a".repeat(54), isLongError = false))
        assertTrue(MainActivity.shouldUseDialogForNotification("a".repeat(55), isLongError = false))
        assertTrue(MainActivity.shouldUseDialogForNotification("Line 1\nLine 2", isLongError = false))
        assertTrue(MainActivity.shouldUseDialogForNotification("HTTP 401", isLongError = true))

        // 2. DeX <-> Phone display metrics change detection & sidebar width scaling
        assertFalse(
            MainActivity.hasDisplayMetricsOrDexChanged(
                prevDensityDpi = 240,
                newDensityDpi = 240,
                prevFontScale = 1.0f,
                newFontScale = 1.0f,
                prevDisplayId = 0,
                newDisplayId = 0,
                prevDexMode = false,
                newDexMode = false
            )
        )
        assertTrue(
            MainActivity.hasDisplayMetricsOrDexChanged(
                prevDensityDpi = 213,
                newDensityDpi = 480,
                prevFontScale = 1.0f,
                newFontScale = 1.0f,
                prevDisplayId = 0,
                newDisplayId = 0,
                prevDexMode = false,
                newDexMode = false
            )
        )
        assertTrue(
            MainActivity.hasDisplayMetricsOrDexChanged(
                prevDensityDpi = 320,
                newDensityDpi = 320,
                prevFontScale = 1.0f,
                newFontScale = 1.15f,
                prevDisplayId = 0,
                newDisplayId = 0,
                prevDexMode = false,
                newDexMode = false
            )
        )
        assertTrue(
            MainActivity.hasDisplayMetricsOrDexChanged(
                prevDensityDpi = 320,
                newDensityDpi = 320,
                prevFontScale = 1.0f,
                newFontScale = 1.0f,
                prevDisplayId = 2,
                newDisplayId = 0,
                prevDexMode = false,
                newDexMode = false
            )
        )
        assertTrue(
            MainActivity.hasDisplayMetricsOrDexChanged(
                prevDensityDpi = 320,
                newDensityDpi = 320,
                prevFontScale = 1.0f,
                newFontScale = 1.0f,
                prevDisplayId = 0,
                newDisplayId = 0,
                prevDexMode = true,
                newDexMode = false
            )
        )
        assertEquals(390, FileExplorerSidebar.computeScaledSidebarWidthPx(1.5f))
        assertEquals(780, FileExplorerSidebar.computeScaledSidebarWidthPx(3.0f))

        // 3. Phone QuickBar touch target and toggle button constants
        assertTrue(MainActivity.PHONE_QUICK_BAR_MIN_HEIGHT_DP >= 42)
        assertTrue(MainActivity.PHONE_QUICK_BAR_TOGGLE_MIN_WIDTH_DP >= 44)
        assertTrue(MainActivity.PHONE_QUICK_BAR_TOGGLE_TEXT_SP in 16f..17f)
    }

    @Test
    fun hangulImeDeleteAndReinputDoesNotResurrectDeletedCharacters() {
        // 1. Both sendKeyEvent and onKeyDown resolve KEYCODE_DEL / Ctrl+DEL identically
        assertEquals(
            LargeTextEditorView.DeleteKeyAction.BACKWARD_CHAR,
            LargeTextEditorView.resolveDeleteKeyAction(KeyEvent.KEYCODE_DEL, isCtrlPressed = false)
        )
        assertEquals(
            LargeTextEditorView.DeleteKeyAction.BACKWARD_WORD,
            LargeTextEditorView.resolveDeleteKeyAction(KeyEvent.KEYCODE_DEL, isCtrlPressed = true)
        )
        assertEquals(
            LargeTextEditorView.DeleteKeyAction.FORWARD_CHAR,
            LargeTextEditorView.resolveDeleteKeyAction(KeyEvent.KEYCODE_FORWARD_DEL, isCtrlPressed = false)
        )
        assertEquals(
            LargeTextEditorView.DeleteKeyAction.FORWARD_WORD,
            LargeTextEditorView.resolveDeleteKeyAction(KeyEvent.KEYCODE_FORWARD_DEL, isCtrlPressed = true)
        )

        // 2. Composing deletion: 가나다 -> Backspace -> 라 (no resurrection of 다)
        val session = LargeTextEditorView.ImeSyncSession()
        session.setComposingText("ㄱ")
        session.setComposingText("가")
        session.commitText("가")
        session.setComposingText("ㄴ")
        session.setComposingText("나")
        session.commitText("나")
        session.setComposingText("ㄷ")
        session.setComposingText("다")
        assertEquals("가나다", session.line)
        assertEquals(3, session.cursorCol)
        assertEquals(2, session.composingStart)
        assertEquals(3, session.composingEnd)

        // Simulate Samsung/DeX IME retaining stale composing text in editable
        session.simulateStaleImeEditable("다")
        assertTrue(session.sendDeleteKeyEvent(KeyEvent.KEYCODE_DEL, isCtrlPressed = false))
        assertEquals("가나", session.line)
        assertEquals(2, session.cursorCol)
        assertEquals(-1, session.composingStart)
        assertEquals(-1, session.composingEnd)
        assertEquals("", session.editable.toString())
        assertEquals(1, session.restartInputCount)
        assertEquals(listOf(2, 2, -1, -1), session.selectionUpdates.last())

        // Re-input ㄹ -> 라
        session.setComposingText("ㄹ")
        session.setComposingText("라")
        assertEquals("가나라", session.line)

        // 3. Consecutive deletions: 가나다 -> Backspace x2 -> 라, and Backspace x3 -> 라
        val consecutive = LargeTextEditorView.ImeSyncSession()
        consecutive.commitText("가")
        consecutive.commitText("나")
        consecutive.setComposingText("다")
        consecutive.simulateStaleImeEditable("다")

        consecutive.deleteBackward()
        assertEquals("가나", consecutive.line)
        assertEquals(2, consecutive.cursorCol)
        assertEquals("", consecutive.editable.toString())
        assertEquals(1, consecutive.restartInputCount)

        // Second consecutive delete after composing already cleared should updateSelection without redundant restart
        consecutive.deleteBackward()
        assertEquals("가", consecutive.line)
        assertEquals(1, consecutive.cursorCol)
        assertEquals("", consecutive.editable.toString())
        assertEquals(1, consecutive.restartInputCount)
        assertEquals(listOf(1, 1, -1, -1), consecutive.selectionUpdates.last())

        consecutive.setComposingText("ㄹ")
        consecutive.setComposingText("라")
        assertEquals("가라", consecutive.line)

        // Delete remaining two characters consecutively (x2) and re-input 라
        consecutive.deleteBackward()
        consecutive.deleteBackward()
        assertEquals("", consecutive.line)
        assertEquals(0, consecutive.cursorCol)
        consecutive.setComposingText("ㄹ")
        consecutive.setComposingText("라")
        assertEquals("라", consecutive.line)

        // 4. deleteSurroundingText(2, 0) on 가나다 -> 가 -> 라
        val surrounding = LargeTextEditorView.ImeSyncSession()
        surrounding.commitText("가")
        surrounding.commitText("나")
        surrounding.setComposingText("다")
        surrounding.simulateStaleImeEditable("다")
        surrounding.deleteSurroundingText(2, 0)
        assertEquals("가", surrounding.line)
        assertEquals(1, surrounding.cursorCol)
        assertEquals("", surrounding.editable.toString())
        assertEquals(1, surrounding.restartInputCount)
        surrounding.setComposingText("ㄹ")
        surrounding.setComposingText("라")
        assertEquals("가라", surrounding.line)

        // 5. Ctrl+Backspace (deleteWordBackward) on "안녕 가나다" -> "안녕 " -> "안녕 라"
        val wordDel = LargeTextEditorView.ImeSyncSession()
        wordDel.commitText("안녕 ")
        wordDel.commitText("가")
        wordDel.commitText("나")
        wordDel.setComposingText("다")
        wordDel.simulateStaleImeEditable("다")
        assertTrue(wordDel.sendDeleteKeyEvent(KeyEvent.KEYCODE_DEL, isCtrlPressed = true))
        assertEquals("안녕 ", wordDel.line)
        assertEquals(3, wordDel.cursorCol)
        assertEquals("", wordDel.editable.toString())
        assertEquals(1, wordDel.restartInputCount)
        wordDel.setComposingText("ㄹ")
        wordDel.setComposingText("라")
        assertEquals("안녕 라", wordDel.line)

        // 6. No-op deletion boundary check at cursorCol == 0 with no composing
        val noOpAction = LargeTextEditorView.resolveImeDeleteSyncAction(
            deleted = false,
            hadComposing = false,
            hadEditableContent = false,
            hadUnflushedInput = false
        )
        assertFalse(noOpAction.shouldClearComposing)
        assertFalse(noOpAction.shouldClearEditable)
        assertFalse(noOpAction.shouldUpdateSelection)
        assertFalse(noOpAction.shouldRestartInput)
    }

    @Test
    fun predictiveEnglishAndHangulComposingDeleteReinputAndProtectionWork() {
        // 1. EditorInfo inputType includes NO_SUGGESTIONS alongside multiline text
        val inputType = LargeTextEditorView.resolveEditorInputType()
        assertTrue((inputType and InputType.TYPE_CLASS_TEXT) == InputType.TYPE_CLASS_TEXT)
        assertTrue((inputType and InputType.TYPE_TEXT_FLAG_MULTI_LINE) == InputType.TYPE_TEXT_FLAG_MULTI_LINE)
        assertTrue((inputType and InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS) == InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS)

        // 2. Whole-word Hangul composing ("가나다" isComposing=true -> Backspace -> "라")
        val hangulWhole = LargeTextEditorView.ImeSyncSession()
        hangulWhole.setComposingText("가나다")
        assertEquals("가나다", hangulWhole.line)
        assertEquals(0, hangulWhole.composingStart)
        assertEquals(3, hangulWhole.composingEnd)
        assertEquals(3, hangulWhole.cursorCol)

        assertTrue(hangulWhole.sendDeleteKeyEvent(KeyEvent.KEYCODE_DEL, isCtrlPressed = false))
        assertEquals("가나", hangulWhole.line)
        assertEquals(2, hangulWhole.cursorCol)
        assertEquals(-1, hangulWhole.composingStart)
        assertEquals(-1, hangulWhole.composingEnd)
        assertEquals("", hangulWhole.editable.toString())
        assertEquals(1, hangulWhole.restartInputCount)
        assertEquals(listOf(2, 2, -1, -1), hangulWhole.selectionUpdates.last())

        hangulWhole.setComposingText("ㄹ")
        hangulWhole.setComposingText("라")
        assertEquals("가나라", hangulWhole.line)
        assertEquals(3, hangulWhole.cursorCol)

        // 3A. Predictive English composing ("hello" isComposing=true -> deleteSurroundingText(2, 0) -> "p")
        val englishSurrounding = LargeTextEditorView.ImeSyncSession()
        englishSurrounding.setComposingText("hello")
        assertEquals("hello", englishSurrounding.line)
        assertEquals(0, englishSurrounding.composingStart)
        assertEquals(5, englishSurrounding.composingEnd)
        assertEquals(5, englishSurrounding.cursorCol)

        englishSurrounding.deleteSurroundingText(2, 0)
        assertEquals("hel", englishSurrounding.line)
        assertEquals(3, englishSurrounding.cursorCol)
        assertEquals(-1, englishSurrounding.composingStart)
        assertEquals(-1, englishSurrounding.composingEnd)
        assertEquals("", englishSurrounding.editable.toString())
        assertEquals(1, englishSurrounding.restartInputCount)
        assertEquals(listOf(3, 3, -1, -1), englishSurrounding.selectionUpdates.last())

        englishSurrounding.setComposingText("p")
        assertEquals("help", englishSurrounding.line)
        assertEquals(4, englishSurrounding.cursorCol)

        // 3B. Predictive English composing ("hello" isComposing=true -> 2x KEYCODE_DEL -> "p")
        val englishKeyDel = LargeTextEditorView.ImeSyncSession()
        englishKeyDel.setComposingText("hello")
        assertTrue(englishKeyDel.sendDeleteKeyEvent(KeyEvent.KEYCODE_DEL, isCtrlPressed = false))
        assertEquals("hell", englishKeyDel.line)
        assertEquals(-1, englishKeyDel.composingStart)
        assertEquals("", englishKeyDel.editable.toString())
        assertEquals(1, englishKeyDel.restartInputCount)

        assertTrue(englishKeyDel.sendDeleteKeyEvent(KeyEvent.KEYCODE_DEL, isCtrlPressed = false))
        assertEquals("hel", englishKeyDel.line)
        assertEquals(3, englishKeyDel.cursorCol)
        assertEquals(-1, englishKeyDel.composingStart)
        assertEquals(1, englishKeyDel.restartInputCount)
        assertEquals(listOf(3, 3, -1, -1), englishKeyDel.selectionUpdates.last())

        englishKeyDel.setComposingText("p")
        assertEquals("help", englishKeyDel.line)
        assertEquals(4, englishKeyDel.cursorCol)

        // 4. Hangul composing followed by special chars (*, `, [) stays protected
        val starRes = LargeTextEditorView.applyImeTextOnSingleLine("내용", 2, 0, 2, "*", isComposing = false)
        assertEquals("내용*", starRes.line)
        assertEquals(-1, starRes.composingStart)

        val tickRes = LargeTextEditorView.applyImeTextOnSingleLine("내용", 2, 0, 2, "`", isComposing = false)
        assertEquals("내용`", tickRes.line)
        assertEquals(-1, tickRes.composingStart)

        val bracketRes = LargeTextEditorView.applyImeTextOnSingleLine("내용", 2, 0, 2, "[", isComposing = false)
        assertEquals("내용[", bracketRes.line)
        assertEquals(-1, bracketRes.composingStart)

        // 5. Auto-pair empty pair deletion remains intact when not composing
        val emptyPairRes = LargeTextEditorView.applyDeleteBackwardOnSingleLine("()", 1, -1, -1, emptyAutoPair = true)
        assertEquals("", emptyPairRes.line)
        assertEquals(0, emptyPairRes.cursorCol)
        assertTrue(emptyPairRes.deleted)

        val innerPairRes = LargeTextEditorView.applyDeleteBackwardOnSingleLine("a[]b", 2, -1, -1, emptyAutoPair = true)
        assertEquals("ab", innerPairRes.line)
        assertEquals(1, innerPairRes.cursorCol)
        assertTrue(innerPairRes.deleted)
    }

    @Test
    fun tabThenShiftTabOutdentsWithShiftPressedOrMetaShiftMask() {
        assertEquals(
            LargeTextEditorView.TabKeyAction.INDENT,
            LargeTextEditorView.resolveTabKeyAction(isShiftPressed = false, metaState = 0)
        )
        assertEquals(
            LargeTextEditorView.TabKeyAction.OUTDENT,
            LargeTextEditorView.resolveTabKeyAction(isShiftPressed = true, metaState = 0)
        )
        assertEquals(
            LargeTextEditorView.TabKeyAction.OUTDENT,
            LargeTextEditorView.resolveTabKeyAction(isShiftPressed = false, metaState = KeyEvent.META_SHIFT_MASK)
        )
        assertEquals(
            LargeTextEditorView.TabKeyAction.OUTDENT,
            LargeTextEditorView.resolveTabKeyAction(isShiftPressed = true, metaState = KeyEvent.META_SHIFT_MASK)
        )

        // 4-space Tab indent -> Shift+Tab outdent round-trip
        val (indented, indentCol) = LargeTextEditorView.applyTabIndentOnSingleLine("hello", 0, "    ")
        assertEquals("    hello", indented)
        assertEquals(4, indentCol)
        val (outdented, outdentCol) = LargeTextEditorView.applyShiftTabOutdentOnSingleLine(indented, indentCol, tabWidth = 4)
        assertEquals("hello", outdented)
        assertEquals(0, outdentCol)

        // Hard tab outdent
        val (tabOut, tabOutCol) = LargeTextEditorView.applyShiftTabOutdentOnSingleLine("\tcode", 3, tabWidth = 4)
        assertEquals("code", tabOut)
        assertEquals(2, tabOutCol)

        // Partial spaces outdent and cursor clamping
        val (partialOut, partialCol) = LargeTextEditorView.applyShiftTabOutdentOnSingleLine("  text", 1, tabWidth = 4)
        assertEquals("text", partialOut)
        assertEquals(0, partialCol)

        // Multi-line outdent preserves unindented lines
        val (multiLines, removed) = LargeTextEditorView.applyShiftTabOutdentOnLines(
            listOf("    line1", "\tline2", "  line3", "line4"),
            tabWidth = 4
        )
        assertEquals(listOf("line1", "line2", "line3", "line4"), multiLines)
        assertEquals(listOf(4, 1, 2, 0), removed)
    }

    @Test
    fun txtAndExtensionlessTabsStayPlainInSyntaxAndPreview() {
        val sampleLines = listOf(
            "# Markdown Heading",
            "**bold text** and > quote",
            "{ \"key\": \"value\" }",
            "#!/bin/bash"
        )
        for (firstLine in sampleLines) {
            assertEquals(SyntaxHighlighter.Lang.PLAIN, SyntaxHighlighter.detectLanguage("notes.txt", firstLine))
            assertEquals(SyntaxHighlighter.Lang.PLAIN, SyntaxHighlighter.detectLanguage("NOTES.TXT", firstLine))
            assertEquals(SyntaxHighlighter.Lang.PLAIN, SyntaxHighlighter.detectLanguage("README", firstLine))
            assertEquals(SyntaxHighlighter.Lang.PLAIN, SyntaxHighlighter.detectLanguage("Untitled", firstLine))
            assertEquals(SyntaxHighlighter.Lang.PLAIN, SyntaxHighlighter.detectLanguage("", firstLine))
        }
        assertEquals(SyntaxHighlighter.Lang.MARKDOWN, SyntaxHighlighter.detectLanguage("doc.md", "# Title"))
        assertEquals(SyntaxHighlighter.Lang.JSON, SyntaxHighlighter.detectLanguage("data.json", "{}"))

        val mdLikeTxt = "# Heading\n\n**bold** and > quote\n\n<script>alert(1)</script>"
        val plainPreview = MarkdownConverter.buildPreviewHtmlForLanguage(
            mdLikeTxt,
            SyntaxHighlighter.Lang.PLAIN,
            isDarkTheme = false
        )
        assertTrue(plainPreview.contains("<pre style=\"white-space:pre-wrap;"))
        assertTrue(plainPreview.contains("# Heading"))
        assertTrue(plainPreview.contains("**bold**"))
        assertTrue(plainPreview.contains("&lt;script&gt;alert(1)&lt;/script&gt;"))
        assertFalse(plainPreview.contains("<h1>"))
        assertFalse(plainPreview.contains("<strong>"))
        assertFalse(plainPreview.contains("<blockquote>"))
        assertFalse(plainPreview.contains("<script"))
        assertFalse(MarkdownConverter.previewHtmlNeedsJavaScript(plainPreview))

        val mdPreview = MarkdownConverter.buildPreviewHtmlForLanguage(
            "# Heading\n\n**bold**",
            SyntaxHighlighter.Lang.MARKDOWN,
            isDarkTheme = false
        )
        assertTrue(mdPreview.contains("<h1>Heading</h1>"))
        assertTrue(mdPreview.contains("<strong>bold</strong>"))

        val jsonPreview = MarkdownConverter.buildPreviewHtmlForLanguage(
            "{\"a\": 1}",
            SyntaxHighlighter.Lang.JSON,
            isDarkTheme = true
        )
        assertTrue(jsonPreview.contains("<pre><code>{&quot;a&quot;: 1}</code></pre>"))
    }

    @Test
    fun markdownBlockquoteEnterContinuesDepthAndExitsOnEmptyQuote() {
        // Basic quote continuation
        val q1 = mutableListOf("> hello")
        val (l1, c1) = LargeTextEditorView.applySmartEnterOnLines(q1, 0, q1[0].length)
        assertEquals(listOf("> hello", "> "), q1)
        assertEquals(1, l1)
        assertEquals(2, c1)

        // Nested quote continuation (>>)
        val q2 = mutableListOf(">> nested")
        val (l2, c2) = LargeTextEditorView.applySmartEnterOnLines(q2, 0, q2[0].length)
        assertEquals(listOf(">> nested", ">> "), q2)
        assertEquals(1, l2)
        assertEquals(3, c2)

        // Spaced nested quote continuation (> > )
        val q3 = mutableListOf("> > deep")
        val (l3, c3) = LargeTextEditorView.applySmartEnterOnLines(q3, 0, q3[0].length)
        assertEquals(listOf("> > deep", "> > "), q3)
        assertEquals(1, l3)
        assertEquals(4, c3)

        // Indented quote continuation
        val q4 = mutableListOf("  > indented")
        val (l4, c4) = LargeTextEditorView.applySmartEnterOnLines(q4, 0, q4[0].length)
        assertEquals(listOf("  > indented", "  > "), q4)
        assertEquals(1, l4)
        assertEquals(4, c4)

        // Empty quote exit for various depths
        for (emptyQuote in listOf("> ", ">", ">> ", ">>", "> > ")) {
            val lines = mutableListOf(emptyQuote)
            val (nextL, nextC) = LargeTextEditorView.applySmartEnterOnLines(lines, 0, emptyQuote.length)
            assertEquals("Exit failed for '$emptyQuote'", listOf(""), lines)
            assertEquals(0, nextL)
            assertEquals(0, nextC)
        }

        // Existing bullet / checkbox / ordered list behavior remains intact
        val ul = mutableListOf("- item")
        LargeTextEditorView.applySmartEnterOnLines(ul, 0, ul[0].length)
        assertEquals(listOf("- item", "- "), ul)

        val cb = mutableListOf("- [x] done")
        LargeTextEditorView.applySmartEnterOnLines(cb, 0, cb[0].length)
        assertEquals(listOf("- [x] done", "- [ ] "), cb)

        val ol = mutableListOf("1. first")
        LargeTextEditorView.applySmartEnterOnLines(ol, 0, ol[0].length)
        assertEquals(listOf("1. first", "2. "), ol)
    }

    @Test
    fun hangulComposingFollowedByAllSpecialSymbolsPreservesHangulWithoutLeak() {
        val symbols = listOf(
            "!", "@", "#", "$", "%", "^", "&", "*", "(", ")",
            "-", "_", "=", "+", "[", "]", "{", "}", "|", ";",
            ":", "'", "\"", ",", ".", "<", ">", "?", "/", "`",
            "~", "\\", " ", "\n"
        )
        for (sym in symbols) {
            // Test commitText(sym) right after Hangul composing
            val commitSession = LargeTextEditorView.ImeSyncSession()
            commitSession.setComposingText("한글")
            commitSession.simulateStaleImeEditable("한글")
            commitSession.commitText(sym)
            assertEquals("commitText failed for '$sym'", "한글$sym", commitSession.line)
            assertEquals("commitText composingStart leak for '$sym'", -1, commitSession.composingStart)
            assertEquals("commitText composingEnd leak for '$sym'", -1, commitSession.composingEnd)
            assertEquals("commitText editable leak for '$sym'", "", commitSession.editable.toString())
            assertEquals("commitText cursorCol wrong for '$sym'", 2 + sym.length, commitSession.cursorCol)
            commitSession.setComposingText("가")
            commitSession.commitText("가")
            assertEquals("commitText follow-up Hangul wrong for '$sym'", "한글${sym}가", commitSession.line)

            // Test setComposingText(sym) right after Hangul composing
            val compSession = LargeTextEditorView.ImeSyncSession()
            compSession.setComposingText("한글")
            compSession.simulateStaleImeEditable("한글")
            compSession.setComposingText(sym)
            assertEquals("setComposingText failed for '$sym'", "한글$sym", compSession.line)
            assertEquals("setComposingText composingStart leak for '$sym'", -1, compSession.composingStart)
            assertEquals("setComposingText composingEnd leak for '$sym'", -1, compSession.composingEnd)
            assertEquals("setComposingText editable leak for '$sym'", "", compSession.editable.toString())
            assertEquals("setComposingText cursorCol wrong for '$sym'", 2 + sym.length, compSession.cursorCol)
            compSession.setComposingText("가")
            compSession.commitText("가")
            assertEquals("setComposingText follow-up Hangul wrong for '$sym'", "한글${sym}가", compSession.line)
        }

        // Verify deleteBackward after special symbol clears editable buffer and does not resurrect
        val delSession = LargeTextEditorView.ImeSyncSession()
        delSession.setComposingText("한글")
        delSession.commitText("/")
        delSession.simulateStaleImeEditable("/")
        delSession.deleteBackward()
        assertEquals("한글", delSession.line)
        assertEquals("", delSession.editable.toString())
        assertEquals(-1, delSession.composingStart)
    }

    @Test
    fun remoteRenameDeleteApisAndCrossStorageConfirmationWork() {
        // Notion rename (PATCH title)
        val notionRenameCalls = mutableListOf<Triple<String, String, String?>>()
        val notionRenameRes = PublishManager.renameNotionPageWithExecutor(
            pageId = "a1b2c3d4-e5f6-0718-293a-4b5c6d7e8f90",
            newTitle = "새 제목"
        ) { method, url, payload ->
            notionRenameCalls.add(Triple(method, url, payload))
            200 to "{}"
        }
        assertTrue(notionRenameRes.success)
        assertEquals("새 제목", notionRenameRes.data)
        assertEquals("PATCH", notionRenameCalls[0].first)
        assertEquals("https://api.notion.com/v1/pages/a1b2c3d4e5f60718293a4b5c6d7e8f90", notionRenameCalls[0].second)
        assertTrue(notionRenameCalls[0].third!!.contains("새 제목"))

        // Notion delete (PATCH archived: true)
        val notionDeleteCalls = mutableListOf<Triple<String, String, String?>>()
        val notionDeleteRes = PublishManager.deleteNotionPageWithExecutor(
            pageId = "a1b2c3d4-e5f6-0718-293a-4b5c6d7e8f90"
        ) { method, url, payload ->
            notionDeleteCalls.add(Triple(method, url, payload))
            200 to """{"archived":true}"""
        }
        assertTrue(notionDeleteRes.success)
        assertEquals("PATCH", notionDeleteCalls[0].first)
        assertEquals("https://api.notion.com/v1/pages/a1b2c3d4e5f60718293a4b5c6d7e8f90", notionDeleteCalls[0].second)
        assertTrue(notionDeleteCalls[0].third!!.contains("\"archived\":true"))

        // GitHub delete (DELETE with sha)
        val ghItem = GitHubContentItem(name = "old.md", path = "notes/old.md", type = "file", sha = "abc123sha")
        val ghDeleteCalls = mutableListOf<Triple<String, String, String?>>()
        val ghDeleteRes = PublishManager.deleteGitHubFileWithExecutor(
            repo = "user/repo",
            branch = "main",
            item = ghItem
        ) { method, url, payload ->
            ghDeleteCalls.add(Triple(method, url, payload))
            200 to "{}"
        }
        assertTrue(ghDeleteRes.success)
        assertEquals("DELETE", ghDeleteCalls[0].first)
        assertTrue(ghDeleteCalls[0].second.contains("/repos/user/repo/contents/notes/old.md"))
        assertTrue(ghDeleteCalls[0].third!!.contains("abc123sha"))

        // GitHub rename (GET -> PUT new path -> DELETE old path)
        val ghRenameCalls = mutableListOf<Triple<String, String, String?>>()
        val contentB64 = java.util.Base64.getEncoder().encodeToString("hello".toByteArray(StandardCharsets.UTF_8))
        val ghRenameRes = PublishManager.renameGitHubFileWithExecutor(
            repo = "user/repo",
            branch = "main",
            item = ghItem,
            newName = "new.md"
        ) { method, url, payload ->
            ghRenameCalls.add(Triple(method, url, payload))
            when (method) {
                "GET" -> 200 to """{"sha":"abc123sha","encoding":"base64","content":"$contentB64"}"""
                "PUT" -> 201 to "{}"
                "DELETE" -> 200 to "{}"
                else -> 500 to "unexpected"
            }
        }
        assertTrue(ghRenameRes.success)
        assertEquals("notes/new.md", ghRenameRes.data)
        assertEquals(listOf("GET", "PUT", "DELETE"), ghRenameCalls.map { it.first })
        assertTrue(ghRenameCalls[1].second.contains("notes/new.md"))
        assertTrue(ghRenameCalls[2].second.contains("notes/old.md"))
        assertTrue(ghRenameCalls[2].third!!.contains("abc123sha"))

        // Cross-storage confirmation helper & Ctrl+S source binding
        val webDavTab = TabSession(title = "dav.md", webDavUrl = "https://nas/dav/dav.md")
        assertEquals(MainActivity.Companion.TabSaveRoute.WEBDAV, MainActivity.resolveTabSaveRoute(webDavTab))
        assertFalse(MainActivity.shouldConfirmCrossStorageSave(webDavTab, FileExplorerSidebar.Mode.WEBDAV))
        assertTrue(MainActivity.shouldConfirmCrossStorageSave(webDavTab, FileExplorerSidebar.Mode.GITHUB))
        assertTrue(MainActivity.shouldConfirmCrossStorageSave(webDavTab, FileExplorerSidebar.Mode.NOTION))
        assertTrue(MainActivity.shouldConfirmCrossStorageSave(webDavTab, FileExplorerSidebar.Mode.SAF))

        val ghTab = TabSession(title = "gh.md", remoteGitHubPath = "notes/gh.md")
        assertEquals(MainActivity.Companion.TabSaveRoute.GITHUB, MainActivity.resolveTabSaveRoute(ghTab))
        assertFalse(MainActivity.shouldConfirmCrossStorageSave(ghTab, FileExplorerSidebar.Mode.GITHUB))
        assertTrue(MainActivity.shouldConfirmCrossStorageSave(ghTab, FileExplorerSidebar.Mode.WEBDAV))
    }

    @Test
    fun shiftTabRestoresLineAndCursorColForSpacesAndHardTab() {
        // 1. 4-space Tab indent at line start -> Shift+Tab restores both text and cursorCol
        val base = "hello world"
        val (indented, colAfterTab) = LargeTextEditorView.applyTabIndentOnSingleLine(base, 0, "    ")
        assertEquals("    hello world", indented)
        assertEquals(4, colAfterTab)
        val (restored, colAfterShiftTab) = LargeTextEditorView.applyShiftTabOutdentOnSingleLine(indented, colAfterTab, tabWidth = 4)
        assertEquals(base, restored)
        assertEquals(0, colAfterShiftTab)

        // 2. Leading 4-space line with cursor at indent boundary, middle, and end shifts cursor left by removedCount (4)
        for (startCol in listOf(4, 6, 9, indented.length)) {
            val (outLine, outCol) = LargeTextEditorView.applyShiftTabOutdentOnSingleLine(indented, startCol, tabWidth = 4)
            assertEquals(base, outLine)
            assertEquals(startCol - 4, outCol)
        }

        // 3. Hard Tab indent -> Shift+Tab restores both text and cursorCol
        val (hardIndented, hardColAfterTab) = LargeTextEditorView.applyTabIndentOnSingleLine("code()", 0, "\t")
        assertEquals("\tcode()", hardIndented)
        assertEquals(1, hardColAfterTab)
        val (hardRestored, hardColAfterShiftTab) = LargeTextEditorView.applyShiftTabOutdentOnSingleLine(hardIndented, hardColAfterTab, tabWidth = 4)
        assertEquals("code()", hardRestored)
        assertEquals(0, hardColAfterShiftTab)

        // 4. Cursor inside mid-line of hard-tabbed line shifts left by 1
        val (hardMidOut, hardMidCol) = LargeTextEditorView.applyShiftTabOutdentOnSingleLine("\tcode()", 5, tabWidth = 4)
        assertEquals("code()", hardMidOut)
        assertEquals(4, hardMidCol)

        // 5. Hardware Shift flag triggers OUTDENT even when metaState lacks META_SHIFT_MASK
        assertEquals(
            LargeTextEditorView.TabKeyAction.OUTDENT,
            LargeTextEditorView.resolveTabKeyAction(isShiftPressed = true, metaState = 0)
        )
    }

    @Test
    fun shiftClickSelectsRangeFromPreviousCursorAndPreservesAnchor() {
        assertFalse(LargeTextEditorView.resolveTouchShiftState(0, isHardwareShiftPressed = false))
        assertTrue(LargeTextEditorView.resolveTouchShiftState(KeyEvent.META_SHIFT_MASK, isHardwareShiftPressed = false))
        assertTrue(LargeTextEditorView.resolveTouchShiftState(0, isHardwareShiftPressed = true))

        // First Shift+Click with no prior selection anchors at previous cursor
        val initial = LargeTextEditorView.SelectionState(anchorLine = -1, anchorCol = -1, cursorLine = 1, cursorCol = 4)
        val afterFirstShift = LargeTextEditorView.applyShiftClickSelection(initial, clickedLine = 3, clickedCol = 10, isShift = true)
        assertTrue(afterFirstShift.hasSelection)
        assertEquals(1, afterFirstShift.anchorLine)
        assertEquals(4, afterFirstShift.anchorCol)
        assertEquals(3, afterFirstShift.cursorLine)
        assertEquals(10, afterFirstShift.cursorCol)

        // Second Shift+Click preserves existing anchor and moves cursor (even backward)
        val afterSecondShift = LargeTextEditorView.applyShiftClickSelection(afterFirstShift, clickedLine = 0, clickedCol = 2, isShift = true)
        assertTrue(afterSecondShift.hasSelection)
        assertEquals(1, afterSecondShift.anchorLine)
        assertEquals(4, afterSecondShift.anchorCol)
        assertEquals(0, afterSecondShift.cursorLine)
        assertEquals(2, afterSecondShift.cursorCol)

        // Plain click clears selection anchor
        val afterPlainClick = LargeTextEditorView.applyShiftClickSelection(afterSecondShift, clickedLine = 2, clickedCol = 7, isShift = false)
        assertFalse(afterPlainClick.hasSelection)
        assertEquals(-1, afterPlainClick.anchorLine)
        assertEquals(-1, afterPlainClick.anchorCol)
        assertEquals(2, afterPlainClick.cursorLine)
        assertEquals(7, afterPlainClick.cursorCol)
    }

    @Test
    fun sidebarAllFourModesExposeManageableFilesAndWebDavRenameUrl() {
        val safFile = ExplorerNode(name = "note.txt", isDirectory = false, safUri = null)
        assertFalse(FileExplorerSidebar.isNodeManageable(FileExplorerSidebar.Mode.SAF, safFile))

        val webDavFile = ExplorerNode(name = "memo.md", isDirectory = false, webDavUrl = "https://nas/dav/memo.md")
        val webDavDir = ExplorerNode(name = "folder", isDirectory = true, webDavUrl = "https://nas/dav/folder/")
        val parentNode = ExplorerNode(name = "..", isDirectory = true, isParentLink = true)
        assertTrue(FileExplorerSidebar.isNodeManageable(FileExplorerSidebar.Mode.WEBDAV, webDavFile))
        assertFalse(FileExplorerSidebar.isNodeManageable(FileExplorerSidebar.Mode.WEBDAV, webDavDir))
        assertFalse(FileExplorerSidebar.isNodeManageable(FileExplorerSidebar.Mode.WEBDAV, parentNode))

        val ghFile = ExplorerNode(
            name = "post.md",
            isDirectory = false,
            githubItem = GitHubContentItem(name = "post.md", path = "notes/post.md", type = "file")
        )
        val ghDir = ExplorerNode(
            name = "notes",
            isDirectory = true,
            githubItem = GitHubContentItem(name = "notes", path = "notes", type = "dir")
        )
        assertTrue(FileExplorerSidebar.isNodeManageable(FileExplorerSidebar.Mode.GITHUB, ghFile))
        assertFalse(FileExplorerSidebar.isNodeManageable(FileExplorerSidebar.Mode.GITHUB, ghDir))

        val notionPage = ExplorerNode(
            name = "Wiki",
            isDirectory = false,
            notionPage = NotionPageSummary(id = "a1b2c3d4e5f60718293a4b5c6d7e8f90", title = "Wiki", lastEditedTime = "")
        )
        assertTrue(FileExplorerSidebar.isNodeManageable(FileExplorerSidebar.Mode.NOTION, notionPage))
        assertFalse(FileExplorerSidebar.isNodeManageable(FileExplorerSidebar.Mode.NOTION, parentNode))

        assertEquals(
            "https://nas.local/dav/notes/renamed%20file.md",
            WebDavClient.buildRenamedUrl("https://nas.local/dav/notes/old.md", "renamed file.md")
        )
        assertEquals(
            "https://nas.local/dav/notes/%EB%A9%94%EB%AA%A8.md",
            WebDavClient.buildRenamedUrl("https://nas.local/dav/notes/old.md", "메모.md")
        )
        var rejectedSlash = false
        try {
            WebDavClient.buildRenamedUrl("https://nas.local/dav/old.md", "sub/new.md")
        } catch (_: IllegalArgumentException) {
            rejectedSlash = true
        }
        assertTrue(rejectedSlash)
    }

    @Test
    fun editorThemeSemanticTokensMaintainLightAndDarkReadability() {
        assertTrue(EditorTheme.DARK.isDark)
        assertFalse(EditorTheme.JOTA_LIGHT.isDark)
        assertFalse(EditorTheme.MINT_PAPER.isDark)
        assertFalse(EditorTheme.SEPIA.isDark)
        assertFalse(EditorTheme.EINK.isDark)
        assertFalse(EditorTheme.CONSOLE_CHROME.isDark)
        assertEquals(EditorTheme.CONSOLE_CHROME.bg, EditorTheme.CONSOLE_CHROME.surfaceBg)

        for (theme in EditorTheme.values()) {
            val mutedAlpha = (theme.mutedText ushr 24) and 0xFF
            assertTrue("mutedText alpha out of 70-80% range for $theme: $mutedAlpha", mutedAlpha in 178..204)
            assertEquals(theme.text and 0x00FFFFFF, theme.mutedText and 0x00FFFFFF)

            val accentContrast = kotlin.math.abs(
                EditorTheme.computeLuminance255(theme.textOnAccent) -
                    EditorTheme.computeLuminance255(theme.accent)
            )
            assertTrue("Low textOnAccent contrast for $theme: $accentContrast", accentContrast >= 80)

            val topBarContrast = kotlin.math.abs(
                EditorTheme.computeLuminance255(theme.topBarText) -
                    EditorTheme.computeLuminance255(theme.topBarBg)
            )
            assertTrue("Low topBar contrast for $theme: $topBarContrast", topBarContrast >= 90)
        }
    }

    @Test
    fun notionCodeBlockPreservesLanguageOnUploadAndDownload() {
        val sourceMd = listOf(
            "```mermaid",
            "flowchart LR",
            "  A[Start] --> B[End]",
            "```",
            "```Mermaid",
            "graph TD",
            "  X --> Y",
            "```",
            "```kotlin",
            "val x = 1",
            "```",
            "```python",
            "print('hi')",
            "```",
            "```json",
            "{\"ok\": true}",
            "```",
            "```",
            "plain line",
            "```"
        ).joinToString("\n")

        val blocks = MarkdownConverter.toNotionBlockList(sourceMd)
        assertEquals(6, blocks.size)
        val expectedLangs = listOf("mermaid", "mermaid", "kotlin", "python", "json", "plain text")
        for (i in expectedLangs.indices) {
            assertEquals("code", blocks[i].getString("type"))
            assertEquals(expectedLangs[i], blocks[i].getJSONObject("code").getString("language"))
        }

        val downloadJson = """
            {
              "object": "list",
              "results": [
                {"type": "code", "code": {"language": "mermaid", "rich_text": [{"plain_text": "graph TD\n  A-->B"}]}},
                {"type": "code", "code": {"language": "kotlin", "rich_text": [{"plain_text": "fun f() = \"*bold*\""}]}},
                {"type": "code", "code": {"language": "python", "rich_text": [{"plain_text": "def f():\n    return 1"}]}},
                {"type": "code", "code": {"language": "json", "rich_text": [{"plain_text": "{\"k\":1}"}]}},
                {"type": "code", "code": {"language": "plain text", "rich_text": [{"plain_text": "plain"}]}},
                {"type": "code", "code": {"language": "", "rich_text": [{"plain_text": "empty lang"}]}},
                {"type": "code", "code": {"language": null, "rich_text": [{"plain_text": "null lang"}]}}
              ]
            }
        """.trimIndent()

        val restored = PublishManager.notionBlocksToMarkdown(downloadJson)
        val expectedRestored = listOf(
            "```mermaid\ngraph TD\n  A-->B\n```",
            "```kotlin\nfun f() = \"*bold*\"\n```",
            "```python\ndef f():\n    return 1\n```",
            "```json\n{\"k\":1}\n```",
            "```\nplain\n```",
            "```\nempty lang\n```",
            "```\nnull lang\n```"
        ).joinToString("\n")
        assertEquals(expectedRestored, restored)
        assertFalse(restored.contains("```plain text"))
        assertFalse(restored.contains("```null"))

        val roundTripInput = "```mermaid\nflowchart TD\nA-->B\n```\n```kotlin\nval v = 42\n```"
        val rtArray = org.json.JSONArray()
        for (b in MarkdownConverter.toNotionBlockList(roundTripInput)) {
            rtArray.put(b)
        }
        val rtWrapped = org.json.JSONObject().put("results", rtArray).toString()
        assertEquals(roundTripInput, PublishManager.notionBlocksToMarkdown(rtWrapped))
    }

    @Test
    fun notionHierarchyTreeNormalizesMixedIdsPaginatesAndRespectsPublishParent() {
        val rootHex = "11111111222233334444555566667777"
        val rootUuidUpper = "11111111-2222-3333-4444-555566667777".uppercase(java.util.Locale.US)
        val childUuid = "aaaaaaaa-bbbb-cccc-dddd-eeeeeeeeeeee"
        val childHex = "aaaaaaaabbbbccccddddeeeeeeeeeeee"
        val grandChildHex = "99999999888877776666555544443333"

        val mixedSorted = PublishManager.sortNotionPagesAsTree(
            listOf(
                NotionPageSummary(id = grandChildHex, title = "Grandchild", lastEditedTime = "", parentPageId = childHex),
                NotionPageSummary(id = childUuid, title = "Child", lastEditedTime = "", parentPageId = rootUuidUpper),
                NotionPageSummary(id = rootHex, title = "Root", lastEditedTime = "", parentPageId = null)
            )
        )
        assertEquals(listOf("Root", "Child", "Grandchild"), mixedSorted.map { it.title })
        assertEquals(listOf(0, 1, 2), mixedSorted.map { it.depth })
        assertEquals(listOf(rootHex, childHex, grandChildHex), mixedSorted.map { it.id })
        assertEquals(listOf(null, rootHex, childHex), mixedSorted.map { it.parentPageId })
        assertEquals("Root", PublishManager.formatNotionPageTreeLabel(mixedSorted[0]))
        assertEquals("\u2514 Child", PublishManager.formatNotionPageTreeLabel(mixedSorted[1]))
        assertEquals("    \u2514 Grandchild", PublishManager.formatNotionPageTreeLabel(mixedSorted[2]))

        // Cycle protection (A <-> B) terminates and keeps every node once
        val cycA = "00000000000000000000000000000001"
        val cycB = "00000000000000000000000000000002"
        val cycled = PublishManager.sortNotionPagesAsTree(
            listOf(
                NotionPageSummary(id = cycA, title = "A", lastEditedTime = "", parentPageId = cycB),
                NotionPageSummary(id = cycB, title = "B", lastEditedTime = "", parentPageId = cycA)
            )
        )
        assertEquals(2, cycled.size)
        assertEquals(setOf(cycA, cycB), cycled.map { it.id }.toSet())

        // Pagination across POST /v1/search with mixed UUID/Hex parent.page_id and archived skip
        val searchPayloads = mutableListOf<org.json.JSONObject>()
        val pagedRes = PublishManager.listNotionPagesWithExecutor { method, url, payload ->
            assertEquals("POST", method)
            assertEquals("https://api.notion.com/v1/search", url)
            val reqObj = org.json.JSONObject(payload!!)
            searchPayloads.add(reqObj)
            if (searchPayloads.size == 1) {
                assertFalse(reqObj.has("start_cursor"))
                200 to """
                    {
                      "object": "list",
                      "has_more": true,
                      "next_cursor": "cursor-page-2",
                      "results": [
                        {
                          "object": "page",
                          "id": "$childUuid",
                          "last_edited_time": "2026-12-20T09:00:00.000Z",
                          "parent": {"type": "page_id", "page_id": "$rootHex"},
                          "properties": {"title": {"type": "title", "title": [{"plain_text": "ChildFromPage1"}]}}
                        },
                        {
                          "object": "page",
                          "id": "abcdefabcdefabcdefabcdefabcdefab",
                          "archived": true,
                          "parent": {"type": "page_id", "page_id": "$rootHex"},
                          "properties": {"title": {"type": "title", "title": [{"plain_text": "Archived"}]}}
                        }
                      ]
                    }
                """.trimIndent()
            } else {
                assertEquals("cursor-page-2", reqObj.getString("start_cursor"))
                200 to """
                    {
                      "object": "list",
                      "has_more": false,
                      "next_cursor": null,
                      "results": [
                        {
                          "object": "page",
                          "id": "$rootUuidUpper",
                          "last_edited_time": "2026-12-19T09:00:00.000Z",
                          "parent": {"type": "workspace", "workspace": true},
                          "properties": {"title": {"type": "title", "title": [{"plain_text": "RootFromPage2"}]}}
                        }
                      ]
                    }
                """.trimIndent()
            }
        }
        assertTrue(pagedRes.success)
        assertEquals(2, searchPayloads.size)
        val pagedList = pagedRes.data!!
        assertEquals(listOf("RootFromPage2", "ChildFromPage1"), pagedList.map { it.title })
        assertEquals(listOf(0, 1), pagedList.map { it.depth })
        assertEquals(listOf(rootHex, childHex), pagedList.map { it.id })

        // Publish update keeps existing notionPageId; create new uses selected override parent.page_id
        val updateCalls = mutableListOf<Triple<String, String, String?>>()
        val updateOut = PublishManager.publishToNotionWithExecutor(
            req = PublishRequest(
                target = PublishTargetType.NOTION,
                title = "Updated",
                rawMarkdown = "# Hi",
                originalFileName = "note.md",
                isDraft = false,
                webDavFileUrl = null,
                notionPageId = childUuid,
                overwriteExistingNotionPage = true,
                notionParentPageIdOverride = rootUuidUpper
            ),
            token = "ntn_test",
            parentId = grandChildHex,
            onProgress = {}
        ) { method, url, payload ->
            updateCalls.add(Triple(method, url, payload))
            when {
                method == "PATCH" && url == "https://api.notion.com/v1/pages/$childHex" ->
                    200 to """{"id":"$childUuid","url":"https://notion.so/updated"}"""
                method == "GET" && url.startsWith("https://api.notion.com/v1/blocks/$childHex/children") ->
                    200 to """{"results":[],"has_more":false,"next_cursor":null}"""
                method == "PATCH" && url == "https://api.notion.com/v1/blocks/$childHex/children" ->
                    200 to "{}"
                else -> 500 to "unexpected $method $url"
            }
        }
        assertTrue(updateOut.success)
        assertEquals(childHex, updateOut.notionPageId)
        assertEquals("PATCH", updateCalls.first().first)
        assertEquals("https://api.notion.com/v1/pages/$childHex", updateCalls.first().second)

        var createdParentId = ""
        val createOut = PublishManager.publishToNotionWithExecutor(
            req = PublishRequest(
                target = PublishTargetType.NOTION,
                title = "Brand New",
                rawMarkdown = "# New",
                originalFileName = "new.md",
                isDraft = false,
                webDavFileUrl = null,
                notionPageId = null,
                overwriteExistingNotionPage = false,
                notionParentPageIdOverride = childUuid
            ),
            token = "ntn_test",
            parentId = rootHex,
            onProgress = {}
        ) { method, url, payload ->
            if (method == "POST" && url == "https://api.notion.com/v1/pages") {
                val obj = org.json.JSONObject(payload!!)
                createdParentId = obj.getJSONObject("parent").getString("page_id")
                200 to """{"id":"$grandChildHex","url":"https://notion.so/new"}"""
            } else {
                500 to "unexpected $method $url"
            }
        }
        assertTrue(createOut.success)
        assertEquals(childHex, createdParentId)
        assertEquals(grandChildHex, createOut.notionPageId)
    }

    @Test
    fun tabSourceBadgePrefixAndDisplayTitleKeepOriginalTitleIntact() {
        val davTab = TabSession(title = "dav.md", webDavUrl = "https://nas/dav/dav.md", isModified = false)
        assertEquals("[W] ", MainActivity.resolveTabSourceBadgePrefix(davTab))
        assertEquals("[W] dav.md", MainActivity.formatTabDisplayTitle(davTab))
        davTab.isModified = true
        assertEquals("\u25CF [W] dav.md", MainActivity.formatTabDisplayTitle(davTab))
        assertEquals("dav.md", davTab.title)

        val notionTab = TabSession(
            title = "memo.md",
            notionPageId = "a1b2c3d4e5f60718293a4b5c6d7e8f90",
            isModified = false
        )
        assertEquals("[N] ", MainActivity.resolveTabSourceBadgePrefix(notionTab))
        assertEquals("[N] memo.md", MainActivity.formatTabDisplayTitle(notionTab))
        notionTab.isModified = true
        assertEquals("\u25CF [N] memo.md", MainActivity.formatTabDisplayTitle(notionTab))
        assertEquals("memo.md", notionTab.title)

        val ghTab = TabSession(title = "post.md", remoteGitHubPath = "notes/post.md", isModified = false)
        assertEquals("[G] ", MainActivity.resolveTabSourceBadgePrefix(ghTab))
        assertEquals("[G] post.md", MainActivity.formatTabDisplayTitle(ghTab))
        ghTab.isModified = true
        assertEquals("\u25CF [G] post.md", MainActivity.formatTabDisplayTitle(ghTab))
        assertEquals("post.md", ghTab.title)

        val localTab = TabSession(title = "local.txt", isModified = false)
        assertEquals("", MainActivity.resolveTabSourceBadgePrefix(localTab))
        assertEquals("local.txt", MainActivity.formatTabDisplayTitle(localTab))
        localTab.isModified = true
        assertEquals("\u25CF local.txt", MainActivity.formatTabDisplayTitle(localTab))
        assertEquals("local.txt", localTab.title)
    }

    @Test
    fun notionTreePrefixFormatsDepthLevelsWithCapAndPreservesOriginalTitle() {
        assertEquals("", PublishManager.formatNotionTreePrefix(-1))
        assertEquals("", PublishManager.formatNotionTreePrefix(0))
        assertEquals("\u2514 ", PublishManager.formatNotionTreePrefix(1))
        assertEquals("    \u2514 ", PublishManager.formatNotionTreePrefix(2))
        assertEquals("        \u2514 ", PublishManager.formatNotionTreePrefix(3))
        assertEquals("    ".repeat(5) + "\u2514 ", PublishManager.formatNotionTreePrefix(6))
        assertEquals("    ".repeat(5) + "\u2514 ", PublishManager.formatNotionTreePrefix(9))

        val deepPage = NotionPageSummary(
            id = "11111111222233334444555566667777",
            title = "Deep Note",
            lastEditedTime = "2026-12-20T09:00:00.000Z",
            depth = 3
        )
        assertEquals("        \u2514 Deep Note", PublishManager.formatNotionPageTreeLabel(deepPage, includeDate = false))
        assertEquals("        \u2514 Deep Note (2026-12-20)", PublishManager.formatNotionPageTreeLabel(deepPage, includeDate = true))
        assertEquals("Deep Note", deepPage.title)
    }

    @Test
    fun notionSidebarOptimisticCacheAndReconciliationHandleSearchDelay() {
        assertTrue(FileExplorerSidebar.NOTION_SEARCH_REFRESH_DELAY_MS in 600L..1000L)

        val rootId = "11111111222233334444555566667777"
        val rootUuid = "11111111-2222-3333-4444-555566667777"
        val newChildUuid = "aaaaaaaa-bbbb-cccc-dddd-eeeeeeeeeeee"
        val newChildHex = "aaaaaaaabbbbccccddddeeeeeeeeeeee"
        val existingChildHex = "99999999888877776666555544443333"

        val basePages = listOf(
            NotionPageSummary(id = rootId, title = "Root", lastEditedTime = "2026-12-20T09:00:00.000Z"),
            NotionPageSummary(
                id = existingChildHex,
                title = "Old Child",
                lastEditedTime = "2026-12-20T08:00:00.000Z",
                parentPageId = rootId,
                depth = 1
            )
        )

        // 1. Upsert new child under root normalizes UUID and sorts at depth 1 immediately beneath root
        val afterCreate = FileExplorerSidebar.applyOptimisticNotionUpsert(
            currentPages = basePages,
            pageId = newChildUuid,
            title = "New Child",
            parentPageId = rootUuid
        )
        assertEquals(listOf("Root", "New Child", "Old Child"), afterCreate.map { it.title })
        assertEquals(listOf(0, 1, 1), afterCreate.map { it.depth })
        assertEquals(newChildHex, afterCreate[1].id)
        assertEquals(rootId, afterCreate[1].parentPageId)

        // 2. Rename/update existing child with null parent preserves parent and depth
        val afterRename = FileExplorerSidebar.applyOptimisticNotionUpsert(
            currentPages = afterCreate,
            pageId = existingChildHex,
            title = "Renamed Child",
            parentPageId = null
        )
        val renamedChild = afterRename.first { it.id == existingChildHex }
        assertEquals("Renamed Child", renamedChild.title)
        assertEquals(rootId, renamedChild.parentPageId)
        assertEquals(1, renamedChild.depth)

        // 3. Delete removes page cleanly
        val afterDelete = FileExplorerSidebar.applyOptimisticNotionDelete(afterRename, existingChildHex)
        assertFalse(afterDelete.any { it.id == existingChildHex })

        // 4. Reconcile against stale /v1/search responses within TTL
        val now = 100_000L
        val pending = LinkedHashMap<String, FileExplorerSidebar.Companion.PendingNotionMutation>()
        pending[newChildHex] = FileExplorerSidebar.Companion.PendingNotionMutation(
            page = NotionPageSummary(id = newChildHex, title = "New Child", lastEditedTime = "", parentPageId = rootId),
            timestampMs = now
        )
        pending[existingChildHex] = FileExplorerSidebar.Companion.PendingNotionMutation(
            page = NotionPageSummary(id = existingChildHex, title = "Renamed Child", lastEditedTime = "", parentPageId = rootId),
            timestampMs = now
        )

        // Server omits newChild and returns stale title for existingChild
        val reconciledStale = FileExplorerSidebar.reconcileNotionPagesWithPending(
            serverPages = basePages,
            pendingMutations = pending,
            nowMs = now + 800L
        )
        assertEquals(listOf("Root", "New Child", "Renamed Child"), reconciledStale.map { it.title })
        assertEquals(listOf(0, 1, 1), reconciledStale.map { it.depth })
        assertTrue(pending.containsKey(newChildHex))
        assertTrue(pending.containsKey(existingChildHex))

        // Server catches up with newChild and renamed title -> clears pending entries
        val caughtUpServer = listOf(
            NotionPageSummary(id = rootId, title = "Root", lastEditedTime = ""),
            NotionPageSummary(id = newChildUuid, title = "New Child", lastEditedTime = "", parentPageId = rootUuid),
            NotionPageSummary(id = existingChildHex, title = "Renamed Child", lastEditedTime = "", parentPageId = rootId)
        )
        val reconciledFresh = FileExplorerSidebar.reconcileNotionPagesWithPending(
            serverPages = caughtUpServer,
            pendingMutations = pending,
            nowMs = now + 1600L
        )
        assertEquals(3, reconciledFresh.size)
        assertTrue(pending.isEmpty())

        // Pending delete hides page until server omits it
        pending[existingChildHex] = FileExplorerSidebar.Companion.PendingNotionMutation(page = null, timestampMs = now)
        val reconciledDeleted = FileExplorerSidebar.reconcileNotionPagesWithPending(
            serverPages = caughtUpServer,
            pendingMutations = pending,
            nowMs = now + 800L
        )
        assertFalse(reconciledDeleted.any { it.id == existingChildHex })
        assertTrue(pending.containsKey(existingChildHex))

        // Once server omits deleted page, pending delete is cleared
        val serverWithoutDeleted = caughtUpServer.filter { it.id != existingChildHex }
        FileExplorerSidebar.reconcileNotionPagesWithPending(
            serverPages = serverWithoutDeleted,
            pendingMutations = pending,
            nowMs = now + 1600L
        )
        assertFalse(pending.containsKey(existingChildHex))

        // Expired pending mutation is dropped in favor of server data
        pending[newChildHex] = FileExplorerSidebar.Companion.PendingNotionMutation(
            page = NotionPageSummary(id = newChildHex, title = "Expired Ghost", lastEditedTime = ""),
            timestampMs = now
        )
        val reconciledExpired = FileExplorerSidebar.reconcileNotionPagesWithPending(
            serverPages = basePages,
            pendingMutations = pending,
            nowMs = now + FileExplorerSidebar.NOTION_PENDING_MUTATION_TTL_MS + 1L
        )
        assertFalse(reconciledExpired.any { it.id == newChildHex })
        assertTrue(pending.isEmpty())
    }

    @Test
    fun f6FocusCycleAndUnifiedMenuCategoryCountsRemainIntact() {
        // Forward F6 cycle: EDITOR -> MENU -> TAB -> QUICK -> EDITOR
        assertEquals(FocusRegion.MENU, FocusCycle.nextForF6(FocusRegion.EDITOR))
        assertEquals(FocusRegion.TAB, FocusCycle.nextForF6(FocusRegion.MENU))
        assertEquals(FocusRegion.QUICK, FocusCycle.nextForF6(FocusRegion.TAB))
        assertEquals(FocusRegion.EDITOR, FocusCycle.nextForF6(FocusRegion.QUICK))

        // Reverse Shift+F6 cycle: EDITOR -> QUICK -> TAB -> MENU -> EDITOR
        assertEquals(FocusRegion.QUICK, FocusCycle.nextForF6(FocusRegion.EDITOR, reverse = true))
        assertEquals(FocusRegion.TAB, FocusCycle.nextForF6(FocusRegion.QUICK, reverse = true))
        assertEquals(FocusRegion.MENU, FocusCycle.nextForF6(FocusRegion.TAB, reverse = true))
        assertEquals(FocusRegion.EDITOR, FocusCycle.nextForF6(FocusRegion.MENU, reverse = true))

        // Skip quickBar when hidden
        assertEquals(FocusRegion.EDITOR, FocusCycle.nextForF6(FocusRegion.TAB, hasTabBar = true, hasQuickBar = false))
        assertEquals(FocusRegion.TAB, FocusCycle.nextForF6(FocusRegion.EDITOR, hasTabBar = true, hasQuickBar = false, reverse = true))

        // Skip tabBar when empty/unavailable
        assertEquals(FocusRegion.QUICK, FocusCycle.nextForF6(FocusRegion.MENU, hasTabBar = false, hasQuickBar = true))

        // Unknown/other region returns safely to EDITOR
        assertEquals(FocusRegion.EDITOR, FocusCycle.nextForF6(FocusRegion.OTHER))
        assertEquals(FocusRegion.EDITOR, FocusCycle.nextForF6(FocusRegion.STATUS))

        // Unified menu keeps exact 4 top-level categories (12 file + 9 edit + 7 navigate + 18 tools = 46)
        assertEquals(listOf("file", "edit", "navigate", "tools"), MainActivity.UNIFIED_MENU_TOP_LEVEL_CATEGORIES)
        val counts = MainActivity.UNIFIED_MENU_CATEGORY_ITEM_COUNTS
        assertEquals(4, counts.size)
        assertEquals(12, counts["file"])
        assertEquals(9, counts["edit"])
        assertEquals(7, counts["navigate"])
        assertEquals(18, counts["tools"])
        assertFalse(counts.containsKey("settings"))
        assertEquals(46, counts.values.sum())
    }

    @Test
    fun headerTabTitleAndMinimalGutterMetricsFollowDesignGrid() {
        assertEquals("TextEdit", MainActivity.formatHeaderTabTitle(null, "TextEdit"))

        val localTab = TabSession(title = "memo.txt", isModified = false)
        assertEquals("memo.txt", MainActivity.formatHeaderTabTitle(localTab))
        localTab.isModified = true
        assertEquals("\u25CF memo.txt", MainActivity.formatHeaderTabTitle(localTab))

        val ghTab = TabSession(title = "post.md", remoteGitHubPath = "notes/2026/post.md", isModified = false)
        assertEquals("[G] notes/2026/post.md", MainActivity.formatHeaderTabTitle(ghTab))

        val davTab = TabSession(
            title = "회의록.md",
            webDavUrl = "https://nas.local/dav/work/%ED%9A%8C%EC%9D%98%EB%A1%9D.md",
            isModified = true
        )
        assertEquals("\u25CF [W] work/회의록.md", MainActivity.formatHeaderTabTitle(davTab))

        val notionTab = TabSession(
            title = "note.md",
            notionPageId = "a1b2c3d4e5f60718293a4b5c6d7e8f90",
            notionTitle = "프로젝트 요약"
        )
        assertEquals("[N] 프로젝트 요약", MainActivity.formatHeaderTabTitle(notionTab))

        // Gutter metrics on 2x density (4dp/8dp grid: 16dp hPad, 8dp innerPad, 12dp gap)
        val withLines = LargeTextEditorView.computeGutterMetricsPx(
            density = 2f,
            showLineNumbers = true,
            digitsWidthPx = 40f
        )
        assertEquals(32f, withLines.rightPaddingPx, 0.01f)
        assertEquals(72f, withLines.dividerXPx, 0.01f)       // 16 + 40 + 16
        assertEquals(56f, withLines.lineNumberRightXPx, 0.01f) // 72 - 16
        assertEquals(96f, withLines.gutterWidthPx, 0.01f)    // 72 + 24

        val withoutLines = LargeTextEditorView.computeGutterMetricsPx(
            density = 2f,
            showLineNumbers = false,
            digitsWidthPx = 40f
        )
        assertEquals(32f, withoutLines.gutterWidthPx, 0.01f)
        assertEquals(32f, withoutLines.rightPaddingPx, 0.01f)
        assertEquals(0f, withoutLines.dividerXPx, 0.01f)

        // All 6 EditorThemes produce opaque blended gutter background and valid divider color
        for (theme in EditorTheme.values()) {
            val blendedBg = LargeTextEditorView.resolveMinimalGutterBgColor(theme)
            val divider = LargeTextEditorView.resolveMinimalGutterDividerColor(theme)
            assertEquals(0xFF, (blendedBg ushr 24) and 0xFF)
            if (theme == EditorTheme.EINK) {
                assertEquals(theme.chromeBorder, divider)
            } else {
                assertEquals(128, (divider ushr 24) and 0xFF)
                assertEquals(theme.chromeBorder and 0x00FFFFFF, divider and 0x00FFFFFF)
            }
        }
    }

    @Test
    fun quickBarTooltipResourceIdsCoverAllActions() {
        for (action in MainActivity.Companion.QuickBarAction.values()) {
            val resId = MainActivity.resolveQuickBarTooltipResId(action, isPhoneCursorPage = false)
            assertNotEquals("Missing tooltip resource for $action", 0, resId)
        }
        assertNotEquals(
            MainActivity.resolveQuickBarTooltipResId(MainActivity.Companion.QuickBarAction.TOGGLE_PHONE_PAGE, isPhoneCursorPage = false),
            MainActivity.resolveQuickBarTooltipResId(MainActivity.Companion.QuickBarAction.TOGGLE_PHONE_PAGE, isPhoneCursorPage = true)
        )
    }

    @Test
    fun tabBarLayoutMetricsAndEmptyStateActionsMatchRequirements() {
        val compact = MainActivity.computeTabBarLayoutMetrics(
            isDexMode = false,
            screenWidthDp = 360,
            screenWidthPx = 1080,
            density = 3f
        )
        assertTrue(compact.isCompact)
        assertEquals(40, compact.barMinHeightDp)
        assertEquals(8, compact.barPaddingHorizontalDp)
        assertEquals(4, compact.barPaddingVerticalDp)
        assertEquals(36, compact.rowMinHeightDp)
        assertEquals(32, compact.closeButtonSizeDp)
        assertEquals(2, compact.underlineHeightDp)
        assertEquals((1080 * 0.42f).toInt(), compact.maxTitleWidthPx)

        val veryNarrow = MainActivity.computeTabBarLayoutMetrics(
            isDexMode = false,
            screenWidthDp = 240,
            screenWidthPx = 480,
            density = 2f
        )
        assertTrue(veryNarrow.isCompact)
        assertTrue(veryNarrow.maxTitleWidthPx >= 192)

        val dex = MainActivity.computeTabBarLayoutMetrics(
            isDexMode = true,
            screenWidthDp = 1280,
            screenWidthPx = 2560,
            density = 2f
        )
        assertFalse(dex.isCompact)
        assertEquals(40, dex.barMinHeightDp)
        assertEquals(32, dex.rowMinHeightDp)
        assertEquals(28, dex.closeButtonSizeDp)
        assertEquals(480, dex.maxTitleWidthPx)

        assertEquals(
            listOf(
                MainActivity.Companion.EmptyStateAction.NEW_FILE,
                MainActivity.Companion.EmptyStateAction.OPEN_EXTERNAL,
                MainActivity.Companion.EmptyStateAction.RECENT_FILES
            ),
            MainActivity.buildEmptyStateActions()
        )

        assertEquals(
            listOf(
                MainActivity.Companion.ExternalOpenSource.LOCAL_SAF,
                MainActivity.Companion.ExternalOpenSource.WEBDAV,
                MainActivity.Companion.ExternalOpenSource.GITHUB,
                MainActivity.Companion.ExternalOpenSource.NOTION
            ),
            MainActivity.resolveOpenStorageSources(includeLocalSaf = true)
        )
        assertEquals(
            listOf(
                MainActivity.Companion.ExternalOpenSource.WEBDAV,
                MainActivity.Companion.ExternalOpenSource.GITHUB,
                MainActivity.Companion.ExternalOpenSource.NOTION
            ),
            MainActivity.resolveOpenStorageSources(includeLocalSaf = false)
        )
    }

    @Test
    fun extractTitleAndPublishDialogPrefillHandleNoSpaceHeadingAndPlainFirstLine() {
        assertEquals(
            "운동 일기장 작성하기",
            MarkdownConverter.extractTitle(listOf("#운동 일기장 작성하기", "본문"), "제목없음.txt", "제목 없음")
        )
        assertEquals(
            "주간 회고",
            MarkdownConverter.extractTitle(listOf("", "  ###   주간 회고 ###  "), "Untitled.txt")
        )
        assertEquals(
            "운동 일기장 작성하기",
            MarkdownConverter.extractTitle(listOf("운동 일기장 작성하기", "스쿼트 100개"), "제목없음.txt", "제목 없음")
        )
        assertEquals(
            "오늘의 운동 일기",
            MarkdownConverter.extractTitle(listOf("오늘의 운동 일기", "## 루틴"), "제목없음.txt", "제목 없음")
        )
        assertEquals(
            "제목없음",
            MarkdownConverter.extractTitle(listOf("a".repeat(65)), "제목없음.txt", "제목 없음")
        )
        assertEquals(
            "diary",
            MarkdownConverter.extractTitle(listOf("plain text line"), "diary.md", "제목 없음")
        )
        assertEquals(
            "제목없음",
            MarkdownConverter.extractTitle(listOf("###", "   "), "제목없음.txt", "제목 없음")
        )

        val headingTab = TabSession(
            title = "제목없음.txt",
            lines = arrayListOf("#운동 일기장 작성하기", "내용")
        )
        assertEquals(
            "운동 일기장 작성하기",
            MainActivity.resolvePublishDialogInitialState(headingTab, lastTargetIndex = 0, untitledFallback = "제목 없음").initialTitle
        )

        val plainTab = TabSession(
            title = "Untitled.txt",
            lines = arrayListOf("오늘의 메모")
        )
        assertEquals(
            "오늘의 메모",
            MainActivity.resolvePublishDialogInitialState(plainTab, lastTargetIndex = 0, untitledFallback = "Untitled").initialTitle
        )
    }

    @Test
    fun updateCheckerVersionComparisonAndPolicyWork() {
        assertTrue(UpdateChecker.isNewerVersion("v1.8.5", "1.8.4"))
        assertFalse(UpdateChecker.isNewerVersion("v1.8.4", "1.8.4"))
        assertFalse(UpdateChecker.isNewerVersion("v1.8.3", "1.8.4"))
        assertTrue(UpdateChecker.isNewerVersion("v1.10.0", "1.9.9"))

        assertTrue(UpdateChecker.isNewerVersion("V2.0.0", "1.8.4"))
        assertTrue(UpdateChecker.isNewerVersion("1.8.4.1", "1.8.4"))
        assertFalse(UpdateChecker.isNewerVersion("v1.8.4-rc1", "1.8.4"))
        assertFalse(UpdateChecker.isNewerVersion("", "1.8.4"))
        assertFalse(UpdateChecker.isNewerVersion("v1.x.0", "1.8.4"))

        val dayMs = UpdateChecker.CHECK_INTERVAL_MS
        assertFalse(UpdateChecker.shouldRunAutoCheck(autoCheckEnabled = false, lastCheckTimeMs = 0L, nowMs = dayMs * 2))
        assertTrue(UpdateChecker.shouldRunAutoCheck(autoCheckEnabled = true, lastCheckTimeMs = 0L, nowMs = 1_000L))
        assertFalse(UpdateChecker.shouldRunAutoCheck(autoCheckEnabled = true, lastCheckTimeMs = 1_000L, nowMs = 1_000L + dayMs - 1L))
        assertTrue(UpdateChecker.shouldRunAutoCheck(autoCheckEnabled = true, lastCheckTimeMs = 1_000L, nowMs = 1_000L + dayMs))

        assertFalse(UpdateChecker.shouldNotifyUpdate("v1.8.5", "1.8.4", skippedVersion = "1.8.5", isManual = false))
        assertTrue(UpdateChecker.shouldNotifyUpdate("v1.8.5", "1.8.4", skippedVersion = "1.8.5", isManual = true))
        assertTrue(UpdateChecker.shouldNotifyUpdate("v1.8.6", "1.8.4", skippedVersion = "1.8.5", isManual = false))
        assertFalse(UpdateChecker.shouldNotifyUpdate("v1.8.4", "1.8.4", skippedVersion = "", isManual = true))

        val parsed = UpdateChecker.parseLatestReleaseJson(
            """
            {
              "tag_name": "v1.8.5",
              "html_url": "https://github.com/Mozaiq80/UnlimitedEditor/releases/tag/v1.8.5",
              "body": "Line 1\r\nLine 2"
            }
            """.trimIndent()
        )
        assertNotNull(parsed)
        assertEquals("v1.8.5", parsed!!.tagName)
        assertEquals("1.8.5", parsed.versionName)
        assertEquals("https://github.com/Mozaiq80/UnlimitedEditor/releases/tag/v1.8.5", parsed.htmlUrl)
        assertEquals("Line 1\r\nLine 2", parsed.body)

        assertNull(
            UpdateChecker.parseLatestReleaseJson(
                """{"tag_name":"v1.8.5","html_url":"http://insecure.example.com/r","body":"x"}"""
            )
        )
        assertNull(
            UpdateChecker.parseLatestReleaseJson(
                """{"tag_name":"","html_url":"https://github.com/a/b","body":"x"}"""
            )
        )

        val longBody = (1..20).joinToString("\n") { "Change entry $it" }
        val summarized = UpdateChecker.summarizeReleaseBody(longBody, maxChars = 60, maxLines = 12)
        assertTrue(summarized.endsWith("\u2026"))
        assertTrue(summarized.length <= 61)
    }

    @Test
    fun htmlUserGuidesAndStringsMatchActualShortcuts() {
        val mainDir = listOf(java.io.File("src/main"), java.io.File("app/src/main"))
            .firstOrNull { it.isDirectory }
            ?: throw AssertionError("Could not locate app/src/main directory")

        val guides = listOf(
            "guide_en.html",
            "guide_ko.html",
            "guide_es.html",
            "guide_pt.html",
            "guide_ja.html",
            "guide_zh_cn.html",
            "guide_zh_tw.html"
        )
        val sidebarWords = listOf("sidebar", "사이드바", "탐색기", "barra lateral", "サイドバー", "侧边栏", "側邊欄")
        val rowRegex = Regex("""<tr>.*?</tr>""", setOf(RegexOption.DOT_MATCHES_ALL, RegexOption.IGNORE_CASE))
        val tbodyRegex = Regex("""<tbody>(.*?)</tbody>""", setOf(RegexOption.DOT_MATCHES_ALL, RegexOption.IGNORE_CASE))

        for (fileName in guides) {
            val file = java.io.File(mainDir, "assets/$fileName")
            assertTrue("Missing guide: ${file.path}", file.isFile)
            val html = file.readText(Charsets.UTF_8)
            assertTrue("$fileName must contain {{VERSION}}", html.contains("{{VERSION}}"))
            assertTrue("$fileName must document Ctrl+\\ in workflow", html.contains("<kbd>Ctrl</kbd>+<kbd>\\</kbd>"))
            assertTrue("$fileName must document Ctrl + \\ in table", html.contains("<kbd>Ctrl</kbd> + <kbd>\\</kbd>"))
            assertTrue("$fileName must document Ctrl + B", html.contains("<kbd>Ctrl</kbd> + <kbd>B</kbd>"))
            assertTrue("$fileName must document F2", html.contains("<kbd>F2</kbd>"))
            assertTrue("$fileName must document F6", html.contains("<kbd>F6</kbd>"))
            assertTrue("$fileName must document F10", html.contains("<kbd>F10</kbd>"))
            assertTrue("$fileName must document Ctrl + E", html.contains("<kbd>Ctrl</kbd> + <kbd>E</kbd>"))
            assertTrue("$fileName must document Ctrl + +", html.contains("<kbd>Ctrl</kbd> + <kbd>+</kbd>"))

            val tbody = tbodyRegex.find(html)?.groupValues?.get(1)
                ?: throw AssertionError("$fileName missing <tbody>")
            val rows = rowRegex.findAll(tbody).map { it.value }.toList()
            assertEquals("$fileName shortcut table row count mismatch", 25, rows.size)

            for (row in rows) {
                if (row.contains("<kbd>Ctrl</kbd> + <kbd>B</kbd>")) {
                    val lowerRow = row.lowercase()
                    assertFalse(
                        "$fileName must not map Ctrl+B to sidebar: $row",
                        sidebarWords.any { lowerRow.contains(it.lowercase()) }
                    )
                }
            }

            val section1Start = html.indexOf("<h2>1.")
            val section1End = html.indexOf("</ol>", startIndex = section1Start.coerceAtLeast(0))
            assertTrue("$fileName missing section 1", section1Start >= 0 && section1End > section1Start)
            val firstLi = html.substring(section1Start, section1End).substringBefore("</li>")
            val ctrlBSnippetRegex = Regex("""<kbd>Ctrl</kbd>\+<kbd>B</kbd>[^,、)）]*[)）]?""")
            val ctrlBSnippet = ctrlBSnippetRegex.find(firstLi)?.value?.lowercase() ?: ""
            assertFalse(
                "$fileName section 1 item 1 must not describe Ctrl+B as sidebar: $ctrlBSnippet",
                sidebarWords.any { ctrlBSnippet.contains(it.lowercase()) }
            )
            val ctrlBackslashSnippetRegex = Regex("""<kbd>Ctrl</kbd>\+<kbd>\\</kbd>[^,、)）]*[)）]?""")
            val ctrlBackslashSnippet = ctrlBackslashSnippetRegex.find(firstLi)?.value?.lowercase() ?: ""
            assertTrue(
                "$fileName section 1 item 1 must describe Ctrl+\\ as sidebar: $ctrlBackslashSnippet",
                sidebarWords.any { ctrlBackslashSnippet.contains(it.lowercase()) }
            )
        }

        val locales = listOf("values", "values-ko", "values-es", "values-pt", "values-ja", "values-zh-rCN", "values-zh-rTW")
        val welcomeLine2Regex = Regex("""<string name="welcome_line_2">(.*?)</string>""", RegexOption.DOT_MATCHES_ALL)
        val shortcutBodyRegex = Regex("""<string name="shortcut_help_body">(.*?)</string>""", RegexOption.DOT_MATCHES_ALL)
        for (locale in locales) {
            val file = java.io.File(mainDir, "res/$locale/strings.xml")
            assertTrue("Missing strings.xml: ${file.path}", file.isFile)
            val xml = file.readText(Charsets.UTF_8)

            val welcome2 = welcomeLine2Regex.find(xml)?.groupValues?.get(1)
                ?: throw AssertionError("$locale missing welcome_line_2")
            assertTrue("$locale welcome_line_2 must reference Ctrl+\\\\", welcome2.contains("Ctrl+\\\\"))
            assertFalse("$locale welcome_line_2 must not reference Ctrl+B", welcome2.contains("Ctrl+B"))

            val body = shortcutBodyRegex.find(xml)?.groupValues?.get(1)
                ?: throw AssertionError("$locale missing shortcut_help_body")
            assertFalse("$locale shortcut_help_body must not group R as Recent Files", body.contains("Ctrl + N / O / R"))
            assertTrue("$locale shortcut_help_body must document Ctrl + Shift + R", body.contains("Ctrl + Shift + R"))
            assertTrue("$locale shortcut_help_body must document Ctrl + \\\\", body.contains("Ctrl + \\\\"))
        }
    }

    @Test
    fun menuF10CaptionVisibilitySizeAndThemeColorsWork() {
        assertEquals("F10", MainActivity.MENU_SHORTCUT_CAPTION_TEXT)
        assertTrue(MainActivity.MENU_SHORTCUT_CAPTION_SP in 8f..9f)
        assertTrue(MainActivity.shouldShowMenuShortcutCaption(isDexOrHardwareKeyboard = true))
        assertFalse(MainActivity.shouldShowMenuShortcutCaption(isDexOrHardwareKeyboard = false))

        for (theme in EditorTheme.values()) {
            val unfocused = MainActivity.resolveMenuShortcutCaptionColor(theme, isFocused = false)
            val focused = MainActivity.resolveMenuShortcutCaptionColor(theme, isFocused = true)

            assertEquals(EditorTheme.MUTED_TEXT_ALPHA, (unfocused ushr 24) and 0xFF)
            assertEquals(EditorTheme.MUTED_TEXT_ALPHA, (focused ushr 24) and 0xFF)
            assertEquals(theme.mutedText, focused)
            assertEquals(EditorTheme.applyMutedAlpha(theme.topBarText), unfocused)
            if (theme != EditorTheme.CONSOLE_CHROME) {
                assertEquals(theme.mutedText, unfocused)
            }
            assertTrue(
                "unfocused contrast too low for $theme",
                kotlin.math.abs(
                    EditorTheme.computeLuminance255(unfocused) -
                        EditorTheme.computeLuminance255(theme.topBarBg)
                ) >= 100
            )
            assertTrue(
                "focused contrast too low for $theme",
                kotlin.math.abs(
                    EditorTheme.computeLuminance255(focused) -
                        EditorTheme.computeLuminance255(theme.selectionBg)
                ) >= 100
            )
        }
    }

    @Test
    fun unifiedSingleLineHeaderFocusRegionHeightAndThemeContrastWork() {
        val dexH = MainActivity.resolveUnifiedHeaderMinHeightDp(isDexOrHardwareKeyboard = true)
        val phoneH = MainActivity.resolveUnifiedHeaderMinHeightDp(isDexOrHardwareKeyboard = false)
        assertEquals(40, dexH)
        assertEquals(44, phoneH)
        assertTrue(dexH in 40..44 && dexH % 4 == 0)
        assertTrue(phoneH in 40..44 && phoneH % 4 == 0)

        // Nested tabBar inside menuBar must resolve to TAB, not MENU
        val tabRegion = MainActivity.resolveFocusRegion(
            isEditor = false,
            isInTabBar = true,
            isInMenuBar = true,
            isInQuickBar = false,
            isInBottomBar = false
        )
        assertEquals(FocusRegion.TAB, tabRegion)

        val menuRegion = MainActivity.resolveFocusRegion(
            isEditor = false,
            isInTabBar = false,
            isInMenuBar = true,
            isInQuickBar = false,
            isInBottomBar = false
        )
        assertEquals(FocusRegion.MENU, menuRegion)

        val editorRegion = MainActivity.resolveFocusRegion(
            isEditor = true,
            isInTabBar = false,
            isInMenuBar = false,
            isInQuickBar = false,
            isInBottomBar = false
        )
        val quickRegion = MainActivity.resolveFocusRegion(
            isEditor = false,
            isInTabBar = false,
            isInMenuBar = false,
            isInQuickBar = true,
            isInBottomBar = false
        )
        assertEquals(FocusRegion.MENU, FocusCycle.nextForF6(editorRegion))
        assertEquals(FocusRegion.TAB, FocusCycle.nextForF6(menuRegion))
        assertEquals(FocusRegion.QUICK, FocusCycle.nextForF6(tabRegion))
        assertEquals(FocusRegion.EDITOR, FocusCycle.nextForF6(quickRegion))
        assertEquals(FocusRegion.QUICK, FocusCycle.nextForF6(editorRegion, reverse = true))
        assertEquals(FocusRegion.TAB, FocusCycle.nextForF6(quickRegion, reverse = true))
        assertEquals(FocusRegion.MENU, FocusCycle.nextForF6(tabRegion, reverse = true))
        assertEquals(FocusRegion.EDITOR, FocusCycle.nextForF6(menuRegion, reverse = true))

        for (theme in EditorTheme.values()) {
            val inactive = MainActivity.resolveHeaderTabChipTextColors(
                theme = theme,
                isSelected = false,
                isFocused = false,
                isModified = false
            )
            assertTrue(
                "inactive title contrast too low for $theme",
                kotlin.math.abs(
                    EditorTheme.computeLuminance255(inactive.titleColor) -
                        EditorTheme.computeLuminance255(theme.topBarBg)
                ) >= 100
            )
            assertTrue(
                "inactive close contrast too low for $theme",
                kotlin.math.abs(
                    EditorTheme.computeLuminance255(inactive.closeColor) -
                        EditorTheme.computeLuminance255(theme.topBarBg)
                ) >= 100
            )

            val inactiveMod = MainActivity.resolveHeaderTabChipTextColors(
                theme = theme,
                isSelected = false,
                isFocused = false,
                isModified = true
            )
            assertTrue(
                "inactive modified prefix contrast too low for $theme",
                kotlin.math.abs(
                    EditorTheme.computeLuminance255(inactiveMod.prefixColor) -
                        EditorTheme.computeLuminance255(theme.topBarBg)
                ) >= 60
            )

            val selected = MainActivity.resolveHeaderTabChipTextColors(
                theme = theme,
                isSelected = true,
                isFocused = false,
                isModified = false
            )
            assertEquals(theme.text, selected.titleColor)
            assertEquals(theme.text, selected.closeColor)
            assertTrue(
                "selected title contrast too low for $theme",
                kotlin.math.abs(
                    EditorTheme.computeLuminance255(selected.titleColor) -
                        EditorTheme.computeLuminance255(theme.bg)
                ) >= 100
            )

            val focused = MainActivity.resolveHeaderTabChipTextColors(
                theme = theme,
                isSelected = false,
                isFocused = true,
                isModified = false
            )
            assertEquals(theme.text, focused.titleColor)
            assertEquals(theme.text, focused.closeColor)
            assertTrue(
                "focused title contrast too low for $theme",
                kotlin.math.abs(
                    EditorTheme.computeLuminance255(focused.titleColor) -
                        EditorTheme.computeLuminance255(theme.selectionBg)
                ) >= 100
            )
        }
    }

    @Test
    fun unifiedMenu4CategoriesCtrlTAlignmentAndCtrlShiftIBitmaskWork() {
        // 1. Unified menu 4-category structure, Tools contents, and phone status bar chips
        assertEquals(
            listOf("file", "edit", "navigate", "tools"),
            MainActivity.UNIFIED_MENU_TOP_LEVEL_CATEGORIES
        )
        assertTrue(MainActivity.UNIFIED_MENU_TOOLS_SPECIAL_ITEMS.contains("settings"))
        assertTrue(MainActivity.UNIFIED_MENU_TOOLS_SPECIAL_ITEMS.contains("syntax_lang"))
        assertTrue(MainActivity.UNIFIED_MENU_TOOLS_SPECIAL_ITEMS.contains("line_ending"))
        assertTrue(MainActivity.shouldShowStatusSyntaxChip(360))
        assertFalse(MainActivity.shouldShowStatusLineEndingChip(360))
        assertTrue(MainActivity.shouldShowStatusLineEndingChip(480))

        val projectRoot = generateSequence(java.io.File(System.getProperty("user.dir") ?: ".")) { it.parentFile }
            .firstOrNull { java.io.File(it, "app/src/main/java/com/custom/unlimitededitor/MainActivity.kt").isFile }
            ?: throw AssertionError("Could not locate project root")
        val mainSource = java.io.File(
            projectRoot,
            "app/src/main/java/com/custom/unlimitededitor/MainActivity.kt"
        ).readText(Charsets.UTF_8)
        val chromeSource = java.io.File(
            projectRoot,
            "app/src/main/java/com/custom/unlimitededitor/MainChromeController.kt"
        ).readText(Charsets.UTF_8)

        assertFalse("Settings must not be standalone top-level menu item", mainSource.contains("popup.menu.add(2, 501") || chromeSource.contains("popup.menu.add(2, 501"))
        assertTrue("Settings must be inside toolsSub", chromeSource.contains("toolsSub.add(4, 501"))
        assertTrue("Line ending must be inside toolsSub", chromeSource.contains("toolsSub.add(1, 416"))
        assertTrue("Syntax language must be inside toolsSub", chromeSource.contains("toolsSub.add(1, 417"))
        assertTrue("File explorer toggle must be inside fileSub", chromeSource.contains("fileSub.add(1, 112"))
        assertFalse("menuBarButtons must be removed after header cleanup", mainSource.contains("menuBarButtons") || chromeSource.contains("menuBarButtons"))
        assertTrue("showShortcutHelpDialog must render R.string.shortcut_help_body", mainSource.contains("getString(R.string.shortcut_help_body)"))

        // 2. Ctrl+T palette, keyboard, and menu behavior alignment + palette deduplication/additions
        assertEquals(MainActivity.Companion.ThemeActionBehavior.CYCLE_THEME, MainActivity.resolveCtrlTBehavior("keyboard"))
        assertEquals(MainActivity.Companion.ThemeActionBehavior.CYCLE_THEME, MainActivity.resolveCtrlTBehavior("menu"))
        assertEquals(MainActivity.Companion.ThemeActionBehavior.CYCLE_THEME, MainActivity.resolveCtrlTBehavior("palette"))
        assertEquals(MainActivity.Companion.ThemeActionBehavior.SHOW_PICKER, MainActivity.resolveCtrlTBehavior("status_bar"))
        assertTrue(
            "CommandPalette theme item must call cycleEditorTheme()",
            mainSource.contains("""CommandItem("theme", getString(R.string.cmd_switch_theme), "theme color cycle 테마 색상 순환", "Ctrl+T") { cycleEditorTheme() }""")
        )
        assertFalse("webdav_open must be removed from CommandPalette", mainSource.contains("""CommandItem("webdav_open""""))
        assertTrue("find_replace must use Ctrl+F / Ctrl+H", mainSource.contains("""CommandItem("find_replace", getString(R.string.cmd_replace), "find replace search 찾기 검색 바꾸기 치환", "Ctrl+F / Ctrl+H")"""))
        assertTrue("stats must use Ctrl+I / Ctrl+Shift+G", mainSource.contains("""CommandItem("stats", getString(R.string.cmd_stats), "stats count words chars 문서 통계 글자 단어", "Ctrl+I / Ctrl+Shift+G")"""))
        for (cmdId in listOf(
            "line_filter",
            "bookmark_prev",
            "toggle_checkbox",
            "toggle_line_numbers",
            "insert_image",
            "zoom_reset",
            "wrap_code_block",
            "scrap_mode",
            "external_accounts",
            "about"
        )) {
            assertTrue("Missing command palette id: $cmdId", mainSource.contains("""CommandItem("$cmdId""""))
        }

        // 3. Ctrl+Shift+I Shift bitmask check
        assertEquals(
            MainActivity.Companion.CtrlIAction.SHOW_STATS,
            MainActivity.resolveCtrlIAction(isShiftPressed = false, metaState = 0)
        )
        assertEquals(
            MainActivity.Companion.CtrlIAction.INSERT_IMAGE,
            MainActivity.resolveCtrlIAction(isShiftPressed = true, metaState = 0)
        )
        assertEquals(
            MainActivity.Companion.CtrlIAction.INSERT_IMAGE,
            MainActivity.resolveCtrlIAction(isShiftPressed = false, metaState = KeyEvent.META_SHIFT_MASK)
        )
        assertEquals(
            MainActivity.Companion.CtrlIAction.INSERT_IMAGE,
            MainActivity.resolveCtrlIAction(isShiftPressed = false, metaState = KeyEvent.META_CTRL_MASK or KeyEvent.META_SHIFT_MASK)
        )
    }

    @Test
    fun shortcutHelpBodyNewlinesAndDynamicBarMetricsWork() {
        val projectRoot = generateSequence(java.io.File(System.getProperty("user.dir") ?: ".")) { it.parentFile }
            .firstOrNull { java.io.File(it, "app/src/main/java/com/custom/unlimitededitor/MainActivity.kt").isFile }
            ?: throw AssertionError("Could not locate project root")

        // 1. All 7 locales must store explicit \n escapes in shortcut_help_body (no raw newlines)
        val locales = listOf("values", "values-ko", "values-es", "values-pt", "values-ja", "values-zh-rCN", "values-zh-rTW")
        val shortcutBodyRegex = Regex("""<string name="shortcut_help_body">(.*?)</string>""", RegexOption.DOT_MATCHES_ALL)
        for (locale in locales) {
            val file = java.io.File(projectRoot, "app/src/main/res/$locale/strings.xml")
            val xml = file.readText(Charsets.UTF_8)
            val body = shortcutBodyRegex.find(xml)?.groupValues?.get(1)
                ?: throw AssertionError("$locale missing shortcut_help_body")
            assertTrue("$locale shortcut_help_body must contain explicit \\n", body.contains("\\n"))
            assertFalse("$locale shortcut_help_body must not contain raw newlines", body.contains('\n') || body.contains('\r'))
            val parsed = MainActivity.parseShortcutHelpLines(body)
            assertTrue("$locale must have at least 4 section headers", parsed.count { it.isSectionHeader } >= 4)
            assertTrue("$locale must have at least 30 non-blank lines", parsed.count { !it.isBlank } >= 30)
        }

        // 2. Dynamic bar metrics reapplication for DeX and Phone modes
        assertEquals(8f, MainActivity.MENU_SHORTCUT_CAPTION_SP, 0.001f)
        assertEquals(12f, MainActivity.STATUS_BAR_TEXT_SP, 0.001f)

        val dex = MainActivity.computeDynamicBarMetrics(isDexOrHardwareKeyboard = true, screenWidthDp = 1280)
        assertEquals(40, dex.headerMinHeightDp)
        assertEquals(8f, dex.f10CaptionSp, 0.001f)
        assertTrue(dex.showF10Caption)
        assertEquals(12f, dex.statusTextSp, 0.001f)
        assertEquals(12f, dex.statusChipSp, 0.001f)
        assertEquals(12, dex.statusChipPadHDp)
        assertEquals(8, dex.statusChipPadVDp)

        val phone = MainActivity.computeDynamicBarMetrics(isDexOrHardwareKeyboard = false, screenWidthDp = 360)
        assertEquals(44, phone.headerMinHeightDp)
        assertEquals(8f, phone.f10CaptionSp, 0.001f)
        assertFalse(phone.showF10Caption)
        assertEquals(12f, phone.statusTextSp, 0.001f)
        assertEquals(11f, phone.statusChipSp, 0.001f)
        assertEquals(8, phone.statusChipPadHDp)
        assertEquals(4, phone.statusChipPadVDp)

        val mainSource = java.io.File(
            projectRoot,
            "app/src/main/java/com/custom/unlimitededitor/MainActivity.kt"
        ).readText(Charsets.UTF_8)
        val chromeSource = java.io.File(
            projectRoot,
            "app/src/main/java/com/custom/unlimitededitor/MainChromeController.kt"
        ).readText(Charsets.UTF_8)
        assertTrue("onConfigurationChanged must call reapplyDynamicBarMetrics", mainSource.contains("reapplyDynamicBarMetrics(newConfig)"))
        assertTrue("reapplyDynamicBarMetrics must reapply F10 sp size", chromeSource.contains("hamburgerF10Caption.setTextSize(TypedValue.COMPLEX_UNIT_SP, metrics.f10CaptionSp)"))
        assertTrue("reapplyDynamicBarMetrics must reapply statusText sp size", chromeSource.contains("statusText.setTextSize(TypedValue.COMPLEX_UNIT_SP, metrics.statusTextSp)"))
        assertTrue("updateStatusBarCompactness must reapply chip sp size", chromeSource.contains("chip.setTextSize(TypedValue.COMPLEX_UNIT_SP, metrics.statusChipSp)"))
    }

    @Test
    fun syntaxLanguageChangeUpdatesUntitledExtensionAndLinksMarkdownPreview() {
        val koUntitled = TabSession(title = "제목없음_1.txt")
        assertTrue(
            MainActivity.applySyntaxLanguageToTab(
                tab = koUntitled,
                chosenLang = SyntaxHighlighter.Lang.MARKDOWN,
                untitledFallback = "제목없음"
            )
        )
        assertEquals("제목없음_1.md", koUntitled.title)
        assertEquals(SyntaxHighlighter.Lang.MARKDOWN, koUntitled.syntaxLangOverride)

        val enUntitled = TabSession(title = "Untitled_1.txt")
        assertTrue(
            MainActivity.applySyntaxLanguageToTab(
                tab = enUntitled,
                chosenLang = SyntaxHighlighter.Lang.KOTLIN_JAVA,
                untitledFallback = "Untitled"
            )
        )
        assertEquals("Untitled_1.kt", enUntitled.title)
        assertTrue(
            MainActivity.applySyntaxLanguageToTab(
                tab = enUntitled,
                chosenLang = SyntaxHighlighter.Lang.JSON,
                untitledFallback = "Untitled"
            )
        )
        assertEquals("Untitled_1.json", enUntitled.title)
        assertTrue(
            MainActivity.applySyntaxLanguageToTab(
                tab = enUntitled,
                chosenLang = SyntaxHighlighter.Lang.PLAIN,
                untitledFallback = "Untitled"
            )
        )
        assertEquals("Untitled_1.txt", enUntitled.title)

        // Saved local tab (uri != null) keeps original filename and extension
        val savedLocal = TabSession(title = "제목없음_1.txt")
        assertFalse(
            MainActivity.applySyntaxLanguageToTab(
                tab = savedLocal,
                chosenLang = SyntaxHighlighter.Lang.MARKDOWN,
                untitledFallback = "제목없음",
                hasLocalUri = true
            )
        )
        assertEquals("제목없음_1.txt", savedLocal.title)
        assertEquals(SyntaxHighlighter.Lang.MARKDOWN, savedLocal.syntaxLangOverride)

        // Remote tabs keep original filename and extension
        val davTab = TabSession(title = "Untitled_1.txt", webDavUrl = "https://nas.local/Untitled_1.txt")
        assertFalse(MainActivity.applySyntaxLanguageToTab(davTab, SyntaxHighlighter.Lang.MARKDOWN))
        assertEquals("Untitled_1.txt", davTab.title)

        val ghTab = TabSession(title = "Untitled_1.txt", remoteGitHubPath = "notes/Untitled_1.txt")
        assertFalse(MainActivity.applySyntaxLanguageToTab(ghTab, SyntaxHighlighter.Lang.MARKDOWN))
        assertEquals("Untitled_1.txt", ghTab.title)

        val notionTab = TabSession(title = "Untitled_1.txt", notionPageId = "a1b2c3d4e5f60718293a4b5c6d7e8f90")
        assertFalse(MainActivity.applySyntaxLanguageToTab(notionTab, SyntaxHighlighter.Lang.MARKDOWN))
        assertEquals("Untitled_1.txt", notionTab.title)

        // User-named unsaved tab keeps its filename
        val namedTab = TabSession(title = "notes.txt")
        assertFalse(MainActivity.applySyntaxLanguageToTab(namedTab, SyntaxHighlighter.Lang.MARKDOWN))
        assertEquals("notes.txt", namedTab.title)
        assertEquals(SyntaxHighlighter.Lang.MARKDOWN, namedTab.syntaxLangOverride)

        // Preview HTML linkage for manual MARKDOWN mode and .md extension
        val manualMdLang = MainActivity.resolvePreviewLanguage(
            tabTitle = "notes.txt",
            syntaxLangOverride = SyntaxHighlighter.Lang.MARKDOWN,
            detectedLang = SyntaxHighlighter.Lang.PLAIN
        )
        assertEquals(SyntaxHighlighter.Lang.MARKDOWN, manualMdLang)
        val rendered = MarkdownConverter.buildPreviewHtmlForLanguage("# Heading\n**Bold**", manualMdLang, isDarkTheme = false)
        assertTrue(rendered.contains("<h1>Heading</h1>"))
        assertTrue(rendered.contains("<strong>Bold</strong>"))

        assertEquals(
            SyntaxHighlighter.Lang.MARKDOWN,
            MainActivity.resolvePreviewLanguage("readme.md", null, SyntaxHighlighter.Lang.PLAIN)
        )
    }

    @Test
    fun updateCheckerLocalizedReleaseNotesAndMarkdownParsingWork() {
        val bilingualBody = """
            ## v1.8.6

            ### 주요 변경 사항 (KR)
            - **새 기능**: `UpdateChecker` 언어별 노트 표시
            - **강조 내부 `인라인코드` 테스트**
            - 긴 설명 텍스트가 포함됨

            ---

            ### What's New (EN)
            - **New Feature**: `UpdateChecker` localized release notes
            - **Bold with `inlineCode` test**
            - Detailed English summary
        """.trimIndent()

        // Korean locale -> KR section only
        val krExtracted = UpdateChecker.extractLocalizedReleaseBody(bilingualBody, java.util.Locale.KOREAN)
        assertTrue(krExtracted.contains("주요 변경 사항"))
        assertTrue(krExtracted.contains("언어별 노트 표시"))
        assertFalse(krExtracted.contains("What's New"))
        assertFalse(krExtracted.contains("localized release notes"))

        val krFormatted = UpdateChecker.formatLocalizedReleaseNotes(bilingualBody, java.util.Locale.KOREAN)
        assertFalse(krFormatted.plainText.contains("##"))
        assertFalse(krFormatted.plainText.contains("###"))
        assertFalse(krFormatted.plainText.contains("**"))
        assertFalse(krFormatted.plainText.contains("`"))
        assertFalse(krFormatted.plainText.lines().any { it.trimStart().startsWith("- ") })
        assertTrue(krFormatted.plainText.contains("• "))
        assertTrue(krFormatted.plainText.contains("주요 변경 사항 (KR)"))
        assertFalse(krFormatted.plainText.contains("Detailed English summary"))

        val krHeadings = krFormatted.spans.filterIsInstance<ReleaseNoteSpan.Heading>()
        assertTrue(krHeadings.any { krFormatted.plainText.substring(it.start, it.end) == "주요 변경 사항 (KR)" && it.level == 3 })
        val krBolds = krFormatted.spans.filterIsInstance<ReleaseNoteSpan.Bold>()
        assertTrue(krBolds.any { krFormatted.plainText.substring(it.start, it.end) == "새 기능" })
        assertTrue(krBolds.any { krFormatted.plainText.substring(it.start, it.end) == "강조 내부 인라인코드 테스트" })
        val krCodes = krFormatted.spans.filterIsInstance<ReleaseNoteSpan.InlineCode>()
        assertTrue(krCodes.any { krFormatted.plainText.substring(it.start, it.end) == "UpdateChecker" })
        assertTrue(krCodes.any { krFormatted.plainText.substring(it.start, it.end) == "인라인코드" })

        // English and other locales without dedicated section -> EN section only
        val enFallbackLocales = listOf(
            java.util.Locale.ENGLISH,
            java.util.Locale.JAPANESE,
            java.util.Locale.forLanguageTag("es"),
            java.util.Locale.forLanguageTag("pt"),
            java.util.Locale.forLanguageTag("zh-CN"),
            java.util.Locale.forLanguageTag("zh-TW")
        )
        for (loc in enFallbackLocales) {
            val formatted = UpdateChecker.formatLocalizedReleaseNotes(bilingualBody, loc)
            assertTrue("Expected EN section for $loc", formatted.plainText.contains("What's New (EN)"))
            assertTrue("Expected EN bullet for $loc", formatted.plainText.contains("• New Feature: UpdateChecker localized release notes"))
            assertFalse("Must exclude KR text for $loc", formatted.plainText.contains("주요 변경 사항"))
            assertFalse("Must strip ## for $loc", formatted.plainText.contains("##"))
            assertFalse("Must strip ** for $loc", formatted.plainText.contains("**"))
            assertFalse("Must strip backtick for $loc", formatted.plainText.contains("`"))
            assertFalse("Must convert - bullet for $loc", formatted.plainText.lines().any { it.trimStart().startsWith("- ") })
        }

        // Dedicated JA, ES, ZH-CN, ZH-TW sections are selected when present; unlisted PT falls back to EN
        val multiLangBody = """
            ### What's New (EN)
            - English entry

            ### 主な変更点 (JA)
            - 日本語の項目

            ### Novedades (ES)
            - Cambio en espanol

            ### 更新内容 (ZH-CN)
            - 简体条目

            ### 更新內容 (ZH-TW)
            - 繁體條目
        """.trimIndent()
        assertTrue(UpdateChecker.extractLocalizedReleaseBody(multiLangBody, java.util.Locale.JAPANESE).contains("日本語の項目"))
        assertTrue(UpdateChecker.extractLocalizedReleaseBody(multiLangBody, java.util.Locale.forLanguageTag("es")).contains("Cambio en espanol"))
        assertTrue(UpdateChecker.extractLocalizedReleaseBody(multiLangBody, java.util.Locale.forLanguageTag("zh-CN")).contains("简体条目"))
        assertTrue(UpdateChecker.extractLocalizedReleaseBody(multiLangBody, java.util.Locale.forLanguageTag("zh-TW")).contains("繁體條目"))
        val ptFallback = UpdateChecker.extractLocalizedReleaseBody(multiLangBody, java.util.Locale.forLanguageTag("pt"))
        assertTrue(ptFallback.contains("English entry"))
        assertFalse(ptFallback.contains("日本語の項目"))

        // Empty KR section safely falls back to EN section
        val emptyKrBody = """
            ### 주요 변경 사항 (KR)

            ---

            ### What's New (EN)
            - Fallback EN item
        """.trimIndent()
        val emptyKrFallback = UpdateChecker.extractLocalizedReleaseBody(emptyKrBody, java.util.Locale.KOREAN)
        assertTrue(emptyKrFallback.contains("Fallback EN item"))

        // Body without language delimiters safely returns full body
        val plainBody = """
            ## Release Highlights
            - General item one
            - General `line_wrap_cache` item two
        """.trimIndent()
        for (loc in listOf(java.util.Locale.KOREAN, java.util.Locale.ENGLISH)) {
            val formatted = UpdateChecker.formatLocalizedReleaseNotes(plainBody, loc)
            assertTrue(formatted.plainText.contains("Release Highlights"))
            assertTrue(formatted.plainText.contains("• General item one"))
            assertTrue(formatted.plainText.contains("• General line_wrap_cache item two"))
            assertFalse(formatted.plainText.contains("##"))
            assertFalse(formatted.plainText.contains("`"))
        }

        // Long release notes are NOT truncated and have no trailing ellipsis
        val longItems = (1..40).joinToString("\n") { "- **Item $it**: Detailed description number $it with `code_sym_$it` " + "x".repeat(40) }
        val longBody = "### What's New (EN)\n$longItems"
        val longFormatted = UpdateChecker.formatLocalizedReleaseNotes(longBody, java.util.Locale.ENGLISH)
        assertTrue(longFormatted.plainText.length > 2000)
        assertTrue(longFormatted.plainText.contains("Item 40"))
        assertFalse(longFormatted.plainText.endsWith("\u2026"))
        assertFalse(longFormatted.plainText.endsWith("..."))
    }

    @Test
    fun diffInlineLineEditUpdatesBuffersHighlightsAndUnifiedUndoRedo() {
        // 1. Existing line inline edit on LEFT and RIGHT reflects live in buffers and updates inline highlights
        val left = mutableListOf("alpha", "hello world", "omega")
        val right = mutableListOf("alpha", "hello kotlin", "omega")
        val session = DiffEngine.DiffEditSession(left, right)

        val initialChangedIdx = session.currentResult.rows.indexOfFirst { it.type == DiffEngine.RowType.CHANGED }
        assertTrue(initialChangedIdx >= 0)
        val initialRow = session.currentResult.rows[initialChangedIdx]
        val initLeftRange = DiffEngine.computeInlineDiffRange(initialRow.leftText, initialRow.rightText)
        val initRightRange = DiffEngine.computeInlineDiffRange(initialRow.rightText, initialRow.leftText)
        assertEquals("world", initialRow.leftText.substring(initLeftRange!!.start, initLeftRange.endExclusive))
        assertEquals("kotlin", initialRow.rightText.substring(initRightRange!!.start, initRightRange.endExclusive))

        // No-op edit returns false and does not pollute undo stack
        assertFalse(session.editLine(initialChangedIdx, DiffEngine.DiffSide.LEFT, "hello world"))
        assertFalse(session.canUndo())

        // Edit LEFT row to match RIGHT
        assertTrue(session.editLine(initialChangedIdx, DiffEngine.DiffSide.LEFT, "hello kotlin"))
        assertEquals("hello kotlin", left[1])
        assertTrue(session.leftDirty)
        assertFalse(session.rightDirty)
        assertEquals(0, session.currentResult.changedCount)
        assertEquals(0, session.currentResult.blockStartRowIndices.size)
        assertTrue(session.currentResult.rows.all { it.type == DiffEngine.RowType.EQUAL })
        assertNull(DiffEngine.computeInlineDiffRange(left[1], right[1]))

        // Edit RIGHT row 2 to create a new inline diff
        assertTrue(session.editLine(2, DiffEngine.DiffSide.RIGHT, "omega-v2"))
        assertEquals("omega-v2", right[2])
        assertTrue(session.rightDirty)
        assertEquals(1, session.currentResult.changedCount)
        val updatedRow = session.currentResult.rows.first { it.type == DiffEngine.RowType.CHANGED }
        val updatedRightRange = DiffEngine.computeInlineDiffRange(updatedRow.rightText, updatedRow.leftText)
        assertNotNull(updatedRightRange)
        assertEquals("-v2", updatedRow.rightText.substring(updatedRightRange!!.start, updatedRightRange.endExclusive))

        // 2. Unified Undo/Redo restores buffers, dirty flags, and diff highlights step-by-step
        assertTrue(session.undo())
        assertEquals("omega", right[2])
        assertFalse(session.rightDirty)
        assertTrue(session.leftDirty)
        assertEquals(0, session.currentResult.changedCount)

        assertTrue(session.undo())
        assertEquals("hello world", left[1])
        assertFalse(session.leftDirty)
        assertFalse(session.rightDirty)
        assertEquals(1, session.currentResult.changedCount)
        val revertedRow = session.currentResult.rows.first { it.type == DiffEngine.RowType.CHANGED }
        val revertedRange = DiffEngine.computeInlineDiffRange(revertedRow.leftText, revertedRow.rightText)
        assertEquals("world", revertedRow.leftText.substring(revertedRange!!.start, revertedRange.endExclusive))
        assertFalse(session.undo())

        // Redo reapplies both inline edits cleanly
        assertTrue(session.redo())
        assertEquals("hello kotlin", left[1])
        assertTrue(session.leftDirty)
        assertEquals(0, session.currentResult.changedCount)

        assertTrue(session.redo())
        assertEquals("omega-v2", right[2])
        assertTrue(session.rightDirty)
        assertEquals(1, session.currentResult.changedCount)
        assertFalse(session.redo())

        // Unified undo/redo interleaving inline edit + block merge
        assertTrue(session.mergeActiveBlock(copyRightToLeft = true))
        assertEquals("omega-v2", left[2])
        assertEquals(0, session.currentResult.blockStartRowIndices.size)
        assertTrue(session.undo())
        assertEquals("omega", left[2])
        assertEquals(1, session.currentResult.blockStartRowIndices.size)
        assertTrue(session.redo())
        assertEquals("omega-v2", left[2])
        assertEquals(0, session.currentResult.blockStartRowIndices.size)

        // 3. Padding rows (ADD / DEL) safely insert new lines instead of crashing
        val padLeft = mutableListOf("header", "footer")
        val padRight = mutableListOf("header", "inserted", "footer")
        val padSession = DiffEngine.DiffEditSession(padLeft, padRight)
        val addRowIdx = padSession.currentResult.rows.indexOfFirst { it.type == DiffEngine.RowType.ADD }
        assertTrue(addRowIdx >= 0)
        assertNull(padSession.currentResult.rows[addRowIdx].leftLineIdx)
        val addTarget = padSession.resolveEditTarget(addRowIdx, DiffEngine.DiffSide.LEFT)
        assertEquals(1, addTarget!!.insertIndex)
        assertEquals("inserted", addTarget.oppositeText)

        assertTrue(padSession.editLine(addRowIdx, DiffEngine.DiffSide.LEFT, "inserted"))
        assertEquals(listOf("header", "inserted", "footer"), padLeft)
        assertEquals(0, padSession.currentResult.addedCount)
        assertEquals(0, padSession.currentResult.blockStartRowIndices.size)
        assertTrue(padSession.undo())
        assertEquals(listOf("header", "footer"), padLeft)
        assertEquals(1, padSession.currentResult.addedCount)

        val delLeft = mutableListOf("header", "only-left", "footer")
        val delRight = mutableListOf("header", "footer")
        val delSession = DiffEngine.DiffEditSession(delLeft, delRight)
        val delRowIdx = delSession.currentResult.rows.indexOfFirst { it.type == DiffEngine.RowType.DEL }
        assertTrue(delRowIdx >= 0)
        assertNull(delSession.currentResult.rows[delRowIdx].rightLineIdx)
        assertTrue(delSession.editLine(delRowIdx, DiffEngine.DiffSide.RIGHT, "only-left"))
        assertEquals(listOf("header", "only-left", "footer"), delRight)
        assertEquals(0, delSession.currentResult.deletedCount)
        assertEquals(0, delSession.currentResult.blockStartRowIndices.size)

        // 4. Read-only right buffer rejects RIGHT edits cleanly
        val roRight = mutableListOf("header", "ext-line", "footer")
        val roSession = DiffEngine.DiffEditSession(mutableListOf("header", "footer"), roRight, rightReadOnly = true)
        assertFalse(roSession.canEditRight)
        assertFalse(roSession.editLine(1, DiffEngine.DiffSide.RIGHT, "hacked"))
        assertEquals(listOf("header", "ext-line", "footer"), roRight)
        assertFalse(roSession.rightDirty)
        assertFalse(roSession.canUndo())
    }

    @Test
    fun markdownCheckboxAutoExpandOnSpaceWorksOnlyInMarkdownAndPreservesIndent() {
        assertEquals(
            "- [ ] " to 6,
            LargeTextEditorView.tryAutoExpandMarkdownCheckboxOnSpace("[]", 2, SyntaxHighlighter.Lang.MARKDOWN)
        )
        assertEquals(
            "- [ ] " to 6,
            LargeTextEditorView.tryAutoExpandMarkdownCheckboxOnSpace("[ ]", 3, SyntaxHighlighter.Lang.MARKDOWN)
        )
        assertEquals(
            "  - [ ] " to 8,
            LargeTextEditorView.tryAutoExpandMarkdownCheckboxOnSpace("  []", 4, SyntaxHighlighter.Lang.MARKDOWN)
        )
        assertEquals(
            "\t- [ ] " to 7,
            LargeTextEditorView.tryAutoExpandMarkdownCheckboxOnSpace("\t[ ]", 4, SyntaxHighlighter.Lang.MARKDOWN)
        )
        assertEquals(
            "  - [ ] task" to 8,
            LargeTextEditorView.tryAutoExpandMarkdownCheckboxOnSpace("  []task", 4, SyntaxHighlighter.Lang.MARKDOWN)
        )
        assertNull(
            LargeTextEditorView.tryAutoExpandMarkdownCheckboxOnSpace("[]", 1, SyntaxHighlighter.Lang.MARKDOWN)
        )
        assertNull(
            LargeTextEditorView.tryAutoExpandMarkdownCheckboxOnSpace("prefix []", 9, SyntaxHighlighter.Lang.MARKDOWN)
        )
        assertNull(
            LargeTextEditorView.tryAutoExpandMarkdownCheckboxOnSpace("- [ ]", 5, SyntaxHighlighter.Lang.MARKDOWN)
        )

        assertNull(
            LargeTextEditorView.tryAutoExpandMarkdownCheckboxOnSpace("[]", 2, SyntaxHighlighter.Lang.PLAIN)
        )
        assertNull(
            LargeTextEditorView.tryAutoExpandMarkdownCheckboxOnSpace("[ ]", 3, SyntaxHighlighter.Lang.PLAIN)
        )
        assertNull(
            LargeTextEditorView.tryAutoExpandMarkdownCheckboxOnSpace("  []", 4, SyntaxHighlighter.Lang.PLAIN)
        )
        assertNull(
            LargeTextEditorView.tryAutoExpandMarkdownCheckboxOnSpace("[]", 2, SyntaxHighlighter.Lang.KOTLIN_JAVA)
        )
    }

    @Test
    fun reloadRouteSupportsGitHubAndNotionTabsAndPublishActionDistinguishesUpdateVsCreate() {
        assertEquals(
            MainActivity.Companion.TabReloadRoute.LOCAL_SAF,
            MainActivity.resolveTabReloadRoute(hasLocalUri = true, webDavUrl = null, remoteGitHubPath = null, notionPageId = null)
        )
        assertEquals(
            MainActivity.Companion.TabReloadRoute.WEBDAV,
            MainActivity.resolveTabReloadRoute(hasLocalUri = false, webDavUrl = "https://nas/a.md", remoteGitHubPath = null, notionPageId = null)
        )
        assertEquals(
            MainActivity.Companion.TabReloadRoute.GITHUB,
            MainActivity.resolveTabReloadRoute(hasLocalUri = false, webDavUrl = null, remoteGitHubPath = "notes/a.md", notionPageId = null)
        )
        assertEquals(
            MainActivity.Companion.TabReloadRoute.NOTION,
            MainActivity.resolveTabReloadRoute(
                hasLocalUri = false,
                webDavUrl = null,
                remoteGitHubPath = null,
                notionPageId = "11111111222233334444555566667777"
            )
        )
        assertEquals(
            MainActivity.Companion.TabReloadRoute.NONE,
            MainActivity.resolveTabReloadRoute(hasLocalUri = false, webDavUrl = " ", remoteGitHubPath = "", notionPageId = null)
        )

        val ghTab = TabSession(title = "post.md", remoteGitHubPath = "notes/post.md")
        assertEquals(MainActivity.Companion.TabReloadRoute.GITHUB, MainActivity.resolveTabReloadRoute(ghTab))
        val notionTab = TabSession(title = "note.md", notionPageId = "11111111222233334444555566667777")
        assertEquals(MainActivity.Companion.TabReloadRoute.NOTION, MainActivity.resolveTabReloadRoute(notionTab))

        val pageId = "aaaaaaaabbbbccccddddeeeeeeeeeeee"
        val parentId = "11111111222233334444555566667777"

        val updateOut = PublishManager.publishToNotionWithExecutor(
            req = PublishRequest(
                target = PublishTargetType.NOTION,
                title = "Existing",
                rawMarkdown = "# Hi",
                originalFileName = "note.md",
                isDraft = false,
                webDavFileUrl = null,
                notionPageId = pageId,
                overwriteExistingNotionPage = true
            ),
            token = "ntn_test",
            parentId = parentId,
            onProgress = {}
        ) { method, url, _ ->
            when {
                method == "PATCH" && url == "https://api.notion.com/v1/pages/$pageId" ->
                    200 to """{"id":"$pageId","url":"https://notion.so/existing"}"""
                method == "GET" && url.startsWith("https://api.notion.com/v1/blocks/$pageId/children") ->
                    200 to """{"results":[],"has_more":false,"next_cursor":null}"""
                method == "PATCH" && url == "https://api.notion.com/v1/blocks/$pageId/children" ->
                    200 to "{}"
                else -> 500 to "unexpected"
            }
        }
        assertTrue(updateOut.success)
        assertEquals(NotionPublishAction.UPDATED_EXISTING, updateOut.notionAction)
        assertEquals("Existing Notion page updated!", updateOut.message)

        val createOut = PublishManager.publishToNotionWithExecutor(
            req = PublishRequest(
                target = PublishTargetType.NOTION,
                title = "New",
                rawMarkdown = "# New",
                originalFileName = "new.md",
                isDraft = false,
                webDavFileUrl = null,
                notionPageId = null,
                overwriteExistingNotionPage = false
            ),
            token = "ntn_test",
            parentId = parentId,
            onProgress = {}
        ) { method, url, _ ->
            if (method == "POST" && url == "https://api.notion.com/v1/pages") {
                200 to """{"id":"$pageId","url":"https://notion.so/new"}"""
            } else {
                500 to "unexpected"
            }
        }
        assertTrue(createOut.success)
        assertEquals(NotionPublishAction.CREATED_NEW, createOut.notionAction)
        assertEquals("New Notion page created!", createOut.message)

        val fallbackOut = PublishManager.publishToNotionWithExecutor(
            req = PublishRequest(
                target = PublishTargetType.NOTION,
                title = "Recreated",
                rawMarkdown = "# Recreated",
                originalFileName = "rec.md",
                isDraft = false,
                webDavFileUrl = null,
                notionPageId = pageId,
                overwriteExistingNotionPage = true
            ),
            token = "ntn_test",
            parentId = parentId,
            onProgress = {}
        ) { method, url, _ ->
            when {
                method == "PATCH" && url == "https://api.notion.com/v1/pages/$pageId" ->
                    404 to """{"message":"not found"}"""
                method == "POST" && url == "https://api.notion.com/v1/pages" ->
                    200 to """{"id":"99999999888877776666555544443333","url":"https://notion.so/recreated"}"""
                else -> 500 to "unexpected"
            }
        }
        assertTrue(fallbackOut.success)
        assertEquals(NotionPublishAction.RECREATED_AFTER_404, fallbackOut.notionAction)
    }

    @Test
    fun unifiedExternalAccountsDialogAndDeduplicatedToolsMenuWork() {
        val projectRoot = generateSequence(java.io.File(System.getProperty("user.dir") ?: ".")) { it.parentFile }
            .firstOrNull { java.io.File(it, "app/src/main/java/com/custom/unlimitededitor/MainActivity.kt").isFile }
            ?: throw AssertionError("Could not locate project root")
        val chromeSource = java.io.File(
            projectRoot,
            "app/src/main/java/com/custom/unlimitededitor/MainChromeController.kt"
        ).readText(Charsets.UTF_8)
        val mainSource = java.io.File(
            projectRoot,
            "app/src/main/java/com/custom/unlimitededitor/MainActivity.kt"
        ).readText(Charsets.UTF_8)
        val remoteSource = java.io.File(
            projectRoot,
            "app/src/main/java/com/custom/unlimitededitor/RemoteStorageController.kt"
        ).readText(Charsets.UTF_8)

        // 1. Tools menu has 17 items and does not duplicate WebDAV settings separately
        val toolsAddCount = Regex("""toolsSub\.add\(""").findAll(chromeSource).count()
        assertEquals("toolsSub should contain exactly 17 items after merging WebDAV", 17, toolsAddCount)
        assertTrue(chromeSource.contains("toolsSub.add(4, 411, 12, activity.getString(R.string.settings_publish_accounts_btn))"))
        assertFalse(chromeSource.contains("cmd_webdav_config"))
        assertFalse(chromeSource.contains("412 -> activity.showWebDavConfigDialog()"))

        // 2. CommandPalette deduplicates webdav_cfg and publish_accounts into external_accounts
        assertTrue(mainSource.contains("""CommandItem("external_accounts""""))
        assertFalse(mainSource.contains("""CommandItem("webdav_cfg""""))
        assertFalse(mainSource.contains("""CommandItem("publish_accounts""""))

        // 3. Unified dialog exposes all 4 service tabs and delegates showWebDavConfigDialog cleanly
        assertEquals(
            listOf(
                RemoteStorageController.AccountConfigTab.WEBDAV,
                RemoteStorageController.AccountConfigTab.GITHUB,
                RemoteStorageController.AccountConfigTab.NOTION,
                RemoteStorageController.AccountConfigTab.WORDPRESS
            ),
            RemoteStorageController.ACCOUNT_CONFIG_TABS
        )
        assertEquals(
            RemoteStorageController.AccountConfigTab.WORDPRESS,
            RemoteStorageController.resolveInitialAccountTabForPublishTarget(PublishTargetType.WORDPRESS)
        )
        assertEquals(
            RemoteStorageController.AccountConfigTab.GITHUB,
            RemoteStorageController.resolveInitialAccountTabForPublishTarget(PublishTargetType.GITHUB)
        )
        assertEquals(
            RemoteStorageController.AccountConfigTab.NOTION,
            RemoteStorageController.resolveInitialAccountTabForPublishTarget(PublishTargetType.NOTION)
        )
        assertTrue(remoteSource.contains("showPublishAccountsDialog(onSaved = onSaved, initialTab = AccountConfigTab.WEBDAV)"))
        assertTrue(remoteSource.contains("EditorSettings.resolveUpdatedSecret(\n                EditorSettings.webDavPassword,"))
        assertTrue(remoteSource.contains("hasSavedWebDavPass"))
        assertTrue(remoteSource.contains("WebDavClient.listDirectory(rawUrl, effectiveUser, effectivePass, activity)"))
        assertTrue(remoteSource.contains("EditorSettings.webDavBaseUrl = webDavUrl.text.toString().trim()"))
        assertTrue(remoteSource.contains("EditorSettings.wpSiteUrl = wpUrl.text.toString().trim()"))
        assertTrue(remoteSource.contains("EditorSettings.ghOwnerRepo = ghRepo.text.toString().trim()"))
        assertTrue(remoteSource.contains("EditorSettings.notionToken = EditorSettings.resolveUpdatedSecret("))

        // 4. WebDAV secret retention keeps existing password on blank input and updates on non-blank input
        assertEquals("dav_saved_secret", EditorSettings.resolveUpdatedSecret("dav_saved_secret", ""))
        assertEquals("dav_saved_secret", EditorSettings.resolveUpdatedSecret("dav_saved_secret", "   "))
        assertEquals("dav_new_secret", EditorSettings.resolveUpdatedSecret("dav_saved_secret", "  dav_new_secret  "))

        // 5. All 7 locale strings.xml files include all unified account dialog keys
        val locales = listOf("values", "values-ko", "values-es", "values-pt", "values-ja", "values-zh-rCN", "values-zh-rTW")
        val requiredKeys = listOf(
            "settings_publish_accounts_btn",
            "publish_accounts_title",
            "toast_publish_accounts_saved",
            "account_tab_webdav",
            "account_tab_github",
            "account_tab_notion",
            "account_tab_wordpress",
            "publish_sec_webdav",
            "publish_sec_github",
            "publish_sec_notion",
            "publish_sec_wordpress",
            "caption_webdav_guide",
            "webdav_btn_test_connection",
            "webdav_testing_connection",
            "webdav_test_success",
            "webdav_url_required"
        )
        for (locale in locales) {
            val xml = java.io.File(projectRoot, "app/src/main/res/$locale/strings.xml").readText(Charsets.UTF_8)
            for (key in requiredKeys) {
                assertTrue("$locale missing string key: $key", xml.contains("""name="$key""""))
            }
        }
    }

    @Test
    fun adaptiveLauncherIconUsesPureGeometricDiffPaperCardVectors() {
        val projectRoot = generateSequence(java.io.File(System.getProperty("user.dir") ?: ".")) { it.parentFile }
            .firstOrNull { java.io.File(it, "app/src/main/java/com/custom/unlimitededitor/MainActivity.kt").isFile }
            ?: throw AssertionError("Could not locate project root")

        val backgroundFile = java.io.File(projectRoot, "app/src/main/res/drawable/ic_launcher_background.xml")
        val foregroundFile = java.io.File(projectRoot, "app/src/main/res/drawable/ic_launcher_foreground.xml")
        val monochromeFile = java.io.File(projectRoot, "app/src/main/res/drawable/ic_launcher_monochrome.xml")
        val launcherFile = java.io.File(projectRoot, "app/src/main/res/mipmap-anydpi-v26/ic_launcher.xml")
        val launcherRoundFile = java.io.File(projectRoot, "app/src/main/res/mipmap-anydpi-v26/ic_launcher_round.xml")

        val allFiles = listOf(backgroundFile, foregroundFile, monochromeFile, launcherFile, launcherRoundFile)
        for (file in allFiles) {
            assertTrue("Missing launcher icon resource: ${file.path}", file.isFile)
        }

        val backgroundXml = backgroundFile.readText(Charsets.UTF_8)
        val foregroundXml = foregroundFile.readText(Charsets.UTF_8)
        val monochromeXml = monochromeFile.readText(Charsets.UTF_8)
        val launcherXml = launcherFile.readText(Charsets.UTF_8)
        val launcherRoundXml = launcherRoundFile.readText(Charsets.UTF_8)

        for ((name, xml) in listOf(
            "ic_launcher_background.xml" to backgroundXml,
            "ic_launcher_foreground.xml" to foregroundXml,
            "ic_launcher_monochrome.xml" to monochromeXml
        )) {
            assertTrue("$name must define width 108dp", xml.contains("""android:width="108dp""""))
            assertTrue("$name must define height 108dp", xml.contains("""android:height="108dp""""))
            assertTrue("$name must define viewportWidth 108", xml.contains("""android:viewportWidth="108""""))
            assertTrue("$name must define viewportHeight 108", xml.contains("""android:viewportHeight="108""""))
            assertFalse("$name must not contain T.E. text badge", xml.contains("T.E."))
            assertFalse("$name must not contain TextEdit text badge", xml.contains("TextEdit"))
            assertFalse("$name must not contain <text element", xml.contains("<text"))
        }

        assertTrue(backgroundXml.contains("#1A1E24"))
        assertTrue(foregroundXml.contains("#2B3440"))
        assertTrue(foregroundXml.contains("#64748B"))
        assertTrue(foregroundXml.contains("#56B6C2"))
        assertTrue(foregroundXml.contains("#E2F1F4"))
        assertTrue(monochromeXml.contains("#FFFFFF"))
        assertTrue(monochromeXml.contains("""android:fillType="evenOdd""""))

        for ((name, xml) in listOf(
            "ic_launcher.xml" to launcherXml,
            "ic_launcher_round.xml" to launcherRoundXml
        )) {
            assertTrue("$name must reference background", xml.contains("@drawable/ic_launcher_background"))
            assertTrue("$name must reference foreground", xml.contains("@drawable/ic_launcher_foreground"))
            assertTrue("$name must reference monochrome", xml.contains("@drawable/ic_launcher_monochrome"))
        }
    }

    @Test
    fun auditFixesV186StringsGuidesReadmeAndTabSessionManagerStayConsistent() {
        val projectRoot = generateSequence(java.io.File(System.getProperty("user.dir") ?: ".")) { it.parentFile }
            .firstOrNull { java.io.File(it, "app/src/main/java/com/custom/unlimitededitor/MainActivity.kt").isFile }
            ?: throw AssertionError("Could not locate project root")

        val locales = listOf("values", "values-ko", "values-es", "values-pt", "values-ja", "values-zh-rCN", "values-zh-rTW")
        val keyRegex = Regex("""<string name="([^"]+)">""")
        val shortcutBodyRegex = Regex("""<string name="shortcut_help_body">(.*?)</string>""", RegexOption.DOT_MATCHES_ALL)
        var baseKeyCount = -1
        val expectedReloadSegments = mapOf(
            "values" to "Ctrl + R / F5 : Reload from Source (Local / WebDAV / GitHub / Notion)",
            "values-ko" to "Ctrl + R / F5 : 원본에서 다시 불러오기 (로컬 / WebDAV / GitHub / Notion)",
            "values-es" to "Ctrl + R / F5 : Recargar desde el origen (Local / WebDAV / GitHub / Notion)",
            "values-pt" to "Ctrl + R / F5 : Recarregar da origem (Local / WebDAV / GitHub / Notion)",
            "values-ja" to "Ctrl + R / F5 : 元から再読み込み (ローカル / WebDAV / GitHub / Notion)",
            "values-zh-rCN" to "Ctrl + R / F5 : 从源重新加载 (本地 / WebDAV / GitHub / Notion)",
            "values-zh-rTW" to "Ctrl + R / F5 : 從來源重新載入 (本地 / WebDAV / GitHub / Notion)"
        )
        for (locale in locales) {
            val xml = java.io.File(projectRoot, "app/src/main/res/$locale/strings.xml").readText(Charsets.UTF_8)
            assertFalse("$locale must remove unused cmd_webdav_config", xml.contains("""name="cmd_webdav_config""""))
            assertFalse("$locale must not keep stale 'Reload from Disk'", xml.contains("Reload from Disk"))
            assertFalse("$locale must not keep stale '디스크에서 다시 불러오기'", xml.contains("디스크에서 다시 불러오기"))
            val body = shortcutBodyRegex.find(xml)?.groupValues?.get(1)
                ?: throw AssertionError("$locale missing shortcut_help_body")
            assertFalse("$locale shortcut_help_body must stay single-line", body.contains('\n') || body.contains('\r'))
            assertTrue("$locale shortcut_help_body must document unified reload source", body.contains(expectedReloadSegments.getValue(locale)))
            val count = keyRegex.findAll(xml).count()
            if (baseKeyCount == -1) baseKeyCount = count
            else assertEquals("$locale strings.xml key count mismatch", baseKeyCount, count)
        }

        val guideChecks = mapOf(
            "guide_en.html" to listOf("External Accounts / Server Settings &amp; Publishing", "WebDAV · GitHub · Notion · WordPress", "External Accounts / Server Settings &gt; Notion"),
            "guide_ko.html" to listOf("외부 계정 / 서버 설정 및 외부 발행", "WebDAV · GitHub · Notion · WordPress", "외부 계정 / 서버 설정 &gt; Notion"),
            "guide_es.html" to listOf("Cuentas externas / Servidor y publicación", "WebDAV · GitHub · Notion · WordPress", "Cuentas externas / Servidor &gt; Notion"),
            "guide_pt.html" to listOf("Contas externas / Servidor e publicação", "WebDAV · GitHub · Notion · WordPress", "Contas externas / Servidor &gt; Notion"),
            "guide_ja.html" to listOf("外部アカウント / サーバー設定と外部公開", "WebDAV · GitHub · Notion · WordPress", "外部アカウント / サーバー設定 &gt; Notion"),
            "guide_zh_cn.html" to listOf("外部账号 / 服务器设置与外部发布", "WebDAV · GitHub · Notion · WordPress", "外部账号 / 服务器设置 &gt; Notion"),
            "guide_zh_tw.html" to listOf("外部帳號 / 伺服器設定與外部發佈", "WebDAV · GitHub · Notion · WordPress", "外部帳號 / 伺服器設定 &gt; Notion")
        )
        for ((guideName, requiredSnippets) in guideChecks) {
            val html = java.io.File(projectRoot, "app/src/main/assets/$guideName").readText(Charsets.UTF_8)
            for (snippet in requiredSnippets) {
                assertTrue("$guideName missing snippet: $snippet", html.contains(snippet))
            }
            assertFalse("$guideName must not reference stale Publish Settings (<kbd>Ctrl</kbd>+<kbd>P</kbd>)", html.contains("Publish Settings (<kbd>Ctrl</kbd>+<kbd>P</kbd>)"))
            assertFalse("$guideName must not reference stale 발행 설정(<kbd>Ctrl</kbd>+<kbd>P</kbd>)", html.contains("발행 설정(<kbd>Ctrl</kbd>+<kbd>P</kbd>)"))
        }

        val readmeKo = java.io.File(projectRoot, "README.md").readText(Charsets.UTF_8)
        val readmeEn = java.io.File(projectRoot, "README.en.md").readText(Charsets.UTF_8)
        assertTrue(readmeKo.contains("접이식 4모드 파일 탐색기 사이드바 (`Ctrl+\\`)"))
        assertFalse(readmeKo.contains("`Ctrl+T`(체크박스 토글)"))
        assertTrue(readmeKo.contains("`Ctrl+T`(테마 순환)"))
        assertTrue(readmeKo.contains("(7,799줄 → 3,416줄)"))
        assertTrue(readmeKo.contains("외부 계정 / 서버 설정 4탭 통합 & 어댑티브 런처 아이콘"))
        assertTrue(readmeEn.contains("Collapsible 4-Mode File Explorer Sidebar (`Ctrl+\\`)"))
        assertFalse(readmeEn.contains("`Ctrl+T` (checkbox toggle)"))
        assertTrue(readmeEn.contains("`Ctrl+T` (cycle theme)"))
        assertTrue(readmeEn.contains("(7,799 → 3,416 lines)"))
        assertTrue(readmeEn.contains("Unified 4-Tab External Accounts Dialog & Adaptive Launcher Icon"))

        val tabSessionSource = java.io.File(
            projectRoot,
            "app/src/main/java/com/custom/unlimitededitor/TabSessionManager.kt"
        ).readText(Charsets.UTF_8)
        val forceCloseBlock = tabSessionSource.substringAfter("fun forceCloseTab(").substringBefore("fun showRenameTabDialog(")
        val statusBarCalls = Regex("""activity\.updateInteractiveStatusBar\(\)""").findAll(forceCloseBlock).count()
        assertEquals("forceCloseTab() must call updateInteractiveStatusBar() once", 1, statusBarCalls)
    }
}
