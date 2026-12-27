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
import android.text.SpannableStringBuilder
import android.text.Spanned
import android.text.style.ForegroundColorSpan
import android.text.style.StyleSpan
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
import androidx.appcompat.widget.TooltipCompat
import androidx.biometric.BiometricManager
import androidx.biometric.BiometricPrompt
import androidx.core.content.ContextCompat
import androidx.core.os.LocaleListCompat
import androidx.core.view.MenuCompat
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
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

    private var activityBaseContext: Context? = null

    override fun attachBaseContext(newBase: Context) {
        activityBaseContext = newBase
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

    override fun getSystemService(name: String): Any? {
        if (name == Context.PRINT_SERVICE && baseContext != null) {
            activityBaseContext?.getSystemService(name)?.let { return it }
        }
        return super.getSystemService(name)
    }

    internal lateinit var editorView: LargeTextEditorView
    internal lateinit var menuBar: LinearLayout
    internal lateinit var tabScroll: HorizontalScrollView
    internal lateinit var tabBar: LinearLayout
    internal lateinit var quickScroll: HorizontalScrollView
    internal lateinit var quickBar: LinearLayout
    internal lateinit var bottomBar: LinearLayout
    internal lateinit var menuDivider: View
    internal lateinit var quickDivider: View
    internal lateinit var bottomDivider: View

    internal lateinit var statusText: TextView
    internal lateinit var encodingText: TextView
    internal lateinit var lineEndingText: TextView
    internal lateinit var syntaxText: TextView
    internal lateinit var themeText: TextView
    internal lateinit var btnKeyboard: TextView

    internal lateinit var editorContainer: FrameLayout
    private lateinit var emptyStateView: ScrollView
    private val emptyStateButtons = ArrayList<TextView>()
    private val emptyStateTemplateButtons = ArrayList<TextView>()
    internal lateinit var mainContentRow: LinearLayout
    private lateinit var drawerOverlay: FrameLayout
    private lateinit var sidebarScrim: View
    internal lateinit var fileExplorerSidebar: FileExplorerSidebar
    internal var isSidebarVisible = false
    internal var isSoftKeyboardVisible = false
    internal var lastAvailableHeightDp = 0
    private var rootContainerView: FrameLayout? = null
    private var imeGlobalLayoutListener: ViewTreeObserver.OnGlobalLayoutListener? = null
    private val visibleFrameRect = android.graphics.Rect()
    internal var activeDiffDialog: android.app.Dialog? = null
    internal var activePopupMenu: PopupMenu? = null
    internal var activePopupWindow: android.widget.PopupWindow? = null
    private val slashCommandPopup by lazy {
        SlashCommandPopup(this) { cmd ->
            if (::editorView.isInitialized) {
                editorView.applySlashCommand(cmd)
            }
        }
    }
    internal val activeDialogs = ArrayDeque<android.app.Dialog>()
    private var isEscapeKeyDown = false
    private var lastEscapeEventUptimeMs = 0L
    internal val fileIoExecutor = Executors.newSingleThreadExecutor()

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
    internal lateinit var btnHamburgerMenu: LinearLayout
    internal lateinit var hamburgerIconView: TextView
    internal lateinit var hamburgerF10Caption: TextView
    internal var isScrapMode = false
    private var lastCapturedClipText: String? = null
    private var lastConfigDensityDpi: Int = -1
    private var lastConfigFontScale: Float = -1f
    private var lastConfigDisplayId: Int? = null
    private var lastConfigDexMode: Boolean = false

    private val chromeController by lazy { MainChromeController(this) }
    internal val tabs: ArrayList<TabSession> get() = EditorSessionStore.tabs
    internal var currentTabIndex: Int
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
    private var isRemoteStorageControllerInitialized = false
    internal val remoteStorageController by lazy {
        isRemoteStorageControllerInitialized = true
        RemoteStorageController(this)
    }
    private val tabSessionManager by lazy { TabSessionManager(this) }
    private var isCheckingUpdates = false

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

    internal fun launchOpenDocumentPicker() = launchPicker(openFileLauncher, arrayOf("*/*"))

    internal fun launchOpenFilePickerForEdit() {
        pendingCompareMode = false
        launchPicker(openFileLauncher, arrayOf("text/*", "*/*"))
    }

    internal fun launchImagePicker() = launchPicker(imagePickerLauncher, arrayOf("image/*"))

    internal fun isEditorViewInitialized(): Boolean = ::editorView.isInitialized
    internal fun isMenuBarInitialized(): Boolean = ::menuBar.isInitialized
    internal fun isTabScrollInitialized(): Boolean = ::tabScroll.isInitialized
    internal fun isTabBarInitialized(): Boolean = ::tabBar.isInitialized
    internal fun isQuickScrollInitialized(): Boolean = ::quickScroll.isInitialized
    internal fun isQuickBarInitialized(): Boolean = ::quickBar.isInitialized
    internal fun isBottomBarInitialized(): Boolean = ::bottomBar.isInitialized
    internal fun isHamburgerMenuInitialized(): Boolean = ::btnHamburgerMenu.isInitialized
    internal fun isHamburgerIconInitialized(): Boolean = ::hamburgerIconView.isInitialized
    internal fun isHamburgerF10CaptionInitialized(): Boolean = ::hamburgerF10Caption.isInitialized
    internal fun isStatusTextInitialized(): Boolean = ::statusText.isInitialized
    internal fun isEncodingTextInitialized(): Boolean = ::encodingText.isInitialized
    internal fun areStatusBarChipsInitialized(): Boolean =
        ::lineEndingText.isInitialized && ::syntaxText.isInitialized &&
            ::encodingText.isInitialized && ::themeText.isInitialized && ::btnKeyboard.isInitialized

    internal fun isFileExplorerSidebarInitialized(): Boolean = ::fileExplorerSidebar.isInitialized

    internal fun launchSaveAsPicker(suggestedName: String) {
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

        chromeController.initTopHeaderBar()
        menuDivider = makeDivider()

        editorView = LargeTextEditorView(this).apply {
            onStatusChanged = { line, total, col, hasSel ->
                val selTag = if (hasSel) getString(R.string.status_sel_tag) else ""
                if (::statusText.isInitialized) {
                    statusText.text = getString(R.string.status_line_col, line, total, col, selTag)
                }
                chromeController.updateSelectModeButton(isSelectionMode)
            }
            onModifiedChanged = {
                rebuildTabBar()
        applyEmptyStateTheme(editorView.currentTheme)
        fileExplorerSidebar.applyTheme(editorView.currentTheme)
        updateInteractiveStatusBar()
            }
            onLanguageChanged = {
                if (::statusText.isInitialized) {
                    updateInteractiveStatusBar()
                }
            }
            onSlashSessionChanged = { state ->
                if (state == null) {
                    slashCommandPopup.dismiss()
                } else {
                    val filtered = SlashCommandProvider.filterCommands(state.lang, state.query)
                    slashCommandPopup.showOrUpdate(
                        anchorView = this,
                        cursorWindowX = state.cursorX,
                        cursorWindowY = state.cursorY,
                        lineHeightPx = state.lineHeight,
                        theme = currentTheme,
                        commands = filtered
                    )
                }
            }
            onSlashKeyIntercept = { keyCode ->
                if (!slashCommandPopup.isShowing()) {
                    false
                } else {
                    when (keyCode) {
                        KeyEvent.KEYCODE_DPAD_UP -> slashCommandPopup.moveSelection(-1)
                        KeyEvent.KEYCODE_DPAD_DOWN -> slashCommandPopup.moveSelection(1)
                        KeyEvent.KEYCODE_ENTER, KeyEvent.KEYCODE_NUMPAD_ENTER -> {
                            val selected = slashCommandPopup.getSelectedCommand()
                            if (selected != null) applySlashCommand(selected) else false
                        }
                        else -> false
                    }
                }
            }
        }

        quickDivider = makeDivider()
        chromeController.initQuickBarSection()

        bottomDivider = makeDivider()
        chromeController.initBottomStatusBar()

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
            onOpenPublishAccounts = { mode ->
                showPublishAccountsDialog(
                    initialTab = RemoteStorageController.resolveInitialAccountTabForExplorerMode(mode)
                ) { fileExplorerSidebar.refresh() }
            },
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

        root.addView(menuBar, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT))
        root.addView(menuDivider)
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
        rootContainerView = rootContainer

        setContentView(rootContainer)

        ViewCompat.setOnApplyWindowInsetsListener(rootContainer) { _, insets ->
            val imeVisible = insets.isVisible(WindowInsetsCompat.Type.ime())
            val imeBottomPx = insets.getInsets(WindowInsetsCompat.Type.ime()).bottom
            val decorH = window.decorView.height
            if (decorH > 0) {
                lastAvailableHeightDp = (((decorH - imeBottomPx).coerceAtLeast(0)) / resources.displayMetrics.density).toInt()
            }
            isSoftKeyboardVisible = imeVisible
            chromeController.syncQuickBarVisibility()
            insets
        }
        val layoutListener = ViewTreeObserver.OnGlobalLayoutListener {
            val container = rootContainerView ?: return@OnGlobalLayoutListener
            container.getWindowVisibleDisplayFrame(visibleFrameRect)
            val rootH = container.rootView.height
            val visH = visibleFrameRect.height()
            if (rootH > 0 && visH > 0) {
                val keypadPx = rootH - visH
                val imeByLayout = keypadPx > dpToPx(120)
                val imeByInsets = ViewCompat.getRootWindowInsets(container)
                    ?.isVisible(WindowInsetsCompat.Type.ime()) == true
                val nextImeVisible = imeByInsets || imeByLayout
                val nextAvailDp = (visH / resources.displayMetrics.density).toInt()
                if (nextImeVisible != isSoftKeyboardVisible || nextAvailDp != lastAvailableHeightDp) {
                    isSoftKeyboardVisible = nextImeVisible
                    lastAvailableHeightDp = nextAvailDp
                    chromeController.syncQuickBarVisibility()
                }
            }
        }
        imeGlobalLayoutListener = layoutListener
        rootContainer.viewTreeObserver.addOnGlobalLayoutListener(layoutListener)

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
        maybeCheckForUpdatesOnLaunch()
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
        if (tabSessionManager.isRestoringTabs) {
            val copy = Intent(intent)
            tabSessionManager.runAfterRestore {
                handleIncomingIntent(copy)
            }
            return
        }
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
        lastAvailableHeightDp = newConfig.screenHeightDp

        if (::quickBar.isInitialized) {
            rebuildQuickBar(newConfig, force = true)
        }
        if (activeDiffDialog?.isShowing == true) {
            DiffEngine.onDiffDialogConfigurationChanged(newConfig)
        }
        reapplyDynamicBarMetrics(newConfig)
        chromeController.syncQuickBarVisibility(newConfig)
        editorView.post {
            editorView.applyAllSettings()
            reapplyDynamicBarMetrics()
            chromeController.syncQuickBarVisibility()
            updateSidebarLayout(refreshData = false)
            if (metricsChanged || isSidebarVisible) {
                fileExplorerSidebar.onDisplayMetricsChanged()
            } else {
                fileExplorerSidebar.applyTheme(editorView.currentTheme)
            }
            rebuildTabBar()
            applyEmptyStateTheme(editorView.currentTheme)
            updateInteractiveStatusBar()
            editorView.requestLayout()
            editorView.invalidate()
        }
    }

    internal fun dpToPx(dp: Int): Int =
        (dp * resources.displayMetrics.density).toInt().coerceAtLeast(1)

    internal fun applyTooltip(view: View, tooltip: CharSequence) {
        TooltipCompat.setTooltipText(view, tooltip)
        if (view.contentDescription.isNullOrEmpty()) {
            view.contentDescription = tooltip
        }
    }

    internal fun styleThemedInput(editText: EditText, theme: EditorTheme) {
        editText.setTextSize(TypedValue.COMPLEX_UNIT_SP, 14f)
        editText.typeface = Typeface.DEFAULT
        editText.setTextColor(theme.text)
        editText.setHintTextColor(theme.mutedText)
        editText.minimumHeight = dpToPx(44)
        editText.minHeight = dpToPx(44)
        editText.setPadding(dpToPx(12), dpToPx(8), dpToPx(12), dpToPx(8))
        editText.background = GradientDrawable().apply {
            setColor(theme.surfaceBg)
            cornerRadius = dpToPx(10).toFloat()
            val strokeColor = if (theme == EditorTheme.EINK) theme.chromeBorder
                else EditorTheme.applyMutedAlpha(theme.chromeBorder, 165)
            setStroke(dpToPx(1), strokeColor)
        }
        editText.layoutParams = LinearLayout.LayoutParams(
            LinearLayout.LayoutParams.MATCH_PARENT,
            LinearLayout.LayoutParams.WRAP_CONTENT
        ).apply {
            bottomMargin = dpToPx(8)
        }
    }

    internal fun makeThemedSpinnerAdapter(items: List<String>, theme: EditorTheme): ArrayAdapter<String> {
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

    internal fun styleThemedSpinner(spinner: Spinner, theme: EditorTheme) {
        spinner.minimumHeight = dpToPx(44)
        spinner.background = GradientDrawable().apply {
            setColor(theme.surfaceBg)
            cornerRadius = dpToPx(10).toFloat()
            val strokeColor = if (theme == EditorTheme.EINK) theme.chromeBorder
                else EditorTheme.applyMutedAlpha(theme.chromeBorder, 165)
            setStroke(dpToPx(1), strokeColor)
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

    internal fun makeThemedSecondaryButton(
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
                cornerRadius = dpToPx(10).toFloat()
                val strokeColor = if (theme == EditorTheme.EINK) theme.chromeBorder
                    else EditorTheme.applyMutedAlpha(theme.chromeBorder, 165)
                setStroke(dpToPx(1), strokeColor)
            }
            setOnClickListener { onClick() }
        }
    }

    internal fun styleThemedRadioButton(rb: RadioButton, theme: EditorTheme) {
        rb.setTextSize(TypedValue.COMPLEX_UNIT_SP, 14f)
        rb.typeface = Typeface.DEFAULT
        rb.setTextColor(theme.text)
        rb.buttonTintList = android.content.res.ColorStateList.valueOf(theme.accent)
        rb.minimumHeight = dpToPx(40)
        rb.minHeight = dpToPx(40)
    }

    internal fun makeThemedDialogShell(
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

    internal fun configureThemedDialogWindow(dialog: android.app.Dialog) {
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

    private fun makeFlatBtn(label: String, sizeSp: Float = 13f, bold: Boolean = false, onClick: (View) -> Unit): TextView = chromeController.makeFlatBtn(label, sizeSp, bold, onClick)

    private fun isSamsungDexMode(config: Configuration = resources.configuration): Boolean = chromeController.isSamsungDexMode(config)

    private fun currentDisplayId(): Int? = chromeController.currentDisplayId()

    private fun isDexOrHardwareKeyboardMode(config: Configuration = resources.configuration): Boolean = chromeController.isDexOrHardwareKeyboardMode(config)

    private fun selectModeButtonLabel(active: Boolean): String = chromeController.selectModeButtonLabel(active)

    private fun scrapModeButtonLabel(active: Boolean): String = chromeController.scrapModeButtonLabel(active)

    private fun rebuildQuickBar(config: Configuration = resources.configuration, force: Boolean = false) = chromeController.rebuildQuickBar(config, force)

    private fun applyCompactHeaderIfNeeded() = chromeController.applyCompactHeaderIfNeeded()

    private fun reapplyDynamicBarMetrics(config: Configuration = resources.configuration) = chromeController.reapplyDynamicBarMetrics(config)

    internal fun toggleScrapMode() {
        isScrapMode = !isScrapMode
        chromeController.updateScrapModeButton(isScrapMode)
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
        remoteStorageController.syncNotionClipboardIfActive()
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
        slashCommandPopup.dismiss()
        dismissDexBiometricGuide()
        imeGlobalLayoutListener?.let { listener ->
            val vto = rootContainerView?.viewTreeObserver
            if (vto != null && vto.isAlive) {
                vto.removeOnGlobalLayoutListener(listener)
            }
        }
        imeGlobalLayoutListener = null
        rootContainerView = null
        if (isRemoteStorageControllerInitialized) {
            remoteStorageController.destroyPrintWebView()
        }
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
        chromeController.syncQuickBarVisibility()
        syncChromeColors()
    }

    internal fun showSettingsDialog() {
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
        var selectedAutoCheckUpdates = EditorSettings.autoCheckUpdates
        addSwitchRow(getString(R.string.settings_app_lock), getString(R.string.settings_app_lock_desc), EditorSettings.appLockEnabled) { checked ->
            if (checked && !canUseAppLock()) {
                showSmartNotification(getString(R.string.app_lock_unavailable), isLongError = false)
                EditorSettings.appLockEnabled = false
            } else {
                EditorSettings.appLockEnabled = checked
            }
        }
        addSwitchRow(
            getString(R.string.settings_auto_check_updates),
            getString(R.string.settings_auto_check_updates_desc),
            selectedAutoCheckUpdates
        ) {
            selectedAutoCheckUpdates = it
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
        val hasSavedDavPass = EditorSettings.webDavPassword.isNotEmpty()
        val davPassInput = EditText(this).apply {
            hint = if (hasSavedDavPass) getString(R.string.hint_secret_saved) else getString(R.string.settings_webdav_pass_hint)
            inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_PASSWORD
        }
        container.addView(davUrlInput)
        container.addView(davUserInput)
        container.addView(davPassInput)

        val btnOpenPublishCfg = Button(this).apply {
            text = getString(R.string.settings_publish_accounts_btn)
            setOnClickListener {
                showPublishAccountsDialog {
                    davUrlInput.setText(EditorSettings.webDavBaseUrl)
                    davUserInput.setText(EditorSettings.webDavUsername)
                    davPassInput.setText("")
                    davPassInput.hint = if (EditorSettings.webDavPassword.isNotEmpty()) {
                        getString(R.string.hint_secret_saved)
                    } else {
                        getString(R.string.settings_webdav_pass_hint)
                    }
                }
            }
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
                EditorSettings.autoCheckUpdates = selectedAutoCheckUpdates
                EditorSettings.webDavBaseUrl = davUrlInput.text.toString().trim()
                EditorSettings.webDavUsername = davUserInput.text.toString().trim()
                EditorSettings.webDavPassword = EditorSettings.resolveUpdatedSecret(
                    EditorSettings.webDavPassword,
                    davPassInput.text.toString(),
                    trimInput = true
                )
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
    internal fun showPublishAccountsDialog(
        initialTab: RemoteStorageController.AccountConfigTab = RemoteStorageController.AccountConfigTab.WEBDAV,
        onSaved: (() -> Unit)? = null
    ) = remoteStorageController.showPublishAccountsDialog(initialTab, onSaved)

    internal fun showPublishDialog() = remoteStorageController.showPublishDialog()

    internal fun showRemoteStoragePickerDialog(isSaveMode: Boolean, includeLocalSaf: Boolean = false) = remoteStorageController.showRemoteStoragePickerDialog(isSaveMode, includeLocalSaf)

    private fun requestSaveCurrentTabToStorage(targetMode: FileExplorerSidebar.Mode) = remoteStorageController.requestSaveCurrentTabToStorage(targetMode)

    private fun showRenameSafFileDialog(uri: Uri, currentName: String) = tabSessionManager.showRenameSafFileDialog(uri, currentName)

    private fun confirmDeleteSafFile(uri: Uri, name: String) = tabSessionManager.confirmDeleteSafFile(uri, name)

    private fun showRenameWebDavFileDialog(fileUrl: String, currentName: String) = remoteStorageController.showRenameWebDavFileDialog(fileUrl, currentName)

    private fun confirmDeleteWebDavFile(fileUrl: String, name: String) = remoteStorageController.confirmDeleteWebDavFile(fileUrl, name)

    private fun showRenameGitHubFileDialog(item: GitHubContentItem) = remoteStorageController.showRenameGitHubFileDialog(item)

    private fun confirmDeleteGitHubFile(item: GitHubContentItem) = remoteStorageController.confirmDeleteGitHubFile(item)

    private fun showRenameNotionPageDialog(page: NotionPageSummary) = remoteStorageController.showRenameNotionPageDialog(page)

    private fun confirmDeleteNotionPage(page: NotionPageSummary) = remoteStorageController.confirmDeleteNotionPage(page)

    private fun showRemoteImportSourceDialog(includeLocalSaf: Boolean = false) = remoteStorageController.showRemoteImportSourceDialog(includeLocalSaf)

    private fun openGitHubImportBrowser(currentPath: String? = null) = remoteStorageController.openGitHubImportBrowser(currentPath)

    private fun downloadAndOpenGitHubFile(item: GitHubContentItem) = remoteStorageController.downloadAndOpenGitHubFile(item)

    private fun openNotionImportBrowser() = remoteStorageController.openNotionImportBrowser()

    private fun downloadAndOpenNotionPage(page: NotionPageSummary) = remoteStorageController.downloadAndOpenNotionPage(page)

    internal fun showWebDavConfigDialog(onSaved: (() -> Unit)? = null) = remoteStorageController.showWebDavConfigDialog(onSaved)

    private fun showWebDavBrowserDialog(isSaveMode: Boolean, initialDirOverride: String? = null) = remoteStorageController.showWebDavBrowserDialog(isSaveMode, initialDirOverride)

    internal fun showLoadingProgressDialog(message: String): AlertDialog {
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

    internal fun dismissDialogSafely(dialog: AlertDialog?) {
        try {
            if (dialog != null && dialog.isShowing && !isFinishing && !isDestroyed) {
                dialog.dismiss()
            }
        } catch (_: Exception) { }
    }

    private fun openWebDavFileInNewTab(fileUrl: String, fileName: String) = remoteStorageController.openWebDavFileInNewTab(fileUrl, fileName)

    private fun loadWebDavFileWithProgress(fileUrl: String, fileName: String, replaceExistingIndex: Int) = remoteStorageController.loadWebDavFileWithProgress(fileUrl, fileName, replaceExistingIndex)

    private fun uploadCurrentTabToWebDav(fileUrl: String, fileName: String) = remoteStorageController.uploadCurrentTabToWebDav(fileUrl, fileName)

    internal fun saveOpenTabsState() = tabSessionManager.saveOpenTabsState()

    private fun restoreSavedTabs(): Boolean = tabSessionManager.restoreSavedTabs()

    internal fun formatEncodingLabel(charset: Charset, hasBom: Boolean): String {
        return if (hasBom) "${charset.name()} (BOM)" else charset.name()
    }

    internal fun toggleEncoding() {
        EditorDialogs.showEncodingDialog(
            activity = this,
            currentEncodingName = editorView.detectedEncoding.name(),
            onReopenWithCharset = { reloadCurrentTabWithCharset(it) },
            onChangeSaveEncodingOnly = { chosenCharset ->
                editorView.detectedEncoding = chosenCharset
                if (currentTabIndex in tabs.indices) {
                    tabs[currentTabIndex].encoding = chosenCharset
                }
                encodingText.text = formatEncodingLabel(chosenCharset, editorView.detectedHasBom)
                saveOpenTabsState()
                Toast.makeText(this, getString(R.string.toast_save_encoding_changed, chosenCharset.name()), Toast.LENGTH_SHORT).show()
            }
        )
    }

    private fun reloadCurrentTabWithCharset(charset: Charset) = tabSessionManager.reloadCurrentTabWithCharset(charset)

    private fun showMainUnifiedMenu(anchor: View) = chromeController.showMainUnifiedMenu(anchor)

    internal fun showHtmlUserGuideDialog() {
        EditorDialogs.showHtmlUserGuideDialog(this, editorView.currentTheme) { openUserGuideTab() }
    }

    private fun buildWelcomeGuideLines(): ArrayList<String> = tabSessionManager.buildWelcomeGuideLines()

    private fun openUserGuideTab() = tabSessionManager.openUserGuideTab()

    internal fun createNewBlankTab() = tabSessionManager.createNewBlankTab()

    internal fun switchToTab(index: Int) = tabSessionManager.switchToTab(index)

    internal fun requestCloseTab(index: Int) = tabSessionManager.requestCloseTab(index)

    private fun forceCloseTab(index: Int) = tabSessionManager.forceCloseTab(index)

    internal fun rebuildTabBar() = chromeController.rebuildTabBar()

    internal fun showRenameTabDialog(index: Int) = tabSessionManager.showRenameTabDialog(index)

    private fun renameTab(index: Int, newTitle: String) = tabSessionManager.renameTab(index, newTitle)

    internal fun requestExitApp() = tabSessionManager.requestExitApp()

    internal fun jumpToNextBookmark(forward: Boolean) {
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

    internal fun showBookmarkListDialog() {
        EditorDialogs.showBookmarksDialog(this, editorView) {
            showSmartNotification(getString(R.string.toast_no_bookmarks_hint))
        }
    }

    private fun saveRecentFile(name: String, uri: Uri) = tabSessionManager.saveRecentFile(name, uri)

    private fun getRecentFiles(): List<RecentFileItem> = tabSessionManager.getRecentFiles()

    internal fun showRecentFilesDialog() {
        EditorDialogs.showRecentFilesDialog(this, getRecentFiles()) { item ->
            openUriInNewTab(Uri.parse(item.uriString), fallbackName = item.name)
        }
    }

    internal fun showComparePickerDialog() {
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
                    val initialLeftModified = leftTab.isModified
                    val initialRightModified = rightTab.isModified
                    activeDiffDialog = DiffEngine.showWinMergeDialog(
                        this,
                        leftTab.title,
                        rightTab.title,
                        leftTab.lines,
                        rightTab.lines,
                        onLiveBufferChanged = { leftUpd, rightUpd ->
                            leftTab.isModified = initialLeftModified || leftUpd
                            rightTab.isModified = initialRightModified || rightUpd
                            rebuildTabBar()
                        },
                        onClosed = { onDiffViewerClosed() },
                        initialTheme = editorView.currentTheme,
                        onCycleTheme = { cycleEditorTheme(); editorView.currentTheme }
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
            try {
                val stream = contentResolver.openInputStream(uri)
                    ?: throw IllegalStateException(getString(R.string.err_cannot_open_file_stream))
                stream.use { s ->
                    LargeTextEditorView.loadFromStreamIntoSession(tempSession, s)
                }
            } catch (e: Exception) {
                withContext(Dispatchers.Main) {
                    if (!isFinishing && !isDestroyed) {
                        showSmartNotification(getString(R.string.err_file_open_failed, e.message ?: ""), isLongError = true)
                    }
                }
                return@launch
            }
            withContext(Dispatchers.Main) {
                if (isFinishing || isDestroyed || currentTabIndex !in tabs.indices) return@withContext
                val leftTab = tabs[currentTabIndex]
                val leftSnapshot = leftTab.lines.toList()
                val initialLeftModified = leftTab.isModified
                statusText.text = getString(R.string.status_line_col, 1, editorView.getTotalLines(), 1, "")
                activeDiffDialog = DiffEngine.showWinMergeDialog(
                    this@MainActivity,
                    leftTab.title,
                    rightName,
                    leftTab.lines,
                    tempSession.lines,
                    rightReadOnly = true,
                    onLiveBufferChanged = { leftUpd, _ ->
                        leftTab.isModified = initialLeftModified || leftUpd
                        rebuildTabBar()
                    },
                    onClosed = { onDiffViewerClosed() },
                    initialTheme = editorView.currentTheme,
                    onCycleTheme = { cycleEditorTheme(); editorView.currentTheme }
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

    internal fun registerAndShowManagedDialog(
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

    internal fun showManagedPopup(popup: PopupMenu) {
        activePopupMenu?.dismiss()
        activePopupWindow?.dismiss()
        activePopupWindow = null
        activePopupMenu = popup
        popup.setOnDismissListener {
            if (activePopupMenu === popup) {
                activePopupMenu = null
            }
            restoreEditorFocusIfIdle()
        }
        popup.show()
    }

    internal fun showManagedPopupWindow(popup: android.widget.PopupWindow, anchor: View) {
        activePopupMenu?.dismiss()
        activePopupMenu = null
        activePopupWindow?.dismiss()
        activePopupWindow = popup
        popup.setOnDismissListener {
            if (activePopupWindow === popup) {
                activePopupWindow = null
            }
            restoreEditorFocusIfIdle()
        }
        popup.showAsDropDown(anchor, 0, dpToPx(2))
    }

    internal fun resetSelectModeButtonUi() {
        chromeController.updateSelectModeButton(false)
    }

    internal fun handleEscapeOrBack(): Boolean {
        activeDialogs.removeAll { !it.isShowing }
        val hasSelection = ::editorView.isInitialized && editorView.hasSelection()
        return when (
            resolveEscapeOrBackAction(
                isAppLocked = isAppLocked,
                hasActiveDiff = activeDiffDialog?.isShowing == true,
                hasActivePopup = activePopupMenu != null || activePopupWindow?.isShowing == true || slashCommandPopup.isShowing(),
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
                slashCommandPopup.dismiss()
                if (::editorView.isInitialized) editorView.dismissSlashSession()
                activePopupMenu?.dismiss()
                activePopupMenu = null
                activePopupWindow?.dismiss()
                activePopupWindow = null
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

    private fun resolveFileName(uri: Uri): String = tabSessionManager.resolveFileName(uri)

    private fun openUriInNewTab(uri: Uri, fallbackName: String? = null) = tabSessionManager.openUriInNewTab(uri, fallbackName)

    internal fun reloadCurrentTabFromDisk() = tabSessionManager.reloadCurrentTabFromDisk()

    internal fun showLineToolsDialog() {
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

    internal fun saveCurrentTab() = tabSessionManager.saveCurrentTab()

    private fun saveCurrentTabToGitHub(tab: TabSession, remotePath: String, bindSource: Boolean = true, onSuccess: (() -> Unit)? = null) = remoteStorageController.saveCurrentTabToGitHub(tab, remotePath, bindSource, onSuccess)

    private fun saveCurrentTabToNotion(tab: TabSession, pageId: String, onSuccess: (() -> Unit)? = null) = remoteStorageController.saveCurrentTabToNotion(tab, pageId, onSuccess)

    internal fun saveCurrentTabToUri(uri: Uri) = tabSessionManager.saveCurrentTabToUri(uri)

    private class PreviewCheckboxBridge(
        private val onToggle: (lineIndex: Int, taskIndex: Int, checked: Boolean) -> Boolean,
        private val onToggleWeeklyCell: (lineIndex: Int, colIndex: Int) -> Boolean = { _, _ -> false }
    ) {
        @android.webkit.JavascriptInterface
        fun toggleCheckbox(lineIndex: Int, taskIndex: Int, checked: Boolean): Boolean =
            onToggle(lineIndex, taskIndex, checked)

        @android.webkit.JavascriptInterface
        fun toggleWeeklyCell(lineIndex: Int, colIndex: Int): Boolean =
            onToggleWeeklyCell(lineIndex, colIndex)
    }

    @android.annotation.SuppressLint("SetJavaScriptEnabled", "JavascriptInterface")
    internal fun showMarkdownPreviewDialog() {
        val activeTab = tabs.getOrNull(currentTabIndex)
        val lang = resolvePreviewLanguage(
            tabTitle = activeTab?.title ?: "",
            syntaxLangOverride = activeTab?.syntaxLangOverride,
            detectedLang = editorView.getSyntaxLanguage()
        )
        if (lang == SyntaxHighlighter.Lang.MARKDOWN) {
            editorView.finalizeComposingAndSyncMarkdownTemplate()
        }
        val text = activeTab?.lines?.joinToString("\n") ?: ""
        val bg = editorView.currentTheme.bg
        val isDark = bg != Color.WHITE && Color.luminance(bg) < 0.5f
        val html = MarkdownConverter.buildPreviewHtmlForLanguage(text, lang, isDark)
        val enableJs = (lang == SyntaxHighlighter.Lang.MARKDOWN) && MarkdownConverter.previewHtmlNeedsJavaScript(html)
        val hasInteractiveBridge = (lang == SyntaxHighlighter.Lang.MARKDOWN) && MarkdownConverter.containsInteractivePreviewElement(html)
        val previewHeight = (resources.displayMetrics.heightPixels * 0.72f).toInt().coerceAtLeast(300)
        var pendingRestoreScrollY: Int? = null
        val webView = android.webkit.WebView(this).apply {
            settings.javaScriptEnabled = enableJs
            settings.allowFileAccess = false
            settings.allowContentAccess = false
            settings.domStorageEnabled = false
            overScrollMode = View.OVER_SCROLL_NEVER
            webViewClient = object : android.webkit.WebViewClient() {
                override fun shouldOverrideUrlLoading(
                    view: android.webkit.WebView?,
                    request: android.webkit.WebResourceRequest?
                ): Boolean {
                    val targetUrl = request?.url?.toString() ?: return true
                    return !targetUrl.startsWith("https://localhost/#")
                }

                override fun onPageFinished(view: android.webkit.WebView?, url: String?) {
                    super.onPageFinished(view, url)
                    val targetY = pendingRestoreScrollY ?: return
                    pendingRestoreScrollY = null
                    view?.post {
                        if (!isFinishing && !isDestroyed) {
                            view.scrollTo(0, targetY)
                        }
                    }
                }
            }
            layoutParams = FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.MATCH_PARENT,
                previewHeight
            )
        }
        if (hasInteractiveBridge) {
            fun reloadPreviewPreservingScroll() {
                if (activeTab == null) return
                val savedScrollY = webView.scrollY
                pendingRestoreScrollY = savedScrollY
                val updatedText = activeTab.lines.joinToString("\n")
                val updatedHtml = MarkdownConverter.buildPreviewHtmlForLanguage(updatedText, lang, isDark)
                webView.loadDataWithBaseURL("https://localhost/", updatedHtml, "text/html", "UTF-8", null)
                webView.postDelayed({
                    if (!isFinishing && !isDestroyed) {
                        webView.scrollTo(0, savedScrollY)
                    }
                }, 80L)
            }
            val bridge = PreviewCheckboxBridge(
                onToggle = { lineIndex, _, checked ->
                    if (lineIndex < 0 || isFinishing || isDestroyed || activeTab == null) {
                        false
                    } else {
                        webView.post {
                            if (!isFinishing && !isDestroyed && tabs.getOrNull(currentTabIndex) === activeTab) {
                                val (_, syncedSummary) = editorView.setTaskCheckboxAtLineWithSync(lineIndex, checked)
                                if (syncedSummary) {
                                    reloadPreviewPreservingScroll()
                                }
                            }
                        }
                        true
                    }
                },
                onToggleWeeklyCell = { lineIndex, colIndex ->
                    if (lineIndex < 0 || colIndex < 0 || isFinishing || isDestroyed || activeTab == null) {
                        false
                    } else {
                        webView.post {
                            if (!isFinishing && !isDestroyed && tabs.getOrNull(currentTabIndex) === activeTab) {
                                if (editorView.toggleWeeklyTableCellAt(lineIndex, colIndex)) {
                                    reloadPreviewPreservingScroll()
                                }
                            }
                        }
                        true
                    }
                }
            )
            webView.addJavascriptInterface(bridge, "TextEditPreview")
        }
        webView.loadDataWithBaseURL("https://localhost/", html, "text/html", "UTF-8", null)
        val container = FrameLayout(this).apply {
            layoutParams = ViewGroup.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                previewHeight
            )
            addView(webView)
        }
        val closeButtonLabel = if (lang == SyntaxHighlighter.Lang.MARKDOWN) {
            getString(R.string.md_preview_edit_source)
        } else {
            getString(R.string.btn_close)
        }
        val dialog = AlertDialog.Builder(this)
            .setTitle(getString(R.string.md_preview_title))
            .setView(container)
            .setPositiveButton(closeButtonLabel, null)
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
            },
            onDismissExtra = {
                if (hasInteractiveBridge) {
                    webView.removeJavascriptInterface("TextEditPreview")
                }
                webView.destroy()
            }
        )
    }

    internal fun showShortcutHelpDialog() {
        val theme = editorView.currentTheme
        val scroll = ScrollView(this).apply {
            setBackgroundColor(theme.bg)
            setPadding(dpToPx(16), dpToPx(16), dpToPx(16), dpToPx(16))
        }
        val container = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
        }

        container.addView(TextView(this).apply {
            text = getString(R.string.sc_dex_ime_tip)
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 12f)
            setTextColor(theme.text)
            background = GradientDrawable().apply {
                setColor(theme.surfaceBg)
                setStroke(dpToPx(1), theme.chromeBorder)
                cornerRadius = dpToPx(8).toFloat()
            }
            setPadding(dpToPx(12), dpToPx(12), dpToPx(12), dpToPx(12))
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            ).apply {
                bottomMargin = dpToPx(12)
            }
        })

        val helpLines = parseShortcutHelpLines(getString(R.string.shortcut_help_body))
        val formattedHelp = SpannableStringBuilder()
        helpLines.forEachIndexed { idx, helpLine ->
            if (idx > 0) formattedHelp.append('\n')
            val start = formattedHelp.length
            formattedHelp.append(helpLine.text)
            if (helpLine.isSectionHeader) {
                val end = formattedHelp.length
                formattedHelp.setSpan(StyleSpan(Typeface.BOLD), start, end, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
                formattedHelp.setSpan(ForegroundColorSpan(theme.infoText), start, end, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
            }
        }

        container.addView(TextView(this).apply {
            text = formattedHelp
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 12.5f)
            typeface = Typeface.MONOSPACE
            setLineSpacing(0f, 1.35f)
            setTextColor(theme.text)
            setTextIsSelectable(true)
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            )
        })

        scroll.addView(container)
        AlertDialog.Builder(this)
            .setTitle(getString(R.string.shortcut_help_title))
            .setView(scroll)
            .setPositiveButton(getString(R.string.btn_ok), null)
            .setNeutralButton(getString(R.string.btn_open_user_guide)) { _, _ -> showHtmlUserGuideDialog() }
            .showManaged()
    }

    internal fun showAboutDialog() {
        EditorDialogs.showAboutDialog(this, ::openExternalUrl, ::checkForUpdatesManually, ::showFeedbackDialog)
    }

    private fun maybeCheckForUpdatesOnLaunch() {
        if (isCheckingUpdates) return
        if (!UpdateChecker.shouldRunAutoCheck(
                autoCheckEnabled = EditorSettings.autoCheckUpdates,
                lastCheckTimeMs = EditorSettings.lastUpdateCheckTimeMs,
                nowMs = System.currentTimeMillis()
            )
        ) {
            return
        }
        isCheckingUpdates = true
        lifecycleScope.launch {
            try {
                val release = withContext(Dispatchers.IO) {
                    UpdateChecker.fetchLatestRelease()
                }
                if (isFinishing || isDestroyed || release == null) return@launch
                EditorSettings.lastUpdateCheckTimeMs = System.currentTimeMillis()
                EditorSettings.saveUpdateCheckState(this@MainActivity)
                if (!isAppLocked && UpdateChecker.shouldNotifyUpdate(
                        latestTag = release.tagName,
                        currentVersion = BuildConfig.VERSION_NAME,
                        skippedVersion = EditorSettings.skippedUpdateVersion,
                        isManual = false
                    )
                ) {
                    showUpdateAvailableDialog(release)
                }
            } finally {
                isCheckingUpdates = false
            }
        }
    }

    private fun checkForUpdatesManually() {
        if (isCheckingUpdates) return
        isCheckingUpdates = true
        Toast.makeText(this, getString(R.string.toast_checking_updates), Toast.LENGTH_SHORT).show()
        lifecycleScope.launch {
            try {
                val release = withContext(Dispatchers.IO) {
                    UpdateChecker.fetchLatestRelease()
                }
                if (isFinishing || isDestroyed) return@launch
                if (release == null) {
                    Toast.makeText(
                        this@MainActivity,
                        getString(R.string.toast_update_check_failed),
                        Toast.LENGTH_SHORT
                    ).show()
                    return@launch
                }
                EditorSettings.lastUpdateCheckTimeMs = System.currentTimeMillis()
                EditorSettings.saveUpdateCheckState(this@MainActivity)
                if (UpdateChecker.isNewerVersion(release.tagName, BuildConfig.VERSION_NAME)) {
                    showUpdateAvailableDialog(release)
                } else {
                    Toast.makeText(
                        this@MainActivity,
                        getString(R.string.toast_update_latest, BuildConfig.VERSION_NAME),
                        Toast.LENGTH_SHORT
                    ).show()
                }
            } finally {
                isCheckingUpdates = false
            }
        }
    }

    private fun showUpdateAvailableDialog(release: ReleaseInfo) {
        if (isFinishing || isDestroyed) return
        val locale = resources.configuration.locales.get(0) ?: Locale.getDefault()
        val isDarkDialog = (resources.configuration.uiMode and Configuration.UI_MODE_NIGHT_MASK) == Configuration.UI_MODE_NIGHT_YES
        val renderedNotes = UpdateChecker.buildReleaseNotesSpannable(release.body, locale, isDarkDialog)

        val dialogContent = SpannableStringBuilder()
        val versionLine = getString(R.string.update_dialog_version, release.tagName, BuildConfig.VERSION_NAME)
        dialogContent.append(versionLine)
        dialogContent.setSpan(StyleSpan(Typeface.BOLD), 0, versionLine.length, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
        dialogContent.append("\n\n")

        if (renderedNotes.isNotBlank()) {
            val headerStart = dialogContent.length
            dialogContent.append(getString(R.string.update_dialog_notes_header))
            dialogContent.setSpan(StyleSpan(Typeface.BOLD), headerStart, dialogContent.length, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
            dialogContent.append("\n\n")
            dialogContent.append(renderedNotes)
        } else {
            dialogContent.append(getString(R.string.update_dialog_no_notes))
        }

        val density = resources.displayMetrics.density
        val hPad = (24 * density).toInt()
        val vPad = (16 * density).toInt()
        val tv = TextView(this).apply {
            text = dialogContent
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 14f)
            setLineSpacing(0f, 1.3f)
            setPadding(hPad, vPad, hPad, vPad)
            setTextIsSelectable(true)
            ellipsize = null
            maxLines = Int.MAX_VALUE
        }
        val scroll = ScrollView(this).apply {
            isScrollbarFadingEnabled = false
            addView(
                tv,
                ViewGroup.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT,
                    ViewGroup.LayoutParams.WRAP_CONTENT
                )
            )
        }

        AlertDialog.Builder(this)
            .setTitle(getString(R.string.update_dialog_title))
            .setView(scroll)
            .setPositiveButton(getString(R.string.update_btn_download)) { _, _ ->
                openExternalUrl(release.htmlUrl)
            }
            .setNeutralButton(getString(R.string.update_btn_skip)) { _, _ ->
                EditorSettings.skippedUpdateVersion = release.versionName
                EditorSettings.saveUpdateCheckState(this)
            }
            .setNegativeButton(getString(R.string.update_btn_later), null)
            .showManaged()
    }

    private fun showFeedbackDialog() {
        EditorDialogs.showFeedbackDialog(this, ::openExternalUrl)
    }

    internal fun showSmartNotification(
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

    internal fun openExternalUrl(url: String) {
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
            activePopupWindow?.isShowing != true &&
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
                KeyEvent.KEYCODE_F6 -> {
                    val nextRegion = FocusCycle.nextForF6(
                        current = currentFocusRegion(),
                        hasTabBar = firstFocusableChild(tabBar) != null,
                        hasQuickBar = EditorSettings.showQuickBar && quickScroll.visibility == View.VISIBLE && firstFocusableChild(quickBar) != null,
                        reverse = isShift
                    )
                    moveFocusToRegion(nextRegion)
                    return true
                }
                KeyEvent.KEYCODE_F10 -> {
                    if (activePopupMenu != null || activePopupWindow?.isShowing == true) {
                        activePopupMenu?.dismiss()
                        activePopupMenu = null
                        activePopupWindow?.dismiss()
                        activePopupWindow = null
                        focusEditorCleanly()
                    } else {
                        moveFocusToRegion(FocusRegion.MENU)
                        showMainUnifiedMenu(btnHamburgerMenu)
                    }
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
                        when (resolveCtrlIAction(event.isShiftPressed, event.metaState)) {
                            CtrlIAction.INSERT_IMAGE -> launchPicker(imagePickerLauncher, arrayOf("image/*"))
                            CtrlIAction.SHOW_STATS -> showStatsDialog()
                        }
                        return true
                    }
                    KeyEvent.KEYCODE_E -> { toggleEncoding(); return true }
                    KeyEvent.KEYCODE_T -> { cycleEditorTheme(); return true }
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

    private fun currentFocusRegion(): FocusRegion = chromeController.currentFocusRegion()

    private fun isDescendantOf(view: View, ancestor: View): Boolean = chromeController.isDescendantOf(view, ancestor)

    private fun firstFocusableChild(container: LinearLayout): View? = chromeController.firstFocusableChild(container)

    private fun moveFocusToRegion(region: FocusRegion) = chromeController.moveFocusToRegion(region)

    private fun focusEditorCleanly() = chromeController.focusEditorCleanly()

    private fun styleStatusText(tv: TextView, isFocused: Boolean) = chromeController.styleStatusText(tv, isFocused)

    private fun styleHamburgerMenuButton(isFocused: Boolean) = chromeController.styleHamburgerMenuButton(isFocused)

    private fun styleFlatButton(btn: TextView, isActive: Boolean = false, isFocused: Boolean = false) = chromeController.styleFlatButton(btn, isActive, isFocused)

    private fun syncChromeColors() = chromeController.syncChromeColors()

    internal fun showFindReplaceDialog() {
        EditorDialogs.showFindReplaceDialog(
            activity = this,
            editorView = editorView,
            initialSearchQuery = lastSearchQuery,
            initialReplaceQuery = lastReplaceQuery,
            initialRegex = lastSearchRegex,
            initialCaseSensitive = lastSearchCaseSensitive
        ) { q, r, useRe, caseSensitive ->
            lastSearchQuery = q
            lastReplaceQuery = r
            lastSearchRegex = useRe
            lastSearchCaseSensitive = caseSensitive
        }
    }

    internal fun showLineFilterDialog() {
        EditorDialogs.showLineFilterDialog(
            activity = this,
            editorView = editorView,
            currentTabTitle = tabs[currentTabIndex].title,
            initialPattern = lastFilterPattern,
            initialRegex = lastFilterRegex,
            initialCaseSensitive = lastFilterCaseSensitive,
            initialInvert = lastFilterInvert,
            onStateChanged = { pat, useRe, caseSensitive, invert ->
                lastFilterPattern = pat
                lastFilterRegex = useRe
                lastFilterCaseSensitive = caseSensitive
                lastFilterInvert = invert
            },
            onExtractToNewTab = { newTitle, extractedLines, defaultCs ->
                val newTab = TabSession(
                    title = newTitle,
                    encoding = defaultCs,
                    lines = extractedLines,
                    isModified = true
                )
                tabs.add(newTab)
                switchToTab(tabs.size - 1)
            }
        )
    }

    internal fun showJumpDialog() {
        EditorDialogs.showGotoLineDialog(this, editorView)
    }

    internal fun showStatsDialog() {
        EditorDialogs.showStatsDialog(this, editorView)
    }

    internal fun cycleEditorTheme() {
        val next = editorView.cycleTheme()
        syncChromeColors()
        Toast.makeText(this, getString(R.string.toast_theme_changed, getString(next.labelResId)), Toast.LENGTH_SHORT).show()
    }

    internal fun showCommandPalette() {
        val commands = listOf(
            CommandItem("new_file", getString(R.string.cmd_new_file), "new file 새 파일 blank", "Ctrl+N") { createNewBlankTab() },
            CommandItem("new_from_template", getString(R.string.cmd_new_from_template), "template markdown daily weekly calendar meeting reading retro checklist pomodoro 템플릿 새 파일 일기장 주간일정표 월간일정표 회의록 독서노트 회고 체크리스트 포모도로", "") { showTemplatePickerDialog() },
            CommandItem("open_saf", getString(R.string.cmd_open_file), "open file saf 열기 파일", "Ctrl+O") { launchPicker(openFileLauncher, arrayOf("*/*")) },
            CommandItem("reload_disk", getString(R.string.cmd_reload_disk), "reload revert disk 다시 불러오기 원본", "Ctrl+R / F5") { reloadCurrentTabFromDisk() },
            CommandItem("open_folder", getString(R.string.cmd_toggle_sidebar), "sidebar explorer folder 사이드바 탐색기 폴더", "Ctrl+\\") { toggleSidebar() },
            CommandItem("save", getString(R.string.cmd_save), "save 저장", "Ctrl+S") { saveCurrentTab() },
            CommandItem("save_as", getString(R.string.cmd_save_as), "save as 다른 이름으로 저장", "Ctrl+Shift+S") { launchSaveAsPicker(tabs.getOrNull(currentTabIndex)?.title ?: getString(R.string.tab_untitled)) },
            CommandItem("recent", getString(R.string.cmd_recent_files), "recent files 최근 파일", "Ctrl+Shift+R") { showRecentFilesDialog() },
            CommandItem("remote_open", getString(R.string.cmd_remote_open), "import pull webdav github notion remote 원격 저장소 불러오기 열기", "Ctrl+Shift+O") { showRemoteStoragePickerDialog(isSaveMode = false) },
            CommandItem("remote_save", getString(R.string.cmd_remote_save), "export save copy webdav github notion saf storage 다른 저장소 저장 전송", "Ctrl+Shift+U") { showRemoteStoragePickerDialog(isSaveMode = true) },
            CommandItem("compare", getString(R.string.cmd_compare), "compare diff 비교", "Ctrl+D") { showComparePickerDialog() },
            CommandItem("find_replace", getString(R.string.cmd_replace), "find replace search 찾기 검색 바꾸기 치환", "Ctrl+F / Ctrl+H") { showFindReplaceDialog() },
            CommandItem("line_filter", getString(R.string.cmd_line_filter), "filter lines extract 줄 필터링 추출", "Ctrl+Shift+F") { showLineFilterDialog() },
            CommandItem("line_sort_asc", getString(R.string.line_tool_sort_asc), "sort lines ascending 오름차순 줄 정렬", "") { editorView.applyLineTransform { LargeTextEditorView.sortLinesAscending(it) } },
            CommandItem("line_sort_desc", getString(R.string.line_tool_sort_desc), "sort lines descending 내림차순 줄 정렬", "") { editorView.applyLineTransform { LargeTextEditorView.sortLinesDescending(it) } },
            CommandItem("line_unique", getString(R.string.line_tool_remove_dups), "unique remove duplicate lines 중복 줄 제거", "") { editorView.applyLineTransform { LargeTextEditorView.removeDuplicateLines(it) } },
            CommandItem("line_clean", getString(R.string.line_tool_trim_and_clean), "trim trailing whitespace blank lines 공백 빈 줄 제거", "") { editorView.applyLineTransform { LargeTextEditorView.trimTrailingAndRemoveBlankLines(it) } },
            CommandItem("stats", getString(R.string.cmd_stats), "stats count words chars 문서 통계 글자 단어", "Ctrl+I / Ctrl+Shift+G") { showStatsDialog() },
            CommandItem("goto", getString(R.string.cmd_goto_line), "goto line jump 줄 이동", "Ctrl+G") { showJumpDialog() },
            CommandItem("bookmark_toggle", getString(R.string.sc_desc_bookmark_toggle), "bookmark toggle 북마크 토글 추가 해제", "Ctrl+B") {
                val added = editorView.toggleBookmarkAt()
                Toast.makeText(this, getString(if (added) R.string.toast_bookmark_added else R.string.toast_bookmark_removed), Toast.LENGTH_SHORT).show()
            },
            CommandItem("bookmark_list", getString(R.string.cmd_bookmarks), "bookmark list 북마크 목록", "Ctrl+Shift+B") { showBookmarkListDialog() },
            CommandItem("bookmark_next", getString(R.string.cmd_next_bookmark), "next bookmark 다음 북마크", "F2") { jumpToNextBookmark(forward = true) },
            CommandItem("bookmark_prev", getString(R.string.cmd_prev_bookmark), "previous bookmark 이전 북마크", "Shift+F2") { jumpToNextBookmark(forward = false) },
            CommandItem("toggle_checkbox", getString(R.string.cmd_toggle_checkbox), "checkbox markdown todo 체크박스 할일", "Ctrl+Shift+C") { editorView.toggleMarkdownCheckbox() },
            CommandItem("md_heading_1", getString(R.string.slash_md_h1), "heading h1 title markdown 제목", "Ctrl+1") { editorView.toggleMarkdownHeading(1) },
            CommandItem("md_heading_2", getString(R.string.slash_md_h2), "heading h2 title markdown 제목", "Ctrl+2") { editorView.toggleMarkdownHeading(2) },
            CommandItem("md_heading_3", getString(R.string.slash_md_h3), "heading h3 title markdown 제목", "Ctrl+3") { editorView.toggleMarkdownHeading(3) },
            CommandItem("wrap_code_block", getString(R.string.cmd_wrap_code_block), "code block markdown wrap fence 코드 블록 감싸기", "Ctrl+Shift+K") { editorView.wrapSelectionWithCodeBlock() },
            CommandItem("insert_image", getString(R.string.cmd_insert_image), "insert image photo markdown 이미지 삽입 사진", "Ctrl+Shift+I") { launchPicker(imagePickerLauncher, arrayOf("image/*")) },
            CommandItem("toggle_line_numbers", getString(R.string.cmd_toggle_line_numbers), "line numbers gutter 줄번호", "Ctrl+L") {
                val on = editorView.toggleLineNumbers()
                Toast.makeText(this, getString(if (on) R.string.toast_line_numbers_on else R.string.toast_line_numbers_off), Toast.LENGTH_SHORT).show()
            },
            CommandItem("scrap_mode", getString(R.string.tooltip_scrap), "scrap clipboard collect 스크랩 클립보드", "") { toggleScrapMode() },
            CommandItem("theme", getString(R.string.cmd_switch_theme), "theme color cycle 테마 색상 순환", "Ctrl+T") { cycleEditorTheme() },
            CommandItem("encoding", getString(R.string.cmd_change_encoding), "encoding charset 인코딩", "Ctrl+E") { toggleEncoding() },
            CommandItem("line_ending", getString(R.string.cmd_line_ending), "line ending lf crlf 줄바꿈", "") { showLineEndingDialog() },
            CommandItem("syntax", getString(R.string.cmd_syntax_lang), "syntax language highlight 구문 언어", "") { showSyntaxLanguageDialog() },
            CommandItem("md_preview", getString(R.string.cmd_md_preview), "markdown preview html 마크다운 미리보기", "Ctrl+Shift+P") { showMarkdownPreviewDialog() },
            CommandItem("publish", getString(R.string.cmd_publish), "print pdf export publish wordpress html clipboard 인쇄 pdf 내보내기 발행 워드프레스 html 클립보드 복사", "Ctrl+P") { showPublishDialog() },
            CommandItem("external_accounts", getString(R.string.settings_publish_accounts_btn), "external accounts server webdav wordpress github notion token config settings 외부 계정 서버 발행 토큰 설정", "") { showPublishAccountsDialog() },
            CommandItem("lock", getString(R.string.cmd_app_lock), "lock biometric security 잠금 생체", "") { if (canUseAppLock()) lockApp(triggerPrompt = true) },
            CommandItem("settings", getString(R.string.cmd_settings), "settings preferences 설정", "Ctrl+,") { showSettingsDialog() },
            CommandItem("shortcuts", getString(R.string.cmd_shortcuts), "shortcuts help 단축키 도움말", "F1") { showShortcutHelpDialog() },
            CommandItem("user_guide", getString(R.string.cmd_user_guide), "user guide welcome html 시작하기 사용 설명서 가이드", "") { showHtmlUserGuideDialog() },
            CommandItem("about", getString(R.string.menu_tools_about), "about version update support feedback 앱 정보 업데이트 후원", "") { showAboutDialog() },
            CommandItem("close_tab", getString(R.string.cmd_close_tab), "close tab 탭 닫기", "Ctrl+W") { requestCloseTab(currentTabIndex) },
            CommandItem("zoom_in", getString(R.string.cmd_zoom_in), "zoom in font larger 글자 크게", "Ctrl++") { editorView.changeFontSize(2f) },
            CommandItem("zoom_out", getString(R.string.cmd_zoom_out), "zoom out font smaller 글자 작게", "Ctrl+-") { editorView.changeFontSize(-2f) },
            CommandItem("zoom_reset", getString(R.string.cmd_zoom_reset), "zoom reset font default 글자 크기 초기화 기본", "Ctrl+0") { editorView.resetFontSize() }
        )
        var paletteDialog: android.app.Dialog? = null
        paletteDialog = CommandPalette.show(this, editorView.currentTheme, commands) {
            paletteDialog?.let { activeDialogs.remove(it) }
            restoreEditorFocusIfIdle()
        }
        activeDialogs.removeAll { !it.isShowing }
        activeDialogs.addLast(paletteDialog)
    }

    internal fun updateInteractiveStatusBar() = chromeController.updateInteractiveStatusBar()

    private fun updateStatusBarCompactness(config: Configuration = resources.configuration) = chromeController.updateStatusBarCompactness(config)

    internal fun showLineEndingDialog() {
        val tab = tabs.getOrNull(currentTabIndex) ?: return
        EditorDialogs.showLineEndingDialog(this, tab) {
            updateInteractiveStatusBar()
            rebuildTabBar()
        }
    }

    internal fun showSyntaxLanguageDialog() {
        EditorDialogs.showSyntaxLanguageDialog(
            activity = this,
            tabs = tabs,
            currentTabIndex = currentTabIndex,
            editorView = editorView,
            onSwitchTab = ::switchToTab,
            onRebuildTabBar = ::rebuildTabBar,
            onSaveTabsState = ::saveOpenTabsState,
            onUpdateStatusBar = ::updateInteractiveStatusBar
        )
    }

    internal fun showThemePickerDialog() {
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
        emptyStateTemplateButtons.clear()
        val container = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER
            setPadding(dpToPx(24), dpToPx(24), dpToPx(24), dpToPx(24))
        }

        val title = TextView(this).apply {
            text = "UnlimitedEditor"
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 26f)
            typeface = Typeface.DEFAULT_BOLD
            gravity = Gravity.CENTER
            setPadding(0, 0, 0, dpToPx(4))
            tag = "empty_title"
        }

        val subtitle = TextView(this).apply {
            text = getString(R.string.empty_state_subtitle)
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 14f)
            gravity = Gravity.CENTER
            setPadding(0, 0, 0, dpToPx(16))
            tag = "empty_subtitle"
        }

        container.addView(title)
        container.addView(subtitle)

        val panelWidth = dpToPx(280)

        fun addActionBtn(label: String, onClick: () -> Unit) {
            val btn = TextView(this).apply {
                text = label
                setTextSize(TypedValue.COMPLEX_UNIT_SP, 15f)
                typeface = Typeface.DEFAULT_BOLD
                gravity = Gravity.CENTER
                setPadding(dpToPx(16), dpToPx(12), dpToPx(16), dpToPx(12))
                setOnClickListener { onClick() }
            }
            emptyStateButtons.add(btn)
            container.addView(btn, LinearLayout.LayoutParams(
                panelWidth,
                LinearLayout.LayoutParams.WRAP_CONTENT
            ).apply { bottomMargin = dpToPx(8) })
        }

        for (action in buildEmptyStateActions()) {
            when (action) {
                EmptyStateAction.NEW_FILE ->
                    addActionBtn(getString(R.string.empty_btn_new_file)) { createNewBlankTab() }
                EmptyStateAction.OPEN_EXTERNAL ->
                    addActionBtn(getString(R.string.empty_btn_open_external)) {
                        showRemoteImportSourceDialog(includeLocalSaf = true)
                    }
                EmptyStateAction.RECENT_FILES ->
                    addActionBtn(getString(R.string.empty_btn_recent)) { showRecentFilesDialog() }
            }
        }

        val divider = View(this).apply {
            tag = "empty_template_divider"
        }
        container.addView(divider, LinearLayout.LayoutParams(
            panelWidth,
            dpToPx(1)
        ).apply {
            topMargin = dpToPx(8)
            bottomMargin = dpToPx(16)
        })

        val templateLabel = TextView(this).apply {
            text = getString(R.string.empty_quick_templates_label)
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 12f)
            typeface = Typeface.DEFAULT_BOLD
            gravity = Gravity.CENTER
            tag = "empty_template_label"
        }
        container.addView(templateLabel, LinearLayout.LayoutParams(
            panelWidth,
            LinearLayout.LayoutParams.WRAP_CONTENT
        ).apply { bottomMargin = dpToPx(12) })

        val templateRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER
        }
        for (tpl in MarkdownTemplates.EMPTY_STATE_FEATURED_TEMPLATES) {
            val labelText = getString(tpl.labelResId)
            val chip = TextView(this).apply {
                text = labelText
                setTextSize(TypedValue.COMPLEX_UNIT_SP, 13f)
                typeface = Typeface.DEFAULT_BOLD
                gravity = Gravity.CENTER
                maxLines = 1
                isSingleLine = true
                ellipsize = android.text.TextUtils.TruncateAt.END
                minimumHeight = dpToPx(44)
                setPadding(dpToPx(8), dpToPx(12), dpToPx(8), dpToPx(12))
                isClickable = true
                isFocusable = true
                applyTooltip(this, labelText)
                setOnClickListener { createTabFromTemplate(tpl) }
            }
            emptyStateTemplateButtons.add(chip)
            templateRow.addView(chip, LinearLayout.LayoutParams(
                0,
                LinearLayout.LayoutParams.WRAP_CONTENT,
                1f
            ).apply {
                marginStart = dpToPx(4)
                marginEnd = dpToPx(4)
            })
        }
        container.addView(templateRow, LinearLayout.LayoutParams(
            panelWidth,
            LinearLayout.LayoutParams.WRAP_CONTENT
        ).apply { bottomMargin = dpToPx(8) })

        val moreBtnLabel = getString(R.string.template_btn_more)
        val moreBtn = TextView(this).apply {
            text = moreBtnLabel
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 13f)
            typeface = Typeface.DEFAULT_BOLD
            gravity = Gravity.CENTER
            maxLines = 1
            isSingleLine = true
            ellipsize = android.text.TextUtils.TruncateAt.END
            minimumHeight = dpToPx(40)
            setPadding(dpToPx(12), dpToPx(8), dpToPx(12), dpToPx(8))
            isClickable = true
            isFocusable = true
            applyTooltip(this, getString(R.string.dialog_template_picker_title))
            setOnClickListener { showTemplatePickerDialog() }
        }
        emptyStateTemplateButtons.add(moreBtn)
        container.addView(moreBtn, LinearLayout.LayoutParams(
            panelWidth,
            LinearLayout.LayoutParams.WRAP_CONTENT
        ).apply {
            marginStart = dpToPx(4)
            marginEnd = dpToPx(4)
        })

        return ScrollView(this).apply {
            isFillViewport = true
            visibility = View.GONE
            addView(container)
        }
    }

    internal fun showTemplatePickerDialog() {
        val templates = MarkdownTemplates.ALL_TEMPLATES
        val names = templates.map { getString(it.labelResId) }.toTypedArray()
        AlertDialog.Builder(this)
            .setTitle(getString(R.string.dialog_template_picker_title))
            .setItems(names) { _, which ->
                templates.getOrNull(which)?.let { createTabFromTemplate(it) }
            }
            .setNegativeButton(getString(R.string.btn_cancel), null)
            .showManaged()
    }

    internal fun createTabFromTemplate(type: MarkdownTemplateType) {
        val generated = MarkdownTemplates.build(type, MarkdownTemplates.loadStrings(this))
        val defaultCs = try {
            Charset.forName(EditorSettings.defaultEncoding)
        } catch (_: Exception) {
            Charsets.UTF_8
        }
        val lines = ArrayList(generated.content.split('\n'))
        if (lines.isEmpty()) lines.add("")
        val newTab = TabSession(
            title = generated.fileName,
            encoding = defaultCs,
            lines = lines,
            isModified = true,
            syntaxLangOverride = SyntaxHighlighter.Lang.MARKDOWN
        )
        tabs.add(newTab)
        switchToTab(tabs.lastIndex)
        editorView.setSyntaxLanguage(SyntaxHighlighter.Lang.MARKDOWN)
        updateInteractiveStatusBar()
        saveOpenTabsState()
        editorView.post {
            if (!isFinishing && !isDestroyed) {
                showMarkdownPreviewDialog()
            }
        }
    }

    internal fun applyEmptyStateTheme(theme: EditorTheme) {
        emptyStateView.setBackgroundColor(theme.bg)
        emptyStateView.findViewWithTag<TextView>("empty_title")?.setTextColor(theme.text)
        emptyStateView.findViewWithTag<TextView>("empty_subtitle")?.setTextColor(theme.gutterText)
        val dividerColor = if (theme == EditorTheme.EINK) theme.chromeBorder
            else EditorTheme.applyMutedAlpha(theme.chromeBorder, 140)
        emptyStateView.findViewWithTag<View>("empty_template_divider")?.setBackgroundColor(dividerColor)
        emptyStateView.findViewWithTag<TextView>("empty_template_label")?.setTextColor(theme.mutedText)
        val strokeColor = if (theme == EditorTheme.EINK) theme.chromeBorder
            else EditorTheme.applyMutedAlpha(theme.chromeBorder, 160)
        emptyStateButtons.forEach { btn ->
            btn.setTextColor(theme.text)
            btn.background = GradientDrawable().apply {
                setColor(theme.surfaceBg)
                setStroke(dpToPx(1), strokeColor)
                cornerRadius = dpToPx(12).toFloat()
            }
        }
        emptyStateTemplateButtons.forEach { chip ->
            chip.setTextColor(theme.accent)
            chip.background = GradientDrawable().apply {
                setColor(theme.surfaceBg)
                setStroke(dpToPx(1), strokeColor)
                cornerRadius = dpToPx(10).toFloat()
            }
        }
    }

    internal fun updateEmptyState() {
        if (tabs.isEmpty()) {
            editorView.visibility = View.GONE
            emptyStateView.visibility = View.VISIBLE
            applyEmptyStateTheme(editorView.currentTheme)
        } else {
            emptyStateView.visibility = View.GONE
            editorView.visibility = View.VISIBLE
        }
    }

    internal fun toggleSidebar() {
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

        const val MENU_SHORTCUT_CAPTION_TEXT = "F10"
        const val MENU_SHORTCUT_CAPTION_SP = 8f
        const val STATUS_BAR_TEXT_SP = 12f
        const val STATUS_CHIP_COMPACT_SP = 11f
        const val STATUS_CHIP_REGULAR_SP = 12f

        data class DynamicBarMetrics(
            val headerMinHeightDp: Int,
            val headerPadHDp: Int,
            val menuButtonMinSizeDp: Int,
            val menuButtonPadVDp: Int,
            val hamburgerIconSp: Float,
            val f10CaptionSp: Float,
            val showF10Caption: Boolean,
            val statusTextSp: Float,
            val statusChipSp: Float,
            val statusChipPadHDp: Int,
            val statusChipPadVDp: Int,
            val bottomBarPadHDp: Int,
            val bottomBarPadVDp: Int,
            val quickBarPadHDp: Int
        )

        fun computeDynamicBarMetrics(
            isDexOrHardwareKeyboard: Boolean,
            screenWidthDp: Int
        ): DynamicBarMetrics {
            val isNarrow = screenWidthDp <= 600
            val isCompactStatus = screenWidthDp < 560
            return DynamicBarMetrics(
                headerMinHeightDp = resolveUnifiedHeaderMinHeightDp(isDexOrHardwareKeyboard),
                headerPadHDp = if (isNarrow) 4 else 8,
                menuButtonMinSizeDp = if (isDexOrHardwareKeyboard) 32 else 40,
                menuButtonPadVDp = if (isDexOrHardwareKeyboard) 4 else 8,
                hamburgerIconSp = 16f,
                f10CaptionSp = MENU_SHORTCUT_CAPTION_SP,
                showF10Caption = shouldShowMenuShortcutCaption(isDexOrHardwareKeyboard),
                statusTextSp = STATUS_BAR_TEXT_SP,
                statusChipSp = if (isCompactStatus) STATUS_CHIP_COMPACT_SP else STATUS_CHIP_REGULAR_SP,
                statusChipPadHDp = if (isCompactStatus) 8 else 12,
                statusChipPadVDp = if (isCompactStatus) 4 else 8,
                bottomBarPadHDp = if (isNarrow) 8 else 12,
                bottomBarPadVDp = if (isNarrow) 4 else 8,
                quickBarPadHDp = if (isNarrow) 4 else 8
            )
        }

        data class ShortcutHelpLine(
            val text: String,
            val isSectionHeader: Boolean,
            val isBlank: Boolean
        )

        fun parseShortcutHelpLines(raw: String): List<ShortcutHelpLine> {
            val normalized = raw
                .replace("\r\n", "\n")
                .replace("\r", "\n")
                .replace("\\n", "\n")
            return normalized.split('\n').map { line ->
                val trimmed = line.trim()
                ShortcutHelpLine(
                    text = trimmed,
                    isSectionHeader = trimmed.startsWith("[") && trimmed.endsWith("]") && trimmed.length > 2,
                    isBlank = trimmed.isEmpty()
                )
            }
        }

        fun shouldShowMenuShortcutCaption(isDexOrHardwareKeyboard: Boolean): Boolean =
            isDexOrHardwareKeyboard

        fun resolveMenuShortcutCaptionColor(
            theme: EditorTheme,
            isFocused: Boolean
        ): Int = if (isFocused) {
            theme.mutedText
        } else {
            EditorTheme.applyMutedAlpha(theme.topBarText)
        }

        data class HeaderTabChipTextColors(
            val titleColor: Int,
            val prefixColor: Int,
            val closeColor: Int
        )

        fun resolveUnifiedHeaderMinHeightDp(isDexOrHardwareKeyboard: Boolean): Int =
            if (isDexOrHardwareKeyboard) 40 else 44

        fun resolveFocusRegion(
            isEditor: Boolean,
            isInTabBar: Boolean,
            isInMenuBar: Boolean,
            isInQuickBar: Boolean,
            isInBottomBar: Boolean
        ): FocusRegion = when {
            isEditor -> FocusRegion.EDITOR
            isInTabBar -> FocusRegion.TAB
            isInMenuBar -> FocusRegion.MENU
            isInQuickBar -> FocusRegion.QUICK
            isInBottomBar -> FocusRegion.STATUS
            else -> FocusRegion.OTHER
        }

        fun resolveHeaderTabChipTextColors(
            theme: EditorTheme,
            isSelected: Boolean,
            isFocused: Boolean,
            isModified: Boolean
        ): HeaderTabChipTextColors {
            val onCardSurface = isSelected || isFocused
            val titleColor = if (onCardSurface) {
                theme.text
            } else {
                EditorTheme.applyMutedAlpha(theme.topBarText)
            }
            val prefixColor = when {
                isModified -> if (!onCardSurface && theme == EditorTheme.CONSOLE_CHROME) theme.accent else theme.errorText
                isSelected -> theme.accent
                isFocused -> theme.text
                else -> EditorTheme.applyMutedAlpha(theme.topBarText)
            }
            val closeColor = if (onCardSurface) {
                theme.text
            } else {
                EditorTheme.applyMutedAlpha(theme.topBarText)
            }
            return HeaderTabChipTextColors(
                titleColor = titleColor,
                prefixColor = prefixColor,
                closeColor = closeColor
            )
        }

        fun isUnsavedTab(
            hasLocalUri: Boolean,
            webDavUrl: String?,
            notionPageId: String?,
            remoteGitHubPath: String?
        ): Boolean =
            !hasLocalUri &&
                webDavUrl.isNullOrBlank() &&
                notionPageId.isNullOrBlank() &&
                remoteGitHubPath.isNullOrBlank()

        fun isUnsavedTab(tab: TabSession): Boolean =
            isUnsavedTab(
                hasLocalUri = tab.uri != null,
                webDavUrl = tab.webDavUrl,
                notionPageId = tab.notionPageId,
                remoteGitHubPath = tab.remoteGitHubPath
            )

        fun applySyntaxLanguageToTab(
            tab: TabSession,
            chosenLang: SyntaxHighlighter.Lang,
            untitledFallback: String = "Untitled",
            hasLocalUri: Boolean = (tab.uri != null)
        ): Boolean {
            tab.syntaxLangOverride = chosenLang
            if (!isUnsavedTab(hasLocalUri, tab.webDavUrl, tab.notionPageId, tab.remoteGitHubPath)) return false
            val trimmedTitle = tab.title.trim()
            val dotIdx = trimmedTitle.lastIndexOf('.')
            val baseName = if (dotIdx > 0) trimmedTitle.substring(0, dotIdx) else trimmedTitle
            if (!MarkdownConverter.isUntitledBaseTitle(baseName, untitledFallback)) return false
            val newExt = defaultExtensionForLang(chosenLang)
            val newTitle = "$baseName.$newExt"
            if (newTitle == tab.title) return false
            tab.title = newTitle
            return true
        }

        fun resolvePreviewLanguage(
            tabTitle: String,
            syntaxLangOverride: SyntaxHighlighter.Lang?,
            detectedLang: SyntaxHighlighter.Lang
        ): SyntaxHighlighter.Lang {
            if (syntaxLangOverride == SyntaxHighlighter.Lang.MARKDOWN ||
                detectedLang == SyntaxHighlighter.Lang.MARKDOWN
            ) {
                return SyntaxHighlighter.Lang.MARKDOWN
            }
            val lower = tabTitle.trim().lowercase(Locale.ROOT)
            if (lower.endsWith(".md") || lower.endsWith(".markdown") || lower.endsWith(".mdown") || lower.endsWith(".mkd")) {
                return syntaxLangOverride ?: SyntaxHighlighter.Lang.MARKDOWN
            }
            return syntaxLangOverride ?: detectedLang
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

        enum class TabTapAction {
            SWITCH_TAB,
            RENAME_TAB,
            NO_OP
        }

        const val DESKTOP_TAB_DOUBLE_CLICK_MS = 400L
        val TAB_RENAME_QUICK_EXTENSIONS: List<String> = listOf(".txt", ".md", ".kt", ".json", ".html")

        fun resolveTabTapAction(
            isDesktopMode: Boolean,
            tappedIndex: Int,
            currentTabIndex: Int,
            lastTappedIndex: Int,
            elapsedMs: Long
        ): TabTapAction = if (isDesktopMode) {
            when {
                tappedIndex == lastTappedIndex && elapsedMs in 0..DESKTOP_TAB_DOUBLE_CLICK_MS -> TabTapAction.RENAME_TAB
                tappedIndex != currentTabIndex -> TabTapAction.SWITCH_TAB
                else -> TabTapAction.NO_OP
            }
        } else {
            if (tappedIndex == currentTabIndex) TabTapAction.RENAME_TAB else TabTapAction.SWITCH_TAB
        }

        fun applyExtensionToFileName(rawName: String, extension: String): String {
            val ext = if (extension.startsWith(".")) extension.lowercase(Locale.ROOT) else ".${extension.lowercase(Locale.ROOT)}"
            val trimmed = rawName.trim()
            if (trimmed.isEmpty()) return "Untitled$ext"
            val dotIdx = trimmed.lastIndexOf('.')
            val stem = if (dotIdx > 0) trimmed.substring(0, dotIdx) else trimmed
            return if (stem.isEmpty()) "Untitled$ext" else "$stem$ext"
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

        val UNIFIED_MENU_TOP_LEVEL_CATEGORIES: List<String> = listOf(
            "file",
            "edit",
            "navigate",
            "tools"
        )

        val UNIFIED_MENU_CATEGORY_ITEM_COUNTS: Map<String, Int> = mapOf(
            "file" to 12,
            "edit" to 9,
            "navigate" to 7,
            "tools" to 13
        )

        val UNIFIED_MENU_TOOLS_SPECIAL_ITEMS: Set<String> = setOf(
            "settings",
            "syntax_lang",
            "line_ending"
        )

        enum class ToolsMenuPresentation {
            PHONE_BOTTOM_SHEET,
            DESKTOP_COMPACT_DROPDOWN
        }

        enum class ToolsMenuGroup {
            CORE,
            FONT_INLINE,
            BOTTOM
        }

        enum class ToolsMenuItemId {
            COMMAND_PALETTE,
            COMPARE,
            STATS,
            ENCODING,
            LINE_ENDING,
            SYNTAX_LANG,
            LINE_NUMBERS,
            FONT_SIZE_INLINE,
            EXTERNAL_ACCOUNTS,
            SETTINGS,
            SHORTCUTS,
            USER_GUIDE,
            ABOUT
        }

        data class ToolsMenuItemSpec(
            val id: ToolsMenuItemId,
            val group: ToolsMenuGroup
        )

        fun resolveToolsMenuPresentation(mode: QuickBarMode): ToolsMenuPresentation = when (mode) {
            QuickBarMode.PHONE_TOUCH -> ToolsMenuPresentation.PHONE_BOTTOM_SHEET
            QuickBarMode.DESKTOP_KEYBOARD -> ToolsMenuPresentation.DESKTOP_COMPACT_DROPDOWN
        }

        fun buildToolsMenuSpecs(): List<ToolsMenuItemSpec> = listOf(
            ToolsMenuItemSpec(ToolsMenuItemId.COMMAND_PALETTE, ToolsMenuGroup.CORE),
            ToolsMenuItemSpec(ToolsMenuItemId.COMPARE, ToolsMenuGroup.CORE),
            ToolsMenuItemSpec(ToolsMenuItemId.STATS, ToolsMenuGroup.CORE),
            ToolsMenuItemSpec(ToolsMenuItemId.ENCODING, ToolsMenuGroup.CORE),
            ToolsMenuItemSpec(ToolsMenuItemId.LINE_ENDING, ToolsMenuGroup.CORE),
            ToolsMenuItemSpec(ToolsMenuItemId.SYNTAX_LANG, ToolsMenuGroup.CORE),
            ToolsMenuItemSpec(ToolsMenuItemId.LINE_NUMBERS, ToolsMenuGroup.CORE),
            ToolsMenuItemSpec(ToolsMenuItemId.FONT_SIZE_INLINE, ToolsMenuGroup.FONT_INLINE),
            ToolsMenuItemSpec(ToolsMenuItemId.EXTERNAL_ACCOUNTS, ToolsMenuGroup.BOTTOM),
            ToolsMenuItemSpec(ToolsMenuItemId.SETTINGS, ToolsMenuGroup.BOTTOM),
            ToolsMenuItemSpec(ToolsMenuItemId.SHORTCUTS, ToolsMenuGroup.BOTTOM),
            ToolsMenuItemSpec(ToolsMenuItemId.USER_GUIDE, ToolsMenuGroup.BOTTOM),
            ToolsMenuItemSpec(ToolsMenuItemId.ABOUT, ToolsMenuGroup.BOTTOM)
        )

        fun formatCurrentTimestamp(nowMs: Long = System.currentTimeMillis()): String =
            java.text.SimpleDateFormat("yyyy-MM-dd HH:mm", Locale.getDefault()).format(java.util.Date(nowMs))

        fun shouldShowStatusLineEndingChip(screenWidthDp: Int): Boolean = screenWidthDp >= 480

        fun shouldShowStatusSyntaxChip(screenWidthDp: Int): Boolean = screenWidthDp >= 0

        enum class CtrlIAction { SHOW_STATS, INSERT_IMAGE }

        fun resolveCtrlIAction(isShiftPressed: Boolean, metaState: Int): CtrlIAction {
            val isShift = isShiftPressed || (metaState and KeyEvent.META_SHIFT_MASK) != 0
            return if (isShift) CtrlIAction.INSERT_IMAGE else CtrlIAction.SHOW_STATS
        }

        enum class ThemeActionBehavior { CYCLE_THEME, SHOW_PICKER }

        fun resolveCtrlTBehavior(source: String): ThemeActionBehavior = when (source) {
            "keyboard", "menu", "palette" -> ThemeActionBehavior.CYCLE_THEME
            "status_bar" -> ThemeActionBehavior.SHOW_PICKER
            else -> ThemeActionBehavior.CYCLE_THEME
        }

        fun extractCompactWebDavPath(webDavUrl: String, fallbackName: String): String {
            return try {
                val pathPart = webDavUrl
                    .substringAfter("://", webDavUrl)
                    .substringAfter('/', "")
                    .substringBefore('?')
                    .substringBefore('#')
                    .trim('/')
                if (pathPart.isEmpty()) return fallbackName
                val decodedSegments = pathPart.split('/').filter { it.isNotBlank() }.map { seg ->
                    try {
                        java.net.URLDecoder.decode(seg, "UTF-8")
                    } catch (_: Exception) {
                        seg
                    }
                }
                if (decodedSegments.isEmpty()) fallbackName
                else decodedSegments.takeLast(2).joinToString("/")
            } catch (_: Exception) {
                fallbackName
            }
        }

        fun formatHeaderTabTitle(tab: TabSession?, fallbackTitle: String = "TextEdit"): String {
            if (tab == null) return fallbackTitle
            val modPrefix = if (tab.isModified) "\u25CF " else ""
            return when {
                !tab.remoteGitHubPath.isNullOrBlank() ->
                    "$modPrefix[G] ${tab.remoteGitHubPath!!.trim().trimStart('/')}"
                !tab.webDavUrl.isNullOrBlank() ->
                    "$modPrefix[W] ${extractCompactWebDavPath(tab.webDavUrl!!, tab.title)}"
                !tab.notionPageId.isNullOrBlank() ->
                    "$modPrefix[N] ${tab.notionTitle?.trim()?.takeIf { it.isNotEmpty() } ?: tab.title}"
                else -> formatTabDisplayTitle(tab)
            }
        }

        fun resolveQuickBarTooltipResId(
            action: QuickBarAction,
            isPhoneCursorPage: Boolean = false
        ): Int = when (action) {
            QuickBarAction.TOGGLE_PHONE_PAGE ->
                if (isPhoneCursorPage) R.string.quick_cd_page_actions else R.string.quick_cd_page_cursor
            QuickBarAction.SAVE -> R.string.menu_file_save
            QuickBarAction.UNDO -> R.string.menu_edit_undo
            QuickBarAction.REDO -> R.string.menu_edit_redo
            QuickBarAction.FIND -> R.string.tooltip_find
            QuickBarAction.PREVIEW -> R.string.menu_tools_md_preview
            QuickBarAction.PUBLISH -> R.string.tooltip_publish
            QuickBarAction.SELECT_MODE -> R.string.menu_edit_select_mode
            QuickBarAction.COPY -> R.string.menu_edit_copy
            QuickBarAction.PASTE -> R.string.menu_edit_paste
            QuickBarAction.BOOKMARK -> R.string.menu_bookmark_toggle
            QuickBarAction.SCRAP_MODE -> R.string.tooltip_scrap
            QuickBarAction.TAB -> R.string.tooltip_key_tab
            QuickBarAction.ESC -> R.string.tooltip_key_esc
            QuickBarAction.HOME -> R.string.tooltip_key_home
            QuickBarAction.END -> R.string.tooltip_key_end
            QuickBarAction.ARROW_UP -> R.string.tooltip_arrow_up
            QuickBarAction.ARROW_DOWN -> R.string.tooltip_arrow_down
            QuickBarAction.ARROW_LEFT -> R.string.tooltip_arrow_left
            QuickBarAction.ARROW_RIGHT -> R.string.tooltip_arrow_right
            QuickBarAction.INSERT_SYMBOL -> R.string.tooltip_insert_symbol
            QuickBarAction.INSERT_PAIR -> R.string.tooltip_insert_symbol
            QuickBarAction.TOGGLE_CHECKBOX -> R.string.menu_tools_toggle_checkbox
            QuickBarAction.TOGGLE_LINE_COMMENT -> R.string.tooltip_toggle_comment
            QuickBarAction.INSERT_TIMESTAMP -> R.string.tooltip_insert_timestamp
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

        enum class TabReloadRoute {
            WEBDAV,
            LOCAL_SAF,
            GITHUB,
            NOTION,
            NONE
        }

        fun resolveTabReloadRoute(
            hasLocalUri: Boolean,
            webDavUrl: String?,
            remoteGitHubPath: String?,
            notionPageId: String?
        ): TabReloadRoute = when {
            !webDavUrl.isNullOrBlank() -> TabReloadRoute.WEBDAV
            hasLocalUri -> TabReloadRoute.LOCAL_SAF
            !remoteGitHubPath.isNullOrBlank() -> TabReloadRoute.GITHUB
            !notionPageId.isNullOrBlank() -> TabReloadRoute.NOTION
            else -> TabReloadRoute.NONE
        }

        fun resolveTabReloadRoute(tab: TabSession): TabReloadRoute =
            resolveTabReloadRoute(tab.uri != null, tab.webDavUrl, tab.remoteGitHubPath, tab.notionPageId)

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
            val savedNotionTitle = tab.notionTitle?.trim().orEmpty()
            val initialTitle = if (hasNotionPage &&
                savedNotionTitle.isNotEmpty() &&
                !MarkdownConverter.isUntitledBaseTitle(savedNotionTitle, untitledFallback)
            ) {
                savedNotionTitle
            } else {
                MarkdownConverter.extractTitle(tab.lines, tab.title, untitledFallback)
            }
            val targetIdx = lastTargetIndex.coerceIn(0, RemoteStorageController.CTRL_P_DIALOG_OPTIONS.lastIndex)
            return PublishDialogInitialState(
                initialTitle = initialTitle,
                initialTargetIndex = targetIdx,
                showNotionModeSelector = false
            )
        }

        fun isDefaultOrExtensionlessTabTitle(title: String): Boolean {
            val trimmed = title.trim()
            if (trimmed.isEmpty()) return true
            val dotIdx = trimmed.lastIndexOf('.')
            if (dotIdx <= 0 || dotIdx == trimmed.lastIndex) return true
            val base = trimmed.substring(0, dotIdx).trim()
            return MarkdownConverter.isUntitledBaseTitle(base)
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
            if (currentLang != SyntaxHighlighter.Lang.MARKDOWN && !tab.title.endsWith(".txt", ignoreCase = true)) {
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
            INSERT_SYMBOL,
            INSERT_PAIR,
            TOGGLE_CHECKBOX,
            TOGGLE_LINE_COMMENT,
            INSERT_TIMESTAMP
        }

        data class QuickBarItemSpec(
            val action: QuickBarAction,
            val symbol: String = "",
            val pairOpen: String = "",
            val pairClose: String = ""
        )

        val QUICK_BAR_SYMBOLS: List<String> = listOf("#", "-", "`", "[", "]", "(", ")", "{", "}", "*")
        val PHONE_CURSOR_PAGE_SYMBOLS: List<String> = listOf("\u0060", "#", "-")

        fun buildPhoneCursorDynamicSpecs(lang: SyntaxHighlighter.Lang): List<QuickBarItemSpec> = when (lang) {
            SyntaxHighlighter.Lang.MARKDOWN -> listOf(
                QuickBarItemSpec(QuickBarAction.TOGGLE_CHECKBOX, symbol = "[ ]"),
                QuickBarItemSpec(QuickBarAction.INSERT_SYMBOL, symbol = "#"),
                QuickBarItemSpec(QuickBarAction.INSERT_SYMBOL, symbol = "-"),
                QuickBarItemSpec(QuickBarAction.INSERT_SYMBOL, symbol = "*"),
                QuickBarItemSpec(QuickBarAction.INSERT_SYMBOL, symbol = "\u0060"),
                QuickBarItemSpec(QuickBarAction.PREVIEW)
            )
            SyntaxHighlighter.Lang.KOTLIN_JAVA,
            SyntaxHighlighter.Lang.JS_TS,
            SyntaxHighlighter.Lang.C_CPP -> listOf(
                QuickBarItemSpec(QuickBarAction.TAB),
                QuickBarItemSpec(QuickBarAction.INSERT_PAIR, symbol = "{ }", pairOpen = "{", pairClose = "}"),
                QuickBarItemSpec(QuickBarAction.INSERT_PAIR, symbol = "( )", pairOpen = "(", pairClose = ")"),
                QuickBarItemSpec(QuickBarAction.INSERT_PAIR, symbol = "[ ]", pairOpen = "[", pairClose = "]"),
                QuickBarItemSpec(QuickBarAction.TOGGLE_LINE_COMMENT, symbol = "//"),
                QuickBarItemSpec(QuickBarAction.INSERT_SYMBOL, symbol = ";")
            )
            SyntaxHighlighter.Lang.PYTHON,
            SyntaxHighlighter.Lang.SHELL_PS -> listOf(
                QuickBarItemSpec(QuickBarAction.TAB),
                QuickBarItemSpec(QuickBarAction.INSERT_PAIR, symbol = "{ }", pairOpen = "{", pairClose = "}"),
                QuickBarItemSpec(QuickBarAction.INSERT_PAIR, symbol = "( )", pairOpen = "(", pairClose = ")"),
                QuickBarItemSpec(QuickBarAction.INSERT_PAIR, symbol = "[ ]", pairOpen = "[", pairClose = "]"),
                QuickBarItemSpec(QuickBarAction.TOGGLE_LINE_COMMENT, symbol = "#"),
                QuickBarItemSpec(QuickBarAction.INSERT_SYMBOL, symbol = ";")
            )
            SyntaxHighlighter.Lang.SQL,
            SyntaxHighlighter.Lang.LUA -> listOf(
                QuickBarItemSpec(QuickBarAction.TAB),
                QuickBarItemSpec(QuickBarAction.INSERT_PAIR, symbol = "{ }", pairOpen = "{", pairClose = "}"),
                QuickBarItemSpec(QuickBarAction.INSERT_PAIR, symbol = "( )", pairOpen = "(", pairClose = ")"),
                QuickBarItemSpec(QuickBarAction.INSERT_PAIR, symbol = "[ ]", pairOpen = "[", pairClose = "]"),
                QuickBarItemSpec(QuickBarAction.TOGGLE_LINE_COMMENT, symbol = "--"),
                QuickBarItemSpec(QuickBarAction.INSERT_SYMBOL, symbol = ";")
            )
            SyntaxHighlighter.Lang.HTML_XML -> listOf(
                QuickBarItemSpec(QuickBarAction.INSERT_PAIR, symbol = "< >", pairOpen = "<", pairClose = ">"),
                QuickBarItemSpec(QuickBarAction.INSERT_SYMBOL, symbol = "/"),
                QuickBarItemSpec(QuickBarAction.INSERT_PAIR, symbol = "\" \"", pairOpen = "\"", pairClose = "\""),
                QuickBarItemSpec(QuickBarAction.INSERT_SYMBOL, symbol = "="),
                QuickBarItemSpec(QuickBarAction.INSERT_SYMBOL, symbol = "<!--")
            )
            SyntaxHighlighter.Lang.JSON -> listOf(
                QuickBarItemSpec(QuickBarAction.INSERT_PAIR, symbol = "{ }", pairOpen = "{", pairClose = "}"),
                QuickBarItemSpec(QuickBarAction.INSERT_PAIR, symbol = "[ ]", pairOpen = "[", pairClose = "]"),
                QuickBarItemSpec(QuickBarAction.INSERT_PAIR, symbol = "\" \"", pairOpen = "\"", pairClose = "\""),
                QuickBarItemSpec(QuickBarAction.INSERT_SYMBOL, symbol = ":"),
                QuickBarItemSpec(QuickBarAction.INSERT_SYMBOL, symbol = ","),
                QuickBarItemSpec(QuickBarAction.TAB)
            )
            SyntaxHighlighter.Lang.PLAIN -> listOf(
                QuickBarItemSpec(QuickBarAction.TAB),
                QuickBarItemSpec(QuickBarAction.INSERT_SYMBOL, symbol = "-"),
                QuickBarItemSpec(QuickBarAction.INSERT_SYMBOL, symbol = "\u2022"),
                QuickBarItemSpec(QuickBarAction.INSERT_TIMESTAMP)
            )
        }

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
            isPhoneCursorPage: Boolean = false,
            syntaxLang: SyntaxHighlighter.Lang = SyntaxHighlighter.Lang.PLAIN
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
                        QuickBarItemSpec(QuickBarAction.ESC)
                    ) + buildPhoneCursorDynamicSpecs(syntaxLang)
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

        data class TabBarLayoutMetrics(
            val barMinHeightDp: Int,
            val barPaddingHorizontalDp: Int,
            val barPaddingVerticalDp: Int,
            val rowMinHeightDp: Int,
            val closeButtonSizeDp: Int,
            val underlineHeightDp: Int,
            val isCompact: Boolean,
            val maxTitleWidthPx: Int
        )

        fun computeTabBarLayoutMetrics(
            isDexMode: Boolean,
            screenWidthDp: Int,
            screenWidthPx: Int,
            density: Float
        ): TabBarLayoutMetrics {
            val isCompact = screenWidthDp <= 600
            val safeDensity = density.coerceAtLeast(0.5f)
            val minCompactTitlePx = (96f * safeDensity).toInt().coerceAtLeast(1)
            val maxCompactTitlePx = (screenWidthPx * 0.42f).toInt().coerceAtLeast(minCompactTitlePx)
            val desktopTitlePx = (240f * safeDensity).toInt().coerceAtLeast(1)
            return TabBarLayoutMetrics(
                barMinHeightDp = 40,
                barPaddingHorizontalDp = 8,
                barPaddingVerticalDp = 4,
                rowMinHeightDp = if (isDexMode) 32 else 36,
                closeButtonSizeDp = if (isDexMode) 28 else 32,
                underlineHeightDp = 2,
                isCompact = isCompact,
                maxTitleWidthPx = if (isCompact) maxCompactTitlePx else desktopTitlePx
            )
        }

        enum class EmptyStateAction { NEW_FILE, OPEN_EXTERNAL, RECENT_FILES }

        fun buildEmptyStateActions(): List<EmptyStateAction> = listOf(
            EmptyStateAction.NEW_FILE,
            EmptyStateAction.OPEN_EXTERNAL,
            EmptyStateAction.RECENT_FILES
        )

        enum class ExternalOpenSource { LOCAL_SAF, WEBDAV, GITHUB, NOTION }

        const val COMPACT_IME_AVAILABLE_HEIGHT_DP = 320

        fun shouldAutoHideQuickBarForIme(
            showQuickBarSetting: Boolean,
            isImeVisible: Boolean,
            isLandscape: Boolean,
            availableHeightDp: Int
        ): Boolean {
            if (!showQuickBarSetting || !isImeVisible) return false
            return isLandscape || availableHeightDp <= COMPACT_IME_AVAILABLE_HEIGHT_DP
        }

        fun resolveQuickBarVisibility(
            showQuickBarSetting: Boolean,
            isImeVisible: Boolean,
            isLandscape: Boolean,
            availableHeightDp: Int
        ): Int = if (showQuickBarSetting &&
            !shouldAutoHideQuickBarForIme(showQuickBarSetting, isImeVisible, isLandscape, availableHeightDp)
        ) {
            View.VISIBLE
        } else {
            View.GONE
        }

        fun resolveOpenStorageSources(includeLocalSaf: Boolean): List<ExternalOpenSource> =
            if (includeLocalSaf) {
                listOf(
                    ExternalOpenSource.LOCAL_SAF,
                    ExternalOpenSource.WEBDAV,
                    ExternalOpenSource.GITHUB,
                    ExternalOpenSource.NOTION
                )
            } else {
                listOf(
                    ExternalOpenSource.WEBDAV,
                    ExternalOpenSource.GITHUB,
                    ExternalOpenSource.NOTION
                )
            }
    }
}
