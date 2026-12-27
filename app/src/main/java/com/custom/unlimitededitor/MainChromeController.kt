package com.custom.unlimitededitor

import android.app.Dialog
import android.content.res.Configuration
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.ColorDrawable
import android.graphics.drawable.GradientDrawable
import android.os.Build
import android.text.TextUtils
import android.util.TypedValue
import android.view.Gravity
import android.view.KeyEvent
import android.view.View
import android.view.ViewGroup
import android.view.Window
import android.view.WindowInsetsController
import android.view.WindowManager
import android.widget.FrameLayout
import android.widget.HorizontalScrollView
import android.widget.LinearLayout
import android.widget.PopupWindow
import android.widget.ScrollView
import android.widget.TextView
import android.widget.Toast
import androidx.appcompat.widget.PopupMenu
import androidx.core.view.MenuCompat

class MainChromeController(private val activity: MainActivity) {

    private val quickBarButtons = ArrayList<TextView>()
    private var currentQuickBarMode: MainActivity.Companion.QuickBarMode? = null
    private var currentQuickBarLang: SyntaxHighlighter.Lang? = null
    private var phoneQuickBarDivider: View? = null
    private var isPhoneQuickBarCursorPage: Boolean = false
    private var lastTabClickIndex = -1
    private var lastTabClickUptimeMs = 0L
    private var btnPhonePageToggle: TextView? = null
    private var btnUndo: TextView? = null
    private var btnSelectMode: TextView? = null
    private var btnScrapMode: TextView? = null
    private val flatButtons = ArrayList<TextView>()

    private fun softBorderColor(theme: EditorTheme, alpha: Int = 150): Int =
        if (theme == EditorTheme.EINK) theme.chromeBorder
        else EditorTheme.applyMutedAlpha(theme.chromeBorder, alpha)

    fun updateSelectModeButton(active: Boolean) {
        btnSelectMode?.let { selectBtn ->
            selectBtn.text = selectModeButtonLabel(active)
            styleFlatButton(selectBtn, isActive = active, isFocused = selectBtn.isFocused)
        }
    }

    fun updateScrapModeButton(active: Boolean) {
        btnScrapMode?.let { scrapBtn ->
            scrapBtn.text = scrapModeButtonLabel(active)
            styleFlatButton(scrapBtn, isActive = active, isFocused = scrapBtn.isFocused)
        }
    }

    fun initTopHeaderBar() {
        val isNarrow = activity.resources.configuration.screenWidthDp <= 600
        val isDex = isDexOrHardwareKeyboardMode()
        val headerPadH = activity.dpToPx(if (isNarrow) 4 else 8)
        val headerMinH = activity.dpToPx(MainActivity.resolveUnifiedHeaderMinHeightDp(isDex))
        val menuItemMinH = activity.dpToPx(if (isDex) 32 else 40)
        val menuItemPadV = activity.dpToPx(if (isDex) 4 else 8)

        activity.menuBar = LinearLayout(activity).apply {
            orientation = LinearLayout.HORIZONTAL
            setPadding(headerPadH, 0, headerPadH, 0)
            minimumHeight = headerMinH
            gravity = Gravity.CENTER_VERTICAL
            clipToPadding = true
            clipChildren = true
        }
        activity.hamburgerIconView = TextView(activity).apply {
            text = "\u2630"
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 16f)
            typeface = Typeface.DEFAULT
            gravity = Gravity.CENTER
            includeFontPadding = false
            isFocusable = false
            isClickable = false
        }
        activity.hamburgerF10Caption = TextView(activity).apply {
            text = MainActivity.MENU_SHORTCUT_CAPTION_TEXT
            setTextSize(TypedValue.COMPLEX_UNIT_SP, MainActivity.MENU_SHORTCUT_CAPTION_SP)
            typeface = Typeface.MONOSPACE
            gravity = Gravity.CENTER
            includeFontPadding = false
            maxLines = 1
            isSingleLine = true
            background = null
            setPadding(0, 0, 0, 0)
            isFocusable = false
            isClickable = false
            visibility = if (MainActivity.shouldShowMenuShortcutCaption(isDexOrHardwareKeyboardMode())) View.VISIBLE else View.GONE
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.WRAP_CONTENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            )
        }
        activity.btnHamburgerMenu = LinearLayout(activity).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER
            isClickable = true
            isFocusable = true
            isFocusableInTouchMode = false
            setPadding(activity.dpToPx(8), menuItemPadV, activity.dpToPx(8), menuItemPadV)
            minimumHeight = menuItemMinH
            minimumWidth = menuItemMinH
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.WRAP_CONTENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            )
            addView(activity.hamburgerIconView)
            addView(activity.hamburgerF10Caption)
            activity.applyTooltip(this, activity.getString(R.string.tooltip_menu))
            setOnClickListener { showMainUnifiedMenu(it) }
            setOnFocusChangeListener { _, hasFocus ->
                styleHamburgerMenuButton(isFocused = hasFocus)
            }
            setOnKeyListener { v, keyCode, event ->
                if (event.action == KeyEvent.ACTION_DOWN &&
                    (keyCode == KeyEvent.KEYCODE_ENTER ||
                     keyCode == KeyEvent.KEYCODE_NUMPAD_ENTER ||
                     keyCode == KeyEvent.KEYCODE_SPACE ||
                     keyCode == KeyEvent.KEYCODE_DPAD_CENTER)
                ) {
                    v.performClick()
                    true
                } else false
            }
        }
        val initialTabMetrics = MainActivity.computeTabBarLayoutMetrics(
            isDexMode = isDex,
            screenWidthDp = activity.resources.configuration.screenWidthDp,
            screenWidthPx = activity.resources.displayMetrics.widthPixels,
            density = activity.resources.displayMetrics.density
        )
        activity.tabScroll = HorizontalScrollView(activity).apply {
            isHorizontalScrollBarEnabled = false
            isFillViewport = true
            isFocusable = false
            minimumHeight = activity.dpToPx(initialTabMetrics.barMinHeightDp)
            clipToPadding = true
            clipChildren = true
            background = null
        }
        activity.tabBar = LinearLayout(activity).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            minimumHeight = activity.dpToPx(initialTabMetrics.barMinHeightDp)
            setPadding(
                activity.dpToPx(initialTabMetrics.barPaddingHorizontalDp),
                activity.dpToPx(initialTabMetrics.barPaddingVerticalDp),
                activity.dpToPx(initialTabMetrics.barPaddingHorizontalDp),
                activity.dpToPx(initialTabMetrics.barPaddingVerticalDp)
            )
            clipToPadding = true
            clipChildren = true
            background = null
        }
        activity.tabScroll.addView(
            activity.tabBar,
            FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.WRAP_CONTENT,
                FrameLayout.LayoutParams.WRAP_CONTENT,
                Gravity.CENTER_VERTICAL
            )
        )
        activity.menuBar.addView(activity.btnHamburgerMenu)
        activity.menuBar.addView(
            activity.tabScroll,
            LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f).apply {
                marginStart = activity.dpToPx(4)
                gravity = Gravity.CENTER_VERTICAL
            }
        )
    }

    fun initQuickBarSection() {
        activity.quickScroll = HorizontalScrollView(activity).apply {
            isHorizontalScrollBarEnabled = false
            isFillViewport = true
            isFocusable = false
        }
        activity.quickBar = LinearLayout(activity).apply {
            orientation = LinearLayout.HORIZONTAL
            setPadding(activity.dpToPx(8), activity.dpToPx(4), activity.dpToPx(8), activity.dpToPx(4))
            gravity = Gravity.CENTER_VERTICAL
        }
        rebuildQuickBar(activity.resources.configuration, force = true)
        activity.quickScroll.addView(activity.quickBar)
    }

    fun initBottomStatusBar() {
        activity.bottomBar = LinearLayout(activity).apply {
            orientation = LinearLayout.HORIZONTAL
            setPadding(activity.dpToPx(12), activity.dpToPx(8), activity.dpToPx(12), activity.dpToPx(8))
            gravity = Gravity.CENTER_VERTICAL
        }

        activity.statusText = TextView(activity).apply {
            text = activity.getString(R.string.status_line_col, 1, 1, 1, "")
            setTextSize(TypedValue.COMPLEX_UNIT_SP, MainActivity.STATUS_BAR_TEXT_SP)
            typeface = Typeface.DEFAULT
            maxLines = 1
            isSingleLine = true
            ellipsize = TextUtils.TruncateAt.END
            setPadding(activity.dpToPx(8), activity.dpToPx(4), activity.dpToPx(8), activity.dpToPx(4))
            isFocusable = true
            setOnClickListener { activity.showJumpDialog() }
            setOnFocusChangeListener { v, hasFocus ->
                styleStatusText(v as TextView, hasFocus)
            }
            setOnKeyListener { v, keyCode, event ->
                if (event.action == KeyEvent.ACTION_DOWN &&
                    (keyCode == KeyEvent.KEYCODE_ENTER ||
                     keyCode == KeyEvent.KEYCODE_NUMPAD_ENTER ||
                     keyCode == KeyEvent.KEYCODE_SPACE ||
                     keyCode == KeyEvent.KEYCODE_DPAD_CENTER)
                ) {
                    v.performClick()
                    true
                } else false
            }
            layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
        }

        activity.encodingText = makeFlatBtn(EditorSettings.defaultEncoding, 12f, bold = true) {
            activity.toggleEncoding()
        }.also { activity.applyTooltip(it, activity.getString(R.string.menu_tools_encoding)) }

        activity.lineEndingText = makeFlatBtn("LF", 12f, bold = true) {
            activity.showLineEndingDialog()
        }.also { activity.applyTooltip(it, activity.getString(R.string.cmd_line_ending)) }

        activity.syntaxText = makeFlatBtn("PLAIN", 12f, bold = true) {
            activity.showSyntaxLanguageDialog()
        }.also { activity.applyTooltip(it, activity.getString(R.string.cmd_syntax_lang)) }

        activity.themeText = makeFlatBtn(activity.getString(activity.editorView.currentTheme.labelResId), 12f, bold = true) {
            activity.showThemePickerDialog()
        }.also { activity.applyTooltip(it, activity.getString(R.string.menu_tools_theme)) }

        activity.btnKeyboard = makeFlatBtn(activity.getString(R.string.status_keyboard), 12f, bold = true) {
            activity.editorView.requestFocus()
            activity.editorView.showKeyboard()
        }.also { activity.applyTooltip(it, activity.getString(R.string.status_keyboard)) }

        activity.applyTooltip(activity.statusText, activity.getString(R.string.menu_search_goto))

        activity.bottomBar.addView(activity.statusText)
        activity.bottomBar.addView(activity.encodingText)
        activity.bottomBar.addView(activity.lineEndingText)
        activity.bottomBar.addView(activity.syntaxText)
        activity.bottomBar.addView(activity.themeText)
        activity.bottomBar.addView(activity.btnKeyboard)
    }

    fun makeFlatBtn(label: String, sizeSp: Float = 13f, bold: Boolean = false, onClick: (View) -> Unit): TextView {
        return TextView(activity).apply {
            text = label
            setTextSize(TypedValue.COMPLEX_UNIT_SP, sizeSp)
            typeface = if (bold) Typeface.DEFAULT_BOLD else Typeface.DEFAULT
            gravity = Gravity.CENTER
            setPadding(activity.dpToPx(12), activity.dpToPx(8), activity.dpToPx(12), activity.dpToPx(8))
            isFocusable = true
            isFocusableInTouchMode = false
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.WRAP_CONTENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            ).apply { setMargins(activity.dpToPx(2), activity.dpToPx(2), activity.dpToPx(2), activity.dpToPx(2)) }
            setOnClickListener { onClick(it) }
            setOnFocusChangeListener { _, hasFocus ->
                val active = (this == btnSelectMode && activity.isEditorViewInitialized() && activity.editorView.isSelectionMode) ||
                    (this == btnScrapMode && activity.isScrapMode)
                styleFlatButton(this, isActive = active, isFocused = hasFocus)
            }
            setOnKeyListener { v, keyCode, event ->
                if (event.action == KeyEvent.ACTION_DOWN &&
                    (keyCode == KeyEvent.KEYCODE_ENTER ||
                     keyCode == KeyEvent.KEYCODE_NUMPAD_ENTER ||
                     keyCode == KeyEvent.KEYCODE_SPACE ||
                     keyCode == KeyEvent.KEYCODE_DPAD_CENTER)
                ) {
                    v.performClick()
                    true
                } else false
            }
            flatButtons.add(this)
        }
    }

    fun isSamsungDexMode(config: Configuration = activity.resources.configuration): Boolean {
        return try {
            val configClass = config.javaClass
            val enabledField = configClass.getField("semDesktopModeEnabled")
            val enabledConstField = configClass.getField("SEM_DESKTOP_MODE_ENABLED")
            enabledField.getInt(config) == enabledConstField.getInt(null)
        } catch (_: Exception) {
            false
        }
    }

    fun currentDisplayId(): Int? {
        val currentDisplay = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            activity.display
        } else {
            @Suppress("DEPRECATION")
            activity.windowManager.defaultDisplay
        }
        return currentDisplay?.displayId
    }

    fun isDexOrHardwareKeyboardMode(config: Configuration = activity.resources.configuration): Boolean {
        return MainActivity.isDexOrHardwareKeyboardMode(
            isSamsungDex = isSamsungDexMode(config),
            displayId = currentDisplayId(),
            hardKeyboardHidden = config.hardKeyboardHidden,
            smallestScreenWidthDp = config.smallestScreenWidthDp
        )
    }

    fun selectModeButtonLabel(active: Boolean): String {
        return if (currentQuickBarMode == MainActivity.Companion.QuickBarMode.PHONE_TOUCH) {
            activity.getString(if (active) R.string.quick_slim_select_on else R.string.quick_slim_select)
        } else {
            activity.getString(if (active) R.string.quick_select_on else R.string.quick_select)
        }
    }

    fun scrapModeButtonLabel(active: Boolean): String {
        return if (currentQuickBarMode == MainActivity.Companion.QuickBarMode.PHONE_TOUCH) {
            activity.getString(if (active) R.string.quick_slim_scrap_on else R.string.quick_slim_scrap)
        } else {
            activity.getString(if (active) R.string.quick_scrap_on else R.string.quick_scrap)
        }
    }

    fun rebuildQuickBar(config: Configuration = activity.resources.configuration, force: Boolean = false) {
        val targetMode = if (isDexOrHardwareKeyboardMode(config)) {
            MainActivity.Companion.QuickBarMode.DESKTOP_KEYBOARD
        } else {
            MainActivity.Companion.QuickBarMode.PHONE_TOUCH
        }
        if (!force && currentQuickBarMode == targetMode) return
        currentQuickBarMode = targetMode

        if (quickBarButtons.isNotEmpty()) {
            val toRemove = quickBarButtons.toSet()
            flatButtons.removeAll(toRemove)
            quickBarButtons.clear()
        }
        activity.quickBar.removeAllViews()
        btnUndo = null
        btnSelectMode = null
        btnScrapMode = null
        btnPhonePageToggle = null

        val isPhoneTouch = (targetMode == MainActivity.Companion.QuickBarMode.PHONE_TOUCH)
        val density = activity.resources.displayMetrics.density
        fun dp(v: Float): Int = (v * density).toInt().coerceAtLeast(1)
        val btnTextSize = if (isPhoneTouch) MainActivity.PHONE_QUICK_BAR_BUTTON_TEXT_SP else 12.5f
        if (isPhoneTouch) {
            activity.quickBar.setPadding(dp(4f), dp(4f), dp(4f), dp(4f))
        }

        val currentLang = if (activity.isEditorViewInitialized()) {
            activity.editorView.getSyntaxLanguage()
        } else {
            SyntaxHighlighter.Lang.PLAIN
        }
        currentQuickBarLang = currentLang
        phoneQuickBarDivider = null

        val specs = MainActivity.buildQuickBarSpecs(targetMode, isPhoneQuickBarCursorPage, currentLang)
        for (spec in specs) {
            var fullCd: String? = null
            val btn = when (spec.action) {
                MainActivity.Companion.QuickBarAction.TOGGLE_PHONE_PAGE -> {
                    val label = if (isPhoneQuickBarCursorPage) "\u26A1" else "\u2328"
                    fullCd = activity.getString(if (isPhoneQuickBarCursorPage) R.string.quick_cd_page_actions else R.string.quick_cd_page_cursor)
                    makeFlatBtn(label, if (isPhoneTouch) MainActivity.PHONE_QUICK_BAR_TOGGLE_TEXT_SP else 13f, bold = true) {
                        isPhoneQuickBarCursorPage = !isPhoneQuickBarCursorPage
                        activity.quickBar.post {
                            rebuildQuickBar(activity.resources.configuration, force = true)
                            if (activity.isQuickScrollInitialized()) {
                                activity.quickScroll.scrollTo(0, 0)
                            }
                        }
                    }.also { btnPhonePageToggle = it }
                }
                MainActivity.Companion.QuickBarAction.SAVE -> {
                    fullCd = activity.getString(R.string.cmd_save)
                    val label = activity.getString(if (isPhoneTouch) R.string.quick_slim_save else R.string.quick_save)
                    makeFlatBtn(label, btnTextSize) { activity.saveCurrentTab() }
                }
                MainActivity.Companion.QuickBarAction.UNDO -> {
                    fullCd = activity.getString(R.string.quick_undo)
                    val label = activity.getString(if (isPhoneTouch) R.string.quick_slim_undo else R.string.quick_undo)
                    makeFlatBtn(label, btnTextSize) {
                        if (!activity.editorView.undo()) Toast.makeText(activity, activity.getString(R.string.toast_nothing_to_undo), Toast.LENGTH_SHORT).show()
                    }.also { btnUndo = it }
                }
                MainActivity.Companion.QuickBarAction.REDO -> {
                    fullCd = activity.getString(R.string.quick_redo)
                    val label = activity.getString(if (isPhoneTouch) R.string.quick_slim_redo else R.string.quick_redo)
                    makeFlatBtn(label, btnTextSize) {
                        if (!activity.editorView.redo()) Toast.makeText(activity, activity.getString(R.string.toast_nothing_to_redo), Toast.LENGTH_SHORT).show()
                    }
                }
                MainActivity.Companion.QuickBarAction.FIND -> {
                    fullCd = activity.getString(R.string.cmd_find)
                    val label = activity.getString(if (isPhoneTouch) R.string.quick_slim_find else R.string.quick_find)
                    makeFlatBtn(label, btnTextSize) { activity.showFindReplaceDialog() }
                }
                MainActivity.Companion.QuickBarAction.PREVIEW -> {
                    fullCd = activity.getString(R.string.cmd_md_preview)
                    val label = activity.getString(if (isPhoneTouch) R.string.quick_slim_preview else R.string.quick_preview)
                    makeFlatBtn(label, btnTextSize) { activity.showMarkdownPreviewDialog() }
                }
                MainActivity.Companion.QuickBarAction.PUBLISH -> {
                    fullCd = activity.getString(R.string.cmd_publish)
                    val label = activity.getString(if (isPhoneTouch) R.string.quick_slim_publish else R.string.quick_publish)
                    makeFlatBtn(label, btnTextSize) { activity.showPublishDialog() }
                }
                MainActivity.Companion.QuickBarAction.SELECT_MODE -> {
                    fullCd = activity.getString(R.string.quick_select)
                    val selActive = activity.isEditorViewInitialized() && activity.editorView.isSelectionMode
                    makeFlatBtn(selectModeButtonLabel(selActive), btnTextSize) {
                        activity.editorView.toggleSelectionMode()
                    }.also { btnSelectMode = it }
                }
                MainActivity.Companion.QuickBarAction.COPY -> {
                    fullCd = activity.getString(R.string.quick_copy)
                    val label = activity.getString(if (isPhoneTouch) R.string.quick_slim_copy else R.string.quick_copy)
                    makeFlatBtn(label, btnTextSize) {
                        if (activity.editorView.copySelection()) Toast.makeText(activity, activity.getString(R.string.toast_copied), Toast.LENGTH_SHORT).show()
                        else Toast.makeText(activity, activity.getString(R.string.toast_select_range_first), Toast.LENGTH_SHORT).show()
                    }
                }
                MainActivity.Companion.QuickBarAction.PASTE -> {
                    fullCd = activity.getString(R.string.quick_paste)
                    val label = activity.getString(if (isPhoneTouch) R.string.quick_slim_paste else R.string.quick_paste)
                    makeFlatBtn(label, btnTextSize) { activity.editorView.pasteClipboard() }
                }
                MainActivity.Companion.QuickBarAction.BOOKMARK -> {
                    fullCd = activity.getString(R.string.quick_bookmark)
                    makeFlatBtn(activity.getString(R.string.quick_bookmark), btnTextSize) {
                        val added = activity.editorView.toggleBookmarkAt()
                        Toast.makeText(activity, activity.getString(if (added) R.string.toast_bookmark_added else R.string.toast_bookmark_removed), Toast.LENGTH_SHORT).show()
                    }
                }
                MainActivity.Companion.QuickBarAction.SCRAP_MODE -> {
                    fullCd = activity.getString(R.string.quick_scrap)
                    makeFlatBtn(scrapModeButtonLabel(activity.isScrapMode), btnTextSize) {
                        activity.toggleScrapMode()
                    }.also { btnScrapMode = it }
                }
                MainActivity.Companion.QuickBarAction.TAB -> {
                    fullCd = "Tab"
                    makeFlatBtn("Tab", btnTextSize) {
                        activity.editorView.indentCurrentOrSelectedLines()
                    }
                }
                MainActivity.Companion.QuickBarAction.ESC -> {
                    fullCd = "Esc"
                    makeFlatBtn("Esc", btnTextSize) {
                        activity.handleEscapeOrBack()
                        if (activity.isEditorViewInitialized() &&
                            !activity.isSidebarVisible &&
                            activity.activePopupMenu == null &&
                            activity.activePopupWindow?.isShowing != true &&
                            activity.activeDiffDialog?.isShowing != true &&
                            activity.activeDialogs.none { it.isShowing }
                        ) {
                            activity.editorView.clearComposing()
                            activity.editorView.requestFocus()
                            activity.editorView.invalidate()
                            activity.resetSelectModeButtonUi()
                        }
                    }
                }
                MainActivity.Companion.QuickBarAction.HOME -> {
                    fullCd = "Home"
                    makeFlatBtn("Home", btnTextSize) { activity.editorView.moveCursorHomeEnd(false) }
                }
                MainActivity.Companion.QuickBarAction.END -> {
                    fullCd = "End"
                    makeFlatBtn("End", btnTextSize) { activity.editorView.moveCursorHomeEnd(true) }
                }
                MainActivity.Companion.QuickBarAction.ARROW_UP -> {
                    fullCd = "\u2191"
                    makeFlatBtn("\u2191", btnTextSize) { activity.editorView.moveCursorBy(-1, 0) }
                }
                MainActivity.Companion.QuickBarAction.ARROW_DOWN -> {
                    fullCd = "\u2193"
                    makeFlatBtn("\u2193", btnTextSize) { activity.editorView.moveCursorBy(1, 0) }
                }
                MainActivity.Companion.QuickBarAction.ARROW_LEFT -> {
                    fullCd = "\u2190"
                    makeFlatBtn("\u2190", btnTextSize) { activity.editorView.moveCursorBy(0, -1) }
                }
                MainActivity.Companion.QuickBarAction.ARROW_RIGHT -> {
                    fullCd = "\u2192"
                    makeFlatBtn("\u2192", btnTextSize) { activity.editorView.moveCursorBy(0, 1) }
                }
                MainActivity.Companion.QuickBarAction.INSERT_SYMBOL -> {
                    val sym = spec.symbol
                    fullCd = sym
                    makeFlatBtn(sym, btnTextSize) { activity.editorView.insertSymbolFromQuickBar(sym) }
                }
                MainActivity.Companion.QuickBarAction.INSERT_PAIR -> {
                    val label = spec.symbol
                    val pairOpen = spec.pairOpen
                    val pairClose = spec.pairClose
                    fullCd = label
                    makeFlatBtn(label, btnTextSize) {
                        activity.editorView.insertPairSymbol(pairOpen, pairClose)
                    }
                }
                MainActivity.Companion.QuickBarAction.TOGGLE_CHECKBOX -> {
                    val label = spec.symbol.ifEmpty { "[ ]" }
                    fullCd = activity.getString(R.string.menu_tools_toggle_checkbox)
                    makeFlatBtn(label, btnTextSize) {
                        activity.editorView.toggleMarkdownCheckbox()
                    }
                }
                MainActivity.Companion.QuickBarAction.TOGGLE_LINE_COMMENT -> {
                    val token = spec.symbol
                    fullCd = activity.getString(R.string.tooltip_toggle_comment)
                    makeFlatBtn(token, btnTextSize) {
                        activity.editorView.toggleLineComment(token)
                    }
                }
                MainActivity.Companion.QuickBarAction.INSERT_TIMESTAMP -> {
                    val label = activity.getString(R.string.quick_slim_time)
                    fullCd = activity.getString(R.string.tooltip_insert_timestamp)
                    makeFlatBtn(label, btnTextSize) {
                        activity.editorView.insertSymbolFromQuickBar(MainActivity.formatCurrentTimestamp())
                    }
                }
            }
            if (isPhoneTouch) {
                val minH = dp(MainActivity.PHONE_QUICK_BAR_MIN_HEIGHT_DP.toFloat())
                btn.minHeight = minH
                btn.minimumHeight = minH
                if (spec.action == MainActivity.Companion.QuickBarAction.TOGGLE_PHONE_PAGE) {
                    val minW = dp(MainActivity.PHONE_QUICK_BAR_TOGGLE_MIN_WIDTH_DP.toFloat())
                    btn.setTextSize(TypedValue.COMPLEX_UNIT_SP, MainActivity.PHONE_QUICK_BAR_TOGGLE_TEXT_SP)
                    btn.minWidth = minW
                    btn.minimumWidth = minW
                    btn.setPadding(dp(10f), dp(8f), dp(10f), dp(8f))
                    (btn.layoutParams as? LinearLayout.LayoutParams)?.setMargins(dp(2f), dp(2f), dp(4f), dp(2f))
                } else {
                    btn.setTextSize(TypedValue.COMPLEX_UNIT_SP, MainActivity.PHONE_QUICK_BAR_BUTTON_TEXT_SP)
                    btn.setPadding(dp(5f), dp(8f), dp(5f), dp(8f))
                    (btn.layoutParams as? LinearLayout.LayoutParams)?.setMargins(dp(2f), dp(2f), dp(2f), dp(2f))
                }
                btn.maxLines = 1
                btn.isSingleLine = true
                if (!fullCd.isNullOrEmpty()) {
                    btn.contentDescription = fullCd
                }
            }
            val tooltipText = when (spec.action) {
                MainActivity.Companion.QuickBarAction.INSERT_SYMBOL,
                MainActivity.Companion.QuickBarAction.INSERT_PAIR ->
                    activity.getString(R.string.tooltip_insert_symbol, spec.symbol)
                else ->
                    activity.getString(MainActivity.resolveQuickBarTooltipResId(spec.action, isPhoneQuickBarCursorPage))
            }
            activity.applyTooltip(btn, tooltipText)
            quickBarButtons.add(btn)
            activity.quickBar.addView(btn)
            if (isPhoneTouch && isPhoneQuickBarCursorPage && spec.action == MainActivity.Companion.QuickBarAction.ESC) {
                val sep = View(activity).apply {
                    layoutParams = LinearLayout.LayoutParams(activity.dpToPx(1), activity.dpToPx(20)).apply {
                        marginStart = activity.dpToPx(4)
                        marginEnd = activity.dpToPx(4)
                        gravity = Gravity.CENTER_VERTICAL
                    }
                    if (activity.isEditorViewInitialized()) {
                        setBackgroundColor(softBorderColor(activity.editorView.currentTheme, 150))
                    }
                }
                phoneQuickBarDivider = sep
                activity.quickBar.addView(sep)
            }
            if (activity.isEditorViewInitialized()) {
                val active = (btn == btnSelectMode && activity.editorView.isSelectionMode) ||
                    (btn == btnScrapMode && activity.isScrapMode)
                styleFlatButton(btn, isActive = active, isFocused = btn.isFocused)
            }
        }
    }

    fun applyCompactHeaderIfNeeded() {
        reapplyDynamicBarMetrics()
    }

    fun reapplyDynamicBarMetrics(config: Configuration = activity.resources.configuration) {
        val isDex = isDexOrHardwareKeyboardMode(config)
        val widthDp = config.screenWidthDp
        val metrics = MainActivity.computeDynamicBarMetrics(isDex, widthDp)

        if (activity.isMenuBarInitialized()) {
            activity.menuBar.setPadding(activity.dpToPx(metrics.headerPadHDp), 0, activity.dpToPx(metrics.headerPadHDp), 0)
            activity.menuBar.minimumHeight = activity.dpToPx(metrics.headerMinHeightDp)
        }
        if (activity.isHamburgerMenuInitialized()) {
            val menuPadV = activity.dpToPx(metrics.menuButtonPadVDp)
            val menuMinSize = activity.dpToPx(metrics.menuButtonMinSizeDp)
            activity.btnHamburgerMenu.setPadding(activity.dpToPx(8), menuPadV, activity.dpToPx(8), menuPadV)
            activity.btnHamburgerMenu.minimumHeight = menuMinSize
            activity.btnHamburgerMenu.minimumWidth = menuMinSize
        }
        if (activity.isHamburgerIconInitialized()) {
            activity.hamburgerIconView.setTextSize(TypedValue.COMPLEX_UNIT_SP, metrics.hamburgerIconSp)
        }
        if (activity.isHamburgerF10CaptionInitialized()) {
            val hamburgerF10Caption = activity.hamburgerF10Caption
            hamburgerF10Caption.setTextSize(TypedValue.COMPLEX_UNIT_SP, metrics.f10CaptionSp)
            hamburgerF10Caption.includeFontPadding = false
            hamburgerF10Caption.maxLines = 1
            hamburgerF10Caption.isSingleLine = true
            hamburgerF10Caption.setPadding(0, 0, 0, 0)
            hamburgerF10Caption.visibility = if (metrics.showF10Caption) View.VISIBLE else View.GONE
        }

        val tabMetrics = MainActivity.computeTabBarLayoutMetrics(
            isDexMode = isDex,
            screenWidthDp = widthDp,
            screenWidthPx = activity.resources.displayMetrics.widthPixels,
            density = activity.resources.displayMetrics.density
        )
        if (activity.isTabScrollInitialized()) {
            activity.tabScroll.minimumHeight = activity.dpToPx(tabMetrics.barMinHeightDp)
            (activity.tabScroll.layoutParams as? LinearLayout.LayoutParams)?.let { lp ->
                lp.marginStart = activity.dpToPx(4)
                activity.tabScroll.layoutParams = lp
            }
        }
        if (activity.isTabBarInitialized()) {
            activity.tabBar.minimumHeight = activity.dpToPx(tabMetrics.barMinHeightDp)
            activity.tabBar.setPadding(
                activity.dpToPx(tabMetrics.barPaddingHorizontalDp),
                activity.dpToPx(tabMetrics.barPaddingVerticalDp),
                activity.dpToPx(tabMetrics.barPaddingHorizontalDp),
                activity.dpToPx(tabMetrics.barPaddingVerticalDp)
            )
        }
        if (activity.isQuickBarInitialized()) {
            val qPadH = activity.dpToPx(metrics.quickBarPadHDp)
            activity.quickBar.setPadding(qPadH, activity.dpToPx(4), qPadH, activity.dpToPx(4))
        }
        if (activity.isBottomBarInitialized()) {
            activity.bottomBar.setPadding(
                activity.dpToPx(metrics.bottomBarPadHDp),
                activity.dpToPx(metrics.bottomBarPadVDp),
                activity.dpToPx(metrics.bottomBarPadHDp),
                activity.dpToPx(metrics.bottomBarPadVDp)
            )
        }
        if (activity.isStatusTextInitialized()) {
            val statusText = activity.statusText
            statusText.setTextSize(TypedValue.COMPLEX_UNIT_SP, metrics.statusTextSp)
            statusText.setPadding(activity.dpToPx(8), activity.dpToPx(4), activity.dpToPx(8), activity.dpToPx(4))
            statusText.maxLines = 1
            statusText.isSingleLine = true
        }
        updateStatusBarCompactness(config)
        if (activity.isMenuBarInitialized()) activity.menuBar.requestLayout()
        if (activity.isBottomBarInitialized()) activity.bottomBar.requestLayout()
    }

    fun showMainUnifiedMenu(anchor: View) {
        val popup = PopupMenu(activity, anchor)
        MenuCompat.setGroupDividerEnabled(popup.menu, true)

        val fileSub = popup.menu.addSubMenu(1, 100, 0, activity.getString(R.string.menu_file))
        MenuCompat.setGroupDividerEnabled(fileSub, true)
        fileSub.add(1, 101, 0, activity.getString(R.string.menu_file_new))
        fileSub.add(1, 113, 1, activity.getString(R.string.menu_file_new_from_template))
        fileSub.add(1, 102, 2, activity.getString(R.string.menu_file_open))
        fileSub.add(1, 103, 3, activity.getString(R.string.menu_file_recent))
        fileSub.add(1, 104, 4, activity.getString(R.string.menu_file_reload))
        fileSub.add(1, 112, 5, activity.getString(R.string.tooltip_sidebar))
        fileSub.add(2, 105, 6, activity.getString(R.string.menu_file_save))
        fileSub.add(2, 106, 7, activity.getString(R.string.menu_file_save_as))
        fileSub.add(3, 107, 8, activity.getString(R.string.menu_file_remote_open))
        fileSub.add(3, 108, 9, activity.getString(R.string.menu_file_remote_save))
        fileSub.add(4, 109, 10, activity.getString(R.string.menu_file_publish))
        fileSub.add(5, 110, 11, activity.getString(R.string.menu_file_close_tab))

        val editSub = popup.menu.addSubMenu(1, 200, 1, activity.getString(R.string.menu_edit))
        editSub.add(0, 201, 0, activity.getString(R.string.menu_edit_undo))
        editSub.add(0, 202, 1, activity.getString(R.string.menu_edit_redo))
        editSub.add(0, 203, 2, activity.getString(R.string.menu_edit_select_mode))
        editSub.add(0, 204, 3, activity.getString(R.string.menu_edit_select_all))
        editSub.add(0, 205, 4, activity.getString(R.string.menu_edit_copy))
        editSub.add(0, 206, 5, activity.getString(R.string.menu_edit_cut))
        editSub.add(0, 207, 6, activity.getString(R.string.menu_edit_paste))
        editSub.add(0, 208, 7, activity.getString(R.string.menu_edit_insert_image))
        editSub.add(0, 209, 8, activity.getString(R.string.menu_edit_line_tools))

        val navSub = popup.menu.addSubMenu(1, 300, 2, activity.getString(R.string.menu_navigate))
        MenuCompat.setGroupDividerEnabled(navSub, true)
        navSub.add(1, 301, 0, activity.getString(R.string.menu_search_find_replace))
        navSub.add(1, 302, 1, activity.getString(R.string.menu_search_line_filter))
        navSub.add(1, 303, 2, activity.getString(R.string.menu_search_goto))
        navSub.add(2, 304, 3, activity.getString(R.string.menu_bookmark_toggle))
        navSub.add(2, 305, 4, activity.getString(R.string.menu_bookmark_next))
        navSub.add(2, 306, 5, activity.getString(R.string.menu_bookmark_prev))
        navSub.add(2, 307, 6, activity.getString(R.string.menu_bookmark_list))

        popup.menu.add(1, 400, 3, activity.getString(R.string.menu_tools))
        popup.menu.add(2, 111, 4, activity.getString(R.string.menu_file_exit))

        popup.setOnMenuItemClickListener { item ->
            when (item.itemId) {
                101 -> activity.createNewBlankTab()
                113 -> activity.showTemplatePickerDialog()
                102 -> activity.launchOpenFilePickerForEdit()
                103 -> activity.showRecentFilesDialog()
                104 -> activity.reloadCurrentTabFromDisk()
                112 -> activity.toggleSidebar()
                105 -> activity.saveCurrentTab()
                106 -> activity.launchSaveAsPicker(activity.tabs.getOrNull(activity.currentTabIndex)?.title ?: activity.getString(R.string.tab_untitled))
                107 -> activity.showRemoteStoragePickerDialog(isSaveMode = false)
                108 -> activity.showRemoteStoragePickerDialog(isSaveMode = true)
                109 -> activity.showPublishDialog()
                110 -> activity.requestCloseTab(activity.currentTabIndex)

                201 -> activity.editorView.undo()
                202 -> activity.editorView.redo()
                203 -> activity.editorView.toggleSelectionMode()
                204 -> activity.editorView.selectAll()
                205 -> activity.editorView.copySelection()
                206 -> activity.editorView.cutSelection()
                207 -> activity.editorView.pasteClipboard()
                208 -> activity.launchImagePicker()
                209 -> activity.showLineToolsDialog()

                301 -> activity.showFindReplaceDialog()
                302 -> activity.showLineFilterDialog()
                303 -> activity.showJumpDialog()
                304 -> {
                    val added = activity.editorView.toggleBookmarkAt()
                    Toast.makeText(activity, activity.getString(if (added) R.string.toast_bookmark_added else R.string.toast_bookmark_removed), Toast.LENGTH_SHORT).show()
                }
                305 -> activity.jumpToNextBookmark(forward = true)
                306 -> activity.jumpToNextBookmark(forward = false)
                307 -> activity.showBookmarkListDialog()

                400 -> anchor.post {
                    if (!activity.isFinishing && !activity.isDestroyed) {
                        showToolsMenu(anchor)
                    }
                }
                111 -> activity.requestExitApp()
            }
            true
        }
        activity.showManagedPopup(popup)
    }

    fun showToolsMenu(anchor: View) {
        val mode = if (isDexOrHardwareKeyboardMode()) {
            MainActivity.Companion.QuickBarMode.DESKTOP_KEYBOARD
        } else {
            MainActivity.Companion.QuickBarMode.PHONE_TOUCH
        }
        when (MainActivity.resolveToolsMenuPresentation(mode)) {
            MainActivity.Companion.ToolsMenuPresentation.PHONE_BOTTOM_SHEET -> showToolsBottomSheet()
            MainActivity.Companion.ToolsMenuPresentation.DESKTOP_COMPACT_DROPDOWN -> showToolsDesktopDropdown(anchor)
        }
    }

    private fun executeToolsMenuItem(itemId: MainActivity.Companion.ToolsMenuItemId) {
        when (itemId) {
            MainActivity.Companion.ToolsMenuItemId.COMMAND_PALETTE -> activity.showCommandPalette()
            MainActivity.Companion.ToolsMenuItemId.COMPARE -> activity.showComparePickerDialog()
            MainActivity.Companion.ToolsMenuItemId.STATS -> activity.showStatsDialog()
            MainActivity.Companion.ToolsMenuItemId.ENCODING -> activity.toggleEncoding()
            MainActivity.Companion.ToolsMenuItemId.LINE_ENDING -> activity.showLineEndingDialog()
            MainActivity.Companion.ToolsMenuItemId.SYNTAX_LANG -> activity.showSyntaxLanguageDialog()
            MainActivity.Companion.ToolsMenuItemId.LINE_NUMBERS -> {
                val on = activity.editorView.toggleLineNumbers()
                Toast.makeText(
                    activity,
                    activity.getString(if (on) R.string.toast_line_numbers_on else R.string.toast_line_numbers_off),
                    Toast.LENGTH_SHORT
                ).show()
            }
            MainActivity.Companion.ToolsMenuItemId.FONT_SIZE_INLINE -> Unit
            MainActivity.Companion.ToolsMenuItemId.EXTERNAL_ACCOUNTS -> activity.showPublishAccountsDialog()
            MainActivity.Companion.ToolsMenuItemId.SETTINGS -> activity.showSettingsDialog()
            MainActivity.Companion.ToolsMenuItemId.SHORTCUTS -> activity.showShortcutHelpDialog()
            MainActivity.Companion.ToolsMenuItemId.USER_GUIDE -> activity.showHtmlUserGuideDialog()
            MainActivity.Companion.ToolsMenuItemId.ABOUT -> activity.showAboutDialog()
        }
    }

    private fun toolsFullLabelResId(itemId: MainActivity.Companion.ToolsMenuItemId): Int = when (itemId) {
        MainActivity.Companion.ToolsMenuItemId.COMMAND_PALETTE -> R.string.menu_tools_command_palette
        MainActivity.Companion.ToolsMenuItemId.COMPARE -> R.string.menu_tools_compare
        MainActivity.Companion.ToolsMenuItemId.STATS -> R.string.menu_tools_stats
        MainActivity.Companion.ToolsMenuItemId.ENCODING -> R.string.menu_tools_encoding
        MainActivity.Companion.ToolsMenuItemId.LINE_ENDING -> R.string.cmd_line_ending
        MainActivity.Companion.ToolsMenuItemId.SYNTAX_LANG -> R.string.cmd_syntax_lang
        MainActivity.Companion.ToolsMenuItemId.LINE_NUMBERS -> R.string.menu_tools_line_numbers
        MainActivity.Companion.ToolsMenuItemId.FONT_SIZE_INLINE -> R.string.tools_font_size_label
        MainActivity.Companion.ToolsMenuItemId.EXTERNAL_ACCOUNTS -> R.string.settings_publish_accounts_btn
        MainActivity.Companion.ToolsMenuItemId.SETTINGS -> R.string.menu_tools_settings
        MainActivity.Companion.ToolsMenuItemId.SHORTCUTS -> R.string.menu_tools_shortcuts
        MainActivity.Companion.ToolsMenuItemId.USER_GUIDE -> R.string.menu_tools_user_guide
        MainActivity.Companion.ToolsMenuItemId.ABOUT -> R.string.menu_tools_about
    }

    private fun makeInlineFontControl(
        theme: EditorTheme,
        compact: Boolean
    ): LinearLayout {
        val controlH = activity.dpToPx(if (compact) 28 else 40)
        val btnW = activity.dpToPx(if (compact) 32 else 40)
        val radiusPx = activity.dpToPx(8).toFloat()

        val valueTv = TextView(activity).apply {
            text = "${EditorSettings.fontSizeSp.toInt()}sp"
            setTextSize(TypedValue.COMPLEX_UNIT_SP, if (compact) 11.5f else 12f)
            typeface = Typeface.DEFAULT_BOLD
            setTextColor(theme.text)
            gravity = Gravity.CENTER
            maxLines = 1
            isSingleLine = true
            setPadding(activity.dpToPx(8), 0, activity.dpToPx(8), 0)
        }

        fun makeStepper(label: String, tooltipRes: Int, delta: Float): TextView {
            return TextView(activity).apply {
                text = label
                setTextSize(TypedValue.COMPLEX_UNIT_SP, if (compact) 14f else 16f)
                typeface = Typeface.DEFAULT_BOLD
                setTextColor(theme.text)
                gravity = Gravity.CENTER
                includeFontPadding = false
                isClickable = true
                isFocusable = true
                isFocusableInTouchMode = false
                minimumWidth = btnW
                minimumHeight = controlH
                layoutParams = LinearLayout.LayoutParams(btnW, controlH)
                fun applyStyle(focused: Boolean) {
                    background = GradientDrawable().apply {
                        cornerRadius = radiusPx
                        setColor(if (focused) theme.selectionBg else theme.chromeBg)
                        setStroke(activity.dpToPx(if (focused) 2 else 1), if (focused) theme.accent else softBorderColor(theme, 150))
                    }
                }
                applyStyle(false)
                setOnFocusChangeListener { _, hasFocus -> applyStyle(hasFocus) }
                setOnClickListener {
                    activity.editorView.changeFontSize(delta)
                    valueTv.text = "${EditorSettings.fontSizeSp.toInt()}sp"
                }
                setOnKeyListener { v, keyCode, event ->
                    if (event.action == KeyEvent.ACTION_DOWN &&
                        (keyCode == KeyEvent.KEYCODE_ENTER ||
                         keyCode == KeyEvent.KEYCODE_NUMPAD_ENTER ||
                         keyCode == KeyEvent.KEYCODE_SPACE ||
                         keyCode == KeyEvent.KEYCODE_DPAD_CENTER)
                    ) {
                        v.performClick()
                        true
                    } else false
                }
                activity.applyTooltip(this, activity.getString(tooltipRes))
            }
        }

        return LinearLayout(activity).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            addView(makeStepper("\u2212", R.string.menu_tools_font_decrease, -2f))
            addView(valueTv)
            addView(makeStepper("+", R.string.menu_tools_font_increase, 2f))
        }
    }

    private fun showToolsBottomSheet() {
        val theme = activity.editorView.currentTheme
        val dialog = Dialog(activity)
        dialog.requestWindowFeature(Window.FEATURE_NO_TITLE)
        dialog.setCancelable(true)

        val topRadius = activity.dpToPx(16).toFloat()
        val sheetRoot = LinearLayout(activity).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(activity.dpToPx(16), activity.dpToPx(8), activity.dpToPx(16), activity.dpToPx(16))
            background = GradientDrawable().apply {
                setColor(theme.bg)
                setStroke(activity.dpToPx(1), softBorderColor(theme, 150))
                cornerRadii = floatArrayOf(topRadius, topRadius, topRadius, topRadius, 0f, 0f, 0f, 0f)
            }
        }

        val handle = View(activity).apply {
            layoutParams = LinearLayout.LayoutParams(activity.dpToPx(36), activity.dpToPx(4)).apply {
                gravity = Gravity.CENTER_HORIZONTAL
                bottomMargin = activity.dpToPx(12)
            }
            background = GradientDrawable().apply {
                cornerRadius = activity.dpToPx(4).toFloat()
                setColor(softBorderColor(theme, 160))
            }
        }
        sheetRoot.addView(handle)

        val headerRow = LinearLayout(activity).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            ).apply { bottomMargin = activity.dpToPx(12) }
        }
        val titleTv = TextView(activity).apply {
            text = activity.getString(R.string.menu_tools)
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 16f)
            typeface = Typeface.DEFAULT_BOLD
            setTextColor(theme.text)
            layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
        }
        val fontLabelTv = TextView(activity).apply {
            text = activity.getString(R.string.tools_font_size_label)
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 12f)
            setTextColor(theme.mutedText)
            setPadding(0, 0, activity.dpToPx(8), 0)
        }
        headerRow.addView(titleTv)
        headerRow.addView(fontLabelTv)
        headerRow.addView(makeInlineFontControl(theme, compact = false))
        sheetRoot.addView(headerRow)

        val tileRadius = activity.dpToPx(10).toFloat()
        fun makeGridTile(
            icon: String,
            labelRes: Int,
            itemId: MainActivity.Companion.ToolsMenuItemId
        ): LinearLayout {
            return LinearLayout(activity).apply {
                orientation = LinearLayout.VERTICAL
                gravity = Gravity.CENTER
                minimumHeight = activity.dpToPx(56)
                setPadding(activity.dpToPx(4), activity.dpToPx(8), activity.dpToPx(4), activity.dpToPx(8))
                isClickable = true
                isFocusable = true
                isFocusableInTouchMode = false
                background = GradientDrawable().apply {
                    cornerRadius = tileRadius
                    setColor(theme.chromeBg)
                    setStroke(activity.dpToPx(1), softBorderColor(theme, 140))
                }
                layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f).apply {
                    marginStart = activity.dpToPx(4)
                    marginEnd = activity.dpToPx(4)
                }
                addView(TextView(activity).apply {
                    text = icon
                    setTextSize(TypedValue.COMPLEX_UNIT_SP, 17f)
                    typeface = Typeface.DEFAULT_BOLD
                    setTextColor(theme.accent)
                    gravity = Gravity.CENTER
                    includeFontPadding = false
                })
                addView(TextView(activity).apply {
                    text = activity.getString(labelRes)
                    setTextSize(TypedValue.COMPLEX_UNIT_SP, 11f)
                    setTextColor(theme.text)
                    gravity = Gravity.CENTER
                    maxLines = 1
                    isSingleLine = true
                    ellipsize = TextUtils.TruncateAt.END
                    setPadding(0, activity.dpToPx(4), 0, 0)
                })
                val fullDesc = activity.getString(toolsFullLabelResId(itemId))
                contentDescription = fullDesc
                activity.applyTooltip(this, fullDesc)
                setOnClickListener {
                    dialog.dismiss()
                    executeToolsMenuItem(itemId)
                }
            }
        }

        val coreRow1 = LinearLayout(activity).apply {
            orientation = LinearLayout.HORIZONTAL
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            ).apply { bottomMargin = activity.dpToPx(8) }
        }
        coreRow1.addView(makeGridTile("\u2318", R.string.tools_grid_palette, MainActivity.Companion.ToolsMenuItemId.COMMAND_PALETTE))
        coreRow1.addView(makeGridTile("\u21C4", R.string.tools_grid_compare, MainActivity.Companion.ToolsMenuItemId.COMPARE))
        coreRow1.addView(makeGridTile("\u03A3", R.string.tools_grid_stats, MainActivity.Companion.ToolsMenuItemId.STATS))
        coreRow1.addView(makeGridTile("A", R.string.tools_grid_encoding, MainActivity.Companion.ToolsMenuItemId.ENCODING))
        sheetRoot.addView(coreRow1)

        val coreRow2 = LinearLayout(activity).apply {
            orientation = LinearLayout.HORIZONTAL
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            )
        }
        coreRow2.addView(makeGridTile("\u21B5", R.string.tools_grid_line_ending, MainActivity.Companion.ToolsMenuItemId.LINE_ENDING))
        coreRow2.addView(makeGridTile("</>", R.string.tools_grid_syntax, MainActivity.Companion.ToolsMenuItemId.SYNTAX_LANG))
        coreRow2.addView(makeGridTile("#", R.string.tools_grid_line_numbers, MainActivity.Companion.ToolsMenuItemId.LINE_NUMBERS))
        coreRow2.addView(View(activity).apply {
            layoutParams = LinearLayout.LayoutParams(0, 1, 1f).apply {
                marginStart = activity.dpToPx(4)
                marginEnd = activity.dpToPx(4)
            }
        })
        sheetRoot.addView(coreRow2)

        sheetRoot.addView(View(activity).apply {
            setBackgroundColor(softBorderColor(theme, 135))
            layoutParams = LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, activity.dpToPx(1)).apply {
                topMargin = activity.dpToPx(12)
                bottomMargin = activity.dpToPx(12)
            }
        })

        fun makeBottomPill(
            labelRes: Int,
            itemId: MainActivity.Companion.ToolsMenuItemId,
            minHeightDp: Int,
            highlight: Boolean = false
        ): TextView {
            return TextView(activity).apply {
                text = activity.getString(labelRes)
                setTextSize(TypedValue.COMPLEX_UNIT_SP, if (minHeightDp >= 44) 12.5f else 12f)
                typeface = if (highlight) Typeface.DEFAULT_BOLD else Typeface.DEFAULT
                setTextColor(if (highlight) theme.accent else theme.text)
                gravity = Gravity.CENTER
                maxLines = 1
                isSingleLine = true
                ellipsize = TextUtils.TruncateAt.END
                minimumHeight = activity.dpToPx(minHeightDp)
                setPadding(activity.dpToPx(8), activity.dpToPx(8), activity.dpToPx(8), activity.dpToPx(8))
                isClickable = true
                isFocusable = true
                isFocusableInTouchMode = false
                background = GradientDrawable().apply {
                    cornerRadius = activity.dpToPx(8).toFloat()
                    setColor(theme.chromeBg)
                    setStroke(activity.dpToPx(1), softBorderColor(theme, 140))
                }
                layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f).apply {
                    marginStart = activity.dpToPx(4)
                    marginEnd = activity.dpToPx(4)
                }
                val fullDesc = activity.getString(toolsFullLabelResId(itemId))
                contentDescription = fullDesc
                activity.applyTooltip(this, fullDesc)
                setOnClickListener {
                    dialog.dismiss()
                    executeToolsMenuItem(itemId)
                }
            }
        }

        val settingsRow = LinearLayout(activity).apply {
            orientation = LinearLayout.HORIZONTAL
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            ).apply { bottomMargin = activity.dpToPx(8) }
        }
        settingsRow.addView(makeBottomPill(R.string.tools_grid_accounts, MainActivity.Companion.ToolsMenuItemId.EXTERNAL_ACCOUNTS, 44))
        settingsRow.addView(makeBottomPill(R.string.cmd_settings, MainActivity.Companion.ToolsMenuItemId.SETTINGS, 44, highlight = true))
        sheetRoot.addView(settingsRow)

        val infoRow = LinearLayout(activity).apply {
            orientation = LinearLayout.HORIZONTAL
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            )
        }
        infoRow.addView(makeBottomPill(R.string.tools_grid_shortcuts, MainActivity.Companion.ToolsMenuItemId.SHORTCUTS, 40))
        infoRow.addView(makeBottomPill(R.string.tools_grid_guide, MainActivity.Companion.ToolsMenuItemId.USER_GUIDE, 40))
        infoRow.addView(makeBottomPill(R.string.tools_grid_about, MainActivity.Companion.ToolsMenuItemId.ABOUT, 40))
        sheetRoot.addView(infoRow)

        dialog.setContentView(sheetRoot)
        dialog.window?.apply {
            setBackgroundDrawable(ColorDrawable(Color.TRANSPARENT))
            setGravity(Gravity.BOTTOM)
            addFlags(WindowManager.LayoutParams.FLAG_DIM_BEHIND)
            setDimAmount(0.4f)
            setLayout(WindowManager.LayoutParams.MATCH_PARENT, WindowManager.LayoutParams.WRAP_CONTENT)
        }
        activity.registerAndShowManagedDialog(dialog)
    }

    private fun showToolsDesktopDropdown(anchor: View) {
        val theme = activity.editorView.currentTheme
        val specs = MainActivity.buildToolsMenuSpecs()
        val panel = LinearLayout(activity).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(activity.dpToPx(4), activity.dpToPx(4), activity.dpToPx(4), activity.dpToPx(4))
            background = GradientDrawable().apply {
                cornerRadius = activity.dpToPx(10).toFloat()
                setColor(theme.bg)
                setStroke(activity.dpToPx(1), softBorderColor(theme, 180))
            }
        }

        val maxHeightPx = (activity.resources.displayMetrics.heightPixels * 0.85f).toInt()
        val scroll = object : ScrollView(activity) {
            override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
                val capped = View.MeasureSpec.makeMeasureSpec(maxHeightPx, View.MeasureSpec.AT_MOST)
                super.onMeasure(widthMeasureSpec, capped)
            }
        }.apply {
            isVerticalScrollBarEnabled = false
            addView(panel)
        }

        val popupWidth = activity.dpToPx(296)
        val popup = PopupWindow(scroll, popupWidth, ViewGroup.LayoutParams.WRAP_CONTENT, true).apply {
            isOutsideTouchable = true
            setBackgroundDrawable(ColorDrawable(Color.TRANSPARENT))
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.LOLLIPOP) {
                elevation = activity.dpToPx(8).toFloat()
            }
        }

        fun makeCompactRow(itemId: MainActivity.Companion.ToolsMenuItemId): TextView {
            return TextView(activity).apply {
                text = activity.getString(toolsFullLabelResId(itemId))
                setTextSize(TypedValue.COMPLEX_UNIT_SP, 13f)
                setTextColor(theme.text)
                maxLines = 1
                isSingleLine = true
                ellipsize = TextUtils.TruncateAt.END
                gravity = Gravity.CENTER_VERTICAL
                minimumHeight = activity.dpToPx(30)
                setPadding(activity.dpToPx(12), activity.dpToPx(5), activity.dpToPx(12), activity.dpToPx(5))
                isClickable = true
                isFocusable = true
                isFocusableInTouchMode = false
                fun applyStyle(focused: Boolean) {
                    background = GradientDrawable().apply {
                        cornerRadius = activity.dpToPx(6).toFloat()
                        if (focused) {
                            setColor(theme.selectionBg)
                            setStroke(activity.dpToPx(1), theme.accent)
                        } else {
                            setColor(Color.TRANSPARENT)
                        }
                    }
                }
                applyStyle(false)
                setOnFocusChangeListener { _, hasFocus -> applyStyle(hasFocus) }
                setOnClickListener {
                    popup.dismiss()
                    executeToolsMenuItem(itemId)
                }
                setOnKeyListener { v, keyCode, event ->
                    if (event.action == KeyEvent.ACTION_DOWN) {
                        when (keyCode) {
                            KeyEvent.KEYCODE_ESCAPE -> {
                                popup.dismiss()
                                true
                            }
                            KeyEvent.KEYCODE_ENTER,
                            KeyEvent.KEYCODE_NUMPAD_ENTER,
                            KeyEvent.KEYCODE_SPACE,
                            KeyEvent.KEYCODE_DPAD_CENTER -> {
                                v.performClick()
                                true
                            }
                            else -> false
                        }
                    } else false
                }
            }
        }

        var dividerInserted = false
        for (spec in specs) {
            if (spec.group == MainActivity.Companion.ToolsMenuGroup.BOTTOM && !dividerInserted) {
                dividerInserted = true
                panel.addView(View(activity).apply {
                    setBackgroundColor(softBorderColor(theme, 140))
                    layoutParams = LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, activity.dpToPx(1)).apply {
                        topMargin = activity.dpToPx(4)
                        bottomMargin = activity.dpToPx(4)
                    }
                })
            }
            if (spec.id == MainActivity.Companion.ToolsMenuItemId.FONT_SIZE_INLINE) {
                val fontRow = LinearLayout(activity).apply {
                    orientation = LinearLayout.HORIZONTAL
                    gravity = Gravity.CENTER_VERTICAL
                    minimumHeight = activity.dpToPx(32)
                    setPadding(activity.dpToPx(12), activity.dpToPx(4), activity.dpToPx(8), activity.dpToPx(4))
                }
                val labelTv = TextView(activity).apply {
                    text = activity.getString(R.string.tools_font_size_label)
                    setTextSize(TypedValue.COMPLEX_UNIT_SP, 13f)
                    setTextColor(theme.text)
                    maxLines = 1
                    isSingleLine = true
                    ellipsize = TextUtils.TruncateAt.END
                    layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
                }
                fontRow.addView(labelTv)
                fontRow.addView(makeInlineFontControl(theme, compact = true))
                panel.addView(fontRow)
            } else {
                panel.addView(makeCompactRow(spec.id))
            }
        }

        activity.showManagedPopupWindow(popup, anchor)
        panel.post {
            panel.getChildAt(0)?.requestFocus()
        }
    }

    fun rebuildTabBar() {
        activity.tabBar.removeAllViews()
        val theme = activity.editorView.currentTheme
        val metrics = MainActivity.computeTabBarLayoutMetrics(
            isDexMode = isDexOrHardwareKeyboardMode(),
            screenWidthDp = activity.resources.configuration.screenWidthDp,
            screenWidthPx = activity.resources.displayMetrics.widthPixels,
            density = activity.resources.displayMetrics.density
        )
        val barMinH = activity.dpToPx(metrics.barMinHeightDp)
        val rowMinH = activity.dpToPx(metrics.rowMinHeightDp)
        val closeBtnPx = activity.dpToPx(metrics.closeButtonSizeDp)
        val maxTitlePx = metrics.maxTitleWidthPx
        val pillRadiusPx = activity.dpToPx(12).toFloat()

        if (activity.isTabScrollInitialized()) {
            activity.tabScroll.minimumHeight = barMinH
            activity.tabScroll.clipToPadding = true
            activity.tabScroll.clipChildren = true
        }
        activity.tabBar.minimumHeight = barMinH
        activity.tabBar.clipToPadding = true
        activity.tabBar.clipChildren = true
        activity.tabBar.setPadding(
            activity.dpToPx(metrics.barPaddingHorizontalDp),
            activity.dpToPx(metrics.barPaddingVerticalDp),
            activity.dpToPx(metrics.barPaddingHorizontalDp),
            activity.dpToPx(metrics.barPaddingVerticalDp)
        )

        fun applyTabChipBackground(chipView: View, isSelected: Boolean, isFocused: Boolean) {
            chipView.background = GradientDrawable().apply {
                cornerRadius = pillRadiusPx
                when {
                    isFocused -> {
                        setColor(theme.selectionBg)
                        setStroke(activity.dpToPx(2), theme.accent)
                    }
                    isSelected -> {
                        setColor(theme.bg)
                        setStroke(activity.dpToPx(1), softBorderColor(theme, 160))
                    }
                    else -> setColor(Color.TRANSPARENT)
                }
            }
        }

        for (i in activity.tabs.indices) {
            val tab = activity.tabs[i]
            val isSelected = (i == activity.currentTabIndex)
            val isMod = tab.isModified

            val chip = LinearLayout(activity).apply {
                orientation = LinearLayout.VERTICAL
                clipToPadding = true
                clipChildren = true
                isFocusable = true
                isFocusableInTouchMode = false
                contentDescription = MainActivity.formatHeaderTabTitle(tab)
                layoutParams = LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.WRAP_CONTENT,
                    LinearLayout.LayoutParams.WRAP_CONTENT
                ).apply {
                    marginEnd = activity.dpToPx(6)
                    gravity = Gravity.CENTER_VERTICAL
                }
                setOnClickListener {
                    val now = android.os.SystemClock.uptimeMillis()
                    val action = MainActivity.resolveTabTapAction(
                        isDesktopMode = isDexOrHardwareKeyboardMode(),
                        tappedIndex = i,
                        currentTabIndex = activity.currentTabIndex,
                        lastTappedIndex = lastTabClickIndex,
                        elapsedMs = now - lastTabClickUptimeMs
                    )
                    when (action) {
                        MainActivity.Companion.TabTapAction.RENAME_TAB -> {
                            lastTabClickIndex = -1
                            lastTabClickUptimeMs = 0L
                            activity.showRenameTabDialog(i)
                        }
                        MainActivity.Companion.TabTapAction.SWITCH_TAB -> {
                            lastTabClickIndex = i
                            lastTabClickUptimeMs = now
                            activity.switchToTab(i)
                        }
                        MainActivity.Companion.TabTapAction.NO_OP -> {
                            lastTabClickIndex = i
                            lastTabClickUptimeMs = now
                        }
                    }
                }
                setOnKeyListener { v, keyCode, event ->
                    if (event.action == KeyEvent.ACTION_DOWN &&
                        (keyCode == KeyEvent.KEYCODE_ENTER ||
                         keyCode == KeyEvent.KEYCODE_NUMPAD_ENTER ||
                         keyCode == KeyEvent.KEYCODE_SPACE ||
                         keyCode == KeyEvent.KEYCODE_DPAD_CENTER)
                    ) {
                        v.performClick()
                        true
                    } else false
                }
            }

            val row = LinearLayout(activity).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
                clipToPadding = true
                clipChildren = true
                minimumHeight = rowMinH
                setPadding(activity.dpToPx(12), activity.dpToPx(4), activity.dpToPx(6), activity.dpToPx(4))
                layoutParams = LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.WRAP_CONTENT,
                    LinearLayout.LayoutParams.WRAP_CONTENT
                )
            }

            val displayPrefix = (if (isMod) "\u25CF " else "") + MainActivity.resolveTabSourceBadgePrefix(tab)
            val prefixTv = if (displayPrefix.isNotEmpty()) {
                TextView(activity).apply {
                    text = displayPrefix
                    setTextSize(TypedValue.COMPLEX_UNIT_SP, 12f)
                    typeface = if (isSelected || isMod) Typeface.DEFAULT_BOLD else Typeface.DEFAULT
                    gravity = Gravity.CENTER_VERTICAL
                    includeFontPadding = false
                    maxLines = 1
                    isSingleLine = true
                    layoutParams = LinearLayout.LayoutParams(
                        LinearLayout.LayoutParams.WRAP_CONTENT,
                        LinearLayout.LayoutParams.WRAP_CONTENT
                    )
                }.also { row.addView(it) }
            } else null

            val titleTv = TextView(activity).apply {
                text = tab.title
                setTextSize(TypedValue.COMPLEX_UNIT_SP, 12f)
                typeface = if (isSelected || isMod) Typeface.DEFAULT_BOLD else Typeface.DEFAULT
                gravity = Gravity.CENTER_VERTICAL
                includeFontPadding = false
                maxLines = 1
                isSingleLine = true
                ellipsize = TextUtils.TruncateAt.MIDDLE
                maxWidth = maxTitlePx
                layoutParams = LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.WRAP_CONTENT,
                    LinearLayout.LayoutParams.WRAP_CONTENT,
                    1f
                )
            }

            val closeBtn = TextView(activity).apply {
                text = "\u00D7"
                setTextSize(TypedValue.COMPLEX_UNIT_SP, 15f)
                typeface = Typeface.DEFAULT
                gravity = Gravity.CENTER
                includeFontPadding = false
                minimumWidth = closeBtnPx
                minWidth = closeBtnPx
                minimumHeight = closeBtnPx
                minHeight = closeBtnPx
                setPadding(0, 0, 0, 0)
                isClickable = true
                isFocusable = false
                layoutParams = LinearLayout.LayoutParams(closeBtnPx, closeBtnPx).apply {
                    marginStart = activity.dpToPx(4)
                    gravity = Gravity.CENTER_VERTICAL
                }
                activity.applyTooltip(this, activity.getString(R.string.menu_file_close_tab))
                setOnClickListener { activity.requestCloseTab(i) }
            }

            fun applyTabChipStyle(isFocused: Boolean) {
                applyTabChipBackground(chip, isSelected, isFocused)
                val colors = MainActivity.resolveHeaderTabChipTextColors(theme, isSelected, isFocused, isMod)
                prefixTv?.setTextColor(colors.prefixColor)
                titleTv.setTextColor(colors.titleColor)
                closeBtn.setTextColor(colors.closeColor)
            }
            applyTabChipStyle(isFocused = false)
            chip.setOnFocusChangeListener { _, hasFocus ->
                applyTabChipStyle(hasFocus)
            }

            row.addView(titleTv)
            row.addView(closeBtn)
            chip.addView(row)
            activity.tabBar.addView(chip)
        }

        val addTabBtn = TextView(activity).apply {
            text = activity.getString(R.string.tab_new_btn)
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 12f)
            typeface = Typeface.DEFAULT_BOLD
            gravity = Gravity.CENTER
            includeFontPadding = false
            minimumHeight = rowMinH
            minHeight = rowMinH
            minimumWidth = rowMinH
            minWidth = rowMinH
            setTextColor(theme.accent)
            setPadding(activity.dpToPx(8), activity.dpToPx(4), activity.dpToPx(8), activity.dpToPx(4))
            isFocusable = true
            isFocusableInTouchMode = false
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.WRAP_CONTENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            ).apply {
                marginStart = activity.dpToPx(4)
                gravity = Gravity.CENTER_VERTICAL
            }
            background = GradientDrawable().apply {
                cornerRadius = pillRadiusPx
                setColor(Color.TRANSPARENT)
            }
            activity.applyTooltip(this, activity.getString(R.string.menu_file_new))
            setOnFocusChangeListener { v, hasFocus ->
                (v as TextView).setTextColor(if (hasFocus) theme.text else theme.accent)
                v.background = GradientDrawable().apply {
                    cornerRadius = pillRadiusPx
                    if (hasFocus) {
                        setColor(theme.selectionBg)
                        setStroke(activity.dpToPx(2), theme.accent)
                    } else {
                        setColor(Color.TRANSPARENT)
                    }
                }
            }
            setOnKeyListener { v, keyCode, event ->
                if (event.action == KeyEvent.ACTION_DOWN &&
                    (keyCode == KeyEvent.KEYCODE_ENTER ||
                     keyCode == KeyEvent.KEYCODE_NUMPAD_ENTER ||
                     keyCode == KeyEvent.KEYCODE_SPACE ||
                     keyCode == KeyEvent.KEYCODE_DPAD_CENTER)
                ) {
                    v.performClick()
                    true
                } else false
            }
            setOnClickListener { activity.createNewBlankTab() }
        }
        activity.tabBar.addView(addTabBtn)
    }

    fun currentFocusRegion(): FocusRegion {
        val focused = activity.currentFocus ?: return FocusRegion.OTHER
        return MainActivity.resolveFocusRegion(
            isEditor = focused == activity.editorView,
            isInTabBar = isDescendantOf(focused, activity.tabBar),
            isInMenuBar = isDescendantOf(focused, activity.menuBar),
            isInQuickBar = isDescendantOf(focused, activity.quickBar),
            isInBottomBar = isDescendantOf(focused, activity.bottomBar)
        )
    }

    fun isDescendantOf(view: View, ancestor: View): Boolean {
        var cur: View? = view
        while (cur != null) {
            if (cur == ancestor) return true
            cur = cur.parent as? View
        }
        return false
    }

    fun firstFocusableChild(container: LinearLayout): View? {
        for (i in 0 until container.childCount) {
            val child = container.getChildAt(i)
            if (child.visibility == View.VISIBLE && child.isFocusable && child.isEnabled) return child
        }
        return null
    }

    fun moveFocusToRegion(region: FocusRegion) {
        val target: View? = when (region) {
            FocusRegion.MENU -> if (activity.isHamburgerMenuInitialized()) activity.btnHamburgerMenu else firstFocusableChild(activity.menuBar)
            FocusRegion.TAB -> {
                val activeChip = if (activity.currentTabIndex in 0 until activity.tabBar.childCount) {
                    activity.tabBar.getChildAt(activity.currentTabIndex)?.takeIf { it.visibility == View.VISIBLE && it.isFocusable && it.isEnabled }
                } else null
                activeChip ?: firstFocusableChild(activity.tabBar)
            }
            FocusRegion.QUICK -> if (EditorSettings.showQuickBar && activity.quickScroll.visibility == View.VISIBLE) {
                firstFocusableChild(activity.quickBar)
            } else null
            else -> null
        }
        if (target == null) {
            focusEditorCleanly()
            return
        }
        val focused = if (target.isInTouchMode) target.requestFocusFromTouch() else target.requestFocus()
        if (!focused) focusEditorCleanly()
    }

    fun focusEditorCleanly() {
        if (!activity.isEditorViewInitialized()) return
        val bg = LargeTextEditorView.resolveEditorBackgroundColor(activity.editorView.currentTheme, isFocused = true)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            activity.editorView.defaultFocusHighlightEnabled = false
            activity.editorContainer.defaultFocusHighlightEnabled = false
            activity.mainContentRow.defaultFocusHighlightEnabled = false
        }
        activity.editorView.foreground = null
        activity.editorContainer.foreground = null
        activity.mainContentRow.foreground = null
        activity.editorView.setBackgroundColor(bg)
        activity.editorContainer.setBackgroundColor(bg)
        activity.editorView.requestFocus()
        activity.editorView.invalidate()
    }

    fun styleStatusText(tv: TextView, isFocused: Boolean) {
        val theme = activity.editorView.currentTheme
        tv.background = if (isFocused) {
            GradientDrawable().apply {
                cornerRadius = activity.dpToPx(10).toFloat()
                setColor(theme.selectionBg)
                setStroke(activity.dpToPx(2), theme.accent)
            }
        } else null
        tv.setTextColor(theme.text)
    }

    fun styleHamburgerMenuButton(isFocused: Boolean) {
        if (!activity.isEditorViewInitialized() || !activity.isHamburgerMenuInitialized()) return
        val theme = activity.editorView.currentTheme
        activity.btnHamburgerMenu.background = GradientDrawable().apply {
            cornerRadius = activity.dpToPx(10).toFloat()
            if (isFocused) {
                setColor(theme.selectionBg)
                setStroke(activity.dpToPx(2), theme.accent)
            } else {
                setColor(Color.TRANSPARENT)
            }
        }
        if (activity.isHamburgerIconInitialized()) {
            activity.hamburgerIconView.setTextColor(if (isFocused) theme.text else theme.topBarText)
        }
        if (activity.isHamburgerF10CaptionInitialized()) {
            activity.hamburgerF10Caption.setTextColor(MainActivity.resolveMenuShortcutCaptionColor(theme, isFocused))
            activity.hamburgerF10Caption.background = null
        }
    }

    fun styleFlatButton(btn: TextView, isActive: Boolean = false, isFocused: Boolean = false) {
        if (!activity.isEditorViewInitialized()) return
        val theme = activity.editorView.currentTheme
        val isPageToggle = (btn == btnPhonePageToggle)
        btn.background = GradientDrawable().apply {
            cornerRadius = activity.dpToPx(10).toFloat()
            when {
                isActive -> {
                    setColor(theme.accent)
                    if (isFocused) setStroke(activity.dpToPx(2), theme.text)
                }
                isFocused -> {
                    setColor(theme.selectionBg)
                    setStroke(activity.dpToPx(2), theme.accent)
                }
                isPageToggle -> {
                    setColor(theme.selectionBg)
                    val toggleStroke = if (theme == EditorTheme.EINK) theme.accent
                        else EditorTheme.applyMutedAlpha(theme.accent, 190)
                    setStroke(activity.dpToPx(1), toggleStroke)
                }
                else -> {
                    setColor(theme.bg)
                    setStroke(activity.dpToPx(1), softBorderColor(theme, 150))
                }
            }
        }
        btn.setTextColor(
            when {
                isActive -> theme.textOnAccent
                isFocused -> theme.text
                isPageToggle -> theme.text
                activity.isEncodingTextInitialized() && btn == activity.encodingText -> theme.infoText
                else -> theme.text
            }
        )
    }

    fun syncChromeColors() {
        val theme = activity.editorView.currentTheme
        val isConsole = (theme == EditorTheme.CONSOLE_CHROME)
        val topBarColor = theme.topBarBg
        val subBarColor = if (isConsole) Color.parseColor("#9FBEE7") else theme.chromeBg
        activity.menuBar.setBackgroundColor(topBarColor)
        if (activity.isTabScrollInitialized()) {
            activity.tabScroll.setBackgroundColor(Color.TRANSPARENT)
        }
        activity.tabBar.setBackgroundColor(Color.TRANSPARENT)
        activity.quickScroll.setBackgroundColor(subBarColor)
        activity.quickBar.setBackgroundColor(subBarColor)
        activity.bottomBar.setBackgroundColor(theme.chromeBg)
        val dividerColor = softBorderColor(theme, 135)
        activity.menuDivider.setBackgroundColor(dividerColor)
        activity.quickDivider.setBackgroundColor(dividerColor)
        activity.bottomDivider.setBackgroundColor(dividerColor)
        styleStatusText(activity.statusText, activity.statusText.isFocused)

        styleHamburgerMenuButton(isFocused = activity.isHamburgerMenuInitialized() && activity.btnHamburgerMenu.isFocused)
        flatButtons.forEach { btn ->
            val active = (btn == btnSelectMode && activity.editorView.isSelectionMode) ||
                (btn == btnScrapMode && activity.isScrapMode)
            styleFlatButton(btn, isActive = active, isFocused = btn.isFocused)
        }
        phoneQuickBarDivider?.setBackgroundColor(softBorderColor(theme, 150))
        rebuildTabBar()
        activity.applyEmptyStateTheme(activity.editorView.currentTheme)
        activity.fileExplorerSidebar.applyTheme(activity.editorView.currentTheme)
        updateInteractiveStatusBar()
        if (activity.activeDiffDialog?.isShowing == true) {
            DiffEngine.onDiffDialogThemeChanged(theme)
        }

        val editorBg = LargeTextEditorView.resolveEditorBackgroundColor(theme, activity.editorView.isFocused)
        activity.editorContainer.setBackgroundColor(editorBg)
        activity.editorContainer.foreground = null
        activity.mainContentRow.foreground = null
        activity.editorView.setBackgroundColor(editorBg)
        activity.editorView.foreground = null

        activity.window.statusBarColor = topBarColor
        activity.window.navigationBarColor = theme.chromeBg
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            val mask = WindowInsetsController.APPEARANCE_LIGHT_STATUS_BARS or WindowInsetsController.APPEARANCE_LIGHT_NAVIGATION_BARS
            activity.window.insetsController?.setSystemBarsAppearance(if (theme.isLightStatusBar) mask else 0, mask)
        } else {
            @Suppress("DEPRECATION")
            activity.window.decorView.systemUiVisibility = if (theme.isLightStatusBar) View.SYSTEM_UI_FLAG_LIGHT_STATUS_BAR else 0
        }
    }

    fun updateInteractiveStatusBar() {
        val tab = activity.tabs.getOrNull(activity.currentTabIndex)
        activity.lineEndingText.text = tab?.lineEnding ?: "LF"
        val lang = activity.editorView.getSyntaxLanguage()
        activity.syntaxText.text = lang.name.replace("_", "/")
        activity.themeText.text = activity.getString(activity.editorView.currentTheme.labelResId)
        if (currentQuickBarMode == MainActivity.Companion.QuickBarMode.PHONE_TOUCH &&
            isPhoneQuickBarCursorPage &&
            currentQuickBarLang != lang &&
            activity.isQuickBarInitialized()
        ) {
            rebuildQuickBar(activity.resources.configuration, force = true)
        } else {
            currentQuickBarLang = lang
        }
        updateStatusBarCompactness()
        syncQuickBarVisibility()
    }

    fun syncQuickBarVisibility(config: Configuration = activity.resources.configuration) {
        if (!activity.isQuickScrollInitialized() || !activity.isQuickBarInitialized()) return
        val isLandscape = config.orientation == Configuration.ORIENTATION_LANDSCAPE
        val availHeightDp = if (activity.lastAvailableHeightDp > 0) {
            activity.lastAvailableHeightDp
        } else {
            config.screenHeightDp
        }
        val targetVis = MainActivity.resolveQuickBarVisibility(
            showQuickBarSetting = EditorSettings.showQuickBar,
            isImeVisible = activity.isSoftKeyboardVisible,
            isLandscape = isLandscape,
            availableHeightDp = availHeightDp
        )
        if (activity.quickScroll.visibility != targetVis || activity.quickDivider.visibility != targetVis) {
            activity.quickDivider.visibility = targetVis
            activity.quickScroll.visibility = targetVis
            if (activity.isEditorViewInitialized()) {
                activity.editorView.requestLayout()
                activity.editorView.invalidate()
            }
        }
    }

    fun updateStatusBarCompactness(config: Configuration = activity.resources.configuration) {
        if (!activity.areStatusBarChipsInitialized()) {
            return
        }
        val widthDp = config.screenWidthDp
        val metrics = MainActivity.computeDynamicBarMetrics(isDexOrHardwareKeyboardMode(config), widthDp)
        activity.lineEndingText.visibility = if (MainActivity.shouldShowStatusLineEndingChip(widthDp)) View.VISIBLE else View.GONE
        activity.syntaxText.visibility = if (MainActivity.shouldShowStatusSyntaxChip(widthDp)) View.VISIBLE else View.GONE
        val padH = activity.dpToPx(metrics.statusChipPadHDp)
        val padV = activity.dpToPx(metrics.statusChipPadVDp)
        val marginPx = activity.dpToPx(2)
        listOf(activity.encodingText, activity.lineEndingText, activity.syntaxText, activity.themeText, activity.btnKeyboard).forEach { chip ->
            chip.setPadding(padH, padV, padH, padV)
            chip.setTextSize(TypedValue.COMPLEX_UNIT_SP, metrics.statusChipSp)
            chip.maxLines = 1
            chip.isSingleLine = true
            (chip.layoutParams as? LinearLayout.LayoutParams)?.let { lp ->
                lp.setMargins(marginPx, marginPx, marginPx, marginPx)
                chip.layoutParams = lp
            }
        }
    }
}
