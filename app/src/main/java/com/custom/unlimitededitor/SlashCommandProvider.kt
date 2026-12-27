package com.custom.unlimitededitor

import android.content.Context
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.ColorDrawable
import android.graphics.drawable.GradientDrawable
import android.os.Build
import android.text.TextUtils
import android.util.TypedValue
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.LinearLayout
import android.widget.PopupWindow
import android.widget.ScrollView
import android.widget.TextView
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

data class SlashCommand(
    val trigger: String,
    val labelRes: Int,
    val snippet: String,
    val cursorOffset: Int = snippet.length,
    val dynamicSnippet: (() -> String)? = null
) {
    fun resolveSnippet(): String = dynamicSnippet?.invoke() ?: snippet

    fun resolveCursorOffset(resolved: String): Int {
        return if (dynamicSnippet != null) {
            resolved.length
        } else {
            cursorOffset.coerceIn(0, resolved.length)
        }
    }
}

data class SlashTokenMatch(
    val slashCol: Int,
    val query: String
)

object SlashCommandProvider {

    private val MARKDOWN_COMMANDS: List<SlashCommand> = listOf(
        SlashCommand("h1", R.string.slash_md_h1, "# "),
        SlashCommand("h2", R.string.slash_md_h2, "## "),
        SlashCommand("h3", R.string.slash_md_h3, "### "),
        SlashCommand("todo", R.string.slash_md_todo, "- [ ] "),
        SlashCommand("note", R.string.slash_md_note, "> [!NOTE]\n> "),
        SlashCommand("tip", R.string.slash_md_tip, "> [!TIP]\n> "),
        SlashCommand("warn", R.string.slash_md_warn, "> [!WARNING]\n> "),
        SlashCommand("table", R.string.slash_md_table, "| Col 1 | Col 2 |\n| --- | --- |\n|  |  |", cursorOffset = 2),
        SlashCommand("code", R.string.slash_md_code, "```\n\n```", cursorOffset = 4),
        SlashCommand(
            trigger = "date",
            labelRes = R.string.slash_md_date,
            snippet = "",
            dynamicSnippet = {
                SimpleDateFormat("yyyy-MM-dd", Locale.US).format(Date())
            }
        )
    )

    private val KOTLIN_JAVA_COMMANDS: List<SlashCommand> = listOf(
        SlashCommand("fun", R.string.slash_code_fun, "fun name() {\n    \n}", cursorOffset = 4),
        SlashCommand("class", R.string.slash_code_class, "class Name {\n    \n}", cursorOffset = 6),
        SlashCommand("if", R.string.slash_code_if, "if () {\n    \n}", cursorOffset = 4),
        SlashCommand("for", R.string.slash_code_for, "for (item in items) {\n    \n}", cursorOffset = 5),
        SlashCommand("try", R.string.slash_code_try, "try {\n    \n} catch (e: Exception) {\n    \n}", cursorOffset = 10)
    )

    private val JSON_COMMANDS: List<SlashCommand> = listOf(
        SlashCommand("obj", R.string.slash_json_obj, "{\n    \"key\": \"value\"\n}", cursorOffset = 7),
        SlashCommand("arr", R.string.slash_json_arr, "[\n    \n]", cursorOffset = 6)
    )

    private val HTML_XML_COMMANDS: List<SlashCommand> = listOf(
        SlashCommand("div", R.string.slash_html_div, "<div>\n    \n</div>", cursorOffset = 10),
        SlashCommand("a", R.string.slash_html_a, "<a href=\"\"></a>", cursorOffset = 9),
        SlashCommand("img", R.string.slash_html_img, "<img src=\"\" alt=\"\" />", cursorOffset = 10),
        SlashCommand("table", R.string.slash_html_table, "<table>\n    <tr>\n        <td></td>\n    </tr>\n</table>", cursorOffset = 29)
    )

    fun commandsForLanguage(lang: SyntaxHighlighter.Lang): List<SlashCommand> = when (lang) {
        SyntaxHighlighter.Lang.PLAIN -> emptyList()
        SyntaxHighlighter.Lang.MARKDOWN -> MARKDOWN_COMMANDS
        SyntaxHighlighter.Lang.KOTLIN_JAVA -> KOTLIN_JAVA_COMMANDS
        SyntaxHighlighter.Lang.JSON -> JSON_COMMANDS
        SyntaxHighlighter.Lang.HTML_XML -> HTML_XML_COMMANDS
        else -> emptyList()
    }

    fun filterCommands(lang: SyntaxHighlighter.Lang, query: String): List<SlashCommand> {
        val base = commandsForLanguage(lang)
        if (base.isEmpty()) return emptyList()
        val q = query.trim().lowercase(Locale.ROOT)
        if (q.isEmpty()) return base
        val prefixMatches = ArrayList<SlashCommand>()
        val containsMatches = ArrayList<SlashCommand>()
        for (cmd in base) {
            val t = cmd.trigger.lowercase(Locale.ROOT)
            when {
                t.startsWith(q) -> prefixMatches.add(cmd)
                t.contains(q) -> containsMatches.add(cmd)
            }
        }
        return prefixMatches + containsMatches
    }

    fun detectActiveSlashToken(
        line: String,
        cursorCol: Int,
        lang: SyntaxHighlighter.Lang
    ): SlashTokenMatch? {
        if (commandsForLanguage(lang).isEmpty()) return null
        val safeCol = cursorCol.coerceIn(0, line.length)
        if (safeCol == 0) return null

        var i = safeCol - 1
        while (i >= 0) {
            val ch = line[i]
            if (ch == '/') {
                val atBoundary = (i == 0) || line[i - 1] == ' ' || line[i - 1] == '\t'
                if (!atBoundary) return null
                val query = line.substring(i + 1, safeCol)
                return SlashTokenMatch(slashCol = i, query = query)
            }
            if (ch !in 'a'..'z' && ch !in 'A'..'Z' && ch !in '0'..'9') {
                return null
            }
            i--
        }
        return null
    }

    fun buildSlashCommandEditRecord(
        lines: List<String>,
        lineIndex: Int,
        slashCol: Int,
        cursorCol: Int,
        command: SlashCommand
    ): EditRecord {
        val safeLineIdx = lineIndex.coerceIn(0, (lines.size - 1).coerceAtLeast(0))
        val original = lines.getOrElse(safeLineIdx) { "" }
        val safeStart = slashCol.coerceIn(0, original.length)
        val safeEnd = cursorCol.coerceIn(safeStart, original.length)
        val before = original.substring(0, safeStart)
        val after = original.substring(safeEnd)

        val resolved = command.resolveSnippet()
        val targetOffset = command.resolveCursorOffset(resolved)
        val combined = before + resolved + after
        val newLines = combined.split('\n')

        val prefixToCursor = before + resolved.substring(0, targetOffset)
        val afterCursorLine = safeLineIdx + prefixToCursor.count { it == '\n' }
        val lastNewlineIdx = prefixToCursor.lastIndexOf('\n')
        val afterCursorCol = if (lastNewlineIdx >= 0) {
            prefixToCursor.length - lastNewlineIdx - 1
        } else {
            prefixToCursor.length
        }

        return EditRecord(
            startLine = safeLineIdx,
            oldLines = listOf(original),
            newLines = newLines,
            prevCursorLine = safeLineIdx,
            prevCursorCol = safeEnd,
            afterCursorLine = afterCursorLine,
            afterCursorCol = afterCursorCol
        )
    }
}

class SlashCommandPopup(
    private val context: Context,
    private val onSelect: (SlashCommand) -> Unit
) {
    private var popupWindow: PopupWindow? = null
    private var containerLayout: LinearLayout? = null
    private var scrollView: ScrollView? = null
    private var currentCommands: List<SlashCommand> = emptyList()
    private var selectedIndex: Int = 0
    private var currentTheme: EditorTheme = EditorTheme.JOTA_LIGHT
    private val rowViews = ArrayList<LinearLayout>()

    private fun dp(value: Int): Int =
        (value * context.resources.displayMetrics.density).toInt().coerceAtLeast(1)

    fun isShowing(): Boolean = popupWindow?.isShowing == true

    fun getSelectedCommand(): SlashCommand? = currentCommands.getOrNull(selectedIndex)

    fun moveSelection(delta: Int): Boolean {
        if (!isShowing() || currentCommands.isEmpty()) return false
        val size = currentCommands.size
        selectedIndex = ((selectedIndex + delta) % size + size) % size
        refreshRowStyles()
        val targetRow = rowViews.getOrNull(selectedIndex)
        val sv = scrollView
        if (targetRow != null && sv != null) {
            sv.post {
                val top = targetRow.top
                val bottom = targetRow.bottom
                if (top < sv.scrollY) {
                    sv.smoothScrollTo(0, top)
                } else if (bottom > sv.scrollY + sv.height) {
                    sv.smoothScrollTo(0, bottom - sv.height)
                }
            }
        }
        return true
    }

    fun showOrUpdate(
        anchorView: View,
        cursorWindowX: Float,
        cursorWindowY: Float,
        lineHeightPx: Float,
        theme: EditorTheme,
        commands: List<SlashCommand>
    ) {
        if (commands.isEmpty()) {
            dismiss()
            return
        }
        currentTheme = theme
        currentCommands = commands
        if (selectedIndex !in commands.indices) {
            selectedIndex = 0
        }

        val widthPx = dp(240)
        val maxHeightPx = dp(220)
        val panel = containerLayout ?: LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(4), dp(4), dp(4), dp(4))
        }.also { containerLayout = it }

        val borderCol = if (theme == EditorTheme.EINK) theme.chromeBorder
            else EditorTheme.applyMutedAlpha(theme.chromeBorder, 180)
        panel.background = GradientDrawable().apply {
            cornerRadius = dp(10).toFloat()
            setColor(theme.bg)
            setStroke(dp(1), borderCol)
        }

        val sv = scrollView ?: object : ScrollView(context) {
            override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
                val capped = View.MeasureSpec.makeMeasureSpec(maxHeightPx, View.MeasureSpec.AT_MOST)
                super.onMeasure(widthMeasureSpec, capped)
            }
        }.apply {
            isVerticalScrollBarEnabled = false
            isFocusable = false
            addView(panel)
        }.also { scrollView = it }

        panel.removeAllViews()
        rowViews.clear()
        for (i in commands.indices) {
            val cmd = commands[i]
            val row = LinearLayout(context).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
                minimumHeight = dp(32)
                setPadding(dp(12), dp(4), dp(12), dp(4))
                isClickable = true
                isFocusable = false
                setOnClickListener {
                    dismiss()
                    onSelect(cmd)
                }
            }
            val triggerTv = TextView(context).apply {
                text = "/${cmd.trigger}"
                setTextSize(TypedValue.COMPLEX_UNIT_SP, 12.5f)
                typeface = Typeface.MONOSPACE
                setTextColor(theme.accent)
                maxLines = 1
                isSingleLine = true
                setPadding(0, 0, dp(8), 0)
            }
            val descTv = TextView(context).apply {
                text = context.getString(cmd.labelRes)
                setTextSize(TypedValue.COMPLEX_UNIT_SP, 12.5f)
                setTextColor(theme.text)
                maxLines = 1
                isSingleLine = true
                ellipsize = TextUtils.TruncateAt.END
                layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
            }
            row.addView(triggerTv)
            row.addView(descTv)
            rowViews.add(row)
            panel.addView(row)
        }
        refreshRowStyles()

        val popup = popupWindow ?: PopupWindow(sv, widthPx, ViewGroup.LayoutParams.WRAP_CONTENT, false).apply {
            isOutsideTouchable = true
            isFocusable = false
            inputMethodMode = PopupWindow.INPUT_METHOD_NEEDED
            setBackgroundDrawable(ColorDrawable(Color.TRANSPARENT))
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.LOLLIPOP) {
                elevation = dp(8).toFloat()
            }
        }.also { popupWindow = it }

        sv.measure(
            View.MeasureSpec.makeMeasureSpec(widthPx, View.MeasureSpec.EXACTLY),
            View.MeasureSpec.makeMeasureSpec(maxHeightPx, View.MeasureSpec.AT_MOST)
        )
        val popupH = sv.measuredHeight.coerceAtMost(maxHeightPx)
        val dm = context.resources.displayMetrics
        val posX = cursorWindowX.toInt().coerceIn(dp(8), (dm.widthPixels - widthPx - dp(8)).coerceAtLeast(dp(8)))
        val belowY = (cursorWindowY + lineHeightPx + dp(4)).toInt()
        val aboveY = (cursorWindowY - popupH - dp(4)).toInt()
        val posY = if (belowY + popupH > dm.heightPixels - dp(48) && aboveY >= dp(16)) aboveY else belowY

        if (popup.isShowing) {
            popup.update(posX, posY, widthPx, ViewGroup.LayoutParams.WRAP_CONTENT)
        } else {
            popup.showAtLocation(anchorView, Gravity.NO_GRAVITY, posX, posY)
        }
    }

    private fun refreshRowStyles() {
        val radius = dp(6).toFloat()
        for (i in rowViews.indices) {
            val isSelected = i == selectedIndex
            rowViews[i].background = GradientDrawable().apply {
                cornerRadius = radius
                if (isSelected) {
                    setColor(currentTheme.selectionBg)
                    setStroke(dp(1), currentTheme.accent)
                } else {
                    setColor(Color.TRANSPARENT)
                }
            }
        }
    }

    fun dismiss() {
        popupWindow?.let {
            if (it.isShowing) {
                it.dismiss()
            }
        }
        currentCommands = emptyList()
        selectedIndex = 0
        rowViews.clear()
    }
}
