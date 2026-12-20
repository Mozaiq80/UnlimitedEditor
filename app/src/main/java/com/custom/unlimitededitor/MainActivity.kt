package com.custom.unlimitededitor

import android.app.AlertDialog
import android.app.Presentation
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.DialogInterface
import android.content.Intent
import android.content.res.Configuration
import android.hardware.display.DisplayManager
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.SystemClock
import android.provider.DocumentsContract
import android.provider.OpenableColumns
import android.text.InputType
import android.util.TypedValue
import android.view.Display
import android.view.Gravity
import android.view.KeyEvent
import android.view.View
import android.view.ViewGroup
import android.view.ViewTreeObserver
import android.view.WindowInsetsController
import android.view.inputmethod.EditorInfo
import android.widget.AdapterView
import android.widget.ArrayAdapter
import android.widget.Button
import android.widget.CheckBox
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.HorizontalScrollView
import android.widget.LinearLayout
import android.widget.ProgressBar
import android.widget.RadioButton
import android.widget.RadioGroup
import android.widget.ScrollView
import android.widget.SeekBar
import android.widget.Spinner
import android.widget.Switch
import android.widget.TextView
import android.widget.Toast
import androidx.activity.OnBackPressedCallback
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AppCompatActivity
import androidx.appcompat.app.AppCompatDelegate
import androidx.appcompat.widget.PopupMenu
import androidx.biometric.BiometricManager
import androidx.biometric.BiometricPrompt
import androidx.core.content.ContextCompat
import androidx.core.os.LocaleListCompat
import androidx.core.view.MenuCompat
import androidx.lifecycle.lifecycleScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.io.BufferedWriter
import java.io.ByteArrayInputStream
import java.io.File
import java.io.OutputStreamWriter
import java.nio.charset.Charset
import java.util.Locale
import java.util.concurrent.Executors
import kotlin.math.min

class MainActivity : AppCompatActivity() {

    override fun attachBaseContext(newBase: Context) {
        val lang = EditorSettings.getSavedLanguage(newBase)
        if (lang != "system") {
            val locale = Locale.forLanguageTag(lang)
            Locale.setDefault(locale)
            val config = Configuration(newBase.resources.configuration)
            config.setLocale(locale)
            config.setLayoutDirection(locale)
            super.attachBaseContext(newBase.createConfigurationContext(config))
        } else {
            super.attachBaseContext(newBase)
        }
    }

    private lateinit var editorView: LargeTextEditorView
    private lateinit var menuBar: LinearLayout
    private lateinit var tabBar: LinearLayout
    private lateinit var quickScroll: HorizontalScrollView
    private lateinit var quickBar: LinearLayout
    private lateinit var bottomBar: LinearLayout
    private lateinit var menuDivider: View
    private lateinit var tabDivider: View
    private lateinit var quickDivider: View
    private lateinit var bottomDivider: View

    private lateinit var statusText: TextView
    private lateinit var encodingText: TextView
    private lateinit var lineEndingText: TextView
    private lateinit var syntaxText: TextView
    private lateinit var themeText: TextView

    private lateinit var editorContainer: FrameLayout
    private lateinit var emptyStateView: ScrollView
    private val emptyStateButtons = ArrayList<TextView>()
    private lateinit var mainContentRow: LinearLayout
    private lateinit var drawerOverlay: FrameLayout
    private lateinit var sidebarScrim: View
    private lateinit var fileExplorerSidebar: FileExplorerSidebar
    private var isSidebarVisible = false
    private var activeDiffDialog: android.app.Dialog? = null
    private var activePopupMenu: PopupMenu? = null
    private val activeDialogs = ArrayDeque<android.app.Dialog>()
    private var isEscapeKeyDown = false
    private var lastEscapeEventUptimeMs = 0L
    private val fileIoExecutor = Executors.newSingleThreadExecutor()

    private val openTreeLauncher = registerForActivityResult(
        androidx.activity.result.contract.ActivityResultContracts.OpenDocumentTree()
    ) { uri ->
        if (uri != null) {
            try {
                contentResolver.takePersistableUriPermission(
                    uri,
                    Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_WRITE_URI_PERMISSION
                )
            } catch (_: Exception) {}
            getSharedPreferences("unlimited_editor_prefs", Context.MODE_PRIVATE)
                .edit().putString("last_saf_tree_uri", uri.toString()).apply()
            fileExplorerSidebar.setSafRoot(uri)
            if (!isSidebarVisible) toggleSidebar()
        }
    }
    private lateinit var btnFileMenu: TextView
    private var btnUndo: TextView? = null
    private var btnScrapMode: TextView? = null
    private var isScrapMode = false
    private var lastCapturedClipText: String? = null
    private var btnSelectMode: TextView? = null
    private val quickBarButtons = ArrayList<TextView>()
    private var currentQuickBarMode: QuickBarMode? = null
    private var isPhoneQuickBarCursorPage: Boolean = false
    private var btnPhonePageToggle: TextView? = null
    private var lastConfigDensityDpi: Int = -1
    private var lastConfigFontScale: Float = -1f
    private var lastConfigDisplayId: Int? = null
    private var lastConfigDexMode: Boolean = false

    private val flatButtons = ArrayList<TextView>()
    private val menuBarButtons = HashSet<TextView>()
    private val tabs: ArrayList<TabSession> get() = EditorSessionStore.tabs
    private var currentTabIndex: Int
        get() = EditorSessionStore.currentTabIndex
        set(value) { EditorSessionStore.currentTabIndex = value }

    private var pendingCompareMode = false

    private var lastSearchQuery = ""
    private var lastReplaceQuery = ""
    private var lastSearchRegex = false
    private var lastSearchCaseSensitive = false
    private var lastFilterPattern = ""
    private var lastFilterRegex = false
    private var lastFilterCaseSensitive = false
    private var lastFilterInvert = false
    private var lastPublishTargetIdx = 0
    private var activeNotionClipboardSync: (() -> Unit)? = null

    private lateinit var lockOverlay: LinearLayout
    private var isAppLocked = false
    private var isPromptShowing = false
    private var pendingPickerLaunch = false

    private val screenOffReceiver = object : android.content.BroadcastReceiver() {
        override fun onReceive(context: Context?, intent: Intent?) {
            if (intent?.action == Intent.ACTION_SCREEN_OFF && pendingPickerLaunch) {
                pendingPickerLaunch = false
                if (EditorSettings.appLockEnabled) {
                    lockApp(triggerPrompt = false)
                }
            }
        }
    }

    private fun <I> launchPicker(launcher: androidx.activity.result.ActivityResultLauncher<I>, input: I) {
        pendingPickerLaunch = true
        launcher.launch(input)
    }

    private fun handlePickerResult() {
        pendingPickerLaunch = false
    }

    private val openFileLauncher = registerForActivityResult(ActivityResultContracts.OpenDocument()) { uri: Uri? ->
        handlePickerResult()
        uri?.let {
            try {
                contentResolver.takePersistableUriPermission(
                    it,
                    Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_WRITE_URI_PERMISSION
                )
            } catch (_: Exception) { }

            if (pendingCompareMode) {
                pendingCompareMode = false
                compareWithExternalUri(it)
            } else {
                openUriInNewTab(it)
            }
        } ?: run { pendingCompareMode = false }
    }

    private val saveFileLauncher = registerForActivityResult(ActivityResultContracts.StartActivityForResult()) { result ->
        handlePickerResult()
        if (result.resultCode == RESULT_OK) {
            result.data?.data?.let { saveCurrentTabToUri(it) }
        }
    }

    private fun launchSaveAsPicker(suggestedName: String) {
        val fileName = if (suggestedName.contains('.')) suggestedName else "$suggestedName.txt"
        val lower = fileName.lowercase()
        val mimeType = if (lower.endsWith(".md") || lower.endsWith(".markdown")) "text/markdown" else "*/*"
        val intent = Intent(Intent.ACTION_CREATE_DOCUMENT).apply {
            addCategory(Intent.CATEGORY_OPENABLE)
            type = mimeType
            putExtra(Intent.EXTRA_TITLE, fileName)
        }
        launchPicker(saveFileLauncher, intent)
    }

    private val imagePickerLauncher = registerForActivityResult(ActivityResultContracts.OpenDocument()) { uri: Uri? ->
        handlePickerResult()
        uri?.let {
            try {
                contentResolver.takePersistableUriPermission(it, Intent.FLAG_GRANT_READ_URI_PERMISSION)
            } catch (_: Exception) { }
            val name = resolveFileName(it).substringBeforeLast('.')
            val mdTag = "![$name]($it)"
            editorView.insertOrReplaceText(mdTag, isComposing = false)
            Toast.makeText(this, getString(R.string.toast_image_inserted), Toast.LENGTH_SHORT).show()
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        EditorSettings.load(this)
        lastConfigDensityDpi = resources.configuration.densityDpi
        lastConfigFontScale = resources.configuration.fontScale
        lastConfigDisplayId = currentDisplayId()
        lastConfigDexMode = isSamsungDexMode(resources.configuration)

        onBackPressedDispatcher.addCallback(this, object : OnBackPressedCallback(true) {
            override fun handleOnBackPressed() {
                handleEscapeOrBack()
            }
        })

        val root = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }

        fun makeDivider(): View = View(this).apply {
            layoutParams = LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, dpToPx(1))
        }

        val menuScroll = HorizontalScrollView(this).apply {
            isHorizontalScrollBarEnabled = false
            isFocusable = false
        }
        menuBar = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            setPadding(dpToPx(8), dpToPx(4), dpToPx(8), dpToPx(4))
            gravity = Gravity.CENTER_VERTICAL
        }

        val menuItemMinH = dpToPx(if (isDexOrHardwareKeyboardMode()) 32 else 40)
        val menuItemPadV = dpToPx(if (isDexOrHardwareKeyboardMode()) 4 else 8)
        val btnSidebarToggle = makeFlatBtn("📁", 14f, bold = false) { toggleSidebar() }
        btnFileMenu = makeFlatBtn("${getString(R.string.menu_file)} \u25BE", 14f, bold = false) { showFileDropdown(it) }
        val btnEditMenu = makeFlatBtn("${getString(R.string.menu_edit)} \u25BE", 14f, bold = false) { showEditDropdown(it) }
        val btnNavigateMenu = makeFlatBtn("${getString(R.string.menu_navigate)} \u25BE", 14f, bold = false) { showNavigateDropdown(it) }
        val btnToolsMenu = makeFlatBtn("${getString(R.string.menu_tools)} \u25BE", 14f, bold = false) { showToolsDropdown(it) }
        val btnSettingsDirect = makeFlatBtn(getString(R.string.menu_settings), 14f, bold = false) { showSettingsDialog() }

        listOf(btnSidebarToggle, btnFileMenu, btnEditMenu, btnNavigateMenu, btnToolsMenu, btnSettingsDirect).forEach {
            it.setPadding(dpToPx(12), menuItemPadV, dpToPx(12), menuItemPadV)
            it.minimumHeight = menuItemMinH
            it.minHeight = menuItemMinH
            (it.layoutParams as? LinearLayout.LayoutParams)?.setMargins(dpToPx(2), 0, dpToPx(2), 0)
            menuBarButtons.add(it)
            menuBar.addView(it)
        }
        menuScroll.addView(menuBar)
        menuDivider = makeDivider()

        val tabScroll = HorizontalScrollView(this).apply {
            isHorizontalScrollBarEnabled = false
            isFocusable = false
        }
        tabBar = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            setPadding(dpToPx(8), dpToPx(4), dpToPx(8), dpToPx(4))
            gravity = Gravity.CENTER_VERTICAL
        }
        tabScroll.addView(tabBar)
        tabDivider = makeDivider()

        editorView = LargeTextEditorView(this).apply {
            onStatusChanged = { line, total, col, hasSel ->
                val selTag = if (hasSel) getString(R.string.status_sel_tag) else ""
                if (::statusText.isInitialized) {
                    statusText.text = getString(R.string.status_line_col, line, total, col, selTag)
                }
                btnSelectMode?.let { selectBtn ->
                    selectBtn.text = selectModeButtonLabel(isSelectionMode)
                    styleFlatButton(selectBtn, isActive = isSelectionMode, isFocused = selectBtn.isFocused)
                }
            }
            onModifiedChanged = {
                rebuildTabBar()
        applyEmptyStateTheme(editorView.currentTheme)
        fileExplorerSidebar.applyTheme(editorView.currentTheme)
        updateInteractiveStatusBar()
            }
        }

        quickDivider = makeDivider()
        quickScroll = HorizontalScrollView(this).apply {
            isHorizontalScrollBarEnabled = false
            isFocusable = false
        }
        quickBar = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            setPadding(dpToPx(8), dpToPx(4), dpToPx(8), dpToPx(4))
            gravity = Gravity.CENTER_VERTICAL
        }
        rebuildQuickBar(resources.configuration, force = true)
        quickScroll.addView(quickBar)

        bottomDivider = makeDivider()
        bottomBar = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            setPadding(dpToPx(12), dpToPx(8), dpToPx(12), dpToPx(8))
            gravity = Gravity.CENTER_VERTICAL
        }

        statusText = TextView(this).apply {
            text = getString(R.string.status_line_col, 1, 1, 1, "")
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 11f)
            typeface = Typeface.DEFAULT
            setPadding(dpToPx(8), dpToPx(4), dpToPx(8), dpToPx(4))
            isFocusable = true
            setOnClickListener { showJumpDialog() }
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

        encodingText = makeFlatBtn(EditorSettings.defaultEncoding, 12f, bold = true) {
            toggleEncoding()
        }

        lineEndingText = makeFlatBtn("LF", 12f, bold = true) {
            showLineEndingDialog()
        }

        syntaxText = makeFlatBtn("PLAIN", 12f, bold = true) {
            showSyntaxLanguageDialog()
        }

        themeText = makeFlatBtn(getString(editorView.currentTheme.labelResId), 12f, bold = true) {
            showThemePickerDialog()
        }

        val btnKeyboard = makeFlatBtn(getString(R.string.status_keyboard), 12f, bold = true) {
            editorView.requestFocus()
            editorView.showKeyboard()
        }

        bottomBar.addView(statusText)
        bottomBar.addView(encodingText)
        bottomBar.addView(lineEndingText)
        bottomBar.addView(syntaxText)
        bottomBar.addView(themeText)
        bottomBar.addView(btnKeyboard)

        emptyStateView = buildEmptyStateView()
        editorContainer = FrameLayout(this).apply {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                defaultFocusHighlightEnabled = false
            }
            foreground = null
            addView(editorView, FrameLayout.LayoutParams(FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.MATCH_PARENT))
            addView(emptyStateView, FrameLayout.LayoutParams(FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.MATCH_PARENT))
        }

        fileExplorerSidebar = FileExplorerSidebar(
            context = this,
            scope = lifecycleScope,
            onPickSafFolder = { openTreeLauncher.launch(null) },
            onOpenSafFile = { uri, _ -> openUriInNewTab(uri) },
            onOpenWebDavConfig = { showWebDavConfigDialog { fileExplorerSidebar.refresh() } },
            onOpenWebDavFile = { url, name -> openWebDavFileInNewTab(url, name) },
            onOpenPublishAccounts = { showPublishAccountsDialog { fileExplorerSidebar.refresh() } },
            onOpenGitHubFile = { item -> downloadAndOpenGitHubFile(item) },
            onOpenNotionPage = { page -> downloadAndOpenNotionPage(page) },
            onRenameSafFile = { uri, name -> showRenameSafFileDialog(uri, name) },
            onDeleteSafFile = { uri, name -> confirmDeleteSafFile(uri, name) },
            onRenameWebDavFile = { url, name -> showRenameWebDavFileDialog(url, name) },
            onDeleteWebDavFile = { url, name -> confirmDeleteWebDavFile(url, name) },
            onRenameGitHubFile = { item -> showRenameGitHubFileDialog(item) },
            onDeleteGitHubFile = { item -> confirmDeleteGitHubFile(item) },
            onRenameNotionPage = { page -> showRenameNotionPageDialog(page) },
            onDeleteNotionPage = { page -> confirmDeleteNotionPage(page) },
            onSaveCurrentTabToSelectedStorage = { targetMode -> requestSaveCurrentTabToStorage(targetMode) },
            onCloseSidebar = { if (isSidebarVisible) toggleSidebar() }
        ).apply {
            visibility = View.GONE
        }

        val lastTreeUriStr = getSharedPreferences("unlimited_editor_prefs", Context.MODE_PRIVATE)
            .getString("last_saf_tree_uri", null)
        if (!lastTreeUriStr.isNullOrEmpty()) {
            try {
                fileExplorerSidebar.setSafRoot(Uri.parse(lastTreeUriStr))
            } catch (_: Exception) {}
        }

        sidebarScrim = View(this).apply {
            setBackgroundColor(Color.parseColor("#66000000"))
            visibility = View.GONE
            setOnClickListener { if (isSidebarVisible) toggleSidebar() }
        }

        drawerOverlay = FrameLayout(this).apply {
            visibility = View.GONE
        }

        mainContentRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                defaultFocusHighlightEnabled = false
            }
            foreground = null
            addView(editorContainer, LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.MATCH_PARENT, 1f))
        }

        val centerFrame = FrameLayout(this).apply {
            addView(mainContentRow, FrameLayout.LayoutParams(FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.MATCH_PARENT))
            addView(drawerOverlay, FrameLayout.LayoutParams(FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.MATCH_PARENT))
        }

        root.addView(menuScroll, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT))
        root.addView(menuDivider)
        root.addView(tabScroll, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT))
        root.addView(tabDivider)
        root.addView(centerFrame, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, 0, 1f))
        root.addView(quickDivider)
        root.addView(quickScroll, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT))
        root.addView(bottomDivider)
        root.addView(bottomBar, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT))

        lockOverlay = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER
            setBackgroundColor(Color.parseColor("#F2121826"))
            setPadding(48, 48, 48, 48)
            isClickable = true
            isFocusable = true
            visibility = View.GONE

            addView(TextView(this@MainActivity).apply {
                text = getString(R.string.app_lock_title)
                textSize = 22f
                typeface = Typeface.DEFAULT_BOLD
                setTextColor(Color.WHITE)
                gravity = Gravity.CENTER
            })
            addView(TextView(this@MainActivity).apply {
                text = getString(R.string.app_lock_subtitle)
                textSize = 14f
                setTextColor(Color.parseColor("#CBD5E1"))
                gravity = Gravity.CENTER
                setPadding(0, 16, 0, 40)
            })
            addView(Button(this@MainActivity).apply {
                text = getString(R.string.app_lock_unlock_btn)
                setOnClickListener { showBiometricPrompt() }
            })
        }

        val rootContainer = FrameLayout(this).apply {
            addView(root, FrameLayout.LayoutParams(FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.MATCH_PARENT))
            addView(lockOverlay, FrameLayout.LayoutParams(FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.MATCH_PARENT))
        }

        setContentView(rootContainer)

        registerReceiver(screenOffReceiver, android.content.IntentFilter(Intent.ACTION_SCREEN_OFF))

        if (EditorSettings.appLockEnabled) {
            lockApp(triggerPrompt = true)
        }

        applyRuntimePreferences()

        if (tabs.isNotEmpty()) {
            switchToTab(currentTabIndex.coerceIn(0, tabs.lastIndex))
        } else if (!restoreSavedTabs()) {
            val defaultCs = try { Charset.forName(EditorSettings.defaultEncoding) } catch (_: Exception) { Charsets.UTF_8 }
            val appPrefs = getSharedPreferences("unlimited_editor_prefs", Context.MODE_PRIVATE)
            if (!appPrefs.getBoolean("welcome_shown_v2", false)) {
                appPrefs.edit().putBoolean("welcome_shown_v2", true).commit()
                tabs.add(
                    TabSession(
                        title = getString(R.string.tab_welcome_title),
                        encoding = defaultCs,
                        lines = buildWelcomeGuideLines()
                    )
                )
            } else {
                tabs.add(TabSession(title = getString(R.string.tab_untitled), encoding = defaultCs))
            }
            switchToTab(0)
        }
        syncChromeColors()
        editorView.requestFocus()
        handleIncomingIntent(intent)
    }

    override fun onNewIntent(intent: Intent?) {
        super.onNewIntent(intent)
        setIntent(intent)
        handleIncomingIntent(intent)
        editorView.requestFocus()
    }

    private fun handleIncomingIntent(intent: Intent?) {
        val action = intent?.action ?: return
        if (action != Intent.ACTION_VIEW && action != Intent.ACTION_EDIT && action != Intent.ACTION_SEND) return
        @Suppress("DEPRECATION")
        val streamUri = if (android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.TIRAMISU) {
            intent.getParcelableExtra(Intent.EXTRA_STREAM, Uri::class.java)
        } else {
            intent.getParcelableExtra(Intent.EXTRA_STREAM)
        }
        val uri = intent.data
            ?: streamUri
            ?: intent.clipData?.takeIf { it.itemCount > 0 }?.getItemAt(0)?.uri

        if (uri != null) {
            try {
                contentResolver.takePersistableUriPermission(
                    uri,
                    Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_WRITE_URI_PERMISSION
                )
            } catch (_: SecurityException) {
            } catch (_: Exception) {
            }

            openUriInNewTab(uri)
            return
        }

        if (action == Intent.ACTION_SEND) {
            val sharedText = intent.getStringExtra(Intent.EXTRA_TEXT)
            if (sharedText.isNullOrBlank()) return
            val subject = intent.getStringExtra(Intent.EXTRA_SUBJECT)?.trim()
            val title = if (!subject.isNullOrEmpty()) subject else getString(R.string.tab_shared_title)
            val defaultCs = try { Charset.forName(EditorSettings.defaultEncoding) } catch (_: Exception) { Charsets.UTF_8 }
            val formattedText = if (EditorSettings.appendTimestampOnShare) {
                val timeStr = java.text.SimpleDateFormat("HH:mm", java.util.Locale.getDefault()).format(java.util.Date())
                "---\n[$timeStr]\n$sharedText\n---"
            } else {
                sharedText
            }
            val lines = ArrayList(formattedText.replace("\r\n", "\n").split("\n"))
            if (lines.isEmpty()) lines.add("")
            val newTab = TabSession(
                title = title,
                encoding = defaultCs,
                lines = lines,
                isModified = true
            )
            tabs.add(newTab)
            switchToTab(tabs.lastIndex)
            editorView.requestFocus()
        }
    }

    override fun onConfigurationChanged(newConfig: Configuration) {
        super.onConfigurationChanged(newConfig)
        val newDisplayId = currentDisplayId()
        val newDexMode = isSamsungDexMode(newConfig)
        val metricsChanged = hasDisplayMetricsOrDexChanged(
            prevDensityDpi = lastConfigDensityDpi,
            newDensityDpi = newConfig.densityDpi,
            prevFontScale = lastConfigFontScale,
            newFontScale = newConfig.fontScale,
            prevDisplayId = lastConfigDisplayId,
            newDisplayId = newDisplayId,
            prevDexMode = lastConfigDexMode,
            newDexMode = newDexMode
        )
        lastConfigDensityDpi = newConfig.densityDpi
        lastConfigFontScale = newConfig.fontScale
        lastConfigDisplayId = newDisplayId
        lastConfigDexMode = newDexMode

        if (::quickBar.isInitialized) {
            rebuildQuickBar(newConfig, force = true)
        }
        editorView.post {
            editorView.applyAllSettings()
            applyCompactHeaderIfNeeded()
            updateSidebarLayout(refreshData = false)
            if (metricsChanged || isSidebarVisible) {
                fileExplorerSidebar.onDisplayMetricsChanged()
            } else {
                fileExplorerSidebar.applyTheme(editorView.currentTheme)
            }
            updateStatusBarCompactness()
            rebuildTabBar()
            applyEmptyStateTheme(editorView.currentTheme)
            updateInteractiveStatusBar()
        }
    }

    private fun dpToPx(dp: Int): Int =
        (dp * resources.displayMetrics.density).toInt().coerceAtLeast(1)

    private fun styleThemedInput(editText: EditText, theme: EditorTheme) {
        editText.setTextSize(TypedValue.COMPLEX_UNIT_SP, 14f)
        editText.typeface = Typeface.DEFAULT
        editText.setTextColor(theme.text)
        editText.setHintTextColor(theme.mutedText)
        editText.minimumHeight = dpToPx(44)
        editText.minHeight = dpToPx(44)
        editText.setPadding(dpToPx(12), dpToPx(8), dpToPx(12), dpToPx(8))
        editText.background = GradientDrawable().apply {
            setColor(theme.surfaceBg)
            cornerRadius = dpToPx(8).toFloat()
            setStroke(dpToPx(1), theme.chromeBorder)
        }
        editText.layoutParams = LinearLayout.LayoutParams(
            LinearLayout.LayoutParams.MATCH_PARENT,
            LinearLayout.LayoutParams.WRAP_CONTENT
        ).apply {
            bottomMargin = dpToPx(8)
        }
    }

    private fun makeThemedSpinnerAdapter(items: List<String>, theme: EditorTheme): ArrayAdapter<String> {
        return object : ArrayAdapter<String>(this, android.R.layout.simple_spinner_item, items) {
            override fun getView(position: Int, convertView: View?, parent: ViewGroup): View {
                val tv = (convertView as? TextView) ?: TextView(this@MainActivity)
                tv.text = getItem(position) ?: ""
                tv.setTextSize(TypedValue.COMPLEX_UNIT_SP, 14f)
                tv.typeface = Typeface.DEFAULT
                tv.setTextColor(theme.text)
                tv.maxLines = 1
                tv.ellipsize = android.text.TextUtils.TruncateAt.END
                tv.setPadding(dpToPx(12), dpToPx(8), dpToPx(12), dpToPx(8))
                return tv
            }

            override fun getDropDownView(position: Int, convertView: View?, parent: ViewGroup): View {
                val tv = (convertView as? TextView) ?: TextView(this@MainActivity)
                tv.text = getItem(position) ?: ""
                tv.setTextSize(TypedValue.COMPLEX_UNIT_SP, 14f)
                tv.typeface = Typeface.DEFAULT
                tv.setTextColor(theme.text)
                tv.setBackgroundColor(theme.bg)
                tv.setPadding(dpToPx(16), dpToPx(12), dpToPx(16), dpToPx(12))
                return tv
            }
        }
    }

    private fun styleThemedSpinner(spinner: Spinner, theme: EditorTheme) {
        spinner.minimumHeight = dpToPx(44)
        spinner.background = GradientDrawable().apply {
            setColor(theme.surfaceBg)
            cornerRadius = dpToPx(8).toFloat()
            setStroke(dpToPx(1), theme.chromeBorder)
        }
        spinner.setPopupBackgroundDrawable(GradientDrawable().apply {
            setColor(theme.bg)
            cornerRadius = dpToPx(10).toFloat()
            setStroke(dpToPx(1), theme.chromeBorder)
        })
        spinner.layoutParams = LinearLayout.LayoutParams(
            LinearLayout.LayoutParams.MATCH_PARENT,
            LinearLayout.LayoutParams.WRAP_CONTENT
        ).apply {
            bottomMargin = dpToPx(8)
        }
    }

    private fun makeThemedSecondaryButton(
        label: String,
        theme: EditorTheme,
        onClick: () -> Unit
    ): TextView {
        return TextView(this).apply {
            text = label
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 14f)
            typeface = Typeface.DEFAULT_BOLD
            setTextColor(theme.text)
            gravity = Gravity.CENTER
            minimumHeight = dpToPx(40)
            minHeight = dpToPx(40)
            setPadding(dpToPx(12), dpToPx(8), dpToPx(12), dpToPx(8))
            isClickable = true
            isFocusable = true
            background = GradientDrawable().apply {
                setColor(theme.surfaceBg)
                cornerRadius = dpToPx(8).toFloat()
                setStroke(dpToPx(1), theme.chromeBorder)
            }
            setOnClickListener { onClick() }
        }
    }

    private fun styleThemedRadioButton(rb: RadioButton, theme: EditorTheme) {
        rb.setTextSize(TypedValue.COMPLEX_UNIT_SP, 14f)
        rb.typeface = Typeface.DEFAULT
        rb.setTextColor(theme.text)
        rb.buttonTintList = android.content.res.ColorStateList.valueOf(theme.accent)
        rb.minimumHeight = dpToPx(40)
        rb.minHeight = dpToPx(40)
    }

    private fun makeThemedDialogShell(
        title: String,
        bodyView: View,
        negativeText: String,
        positiveText: String,
        theme: EditorTheme
    ): Triple<LinearLayout, TextView, TextView> {
        val shell = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            background = GradientDrawable().apply {
                setColor(theme.bg)
                cornerRadius = dpToPx(16).toFloat()
                setStroke(dpToPx(1), theme.chromeBorder)
            }
        }
        val titleTv = TextView(this).apply {
            tag = "dialog_shell_title"
            text = title
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 16f)
            typeface = Typeface.DEFAULT_BOLD
            setTextColor(theme.text)
            setPadding(dpToPx(16), dpToPx(16), dpToPx(16), dpToPx(12))
        }
        val topDivider = View(this).apply {
            setBackgroundColor(theme.chromeBorder)
        }
        val bottomDivider = View(this).apply {
            setBackgroundColor(theme.chromeBorder)
        }
        val footer = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.END or Gravity.CENTER_VERTICAL
            setPadding(dpToPx(16), dpToPx(12), dpToPx(16), dpToPx(12))
        }
        val negBtn = TextView(this).apply {
            text = negativeText
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 14f)
            typeface = Typeface.DEFAULT_BOLD
            setTextColor(theme.mutedText)
            gravity = Gravity.CENTER
            minimumHeight = dpToPx(40)
            minHeight = dpToPx(40)
            setPadding(dpToPx(16), dpToPx(8), dpToPx(16), dpToPx(8))
            isClickable = true
            isFocusable = true
            background = GradientDrawable().apply {
                setColor(Color.TRANSPARENT)
                cornerRadius = dpToPx(8).toFloat()
            }
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.WRAP_CONTENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            ).apply {
                marginEnd = dpToPx(8)
            }
        }
        val posBtn = TextView(this).apply {
            text = positiveText
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 14f)
            typeface = Typeface.DEFAULT_BOLD
            setTextColor(theme.textOnAccent)
            gravity = Gravity.CENTER
            minimumHeight = dpToPx(44)
            minHeight = dpToPx(44)
            setPadding(dpToPx(16), dpToPx(8), dpToPx(16), dpToPx(8))
            isClickable = true
            isFocusable = true
            background = GradientDrawable().apply {
                setColor(theme.accent)
                cornerRadius = dpToPx(8).toFloat()
            }
        }
        footer.addView(negBtn)
        footer.addView(posBtn)

        shell.addView(titleTv, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT))
        shell.addView(topDivider, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, dpToPx(1)))
        shell.addView(bodyView, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, 0, 1f))
        shell.addView(bottomDivider, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, dpToPx(1)))
        shell.addView(footer, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT))
        return Triple(shell, negBtn, posBtn)
    }

    private fun configureThemedDialogWindow(dialog: android.app.Dialog) {
        dialog.window?.apply {
            setBackgroundDrawableResource(android.R.color.transparent)
            val width = (resources.displayMetrics.widthPixels * 0.92f).toInt()
                .coerceAtMost(dpToPx(560))
            val maxHeight = (resources.displayMetrics.heightPixels * 0.88f).toInt()
            setLayout(width, android.view.WindowManager.LayoutParams.WRAP_CONTENT)
            decorView.addOnLayoutChangeListener { v, _, _, _, _, _, _, _, _ ->
                if (v.height > maxHeight) {
                    setLayout(width, maxHeight)
                }
            }
        }
    }

    private fun makeFlatBtn(label: String, sizeSp: Float = 13f, bold: Boolean = false, onClick: (View) -> Unit): TextView {
        return TextView(this).apply {
            text = label
            setTextSize(TypedValue.COMPLEX_UNIT_SP, sizeSp)
            typeface = if (bold) Typeface.DEFAULT_BOLD else Typeface.DEFAULT
            gravity = Gravity.CENTER
            setPadding(dpToPx(12), dpToPx(8), dpToPx(12), dpToPx(8))
            isFocusable = true
            isFocusableInTouchMode = false
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.WRAP_CONTENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            ).apply { setMargins(dpToPx(2), dpToPx(2), dpToPx(2), dpToPx(2)) }
            setOnClickListener { onClick(it) }
            setOnFocusChangeListener { _, hasFocus ->
                val active = (this == btnSelectMode && ::editorView.isInitialized && editorView.isSelectionMode) ||
                    (this == btnScrapMode && isScrapMode)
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

    private fun isSamsungDexMode(config: Configuration = resources.configuration): Boolean {
        return try {
            val configClass = config.javaClass
            val enabledField = configClass.getField("semDesktopModeEnabled")
            val enabledConstField = configClass.getField("SEM_DESKTOP_MODE_ENABLED")
            enabledField.getInt(config) == enabledConstField.getInt(null)
        } catch (_: Exception) {
            false
        }
    }

    private fun currentDisplayId(): Int? {
        val currentDisplay = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            display
        } else {
            @Suppress("DEPRECATION")
            windowManager.defaultDisplay
        }
        return currentDisplay?.displayId
    }

    private fun isDexOrHardwareKeyboardMode(config: Configuration = resources.configuration): Boolean {
        return isDexOrHardwareKeyboardMode(
            isSamsungDex = isSamsungDexMode(config),
            displayId = currentDisplayId(),
            hardKeyboardHidden = config.hardKeyboardHidden,
            smallestScreenWidthDp = config.smallestScreenWidthDp
        )
    }

    private fun selectModeButtonLabel(active: Boolean): String {
        return if (currentQuickBarMode == QuickBarMode.PHONE_TOUCH) {
            getString(if (active) R.string.quick_slim_select_on else R.string.quick_slim_select)
        } else {
            getString(if (active) R.string.quick_select_on else R.string.quick_select)
        }
    }

    private fun scrapModeButtonLabel(active: Boolean): String {
        return if (currentQuickBarMode == QuickBarMode.PHONE_TOUCH) {
            getString(if (active) R.string.quick_slim_scrap_on else R.string.quick_slim_scrap)
        } else {
            getString(if (active) R.string.quick_scrap_on else R.string.quick_scrap)
        }
    }

    private fun rebuildQuickBar(config: Configuration = resources.configuration, force: Boolean = false) {
        val targetMode = if (isDexOrHardwareKeyboardMode(config)) {
            QuickBarMode.DESKTOP_KEYBOARD
        } else {
            QuickBarMode.PHONE_TOUCH
        }
        if (!force && currentQuickBarMode == targetMode) return
        currentQuickBarMode = targetMode

        if (quickBarButtons.isNotEmpty()) {
            val toRemove = quickBarButtons.toSet()
            flatButtons.removeAll(toRemove)
            quickBarButtons.clear()
        }
        quickBar.removeAllViews()
        btnUndo = null
        btnSelectMode = null
        btnScrapMode = null
        btnPhonePageToggle = null

        val isPhoneTouch = (targetMode == QuickBarMode.PHONE_TOUCH)
        val density = resources.displayMetrics.density
        fun dp(v: Float): Int = (v * density).toInt().coerceAtLeast(1)
        val btnTextSize = if (isPhoneTouch) PHONE_QUICK_BAR_BUTTON_TEXT_SP else 12.5f
        if (isPhoneTouch) {
            quickBar.setPadding(dp(4f), dp(4f), dp(4f), dp(4f))
        }

        val specs = buildQuickBarSpecs(targetMode, isPhoneQuickBarCursorPage)
        for (spec in specs) {
            var fullCd: String? = null
            val btn = when (spec.action) {
                QuickBarAction.TOGGLE_PHONE_PAGE -> {
                    val label = if (isPhoneQuickBarCursorPage) "\u26A1" else "\u2328"
                    fullCd = getString(if (isPhoneQuickBarCursorPage) R.string.quick_cd_page_actions else R.string.quick_cd_page_cursor)
                    makeFlatBtn(label, if (isPhoneTouch) PHONE_QUICK_BAR_TOGGLE_TEXT_SP else 13f, bold = true) {
                        isPhoneQuickBarCursorPage = !isPhoneQuickBarCursorPage
                        quickBar.post {
                            rebuildQuickBar(resources.configuration, force = true)
                            if (::quickScroll.isInitialized) {
                                quickScroll.scrollTo(0, 0)
                            }
                        }
                    }.also { btnPhonePageToggle = it }
                }
                QuickBarAction.SAVE -> {
                    fullCd = getString(R.string.cmd_save)
                    val label = getString(if (isPhoneTouch) R.string.quick_slim_save else R.string.quick_save)
                    makeFlatBtn(label, btnTextSize) { saveCurrentTab() }
                }
                QuickBarAction.UNDO -> {
                    fullCd = getString(R.string.quick_undo)
                    val label = getString(if (isPhoneTouch) R.string.quick_slim_undo else R.string.quick_undo)
                    makeFlatBtn(label, btnTextSize) {
                        if (!editorView.undo()) Toast.makeText(this, getString(R.string.toast_nothing_to_undo), Toast.LENGTH_SHORT).show()
                    }.also { btnUndo = it }
                }
                QuickBarAction.REDO -> {
                    fullCd = getString(R.string.quick_redo)
                    val label = getString(if (isPhoneTouch) R.string.quick_slim_redo else R.string.quick_redo)
                    makeFlatBtn(label, btnTextSize) {
                        if (!editorView.redo()) Toast.makeText(this, getString(R.string.toast_nothing_to_redo), Toast.LENGTH_SHORT).show()
                    }
                }
                QuickBarAction.FIND -> {
                    fullCd = getString(R.string.cmd_find)
                    val label = getString(if (isPhoneTouch) R.string.quick_slim_find else R.string.quick_find)
                    makeFlatBtn(label, btnTextSize) { showFindReplaceDialog() }
                }
                QuickBarAction.PREVIEW -> {
                    fullCd = getString(R.string.cmd_md_preview)
                    val label = getString(if (isPhoneTouch) R.string.quick_slim_preview else R.string.quick_preview)
                    makeFlatBtn(label, btnTextSize) { showMarkdownPreviewDialog() }
                }
                QuickBarAction.PUBLISH -> {
                    fullCd = getString(R.string.cmd_publish)
                    val label = getString(if (isPhoneTouch) R.string.quick_slim_publish else R.string.quick_publish)
                    makeFlatBtn(label, btnTextSize) { showPublishDialog() }
                }
                QuickBarAction.SELECT_MODE -> {
                    fullCd = getString(R.string.quick_select)
                    val selActive = ::editorView.isInitialized && editorView.isSelectionMode
                    makeFlatBtn(selectModeButtonLabel(selActive), btnTextSize) {
                        editorView.toggleSelectionMode()
                    }.also { btnSelectMode = it }
                }
                QuickBarAction.COPY -> {
                    fullCd = getString(R.string.quick_copy)
                    val label = getString(if (isPhoneTouch) R.string.quick_slim_copy else R.string.quick_copy)
                    makeFlatBtn(label, btnTextSize) {
                        if (editorView.copySelection()) Toast.makeText(this, getString(R.string.toast_copied), Toast.LENGTH_SHORT).show()
                        else Toast.makeText(this, getString(R.string.toast_select_range_first), Toast.LENGTH_SHORT).show()
                    }
                }
                QuickBarAction.PASTE -> {
                    fullCd = getString(R.string.quick_paste)
                    val label = getString(if (isPhoneTouch) R.string.quick_slim_paste else R.string.quick_paste)
                    makeFlatBtn(label, btnTextSize) { editorView.pasteClipboard() }
                }
                QuickBarAction.BOOKMARK -> {
                    fullCd = getString(R.string.quick_bookmark)
                    makeFlatBtn(getString(R.string.quick_bookmark), btnTextSize) {
                        val added = editorView.toggleBookmarkAt()
                        Toast.makeText(this, getString(if (added) R.string.toast_bookmark_added else R.string.toast_bookmark_removed), Toast.LENGTH_SHORT).show()
                    }
                }
                QuickBarAction.SCRAP_MODE -> {
                    fullCd = getString(R.string.quick_scrap)
                    makeFlatBtn(scrapModeButtonLabel(isScrapMode), btnTextSize) {
                        toggleScrapMode()
                    }.also { btnScrapMode = it }
                }
                QuickBarAction.TAB -> {
                    fullCd = "Tab"
                    makeFlatBtn("Tab", btnTextSize) {
                        editorView.insertOrReplaceText(EditorSettings.getTabString(), false)
                    }
                }
                QuickBarAction.ESC -> {
                    fullCd = "Esc"
                    makeFlatBtn("Esc", btnTextSize) {
                        handleEscapeOrBack()
                        if (::editorView.isInitialized &&
                            !isSidebarVisible &&
                            activePopupMenu == null &&
                            activeDiffDialog?.isShowing != true &&
                            activeDialogs.none { it.isShowing }
                        ) {
                            editorView.clearComposing()
                            editorView.requestFocus()
                            editorView.invalidate()
                            resetSelectModeButtonUi()
                        }
                    }
                }
                QuickBarAction.HOME -> {
                    fullCd = "Home"
                    makeFlatBtn("Home", btnTextSize) { editorView.moveCursorHomeEnd(false) }
                }
                QuickBarAction.END -> {
                    fullCd = "End"
                    makeFlatBtn("End", btnTextSize) { editorView.moveCursorHomeEnd(true) }
                }
                QuickBarAction.ARROW_UP -> {
                    fullCd = "\u2191"
                    makeFlatBtn("\u2191", btnTextSize) { editorView.moveCursorBy(-1, 0) }
                }
                QuickBarAction.ARROW_DOWN -> {
                    fullCd = "\u2193"
                    makeFlatBtn("\u2193", btnTextSize) { editorView.moveCursorBy(1, 0) }
                }
                QuickBarAction.ARROW_LEFT -> {
                    fullCd = "\u2190"
                    makeFlatBtn("\u2190", btnTextSize) { editorView.moveCursorBy(0, -1) }
                }
                QuickBarAction.ARROW_RIGHT -> {
                    fullCd = "\u2192"
                    makeFlatBtn("\u2192", btnTextSize) { editorView.moveCursorBy(0, 1) }
                }
                QuickBarAction.INSERT_SYMBOL -> {
                    val sym = spec.symbol
                    fullCd = sym
                    makeFlatBtn(sym, btnTextSize) { editorView.insertOrReplaceText(sym, false) }
                }
            }
            if (isPhoneTouch) {
                val minH = dp(PHONE_QUICK_BAR_MIN_HEIGHT_DP.toFloat())
                btn.minHeight = minH
                btn.minimumHeight = minH
                if (spec.action == QuickBarAction.TOGGLE_PHONE_PAGE) {
                    val minW = dp(PHONE_QUICK_BAR_TOGGLE_MIN_WIDTH_DP.toFloat())
                    btn.setTextSize(TypedValue.COMPLEX_UNIT_SP, PHONE_QUICK_BAR_TOGGLE_TEXT_SP)
                    btn.minWidth = minW
                    btn.minimumWidth = minW
                    btn.setPadding(dp(10f), dp(8f), dp(10f), dp(8f))
                    (btn.layoutParams as? LinearLayout.LayoutParams)?.setMargins(dp(2f), dp(2f), dp(4f), dp(2f))
                } else {
                    btn.setTextSize(TypedValue.COMPLEX_UNIT_SP, PHONE_QUICK_BAR_BUTTON_TEXT_SP)
                    btn.setPadding(dp(5f), dp(8f), dp(5f), dp(8f))
                    (btn.layoutParams as? LinearLayout.LayoutParams)?.setMargins(dp(2f), dp(2f), dp(2f), dp(2f))
                }
                btn.maxLines = 1
                btn.isSingleLine = true
                if (!fullCd.isNullOrEmpty()) {
                    btn.contentDescription = fullCd
                }
            }
            quickBarButtons.add(btn)
            quickBar.addView(btn)
            if (::editorView.isInitialized) {
                val active = (btn == btnSelectMode && editorView.isSelectionMode) ||
                    (btn == btnScrapMode && isScrapMode)
                styleFlatButton(btn, isActive = active, isFocused = btn.isFocused)
            }
        }
    }

    private fun applyCompactHeaderIfNeeded() {
        val isNarrow = resources.configuration.screenWidthDp <= 600
        val isDex = isDexOrHardwareKeyboardMode()
        val menuMinH = dpToPx(if (isDex) 32 else 40)
        val menuPadV = dpToPx(if (isDex) 4 else 8)
        menuBar.setPadding(dpToPx(8), dpToPx(4), dpToPx(8), dpToPx(4))
        for (i in 0 until menuBar.childCount) {
            (menuBar.getChildAt(i) as? TextView)?.apply {
                setTextSize(TypedValue.COMPLEX_UNIT_SP, 14f)
                typeface = Typeface.DEFAULT
                setPadding(dpToPx(if (isNarrow) 8 else 12), menuPadV, dpToPx(if (isNarrow) 8 else 12), menuPadV)
                minimumHeight = menuMinH
                minHeight = menuMinH
            }
        }
        if (isNarrow) {
            tabBar.setPadding(dpToPx(8), dpToPx(4), dpToPx(8), dpToPx(4))
            quickBar.setPadding(dpToPx(4), dpToPx(4), dpToPx(4), dpToPx(4))
            bottomBar.setPadding(dpToPx(8), dpToPx(4), dpToPx(8), dpToPx(4))
        } else {
            tabBar.setPadding(dpToPx(8), dpToPx(4), dpToPx(8), dpToPx(4))
            quickBar.setPadding(dpToPx(8), dpToPx(4), dpToPx(8), dpToPx(4))
            bottomBar.setPadding(dpToPx(12), dpToPx(8), dpToPx(12), dpToPx(8))
        }
    }

    private fun toggleScrapMode() {
        isScrapMode = !isScrapMode
        btnScrapMode?.let { scrapBtn ->
            scrapBtn.text = scrapModeButtonLabel(isScrapMode)
            styleFlatButton(scrapBtn, isActive = isScrapMode, isFocused = scrapBtn.isFocused)
        }
        if (isScrapMode) {
            val cm = getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
            lastCapturedClipText = cm.primaryClip?.getItemAt(0)?.coerceToText(this)?.toString()
        }
        Toast.makeText(
            this,
            getString(if (isScrapMode) R.string.toast_scrap_on else R.string.toast_scrap_off),
            Toast.LENGTH_SHORT
        ).show()
    }

    override fun onWindowFocusChanged(hasFocus: Boolean) {
        super.onWindowFocusChanged(hasFocus)
        if (!hasFocus) {
            if (::editorView.isInitialized) editorView.isHardwareShiftPressed = false
            return
        }
        activeNotionClipboardSync?.invoke()
        if (!isScrapMode) return
        val cm = getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
        val clipText = cm.primaryClip?.getItemAt(0)?.coerceToText(this)?.toString() ?: return
        if (clipText.isBlank() || clipText == lastCapturedClipText) return
        lastCapturedClipText = clipText

        val quoted = clipText.replace("\r\n", "\n").split("\n").joinToString("\n") { "> $it" }
        val formatted = if (EditorSettings.appendTimestampOnShare) {
            val timeStr = java.text.SimpleDateFormat("HH:mm", java.util.Locale.getDefault()).format(java.util.Date())
            "\n---\n[$timeStr]\n$quoted\n"
        } else {
            "\n$quoted\n"
        }
        editorView.insertOrReplaceText(formatted, false)
        Toast.makeText(this, getString(R.string.toast_scrap_captured), Toast.LENGTH_SHORT).show()
    }

    override fun onPause() {
        super.onPause()
        saveOpenTabsState()
    }

    override fun onStop() {
        super.onStop()
        if (EditorSettings.appLockEnabled && !isChangingConfigurations && !pendingPickerLaunch) {
            lockApp(triggerPrompt = false)
        }
    }

    override fun onDestroy() {
        dismissDexBiometricGuide()
        fileIoExecutor.shutdownNow()
        try { unregisterReceiver(screenOffReceiver) } catch (_: Exception) { }
        super.onDestroy()
    }

    override fun onResume() {
        super.onResume()
        if (EditorSettings.appLockEnabled && isAppLocked && !isPromptShowing) {
            showBiometricPrompt()
        } else if (EditorSettings.appLockEnabled && pendingPickerLaunch) {
            android.os.Handler(android.os.Looper.getMainLooper()).post {
                if (pendingPickerLaunch) {
                    pendingPickerLaunch = false
                    lockApp(triggerPrompt = true)
                }
            }
        }
        maybeShowDexImeTip()
    }

    private fun maybeShowDexImeTip() {
        if (EditorSettings.dexImeTipShown) return
        val locale = resources.configuration.locales[0]
        if (locale.language != "ko") return

        val displayId = if (android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.R) {
            display?.displayId ?: android.view.Display.DEFAULT_DISPLAY
        } else {
            @Suppress("DEPRECATION")
            windowManager.defaultDisplay.displayId
        }
        val isExternalDisplay = displayId != android.view.Display.DEFAULT_DISPLAY
        val isDexMode = isSamsungDexMode()
        if (!isExternalDisplay && !isDexMode) return

        EditorSettings.dexImeTipShown = true
        EditorSettings.save(this)
        AlertDialog.Builder(this)
            .setMessage(getString(R.string.dex_ime_tip_banner))
            .setPositiveButton(getString(R.string.btn_ok), null)
            .showManaged()
    }

    private fun canUseAppLock(): Boolean {
        val manager = BiometricManager.from(this)
        val authenticators = BiometricManager.Authenticators.BIOMETRIC_STRONG or
            BiometricManager.Authenticators.BIOMETRIC_WEAK or
            BiometricManager.Authenticators.DEVICE_CREDENTIAL
        return manager.canAuthenticate(authenticators) == BiometricManager.BIOMETRIC_SUCCESS
    }

    private fun lockApp(triggerPrompt: Boolean) {
        isAppLocked = true
        lockOverlay.visibility = View.VISIBLE
        if (triggerPrompt && !isPromptShowing) {
            showBiometricPrompt()
        }
    }

    private fun unlockApp() {
        isAppLocked = false
        lockOverlay.visibility = View.GONE
    }

    private var dexBiometricPresentation: Presentation? = null

    private fun showDexBiometricGuideIfNeeded() {
        val currentDisplay = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            display
        } else {
            @Suppress("DEPRECATION")
            windowManager.defaultDisplay
        }
        if (currentDisplay == null || currentDisplay.displayId == Display.DEFAULT_DISPLAY) return

        val displayManager = getSystemService(Context.DISPLAY_SERVICE) as? DisplayManager ?: return
        val defaultDisplay = displayManager.getDisplay(Display.DEFAULT_DISPLAY) ?: return

        dismissDexBiometricGuide()
        try {
            val presentation = object : Presentation(this, defaultDisplay) {
                override fun onCreate(savedInstanceState: Bundle?) {
                    super.onCreate(savedInstanceState)
                    val container = LinearLayout(context).apply {
                        orientation = LinearLayout.VERTICAL
                        gravity = Gravity.CENTER
                        setBackgroundColor(Color.parseColor("#EE121418"))
                        setPadding(64, 64, 64, 64)
                    }
                    val card = LinearLayout(context).apply {
                        orientation = LinearLayout.VERTICAL
                        gravity = Gravity.CENTER_HORIZONTAL
                        setPadding(56, 56, 56, 56)
                        background = GradientDrawable().apply {
                            setColor(Color.parseColor("#1E222A"))
                            cornerRadius = 32f
                            setStroke(2, Color.parseColor("#3B82F6"))
                        }
                    }
                    val titleView = TextView(context).apply {
                        text = context.getString(R.string.dex_biometric_guide_title)
                        textSize = 20f
                        typeface = Typeface.DEFAULT_BOLD
                        setTextColor(Color.WHITE)
                        gravity = Gravity.CENTER
                    }
                    val msgView = TextView(context).apply {
                        text = context.getString(R.string.dex_biometric_guide_message)
                        textSize = 15f
                        setTextColor(Color.parseColor("#D1D5DB"))
                        gravity = Gravity.CENTER
                        setPadding(0, 24, 0, 0)
                    }
                    card.addView(titleView)
                    card.addView(msgView)
                    container.addView(card)
                    setContentView(container)
                }
            }
            presentation.setCancelable(false)
            presentation.show()
            dexBiometricPresentation = presentation
        } catch (_: Exception) {
            dexBiometricPresentation = null
        }
    }

    private fun dismissDexBiometricGuide() {
        try {
            dexBiometricPresentation?.dismiss()
        } catch (_: Exception) {
        } finally {
            dexBiometricPresentation = null
        }
    }

    private fun showBiometricPrompt() {
        if (isPromptShowing) return
        if (!canUseAppLock()) {
            unlockApp()
            return
        }
        isPromptShowing = true
        showDexBiometricGuideIfNeeded()
        val executor = ContextCompat.getMainExecutor(this)
        val prompt = BiometricPrompt(this, executor, object : BiometricPrompt.AuthenticationCallback() {
            override fun onAuthenticationSucceeded(result: BiometricPrompt.AuthenticationResult) {
                super.onAuthenticationSucceeded(result)
                isPromptShowing = false
                dismissDexBiometricGuide()
                unlockApp()
            }

            override fun onAuthenticationError(errorCode: Int, errString: CharSequence) {
                super.onAuthenticationError(errorCode, errString)
                isPromptShowing = false
                dismissDexBiometricGuide()
            }

            override fun onAuthenticationFailed() {
                super.onAuthenticationFailed()
            }
        })
        val info = BiometricPrompt.PromptInfo.Builder()
            .setTitle(getString(R.string.app_lock_prompt_title))
            .setSubtitle(getString(R.string.app_lock_prompt_subtitle))
            .setAllowedAuthenticators(
                BiometricManager.Authenticators.BIOMETRIC_STRONG or
                    BiometricManager.Authenticators.BIOMETRIC_WEAK or
                    BiometricManager.Authenticators.DEVICE_CREDENTIAL
            )
            .build()
        prompt.authenticate(info)
    }

    private fun applyRuntimePreferences() {
        editorView.applyAllSettings()
        editorView.keepScreenOn = EditorSettings.keepScreenOn
        val vis = if (EditorSettings.showQuickBar) View.VISIBLE else View.GONE
        quickDivider.visibility = vis
        quickScroll.visibility = vis
        syncChromeColors()
    }

    private fun showSettingsDialog() {
        val scroll = ScrollView(this).apply {
            setPadding(36, 20, 36, 20)
        }
        val container = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
        }

        container.addView(TextView(this).apply {
            text = getString(R.string.sc_dex_ime_tip)
            textSize = 12f
            setTextColor(Color.parseColor("#0F172A"))
            setBackgroundColor(Color.parseColor("#E0F2FE"))
            setPadding(20, 14, 20, 14)
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            ).apply {
                bottomMargin = (8 * resources.displayMetrics.density).toInt()
            }
        })

        fun addSectionHeader(title: String) {
            container.addView(TextView(this).apply {
                text = title
                textSize = 14f
                typeface = Typeface.DEFAULT_BOLD
                setTextColor(Color.parseColor("#0284C7"))
                setPadding(0, 24, 0, 10)
            })
        }

        fun addSwitchRow(label: String, desc: String, checked: Boolean, onChanged: (Boolean) -> Unit) {
            val row = LinearLayout(this).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
                setPadding(0, 10, 0, 10)
            }
            val textCol = LinearLayout(this).apply {
                orientation = LinearLayout.VERTICAL
                layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
            }
            textCol.addView(TextView(this).apply {
                text = label
                textSize = 13.5f
                typeface = Typeface.DEFAULT_BOLD
            })
            textCol.addView(TextView(this).apply {
                text = desc
                textSize = 11.5f
                setTextColor(Color.GRAY)
            })
            val sw = Switch(this).apply {
                isChecked = checked
                setOnCheckedChangeListener { _: android.widget.CompoundButton, isChecked: Boolean -> onChanged(isChecked) }
            }
            row.addView(textCol)
            row.addView(sw)
            container.addView(row)
        }

        fun addSpinnerRow(label: String, options: List<String>, selectedIdx: Int, onSelected: (Int) -> Unit) {
            val row = LinearLayout(this).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
                setPadding(0, 10, 0, 10)
            }
            val tv = TextView(this).apply {
                text = label
                textSize = 13.5f
                typeface = Typeface.DEFAULT_BOLD
                layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
            }
            val spinner = Spinner(this).apply {
                adapter = ArrayAdapter(this@MainActivity, android.R.layout.simple_spinner_dropdown_item, options)
                setSelection(selectedIdx.coerceIn(0, options.lastIndex), false)
                onItemSelectedListener = object : AdapterView.OnItemSelectedListener {
                    override fun onItemSelected(parent: AdapterView<*>?, view: View?, position: Int, id: Long) {
                        onSelected(position)
                    }
                    override fun onNothingSelected(parent: AdapterView<*>?) {}
                }
            }
            row.addView(tv)
            row.addView(spinner)
            container.addView(row)
        }

        val langCodes = listOf("system", "en", "ko", "es", "pt", "zh-CN", "zh-TW", "ja")
        val savedLang = EditorSettings.getSavedLanguage(this)
        val activeLang = if (savedLang == "system") {
            val appLocales = AppCompatDelegate.getApplicationLocales().toLanguageTags()
            langCodes.drop(1).firstOrNull { appLocales.startsWith(it, ignoreCase = true) } ?: "system"
        } else {
            savedLang
        }
        EditorSettings.appLanguage = activeLang
        val prevLanguage = activeLang
        var selectedLanguage = activeLang
        val langLabels = listOf(
            getString(R.string.lang_system),
            getString(R.string.lang_en),
            getString(R.string.lang_ko),
            getString(R.string.lang_es),
            getString(R.string.lang_pt),
            getString(R.string.lang_zh_cn),
            getString(R.string.lang_zh_tw),
            getString(R.string.lang_ja)
        )
        val currLangIdx = langCodes.indexOf(activeLang).let { if (it >= 0) it else 0 }

        addSectionHeader(getString(R.string.settings_sec_display))
        addSpinnerRow(getString(R.string.settings_language), langLabels, currLangIdx) {
            selectedLanguage = langCodes[it]
        }
        addSpinnerRow(getString(R.string.settings_theme), EditorTheme.values().map { getString(it.labelResId) }, EditorSettings.themeIndex) {
            EditorSettings.themeIndex = it
        }
        addSpinnerRow(
            getString(R.string.settings_font_family),
            listOf(getString(R.string.font_sans), getString(R.string.font_mono), getString(R.string.font_serif)),
            EditorSettings.fontFamilyIndex
        ) {
            EditorSettings.fontFamilyIndex = it
        }

        addSwitchRow(getString(R.string.settings_append_timestamp), getString(R.string.settings_append_timestamp_desc), EditorSettings.appendTimestampOnShare) {
            EditorSettings.appendTimestampOnShare = it
            EditorSettings.save(this)
        }

        val sizeLabel = TextView(this).apply {
            text = getString(R.string.settings_font_size, EditorSettings.fontSizeSp.toInt())
            textSize = 13f
            typeface = Typeface.DEFAULT_BOLD
            setPadding(0, 12, 0, 4)
        }
        val minSp = EditorSettings.MIN_FONT_SIZE_SP.toInt()
        val maxSp = EditorSettings.MAX_FONT_SIZE_SP.toInt()
        val sizeSeek = SeekBar(this).apply {
            max = maxSp - minSp
            progress = (EditorSettings.fontSizeSp.toInt() - minSp).coerceIn(0, maxSp - minSp)
            setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
                override fun onProgressChanged(sb: SeekBar?, p: Int, fromUser: Boolean) {
                    EditorSettings.fontSizeSp = (p + minSp).toFloat()
                    sizeLabel.text = getString(R.string.settings_font_size, EditorSettings.fontSizeSp.toInt())
                }
                override fun onStartTrackingTouch(sb: SeekBar?) {}
                override fun onStopTrackingTouch(sb: SeekBar?) {}
            })
        }
        container.addView(sizeLabel)
        container.addView(sizeSeek)

        val spacingLabel = TextView(this).apply {
            text = getString(R.string.settings_line_spacing, EditorSettings.lineSpacing)
            textSize = 13f
            typeface = Typeface.DEFAULT_BOLD
            setPadding(0, 12, 0, 4)
        }
        val spacingSeek = SeekBar(this).apply {
            max = 90
            progress = ((EditorSettings.lineSpacing - 1.10f) * 100).toInt().coerceIn(0, 90)
            setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
                override fun onProgressChanged(sb: SeekBar?, p: Int, fromUser: Boolean) {
                    EditorSettings.lineSpacing = 1.10f + (p / 100f)
                    spacingLabel.text = getString(R.string.settings_line_spacing, EditorSettings.lineSpacing)
                }
                override fun onStartTrackingTouch(sb: SeekBar?) {}
                override fun onStopTrackingTouch(sb: SeekBar?) {}
            })
        }
        container.addView(spacingLabel)
        container.addView(spacingSeek)

        addSwitchRow(getString(R.string.settings_word_wrap), getString(R.string.settings_word_wrap_desc), EditorSettings.wordWrap) {
            EditorSettings.wordWrap = it
        }
        addSwitchRow(getString(R.string.settings_syntax_highlight), getString(R.string.settings_syntax_highlight_desc), EditorSettings.syntaxHighlight) {
            EditorSettings.syntaxHighlight = it
        }
        addSwitchRow(getString(R.string.settings_line_numbers), getString(R.string.settings_line_numbers_desc), EditorSettings.showLineNumbers) {
            EditorSettings.showLineNumbers = it
        }
        addSwitchRow(getString(R.string.settings_whitespace), getString(R.string.settings_whitespace_desc), EditorSettings.showWhitespace) {
            EditorSettings.showWhitespace = it
        }
        addSwitchRow(getString(R.string.settings_keep_screen_on), getString(R.string.settings_keep_screen_on_desc), EditorSettings.keepScreenOn) {
            EditorSettings.keepScreenOn = it
        }

        addSectionHeader(getString(R.string.settings_sec_edit))
        addSwitchRow(getString(R.string.settings_auto_indent), getString(R.string.settings_auto_indent_desc), EditorSettings.autoIndent) {
            EditorSettings.autoIndent = it
        }
        addSwitchRow(getString(R.string.settings_auto_pair), getString(R.string.settings_auto_pair_desc), EditorSettings.autoPairEnabled) {
            EditorSettings.autoPairEnabled = it
        }
        val tabOptions = listOf(
            getString(R.string.tab_2_spaces),
            getString(R.string.tab_4_spaces),
            getString(R.string.tab_8_spaces),
            getString(R.string.tab_hard)
        )
        val currTabIdx = when {
            EditorSettings.useHardTab -> 3
            EditorSettings.tabWidth == 2 -> 0
            EditorSettings.tabWidth == 8 -> 2
            else -> 1
        }
        addSpinnerRow(getString(R.string.settings_tab_key), tabOptions, currTabIdx) { idx ->
            when (idx) {
                0 -> { EditorSettings.useHardTab = false; EditorSettings.tabWidth = 2 }
                1 -> { EditorSettings.useHardTab = false; EditorSettings.tabWidth = 4 }
                2 -> { EditorSettings.useHardTab = false; EditorSettings.tabWidth = 8 }
                3 -> { EditorSettings.useHardTab = true }
            }
        }
        addSwitchRow(getString(R.string.settings_quick_bar), getString(R.string.settings_quick_bar_desc), EditorSettings.showQuickBar) {
            EditorSettings.showQuickBar = it
        }
        addSwitchRow(getString(R.string.settings_volume_scroll), getString(R.string.settings_volume_scroll_desc), EditorSettings.volumeKeyScroll) {
            EditorSettings.volumeKeyScroll = it
        }

        addSectionHeader(getString(R.string.settings_sec_files))
        val defaultEncodingOptions = listOf("UTF-8", "UTF-16LE", "UTF-16BE", "EUC-KR")
        val defaultEncIdx = defaultEncodingOptions.indexOfFirst {
            it.equals(EditorSettings.defaultEncoding, ignoreCase = true)
        }.let { if (it >= 0) it else 0 }
        addSpinnerRow(getString(R.string.settings_default_encoding), defaultEncodingOptions, defaultEncIdx) {
            EditorSettings.defaultEncoding = defaultEncodingOptions[it]
        }
        addSpinnerRow(getString(R.string.settings_line_ending), listOf(getString(R.string.line_ending_lf), getString(R.string.line_ending_crlf)), if (EditorSettings.useCrLf) 1 else 0) {
            EditorSettings.useCrLf = (it == 1)
        }
        addSwitchRow(getString(R.string.settings_restore_tabs), getString(R.string.settings_restore_tabs_desc), EditorSettings.restoreTabsOnStart) {
            EditorSettings.restoreTabsOnStart = it
        }
        addSwitchRow(getString(R.string.settings_app_lock), getString(R.string.settings_app_lock_desc), EditorSettings.appLockEnabled) { checked ->
            if (checked && !canUseAppLock()) {
                showSmartNotification(getString(R.string.app_lock_unavailable), isLongError = false)
                EditorSettings.appLockEnabled = false
            } else {
                EditorSettings.appLockEnabled = checked
            }
        }

        val davUrlInput = EditText(this).apply {
            hint = getString(R.string.settings_webdav_url_hint)
            setText(EditorSettings.webDavBaseUrl)
            inputType = InputType.TYPE_TEXT_VARIATION_URI
        }
        val davUserInput = EditText(this).apply {
            hint = getString(R.string.settings_webdav_user_hint)
            setText(EditorSettings.webDavUsername)
        }
        val davPassInput = EditText(this).apply {
            hint = getString(R.string.settings_webdav_pass_hint)
            setText(EditorSettings.webDavPassword)
            inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_PASSWORD
        }
        container.addView(davUrlInput)
        container.addView(davUserInput)
        container.addView(davPassInput)

        val btnOpenPublishCfg = Button(this).apply {
            text = getString(R.string.settings_publish_accounts_btn)
            setOnClickListener { showPublishAccountsDialog() }
        }
        container.addView(btnOpenPublishCfg)

        val versionView = TextView(this).apply {
            text = "TextEdit v${BuildConfig.VERSION_NAME} (${BuildConfig.VERSION_CODE})"
            textSize = 12f
            setTextColor(Color.GRAY)
            gravity = Gravity.CENTER
            setPadding(0, 24, 0, 8)
        }
        container.addView(versionView)

        scroll.addView(container)

        AlertDialog.Builder(this)
            .setTitle(getString(R.string.settings_title))
            .setView(scroll)
            .setPositiveButton(getString(R.string.settings_save_apply)) { _, _ ->
                EditorSettings.appLanguage = selectedLanguage
                EditorSettings.webDavBaseUrl = davUrlInput.text.toString().trim()
                EditorSettings.webDavUsername = davUserInput.text.toString().trim()
                EditorSettings.webDavPassword = davPassInput.text.toString()
                EditorSettings.save(this)
                applyRuntimePreferences()
                Toast.makeText(this, getString(R.string.toast_settings_saved), Toast.LENGTH_SHORT).show()
                if (selectedLanguage != prevLanguage) {
                    val localeList = if (selectedLanguage == "system") {
                        LocaleListCompat.getEmptyLocaleList()
                    } else {
                        LocaleListCompat.forLanguageTags(selectedLanguage)
                    }
                    AppCompatDelegate.setApplicationLocales(localeList)
                    recreate()
                }
            }
            .setNegativeButton(getString(R.string.btn_cancel), null)
            .showManaged()
    }

    // --- 외부 발행 플랫폼 계정 설정 (WordPress / GitHub / Notion) ---
    private fun showPublishAccountsDialog(onSaved: (() -> Unit)? = null) {
        val theme = editorView.currentTheme
        val scroll = ScrollView(this)
        val container = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dpToPx(16), dpToPx(8), dpToPx(16), dpToPx(16))
        }

        fun addHeader(title: String, isFirst: Boolean = false) {
            container.addView(TextView(this).apply {
                text = title
                setTextSize(TypedValue.COMPLEX_UNIT_SP, 14f)
                typeface = Typeface.DEFAULT_BOLD
                setTextColor(theme.infoText)
                setPadding(0, if (isFirst) dpToPx(8) else dpToPx(16), 0, dpToPx(8))
            })
        }

        fun addCaption(caption: String, linkUrl: String? = null) {
            container.addView(TextView(this).apply {
                text = caption
                setTextSize(TypedValue.COMPLEX_UNIT_SP, 12f)
                typeface = Typeface.DEFAULT
                setTextColor(if (linkUrl != null) theme.infoText else theme.mutedText)
                setPadding(dpToPx(4), 0, dpToPx(4), dpToPx(8))
                setLineSpacing(0f, 1.25f)
                if (linkUrl != null) {
                    paintFlags = paintFlags or android.graphics.Paint.UNDERLINE_TEXT_FLAG
                    setOnClickListener { openExternalUrl(linkUrl) }
                }
            })
        }

        addHeader(getString(R.string.publish_sec_wordpress), isFirst = true)
        val wpUrl = EditText(this).apply {
            hint = getString(R.string.hint_wp_url)
            setText(EditorSettings.wpSiteUrl)
            inputType = InputType.TYPE_TEXT_VARIATION_URI
            styleThemedInput(this, theme)
        }
        val wpUser = EditText(this).apply {
            hint = getString(R.string.hint_wp_user)
            setText(EditorSettings.wpUsername)
            styleThemedInput(this, theme)
        }
        val hasSavedWpPass = EditorSettings.wpAppPassword.isNotEmpty()
        val wpPass = EditText(this).apply {
            hint = if (hasSavedWpPass) getString(R.string.hint_secret_saved) else getString(R.string.hint_wp_app_pass)
            inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_PASSWORD
            styleThemedInput(this, theme)
        }
        container.addView(wpUrl)
        container.addView(wpUser)
        container.addView(wpPass)

        addHeader(getString(R.string.publish_sec_github))
        val ghRepo = EditText(this).apply {
            hint = getString(R.string.hint_gh_repo)
            setText(EditorSettings.ghOwnerRepo)
            styleThemedInput(this, theme)
        }
        val ghBranch = EditText(this).apply {
            hint = getString(R.string.hint_gh_branch)
            setText(EditorSettings.ghBranch)
            styleThemedInput(this, theme)
        }
        val hasSavedGhToken = EditorSettings.ghToken.isNotEmpty()
        val ghToken = EditText(this).apply {
            hint = if (hasSavedGhToken) getString(R.string.hint_secret_saved) else getString(R.string.hint_gh_token)
            inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_PASSWORD
            styleThemedInput(this, theme)
        }
        val ghPostsDir = EditText(this).apply {
            hint = getString(R.string.hint_gh_posts_dir)
            setText(EditorSettings.ghPostsDir)
            styleThemedInput(this, theme)
        }
        val ghImagesDir = EditText(this).apply {
            hint = getString(R.string.hint_gh_images_dir)
            setText(EditorSettings.ghImagesDir)
            styleThemedInput(this, theme)
        }
        container.addView(ghRepo)
        container.addView(ghBranch)
        container.addView(ghToken)
        addCaption(getString(R.string.caption_gh_token_guide), "https://github.com/settings/tokens/new")
        container.addView(ghPostsDir)
        addCaption(getString(R.string.caption_gh_posts_dir))
        container.addView(ghImagesDir)
        addCaption(getString(R.string.caption_gh_images_dir))

        addHeader(getString(R.string.publish_sec_notion))

        var isNotionGuideExpanded =
            EditorSettings.notionToken.trim().isEmpty() || EditorSettings.notionParentPageId.trim().isEmpty()

        val notionGuideCard = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dpToPx(12), dpToPx(12), dpToPx(12), dpToPx(12))
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            ).apply {
                bottomMargin = dpToPx(12)
            }
            background = GradientDrawable().apply {
                setColor(theme.surfaceBg)
                cornerRadius = dpToPx(10).toFloat()
                setStroke(dpToPx(1), theme.chromeBorder)
            }
        }
        val notionGuideTitleTv = TextView(this).apply {
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 12f)
            typeface = Typeface.DEFAULT_BOLD
            setTextColor(theme.infoText)
            isClickable = true
            isFocusable = true
            setPadding(0, dpToPx(4), 0, dpToPx(4))
        }
        val notionGuideBodyTv = TextView(this).apply {
            text = getString(R.string.notion_guide_card_body)
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 12f)
            typeface = Typeface.DEFAULT
            setTextColor(theme.text)
            setLineSpacing(0f, 1.3f)
            setPadding(0, dpToPx(8), 0, 0)
        }
        fun updateNotionGuideCard() {
            val indicator = if (isNotionGuideExpanded) "\u25BE " else "\u25B8 "
            notionGuideTitleTv.text = indicator + getString(R.string.notion_guide_card_title)
            notionGuideBodyTv.visibility = if (isNotionGuideExpanded) View.VISIBLE else View.GONE
        }
        updateNotionGuideCard()
        notionGuideTitleTv.setOnClickListener {
            isNotionGuideExpanded = !isNotionGuideExpanded
            updateNotionGuideCard()
        }
        notionGuideCard.addView(notionGuideTitleTv)
        notionGuideCard.addView(notionGuideBodyTv)
        container.addView(notionGuideCard)

        val hasSavedNotionToken = EditorSettings.notionToken.isNotEmpty()
        val notionToken = EditText(this).apply {
            hint = if (hasSavedNotionToken) getString(R.string.hint_secret_saved) else getString(R.string.hint_notion_token)
            inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_PASSWORD
            styleThemedInput(this, theme)
        }
        val notionPageId = EditText(this).apply {
            hint = getString(R.string.hint_notion_page_id)
            setText(EditorSettings.notionParentPageId)
            styleThemedInput(this, theme)
        }
        val notionSelectedPageTv = TextView(this).apply {
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 12f)
            typeface = Typeface.DEFAULT_BOLD
            setTextColor(theme.successText)
            setPadding(dpToPx(4), 0, dpToPx(4), dpToPx(8))
            visibility = View.GONE
        }
        val notionBtnRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            ).apply {
                bottomMargin = dpToPx(8)
            }
        }
        val btnOpenNotionIntegrations = makeThemedSecondaryButton(
            getString(R.string.btn_notion_open_integrations),
            theme
        ) {
            showSmartNotification(
                getString(R.string.toast_notion_open_integrations_guide),
                isLongError = false
            )
            openExternalUrl("https://www.notion.so/my-integrations")
        }.apply {
            layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f).apply {
                marginEnd = dpToPx(4)
            }
        }
        val btnSelectNotionPage = makeThemedSecondaryButton(
            getString(R.string.btn_notion_select_page),
            theme
        ) {}.apply {
            layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f).apply {
                marginStart = dpToPx(4)
            }
        }
        notionBtnRow.addView(btnOpenNotionIntegrations)
        notionBtnRow.addView(btnSelectNotionPage)

        btnSelectNotionPage.setOnClickListener {
            val currentToken = EditorSettings.resolveUpdatedSecret(
                EditorSettings.notionToken,
                notionToken.text.toString(),
                trimInput = true
            ).trim()
            if (currentToken.isEmpty()) {
                Toast.makeText(this, getString(R.string.toast_notion_token_required), Toast.LENGTH_SHORT).show()
                return@setOnClickListener
            }
            val loadingDialog = AlertDialog.Builder(this)
                .setMessage(getString(R.string.msg_notion_loading_pages))
                .setCancelable(false)
                .show()
            lifecycleScope.launch(Dispatchers.IO) {
                val res = PublishManager.listNotionPages(currentToken, context = this@MainActivity)
                withContext(Dispatchers.Main) {
                    if (loadingDialog.isShowing) {
                        try {
                            loadingDialog.dismiss()
                        } catch (_: Exception) {
                        }
                    }
                    if (isFinishing || isDestroyed) return@withContext
                    if (!res.success) {
                        val isAuthError = res.httpStatusCode == 401
                        val errTitle = if (isAuthError) {
                            getString(R.string.dialog_notion_auth_error_title)
                        } else {
                            getString(R.string.dialog_notion_select_parent_title)
                        }
                        val errMsg = if (isAuthError) {
                            getString(R.string.msg_notion_error_401)
                        } else {
                            getString(R.string.msg_notion_fetch_pages_failed, res.errorMessage ?: getString(R.string.err_unknown))
                        }
                        AlertDialog.Builder(this@MainActivity)
                            .setTitle(errTitle)
                            .setMessage(errMsg)
                            .setPositiveButton(getString(R.string.btn_ok), null)
                            .showManaged()
                        return@withContext
                    }
                    val pages = PublishManager.sortNotionPagesAsTree(res.data.orEmpty())
                    if (pages.isEmpty()) {
                        AlertDialog.Builder(this@MainActivity)
                            .setTitle(getString(R.string.dialog_notion_no_pages_title))
                            .setMessage(getString(R.string.msg_notion_no_connected_pages))
                            .setPositiveButton(getString(R.string.btn_ok), null)
                            .showManaged()
                        return@withContext
                    }
                    val labels = pages.map { page ->
                        PublishManager.formatNotionPageTreeLabel(page, includeDate = true)
                    }.toTypedArray()
                    AlertDialog.Builder(this@MainActivity)
                        .setTitle(getString(R.string.dialog_notion_select_parent_title))
                        .setItems(labels) { _, idx ->
                            pages.getOrNull(idx)?.let { chosen ->
                                val normalizedId = PublishManager.normalizeNotionPageId(chosen.id)
                                notionPageId.setText(normalizedId)
                                notionSelectedPageTv.text = getString(R.string.label_notion_selected_page, chosen.title)
                                notionSelectedPageTv.visibility = View.VISIBLE
                                showSmartNotification(
                                    getString(R.string.toast_notion_page_selected_next),
                                    isLongError = false
                                )
                            }
                        }
                        .setNegativeButton(getString(R.string.btn_close), null)
                        .showManaged()
                }
            }
        }

        val btnCreateDefaultFolders = makeThemedSecondaryButton(
            getString(R.string.btn_notion_create_default_folders),
            theme
        ) {}.apply {
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            ).apply {
                bottomMargin = dpToPx(8)
            }
            setOnClickListener {
                val currentToken = EditorSettings.resolveUpdatedSecret(
                    EditorSettings.notionToken,
                    notionToken.text.toString(),
                    trimInput = true
                ).trim()
                if (currentToken.isEmpty()) {
                    Toast.makeText(this@MainActivity, getString(R.string.toast_notion_token_required), Toast.LENGTH_SHORT).show()
                    return@setOnClickListener
                }
                val rootId = PublishManager.normalizeNotionPageId(notionPageId.text.toString())
                if (rootId.isEmpty()) {
                    Toast.makeText(this@MainActivity, getString(R.string.toast_notion_parent_required), Toast.LENGTH_SHORT).show()
                    return@setOnClickListener
                }
                val defaultFolders = listOf(
                    getString(R.string.notion_default_folder_notes),
                    getString(R.string.notion_default_folder_todo),
                    getString(R.string.notion_default_folder_shopping),
                    getString(R.string.notion_default_folder_wishlist)
                )
                val loadingDialog = AlertDialog.Builder(this@MainActivity)
                    .setMessage(getString(R.string.msg_notion_creating_folders))
                    .setCancelable(false)
                    .show()
                lifecycleScope.launch(Dispatchers.IO) {
                    val res = PublishManager.createMissingNotionFolders(currentToken, rootId, defaultFolders)
                    withContext(Dispatchers.Main) {
                        if (loadingDialog.isShowing) {
                            try {
                                loadingDialog.dismiss()
                            } catch (_: Exception) {
                            }
                        }
                        if (isFinishing || isDestroyed) return@withContext
                        if (!res.success) {
                            val isAuthError = res.httpStatusCode == 401
                            val errTitle = if (isAuthError) {
                                getString(R.string.dialog_notion_auth_error_title)
                            } else {
                                getString(R.string.btn_notion_create_default_folders)
                            }
                            val errMsg = if (isAuthError) {
                                getString(R.string.msg_notion_error_401)
                            } else {
                                getString(R.string.msg_notion_create_folders_failed, res.errorMessage ?: getString(R.string.err_unknown))
                            }
                            AlertDialog.Builder(this@MainActivity)
                                .setTitle(errTitle)
                                .setMessage(errMsg)
                                .setPositiveButton(getString(R.string.btn_ok), null)
                                .showManaged()
                            return@withContext
                        }
                        val folderRes = res.data ?: return@withContext
                        if (folderRes.createdTitles.isNotEmpty() && ::fileExplorerSidebar.isInitialized) {
                            fileExplorerSidebar.scheduleNotionRefresh()
                        }
                        val msg = if (folderRes.createdTitles.isEmpty()) {
                            getString(R.string.toast_notion_folders_already_exist)
                        } else {
                            getString(
                                R.string.toast_notion_folders_created,
                                folderRes.createdTitles.size,
                                folderRes.skippedTitles.size
                            )
                        }
                        showSmartNotification(msg, isLongError = false)
                    }
                }
            }
        }

        container.addView(notionToken)
        container.addView(notionBtnRow)
        container.addView(notionPageId)
        container.addView(notionSelectedPageTv)
        container.addView(btnCreateDefaultFolders)
        addCaption(getString(R.string.caption_notion_guide))

        scroll.addView(container)

        val (dialogShell, btnCancel, btnSave) = makeThemedDialogShell(
            title = getString(R.string.publish_accounts_title),
            bodyView = scroll,
            negativeText = getString(R.string.btn_cancel),
            positiveText = getString(R.string.btn_save),
            theme = theme
        )
        val dialog = android.app.Dialog(this).apply {
            requestWindowFeature(android.view.Window.FEATURE_NO_TITLE)
            setContentView(dialogShell)
        }
        btnCancel.setOnClickListener { dialog.dismiss() }
        btnSave.setOnClickListener {
            EditorSettings.wpSiteUrl = wpUrl.text.toString().trim()
            EditorSettings.wpUsername = wpUser.text.toString().trim()
            EditorSettings.wpAppPassword = EditorSettings.resolveUpdatedSecret(
                EditorSettings.wpAppPassword,
                wpPass.text.toString(),
                trimInput = true
            )

            EditorSettings.ghOwnerRepo = ghRepo.text.toString().trim()
            EditorSettings.ghBranch = ghBranch.text.toString().trim().ifEmpty { "main" }
            EditorSettings.ghToken = EditorSettings.resolveUpdatedSecret(
                EditorSettings.ghToken,
                ghToken.text.toString(),
                trimInput = true
            )
            EditorSettings.ghPostsDir = ghPostsDir.text.toString().trim()
            EditorSettings.ghImagesDir = ghImagesDir.text.toString().trim()

            EditorSettings.notionToken = EditorSettings.resolveUpdatedSecret(
                EditorSettings.notionToken,
                notionToken.text.toString(),
                trimInput = true
            )
            EditorSettings.notionParentPageId = PublishManager.normalizeNotionPageId(notionPageId.text.toString())

            EditorSettings.save(this)
            Toast.makeText(this, getString(R.string.toast_publish_accounts_saved), Toast.LENGTH_SHORT).show()
            dialog.dismiss()
            onSaved?.invoke()
        }

        var lastHandledNotionClip: String? = null
        fun tryAutoFillNotionFromClipboard() {
            val clipText = try {
                val cm = getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
                cm.primaryClip?.getItemAt(0)?.coerceToText(this)?.toString()?.trim()
            } catch (_: Exception) {
                null
            } ?: return
            if (clipText.isEmpty() || clipText == lastHandledNotionClip) return

            val isNotionToken = (clipText.startsWith("ntn_") || clipText.startsWith("secret_")) &&
                !clipText.any { it.isWhitespace() }
            if (isNotionToken) {
                if (!hasSavedNotionToken && EditorSettings.notionToken.trim().isEmpty() && notionToken.text.toString().trim().isEmpty()) {
                    notionToken.setText(clipText)
                    lastHandledNotionClip = clipText
                    showSmartNotification(getString(R.string.toast_notion_token_autofilled), isLongError = false)
                }
                return
            }

            val isNotionUrl = clipText.contains("notion.so/", ignoreCase = true) ||
                clipText.contains("notion.site/", ignoreCase = true)
            if (isNotionUrl) {
                val extractedId = PublishManager.normalizeNotionPageId(clipText)
                if (PublishManager.isValidNotionHexId(extractedId) && notionPageId.text.toString().trim().isEmpty()) {
                    notionPageId.setText(extractedId)
                    lastHandledNotionClip = clipText
                    Toast.makeText(this, getString(R.string.toast_notion_page_id_autofilled), Toast.LENGTH_SHORT).show()
                }
            }
        }

        val focusListener = ViewTreeObserver.OnWindowFocusChangeListener { hasFocus ->
            if (hasFocus) tryAutoFillNotionFromClipboard()
        }
        dialog.setOnShowListener {
            activeNotionClipboardSync = { tryAutoFillNotionFromClipboard() }
            dialog.window?.decorView?.viewTreeObserver?.addOnWindowFocusChangeListener(focusListener)
            scroll.post { tryAutoFillNotionFromClipboard() }
        }
        registerAndShowManagedDialog(
            dialog,
            onDismissExtra = {
                activeNotionClipboardSync = null
                val vto = dialog.window?.decorView?.viewTreeObserver
                if (vto != null && vto.isAlive) {
                    vto.removeOnWindowFocusChangeListener(focusListener)
                }
            }
        )
        configureThemedDialogWindow(dialog)
    }

    // --- 다중 플랫폼 외부 발행 / 게시 다이얼로그 (Ctrl+P) ---
    private fun showPublishDialog() {
        val tab = tabs.getOrNull(currentTabIndex) ?: return
        val theme = editorView.currentTheme
        val initialState = resolvePublishDialogInitialState(
            tab = tab,
            lastTargetIndex = lastPublishTargetIdx,
            untitledFallback = getString(R.string.doc_untitled_title)
        )
        val defaultTitle = initialState.initialTitle

        val scroll = ScrollView(this)
        val layout = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dpToPx(16), dpToPx(16), dpToPx(16), dpToPx(16))
        }
        scroll.addView(layout)

        fun makeFieldLabel(text: String, topMarginDp: Int = 0): TextView {
            return TextView(this).apply {
                this.text = text
                setTextSize(TypedValue.COMPLEX_UNIT_SP, 12f)
                typeface = Typeface.DEFAULT
                setTextColor(theme.mutedText)
                setPadding(dpToPx(4), dpToPx(topMarginDp), 0, dpToPx(4))
            }
        }

        val targetOptions = PublishTargetType.values().map { getString(it.labelResId) }
        val targetSpinner = Spinner(this).apply {
            adapter = makeThemedSpinnerAdapter(targetOptions, theme)
            styleThemedSpinner(this, theme)
            setSelection(initialState.initialTargetIndex.coerceIn(0, targetOptions.lastIndex))
        }

        val titleInput = EditText(this).apply {
            hint = getString(R.string.publish_post_title_hint)
            setText(defaultTitle)
            styleThemedInput(this, theme)
        }

        val notionParentContainer = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            visibility = View.GONE
        }
        val notionParentLabel = makeFieldLabel(getString(R.string.publish_notion_parent_label), topMarginDp = 8)
        val notionParentSpinner = Spinner(this).apply {
            styleThemedSpinner(this, theme)
        }
        notionParentContainer.addView(notionParentLabel)
        notionParentContainer.addView(notionParentSpinner)

        var notionParentPages: List<NotionPageSummary> = emptyList()
        var notionParentLoadedToken: String? = null
        var selectedNotionParentId: String = PublishManager.normalizeNotionPageId(EditorSettings.notionParentPageId)

        fun populateNotionParentSpinner(pages: List<NotionPageSummary>, fallbackLabel: String? = null) {
            val orderedPages = PublishManager.sortNotionPagesAsTree(pages)
            notionParentPages = orderedPages
            val items = if (orderedPages.isNotEmpty()) {
                orderedPages.map { PublishManager.formatNotionPageTreeLabel(it, includeDate = false) }
            } else {
                listOf(
                    fallbackLabel ?: if (selectedNotionParentId.isNotEmpty()) {
                        getString(R.string.publish_notion_parent_default, selectedNotionParentId.take(8))
                    } else {
                        getString(R.string.publish_notion_parent_not_set)
                    }
                )
            }
            notionParentSpinner.adapter = makeThemedSpinnerAdapter(items, theme)
            if (orderedPages.isNotEmpty()) {
                val matchIdx = orderedPages.indexOfFirst {
                    PublishManager.normalizeNotionPageId(it.id) == selectedNotionParentId
                }
                val targetIdx = if (matchIdx >= 0) matchIdx else 0
                notionParentSpinner.setSelection(targetIdx)
                selectedNotionParentId = PublishManager.normalizeNotionPageId(orderedPages[targetIdx].id)
            }
        }

        notionParentSpinner.onItemSelectedListener = object : AdapterView.OnItemSelectedListener {
            override fun onItemSelected(parent: AdapterView<*>?, view: View?, position: Int, id: Long) {
                notionParentPages.getOrNull(position)?.let { chosen ->
                    selectedNotionParentId = PublishManager.normalizeNotionPageId(chosen.id)
                }
            }
            override fun onNothingSelected(parent: AdapterView<*>?) {}
        }

        val notionModeGroup = RadioGroup(this).apply {
            orientation = RadioGroup.VERTICAL
            setPadding(0, dpToPx(4), 0, dpToPx(8))
        }
        val rbNotionUpdate = RadioButton(this).apply {
            id = View.generateViewId()
            text = getString(R.string.publish_notion_mode_update)
            isChecked = true
            styleThemedRadioButton(this, theme)
        }
        val rbNotionCreateNew = RadioButton(this).apply {
            id = View.generateViewId()
            text = getString(R.string.publish_notion_mode_new)
            styleThemedRadioButton(this, theme)
        }
        notionModeGroup.addView(rbNotionUpdate)
        notionModeGroup.addView(rbNotionCreateNew)

        val statusGroup = RadioGroup(this).apply {
            orientation = RadioGroup.HORIZONTAL
            setPadding(0, dpToPx(4), 0, dpToPx(8))
        }
        val rbDraft = RadioButton(this).apply {
            id = View.generateViewId()
            text = getString(R.string.publish_mode_draft)
            isChecked = true
            styleThemedRadioButton(this, theme)
            setPadding(0, 0, dpToPx(16), 0)
        }
        val rbPublish = RadioButton(this).apply {
            id = View.generateViewId()
            text = getString(R.string.publish_mode_publish)
            styleThemedRadioButton(this, theme)
        }
        statusGroup.addView(rbDraft)
        statusGroup.addView(rbPublish)

        val imgCount = MarkdownConverter.extractImages(tab.lines.joinToString("\n")).size
        val infoTv = TextView(this).apply {
            text = getString(R.string.publish_detected_images, imgCount)
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 12f)
            typeface = Typeface.DEFAULT
            setTextColor(theme.infoText)
            setPadding(dpToPx(12), dpToPx(12), dpToPx(12), dpToPx(12))
            background = GradientDrawable().apply {
                setColor(theme.surfaceBg)
                cornerRadius = dpToPx(8).toFloat()
                setStroke(dpToPx(1), theme.chromeBorder)
            }
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            ).apply {
                topMargin = dpToPx(4)
                bottomMargin = dpToPx(12)
            }
        }

        val progressTv = TextView(this).apply {
            text = ""
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 12f)
            typeface = Typeface.DEFAULT
            setTextColor(theme.successText)
            setLineSpacing(0f, 1.25f)
        }

        val btnRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            ).apply {
                bottomMargin = dpToPx(12)
            }
        }
        val btnAccountCfg = makeThemedSecondaryButton(
            getString(R.string.publish_btn_account_token),
            theme
        ) {}.apply {
            layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f).apply {
                marginEnd = dpToPx(4)
            }
        }
        val btnTestConn = makeThemedSecondaryButton(
            getString(R.string.publish_btn_test_wp),
            theme
        ) {}.apply {
            layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f).apply {
                marginStart = dpToPx(4)
            }
        }
        btnRow.addView(btnAccountCfg)
        btnRow.addView(btnTestConn)

        val logScroll = ScrollView(this).apply {
            setPadding(dpToPx(12), dpToPx(12), dpToPx(12), dpToPx(12))
            background = GradientDrawable().apply {
                setColor(theme.surfaceBg)
                cornerRadius = dpToPx(8).toFloat()
                setStroke(dpToPx(1), theme.chromeBorder)
            }
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                dpToPx(96)
            )
        }
        logScroll.addView(progressTv)

        layout.addView(makeFieldLabel(getString(R.string.publish_target_platform_label)))
        layout.addView(targetSpinner)
        layout.addView(makeFieldLabel(getString(R.string.publish_post_title_hint), topMarginDp = 8))
        layout.addView(titleInput)
        layout.addView(notionParentContainer)
        layout.addView(notionModeGroup)
        layout.addView(statusGroup)
        layout.addView(infoTv)
        layout.addView(btnRow)
        layout.addView(logScroll)

        val (dialogShell, btnClose, btnRun) = makeThemedDialogShell(
            title = getString(R.string.publish_dialog_title, tab.title),
            bodyView = scroll,
            negativeText = getString(R.string.btn_close),
            positiveText = getString(R.string.publish_btn_execute),
            theme = theme
        )
        val dialog = android.app.Dialog(this).apply {
            requestWindowFeature(android.view.Window.FEATURE_NO_TITLE)
            setContentView(dialogShell)
        }
        btnClose.setOnClickListener { dialog.dismiss() }

        fun loadNotionParentPagesIfNeeded(force: Boolean = false) {
            val token = EditorSettings.notionToken.trim()
            if (token.isEmpty()) {
                notionParentLoadedToken = null
                populateNotionParentSpinner(emptyList(), getString(R.string.publish_notion_parent_not_set))
                return
            }
            if (!force && notionParentLoadedToken == token && notionParentPages.isNotEmpty()) {
                return
            }
            populateNotionParentSpinner(emptyList(), getString(R.string.msg_notion_loading_pages))
            lifecycleScope.launch(Dispatchers.IO) {
                val res = PublishManager.listNotionPages(token, context = this@MainActivity)
                withContext(Dispatchers.Main) {
                    if (isFinishing || isDestroyed) return@withContext
                    if (res.success && !res.data.isNullOrEmpty()) {
                        notionParentLoadedToken = token
                        populateNotionParentSpinner(res.data)
                    } else {
                        populateNotionParentSpinner(emptyList())
                    }
                }
            }
        }

        btnAccountCfg.setOnClickListener {
            showPublishAccountsDialog {
                selectedNotionParentId = PublishManager.normalizeNotionPageId(EditorSettings.notionParentPageId)
                val currentTarget = PublishTargetType.values().getOrNull(targetSpinner.selectedItemPosition)
                if (currentTarget == PublishTargetType.NOTION) {
                    loadNotionParentPagesIfNeeded(force = true)
                }
            }
        }

        fun updateActionButtonsForTarget(pos: Int) {
            val targetType = PublishTargetType.values().getOrNull(pos) ?: PublishTargetType.WORDPRESS
            statusGroup.visibility = if (targetType == PublishTargetType.WORDPRESS) View.VISIBLE else View.GONE
            val showNotionMode = targetType == PublishTargetType.NOTION && !tab.notionPageId.isNullOrBlank()
            notionModeGroup.visibility = if (showNotionMode) View.VISIBLE else View.GONE
            notionParentContainer.visibility = if (targetType == PublishTargetType.NOTION) View.VISIBLE else View.GONE
            if (targetType == PublishTargetType.NOTION) {
                loadNotionParentPagesIfNeeded(force = false)
            }
            when (targetType) {
                PublishTargetType.WORDPRESS -> {
                    btnAccountCfg.text = getString(R.string.publish_btn_account_wp)
                    btnTestConn.text = getString(R.string.publish_btn_test_wp)
                }
                PublishTargetType.GITHUB -> {
                    btnAccountCfg.text = getString(R.string.publish_btn_account_token)
                    btnTestConn.text = getString(R.string.publish_btn_test_github)
                }
                PublishTargetType.NOTION -> {
                    btnAccountCfg.text = getString(R.string.publish_btn_account_token)
                    btnTestConn.text = getString(R.string.publish_btn_test_notion)
                }
            }
        }
        updateActionButtonsForTarget(targetSpinner.selectedItemPosition)
        targetSpinner.onItemSelectedListener = object : android.widget.AdapterView.OnItemSelectedListener {
            override fun onItemSelected(parent: android.widget.AdapterView<*>?, view: View?, position: Int, id: Long) {
                updateActionButtonsForTarget(position)
            }
            override fun onNothingSelected(parent: android.widget.AdapterView<*>?) {}
        }

        btnTestConn.setOnClickListener {
            val targetType = PublishTargetType.values().getOrNull(targetSpinner.selectedItemPosition) ?: PublishTargetType.WORDPRESS
            btnTestConn.isEnabled = false
            btnTestConn.alpha = 0.5f
            progressTv.setTextColor(theme.infoText)
            progressTv.text = when (targetType) {
                PublishTargetType.WORDPRESS -> getString(R.string.publish_testing_wp)
                PublishTargetType.GITHUB -> getString(R.string.publish_testing_github)
                PublishTargetType.NOTION -> getString(R.string.publish_testing_notion)
            }
            lifecycleScope.launch(Dispatchers.IO) {
                val res = when (targetType) {
                    PublishTargetType.WORDPRESS -> PublishManager.testWordPressConnection(this@MainActivity)
                    PublishTargetType.GITHUB -> PublishManager.testGitHubConnection(this@MainActivity)
                    PublishTargetType.NOTION -> PublishManager.testNotionConnection(this@MainActivity)
                }
                withContext(Dispatchers.Main) {
                    btnTestConn.isEnabled = true
                    btnTestConn.alpha = 1f
                    progressTv.setTextColor(if (res.success) theme.successText else theme.errorText)
                    progressTv.text = res.message
                    if (!res.success && !isFinishing && !isDestroyed) {
                        if (targetType == PublishTargetType.NOTION && res.message.contains("HTTP 401")) {
                            AlertDialog.Builder(this@MainActivity)
                                .setTitle(getString(R.string.dialog_notion_auth_error_title))
                                .setMessage(getString(R.string.msg_notion_error_401))
                                .setPositiveButton(getString(R.string.btn_ok), null)
                                .showManaged()
                        } else {
                            showSmartNotification(res.message, isLongError = true)
                        }
                    }
                }
            }
        }

        btnRun.setOnClickListener {
            val targetType = PublishTargetType.values()[targetSpinner.selectedItemPosition]
            lastPublishTargetIdx = targetSpinner.selectedItemPosition
            val postTitle = titleInput.text.toString().trim().ifEmpty { defaultTitle }
            val isDraft = rbDraft.isChecked
            val overwriteNotion = targetType == PublishTargetType.NOTION &&
                !tab.notionPageId.isNullOrBlank() &&
                rbNotionUpdate.isChecked
            editorView.saveToActiveTab()
            val rawMd = tab.lines.joinToString("\n")

            btnRun.isEnabled = false
            btnRun.alpha = 0.5f
            progressTv.setTextColor(theme.infoText)
            progressTv.text = getString(R.string.publish_preparing)

            val effectiveParentId = notionParentPages.getOrNull(notionParentSpinner.selectedItemPosition)
                ?.let { PublishManager.normalizeNotionPageId(it.id) }
                ?.ifEmpty { null }
                ?: selectedNotionParentId.ifEmpty { null }

            lifecycleScope.launch(Dispatchers.IO) {
                val outcome = PublishManager.publish(
                    this@MainActivity,
                    PublishRequest(
                        target = targetType,
                        title = postTitle,
                        rawMarkdown = rawMd,
                        originalFileName = tab.title,
                        isDraft = isDraft,
                        webDavFileUrl = tab.webDavUrl,
                        remoteGitHubPath = tab.remoteGitHubPath,
                        notionPageId = tab.notionPageId,
                        overwriteExistingNotionPage = overwriteNotion,
                        notionParentPageIdOverride = effectiveParentId
                    )
                ) { msg ->
                    runOnUiThread { progressTv.text = msg }
                }

                withContext(Dispatchers.Main) {
                    btnRun.isEnabled = true
                    btnRun.alpha = 1f
                    if (outcome.success) {
                        if (targetType == PublishTargetType.NOTION) {
                            val currentLang = if (tabs.getOrNull(currentTabIndex) === tab) {
                                editorView.getSyntaxLanguage()
                            } else {
                                tab.syntaxLangOverride ?: SyntaxHighlighter.detectLanguage(tab.title, tab.lines.firstOrNull { it.isNotBlank() } ?: "")
                            }
                            applyPostNotionPublishMetadata(
                                tab = tab,
                                publishedPageId = outcome.notionPageId,
                                publishedTitle = postTitle,
                                currentLang = currentLang
                            )
                            if (tab.uri == null && tab.webDavUrl == null && tab.remoteGitHubPath == null) {
                                tab.isModified = false
                            }
                            if (tabs.getOrNull(currentTabIndex) === tab) {
                                editorView.refreshLanguageDetection()
                                editorView.invalidate()
                            }
                            rebuildTabBar()
                            updateInteractiveStatusBar()
                            saveOpenTabsState()
                            dialogShell.findViewWithTag<TextView>("dialog_shell_title")?.text =
                                getString(R.string.publish_dialog_title, tab.title)
                            rbNotionUpdate.isChecked = true
                            notionParentLoadedToken = null
                            updateActionButtonsForTarget(targetSpinner.selectedItemPosition)
                            if (::fileExplorerSidebar.isInitialized) {
                                val savedPageId = outcome.notionPageId ?: tab.notionPageId
                                val savedParentId = if (overwriteNotion) {
                                    null
                                } else {
                                    effectiveParentId ?: EditorSettings.notionParentPageId
                                }
                                if (!savedPageId.isNullOrBlank()) {
                                    fileExplorerSidebar.notifyNotionPageSaved(savedPageId, postTitle, savedParentId)
                                } else {
                                    fileExplorerSidebar.scheduleNotionRefresh()
                                }
                            }
                        }
                        progressTv.setTextColor(theme.successText)
                        progressTv.text = outcome.message
                        if (!outcome.publishedUrl.isNullOrEmpty()) {
                            val cm = getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
                            cm.setPrimaryClip(ClipData.newPlainText("Published URL", outcome.publishedUrl))
                            showSmartNotification(getString(R.string.toast_publish_url_copied), isLongError = false)
                        } else {
                            showSmartNotification(outcome.message, isLongError = false)
                        }
                    } else {
                        progressTv.setTextColor(theme.errorText)
                        progressTv.text = outcome.message
                        showSmartNotification(outcome.message, isLongError = true)
                    }
                }
            }
        }

        registerAndShowManagedDialog(dialog)
        configureThemedDialogWindow(dialog)
    }

    private fun showRemoteStoragePickerDialog(isSaveMode: Boolean) {
        if (!isSaveMode) {
            val sources = arrayOf(
                getString(R.string.explorer_tab_webdav),
                getString(R.string.import_source_github),
                getString(R.string.import_source_notion)
            )
            AlertDialog.Builder(this)
                .setTitle(getString(R.string.dialog_remote_open_title))
                .setItems(sources) { _, which ->
                    when (which) {
                        0 -> showWebDavBrowserDialog(isSaveMode = false)
                        1 -> openGitHubImportBrowser(null)
                        2 -> openNotionImportBrowser()
                    }
                }
                .setNeutralButton(getString(R.string.btn_publish_settings)) { _, _ ->
                    showPublishAccountsDialog()
                }
                .setNegativeButton(getString(R.string.btn_cancel), null)
                .showManaged()
        } else {
            val targets = arrayOf(
                getString(R.string.explorer_tab_webdav),
                getString(R.string.import_source_github),
                getString(R.string.import_source_notion),
                getString(R.string.remote_source_local)
            )
            AlertDialog.Builder(this)
                .setTitle(getString(R.string.dialog_remote_save_title))
                .setItems(targets) { _, which ->
                    val mode = when (which) {
                        0 -> FileExplorerSidebar.Mode.WEBDAV
                        1 -> FileExplorerSidebar.Mode.GITHUB
                        2 -> FileExplorerSidebar.Mode.NOTION
                        else -> FileExplorerSidebar.Mode.SAF
                    }
                    requestSaveCurrentTabToStorage(mode)
                }
                .setNeutralButton(getString(R.string.btn_publish_settings)) { _, _ ->
                    showPublishAccountsDialog()
                }
                .setNegativeButton(getString(R.string.btn_cancel), null)
                .showManaged()
        }
    }

    private fun storageModeDisplayName(mode: FileExplorerSidebar.Mode?): String = when (mode) {
        FileExplorerSidebar.Mode.SAF -> getString(R.string.explorer_tab_local)
        FileExplorerSidebar.Mode.WEBDAV -> getString(R.string.explorer_tab_webdav)
        FileExplorerSidebar.Mode.GITHUB -> getString(R.string.explorer_tab_github)
        FileExplorerSidebar.Mode.NOTION -> getString(R.string.explorer_tab_notion)
        null -> getString(R.string.storage_source_unsaved)
    }

    private fun requestSaveCurrentTabToStorage(targetMode: FileExplorerSidebar.Mode) {
        val tab = tabs.getOrNull(currentTabIndex)
        if (tab == null) {
            Toast.makeText(this, getString(R.string.toast_no_open_tab_to_upload), Toast.LENGTH_SHORT).show()
            return
        }
        editorView.saveToActiveTab()
        if (shouldConfirmCrossStorageSave(tab, targetMode)) {
            val sourceLabel = storageModeDisplayName(getTabSourceMode(tab))
            val targetLabel = storageModeDisplayName(targetMode)
            AlertDialog.Builder(this)
                .setTitle(getString(R.string.dialog_cross_storage_save_title))
                .setMessage(getString(R.string.dialog_cross_storage_save_msg, tab.title, sourceLabel, targetLabel))
                .setPositiveButton(getString(R.string.btn_save)) { _, _ ->
                    executeSaveCurrentTabToStorage(tab, targetMode)
                }
                .setNegativeButton(getString(R.string.btn_cancel), null)
                .showManaged()
        } else {
            executeSaveCurrentTabToStorage(tab, targetMode)
        }
    }

    private fun executeSaveCurrentTabToStorage(tab: TabSession, targetMode: FileExplorerSidebar.Mode) {
        when (targetMode) {
            FileExplorerSidebar.Mode.SAF -> {
                if (tab.uri != null) {
                    saveCurrentTabToUri(tab.uri!!)
                } else {
                    launchSaveAsPicker(tab.title)
                }
            }
            FileExplorerSidebar.Mode.WEBDAV -> {
                val sidebarDir = if (::fileExplorerSidebar.isInitialized) {
                    fileExplorerSidebar.getCurrentWebDavDirUrl().ifBlank { null }
                } else null
                showWebDavBrowserDialog(isSaveMode = true, initialDirOverride = sidebarDir)
            }
            FileExplorerSidebar.Mode.GITHUB -> {
                if (!FileExplorerSidebar.isGitHubConfigured(EditorSettings.ghOwnerRepo, EditorSettings.ghToken)) {
                    Toast.makeText(this, getString(R.string.toast_github_not_configured), Toast.LENGTH_SHORT).show()
                    showPublishAccountsDialog { fileExplorerSidebar.refresh() }
                    return
                }
                val sourceMode = getTabSourceMode(tab)
                val defaultDir = if (::fileExplorerSidebar.isInitialized) {
                    fileExplorerSidebar.getCurrentGitHubDirPath().trim('/')
                } else ""
                val defaultPath = if (sourceMode == FileExplorerSidebar.Mode.GITHUB && !tab.remoteGitHubPath.isNullOrBlank()) {
                    tab.remoteGitHubPath!!.trim('/')
                } else if (defaultDir.isNotEmpty()) {
                    "$defaultDir/${tab.title}"
                } else {
                    tab.title
                }
                val input = EditText(this).apply {
                    hint = getString(R.string.hint_github_save_path)
                    setText(defaultPath)
                    setSelection(text.length)
                    isSingleLine = true
                }
                val pad = (20 * resources.displayMetrics.density).toInt()
                val wrapper = FrameLayout(this).apply {
                    setPadding(pad, pad / 2, pad, 0)
                    addView(input)
                }
                AlertDialog.Builder(this)
                    .setTitle(getString(R.string.dialog_github_save_path_title))
                    .setView(wrapper)
                    .setPositiveButton(getString(R.string.btn_save)) { _, _ ->
                        val path = input.text.toString().trim().trim('/')
                        if (path.isEmpty()) {
                            Toast.makeText(this, getString(R.string.toast_enter_filename), Toast.LENGTH_SHORT).show()
                            return@setPositiveButton
                        }
                        val shouldBind = (sourceMode == null || sourceMode == FileExplorerSidebar.Mode.GITHUB)
                        saveCurrentTabToGitHub(tab, path, bindSource = shouldBind) {
                            fileExplorerSidebar.refresh()
                        }
                    }
                    .setNegativeButton(getString(R.string.btn_cancel), null)
                    .showManaged()
            }
            FileExplorerSidebar.Mode.NOTION -> {
                if (!FileExplorerSidebar.isNotionConfigured(EditorSettings.notionToken)) {
                    Toast.makeText(this, getString(R.string.toast_notion_not_configured), Toast.LENGTH_SHORT).show()
                    showPublishAccountsDialog { fileExplorerSidebar.refresh() }
                    return
                }
                val sourceMode = getTabSourceMode(tab)
                if (sourceMode == FileExplorerSidebar.Mode.NOTION && !tab.notionPageId.isNullOrBlank()) {
                    saveCurrentTabToNotion(tab, tab.notionPageId!!)
                    return
                }
                val defaultTitle = MarkdownConverter.extractTitle(
                    tab.lines,
                    tab.title,
                    getString(R.string.doc_untitled_title)
                )
                val input = EditText(this).apply {
                    hint = getString(R.string.publish_post_title_hint)
                    setText(defaultTitle)
                    setSelection(text.length)
                    isSingleLine = true
                }
                val pad = (20 * resources.displayMetrics.density).toInt()
                val wrapper = FrameLayout(this).apply {
                    setPadding(pad, pad / 2, pad, 0)
                    addView(input)
                }
                AlertDialog.Builder(this)
                    .setTitle(getString(R.string.dialog_notion_save_title))
                    .setView(wrapper)
                    .setPositiveButton(getString(R.string.btn_save)) { _, _ ->
                        val title = input.text.toString().trim().ifEmpty { defaultTitle }
                        val shouldBind = (sourceMode == null)
                        saveCurrentTabAsNewNotionPage(tab, title, bindSource = shouldBind)
                    }
                    .setNegativeButton(getString(R.string.btn_cancel), null)
                    .showManaged()
            }
        }
    }

    private fun saveCurrentTabAsNewNotionPage(
        tab: TabSession,
        pageTitle: String,
        bindSource: Boolean,
        onSuccess: (() -> Unit)? = null
    ) {
        statusText.text = getString(R.string.status_saving_notion)
        val rawMd = tab.lines.joinToString("\n")
        val loadingDialog = showLoadingProgressDialog(getString(R.string.status_saving_notion))
        lifecycleScope.launch(Dispatchers.IO) {
            val outcome = PublishManager.publish(
                this@MainActivity,
                PublishRequest(
                    target = PublishTargetType.NOTION,
                    title = pageTitle,
                    rawMarkdown = rawMd,
                    originalFileName = tab.title,
                    isDraft = false,
                    webDavFileUrl = tab.webDavUrl,
                    overwriteExistingNotionPage = false
                )
            ) {}
            withContext(Dispatchers.Main) {
                dismissDialogSafely(loadingDialog)
                if (isFinishing || isDestroyed) return@withContext
                if (outcome.success) {
                    if (bindSource) {
                        val currentLang = if (tabs.getOrNull(currentTabIndex) === tab) {
                            editorView.getSyntaxLanguage()
                        } else {
                            tab.syntaxLangOverride ?: SyntaxHighlighter.detectLanguage(
                                tab.title,
                                tab.lines.firstOrNull { it.isNotBlank() } ?: ""
                            )
                        }
                        applyPostNotionPublishMetadata(tab, outcome.notionPageId, pageTitle, currentLang)
                        tab.isModified = false
                        if (tabs.getOrNull(currentTabIndex) === tab) {
                            editorView.refreshLanguageDetection()
                            editorView.invalidate()
                        }
                        saveOpenTabsState()
                        rebuildTabBar()
                        updateInteractiveStatusBar()
                    }
                    if (::fileExplorerSidebar.isInitialized) {
                        val savedPageId = outcome.notionPageId
                        val parentId = PublishManager.normalizeNotionPageId(EditorSettings.notionParentPageId).ifEmpty { null }
                        if (!savedPageId.isNullOrBlank()) {
                            fileExplorerSidebar.notifyNotionPageSaved(savedPageId, pageTitle, parentId)
                        } else {
                            fileExplorerSidebar.scheduleNotionRefresh()
                        }
                    }
                    statusText.text = getString(R.string.status_saved_notion)
                    Toast.makeText(
                        this@MainActivity,
                        getString(R.string.toast_notion_save_success, pageTitle),
                        Toast.LENGTH_SHORT
                    ).show()
                    onSuccess?.invoke()
                } else {
                    statusText.text = getString(R.string.status_save_failed_short)
                    showSmartNotification(
                        getString(R.string.toast_save_failed, outcome.message),
                        isLongError = true
                    )
                }
            }
        }
    }

    private fun showRenameSafFileDialog(uri: Uri, currentName: String) {
        val input = EditText(this).apply {
            hint = getString(R.string.hint_remote_new_name)
            setText(currentName)
            setSelection(currentName.length)
            isSingleLine = true
        }
        val pad = (20 * resources.displayMetrics.density).toInt()
        val wrapper = FrameLayout(this).apply {
            setPadding(pad, pad / 2, pad, 0)
            addView(input)
        }
        AlertDialog.Builder(this)
            .setTitle(getString(R.string.dialog_remote_rename_title))
            .setView(wrapper)
            .setPositiveButton(getString(R.string.btn_apply)) { _, _ ->
                val newName = input.text.toString().trim()
                if (newName.isEmpty() || newName.contains('/') || newName.contains('\\')) {
                    Toast.makeText(this, getString(R.string.err_invalid_remote_name), Toast.LENGTH_SHORT).show()
                    return@setPositiveButton
                }
                if (newName == currentName) return@setPositiveButton
                val loadingDialog = showLoadingProgressDialog(getString(R.string.msg_remote_renaming))
                lifecycleScope.launch(Dispatchers.IO) {
                    try {
                        val renamedUri = DocumentsContract.renameDocument(contentResolver, uri, newName)
                            ?: throw IllegalStateException(getString(R.string.err_unknown))
                        withContext(Dispatchers.Main) {
                            dismissDialogSafely(loadingDialog)
                            if (isFinishing || isDestroyed) return@withContext
                            val oldUriStr = uri.toString()
                            for (tab in tabs) {
                                if (tab.uri?.toString() == oldUriStr) {
                                    tab.uri = renamedUri
                                    tab.title = newName
                                    tab.syntaxLangOverride = null
                                }
                            }
                            if (tabs.getOrNull(currentTabIndex)?.uri?.toString() == renamedUri.toString()) {
                                editorView.refreshLanguageDetection()
                                editorView.invalidate()
                            }
                            rebuildTabBar()
                            updateInteractiveStatusBar()
                            saveOpenTabsState()
                            fileExplorerSidebar.refresh()
                            Toast.makeText(
                                this@MainActivity,
                                getString(R.string.toast_remote_rename_success, newName),
                                Toast.LENGTH_SHORT
                            ).show()
                        }
                    } catch (e: Exception) {
                        withContext(Dispatchers.Main) {
                            dismissDialogSafely(loadingDialog)
                            if (isFinishing || isDestroyed) return@withContext
                            showSmartNotification(
                                getString(R.string.toast_remote_rename_failed, e.message ?: getString(R.string.err_unknown)),
                                isLongError = true
                            )
                        }
                    }
                }
            }
            .setNegativeButton(getString(R.string.btn_cancel), null)
            .showManaged()
    }

    private fun confirmDeleteSafFile(uri: Uri, name: String) {
        AlertDialog.Builder(this)
            .setTitle(getString(R.string.dialog_remote_delete_title))
            .setMessage(getString(R.string.dialog_remote_delete_msg, name))
            .setPositiveButton(getString(R.string.explorer_action_delete)) { _, _ ->
                val loadingDialog = showLoadingProgressDialog(getString(R.string.msg_remote_deleting))
                lifecycleScope.launch(Dispatchers.IO) {
                    try {
                        val deleted = DocumentsContract.deleteDocument(contentResolver, uri)
                        if (!deleted) {
                            throw IllegalStateException(getString(R.string.err_unknown))
                        }
                        withContext(Dispatchers.Main) {
                            dismissDialogSafely(loadingDialog)
                            if (isFinishing || isDestroyed) return@withContext
                            val oldUriStr = uri.toString()
                            for (tab in tabs) {
                                if (tab.uri?.toString() == oldUriStr) {
                                    tab.uri = null
                                    tab.isModified = true
                                }
                            }
                            rebuildTabBar()
                            saveOpenTabsState()
                            fileExplorerSidebar.refresh()
                            Toast.makeText(
                                this@MainActivity,
                                getString(R.string.toast_remote_delete_success, name),
                                Toast.LENGTH_SHORT
                            ).show()
                        }
                    } catch (e: Exception) {
                        withContext(Dispatchers.Main) {
                            dismissDialogSafely(loadingDialog)
                            if (isFinishing || isDestroyed) return@withContext
                            showSmartNotification(
                                getString(R.string.toast_remote_delete_failed, e.message ?: getString(R.string.err_unknown)),
                                isLongError = true
                            )
                        }
                    }
                }
            }
            .setNegativeButton(getString(R.string.btn_cancel), null)
            .showManaged()
    }

    private fun showRenameWebDavFileDialog(fileUrl: String, currentName: String) {
        val input = EditText(this).apply {
            hint = getString(R.string.hint_remote_new_name)
            setText(currentName)
            setSelection(currentName.length)
            isSingleLine = true
        }
        val pad = (20 * resources.displayMetrics.density).toInt()
        val wrapper = FrameLayout(this).apply {
            setPadding(pad, pad / 2, pad, 0)
            addView(input)
        }
        AlertDialog.Builder(this)
            .setTitle(getString(R.string.dialog_remote_rename_title))
            .setView(wrapper)
            .setPositiveButton(getString(R.string.btn_apply)) { _, _ ->
                val newName = input.text.toString().trim()
                if (newName.isEmpty() || newName.contains('/') || newName.contains('\\')) {
                    Toast.makeText(this, getString(R.string.err_invalid_remote_name), Toast.LENGTH_SHORT).show()
                    return@setPositiveButton
                }
                if (newName == currentName) return@setPositiveButton
                val loadingDialog = showLoadingProgressDialog(getString(R.string.msg_remote_renaming))
                lifecycleScope.launch(Dispatchers.IO) {
                    try {
                        val destUrl = WebDavClient.renameResource(
                            sourceUrl = fileUrl,
                            newName = newName,
                            username = EditorSettings.webDavUsername,
                            password = EditorSettings.webDavPassword,
                            context = this@MainActivity
                        )
                        withContext(Dispatchers.Main) {
                            dismissDialogSafely(loadingDialog)
                            if (isFinishing || isDestroyed) return@withContext
                            for (tab in tabs) {
                                if (tab.webDavUrl == fileUrl) {
                                    tab.webDavUrl = destUrl
                                    tab.title = newName
                                    tab.syntaxLangOverride = null
                                }
                            }
                            if (tabs.getOrNull(currentTabIndex)?.webDavUrl == destUrl) {
                                editorView.refreshLanguageDetection()
                                editorView.invalidate()
                            }
                            rebuildTabBar()
                            updateInteractiveStatusBar()
                            saveOpenTabsState()
                            fileExplorerSidebar.refresh()
                            Toast.makeText(
                                this@MainActivity,
                                getString(R.string.toast_remote_rename_success, newName),
                                Toast.LENGTH_SHORT
                            ).show()
                        }
                    } catch (e: Exception) {
                        withContext(Dispatchers.Main) {
                            dismissDialogSafely(loadingDialog)
                            if (isFinishing || isDestroyed) return@withContext
                            showSmartNotification(
                                getString(R.string.toast_remote_rename_failed, e.message ?: getString(R.string.err_unknown)),
                                isLongError = true
                            )
                        }
                    }
                }
            }
            .setNegativeButton(getString(R.string.btn_cancel), null)
            .showManaged()
    }

    private fun confirmDeleteWebDavFile(fileUrl: String, name: String) {
        AlertDialog.Builder(this)
            .setTitle(getString(R.string.dialog_remote_delete_title))
            .setMessage(getString(R.string.dialog_remote_delete_msg, name))
            .setPositiveButton(getString(R.string.explorer_action_delete)) { _, _ ->
                val loadingDialog = showLoadingProgressDialog(getString(R.string.msg_remote_deleting))
                lifecycleScope.launch(Dispatchers.IO) {
                    try {
                        WebDavClient.deleteResource(
                            resourceUrl = fileUrl,
                            username = EditorSettings.webDavUsername,
                            password = EditorSettings.webDavPassword,
                            context = this@MainActivity
                        )
                        withContext(Dispatchers.Main) {
                            dismissDialogSafely(loadingDialog)
                            if (isFinishing || isDestroyed) return@withContext
                            for (tab in tabs) {
                                if (tab.webDavUrl == fileUrl) {
                                    tab.webDavUrl = null
                                    tab.isModified = true
                                }
                            }
                            rebuildTabBar()
                            saveOpenTabsState()
                            fileExplorerSidebar.refresh()
                            Toast.makeText(
                                this@MainActivity,
                                getString(R.string.toast_remote_delete_success, name),
                                Toast.LENGTH_SHORT
                            ).show()
                        }
                    } catch (e: Exception) {
                        withContext(Dispatchers.Main) {
                            dismissDialogSafely(loadingDialog)
                            if (isFinishing || isDestroyed) return@withContext
                            showSmartNotification(
                                getString(R.string.toast_remote_delete_failed, e.message ?: getString(R.string.err_unknown)),
                                isLongError = true
                            )
                        }
                    }
                }
            }
            .setNegativeButton(getString(R.string.btn_cancel), null)
            .showManaged()
    }

    private fun showRenameGitHubFileDialog(item: GitHubContentItem) {
        val input = EditText(this).apply {
            hint = getString(R.string.hint_remote_new_name)
            setText(item.name)
            setSelection(item.name.length)
            isSingleLine = true
        }
        val pad = (20 * resources.displayMetrics.density).toInt()
        val wrapper = FrameLayout(this).apply {
            setPadding(pad, pad / 2, pad, 0)
            addView(input)
        }
        AlertDialog.Builder(this)
            .setTitle(getString(R.string.dialog_remote_rename_title))
            .setView(wrapper)
            .setPositiveButton(getString(R.string.btn_apply)) { _, _ ->
                val newName = input.text.toString().trim()
                if (newName.isEmpty() || newName.contains('/') || newName.contains('\\')) {
                    Toast.makeText(this, getString(R.string.err_invalid_remote_name), Toast.LENGTH_SHORT).show()
                    return@setPositiveButton
                }
                if (newName == item.name) return@setPositiveButton
                val loadingDialog = showLoadingProgressDialog(getString(R.string.msg_remote_renaming))
                lifecycleScope.launch(Dispatchers.IO) {
                    val res = PublishManager.renameGitHubFile(item, newName, this@MainActivity)
                    withContext(Dispatchers.Main) {
                        dismissDialogSafely(loadingDialog)
                        if (isFinishing || isDestroyed) return@withContext
                        if (res.success && res.data != null) {
                            val newPath = res.data
                            val oldNormalized = item.path.trim('/')
                            for (tab in tabs) {
                                if (tab.remoteGitHubPath?.trim('/') == oldNormalized) {
                                    tab.remoteGitHubPath = newPath
                                    tab.title = newName
                                    tab.syntaxLangOverride = null
                                }
                            }
                            if (tabs.getOrNull(currentTabIndex)?.remoteGitHubPath == newPath) {
                                editorView.refreshLanguageDetection()
                                editorView.invalidate()
                            }
                            rebuildTabBar()
                            updateInteractiveStatusBar()
                            saveOpenTabsState()
                            fileExplorerSidebar.refresh()
                            Toast.makeText(
                                this@MainActivity,
                                getString(R.string.toast_remote_rename_success, newName),
                                Toast.LENGTH_SHORT
                            ).show()
                        } else {
                            showSmartNotification(
                                getString(R.string.toast_remote_rename_failed, res.errorMessage ?: getString(R.string.err_unknown)),
                                isLongError = true
                            )
                        }
                    }
                }
            }
            .setNegativeButton(getString(R.string.btn_cancel), null)
            .showManaged()
    }

    private fun confirmDeleteGitHubFile(item: GitHubContentItem) {
        AlertDialog.Builder(this)
            .setTitle(getString(R.string.dialog_remote_delete_title))
            .setMessage(getString(R.string.dialog_remote_delete_msg, item.name))
            .setPositiveButton(getString(R.string.explorer_action_delete)) { _, _ ->
                val loadingDialog = showLoadingProgressDialog(getString(R.string.msg_remote_deleting))
                lifecycleScope.launch(Dispatchers.IO) {
                    val res = PublishManager.deleteGitHubFile(item, this@MainActivity)
                    withContext(Dispatchers.Main) {
                        dismissDialogSafely(loadingDialog)
                        if (isFinishing || isDestroyed) return@withContext
                        if (res.success) {
                            val oldNormalized = item.path.trim('/')
                            for (tab in tabs) {
                                if (tab.remoteGitHubPath?.trim('/') == oldNormalized) {
                                    tab.remoteGitHubPath = null
                                    tab.isModified = true
                                }
                            }
                            rebuildTabBar()
                            saveOpenTabsState()
                            fileExplorerSidebar.refresh()
                            Toast.makeText(
                                this@MainActivity,
                                getString(R.string.toast_remote_delete_success, item.name),
                                Toast.LENGTH_SHORT
                            ).show()
                        } else {
                            showSmartNotification(
                                getString(R.string.toast_remote_delete_failed, res.errorMessage ?: getString(R.string.err_unknown)),
                                isLongError = true
                            )
                        }
                    }
                }
            }
            .setNegativeButton(getString(R.string.btn_cancel), null)
            .showManaged()
    }

    private fun showRenameNotionPageDialog(page: NotionPageSummary) {
        val input = EditText(this).apply {
            hint = getString(R.string.hint_remote_new_name)
            setText(page.title)
            setSelection(page.title.length)
            isSingleLine = true
        }
        val pad = (20 * resources.displayMetrics.density).toInt()
        val wrapper = FrameLayout(this).apply {
            setPadding(pad, pad / 2, pad, 0)
            addView(input)
        }
        AlertDialog.Builder(this)
            .setTitle(getString(R.string.dialog_remote_rename_title))
            .setView(wrapper)
            .setPositiveButton(getString(R.string.btn_apply)) { _, _ ->
                val newTitle = input.text.toString().trim()
                if (newTitle.isEmpty()) {
                    Toast.makeText(this, getString(R.string.err_invalid_remote_name), Toast.LENGTH_SHORT).show()
                    return@setPositiveButton
                }
                if (newTitle == page.title) return@setPositiveButton
                val loadingDialog = showLoadingProgressDialog(getString(R.string.msg_remote_renaming))
                lifecycleScope.launch(Dispatchers.IO) {
                    val res = PublishManager.renameNotionPage(page.id, newTitle, this@MainActivity)
                    withContext(Dispatchers.Main) {
                        dismissDialogSafely(loadingDialog)
                        if (isFinishing || isDestroyed) return@withContext
                        if (res.success) {
                            val normId = PublishManager.normalizeNotionPageId(page.id)
                            val safeBase = newTitle.replace(Regex("""[\\/:*?"<>|]"""), "_").ifEmpty { "notion_page" }
                            val tabTitle = if (safeBase.endsWith(".md", ignoreCase = true)) safeBase else "$safeBase.md"
                            for (tab in tabs) {
                                val tabNorm = tab.notionPageId?.let { PublishManager.normalizeNotionPageId(it) }.orEmpty()
                                if (tabNorm == normId) {
                                    tab.notionTitle = newTitle
                                    tab.title = tabTitle
                                }
                            }
                            rebuildTabBar()
                            saveOpenTabsState()
                            fileExplorerSidebar.notifyNotionPageSaved(page.id, newTitle, page.parentPageId)
                            Toast.makeText(
                                this@MainActivity,
                                getString(R.string.toast_remote_rename_success, newTitle),
                                Toast.LENGTH_SHORT
                            ).show()
                        } else {
                            showSmartNotification(
                                getString(R.string.toast_remote_rename_failed, res.errorMessage ?: getString(R.string.err_unknown)),
                                isLongError = true
                            )
                        }
                    }
                }
            }
            .setNegativeButton(getString(R.string.btn_cancel), null)
            .showManaged()
    }

    private fun confirmDeleteNotionPage(page: NotionPageSummary) {
        AlertDialog.Builder(this)
            .setTitle(getString(R.string.dialog_remote_delete_title))
            .setMessage(getString(R.string.dialog_remote_delete_msg, page.title))
            .setPositiveButton(getString(R.string.explorer_action_delete)) { _, _ ->
                val loadingDialog = showLoadingProgressDialog(getString(R.string.msg_remote_deleting))
                lifecycleScope.launch(Dispatchers.IO) {
                    val res = PublishManager.deleteNotionPage(page.id, this@MainActivity)
                    withContext(Dispatchers.Main) {
                        dismissDialogSafely(loadingDialog)
                        if (isFinishing || isDestroyed) return@withContext
                        if (res.success) {
                            val normId = PublishManager.normalizeNotionPageId(page.id)
                            for (tab in tabs) {
                                val tabNorm = tab.notionPageId?.let { PublishManager.normalizeNotionPageId(it) }.orEmpty()
                                if (tabNorm == normId) {
                                    tab.notionPageId = null
                                    tab.notionTitle = null
                                    tab.isModified = true
                                }
                            }
                            rebuildTabBar()
                            saveOpenTabsState()
                            fileExplorerSidebar.notifyNotionPageDeleted(page.id)
                            Toast.makeText(
                                this@MainActivity,
                                getString(R.string.toast_remote_delete_success, page.title),
                                Toast.LENGTH_SHORT
                            ).show()
                        } else {
                            showSmartNotification(
                                getString(R.string.toast_remote_delete_failed, res.errorMessage ?: getString(R.string.err_unknown)),
                                isLongError = true
                            )
                        }
                    }
                }
            }
            .setNegativeButton(getString(R.string.btn_cancel), null)
            .showManaged()
    }

    private fun showRemoteImportSourceDialog() {
        showRemoteStoragePickerDialog(isSaveMode = false)
    }

    private fun openGitHubImportBrowser(currentPath: String? = null) {
        if (EditorSettings.ghOwnerRepo.trim().isEmpty() || EditorSettings.ghToken.trim().isEmpty()) {
            Toast.makeText(this, getString(R.string.toast_github_not_configured), Toast.LENGTH_SHORT).show()
            showPublishAccountsDialog { openGitHubImportBrowser(currentPath) }
            return
        }
        val loadingDialog = AlertDialog.Builder(this)
            .setMessage(getString(R.string.msg_loading_remote_list))
            .setCancelable(false)
            .show()

        lifecycleScope.launch(Dispatchers.IO) {
            val res = PublishManager.listGitHubContents(currentPath, this@MainActivity)
            withContext(Dispatchers.Main) {
                loadingDialog.dismiss()
                if (!res.success) {
                    showSmartNotification(
                        getString(R.string.toast_import_failed, res.errorMessage ?: getString(R.string.err_unknown)),
                        isLongError = true
                    )
                    return@withContext
                }
                val items = res.data.orEmpty()
                val effectivePath = (currentPath ?: items.firstOrNull()?.path?.substringBeforeLast('/', "") ?: "").trim('/')
                if (items.isEmpty() && effectivePath.isEmpty()) {
                    Toast.makeText(this@MainActivity, getString(R.string.toast_remote_list_empty), Toast.LENGTH_SHORT).show()
                    return@withContext
                }

                val labels = ArrayList<String>()
                val actions = ArrayList<() -> Unit>()
                if (effectivePath.isNotEmpty()) {
                    val parentPath = effectivePath.substringBeforeLast('/', "")
                    labels.add(getString(R.string.import_parent_folder))
                    actions.add { openGitHubImportBrowser(parentPath) }
                }
                for (item in items) {
                    if (item.type == "dir") {
                        labels.add("[DIR] ${item.name}")
                        actions.add { openGitHubImportBrowser(item.path) }
                    } else {
                        labels.add(item.name)
                        actions.add { downloadAndOpenGitHubFile(item) }
                    }
                }
                val titlePath = if (effectivePath.isEmpty()) "/" else "/$effectivePath"
                AlertDialog.Builder(this@MainActivity)
                    .setTitle(getString(R.string.dialog_github_files_title, titlePath))
                    .setItems(labels.toTypedArray()) { _, idx ->
                        actions.getOrNull(idx)?.invoke()
                    }
                    .setNegativeButton(getString(R.string.btn_close), null)
                    .showManaged()
            }
        }
    }

    private fun downloadAndOpenGitHubFile(item: GitHubContentItem) {
        val dup = checkDuplicateGitHubPath(tabs, item.path)
        when (dup.action) {
            DuplicateOpenAction.SWITCH_EXISTING -> {
                switchToTab(dup.existingIndex)
                editorView.requestFocus()
                Toast.makeText(this, getString(R.string.toast_switched_existing_tab), Toast.LENGTH_SHORT).show()
                return
            }
            DuplicateOpenAction.PROMPT_MODIFIED -> {
                AlertDialog.Builder(this)
                    .setTitle(getString(R.string.dialog_duplicate_modified_title))
                    .setMessage(getString(R.string.dialog_duplicate_modified_msg, item.name))
                    .setPositiveButton(getString(R.string.btn_switch_existing_tab)) { _, _ ->
                        switchToTab(dup.existingIndex)
                        editorView.requestFocus()
                    }
                    .setNegativeButton(getString(R.string.btn_reload_original)) { _, _ ->
                        loadGitHubFileWithProgress(item, replaceExistingIndex = dup.existingIndex)
                    }
                    .showManaged()
                return
            }
            DuplicateOpenAction.OPEN_NEW -> {
                loadGitHubFileWithProgress(item, replaceExistingIndex = -1)
            }
        }
    }

    private fun loadGitHubFileWithProgress(item: GitHubContentItem, replaceExistingIndex: Int) {
        val loadingDialog = AlertDialog.Builder(this)
            .setMessage(getString(R.string.msg_downloading_remote))
            .setCancelable(false)
            .show()

        lifecycleScope.launch(Dispatchers.IO) {
            val res = PublishManager.downloadGitHubFile(item, this@MainActivity)
            withContext(Dispatchers.Main) {
                loadingDialog.dismiss()
                val text = res.data
                if (res.success && text != null) {
                    openImportedTextInNewTab(
                        fileName = item.name,
                        content = text,
                        remoteGitHubPath = item.path,
                        replaceExistingIndex = replaceExistingIndex
                    )
                } else {
                    showSmartNotification(
                        getString(R.string.toast_import_failed, res.errorMessage ?: getString(R.string.err_unknown)),
                        isLongError = true
                    )
                }
            }
        }
    }

    private fun openNotionImportBrowser() {
        if (EditorSettings.notionToken.trim().isEmpty()) {
            Toast.makeText(this, getString(R.string.toast_notion_not_configured), Toast.LENGTH_SHORT).show()
            showPublishAccountsDialog { openNotionImportBrowser() }
            return
        }
        val loadingDialog = AlertDialog.Builder(this)
            .setMessage(getString(R.string.msg_loading_remote_list))
            .setCancelable(false)
            .show()

        lifecycleScope.launch(Dispatchers.IO) {
            val res = PublishManager.listNotionPages(context = this@MainActivity)
            withContext(Dispatchers.Main) {
                loadingDialog.dismiss()
                if (!res.success) {
                    showSmartNotification(
                        getString(R.string.toast_import_failed, res.errorMessage ?: getString(R.string.err_unknown)),
                        isLongError = true
                    )
                    return@withContext
                }
                val pages = PublishManager.sortNotionPagesAsTree(res.data.orEmpty())
                if (pages.isEmpty()) {
                    Toast.makeText(this@MainActivity, getString(R.string.toast_remote_list_empty), Toast.LENGTH_SHORT).show()
                    return@withContext
                }
                val labels = pages.map { page ->
                    PublishManager.formatNotionPageTreeLabel(page, includeDate = true)
                }.toTypedArray()

                AlertDialog.Builder(this@MainActivity)
                    .setTitle(getString(R.string.dialog_notion_pages_title))
                    .setItems(labels) { _, idx ->
                        pages.getOrNull(idx)?.let { downloadAndOpenNotionPage(it) }
                    }
                    .setNegativeButton(getString(R.string.btn_close), null)
                    .showManaged()
            }
        }
    }

    private fun downloadAndOpenNotionPage(page: NotionPageSummary) {
        val dup = checkDuplicateNotionPageId(tabs, page.id)
        when (dup.action) {
            DuplicateOpenAction.SWITCH_EXISTING -> {
                switchToTab(dup.existingIndex)
                editorView.requestFocus()
                Toast.makeText(this, getString(R.string.toast_switched_existing_tab), Toast.LENGTH_SHORT).show()
                return
            }
            DuplicateOpenAction.PROMPT_MODIFIED -> {
                AlertDialog.Builder(this)
                    .setTitle(getString(R.string.dialog_duplicate_modified_title))
                    .setMessage(getString(R.string.dialog_duplicate_modified_msg, page.title))
                    .setPositiveButton(getString(R.string.btn_switch_existing_tab)) { _, _ ->
                        switchToTab(dup.existingIndex)
                        editorView.requestFocus()
                    }
                    .setNegativeButton(getString(R.string.btn_reload_original)) { _, _ ->
                        loadNotionPageWithProgress(page, replaceExistingIndex = dup.existingIndex)
                    }
                    .showManaged()
                return
            }
            DuplicateOpenAction.OPEN_NEW -> {
                loadNotionPageWithProgress(page, replaceExistingIndex = -1)
            }
        }
    }

    private fun loadNotionPageWithProgress(page: NotionPageSummary, replaceExistingIndex: Int) {
        val loadingDialog = AlertDialog.Builder(this)
            .setMessage(getString(R.string.msg_downloading_remote))
            .setCancelable(false)
            .show()

        lifecycleScope.launch(Dispatchers.IO) {
            val res = PublishManager.downloadNotionPageAsMarkdown(page.id, this@MainActivity)
            withContext(Dispatchers.Main) {
                loadingDialog.dismiss()
                val markdown = res.data
                if (res.success && markdown != null) {
                    val safeBase = page.title.trim().replace(Regex("""[\\/:*?"<>|]"""), "_").ifEmpty { "notion_page" }
                    val fileName = if (safeBase.endsWith(".md", ignoreCase = true)) safeBase else "$safeBase.md"
                    openImportedTextInNewTab(
                        fileName = fileName,
                        content = markdown,
                        notionPageId = PublishManager.normalizeNotionPageId(page.id),
                        notionTitle = page.title.trim(),
                        replaceExistingIndex = replaceExistingIndex
                    )
                } else {
                    showSmartNotification(
                        getString(R.string.toast_import_failed, res.errorMessage ?: getString(R.string.err_unknown)),
                        isLongError = true
                    )
                }
            }
        }
    }

    private fun openImportedTextInNewTab(
        fileName: String,
        content: String,
        remoteGitHubPath: String? = null,
        notionPageId: String? = null,
        notionTitle: String? = null,
        replaceExistingIndex: Int = -1
    ) {
        val normalized = content.replace("\r\n", "\n").replace("\r", "\n")
        val lines = ArrayList(normalized.split('\n'))
        if (lines.isEmpty()) lines.add("")
        val cleanNotionId = notionPageId?.takeIf { it.isNotBlank() }
        val cleanNotionTitle = notionTitle?.takeIf { it.isNotBlank() }
        val targetIndex = if (replaceExistingIndex in tabs.indices) {
            val existing = tabs[replaceExistingIndex]
            existing.title = fileName
            existing.remoteGitHubPath = remoteGitHubPath
            existing.notionPageId = cleanNotionId
            existing.notionTitle = cleanNotionTitle
            existing.encoding = Charsets.UTF_8
            existing.hasBom = false
            existing.lines.clear()
            existing.lines.addAll(lines)
            existing.cursorLine = 0
            existing.cursorCol = 0
            existing.scrollYOffset = 0f
            existing.undoStack.clear()
            existing.redoStack.clear()
            existing.bookmarks.clear()
            existing.isModified = false
            replaceExistingIndex
        } else {
            tabs.add(
                TabSession(
                    title = fileName,
                    remoteGitHubPath = remoteGitHubPath,
                    notionPageId = cleanNotionId,
                    notionTitle = cleanNotionTitle,
                    encoding = Charsets.UTF_8,
                    lines = lines,
                    isModified = false
                )
            )
            tabs.size - 1
        }
        switchToTab(targetIndex)
        saveOpenTabsState()
        Toast.makeText(this, getString(R.string.toast_import_success, fileName), Toast.LENGTH_SHORT).show()
    }

    private fun showWebDavConfigDialog(onSaved: (() -> Unit)? = null) {
        val layout = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(40, 20, 40, 10)
        }
        val urlInput = EditText(this).apply {
            hint = getString(R.string.settings_webdav_url_hint)
            setText(EditorSettings.webDavBaseUrl)
            inputType = InputType.TYPE_TEXT_VARIATION_URI
        }
        val userInput = EditText(this).apply {
            hint = getString(R.string.settings_webdav_user_hint)
            setText(EditorSettings.webDavUsername)
        }
        val passInput = EditText(this).apply {
            hint = getString(R.string.settings_webdav_pass_hint)
            setText(EditorSettings.webDavPassword)
            inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_PASSWORD
        }
        layout.addView(urlInput)
        layout.addView(userInput)
        layout.addView(passInput)

        AlertDialog.Builder(this)
            .setTitle(getString(R.string.cmd_webdav_config))
            .setView(layout)
            .setPositiveButton(getString(R.string.webdav_btn_save_connect)) { _, _ ->
                EditorSettings.webDavBaseUrl = urlInput.text.toString().trim()
                EditorSettings.webDavUsername = userInput.text.toString().trim()
                EditorSettings.webDavPassword = passInput.text.toString()
                EditorSettings.save(this)
                onSaved?.invoke()
            }
            .setNegativeButton(getString(R.string.btn_cancel), null)
            .showManaged()
    }

    private fun showWebDavBrowserDialog(isSaveMode: Boolean, initialDirOverride: String? = null) {
        val activeTab = tabs.getOrNull(currentTabIndex)
        if (isSaveMode && activeTab == null) {
            Toast.makeText(this, getString(R.string.toast_no_open_tab_to_upload), Toast.LENGTH_SHORT).show()
            return
        }

        val initialUrl = initialDirOverride?.trim()?.takeIf { it.isNotEmpty() }
            ?.let { WebDavClient.normalizeDirUrl(it) }
            ?: resolveInitialWebDavDirUrl(tabs, currentTabIndex, EditorSettings.webDavBaseUrl)
        if (initialUrl.isBlank()) {
            showWebDavConfigDialog {
                if (EditorSettings.webDavBaseUrl.isNotBlank()) {
                    showWebDavBrowserDialog(isSaveMode, initialDirOverride)
                }
            }
            return
        }

        var currentDirUrl = initialUrl

        val rootLayout = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(32, 18, 32, 12)
        }

        val topCtrlRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        val pathTv = TextView(this).apply {
            text = currentDirUrl
            textSize = 11.5f
            typeface = Typeface.DEFAULT_BOLD
            setTextColor(Color.parseColor("#0284C7"))
            layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
        }
        val btnUpDir = Button(this).apply { text = getString(R.string.webdav_btn_up) }
        val btnCfg = Button(this).apply { text = getString(R.string.webdav_btn_server_cfg) }
        topCtrlRow.addView(pathTv)
        topCtrlRow.addView(btnUpDir)
        topCtrlRow.addView(btnCfg)
        rootLayout.addView(topCtrlRow)

        val saveFileNameInput = EditText(this).apply {
            hint = getString(R.string.webdav_remote_filename_hint)
            setText(activeTab?.title ?: "")
            visibility = if (isSaveMode) View.VISIBLE else View.GONE
        }
        if (isSaveMode) {
            rootLayout.addView(saveFileNameInput)
        }

        val statusTv = TextView(this).apply {
            text = getString(R.string.webdav_loading_list)
            textSize = 12f
            setPadding(4, 8, 4, 8)
        }
        rootLayout.addView(statusTv)

        val listScroll = ScrollView(this).apply {
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                (resources.displayMetrics.heightPixels * 0.42f).toInt()
            )
            setBackgroundColor(Color.parseColor("#F8FAFC"))
        }
        val listContainer = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(6, 6, 6, 6)
        }
        listScroll.addView(listContainer)
        rootLayout.addView(listScroll)

        val builder = AlertDialog.Builder(this)
            .setTitle(getString(if (isSaveMode) R.string.webdav_dialog_upload_title else R.string.webdav_dialog_open_title))
            .setView(rootLayout)
            .setNegativeButton(getString(R.string.btn_close), null)

        if (isSaveMode) {
            builder.setPositiveButton(getString(R.string.webdav_btn_save_here)) { _, _ ->
                val rawName = saveFileNameInput.text.toString().trim()
                if (rawName.isEmpty()) {
                    Toast.makeText(this, getString(R.string.toast_enter_filename), Toast.LENGTH_SHORT).show()
                    return@setPositiveButton
                }
                val encoded = WebDavClient.encodeSegment(rawName)
                val targetFileUrl = "${WebDavClient.normalizeDirUrl(currentDirUrl)}$encoded"
                uploadCurrentTabToWebDav(targetFileUrl, rawName)
            }
        }

        val dialog = builder.create()

        fun loadDir(targetUrl: String) {
            currentDirUrl = WebDavClient.normalizeDirUrl(targetUrl)
            pathTv.text = currentDirUrl
            statusTv.text = getString(R.string.webdav_loading)
            listContainer.removeAllViews()

            lifecycleScope.launch(Dispatchers.IO) {
                try {
                    val items = WebDavClient.listDirectory(
                        currentDirUrl,
                        EditorSettings.webDavUsername,
                        EditorSettings.webDavPassword,
                        this@MainActivity
                    )
                    withContext(Dispatchers.Main) {
                        statusTv.text = getString(
                            R.string.webdav_folder_file_count,
                            items.count { it.isDirectory },
                            items.count { !it.isDirectory }
                        )
                        listContainer.removeAllViews()
                        if (items.isEmpty()) {
                            listContainer.addView(TextView(this@MainActivity).apply {
                                text = getString(R.string.webdav_empty_folder)
                                setPadding(16, 24, 16, 24)
                            })
                        }
                        for (item in items) {
                            val rowTv = TextView(this@MainActivity).apply {
                                val sizeStr = if (item.isDirectory) "" else "  (${formatByteSize(item.sizeBytes)})"
                                text = if (item.isDirectory) "\uD83D\uDCC1 ${item.name}/" else "\uD83D\uDCC4 ${item.name}$sizeStr"
                                textSize = 13f
                                typeface = if (item.isDirectory) Typeface.DEFAULT_BOLD else Typeface.MONOSPACE
                                setTextColor(if (item.isDirectory) Color.parseColor("#0369A1") else Color.parseColor("#1E293B"))
                                setPadding(14, 14, 14, 14)
                                isFocusable = true
                                setOnClickListener {
                                    if (item.isDirectory) {
                                        loadDir(item.fullUrl)
                                    } else if (isSaveMode) {
                                        saveFileNameInput.setText(item.name)
                                    } else {
                                        dialog.dismiss()
                                        openWebDavFileInNewTab(item.fullUrl, item.name)
                                    }
                                }
                            }
                            val div = View(this@MainActivity).apply {
                                setBackgroundColor(Color.parseColor("#E2E8F0"))
                                layoutParams = LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, 1)
                            }
                            listContainer.addView(rowTv)
                            listContainer.addView(div)
                        }
                    }
                } catch (e: Exception) {
                    withContext(Dispatchers.Main) {
                        statusTv.text = getString(R.string.webdav_conn_error, e.message ?: "")
                    }
                }
            }
        }

        btnUpDir.setOnClickListener {
            val trimmed = currentDirUrl.trimEnd('/')
            val parent = trimmed.substringBeforeLast('/', "")
            if (parent.startsWith("http://") || parent.startsWith("https://")) {
                if (parent.length >= "https://a".length) {
                    loadDir("$parent/")
                }
            }
        }

        btnCfg.setOnClickListener {
            dialog.dismiss()
            showWebDavConfigDialog { showWebDavBrowserDialog(isSaveMode) }
        }

        registerAndShowManagedDialog(dialog)
        loadDir(currentDirUrl)
    }

    private fun formatByteSize(bytes: Long): String {
        return when {
            bytes < 1024 -> "${bytes}B"
            bytes < 1024 * 1024 -> "${bytes / 1024}KB"
            else -> String.format("%.1fMB", bytes / (1024f * 1024f))
        }
    }

    private fun showLoadingProgressDialog(message: String): AlertDialog {
        val row = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(44, 36, 44, 36)
        }
        val progress = ProgressBar(this).apply {
            isIndeterminate = true
        }
        val label = TextView(this).apply {
            text = message
            textSize = 14f
            setPadding(32, 0, 0, 0)
        }
        row.addView(progress)
        row.addView(label)
        return AlertDialog.Builder(this)
            .setView(row)
            .setCancelable(false)
            .show()
    }

    private fun dismissDialogSafely(dialog: AlertDialog?) {
        try {
            if (dialog != null && dialog.isShowing && !isFinishing && !isDestroyed) {
                dialog.dismiss()
            }
        } catch (_: Exception) { }
    }

    private fun openWebDavFileInNewTab(fileUrl: String, fileName: String) {
        val dup = checkDuplicateWebDavUrl(tabs, fileUrl)
        when (dup.action) {
            DuplicateOpenAction.SWITCH_EXISTING -> {
                switchToTab(dup.existingIndex)
                editorView.requestFocus()
                Toast.makeText(this, getString(R.string.toast_switched_existing_tab), Toast.LENGTH_SHORT).show()
                return
            }
            DuplicateOpenAction.PROMPT_MODIFIED -> {
                AlertDialog.Builder(this)
                    .setTitle(getString(R.string.dialog_duplicate_modified_title))
                    .setMessage(getString(R.string.dialog_duplicate_modified_msg, fileName))
                    .setPositiveButton(getString(R.string.btn_switch_existing_tab)) { _, _ ->
                        switchToTab(dup.existingIndex)
                        editorView.requestFocus()
                    }
                    .setNegativeButton(getString(R.string.btn_reload_original)) { _, _ ->
                        loadWebDavFileWithProgress(fileUrl, fileName, replaceExistingIndex = dup.existingIndex)
                    }
                    .showManaged()
                return
            }
            DuplicateOpenAction.OPEN_NEW -> {
                loadWebDavFileWithProgress(fileUrl, fileName, replaceExistingIndex = -1)
            }
        }
    }

    private fun loadWebDavFileWithProgress(fileUrl: String, fileName: String, replaceExistingIndex: Int) {
        statusText.text = getString(R.string.status_webdav_downloading)
        val loadingDialog = showLoadingProgressDialog(getString(R.string.dialog_loading_file, fileName))
        fileIoExecutor.execute {
            try {
                val start = System.currentTimeMillis()
                val bytes = WebDavClient.downloadBytes(
                    fileUrl,
                    EditorSettings.webDavUsername,
                    EditorSettings.webDavPassword
                )
                val targetSession = if (replaceExistingIndex in tabs.indices) {
                    tabs[replaceExistingIndex].also {
                        it.title = fileName
                        it.webDavUrl = fileUrl
                    }
                } else {
                    TabSession(title = fileName, webDavUrl = fileUrl)
                }
                editorView.loadFromStreamIntoSession(targetSession, ByteArrayInputStream(bytes))
                val elapsed = System.currentTimeMillis() - start

                runOnUiThread {
                    dismissDialogSafely(loadingDialog)
                    if (isFinishing || isDestroyed) return@runOnUiThread
                    if (replaceExistingIndex in tabs.indices) {
                        switchToTab(replaceExistingIndex)
                    } else {
                        tabs.add(targetSession)
                        switchToTab(tabs.size - 1)
                    }
                    saveOpenTabsState()
                    encodingText.text = "${formatEncodingLabel(targetSession.encoding, targetSession.hasBom)} (DAV ${elapsed}ms)"
                    editorView.requestFocus()
                    Toast.makeText(this@MainActivity, getString(R.string.toast_webdav_open_success, fileName), Toast.LENGTH_SHORT).show()
                }
            } catch (e: Exception) {
                runOnUiThread {
                    dismissDialogSafely(loadingDialog)
                    if (isFinishing || isDestroyed) return@runOnUiThread
                    statusText.text = getString(R.string.status_webdav_open_failed)
                    showSmartNotification(
                        getString(R.string.toast_webdav_download_error, e.message ?: ""),
                        isLongError = true
                    )
                }
            }
        }
    }

    private fun uploadCurrentTabToWebDav(fileUrl: String, fileName: String) {
        val tab = tabs.getOrNull(currentTabIndex) ?: return
        val charset = editorView.detectedEncoding
        val lineEnd = if (EditorSettings.useCrLf) "\r\n" else "\n"
        statusText.text = getString(R.string.status_webdav_uploading)

        val textBytes = editorView.getAllTextSequence().joinToString(lineEnd).toByteArray(charset)
        val bom = if (editorView.detectedHasBom) CharsetDetector.bomBytes(charset) else ByteArray(0)
        val contentBytes = if (bom.isNotEmpty()) bom + textBytes else textBytes
        lifecycleScope.launch(Dispatchers.IO) {
            try {
                WebDavClient.uploadBytes(
                    fileUrl,
                    contentBytes,
                    EditorSettings.webDavUsername,
                    EditorSettings.webDavPassword,
                    this@MainActivity
                )
                withContext(Dispatchers.Main) {
                    tab.webDavUrl = fileUrl
                    tab.title = fileName
                    tab.syntaxLangOverride = null
                    tab.isModified = false
                    editorView.refreshLanguageDetection()
                    editorView.invalidate()
                    saveOpenTabsState()
                    rebuildTabBar()
        applyEmptyStateTheme(editorView.currentTheme)
        fileExplorerSidebar.applyTheme(editorView.currentTheme)
        updateInteractiveStatusBar()
                    statusText.text = getString(R.string.status_webdav_saved, charset.name())
                    Toast.makeText(this@MainActivity, getString(R.string.toast_webdav_save_success, fileName), Toast.LENGTH_SHORT).show()
                }
            } catch (e: Exception) {
                withContext(Dispatchers.Main) {
                    statusText.text = getString(R.string.status_webdav_save_failed)
                    showSmartNotification(
                        getString(R.string.toast_webdav_upload_error, e.message ?: ""),
                        isLongError = true
                    )
                }
            }
        }
    }

    private fun saveOpenTabsState() {
        val prefs = getSharedPreferences("unlimited_editor_prefs", Context.MODE_PRIVATE)
        val draftDir = File(filesDir, "session_drafts")
        if (!EditorSettings.restoreTabsOnStart) {
            draftDir.deleteRecursively()
            prefs.edit().putString("saved_open_tabs", "[]").putInt("saved_active_tab", 0).commit()
            return
        }

        editorView.saveToActiveTab()
        if (!draftDir.exists()) draftDir.mkdirs()
        draftDir.listFiles()?.forEach { it.delete() }

        val arr = JSONArray()
        for ((idx, tab) in tabs.withIndex()) {
            val isSingleEmptyDefault = (tabs.size == 1 &&
                tab.uri == null &&
                tab.webDavUrl == null &&
                tab.remoteGitHubPath == null &&
                tab.notionPageId == null &&
                !tab.isModified &&
                tab.lines.size == 1 && tab.lines[0].isEmpty())
            if (isSingleEmptyDefault) continue

            val obj = JSONObject().apply {
                put("title", tab.title)
                put("encoding", tab.encoding.name())
                put("hasBom", tab.hasBom)
                put("cursorLine", tab.cursorLine)
                put("cursorCol", tab.cursorCol)
                put("scrollY", tab.scrollYOffset.toDouble())
                put("isModified", tab.isModified)
                if (tab.uri != null) put("uri", tab.uri.toString())
                if (tab.webDavUrl != null) put("webDavUrl", tab.webDavUrl)
                if (tab.remoteGitHubPath != null) put("remoteGitHubPath", tab.remoteGitHubPath)
                if (tab.notionPageId != null) put("notionPageId", tab.notionPageId)
                if (tab.notionTitle != null) put("notionTitle", tab.notionTitle)
                if (tab.syntaxLangOverride != null) put("syntaxLangOverride", tab.syntaxLangOverride?.name)
            }

            val needsDraftSnapshot = (tab.uri == null) || tab.isModified
            if (needsDraftSnapshot && shouldSerializeDraftContent(tab.lines)) {
                try {
                    val draftFile = File(draftDir, "draft_$idx.txt")
                    draftFile.bufferedWriter(Charsets.UTF_8).use { w ->
                        for (i in tab.lines.indices) {
                            w.write(tab.lines[i])
                            if (i + 1 < tab.lines.size) w.newLine()
                        }
                    }
                    obj.put("draftFile", draftFile.name)
                } catch (_: Exception) { }
            }
            arr.put(obj)
        }

        prefs.edit()
            .putString("saved_open_tabs", arr.toString())
            .putInt("saved_active_tab", currentTabIndex)
            .commit()
    }

    private fun restoreSavedTabs(): Boolean {
        if (!EditorSettings.restoreTabsOnStart) return false
        val prefs = getSharedPreferences("unlimited_editor_prefs", Context.MODE_PRIVATE)
        val raw = prefs.getString("saved_open_tabs", "[]") ?: "[]"
        val arr = JSONArray(raw)
        if (arr.length() == 0) return false

        val savedActive = prefs.getInt("saved_active_tab", 0)
        val draftDir = File(filesDir, "session_drafts")

        lifecycleScope.launch(Dispatchers.IO) {
            val restored = ArrayList<TabSession>()
            for (i in 0 until arr.length()) {
                val obj = arr.getJSONObject(i)
                val title = obj.getString("title")
                val uriStr = obj.optString("uri", "")
                val davUrl = obj.optString("webDavUrl", "")
                val remoteGitHubPath = obj.optString("remoteGitHubPath", "")
                val notionPageId = obj.optString("notionPageId", "")
                val notionTitle = obj.optString("notionTitle", "")
                val savedLangName = obj.optString("syntaxLangOverride", "")
                val savedLangOverride = SyntaxHighlighter.Lang.values().firstOrNull { it.name == savedLangName }
                val draftName = obj.optString("draftFile", "")
                val wasModified = obj.optBoolean("isModified", false)
                val encName = obj.optString("encoding", EditorSettings.defaultEncoding)
                val hasBom = obj.optBoolean("hasBom", false)
                val charset = CharsetDetector.resolveCharset(encName)

                try {
                    val uri = if (uriStr.isNotEmpty()) Uri.parse(uriStr) else null
                    val session = TabSession(
                        title = title,
                        uri = uri,
                        webDavUrl = davUrl.ifEmpty { null },
                        remoteGitHubPath = remoteGitHubPath.ifEmpty { null },
                        notionPageId = notionPageId.ifEmpty { null },
                        notionTitle = notionTitle.ifEmpty { null },
                        encoding = charset,
                        hasBom = hasBom,
                        syntaxLangOverride = savedLangOverride
                    )
                    var loaded = false

                    if (draftName.isNotEmpty()) {
                        val draftFile = File(draftDir, draftName)
                        if (draftFile.exists()) {
                            draftFile.inputStream().use { stream ->
                                editorView.loadFromStreamIntoSession(session, stream)
                            }
                            session.encoding = charset
                            session.hasBom = hasBom
                            session.isModified = wasModified
                            loaded = true
                        }
                    }

                    if (!loaded && uri != null) {
                        contentResolver.openInputStream(uri)?.use { stream ->
                            editorView.loadFromStreamIntoSession(session, stream)
                        }
                        loaded = true
                    }

                    if (loaded) {
                        session.cursorLine = obj.optInt("cursorLine", 0)
                        session.cursorCol = obj.optInt("cursorCol", 0)
                        session.scrollYOffset = obj.optDouble("scrollY", 0.0).toFloat()
                        restored.add(session)
                    }
                } catch (_: Exception) { }
            }

            withContext(Dispatchers.Main) {
                tabs.clear()
                if (restored.isNotEmpty()) {
                    tabs.addAll(restored)
                    switchToTab(savedActive.coerceIn(0, tabs.lastIndex))
                } else {
                    val defaultCs = try { Charset.forName(EditorSettings.defaultEncoding) } catch (_: Exception) { Charsets.UTF_8 }
                    tabs.add(TabSession(title = getString(R.string.tab_untitled), encoding = defaultCs))
                    switchToTab(0)
                }
            }
        }
        return true
    }

    private fun formatEncodingLabel(charset: Charset, hasBom: Boolean): String {
        return if (hasBom) "${charset.name()} (BOM)" else charset.name()
    }

    private fun toggleEncoding() {
        val encodings = CharsetDetector.getSupportedEncodings(this)
        if (encodings.isEmpty()) return

        val currentName = editorView.detectedEncoding.name()
        var selectedIndex = encodings.indexOfFirst { (_, canonical) ->
            canonical.equals(currentName, ignoreCase = true)
        }
        if (selectedIndex < 0) selectedIndex = 0

        val labels = encodings.map { it.first }.toTypedArray()

        AlertDialog.Builder(this)
            .setTitle(getString(R.string.encoding_dialog_title))
            .setSingleChoiceItems(labels, selectedIndex) { _, which ->
                selectedIndex = which
            }
            .setPositiveButton(getString(R.string.encoding_btn_reopen)) { _, _ ->
                val chosenCharset = CharsetDetector.resolveCharset(encodings[selectedIndex].second)
                reloadCurrentTabWithCharset(chosenCharset)
            }
            .setNeutralButton(getString(R.string.encoding_btn_save_only)) { _, _ ->
                val chosenCharset = CharsetDetector.resolveCharset(encodings[selectedIndex].second)
                editorView.detectedEncoding = chosenCharset
                if (currentTabIndex in tabs.indices) {
                    tabs[currentTabIndex].encoding = chosenCharset
                }
                encodingText.text = formatEncodingLabel(chosenCharset, editorView.detectedHasBom)
                saveOpenTabsState()
                Toast.makeText(this, getString(R.string.toast_save_encoding_changed, chosenCharset.name()), Toast.LENGTH_SHORT).show()
            }
            .setNegativeButton(getString(R.string.btn_cancel), null)
            .showManaged()
    }

    private fun reloadCurrentTabWithCharset(charset: Charset) {
        if (currentTabIndex !in tabs.indices) return
        val tab = tabs[currentTabIndex]
        val uri = tab.uri
        val davUrl = tab.webDavUrl

        if (uri == null && davUrl.isNullOrEmpty()) {
            editorView.detectedEncoding = charset
            tab.encoding = charset
            encodingText.text = formatEncodingLabel(charset, editorView.detectedHasBom)
            Toast.makeText(this, getString(R.string.toast_new_doc_encoding_changed, charset.name()), Toast.LENGTH_SHORT).show()
            return
        }

        statusText.text = getString(R.string.status_reopening_encoding, charset.name())
        val loadingDialog = showLoadingProgressDialog(getString(R.string.dialog_loading_file, tab.title))
        fileIoExecutor.execute {
            try {
                if (!davUrl.isNullOrEmpty()) {
                    val bytes = WebDavClient.downloadBytes(
                        davUrl,
                        EditorSettings.webDavUsername,
                        EditorSettings.webDavPassword
                    )
                    editorView.loadFromStreamIntoSession(tab, ByteArrayInputStream(bytes), forcedCharset = charset)
                } else if (uri != null) {
                    val stream = contentResolver.openInputStream(uri)
                        ?: throw IllegalStateException(getString(R.string.err_cannot_open_file_stream))
                    stream.use {
                        editorView.loadFromStreamIntoSession(tab, it, forcedCharset = charset)
                    }
                }
                runOnUiThread {
                    dismissDialogSafely(loadingDialog)
                    if (isFinishing || isDestroyed) return@runOnUiThread
                    editorView.bindTabSession(tab)
                    encodingText.text = formatEncodingLabel(tab.encoding, tab.hasBom)
                    rebuildTabBar()
                    applyEmptyStateTheme(editorView.currentTheme)
                    fileExplorerSidebar.applyTheme(editorView.currentTheme)
                    updateInteractiveStatusBar()
                    saveOpenTabsState()
                    Toast.makeText(this@MainActivity, getString(R.string.toast_reopened_encoding, tab.encoding.name()), Toast.LENGTH_SHORT).show()
                }
            } catch (e: Exception) {
                runOnUiThread {
                    dismissDialogSafely(loadingDialog)
                    if (isFinishing || isDestroyed) return@runOnUiThread
                    showSmartNotification(
                        getString(R.string.toast_reopen_failed, e.message ?: ""),
                        isLongError = true
                    )
                }
            }
        }
    }

    private fun showFileDropdown(anchor: View) {
        val popup = PopupMenu(this, anchor)
        MenuCompat.setGroupDividerEnabled(popup.menu, true)
        popup.menu.add(1, 1, 0, getString(R.string.menu_file_new))
        popup.menu.add(1, 2, 1, getString(R.string.menu_file_open))
        popup.menu.add(1, 4, 2, getString(R.string.menu_file_recent))
        popup.menu.add(1, 11, 3, getString(R.string.menu_file_reload))

        popup.menu.add(2, 5, 4, getString(R.string.menu_file_save))
        popup.menu.add(2, 6, 5, getString(R.string.menu_file_save_as))

        popup.menu.add(3, 12, 6, getString(R.string.menu_file_remote_open))
        popup.menu.add(3, 13, 7, getString(R.string.menu_file_remote_save))

        popup.menu.add(4, 8, 8, getString(R.string.menu_file_publish))

        popup.menu.add(5, 9, 9, getString(R.string.menu_file_close_tab))
        popup.menu.add(5, 10, 10, getString(R.string.menu_file_exit))
        popup.setOnMenuItemClickListener { item ->
            when (item.itemId) {
                1 -> createNewBlankTab()
                2 -> { pendingCompareMode = false; launchPicker(openFileLauncher, arrayOf("text/*", "*/*")) }
                12 -> showRemoteStoragePickerDialog(isSaveMode = false)
                13 -> showRemoteStoragePickerDialog(isSaveMode = true)
                4 -> showRecentFilesDialog()
                11 -> reloadCurrentTabFromDisk()
                5 -> saveCurrentTab()
                6 -> launchSaveAsPicker(tabs.getOrNull(currentTabIndex)?.title ?: getString(R.string.tab_untitled))
                8 -> showPublishDialog()
                9 -> requestCloseTab(currentTabIndex)
                10 -> requestExitApp()
            }
            true
        }
        showManagedPopup(popup)
    }

    private fun showEditDropdown(anchor: View) {
        val popup = PopupMenu(this, anchor)
        popup.menu.add(0, 1, 0, getString(R.string.menu_edit_undo))
        popup.menu.add(0, 2, 1, getString(R.string.menu_edit_redo))
        popup.menu.add(0, 3, 2, getString(R.string.menu_edit_select_mode))
        popup.menu.add(0, 4, 3, getString(R.string.menu_edit_select_all))
        popup.menu.add(0, 5, 4, getString(R.string.menu_edit_copy))
        popup.menu.add(0, 6, 5, getString(R.string.menu_edit_cut))
        popup.menu.add(0, 7, 6, getString(R.string.menu_edit_paste))
        popup.menu.add(0, 8, 7, getString(R.string.menu_edit_insert_image))
        popup.menu.add(0, 9, 8, getString(R.string.menu_edit_line_tools))
        popup.setOnMenuItemClickListener { item ->
            when (item.itemId) {
                1 -> editorView.undo()
                2 -> editorView.redo()
                3 -> editorView.toggleSelectionMode()
                4 -> editorView.selectAll()
                5 -> editorView.copySelection()
                6 -> editorView.cutSelection()
                7 -> editorView.pasteClipboard()
                8 -> launchPicker(imagePickerLauncher, arrayOf("image/*"))
                9 -> showLineToolsDialog()
            }
            true
        }
        showManagedPopup(popup)
    }

    private fun showNavigateDropdown(anchor: View) {
        val popup = PopupMenu(this, anchor)
        MenuCompat.setGroupDividerEnabled(popup.menu, true)
        popup.menu.add(1, 1, 0, getString(R.string.menu_search_find_replace))
        popup.menu.add(1, 2, 1, getString(R.string.menu_search_line_filter))
        popup.menu.add(1, 3, 2, getString(R.string.menu_search_goto))

        popup.menu.add(2, 4, 3, getString(R.string.menu_bookmark_toggle))
        popup.menu.add(2, 5, 4, getString(R.string.menu_bookmark_next))
        popup.menu.add(2, 6, 5, getString(R.string.menu_bookmark_prev))
        popup.menu.add(2, 7, 6, getString(R.string.menu_bookmark_list))
        popup.setOnMenuItemClickListener { item ->
            when (item.itemId) {
                1 -> showFindReplaceDialog()
                2 -> showLineFilterDialog()
                3 -> showJumpDialog()
                4 -> {
                    val added = editorView.toggleBookmarkAt()
                    Toast.makeText(this, getString(if (added) R.string.toast_bookmark_added else R.string.toast_bookmark_removed), Toast.LENGTH_SHORT).show()
                }
                5 -> jumpToNextBookmark(forward = true)
                6 -> jumpToNextBookmark(forward = false)
                7 -> showBookmarkListDialog()
            }
            true
        }
        showManagedPopup(popup)
    }

    private fun showToolsDropdown(anchor: View) {
        val popup = PopupMenu(this, anchor)
        MenuCompat.setGroupDividerEnabled(popup.menu, true)
        popup.menu.add(1, 16, 0, getString(R.string.menu_tools_command_palette))
        popup.menu.add(1, 4, 1, getString(R.string.menu_tools_compare))
        popup.menu.add(1, 5, 2, getString(R.string.menu_tools_stats))
        popup.menu.add(1, 6, 3, getString(R.string.menu_tools_encoding))

        popup.menu.add(2, 13, 4, getString(R.string.menu_tools_toggle_checkbox))
        popup.menu.add(2, 14, 5, getString(R.string.menu_tools_md_preview))

        popup.menu.add(3, 7, 6, getString(R.string.menu_tools_theme))
        popup.menu.add(3, 8, 7, getString(R.string.menu_tools_line_numbers))
        popup.menu.add(3, 9, 8, getString(R.string.menu_tools_font_increase))
        popup.menu.add(3, 10, 9, getString(R.string.menu_tools_font_decrease))

        popup.menu.add(4, 2, 10, getString(R.string.settings_publish_accounts_btn))
        popup.menu.add(4, 3, 11, getString(R.string.cmd_webdav_config))
        popup.menu.add(4, 11, 12, getString(R.string.menu_tools_shortcuts))
        popup.menu.add(4, 15, 13, getString(R.string.menu_tools_user_guide))
        popup.menu.add(4, 12, 14, getString(R.string.menu_tools_about))
        popup.setOnMenuItemClickListener { item ->
            when (item.itemId) {
                16 -> showCommandPalette()
                2 -> showPublishAccountsDialog()
                3 -> showWebDavConfigDialog()
                4 -> showComparePickerDialog()
                5 -> showStatsDialog()
                6 -> toggleEncoding()
                7 -> {
                    val next = editorView.cycleTheme()
                    syncChromeColors()
                    Toast.makeText(this, getString(R.string.toast_theme_changed, getString(next.labelResId)), Toast.LENGTH_SHORT).show()
                }
                8 -> {
                    val on = editorView.toggleLineNumbers()
                    Toast.makeText(this, getString(if (on) R.string.toast_line_numbers_on else R.string.toast_line_numbers_off), Toast.LENGTH_SHORT).show()
                }
                9 -> editorView.changeFontSize(2f)
                10 -> editorView.changeFontSize(-2f)
                11 -> showShortcutHelpDialog()
                12 -> showAboutDialog()
                13 -> editorView.toggleMarkdownCheckbox()
                14 -> showMarkdownPreviewDialog()
                15 -> showHtmlUserGuideDialog()
            }
            true
        }
        showManagedPopup(popup)
    }

    private fun showHtmlUserGuideDialog() {
        val locale = resources.configuration.locales.get(0) ?: java.util.Locale.getDefault()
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
            assets.open(assetName).bufferedReader(Charsets.UTF_8).use { it.readText() }
        } catch (_: Exception) {
            assets.open("guide_en.html").bufferedReader(Charsets.UTF_8).use { it.readText() }
        }.replace("{{VERSION}}", BuildConfig.VERSION_NAME)

        val theme = editorView.currentTheme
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

        val webView = android.webkit.WebView(this).apply {
            settings.javaScriptEnabled = false
            loadDataWithBaseURL(null, finalHtml, "text/html", "UTF-8", null)
        }
        AlertDialog.Builder(this)
            .setTitle(getString(R.string.menu_tools_user_guide))
            .setView(webView)
            .setPositiveButton(getString(R.string.btn_close), null)
            .setNeutralButton(getString(R.string.btn_open_guide_text_tab)) { _, _ -> openUserGuideTab() }
            .showManaged()
    }

    private fun buildWelcomeGuideLines(): ArrayList<String> {
        return arrayListOf(
            getString(R.string.welcome_line_1, BuildConfig.VERSION_NAME),
            "",
            getString(R.string.welcome_line_2),
            getString(R.string.welcome_line_3),
            getString(R.string.welcome_line_4),
            getString(R.string.welcome_line_5),
            getString(R.string.welcome_line_6),
            getString(R.string.welcome_line_7),
            getString(R.string.welcome_line_8),
            "",
            getString(R.string.welcome_faq_header),
            getString(R.string.welcome_faq_1),
            getString(R.string.welcome_faq_2),
            getString(R.string.welcome_faq_3),
            getString(R.string.welcome_faq_4),
            getString(R.string.welcome_faq_5),
            getString(R.string.welcome_faq_6)
        )
    }

    private fun openUserGuideTab() {
        val guideTitle = getString(R.string.tab_welcome_title)
        val existingIdx = tabs.indexOfFirst { it.title == guideTitle && it.uri == null }
        if (existingIdx >= 0) {
            switchToTab(existingIdx)
            return
        }
        val defaultCs = try { Charset.forName(EditorSettings.defaultEncoding) } catch (_: Exception) { Charsets.UTF_8 }
        tabs.add(
            TabSession(
                title = getString(R.string.tab_welcome_title),
                encoding = defaultCs,
                lines = buildWelcomeGuideLines()
            )
        )
        switchToTab(tabs.size - 1)
    }

    private fun createNewBlankTab() {
        val defaultCs = try { Charset.forName(EditorSettings.defaultEncoding) } catch (_: Exception) { Charsets.UTF_8 }
        val newTab = TabSession(title = getString(R.string.tab_untitled_numbered, tabs.size + 1), encoding = defaultCs)
        tabs.add(newTab)
        switchToTab(tabs.size - 1)
    }

    private fun switchToTab(index: Int) {
        if (index < 0 || index >= tabs.size) return
        if (currentTabIndex in tabs.indices) {
            editorView.saveToActiveTab()
        }
        currentTabIndex = index
        val target = tabs[index]
        editorView.bindTabSession(target)
        encodingText.text = formatEncodingLabel(target.encoding, target.hasBom)
        updateEmptyState()
        rebuildTabBar()
        applyEmptyStateTheme(editorView.currentTheme)
        fileExplorerSidebar.applyTheme(editorView.currentTheme)
        updateInteractiveStatusBar()
    }

    private fun requestCloseTab(index: Int) {
        if (index !in tabs.indices) return
        val tab = tabs[index]
        if (tab.isModified) {
            AlertDialog.Builder(this)
                .setTitle(getString(R.string.dialog_unsaved_title))
                .setMessage(getString(R.string.dialog_unsaved_close_msg, tab.title))
                .setPositiveButton(getString(R.string.btn_save_and_close)) { _, _ ->
                    switchToTab(index)
                    saveCurrentTab()
                }
                .setNeutralButton(getString(R.string.btn_dont_save)) { _, _ -> forceCloseTab(index) }
                .setNegativeButton(getString(R.string.btn_cancel), null)
                .showManaged()
        } else {
            forceCloseTab(index)
        }
    }

    private fun forceCloseTab(index: Int) {
        tabs.removeAt(index)
        if (tabs.isEmpty()) {
            currentTabIndex = -1
            rebuildTabBar()
        applyEmptyStateTheme(editorView.currentTheme)
        fileExplorerSidebar.applyTheme(editorView.currentTheme)
        updateInteractiveStatusBar()
            updateEmptyState()
            updateInteractiveStatusBar()
            saveOpenTabsState()
            return
        }
        val nextIdx = min(index, tabs.size - 1)
        currentTabIndex = -1
        switchToTab(nextIdx)
        saveOpenTabsState()
    }

    private fun rebuildTabBar() {
        tabBar.removeAllViews()
        val theme = editorView.currentTheme

        for (i in tabs.indices) {
            val tab = tabs[i]
            val isSelected = (i == currentTabIndex)
            val isMod = tab.isModified

            val chip = LinearLayout(this).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
                setPadding(18, 10, 12, 10)
                isFocusable = true
                contentDescription = formatTabDisplayTitle(tab)
                layoutParams = LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.WRAP_CONTENT,
                    LinearLayout.LayoutParams.WRAP_CONTENT
                ).apply { setMargins(5, 2, 5, 2) }

                background = GradientDrawable().apply {
                    cornerRadius = 16f
                    when {
                        isSelected && isMod -> {
                            setColor(Color.parseColor("#FFF7ED"))
                            setStroke(4, Color.parseColor("#EA580C"))
                        }
                        isSelected -> {
                            setColor(theme.bg)
                            setStroke(4, theme.accent)
                        }
                        isMod -> {
                            setColor(Color.parseColor("#FFEDD5"))
                            setStroke(2, Color.parseColor("#FB923C"))
                        }
                        else -> {
                            setColor(theme.gutterBg)
                            setStroke(2, theme.chromeBorder)
                        }
                    }
                }
                setOnClickListener { switchToTab(i) }
                setOnLongClickListener { showRenameTabDialog(i); true }
            }

            val dm = resources.displayMetrics
            val isNarrow = resources.configuration.screenWidthDp <= 600
            val maxTitlePx = if (isNarrow) {
                (dm.widthPixels * 0.42f).toInt().coerceAtLeast((100 * dm.density).toInt())
            } else {
                (240 * dm.density).toInt()
            }

            val displayPrefix = (if (isMod) "\u25CF " else "") + resolveTabSourceBadgePrefix(tab)
            val titleColor = when {
                isMod -> Color.parseColor("#C2410C")
                isSelected -> theme.accent
                else -> theme.text
            }

            if (displayPrefix.isNotEmpty()) {
                val prefixTv = TextView(this).apply {
                    text = displayPrefix
                    textSize = 12.5f
                    maxLines = 1
                    isSingleLine = true
                    if (isSelected || isMod) typeface = Typeface.DEFAULT_BOLD
                    setTextColor(titleColor)
                }
                chip.addView(prefixTv)
            }

            val titleTv = TextView(this).apply {
                text = tab.title
                textSize = 12.5f
                maxLines = 1
                isSingleLine = true
                ellipsize = android.text.TextUtils.TruncateAt.MIDDLE
                maxWidth = maxTitlePx
                if (isSelected || isMod) typeface = Typeface.DEFAULT_BOLD
                setTextColor(titleColor)
            }

            val closeBtn = TextView(this).apply {
                text = "\u2715"
                textSize = 11.5f
                typeface = Typeface.DEFAULT_BOLD
                gravity = Gravity.CENTER
                setTextColor(Color.parseColor("#B91C1C"))
                setPadding(12, 4, 12, 4)
                layoutParams = LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.WRAP_CONTENT,
                    LinearLayout.LayoutParams.WRAP_CONTENT
                ).apply { setMargins(14, 0, 0, 0) }
                background = GradientDrawable().apply {
                    cornerRadius = 20f
                    setColor(Color.parseColor("#FEE2E2"))
                    setStroke(1, Color.parseColor("#FCA5A5"))
                }
                setOnClickListener { requestCloseTab(i) }
            }

            chip.addView(titleTv)
            chip.addView(closeBtn)
            tabBar.addView(chip)
        }

        val addTabBtn = TextView(this).apply {
            text = getString(R.string.tab_new_btn)
            textSize = 12.5f
            typeface = Typeface.DEFAULT_BOLD
            setTextColor(theme.accent)
            setPadding(18, 10, 18, 10)
            isFocusable = true
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.WRAP_CONTENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            ).apply { setMargins(6, 2, 4, 2) }
            background = GradientDrawable().apply {
                cornerRadius = 16f
                setColor(theme.bg)
                setStroke(2, theme.accent)
            }
            setOnClickListener { createNewBlankTab() }
        }
        tabBar.addView(addTabBtn)
    }

    private fun showRenameTabDialog(index: Int) {
        val tab = tabs.getOrNull(index) ?: return
        val input = EditText(this).apply {
            setText(tab.title)
            setSelection(tab.title.length)
            isSingleLine = true
        }
        val pad = (20 * resources.displayMetrics.density).toInt()
        val wrapper = FrameLayout(this).apply {
            setPadding(pad, pad / 2, pad, 0)
            addView(input)
        }
        AlertDialog.Builder(this)
            .setTitle(getString(R.string.dialog_rename_tab))
            .setView(wrapper)
            .setPositiveButton(getString(R.string.btn_apply)) { _, _ ->
                renameTab(index, input.text.toString())
            }
            .setNegativeButton(getString(R.string.btn_cancel), null)
            .showManaged()
    }

    private fun renameTab(index: Int, newTitle: String) {
        val tab = tabs.getOrNull(index) ?: return
        if (!applyTabRename(tab, newTitle)) return
        if (index == currentTabIndex) {
            editorView.refreshLanguageDetection()
            editorView.invalidate()
        }
        rebuildTabBar()
        updateInteractiveStatusBar()
        saveOpenTabsState()
    }

    private fun requestExitApp() {
        saveOpenTabsState()
        val modifiedTabs = tabs.filter { it.isModified }
        if (modifiedTabs.isEmpty() || EditorSettings.restoreTabsOnStart) {
            finishAffinity()
            return
        }
        AlertDialog.Builder(this)
            .setTitle(getString(R.string.dialog_exit_title))
            .setMessage(getString(R.string.dialog_exit_unsaved_msg, modifiedTabs.size))
            .setPositiveButton(getString(R.string.btn_exit_without_saving)) { _, _ -> finishAffinity() }
            .setNegativeButton(getString(R.string.btn_cancel), null)
            .showManaged()
    }

    private fun jumpToNextBookmark(forward: Boolean) {
        val list = editorView.getBookmarksSorted()
        if (list.isEmpty()) {
            Toast.makeText(this, getString(R.string.toast_no_bookmarks), Toast.LENGTH_SHORT).show()
            return
        }
        val currZeroBased = tabs[currentTabIndex].cursorLine
        val target = if (forward) {
            list.firstOrNull { it > currZeroBased } ?: list.first()
        } else {
            list.lastOrNull { it < currZeroBased } ?: list.last()
        }
        editorView.goToLineAndCol(target + 1, 1)
        Toast.makeText(this, getString(R.string.toast_bookmark_jumped, target + 1), Toast.LENGTH_SHORT).show()
    }

    private fun showBookmarkListDialog() {
        val list = editorView.getBookmarksSorted()
        if (list.isEmpty()) {
            showSmartNotification(getString(R.string.toast_no_bookmarks_hint))
            return
        }
        val labels = list.map { lineIdx ->
            getString(R.string.bookmark_list_item, lineIdx + 1, editorView.getLinePreview(lineIdx))
        }.toTypedArray()

        AlertDialog.Builder(this)
            .setTitle(getString(R.string.dialog_bookmarks_title))
            .setItems(labels) { _, which ->
                editorView.goToLineAndCol(list[which] + 1, 1)
            }
            .setNegativeButton(getString(R.string.btn_close), null)
            .showManaged()
    }

    private fun saveRecentFile(name: String, uri: Uri) {
        val prefs = getSharedPreferences("unlimited_editor_prefs", Context.MODE_PRIVATE)
        val raw = prefs.getString("recent_files", "[]") ?: "[]"
        val arr = JSONArray(raw)
        val newArr = JSONArray()
        newArr.put(JSONObject().apply {
            put("name", name)
            put("uri", uri.toString())
        })
        for (i in 0 until arr.length()) {
            val obj = arr.getJSONObject(i)
            if (obj.getString("uri") != uri.toString() && newArr.length() < 15) {
                newArr.put(obj)
            }
        }
        prefs.edit().putString("recent_files", newArr.toString()).apply()
    }

    private fun getRecentFiles(): List<RecentFileItem> {
        val prefs = getSharedPreferences("unlimited_editor_prefs", Context.MODE_PRIVATE)
        val raw = prefs.getString("recent_files", "[]") ?: "[]"
        val arr = JSONArray(raw)
        val result = ArrayList<RecentFileItem>()
        for (i in 0 until arr.length()) {
            val obj = arr.getJSONObject(i)
            result.add(RecentFileItem(obj.getString("name"), obj.getString("uri")))
        }
        return result
    }

    private fun showRecentFilesDialog() {
        val recents = getRecentFiles()
        if (recents.isEmpty()) {
            Toast.makeText(this, getString(R.string.toast_no_recent_files), Toast.LENGTH_SHORT).show()
            return
        }
        val names = recents.map { it.name }.toTypedArray()
        AlertDialog.Builder(this)
            .setTitle(getString(R.string.cmd_recent_files))
            .setItems(names) { _, which ->
                val uri = Uri.parse(recents[which].uriString)
                openUriInNewTab(uri, fallbackName = recents[which].name)
            }
            .setNegativeButton(getString(R.string.btn_close), null)
            .showManaged()
    }

    private fun showComparePickerDialog() {
        val options = ArrayList<String>()
        val otherTabIndices = ArrayList<Int>()
        for (i in tabs.indices) {
            if (i != currentTabIndex) {
                options.add(getString(R.string.compare_with_open_tab, tabs[i].title))
                otherTabIndices.add(i)
            }
        }
        options.add(getString(R.string.compare_with_external_file))

        AlertDialog.Builder(this)
            .setTitle(getString(R.string.dialog_compare_title, tabs[currentTabIndex].title))
            .setItems(options.toTypedArray()) { _, which ->
                val leftTab = tabs[currentTabIndex]
                if (which < otherTabIndices.size) {
                    val rightIdx = otherTabIndices[which]
                    val rightTab = tabs[rightIdx]
                    val leftSnapshot = leftTab.lines.toList()
                    val rightSnapshot = rightTab.lines.toList()
                    activeDiffDialog = DiffEngine.showWinMergeDialog(
                        this,
                        leftTab.title,
                        rightTab.title,
                        leftTab.lines,
                        rightTab.lines,
                        onClosed = { onDiffViewerClosed() }
                    ) { leftUpd, rightUpd ->
                        if (leftUpd) {
                            leftTab.undoStack.addLast(EditRecord(0, leftSnapshot, leftTab.lines.toList(), leftTab.cursorLine, leftTab.cursorCol, 0, 0))
                            leftTab.redoStack.clear()
                            leftTab.isModified = true
                        }
                        if (rightUpd) {
                            rightTab.undoStack.addLast(EditRecord(0, rightSnapshot, rightTab.lines.toList(), rightTab.cursorLine, rightTab.cursorCol, 0, 0))
                            rightTab.redoStack.clear()
                            rightTab.isModified = true
                        }
                        switchToTab(currentTabIndex)
                    }
                } else {
                    pendingCompareMode = true
                    launchPicker(openFileLauncher, arrayOf("text/*", "*/*"))
                }
            }
            .setNegativeButton(getString(R.string.btn_cancel), null)
            .showManaged()
    }

    private fun compareWithExternalUri(uri: Uri) {
        val rightName = resolveFileName(uri)
        statusText.text = getString(R.string.status_comparing)
        lifecycleScope.launch(Dispatchers.IO) {
            val tempSession = TabSession(title = rightName)
            contentResolver.openInputStream(uri)?.use { stream ->
                editorView.loadFromStreamIntoSession(tempSession, stream)
            }
            withContext(Dispatchers.Main) {
                val leftTab = tabs[currentTabIndex]
                val leftSnapshot = leftTab.lines.toList()
                statusText.text = getString(R.string.status_line_col, 1, editorView.getTotalLines(), 1, "")
                activeDiffDialog = DiffEngine.showWinMergeDialog(
                    this@MainActivity,
                    leftTab.title,
                    rightName,
                    leftTab.lines,
                    null,
                    onClosed = { onDiffViewerClosed() }
                ) { leftUpd, _ ->
                    if (leftUpd) {
                        leftTab.undoStack.addLast(EditRecord(0, leftSnapshot, leftTab.lines.toList(), leftTab.cursorLine, leftTab.cursorCol, 0, 0))
                        leftTab.redoStack.clear()
                        leftTab.isModified = true
                        switchToTab(currentTabIndex)
                    }
                }
            }
        }
    }

    private fun onDiffViewerClosed() {
        activeDiffDialog = null
        restoreEditorFocusIfIdle()
    }

    private fun markEscapeActivity(isDown: Boolean?) {
        lastEscapeEventUptimeMs = SystemClock.uptimeMillis()
        if (isDown != null) {
            isEscapeKeyDown = isDown
        }
    }

    private fun isRecentEscapeEvent(): Boolean {
        return isEscapeKeyDown || (SystemClock.uptimeMillis() - lastEscapeEventUptimeMs) <= ESCAPE_BACK_GUARD_MS
    }

    private fun restoreEditorFocusIfIdle() {
        if (!::editorView.isInitialized || isAppLocked) return
        editorView.post {
            activeDialogs.removeAll { !it.isShowing }
            if (!isAppLocked &&
                activePopupMenu == null &&
                activeDiffDialog?.isShowing != true &&
                activeDialogs.isEmpty()
            ) {
                focusEditorCleanly()
            }
        }
    }

    private fun registerAndShowManagedDialog(
        dialog: android.app.Dialog,
        cancelableOnEscape: Boolean = true,
        extraKeyListener: ((DialogInterface, Int, KeyEvent) -> Boolean)? = null,
        onDismissExtra: (() -> Unit)? = null
    ): android.app.Dialog {
        activeDialogs.removeAll { it === dialog || !it.isShowing }
        activeDialogs.addLast(dialog)
        dialog.setOnKeyListener { d, keyCode, event ->
            if (keyCode == KeyEvent.KEYCODE_ESCAPE) {
                markEscapeActivity(event.action == KeyEvent.ACTION_DOWN)
                if (cancelableOnEscape && event.action == KeyEvent.ACTION_DOWN && event.repeatCount == 0) {
                    dialog.dismiss()
                }
                return@setOnKeyListener true
            }
            extraKeyListener?.invoke(d, keyCode, event) ?: false
        }
        dialog.setOnDismissListener {
            activeDialogs.remove(dialog)
            onDismissExtra?.invoke()
            restoreEditorFocusIfIdle()
        }
        if (!dialog.isShowing && !isFinishing && !isDestroyed) {
            dialog.show()
        }
        return dialog
    }

    private fun AlertDialog.Builder.showManaged(
        cancelableOnEscape: Boolean = true,
        extraKeyListener: ((DialogInterface, Int, KeyEvent) -> Boolean)? = null,
        onDismissExtra: (() -> Unit)? = null
    ): AlertDialog {
        val dialog = create()
        registerAndShowManagedDialog(dialog, cancelableOnEscape, extraKeyListener, onDismissExtra)
        return dialog
    }

    private fun showManagedPopup(popup: PopupMenu) {
        activePopupMenu?.dismiss()
        activePopupMenu = popup
        popup.setOnDismissListener {
            if (activePopupMenu === popup) {
                activePopupMenu = null
            }
            restoreEditorFocusIfIdle()
        }
        popup.show()
    }

    private fun resetSelectModeButtonUi() {
        btnSelectMode?.let { selectBtn ->
            selectBtn.text = selectModeButtonLabel(false)
            styleFlatButton(selectBtn, isActive = false, isFocused = selectBtn.isFocused)
        }
    }

    private fun handleEscapeOrBack(): Boolean {
        activeDialogs.removeAll { !it.isShowing }
        val hasSelection = ::editorView.isInitialized && editorView.hasSelection()
        return when (
            resolveEscapeOrBackAction(
                isAppLocked = isAppLocked,
                hasActiveDiff = activeDiffDialog?.isShowing == true,
                hasActivePopup = activePopupMenu != null,
                hasActiveDialog = activeDialogs.isNotEmpty(),
                isSidebarVisible = isSidebarVisible,
                hasEditorSelection = hasSelection
            )
        ) {
            EscapeBackAction.IGNORE_LOCKED -> true
            EscapeBackAction.CLOSE_DIFF -> {
                activeDiffDialog?.dismiss()
                restoreEditorFocusIfIdle()
                true
            }
            EscapeBackAction.CLOSE_POPUP -> {
                activePopupMenu?.dismiss()
                activePopupMenu = null
                restoreEditorFocusIfIdle()
                true
            }
            EscapeBackAction.CLOSE_DIALOG -> {
                activeDialogs.lastOrNull()?.dismiss()
                restoreEditorFocusIfIdle()
                true
            }
            EscapeBackAction.CLOSE_SIDEBAR -> {
                if (isSidebarVisible) toggleSidebar()
                restoreEditorFocusIfIdle()
                true
            }
            EscapeBackAction.CLEAR_SELECTION -> {
                editorView.clearSelectionAndNotify()
                editorView.requestFocus()
                resetSelectModeButtonUi()
                true
            }
            EscapeBackAction.STAY_IN_EDITOR -> {
                if (::editorView.isInitialized) editorView.requestFocus()
                true
            }
        }
    }

    private fun resolveFileName(uri: Uri): String {
        if (uri.scheme == "content") {
            try {
                contentResolver.query(uri, null, null, null, null)?.use { cursor ->
                    val nameIdx = cursor.getColumnIndex(OpenableColumns.DISPLAY_NAME)
                    if (nameIdx >= 0 && cursor.moveToFirst()) {
                        cursor.getString(nameIdx)?.takeIf { it.isNotBlank() }?.let { return it }
                    }
                }
            } catch (_: Exception) { }
        }
        return uri.lastPathSegment?.substringAfterLast('/')?.takeIf { it.isNotBlank() } ?: "document.txt"
    }

    private fun openUriInNewTab(uri: Uri, fallbackName: String? = null) {
        val fileName = fallbackName ?: resolveFileName(uri)
        val dup = checkDuplicateLocalUri(tabs, uri.toString())
        when (dup.action) {
            DuplicateOpenAction.SWITCH_EXISTING -> {
                switchToTab(dup.existingIndex)
                editorView.requestFocus()
                Toast.makeText(this, getString(R.string.toast_switched_existing_tab), Toast.LENGTH_SHORT).show()
                return
            }
            DuplicateOpenAction.PROMPT_MODIFIED -> {
                AlertDialog.Builder(this)
                    .setTitle(getString(R.string.dialog_duplicate_modified_title))
                    .setMessage(getString(R.string.dialog_duplicate_modified_msg, fileName))
                    .setPositiveButton(getString(R.string.btn_switch_existing_tab)) { _, _ ->
                        switchToTab(dup.existingIndex)
                        editorView.requestFocus()
                    }
                    .setNegativeButton(getString(R.string.btn_reload_original)) { _, _ ->
                        loadUriWithProgress(uri, fileName, replaceExistingIndex = dup.existingIndex)
                    }
                    .showManaged()
                return
            }
            DuplicateOpenAction.OPEN_NEW -> {
                loadUriWithProgress(uri, fileName, replaceExistingIndex = -1)
            }
        }
    }

    private fun loadUriWithProgress(uri: Uri, fileName: String, replaceExistingIndex: Int) {
        statusText.text = getString(R.string.status_loading_file)
        val loadingDialog = showLoadingProgressDialog(getString(R.string.dialog_loading_file, fileName))
        fileIoExecutor.execute {
            try {
                val start = System.currentTimeMillis()
                val targetSession = if (replaceExistingIndex in tabs.indices) {
                    tabs[replaceExistingIndex].also {
                        it.title = fileName
                        it.uri = uri
                    }
                } else {
                    TabSession(title = fileName, uri = uri)
                }
                val stream = contentResolver.openInputStream(uri)
                    ?: throw IllegalStateException(getString(R.string.err_cannot_open_file_stream))
                stream.use {
                    editorView.loadFromStreamIntoSession(targetSession, it)
                }
                val elapsed = System.currentTimeMillis() - start
                runOnUiThread {
                    dismissDialogSafely(loadingDialog)
                    if (isFinishing || isDestroyed) return@runOnUiThread
                    saveRecentFile(fileName, uri)
                    if (replaceExistingIndex in tabs.indices) {
                        switchToTab(replaceExistingIndex)
                    } else {
                        tabs.add(targetSession)
                        switchToTab(tabs.size - 1)
                    }
                    saveOpenTabsState()
                    encodingText.text = "${formatEncodingLabel(targetSession.encoding, targetSession.hasBom)} (${elapsed}ms)"
                    editorView.requestFocus()
                }
            } catch (_: SecurityException) {
                runOnUiThread {
                    dismissDialogSafely(loadingDialog)
                    if (isFinishing || isDestroyed) return@runOnUiThread
                    showSmartNotification(getString(R.string.err_file_permission), isLongError = true)
                }
            } catch (_: OutOfMemoryError) {
                runOnUiThread {
                    dismissDialogSafely(loadingDialog)
                    if (isFinishing || isDestroyed) return@runOnUiThread
                    showSmartNotification(getString(R.string.err_file_too_large_or_binary), isLongError = true)
                }
            } catch (e: Exception) {
                runOnUiThread {
                    dismissDialogSafely(loadingDialog)
                    if (isFinishing || isDestroyed) return@runOnUiThread
                    showSmartNotification(getString(R.string.err_file_open_failed, e.message ?: ""), isLongError = true)
                }
            }
        }
    }

    private fun reloadCurrentTabFromDisk() {
        val tab = tabs.getOrNull(currentTabIndex) ?: return
        val uri = tab.uri
        val davUrl = tab.webDavUrl
        if (uri == null && davUrl.isNullOrEmpty()) {
            showSmartNotification(getString(R.string.toast_reload_no_source))
            return
        }
        val executeReload = {
            if (!davUrl.isNullOrEmpty()) {
                loadWebDavFileWithProgress(davUrl, tab.title, replaceExistingIndex = currentTabIndex)
            } else if (uri != null) {
                loadUriWithProgress(uri, tab.title, replaceExistingIndex = currentTabIndex)
            }
        }
        if (tab.isModified) {
            AlertDialog.Builder(this)
                .setTitle(getString(R.string.dialog_reload_confirm_title))
                .setMessage(getString(R.string.dialog_reload_confirm_msg, tab.title))
                .setPositiveButton(getString(R.string.btn_reload_original)) { _, _ -> executeReload() }
                .setNegativeButton(getString(R.string.btn_cancel), null)
                .showManaged()
        } else {
            executeReload()
        }
    }

    private fun showLineToolsDialog() {
        val options = arrayOf(
            getString(R.string.line_tool_sort_asc),
            getString(R.string.line_tool_sort_desc),
            getString(R.string.line_tool_remove_dups),
            getString(R.string.line_tool_trim_and_clean)
        )
        AlertDialog.Builder(this)
            .setTitle(getString(R.string.menu_edit_line_tools))
            .setItems(options) { _, which ->
                val changed = when (which) {
                    0 -> editorView.applyLineTransform { LargeTextEditorView.sortLinesAscending(it) }
                    1 -> editorView.applyLineTransform { LargeTextEditorView.sortLinesDescending(it) }
                    2 -> editorView.applyLineTransform { LargeTextEditorView.removeDuplicateLines(it) }
                    else -> editorView.applyLineTransform { LargeTextEditorView.trimTrailingAndRemoveBlankLines(it) }
                }
                Toast.makeText(
                    this,
                    getString(if (changed) R.string.toast_line_tool_applied else R.string.toast_line_tool_no_change),
                    Toast.LENGTH_SHORT
                ).show()
            }
            .setNegativeButton(getString(R.string.btn_cancel), null)
            .showManaged()
    }

    private fun saveCurrentTab() {
        val tab = tabs.getOrNull(currentTabIndex) ?: return
        editorView.saveToActiveTab()
        when (resolveTabSaveRoute(tab)) {
            TabSaveRoute.LOCAL_SAF -> tab.uri?.let { saveCurrentTabToUri(it) }
            TabSaveRoute.WEBDAV -> tab.webDavUrl?.let { uploadCurrentTabToWebDav(it, tab.title) }
            TabSaveRoute.GITHUB -> tab.remoteGitHubPath?.let { saveCurrentTabToGitHub(tab, it) }
            TabSaveRoute.NOTION -> tab.notionPageId?.let { saveCurrentTabToNotion(tab, it) }
            TabSaveRoute.SAVE_AS_SAF -> launchSaveAsPicker(tab.title)
        }
    }

    private fun saveCurrentTabToGitHub(
        tab: TabSession,
        remotePath: String,
        bindSource: Boolean = true,
        onSuccess: (() -> Unit)? = null
    ) {
        statusText.text = getString(R.string.status_saving_github)
        val rawMd = tab.lines.joinToString("\n")
        val commitTitle = MarkdownConverter.extractTitle(tab.lines, tab.title, getString(R.string.doc_untitled_title))
        lifecycleScope.launch(Dispatchers.IO) {
            val outcome = PublishManager.publish(
                this@MainActivity,
                PublishRequest(
                    target = PublishTargetType.GITHUB,
                    title = commitTitle,
                    rawMarkdown = rawMd,
                    originalFileName = tab.title,
                    isDraft = false,
                    webDavFileUrl = tab.webDavUrl,
                    remoteGitHubPath = remotePath
                )
            ) {}
            withContext(Dispatchers.Main) {
                if (isFinishing || isDestroyed) return@withContext
                if (outcome.success) {
                    if (bindSource) {
                        tab.remoteGitHubPath = remotePath
                        tab.isModified = false
                        saveOpenTabsState()
                        rebuildTabBar()
                        updateInteractiveStatusBar()
                    }
                    statusText.text = getString(R.string.status_saved_github)
                    Toast.makeText(
                        this@MainActivity,
                        getString(R.string.toast_github_save_success, remotePath),
                        Toast.LENGTH_SHORT
                    ).show()
                    onSuccess?.invoke()
                } else {
                    statusText.text = getString(R.string.status_save_failed_short)
                    showSmartNotification(
                        getString(R.string.toast_save_failed, outcome.message),
                        isLongError = true
                    )
                }
            }
        }
    }

    private fun saveCurrentTabToNotion(
        tab: TabSession,
        pageId: String,
        onSuccess: (() -> Unit)? = null
    ) {
        statusText.text = getString(R.string.status_saving_notion)
        val rawMd = tab.lines.joinToString("\n")
        val notionTitle = tab.notionTitle?.trim()?.takeIf { it.isNotEmpty() }
            ?: MarkdownConverter.extractTitle(tab.lines, tab.title, getString(R.string.doc_untitled_title))
        lifecycleScope.launch(Dispatchers.IO) {
            val outcome = PublishManager.publish(
                this@MainActivity,
                PublishRequest(
                    target = PublishTargetType.NOTION,
                    title = notionTitle,
                    rawMarkdown = rawMd,
                    originalFileName = tab.title,
                    isDraft = false,
                    webDavFileUrl = tab.webDavUrl,
                    notionPageId = pageId,
                    overwriteExistingNotionPage = true
                )
            ) {}
            withContext(Dispatchers.Main) {
                if (isFinishing || isDestroyed) return@withContext
                if (outcome.success) {
                    if (!outcome.notionPageId.isNullOrBlank()) {
                        tab.notionPageId = PublishManager.normalizeNotionPageId(outcome.notionPageId)
                    }
                    tab.notionTitle = notionTitle
                    tab.isModified = false
                    saveOpenTabsState()
                    rebuildTabBar()
                    updateInteractiveStatusBar()
                    if (::fileExplorerSidebar.isInitialized) {
                        val savedPageId = outcome.notionPageId?.takeIf { it.isNotBlank() } ?: pageId
                        fileExplorerSidebar.notifyNotionPageSaved(savedPageId, notionTitle, parentPageId = null)
                    }
                    statusText.text = getString(R.string.status_saved_notion)
                    Toast.makeText(
                        this@MainActivity,
                        getString(R.string.toast_notion_save_success, notionTitle),
                        Toast.LENGTH_SHORT
                    ).show()
                    onSuccess?.invoke()
                } else {
                    statusText.text = getString(R.string.status_save_failed_short)
                    showSmartNotification(
                        getString(R.string.toast_save_failed, outcome.message),
                        isLongError = true
                    )
                }
            }
        }
    }

    private fun saveCurrentTabToUri(uri: Uri) {
        val tab = tabs.getOrNull(currentTabIndex) ?: return
        val charset = editorView.detectedEncoding
        val lineEnd = if (EditorSettings.useCrLf) "\r\n" else "\n"
        statusText.text = getString(R.string.status_saving)
        lifecycleScope.launch(Dispatchers.IO) {
            try {
                contentResolver.openOutputStream(uri, "wt")?.use { out ->
                    if (editorView.detectedHasBom) {
                        val bom = CharsetDetector.bomBytes(charset)
                        if (bom.isNotEmpty()) out.write(bom)
                    }
                    BufferedWriter(OutputStreamWriter(out, charset), 65536).use { writer ->
                        val seq = editorView.getAllTextSequence().iterator()
                        while (seq.hasNext()) {
                            writer.write(seq.next())
                            if (seq.hasNext()) writer.write(lineEnd)
                        }
                    }
                }
                val savedName = resolveFileName(uri)
                withContext(Dispatchers.Main) {
                    tab.uri = uri
                    tab.webDavUrl = null
                    tab.title = savedName
                    tab.syntaxLangOverride = null
                    tab.isModified = false
                    editorView.refreshLanguageDetection()
                    editorView.invalidate()
                    saveRecentFile(savedName, uri)
                    saveOpenTabsState()
                    rebuildTabBar()
        applyEmptyStateTheme(editorView.currentTheme)
        fileExplorerSidebar.applyTheme(editorView.currentTheme)
        updateInteractiveStatusBar()
                    statusText.text = getString(R.string.status_saved_with_encoding, charset.name())
                    Toast.makeText(this@MainActivity, getString(R.string.toast_file_saved, savedName), Toast.LENGTH_SHORT).show()
                }
            } catch (e: Exception) {
                withContext(Dispatchers.Main) {
                    showSmartNotification(getString(R.string.toast_save_failed_try_save_as), isLongError = true)
                }
            }
        }
    }

    @android.annotation.SuppressLint("SetJavaScriptEnabled")
    private fun showMarkdownPreviewDialog() {
        val text = tabs.getOrNull(currentTabIndex)?.lines?.joinToString("\n") ?: ""
        val bg = editorView.currentTheme.bg
        val isDark = bg != Color.WHITE && Color.luminance(bg) < 0.5f
        val lang = editorView.getSyntaxLanguage()
        val html = MarkdownConverter.buildPreviewHtmlForLanguage(text, lang, isDark)
        val enableJs = (lang == SyntaxHighlighter.Lang.MARKDOWN) && MarkdownConverter.previewHtmlNeedsJavaScript(html)
        val previewHeight = (resources.displayMetrics.heightPixels * 0.72f).toInt().coerceAtLeast(300)
        val webView = android.webkit.WebView(this).apply {
            settings.javaScriptEnabled = enableJs
            settings.allowFileAccess = false
            settings.allowContentAccess = false
            settings.domStorageEnabled = false
            overScrollMode = View.OVER_SCROLL_NEVER
            layoutParams = FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.MATCH_PARENT,
                previewHeight
            )
            loadDataWithBaseURL("https://localhost/", html, "text/html", "UTF-8", null)
        }
        val container = FrameLayout(this).apply {
            layoutParams = ViewGroup.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                previewHeight
            )
            addView(webView)
        }
        val dialog = AlertDialog.Builder(this)
            .setTitle(getString(R.string.md_preview_title))
            .setView(container)
            .setPositiveButton(getString(R.string.btn_close), null)
            .create()
        dialog.setOnShowListener {
            dialog.getButton(AlertDialog.BUTTON_POSITIVE)?.requestFocus()
        }
        registerAndShowManagedDialog(
            dialog,
            extraKeyListener = { _, keyCode, event ->
                if (event.action == KeyEvent.ACTION_DOWN &&
                    (keyCode == KeyEvent.KEYCODE_ENTER || keyCode == KeyEvent.KEYCODE_NUMPAD_ENTER)
                ) {
                    dialog.dismiss()
                    true
                } else {
                    false
                }
            }
        )
    }

    private fun showShortcutHelpDialog() {
        val scroll = ScrollView(this).apply {
            setPadding(36, 20, 36, 20)
        }
        val container = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
        }

        container.addView(TextView(this).apply {
            text = getString(R.string.sc_dex_ime_tip)
            textSize = 12f
            setTextColor(Color.parseColor("#0F172A"))
            setBackgroundColor(Color.parseColor("#E0F2FE"))
            setPadding(20, 14, 20, 14)
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            ).apply {
                bottomMargin = (8 * resources.displayMetrics.density).toInt()
            }
        })

        fun addCategory(title: String, items: List<Pair<String, String>>) {
            container.addView(TextView(this).apply {
                text = title
                textSize = 14f
                typeface = Typeface.DEFAULT_BOLD
                setTextColor(Color.parseColor("#0284C7"))
                setPadding(0, 20, 0, 8)
            })
            for ((keys, desc) in items) {
                val row = LinearLayout(this).apply {
                    orientation = LinearLayout.HORIZONTAL
                    gravity = Gravity.CENTER_VERTICAL
                    setPadding(0, 6, 0, 6)
                }
                val keyBadge = TextView(this).apply {
                    text = keys
                    textSize = 11.5f
                    typeface = Typeface.MONOSPACE
                    setTextColor(Color.parseColor("#0F172A"))
                    setBackgroundColor(Color.parseColor("#E2E8F0"))
                    setPadding(12, 6, 12, 6)
                    layoutParams = LinearLayout.LayoutParams(
                        (148 * resources.displayMetrics.density).toInt(),
                        LinearLayout.LayoutParams.WRAP_CONTENT
                    ).apply {
                        marginEnd = (12 * resources.displayMetrics.density).toInt()
                    }
                }
                val descView = TextView(this).apply {
                    text = desc
                    textSize = 12.5f
                    layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
                }
                row.addView(keyBadge)
                row.addView(descView)
                container.addView(row)
            }
        }

        addCategory(getString(R.string.sc_cat_file), listOf(
            "Ctrl + N" to getString(R.string.sc_desc_new),
            "Ctrl + O" to getString(R.string.sc_desc_open),
            "Ctrl + S" to getString(R.string.sc_desc_save),
            "Ctrl + R / F5" to getString(R.string.cmd_reload_disk),
            "Ctrl + Shift + R" to getString(R.string.sc_desc_recent),
            "Ctrl + ," to getString(R.string.sc_desc_settings)
        ))
        addCategory(getString(R.string.sc_cat_edit), listOf(
            "Ctrl + Z / Y" to getString(R.string.sc_desc_undo_redo),
            "Ctrl + F / H" to getString(R.string.sc_desc_find_replace),
            "Ctrl + Shift + F" to getString(R.string.sc_desc_filter),
            "Ctrl + Arrows" to getString(R.string.sc_desc_word_move),
            "Ctrl + Back/Del" to getString(R.string.sc_desc_word_del),
            "Ctrl + Home/End" to getString(R.string.sc_desc_doc_edge)
        ))
        addCategory(getString(R.string.sc_cat_markdown), listOf(
            "Ctrl + Shift + C" to getString(R.string.sc_desc_md_checkbox),
            "Ctrl + 1 / 2 / 3" to getString(R.string.sc_desc_md_heading),
            "Ctrl + Shift + K" to getString(R.string.sc_desc_md_codeblock),
            "Ctrl + Shift + P" to getString(R.string.sc_desc_md_preview),
            "Enter" to getString(R.string.sc_desc_md_smart_list)
        ))
        addCategory(getString(R.string.sc_cat_tools), listOf(
            "Ctrl + D" to getString(R.string.sc_desc_diff),
            "Ctrl + Shift + O" to getString(R.string.sc_desc_remote_open),
            "Ctrl + Shift + U" to getString(R.string.sc_desc_remote_save),
            "Ctrl + P" to getString(R.string.sc_desc_publish),
            "Ctrl + T" to getString(R.string.sc_desc_theme_cycle),
            "Ctrl + B" to getString(R.string.sc_desc_bookmark_toggle),
            "F2 / Shift + F2" to getString(R.string.sc_desc_bookmark),
            "Ctrl + \\" to getString(R.string.cmd_toggle_sidebar),
            "F10" to getString(R.string.sc_desc_focus_menu),
            "F1" to getString(R.string.sc_desc_help)
        ))

        scroll.addView(container)
        AlertDialog.Builder(this)
            .setTitle(getString(R.string.shortcut_help_title))
            .setView(scroll)
            .setPositiveButton(getString(R.string.btn_ok), null)
            .setNeutralButton(getString(R.string.btn_open_user_guide)) { _, _ -> showHtmlUserGuideDialog() }
            .showManaged()
    }

    private fun showAboutDialog() {
        val versionHeader = formatAboutVersionLabel(BuildConfig.VERSION_NAME, BuildConfig.VERSION_CODE)
        val message = getString(R.string.about_message, versionHeader)
        val pad = (20 * resources.displayMetrics.density).toInt()
        val container = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(pad, pad / 2, pad, 0)
        }
        val msgView = TextView(this).apply {
            text = message
            textSize = 14f
        }
        container.addView(msgView)

        val dialog = AlertDialog.Builder(this)
            .setTitle(getString(R.string.about_title))
            .setView(container)
            .setPositiveButton(getString(R.string.btn_close), null)
            .setNeutralButton(getString(R.string.about_btn_github)) { _, _ ->
                openExternalUrl(getString(R.string.url_github_repo))
            }
            .setNegativeButton(getString(R.string.about_btn_support)) { _, _ ->
                openExternalUrl(getString(R.string.url_sponsor))
            }
            .create()

        val feedbackBtn = Button(this).apply {
            text = getString(R.string.about_btn_feedback)
            setOnClickListener {
                dialog.dismiss()
                showFeedbackDialog()
            }
        }
        val btnParams = LinearLayout.LayoutParams(
            LinearLayout.LayoutParams.MATCH_PARENT,
            LinearLayout.LayoutParams.WRAP_CONTENT
        ).apply {
            topMargin = (12 * resources.displayMetrics.density).toInt()
        }
        container.addView(feedbackBtn, btnParams)
        registerAndShowManagedDialog(dialog)
    }

    private fun showFeedbackDialog() {
        AlertDialog.Builder(this)
            .setTitle(getString(R.string.feedback_title))
            .setMessage(getString(R.string.feedback_privacy_notice))
            .setPositiveButton(getString(R.string.feedback_btn_open_issues)) { _, _ ->
                openExternalUrl("https://github.com/Mozaiq80/UnlimitedEditor/issues/new")
            }
            .setNeutralButton(getString(R.string.feedback_btn_copy_version)) { _, _ ->
                val info = "TextEdit v${BuildConfig.VERSION_NAME} (Android ${Build.VERSION.RELEASE})"
                val clipboard = getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
                clipboard.setPrimaryClip(ClipData.newPlainText("App Version", info))
                Toast.makeText(this, getString(R.string.toast_version_copied), Toast.LENGTH_SHORT).show()
            }
            .setNegativeButton(getString(R.string.btn_cancel), null)
            .showManaged()
    }

    private fun showSmartNotification(
        message: String,
        title: String? = null,
        isLongError: Boolean = false
    ) {
        if (isFinishing || isDestroyed) return
        if (shouldUseDialogForNotification(message, isLongError)) {
            val density = resources.displayMetrics.density
            val hPad = (24 * density).toInt()
            val vPad = (16 * density).toInt()
            val tv = TextView(this).apply {
                text = message
                setTextSize(TypedValue.COMPLEX_UNIT_SP, 14f)
                setLineSpacing(0f, 1.25f)
                setPadding(hPad, vPad, hPad, vPad)
                setTextIsSelectable(true)
            }
            val scroll = ScrollView(this).apply {
                addView(tv)
            }
            val resolvedTitle = title ?: getString(
                if (isLongError) R.string.dialog_error_title else R.string.dialog_notice_title
            )
            AlertDialog.Builder(this)
                .setTitle(resolvedTitle)
                .setView(scroll)
                .setPositiveButton(getString(R.string.btn_ok), null)
                .showManaged()
        } else {
            Toast.makeText(this, message, Toast.LENGTH_SHORT).show()
        }
    }

    private fun openExternalUrl(url: String) {
        try {
            startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url)))
        } catch (_: Exception) {
            showSmartNotification(getString(R.string.err_no_browser), isLongError = true)
        }
    }

    override fun dispatchKeyEvent(event: KeyEvent): Boolean {
        if (event.keyCode == KeyEvent.KEYCODE_ESCAPE || event.keyCode == KeyEvent.KEYCODE_BACK) {
            if (event.action == KeyEvent.ACTION_DOWN) {
                markEscapeActivity(isDown = true)
                if (event.repeatCount == 0) {
                    handleEscapeOrBack()
                }
                return true
            }
            if (event.action == KeyEvent.ACTION_UP) {
                markEscapeActivity(isDown = false)
                return true
            }
            return true
        }

        if ((event.keyCode == KeyEvent.KEYCODE_SHIFT_LEFT || event.keyCode == KeyEvent.KEYCODE_SHIFT_RIGHT) &&
            ::editorView.isInitialized
        ) {
            if (event.action == KeyEvent.ACTION_DOWN) editorView.isHardwareShiftPressed = true
            else if (event.action == KeyEvent.ACTION_UP) editorView.isHardwareShiftPressed = false
        }

        val isCtrl = event.isCtrlPressed || (event.metaState and KeyEvent.META_CTRL_MASK) != 0
        val isShift = event.isShiftPressed || (event.metaState and KeyEvent.META_SHIFT_MASK) != 0
        val isAlt = event.isAltPressed || (event.metaState and KeyEvent.META_ALT_MASK) != 0

        if (event.keyCode == KeyEvent.KEYCODE_TAB && !isCtrl && !isAlt &&
            ::editorView.isInitialized &&
            editorView.hasFocus() &&
            !isAppLocked &&
            activePopupMenu == null &&
            activeDiffDialog?.isShowing != true &&
            activeDialogs.none { it.isShowing }
        ) {
            if (event.action == KeyEvent.ACTION_DOWN) {
                val tabAction = LargeTextEditorView.resolveTabKeyAction(
                    isShiftPressed = isShift || editorView.isHardwareShiftPressed,
                    metaState = event.metaState
                )
                if (tabAction == LargeTextEditorView.TabKeyAction.OUTDENT) {
                    editorView.unindentSelectionOrCurrentLine()
                } else {
                    editorView.indentCurrentOrSelectedLines()
                }
            }
            return true
        }

        if (event.action == KeyEvent.ACTION_DOWN) {
            if (isCtrl && isShift && !isAlt && event.keyCode == KeyEvent.KEYCODE_P) {
                editorView.clearComposing()
                showMarkdownPreviewDialog()
                return true
            }

            val diffDialog = activeDiffDialog
            if (diffDialog != null && diffDialog.isShowing && DiffEngine.isDiffViewerCloseKey(event.keyCode)) {
                diffDialog.dismiss()
                return true
            }

            when (event.keyCode) {
                KeyEvent.KEYCODE_F1 -> { showShortcutHelpDialog(); return true }
                KeyEvent.KEYCODE_F2 -> { jumpToNextBookmark(forward = !isShift); return true }
                KeyEvent.KEYCODE_F5 -> { reloadCurrentTabFromDisk(); return true }
                KeyEvent.KEYCODE_F10 -> {
                    moveFocusToRegion(FocusCycle.nextForF10(currentFocusRegion()))
                    return true
                }
            }

            if (isCtrl) {
                when (event.keyCode) {
                    KeyEvent.KEYCODE_COMMA -> { showSettingsDialog(); return true }
                    KeyEvent.KEYCODE_N -> { createNewBlankTab(); return true }
                    KeyEvent.KEYCODE_O -> {
                        if (isShift) showRemoteStoragePickerDialog(isSaveMode = false)
                        else { pendingCompareMode = false; launchPicker(openFileLauncher, arrayOf("text/*", "*/*")) }
                        return true
                    }
                    KeyEvent.KEYCODE_P -> {
                        if (isShift) showMarkdownPreviewDialog()
                        else showPublishDialog()
                        return true
                    }
                    KeyEvent.KEYCODE_R -> {
                        if (isShift) showRecentFilesDialog()
                        else reloadCurrentTabFromDisk()
                        return true
                    }
                    KeyEvent.KEYCODE_S -> {
                        if (isShift) launchSaveAsPicker(tabs.getOrNull(currentTabIndex)?.title ?: getString(R.string.tab_untitled))
                        else saveCurrentTab()
                        return true
                    }
                    KeyEvent.KEYCODE_U -> {
                        if (isShift) {
                            showRemoteStoragePickerDialog(isSaveMode = true)
                            return true
                        }
                    }
                    KeyEvent.KEYCODE_W -> { requestCloseTab(currentTabIndex); return true }
                    KeyEvent.KEYCODE_Q -> { requestExitApp(); return true }
                    KeyEvent.KEYCODE_TAB -> {
                        if (tabs.size > 1) {
                            val next = if (isShift) (currentTabIndex - 1 + tabs.size) % tabs.size
                            else (currentTabIndex + 1) % tabs.size
                            switchToTab(next)
                        }
                        return true
                    }
                    KeyEvent.KEYCODE_Z -> { if (isShift) editorView.redo() else editorView.undo(); return true }
                    KeyEvent.KEYCODE_Y -> { editorView.redo(); return true }
                    KeyEvent.KEYCODE_M -> { editorView.toggleSelectionMode(); return true }
                    KeyEvent.KEYCODE_A -> { editorView.selectAll(); return true }
                    KeyEvent.KEYCODE_C -> {
                        if (isShift) editorView.toggleMarkdownCheckbox()
                        else editorView.copySelection()
                        return true
                    }
                    KeyEvent.KEYCODE_X -> { editorView.cutSelection(); return true }
                    KeyEvent.KEYCODE_V -> { editorView.pasteClipboard(); return true }
                    KeyEvent.KEYCODE_F -> {
                        if (isShift) showLineFilterDialog()
                        else showFindReplaceDialog()
                        return true
                    }
                    KeyEvent.KEYCODE_H -> { showFindReplaceDialog(); return true }
                    KeyEvent.KEYCODE_G -> {
                        if (isShift) showStatsDialog()
                        else showJumpDialog()
                        return true
                    }
                    KeyEvent.KEYCODE_K -> {
                        if (isShift) editorView.wrapSelectionWithCodeBlock()
                        else showCommandPalette()
                        return true
                    }
                    KeyEvent.KEYCODE_B -> {
                        if (isShift) {
                            showBookmarkListDialog()
                        } else {
                            val added = editorView.toggleBookmarkAt()
                            Toast.makeText(this, getString(if (added) R.string.toast_bookmark_added else R.string.toast_bookmark_removed), Toast.LENGTH_SHORT).show()
                        }
                        return true
                    }
                    KeyEvent.KEYCODE_BACKSLASH -> { toggleSidebar(); return true }
                    KeyEvent.KEYCODE_D -> { showComparePickerDialog(); return true }
                    KeyEvent.KEYCODE_I -> {
                        if (event.isShiftPressed) launchPicker(imagePickerLauncher, arrayOf("image/*"))
                        else showStatsDialog()
                        return true
                    }
                    KeyEvent.KEYCODE_E -> { toggleEncoding(); return true }
                    KeyEvent.KEYCODE_T -> {
                        val next = editorView.cycleTheme()
                        syncChromeColors()
                        Toast.makeText(this, getString(R.string.toast_theme_changed, getString(next.labelResId)), Toast.LENGTH_SHORT).show()
                        return true
                    }
                    KeyEvent.KEYCODE_L -> {
                        val on = editorView.toggleLineNumbers()
                        Toast.makeText(this, getString(if (on) R.string.toast_line_numbers_on else R.string.toast_line_numbers_off), Toast.LENGTH_SHORT).show()
                        return true
                    }
                    KeyEvent.KEYCODE_EQUALS, KeyEvent.KEYCODE_PLUS, KeyEvent.KEYCODE_NUMPAD_ADD -> { editorView.changeFontSize(2f); return true }
                    KeyEvent.KEYCODE_MINUS, KeyEvent.KEYCODE_NUMPAD_SUBTRACT -> { editorView.changeFontSize(-2f); return true }
                    KeyEvent.KEYCODE_0, KeyEvent.KEYCODE_NUMPAD_0 -> { editorView.resetFontSize(); return true }
                }
            }
        }
        return super.dispatchKeyEvent(event)
    }

    private fun currentFocusRegion(): FocusRegion {
        val focused = currentFocus ?: return FocusRegion.OTHER
        return when {
            focused == editorView -> FocusRegion.EDITOR
            isDescendantOf(focused, menuBar) -> FocusRegion.MENU
            isDescendantOf(focused, quickBar) -> FocusRegion.QUICK
            isDescendantOf(focused, bottomBar) -> FocusRegion.STATUS
            else -> FocusRegion.OTHER
        }
    }

    private fun isDescendantOf(view: View, ancestor: View): Boolean {
        var cur: View? = view
        while (cur != null) {
            if (cur == ancestor) return true
            cur = cur.parent as? View
        }
        return false
    }

    private fun firstFocusableChild(container: LinearLayout): View? {
        for (i in 0 until container.childCount) {
            val child = container.getChildAt(i)
            if (child.visibility == View.VISIBLE && child.isFocusable && child.isEnabled) return child
        }
        return null
    }

    private fun moveFocusToRegion(region: FocusRegion) {
        if (region != FocusRegion.MENU) {
            focusEditorCleanly()
            return
        }
        val target = firstFocusableChild(menuBar)
        if (target == null) {
            focusEditorCleanly()
            return
        }
        val focused = if (target.isInTouchMode) target.requestFocusFromTouch() else target.requestFocus()
        if (!focused) focusEditorCleanly()
    }

    private fun focusEditorCleanly() {
        if (!::editorView.isInitialized) return
        val bg = LargeTextEditorView.resolveEditorBackgroundColor(editorView.currentTheme, isFocused = true)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            editorView.defaultFocusHighlightEnabled = false
            editorContainer.defaultFocusHighlightEnabled = false
            mainContentRow.defaultFocusHighlightEnabled = false
        }
        editorView.foreground = null
        editorContainer.foreground = null
        mainContentRow.foreground = null
        editorView.setBackgroundColor(bg)
        editorContainer.setBackgroundColor(bg)
        editorView.requestFocus()
        editorView.invalidate()
    }

    private fun styleStatusText(tv: TextView, isFocused: Boolean) {
        val theme = editorView.currentTheme
        tv.background = if (isFocused) {
            GradientDrawable().apply {
                cornerRadius = dpToPx(8).toFloat()
                setColor(theme.selectionBg)
                setStroke(dpToPx(2), theme.accent)
            }
        } else null
        tv.setTextColor(theme.text)
    }

    private fun styleFlatButton(btn: TextView, isActive: Boolean = false, isFocused: Boolean = false) {
        if (!::editorView.isInitialized) return
        val theme = editorView.currentTheme
        if (btn in menuBarButtons) {
            btn.background = GradientDrawable().apply {
                cornerRadius = dpToPx(8).toFloat()
                if (isFocused) {
                    setColor(theme.selectionBg)
                    setStroke(dpToPx(2), theme.accent)
                } else {
                    setColor(Color.TRANSPARENT)
                }
            }
            btn.setTextColor(if (isFocused) theme.text else theme.topBarText)
            return
        }
        val isPageToggle = (btn == btnPhonePageToggle)
        btn.background = GradientDrawable().apply {
            cornerRadius = dpToPx(8).toFloat()
            when {
                isActive -> {
                    setColor(theme.accent)
                    if (isFocused) setStroke(dpToPx(2), theme.text)
                }
                isFocused -> {
                    setColor(theme.selectionBg)
                    setStroke(dpToPx(2), theme.accent)
                }
                isPageToggle -> {
                    setColor(theme.selectionBg)
                    setStroke(dpToPx(2), theme.accent)
                }
                else -> {
                    setColor(theme.bg)
                    setStroke(dpToPx(1), theme.chromeBorder)
                }
            }
        }
        btn.setTextColor(
            when {
                isActive -> theme.textOnAccent
                isFocused -> theme.text
                isPageToggle -> theme.text
                ::encodingText.isInitialized && btn == encodingText -> theme.infoText
                else -> theme.text
            }
        )
    }

    private fun syncChromeColors() {
        val theme = editorView.currentTheme
        val isConsole = (theme == EditorTheme.CONSOLE_CHROME)
        val topBarColor = theme.topBarBg
        val subBarColor = if (isConsole) Color.parseColor("#9FBEE7") else theme.chromeBg
        menuBar.setBackgroundColor(topBarColor)
        tabBar.setBackgroundColor(theme.chromeBg)
        quickBar.setBackgroundColor(subBarColor)
        bottomBar.setBackgroundColor(theme.chromeBg)
        menuDivider.setBackgroundColor(theme.chromeBorder)
        tabDivider.setBackgroundColor(theme.chromeBorder)
        quickDivider.setBackgroundColor(theme.chromeBorder)
        bottomDivider.setBackgroundColor(theme.chromeBorder)
        styleStatusText(statusText, statusText.isFocused)

        flatButtons.forEach { btn ->
            val active = (btn == btnSelectMode && editorView.isSelectionMode) ||
                (btn == btnScrapMode && isScrapMode)
            styleFlatButton(btn, isActive = active, isFocused = btn.isFocused)
        }
        rebuildTabBar()
        applyEmptyStateTheme(editorView.currentTheme)
        fileExplorerSidebar.applyTheme(editorView.currentTheme)
        updateInteractiveStatusBar()

        val editorBg = LargeTextEditorView.resolveEditorBackgroundColor(theme, editorView.isFocused)
        editorContainer.setBackgroundColor(editorBg)
        editorContainer.foreground = null
        mainContentRow.foreground = null
        editorView.setBackgroundColor(editorBg)
        editorView.foreground = null

        window.statusBarColor = topBarColor
        window.navigationBarColor = theme.chromeBg
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            val mask = WindowInsetsController.APPEARANCE_LIGHT_STATUS_BARS or WindowInsetsController.APPEARANCE_LIGHT_NAVIGATION_BARS
            window.insetsController?.setSystemBarsAppearance(if (theme.isLightStatusBar) mask else 0, mask)
        } else {
            @Suppress("DEPRECATION")
            window.decorView.systemUiVisibility = if (theme.isLightStatusBar) View.SYSTEM_UI_FLAG_LIGHT_STATUS_BAR else 0
        }
    }

    private fun showFindReplaceDialog() {
        val layout = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(40, 20, 40, 10)
        }
        val session = FindDialogSession(editorView.getSelectedText(), lastSearchQuery)
        val findInput = EditText(this).apply {
            hint = getString(R.string.find_input_hint)
            setText(session.query)
            setSelection(text.length)
        }
        val replaceInput = EditText(this).apply {
            hint = getString(R.string.replace_input_hint)
            setText(lastReplaceQuery)
        }

        val optionRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            setPadding(0, 10, 0, 4)
        }
        val cbRegex = CheckBox(this).apply {
            text = getString(R.string.find_opt_regex)
            isChecked = lastSearchRegex
            setPadding(0, 0, 24, 0)
        }
        val cbCase = CheckBox(this).apply {
            text = getString(R.string.find_opt_case_sensitive)
            isChecked = lastSearchCaseSensitive
        }
        optionRow.addView(cbRegex)
        optionRow.addView(cbCase)

        val statusTv = TextView(this).apply {
            textSize = 12f
            setTextColor(Color.parseColor("#64748B"))
            setPadding(4, 6, 4, 8)
            visibility = View.GONE
        }

        val actionRow1 = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            setPadding(0, 8, 0, 4)
        }
        val actionRow2 = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            setPadding(0, 4, 0, 4)
        }

        val btnPrev = Button(this).apply {
            text = getString(R.string.btn_find_prev)
            layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f).apply { marginEnd = 6 }
        }
        val btnNext = Button(this).apply {
            text = getString(R.string.btn_find_next)
            layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f).apply { marginStart = 6 }
        }
        val btnReplace = Button(this).apply {
            text = getString(R.string.btn_replace_one)
            layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f).apply { marginEnd = 6 }
        }
        val btnReplaceAll = Button(this).apply {
            text = getString(R.string.btn_replace_all)
            layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f).apply { marginStart = 6 }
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

        val dialog = AlertDialog.Builder(this)
            .setTitle(getString(R.string.cmd_replace))
            .setView(layout)
            .setNegativeButton(getString(R.string.btn_close), null)
            .create()

        fun syncQueryState(): Triple<String, Boolean, Boolean>? {
            val q = findInput.text.toString()
            val r = replaceInput.text.toString()
            val useRe = cbRegex.isChecked
            val ignoreCase = !cbCase.isChecked
            session.updateQueryFromUserInput(q)
            lastSearchQuery = q
            lastReplaceQuery = r
            lastSearchRegex = useRe
            lastSearchCaseSensitive = cbCase.isChecked
            if (useRe && !editorView.isValidRegex(q)) {
                statusTv.text = getString(R.string.err_invalid_regex)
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
                statusTv.text = getString(R.string.find_status_not_found)
                statusTv.visibility = View.VISIBLE
            }
        }

        btnNext.setOnClickListener {
            val (q, useRe, ignoreCase) = syncQueryState() ?: return@setOnClickListener
            val found = editorView.findNext(q, useRegex = useRe, ignoreCase = ignoreCase)
            session.onEditorSelectionChangedDuringSession(editorView.getSelectedText())
            if (!found) {
                statusTv.text = getString(R.string.find_status_not_found)
                statusTv.visibility = View.VISIBLE
            }
        }

        btnReplace.setOnClickListener {
            val (q, useRe, ignoreCase) = syncQueryState() ?: return@setOnClickListener
            val r = replaceInput.text.toString()
            val ok = editorView.replaceCurrent(q, r, useRegex = useRe, ignoreCase = ignoreCase)
            session.onEditorSelectionChangedDuringSession(editorView.getSelectedText())
            if (!ok) {
                statusTv.text = getString(R.string.replace_status_not_found)
                statusTv.visibility = View.VISIBLE
            }
        }

        btnReplaceAll.setOnClickListener {
            val (q, useRe, ignoreCase) = syncQueryState() ?: return@setOnClickListener
            val r = replaceInput.text.toString()
            val cnt = editorView.replaceAll(q, r, useRegex = useRe, ignoreCase = ignoreCase)
            session.onEditorSelectionChangedDuringSession(editorView.getSelectedText())
            if (cnt >= 0) {
                statusTv.text = getString(R.string.replace_status_count, cnt)
                statusTv.visibility = View.VISIBLE
            }
        }

        registerAndShowManagedDialog(dialog)
    }

    private fun showLineFilterDialog() {
        val rootLayout = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(36, 20, 36, 12)
        }

        val inputRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        val patternInput = EditText(this).apply {
            hint = getString(R.string.filter_input_hint)
            setText(lastFilterPattern)
            setSelection(text.length)
            layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
        }
        val btnRun = Button(this).apply {
            text = getString(R.string.filter_btn_run)
        }
        inputRow.addView(patternInput)
        inputRow.addView(btnRun)

        val optRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            setPadding(0, 6, 0, 8)
        }
        val cbRegex = CheckBox(this).apply {
            text = getString(R.string.filter_opt_regex)
            isChecked = lastFilterRegex
            setPadding(0, 0, 16, 0)
        }
        val cbCase = CheckBox(this).apply {
            text = getString(R.string.filter_opt_case)
            isChecked = lastFilterCaseSensitive
            setPadding(0, 0, 16, 0)
        }
        val cbInvert = CheckBox(this).apply {
            text = getString(R.string.filter_opt_invert)
            isChecked = lastFilterInvert
        }
        optRow.addView(cbRegex)
        optRow.addView(cbCase)
        optRow.addView(cbInvert)

        val countTv = TextView(this).apply {
            text = getString(R.string.filter_initial_hint)
            textSize = 12f
            typeface = Typeface.DEFAULT_BOLD
            setTextColor(Color.parseColor("#0284C7"))
            setPadding(4, 4, 4, 10)
        }

        val listScroll = ScrollView(this).apply {
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                (resources.displayMetrics.heightPixels * 0.42f).toInt()
            )
            setBackgroundColor(Color.parseColor("#F8FAFC"))
        }
        val resultContainer = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(8, 8, 8, 8)
        }
        listScroll.addView(resultContainer)

        rootLayout.addView(inputRow)
        rootLayout.addView(optRow)
        rootLayout.addView(countTv)
        rootLayout.addView(listScroll)

        var currentMatches: List<Pair<Int, String>> = emptyList()

        val dialog = AlertDialog.Builder(this)
            .setTitle(getString(R.string.dialog_filter_title, tabs[currentTabIndex].title))
            .setView(rootLayout)
            .setPositiveButton(getString(R.string.filter_btn_extract_tab)) { _, _ ->
                if (currentMatches.isEmpty()) {
                    Toast.makeText(this, getString(R.string.toast_filter_no_results), Toast.LENGTH_SHORT).show()
                } else {
                    val defaultCs = try { Charset.forName(EditorSettings.defaultEncoding) } catch (_: Exception) { Charsets.UTF_8 }
                    val extractedLines = ArrayList<String>(currentMatches.size)
                    for ((_, lineText) in currentMatches) {
                        extractedLines.add(lineText)
                    }
                    val baseTitle = tabs[currentTabIndex].title.substringBeforeLast('.')
                    val newTab = TabSession(
                        title = getString(R.string.filter_result_filename, baseTitle),
                        encoding = defaultCs,
                        lines = extractedLines,
                        isModified = true
                    )
                    tabs.add(newTab)
                    switchToTab(tabs.size - 1)
                    Toast.makeText(this, getString(R.string.toast_filter_extracted, extractedLines.size), Toast.LENGTH_SHORT).show()
                }
            }
            .setNegativeButton(getString(R.string.btn_close), null)
            .create()

        fun executeFilter() {
            val pat = patternInput.text.toString()
            val useRe = cbRegex.isChecked
            val ignoreCase = !cbCase.isChecked
            val invert = cbInvert.isChecked

            lastFilterPattern = pat
            lastFilterRegex = useRe
            lastFilterCaseSensitive = cbCase.isChecked
            lastFilterInvert = invert

            resultContainer.removeAllViews()
            if (pat.isEmpty()) {
                currentMatches = emptyList()
                countTv.text = getString(R.string.filter_status_enter_pattern)
                return
            }
            if (useRe && !editorView.isValidRegex(pat)) {
                currentMatches = emptyList()
                countTv.text = getString(R.string.err_invalid_regex)
                return
            }

            currentMatches = editorView.filterLines(pat, useRegex = useRe, ignoreCase = ignoreCase, invertMatch = invert)
            val total = editorView.getTotalLines()
            val previewLimit = 500
            val suffix = if (currentMatches.size > previewLimit) {
                " " + getString(R.string.filter_preview_limit_suffix, previewLimit)
            } else ""
            countTv.text = getString(R.string.filter_status_match_count, total, currentMatches.size, suffix)

            val shown = if (currentMatches.size > previewLimit) currentMatches.subList(0, previewLimit) else currentMatches
            for ((lineIdx, lineText) in shown) {
                val itemTv = TextView(this).apply {
                    text = "${(lineIdx + 1).toString().padStart(4, ' ')} | $lineText"
                    textSize = 12f
                    typeface = Typeface.MONOSPACE
                    setTextColor(Color.parseColor("#1E293B"))
                    setPadding(12, 10, 12, 10)
                    isFocusable = true
                    setOnClickListener {
                        dialog.dismiss()
                        editorView.goToLineAndCol(lineIdx + 1, 1)
                    }
                }
                val divider = View(this).apply {
                    setBackgroundColor(Color.parseColor("#E2E8F0"))
                    layoutParams = LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, 1)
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

        registerAndShowManagedDialog(dialog)
        if (lastFilterPattern.isNotEmpty()) {
            executeFilter()
        }
    }

    private fun showJumpDialog() {
        val layout = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(40, 20, 40, 10)
        }
        val lineInput = EditText(this).apply {
            id = View.generateViewId()
            hint = getString(R.string.goto_line_hint, editorView.getTotalLines())
            isSingleLine = true
            inputType = InputType.TYPE_CLASS_NUMBER
            imeOptions = EditorInfo.IME_ACTION_GO
        }
        val colInput = EditText(this).apply {
            id = View.generateViewId()
            hint = getString(R.string.goto_col_hint)
            isSingleLine = true
            inputType = InputType.TYPE_CLASS_NUMBER
            imeOptions = EditorInfo.IME_ACTION_DONE
        }
        layout.addView(lineInput)
        layout.addView(colInput)

        val dialog = AlertDialog.Builder(this)
            .setTitle(getString(R.string.dialog_goto_title))
            .setView(layout)
            .setPositiveButton(getString(R.string.btn_goto), null)
            .setNegativeButton(getString(R.string.btn_cancel), null)
            .create()

        fun executeJumpAndDismiss(): Boolean {
            val target = parseJumpTarget(lineInput.text.toString(), colInput.text.toString()) ?: return false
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
            if (isJumpSubmitEditorAction(actionId, event)) {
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

        registerAndShowManagedDialog(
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

    private fun showStatsDialog() {
        val stats = editorView.getDocumentStatsData()
        val msg = getString(
            R.string.dialog_stats_body,
            stats.totalCharsWithSpaces,
            stats.totalCharsWithoutSpaces,
            stats.wordCount,
            stats.lineCount,
            stats.visualLineCount,
            stats.selectedChars,
            stats.bookmarkCount
        )
        AlertDialog.Builder(this)
            .setTitle(getString(R.string.dialog_stats_title))
            .setMessage(msg)
            .setPositiveButton(getString(R.string.btn_close), null)
            .showManaged()
    }

    private fun showCommandPalette() {
        val commands = listOf(
            CommandItem("new_file", getString(R.string.cmd_new_file), "new file 새 파일 blank", "Ctrl+N") { createNewBlankTab() },
            CommandItem("open_saf", getString(R.string.cmd_open_file), "open file saf 열기 파일", "Ctrl+O") { launchPicker(openFileLauncher, arrayOf("*/*")) },
            CommandItem("reload_disk", getString(R.string.cmd_reload_disk), "reload revert disk 다시 불러오기 원본", "Ctrl+R / F5") { reloadCurrentTabFromDisk() },
            CommandItem("open_folder", getString(R.string.cmd_toggle_sidebar), "sidebar explorer folder 사이드바 탐색기 폴더", "Ctrl+\\") { toggleSidebar() },
            CommandItem("save", getString(R.string.cmd_save), "save 저장", "Ctrl+S") { saveCurrentTab() },
            CommandItem("save_as", getString(R.string.cmd_save_as), "save as 다른 이름으로 저장", "Ctrl+Shift+S") { launchSaveAsPicker(tabs.getOrNull(currentTabIndex)?.title ?: getString(R.string.tab_untitled)) },
            CommandItem("recent", getString(R.string.cmd_recent_files), "recent files 최근 파일", "Ctrl+Shift+R") { showRecentFilesDialog() },
            CommandItem("webdav_open", getString(R.string.cmd_webdav_open), "webdav open server 원격 열기", "") { showWebDavBrowserDialog(isSaveMode = false) },
            CommandItem("remote_open", getString(R.string.cmd_remote_open), "import pull webdav github notion remote 원격 저장소 불러오기 열기", "Ctrl+Shift+O") { showRemoteStoragePickerDialog(isSaveMode = false) },
            CommandItem("remote_save", getString(R.string.cmd_remote_save), "export save copy webdav github notion saf storage 다른 저장소 저장 전송", "Ctrl+Shift+U") { showRemoteStoragePickerDialog(isSaveMode = true) },
            CommandItem("webdav_cfg", getString(R.string.cmd_webdav_config), "webdav config settings 서버 설정", "") { showWebDavConfigDialog() },
            CommandItem("compare", getString(R.string.cmd_compare), "compare diff 비교", "Ctrl+D") { showComparePickerDialog() },
            CommandItem("find", getString(R.string.cmd_find), "find search 찾기 검색", "Ctrl+F") { showFindReplaceDialog() },
            CommandItem("replace", getString(R.string.cmd_replace), "replace 바꾸기 치환", "Ctrl+H") { showFindReplaceDialog() },
            CommandItem("line_sort_asc", getString(R.string.line_tool_sort_asc), "sort lines ascending 오름차순 줄 정렬", "") { editorView.applyLineTransform { LargeTextEditorView.sortLinesAscending(it) } },
            CommandItem("line_sort_desc", getString(R.string.line_tool_sort_desc), "sort lines descending 내림차순 줄 정렬", "") { editorView.applyLineTransform { LargeTextEditorView.sortLinesDescending(it) } },
            CommandItem("line_unique", getString(R.string.line_tool_remove_dups), "unique remove duplicate lines 중복 줄 제거", "") { editorView.applyLineTransform { LargeTextEditorView.removeDuplicateLines(it) } },
            CommandItem("line_clean", getString(R.string.line_tool_trim_and_clean), "trim trailing whitespace blank lines 공백 빈 줄 제거", "") { editorView.applyLineTransform { LargeTextEditorView.trimTrailingAndRemoveBlankLines(it) } },
            CommandItem("stats", getString(R.string.cmd_stats), "stats count words chars 문서 통계 글자 단어", "Ctrl+Shift+G") { showStatsDialog() },
            CommandItem("goto", getString(R.string.cmd_goto_line), "goto line jump 줄 이동", "Ctrl+G") { showJumpDialog() },
            CommandItem("bookmark_list", getString(R.string.cmd_bookmarks), "bookmark list 북마크 목록", "Ctrl+Shift+B") { showBookmarkListDialog() },
            CommandItem("bookmark_next", getString(R.string.cmd_next_bookmark), "next bookmark 다음 북마크", "F2") { jumpToNextBookmark(forward = true) },
            CommandItem("theme", getString(R.string.cmd_switch_theme), "theme color 테마 색상", "Ctrl+T") { showThemePickerDialog() },
            CommandItem("encoding", getString(R.string.cmd_change_encoding), "encoding charset 인코딩", "Ctrl+E") { toggleEncoding() },
            CommandItem("line_ending", getString(R.string.cmd_line_ending), "line ending lf crlf 줄바꿈", "") { showLineEndingDialog() },
            CommandItem("syntax", getString(R.string.cmd_syntax_lang), "syntax language highlight 구문 언어", "") { showSyntaxLanguageDialog() },
            CommandItem("md_preview", getString(R.string.cmd_md_preview), "markdown preview html 마크다운 미리보기", "Ctrl+Shift+P") { showMarkdownPreviewDialog() },
            CommandItem("publish", getString(R.string.cmd_publish), "publish wordpress github notion 외부 발행 게시", "Ctrl+P") { showPublishDialog() },
            CommandItem("lock", getString(R.string.cmd_app_lock), "lock biometric security 잠금 생체", "") { if (canUseAppLock()) lockApp(triggerPrompt = true) },
            CommandItem("settings", getString(R.string.cmd_settings), "settings preferences 설정", "Ctrl+,") { showSettingsDialog() },
            CommandItem("shortcuts", getString(R.string.cmd_shortcuts), "shortcuts help 단축키 도움말", "F1") { showShortcutHelpDialog() },
            CommandItem("user_guide", getString(R.string.cmd_user_guide), "user guide welcome html 시작하기 사용 설명서 가이드", "") { showHtmlUserGuideDialog() },
            CommandItem("close_tab", getString(R.string.cmd_close_tab), "close tab 탭 닫기", "Ctrl+W") { requestCloseTab(currentTabIndex) },
            CommandItem("zoom_in", getString(R.string.cmd_zoom_in), "zoom in font larger 글자 크게", "Ctrl++") { editorView.changeFontSize(2f) },
            CommandItem("zoom_out", getString(R.string.cmd_zoom_out), "zoom out font smaller 글자 작게", "Ctrl+-") { editorView.changeFontSize(-2f) }
        )
        var paletteDialog: android.app.Dialog? = null
        paletteDialog = CommandPalette.show(this, editorView.currentTheme, commands) {
            paletteDialog?.let { activeDialogs.remove(it) }
            restoreEditorFocusIfIdle()
        }
        activeDialogs.removeAll { !it.isShowing }
        activeDialogs.addLast(paletteDialog)
    }

    private fun updateInteractiveStatusBar() {
        val tab = tabs.getOrNull(currentTabIndex)
        lineEndingText.text = tab?.lineEnding ?: "LF"
        val lang = editorView.getSyntaxLanguage()
        syntaxText.text = lang.name.replace("_", "/")
        themeText.text = getString(editorView.currentTheme.labelResId)
        updateStatusBarCompactness()
    }

    private fun updateStatusBarCompactness() {
        val widthDp = resources.configuration.screenWidthDp
        lineEndingText.visibility = if (widthDp < 480) View.GONE else View.VISIBLE
        syntaxText.visibility = if (widthDp < 560) View.GONE else View.VISIBLE
    }

    private fun showLineEndingDialog() {
        val tab = tabs.getOrNull(currentTabIndex) ?: return
        val options = arrayOf("LF (Unix / macOS)", "CRLF (Windows)")
        val checked = if (tab.lineEnding == "CRLF") 1 else 0
        AlertDialog.Builder(this)
            .setTitle(getString(R.string.status_line_ending_title))
            .setSingleChoiceItems(options, checked) { dialog, which ->
                tab.lineEnding = if (which == 1) "CRLF" else "LF"
                tab.isModified = true
                updateInteractiveStatusBar()
                rebuildTabBar()
                dialog.dismiss()
            }
            .setNegativeButton(android.R.string.cancel, null)
            .showManaged()
    }

    private fun showSyntaxLanguageDialog() {
        val langs = SyntaxHighlighter.Lang.values()
        val names = langs.map { it.name.replace("_", "/") }.toTypedArray()
        val current = editorView.getSyntaxLanguage()
        val checked = langs.indexOf(current).coerceAtLeast(0)
        AlertDialog.Builder(this)
            .setTitle(getString(R.string.status_syntax_title))
            .setSingleChoiceItems(names, checked) { dialog, which ->
                val chosenLang = langs[which]
                if (tabs.isEmpty() || currentTabIndex < 0 || currentTabIndex !in tabs.indices) {
                    val defaultCs = try { Charset.forName(EditorSettings.defaultEncoding) } catch (_: Exception) { Charsets.UTF_8 }
                    val baseUntitled = getString(R.string.tab_untitled).substringBeforeLast('.')
                    val newIdx = createTabForSelectedLanguage(tabs, currentTabIndex, chosenLang, defaultCs, baseUntitled)
                    switchToTab(newIdx)
                    editorView.setSyntaxLanguage(chosenLang)
                    saveOpenTabsState()
                } else {
                    editorView.setSyntaxLanguage(chosenLang)
                }
                updateInteractiveStatusBar()
                dialog.dismiss()
            }
            .setNegativeButton(android.R.string.cancel, null)
            .showManaged()
    }

    private fun showThemePickerDialog() {
        val themes = EditorTheme.values()
        val names = themes.map { getString(it.labelResId) }.toTypedArray()
        val checked = themes.indexOf(editorView.currentTheme).coerceAtLeast(0)
        AlertDialog.Builder(this)
            .setTitle(getString(R.string.status_theme_title))
            .setSingleChoiceItems(names, checked) { dialog, which ->
                val chosen = themes[which]
                EditorSettings.themeIndex = which
                EditorSettings.save(this)
                editorView.applyTheme(chosen)
                syncChromeColors()
                dialog.dismiss()
            }
            .setNegativeButton(android.R.string.cancel, null)
            .showManaged()
    }

    private fun buildEmptyStateView(): ScrollView {
        emptyStateButtons.clear()
        val container = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER
            setPadding(48, 64, 48, 64)
        }

        val title = TextView(this).apply {
            text = "UnlimitedEditor"
            textSize = 26f
            typeface = Typeface.DEFAULT_BOLD
            gravity = Gravity.CENTER
            setPadding(0, 0, 0, 8)
            tag = "empty_title"
        }

        val subtitle = TextView(this).apply {
            text = getString(R.string.empty_state_subtitle)
            textSize = 14f
            gravity = Gravity.CENTER
            setPadding(0, 0, 0, 36)
            tag = "empty_subtitle"
        }

        container.addView(title)
        container.addView(subtitle)

        fun addActionBtn(label: String, onClick: () -> Unit) {
            val btn = TextView(this).apply {
                text = label
                textSize = 15f
                typeface = Typeface.DEFAULT_BOLD
                gravity = Gravity.CENTER
                setPadding(32, 22, 32, 22)
                setOnClickListener { onClick() }
            }
            emptyStateButtons.add(btn)
            container.addView(btn, LinearLayout.LayoutParams(
                (280 * resources.displayMetrics.density).toInt(),
                LinearLayout.LayoutParams.WRAP_CONTENT
            ).apply { bottomMargin = 16 })
        }

        addActionBtn(getString(R.string.empty_btn_new_file)) { createNewBlankTab() }
        addActionBtn(getString(R.string.empty_btn_open_saf)) { launchPicker(openFileLauncher, arrayOf("*/*")) }
        addActionBtn(getString(R.string.empty_btn_open_webdav)) { showWebDavBrowserDialog(isSaveMode = false) }
        addActionBtn(getString(R.string.empty_btn_recent)) { showRecentFilesDialog() }

        return ScrollView(this).apply {
            isFillViewport = true
            visibility = View.GONE
            addView(container)
        }
    }

    private fun applyEmptyStateTheme(theme: EditorTheme) {
        emptyStateView.setBackgroundColor(theme.bg)
        emptyStateView.findViewWithTag<TextView>("empty_title")?.setTextColor(theme.text)
        emptyStateView.findViewWithTag<TextView>("empty_subtitle")?.setTextColor(theme.gutterText)
        emptyStateButtons.forEach { btn ->
            btn.setTextColor(theme.text)
            btn.background = android.graphics.drawable.GradientDrawable().apply {
                setColor(theme.chromeBg)
                setStroke(2, theme.chromeBorder)
                cornerRadius = 14f
            }
        }
    }

    private fun updateEmptyState() {
        if (tabs.isEmpty()) {
            editorView.visibility = View.GONE
            emptyStateView.visibility = View.VISIBLE
            applyEmptyStateTheme(editorView.currentTheme)
        } else {
            emptyStateView.visibility = View.GONE
            editorView.visibility = View.VISIBLE
        }
    }

    private fun toggleSidebar() {
        isSidebarVisible = !isSidebarVisible
        updateSidebarLayout(refreshData = true)
    }

    private fun updateSidebarLayout(refreshData: Boolean = true) {
        val parentOfSidebar = fileExplorerSidebar.parent as? ViewGroup
        parentOfSidebar?.removeView(fileExplorerSidebar)
        (sidebarScrim.parent as? ViewGroup)?.removeView(sidebarScrim)

        if (!isSidebarVisible) {
            fileExplorerSidebar.visibility = View.GONE
            drawerOverlay.visibility = View.GONE
            sidebarScrim.visibility = View.GONE
            return
        }

        fileExplorerSidebar.visibility = View.VISIBLE
        fileExplorerSidebar.onDisplayMetricsChanged()
        val sidebarWidthPx = FileExplorerSidebar.computeScaledSidebarWidthPx(resources.displayMetrics.density)
        val isWide = resources.configuration.screenWidthDp >= 720

        if (isWide) {
            drawerOverlay.visibility = View.GONE
            sidebarScrim.visibility = View.GONE
            mainContentRow.addView(
                fileExplorerSidebar,
                0,
                LinearLayout.LayoutParams(sidebarWidthPx, LinearLayout.LayoutParams.MATCH_PARENT)
            )
        } else {
            drawerOverlay.visibility = View.VISIBLE
            sidebarScrim.visibility = View.VISIBLE
            drawerOverlay.addView(
                sidebarScrim,
                FrameLayout.LayoutParams(FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.MATCH_PARENT)
            )
            drawerOverlay.addView(
                fileExplorerSidebar,
                FrameLayout.LayoutParams(sidebarWidthPx, FrameLayout.LayoutParams.MATCH_PARENT, Gravity.START)
            )
        }
        if (refreshData) {
            fileExplorerSidebar.refresh()
        }
    }

    class FindDialogSession(
        initialSelectedText: String?,
        lastQuery: String
    ) {
        var query: String = initialSelectedText
            ?.takeIf { it.isNotEmpty() && !it.contains('\n') }
            ?: lastQuery
            private set

        fun updateQueryFromUserInput(newQuery: String) {
            query = newQuery
        }

        fun onEditorSelectionChangedDuringSession(@Suppress("UNUSED_PARAMETER") newSelectedText: String?) {
            // Preserve user's search query/regex pattern during sequential Find Next/Prev/Replace
        }
    }

    enum class DuplicateOpenAction { OPEN_NEW, SWITCH_EXISTING, PROMPT_MODIFIED }

    data class DuplicateCheckResult(
        val action: DuplicateOpenAction,
        val existingIndex: Int = -1
    )

    companion object {
        const val SESSION_DRAFT_MAX_BYTES = 512 * 1024

        fun checkDuplicateLocalUri(tabs: List<TabSession>, targetUriString: String): DuplicateCheckResult {
            val idx = tabs.indexOfFirst { it.uri?.toString() == targetUriString }
            if (idx < 0) return DuplicateCheckResult(DuplicateOpenAction.OPEN_NEW, -1)
            val action = if (tabs[idx].isModified) DuplicateOpenAction.PROMPT_MODIFIED else DuplicateOpenAction.SWITCH_EXISTING
            return DuplicateCheckResult(action, idx)
        }

        fun checkDuplicateWebDavUrl(tabs: List<TabSession>, targetWebDavUrl: String): DuplicateCheckResult {
            val idx = tabs.indexOfFirst { it.webDavUrl == targetWebDavUrl }
            if (idx < 0) return DuplicateCheckResult(DuplicateOpenAction.OPEN_NEW, -1)
            val action = if (tabs[idx].isModified) DuplicateOpenAction.PROMPT_MODIFIED else DuplicateOpenAction.SWITCH_EXISTING
            return DuplicateCheckResult(action, idx)
        }

        fun checkDuplicateGitHubPath(tabs: List<TabSession>, targetPath: String): DuplicateCheckResult {
            val normalizedTarget = targetPath.trim().trim('/')
            if (normalizedTarget.isEmpty()) return DuplicateCheckResult(DuplicateOpenAction.OPEN_NEW, -1)
            val idx = tabs.indexOfFirst { it.remoteGitHubPath?.trim()?.trim('/') == normalizedTarget }
            if (idx < 0) return DuplicateCheckResult(DuplicateOpenAction.OPEN_NEW, -1)
            val action = if (tabs[idx].isModified) DuplicateOpenAction.PROMPT_MODIFIED else DuplicateOpenAction.SWITCH_EXISTING
            return DuplicateCheckResult(action, idx)
        }

        fun checkDuplicateNotionPageId(tabs: List<TabSession>, targetPageId: String): DuplicateCheckResult {
            val normalizedTarget = PublishManager.normalizeNotionPageId(targetPageId)
            if (normalizedTarget.isEmpty()) return DuplicateCheckResult(DuplicateOpenAction.OPEN_NEW, -1)
            val idx = tabs.indexOfFirst {
                val existingId = it.notionPageId?.let { id -> PublishManager.normalizeNotionPageId(id) }.orEmpty()
                existingId.isNotEmpty() && existingId == normalizedTarget
            }
            if (idx < 0) return DuplicateCheckResult(DuplicateOpenAction.OPEN_NEW, -1)
            val action = if (tabs[idx].isModified) DuplicateOpenAction.PROMPT_MODIFIED else DuplicateOpenAction.SWITCH_EXISTING
            return DuplicateCheckResult(action, idx)
        }

        fun shouldSerializeDraftContent(lines: List<String>, maxBytes: Int = SESSION_DRAFT_MAX_BYTES): Boolean {
            var approxBytes = 0
            for (l in lines) {
                approxBytes += l.length * 2 + 2
                if (approxBytes > maxBytes) return false
            }
            return true
        }

        fun resolveInitialWebDavDirUrl(
            tabs: List<TabSession>,
            currentTabIndex: Int,
            defaultBaseUrl: String
        ): String {
            val activeDavUrl = tabs.getOrNull(currentTabIndex)?.webDavUrl?.trim()
            if (!activeDavUrl.isNullOrEmpty()) {
                val parent = activeDavUrl.substringBeforeLast('/', "")
                if (parent.startsWith("http://") || parent.startsWith("https://")) {
                    return WebDavClient.normalizeDirUrl("$parent/")
                }
            }
            val base = defaultBaseUrl.trim()
            return if (base.isNotEmpty()) WebDavClient.normalizeDirUrl(base) else ""
        }

        fun defaultExtensionForLang(lang: SyntaxHighlighter.Lang): String = when (lang) {
            SyntaxHighlighter.Lang.MARKDOWN -> "md"
            SyntaxHighlighter.Lang.KOTLIN_JAVA -> "kt"
            SyntaxHighlighter.Lang.PYTHON -> "py"
            SyntaxHighlighter.Lang.JS_TS -> "js"
            SyntaxHighlighter.Lang.C_CPP -> "cpp"
            SyntaxHighlighter.Lang.HTML_XML -> "html"
            SyntaxHighlighter.Lang.JSON -> "json"
            SyntaxHighlighter.Lang.SQL -> "sql"
            SyntaxHighlighter.Lang.SHELL_PS -> "sh"
            SyntaxHighlighter.Lang.LUA -> "lua"
            SyntaxHighlighter.Lang.PLAIN -> "txt"
        }

        fun createTabForSelectedLanguage(
            tabs: MutableList<TabSession>,
            currentTabIndex: Int,
            chosenLang: SyntaxHighlighter.Lang,
            defaultEncoding: Charset = Charsets.UTF_8,
            untitledBaseName: String = "Untitled"
        ): Int {
            if (tabs.isEmpty() || currentTabIndex < 0 || currentTabIndex !in tabs.indices) {
                val ext = defaultExtensionForLang(chosenLang)
                val base = untitledBaseName.trim().ifEmpty { "Untitled" }
                tabs.add(
                    TabSession(
                        title = "$base.$ext",
                        encoding = defaultEncoding,
                        syntaxLangOverride = chosenLang
                    )
                )
                return tabs.lastIndex
            }
            tabs[currentTabIndex].syntaxLangOverride = chosenLang
            return currentTabIndex
        }

        fun applyTabRename(tab: TabSession, newTitle: String): Boolean {
            val trimmed = newTitle.trim()
            if (trimmed.isEmpty() || trimmed == tab.title) return false
            tab.title = trimmed
            tab.syntaxLangOverride = null
            return true
        }

        enum class TabSaveRoute {
            LOCAL_SAF,
            WEBDAV,
            GITHUB,
            NOTION,
            SAVE_AS_SAF
        }

        fun resolveTabSourceBadgePrefix(tab: TabSession): String = when {
            !tab.webDavUrl.isNullOrBlank() -> "[W] "
            !tab.notionPageId.isNullOrBlank() -> "[N] "
            !tab.remoteGitHubPath.isNullOrBlank() -> "[G] "
            else -> ""
        }

        fun formatTabDisplayTitle(tab: TabSession): String {
            val modPrefix = if (tab.isModified) "\u25CF " else ""
            val sourcePrefix = resolveTabSourceBadgePrefix(tab)
            return "$modPrefix$sourcePrefix${tab.title}"
        }

        fun resolveTabSaveRoute(
            hasLocalUri: Boolean,
            webDavUrl: String?,
            remoteGitHubPath: String?,
            notionPageId: String?
        ): TabSaveRoute = when {
            hasLocalUri -> TabSaveRoute.LOCAL_SAF
            !webDavUrl.isNullOrBlank() -> TabSaveRoute.WEBDAV
            !remoteGitHubPath.isNullOrBlank() -> TabSaveRoute.GITHUB
            !notionPageId.isNullOrBlank() -> TabSaveRoute.NOTION
            else -> TabSaveRoute.SAVE_AS_SAF
        }

        fun resolveTabSaveRoute(tab: TabSession): TabSaveRoute =
            resolveTabSaveRoute(tab.uri != null, tab.webDavUrl, tab.remoteGitHubPath, tab.notionPageId)

        fun getTabSourceMode(tab: TabSession): FileExplorerSidebar.Mode? = when (resolveTabSaveRoute(tab)) {
            TabSaveRoute.LOCAL_SAF -> FileExplorerSidebar.Mode.SAF
            TabSaveRoute.WEBDAV -> FileExplorerSidebar.Mode.WEBDAV
            TabSaveRoute.GITHUB -> FileExplorerSidebar.Mode.GITHUB
            TabSaveRoute.NOTION -> FileExplorerSidebar.Mode.NOTION
            TabSaveRoute.SAVE_AS_SAF -> null
        }

        fun shouldConfirmCrossStorageSave(tab: TabSession, targetMode: FileExplorerSidebar.Mode): Boolean {
            val effectiveSource = getTabSourceMode(tab) ?: FileExplorerSidebar.Mode.SAF
            return effectiveSource != targetMode
        }

        data class PublishDialogInitialState(
            val initialTitle: String,
            val initialTargetIndex: Int,
            val showNotionModeSelector: Boolean
        )

        fun resolvePublishDialogInitialState(
            tab: TabSession,
            lastTargetIndex: Int,
            untitledFallback: String = "Untitled"
        ): PublishDialogInitialState {
            val hasNotionPage = !tab.notionPageId.isNullOrBlank()
            val initialTitle = if (hasNotionPage && !tab.notionTitle.isNullOrBlank()) {
                tab.notionTitle!!.trim()
            } else {
                MarkdownConverter.extractTitle(tab.lines, tab.title, untitledFallback)
            }
            val targetIdx = if (tab.uri == null && hasNotionPage) {
                PublishTargetType.NOTION.ordinal
            } else {
                lastTargetIndex.coerceIn(0, PublishTargetType.values().lastIndex)
            }
            val selectedTarget = PublishTargetType.values().getOrNull(targetIdx) ?: PublishTargetType.WORDPRESS
            return PublishDialogInitialState(
                initialTitle = initialTitle,
                initialTargetIndex = targetIdx,
                showNotionModeSelector = selectedTarget == PublishTargetType.NOTION && hasNotionPage
            )
        }

        fun isDefaultOrExtensionlessTabTitle(title: String): Boolean {
            val trimmed = title.trim()
            if (trimmed.isEmpty()) return true
            val dotIdx = trimmed.lastIndexOf('.')
            if (dotIdx <= 0 || dotIdx == trimmed.lastIndex) return true
            val base = trimmed.substring(0, dotIdx).trim().lowercase(Locale.ROOT)
            val untitledPrefixes = listOf(
                "\uC81C\uBAA9\uC5C6\uC74C",
                "\uC81C\uBAA9 \uC5C6\uC74C",
                "untitled",
                "sin_título",
                "sin título",
                "sem_título",
                "sem título",
                "未命名",
                "無題"
            )
            return untitledPrefixes.any { prefix ->
                base == prefix ||
                    base.startsWith("${prefix}_") ||
                    base.startsWith("${prefix}-") ||
                    base.startsWith("$prefix ") ||
                    (base.startsWith(prefix) && base.substring(prefix.length).all { it.isDigit() })
            }
        }

        fun applyPostNotionPublishMetadata(
            tab: TabSession,
            publishedPageId: String?,
            publishedTitle: String,
            currentLang: SyntaxHighlighter.Lang
        ): Boolean {
            var changed = false
            val normalizedId = publishedPageId?.let { PublishManager.normalizeNotionPageId(it) }.orEmpty()
            if (normalizedId.isNotEmpty() && tab.notionPageId != normalizedId) {
                tab.notionPageId = normalizedId
                changed = true
            }
            val cleanTitle = publishedTitle.trim()
            if (cleanTitle.isNotEmpty() && tab.notionTitle != cleanTitle) {
                tab.notionTitle = cleanTitle
                changed = true
            }
            if (tab.uri == null && cleanTitle.isNotEmpty() && isDefaultOrExtensionlessTabTitle(tab.title)) {
                val safeBase = cleanTitle.replace(Regex("""[\\/:*?"<>|]"""), "_").trim()
                if (safeBase.isNotEmpty()) {
                    val newTabTitle = if (safeBase.endsWith(".md", ignoreCase = true)) safeBase else "$safeBase.md"
                    if (tab.title != newTabTitle) {
                        tab.title = newTabTitle
                        changed = true
                    }
                }
            }
            if (currentLang != SyntaxHighlighter.Lang.MARKDOWN) {
                tab.syntaxLangOverride = SyntaxHighlighter.Lang.MARKDOWN
                changed = true
            }
            return changed
        }

        enum class QuickBarMode {
            PHONE_TOUCH,
            DESKTOP_KEYBOARD
        }

        enum class QuickBarAction {
            TOGGLE_PHONE_PAGE,
            SAVE,
            UNDO,
            REDO,
            FIND,
            PREVIEW,
            PUBLISH,
            SELECT_MODE,
            COPY,
            PASTE,
            BOOKMARK,
            SCRAP_MODE,
            TAB,
            ESC,
            HOME,
            END,
            ARROW_UP,
            ARROW_DOWN,
            ARROW_LEFT,
            ARROW_RIGHT,
            INSERT_SYMBOL
        }

        data class QuickBarItemSpec(
            val action: QuickBarAction,
            val symbol: String = ""
        )

        val QUICK_BAR_SYMBOLS: List<String> = listOf("#", "-", "`", "[", "]", "(", ")", "{", "}", "*")
        val PHONE_CURSOR_PAGE_SYMBOLS: List<String> = listOf("\u0060", "#", "-")

        const val PHONE_QUICK_BAR_MIN_HEIGHT_DP = 42
        const val PHONE_QUICK_BAR_TOGGLE_MIN_WIDTH_DP = 44
        const val PHONE_QUICK_BAR_TOGGLE_TEXT_SP = 16.5f
        const val PHONE_QUICK_BAR_BUTTON_TEXT_SP = 12f
        const val SMART_NOTIFICATION_DIALOG_THRESHOLD = 55

        fun shouldUseDialogForNotification(message: String, isLongError: Boolean = false): Boolean =
            isLongError || message.contains('\n') || message.length >= SMART_NOTIFICATION_DIALOG_THRESHOLD

        fun hasDisplayMetricsOrDexChanged(
            prevDensityDpi: Int,
            newDensityDpi: Int,
            prevFontScale: Float,
            newFontScale: Float,
            prevDisplayId: Int?,
            newDisplayId: Int?,
            prevDexMode: Boolean,
            newDexMode: Boolean
        ): Boolean = prevDensityDpi != newDensityDpi ||
            kotlin.math.abs(prevFontScale - newFontScale) > 0.001f ||
            prevDisplayId != newDisplayId ||
            prevDexMode != newDexMode

        fun isDexOrHardwareKeyboardMode(
            isSamsungDex: Boolean,
            displayId: Int?,
            hardKeyboardHidden: Int,
            smallestScreenWidthDp: Int = 0
        ): Boolean {
            val isExternalDisplay = displayId != null && displayId != Display.DEFAULT_DISPLAY
            val hasTabletHardwareKeyboard =
                hardKeyboardHidden == Configuration.HARDKEYBOARDHIDDEN_NO && smallestScreenWidthDp >= 600
            return isSamsungDex || isExternalDisplay || hasTabletHardwareKeyboard
        }

        fun resolveQuickBarMode(
            isSamsungDex: Boolean,
            displayId: Int?,
            hardKeyboardHidden: Int,
            smallestScreenWidthDp: Int = 0
        ): QuickBarMode {
            return if (isDexOrHardwareKeyboardMode(isSamsungDex, displayId, hardKeyboardHidden, smallestScreenWidthDp)) {
                QuickBarMode.DESKTOP_KEYBOARD
            } else {
                QuickBarMode.PHONE_TOUCH
            }
        }

        fun buildQuickBarSpecs(
            mode: QuickBarMode,
            isPhoneCursorPage: Boolean = false
        ): List<QuickBarItemSpec> {
            val symbolSpecs = QUICK_BAR_SYMBOLS.map { QuickBarItemSpec(QuickBarAction.INSERT_SYMBOL, it) }
            return when (mode) {
                QuickBarMode.PHONE_TOUCH -> if (!isPhoneCursorPage) {
                    listOf(
                        QuickBarItemSpec(QuickBarAction.TOGGLE_PHONE_PAGE),
                        QuickBarItemSpec(QuickBarAction.SAVE),
                        QuickBarItemSpec(QuickBarAction.UNDO),
                        QuickBarItemSpec(QuickBarAction.REDO),
                        QuickBarItemSpec(QuickBarAction.SELECT_MODE),
                        QuickBarItemSpec(QuickBarAction.COPY),
                        QuickBarItemSpec(QuickBarAction.PASTE),
                        QuickBarItemSpec(QuickBarAction.SCRAP_MODE),
                        QuickBarItemSpec(QuickBarAction.FIND),
                        QuickBarItemSpec(QuickBarAction.PREVIEW),
                        QuickBarItemSpec(QuickBarAction.PUBLISH)
                    )
                } else {
                    listOf(
                        QuickBarItemSpec(QuickBarAction.TOGGLE_PHONE_PAGE),
                        QuickBarItemSpec(QuickBarAction.HOME),
                        QuickBarItemSpec(QuickBarAction.END),
                        QuickBarItemSpec(QuickBarAction.ARROW_LEFT),
                        QuickBarItemSpec(QuickBarAction.ARROW_RIGHT),
                        QuickBarItemSpec(QuickBarAction.ARROW_UP),
                        QuickBarItemSpec(QuickBarAction.ARROW_DOWN),
                        QuickBarItemSpec(QuickBarAction.TAB),
                        QuickBarItemSpec(QuickBarAction.ESC)
                    ) + PHONE_CURSOR_PAGE_SYMBOLS.map { QuickBarItemSpec(QuickBarAction.INSERT_SYMBOL, it) }
                }
                QuickBarMode.DESKTOP_KEYBOARD -> listOf(
                    QuickBarItemSpec(QuickBarAction.UNDO),
                    QuickBarItemSpec(QuickBarAction.REDO),
                    QuickBarItemSpec(QuickBarAction.SELECT_MODE),
                    QuickBarItemSpec(QuickBarAction.COPY),
                    QuickBarItemSpec(QuickBarAction.PASTE),
                    QuickBarItemSpec(QuickBarAction.BOOKMARK),
                    QuickBarItemSpec(QuickBarAction.SCRAP_MODE),
                    QuickBarItemSpec(QuickBarAction.TAB),
                    QuickBarItemSpec(QuickBarAction.ESC),
                    QuickBarItemSpec(QuickBarAction.HOME),
                    QuickBarItemSpec(QuickBarAction.END),
                    QuickBarItemSpec(QuickBarAction.ARROW_UP),
                    QuickBarItemSpec(QuickBarAction.ARROW_DOWN),
                    QuickBarItemSpec(QuickBarAction.ARROW_LEFT),
                    QuickBarItemSpec(QuickBarAction.ARROW_RIGHT)
                ) + symbolSpecs
            }
        }

        enum class EscapeBackAction {
            IGNORE_LOCKED,
            CLOSE_DIFF,
            CLOSE_POPUP,
            CLOSE_DIALOG,
            CLOSE_SIDEBAR,
            CLEAR_SELECTION,
            STAY_IN_EDITOR
        }

        data class JumpTarget(val line: Int, val col: Int)

        const val ESCAPE_BACK_GUARD_MS: Long = 400L

        fun resolveEscapeOrBackAction(
            isAppLocked: Boolean,
            hasActiveDiff: Boolean,
            hasActivePopup: Boolean,
            hasActiveDialog: Boolean,
            isSidebarVisible: Boolean,
            hasEditorSelection: Boolean
        ): EscapeBackAction = when {
            isAppLocked -> EscapeBackAction.IGNORE_LOCKED
            hasActiveDiff -> EscapeBackAction.CLOSE_DIFF
            hasActivePopup -> EscapeBackAction.CLOSE_POPUP
            hasActiveDialog -> EscapeBackAction.CLOSE_DIALOG
            isSidebarVisible -> EscapeBackAction.CLOSE_SIDEBAR
            hasEditorSelection -> EscapeBackAction.CLEAR_SELECTION
            else -> EscapeBackAction.STAY_IN_EDITOR
        }

        fun parseJumpTarget(lineText: String, colText: String): JumpTarget? {
            val line = lineText.trim().toIntOrNull() ?: return null
            val col = colText.trim().toIntOrNull() ?: 1
            return JumpTarget(line = line, col = col)
        }

        fun isJumpSubmitKey(keyCode: Int, action: Int): Boolean =
            action == KeyEvent.ACTION_DOWN &&
                (keyCode == KeyEvent.KEYCODE_ENTER || keyCode == KeyEvent.KEYCODE_NUMPAD_ENTER)

        fun isJumpSubmitEditorAction(actionId: Int, event: KeyEvent?): Boolean =
            actionId == EditorInfo.IME_ACTION_GO ||
                actionId == EditorInfo.IME_ACTION_DONE ||
                (event != null && isJumpSubmitKey(event.keyCode, event.action))
    }
}