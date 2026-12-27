package com.custom.unlimitededitor

import android.net.Uri
import java.nio.charset.Charset

enum class EditorTheme(
    val labelResId: Int,
    val bg: Int,
    val text: Int,
    val chromeBg: Int,
    val chromeBorder: Int,
    val gutterBg: Int,
    val gutterText: Int,
    val cursorLineBg: Int,
    val selectionBg: Int,
    val accent: Int,
    val isLightStatusBar: Boolean
) {
    JOTA_LIGHT(
        R.string.theme_jota_light,
        0xFFFFFFFF.toInt(),
        0xFF1E293B.toInt(),
        0xFFF1F5F9.toInt(),
        0xFFCBD5E1.toInt(),
        0xFFE2E8F0.toInt(),
        0xFF334155.toInt(),
        0xFFF0F9FF.toInt(),
        0xFFBAE6FD.toInt(),
        0xFF0284C7.toInt(),
        true
    ),
    MINT_PAPER(
        R.string.theme_mint_paper,
        0xFFF4FAF8.toInt(),
        0xFF1B3B36.toInt(),
        0xFFE3F2EE.toInt(),
        0xFFB8DCD2.toInt(),
        0xFFD5ECE6.toInt(),
        0xFF1F4E46.toInt(),
        0xFFE1F3EE.toInt(),
        0xFFB2E5D6.toInt(),
        0xFF0D9488.toInt(),
        true
    ),
    SEPIA(
        R.string.theme_sepia,
        0xFFFBF7EE.toInt(),
        0xFF3D3122.toInt(),
        0xFFF2E9D8.toInt(),
        0xFFD8C9AE.toInt(),
        0xFFE8DEC8.toInt(),
        0xFF4A3B28.toInt(),
        0xFFF3EAD8.toInt(),
        0xFFE2CFAF.toInt(),
        0xFFB45309.toInt(),
        true
    ),
    DARK(
        R.string.theme_dark,
        0xFF16181D.toInt(),
        0xFFE6EDF3.toInt(),
        0xFF1F242D.toInt(),
        0xFF30363D.toInt(),
        0xFF222733.toInt(),
        0xFFCBD5E1.toInt(),
        0xFF212631.toInt(),
        0xFF264F78.toInt(),
        0xFF58A6FF.toInt(),
        false
    ),
    EINK(
        R.string.theme_eink,
        0xFFFFFFFF.toInt(),
        0xFF000000.toInt(),
        0xFFF2F2F2.toInt(),
        0xFF888888.toInt(),
        0xFFEAEAEA.toInt(),
        0xFF000000.toInt(),
        0xFFEAEAEA.toInt(),
        0xFFCCCCCC.toInt(),
        0xFF000000.toInt(),
        true
    ),
    CONSOLE_CHROME(
        R.string.theme_console_chrome,
        0xFFDEDEDE.toInt(),
        0xFF21242E.toInt(),
        0xFF7A8ABA.toInt(),
        0xFF3D4F97.toInt(),
        0xFF9FBEE7.toInt(),
        0xFF21242E.toInt(),
        0xFFC0D5E6.toInt(),
        0xFFACACE7.toInt(),
        0xFFF68D1F.toInt(),
        false
    );

    val isDark: Boolean
        get() = computeLuminance255(bg) < 128

    val surfaceBg: Int
        get() = if (this == CONSOLE_CHROME) bg else chromeBg

    val mutedText: Int
        get() = applyMutedAlpha(text)

    val textOnAccent: Int
        get() = resolveTextOnAccent(accent)

    val infoText: Int
        get() = if (this == CONSOLE_CHROME) chromeBorder else accent

    val successText: Int
        get() = if (isDark) 0xFF4ADE80.toInt() else 0xFF15803D.toInt()

    val errorText: Int
        get() = if (isDark) 0xFFF87171.toInt() else 0xFFB91C1C.toInt()

    val topBarBg: Int
        get() = if (this == CONSOLE_CHROME) 0xFF21242E.toInt() else chromeBg

    val topBarText: Int
        get() = if (this == CONSOLE_CHROME) 0xFFF8FAFC.toInt() else text

    companion object {
        const val MUTED_TEXT_ALPHA = 196 // ~77% opacity per DESIGN.md

        fun computeLuminance255(color: Int): Int {
            val r = (color shr 16) and 0xFF
            val g = (color shr 8) and 0xFF
            val b = color and 0xFF
            return (r * 299 + g * 587 + b * 114) / 1000
        }

        fun applyMutedAlpha(color: Int, alpha: Int = MUTED_TEXT_ALPHA): Int =
            ((alpha and 0xFF) shl 24) or (color and 0x00FFFFFF)

        fun resolveTextOnAccent(accentColor: Int): Int =
            if (computeLuminance255(accentColor) >= 150) 0xFF111827.toInt() else 0xFFFFFFFF.toInt()
    }
}

data class EditRecord(
    val startLine: Int,
    val oldLines: List<String>,
    val newLines: List<String>,
    val prevCursorLine: Int,
    val prevCursorCol: Int,
    val afterCursorLine: Int,
    val afterCursorCol: Int,
    val prevSelAnchorLine: Int = -1,
    val prevSelAnchorCol: Int = -1
)

enum class FocusRegion { EDITOR, MENU, TAB, QUICK, STATUS, OTHER }

object FocusCycle {
    fun nextForF10(current: FocusRegion): FocusRegion =
        if (current == FocusRegion.EDITOR) FocusRegion.MENU else FocusRegion.EDITOR

    fun nextForF6(
        current: FocusRegion,
        hasTabBar: Boolean = true,
        hasQuickBar: Boolean = true,
        reverse: Boolean = false
    ): FocusRegion {
        val order = ArrayList<FocusRegion>(4)
        order.add(FocusRegion.EDITOR)
        order.add(FocusRegion.MENU)
        if (hasTabBar) order.add(FocusRegion.TAB)
        if (hasQuickBar) order.add(FocusRegion.QUICK)
        val idx = order.indexOf(current)
        if (idx < 0) return FocusRegion.EDITOR
        val nextIdx = if (reverse) (idx - 1 + order.size) % order.size else (idx + 1) % order.size
        return order[nextIdx]
    }
}

fun formatAboutVersionLabel(versionName: String, versionCode: Int): String =
    "TextEdit v$versionName (Build$versionCode)"

class TabSession(
    var title: String,
    var uri: Uri? = null,
    var webDavUrl: String? = null,
    var remoteGitHubPath: String? = null,
    var notionPageId: String? = null,
    var notionTitle: String? = null,
    val lines: ArrayList<String> = arrayListOf(""),
    var encoding: Charset = Charsets.UTF_8,
    var hasBom: Boolean = false,
    var lineEnding: String = "LF",
    var hasTrailingNewline: Boolean = false,
    var remoteGitHubSha: String? = null,
    var webDavEtag: String? = null,
    var syntaxLangOverride: SyntaxHighlighter.Lang? = null,
    var cursorLine: Int = 0,
    var cursorCol: Int = 0,
    var scrollYOffset: Float = 0f,
    var isModified: Boolean = false,
    var editRevision: Long = 0L,
    val bookmarks: LinkedHashSet<Int> = LinkedHashSet(),
    val undoStack: ArrayDeque<EditRecord> = ArrayDeque(),
    val redoStack: ArrayDeque<EditRecord> = ArrayDeque()
) {
    fun recordEdit() {
        editRevision++
        isModified = true
    }

    fun clearModifiedIfUnchangedSince(savedRevision: Long): Boolean {
        if (editRevision == savedRevision) {
            isModified = false
            return true
        }
        return false
    }
}

data class RecentFileItem(
    val name: String,
    val uriString: String
)

object EditorSessionStore {
    val tabs = ArrayList<TabSession>()
    var currentTabIndex: Int = 0
}