package com.custom.unlimitededitor

import android.app.AlertDialog
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.DialogInterface
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.os.Build
import android.text.InputType
import android.view.Gravity
import android.view.KeyEvent
import android.view.View
import android.view.inputmethod.EditorInfo
import android.webkit.WebView
import android.widget.Button
import android.widget.CheckBox
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import android.widget.Toast
import java.nio.charset.Charset
import java.util.Locale

object EditorDialogs {

    private fun AlertDialog.Builder.showManaged(
        activity: MainActivity,
        cancelableOnEscape: Boolean = true,
        extraKeyListener: ((DialogInterface, Int, KeyEvent) -> Boolean)? = null,
        onDismissExtra: (() -> Unit)? = null
    ): AlertDialog {
        val dialog = create()
        activity.registerAndShowManagedDialog(dialog, cancelableOnEscape, extraKeyListener, onDismissExtra)
        return dialog
    }

    private fun softBorder(theme: EditorTheme): Int =
        if (theme == EditorTheme.EINK) theme.chromeBorder
        else EditorTheme.applyMutedAlpha(theme.chromeBorder, 165)

    private fun styleRoundedInput(input: EditText, activity: MainActivity, theme: EditorTheme) {
        input.setTextColor(theme.text)
        input.setHintTextColor(theme.mutedText)
        input.setPadding(activity.dpToPx(12), activity.dpToPx(10), activity.dpToPx(12), activity.dpToPx(10))
        input.background = GradientDrawable().apply {
            setColor(theme.surfaceBg)
            cornerRadius = activity.dpToPx(10).toFloat()
            setStroke(activity.dpToPx(1), softBorder(theme))
        }
    }

    private fun styleRoundedButton(
        btn: Button,
        activity: MainActivity,
        theme: EditorTheme,
        isPrimary: Boolean = false
    ) {
        btn.isAllCaps = false
        btn.minimumHeight = activity.dpToPx(40)
        btn.minHeight = activity.dpToPx(40)
        btn.setPadding(activity.dpToPx(12), activity.dpToPx(8), activity.dpToPx(12), activity.dpToPx(8))
        btn.setTextColor(if (isPrimary) theme.textOnAccent else theme.text)
        btn.background = GradientDrawable().apply {
            setColor(if (isPrimary) theme.accent else theme.surfaceBg)
            cornerRadius = activity.dpToPx(10).toFloat()
            if (!isPrimary) {
                setStroke(activity.dpToPx(1), softBorder(theme))
            }
        }
    }

    fun showFindReplaceDialog(
        activity: MainActivity,
        editorView: LargeTextEditorView,
        initialSearchQuery: String,
        initialReplaceQuery: String,
        initialRegex: Boolean,
        initialCaseSensitive: Boolean,
        onStateChanged: (query: String, replaceQuery: String, useRegex: Boolean, caseSensitive: Boolean) -> Unit
    ) {
        val theme = editorView.currentTheme
        val layout = LinearLayout(activity).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(40, 20, 40, 10)
        }
        val session = MainActivity.FindDialogSession(editorView.getSelectedText(), initialSearchQuery)
        val findInput = EditText(activity).apply {
            hint = activity.getString(R.string.find_input_hint)
            setText(session.query)
            setSelection(text.length)
            styleRoundedInput(this, activity, theme)
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            ).apply { bottomMargin = activity.dpToPx(8) }
        }
        val replaceInput = EditText(activity).apply {
            hint = activity.getString(R.string.replace_input_hint)
            setText(initialReplaceQuery)
            styleRoundedInput(this, activity, theme)
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            ).apply { bottomMargin = activity.dpToPx(4) }
        }

        val optionRow = LinearLayout(activity).apply {
            orientation = LinearLayout.HORIZONTAL
            setPadding(0, 10, 0, 4)
        }
        val cbRegex = CheckBox(activity).apply {
            text = activity.getString(R.string.find_opt_regex)
            isChecked = initialRegex
            setPadding(0, 0, 24, 0)
        }
        val cbCase = CheckBox(activity).apply {
            text = activity.getString(R.string.find_opt_case_sensitive)
            isChecked = initialCaseSensitive
        }
        optionRow.addView(cbRegex)
        optionRow.addView(cbCase)

        val statusTv = TextView(activity).apply {
            textSize = 12f
            setTextColor(theme.mutedText)
            setPadding(4, 6, 4, 8)
            visibility = View.GONE
        }

        val actionRow1 = LinearLayout(activity).apply {
            orientation = LinearLayout.HORIZONTAL
            setPadding(0, 8, 0, 4)
        }
        val actionRow2 = LinearLayout(activity).apply {
            orientation = LinearLayout.HORIZONTAL
            setPadding(0, 4, 0, 4)
        }

        val btnPrev = Button(activity).apply {
            text = activity.getString(R.string.btn_find_prev)
            styleRoundedButton(this, activity, theme)
            layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f).apply { marginEnd = activity.dpToPx(4) }
        }
        val btnNext = Button(activity).apply {
            text = activity.getString(R.string.btn_find_next)
            styleRoundedButton(this, activity, theme)
            layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f).apply { marginStart = activity.dpToPx(4) }
        }
        val btnReplace = Button(activity).apply {
            text = activity.getString(R.string.btn_replace_one)
            styleRoundedButton(this, activity, theme)
            layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f).apply { marginEnd = activity.dpToPx(4) }
        }
        val btnReplaceAll = Button(activity).apply {
            text = activity.getString(R.string.btn_replace_all)
            styleRoundedButton(this, activity, theme, isPrimary = true)
            layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f).apply { marginStart = activity.dpToPx(4) }
        }

        actionRow1.addView(btnPrev)
        actionRow1.addView(btnNext)
        actionRow2.addView(btnReplace)
        actionRow2.addView(btnReplaceAll)

        layout.addView(findInput)
        layout.addView(replaceInput)
        layout.addView(optionRow)
        layout.addView(statusTv)
        layout.addView(actionRow1)
        layout.addView(actionRow2)

        val dialog = AlertDialog.Builder(activity)
            .setTitle(activity.getString(R.string.cmd_replace))
            .setView(layout)
            .setNegativeButton(activity.getString(R.string.btn_close), null)
            .create()

        fun syncQueryState(): Triple<String, Boolean, Boolean>? {
            val q = findInput.text.toString()
            val r = replaceInput.text.toString()
            val useRe = cbRegex.isChecked
            val ignoreCase = !cbCase.isChecked
            session.updateQueryFromUserInput(q)
            onStateChanged(q, r, useRe, cbCase.isChecked)
            if (useRe && !editorView.isValidRegex(q)) {
                statusTv.text = activity.getString(R.string.err_invalid_regex)
                statusTv.visibility = View.VISIBLE
                return null
            }
            statusTv.visibility = View.GONE
            return Triple(q, useRe, ignoreCase)
        }

        btnPrev.setOnClickListener {
            val (q, useRe, ignoreCase) = syncQueryState() ?: return@setOnClickListener
            val found = editorView.findPrevious(q, useRegex = useRe, ignoreCase = ignoreCase)
            session.onEditorSelectionChangedDuringSession(editorView.getSelectedText())
            if (!found) {
                statusTv.text = activity.getString(R.string.find_status_not_found)
                statusTv.visibility = View.VISIBLE
            }
        }

        btnNext.setOnClickListener {
            val (q, useRe, ignoreCase) = syncQueryState() ?: return@setOnClickListener
            val found = editorView.findNext(q, useRegex = useRe, ignoreCase = ignoreCase)
            session.onEditorSelectionChangedDuringSession(editorView.getSelectedText())
            if (!found) {
                statusTv.text = activity.getString(R.string.find_status_not_found)
                statusTv.visibility = View.VISIBLE
            }
        }

        btnReplace.setOnClickListener {
            val (q, useRe, ignoreCase) = syncQueryState() ?: return@setOnClickListener
            val r = replaceInput.text.toString()
            val ok = editorView.replaceCurrent(q, r, useRegex = useRe, ignoreCase = ignoreCase)
            session.onEditorSelectionChangedDuringSession(editorView.getSelectedText())
            if (!ok) {
                statusTv.text = activity.getString(R.string.replace_status_not_found)
                statusTv.visibility = View.VISIBLE
            }
        }

        btnReplaceAll.setOnClickListener {
            val (q, useRe, ignoreCase) = syncQueryState() ?: return@setOnClickListener
            val r = replaceInput.text.toString()
            val cnt = editorView.replaceAll(q, r, useRegex = useRe, ignoreCase = ignoreCase)
            session.onEditorSelectionChangedDuringSession(editorView.getSelectedText())
            if (cnt >= 0) {
                statusTv.text = activity.getString(R.string.replace_status_count, cnt)
                statusTv.visibility = View.VISIBLE
            }
        }

        activity.registerAndShowManagedDialog(dialog)
    }

    fun showLineFilterDialog(
        activity: MainActivity,
        editorView: LargeTextEditorView,
        currentTabTitle: String,
        initialPattern: String,
        initialRegex: Boolean,
        initialCaseSensitive: Boolean,
        initialInvert: Boolean,
        onStateChanged: (pattern: String, useRegex: Boolean, caseSensitive: Boolean, invert: Boolean) -> Unit,
        onExtractToNewTab: (title: String, lines: ArrayList<String>, charset: Charset) -> Unit
    ) {
        val theme = editorView.currentTheme
        val rootLayout = LinearLayout(activity).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(36, 20, 36, 12)
        }

        val inputRow = LinearLayout(activity).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        val patternInput = EditText(activity).apply {
            hint = activity.getString(R.string.filter_input_hint)
            setText(initialPattern)
            setSelection(text.length)
            styleRoundedInput(this, activity, theme)
            layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f).apply {
                marginEnd = activity.dpToPx(6)
            }
        }
        val btnRun = Button(activity).apply {
            text = activity.getString(R.string.filter_btn_run)
            styleRoundedButton(this, activity, theme, isPrimary = true)
        }
        inputRow.addView(patternInput)
        inputRow.addView(btnRun)

        val optRow = LinearLayout(activity).apply {
            orientation = LinearLayout.HORIZONTAL
            setPadding(0, 6, 0, 8)
        }
        val cbRegex = CheckBox(activity).apply {
            text = activity.getString(R.string.filter_opt_regex)
            isChecked = initialRegex
            setPadding(0, 0, 16, 0)
        }
        val cbCase = CheckBox(activity).apply {
            text = activity.getString(R.string.filter_opt_case)
            isChecked = initialCaseSensitive
            setPadding(0, 0, 16, 0)
        }
        val cbInvert = CheckBox(activity).apply {
            text = activity.getString(R.string.filter_opt_invert)
            isChecked = initialInvert
        }
        optRow.addView(cbRegex)
        optRow.addView(cbCase)
        optRow.addView(cbInvert)

        val countTv = TextView(activity).apply {
            text = activity.getString(R.string.filter_initial_hint)
            textSize = 12f
            typeface = Typeface.DEFAULT_BOLD
            setTextColor(theme.infoText)
            setPadding(4, 4, 4, 10)
        }

        val listScroll = ScrollView(activity).apply {
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                (activity.resources.displayMetrics.heightPixels * 0.42f).toInt()
            )
            background = GradientDrawable().apply {
                setColor(theme.surfaceBg)
                cornerRadius = activity.dpToPx(10).toFloat()
                setStroke(activity.dpToPx(1), softBorder(theme))
            }
        }
        val resultContainer = LinearLayout(activity).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(8, 8, 8, 8)
        }
        listScroll.addView(resultContainer)

        rootLayout.addView(inputRow)
        rootLayout.addView(optRow)
        rootLayout.addView(countTv)
        rootLayout.addView(listScroll)

        var currentMatches: List<Pair<Int, String>> = emptyList()

        val dialog = AlertDialog.Builder(activity)
            .setTitle(activity.getString(R.string.dialog_filter_title, currentTabTitle))
            .setView(rootLayout)
            .setPositiveButton(activity.getString(R.string.filter_btn_extract_tab)) { _, _ ->
                if (currentMatches.isEmpty()) {
                    Toast.makeText(activity, activity.getString(R.string.toast_filter_no_results), Toast.LENGTH_SHORT).show()
                } else {
                    val defaultCs = try { Charset.forName(EditorSettings.defaultEncoding) } catch (_: Exception) { Charsets.UTF_8 }
                    val extractedLines = ArrayList<String>(currentMatches.size)
                    for ((_, lineText) in currentMatches) {
                        extractedLines.add(lineText)
                    }
                    val baseTitle = currentTabTitle.substringBeforeLast('.')
                    val newTitle = activity.getString(R.string.filter_result_filename, baseTitle)
                    onExtractToNewTab(newTitle, extractedLines, defaultCs)
                    Toast.makeText(activity, activity.getString(R.string.toast_filter_extracted, extractedLines.size), Toast.LENGTH_SHORT).show()
                }
            }
            .setNegativeButton(activity.getString(R.string.btn_close), null)
            .create()

        fun executeFilter() {
            val pat = patternInput.text.toString()
            val useRe = cbRegex.isChecked
            val ignoreCase = !cbCase.isChecked
            val invert = cbInvert.isChecked

            onStateChanged(pat, useRe, cbCase.isChecked, invert)

            resultContainer.removeAllViews()
            if (pat.isEmpty()) {
                currentMatches = emptyList()
                countTv.text = activity.getString(R.string.filter_status_enter_pattern)
                return
            }
            if (useRe && !editorView.isValidRegex(pat)) {
                currentMatches = emptyList()
                countTv.text = activity.getString(R.string.err_invalid_regex)
                return
            }

            currentMatches = editorView.filterLines(pat, useRegex = useRe, ignoreCase = ignoreCase, invertMatch = invert)
            val total = editorView.getTotalLines()
            val previewLimit = 500
            val suffix = if (currentMatches.size > previewLimit) {
                " " + activity.getString(R.string.filter_preview_limit_suffix, previewLimit)
            } else ""
            countTv.text = activity.getString(R.string.filter_status_match_count, total, currentMatches.size, suffix)

            val shown = if (currentMatches.size > previewLimit) currentMatches.subList(0, previewLimit) else currentMatches
            for ((lineIdx, lineText) in shown) {
                val itemTv = TextView(activity).apply {
                    text = "${(lineIdx + 1).toString().padStart(4, ' ')} | $lineText"
                    textSize = 12f
                    typeface = Typeface.MONOSPACE
                    setTextColor(theme.text)
                    setPadding(12, 10, 12, 10)
                    isFocusable = true
                    setOnClickListener {
                        dialog.dismiss()
                        editorView.goToLineAndCol(lineIdx + 1, 1)
                    }
                }
                val divider = View(activity).apply {
                    setBackgroundColor(softBorder(theme))
                    layoutParams = LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, activity.dpToPx(1))
                }
                resultContainer.addView(itemTv)
                resultContainer.addView(divider)
            }
        }

        btnRun.setOnClickListener { executeFilter() }
        patternInput.setOnKeyListener { _, keyCode, event ->
            if (event.action == KeyEvent.ACTION_DOWN &&
                (keyCode == KeyEvent.KEYCODE_ENTER || keyCode == KeyEvent.KEYCODE_NUMPAD_ENTER)
            ) {
                executeFilter()
                true
            } else false
        }

        activity.registerAndShowManagedDialog(dialog)
        if (initialPattern.isNotEmpty()) {
            executeFilter()
        }
    }

    fun showGotoLineDialog(
        activity: MainActivity,
        editorView: LargeTextEditorView
    ) {
        val theme = editorView.currentTheme
        val layout = LinearLayout(activity).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(40, 20, 40, 10)
        }
        val lineInput = EditText(activity).apply {
            id = View.generateViewId()
            hint = activity.getString(R.string.goto_line_hint, editorView.getTotalLines())
            isSingleLine = true
            inputType = InputType.TYPE_CLASS_NUMBER
            imeOptions = EditorInfo.IME_ACTION_GO
            styleRoundedInput(this, activity, theme)
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            ).apply { bottomMargin = activity.dpToPx(8) }
        }
        val colInput = EditText(activity).apply {
            id = View.generateViewId()
            hint = activity.getString(R.string.goto_col_hint)
            isSingleLine = true
            inputType = InputType.TYPE_CLASS_NUMBER
            imeOptions = EditorInfo.IME_ACTION_DONE
            styleRoundedInput(this, activity, theme)
        }
        layout.addView(lineInput)
        layout.addView(colInput)

        val dialog = AlertDialog.Builder(activity)
            .setTitle(activity.getString(R.string.dialog_goto_title))
            .setView(layout)
            .setPositiveButton(activity.getString(R.string.btn_goto), null)
            .setNegativeButton(activity.getString(R.string.btn_cancel), null)
            .create()

        fun executeJumpAndDismiss(): Boolean {
            val target = MainActivity.parseJumpTarget(lineInput.text.toString(), colInput.text.toString()) ?: return false
            editorView.goToLineAndCol(target.line, target.col)
            dialog.dismiss()
            return true
        }

        val inputKeyListener = View.OnKeyListener { _, keyCode, event ->
            if (keyCode == KeyEvent.KEYCODE_ENTER || keyCode == KeyEvent.KEYCODE_NUMPAD_ENTER) {
                if (event.action == KeyEvent.ACTION_DOWN && event.repeatCount == 0) {
                    executeJumpAndDismiss()
                }
                return@OnKeyListener true
            }
            false
        }
        val editorActionListener = TextView.OnEditorActionListener { _, actionId, event ->
            if (MainActivity.isJumpSubmitEditorAction(actionId, event)) {
                executeJumpAndDismiss()
                return@OnEditorActionListener true
            }
            false
        }
        lineInput.setOnKeyListener(inputKeyListener)
        colInput.setOnKeyListener(inputKeyListener)
        lineInput.setOnEditorActionListener(editorActionListener)
        colInput.setOnEditorActionListener(editorActionListener)

        dialog.setOnShowListener {
            val posBtn = dialog.getButton(AlertDialog.BUTTON_POSITIVE)
            val negBtn = dialog.getButton(AlertDialog.BUTTON_NEGATIVE)
            posBtn?.setOnClickListener {
                if (!executeJumpAndDismiss()) {
                    dialog.dismiss()
                }
            }
            if (posBtn != null && negBtn != null) {
                if (posBtn.id == View.NO_ID) posBtn.id = View.generateViewId()
                if (negBtn.id == View.NO_ID) negBtn.id = View.generateViewId()
                lineInput.nextFocusDownId = colInput.id
                lineInput.nextFocusForwardId = colInput.id
                colInput.nextFocusDownId = posBtn.id
                colInput.nextFocusForwardId = posBtn.id
                posBtn.nextFocusForwardId = negBtn.id
            }
            lineInput.requestFocus()
            lineInput.post { lineInput.requestFocus() }
        }

        activity.registerAndShowManagedDialog(
            dialog,
            extraKeyListener = { _, keyCode, event ->
                if ((keyCode == KeyEvent.KEYCODE_ENTER || keyCode == KeyEvent.KEYCODE_NUMPAD_ENTER) &&
                    dialog.currentFocus !== dialog.getButton(AlertDialog.BUTTON_NEGATIVE)
                ) {
                    if (event.action == KeyEvent.ACTION_DOWN && event.repeatCount == 0) {
                        executeJumpAndDismiss()
                    }
                    true
                } else {
                    false
                }
            }
        )
    }

    fun showBookmarksDialog(
        activity: MainActivity,
        editorView: LargeTextEditorView,
        onEmpty: () -> Unit
    ) {
        val list = editorView.getBookmarksSorted()
        if (list.isEmpty()) {
            onEmpty()
            return
        }
        val labels = list.map { lineIdx ->
            activity.getString(R.string.bookmark_list_item, lineIdx + 1, editorView.getLinePreview(lineIdx))
        }.toTypedArray()

        AlertDialog.Builder(activity)
            .setTitle(activity.getString(R.string.dialog_bookmarks_title))
            .setItems(labels) { _, which ->
                editorView.goToLineAndCol(list[which] + 1, 1)
            }
            .setNegativeButton(activity.getString(R.string.btn_close), null)
            .showManaged(activity)
    }

    fun showRecentFilesDialog(
        activity: MainActivity,
        recents: List<RecentFileItem>,
        onSelectRecent: (RecentFileItem) -> Unit
    ) {
        if (recents.isEmpty()) {
            Toast.makeText(activity, activity.getString(R.string.toast_no_recent_files), Toast.LENGTH_SHORT).show()
            return
        }
        val names = recents.map { it.name }.toTypedArray()
        AlertDialog.Builder(activity)
            .setTitle(activity.getString(R.string.cmd_recent_files))
            .setItems(names) { _, which ->
                onSelectRecent(recents[which])
            }
            .setNegativeButton(activity.getString(R.string.btn_close), null)
            .showManaged(activity)
    }

    fun showStatsDialog(
        activity: MainActivity,
        editorView: LargeTextEditorView
    ) {
        val stats = editorView.getDocumentStatsData()
        val msg = activity.getString(
            R.string.dialog_stats_body,
            stats.totalCharsWithSpaces,
            stats.totalCharsWithoutSpaces,
            stats.wordCount,
            stats.lineCount,
            stats.visualLineCount,
            stats.selectedChars,
            stats.bookmarkCount
        )
        AlertDialog.Builder(activity)
            .setTitle(activity.getString(R.string.dialog_stats_title))
            .setMessage(msg)
            .setPositiveButton(activity.getString(R.string.btn_close), null)
            .showManaged(activity)
    }

    fun showEncodingDialog(
        activity: MainActivity,
        currentEncodingName: String,
        onReopenWithCharset: (Charset) -> Unit,
        onChangeSaveEncodingOnly: (Charset) -> Unit
    ) {
        val encodings = CharsetDetector.getSupportedEncodings(activity)
        if (encodings.isEmpty()) return

        var selectedIndex = encodings.indexOfFirst { (_, canonical) ->
            canonical.equals(currentEncodingName, ignoreCase = true)
        }
        if (selectedIndex < 0) selectedIndex = 0

        val labels = encodings.map { it.first }.toTypedArray()

        AlertDialog.Builder(activity)
            .setTitle(activity.getString(R.string.encoding_dialog_title))
            .setSingleChoiceItems(labels, selectedIndex) { _, which ->
                selectedIndex = which
            }
            .setPositiveButton(activity.getString(R.string.encoding_btn_reopen)) { _, _ ->
                val chosenCharset = CharsetDetector.resolveCharset(encodings[selectedIndex].second)
                onReopenWithCharset(chosenCharset)
            }
            .setNeutralButton(activity.getString(R.string.encoding_btn_save_only)) { _, _ ->
                val chosenCharset = CharsetDetector.resolveCharset(encodings[selectedIndex].second)
                onChangeSaveEncodingOnly(chosenCharset)
            }
            .setNegativeButton(activity.getString(R.string.btn_cancel), null)
            .showManaged(activity)
    }

    fun showLineEndingDialog(
        activity: MainActivity,
        tab: TabSession,
        onLineEndingChanged: () -> Unit
    ) {
        val options = arrayOf("LF (Unix / macOS)", "CRLF (Windows)")
        val checked = if (tab.lineEnding == "CRLF") 1 else 0
        AlertDialog.Builder(activity)
            .setTitle(activity.getString(R.string.status_line_ending_title))
            .setSingleChoiceItems(options, checked) { dialog, which ->
                tab.lineEnding = if (which == 1) "CRLF" else "LF"
                tab.isModified = true
                onLineEndingChanged()
                dialog.dismiss()
            }
            .setNegativeButton(android.R.string.cancel, null)
            .showManaged(activity)
    }

    fun showSyntaxLanguageDialog(
        activity: MainActivity,
        tabs: MutableList<TabSession>,
        currentTabIndex: Int,
        editorView: LargeTextEditorView,
        onSwitchTab: (Int) -> Unit,
        onRebuildTabBar: () -> Unit,
        onSaveTabsState: () -> Unit,
        onUpdateStatusBar: () -> Unit
    ) {
        val langs = SyntaxHighlighter.Lang.values()
        val names = langs.map { it.name.replace("_", "/") }.toTypedArray()
        val current = editorView.getSyntaxLanguage()
        val checked = langs.indexOf(current).coerceAtLeast(0)
        AlertDialog.Builder(activity)
            .setTitle(activity.getString(R.string.status_syntax_title))
            .setSingleChoiceItems(names, checked) { dialog, which ->
                val chosenLang = langs[which]
                val baseUntitled = activity.getString(R.string.tab_untitled).substringBeforeLast('.')
                if (tabs.isEmpty() || currentTabIndex < 0 || currentTabIndex !in tabs.indices) {
                    val defaultCs = try { Charset.forName(EditorSettings.defaultEncoding) } catch (_: Exception) { Charsets.UTF_8 }
                    val newIdx = MainActivity.createTabForSelectedLanguage(tabs, currentTabIndex, chosenLang, defaultCs, baseUntitled)
                    onSwitchTab(newIdx)
                    editorView.setSyntaxLanguage(chosenLang)
                    onSaveTabsState()
                } else {
                    val tab = tabs[currentTabIndex]
                    val renamed = MainActivity.applySyntaxLanguageToTab(tab, chosenLang, untitledFallback = baseUntitled)
                    editorView.setSyntaxLanguage(chosenLang)
                    if (renamed) {
                        onRebuildTabBar()
                    }
                    onSaveTabsState()
                }
                onUpdateStatusBar()
                dialog.dismiss()
            }
            .setNegativeButton(android.R.string.cancel, null)
            .showManaged(activity)
    }

    fun showAboutDialog(
        activity: MainActivity,
        onOpenUrl: (String) -> Unit,
        onCheckUpdates: () -> Unit,
        onShowFeedback: () -> Unit
    ) {
        val versionHeader = formatAboutVersionLabel(BuildConfig.VERSION_NAME, BuildConfig.VERSION_CODE)
        val message = activity.getString(R.string.about_message, versionHeader)
        val pad = (20 * activity.resources.displayMetrics.density).toInt()
        val container = LinearLayout(activity).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(pad, pad / 2, pad, 0)
        }
        val msgView = TextView(activity).apply {
            text = message
            textSize = 14f
        }
        container.addView(msgView)

        val dialog = AlertDialog.Builder(activity)
            .setTitle(activity.getString(R.string.about_title))
            .setView(container)
            .setPositiveButton(activity.getString(R.string.btn_close), null)
            .setNeutralButton(activity.getString(R.string.about_btn_github)) { _, _ ->
                onOpenUrl(activity.getString(R.string.url_github_repo))
            }
            .setNegativeButton(activity.getString(R.string.about_btn_support)) { _, _ ->
                onOpenUrl(activity.getString(R.string.url_sponsor))
            }
            .create()

        val btnParams = LinearLayout.LayoutParams(
            LinearLayout.LayoutParams.MATCH_PARENT,
            LinearLayout.LayoutParams.WRAP_CONTENT
        ).apply {
            topMargin = (12 * activity.resources.displayMetrics.density).toInt()
        }
        val theme = activity.editorView.currentTheme
        val checkUpdateBtn = Button(activity).apply {
            text = activity.getString(R.string.about_btn_check_update)
            styleRoundedButton(this, activity, theme)
            setOnClickListener {
                dialog.dismiss()
                onCheckUpdates()
            }
        }
        container.addView(checkUpdateBtn, btnParams)

        val feedbackBtn = Button(activity).apply {
            text = activity.getString(R.string.about_btn_feedback)
            styleRoundedButton(this, activity, theme)
            setOnClickListener {
                dialog.dismiss()
                onShowFeedback()
            }
        }
        val feedbackBtnParams = LinearLayout.LayoutParams(
            LinearLayout.LayoutParams.MATCH_PARENT,
            LinearLayout.LayoutParams.WRAP_CONTENT
        ).apply {
            topMargin = (12 * activity.resources.displayMetrics.density).toInt()
        }
        container.addView(feedbackBtn, feedbackBtnParams)
        activity.registerAndShowManagedDialog(dialog)
    }

    fun showFeedbackDialog(
        activity: MainActivity,
        onOpenUrl: (String) -> Unit
    ) {
        AlertDialog.Builder(activity)
            .setTitle(activity.getString(R.string.feedback_title))
            .setMessage(activity.getString(R.string.feedback_privacy_notice))
            .setPositiveButton(activity.getString(R.string.feedback_btn_open_issues)) { _, _ ->
                onOpenUrl("https://github.com/Mozaiq80/UnlimitedEditor/issues/new")
            }
            .setNeutralButton(activity.getString(R.string.feedback_btn_copy_version)) { _, _ ->
                val info = "TextEdit v${BuildConfig.VERSION_NAME} (Android ${Build.VERSION.RELEASE})"
                val clipboard = activity.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
                clipboard.setPrimaryClip(ClipData.newPlainText("App Version", info))
                Toast.makeText(activity, activity.getString(R.string.toast_version_copied), Toast.LENGTH_SHORT).show()
            }
            .setNegativeButton(activity.getString(R.string.btn_cancel), null)
            .showManaged(activity)
    }

    fun showHtmlUserGuideDialog(
        activity: MainActivity,
        theme: EditorTheme,
        onOpenGuideTextTab: () -> Unit
    ) {
        val locale = activity.resources.configuration.locales.get(0) ?: Locale.getDefault()
        val lang = locale.language.lowercase()
        val country = locale.country.uppercase()
        val assetName = when {
            lang == "ko" -> "guide_ko.html"
            lang == "es" -> "guide_es.html"
            lang == "pt" -> "guide_pt.html"
            lang == "ja" -> "guide_ja.html"
            lang == "zh" && (country == "TW" || country == "HK") -> "guide_zh_tw.html"
            lang == "zh" -> "guide_zh_cn.html"
            else -> "guide_en.html"
        }
        val rawHtml = try {
            activity.assets.open(assetName).bufferedReader(Charsets.UTF_8).use { it.readText() }
        } catch (_: Exception) {
            activity.assets.open("guide_en.html").bufferedReader(Charsets.UTF_8).use { it.readText() }
        }.replace("{{VERSION}}", BuildConfig.VERSION_NAME)

        val isDarkBg = (Color.red(theme.bg) * 299 + Color.green(theme.bg) * 587 + Color.blue(theme.bg) * 114) / 1000 < 128
        val bgHex = String.format("#%06X", 0xFFFFFF and theme.bg)
        val fgHex = String.format("#%06X", 0xFFFFFF and theme.text)
        val borderHex = if (isDarkBg) "#334155" else "#94A3B8"
        val codeBgHex = when {
            isDarkBg -> "#1E293B"
            theme == EditorTheme.CONSOLE_CHROME -> "#CBD5E1"
            else -> "#E2E8F0"
        }
        val linkHex = if (isDarkBg) "#38BDF8" else "#0369A1"
        val styledCss = """
            <style>
            body { background-color: $bgHex; color: $fgHex; font-family: sans-serif; line-height: 1.6; padding: 14px; font-size: 14px; }
            h1 { font-size: 18px; border-bottom: 2px solid $borderHex; padding-bottom: 6px; }
            h2 { font-size: 15.5px; margin-top: 18px; color: $linkHex; border-bottom: 1px solid $borderHex; padding-bottom: 4px; }
            h3 { font-size: 14px; margin-top: 14px; }
            hr { border: 0; border-top: 1px solid $borderHex; margin: 16px 0; }
            table { width: 100%; border-collapse: collapse; margin: 10px 0; font-size: 13px; }
            th, td { border: 1px solid $borderHex; padding: 6px 8px; text-align: left; }
            th { background-color: $codeBgHex; }
            code { background-color: $codeBgHex; padding: 2px 5px; border-radius: 4px; font-family: monospace; font-size: 12.5px; }
            kbd { display: inline-block; padding: 1px 6px; border: 1px solid $borderHex; border-radius: 4px; background-color: $codeBgHex; font-family: monospace; font-size: 12px; font-weight: bold; }
            a { color: $linkHex; }
            </style>
        """.trimIndent()
        val finalHtml = rawHtml.replace("</head>", "$styledCss\n</head>")

        val webView = WebView(activity).apply {
            settings.javaScriptEnabled = false
            loadDataWithBaseURL(null, finalHtml, "text/html", "UTF-8", null)
        }
        AlertDialog.Builder(activity)
            .setTitle(activity.getString(R.string.menu_tools_user_guide))
            .setView(webView)
            .setPositiveButton(activity.getString(R.string.btn_close), null)
            .setNeutralButton(activity.getString(R.string.btn_open_guide_text_tab)) { _, _ -> onOpenGuideTextTab() }
            .showManaged(activity)
    }
}
