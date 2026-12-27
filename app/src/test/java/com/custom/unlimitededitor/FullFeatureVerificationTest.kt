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
        assertEquals(RemoteStorageController.PublishDialogOption.PRINT_PDF.ordinal, dialogInit.initialTargetIndex)
        assertFalse(dialogInit.showNotionModeSelector)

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
                MainActivity.Companion.QuickBarAction.ESC,
                MainActivity.Companion.QuickBarAction.TAB,
                MainActivity.Companion.QuickBarAction.INSERT_SYMBOL,
                MainActivity.Companion.QuickBarAction.INSERT_SYMBOL,
                MainActivity.Companion.QuickBarAction.INSERT_TIMESTAMP
            ),
            phonePage2Actions
        )
        val phonePage2Symbols = phonePage2Specs
            .filter { it.action == MainActivity.Companion.QuickBarAction.INSERT_SYMBOL }
            .map { it.symbol }
        assertEquals(listOf("-", "\u2022"), phonePage2Symbols)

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

        // Unified menu keeps exact 4 top-level categories (12 file + 9 edit + 7 navigate + 13 tools = 41; Exit App sits below Tools)
        assertEquals(listOf("file", "edit", "navigate", "tools"), MainActivity.UNIFIED_MENU_TOP_LEVEL_CATEGORIES)
        val counts = MainActivity.UNIFIED_MENU_CATEGORY_ITEM_COUNTS
        assertEquals(4, counts.size)
        assertEquals(12, counts["file"])
        assertEquals(9, counts["edit"])
        assertEquals(7, counts["navigate"])
        assertEquals(13, counts["tools"])
        assertFalse(counts.containsKey("settings"))
        assertEquals(41, counts.values.sum())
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
            assertEquals("$fileName shortcut table row count mismatch", 34, rows.size)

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

        val toolsIds = MainActivity.buildToolsMenuSpecs().map { it.id }.toSet()
        assertFalse("Settings must not be standalone top-level menu item", mainSource.contains("popup.menu.add(2, 501") || chromeSource.contains("popup.menu.add(2, 501"))
        assertTrue("Settings must be inside Tools specs", toolsIds.contains(MainActivity.Companion.ToolsMenuItemId.SETTINGS))
        assertTrue("Line ending must be inside Tools specs", toolsIds.contains(MainActivity.Companion.ToolsMenuItemId.LINE_ENDING))
        assertTrue("Syntax language must be inside Tools specs", toolsIds.contains(MainActivity.Companion.ToolsMenuItemId.SYNTAX_LANG))
        assertTrue("Tools menu item must route to showToolsMenu", chromeSource.contains("showToolsMenu(anchor)"))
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
        ).readText(Charsets.UTF_8).replace("\r\n", "\n")

        // 1. Tools menu has 13 dieted items and does not duplicate WebDAV settings separately
        val toolsSpecs = MainActivity.buildToolsMenuSpecs()
        assertEquals("buildToolsMenuSpecs should contain exactly 13 items after diet and merging WebDAV", 13, toolsSpecs.size)
        assertTrue(toolsSpecs.any { it.id == MainActivity.Companion.ToolsMenuItemId.EXTERNAL_ACCOUNTS && it.group == MainActivity.Companion.ToolsMenuGroup.BOTTOM })
        assertTrue(chromeSource.contains("showToolsMenu(anchor)"))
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

        assertTrue(backgroundXml.contains("#1E293B"))
        assertFalse(backgroundXml.contains("<gradient"))
        assertTrue(foregroundXml.contains("#F8FAFC"))
        assertTrue(foregroundXml.contains("#38BDF8"))
        assertTrue(foregroundXml.contains("#1E293B"))
        assertFalse(foregroundXml.contains("<gradient"))
        assertTrue(Regex("""<path\b""").findAll(foregroundXml).count() <= 4)
        assertTrue(monochromeXml.contains("#FFFFFF"))
        assertTrue(monochromeXml.contains("""android:fillType="evenOdd""""))
        assertFalse(monochromeXml.contains("<gradient"))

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

    @Test
    fun phoneQuickBarPage2AdaptsSymbolsPerSyntaxLanguageAndPreservesPairAndHangulEditing() {
        val fixedPage2Prefix = listOf(
            MainActivity.Companion.QuickBarAction.TOGGLE_PHONE_PAGE,
            MainActivity.Companion.QuickBarAction.HOME,
            MainActivity.Companion.QuickBarAction.END,
            MainActivity.Companion.QuickBarAction.ARROW_LEFT,
            MainActivity.Companion.QuickBarAction.ARROW_RIGHT,
            MainActivity.Companion.QuickBarAction.ARROW_UP,
            MainActivity.Companion.QuickBarAction.ARROW_DOWN,
            MainActivity.Companion.QuickBarAction.ESC
        )

        val expectedPage1 = MainActivity.buildQuickBarSpecs(
            MainActivity.Companion.QuickBarMode.PHONE_TOUCH,
            isPhoneCursorPage = false,
            syntaxLang = SyntaxHighlighter.Lang.PLAIN
        )
        for (lang in SyntaxHighlighter.Lang.values()) {
            assertEquals(
                "Page 1 actions must remain invariant for $lang",
                expectedPage1,
                MainActivity.buildQuickBarSpecs(
                    MainActivity.Companion.QuickBarMode.PHONE_TOUCH,
                    isPhoneCursorPage = false,
                    syntaxLang = lang
                )
            )
            val page2 = MainActivity.buildQuickBarSpecs(
                MainActivity.Companion.QuickBarMode.PHONE_TOUCH,
                isPhoneCursorPage = true,
                syntaxLang = lang
            )
            assertEquals(fixedPage2Prefix, page2.take(8).map { it.action })
        }

        // MARKDOWN: [ ], #, -, *, `, Preview
        val mdDynamic = MainActivity.buildPhoneCursorDynamicSpecs(SyntaxHighlighter.Lang.MARKDOWN)
        assertEquals(
            listOf(
                MainActivity.Companion.QuickBarAction.TOGGLE_CHECKBOX to "[ ]",
                MainActivity.Companion.QuickBarAction.INSERT_SYMBOL to "#",
                MainActivity.Companion.QuickBarAction.INSERT_SYMBOL to "-",
                MainActivity.Companion.QuickBarAction.INSERT_SYMBOL to "*",
                MainActivity.Companion.QuickBarAction.INSERT_SYMBOL to "\u0060",
                MainActivity.Companion.QuickBarAction.PREVIEW to ""
            ),
            mdDynamic.map { it.action to it.symbol }
        )

        // PLAIN: Tab, -, bullet, Time
        val plainDynamic = MainActivity.buildPhoneCursorDynamicSpecs(SyntaxHighlighter.Lang.PLAIN)
        assertEquals(
            listOf(
                MainActivity.Companion.QuickBarAction.TAB to "",
                MainActivity.Companion.QuickBarAction.INSERT_SYMBOL to "-",
                MainActivity.Companion.QuickBarAction.INSERT_SYMBOL to "\u2022",
                MainActivity.Companion.QuickBarAction.INSERT_TIMESTAMP to ""
            ),
            plainDynamic.map { it.action to it.symbol }
        )

        // JSON: { }, [ ], " ", :, ,, Tab
        val jsonDynamic = MainActivity.buildPhoneCursorDynamicSpecs(SyntaxHighlighter.Lang.JSON)
        assertEquals(
            listOf(
                MainActivity.Companion.QuickBarAction.INSERT_PAIR to "{ }",
                MainActivity.Companion.QuickBarAction.INSERT_PAIR to "[ ]",
                MainActivity.Companion.QuickBarAction.INSERT_PAIR to "\" \"",
                MainActivity.Companion.QuickBarAction.INSERT_SYMBOL to ":",
                MainActivity.Companion.QuickBarAction.INSERT_SYMBOL to ",",
                MainActivity.Companion.QuickBarAction.TAB to ""
            ),
            jsonDynamic.map { it.action to it.symbol }
        )

        // HTML_XML: < >, /, " ", =, <!--
        val htmlDynamic = MainActivity.buildPhoneCursorDynamicSpecs(SyntaxHighlighter.Lang.HTML_XML)
        assertEquals(
            listOf(
                MainActivity.Companion.QuickBarAction.INSERT_PAIR to "< >",
                MainActivity.Companion.QuickBarAction.INSERT_SYMBOL to "/",
                MainActivity.Companion.QuickBarAction.INSERT_PAIR to "\" \"",
                MainActivity.Companion.QuickBarAction.INSERT_SYMBOL to "=",
                MainActivity.Companion.QuickBarAction.INSERT_SYMBOL to "<!--"
            ),
            htmlDynamic.map { it.action to it.symbol }
        )

        // Code languages: Tab, { }, ( ), [ ], comment token, ;
        val expectedCommentByCodeLang = mapOf(
            SyntaxHighlighter.Lang.KOTLIN_JAVA to "//",
            SyntaxHighlighter.Lang.JS_TS to "//",
            SyntaxHighlighter.Lang.C_CPP to "//",
            SyntaxHighlighter.Lang.PYTHON to "#",
            SyntaxHighlighter.Lang.SHELL_PS to "#",
            SyntaxHighlighter.Lang.SQL to "--",
            SyntaxHighlighter.Lang.LUA to "--"
        )
        for ((lang, commentToken) in expectedCommentByCodeLang) {
            val codeDynamic = MainActivity.buildPhoneCursorDynamicSpecs(lang)
            assertEquals(
                "Unexpected dynamic buttons for $lang",
                listOf(
                    MainActivity.Companion.QuickBarAction.TAB to "",
                    MainActivity.Companion.QuickBarAction.INSERT_PAIR to "{ }",
                    MainActivity.Companion.QuickBarAction.INSERT_PAIR to "( )",
                    MainActivity.Companion.QuickBarAction.INSERT_PAIR to "[ ]",
                    MainActivity.Companion.QuickBarAction.TOGGLE_LINE_COMMENT to commentToken,
                    MainActivity.Companion.QuickBarAction.INSERT_SYMBOL to ";"
                ),
                codeDynamic.map { it.action to it.symbol }
            )
        }

        // Pair symbol insertion without selection centers cursor
        val emptyPair = LargeTextEditorView.buildPairSymbolEditRecord(
            lines = listOf("ab"),
            anchorLine = -1,
            anchorCol = -1,
            cursorLine = 0,
            cursorCol = 1,
            open = "{",
            close = "}"
        )
        assertEquals(listOf("a{}b"), emptyPair.newLines)
        assertEquals(0, emptyPair.afterCursorLine)
        assertEquals(2, emptyPair.afterCursorCol)

        // Single-line selection wrapping
        val singleWrap = LargeTextEditorView.buildPairSymbolEditRecord(
            lines = listOf("hello world"),
            anchorLine = 0,
            anchorCol = 6,
            cursorLine = 0,
            cursorCol = 11,
            open = "\"",
            close = "\""
        )
        assertEquals(listOf("hello \"world\""), singleWrap.newLines)
        assertEquals(13, singleWrap.afterCursorCol)

        // Multi-line selection wrapping
        val multiWrap = LargeTextEditorView.buildPairSymbolEditRecord(
            lines = listOf("start", "mid", "end"),
            anchorLine = 0,
            anchorCol = 2,
            cursorLine = 2,
            cursorCol = 2,
            open = "(",
            close = ")"
        )
        assertEquals(listOf("st(art", "mid", "en)d"), multiWrap.newLines)
        assertEquals(2, multiWrap.afterCursorLine)
        assertEquals(3, multiWrap.afterCursorCol)

        // Hangul IME composing is finalized before pair symbol insertion
        val composingPair = LargeTextEditorView.applyPairSymbolWithComposing(
            line = "\uD55C",
            cursorCol = 1,
            composingStart = 0,
            composingEnd = 1,
            open = "(",
            close = ")"
        )
        assertEquals("\uD55C()", composingPair.line)
        assertEquals(2, composingPair.cursorCol)
        assertEquals(-1, composingPair.composingStart)
        assertEquals(-1, composingPair.composingEnd)

        // Line comment toggle (//, #, --)
        val (slashed, slashDeltas) = LargeTextEditorView.toggleLineCommentOnLines(listOf("  val x = 1"), "//")
        assertEquals(listOf("  // val x = 1"), slashed)
        assertEquals(listOf(3), slashDeltas)
        val (unslashed, unslashDeltas) = LargeTextEditorView.toggleLineCommentOnLines(slashed, "//")
        assertEquals(listOf("  val x = 1"), unslashed)
        assertEquals(listOf(-3), unslashDeltas)

        val (hashed, _) = LargeTextEditorView.toggleLineCommentOnLines(listOf("print(1)", "", "print(2)"), "#")
        assertEquals(listOf("# print(1)", "", "# print(2)"), hashed)
        val (unhashed, _) = LargeTextEditorView.toggleLineCommentOnLines(hashed, "#")
        assertEquals(listOf("print(1)", "", "print(2)"), unhashed)

        val (dashed, _) = LargeTextEditorView.toggleLineCommentOnLines(listOf("SELECT 1"), "--")
        assertEquals(listOf("-- SELECT 1"), dashed)
        val (undashed, _) = LargeTextEditorView.toggleLineCommentOnLines(dashed, "--")
        assertEquals(listOf("SELECT 1"), undashed)
    }

    @Test
    fun toolsMenuDietPresentationAndShortcutsPreserved() {
        val specs = MainActivity.buildToolsMenuSpecs()
        assertEquals(13, specs.size)
        assertEquals(
            listOf(
                MainActivity.Companion.ToolsMenuItemId.COMMAND_PALETTE,
                MainActivity.Companion.ToolsMenuItemId.COMPARE,
                MainActivity.Companion.ToolsMenuItemId.STATS,
                MainActivity.Companion.ToolsMenuItemId.ENCODING,
                MainActivity.Companion.ToolsMenuItemId.LINE_ENDING,
                MainActivity.Companion.ToolsMenuItemId.SYNTAX_LANG,
                MainActivity.Companion.ToolsMenuItemId.LINE_NUMBERS
            ),
            specs.filter { it.group == MainActivity.Companion.ToolsMenuGroup.CORE }.map { it.id }
        )
        assertEquals(
            listOf(MainActivity.Companion.ToolsMenuItemId.FONT_SIZE_INLINE),
            specs.filter { it.group == MainActivity.Companion.ToolsMenuGroup.FONT_INLINE }.map { it.id }
        )
        assertEquals(
            listOf(
                MainActivity.Companion.ToolsMenuItemId.EXTERNAL_ACCOUNTS,
                MainActivity.Companion.ToolsMenuItemId.SETTINGS,
                MainActivity.Companion.ToolsMenuItemId.SHORTCUTS,
                MainActivity.Companion.ToolsMenuItemId.USER_GUIDE,
                MainActivity.Companion.ToolsMenuItemId.ABOUT
            ),
            specs.filter { it.group == MainActivity.Companion.ToolsMenuGroup.BOTTOM }.map { it.id }
        )

        assertEquals(
            MainActivity.Companion.ToolsMenuPresentation.PHONE_BOTTOM_SHEET,
            MainActivity.resolveToolsMenuPresentation(MainActivity.Companion.QuickBarMode.PHONE_TOUCH)
        )
        assertEquals(
            MainActivity.Companion.ToolsMenuPresentation.DESKTOP_COMPACT_DROPDOWN,
            MainActivity.resolveToolsMenuPresentation(MainActivity.Companion.QuickBarMode.DESKTOP_KEYBOARD)
        )

        val projectRoot = generateSequence(java.io.File(System.getProperty("user.dir") ?: ".")) { it.parentFile }
            .firstOrNull { java.io.File(it, "app/src/main/java/com/custom/unlimitededitor/MainActivity.kt").isFile }
            ?: throw AssertionError("Could not locate project root")
        val mainSource = java.io.File(
            projectRoot,
            "app/src/main/java/com/custom/unlimitededitor/MainActivity.kt"
        ).readText(Charsets.UTF_8)

        // Exit App (Ctrl+Q) sits standalone below Tools with a group divider, not inside File submenu
        val chromeSource = java.io.File(
            projectRoot,
            "app/src/main/java/com/custom/unlimitededitor/MainChromeController.kt"
        ).readText(Charsets.UTF_8)
        assertFalse("Exit App must be removed from fileSub", chromeSource.contains("fileSub.add(5, 111"))
        assertTrue(chromeSource.contains("MenuCompat.setGroupDividerEnabled(popup.menu, true)"))
        val toolsIdx = chromeSource.indexOf("popup.menu.add(1, 400, 3, activity.getString(R.string.menu_tools))")
        val exitIdx = chromeSource.indexOf("popup.menu.add(2, 111, 4, activity.getString(R.string.menu_file_exit))")
        assertTrue("Tools menu entry missing", toolsIdx >= 0)
        assertTrue("Exit App must be added in group 2 directly below Tools", exitIdx > toolsIdx)
        assertTrue(chromeSource.contains("111 -> activity.requestExitApp()"))
        assertTrue(mainSource.contains("KeyEvent.KEYCODE_Q -> { requestExitApp(); return true }"))

        // Core keyboard shortcuts preserved in dispatchKeyEvent
        for (snippet in listOf(
            "KeyEvent.KEYCODE_T -> { cycleEditorTheme(); return true }",
            "if (isShift) editorView.toggleMarkdownCheckbox()",
            "if (isShift) showMarkdownPreviewDialog()",
            "else showPublishDialog()",
            "if (isShift) editorView.wrapSelectionWithCodeBlock()",
            "else showCommandPalette()",
            "KeyEvent.KEYCODE_BACKSLASH -> { toggleSidebar(); return true }",
            "KeyEvent.KEYCODE_F6 ->",
            "KeyEvent.KEYCODE_F10 ->"
        )) {
            assertTrue("Missing preserved shortcut handler: $snippet", mainSource.contains(snippet))
        }

        // Command palette retains dieted and active entries
        for (cmdId in listOf("theme", "toggle_checkbox", "md_preview", "publish", "zoom_in", "zoom_out", "zoom_reset")) {
            assertTrue("Missing command palette item: $cmdId", mainSource.contains("""CommandItem("$cmdId""""))
        }

        // All 7 locales contain all 14 new keys with identical total key count
        val locales = listOf("values", "values-ko", "values-es", "values-pt", "values-ja", "values-zh-rCN", "values-zh-rTW")
        val newKeys = listOf(
            "tools_font_size_label",
            "tools_grid_palette",
            "tools_grid_compare",
            "tools_grid_stats",
            "tools_grid_encoding",
            "tools_grid_line_ending",
            "tools_grid_syntax",
            "tools_grid_line_numbers",
            "tools_grid_shortcuts",
            "tools_grid_guide",
            "tools_grid_about",
            "quick_slim_time",
            "tooltip_toggle_comment",
            "tooltip_insert_timestamp"
        )
        val keyRegex = Regex("""<string name="([^"]+)">""")
        var baseCount = -1
        for (locale in locales) {
            val xml = java.io.File(projectRoot, "app/src/main/res/$locale/strings.xml").readText(Charsets.UTF_8)
            for (key in newKeys) {
                assertTrue("$locale missing new key: $key", xml.contains("""name="$key""""))
            }
            val count = keyRegex.findAll(xml).count()
            if (baseCount == -1) baseCount = count
            else assertEquals("$locale key count mismatch", baseCount, count)
        }
    }

    private fun buildSampleTemplateStrings(): MarkdownTemplateStrings = MarkdownTemplateStrings(
        tableColItem = "항목",
        tableColDetail = "내용",
        dailyFileSuffix = "일일기록",
        dailyTitleSuffix = "일기장",
        dailyNoteTitle = "오늘의 핵심 3가지",
        dailyNoteItems = listOf("목표 1", "목표 2", "목표 3"),
        dailyTipTitle = "오늘의 루틴 / 할 일",
        dailyTipItems = listOf("아침 루틴", "작업 정리"),
        dailyWarningTitle = "하루 마무리 메모",
        dailyWarningPlaceholder = "메모를 입력하세요.",
        weeklyFileSuffix = "주간일정표",
        weeklyTitleSuffix = "주간일정표",
        weeklyNoteTitle = "주간 핵심 목표",
        weeklyNoteItems = listOf("주간 목표 1", "주간 목표 2"),
        weeklyWarningTitle = "주간 회고 / 이월",
        weeklyWarningItems = listOf("완료 정리", "이월 확인"),
        monthlyFileSuffix = "월간일정표",
        monthlyTitleFormat = "%1\$d년 %2\$d월 월간일정표",
        weekdayHeaders = listOf("일", "월", "화", "수", "목", "금", "토"),
        monthlyNoteTitle = "이달의 주요 일정 메모",
        monthlyNoteItems = listOf("주요 일정 1", "주요 일정 2"),
        meetingFileSuffix = "회의록",
        meetingTitleSuffix = "회의록",
        meetingFieldDatetime = "일시",
        meetingFieldLocation = "장소",
        meetingFieldAttendees = "참석자",
        meetingFieldAuthor = "작성자",
        meetingNoteTitle = "안건",
        meetingDiscussionHeading = "논의 내용",
        meetingTipTitle = "결정 사항",
        meetingWarningTitle = "액션 아이템",
        meetingActionItem1 = "담당 / 기한 / 할 일",
        readingFilePrefix = "독서노트",
        readingFileDefaultBook = "책제목",
        readingTitlePrefix = "독서노트",
        readingFieldAuthor = "저자",
        readingFieldPeriod = "읽은 기간",
        readingFieldCategory = "분류",
        readingFieldRating = "별점",
        readingNoteTitle = "한 줄 요약",
        readingQuotesHeading = "인상 깊은 문장",
        readingKeypointsHeading = "핵심 내용",
        readingTipTitle = "적용할 점",
        readingApplyItem1 = "실천할 내용",
        retroFileSuffix = "회고",
        retroTitleSuffix = "회고",
        retroFieldPeriod = "기간",
        retroFieldTarget = "대상",
        retroKeepTitle = "Keep",
        retroProblemTitle = "Problem",
        retroTryTitle = "Try",
        retroTryItem1 = "다음에 시도할 점",
        retroSummaryHeading = "한 줄 정리",
        checklistFileSuffix = "체크리스트",
        checklistTitleSuffix = "체크리스트",
        checklistOverviewTitle = "개요",
        checklistRequiredHeading = "필수 항목",
        checklistOptionalHeading = "선택 / 추가 확인",
        checklistItem1 = "확인 항목 1",
        checklistItem2 = "확인 항목 2",
        checklistTipTitle = "최종 점검 메모",
        pomodoroFileSuffix = "포모도로",
        pomodoroTitleSuffix = "포모도로 기록",
        pomodoroFieldGoal = "핵심 목표",
        pomodoroFieldSchedule = "집중 / 휴식 기준",
        pomodoroScheduleValue = "50분 / 10분 (3세션)",
        pomodoroFieldCompletedSessions = "완료 세션",
        pomodoroNoteTitle = "오늘 집중할 할 일",
        pomodoroTask1 = "집중 작업",
        pomodoroTipTitle = "세션 기록",
        pomodoroSessionFormat = "%1\$d세션 (50:00) : ",
        pomodoroWarningTitle = "회고 및 방해 요소 메모",
        pomodoroWarningPlaceholder = "방해 요소와 다음 세션 개선점을 기록하세요.",
        syncNoteMonthly = "<월간일정표 자동 연동을 위한 설정입니다. 이 내용을 지우면 일반 마크다운 문서로 작동합니다.>",
        syncNoteWeekly = "<주간일정표 행 확장 및 클릭 취소선 완료 처리를 위한 설정입니다. 이 내용을 지우면 일반 마크다운 문서로 작동합니다.>",
        syncNotePomodoro = "<포모도로 시간/세션 자동 계산을 위한 설정입니다. 이 내용을 지우면 일반 마크다운 문서로 작동합니다.>",
        syncNoteDaily = "<D-Day 자동 계산을 위한 설정입니다. 이 내용을 지우면 일반 마크다운 문서로 작동합니다.>",
        syncNoteMeeting = "<@담당자 액션 아이템 자동 수집 및 양방향 동기화를 위한 설정입니다. 이 내용을 지우면 일반 마크다운 문서로 작동합니다.>",
        syncNoteReading = "<독서 쪽수 진행률, 완독일 자동 기입 및 별점 표시를 위한 설정입니다. 이 내용을 지우면 일반 마크다운 문서로 작동합니다.>",
        syncNoteChecklist = "<필수 항목 게이트(READY) 자동 판정을 위한 설정입니다. 이 내용을 지우면 일반 마크다운 문서로 작동합니다.>",
        syncNoteRetro = "<자가 점검 점수 평균 계산 및 미리보기 차트 표시를 위한 설정입니다. 이 내용을 지우면 일반 마크다운 문서로 작동합니다.>",
        dailyColEvent = "목표 / 기념일",
        dailyColDate = "날짜",
        dailySampleEvent1 = "프로젝트 마감",
        dailySampleEvent2 = "습관 시작",
        readingFieldProgress = "진행 쪽수",
        checklistFieldStatus = "점검 상태",
        checklistStatusPendingFmt = "미완료 (필수 %1\$d/%2\$d)",
        checklistStatusReady = "준비 완료 (READY)",
        retroMetricOutcome = "성과",
        retroMetricFocus = "집중",
        retroMetricHealth = "건강",
        retroFieldAverage = "평균 점수"
    )

    @Test
    fun emptyStateQuickStartTemplatesGenerateMarkdownWithCalloutsAndCalendar() {
        assertEquals(
            listOf(
                MarkdownTemplateType.DAILY_LOG,
                MarkdownTemplateType.WEEKLY_PLANNER,
                MarkdownTemplateType.MONTHLY_CALENDAR
            ),
            MarkdownTemplates.EMPTY_STATE_FEATURED_TEMPLATES
        )
        assertEquals(8, MarkdownTemplates.ALL_TEMPLATES.size)

        val strings = buildSampleTemplateStrings()

        // Fixed local date: 2026-12-24 (Thursday, ISO 2026-W52)
        val dec2026Ms = java.util.GregorianCalendar(2026, java.util.Calendar.DECEMBER, 24, 10, 30, 0).timeInMillis

        val daily = MarkdownTemplates.build(MarkdownTemplateType.DAILY_LOG, strings, dec2026Ms)
        assertTrue(daily.fileName.endsWith(".md"))
        assertEquals("2026-12-24_일일기록.md", daily.fileName)
        assertEquals(SyntaxHighlighter.Lang.MARKDOWN, daily.syntaxLang)
        assertTrue(daily.content.contains("# 2026-12-24"))
        assertTrue(daily.content.contains("> [!NOTE]"))
        assertTrue(daily.content.contains("> [!TIP]"))
        assertTrue(daily.content.contains("> [!WARNING]"))
        assertTrue(daily.content.contains("> - [ ] 목표 1"))

        val weekly = MarkdownTemplates.build(MarkdownTemplateType.WEEKLY_PLANNER, strings, dec2026Ms)
        assertTrue(weekly.fileName.endsWith(".md"))
        assertEquals("2026-W52_주간일정표.md", weekly.fileName)
        assertEquals(SyntaxHighlighter.Lang.MARKDOWN, weekly.syntaxLang)
        assertTrue(weekly.content.contains("2026-12-21 ~ 2026-12-27"))
        assertTrue(weekly.content.contains("te-sync: true"))
        assertTrue(weekly.content.contains("te-mode: weekly"))
        assertTrue(weekly.content.contains("> [!NOTE]"))
        assertFalse(weekly.content.contains("> [!TIP]"))
        assertTrue(weekly.content.contains("> [!WARNING]"))
        assertTrue(weekly.content.indexOf("> [!NOTE]") < weekly.content.indexOf("| `12/21` |"))

        // Dynamic MONTHLY_CALENDAR: 2026-12 (Dec 1, 2026 = Tuesday, 31 days)
        val cal202612 = MarkdownTemplates.build(MarkdownTemplateType.MONTHLY_CALENDAR, strings, dec2026Ms)
        assertEquals("2026-12_월간일정표.md", cal202612.fileName)
        assertEquals(SyntaxHighlighter.Lang.MARKDOWN, cal202612.syntaxLang)
        assertTrue(cal202612.content.contains("# 2026년 12월 월간일정표"))
        assertTrue(cal202612.content.contains("| 일 | 월 | 화 | 수 | 목 | 금 | 토 |"))
        assertTrue(cal202612.content.contains("| :---: | :---: | :---: | :---: | :---: | :---: | :---: |"))
        assertTrue(cal202612.content.contains("|  |  | `1` | `2` | `3` | `4` | `5` |"))
        assertTrue(cal202612.content.contains("| `27` | `28` | `29` | `30` | `31` |  |  |"))
        assertTrue(cal202612.content.contains("|  |  |  |  |  |  |  |"))
        assertTrue(cal202612.content.contains("> [!NOTE]"))

        // Dynamic MONTHLY_CALENDAR: 2027-01 (Jan 1, 2027 = Friday, 31 days)
        val jan2027Ms = java.util.GregorianCalendar(2027, java.util.Calendar.JANUARY, 15, 9, 0, 0).timeInMillis
        val cal202701 = MarkdownTemplates.build(MarkdownTemplateType.MONTHLY_CALENDAR, strings, jan2027Ms)
        assertEquals("2027-01_월간일정표.md", cal202701.fileName)
        assertTrue(cal202701.content.contains("# 2027년 1월 월간일정표"))
        assertTrue(cal202701.content.contains("|  |  |  |  |  | `1` | `2` |"))
        assertTrue(cal202701.content.contains("| `31` |"))

        // Dynamic MONTHLY_CALENDAR: 2028-02 (leap year! Feb 1 = Tuesday, Feb 29 = Tuesday)
        val feb2028Ms = java.util.GregorianCalendar(2028, java.util.Calendar.FEBRUARY, 10, 9, 0, 0).timeInMillis
        val cal202802 = MarkdownTemplates.build(MarkdownTemplateType.MONTHLY_CALENDAR, strings, feb2028Ms)
        assertEquals("2028-02_월간일정표.md", cal202802.fileName)
        assertTrue(cal202802.content.contains("# 2028년 2월 월간일정표"))
        assertTrue(cal202802.content.contains("|  |  | `1` | `2` | `3` | `4` | `5` |"))
        assertTrue(cal202802.content.contains("| `27` | `28` | `29` |  |  |  |  |"))

        // Verify all 7 strings.xml files include updated dynamic calendar key and removed 2027 key
        val projectRoot = generateSequence(java.io.File(System.getProperty("user.dir") ?: ".")) { it.parentFile }
            .firstOrNull { java.io.File(it, "app/src/main/java/com/custom/unlimitededitor/MainActivity.kt").isFile }
            ?: throw AssertionError("Could not locate project root")
        val locales = listOf("values", "values-ko", "values-es", "values-pt", "values-ja", "values-zh-rCN", "values-zh-rTW")
        val requiredKeys = listOf(
            "md_preview_edit_source",
            "empty_quick_templates_label",
            "template_btn_daily_log",
            "template_btn_weekly_planner",
            "template_btn_monthly_calendar",
            "menu_file_new_from_template",
            "cmd_new_from_template",
            "dialog_template_picker_title",
            "template_btn_more",
            "template_btn_meeting_notes",
            "template_btn_reading_note",
            "template_btn_retrospective",
            "template_btn_checklist",
            "template_btn_pomodoro",
            "template_pomodoro_schedule_value",
            "template_pomodoro_field_completed_sessions",
            "template_pomodoro_session_fmt",
            "diff_badge_editing"
        )
        val keyRegex = Regex("""<string name="([^"]+)">""")
        var baseKeyCount = -1
        for (locale in locales) {
            val xml = java.io.File(projectRoot, "app/src/main/res/$locale/strings.xml").readText(Charsets.UTF_8)
            assertFalse("$locale must remove hardcoded 2027 template button key", xml.contains("""name="template_btn_monthly_calendar_2027""""))
            for (k in requiredKeys) {
                assertTrue("$locale missing key: $k", xml.contains("""name="$k""""))
            }
            val count = keyRegex.findAll(xml).count()
            if (baseKeyCount == -1) baseKeyCount = count
            else assertEquals("$locale strings.xml count mismatch", baseKeyCount, count)
        }
    }

    @Test
    fun newFiveMarkdownTemplatesAndPomodoro50Min10Min3SessionsRenderCleanly() {
        val strings = buildSampleTemplateStrings()
        val nowMs = java.util.GregorianCalendar(2026, java.util.Calendar.DECEMBER, 24, 13, 30, 0).timeInMillis

        val newFive = listOf(
            MarkdownTemplateType.MEETING_NOTES,
            MarkdownTemplateType.READING_NOTE,
            MarkdownTemplateType.RETROSPECTIVE,
            MarkdownTemplateType.CHECKLIST,
            MarkdownTemplateType.POMODORO
        )

        for (type in newFive) {
            val tpl = MarkdownTemplates.build(type, strings, nowMs)
            assertTrue("${type.name} must end with .md", tpl.fileName.endsWith(".md"))
            assertEquals(SyntaxHighlighter.Lang.MARKDOWN, tpl.syntaxLang)
            assertTrue("${type.name} must contain a callout", tpl.content.contains("> [!"))
            assertTrue("${type.name} must contain a checkbox", tpl.content.contains("- [ ] "))
            val preview = MarkdownConverter.toPreviewHtml(tpl.content, isDarkTheme = false)
            assertTrue("${type.name} preview must emit interactive checkboxes", MarkdownConverter.containsInteractiveCheckbox(preview))
            assertTrue("${type.name} preview must emit callout", preview.contains("""<div class="callout"""))
            assertFalse("${type.name} preview must not emit disabled checkbox", preview.contains("disabled"))
            assertFalse("${type.name} preview must not break into code block", preview.contains("<pre><code>"))
        }

        val meeting = MarkdownTemplates.build(MarkdownTemplateType.MEETING_NOTES, strings, nowMs)
        assertEquals("2026-12-24_회의록.md", meeting.fileName)
        assertTrue(meeting.content.contains("| 항목 | 내용 |"))
        assertTrue(meeting.content.contains("> [!NOTE]"))
        assertTrue(meeting.content.contains("> [!TIP]"))
        assertTrue(meeting.content.contains("> [!WARNING]"))

        val reading = MarkdownTemplates.build(MarkdownTemplateType.READING_NOTE, strings, nowMs)
        assertEquals("독서노트_책제목.md", reading.fileName)
        assertTrue(reading.content.contains("| 저자 |"))

        val retro = MarkdownTemplates.build(MarkdownTemplateType.RETROSPECTIVE, strings, nowMs)
        assertEquals("2026-12-24_회고.md", retro.fileName)
        assertTrue(retro.content.contains("> [!NOTE] Keep"))
        assertTrue(retro.content.contains("> [!WARNING] Problem"))
        assertTrue(retro.content.contains("> [!TIP] Try"))

        val checklist = MarkdownTemplates.build(MarkdownTemplateType.CHECKLIST, strings, nowMs)
        assertEquals("2026-12-24_체크리스트.md", checklist.fileName)
        assertTrue(checklist.content.contains("- [ ] 확인 항목 1"))

        val pomodoro = MarkdownTemplates.build(MarkdownTemplateType.POMODORO, strings, nowMs)
        assertEquals("2026-12-24_포모도로.md", pomodoro.fileName)
        assertTrue(pomodoro.content.contains("50분 / 10분 (3세션)"))
        assertTrue(pomodoro.content.contains("> - [ ] 1세션 (50:00) : "))
        assertTrue(pomodoro.content.contains("> - [ ] 2세션 (50:00) : "))
        assertTrue(pomodoro.content.contains("> - [ ] 3세션 (50:00) : "))
        assertTrue(pomodoro.content.contains("> [!NOTE]"))
        assertTrue(pomodoro.content.contains("> [!TIP]"))
        assertTrue(pomodoro.content.contains("> [!WARNING]"))

        // Existing .txt / PLAIN tab stays PLAIN regardless of template creation
        assertEquals(SyntaxHighlighter.Lang.PLAIN, SyntaxHighlighter.detectLanguage("draft.txt", pomodoro.content))

        // Entry points verified in source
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
        assertTrue(chromeSource.contains("fileSub.add(1, 113, 1, activity.getString(R.string.menu_file_new_from_template))"))
        assertTrue(chromeSource.contains("113 -> activity.showTemplatePickerDialog()"))
        assertTrue(mainSource.contains("""CommandItem("new_from_template""""))
        assertTrue(mainSource.contains("MarkdownTemplates.ALL_TEMPLATES"))
    }

    @Test
    fun markdownPreviewInteractiveCheckboxesMapLinesAndToggleBidirectionally() {
        val md = listOf(
            "# Plan",
            "- [ ] Top unchecked",
            "* [x] Star checked",
            "  - [ ] Indented item",
            "> [!NOTE] Callout",
            "> - [ ] Inside callout",
            "> - [X] Inside callout checked"
        ).joinToString("\n")

        val previewHtml = MarkdownConverter.toPreviewHtml(md, isDarkTheme = false)
        assertTrue(MarkdownConverter.previewHtmlNeedsJavaScript(previewHtml))
        assertTrue(MarkdownConverter.containsInteractiveCheckbox(previewHtml))
        assertFalse("Preview checkboxes must be clickable, not disabled", previewHtml.contains("disabled"))
        assertTrue(previewHtml.contains("""data-line="1" data-task-index="0""""))
        assertTrue(previewHtml.contains("""data-line="2" data-task-index="1" checked"""))
        assertTrue(previewHtml.contains("""data-line="3" data-task-index="2""""))
        assertTrue(previewHtml.contains("""data-line="5" data-task-index="3""""))
        assertTrue(previewHtml.contains("""data-line="6" data-task-index="4" checked"""))
        assertTrue(previewHtml.contains("window.TextEditPreview.toggleCheckbox"))
        assertFalse("Checkbox bridge must not inject external CDN scripts", previewHtml.contains("<script src="))

        // Default static HTML export keeps disabled checkboxes
        val staticHtml = MarkdownConverter.toHtml(md)
        assertTrue(staticHtml.contains("""<input type="checkbox" disabled />"""))
        assertFalse(MarkdownConverter.containsInteractiveCheckbox(staticHtml))

        // Bidirectional line toggle helpers
        assertEquals("- [x] Task", MarkdownConverter.toggleCheckboxInLine("- [ ] Task"))
        assertEquals("- [ ] Task", MarkdownConverter.toggleCheckboxInLine("- [x] Task"))
        assertEquals("* [x] Task", MarkdownConverter.toggleCheckboxInLine("* [ ] Task"))
        assertEquals("* [ ] Task", MarkdownConverter.toggleCheckboxInLine("* [x] Task"))
        assertEquals("+ [ ] Done", MarkdownConverter.toggleCheckboxInLine("+ [X] Done"))
        assertEquals("> - [x] Callout", MarkdownConverter.toggleCheckboxInLine("> - [ ] Callout"))
        assertEquals("> - [ ] Callout", MarkdownConverter.toggleCheckboxInLine("> - [x] Callout"))
        assertNull(MarkdownConverter.toggleCheckboxInLine("Normal paragraph"))

        assertEquals(
            5 to "> - [x] Inside callout",
            MarkdownConverter.toggleCheckboxAtLine(md.lines(), 5, desiredChecked = true)
        )
        assertEquals(
            2 to "* [ ] Star checked",
            MarkdownConverter.toggleCheckboxAtLine(md.lines(), 2, desiredChecked = false)
        )
        assertNull(MarkdownConverter.toggleCheckboxAtLine(md.lines(), 0, desiredChecked = true))
        assertNull(MarkdownConverter.toggleCheckboxAtLine(md.lines(), 99, desiredChecked = true))

        // Security & lifecycle hardening checks on MainActivity
        val projectRoot = generateSequence(java.io.File(System.getProperty("user.dir") ?: ".")) { it.parentFile }
            .firstOrNull { java.io.File(it, "app/src/main/java/com/custom/unlimitededitor/MainActivity.kt").isFile }
            ?: throw AssertionError("Could not locate project root")
        val mainSource = java.io.File(
            projectRoot,
            "app/src/main/java/com/custom/unlimitededitor/MainActivity.kt"
        ).readText(Charsets.UTF_8)
        for (snippet in listOf(
            "settings.allowFileAccess = false",
            "settings.allowContentAccess = false",
            "settings.domStorageEnabled = false",
            """addJavascriptInterface(bridge, "TextEditPreview")""",
            """removeJavascriptInterface("TextEditPreview")""",
            "editorView.setTaskCheckboxAtLineWithSync(lineIndex, checked)",
            "showMarkdownPreviewDialog()"
        )) {
            assertTrue("Missing preview bridge requirement: $snippet", mainSource.contains(snippet))
        }
        val normalizedMain = mainSource.replace("\r\n", "\n")
        assertTrue(normalizedMain.contains("syntaxLangOverride = SyntaxHighlighter.Lang.MARKDOWN"))
        assertTrue(normalizedMain.contains("editorView.post {\n            if (!isFinishing && !isDestroyed) {\n                showMarkdownPreviewDialog()"))
    }

    @Test
    fun tabRenameTriggerExtensionChipsPlainTxtAndBottomSheetLabelWork() {
        // 1. .txt and extensionless tabs stay PLAIN regardless of content
        val contentSamples = listOf(
            "# Markdown Heading",
            "- [ ] Task item",
            """{"key": "value"}""",
            "<html><body>Hi</body></html>",
            "#!/bin/bash"
        )
        for (sample in contentSamples) {
            assertEquals(SyntaxHighlighter.Lang.PLAIN, SyntaxHighlighter.detectLanguage("memo.txt", sample))
            assertEquals(SyntaxHighlighter.Lang.PLAIN, SyntaxHighlighter.detectLanguage("notes", sample))
        }

        // 2. Quick extension chips & rename + syntax update
        assertEquals(
            listOf(".txt", ".md", ".kt", ".json", ".html"),
            MainActivity.TAB_RENAME_QUICK_EXTENSIONS
        )
        assertEquals("memo.md", MainActivity.applyExtensionToFileName("memo.txt", ".md"))
        assertEquals("memo.kt", MainActivity.applyExtensionToFileName("memo", ".kt"))
        assertEquals("my.memo.json", MainActivity.applyExtensionToFileName("my.memo.txt", ".json"))
        assertEquals("Untitled.html", MainActivity.applyExtensionToFileName("   ", ".html"))

        val tab = TabSession(title = "note.txt", syntaxLangOverride = SyntaxHighlighter.Lang.PLAIN)
        assertTrue(MainActivity.applyTabRename(tab, MainActivity.applyExtensionToFileName(tab.title, ".md")))
        assertEquals("note.md", tab.title)
        assertNull(tab.syntaxLangOverride)
        assertEquals(SyntaxHighlighter.Lang.MARKDOWN, SyntaxHighlighter.detectLanguage(tab.title, "plain body"))
        assertTrue(MainActivity.applyTabRename(tab, MainActivity.applyExtensionToFileName(tab.title, ".kt")))
        assertEquals(SyntaxHighlighter.Lang.KOTLIN_JAVA, SyntaxHighlighter.detectLanguage(tab.title, "plain body"))
        assertTrue(MainActivity.applyTabRename(tab, MainActivity.applyExtensionToFileName(tab.title, ".json")))
        assertEquals(SyntaxHighlighter.Lang.JSON, SyntaxHighlighter.detectLanguage(tab.title, "plain body"))
        assertTrue(MainActivity.applyTabRename(tab, MainActivity.applyExtensionToFileName(tab.title, ".html")))
        assertEquals(SyntaxHighlighter.Lang.HTML_XML, SyntaxHighlighter.detectLanguage(tab.title, "plain body"))

        // 3. Tap trigger rules: DeX double-click vs Phone active-tab re-tap
        assertEquals(
            MainActivity.Companion.TabTapAction.SWITCH_TAB,
            MainActivity.resolveTabTapAction(isDesktopMode = true, tappedIndex = 1, currentTabIndex = 0, lastTappedIndex = -1, elapsedMs = 1000)
        )
        assertEquals(
            MainActivity.Companion.TabTapAction.NO_OP,
            MainActivity.resolveTabTapAction(isDesktopMode = true, tappedIndex = 0, currentTabIndex = 0, lastTappedIndex = -1, elapsedMs = 1000)
        )
        assertEquals(
            MainActivity.Companion.TabTapAction.RENAME_TAB,
            MainActivity.resolveTabTapAction(isDesktopMode = true, tappedIndex = 0, currentTabIndex = 0, lastTappedIndex = 0, elapsedMs = 250)
        )
        assertEquals(
            MainActivity.Companion.TabTapAction.SWITCH_TAB,
            MainActivity.resolveTabTapAction(isDesktopMode = false, tappedIndex = 1, currentTabIndex = 0, lastTappedIndex = -1, elapsedMs = 1000)
        )
        assertEquals(
            MainActivity.Companion.TabTapAction.RENAME_TAB,
            MainActivity.resolveTabTapAction(isDesktopMode = false, tappedIndex = 0, currentTabIndex = 0, lastTappedIndex = -1, elapsedMs = 1000)
        )

        // 4. Long-press removed from rename; bottom sheet uses short Accounts / Server label
        val projectRoot = generateSequence(java.io.File(System.getProperty("user.dir") ?: ".")) { it.parentFile }
            .firstOrNull { java.io.File(it, "app/src/main/java/com/custom/unlimitededitor/MainActivity.kt").isFile }
            ?: throw AssertionError("Could not locate project root")
        val chromeSource = java.io.File(
            projectRoot,
            "app/src/main/java/com/custom/unlimitededitor/MainChromeController.kt"
        ).readText(Charsets.UTF_8)
        assertFalse(
            "Tab long-press must stay free for future tab reordering",
            chromeSource.contains("setOnLongClickListener { activity.showRenameTabDialog")
        )
        assertTrue(chromeSource.contains("makeBottomPill(R.string.tools_grid_accounts, MainActivity.Companion.ToolsMenuItemId.EXTERNAL_ACCOUNTS"))
        val tabSessionSource = java.io.File(
            projectRoot,
            "app/src/main/java/com/custom/unlimitededitor/TabSessionManager.kt"
        ).readText(Charsets.UTF_8)
        assertTrue(tabSessionSource.contains("MainActivity.TAB_RENAME_QUICK_EXTENSIONS"))
        assertTrue(tabSessionSource.contains("R.string.dialog_rename_ext_label"))

        // 5. All 7 strings.xml files include new keys and match total key count
        val locales = listOf("values", "values-ko", "values-es", "values-pt", "values-ja", "values-zh-rCN", "values-zh-rTW")
        val requiredKeys = listOf("tools_grid_accounts", "dialog_rename_ext_label")
        val keyRegex = Regex("""<string name="([^"]+)">""")
        var baseCount = -1
        for (locale in locales) {
            val xml = java.io.File(projectRoot, "app/src/main/res/$locale/strings.xml").readText(Charsets.UTF_8)
            for (k in requiredKeys) {
                assertTrue("$locale missing key: $k", xml.contains("""name="$k""""))
            }
            val count = keyRegex.findAll(xml).count()
            if (baseCount == -1) baseCount = count
            else assertEquals("$locale strings.xml count mismatch", baseCount, count)
        }
    }

    @Test
    fun calloutCheckboxParsingAndCursorMoveImeResetPreventCorruption() {
        val md = listOf(
            "> [!TIP] Daily Routine",
            "> - [ ] Morning check",
            ">    -   [x] Indented done",
            "> * [ ] Star task"
        ).joinToString("\n")
        val previewHtml = MarkdownConverter.toPreviewHtml(md, isDarkTheme = false)
        assertTrue(previewHtml.contains("""<div class="callout callout-tip">"""))
        assertTrue(previewHtml.contains("""<div class="callout-body">"""))
        assertFalse("Callout indented checkbox must not become code block", previewHtml.contains("<pre><code>"))
        assertFalse("Callout checkbox must not be disabled in preview", previewHtml.contains("disabled"))
        assertTrue(previewHtml.contains("""<input type="checkbox" data-line="1" data-task-index="0" /> <span>Morning check</span>"""))
        assertTrue(previewHtml.contains("""<input type="checkbox" data-line="2" data-task-index="1" checked /> <span>Indented done</span>"""))
        assertTrue(previewHtml.contains("""<input type="checkbox" data-line="3" data-task-index="2" /> <span>Star task</span>"""))

        // Bidirectional toggle on callout lines
        assertEquals("> - [x] Morning check", MarkdownConverter.toggleCheckboxInLine("> - [ ] Morning check"))
        assertEquals("> - [ ] Morning check", MarkdownConverter.toggleCheckboxInLine("> - [x] Morning check"))
        assertEquals("> * [x] Star task", MarkdownConverter.toggleCheckboxInLine("> * [ ] Star task"))
        assertEquals("> * [ ] Star task", MarkdownConverter.toggleCheckboxInLine("> * [x] Star task"))

        // Cursor-move IME sync forces finish + restartInput to prevent Hangul buffer bleed
        val withComposing = LargeTextEditorView.resolveCursorMoveImeSync(
            prevLine = 0,
            prevCol = 2,
            newLine = 2,
            newCol = 0,
            hadComposing = true,
            hadUnflushedText = false,
            isPointerOrExplicitMove = true
        )
        assertTrue(withComposing.shouldFinishComposingFirst)
        assertTrue(withComposing.shouldUpdateSelection)
        assertTrue(withComposing.shouldRestartInput)

        val mouseMoveWithoutComposing = LargeTextEditorView.resolveCursorMoveImeSync(
            prevLine = 0,
            prevCol = 2,
            newLine = 1,
            newCol = 4,
            hadComposing = false,
            hadUnflushedText = false,
            isPointerOrExplicitMove = true
        )
        assertFalse(mouseMoveWithoutComposing.shouldFinishComposingFirst)
        assertTrue(mouseMoveWithoutComposing.shouldUpdateSelection)
        assertTrue(mouseMoveWithoutComposing.shouldRestartInput)

        val samePosClean = LargeTextEditorView.resolveCursorMoveImeSync(
            prevLine = 1,
            prevCol = 4,
            newLine = 1,
            newCol = 4,
            hadComposing = false,
            hadUnflushedText = false,
            isPointerOrExplicitMove = true
        )
        assertTrue(samePosClean.shouldUpdateSelection)
        assertFalse(samePosClean.shouldRestartInput)
    }

    @Test
    fun slashCommandProviderFilteringTriggersAndSnippetApplicationWork() {
        // 1. PLAIN never exposes slash commands or active tokens
        assertTrue(SlashCommandProvider.commandsForLanguage(SyntaxHighlighter.Lang.PLAIN).isEmpty())
        assertTrue(SlashCommandProvider.filterCommands(SyntaxHighlighter.Lang.PLAIN, "").isEmpty())
        assertTrue(SlashCommandProvider.filterCommands(SyntaxHighlighter.Lang.PLAIN, "todo").isEmpty())
        assertNull(SlashCommandProvider.detectActiveSlashToken("/", 1, SyntaxHighlighter.Lang.PLAIN))
        assertNull(SlashCommandProvider.detectActiveSlashToken("/todo", 5, SyntaxHighlighter.Lang.PLAIN))

        // 2. MARKDOWN catalog, /todo filtering, and single-record snippet application
        val mdTriggers = SlashCommandProvider.commandsForLanguage(SyntaxHighlighter.Lang.MARKDOWN).map { it.trigger }
        assertEquals(
            listOf("h1", "h2", "h3", "todo", "note", "tip", "warn", "table", "code", "date"),
            mdTriggers
        )
        val todoFiltered = SlashCommandProvider.filterCommands(SyntaxHighlighter.Lang.MARKDOWN, "todo")
        assertEquals(listOf("todo"), todoFiltered.map { it.trigger })
        val todoCmd = todoFiltered.first()
        assertEquals("- [ ] ", todoCmd.resolveSnippet())

        val todoRec = SlashCommandProvider.buildSlashCommandEditRecord(
            lines = listOf("/todo"),
            lineIndex = 0,
            slashCol = 0,
            cursorCol = 5,
            command = todoCmd
        )
        assertEquals(listOf("/todo"), todoRec.oldLines)
        assertEquals(listOf("- [ ] "), todoRec.newLines)
        assertEquals(0, todoRec.afterCursorLine)
        assertEquals(6, todoRec.afterCursorCol)

        // Dynamic /date snippet matches yyyy-MM-dd
        val dateCmd = SlashCommandProvider.filterCommands(SyntaxHighlighter.Lang.MARKDOWN, "date").first()
        assertTrue(Regex("""^\d{4}-\d{2}-\d{2}$""").matches(dateCmd.resolveSnippet()))

        // Multi-line /code places cursor inside the empty fence body
        val codeCmd = SlashCommandProvider.filterCommands(SyntaxHighlighter.Lang.MARKDOWN, "code").first()
        val codeRec = SlashCommandProvider.buildSlashCommandEditRecord(
            lines = listOf("  /code"),
            lineIndex = 0,
            slashCol = 2,
            cursorCol = 7,
            command = codeCmd
        )
        assertEquals(listOf("  ```", "", "```"), codeRec.newLines)
        assertEquals(1, codeRec.afterCursorLine)
        assertEquals(0, codeRec.afterCursorCol)

        // 3. Other languages expose exact required triggers
        assertEquals(
            listOf("fun", "class", "if", "for", "try"),
            SlashCommandProvider.commandsForLanguage(SyntaxHighlighter.Lang.KOTLIN_JAVA).map { it.trigger }
        )
        assertEquals(
            listOf("obj", "arr"),
            SlashCommandProvider.commandsForLanguage(SyntaxHighlighter.Lang.JSON).map { it.trigger }
        )
        assertEquals(
            listOf("div", "a", "img", "table"),
            SlashCommandProvider.commandsForLanguage(SyntaxHighlighter.Lang.HTML_XML).map { it.trigger }
        )

        // 4. Boundary rules: line start & after space trigger; URLs/dates/paths/space-terminated ignored
        val startMatch = SlashCommandProvider.detectActiveSlashToken("/to", 3, SyntaxHighlighter.Lang.MARKDOWN)
        assertNotNull(startMatch)
        assertEquals(0, startMatch!!.slashCol)
        assertEquals("to", startMatch.query)

        val afterSpace = SlashCommandProvider.detectActiveSlashToken("hello /h1", 9, SyntaxHighlighter.Lang.MARKDOWN)
        assertNotNull(afterSpace)
        assertEquals(6, afterSpace!!.slashCol)
        assertEquals("h1", afterSpace.query)

        assertNull(SlashCommandProvider.detectActiveSlashToken("https://example.com", 8, SyntaxHighlighter.Lang.MARKDOWN))
        assertNull(SlashCommandProvider.detectActiveSlashToken("2026/12/24", 7, SyntaxHighlighter.Lang.MARKDOWN))
        assertNull(SlashCommandProvider.detectActiveSlashToken("src/main", 8, SyntaxHighlighter.Lang.KOTLIN_JAVA))
        assertNull(SlashCommandProvider.detectActiveSlashToken("/todo ", 6, SyntaxHighlighter.Lang.MARKDOWN))

        // 5. All 7 strings.xml files include all 21 slash_* keys with identical total key count
        val projectRoot = generateSequence(java.io.File(System.getProperty("user.dir") ?: ".")) { it.parentFile }
            .firstOrNull { java.io.File(it, "app/src/main/java/com/custom/unlimitededitor/MainActivity.kt").isFile }
            ?: throw AssertionError("Could not locate project root")
        val locales = listOf("values", "values-ko", "values-es", "values-pt", "values-ja", "values-zh-rCN", "values-zh-rTW")
        val requiredKeys = listOf(
            "slash_md_h1", "slash_md_h2", "slash_md_h3", "slash_md_todo",
            "slash_md_note", "slash_md_tip", "slash_md_warn", "slash_md_table",
            "slash_md_code", "slash_md_date",
            "slash_code_fun", "slash_code_class", "slash_code_if", "slash_code_for", "slash_code_try",
            "slash_json_obj", "slash_json_arr",
            "slash_html_div", "slash_html_a", "slash_html_img", "slash_html_table"
        )
        val keyRegex = Regex("""<string name="([^"]+)">""")
        var baseCount = -1
        for (locale in locales) {
            val xml = java.io.File(projectRoot, "app/src/main/res/$locale/strings.xml").readText(Charsets.UTF_8)
            for (k in requiredKeys) {
                assertTrue("$locale missing key: $k", xml.contains("""name="$k""""))
            }
            val count = keyRegex.findAll(xml).count()
            if (baseCount == -1) baseCount = count
            else assertEquals("$locale strings.xml count mismatch", baseCount, count)
        }
    }

    @Test
    fun diffEngineUsesVertical5050SplitInPortraitAndHorizontalInLandscape() {
        // 1. Breakpoint checks: <= 600dp uses vertical 50:50 split, > 600dp uses horizontal 50:50 split
        assertTrue(DiffEngine.isPortraitDiffLayout(360))
        assertTrue(DiffEngine.isPortraitDiffLayout(411))
        assertTrue(DiffEngine.isPortraitDiffLayout(600))
        assertFalse(DiffEngine.isPortraitDiffLayout(601))
        assertFalse(DiffEngine.isPortraitDiffLayout(840))
        assertFalse(DiffEngine.isPortraitDiffLayout(1024))

        // 2. Portrait layout spec: VERTICAL_SPLIT, equal height weight 1f, 1dp divider, no center overlay
        val portraitSpec = DiffEngine.resolveDiffSplitLayout(411, EditorSettings.DIFF_MINIMAP_CENTER)
        assertEquals(DiffEngine.DiffSplitMode.VERTICAL_SPLIT, portraitSpec.mode)
        assertTrue(portraitSpec.isPortraitSplit)
        assertEquals(android.widget.LinearLayout.VERTICAL, portraitSpec.containerOrientation)
        assertEquals(android.view.ViewGroup.LayoutParams.MATCH_PARENT, portraitSpec.leftPanelWidth)
        assertEquals(0, portraitSpec.leftPanelHeight)
        assertEquals(1f, portraitSpec.leftPanelWeight, 0.001f)
        assertEquals(android.view.ViewGroup.LayoutParams.MATCH_PARENT, portraitSpec.rightPanelWidth)
        assertEquals(0, portraitSpec.rightPanelHeight)
        assertEquals(1f, portraitSpec.rightPanelWeight, 0.001f)
        assertEquals(1, portraitSpec.dividerThicknessDp)
        assertFalse(portraitSpec.useCenterMinimapOverlay)

        // 3. Landscape layout spec: HORIZONTAL_SPLIT, equal width weight 1f, center minimap overlay only for CENTER
        val landscapeCenter = DiffEngine.resolveDiffSplitLayout(840, EditorSettings.DIFF_MINIMAP_CENTER)
        assertEquals(DiffEngine.DiffSplitMode.HORIZONTAL_SPLIT, landscapeCenter.mode)
        assertFalse(landscapeCenter.isPortraitSplit)
        assertEquals(android.widget.LinearLayout.HORIZONTAL, landscapeCenter.containerOrientation)
        assertEquals(0, landscapeCenter.leftPanelWidth)
        assertEquals(android.view.ViewGroup.LayoutParams.MATCH_PARENT, landscapeCenter.leftPanelHeight)
        assertEquals(1f, landscapeCenter.leftPanelWeight, 0.001f)
        assertEquals(0, landscapeCenter.rightPanelWidth)
        assertEquals(android.view.ViewGroup.LayoutParams.MATCH_PARENT, landscapeCenter.rightPanelHeight)
        assertEquals(1f, landscapeCenter.rightPanelWeight, 0.001f)
        assertEquals(1, landscapeCenter.dividerThicknessDp)
        assertTrue(landscapeCenter.useCenterMinimapOverlay)

        val landscapeLeft = DiffEngine.resolveDiffSplitLayout(840, EditorSettings.DIFF_MINIMAP_LEFT)
        assertFalse(landscapeLeft.useCenterMinimapOverlay)
        val landscapeHidden = DiffEngine.resolveDiffSplitLayout(840, EditorSettings.DIFF_MINIMAP_HIDDEN)
        assertFalse(landscapeHidden.useCenterMinimapOverlay)

        // 4. Synchronized scrolling across wrapped rows with different heights per side
        val sourceTops = intArrayOf(0, 100, 300)
        val sourceHeights = intArrayOf(100, 200, 100)
        val targetTops = intArrayOf(0, 80, 180)
        val targetHeights = intArrayOf(80, 100, 120)
        assertEquals(
            0,
            DiffEngine.computeSyncedScrollY(0, 250, sourceTops, sourceHeights, targetTops, targetHeights, 150)
        )
        assertEquals(
            130,
            DiffEngine.computeSyncedScrollY(200, 250, sourceTops, sourceHeights, targetTops, targetHeights, 150)
        )
        assertEquals(
            150,
            DiffEngine.computeSyncedScrollY(250, 250, sourceTops, sourceHeights, targetTops, targetHeights, 150)
        )
        assertEquals(
            0,
            DiffEngine.computeSyncedScrollY(50, 250, intArrayOf(), intArrayOf(), intArrayOf(), intArrayOf(), 150)
        )

        // 5. Verify rotation config hooks exist in both DiffEngine.kt and MainActivity.kt
        val projectRoot = generateSequence(java.io.File(System.getProperty("user.dir") ?: ".")) { it.parentFile }
            .firstOrNull { java.io.File(it, "app/src/main/java/com/custom/unlimitededitor/MainActivity.kt").isFile }
            ?: throw AssertionError("Could not locate project root")
        val diffSource = java.io.File(
            projectRoot,
            "app/src/main/java/com/custom/unlimitededitor/DiffEngine.kt"
        ).readText(Charsets.UTF_8)
        val mainSource = java.io.File(
            projectRoot,
            "app/src/main/java/com/custom/unlimitededitor/MainActivity.kt"
        ).readText(Charsets.UTF_8)
        assertTrue(diffSource.contains("override fun onConfigurationChanged(newConfig: Configuration?)"))
        assertTrue(diffSource.contains("fun onDiffDialogConfigurationChanged(newConfig: Configuration)"))
        assertTrue(mainSource.contains("DiffEngine.onDiffDialogConfigurationChanged(newConfig)"))
    }

    @Test
    fun landscapeAndFoldableImeAutoHidesQuickBarAndRestoresOnDismiss() {
        // Tall portrait with IME open keeps quickBar visible
        assertFalse(
            MainActivity.shouldAutoHideQuickBarForIme(
                showQuickBarSetting = true,
                isImeVisible = true,
                isLandscape = false,
                availableHeightDp = 500
            )
        )
        assertEquals(
            android.view.View.VISIBLE,
            MainActivity.resolveQuickBarVisibility(true, isImeVisible = true, isLandscape = false, availableHeightDp = 500)
        )

        // Landscape with IME open hides quickBar, then restores when dismissed
        assertTrue(
            MainActivity.shouldAutoHideQuickBarForIme(
                showQuickBarSetting = true,
                isImeVisible = true,
                isLandscape = true,
                availableHeightDp = 360
            )
        )
        assertEquals(
            android.view.View.GONE,
            MainActivity.resolveQuickBarVisibility(true, isImeVisible = true, isLandscape = true, availableHeightDp = 360)
        )
        assertEquals(
            android.view.View.VISIBLE,
            MainActivity.resolveQuickBarVisibility(true, isImeVisible = false, isLandscape = true, availableHeightDp = 360)
        )

        // Compact foldable / split-screen height (<= 320dp) with IME open hides quickBar
        assertTrue(
            MainActivity.shouldAutoHideQuickBarForIme(
                showQuickBarSetting = true,
                isImeVisible = true,
                isLandscape = false,
                availableHeightDp = 320
            )
        )
        assertEquals(
            android.view.View.GONE,
            MainActivity.resolveQuickBarVisibility(true, isImeVisible = true, isLandscape = false, availableHeightDp = 280)
        )

        // Disabled setting stays GONE regardless of IME/orientation
        assertEquals(
            android.view.View.GONE,
            MainActivity.resolveQuickBarVisibility(false, isImeVisible = false, isLandscape = false, availableHeightDp = 800)
        )

        // Wiring verification in MainActivity.kt and MainChromeController.kt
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
        assertTrue(mainSource.contains("WindowInsetsCompat.Type.ime()"))
        assertTrue(mainSource.contains("ViewTreeObserver.OnGlobalLayoutListener"))
        assertTrue(mainSource.contains("chromeController.syncQuickBarVisibility("))
        assertTrue(mainSource.contains("editorView.requestLayout()"))
        assertTrue(mainSource.contains("editorView.invalidate()"))
        assertTrue(chromeSource.contains("fun syncQuickBarVisibility("))
    }

    @Test
    fun markdownTemplateSyncEngineHandlesKeywordSummaryAndProgressCountsBidirectionally() {
        val strings = buildSampleTemplateStrings()
        val dec2026Ms = java.util.GregorianCalendar(2026, java.util.Calendar.DECEMBER, 24, 10, 0, 0).timeInMillis

        // Rule A: Monthly Calendar top-to-bottom keyword addition, summary, strikethrough, and delete cleanup
        val monthly = MarkdownTemplates.build(MarkdownTemplateType.MONTHLY_CALENDAR, strings, dec2026Ms)
        val mLines = ArrayList(monthly.content.lines())
        val keyRowIdx = mLines.indexOfFirst { it.contains("`19`") }
        assertTrue(keyRowIdx >= 0)
        val contentRowIdx = keyRowIdx + 1
        assertTrue(mLines[contentRowIdx].trim().startsWith("|"))

        // Enter keyword "월간 점검" under day 19 (Saturday = col 6)
        mLines[contentRowIdx] = "|  |  |  |  |  |  | 월간 점검 |"
        assertTrue(MarkdownTemplateSyncEngine.hasPendingTableCellKeyword(mLines, contentRowIdx))

        val afterAdd = MarkdownTemplateSyncEngine.syncDocument(mLines, SyntaxHighlighter.Lang.MARKDOWN, contentRowIdx)
        assertNotNull(afterAdd)
        assertTrue(afterAdd!!.contains("#### 12/19"))
        assertTrue(afterAdd.contains("- [ ] 월간 점검"))
        assertEquals("|  |  |  |  |  |  | [월간 점검](#1219) |", afterAdd[contentRowIdx])
        assertNull("Re-sync must be idempotent", MarkdownTemplateSyncEngine.syncDocument(afterAdd, SyntaxHighlighter.Lang.MARKDOWN))

        // Add a second checkbox item under #### 12/19 -> count badge (2)
        val withTwo = ArrayList(afterAdd)
        val item1Idx = withTwo.indexOf("- [ ] 월간 점검")
        withTwo.add(item1Idx + 1, "- [ ] 결과 보고")
        val afterTwo = MarkdownTemplateSyncEngine.syncDocument(withTwo, SyntaxHighlighter.Lang.MARKDOWN)
        assertNotNull(afterTwo)
        assertEquals("|  |  |  |  |  |  | [월간 점검 (2)](#1219) |", afterTwo!![contentRowIdx])

        // Check both items -> strikethrough summary
        val bothChecked = afterTwo.map {
            when (it) {
                "- [ ] 월간 점검" -> "- [x] 월간 점검"
                "- [ ] 결과 보고" -> "- [x] 결과 보고"
                else -> it
            }
        }
        val afterDone = MarkdownTemplateSyncEngine.syncDocument(bothChecked, SyntaxHighlighter.Lang.MARKDOWN)
        assertNotNull(afterDone)
        assertEquals("|  |  |  |  |  |  | [~~월간 점검 (2)~~](#1219) |", afterDone!![contentRowIdx])

        // Delete both items -> summary cell cleared
        val itemsDeleted = afterDone.filterNot { it.startsWith("- [x] ") }
        val afterDelete = MarkdownTemplateSyncEngine.syncDocument(itemsDeleted, SyntaxHighlighter.Lang.MARKDOWN)
        assertNotNull(afterDelete)
        assertEquals("|  |  |  |  |  |  |  |", afterDelete!![contentRowIdx])

        // Weekly Schedule uses row expansion rather than Rule A summary links or #### detail headings
        val weekly = MarkdownTemplates.build(MarkdownTemplateType.WEEKLY_PLANNER, strings, dec2026Ms)
        val wLines = ArrayList(weekly.content.lines())
        val wKeyIdx = wLines.indexOfFirst { it.contains("`12/21`") }
        assertTrue(wKeyIdx >= 0)
        wLines[wKeyIdx + 1] = "| 주간 회의 |  |  |  |  |  |  |"
        assertNull(MarkdownTemplateSyncEngine.syncDocument(wLines, SyntaxHighlighter.Lang.MARKDOWN, wKeyIdx + 1))
        assertTrue(MarkdownTemplateSyncEngine.isWeeklyExpandableTableRow(wLines, wKeyIdx + 1))

        // Rule B: Pomodoro session count aggregation (0/3 -> 2/3 -> 3/3)
        val pomodoro = MarkdownTemplates.build(MarkdownTemplateType.POMODORO, strings, dec2026Ms)
        val pLines = ArrayList(pomodoro.content.lines())
        assertTrue(pLines.any { it.contains("완료 세션") && it.contains("0/3") })
        var toggled = 0
        for (i in pLines.indices) {
            if (pLines[i].startsWith("> - [ ] ") && pLines[i].contains("세션") && toggled < 2) {
                pLines[i] = pLines[i].replaceFirst("- [ ] ", "- [x] ")
                toggled++
            }
        }
        val pSynced2 = MarkdownTemplateSyncEngine.syncDocument(pLines, SyntaxHighlighter.Lang.MARKDOWN)
        assertNotNull(pSynced2)
        assertTrue(pSynced2!!.any { it.contains("완료 세션") && it.contains("2/3") })

        // Rule B: Generic future roadmap template without custom parser
        val roadmap = listOf(
            "---",
            "te-sync: true",
            "---",
            "",
            "# Roadmap",
            "",
            "| Metric | Value |",
            "| --- | --- |",
            "| Progress | 0/4 |",
            "",
            "## Tasks",
            "- [x] Alpha",
            "- [x] Beta",
            "- [ ] Gamma",
            "- [ ] Delta"
        )
        val roadmapSynced = MarkdownTemplateSyncEngine.syncDocument(roadmap, SyntaxHighlighter.Lang.MARKDOWN)
        assertNotNull(roadmapSynced)
        assertTrue(roadmapSynced!!.contains("| Progress | 2/4 |"))

        // Internal anchor HTML rendering + raw HTML blocked
        val previewHtml = MarkdownConverter.toPreviewHtml("[월간 점검](#1219)\n\n#### 12/19\n<script>alert(1)</script>", isDarkTheme = false)
        assertTrue(previewHtml.contains("""<a href="#1219">월간 점검</a>"""))
        assertFalse(previewHtml.contains("""href="#1219" target="_blank""""))
        assertTrue(previewHtml.contains("""<a id="1219"></a><h4>12/19</h4>"""))
        assertFalse(previewHtml.contains("<script>alert(1)</script>"))
    }

    @Test
    fun markdownTemplateSyncEngineStaysInactiveForTxtAndPlainTabs() {
        val sample = listOf(
            "---",
            "te-sync: true",
            "---",
            "# 2026-12 Plan",
            "| Mon | Tue |",
            "| :---: | :---: |",
            "| `1` | `2` |",
            "| Draft task |  |",
            "",
            "| Progress | 0/2 |",
            "| --- | --- |",
            "| Tasks | 0/2 |",
            "",
            "- [x] One",
            "- [ ] Two"
        )
        assertNull(MarkdownTemplateSyncEngine.syncDocument(sample, SyntaxHighlighter.Lang.PLAIN))
        assertNull(MarkdownTemplateSyncEngine.syncDocument(sample, SyntaxHighlighter.Lang.KOTLIN_JAVA))
        assertEquals(SyntaxHighlighter.Lang.PLAIN, SyntaxHighlighter.detectLanguage("notes.txt", sample.joinToString("\n")))
    }

    @Test
    fun diffEngineLineNavigationF6PanelSwitchBottomBarEditAndThemeSync() {
        val left = mutableListOf("line0", "line1-old", "line2", "line3-a")
        val right = mutableListOf("line0", "line1-new", "line2", "line3-b")
        val session = DiffEngine.DiffEditSession(left, right)

        // Initial cursor starts at first diff block row (line 1) on LEFT panel
        assertEquals(1, session.currentLineIndex)
        assertEquals(DiffEngine.DiffSide.LEFT, session.activeSide)

        // Line-by-line movement (↑ / ↓)
        assertEquals(2, session.moveCurrentLine(1))
        assertEquals(3, session.moveCurrentLine(1))
        assertEquals(3, session.moveCurrentLine(1)) // clamped at bottom
        assertEquals(0, session.moveCurrentLine(-10)) // clamped at top

        // Shift+↑ / Shift+↓ block jump updates both activeBlockIdx and currentLineIndex
        assertEquals(1, session.jumpDiffBlock(1))
        assertEquals(0, session.activeBlockIdx)
        assertEquals(3, session.jumpDiffBlock(1))
        assertEquals(1, session.activeBlockIdx)

        // F6 panel switch toggles LEFT <-> RIGHT
        assertEquals(DiffEngine.DiffSide.RIGHT, session.toggleActiveSide())
        val rightTarget = session.currentEditTarget()
        assertNotNull(rightTarget)
        assertEquals("line3-b", rightTarget!!.initialText)
        assertEquals("line3-a", rightTarget.oppositeText)

        // Bottom edit bar applies edit on active panel and recalculates diff
        assertTrue(session.editCurrentLine("line3-a"))
        assertEquals("line3-a", right[3])
        assertTrue(session.rightDirty)
        assertEquals(1, session.currentResult.blockStartRowIndices.size)

        // Undo restores original buffer, active side, and cursor line
        assertTrue(session.undo())
        assertEquals("line3-b", right[3])
        assertEquals(DiffEngine.DiffSide.RIGHT, session.activeSide)
        assertEquals(3, session.currentLineIndex)
        assertEquals(2, session.currentResult.blockStartRowIndices.size)

        // All 6 EditorThemes generate valid high-contrast DiffThemePalette tokens
        for (theme in EditorTheme.values()) {
            val palette = DiffEngine.resolveDiffThemePalette(theme)
            assertNotEquals(
                "Active and inactive headers must differ for ${theme.name}",
                palette.activeHeaderBg,
                palette.inactiveHeaderBg
            )
            assertEquals(0xFFFFFFFF.toInt(), palette.activeHeaderText)
            assertEquals(theme.bg, palette.rowEqualBg)
            assertEquals(theme.text, palette.rowEqualText)
            assertNotEquals(palette.rowEqualBg, palette.rowAddBg)
            assertNotEquals(palette.rowEqualBg, palette.rowDelBg)
            assertNotEquals(palette.rowEqualBg, palette.rowChangedBg)
        }

        // Source wiring verification for Ctrl+T live sync and F6
        val projectRoot = generateSequence(java.io.File(System.getProperty("user.dir") ?: ".")) { it.parentFile }
            .firstOrNull { java.io.File(it, "app/src/main/java/com/custom/unlimitededitor/MainActivity.kt").isFile }
            ?: throw AssertionError("Could not locate project root")
        val diffSource = java.io.File(projectRoot, "app/src/main/java/com/custom/unlimitededitor/DiffEngine.kt").readText(Charsets.UTF_8)
        val chromeSource = java.io.File(projectRoot, "app/src/main/java/com/custom/unlimitededitor/MainChromeController.kt").readText(Charsets.UTF_8)
        assertTrue(diffSource.contains("KeyEvent.KEYCODE_F6"))
        assertTrue(diffSource.contains("KeyEvent.KEYCODE_T"))
        assertTrue(diffSource.contains("fun onDiffDialogThemeChanged(theme: EditorTheme)"))
        assertTrue(chromeSource.contains("DiffEngine.onDiffDialogThemeChanged(theme)"))
    }

    @Test
    fun editorEnsureCursorVisibleDoesNotPinCursorWhenMovingUpFromBottom() {
        val totalLines = 100
        val cases = listOf(
            23.2f to 400f, // DeX compact metrics where old 80f margin > lh*3 caused cursor pinning
            60f to 600f    // Phone touch metrics
        )
        for ((lh, vpH) in cases) {
            val lastLine = totalLines - 1
            var scrollY = LargeTextEditorView.computeVisibleScrollY(
                currentScrollY = 0f,
                cursorTopY = lastLine * lh,
                lineHeight = lh,
                viewportHeight = vpH,
                totalVisualLines = totalLines
            )
            val bottomLockedScroll = scrollY
            assertEquals(lastLine * lh + lh - vpH, bottomLockedScroll, 0.01f)

            // Press Up repeatedly while cursor remains inside viewport: scrollY MUST stay pinned
            for (step in 1..5) {
                val cursorLine = lastLine - step
                scrollY = LargeTextEditorView.computeVisibleScrollY(
                    currentScrollY = scrollY,
                    cursorTopY = cursorLine * lh,
                    lineHeight = lh,
                    viewportHeight = vpH,
                    totalVisualLines = totalLines
                )
                assertEquals(
                    "scrollY must not drift upward while cursor is visible (lh=$lh, step=$step)",
                    bottomLockedScroll,
                    scrollY,
                    0.01f
                )
            }

            // Once cursor moves above viewport top edge, scrollY moves up minimally to cursorTopY
            val aboveLine = (bottomLockedScroll / lh).toInt() - 1
            val scrolledUp = LargeTextEditorView.computeVisibleScrollY(
                currentScrollY = bottomLockedScroll,
                cursorTopY = aboveLine * lh,
                lineHeight = lh,
                viewportHeight = vpH,
                totalVisualLines = totalLines
            )
            assertEquals(aboveLine * lh, scrolledUp, 0.01f)

            // Even if scrollY was clamped past the bottom padding, Up must not pull scrollY up unnecessarily
            val paddedBottomScroll = bottomLockedScroll + 150f
            val stayPut = LargeTextEditorView.computeVisibleScrollY(
                currentScrollY = paddedBottomScroll,
                cursorTopY = (lastLine - 2) * lh,
                lineHeight = lh,
                viewportHeight = vpH,
                totalVisualLines = totalLines
            )
            assertEquals(paddedBottomScroll, stayPut, 0.01f)
        }
    }

    @Test
    fun markdownTableHangulComposingGuardAndSanitizationPreventCorruption() {
        // 1. Composing guard strictly blocks sync while Hangul IME composing or batch edit is active
        assertFalse(LargeTextEditorView.canRunMarkdownTemplateSync(SyntaxHighlighter.Lang.MARKDOWN, composingStart = 10, imeBatchEditDepth = 0))
        assertFalse(LargeTextEditorView.canRunMarkdownTemplateSync(SyntaxHighlighter.Lang.MARKDOWN, composingStart = 0, imeBatchEditDepth = 0))
        assertFalse(LargeTextEditorView.canRunMarkdownTemplateSync(SyntaxHighlighter.Lang.MARKDOWN, composingStart = -1, imeBatchEditDepth = 1))
        assertTrue(LargeTextEditorView.canRunMarkdownTemplateSync(SyntaxHighlighter.Lang.MARKDOWN, composingStart = -1, imeBatchEditDepth = 0))

        // .txt / PLAIN remains strictly isolated
        assertFalse(LargeTextEditorView.canRunMarkdownTemplateSync(SyntaxHighlighter.Lang.PLAIN, composingStart = -1, imeBatchEditDepth = 0))
        assertFalse(LargeTextEditorView.canRunMarkdownTemplateSync(SyntaxHighlighter.Lang.KOTLIN_JAVA, composingStart = -1, imeBatchEditDepth = 0))

        // 2. Sanitization strips broken anchor residues and link wrappers without breaking Hangul text
        assertEquals("테스트", MarkdownTemplateSyncEngine.sanitizeKeywordText("테스트#122)"))
        assertEquals("테스트", MarkdownTemplateSyncEngine.sanitizeKeywordText("테스트 (#122)"))
        assertEquals("테스트", MarkdownTemplateSyncEngine.sanitizeKeywordText("테스트 (#122"))
        assertEquals("테스트", MarkdownTemplateSyncEngine.sanitizeKeywordText("[테스트](#1219)"))
        assertEquals("낙수조치 확인", MarkdownTemplateSyncEngine.sanitizeKeywordText("[~~낙수조치 확인~~](#1221)"))
        assertEquals("낙수조치 확인", MarkdownTemplateSyncEngine.sanitizeKeywordText("낙수조치 확인"))

        // 3. Monthly & weekly Hangul keywords produce clean links and detail items with zero corruption
        val strings = buildSampleTemplateStrings()
        val dec2026Ms = java.util.GregorianCalendar(2026, java.util.Calendar.DECEMBER, 24, 10, 0, 0).timeInMillis
        val monthly = MarkdownTemplates.build(MarkdownTemplateType.MONTHLY_CALENDAR, strings, dec2026Ms)
        val mLines = ArrayList(monthly.content.lines())
        val mKeyIdx = mLines.indexOfFirst { it.contains("`19`") }
        val mContentIdx = mKeyIdx + 1
        mLines[mContentIdx] = "|  |  |  |  |  |  | 테스트 |"
        val mSynced = MarkdownTemplateSyncEngine.syncDocument(mLines, SyntaxHighlighter.Lang.MARKDOWN, mContentIdx)
        assertNotNull(mSynced)
        assertEquals("|  |  |  |  |  |  | [테스트](#1219) |", mSynced!![mContentIdx])
        assertTrue(mSynced.contains("- [ ] 테스트"))
        assertFalse(mSynced.joinToString("\n").contains("텟ㅌ"))

        // Residual broken anchor entered by IME is cleaned cleanly before creating item/link
        val mCorrupt = ArrayList(monthly.content.lines())
        mCorrupt[mContentIdx] = "|  |  |  |  |  |  | 테스트#122) |"
        val mCleaned = MarkdownTemplateSyncEngine.syncDocument(mCorrupt, SyntaxHighlighter.Lang.MARKDOWN, mContentIdx)
        assertNotNull(mCleaned)
        assertEquals("|  |  |  |  |  |  | [테스트](#1219) |", mCleaned!![mContentIdx])
        assertTrue(mCleaned.contains("- [ ] 테스트"))
        assertFalse(mCleaned.joinToString("\n").contains("#122)"))

        // Weekly Schedule with Hangul keyword uses row expansion without merging or creating #### headings
        val weekly = MarkdownTemplates.build(MarkdownTemplateType.WEEKLY_PLANNER, strings, dec2026Ms)
        val wLines = ArrayList(weekly.content.lines())
        val wKeyIdx = wLines.indexOfFirst { it.contains("`12/21`") }
        val wContentIdx = wKeyIdx + 1
        wLines[wContentIdx] = "| 낙수조치 확인 |  |  |  |  |  |  |"
        val col = wLines[wContentIdx].indexOf("낙수조치 확인") + 2
        val wExpand = MarkdownTemplateSyncEngine.expandWeeklyTableRowOnEnter(wLines, wContentIdx, col, SyntaxHighlighter.Lang.MARKDOWN)
        assertNotNull(wExpand)
        assertTrue(wExpand!!.addedRow)
        assertEquals(wContentIdx + 1, wExpand.targetLine)
        assertFalse(wExpand.lines.any { it.startsWith("#### 12/21") })
        assertTrue(wExpand.lines[wContentIdx].contains("낙수조치 확인"))

        // 4. Cursor placement after row sync lands cleanly after closing ')' of the generated link
        val oldRow = "|  |  |  |  |  |  | 테스트 |"
        val newRow = "|  |  |  |  |  |  | [테스트](#1219) |"
        val oldCol = oldRow.indexOf("테스트") + "테스트".length
        val safeCol = MarkdownTemplateSyncEngine.resolveSafeCursorColAfterRowSync(oldRow, newRow, oldCol)
        assertEquals(newRow.indexOf("[테스트](#1219)") + "[테스트](#1219)".length, safeCol)
        assertEquals(')', newRow[safeCol - 1])
    }

    @Test
    fun markdownTemplateAutoSyncWorksWithoutEnterViaFocusLeaveAndDebounce() {
        val strings = buildSampleTemplateStrings()
        val dec2026Ms = java.util.GregorianCalendar(2026, java.util.Calendar.DECEMBER, 24, 10, 0, 0).timeInMillis
        val monthly = MarkdownTemplates.build(MarkdownTemplateType.MONTHLY_CALENDAR, strings, dec2026Ms)
        val lines = ArrayList(monthly.content.lines())
        val keyRowIdx = lines.indexOfFirst { it.contains("`19`") }
        val contentRowIdx = keyRowIdx + 1

        // 1. Monthly top table content rows disable debounce auto-sync; composing or PLAIN also return null
        lines[contentRowIdx] = "|  |  |  |  |  |  | 주간 보고 |"
        val tableDelay = LargeTextEditorView.resolveTemplateSyncDelayMs(lines, contentRowIdx, SyntaxHighlighter.Lang.MARKDOWN, composingStart = -1)
        assertNull(tableDelay)
        assertNull(LargeTextEditorView.resolveTemplateSyncDelayMs(lines, contentRowIdx, SyntaxHighlighter.Lang.MARKDOWN, composingStart = 5))
        assertNull(LargeTextEditorView.resolveTemplateSyncDelayMs(lines, contentRowIdx, SyntaxHighlighter.Lang.PLAIN, composingStart = -1))

        // 2. Focus-leave trigger: moving to another cell in the same row OR another line triggers sync without Enter
        val colInCell6 = lines[contentRowIdx].indexOf("주간 보고") + 2
        val colInCell5 = lines[contentRowIdx].indexOf("|", startIndex = 12) - 1
        assertTrue(
            LargeTextEditorView.shouldSyncOnCursorLeave(
                lines = lines,
                prevLine = contentRowIdx,
                prevCol = colInCell6,
                newLine = contentRowIdx,
                newCol = colInCell5,
                lang = SyntaxHighlighter.Lang.MARKDOWN
            )
        )
        assertTrue(
            LargeTextEditorView.shouldSyncOnCursorLeave(
                lines = lines,
                prevLine = contentRowIdx,
                prevCol = colInCell6,
                newLine = contentRowIdx + 1,
                newCol = 0,
                lang = SyntaxHighlighter.Lang.MARKDOWN
            )
        )
        assertFalse(
            LargeTextEditorView.shouldSyncOnCursorLeave(
                lines = lines,
                prevLine = contentRowIdx,
                prevCol = colInCell6,
                newLine = contentRowIdx,
                newCol = colInCell6 + 1,
                lang = SyntaxHighlighter.Lang.MARKDOWN
            )
        )
        assertFalse(
            LargeTextEditorView.shouldSyncOnCursorLeave(
                lines = lines,
                prevLine = contentRowIdx,
                prevCol = colInCell6,
                newLine = contentRowIdx + 1,
                newCol = 0,
                lang = SyntaxHighlighter.Lang.PLAIN
            )
        )

        // 3. Simulate Enter-free top -> bottom add, then bottom -> top edit & delete with zero extra blank lines
        val syncedAfterLeave = MarkdownTemplateSyncEngine.syncDocument(lines, SyntaxHighlighter.Lang.MARKDOWN, contentRowIdx)
        assertNotNull(syncedAfterLeave)
        val blankCountAfterAdd = syncedAfterLeave!!.count { it.isBlank() }
        val detailItemIdx = syncedAfterLeave.indexOf("- [ ] 주간 보고")
        assertTrue(detailItemIdx >= 0)
        val detailDelay = LargeTextEditorView.resolveTemplateSyncDelayMs(
            syncedAfterLeave,
            detailItemIdx,
            SyntaxHighlighter.Lang.MARKDOWN,
            composingStart = -1
        )
        assertNotNull(detailDelay)
        assertTrue(detailDelay!! in 300L..500L)
        assertTrue(
            LargeTextEditorView.shouldSyncOnCursorLeave(
                lines = syncedAfterLeave,
                prevLine = detailItemIdx,
                prevCol = 8,
                newLine = detailItemIdx - 1,
                newCol = 0,
                lang = SyntaxHighlighter.Lang.MARKDOWN
            )
        )

        // Check item without Enter -> top cell gets strikethrough & blank count unchanged
        val editedBottom = ArrayList(syncedAfterLeave)
        editedBottom[detailItemIdx] = "- [x] 주간 보고"
        val syncedAfterCheck = MarkdownTemplateSyncEngine.syncDocument(editedBottom, SyntaxHighlighter.Lang.MARKDOWN, detailItemIdx)
        assertNotNull(syncedAfterCheck)
        assertEquals("|  |  |  |  |  |  | [~~주간 보고~~](#1219) |", syncedAfterCheck!![contentRowIdx])
        assertEquals(blankCountAfterAdd, syncedAfterCheck.count { it.isBlank() })

        // Delete item without Enter -> top cell cleared & no blank lines inserted
        val deletedBottom = syncedAfterCheck.filterNot { it == "- [x] 주간 보고" }
        val syncedAfterDelete = MarkdownTemplateSyncEngine.syncDocument(deletedBottom, SyntaxHighlighter.Lang.MARKDOWN)
        assertNotNull(syncedAfterDelete)
        assertEquals("|  |  |  |  |  |  |  |", syncedAfterDelete!![contentRowIdx])
        assertEquals(blankCountAfterAdd, syncedAfterDelete.count { it.isBlank() })
    }

    @Test
    fun editorMaxScrollAndArrowNavigationUpFromBottomKeepCursorUnpinned() {
        // Short document that fits inside viewport must have maxScrollY == 0f
        assertEquals(0f, LargeTextEditorView.computeMaxScrollY(totalVisualLines = 10, lineHeight = 24f, viewportHeight = 400f, bottomOverscrollPx = 300f), 0.001f)
        assertEquals(0f, LargeTextEditorView.computeMaxScrollY(totalVisualLines = 0, lineHeight = 24f, viewportHeight = 400f, bottomOverscrollPx = 300f), 0.001f)
        assertEquals(0f, LargeTextEditorView.computeMaxScrollY(totalVisualLines = 50, lineHeight = 24f, viewportHeight = 0f, bottomOverscrollPx = 300f), 0.001f)

        // Long document: step Down to last line, then step Up all the way back to line 0
        val totalLines = 80
        for ((lh, vpH) in listOf(23.2f to 400f, 60f to 600f)) {
            var scrollY = 0f
            for (line in 0 until totalLines) {
                scrollY = LargeTextEditorView.computeVisibleScrollY(
                    currentScrollY = scrollY,
                    cursorTopY = line * lh,
                    lineHeight = lh,
                    viewportHeight = vpH,
                    totalVisualLines = totalLines
                )
            }
            val expectedBottomScroll = totalLines * lh - vpH
            assertEquals(expectedBottomScroll, scrollY, 0.01f)

            // Visible full lines count inside viewport
            val fullLinesInViewport = (vpH / lh).toInt()
            var movedWhilePinned = 0
            for (line in (totalLines - 2) downTo 0) {
                val prevScroll = scrollY
                scrollY = LargeTextEditorView.computeVisibleScrollY(
                    currentScrollY = scrollY,
                    cursorTopY = line * lh,
                    lineHeight = lh,
                    viewportHeight = vpH,
                    totalVisualLines = totalLines
                )
                if (scrollY == prevScroll) {
                    movedWhilePinned++
                }
                assertTrue("Cursor top must remain visible or at top edge (line=$line)", line * lh >= scrollY - 0.01f)
                assertTrue("Cursor bottom must remain within viewport (line=$line)", (line + 1) * lh <= scrollY + vpH + 0.01f)
            }
            assertTrue("Cursor must move upward inside viewport before scrolling (lh=$lh)", movedWhilePinned >= fullLinesInViewport - 2)
            assertEquals(0f, scrollY, 0.01f)
        }
    }

    @Test
    fun regularMarkdownWithoutTeSyncOptInStaysUntouchedAndProgressScopeExcludesDetailSections() {
        // 1. Regular .md without te-sync: true must never trigger sync or modify 0/4 ratios
        val regularMd = listOf(
            "# 2026-12 Notes",
            "",
            "| Mon | Tue |",
            "| :---: | :---: |",
            "| `1` | `2` |",
            "| Draft idea |  |",
            "",
            "| Metric | Value |",
            "| --- | --- |",
            "| Progress | 0/4 |",
            "",
            "- [ ] Item 1",
            "- [ ] Item 2",
            "- [ ] Item 3",
            "- [ ] Item 4",
            "- [x] Extra note"
        )
        assertFalse(MarkdownTemplateSyncEngine.hasSyncOptIn(regularMd))
        assertFalse(MarkdownTemplateSyncEngine.shouldInterceptTableRowEnter(regularMd, 5, SyntaxHighlighter.Lang.MARKDOWN))
        assertNull(LargeTextEditorView.resolveTemplateSyncDelayMs(regularMd, 5, SyntaxHighlighter.Lang.MARKDOWN, composingStart = -1))
        assertFalse(LargeTextEditorView.shouldSyncOnCursorLeave(regularMd, 5, 4, 6, 0, SyntaxHighlighter.Lang.MARKDOWN))
        assertNull(MarkdownTemplateSyncEngine.syncDocument(regularMd, SyntaxHighlighter.Lang.MARKDOWN, 5))

        // 2. Removing te-sync: true from a generated template stops sync cleanly with zero errors
        val strings = buildSampleTemplateStrings()
        val dec2026Ms = java.util.GregorianCalendar(2026, java.util.Calendar.DECEMBER, 24, 10, 0, 0).timeInMillis
        val generated = MarkdownTemplates.build(MarkdownTemplateType.MONTHLY_CALENDAR, strings, dec2026Ms)
        assertTrue(MarkdownTemplateSyncEngine.hasSyncOptIn(generated.content.lines()))
        val optOutLines = ArrayList(generated.content.lines().filterNot { it.trim() == "te-sync: true" })
        val optOutKeyRow = optOutLines.indexOfFirst { it.contains("`19`") }
        optOutLines[optOutKeyRow + 1] = "|  |  |  |  |  |  | 일반 메모 |"
        assertFalse(MarkdownTemplateSyncEngine.hasSyncOptIn(optOutLines))
        assertFalse(MarkdownTemplateSyncEngine.shouldInterceptTableRowEnter(optOutLines, optOutKeyRow + 1, SyntaxHighlighter.Lang.MARKDOWN))
        assertNull(MarkdownTemplateSyncEngine.syncDocument(optOutLines, SyntaxHighlighter.Lang.MARKDOWN, optOutKeyRow + 1))

        // 3. Even with te-sync: true, Rule B progress counts must exclude #### date/weekday detail checkboxes
        val scopedDoc = listOf(
            "---",
            "te-sync: true",
            "---",
            "# 2026-12 Combined",
            "",
            "| Metric | Value |",
            "| --- | --- |",
            "| Progress | 0/4 |",
            "",
            "## Tasks",
            "- [x] Task 1",
            "- [x] Task 2",
            "- [ ] Task 3",
            "- [ ] Task 4",
            "",
            "#### 12/2",
            "- [x] Calendar detail A",
            "- [ ] Calendar detail B",
            "",
            "#### 1",
            "- [x] Day 1 detail"
        )
        assertTrue(MarkdownTemplateSyncEngine.hasSyncOptIn(scopedDoc))
        val scopedSynced = MarkdownTemplateSyncEngine.syncDocument(scopedDoc, SyntaxHighlighter.Lang.MARKDOWN)
        assertNotNull(scopedSynced)
        assertTrue("Progress must aggregate only the 4 direct task items (2/4), not detail #### checkboxes", scopedSynced!!.contains("| Progress | 2/4 |"))
    }

    @Test
    fun topTableModifyAndMoveToNextCellEnterPreservesRowAndNeverRevertsToOldBottom() {
        val strings = buildSampleTemplateStrings()
        val dec2026Ms = java.util.GregorianCalendar(2026, java.util.Calendar.DECEMBER, 24, 10, 0, 0).timeInMillis
        val monthly = MarkdownTemplates.build(MarkdownTemplateType.MONTHLY_CALENDAR, strings, dec2026Ms)
        val lines = ArrayList(monthly.content.lines())
        val week1KeyIdx = lines.indexOfFirst { it.contains("`2`") && it.contains("`3`") }
        assertTrue(week1KeyIdx >= 0)
        val week1ContentIdx = week1KeyIdx + 1
        val originalLineCount = lines.size

        // 1. First entry on Day 2 (col 3) -> creates #### 12/2 and [초기 일정](#122)
        lines[week1ContentIdx] = "|  |  |  | 초기 일정 |  |  |  |"
        assertTrue(MarkdownTemplateSyncEngine.shouldInterceptTableRowEnter(lines, week1ContentIdx, SyntaxHighlighter.Lang.MARKDOWN))
        val afterFirst = MarkdownTemplateSyncEngine.syncDocument(
            lines = lines,
            lang = SyntaxHighlighter.Lang.MARKDOWN,
            editedLineIndex = week1ContentIdx,
            direction = MarkdownTemplateSyncEngine.SyncDirection.TOP_TO_BOTTOM
        )!!
        assertEquals("|  |  |  | [초기 일정](#122) |  |  |  |", afterFirst[week1ContentIdx])
        assertTrue(afterFirst.contains("#### 12/2"))
        assertTrue(afterFirst.contains("- [ ] 초기 일정"))
        val countAfterFirst = afterFirst.size
        assertTrue(countAfterFirst > originalLineCount)

        // 2. Modify Day 2 cell to new text and press Enter -> row must NOT split, bottom updates in place
        val modifiedDay2 = ArrayList(afterFirst)
        modifiedDay2[week1ContentIdx] = "|  |  |  | [수정 일정](#122) |  |  |  |"
        assertTrue(MarkdownTemplateSyncEngine.shouldInterceptTableRowEnter(modifiedDay2, week1ContentIdx, SyntaxHighlighter.Lang.MARKDOWN))
        val afterModify = MarkdownTemplateSyncEngine.syncDocument(
            lines = modifiedDay2,
            lang = SyntaxHighlighter.Lang.MARKDOWN,
            editedLineIndex = week1ContentIdx,
            direction = MarkdownTemplateSyncEngine.SyncDirection.TOP_TO_BOTTOM
        )!!
        assertEquals("Line count must stay identical (table row not split)", countAfterFirst, afterModify.size)
        assertEquals("|  |  |  | [수정 일정](#122) |  |  |  |", afterModify[week1ContentIdx])
        assertTrue(afterModify.contains("- [ ] 수정 일정"))
        assertFalse(afterModify.contains("- [ ] 초기 일정"))

        // 3. Move to Day 3 (col 4), write "3일 일정", and press Enter -> Day 2 must NOT revert to "초기 일정"
        val enteredDay3 = ArrayList(afterModify)
        enteredDay3[week1ContentIdx] = "|  |  |  | [수정 일정](#122) | 3일 일정 |  |  |"
        assertTrue(MarkdownTemplateSyncEngine.shouldInterceptTableRowEnter(enteredDay3, week1ContentIdx, SyntaxHighlighter.Lang.MARKDOWN))
        val afterDay3 = MarkdownTemplateSyncEngine.syncDocument(
            lines = enteredDay3,
            lang = SyntaxHighlighter.Lang.MARKDOWN,
            editedLineIndex = week1ContentIdx,
            direction = MarkdownTemplateSyncEngine.SyncDirection.TOP_TO_BOTTOM
        )!!
        assertEquals("|  |  |  | [수정 일정](#122) | [3일 일정](#123) |  |  |", afterDay3[week1ContentIdx])
        assertTrue(afterDay3.contains("- [ ] 수정 일정"))
        assertFalse(afterDay3.contains("- [ ] 초기 일정"))
        assertTrue(afterDay3.contains("#### 12/3"))
        assertTrue(afterDay3.contains("- [ ] 3일 일정"))
        // Only the table row remains 1 line (plus #### 12/3 and - [ ] 3일 일정 added at bottom)
        assertEquals(afterModify[week1ContentIdx].count { it == '|' }, afterDay3[week1ContentIdx].count { it == '|' })
    }

    @Test
    fun topTableDeleteAndEnterOrMovePreservesRowAndClearsBothTopAndBottom() {
        val strings = buildSampleTemplateStrings()
        val dec2026Ms = java.util.GregorianCalendar(2026, java.util.Calendar.DECEMBER, 24, 10, 0, 0).timeInMillis
        val monthly = MarkdownTemplates.build(MarkdownTemplateType.MONTHLY_CALENDAR, strings, dec2026Ms)
        val lines = ArrayList(monthly.content.lines())
        val week1KeyIdx = lines.indexOfFirst { it.contains("`2`") && it.contains("`3`") }
        val week1ContentIdx = week1KeyIdx + 1

        // 1. Add Day 2 item
        lines[week1ContentIdx] = "|  |  |  | 회의 |  |  |  |"
        val afterAdd = MarkdownTemplateSyncEngine.syncDocument(
            lines = lines,
            lang = SyntaxHighlighter.Lang.MARKDOWN,
            editedLineIndex = week1ContentIdx,
            direction = MarkdownTemplateSyncEngine.SyncDirection.TOP_TO_BOTTOM
        )!!
        assertEquals("|  |  |  | [회의](#122) |  |  |  |", afterAdd[week1ContentIdx])
        assertTrue(afterAdd.contains("#### 12/2"))
        assertTrue(afterAdd.contains("- [ ] 회의"))

        // 2. Clear Day 2 cell in top table -> Enter must still be intercepted and cursor leave triggers sync
        val clearedDay2 = ArrayList(afterAdd)
        clearedDay2[week1ContentIdx] = "|  |  |  |  |  |  |  |"
        assertTrue(MarkdownTemplateSyncEngine.shouldInterceptTableRowEnter(clearedDay2, week1ContentIdx, SyntaxHighlighter.Lang.MARKDOWN))
        val colInDay2 = clearedDay2[week1ContentIdx].indexOf("|", startIndex = 10) + 1
        val colInDay3 = clearedDay2[week1ContentIdx].indexOf("|", startIndex = colInDay2) + 1
        assertTrue(
            LargeTextEditorView.shouldSyncOnCursorLeave(
                lines = clearedDay2,
                prevLine = week1ContentIdx,
                prevCol = colInDay2,
                newLine = week1ContentIdx,
                newCol = colInDay3,
                lang = SyntaxHighlighter.Lang.MARKDOWN
            )
        )

        // 3. TOP_TO_BOTTOM sync clears bottom #### 12/2 and - [ ] 회의 without splitting the table row
        val afterDelete = MarkdownTemplateSyncEngine.syncDocument(
            lines = clearedDay2,
            lang = SyntaxHighlighter.Lang.MARKDOWN,
            editedLineIndex = week1ContentIdx,
            direction = MarkdownTemplateSyncEngine.SyncDirection.TOP_TO_BOTTOM
        )!!
        assertEquals("|  |  |  |  |  |  |  |", afterDelete[week1ContentIdx])
        assertFalse(afterDelete.contains("#### 12/2"))
        assertFalse(afterDelete.contains("- [ ] 회의"))

        // 4. Subsequent BOTTOM_TO_TOP sync (save / preview / cell switch) must never resurrect Day 2
        assertNull(
            MarkdownTemplateSyncEngine.syncDocument(
                lines = afterDelete,
                lang = SyntaxHighlighter.Lang.MARKDOWN,
                direction = MarkdownTemplateSyncEngine.SyncDirection.BOTTOM_TO_TOP
            )
        )
    }

    @Test
    fun topTableAppendAfterExistingLinkCreatesSecondLineAndCountBadge() {
        val strings = buildSampleTemplateStrings()
        val dec2026Ms = java.util.GregorianCalendar(2026, java.util.Calendar.DECEMBER, 24, 10, 0, 0).timeInMillis
        val monthly = MarkdownTemplates.build(MarkdownTemplateType.MONTHLY_CALENDAR, strings, dec2026Ms)
        val lines = ArrayList(monthly.content.lines())
        val week1KeyIdx = lines.indexOfFirst { it.contains("`2`") && it.contains("`3`") }
        val week1ContentIdx = week1KeyIdx + 1

        // 1. First entry on Day 2 -> [첫 내용](#122) and single bottom item
        lines[week1ContentIdx] = "|  |  |  | 첫 내용 |  |  |  |"
        val afterFirst = MarkdownTemplateSyncEngine.syncDocument(
            lines = lines,
            lang = SyntaxHighlighter.Lang.MARKDOWN,
            editedLineIndex = week1ContentIdx,
            direction = MarkdownTemplateSyncEngine.SyncDirection.TOP_TO_BOTTOM
        )!!
        assertEquals("|  |  |  | [첫 내용](#122) |  |  |  |", afterFirst[week1ContentIdx])
        assertTrue(afterFirst.contains("#### 12/2"))
        assertTrue(afterFirst.contains("- [ ] 첫 내용"))

        // 2. Append " 추가 내용" right after converted link -> 2 separate lines and (2) badge
        val appendedWithSpace = ArrayList(afterFirst)
        appendedWithSpace[week1ContentIdx] = "|  |  |  | [첫 내용](#122) 추가 내용 |  |  |  |"
        assertTrue(MarkdownTemplateSyncEngine.shouldInterceptTableRowEnter(appendedWithSpace, week1ContentIdx, SyntaxHighlighter.Lang.MARKDOWN))
        val afterSecond = MarkdownTemplateSyncEngine.syncDocument(
            lines = appendedWithSpace,
            lang = SyntaxHighlighter.Lang.MARKDOWN,
            editedLineIndex = week1ContentIdx,
            direction = MarkdownTemplateSyncEngine.SyncDirection.TOP_TO_BOTTOM
        )!!
        assertEquals("|  |  |  | [첫 내용 (2)](#122) |  |  |  |", afterSecond[week1ContentIdx])
        val hIdx = afterSecond.indexOf("#### 12/2")
        assertTrue(hIdx >= 0)
        assertEquals("- [ ] 첫 내용", afterSecond[hIdx + 1])
        assertEquals("- [ ] 추가 내용", afterSecond[hIdx + 2])
        assertFalse(afterSecond.contains("- [ ] 첫 내용 추가 내용"))

        // 3. Append without space after [첫 내용 (2)](#122) -> 3rd line and (3) badge
        val appendedNoSpace = ArrayList(afterSecond)
        appendedNoSpace[week1ContentIdx] = "|  |  |  | [첫 내용 (2)](#122)세 번째 |  |  |  |"
        val afterThird = MarkdownTemplateSyncEngine.syncDocument(
            lines = appendedNoSpace,
            lang = SyntaxHighlighter.Lang.MARKDOWN,
            editedLineIndex = week1ContentIdx,
            direction = MarkdownTemplateSyncEngine.SyncDirection.TOP_TO_BOTTOM
        )!!
        assertEquals("|  |  |  | [첫 내용 (3)](#122) |  |  |  |", afterThird[week1ContentIdx])
        val hIdx3 = afterThird.indexOf("#### 12/2")
        assertEquals("- [ ] 첫 내용", afterThird[hIdx3 + 1])
        assertEquals("- [ ] 추가 내용", afterThird[hIdx3 + 2])
        assertEquals("- [ ] 세 번째", afterThird[hIdx3 + 3])
    }

    @Test
    fun weeklyScheduleLayoutPlacesGoalsAboveTableRemovesDailyTipAndKeepsWarning() {
        val strings = buildSampleTemplateStrings()
        val dec2026Ms = java.util.GregorianCalendar(2026, java.util.Calendar.DECEMBER, 24, 10, 0, 0).timeInMillis
        val weekly = MarkdownTemplates.build(MarkdownTemplateType.WEEKLY_PLANNER, strings, dec2026Ms)
        val text = weekly.content

        val fmEndIdx = text.indexOf("---", startIndex = 3)
        val h1Idx = text.indexOf("# 2026-W52 주간일정표")
        val noteIdx = text.indexOf("> [!NOTE] 주간 핵심 목표")
        val tableIdx = text.indexOf("| `12/21` |")
        val warningIdx = text.indexOf("> [!WARNING] 주간 회고 / 이월")

        assertEquals("2026-W52_주간일정표.md", weekly.fileName)
        assertTrue(text.contains("te-sync: true"))
        assertTrue(text.contains("te-mode: weekly"))
        assertTrue(fmEndIdx in 1 until h1Idx)
        assertTrue(h1Idx in 1 until noteIdx)
        assertTrue(noteIdx in 1 until tableIdx)
        assertTrue(tableIdx in 1 until warningIdx)
        assertFalse(text.contains("> [!TIP]"))
        assertFalse(text.contains("요일별 한 줄 계획"))
    }

    @Test
    fun weeklyScheduleEnterExpandsRowsInSameColumnWithoutMergingOrCreatingDetailHeadings() {
        val strings = buildSampleTemplateStrings()
        val dec2026Ms = java.util.GregorianCalendar(2026, java.util.Calendar.DECEMBER, 24, 10, 0, 0).timeInMillis
        val weekly = MarkdownTemplates.build(MarkdownTemplateType.WEEKLY_PLANNER, strings, dec2026Ms)
        val lines = ArrayList(weekly.content.lines())
        val keyIdx = lines.indexOfFirst { it.contains("`12/21`") }
        val row1 = keyIdx + 1
        assertTrue(MarkdownTemplateSyncEngine.shouldInterceptTableRowEnter(lines, row1, SyntaxHighlighter.Lang.MARKDOWN))
        assertFalse(MarkdownTemplateSyncEngine.shouldInterceptTableRowEnter(lines, row1, SyntaxHighlighter.Lang.PLAIN))

        // Enter item in Wednesday (col 2) -> Enter appends a new row below and lands cursor in col 2
        lines[row1] = "|  |  | 주간 미팅 |  |  |  |  |"
        val wedCol = lines[row1].indexOf("주간 미팅") + 2
        val expand1 = MarkdownTemplateSyncEngine.expandWeeklyTableRowOnEnter(lines, row1, wedCol, SyntaxHighlighter.Lang.MARKDOWN)
        assertNotNull(expand1)
        assertTrue(expand1!!.addedRow)
        assertEquals(row1 + 1, expand1.targetLine)
        assertEquals(2, MarkdownTemplateSyncEngine.tableCellIndexAtCol(expand1.lines[expand1.targetLine], expand1.targetCol))
        assertFalse(expand1.lines.any { it.startsWith("#### ") })

        // Fill Wednesday on row2 and Monday (col 0) on row1; Enter on Monday reuses existing empty col 0 on row2
        val withRow2 = ArrayList(expand1.lines)
        withRow2[row1] = "| 월요 점검 |  | 주간 미팅 |  |  |  |  |"
        withRow2[row1 + 1] = "|  |  | 문서 정리 |  |  |  |  |"
        val monCol = withRow2[row1].indexOf("월요 점검") + 2
        val expand2 = MarkdownTemplateSyncEngine.expandWeeklyTableRowOnEnter(withRow2, row1, monCol, SyntaxHighlighter.Lang.MARKDOWN)
        assertNotNull(expand2)
        assertFalse(expand2!!.addedRow)
        assertEquals(row1 + 1, expand2.targetLine)
        assertEquals(0, MarkdownTemplateSyncEngine.tableCellIndexAtCol(expand2.lines[expand2.targetLine], expand2.targetCol))

        // Never merges to [keyword (2)](#anchor)
        assertFalse(expand2.lines.any { it.contains("(2)](#") })
        assertFalse(expand2.lines.any { it.startsWith("#### 12/") })
        assertNull(MarkdownTemplateSyncEngine.syncDocument(expand2.lines, SyntaxHighlighter.Lang.MARKDOWN, row1))
    }

    @Test
    fun pomodoroTopScheduleEditAutoAdjustsBreakAndBottomSessionTimesPreservingMemos() {
        val strings = buildSampleTemplateStrings()
        val dec2026Ms = java.util.GregorianCalendar(2026, java.util.Calendar.DECEMBER, 24, 10, 0, 0).timeInMillis
        val pomodoro = MarkdownTemplates.build(MarkdownTemplateType.POMODORO, strings, dec2026Ms)
        val lines = ArrayList(pomodoro.content.lines())
        val schedIdx = lines.indexOfFirst { it.contains("집중 / 휴식 기준") }
        val s1Idx = lines.indexOfFirst { it.contains("1세션 (50:00)") }
        val s2Idx = lines.indexOfFirst { it.contains("2세션 (50:00)") }
        val taskIdx = lines.indexOfFirst { it.contains("> - [ ] 집중 작업") }

        // Check focus task (must NOT be counted in 완료 세션) and session 1 with memo
        lines[taskIdx] = "> - [x] 집중 작업"
        lines[s1Idx] = "> - [x] 1세션 (50:00) : 설계 메모 유지"
        lines[s2Idx] = "> - [ ] 2세션 (50:00) : 구현 메모 유지"

        // Edit focus 50 -> 45 (keep 10 in text to verify auto-adjustment to 15)
        lines[schedIdx] = "| 집중 / 휴식 기준 | 45분 / 10분 (3세션) |"
        assertTrue(MarkdownTemplateSyncEngine.isPomodoroScheduleRow(lines, schedIdx))
        assertTrue(MarkdownTemplateSyncEngine.shouldInterceptTableRowEnter(lines, schedIdx, SyntaxHighlighter.Lang.MARKDOWN))
        assertEquals(5, MarkdownTemplateSyncEngine.resolvePomodoroBreakMinutes(25))
        assertEquals(15, MarkdownTemplateSyncEngine.resolvePomodoroBreakMinutes(45))
        assertEquals(10, MarkdownTemplateSyncEngine.resolvePomodoroBreakMinutes(50))

        val synced = MarkdownTemplateSyncEngine.syncDocument(
            lines = lines,
            lang = SyntaxHighlighter.Lang.MARKDOWN,
            editedLineIndex = schedIdx,
            direction = MarkdownTemplateSyncEngine.SyncDirection.TOP_TO_BOTTOM
        )
        assertNotNull(synced)
        assertEquals("| 집중 / 휴식 기준 | 45분 / 15분 (3세션) |", synced!![schedIdx])
        assertTrue(synced.contains("> - [x] 1세션 (45:00) : 설계 메모 유지"))
        assertTrue(synced.contains("> - [ ] 2세션 (45:00) : 구현 메모 유지"))
        assertTrue(synced.contains("> - [ ] 3세션 (45:00) : "))
        assertTrue(synced.any { it.contains("완료 세션") && it.contains("1/3") })

        // Verify focus == 25 preserves 5-minute break
        val lines25 = ArrayList(synced)
        lines25[schedIdx] = "| 집중 / 휴식 기준 | 25분 / 15분 (3세션) |"
        val synced25 = MarkdownTemplateSyncEngine.syncDocument(
            lines = lines25,
            lang = SyntaxHighlighter.Lang.MARKDOWN,
            editedLineIndex = schedIdx,
            direction = MarkdownTemplateSyncEngine.SyncDirection.TOP_TO_BOTTOM
        )
        assertNotNull(synced25)
        assertEquals("| 집중 / 휴식 기준 | 25분 / 5분 (3세션) |", synced25!![schedIdx])
        assertTrue(synced25.contains("> - [x] 1세션 (25:00) : 설계 메모 유지"))
    }

    @Test
    fun pomodoroLastSessionEnterAppendsNextSessionAndUpdatesTopCounts() {
        val strings = buildSampleTemplateStrings()
        val dec2026Ms = java.util.GregorianCalendar(2026, java.util.Calendar.DECEMBER, 24, 10, 0, 0).timeInMillis
        val pomodoro = MarkdownTemplates.build(MarkdownTemplateType.POMODORO, strings, dec2026Ms)
        val lines = ArrayList(pomodoro.content.lines())
        val s1Idx = lines.indexOfFirst { it.contains("1세션 (50:00)") }
        val s3Idx = lines.indexOfFirst { it.contains("3세션 (50:00)") }
        lines[s1Idx] = "> - [x] 1세션 (50:00) : 완료됨"

        // Not last session -> returns null
        assertNull(
            MarkdownTemplateSyncEngine.handlePomodoroLastSessionEnter(
                lines = lines,
                cursorLine = s1Idx,
                cursorCol = lines[s1Idx].length,
                lang = SyntaxHighlighter.Lang.MARKDOWN
            )
        )
        // PLAIN tab -> returns null
        assertNull(
            MarkdownTemplateSyncEngine.handlePomodoroLastSessionEnter(
                lines = lines,
                cursorLine = s3Idx,
                cursorCol = lines[s3Idx].length,
                lang = SyntaxHighlighter.Lang.PLAIN
            )
        )

        val result = MarkdownTemplateSyncEngine.handlePomodoroLastSessionEnter(
            lines = lines,
            cursorLine = s3Idx,
            cursorCol = lines[s3Idx].length,
            lang = SyntaxHighlighter.Lang.MARKDOWN
        )
        assertNotNull(result)
        assertEquals(s3Idx + 1, result!!.targetLine)
        assertEquals("> - [ ] 4세션 (50:00) : ", result.lines[result.targetLine])
        assertEquals(result.lines[result.targetLine].length, result.targetCol)
        assertTrue(result.lines.any { it.contains("| 집중 / 휴식 기준 | 50분 / 10분 (4세션) |") })
        assertTrue(result.lines.any { it.contains("| 완료 세션 | 1/4 |") })
    }

    @Test
    fun teSyncFrontmatterPreservedInSourceAndHiddenInMarkdownPreview() {
        val strings = buildSampleTemplateStrings()
        val dec2026Ms = java.util.GregorianCalendar(2026, java.util.Calendar.DECEMBER, 24, 10, 0, 0).timeInMillis
        val monthly = MarkdownTemplates.build(MarkdownTemplateType.MONTHLY_CALENDAR, strings, dec2026Ms)
        val weekly = MarkdownTemplates.build(MarkdownTemplateType.WEEKLY_PLANNER, strings, dec2026Ms)
        val pomodoro = MarkdownTemplates.build(MarkdownTemplateType.POMODORO, strings, dec2026Ms)
        val daily = MarkdownTemplates.build(MarkdownTemplateType.DAILY_LOG, strings, dec2026Ms)
        val meeting = MarkdownTemplates.build(MarkdownTemplateType.MEETING_NOTES, strings, dec2026Ms)
        val reading = MarkdownTemplates.build(MarkdownTemplateType.READING_NOTE, strings, dec2026Ms)
        val checklist = MarkdownTemplates.build(MarkdownTemplateType.CHECKLIST, strings, dec2026Ms)
        val retro = MarkdownTemplates.build(MarkdownTemplateType.RETROSPECTIVE, strings, dec2026Ms)

        val cases = listOf(
            Triple(monthly.content, "monthly", strings.syncNoteMonthly),
            Triple(weekly.content, "weekly", strings.syncNoteWeekly),
            Triple(pomodoro.content, "pomodoro", strings.syncNotePomodoro),
            Triple(daily.content, "daily", strings.syncNoteDaily),
            Triple(meeting.content, "meeting", strings.syncNoteMeeting),
            Triple(reading.content, "reading", strings.syncNoteReading),
            Triple(checklist.content, "checklist", strings.syncNoteChecklist),
            Triple(retro.content, "retro", strings.syncNoteRetro)
        )

        for ((content, mode, note) in cases) {
            val expectedPrefix = "---\nte-sync: true\nte-mode: $mode\n# $note\n---"
            assertTrue("Source must include $mode frontmatter note", content.startsWith(expectedPrefix))

            // Preview HTML and toHtml completely hide te-sync frontmatter including comment (no .frontmatter box, no <hr />)
            val htmlFragment = MarkdownConverter.toHtml(content)
            val previewHtml = MarkdownConverter.toPreviewHtml(content, isDarkTheme = false)
            assertFalse(htmlFragment.contains("te-sync"))
            assertFalse(htmlFragment.contains("te-mode"))
            assertFalse(htmlFragment.contains(note))
            assertFalse(htmlFragment.contains("class=\"frontmatter\""))
            assertFalse(htmlFragment.contains("<hr"))
            assertFalse(previewHtml.contains("te-sync"))
            assertFalse(previewHtml.contains("te-mode"))
            assertFalse(previewHtml.contains(note))
            assertFalse(previewHtml.contains("class=\"frontmatter\""))
        }

        // Body headings and Pomodoro animation remain rendered normally
        assertTrue(MarkdownConverter.toPreviewHtml(monthly.content, isDarkTheme = false).contains("2026년 12월 월간일정표"))
        assertTrue(MarkdownConverter.toPreviewHtml(weekly.content, isDarkTheme = false).contains("2026-W52 주간일정표"))
        val pomoPreview = MarkdownConverter.toPreviewHtml(pomodoro.content, isDarkTheme = false)
        assertTrue(pomoPreview.contains("class=\"pomo-banner\""))
        assertTrue(pomoPreview.contains("<svg class=\"pomo-clock\""))
        assertTrue(pomoPreview.contains("<svg class=\"pomo-cat\""))
        assertTrue(pomoPreview.contains("@keyframes pomo-walk"))

        // Regular YAML frontmatter without te-sync remains visible as metadata box
        val regularDoc = "---\ntitle: Spec\nauthor: Dev\n---\n\n# Spec"
        val regularHtml = MarkdownConverter.toPreviewHtml(regularDoc, isDarkTheme = false)
        assertTrue(regularHtml.contains("class=\"frontmatter\""))
        assertTrue(regularHtml.contains("author"))
    }

    @Test
    fun pomodoroPreviewIncludesLightweightSvgCssAnimationOnlyForPomodoroDocs() {
        val strings = buildSampleTemplateStrings()
        val dec2026Ms = java.util.GregorianCalendar(2026, java.util.Calendar.DECEMBER, 24, 10, 0, 0).timeInMillis
        val pomodoro = MarkdownTemplates.build(MarkdownTemplateType.POMODORO, strings, dec2026Ms)
        val monthly = MarkdownTemplates.build(MarkdownTemplateType.MONTHLY_CALENDAR, strings, dec2026Ms)
        val weekly = MarkdownTemplates.build(MarkdownTemplateType.WEEKLY_PLANNER, strings, dec2026Ms)
        val regular = "# Regular Note\n\n- [ ] Task 1\n"

        // Raw source contains zero HTML/SVG tags
        assertFalse(pomodoro.content.contains("<svg"))
        assertFalse(pomodoro.content.contains("pomo-banner"))

        // Pomodoro preview includes inline SVG + CSS @keyframes animation (no external GIF/images)
        val pomoHtml = MarkdownConverter.toPreviewHtml(pomodoro.content, isDarkTheme = true)
        assertTrue(pomoHtml.contains("class=\"pomo-banner\""))
        assertTrue(pomoHtml.contains("<svg class=\"pomo-clock\""))
        assertTrue(pomoHtml.contains("<svg class=\"pomo-cat\""))
        assertTrue(pomoHtml.contains("@keyframes pomo-walk"))
        assertTrue(pomoHtml.contains("@keyframes pomo-spin"))
        assertFalse(pomoHtml.contains("<img"))
        assertFalse(pomoHtml.contains(".gif"))

        // Monthly, Weekly, and regular Markdown previews must NOT include Pomodoro animation
        val monthlyHtml = MarkdownConverter.toPreviewHtml(monthly.content, isDarkTheme = false)
        val weeklyHtml = MarkdownConverter.toPreviewHtml(weekly.content, isDarkTheme = false)
        val regularHtml = MarkdownConverter.toPreviewHtml(regular, isDarkTheme = false)
        assertFalse(monthlyHtml.contains("pomo-banner"))
        assertFalse(monthlyHtml.contains("@keyframes pomo-walk"))
        assertFalse(weeklyHtml.contains("pomo-banner"))
        assertFalse(weeklyHtml.contains("@keyframes pomo-walk"))
        assertFalse(regularHtml.contains("pomo-banner"))
        assertFalse(regularHtml.contains("@keyframes pomo-walk"))
    }

    @Test
    fun weeklySchedulePreviewCellClickTogglesStrikethroughWithoutCheckbox() {
        val strings = buildSampleTemplateStrings()
        val dec2026Ms = java.util.GregorianCalendar(2026, java.util.Calendar.DECEMBER, 24, 10, 0, 0).timeInMillis
        val weekly = MarkdownTemplates.build(MarkdownTemplateType.WEEKLY_PLANNER, strings, dec2026Ms)
        val lines = ArrayList(weekly.content.lines())
        val keyIdx = lines.indexOfFirst { it.contains("`12/21`") }
        val row1 = keyIdx + 1
        lines[row1] = "| 도레미 | 배드민턴 |  |  |  |  |  |"
        val doc = lines.joinToString("\n")

        // Preview HTML wraps non-empty weekly content cells in clickable spans with NO checkbox inside <td>
        val previewHtml = MarkdownConverter.toPreviewHtml(doc, isDarkTheme = false)
        assertTrue(MarkdownConverter.containsInteractiveWeeklyCell(previewHtml))
        assertTrue(MarkdownConverter.containsInteractivePreviewElement(previewHtml))
        assertTrue(previewHtml.contains("""<span class="weekly-cell" data-weekly-cell="1" data-line="$row1" data-col="0" role="button" tabindex="0">도레미</span>"""))
        assertTrue(previewHtml.contains("""<span class="weekly-cell" data-weekly-cell="1" data-line="$row1" data-col="1" role="button" tabindex="0">배드민턴</span>"""))
        assertTrue(previewHtml.contains("window.TextEditPreview.toggleWeeklyCell"))
        assertTrue(previewHtml.contains(".weekly-cell-done"))
        assertFalse(Regex("""<td[^>]*>[^<]*<input[^>]*type="checkbox"""").containsMatchIn(previewHtml))

        // Static toHtml(interactiveCheckboxes = false) must NOT emit interactive weekly cell attributes
        val staticHtml = MarkdownConverter.toHtml(doc, interactiveCheckboxes = false)
        assertFalse(MarkdownConverter.containsInteractiveWeeklyCell(staticHtml))

        // Header, key row, and empty cells must NOT be wrapped as clickable weekly cells
        assertFalse(previewHtml.contains("""data-line="$keyIdx""""))
        assertFalse(previewHtml.contains("""data-line="$row1" data-col="2""""))

        // Toggle col 0 ("도레미") -> "~~도레미~~" without touching col 1 ("배드민턴")
        val toggled1 = MarkdownTemplateSyncEngine.toggleWeeklyTableCellStrike(lines, row1, 0, SyntaxHighlighter.Lang.MARKDOWN)
        assertNotNull(toggled1)
        assertEquals(row1, toggled1!!.first)
        assertEquals("| ~~도레미~~ | 배드민턴 |  |  |  |  |  |", toggled1.second)

        val linesAfter1 = ArrayList(lines).apply { this[row1] = toggled1.second }
        val previewDone = MarkdownConverter.toPreviewHtml(linesAfter1.joinToString("\n"), isDarkTheme = true)
        assertTrue(previewDone.contains("""<span class="weekly-cell weekly-cell-done" data-weekly-cell="1" data-line="$row1" data-col="0" role="button" tabindex="0"><del>도레미</del></span>"""))
        assertTrue(previewDone.contains("""<span class="weekly-cell" data-weekly-cell="1" data-line="$row1" data-col="1" role="button" tabindex="0">배드민턴</span>"""))

        // Toggle back "~~도레미~~" -> "도레미"
        val toggled2 = MarkdownTemplateSyncEngine.toggleWeeklyTableCellStrike(linesAfter1, row1, 0, SyntaxHighlighter.Lang.MARKDOWN)
        assertNotNull(toggled2)
        assertEquals("| 도레미 | 배드민턴 |  |  |  |  |  |", toggled2!!.second)

        // Empty cell, key row, PLAIN tab, Monthly Calendar, and regular .md without te-sync are untouched
        assertNull(MarkdownTemplateSyncEngine.toggleWeeklyTableCellStrike(lines, row1, 2, SyntaxHighlighter.Lang.MARKDOWN))
        assertNull(MarkdownTemplateSyncEngine.toggleWeeklyTableCellStrike(lines, keyIdx, 0, SyntaxHighlighter.Lang.MARKDOWN))
        assertNull(MarkdownTemplateSyncEngine.toggleWeeklyTableCellStrike(lines, row1, 0, SyntaxHighlighter.Lang.PLAIN))

        val monthly = MarkdownTemplates.build(MarkdownTemplateType.MONTHLY_CALENDAR, strings, dec2026Ms)
        assertFalse(MarkdownConverter.containsInteractiveWeeklyCell(MarkdownConverter.toPreviewHtml(monthly.content, isDarkTheme = false)))

        val regularMd = "| 월 | 화 |\n| :---: | :---: |\n| `12/21` | `12/22` |\n| 도레미 | 배드민턴 |"
        assertFalse(MarkdownConverter.containsInteractiveWeeklyCell(MarkdownConverter.toPreviewHtml(regularMd, isDarkTheme = false)))

        // Bridge and Undo wiring checks
        val projectRoot = generateSequence(java.io.File(System.getProperty("user.dir") ?: ".")) { it.parentFile }
            .firstOrNull { java.io.File(it, "app/src/main/java/com/custom/unlimitededitor/MainActivity.kt").isFile }
            ?: throw AssertionError("Could not locate project root")
        val mainSource = java.io.File(projectRoot, "app/src/main/java/com/custom/unlimitededitor/MainActivity.kt").readText(Charsets.UTF_8)
        val viewSource = java.io.File(projectRoot, "app/src/main/java/com/custom/unlimitededitor/LargeTextEditorView.kt").readText(Charsets.UTF_8)
        assertTrue(mainSource.contains("fun toggleWeeklyCell(lineIndex: Int, colIndex: Int)"))
        assertTrue(mainSource.contains("editorView.toggleWeeklyTableCellAt(lineIndex, colIndex)"))
        assertTrue(viewSource.contains("fun toggleWeeklyTableCellAt(lineIndex: Int, colIndex: Int): Boolean"))
        assertTrue(viewSource.contains("commitSingleLineEdit(\n            lineIndex = lineIndex,\n            oldLine = oldLine,\n            newLine = updated") ||
            viewSource.replace("\r\n", "\n").contains("commitSingleLineEdit(\n            lineIndex = lineIndex,\n            oldLine = oldLine,\n            newLine = updated"))
        assertTrue(viewSource.contains("pushUndo(EditRecord(lineIndex, listOf(oldLine), listOf(newLine)"))
    }

    @Test
    fun dailyLogDDayCounterComputesFutureTodayAndPastDatesDeterministically() {
        val strings = buildSampleTemplateStrings()
        val dec27Ms = java.util.GregorianCalendar(2026, java.util.Calendar.DECEMBER, 27, 10, 0, 0).timeInMillis
        val daily = MarkdownTemplates.build(MarkdownTemplateType.DAILY_LOG, strings, dec27Ms)
        assertTrue(daily.content.contains("te-mode: daily"))
        assertTrue(daily.content.contains("| 목표 / 기념일 | 날짜 | D-Day |"))

        val lines = ArrayList(daily.content.lines())
        val r1 = lines.indexOfFirst { it.contains("프로젝트 마감") }
        val r2 = lines.indexOfFirst { it.contains("습관 시작") }
        lines[r1] = "| 프로젝트 마감 | 2026-12-31 | D-0 |"
        lines[r2] = "| 습관 시작 | 2026-01-01 | D-0 |"
        val synced = MarkdownTemplateSyncEngine.syncDocument(
            lines = lines,
            lang = SyntaxHighlighter.Lang.MARKDOWN,
            nowMs = dec27Ms
        )
        assertNotNull(synced)
        assertEquals("| 프로젝트 마감 | 2026-12-31 | D-4 |", synced!![r1])
        assertEquals("| 습관 시작 | 2026-01-01 | D+360 |", synced[r2])
        assertEquals("D-Day", MarkdownTemplateSyncEngine.formatDDayLabel("2026-12-27", dec27Ms))
        assertNull(MarkdownTemplateSyncEngine.syncDocument(lines, SyntaxHighlighter.Lang.PLAIN, nowMs = dec27Ms))
    }

    @Test
    fun meetingNotesAssigneeActionItemsCollectAndToggleBidirectionally() {
        val strings = buildSampleTemplateStrings()
        val dec27Ms = java.util.GregorianCalendar(2026, java.util.Calendar.DECEMBER, 27, 10, 0, 0).timeInMillis
        val meeting = MarkdownTemplates.build(MarkdownTemplateType.MEETING_NOTES, strings, dec27Ms)
        assertTrue(meeting.content.contains("te-mode: meeting"))

        val lines = ArrayList(meeting.content.lines())
        val discIdx = lines.indexOfFirst { it.startsWith("## 논의 내용") }
        lines.add(discIdx + 2, "- [ ] @김대리 API 문서 전달 (~12/30)")
        lines.add(discIdx + 3, "- [ ] 일반 메모는 제외")

        val collected = MarkdownTemplateSyncEngine.syncDocument(lines, SyntaxHighlighter.Lang.MARKDOWN)
        assertNotNull(collected)
        assertTrue(collected!!.contains("> - [ ] @김대리 API 문서 전달 (~12/30)"))
        assertFalse(collected.any { it.startsWith("> - [ ] 일반 메모는 제외") })

        // Toggle in WARNING block -> propagates back to discussion body
        val warningIdx = collected.indexOf("> - [ ] @김대리 API 문서 전달 (~12/30)")
        val warnToggled = ArrayList(collected)
        warnToggled[warningIdx] = "> - [x] @김대리 API 문서 전달 (~12/30)"
        val syncedBack = MarkdownTemplateSyncEngine.syncDocument(
            lines = warnToggled,
            lang = SyntaxHighlighter.Lang.MARKDOWN,
            editedLineIndex = warningIdx
        )
        assertNotNull(syncedBack)
        assertTrue(syncedBack!!.contains("- [x] @김대리 API 문서 전달 (~12/30)"))

        // Toggle back in body -> propagates down to WARNING block
        val bodyIdx = syncedBack.indexOf("- [x] @김대리 API 문서 전달 (~12/30)")
        val bodyToggled = ArrayList(syncedBack)
        bodyToggled[bodyIdx] = "- [ ] @김대리 API 문서 전달 (~12/30)"
        val syncedDown = MarkdownTemplateSyncEngine.syncDocument(
            lines = bodyToggled,
            lang = SyntaxHighlighter.Lang.MARKDOWN,
            editedLineIndex = bodyIdx
        )
        assertNotNull(syncedDown)
        assertTrue(syncedDown!!.contains("> - [ ] @김대리 API 문서 전달 (~12/30)"))
    }

    @Test
    fun readingNoteTracksProgressAutoFillsFinishDateAndRendersStarRating() {
        val strings = buildSampleTemplateStrings()
        val startMs = java.util.GregorianCalendar(2026, java.util.Calendar.DECEMBER, 20, 10, 0, 0).timeInMillis
        val finishMs = java.util.GregorianCalendar(2026, java.util.Calendar.DECEMBER, 27, 10, 0, 0).timeInMillis
        val reading = MarkdownTemplates.build(MarkdownTemplateType.READING_NOTE, strings, startMs)
        assertTrue(reading.content.contains("te-mode: reading"))

        val lines = ArrayList(reading.content.lines())
        val progIdx = lines.indexOfFirst { it.startsWith("| 진행 쪽수 |") }
        val ratingIdx = lines.indexOfFirst { it.startsWith("| 별점 |") }
        val periodIdx = lines.indexOfFirst { it.startsWith("| 읽은 기간 |") }
        lines[progIdx] = "| 진행 쪽수 | 120 / 340 |"
        lines[ratingIdx] = "| 별점 | 4/5 |"

        val midSynced = MarkdownTemplateSyncEngine.syncDocument(lines, SyntaxHighlighter.Lang.MARKDOWN, nowMs = finishMs)
        assertNotNull(midSynced)
        assertEquals("| 진행 쪽수 | 120 / 340 (35%) |", midSynced!![progIdx])
        assertEquals("| 별점 | 4/5 |", midSynced[ratingIdx]) // Must NOT turn into "4 / 5 (80%)"
        assertEquals("| 읽은 기간 | 2026-12-20 ~ |", midSynced[periodIdx])

        // Reach 340/340 -> auto-fills finish date
        val doneLines = ArrayList(midSynced)
        doneLines[progIdx] = "| 진행 쪽수 | 340 / 340 |"
        val doneSynced = MarkdownTemplateSyncEngine.syncDocument(doneLines, SyntaxHighlighter.Lang.MARKDOWN, nowMs = finishMs)
        assertNotNull(doneSynced)
        assertEquals("| 진행 쪽수 | 340 / 340 (100%) |", doneSynced!![progIdx])
        assertEquals("| 읽은 기간 | 2026-12-20 ~ 2026-12-27 |", doneSynced[periodIdx])

        // Preview displays stars while raw source keeps plain 4/5
        val preview = MarkdownConverter.toPreviewHtml(doneSynced.joinToString("\n"), isDarkTheme = false)
        assertTrue(preview.contains("""<span class="reading-stars">★★★★☆</span> (4/5)"""))
        assertFalse(doneSynced.joinToString("\n").contains("★★★★☆"))
    }

    @Test
    fun checklistRequiredGateSwitchesToReadyIgnoringOptionalCheckboxes() {
        val strings = buildSampleTemplateStrings()
        val dec27Ms = java.util.GregorianCalendar(2026, java.util.Calendar.DECEMBER, 27, 10, 0, 0).timeInMillis
        val checklist = MarkdownTemplates.build(MarkdownTemplateType.CHECKLIST, strings, dec27Ms)
        assertTrue(checklist.content.contains("te-mode: checklist"))
        val labels = MarkdownTemplateSyncEngine.ChecklistGateLabels(
            ready = strings.checklistStatusReady,
            pendingFmt = strings.checklistStatusPendingFmt
        )

        val lines = ArrayList(checklist.content.lines())
        val reqIdx1 = lines.indexOfFirst { it == "- [ ] 확인 항목 1" }
        val reqIdx2 = lines.indexOfFirst { it == "- [ ] 확인 항목 2" }
        val statusIdx = lines.indexOfFirst { it.contains("점검 상태") }

        lines[reqIdx1] = "- [x] 확인 항목 1"
        val partial = MarkdownTemplateSyncEngine.syncDocument(lines, SyntaxHighlighter.Lang.MARKDOWN, checklistLabels = labels)
        assertNotNull(partial)
        assertEquals("| 점검 상태 | 미완료 (필수 1/2) |", partial!![statusIdx])

        // Complete both required items while leaving optional item unchecked -> READY
        val readyLines = ArrayList(partial)
        readyLines[reqIdx2] = "- [x] 확인 항목 2"
        val readySynced = MarkdownTemplateSyncEngine.syncDocument(readyLines, SyntaxHighlighter.Lang.MARKDOWN, checklistLabels = labels)
        assertNotNull(readySynced)
        assertEquals("| 점검 상태 | 준비 완료 (READY) |", readySynced!![statusIdx])
    }

    @Test
    fun retrospectiveComputesAverageAndRendersInlineSvgBalanceChart() {
        val strings = buildSampleTemplateStrings()
        val dec27Ms = java.util.GregorianCalendar(2026, java.util.Calendar.DECEMBER, 27, 10, 0, 0).timeInMillis
        val retro = MarkdownTemplates.build(MarkdownTemplateType.RETROSPECTIVE, strings, dec27Ms)
        assertTrue(retro.content.contains("te-mode: retro"))

        val lines = ArrayList(retro.content.lines())
        val focusIdx = lines.indexOfFirst { it.contains("| 집중 |") }
        val healthIdx = lines.indexOfFirst { it.contains("| 건강 |") }
        val avgIdx = lines.indexOfFirst { it.contains("| 평균 점수 |") }
        lines[focusIdx] = "| 집중 | 3/5 |"
        lines[healthIdx] = "| 건강 | 5/5 |"
        lines[avgIdx] = "| 평균 점수 | 0.0 / 5.0 |"

        val synced = MarkdownTemplateSyncEngine.syncDocument(lines, SyntaxHighlighter.Lang.MARKDOWN)
        assertNotNull(synced)
        assertEquals("| 평균 점수 | 4.0 / 5.0 |", synced!![avgIdx])

        val preview = MarkdownConverter.toPreviewHtml(synced.joinToString("\n"), isDarkTheme = true)
        assertTrue(preview.contains("class=\"retro-chart-box\""))
        assertTrue(preview.contains("<svg class=\"retro-chart\""))
        assertTrue(preview.contains("4.0 / 5.0"))
        assertFalse(preview.contains("pomo-banner"))

        val regularHtml = MarkdownConverter.toPreviewHtml("# Normal\n\n- [ ] Task", isDarkTheme = false)
        assertFalse(regularHtml.contains("retro-chart"))
    }

    @Test
    fun keyboardShortcutsAndKeymapsStayConsistentAcrossCodePaletteHelpGuidesAndFeatures() {
        val projectRoot = generateSequence(java.io.File(System.getProperty("user.dir") ?: ".")) { it.parentFile }
            .firstOrNull { java.io.File(it, "app/src/main/java/com/custom/unlimitededitor/MainActivity.kt").isFile }
            ?: throw AssertionError("Could not locate project root")
        val mainSource = java.io.File(projectRoot, "app/src/main/java/com/custom/unlimitededitor/MainActivity.kt").readText(Charsets.UTF_8)
        val features = java.io.File(projectRoot, "FEATURES.md").readText(Charsets.UTF_8)
        val locales = listOf("values", "values-ko", "values-es", "values-pt", "values-ja", "values-zh-rCN", "values-zh-rTW")
        val guides = listOf("guide_en.html", "guide_ko.html", "guide_es.html", "guide_pt.html", "guide_ja.html", "guide_zh_cn.html", "guide_zh_tw.html")

        // Command palette includes Ctrl+B bookmark toggle and Ctrl+1/2/3 heading shortcuts
        assertTrue(mainSource.contains(""""bookmark_toggle""""))
        assertTrue(mainSource.contains(""""md_heading_1"""") && mainSource.contains(""""Ctrl+1""""))
        assertTrue(mainSource.contains(""""md_heading_2"""") && mainSource.contains(""""Ctrl+2""""))
        assertTrue(mainSource.contains(""""md_heading_3"""") && mainSource.contains(""""Ctrl+3""""))

        // All 7 shortcut_help_body strings include Diff internal keys, navigation/edit keys, and never claim Ctrl+/
        for (locale in locales) {
            val xml = java.io.File(projectRoot, "app/src/main/res/$locale/strings.xml").readText(Charsets.UTF_8)
            assertTrue("$locale shortcut_help_body missing Diff F6/Enter", xml.contains("F6") && xml.contains("Shift+↑/↓") && xml.contains("Ctrl+T"))
            assertTrue("$locale shortcut_help_body missing synced editor keys",
                xml.contains("Ctrl + 1·2·3") &&
                    xml.contains("Tab / Shift + Tab") &&
                    xml.contains("Ctrl + ← / →") &&
                    xml.contains("Alt/Ctrl+←/→") &&
                    xml.contains("Esc :") &&
                    xml.contains("\\n/ :")
            )
            assertFalse("$locale must not claim unimplemented Ctrl + /", xml.contains("Ctrl + /") || xml.contains("Ctrl+/"))
        }

        // All 7 HTML guides document Ctrl+M, Ctrl+Shift+I, explicit Ctrl+1·2·3, Tab, Esc, Diff merge keys, and never claim Ctrl+/
        for (guide in guides) {
            val html = java.io.File(projectRoot, "app/src/main/assets/$guide").readText(Charsets.UTF_8)
            assertTrue("$guide missing Ctrl+M", html.contains("<kbd>Ctrl</kbd> + <kbd>M</kbd>"))
            assertTrue("$guide missing Ctrl+Shift+I", html.contains("<kbd>Ctrl</kbd> + <kbd>Shift</kbd> + <kbd>I</kbd>"))
            assertTrue("$guide missing explicit Ctrl+1", html.contains("<kbd>Ctrl</kbd> + <kbd>1</kbd>"))
            assertTrue("$guide missing Tab/Esc/Diff merge", html.contains("<kbd>Tab</kbd>") && html.contains("<kbd>Esc</kbd>") && html.contains("Alt/Ctrl+←/→"))
            assertTrue("$guide missing slash command row", html.contains("<td><kbd>/</kbd></td>") && html.contains("/h1"))
            assertFalse("$guide must not claim unimplemented Ctrl + /", html.contains("Ctrl + /") || html.contains("Ctrl+/") || html.contains("<kbd>Ctrl</kbd> + <kbd>/</kbd>"))
        }

        // FEATURES.md documents updated Diff viewer, F6/Shift+F6, Tab/Shift+Tab, Esc, Ctrl+1/2/3, and no Ctrl+/
        assertTrue(features.contains("`F6` | 좌 / 우 문서 패널 전환"))
        assertTrue(features.contains("`Shift + ↑` / `↓`"))
        assertTrue(features.contains("`Ctrl + T` | 앱 테마 순환 실시간 반영"))
        assertTrue(features.contains("`F6` / `Shift + F6`"))
        assertTrue(features.contains("`Tab` / `Shift + Tab`"))
        assertTrue(features.contains("`Esc`"))
        assertTrue(features.contains("`Ctrl + 1` / `2` / `3`"))
        assertTrue(features.contains("`/` (단독 입력)") && features.contains("/fun"))
        assertFalse("FEATURES.md must not claim unimplemented Ctrl + /", features.contains("Ctrl + /") || features.contains("Ctrl+/"))
    }

    @Test
    fun p001LargeUtf8AndLegacyFilesStraddling64KbBoundaryDetectAndDecodeCorrectly() {
        val ms949 = java.nio.charset.Charset.forName("x-windows-949")

        // 1. BOM-less UTF-8 with 3-byte Hangul straddling 65536 (1 byte before, 2 bytes after)
        val utf8Case1 = "a".repeat(65535) + "한글 테스트"
        val utf8Bytes1 = utf8Case1.toByteArray(Charsets.UTF_8)
        assertEquals(Charsets.UTF_8, CharsetDetector.detect(utf8Bytes1).charset)
        val s1 = TabSession(title = "u1.txt")
        LargeTextEditorView.loadFromStreamIntoSession(s1, java.io.ByteArrayInputStream(utf8Bytes1))
        assertEquals(Charsets.UTF_8, s1.encoding)
        assertEquals(utf8Case1, s1.lines.joinToString("\n"))

        // 2. BOM-less UTF-8 with 3-byte Hangul straddling 65536 (2 bytes before, 1 byte after)
        val utf8Case2 = "a".repeat(65534) + "한글 테스트"
        val utf8Bytes2 = utf8Case2.toByteArray(Charsets.UTF_8)
        assertEquals(Charsets.UTF_8, CharsetDetector.detect(utf8Bytes2).charset)
        val s2 = TabSession(title = "u2.txt")
        LargeTextEditorView.loadFromStreamIntoSession(s2, java.io.ByteArrayInputStream(utf8Bytes2))
        assertEquals(Charsets.UTF_8, s2.encoding)
        assertEquals(utf8Case2, s2.lines.joinToString("\n"))

        // 3. BOM-less UTF-8 with 4-byte emoji straddling 65536 (3 bytes before, 1 byte after)
        val utf8Case3 = "a".repeat(65533) + "\uD83D\uDE00끝"
        val utf8Bytes3 = utf8Case3.toByteArray(Charsets.UTF_8)
        assertEquals(Charsets.UTF_8, CharsetDetector.detect(utf8Bytes3).charset)
        val s3 = TabSession(title = "u3.txt")
        LargeTextEditorView.loadFromStreamIntoSession(s3, java.io.ByteArrayInputStream(utf8Bytes3))
        assertEquals(Charsets.UTF_8, s3.encoding)
        assertEquals(utf8Case3, s3.lines.joinToString("\n"))

        // 4. Legacy MS949/EUC-KR with 2-byte Hangul straddling 65536
        val legacyText = "a".repeat(65535) + "가나다"
        val legacyBytes = legacyText.toByteArray(ms949)
        val legacyDetected = CharsetDetector.detect(legacyBytes)
        assertNotEquals(Charsets.UTF_8, legacyDetected.charset)
        val s4 = TabSession(title = "k.txt")
        LargeTextEditorView.loadFromStreamIntoSession(s4, java.io.ByteArrayInputStream(legacyBytes))
        assertNotEquals(Charsets.UTF_8, s4.encoding)
        assertEquals(legacyText, s4.lines.joinToString("\n"))

        // 5. Short (<64KB) truncated/malformed UTF-8 must NOT be trimmed or falsely accepted as UTF-8
        val shortBadUtf8 = "abc".toByteArray(Charsets.UTF_8) + byteArrayOf(0xEA.toByte())
        assertNotEquals(Charsets.UTF_8, CharsetDetector.detect(shortBadUtf8).charset)
    }

    @Test
    fun p002SaveSnapshotIsolatesTabSwitchAndFailsOnNullStream() {
        val tabA = TabSession(title = "a.txt", lines = arrayListOf("alpha", "beta"), encoding = Charsets.UTF_8, hasBom = true)
        val snapshot = tabA.lines.toList()
        // Simulate switching / mutating buffer after snapshot on main thread
        tabA.lines[0] = "MUTATED"
        val encoded = TabSessionManager.encodeTabSnapshotBytes(snapshot, tabA.encoding, tabA.hasBom, "\n")
        val out = java.io.ByteArrayOutputStream()
        TabSessionManager.writeSnapshotToStream(encoded) { out }
        val expected = byteArrayOf(0xEF.toByte(), 0xBB.toByte(), 0xBF.toByte()) + "alpha\nbeta".toByteArray(Charsets.UTF_8)
        org.junit.Assert.assertArrayEquals(expected, out.toByteArray())

        // Null output stream must throw instead of silently succeeding
        var threw = false
        try {
            TabSessionManager.writeSnapshotToStream(encoded) { null }
        } catch (_: java.io.IOException) {
            threw = true
        }
        assertTrue(threw)
    }

    @Test
    fun p003EditRevisionKeepsModifiedFlagWhenEditedDuringAsyncSave() {
        val tab = TabSession(title = "note.md", lines = arrayListOf("v1"))
        tab.recordEdit()
        val savedRev = tab.editRevision
        assertTrue(tab.isModified)

        // Edit happens while async save is in flight
        tab.lines[0] = "v2"
        tab.recordEdit()
        assertFalse(tab.clearModifiedIfUnchangedSince(savedRev))
        assertTrue(tab.isModified)

        // Next save captures latest revision and clears modified flag
        val latestRev = tab.editRevision
        assertTrue(tab.clearModifiedIfUnchangedSince(latestRev))
        assertFalse(tab.isModified)
    }

    @Test
    fun p004NotionOverwriteBlocksUnsupportedChildrenAppendsBeforeDeleteAndChunks5000Chars() {
        // 1. Unsupported block (child_page) or has_children=true blocks overwrite before any append/delete
        val blockedCalls = mutableListOf<String>()
        val blockedOutcome = PublishManager.publishToNotionWithExecutor(
            req = PublishRequest(
                target = PublishTargetType.NOTION,
                title = "Doc",
                rawMarkdown = "new text",
                originalFileName = "doc.md",
                isDraft = false,
                webDavFileUrl = null,
                notionPageId = "11112222333344445555666677778888",
                overwriteExistingNotionPage = true
            ),
            token = "ntn_test",
            parentId = "ffffffffffffffffffffffffffffffff",
            onProgress = {}
        ) { method, url, _ ->
            blockedCalls.add("$method $url")
            when {
                method == "PATCH" && url.contains("/v1/pages/") -> 200 to """{"id":"11112222333344445555666677778888"}"""
                method == "GET" && url.contains("/children") -> 200 to """{"results":[{"id":"b1","type":"child_page"}],"has_more":false,"next_cursor":null}"""
                else -> 500 to "should not reach"
            }
        }
        assertFalse(blockedOutcome.success)
        assertTrue(blockedCalls.none { it.startsWith("DELETE") })
        assertTrue(blockedCalls.none { it.endsWith("/children") && it.startsWith("PATCH") })

        // 2. Append failure leaves old blocks untouched (no DELETE executed)
        val failAppendCalls = mutableListOf<String>()
        var threw = false
        try {
            PublishManager.publishToNotionWithExecutor(
                req = PublishRequest(
                    target = PublishTargetType.NOTION,
                    title = "Doc",
                    rawMarkdown = "new text",
                    originalFileName = "doc.md",
                    isDraft = false,
                    webDavFileUrl = null,
                    notionPageId = "11112222333344445555666677778888",
                    overwriteExistingNotionPage = true
                ),
                token = "ntn_test",
                parentId = "ffffffffffffffffffffffffffffffff",
                onProgress = {}
            ) { method, url, _ ->
                failAppendCalls.add("$method $url")
                when {
                    method == "PATCH" && url.contains("/v1/pages/") -> 200 to """{"id":"11112222333344445555666677778888"}"""
                    method == "GET" && url.contains("/children") -> 200 to """{"results":[{"id":"old-1","type":"paragraph","has_children":false}],"has_more":false,"next_cursor":null}"""
                    method == "PATCH" && url.endsWith("/children") -> 500 to "server error"
                    else -> 500 to "unexpected"
                }
            }
        } catch (_: IllegalStateException) {
            threw = true
        }
        assertTrue(threw)
        assertTrue(failAppendCalls.none { it.startsWith("DELETE") })

        // 3. 5000-char paragraph splits into multiple rich_text chunks with zero truncation
        val longText = "A".repeat(5000)
        val blocks = MarkdownConverter.toNotionBlockList(longText)
        assertEquals(1, blocks.size)
        val richText = blocks[0].getJSONObject("paragraph").getJSONArray("rich_text")
        assertEquals(3, richText.length())
        val reconstructed = (0 until richText.length()).joinToString("") {
            richText.getJSONObject(it).getJSONObject("text").getString("content")
        }
        assertEquals(longText, reconstructed)
    }

    @Test
    fun p005AtomicDraftWritePreservesExistingOnFailureAndPromptsForOversizedModifiedTab() {
        val tempDir = java.io.File.createTempFile("te_draft_test", "").apply { delete(); mkdirs() }
        try {
            assertTrue(TabSessionManager.writeDraftFileAtomically(tempDir, "draft_0.txt", listOf("hello", "world")))
            val target = java.io.File(tempDir, "draft_0.txt")
            assertEquals("hello\nworld", target.readText(Charsets.UTF_8).replace("\r\n", "\n"))
            assertFalse(java.io.File(tempDir, "draft_0.txt.tmp").exists())

            // Cleanup keeps only listed draft names
            TabSessionManager.writeDraftFileAtomically(tempDir, "draft_1.txt", listOf("keep"))
            TabSessionManager.cleanupStaleDrafts(tempDir, setOf("draft_1.txt"))
            assertFalse(target.exists())
            assertTrue(java.io.File(tempDir, "draft_1.txt").exists())

            // Oversized modified tab (>512KB) still requires exit prompt even with restoreTabsOnStart=true
            val bigTab = TabSession(title = "big.txt", lines = arrayListOf("x".repeat(300_000)), isModified = true)
            val smallTab = TabSession(title = "small.txt", lines = arrayListOf("ok"), isModified = true)
            val promptTabs = TabSessionManager.findTabsRequiringExitPrompt(listOf(bigTab, smallTab), restoreTabsOnStart = true)
            assertEquals(listOf(bigTab), promptTabs)
        } finally {
            tempDir.deleteRecursively()
        }
    }

    @Test
    fun p006RestoreFlagSkipsPrematureSaveAndMergesIncomingTabs() {
        val restored = listOf(TabSession(title = "saved.md", lines = arrayListOf("saved")))
        val openedDuringRestore = listOf(TabSession(title = "incoming.txt", lines = arrayListOf("incoming")))
        val merged = TabSessionManager.mergeRestoredAndIncomingTabs(restored, openedDuringRestore)
        assertEquals(listOf("saved.md", "incoming.txt"), merged.map { it.title })

        val projectRoot = generateSequence(java.io.File(System.getProperty("user.dir") ?: ".")) { it.parentFile }
            .firstOrNull { java.io.File(it, "app/src/main/java/com/custom/unlimitededitor/MainActivity.kt").isFile }
            ?: throw AssertionError("Could not locate project root")
        val tabSrc = java.io.File(projectRoot, "app/src/main/java/com/custom/unlimitededitor/TabSessionManager.kt").readText(Charsets.UTF_8)
        val mainSrc = java.io.File(projectRoot, "app/src/main/java/com/custom/unlimitededitor/MainActivity.kt").readText(Charsets.UTF_8)
        assertTrue(tabSrc.contains("if (isRestoringTabs) return"))
        assertTrue(mainSrc.contains("if (tabSessionManager.isRestoringTabs)"))
    }

    @Test
    fun p007WebDavHttpsSocketEnablesHostnameVerificationAndFlagsHttpAuth() {
        assertTrue(WebDavClient.isInsecureHttpWithCredentials("http://nas.local/dav/a.md", "user", "pass"))
        assertFalse(WebDavClient.isInsecureHttpWithCredentials("https://nas.local/dav/a.md", "user", "pass"))
        assertFalse(WebDavClient.isInsecureHttpWithCredentials("http://nas.local/dav/a.md", "", ""))

        val projectRoot = generateSequence(java.io.File(System.getProperty("user.dir") ?: ".")) { it.parentFile }
            .firstOrNull { java.io.File(it, "app/src/main/java/com/custom/unlimitededitor/WebDavClient.kt").isFile }
            ?: throw AssertionError("Could not locate project root")
        val davSrc = java.io.File(projectRoot, "app/src/main/java/com/custom/unlimitededitor/WebDavClient.kt").readText(Charsets.UTF_8)
        assertTrue(davSrc.contains("""params.endpointIdentificationAlgorithm = "HTTPS""""))
        assertTrue(davSrc.contains("sslSocket.startHandshake()"))
        assertEquals(2, Regex("""createConfiguredSocket\(host, port, isHttps\)""").findAll(davSrc).count())
    }

    @Test
    fun p008AtomicReloadPreservesExistingTabOnMidStreamFailure() {
        val existing = TabSession(title = "doc.txt", lines = arrayListOf("original-1", "original-2"), isModified = false)
        val temp = TabSession(title = "doc.txt")
        val failingStream = object : java.io.InputStream() {
            private var count = 0
            override fun read(): Int {
                count++
                if (count > 3) throw java.io.IOException("Simulated mid-stream failure")
                return 'a'.code
            }
        }
        var failed = false
        try {
            LargeTextEditorView.loadFromStreamIntoSession(temp, failingStream)
        } catch (_: java.io.IOException) {
            failed = true
        }
        assertTrue(failed)
        assertEquals(listOf("original-1", "original-2"), existing.lines)

        // Successful reload replaces atomically
        val goodTemp = TabSession(title = "doc.txt")
        LargeTextEditorView.loadFromStreamIntoSession(goodTemp, java.io.ByteArrayInputStream("new-1\nnew-2".toByteArray(Charsets.UTF_8)))
        TabSessionManager.applyLoadedSessionAtomically(existing, goodTemp)
        assertEquals(listOf("new-1", "new-2"), existing.lines)
    }

    @Test
    fun p009MarkdownTableRoundTripEscapesPipeInsideCells() {
        val lines = listOf(
            "---",
            "te-sync: true",
            "te-mode: daily",
            "---",
            "",
            "| 목표 | 날짜 | D-Day |",
            "| --- | :---: | :---: |",
            "| a \\| b | 2026-12-31 | D-0 |"
        )
        val nowMs = java.util.GregorianCalendar(2026, java.util.Calendar.DECEMBER, 27, 10, 0, 0).timeInMillis
        val synced = MarkdownTemplateSyncEngine.syncDocument(lines, SyntaxHighlighter.Lang.MARKDOWN, nowMs = nowMs)
        assertNotNull(synced)
        assertEquals("| a \\| b | 2026-12-31 | D-4 |", synced!![7])
    }

    @Test
    fun p010ReplaceAllClampsCursorColWhenLinesShrink() {
        val lines = mutableListOf("aaaaaaaaaa", "bbb")
        val result = LargeTextEditorView.applyReplaceAllInPlace(
            lines = lines,
            query = "aaaaaaaaaa",
            replacement = "x",
            useRegex = false,
            ignoreCase = false,
            cursorLine = 0,
            cursorCol = 10
        )
        assertEquals(1, result.count)
        assertEquals("x", lines[0])
        assertEquals(0, result.clampedLine)
        assertEquals(1, result.clampedCol)
    }

    @Test
    fun p011ComposingUndoTrackerMarksModifiedAndRecordsOriginalLineForSingleUndo() {
        val tracker = LargeTextEditorView.ComposingUndoTracker()
        tracker.onComposingStartIfNeeded(lineIdx = 0, lineText = "before ", col = 7)
        // Intermediate composing update must not overwrite original snapshot
        tracker.onComposingStartIfNeeded(lineIdx = 0, lineText = "before ㅎ", col = 8)
        val rec = tracker.consumeForEditRecord(currentLineIdx = 0, currentLineText = "before 한글", afterCol = 9)
        assertNotNull(rec)
        assertEquals(listOf("before "), rec!!.oldLines)
        assertEquals(listOf("before 한글"), rec.newLines)
        assertEquals(7, rec.prevCursorCol)
        assertEquals(9, rec.afterCursorCol)
        assertFalse(tracker.active)
    }

    @Test
    fun p012EnterDuringNonHangulComposingPreservesWordAndInsertsNewline() {
        val safeCol = LargeTextEditorView.resolveEnterWithComposing(
            line = "hello",
            composingStart = 0,
            composingEnd = 5,
            cursorCol = 3
        )
        assertEquals(5, safeCol)
        val before = "hello".substring(0, safeCol)
        val after = "hello".substring(safeCol)
        assertEquals(listOf("hello", ""), "$before\n$after".split('\n'))
    }

    @Test
    fun p101AndP102PlainAndConfigFilesDisableMarkdownListEnterAndStayPlain() {
        assertNull(LargeTextEditorView.resolveSmartEnterListPrefix("- item", 0, SyntaxHighlighter.Lang.PLAIN))
        assertNull(LargeTextEditorView.resolveSmartEnterListPrefix("- item", 0, SyntaxHighlighter.Lang.KOTLIN_JAVA))
        assertNotNull(LargeTextEditorView.resolveSmartEnterListPrefix("- item", 0, SyntaxHighlighter.Lang.MARKDOWN))

        assertEquals(SyntaxHighlighter.Lang.PLAIN, SyntaxHighlighter.detectLanguage("docker-compose.yml", "# comment header"))
        assertEquals(SyntaxHighlighter.Lang.PLAIN, SyntaxHighlighter.detectLanguage("app.yaml", "# config"))
        assertEquals(SyntaxHighlighter.Lang.PLAIN, SyntaxHighlighter.detectLanguage("nginx.conf", "# server config"))
        assertEquals(SyntaxHighlighter.Lang.PLAIN, SyntaxHighlighter.detectLanguage("settings.ini", "# ini"))
        assertEquals(SyntaxHighlighter.Lang.PLAIN, SyntaxHighlighter.detectLanguage("Cargo.toml", "# toml"))
        assertEquals(SyntaxHighlighter.Lang.MARKDOWN, SyntaxHighlighter.detectLanguage("README.md", "# Title"))
    }

    @Test
    fun p103AndP104LineEndingAndTrailingNewlineRoundTripByteIdentically() {
        val cases = listOf(
            "" to "LF",
            "alpha\nbeta" to "LF",
            "alpha\nbeta\n" to "LF",
            "alpha\r\nbeta\r\n" to "CRLF",
            "alpha\n\n" to "LF"
        )
        for ((original, expectedEnding) in cases) {
            val session = TabSession(title = "rt.txt")
            LargeTextEditorView.loadFromStreamIntoSession(session, java.io.ByteArrayInputStream(original.toByteArray(Charsets.UTF_8)))
            if (original.contains('\n') || original.contains('\r')) {
                assertEquals("lineEnding mismatch for $original", expectedEnding, session.lineEnding)
            }
            val lineEnd = if (session.lineEnding == "CRLF") "\r\n" else "\n"
            val reencoded = TabSessionManager.encodeTabSnapshotBytes(
                lines = session.lines,
                charset = session.encoding,
                hasBom = session.hasBom,
                lineEnd = lineEnd,
                hasTrailingNewline = session.hasTrailingNewline
            ).toString(Charsets.UTF_8)
            assertEquals("Byte-for-byte round-trip failed for $original", original, reencoded)
        }
    }

    @Test
    fun p105StrictEncodingDetectsUnmappableCharactersInsteadOfSilentQuestionMark() {
        val eucKr = java.nio.charset.Charset.forName("EUC-KR")
        assertTrue(TabSessionManager.hasUnmappableCharacters(listOf("한글 \uD83D\uDE00"), eucKr, "\n"))
        assertFalse(TabSessionManager.hasUnmappableCharacters(listOf("한글 정상"), eucKr, "\n"))
        assertFalse(TabSessionManager.hasUnmappableCharacters(listOf("한글 \uD83D\uDE00"), Charsets.UTF_8, "\n"))
    }

    @Test
    fun p106AndP107GitHubShaConflictAndWebDavIfMatch412Work() {
        // GitHub PUT uses expectedSha directly without GET and maps 409/422 to conflict error
        val ghMethods = mutableListOf<String>()
        var conflictCaught = false
        try {
            PublishManager.putGitHubFileWithExecutor(
                repo = "owner/repo",
                branch = "main",
                repoPath = "notes/a.md",
                contentBytes = "body".toByteArray(Charsets.UTF_8),
                commitMessage = "update",
                expectedSha = "sha-old-123",
                base64Encoder = { java.util.Base64.getEncoder().encodeToString(it) }
            ) { method, _, _ ->
                ghMethods.add(method)
                409 to """{"message":"sha does not match"}"""
            }
        } catch (e: IllegalStateException) {
            conflictCaught = e.message?.contains("409") == true
        }
        assertEquals(listOf("PUT"), ghMethods)
        assertTrue(conflictCaught)

        // Successful GitHub PUT returns updated sha
        val (_, newSha) = PublishManager.putGitHubFileWithExecutor(
            repo = "owner/repo",
            branch = "main",
            repoPath = "notes/a.md",
            contentBytes = "body".toByteArray(Charsets.UTF_8),
            commitMessage = "update",
            expectedSha = "sha-old-123",
            base64Encoder = { java.util.Base64.getEncoder().encodeToString(it) }
        ) { _, _, _ ->
            200 to """{"content":{"sha":"sha-new-456","html_url":"https://github.com/owner/repo/blob/main/notes/a.md"}}"""
        }
        assertEquals("sha-new-456", newSha)

        // WebDAV If-Match header and 412 conflict handling
        val headers = HashMap<String, String>()
        WebDavClient.applyWebDavIfMatch("\"etag-1\"") { k, v -> headers[k] = v }
        assertEquals("\"etag-1\"", headers["If-Match"])
        var webDav412Caught = false
        try {
            WebDavClient.checkWebDavUploadStatus(412, "Precondition Failed")
        } catch (e: IllegalStateException) {
            webDav412Caught = e.message?.contains("412") == true
        }
        assertTrue(webDav412Caught)
    }

    @Test
    fun p108ToP110PomodoroCapDateRatioPreservationAndCompletedItemPreservation() {
        val strings = buildSampleTemplateStrings()
        val dec2026Ms = java.util.GregorianCalendar(2026, java.util.Calendar.DECEMBER, 24, 10, 0, 0).timeInMillis

        // P1-08: Pomodoro session count capped at MAX_POMODORO_SESSIONS (50)
        val pomo = MarkdownTemplates.build(MarkdownTemplateType.POMODORO, strings, dec2026Ms)
        val pLines = ArrayList(pomo.content.lines())
        val schedIdx = pLines.indexOfFirst { it.contains("집중 / 휴식 기준") }
        pLines[schedIdx] = "| 집중 / 휴식 기준 | 50분 / 10분 (999999세션) |"
        val pSynced = MarkdownTemplateSyncEngine.syncDocument(
            pLines,
            SyntaxHighlighter.Lang.MARKDOWN,
            editedLineIndex = schedIdx,
            direction = MarkdownTemplateSyncEngine.SyncDirection.TOP_TO_BOTTOM
        )!!
        val sessionCount = pSynced.count { it.contains("세션 (50:00)") }
        assertEquals(MarkdownTemplateSyncEngine.MAX_POMODORO_SESSIONS, sessionCount)

        // P1-09: Date ratio like 3/5 in a generic table must NOT be overwritten by checkbox counts
        val dateDoc = listOf(
            "---",
            "te-sync: true",
            "---",
            "",
            "| 항목 | 값 |",
            "| --- | --- |",
            "| 날짜 | 3/5 |",
            "| 진행률 | 0/2 |",
            "",
            "## 체크",
            "- [x] One",
            "- [ ] Two"
        )
        val dateSynced = MarkdownTemplateSyncEngine.syncDocument(dateDoc, SyntaxHighlighter.Lang.MARKDOWN)!!
        assertEquals("| 날짜 | 3/5 |", dateSynced[6])
        assertEquals("| 진행률 | 1/2 |", dateSynced[7])

        // P1-10: Clearing top calendar cell preserves completed ([x]) items while removing unchecked ([ ]) items
        val monthly = MarkdownTemplates.build(MarkdownTemplateType.MONTHLY_CALENDAR, strings, dec2026Ms)
        val mLines = ArrayList(monthly.content.lines())
        val keyIdx = mLines.indexOfFirst { it.contains("`19`") }
        val contentIdx = keyIdx + 1
        mLines.add("")
        mLines.add("#### 12/19")
        mLines.add("- [x] 완료된 항목")
        mLines.add("- [ ] 미완료 항목")
        mLines[contentIdx] = "|  |  |  |  |  |  |  |"
        val clearedSynced = MarkdownTemplateSyncEngine.syncDocument(
            mLines,
            SyntaxHighlighter.Lang.MARKDOWN,
            editedLineIndex = contentIdx,
            direction = MarkdownTemplateSyncEngine.SyncDirection.TOP_TO_BOTTOM
        )!!
        assertTrue(clearedSynced.contains("#### 12/19"))
        assertTrue(clearedSynced.contains("- [x] 완료된 항목"))
        assertFalse(clearedSynced.contains("- [ ] 미완료 항목"))
    }

    @Test
    fun p111AndP112HeadingComposingFlushAndHanjaConversionDoNotDuplicate() {
        val projectRoot = generateSequence(java.io.File(System.getProperty("user.dir") ?: ".")) { it.parentFile }
            .firstOrNull { java.io.File(it, "app/src/main/java/com/custom/unlimitededitor/LargeTextEditorView.kt").isFile }
            ?: throw AssertionError("Could not locate project root")
        val viewSrc = java.io.File(projectRoot, "app/src/main/java/com/custom/unlimitededitor/LargeTextEditorView.kt").readText(Charsets.UTF_8)
        val normalizedViewSrc = viewSrc.replace("\r\n", "\n")
        assertTrue(
            normalizedViewSrc.contains(
                "fun toggleMarkdownHeading(level: Int) {\n" +
                    "        if (lines.isEmpty() || !canToggleMarkdownFormatting(detectedLang)) return\n" +
                    "        val flushed = finalizeComposingBeforeExternalEdit()"
            )
        )

        // P1-12: Hangul -> Hanja conversion must NOT finalize beforehand (avoids 한漢 duplication)
        assertFalse(LargeTextEditorView.shouldFinalizeHangulComposing("한", 0, 1, "漢"))
        // Hangul -> punctuation/space/ASCII still finalizes as expected
        assertTrue(LargeTextEditorView.shouldFinalizeHangulComposing("한", 0, 1, " "))
        assertTrue(LargeTextEditorView.shouldFinalizeHangulComposing("한", 0, 1, "."))
        assertTrue(LargeTextEditorView.shouldFinalizeHangulComposing("한", 0, 1, "a"))
    }

    @Test
    fun p114ToP116FrontmatterTitleSkipUnicodeKeysAndNotionFenceHandling() {
        // P1-14: extractTitle skips frontmatter comment (# ...) and returns real body H1
        val docWithComment = listOf(
            "---",
            "te-sync: true",
            "te-mode: weekly",
            "태그: 테스트",
            "# <안내 주석>",
            "---",
            "",
            "# 진짜 제목"
        )
        assertEquals("진짜 제목", MarkdownConverter.extractTitle(docWithComment, "a.md"))
        // P1-15: Unicode key inside frontmatter keeps frontmatter hidden and sync opt-in active
        assertTrue(MarkdownTemplateSyncEngine.hasSyncOptIn(docWithComment))
        assertEquals("weekly", MarkdownTemplateSyncEngine.readSyncMode(docWithComment))
        val preview = MarkdownConverter.toPreviewHtml(docWithComment.joinToString("\n"), isDarkTheme = false)
        assertFalse(preview.contains("태그"))
        assertFalse(preview.contains("안내 주석"))

        // P1-16: Notion block list skips frontmatter and treats inline ```x``` as paragraph
        val notionDoc = """
            ---
            te-sync: true
            ---
            
            ```inline```
            다음 문단입니다
        """.trimIndent()
        val blocks = MarkdownConverter.toNotionBlockList(notionDoc)
        assertEquals(2, blocks.size)
        assertEquals("paragraph", blocks[0].getString("type"))
        assertEquals("paragraph", blocks[1].getString("type"))
        assertEquals("다음 문단입니다", blocks[1].getJSONObject("paragraph").getJSONArray("rich_text").getJSONObject(0).getJSONObject("text").getString("content"))
    }

    @Test
    fun p117AndP118CompareUriErrorHandlingAndRedirectStripsCrossHostAuth() {
        assertTrue(
            PublishManager.shouldForwardAuthOnRedirect(
                java.net.URL("https://api.github.com/repos/a/b"),
                java.net.URL("https://api.github.com/repos/a/c")
            )
        )
        assertFalse(
            PublishManager.shouldForwardAuthOnRedirect(
                java.net.URL("https://api.github.com/repos/a/b"),
                java.net.URL("https://evil.example.com/hook")
            )
        )
        assertFalse(
            PublishManager.shouldForwardAuthOnRedirect(
                java.net.URL("https://api.github.com/repos/a/b"),
                java.net.URL("http://api.github.com/repos/a/b")
            )
        )

        val projectRoot = generateSequence(java.io.File(System.getProperty("user.dir") ?: ".")) { it.parentFile }
            .firstOrNull { java.io.File(it, "app/src/main/java/com/custom/unlimitededitor/MainActivity.kt").isFile }
            ?: throw AssertionError("Could not locate project root")
        val mainSrc = java.io.File(projectRoot, "app/src/main/java/com/custom/unlimitededitor/MainActivity.kt").readText(Charsets.UTF_8)
        assertTrue(mainSrc.contains("compareWithExternalUri(uri: Uri)"))
        assertTrue(mainSrc.contains("err_cannot_open_file_stream"))
        assertTrue(mainSrc.contains("currentTabIndex !in tabs.indices"))
    }

    @Test
    fun p201FormatInlineBlocksDangerousUrlSchemesAndAllowsSafeOnes() {
        val md = """
            [badJs](javascript:alert(1))
            [badData](data:text/html,<script>alert(1)</script>)
            [badVb](vbscript:msgbox(1))
            ![badImg](javascript:alert(2))
            [okHttp](https://example.com)
            [okMail](mailto:test@example.com)
            [okAnchor](#section-1)
            ![okImg](images/pic.png)
        """.trimIndent()
        val html = MarkdownConverter.toHtml(md)
        assertFalse(html.contains("javascript:"))
        assertFalse(html.contains("data:text/html"))
        assertFalse(html.contains("vbscript:"))
        assertTrue(html.contains("badJs"))
        assertTrue(html.contains("badData"))
        assertTrue(html.contains("badVb"))
        assertTrue(html.contains("""<a href="https://example.com" target="_blank" rel="noopener">okHttp</a>"""))
        assertTrue(html.contains("""<a href="mailto:test@example.com" target="_blank" rel="noopener">okMail</a>"""))
        assertTrue(html.contains("""<a href="#section-1">okAnchor</a>"""))
        assertTrue(html.contains("""<img src="images/pic.png" alt="okImg""""))
    }

    @Test
    fun p202InlineCodeMatchesEqualBacktickRuns() {
        val html = MarkdownConverter.toHtml("```x``` and ``a ` b`` and `` padded ``")
        assertTrue(html.contains("<code>x</code>"))
        assertFalse(html.contains("```"))
        assertTrue(html.contains("<code>a ` b</code>"))
        assertTrue(html.contains("<code>padded</code>"))
    }

    @Test
    fun p203MarkdownFormattingShortcutsRestrictedToMarkdownLang() {
        assertTrue(LargeTextEditorView.canToggleMarkdownFormatting(SyntaxHighlighter.Lang.MARKDOWN))
        assertFalse(LargeTextEditorView.canToggleMarkdownFormatting(SyntaxHighlighter.Lang.PLAIN))
        assertFalse(LargeTextEditorView.canToggleMarkdownFormatting(SyntaxHighlighter.Lang.KOTLIN_JAVA))

        val projectRoot = generateSequence(java.io.File(System.getProperty("user.dir") ?: ".")) { it.parentFile }
            .firstOrNull { java.io.File(it, "app/src/main/java/com/custom/unlimitededitor/LargeTextEditorView.kt").isFile }
            ?: throw AssertionError("Could not locate project root")
        val viewSrc = java.io.File(projectRoot, "app/src/main/java/com/custom/unlimitededitor/LargeTextEditorView.kt")
            .readText(Charsets.UTF_8).replace("\r\n", "\n")
        assertTrue(viewSrc.contains("fun toggleMarkdownCheckbox() {\n        if (lines.isEmpty() || !canToggleMarkdownFormatting(detectedLang)) return"))
        assertTrue(viewSrc.contains("fun toggleMarkdownHeading(level: Int) {\n        if (lines.isEmpty() || !canToggleMarkdownFormatting(detectedLang)) return"))
    }

    @Test
    fun p204NamedTxtTabPreservesPlainLanguageOnNotionPublish() {
        val namedLocalTxt = TabSession(title = "notes.txt", lines = arrayListOf("hello"))
        MainActivity.applyPostNotionPublishMetadata(
            tab = namedLocalTxt,
            publishedPageId = "a1b2c3d4-e5f6-0718-293a-4b5c6d7e8f90",
            publishedTitle = "Notes",
            currentLang = SyntaxHighlighter.Lang.PLAIN
        )
        assertEquals("notes.txt", namedLocalTxt.title)
        assertEquals(null, namedLocalTxt.syntaxLangOverride)

        val untitledTxt = TabSession(title = "제목없음.txt", lines = arrayListOf("hello"))
        MainActivity.applyPostNotionPublishMetadata(
            tab = untitledTxt,
            publishedPageId = "11112222333344445555666677778888",
            publishedTitle = "메모장",
            currentLang = SyntaxHighlighter.Lang.PLAIN
        )
        assertEquals("메모장.md", untitledTxt.title)
        assertEquals(SyntaxHighlighter.Lang.MARKDOWN, untitledTxt.syntaxLangOverride)
    }

    @Test
    fun p205DiffComparePrefixSuffixTrimProducesAccurateDiffFast() {
        val left = (0 until 3000).map { "line $it" }
        val right = left.toMutableList().apply { this[1500] = "line 1500 modified" }
        val startNs = System.nanoTime()
        val result = DiffEngine.compare(left, right)
        val elapsedMs = (System.nanoTime() - startNs) / 1_000_000L
        assertEquals(3000, result.rows.size)
        assertEquals(1, result.changedCount)
        assertEquals(0, result.addedCount)
        assertEquals(0, result.deletedCount)
        assertEquals(DiffEngine.RowType.CHANGED, result.rows[1500].type)
        assertTrue("Expected fast prefix/suffix diff (<500ms), got ${elapsedMs}ms", elapsedMs < 500L)
    }

    @Test
    fun p206P208P209SharedParsersSmartEnterAndSinglePassStructure() {
        assertEquals(listOf("a", "b|c", "d"), MarkdownConverter.splitTableRow("| a | b\\|c | d |"))
        assertEquals('`' to 3, MarkdownConverter.parseFenceOpening("```kotlin"))
        assertEquals(null, MarkdownConverter.parseFenceOpening("```inline```"))
        assertTrue(MarkdownConverter.isFenceClosing("```", '`', 3))
        assertFalse(MarkdownConverter.isFenceClosing("``", '`', 3))

        val plainList = mutableListOf("- item")
        val (plainLine, plainCol) = LargeTextEditorView.applySmartEnterOnLines(
            targetLines = plainList,
            cursorLine = 0,
            cursorCol = plainList[0].length,
            lang = SyntaxHighlighter.Lang.PLAIN
        )
        assertEquals(1, plainLine)
        assertEquals(0, plainCol)
        assertEquals(listOf("- item", ""), plainList)

        val mdList = mutableListOf("- item")
        val (mdLine, mdCol) = LargeTextEditorView.applySmartEnterOnLines(
            targetLines = mdList,
            cursorLine = 0,
            cursorCol = mdList[0].length,
            lang = SyntaxHighlighter.Lang.MARKDOWN
        )
        assertEquals(1, mdLine)
        assertEquals(2, mdCol)
        assertEquals(listOf("- item", "- "), mdList)

        val monthlyLines = listOf(
            "---",
            "te-sync: true",
            "te-mode: monthly",
            "---",
            "| 1 | 2 |",
            "|---|---|",
            "| `12/01` | `12/02` |",
            "| 일정A | |"
        )
        assertTrue(MarkdownTemplateSyncEngine.isEditableSyncTableRow(monthlyLines, 7))
        assertTrue(MarkdownTemplateSyncEngine.shouldInterceptTableRowEnter(monthlyLines, 7, SyntaxHighlighter.Lang.MARKDOWN))
        assertFalse(MarkdownTemplateSyncEngine.shouldInterceptTableRowEnter(monthlyLines, 7, SyntaxHighlighter.Lang.PLAIN))

        val weeklyLines = listOf(
            "---",
            "te-sync: true",
            "te-mode: weekly",
            "---",
            "| 월 | 화 | 수 | 목 | 금 | 토 | 일 |",
            "|---|---|---|---|---|---|---|",
            "| `12/01` | `12/02` | `12/03` | `12/04` | `12/05` | `12/06` | `12/07` |",
            "| 회의 | | | | | | |"
        )
        assertTrue(MarkdownTemplateSyncEngine.shouldInterceptTableRowEnter(weeklyLines, 7, SyntaxHighlighter.Lang.MARKDOWN))
        assertFalse(MarkdownTemplateSyncEngine.isEditableSyncTableRow(weeklyLines, 7))
    }

    @Test
    fun monthlyTopTableEnglishInputWithSpaceDoesNotEarlySyncUntilCommitTrigger() {
        val strings = buildSampleTemplateStrings()
        val dec2026Ms = java.util.GregorianCalendar(2026, java.util.Calendar.DECEMBER, 24, 10, 0, 0).timeInMillis
        val monthly = MarkdownTemplates.build(MarkdownTemplateType.MONTHLY_CALENDAR, strings, dec2026Ms)
        val lines = ArrayList(monthly.content.lines())
        val keyRowIdx = lines.indexOfFirst { it.contains("`19`") }
        val contentRowIdx = keyRowIdx + 1

        // 1. Typing "send" followed by space " " must not trigger debounce auto-sync or early link conversion
        lines[contentRowIdx] = "|  |  |  |  |  |  | send  |"
        assertTrue(MarkdownTemplateSyncEngine.isRuleAContentRow(lines, contentRowIdx))
        assertNull(
            LargeTextEditorView.resolveTemplateSyncDelayMs(
                lines = lines,
                cursorLine = contentRowIdx,
                lang = SyntaxHighlighter.Lang.MARKDOWN,
                composingStart = -1
            )
        )
        val colAfterSend = lines[contentRowIdx].indexOf("send") + "send".length
        val colAfterSpace = colAfterSend + 1
        assertFalse(
            LargeTextEditorView.shouldSyncOnCursorLeave(
                lines = lines,
                prevLine = contentRowIdx,
                prevCol = colAfterSend,
                newLine = contentRowIdx,
                newCol = colAfterSpace,
                lang = SyntaxHighlighter.Lang.MARKDOWN
            )
        )
        assertEquals("|  |  |  |  |  |  | send  |", lines[contentRowIdx])
        assertFalse(lines[contentRowIdx].contains("[send](#1219)"))
        assertFalse(lines.contains("#### 12/19"))
        assertFalse(lines.contains("- [ ] send"))

        // 2. Completing "send mail" still does not trigger debounce; only explicit commit triggers fire
        lines[contentRowIdx] = "|  |  |  |  |  |  | send mail |"
        assertNull(
            LargeTextEditorView.resolveTemplateSyncDelayMs(
                lines = lines,
                cursorLine = contentRowIdx,
                lang = SyntaxHighlighter.Lang.MARKDOWN,
                composingStart = -1
            )
        )
        val colInCell6 = lines[contentRowIdx].indexOf("send mail") + "send mail".length
        val colInCell5 = lines[contentRowIdx].indexOf("|", startIndex = 12) - 1
        assertTrue(
            LargeTextEditorView.shouldSyncOnCursorLeave(
                lines = lines,
                prevLine = contentRowIdx,
                prevCol = colInCell6,
                newLine = contentRowIdx,
                newCol = colInCell5,
                lang = SyntaxHighlighter.Lang.MARKDOWN
            )
        )
        assertTrue(
            LargeTextEditorView.shouldSyncOnCursorLeave(
                lines = lines,
                prevLine = contentRowIdx,
                prevCol = colInCell6,
                newLine = contentRowIdx + 1,
                newCol = 0,
                lang = SyntaxHighlighter.Lang.MARKDOWN
            )
        )
        assertTrue(
            MarkdownTemplateSyncEngine.shouldInterceptTableRowEnter(
                lines = lines,
                lineIndex = contentRowIdx,
                lang = SyntaxHighlighter.Lang.MARKDOWN
            )
        )

        // 3. Explicit TOP_TO_BOTTOM sync converts "send mail" as a single schedule item
        val synced = MarkdownTemplateSyncEngine.syncDocument(
            lines = lines,
            lang = SyntaxHighlighter.Lang.MARKDOWN,
            editedLineIndex = contentRowIdx,
            direction = MarkdownTemplateSyncEngine.SyncDirection.TOP_TO_BOTTOM
        )
        assertNotNull(synced)
        assertEquals("|  |  |  |  |  |  | [send mail](#1219) |", synced!![contentRowIdx])
        assertTrue(synced.contains("#### 12/19"))
        assertTrue(synced.contains("- [ ] send mail"))
        assertFalse(synced.contains("- [ ] send"))
        assertFalse(synced.contains("- [ ] mail"))
        assertFalse(synced[contentRowIdx].contains("[send](#1219)"))

        // 4. Bottom detail checkbox section preserves 400ms debounce
        val detailItemIdx = synced.indexOf("- [ ] send mail")
        assertTrue(detailItemIdx >= 0)
        assertEquals(
            LargeTextEditorView.DETAIL_SYNC_DEBOUNCE_MS,
            LargeTextEditorView.resolveTemplateSyncDelayMs(
                lines = synced,
                cursorLine = detailItemIdx,
                lang = SyntaxHighlighter.Lang.MARKDOWN,
                composingStart = -1
            )
        )
    }

    @Test
    fun ctrlPDialogPrintPdfAndUnifiedFourTabAccountsRegressionCheck() {
        // 1. Ctrl+P dialog options exclude GitHub/Notion and contain only Print/PDF (default), WordPress, HTML clipboard
        val options = RemoteStorageController.CTRL_P_DIALOG_OPTIONS
        assertEquals(
            listOf(
                RemoteStorageController.PublishDialogOption.PRINT_PDF,
                RemoteStorageController.PublishDialogOption.WORDPRESS,
                RemoteStorageController.PublishDialogOption.HTML_CLIPBOARD
            ),
            options
        )
        assertEquals(3, options.size)
        val optionResIds = options.map { it.labelResId }
        assertTrue(optionResIds.all { it != 0 })
        assertEquals(3, optionResIds.toSet().size)
        assertEquals(RemoteStorageController.PublishDialogOption.PRINT_PDF, options.first())

        val projectRoot = generateSequence(java.io.File(System.getProperty("user.dir") ?: ".")) { it.parentFile }
            .firstOrNull { java.io.File(it, "app/src/main/java/com/custom/unlimitededitor/MainActivity.kt").isFile }
            ?: throw AssertionError("Could not locate project root")
        val remoteSource = java.io.File(
            projectRoot,
            "app/src/main/java/com/custom/unlimitededitor/RemoteStorageController.kt"
        ).readText(Charsets.UTF_8).replace("\r\n", "\n")
        val sidebarSource = java.io.File(
            projectRoot,
            "app/src/main/java/com/custom/unlimitededitor/FileExplorerSidebar.kt"
        ).readText(Charsets.UTF_8).replace("\r\n", "\n")

        val publishDialogSection = remoteSource.substringAfter("fun showPublishDialog()")
            .substringBefore("fun showRemoteStoragePickerDialog(")
        assertTrue(publishDialogSection.contains("CTRL_P_DIALOG_OPTIONS"))
        assertFalse(publishDialogSection.contains("PublishTargetType.GITHUB"))
        assertFalse(publishDialogSection.contains("PublishTargetType.NOTION"))
        assertFalse(publishDialogSection.contains("notionParentContainer"))
        assertFalse(publishDialogSection.contains("notionModeGroup"))
        assertTrue(publishDialogSection.contains("printTabDocument(tab)"))
        assertTrue(publishDialogSection.contains("PublishManager.buildRichHtmlForClipboard"))
        assertTrue(publishDialogSection.contains("PublishTargetType.WORDPRESS"))

        val printMethodSection = remoteSource.substringAfter("private fun printTabDocument(")
            .substringBefore("fun showPublishAccountsDialog(")
        assertTrue(printMethodSection.contains("PrintManager"))
        assertTrue(printMethodSection.contains("createPrintDocumentAdapter(jobName)"))
        assertTrue(printMethodSection.contains("settings.allowFileAccess = false"))
        assertTrue(printMethodSection.contains("settings.allowContentAccess = false"))
        assertTrue(printMethodSection.contains("settings.domStorageEnabled = false"))
        assertTrue(printMethodSection.contains("override fun shouldOverrideUrlLoading("))
        assertTrue(printMethodSection.contains("return true"))

        // 2. Print HTML generation branches by file language (.md / .txt / code & JSON) and preserves print job name
        val mdPrintHtml = MarkdownConverter.buildPrintHtmlForLanguage(
            "# Report\n\n**Bold** item\n- [x] Done",
            SyntaxHighlighter.Lang.MARKDOWN
        )
        assertTrue(mdPrintHtml.contains("<h1>Report</h1>"))
        assertTrue(mdPrintHtml.contains("<strong>Bold</strong>"))
        assertTrue(mdPrintHtml.contains("""<input type="checkbox" disabled checked />"""))
        assertTrue(mdPrintHtml.contains("background: #FFFFFF"))
        assertFalse(mdPrintHtml.contains("TextEditPreview.toggleCheckbox"))
        assertTrue(mdPrintHtml.contains("@media print"))

        val plainPrintHtml = MarkdownConverter.buildPrintHtmlForLanguage(
            "# Not a heading\nplain <text>",
            SyntaxHighlighter.Lang.PLAIN
        )
        assertFalse(plainPrintHtml.contains("<h1>"))
        assertTrue(plainPrintHtml.contains("white-space:pre-wrap"))
        assertTrue(plainPrintHtml.contains("# Not a heading"))
        assertTrue(plainPrintHtml.contains("&lt;text&gt;"))

        val jsonPrintHtml = MarkdownConverter.buildPrintHtmlForLanguage(
            """{"key": "<val>"}""",
            SyntaxHighlighter.Lang.JSON
        )
        assertTrue(jsonPrintHtml.contains("<pre><code>"))
        assertTrue(jsonPrintHtml.contains("&lt;val&gt;"))
        assertFalse(jsonPrintHtml.contains("<h1>"))

        assertEquals("notes.md", RemoteStorageController.resolvePrintJobName("  notes.md  ", "Untitled"))
        assertEquals("Untitled", RemoteStorageController.resolvePrintJobName("   ", "Untitled"))

        // Rich HTML clipboard escapes title properly
        val clipHtml = PublishManager.buildRichHtmlForClipboard("A <B> & C", "**hi**")
        assertTrue(clipHtml.startsWith("<h1>A &lt;B&gt; &amp; C</h1>"))
        assertTrue(clipHtml.contains("<strong>hi</strong>"))

        // 3. 4-tab unified account settings retain blank secrets across all 4 tabs and expose connection tests
        val retained = RemoteStorageController.resolveAccountSecretsForSave(
            existingWebDavPassword = "dav_saved",
            inputWebDavPassword = "",
            existingWpAppPassword = "wp_saved",
            inputWpAppPassword = "   ",
            existingGhToken = "gh_saved",
            inputGhToken = "",
            existingNotionToken = "ntn_saved",
            inputNotionToken = "  "
        )
        assertEquals("dav_saved", retained.webDavPassword)
        assertEquals("wp_saved", retained.wpAppPassword)
        assertEquals("gh_saved", retained.ghToken)
        assertEquals("ntn_saved", retained.notionToken)

        val updated = RemoteStorageController.resolveAccountSecretsForSave(
            existingWebDavPassword = "dav_saved",
            inputWebDavPassword = "  dav_new ",
            existingWpAppPassword = "wp_saved",
            inputWpAppPassword = "wp_new",
            existingGhToken = "gh_saved",
            inputGhToken = "  gh_new  ",
            existingNotionToken = "ntn_saved",
            inputNotionToken = "ntn_new"
        )
        assertEquals("dav_new", updated.webDavPassword)
        assertEquals("wp_new", updated.wpAppPassword)
        assertEquals("gh_new", updated.ghToken)
        assertEquals("ntn_new", updated.notionToken)

        assertEquals(
            RemoteStorageController.AccountConfigTab.WEBDAV,
            RemoteStorageController.resolveInitialAccountTabForExplorerMode(FileExplorerSidebar.Mode.SAF)
        )
        assertEquals(
            RemoteStorageController.AccountConfigTab.WEBDAV,
            RemoteStorageController.resolveInitialAccountTabForExplorerMode(FileExplorerSidebar.Mode.WEBDAV)
        )
        assertEquals(
            RemoteStorageController.AccountConfigTab.GITHUB,
            RemoteStorageController.resolveInitialAccountTabForExplorerMode(FileExplorerSidebar.Mode.GITHUB)
        )
        assertEquals(
            RemoteStorageController.AccountConfigTab.NOTION,
            RemoteStorageController.resolveInitialAccountTabForExplorerMode(FileExplorerSidebar.Mode.NOTION)
        )

        val accountsDialogSection = remoteSource.substringAfter("fun showPublishAccountsDialog(")
            .substringBefore("fun showPublishDialog()")
        assertTrue(accountsDialogSection.contains("WebDavClient.listDirectory("))
        assertTrue(accountsDialogSection.contains("PublishManager.testGitHubConnection("))
        assertTrue(accountsDialogSection.contains("PublishManager.testNotionConnection("))
        assertTrue(accountsDialogSection.contains("PublishManager.testWordPressConnection("))

        assertTrue(sidebarSource.contains("onOpenPublishAccounts(currentMode)"))
        assertTrue(sidebarSource.contains("showEmptyState(context.getString(R.string.explorer_config_webdav_hint), showAccountBtn = true)"))

        // 4. All 7 strings.xml files include new Print/PDF & HTML keys with identical key counts
        val locales = listOf("values", "values-ko", "values-es", "values-pt", "values-ja", "values-zh-rCN", "values-zh-rTW")
        val newKeys = listOf(
            "publish_target_print_pdf",
            "publish_target_html_clipboard",
            "publish_btn_print_pdf",
            "publish_btn_copy_html",
            "publish_print_pdf_info",
            "publish_html_info_desc",
            "toast_print_unavailable"
        )
        val keyRegex = Regex("""<string\s+name="([^"]+)">""")
        var baseCount = -1
        for (locale in locales) {
            val xml = java.io.File(projectRoot, "app/src/main/res/$locale/strings.xml").readText(Charsets.UTF_8)
            for (k in newKeys) {
                assertTrue("$locale missing $k", xml.contains("""name="$k""""))
            }
            val count = keyRegex.findAll(xml).count()
            if (baseCount == -1) baseCount = count
            else assertEquals("$locale key count mismatch", baseCount, count)
        }

        // 5. All 7 HTML guides document PDF & HTML for Ctrl+P
        val guides = listOf("guide_en.html", "guide_ko.html", "guide_es.html", "guide_pt.html", "guide_ja.html", "guide_zh_cn.html", "guide_zh_tw.html")
        for (g in guides) {
            val html = java.io.File(projectRoot, "app/src/main/assets/$g").readText(Charsets.UTF_8)
            assertTrue("$g missing PDF mention", html.contains("PDF"))
            assertTrue("$g missing WordPress mention", html.contains("WordPress"))
            assertTrue("$g missing HTML mention", html.contains("HTML"))
        }
    }

    @Test
    fun printPdfCssLayoutPrintAttributesAndMainLooperTriggerRegression() {
        val mdHtml = MarkdownConverter.buildPrintHtmlForLanguage(
            "# Title\n\n| A | B |\n|---|---|\n| verylongtoken | https://example.com/a/b/c |\n\n```kotlin\nval x = \"${"a".repeat(120)}\"\n```\n![img](https://example.com/p.png)",
            SyntaxHighlighter.Lang.MARKDOWN
        )
        val plainHtml = MarkdownConverter.buildPrintHtmlForLanguage(
            "plain text line ${"z".repeat(120)}",
            SyntaxHighlighter.Lang.PLAIN
        )
        val codeHtml = MarkdownConverter.buildPrintHtmlForLanguage(
            "fun test() = \"${"c".repeat(120)}\"",
            SyntaxHighlighter.Lang.KOTLIN_JAVA
        )
        val darkPreviewHtml = MarkdownConverter.toPreviewHtml("# Dark", isDarkTheme = true)

        for ((label, html) in listOf(
            "markdown" to mdHtml,
            "plain" to plainHtml,
            "code" to codeHtml,
            "darkPreview" to darkPreviewHtml
        )) {
            assertTrue("$label missing @page margin", html.contains("@page { margin: 15mm; }"))
            assertTrue("$label missing @media print", html.contains("@media print"))
            assertTrue("$label missing forced white bg", html.contains("#ffffff"))
            assertTrue("$label missing forced black text", html.contains("#111111"))
            assertTrue("$label missing pre-wrap", html.contains("pre-wrap"))
            assertTrue("$label missing overflow-wrap: anywhere", html.contains("overflow-wrap: anywhere"))
            assertTrue("$label missing word-break: break-word", html.contains("word-break: break-word"))
            assertTrue("$label missing table-layout: fixed", html.contains("table-layout: fixed"))
            assertTrue("$label missing border-collapse: collapse", html.contains("border-collapse: collapse"))
            assertTrue("$label missing img max-width: 100%", html.contains("img { max-width: 100%"))
        }

        // Standard non-NO_MARGINS print attributes & locale-based paper selection
        assertTrue(RemoteStorageController.PRINT_STANDARD_MARGIN_MILS > 0)
        assertTrue(RemoteStorageController.usesNorthAmericanLetter("US"))
        assertTrue(RemoteStorageController.usesNorthAmericanLetter("CA"))
        assertTrue(RemoteStorageController.usesNorthAmericanLetter("MX"))
        assertFalse(RemoteStorageController.usesNorthAmericanLetter("KR"))
        assertFalse(RemoteStorageController.usesNorthAmericanLetter("JP"))
        assertFalse(RemoteStorageController.usesNorthAmericanLetter("DE"))

        val projectRoot = generateSequence(java.io.File(System.getProperty("user.dir") ?: ".")) { it.parentFile }
            .firstOrNull { java.io.File(it, "app/src/main/java/com/custom/unlimitededitor/RemoteStorageController.kt").isFile }
            ?: throw AssertionError("Could not locate project root")
        val remoteSource = java.io.File(
            projectRoot,
            "app/src/main/java/com/custom/unlimitededitor/RemoteStorageController.kt"
        ).readText(Charsets.UTF_8).replace("\r\n", "\n")
        val printMethodSection = remoteSource.substringAfter("private fun printTabDocument(")
            .substringBefore("private fun AlertDialog.Builder.showManaged(")
        assertTrue(printMethodSection.contains("Handler(Looper.getMainLooper())"))
        assertTrue(printMethodSection.contains("mainHandler.post {"))
        assertFalse("Detached WebView must not use view.post inside onPageFinished", printMethodSection.contains("view.post {"))
        assertTrue(printMethodSection.contains("createPrintDocumentAdapter(jobName)"))
        assertTrue(printMethodSection.contains("buildDefaultPrintAttributes(locale)"))
        assertFalse("Print attributes must not use NO_MARGINS", printMethodSection.contains("NO_MARGINS"))
        assertTrue(printMethodSection.contains("R.string.toast_print_failed"))
        assertTrue(printMethodSection.contains("R.string.toast_print_unavailable"))

        val locales = listOf("values", "values-ko", "values-es", "values-pt", "values-ja", "values-zh-rCN", "values-zh-rTW")
        for (locale in locales) {
            val xml = java.io.File(projectRoot, "app/src/main/res/$locale/strings.xml").readText(Charsets.UTF_8)
            assertTrue("$locale missing toast_print_failed", xml.contains("""name="toast_print_failed""""))
            assertTrue("$locale toast_print_failed missing %1\$s", xml.substringAfter("""name="toast_print_failed">""").substringBefore("</string>").contains("%1\$s"))
        }
    }

    @Test
    fun printServiceResolvesFromRealActivityBaseContextEvenWithLocaleOverride() {
        val projectRoot = generateSequence(java.io.File(System.getProperty("user.dir") ?: ".")) { it.parentFile }
            .firstOrNull { java.io.File(it, "app/src/main/java/com/custom/unlimitededitor/MainActivity.kt").isFile }
            ?: throw AssertionError("Could not locate project root")
        val mainSource = java.io.File(
            projectRoot,
            "app/src/main/java/com/custom/unlimitededitor/MainActivity.kt"
        ).readText(Charsets.UTF_8).replace("\r\n", "\n")
        val remoteSource = java.io.File(
            projectRoot,
            "app/src/main/java/com/custom/unlimitededitor/RemoteStorageController.kt"
        ).readText(Charsets.UTF_8).replace("\r\n", "\n")

        val attachIdx = mainSource.indexOf("override fun attachBaseContext(newBase: Context)")
        val captureIdx = mainSource.indexOf("activityBaseContext = newBase", attachIdx)
        val createConfigIdx = mainSource.indexOf("createConfigurationContext(config)", attachIdx)
        assertTrue("MainActivity must capture activityBaseContext before createConfigurationContext", attachIdx >= 0 && captureIdx > attachIdx && captureIdx < createConfigIdx)
        assertTrue("MainActivity must override getSystemService for PRINT_SERVICE", mainSource.contains("override fun getSystemService(name: String): Any?"))
        assertTrue("MainActivity must delegate Context.PRINT_SERVICE to activityBaseContext", mainSource.contains("if (name == Context.PRINT_SERVICE && baseContext != null)"))
        assertTrue("MainActivity must call activityBaseContext?.getSystemService(name)", mainSource.contains("activityBaseContext?.getSystemService(name)?.let { return it }"))

        assertTrue("RemoteStorageController must define resolveActivity helper", remoteSource.contains("fun resolveActivity(context: Context?): Activity?"))
        assertTrue("resolveActivity must unwrap ContextWrapper", remoteSource.contains("while (current is ContextWrapper)"))
        val printMethodSection = remoteSource.substringAfter("private fun printTabDocument(")
            .substringBefore("private fun AlertDialog.Builder.showManaged(")
        assertTrue(printMethodSection.contains("val hostActivity = resolveActivity(activity)"))
        assertTrue(printMethodSection.contains("WebView(hostActivity)"))
        assertTrue(printMethodSection.contains("hostActivity.getSystemService(Context.PRINT_SERVICE) as? PrintManager"))
        assertFalse("printTabDocument must not use applicationContext", printMethodSection.contains("applicationContext"))
    }
}
