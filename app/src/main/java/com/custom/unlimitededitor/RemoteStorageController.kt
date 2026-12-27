package com.custom.unlimitededitor

import android.app.Activity
import android.app.AlertDialog
import android.app.Dialog
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.ContextWrapper
import android.content.DialogInterface
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.os.Handler
import android.os.Looper
import android.print.PrintAttributes
import android.print.PrintManager
import android.text.InputType
import android.text.TextUtils
import android.util.TypedValue
import android.view.Gravity
import android.view.KeyEvent
import android.view.View
import android.view.ViewTreeObserver
import android.view.Window
import android.webkit.WebResourceRequest
import android.webkit.WebView
import android.webkit.WebViewClient
import android.widget.AdapterView
import android.widget.Button
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.RadioButton
import android.widget.RadioGroup
import android.widget.ScrollView
import android.widget.Spinner
import android.widget.TextView
import android.widget.Toast
import androidx.lifecycle.lifecycleScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.ByteArrayInputStream
import java.util.Locale

class RemoteStorageController(private val activity: MainActivity) {

    enum class AccountConfigTab {
        WEBDAV,
        GITHUB,
        NOTION,
        WORDPRESS
    }

    enum class PublishDialogOption(val labelResId: Int) {
        PRINT_PDF(R.string.publish_target_print_pdf),
        WORDPRESS(R.string.publish_target_wordpress),
        HTML_CLIPBOARD(R.string.publish_target_html_clipboard)
    }

    data class ResolvedAccountSecrets(
        val webDavPassword: String,
        val wpAppPassword: String,
        val ghToken: String,
        val notionToken: String
    )

    companion object {
        val ACCOUNT_CONFIG_TABS: List<AccountConfigTab> = listOf(
            AccountConfigTab.WEBDAV,
            AccountConfigTab.GITHUB,
            AccountConfigTab.NOTION,
            AccountConfigTab.WORDPRESS
        )

        val CTRL_P_DIALOG_OPTIONS: List<PublishDialogOption> = listOf(
            PublishDialogOption.PRINT_PDF,
            PublishDialogOption.WORDPRESS,
            PublishDialogOption.HTML_CLIPBOARD
        )

        const val PRINT_STANDARD_MARGIN_MILS = 591

        private val LETTER_PAPER_COUNTRIES = setOf(
            "US", "CA", "MX", "PH", "PR", "CO", "VE", "CL",
            "GT", "CR", "PA", "DO", "NI", "SV", "HN", "BZ"
        )

        fun usesNorthAmericanLetter(countryCode: String): Boolean =
            LETTER_PAPER_COUNTRIES.contains(countryCode.trim().uppercase(Locale.ROOT))

        fun buildDefaultPrintAttributes(locale: Locale = Locale.getDefault()): PrintAttributes {
            val mediaSize = if (usesNorthAmericanLetter(locale.country)) {
                PrintAttributes.MediaSize.NA_LETTER
            } else {
                PrintAttributes.MediaSize.ISO_A4
            }
            val margins = PrintAttributes.Margins(
                PRINT_STANDARD_MARGIN_MILS,
                PRINT_STANDARD_MARGIN_MILS,
                PRINT_STANDARD_MARGIN_MILS,
                PRINT_STANDARD_MARGIN_MILS
            )
            return PrintAttributes.Builder()
                .setMediaSize(mediaSize)
                .setMinMargins(margins)
                .setColorMode(PrintAttributes.COLOR_MODE_COLOR)
                .build()
        }

        fun resolveActivity(context: Context?): Activity? {
            var current = context
            while (current is ContextWrapper) {
                if (current is Activity) return current
                current = current.baseContext
            }
            return current as? Activity
        }

        fun resolvePrintJobName(tabTitle: String, fallback: String = "Untitled"): String =
            tabTitle.trim().ifEmpty { fallback }

        fun resolveInitialAccountTabForExplorerMode(mode: FileExplorerSidebar.Mode): AccountConfigTab = when (mode) {
            FileExplorerSidebar.Mode.SAF, FileExplorerSidebar.Mode.WEBDAV -> AccountConfigTab.WEBDAV
            FileExplorerSidebar.Mode.GITHUB -> AccountConfigTab.GITHUB
            FileExplorerSidebar.Mode.NOTION -> AccountConfigTab.NOTION
        }

        fun resolveAccountSecretsForSave(
            existingWebDavPassword: String,
            inputWebDavPassword: String,
            existingWpAppPassword: String,
            inputWpAppPassword: String,
            existingGhToken: String,
            inputGhToken: String,
            existingNotionToken: String,
            inputNotionToken: String
        ): ResolvedAccountSecrets = ResolvedAccountSecrets(
            webDavPassword = EditorSettings.resolveUpdatedSecret(existingWebDavPassword, inputWebDavPassword, trimInput = true),
            wpAppPassword = EditorSettings.resolveUpdatedSecret(existingWpAppPassword, inputWpAppPassword, trimInput = true),
            ghToken = EditorSettings.resolveUpdatedSecret(existingGhToken, inputGhToken, trimInput = true),
            notionToken = EditorSettings.resolveUpdatedSecret(existingNotionToken, inputNotionToken, trimInput = true)
        )

        fun resolveInitialAccountTabForPublishTarget(target: PublishTargetType): AccountConfigTab = when (target) {
            PublishTargetType.WORDPRESS -> AccountConfigTab.WORDPRESS
            PublishTargetType.GITHUB -> AccountConfigTab.GITHUB
            PublishTargetType.NOTION -> AccountConfigTab.NOTION
        }
    }

    private var lastPublishTargetIdx = 0
    private var activeNotionClipboardSync: (() -> Unit)? = null
    private var activePrintWebView: WebView? = null

    fun syncNotionClipboardIfActive() {
        activeNotionClipboardSync?.invoke()
    }

    fun destroyPrintWebView() {
        val wv = activePrintWebView ?: return
        activePrintWebView = null
        try {
            wv.stopLoading()
            wv.webViewClient = WebViewClient()
            wv.destroy()
        } catch (_: Exception) {
        }
    }

    private fun printTabDocument(tab: TabSession) {
        val lang = MainActivity.resolvePreviewLanguage(
            tabTitle = tab.title,
            syntaxLangOverride = tab.syntaxLangOverride,
            detectedLang = activity.editorView.getSyntaxLanguage()
        )
        if (lang == SyntaxHighlighter.Lang.MARKDOWN) {
            activity.editorView.finalizeComposingAndSyncMarkdownTemplate()
        }
        activity.editorView.saveToActiveTab()
        val rawText = tab.lines.joinToString("\n")
        val html = MarkdownConverter.buildPrintHtmlForLanguage(rawText, lang)
        val enableJs = (lang == SyntaxHighlighter.Lang.MARKDOWN) && MarkdownConverter.previewHtmlNeedsJavaScript(html)
        val jobName = resolvePrintJobName(tab.title, activity.getString(R.string.doc_untitled_title))

        val hostActivity = resolveActivity(activity)
        if (hostActivity == null || hostActivity.isFinishing || hostActivity.isDestroyed) {
            activity.showSmartNotification(
                activity.getString(R.string.toast_print_unavailable),
                isLongError = true
            )
            return
        }

        destroyPrintWebView()

        val mainHandler = Handler(Looper.getMainLooper())
        var printTriggered = false
        try {
            val webView = WebView(hostActivity).apply {
                settings.javaScriptEnabled = enableJs
                settings.allowFileAccess = false
                settings.allowContentAccess = false
                settings.domStorageEnabled = false
                webViewClient = object : WebViewClient() {
                    override fun shouldOverrideUrlLoading(view: WebView?, request: WebResourceRequest?): Boolean {
                        return true
                    }

                    override fun onPageFinished(view: WebView?, url: String?) {
                        super.onPageFinished(view, url)
                        if (printTriggered || view == null) return
                        printTriggered = true
                        mainHandler.post {
                            if (hostActivity.isFinishing || hostActivity.isDestroyed || activePrintWebView !== view) {
                                if (activePrintWebView === view) destroyPrintWebView()
                                return@post
                            }
                            try {
                                val printManager = hostActivity.getSystemService(Context.PRINT_SERVICE) as? PrintManager
                                if (printManager == null) {
                                    activity.showSmartNotification(
                                        activity.getString(R.string.toast_print_unavailable),
                                        isLongError = true
                                    )
                                    destroyPrintWebView()
                                    return@post
                                }
                                val locale = activity.resources.configuration.locales.get(0) ?: Locale.getDefault()
                                val attributes = buildDefaultPrintAttributes(locale)
                                val adapter = view.createPrintDocumentAdapter(jobName)
                                val printJob: Any? = printManager.print(jobName, adapter, attributes)
                                if (printJob == null) {
                                    activity.showSmartNotification(
                                        activity.getString(R.string.toast_print_unavailable),
                                        isLongError = true
                                    )
                                    destroyPrintWebView()
                                }
                            } catch (e: Exception) {
                                val detail = e.message?.trim()?.takeIf { it.isNotEmpty() } ?: e.javaClass.simpleName
                                activity.showSmartNotification(
                                    activity.getString(R.string.toast_print_failed, detail),
                                    isLongError = true
                                )
                                destroyPrintWebView()
                            }
                        }
                    }
                }
            }
            activePrintWebView = webView
            webView.loadDataWithBaseURL("https://localhost/", html, "text/html", "UTF-8", null)
        } catch (e: Exception) {
            destroyPrintWebView()
            val detail = e.message?.trim()?.takeIf { it.isNotEmpty() } ?: e.javaClass.simpleName
            activity.showSmartNotification(
                activity.getString(R.string.toast_print_failed, detail),
                isLongError = true
            )
        }
    }

    private fun AlertDialog.Builder.showManaged(
        cancelableOnEscape: Boolean = true,
        extraKeyListener: ((DialogInterface, Int, KeyEvent) -> Boolean)? = null,
        onDismissExtra: (() -> Unit)? = null
    ): AlertDialog {
        val dialog = create()
        activity.registerAndShowManagedDialog(dialog, cancelableOnEscape, extraKeyListener, onDismissExtra)
        return dialog
    }

    private fun formatByteSize(bytes: Long): String {
        return when {
            bytes < 1024 -> "${bytes}B"
            bytes < 1024 * 1024 -> "${bytes / 1024}KB"
            else -> String.format("%.1fMB", bytes / (1024f * 1024f))
        }
    }

    private fun storageModeDisplayName(mode: FileExplorerSidebar.Mode?): String = when (mode) {
        FileExplorerSidebar.Mode.SAF -> activity.getString(R.string.explorer_tab_local)
        FileExplorerSidebar.Mode.WEBDAV -> activity.getString(R.string.explorer_tab_webdav)
        FileExplorerSidebar.Mode.GITHUB -> activity.getString(R.string.explorer_tab_github)
        FileExplorerSidebar.Mode.NOTION -> activity.getString(R.string.explorer_tab_notion)
        null -> activity.getString(R.string.storage_source_unsaved)
    }

    fun showPublishAccountsDialog(
        initialTab: AccountConfigTab = AccountConfigTab.WEBDAV,
        onSaved: (() -> Unit)? = null
    ) {
        val theme = activity.editorView.currentTheme
        val bodyRoot = LinearLayout(activity).apply {
            orientation = LinearLayout.VERTICAL
        }
        val tabBar = LinearLayout(activity).apply {
            orientation = LinearLayout.HORIZONTAL
            setPadding(activity.dpToPx(12), activity.dpToPx(10), activity.dpToPx(12), activity.dpToPx(10))
            gravity = Gravity.CENTER_VERTICAL
        }
        val tabDivider = View(activity).apply {
            setBackgroundColor(theme.chromeBorder)
        }
        val scroll = ScrollView(activity)
        val container = LinearLayout(activity).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(activity.dpToPx(16), activity.dpToPx(8), activity.dpToPx(16), activity.dpToPx(16))
        }

        fun makeSection(): LinearLayout = LinearLayout(activity).apply {
            orientation = LinearLayout.VERTICAL
        }

        fun addHeader(parent: LinearLayout, title: String, isFirst: Boolean = false) {
            parent.addView(TextView(activity).apply {
                text = title
                setTextSize(TypedValue.COMPLEX_UNIT_SP, 14f)
                typeface = Typeface.DEFAULT_BOLD
                setTextColor(theme.infoText)
                setPadding(0, if (isFirst) activity.dpToPx(8) else activity.dpToPx(16), 0, activity.dpToPx(8))
            })
        }

        fun addCaption(parent: LinearLayout, caption: String, linkUrl: String? = null) {
            parent.addView(TextView(activity).apply {
                text = caption
                setTextSize(TypedValue.COMPLEX_UNIT_SP, 12f)
                typeface = Typeface.DEFAULT
                setTextColor(if (linkUrl != null) theme.infoText else theme.mutedText)
                setPadding(activity.dpToPx(4), 0, activity.dpToPx(4), activity.dpToPx(8))
                setLineSpacing(0f, 1.25f)
                if (linkUrl != null) {
                    paintFlags = paintFlags or Paint.UNDERLINE_TEXT_FLAG
                    setOnClickListener { activity.openExternalUrl(linkUrl) }
                }
            })
        }

        val webDavSection = makeSection()
        addHeader(webDavSection, activity.getString(R.string.publish_sec_webdav), isFirst = true)
        val webDavUrl = EditText(activity).apply {
            hint = activity.getString(R.string.settings_webdav_url_hint)
            setText(EditorSettings.webDavBaseUrl)
            inputType = InputType.TYPE_TEXT_VARIATION_URI
            activity.styleThemedInput(this, theme)
        }
        val webDavUser = EditText(activity).apply {
            hint = activity.getString(R.string.settings_webdav_user_hint)
            setText(EditorSettings.webDavUsername)
            activity.styleThemedInput(this, theme)
        }
        val hasSavedWebDavPass = EditorSettings.webDavPassword.isNotEmpty()
        val webDavPass = EditText(activity).apply {
            hint = if (hasSavedWebDavPass) activity.getString(R.string.hint_secret_saved) else activity.getString(R.string.settings_webdav_pass_hint)
            inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_PASSWORD
            activity.styleThemedInput(this, theme)
        }
        fun makeTestStatusBanner(): TextView = TextView(activity).apply {
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 12f)
            typeface = Typeface.DEFAULT
            setTextColor(theme.infoText)
            setPadding(activity.dpToPx(12), activity.dpToPx(10), activity.dpToPx(12), activity.dpToPx(10))
            setLineSpacing(0f, 1.25f)
            background = GradientDrawable().apply {
                setColor(theme.surfaceBg)
                cornerRadius = activity.dpToPx(8).toFloat()
                setStroke(activity.dpToPx(1), theme.chromeBorder)
            }
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            ).apply {
                bottomMargin = activity.dpToPx(8)
            }
            visibility = View.GONE
        }

        val webDavTestStatusTv = makeTestStatusBanner()
        val btnTestWebDav = activity.makeThemedSecondaryButton(
            activity.getString(R.string.webdav_btn_test_connection),
            theme
        ) {}.apply {
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            ).apply {
                bottomMargin = activity.dpToPx(8)
            }
        }
        btnTestWebDav.setOnClickListener {
            val rawUrl = webDavUrl.text.toString().trim()
            if (rawUrl.isEmpty()) {
                Toast.makeText(activity, activity.getString(R.string.webdav_url_required), Toast.LENGTH_SHORT).show()
                return@setOnClickListener
            }
            val effectiveUser = webDavUser.text.toString().trim()
            val effectivePass = EditorSettings.resolveUpdatedSecret(
                EditorSettings.webDavPassword,
                webDavPass.text.toString(),
                trimInput = true
            )
            btnTestWebDav.isEnabled = false
            btnTestWebDav.alpha = 0.5f
            webDavTestStatusTv.visibility = View.VISIBLE
            webDavTestStatusTv.setTextColor(theme.infoText)
            webDavTestStatusTv.text = activity.getString(R.string.webdav_testing_connection)
            activity.lifecycleScope.launch(Dispatchers.IO) {
                try {
                    val items = WebDavClient.listDirectory(rawUrl, effectiveUser, effectivePass, activity)
                    val folderCount = items.count { it.isDirectory }
                    val fileCount = items.count { !it.isDirectory }
                    withContext(Dispatchers.Main) {
                        if (activity.isFinishing || activity.isDestroyed) return@withContext
                        btnTestWebDav.isEnabled = true
                        btnTestWebDav.alpha = 1f
                        webDavTestStatusTv.setTextColor(theme.successText)
                        webDavTestStatusTv.text = activity.getString(
                            R.string.webdav_test_success,
                            folderCount,
                            fileCount
                        )
                    }
                } catch (e: Exception) {
                    withContext(Dispatchers.Main) {
                        if (activity.isFinishing || activity.isDestroyed) return@withContext
                        btnTestWebDav.isEnabled = true
                        btnTestWebDav.alpha = 1f
                        webDavTestStatusTv.setTextColor(theme.errorText)
                        webDavTestStatusTv.text = activity.getString(
                            R.string.webdav_conn_error,
                            e.message ?: activity.getString(R.string.err_unknown)
                        )
                    }
                }
            }
        }
        webDavSection.addView(webDavUrl)
        webDavSection.addView(webDavUser)
        webDavSection.addView(webDavPass)
        webDavSection.addView(btnTestWebDav)
        webDavSection.addView(webDavTestStatusTv)
        addCaption(webDavSection, activity.getString(R.string.caption_webdav_guide))

        val githubSection = makeSection()
        addHeader(githubSection, activity.getString(R.string.publish_sec_github), isFirst = true)
        val ghRepo = EditText(activity).apply {
            hint = activity.getString(R.string.hint_gh_repo)
            setText(EditorSettings.ghOwnerRepo)
            activity.styleThemedInput(this, theme)
        }
        val ghBranch = EditText(activity).apply {
            hint = activity.getString(R.string.hint_gh_branch)
            setText(EditorSettings.ghBranch)
            activity.styleThemedInput(this, theme)
        }
        val hasSavedGhToken = EditorSettings.ghToken.isNotEmpty()
        val ghToken = EditText(activity).apply {
            hint = if (hasSavedGhToken) activity.getString(R.string.hint_secret_saved) else activity.getString(R.string.hint_gh_token)
            inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_PASSWORD
            activity.styleThemedInput(this, theme)
        }
        val ghPostsDir = EditText(activity).apply {
            hint = activity.getString(R.string.hint_gh_posts_dir)
            setText(EditorSettings.ghPostsDir)
            activity.styleThemedInput(this, theme)
        }
        val ghImagesDir = EditText(activity).apply {
            hint = activity.getString(R.string.hint_gh_images_dir)
            setText(EditorSettings.ghImagesDir)
            activity.styleThemedInput(this, theme)
        }
        val ghTestStatusTv = makeTestStatusBanner()
        val btnTestGh = activity.makeThemedSecondaryButton(
            activity.getString(R.string.publish_btn_test_github),
            theme
        ) {}.apply {
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            ).apply {
                bottomMargin = activity.dpToPx(8)
            }
        }
        btnTestGh.setOnClickListener {
            val effectiveRepo = ghRepo.text.toString().trim()
            val effectiveToken = EditorSettings.resolveUpdatedSecret(
                EditorSettings.ghToken,
                ghToken.text.toString(),
                trimInput = true
            )
            btnTestGh.isEnabled = false
            btnTestGh.alpha = 0.5f
            ghTestStatusTv.visibility = View.VISIBLE
            ghTestStatusTv.setTextColor(theme.infoText)
            ghTestStatusTv.text = activity.getString(R.string.publish_testing_github)
            activity.lifecycleScope.launch(Dispatchers.IO) {
                val res = PublishManager.testGitHubConnection(
                    activity,
                    repoOverride = effectiveRepo,
                    tokenOverride = effectiveToken
                )
                withContext(Dispatchers.Main) {
                    if (activity.isFinishing || activity.isDestroyed) return@withContext
                    btnTestGh.isEnabled = true
                    btnTestGh.alpha = 1f
                    ghTestStatusTv.setTextColor(if (res.success) theme.successText else theme.errorText)
                    ghTestStatusTv.text = res.message
                }
            }
        }
        githubSection.addView(ghRepo)
        githubSection.addView(ghBranch)
        githubSection.addView(ghToken)
        addCaption(githubSection, activity.getString(R.string.caption_gh_token_guide), "https://github.com/settings/tokens/new")
        githubSection.addView(ghPostsDir)
        addCaption(githubSection, activity.getString(R.string.caption_gh_posts_dir))
        githubSection.addView(ghImagesDir)
        addCaption(githubSection, activity.getString(R.string.caption_gh_images_dir))
        githubSection.addView(btnTestGh)
        githubSection.addView(ghTestStatusTv)

        val notionSection = makeSection()
        addHeader(notionSection, activity.getString(R.string.publish_sec_notion), isFirst = true)

        var isNotionGuideExpanded =
            EditorSettings.notionToken.trim().isEmpty() || EditorSettings.notionParentPageId.trim().isEmpty()

        val notionGuideCard = LinearLayout(activity).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(activity.dpToPx(12), activity.dpToPx(12), activity.dpToPx(12), activity.dpToPx(12))
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            ).apply {
                bottomMargin = activity.dpToPx(12)
            }
            background = GradientDrawable().apply {
                setColor(theme.surfaceBg)
                cornerRadius = activity.dpToPx(10).toFloat()
                setStroke(activity.dpToPx(1), theme.chromeBorder)
            }
        }
        val notionGuideTitleTv = TextView(activity).apply {
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 12f)
            typeface = Typeface.DEFAULT_BOLD
            setTextColor(theme.infoText)
            isClickable = true
            isFocusable = true
            setPadding(0, activity.dpToPx(4), 0, activity.dpToPx(4))
        }
        val notionGuideBodyTv = TextView(activity).apply {
            text = activity.getString(R.string.notion_guide_card_body)
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 12f)
            typeface = Typeface.DEFAULT
            setTextColor(theme.text)
            setLineSpacing(0f, 1.3f)
            setPadding(0, activity.dpToPx(8), 0, 0)
        }
        fun updateNotionGuideCard() {
            val indicator = if (isNotionGuideExpanded) "\u25BE " else "\u25B8 "
            notionGuideTitleTv.text = indicator + activity.getString(R.string.notion_guide_card_title)
            notionGuideBodyTv.visibility = if (isNotionGuideExpanded) View.VISIBLE else View.GONE
        }
        updateNotionGuideCard()
        notionGuideTitleTv.setOnClickListener {
            isNotionGuideExpanded = !isNotionGuideExpanded
            updateNotionGuideCard()
        }
        notionGuideCard.addView(notionGuideTitleTv)
        notionGuideCard.addView(notionGuideBodyTv)
        notionSection.addView(notionGuideCard)

        val hasSavedNotionToken = EditorSettings.notionToken.isNotEmpty()
        val notionToken = EditText(activity).apply {
            hint = if (hasSavedNotionToken) activity.getString(R.string.hint_secret_saved) else activity.getString(R.string.hint_notion_token)
            inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_PASSWORD
            activity.styleThemedInput(this, theme)
        }
        val notionPageId = EditText(activity).apply {
            hint = activity.getString(R.string.hint_notion_page_id)
            setText(EditorSettings.notionParentPageId)
            activity.styleThemedInput(this, theme)
        }
        val notionSelectedPageTv = TextView(activity).apply {
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 12f)
            typeface = Typeface.DEFAULT_BOLD
            setTextColor(theme.successText)
            setPadding(activity.dpToPx(4), 0, activity.dpToPx(4), activity.dpToPx(8))
            visibility = View.GONE
        }
        val notionBtnRow = LinearLayout(activity).apply {
            orientation = LinearLayout.HORIZONTAL
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            ).apply {
                bottomMargin = activity.dpToPx(8)
            }
        }
        val btnOpenNotionIntegrations = activity.makeThemedSecondaryButton(
            activity.getString(R.string.btn_notion_open_integrations),
            theme
        ) {
            activity.showSmartNotification(
                activity.getString(R.string.toast_notion_open_integrations_guide),
                isLongError = false
            )
            activity.openExternalUrl("https://www.notion.so/my-integrations")
        }.apply {
            layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f).apply {
                marginEnd = activity.dpToPx(4)
            }
        }
        val btnSelectNotionPage = activity.makeThemedSecondaryButton(
            activity.getString(R.string.btn_notion_select_page),
            theme
        ) {}.apply {
            layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f).apply {
                marginStart = activity.dpToPx(4)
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
                Toast.makeText(activity, activity.getString(R.string.toast_notion_token_required), Toast.LENGTH_SHORT).show()
                return@setOnClickListener
            }
            val loadingDialog = AlertDialog.Builder(activity)
                .setMessage(activity.getString(R.string.msg_notion_loading_pages))
                .setCancelable(false)
                .show()
            activity.lifecycleScope.launch(Dispatchers.IO) {
                val res = PublishManager.listNotionPages(currentToken, context = activity)
                withContext(Dispatchers.Main) {
                    if (loadingDialog.isShowing) {
                        try {
                            loadingDialog.dismiss()
                        } catch (_: Exception) {
                        }
                    }
                    if (activity.isFinishing || activity.isDestroyed) return@withContext
                    if (!res.success) {
                        val isAuthError = res.httpStatusCode == 401
                        val errTitle = if (isAuthError) {
                            activity.getString(R.string.dialog_notion_auth_error_title)
                        } else {
                            activity.getString(R.string.dialog_notion_select_parent_title)
                        }
                        val errMsg = if (isAuthError) {
                            activity.getString(R.string.msg_notion_error_401)
                        } else {
                            activity.getString(R.string.msg_notion_fetch_pages_failed, res.errorMessage ?: activity.getString(R.string.err_unknown))
                        }
                        AlertDialog.Builder(activity)
                            .setTitle(errTitle)
                            .setMessage(errMsg)
                            .setPositiveButton(activity.getString(R.string.btn_ok), null)
                            .showManaged()
                        return@withContext
                    }
                    val pages = PublishManager.sortNotionPagesAsTree(res.data.orEmpty())
                    if (pages.isEmpty()) {
                        AlertDialog.Builder(activity)
                            .setTitle(activity.getString(R.string.dialog_notion_no_pages_title))
                            .setMessage(activity.getString(R.string.msg_notion_no_connected_pages))
                            .setPositiveButton(activity.getString(R.string.btn_ok), null)
                            .showManaged()
                        return@withContext
                    }
                    val labels = pages.map { page ->
                        PublishManager.formatNotionPageTreeLabel(page, includeDate = true)
                    }.toTypedArray()
                    AlertDialog.Builder(activity)
                        .setTitle(activity.getString(R.string.dialog_notion_select_parent_title))
                        .setItems(labels) { _, idx ->
                            pages.getOrNull(idx)?.let { chosen ->
                                val normalizedId = PublishManager.normalizeNotionPageId(chosen.id)
                                notionPageId.setText(normalizedId)
                                notionSelectedPageTv.text = activity.getString(R.string.label_notion_selected_page, chosen.title)
                                notionSelectedPageTv.visibility = View.VISIBLE
                                activity.showSmartNotification(
                                    activity.getString(R.string.toast_notion_page_selected_next),
                                    isLongError = false
                                )
                            }
                        }
                        .setNegativeButton(activity.getString(R.string.btn_close), null)
                        .showManaged()
                }
            }
        }

        val btnCreateDefaultFolders = activity.makeThemedSecondaryButton(
            activity.getString(R.string.btn_notion_create_default_folders),
            theme
        ) {}.apply {
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            ).apply {
                bottomMargin = activity.dpToPx(8)
            }
            setOnClickListener {
                val currentToken = EditorSettings.resolveUpdatedSecret(
                    EditorSettings.notionToken,
                    notionToken.text.toString(),
                    trimInput = true
                ).trim()
                if (currentToken.isEmpty()) {
                    Toast.makeText(activity, activity.getString(R.string.toast_notion_token_required), Toast.LENGTH_SHORT).show()
                    return@setOnClickListener
                }
                val rootId = PublishManager.normalizeNotionPageId(notionPageId.text.toString())
                if (rootId.isEmpty()) {
                    Toast.makeText(activity, activity.getString(R.string.toast_notion_parent_required), Toast.LENGTH_SHORT).show()
                    return@setOnClickListener
                }
                val defaultFolders = listOf(
                    activity.getString(R.string.notion_default_folder_notes),
                    activity.getString(R.string.notion_default_folder_todo),
                    activity.getString(R.string.notion_default_folder_shopping),
                    activity.getString(R.string.notion_default_folder_wishlist)
                )
                val loadingDialog = AlertDialog.Builder(activity)
                    .setMessage(activity.getString(R.string.msg_notion_creating_folders))
                    .setCancelable(false)
                    .show()
                activity.lifecycleScope.launch(Dispatchers.IO) {
                    val res = PublishManager.createMissingNotionFolders(currentToken, rootId, defaultFolders)
                    withContext(Dispatchers.Main) {
                        if (loadingDialog.isShowing) {
                            try {
                                loadingDialog.dismiss()
                            } catch (_: Exception) {
                            }
                        }
                        if (activity.isFinishing || activity.isDestroyed) return@withContext
                        if (!res.success) {
                            val isAuthError = res.httpStatusCode == 401
                            val errTitle = if (isAuthError) {
                                activity.getString(R.string.dialog_notion_auth_error_title)
                            } else {
                                activity.getString(R.string.btn_notion_create_default_folders)
                            }
                            val errMsg = if (isAuthError) {
                                activity.getString(R.string.msg_notion_error_401)
                            } else {
                                activity.getString(R.string.msg_notion_create_folders_failed, res.errorMessage ?: activity.getString(R.string.err_unknown))
                            }
                            AlertDialog.Builder(activity)
                                .setTitle(errTitle)
                                .setMessage(errMsg)
                                .setPositiveButton(activity.getString(R.string.btn_ok), null)
                                .showManaged()
                            return@withContext
                        }
                        val folderRes = res.data ?: return@withContext
                        if (folderRes.createdTitles.isNotEmpty() && activity.isFileExplorerSidebarInitialized()) {
                            activity.fileExplorerSidebar.scheduleNotionRefresh()
                        }
                        val msg = if (folderRes.createdTitles.isEmpty()) {
                            activity.getString(R.string.toast_notion_folders_already_exist)
                        } else {
                            activity.getString(
                                R.string.toast_notion_folders_created,
                                folderRes.createdTitles.size,
                                folderRes.skippedTitles.size
                            )
                        }
                        activity.showSmartNotification(msg, isLongError = false)
                    }
                }
            }
        }

        val notionTestStatusTv = makeTestStatusBanner()
        val btnTestNotion = activity.makeThemedSecondaryButton(
            activity.getString(R.string.publish_btn_test_notion),
            theme
        ) {}.apply {
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            ).apply {
                bottomMargin = activity.dpToPx(8)
            }
        }
        btnTestNotion.setOnClickListener {
            val effectiveToken = EditorSettings.resolveUpdatedSecret(
                EditorSettings.notionToken,
                notionToken.text.toString(),
                trimInput = true
            )
            val effectiveParentId = PublishManager.normalizeNotionPageId(notionPageId.text.toString())
            btnTestNotion.isEnabled = false
            btnTestNotion.alpha = 0.5f
            notionTestStatusTv.visibility = View.VISIBLE
            notionTestStatusTv.setTextColor(theme.infoText)
            notionTestStatusTv.text = activity.getString(R.string.publish_testing_notion)
            activity.lifecycleScope.launch(Dispatchers.IO) {
                val res = PublishManager.testNotionConnection(
                    activity,
                    tokenOverride = effectiveToken,
                    parentIdOverride = effectiveParentId
                )
                withContext(Dispatchers.Main) {
                    if (activity.isFinishing || activity.isDestroyed) return@withContext
                    btnTestNotion.isEnabled = true
                    btnTestNotion.alpha = 1f
                    notionTestStatusTv.setTextColor(if (res.success) theme.successText else theme.errorText)
                    notionTestStatusTv.text = res.message
                    if (!res.success && res.message.contains("HTTP 401")) {
                        AlertDialog.Builder(activity)
                            .setTitle(activity.getString(R.string.dialog_notion_auth_error_title))
                            .setMessage(activity.getString(R.string.msg_notion_error_401))
                            .setPositiveButton(activity.getString(R.string.btn_ok), null)
                            .showManaged()
                    }
                }
            }
        }
        notionSection.addView(notionToken)
        notionSection.addView(notionBtnRow)
        notionSection.addView(notionPageId)
        notionSection.addView(notionSelectedPageTv)
        notionSection.addView(btnCreateDefaultFolders)
        notionSection.addView(btnTestNotion)
        notionSection.addView(notionTestStatusTv)
        addCaption(notionSection, activity.getString(R.string.caption_notion_guide))

        val wordpressSection = makeSection()
        addHeader(wordpressSection, activity.getString(R.string.publish_sec_wordpress), isFirst = true)
        val wpUrl = EditText(activity).apply {
            hint = activity.getString(R.string.hint_wp_url)
            setText(EditorSettings.wpSiteUrl)
            inputType = InputType.TYPE_TEXT_VARIATION_URI
            activity.styleThemedInput(this, theme)
        }
        val wpUser = EditText(activity).apply {
            hint = activity.getString(R.string.hint_wp_user)
            setText(EditorSettings.wpUsername)
            activity.styleThemedInput(this, theme)
        }
        val hasSavedWpPass = EditorSettings.wpAppPassword.isNotEmpty()
        val wpPass = EditText(activity).apply {
            hint = if (hasSavedWpPass) activity.getString(R.string.hint_secret_saved) else activity.getString(R.string.hint_wp_app_pass)
            inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_PASSWORD
            activity.styleThemedInput(this, theme)
        }
        val wpTestStatusTv = makeTestStatusBanner()
        val btnTestWp = activity.makeThemedSecondaryButton(
            activity.getString(R.string.publish_btn_test_wp),
            theme
        ) {}.apply {
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            ).apply {
                bottomMargin = activity.dpToPx(8)
            }
        }
        btnTestWp.setOnClickListener {
            val effectiveUrl = wpUrl.text.toString().trim()
            val effectiveUser = wpUser.text.toString().trim()
            val effectivePass = EditorSettings.resolveUpdatedSecret(
                EditorSettings.wpAppPassword,
                wpPass.text.toString(),
                trimInput = true
            )
            btnTestWp.isEnabled = false
            btnTestWp.alpha = 0.5f
            wpTestStatusTv.visibility = View.VISIBLE
            wpTestStatusTv.setTextColor(theme.infoText)
            wpTestStatusTv.text = activity.getString(R.string.publish_testing_wp)
            activity.lifecycleScope.launch(Dispatchers.IO) {
                val res = PublishManager.testWordPressConnection(
                    activity,
                    siteUrlOverride = effectiveUrl,
                    usernameOverride = effectiveUser,
                    appPasswordOverride = effectivePass
                )
                withContext(Dispatchers.Main) {
                    if (activity.isFinishing || activity.isDestroyed) return@withContext
                    btnTestWp.isEnabled = true
                    btnTestWp.alpha = 1f
                    wpTestStatusTv.setTextColor(if (res.success) theme.successText else theme.errorText)
                    wpTestStatusTv.text = res.message
                }
            }
        }
        wordpressSection.addView(wpUrl)
        wordpressSection.addView(wpUser)
        wordpressSection.addView(wpPass)
        wordpressSection.addView(btnTestWp)
        wordpressSection.addView(wpTestStatusTv)

        container.addView(webDavSection)
        container.addView(githubSection)
        container.addView(notionSection)
        container.addView(wordpressSection)
        scroll.addView(container)

        var activeTab = initialTab
        var lastHandledNotionClip: String? = null
        fun tryAutoFillNotionFromClipboard() {
            if (activeTab != AccountConfigTab.NOTION) return
            val clipText = try {
                val cm = activity.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
                cm.primaryClip?.getItemAt(0)?.coerceToText(activity)?.toString()?.trim()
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
                    activity.showSmartNotification(activity.getString(R.string.toast_notion_token_autofilled), isLongError = false)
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
                    Toast.makeText(activity, activity.getString(R.string.toast_notion_page_id_autofilled), Toast.LENGTH_SHORT).show()
                }
            }
        }

        val tabLabelRes = mapOf(
            AccountConfigTab.WEBDAV to R.string.account_tab_webdav,
            AccountConfigTab.GITHUB to R.string.account_tab_github,
            AccountConfigTab.NOTION to R.string.account_tab_notion,
            AccountConfigTab.WORDPRESS to R.string.account_tab_wordpress
        )
        val tabSections = mapOf(
            AccountConfigTab.WEBDAV to webDavSection,
            AccountConfigTab.GITHUB to githubSection,
            AccountConfigTab.NOTION to notionSection,
            AccountConfigTab.WORDPRESS to wordpressSection
        )
        val tabButtons = LinkedHashMap<AccountConfigTab, TextView>()
        val inactiveStrokeColor = if (theme == EditorTheme.EINK) theme.chromeBorder
            else EditorTheme.applyMutedAlpha(theme.chromeBorder, 165)

        fun styleTabButton(btn: TextView, isSelected: Boolean) {
            btn.typeface = if (isSelected) Typeface.DEFAULT_BOLD else Typeface.DEFAULT
            btn.setTextColor(if (isSelected) theme.textOnAccent else theme.text)
            btn.isSelected = isSelected
            btn.background = GradientDrawable().apply {
                cornerRadius = activity.dpToPx(8).toFloat()
                if (isSelected) {
                    setColor(theme.accent)
                } else {
                    setColor(theme.surfaceBg)
                    setStroke(activity.dpToPx(1), inactiveStrokeColor)
                }
            }
        }

        fun selectTab(tab: AccountConfigTab) {
            activeTab = tab
            for (candidate in ACCOUNT_CONFIG_TABS) {
                val isSelected = candidate == tab
                tabSections[candidate]?.visibility = if (isSelected) View.VISIBLE else View.GONE
                tabButtons[candidate]?.let { styleTabButton(it, isSelected) }
            }
            scroll.scrollTo(0, 0)
            if (tab == AccountConfigTab.NOTION) {
                scroll.post { tryAutoFillNotionFromClipboard() }
            }
        }

        ACCOUNT_CONFIG_TABS.forEachIndexed { idx, tab ->
            val btn = TextView(activity).apply {
                text = activity.getString(tabLabelRes.getValue(tab))
                setTextSize(TypedValue.COMPLEX_UNIT_SP, 12.5f)
                gravity = Gravity.CENTER
                maxLines = 1
                isSingleLine = true
                ellipsize = TextUtils.TruncateAt.END
                minimumHeight = activity.dpToPx(36)
                minHeight = activity.dpToPx(36)
                setPadding(activity.dpToPx(6), activity.dpToPx(6), activity.dpToPx(6), activity.dpToPx(6))
                isClickable = true
                isFocusable = true
                layoutParams = LinearLayout.LayoutParams(
                    0,
                    LinearLayout.LayoutParams.WRAP_CONTENT,
                    1f
                ).apply {
                    if (idx > 0) marginStart = activity.dpToPx(3)
                    if (idx < ACCOUNT_CONFIG_TABS.lastIndex) marginEnd = activity.dpToPx(3)
                }
                setOnClickListener { selectTab(tab) }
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
            tabButtons[tab] = btn
            tabBar.addView(btn)
        }

        bodyRoot.addView(
            tabBar,
            LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            )
        )
        bodyRoot.addView(
            tabDivider,
            LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                activity.dpToPx(1)
            )
        )
        bodyRoot.addView(
            scroll,
            LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT,
                1f
            )
        )

        selectTab(initialTab)

        val (dialogShell, btnCancel, btnSave) = activity.makeThemedDialogShell(
            title = activity.getString(R.string.publish_accounts_title),
            bodyView = bodyRoot,
            negativeText = activity.getString(R.string.btn_cancel),
            positiveText = activity.getString(R.string.btn_save),
            theme = theme
        )
        val dialog = Dialog(activity).apply {
            requestWindowFeature(Window.FEATURE_NO_TITLE)
            setContentView(dialogShell)
        }
        btnCancel.setOnClickListener { dialog.dismiss() }
        btnSave.setOnClickListener {
            EditorSettings.webDavBaseUrl = webDavUrl.text.toString().trim()
            EditorSettings.webDavUsername = webDavUser.text.toString().trim()
            EditorSettings.webDavPassword = EditorSettings.resolveUpdatedSecret(
                EditorSettings.webDavPassword,
                webDavPass.text.toString(),
                trimInput = true
            )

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

            EditorSettings.save(activity)
            Toast.makeText(activity, activity.getString(R.string.toast_publish_accounts_saved), Toast.LENGTH_SHORT).show()
            dialog.dismiss()
            onSaved?.invoke()
        }

        val focusListener = ViewTreeObserver.OnWindowFocusChangeListener { hasFocus ->
            if (hasFocus) tryAutoFillNotionFromClipboard()
        }
        dialog.setOnShowListener {
            activeNotionClipboardSync = { tryAutoFillNotionFromClipboard() }
            dialog.window?.decorView?.viewTreeObserver?.addOnWindowFocusChangeListener(focusListener)
            if (activeTab == AccountConfigTab.NOTION) {
                scroll.post { tryAutoFillNotionFromClipboard() }
            }
        }
        activity.registerAndShowManagedDialog(
            dialog,
            onDismissExtra = {
                activeNotionClipboardSync = null
                val vto = dialog.window?.decorView?.viewTreeObserver
                if (vto != null && vto.isAlive) {
                    vto.removeOnWindowFocusChangeListener(focusListener)
                }
            }
        )
        activity.configureThemedDialogWindow(dialog)
    }

    fun showPublishDialog() {
        val tab = activity.tabs.getOrNull(activity.currentTabIndex) ?: return
        activity.editorView.saveToActiveTab()
        val theme = activity.editorView.currentTheme
        val initialState = MainActivity.resolvePublishDialogInitialState(
            tab = tab,
            lastTargetIndex = lastPublishTargetIdx,
            untitledFallback = activity.getString(R.string.doc_untitled_title)
        )
        val defaultTitle = initialState.initialTitle

        val scroll = ScrollView(activity)
        val layout = LinearLayout(activity).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(activity.dpToPx(16), activity.dpToPx(16), activity.dpToPx(16), activity.dpToPx(16))
        }
        scroll.addView(layout)

        fun makeFieldLabel(text: String, topMarginDp: Int = 0): TextView {
            return TextView(activity).apply {
                this.text = text
                setTextSize(TypedValue.COMPLEX_UNIT_SP, 12f)
                typeface = Typeface.DEFAULT
                setTextColor(theme.mutedText)
                setPadding(activity.dpToPx(4), activity.dpToPx(topMarginDp), 0, activity.dpToPx(4))
            }
        }

        val targetOptions = CTRL_P_DIALOG_OPTIONS.map { activity.getString(it.labelResId) }
        val targetSpinner = Spinner(activity).apply {
            adapter = activity.makeThemedSpinnerAdapter(targetOptions, theme)
            activity.styleThemedSpinner(this, theme)
            setSelection(initialState.initialTargetIndex.coerceIn(0, targetOptions.lastIndex))
        }

        val titleLabel = makeFieldLabel(activity.getString(R.string.publish_post_title_hint), topMarginDp = 8)
        val titleInput = EditText(activity).apply {
            hint = activity.getString(R.string.publish_post_title_hint)
            setText(defaultTitle)
            setSelection(text.length)
            activity.styleThemedInput(this, theme)
        }

        val statusGroup = RadioGroup(activity).apply {
            orientation = RadioGroup.HORIZONTAL
            setPadding(0, activity.dpToPx(4), 0, activity.dpToPx(8))
        }
        val rbDraft = RadioButton(activity).apply {
            id = View.generateViewId()
            text = activity.getString(R.string.publish_mode_draft)
            isChecked = true
            activity.styleThemedRadioButton(this, theme)
            setPadding(0, 0, activity.dpToPx(16), 0)
        }
        val rbPublish = RadioButton(activity).apply {
            id = View.generateViewId()
            text = activity.getString(R.string.publish_mode_publish)
            activity.styleThemedRadioButton(this, theme)
        }
        statusGroup.addView(rbDraft)
        statusGroup.addView(rbPublish)

        val imgCount = MarkdownConverter.extractImages(tab.lines.joinToString("\n")).size
        val infoTv = TextView(activity).apply {
            text = activity.getString(R.string.publish_print_pdf_info)
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 12f)
            typeface = Typeface.DEFAULT
            setTextColor(theme.infoText)
            setPadding(activity.dpToPx(12), activity.dpToPx(12), activity.dpToPx(12), activity.dpToPx(12))
            setLineSpacing(0f, 1.25f)
            background = GradientDrawable().apply {
                setColor(theme.surfaceBg)
                cornerRadius = activity.dpToPx(8).toFloat()
                setStroke(activity.dpToPx(1), theme.chromeBorder)
            }
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            ).apply {
                topMargin = activity.dpToPx(4)
                bottomMargin = activity.dpToPx(12)
            }
        }

        val progressTv = TextView(activity).apply {
            text = ""
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 12f)
            typeface = Typeface.DEFAULT
            setTextColor(theme.successText)
            setLineSpacing(0f, 1.25f)
        }

        val btnRow = LinearLayout(activity).apply {
            orientation = LinearLayout.HORIZONTAL
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            ).apply {
                bottomMargin = activity.dpToPx(12)
            }
        }
        val btnAccountCfg = activity.makeThemedSecondaryButton(
            activity.getString(R.string.publish_btn_account_wp),
            theme
        ) {}.apply {
            layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f).apply {
                marginEnd = activity.dpToPx(4)
            }
        }
        val btnTestConn = activity.makeThemedSecondaryButton(
            activity.getString(R.string.publish_btn_test_wp),
            theme
        ) {}.apply {
            layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f).apply {
                marginStart = activity.dpToPx(4)
            }
        }
        btnRow.addView(btnAccountCfg)
        btnRow.addView(btnTestConn)

        val logScroll = ScrollView(activity).apply {
            setPadding(activity.dpToPx(12), activity.dpToPx(12), activity.dpToPx(12), activity.dpToPx(12))
            background = GradientDrawable().apply {
                setColor(theme.surfaceBg)
                cornerRadius = activity.dpToPx(8).toFloat()
                setStroke(activity.dpToPx(1), theme.chromeBorder)
            }
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                activity.dpToPx(96)
            )
        }
        logScroll.addView(progressTv)

        layout.addView(makeFieldLabel(activity.getString(R.string.publish_target_platform_label)))
        layout.addView(targetSpinner)
        layout.addView(titleLabel)
        layout.addView(titleInput)
        layout.addView(statusGroup)
        layout.addView(infoTv)
        layout.addView(btnRow)
        layout.addView(logScroll)

        val (dialogShell, btnClose, btnRun) = activity.makeThemedDialogShell(
            title = activity.getString(R.string.publish_dialog_title, tab.title),
            bodyView = scroll,
            negativeText = activity.getString(R.string.btn_close),
            positiveText = activity.getString(R.string.publish_btn_print_pdf),
            theme = theme
        )
        val dialog = Dialog(activity).apply {
            requestWindowFeature(Window.FEATURE_NO_TITLE)
            setContentView(dialogShell)
        }
        btnClose.setOnClickListener { dialog.dismiss() }

        btnAccountCfg.setOnClickListener {
            showPublishAccountsDialog(initialTab = AccountConfigTab.WORDPRESS)
        }

        fun updateUiForOption(pos: Int) {
            val selected = CTRL_P_DIALOG_OPTIONS.getOrNull(pos) ?: PublishDialogOption.PRINT_PDF
            when (selected) {
                PublishDialogOption.PRINT_PDF -> {
                    titleLabel.visibility = View.GONE
                    titleInput.visibility = View.GONE
                    statusGroup.visibility = View.GONE
                    btnRow.visibility = View.GONE
                    logScroll.visibility = View.GONE
                    infoTv.text = activity.getString(R.string.publish_print_pdf_info)
                    btnRun.text = activity.getString(R.string.publish_btn_print_pdf)
                }
                PublishDialogOption.WORDPRESS -> {
                    titleLabel.visibility = View.VISIBLE
                    titleInput.visibility = View.VISIBLE
                    statusGroup.visibility = View.VISIBLE
                    btnRow.visibility = View.VISIBLE
                    logScroll.visibility = View.VISIBLE
                    btnAccountCfg.text = activity.getString(R.string.publish_btn_account_wp)
                    btnTestConn.text = activity.getString(R.string.publish_btn_test_wp)
                    infoTv.text = activity.getString(R.string.publish_detected_images, imgCount)
                    btnRun.text = activity.getString(R.string.publish_btn_execute)
                }
                PublishDialogOption.HTML_CLIPBOARD -> {
                    titleLabel.visibility = View.VISIBLE
                    titleInput.visibility = View.VISIBLE
                    statusGroup.visibility = View.GONE
                    btnRow.visibility = View.GONE
                    logScroll.visibility = View.GONE
                    infoTv.text = activity.getString(R.string.publish_html_info_desc)
                    btnRun.text = activity.getString(R.string.publish_btn_copy_html)
                }
            }
        }
        updateUiForOption(targetSpinner.selectedItemPosition)
        targetSpinner.onItemSelectedListener = object : AdapterView.OnItemSelectedListener {
            override fun onItemSelected(parent: AdapterView<*>?, view: View?, position: Int, id: Long) {
                updateUiForOption(position)
            }
            override fun onNothingSelected(parent: AdapterView<*>?) {}
        }

        btnTestConn.setOnClickListener {
            btnTestConn.isEnabled = false
            btnTestConn.alpha = 0.5f
            progressTv.setTextColor(theme.infoText)
            progressTv.text = activity.getString(R.string.publish_testing_wp)
            activity.lifecycleScope.launch(Dispatchers.IO) {
                val res = PublishManager.testWordPressConnection(activity)
                withContext(Dispatchers.Main) {
                    if (activity.isFinishing || activity.isDestroyed) return@withContext
                    btnTestConn.isEnabled = true
                    btnTestConn.alpha = 1f
                    progressTv.setTextColor(if (res.success) theme.successText else theme.errorText)
                    progressTv.text = res.message
                    if (!res.success) {
                        activity.showSmartNotification(res.message, isLongError = true)
                    }
                }
            }
        }

        var isPublishing = false
        btnRun.setOnClickListener {
            if (isPublishing) return@setOnClickListener
            val selectedPos = targetSpinner.selectedItemPosition.coerceIn(0, CTRL_P_DIALOG_OPTIONS.lastIndex)
            val selected = CTRL_P_DIALOG_OPTIONS[selectedPos]
            lastPublishTargetIdx = selectedPos

            when (selected) {
                PublishDialogOption.PRINT_PDF -> {
                    dialog.dismiss()
                    Handler(Looper.getMainLooper()).post {
                        if (!activity.isFinishing && !activity.isDestroyed) {
                            printTabDocument(tab)
                        }
                    }
                    return@setOnClickListener
                }
                PublishDialogOption.HTML_CLIPBOARD -> {
                    val postTitle = titleInput.text.toString().trim().ifEmpty { defaultTitle }
                    activity.editorView.saveToActiveTab()
                    val rawMd = tab.lines.joinToString("\n")
                    isPublishing = true
                    btnRun.isEnabled = false
                    btnRun.alpha = 0.5f
                    activity.lifecycleScope.launch(Dispatchers.IO) {
                        val htmlBody = PublishManager.buildRichHtmlForClipboard(postTitle, rawMd)
                        withContext(Dispatchers.Main) {
                            if (activity.isFinishing || activity.isDestroyed) return@withContext
                            val cm = activity.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
                            cm.setPrimaryClip(ClipData.newHtmlText(postTitle, rawMd, htmlBody))
                            isPublishing = false
                            if (dialog.isShowing) {
                                try {
                                    dialog.dismiss()
                                } catch (_: Exception) {
                                }
                            }
                            Toast.makeText(activity, activity.getString(R.string.publish_html_copied), Toast.LENGTH_SHORT).show()
                        }
                    }
                    return@setOnClickListener
                }
                PublishDialogOption.WORDPRESS -> {
                    val postTitle = titleInput.text.toString().trim().ifEmpty { defaultTitle }
                    val isDraft = rbDraft.isChecked
                    activity.editorView.saveToActiveTab()
                    val rawMd = tab.lines.joinToString("\n")

                    isPublishing = true
                    btnRun.isEnabled = false
                    btnRun.isClickable = false
                    btnRun.alpha = 0.5f
                    progressTv.setTextColor(theme.infoText)
                    progressTv.text = activity.getString(R.string.publish_preparing)

                    activity.lifecycleScope.launch(Dispatchers.IO) {
                        val outcome = PublishManager.publish(
                            activity,
                            PublishRequest(
                                target = PublishTargetType.WORDPRESS,
                                title = postTitle,
                                rawMarkdown = rawMd,
                                originalFileName = tab.title,
                                isDraft = isDraft,
                                webDavFileUrl = tab.webDavUrl
                            )
                        ) { msg ->
                            activity.runOnUiThread {
                                if (dialog.isShowing) {
                                    progressTv.text = msg
                                }
                            }
                        }

                        withContext(Dispatchers.Main) {
                            if (activity.isFinishing || activity.isDestroyed) return@withContext
                            if (outcome.success) {
                                val hasPublishedUrl = !outcome.publishedUrl.isNullOrEmpty()
                                if (hasPublishedUrl) {
                                    val cm = activity.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
                                    cm.setPrimaryClip(ClipData.newPlainText("Published URL", outcome.publishedUrl))
                                }
                                isPublishing = false
                                if (dialog.isShowing) {
                                    try {
                                        dialog.dismiss()
                                    } catch (_: Exception) {
                                    }
                                }
                                val toastMsg = if (hasPublishedUrl) {
                                    activity.getString(R.string.toast_publish_url_copied)
                                } else {
                                    outcome.message
                                }
                                Toast.makeText(activity, toastMsg, Toast.LENGTH_SHORT).show()
                            } else {
                                isPublishing = false
                                btnRun.isEnabled = true
                                btnRun.isClickable = true
                                btnRun.alpha = 1f
                                progressTv.setTextColor(theme.errorText)
                                progressTv.text = outcome.message
                                activity.showSmartNotification(outcome.message, isLongError = true)
                            }
                        }
                    }
                }
            }
        }

        activity.registerAndShowManagedDialog(dialog)
        activity.configureThemedDialogWindow(dialog)
    }

    fun showRemoteStoragePickerDialog(isSaveMode: Boolean, includeLocalSaf: Boolean = false) {
        if (!isSaveMode) {
            val sourceTypes = MainActivity.resolveOpenStorageSources(includeLocalSaf)
            val sources = sourceTypes.map { source ->
                when (source) {
                    MainActivity.Companion.ExternalOpenSource.LOCAL_SAF -> activity.getString(R.string.remote_source_local)
                    MainActivity.Companion.ExternalOpenSource.WEBDAV -> activity.getString(R.string.explorer_tab_webdav)
                    MainActivity.Companion.ExternalOpenSource.GITHUB -> activity.getString(R.string.import_source_github)
                    MainActivity.Companion.ExternalOpenSource.NOTION -> activity.getString(R.string.import_source_notion)
                }
            }.toTypedArray()
            val titleRes = if (includeLocalSaf) R.string.empty_btn_open_external else R.string.dialog_remote_open_title
            AlertDialog.Builder(activity)
                .setTitle(activity.getString(titleRes))
                .setItems(sources) { _, which ->
                    when (sourceTypes.getOrNull(which)) {
                        MainActivity.Companion.ExternalOpenSource.LOCAL_SAF -> activity.launchOpenDocumentPicker()
                        MainActivity.Companion.ExternalOpenSource.WEBDAV -> showWebDavBrowserDialog(isSaveMode = false)
                        MainActivity.Companion.ExternalOpenSource.GITHUB -> openGitHubImportBrowser(null)
                        MainActivity.Companion.ExternalOpenSource.NOTION -> openNotionImportBrowser()
                        null -> Unit
                    }
                }
                .setNeutralButton(activity.getString(R.string.btn_publish_settings)) { _, _ ->
                    showPublishAccountsDialog()
                }
                .setNegativeButton(activity.getString(R.string.btn_cancel), null)
                .showManaged()
        } else {
            val targets = arrayOf(
                activity.getString(R.string.explorer_tab_webdav),
                activity.getString(R.string.import_source_github),
                activity.getString(R.string.import_source_notion),
                activity.getString(R.string.remote_source_local)
            )
            AlertDialog.Builder(activity)
                .setTitle(activity.getString(R.string.dialog_remote_save_title))
                .setItems(targets) { _, which ->
                    val mode = when (which) {
                        0 -> FileExplorerSidebar.Mode.WEBDAV
                        1 -> FileExplorerSidebar.Mode.GITHUB
                        2 -> FileExplorerSidebar.Mode.NOTION
                        else -> FileExplorerSidebar.Mode.SAF
                    }
                    requestSaveCurrentTabToStorage(mode)
                }
                .setNeutralButton(activity.getString(R.string.btn_publish_settings)) { _, _ ->
                    showPublishAccountsDialog()
                }
                .setNegativeButton(activity.getString(R.string.btn_cancel), null)
                .showManaged()
        }
    }

    fun requestSaveCurrentTabToStorage(targetMode: FileExplorerSidebar.Mode) {
        val tab = activity.tabs.getOrNull(activity.currentTabIndex)
        if (tab == null) {
            Toast.makeText(activity, activity.getString(R.string.toast_no_open_tab_to_upload), Toast.LENGTH_SHORT).show()
            return
        }
        activity.editorView.saveToActiveTab()
        if (MainActivity.shouldConfirmCrossStorageSave(tab, targetMode)) {
            val sourceLabel = storageModeDisplayName(MainActivity.getTabSourceMode(tab))
            val targetLabel = storageModeDisplayName(targetMode)
            AlertDialog.Builder(activity)
                .setTitle(activity.getString(R.string.dialog_cross_storage_save_title))
                .setMessage(activity.getString(R.string.dialog_cross_storage_save_msg, tab.title, sourceLabel, targetLabel))
                .setPositiveButton(activity.getString(R.string.btn_save)) { _, _ ->
                    executeSaveCurrentTabToStorage(tab, targetMode)
                }
                .setNegativeButton(activity.getString(R.string.btn_cancel), null)
                .showManaged()
        } else {
            executeSaveCurrentTabToStorage(tab, targetMode)
        }
    }

    private fun executeSaveCurrentTabToStorage(tab: TabSession, targetMode: FileExplorerSidebar.Mode) {
        when (targetMode) {
            FileExplorerSidebar.Mode.SAF -> {
                if (tab.uri != null) {
                    activity.saveCurrentTabToUri(tab.uri!!)
                } else {
                    activity.launchSaveAsPicker(tab.title)
                }
            }
            FileExplorerSidebar.Mode.WEBDAV -> {
                val sidebarDir = if (activity.isFileExplorerSidebarInitialized()) {
                    activity.fileExplorerSidebar.getCurrentWebDavDirUrl().ifBlank { null }
                } else null
                showWebDavBrowserDialog(isSaveMode = true, initialDirOverride = sidebarDir)
            }
            FileExplorerSidebar.Mode.GITHUB -> {
                if (!FileExplorerSidebar.isGitHubConfigured(EditorSettings.ghOwnerRepo, EditorSettings.ghToken)) {
                    Toast.makeText(activity, activity.getString(R.string.toast_github_not_configured), Toast.LENGTH_SHORT).show()
                    showPublishAccountsDialog(
                        initialTab = AccountConfigTab.GITHUB,
                        onSaved = { activity.fileExplorerSidebar.refresh() }
                    )
                    return
                }
                val sourceMode = MainActivity.getTabSourceMode(tab)
                val defaultDir = if (activity.isFileExplorerSidebarInitialized()) {
                    activity.fileExplorerSidebar.getCurrentGitHubDirPath().trim('/')
                } else ""
                val defaultPath = if (sourceMode == FileExplorerSidebar.Mode.GITHUB && !tab.remoteGitHubPath.isNullOrBlank()) {
                    tab.remoteGitHubPath!!.trim('/')
                } else if (defaultDir.isNotEmpty()) {
                    "$defaultDir/${tab.title}"
                } else {
                    tab.title
                }
                val input = EditText(activity).apply {
                    hint = activity.getString(R.string.hint_github_save_path)
                    setText(defaultPath)
                    setSelection(text.length)
                    isSingleLine = true
                }
                val pad = (20 * activity.resources.displayMetrics.density).toInt()
                val wrapper = FrameLayout(activity).apply {
                    setPadding(pad, pad / 2, pad, 0)
                    addView(input)
                }
                AlertDialog.Builder(activity)
                    .setTitle(activity.getString(R.string.dialog_github_save_path_title))
                    .setView(wrapper)
                    .setPositiveButton(activity.getString(R.string.btn_save)) { _, _ ->
                        val path = input.text.toString().trim().trim('/')
                        if (path.isEmpty()) {
                            Toast.makeText(activity, activity.getString(R.string.toast_enter_filename), Toast.LENGTH_SHORT).show()
                            return@setPositiveButton
                        }
                        val shouldBind = (sourceMode == null || sourceMode == FileExplorerSidebar.Mode.GITHUB)
                        saveCurrentTabToGitHub(tab, path, bindSource = shouldBind) {
                            activity.fileExplorerSidebar.refresh()
                        }
                    }
                    .setNegativeButton(activity.getString(R.string.btn_cancel), null)
                    .showManaged()
            }
            FileExplorerSidebar.Mode.NOTION -> {
                if (!FileExplorerSidebar.isNotionConfigured(EditorSettings.notionToken)) {
                    Toast.makeText(activity, activity.getString(R.string.toast_notion_not_configured), Toast.LENGTH_SHORT).show()
                    showPublishAccountsDialog(
                        initialTab = AccountConfigTab.NOTION,
                        onSaved = { activity.fileExplorerSidebar.refresh() }
                    )
                    return
                }
                val sourceMode = MainActivity.getTabSourceMode(tab)
                if (sourceMode == FileExplorerSidebar.Mode.NOTION && !tab.notionPageId.isNullOrBlank()) {
                    saveCurrentTabToNotion(tab, tab.notionPageId!!)
                    return
                }
                val defaultTitle = MarkdownConverter.extractTitle(
                    tab.lines,
                    tab.title,
                    activity.getString(R.string.doc_untitled_title)
                )
                val input = EditText(activity).apply {
                    hint = activity.getString(R.string.publish_post_title_hint)
                    setText(defaultTitle)
                    setSelection(text.length)
                    isSingleLine = true
                }
                val pad = (20 * activity.resources.displayMetrics.density).toInt()
                val wrapper = FrameLayout(activity).apply {
                    setPadding(pad, pad / 2, pad, 0)
                    addView(input)
                }
                AlertDialog.Builder(activity)
                    .setTitle(activity.getString(R.string.dialog_notion_save_title))
                    .setView(wrapper)
                    .setPositiveButton(activity.getString(R.string.btn_save)) { _, _ ->
                        val title = input.text.toString().trim().ifEmpty { defaultTitle }
                        val shouldBind = (sourceMode == null)
                        saveCurrentTabAsNewNotionPage(tab, title, bindSource = shouldBind)
                    }
                    .setNegativeButton(activity.getString(R.string.btn_cancel), null)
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
        activity.statusText.text = activity.getString(R.string.status_saving_notion)
        val rawMd = tab.lines.joinToString("\n")
        val loadingDialog = activity.showLoadingProgressDialog(activity.getString(R.string.status_saving_notion))
        activity.lifecycleScope.launch(Dispatchers.IO) {
            val outcome = PublishManager.publish(
                activity,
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
                activity.dismissDialogSafely(loadingDialog)
                if (activity.isFinishing || activity.isDestroyed) return@withContext
                if (outcome.success) {
                    if (bindSource) {
                        val currentLang = if (activity.tabs.getOrNull(activity.currentTabIndex) === tab) {
                            activity.editorView.getSyntaxLanguage()
                        } else {
                            tab.syntaxLangOverride ?: SyntaxHighlighter.detectLanguage(
                                tab.title,
                                tab.lines.firstOrNull { it.isNotBlank() } ?: ""
                            )
                        }
                        MainActivity.applyPostNotionPublishMetadata(tab, outcome.notionPageId, pageTitle, currentLang)
                        tab.isModified = false
                        if (activity.tabs.getOrNull(activity.currentTabIndex) === tab) {
                            activity.editorView.refreshLanguageDetection()
                            activity.editorView.invalidate()
                        }
                        activity.saveOpenTabsState()
                        activity.rebuildTabBar()
                        activity.updateInteractiveStatusBar()
                    }
                    if (activity.isFileExplorerSidebarInitialized()) {
                        val savedPageId = outcome.notionPageId
                        val parentId = PublishManager.normalizeNotionPageId(EditorSettings.notionParentPageId).ifEmpty { null }
                        if (!savedPageId.isNullOrBlank()) {
                            activity.fileExplorerSidebar.notifyNotionPageSaved(savedPageId, pageTitle, parentId)
                        } else {
                            activity.fileExplorerSidebar.scheduleNotionRefresh()
                        }
                    }
                    activity.statusText.text = activity.getString(R.string.status_saved_notion)
                    Toast.makeText(
                        activity,
                        activity.getString(R.string.toast_notion_save_success, pageTitle),
                        Toast.LENGTH_SHORT
                    ).show()
                    onSuccess?.invoke()
                } else {
                    activity.statusText.text = activity.getString(R.string.status_save_failed_short)
                    activity.showSmartNotification(
                        activity.getString(R.string.toast_save_failed, outcome.message),
                        isLongError = true
                    )
                }
            }
        }
    }

    fun showRenameWebDavFileDialog(fileUrl: String, currentName: String) {
        val input = EditText(activity).apply {
            hint = activity.getString(R.string.hint_remote_new_name)
            setText(currentName)
            setSelection(currentName.length)
            isSingleLine = true
        }
        val pad = (20 * activity.resources.displayMetrics.density).toInt()
        val wrapper = FrameLayout(activity).apply {
            setPadding(pad, pad / 2, pad, 0)
            addView(input)
        }
        AlertDialog.Builder(activity)
            .setTitle(activity.getString(R.string.dialog_remote_rename_title))
            .setView(wrapper)
            .setPositiveButton(activity.getString(R.string.btn_apply)) { _, _ ->
                val newName = input.text.toString().trim()
                if (newName.isEmpty() || newName.contains('/') || newName.contains('\\')) {
                    Toast.makeText(activity, activity.getString(R.string.err_invalid_remote_name), Toast.LENGTH_SHORT).show()
                    return@setPositiveButton
                }
                if (newName == currentName) return@setPositiveButton
                val loadingDialog = activity.showLoadingProgressDialog(activity.getString(R.string.msg_remote_renaming))
                activity.lifecycleScope.launch(Dispatchers.IO) {
                    try {
                        val destUrl = WebDavClient.renameResource(
                            sourceUrl = fileUrl,
                            newName = newName,
                            username = EditorSettings.webDavUsername,
                            password = EditorSettings.webDavPassword,
                            context = activity
                        )
                        withContext(Dispatchers.Main) {
                            activity.dismissDialogSafely(loadingDialog)
                            if (activity.isFinishing || activity.isDestroyed) return@withContext
                            for (tab in activity.tabs) {
                                if (tab.webDavUrl == fileUrl) {
                                    tab.webDavUrl = destUrl
                                    tab.title = newName
                                    tab.syntaxLangOverride = null
                                }
                            }
                            if (activity.tabs.getOrNull(activity.currentTabIndex)?.webDavUrl == destUrl) {
                                activity.editorView.refreshLanguageDetection()
                                activity.editorView.invalidate()
                            }
                            activity.rebuildTabBar()
                            activity.updateInteractiveStatusBar()
                            activity.saveOpenTabsState()
                            activity.fileExplorerSidebar.refresh()
                            Toast.makeText(
                                activity,
                                activity.getString(R.string.toast_remote_rename_success, newName),
                                Toast.LENGTH_SHORT
                            ).show()
                        }
                    } catch (e: Exception) {
                        withContext(Dispatchers.Main) {
                            activity.dismissDialogSafely(loadingDialog)
                            if (activity.isFinishing || activity.isDestroyed) return@withContext
                            activity.showSmartNotification(
                                activity.getString(R.string.toast_remote_rename_failed, e.message ?: activity.getString(R.string.err_unknown)),
                                isLongError = true
                            )
                        }
                    }
                }
            }
            .setNegativeButton(activity.getString(R.string.btn_cancel), null)
            .showManaged()
    }

    fun confirmDeleteWebDavFile(fileUrl: String, name: String) {
        AlertDialog.Builder(activity)
            .setTitle(activity.getString(R.string.dialog_remote_delete_title))
            .setMessage(activity.getString(R.string.dialog_remote_delete_msg, name))
            .setPositiveButton(activity.getString(R.string.explorer_action_delete)) { _, _ ->
                val loadingDialog = activity.showLoadingProgressDialog(activity.getString(R.string.msg_remote_deleting))
                activity.lifecycleScope.launch(Dispatchers.IO) {
                    try {
                        WebDavClient.deleteResource(
                            resourceUrl = fileUrl,
                            username = EditorSettings.webDavUsername,
                            password = EditorSettings.webDavPassword,
                            context = activity
                        )
                        withContext(Dispatchers.Main) {
                            activity.dismissDialogSafely(loadingDialog)
                            if (activity.isFinishing || activity.isDestroyed) return@withContext
                            for (tab in activity.tabs) {
                                if (tab.webDavUrl == fileUrl) {
                                    tab.webDavUrl = null
                                    tab.isModified = true
                                }
                            }
                            activity.rebuildTabBar()
                            activity.saveOpenTabsState()
                            activity.fileExplorerSidebar.refresh()
                            Toast.makeText(
                                activity,
                                activity.getString(R.string.toast_remote_delete_success, name),
                                Toast.LENGTH_SHORT
                            ).show()
                        }
                    } catch (e: Exception) {
                        withContext(Dispatchers.Main) {
                            activity.dismissDialogSafely(loadingDialog)
                            if (activity.isFinishing || activity.isDestroyed) return@withContext
                            activity.showSmartNotification(
                                activity.getString(R.string.toast_remote_delete_failed, e.message ?: activity.getString(R.string.err_unknown)),
                                isLongError = true
                            )
                        }
                    }
                }
            }
            .setNegativeButton(activity.getString(R.string.btn_cancel), null)
            .showManaged()
    }

    fun showRenameGitHubFileDialog(item: GitHubContentItem) {
        val input = EditText(activity).apply {
            hint = activity.getString(R.string.hint_remote_new_name)
            setText(item.name)
            setSelection(item.name.length)
            isSingleLine = true
        }
        val pad = (20 * activity.resources.displayMetrics.density).toInt()
        val wrapper = FrameLayout(activity).apply {
            setPadding(pad, pad / 2, pad, 0)
            addView(input)
        }
        AlertDialog.Builder(activity)
            .setTitle(activity.getString(R.string.dialog_remote_rename_title))
            .setView(wrapper)
            .setPositiveButton(activity.getString(R.string.btn_apply)) { _, _ ->
                val newName = input.text.toString().trim()
                if (newName.isEmpty() || newName.contains('/') || newName.contains('\\')) {
                    Toast.makeText(activity, activity.getString(R.string.err_invalid_remote_name), Toast.LENGTH_SHORT).show()
                    return@setPositiveButton
                }
                if (newName == item.name) return@setPositiveButton
                val loadingDialog = activity.showLoadingProgressDialog(activity.getString(R.string.msg_remote_renaming))
                activity.lifecycleScope.launch(Dispatchers.IO) {
                    val res = PublishManager.renameGitHubFile(item, newName, activity)
                    withContext(Dispatchers.Main) {
                        activity.dismissDialogSafely(loadingDialog)
                        if (activity.isFinishing || activity.isDestroyed) return@withContext
                        if (res.success && res.data != null) {
                            val newPath = res.data
                            val oldNormalized = item.path.trim('/')
                            for (tab in activity.tabs) {
                                if (tab.remoteGitHubPath?.trim('/') == oldNormalized) {
                                    tab.remoteGitHubPath = newPath
                                    tab.title = newName
                                    tab.syntaxLangOverride = null
                                }
                            }
                            if (activity.tabs.getOrNull(activity.currentTabIndex)?.remoteGitHubPath == newPath) {
                                activity.editorView.refreshLanguageDetection()
                                activity.editorView.invalidate()
                            }
                            activity.rebuildTabBar()
                            activity.updateInteractiveStatusBar()
                            activity.saveOpenTabsState()
                            activity.fileExplorerSidebar.refresh()
                            Toast.makeText(
                                activity,
                                activity.getString(R.string.toast_remote_rename_success, newName),
                                Toast.LENGTH_SHORT
                            ).show()
                        } else {
                            activity.showSmartNotification(
                                activity.getString(R.string.toast_remote_rename_failed, res.errorMessage ?: activity.getString(R.string.err_unknown)),
                                isLongError = true
                            )
                        }
                    }
                }
            }
            .setNegativeButton(activity.getString(R.string.btn_cancel), null)
            .showManaged()
    }

    fun confirmDeleteGitHubFile(item: GitHubContentItem) {
        AlertDialog.Builder(activity)
            .setTitle(activity.getString(R.string.dialog_remote_delete_title))
            .setMessage(activity.getString(R.string.dialog_remote_delete_msg, item.name))
            .setPositiveButton(activity.getString(R.string.explorer_action_delete)) { _, _ ->
                val loadingDialog = activity.showLoadingProgressDialog(activity.getString(R.string.msg_remote_deleting))
                activity.lifecycleScope.launch(Dispatchers.IO) {
                    val res = PublishManager.deleteGitHubFile(item, activity)
                    withContext(Dispatchers.Main) {
                        activity.dismissDialogSafely(loadingDialog)
                        if (activity.isFinishing || activity.isDestroyed) return@withContext
                        if (res.success) {
                            val oldNormalized = item.path.trim('/')
                            for (tab in activity.tabs) {
                                if (tab.remoteGitHubPath?.trim('/') == oldNormalized) {
                                    tab.remoteGitHubPath = null
                                    tab.isModified = true
                                }
                            }
                            activity.rebuildTabBar()
                            activity.saveOpenTabsState()
                            activity.fileExplorerSidebar.refresh()
                            Toast.makeText(
                                activity,
                                activity.getString(R.string.toast_remote_delete_success, item.name),
                                Toast.LENGTH_SHORT
                            ).show()
                        } else {
                            activity.showSmartNotification(
                                activity.getString(R.string.toast_remote_delete_failed, res.errorMessage ?: activity.getString(R.string.err_unknown)),
                                isLongError = true
                            )
                        }
                    }
                }
            }
            .setNegativeButton(activity.getString(R.string.btn_cancel), null)
            .showManaged()
    }

    fun showRenameNotionPageDialog(page: NotionPageSummary) {
        val input = EditText(activity).apply {
            hint = activity.getString(R.string.hint_remote_new_name)
            setText(page.title)
            setSelection(page.title.length)
            isSingleLine = true
        }
        val pad = (20 * activity.resources.displayMetrics.density).toInt()
        val wrapper = FrameLayout(activity).apply {
            setPadding(pad, pad / 2, pad, 0)
            addView(input)
        }
        AlertDialog.Builder(activity)
            .setTitle(activity.getString(R.string.dialog_remote_rename_title))
            .setView(wrapper)
            .setPositiveButton(activity.getString(R.string.btn_apply)) { _, _ ->
                val newTitle = input.text.toString().trim()
                if (newTitle.isEmpty()) {
                    Toast.makeText(activity, activity.getString(R.string.err_invalid_remote_name), Toast.LENGTH_SHORT).show()
                    return@setPositiveButton
                }
                if (newTitle == page.title) return@setPositiveButton
                val loadingDialog = activity.showLoadingProgressDialog(activity.getString(R.string.msg_remote_renaming))
                activity.lifecycleScope.launch(Dispatchers.IO) {
                    val res = PublishManager.renameNotionPage(page.id, newTitle, activity)
                    withContext(Dispatchers.Main) {
                        activity.dismissDialogSafely(loadingDialog)
                        if (activity.isFinishing || activity.isDestroyed) return@withContext
                        if (res.success) {
                            val normId = PublishManager.normalizeNotionPageId(page.id)
                            val safeBase = newTitle.replace(Regex("""[\\/:*?"<>|]"""), "_").ifEmpty { "notion_page" }
                            val tabTitle = if (safeBase.endsWith(".md", ignoreCase = true)) safeBase else "$safeBase.md"
                            for (tab in activity.tabs) {
                                val tabNorm = tab.notionPageId?.let { PublishManager.normalizeNotionPageId(it) }.orEmpty()
                                if (tabNorm == normId) {
                                    tab.notionTitle = newTitle
                                    tab.title = tabTitle
                                }
                            }
                            activity.rebuildTabBar()
                            activity.saveOpenTabsState()
                            activity.fileExplorerSidebar.notifyNotionPageSaved(page.id, newTitle, page.parentPageId)
                            Toast.makeText(
                                activity,
                                activity.getString(R.string.toast_remote_rename_success, newTitle),
                                Toast.LENGTH_SHORT
                            ).show()
                        } else {
                            activity.showSmartNotification(
                                activity.getString(R.string.toast_remote_rename_failed, res.errorMessage ?: activity.getString(R.string.err_unknown)),
                                isLongError = true
                            )
                        }
                    }
                }
            }
            .setNegativeButton(activity.getString(R.string.btn_cancel), null)
            .showManaged()
    }

    fun confirmDeleteNotionPage(page: NotionPageSummary) {
        AlertDialog.Builder(activity)
            .setTitle(activity.getString(R.string.dialog_remote_delete_title))
            .setMessage(activity.getString(R.string.dialog_remote_delete_msg, page.title))
            .setPositiveButton(activity.getString(R.string.explorer_action_delete)) { _, _ ->
                val loadingDialog = activity.showLoadingProgressDialog(activity.getString(R.string.msg_remote_deleting))
                activity.lifecycleScope.launch(Dispatchers.IO) {
                    val res = PublishManager.deleteNotionPage(page.id, activity)
                    withContext(Dispatchers.Main) {
                        activity.dismissDialogSafely(loadingDialog)
                        if (activity.isFinishing || activity.isDestroyed) return@withContext
                        if (res.success) {
                            val normId = PublishManager.normalizeNotionPageId(page.id)
                            for (tab in activity.tabs) {
                                val tabNorm = tab.notionPageId?.let { PublishManager.normalizeNotionPageId(it) }.orEmpty()
                                if (tabNorm == normId) {
                                    tab.notionPageId = null
                                    tab.notionTitle = null
                                    tab.isModified = true
                                }
                            }
                            activity.rebuildTabBar()
                            activity.saveOpenTabsState()
                            activity.fileExplorerSidebar.notifyNotionPageDeleted(page.id)
                            Toast.makeText(
                                activity,
                                activity.getString(R.string.toast_remote_delete_success, page.title),
                                Toast.LENGTH_SHORT
                            ).show()
                        } else {
                            activity.showSmartNotification(
                                activity.getString(R.string.toast_remote_delete_failed, res.errorMessage ?: activity.getString(R.string.err_unknown)),
                                isLongError = true
                            )
                        }
                    }
                }
            }
            .setNegativeButton(activity.getString(R.string.btn_cancel), null)
            .showManaged()
    }

    fun showRemoteImportSourceDialog(includeLocalSaf: Boolean = false) {
        showRemoteStoragePickerDialog(isSaveMode = false, includeLocalSaf = includeLocalSaf)
    }

    fun openGitHubImportBrowser(currentPath: String? = null) {
        if (EditorSettings.ghOwnerRepo.trim().isEmpty() || EditorSettings.ghToken.trim().isEmpty()) {
            Toast.makeText(activity, activity.getString(R.string.toast_github_not_configured), Toast.LENGTH_SHORT).show()
            showPublishAccountsDialog(
                initialTab = AccountConfigTab.GITHUB,
                onSaved = { openGitHubImportBrowser(currentPath) }
            )
            return
        }
        val loadingDialog = AlertDialog.Builder(activity)
            .setMessage(activity.getString(R.string.msg_loading_remote_list))
            .setCancelable(false)
            .show()

        activity.lifecycleScope.launch(Dispatchers.IO) {
            val res = PublishManager.listGitHubContents(currentPath, activity)
            withContext(Dispatchers.Main) {
                loadingDialog.dismiss()
                if (!res.success) {
                    activity.showSmartNotification(
                        activity.getString(R.string.toast_import_failed, res.errorMessage ?: activity.getString(R.string.err_unknown)),
                        isLongError = true
                    )
                    return@withContext
                }
                val items = res.data.orEmpty()
                val effectivePath = (currentPath ?: items.firstOrNull()?.path?.substringBeforeLast('/', "") ?: "").trim('/')
                if (items.isEmpty() && effectivePath.isEmpty()) {
                    Toast.makeText(activity, activity.getString(R.string.toast_remote_list_empty), Toast.LENGTH_SHORT).show()
                    return@withContext
                }

                val labels = ArrayList<String>()
                val actions = ArrayList<() -> Unit>()
                if (effectivePath.isNotEmpty()) {
                    val parentPath = effectivePath.substringBeforeLast('/', "")
                    labels.add(activity.getString(R.string.import_parent_folder))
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
                AlertDialog.Builder(activity)
                    .setTitle(activity.getString(R.string.dialog_github_files_title, titlePath))
                    .setItems(labels.toTypedArray()) { _, idx ->
                        actions.getOrNull(idx)?.invoke()
                    }
                    .setNegativeButton(activity.getString(R.string.btn_close), null)
                    .showManaged()
            }
        }
    }

    fun downloadAndOpenGitHubFile(item: GitHubContentItem) {
        val dup = MainActivity.checkDuplicateGitHubPath(activity.tabs, item.path)
        when (dup.action) {
            MainActivity.DuplicateOpenAction.SWITCH_EXISTING -> {
                activity.switchToTab(dup.existingIndex)
                activity.editorView.requestFocus()
                Toast.makeText(activity, activity.getString(R.string.toast_switched_existing_tab), Toast.LENGTH_SHORT).show()
                return
            }
            MainActivity.DuplicateOpenAction.PROMPT_MODIFIED -> {
                AlertDialog.Builder(activity)
                    .setTitle(activity.getString(R.string.dialog_duplicate_modified_title))
                    .setMessage(activity.getString(R.string.dialog_duplicate_modified_msg, item.name))
                    .setPositiveButton(activity.getString(R.string.btn_switch_existing_tab)) { _, _ ->
                        activity.switchToTab(dup.existingIndex)
                        activity.editorView.requestFocus()
                    }
                    .setNegativeButton(activity.getString(R.string.btn_reload_original)) { _, _ ->
                        loadGitHubFileWithProgress(item, replaceExistingIndex = dup.existingIndex)
                    }
                    .showManaged()
                return
            }
            MainActivity.DuplicateOpenAction.OPEN_NEW -> {
                loadGitHubFileWithProgress(item, replaceExistingIndex = -1)
            }
        }
    }

    private fun loadGitHubFileWithProgress(item: GitHubContentItem, replaceExistingIndex: Int) {
        val loadingDialog = AlertDialog.Builder(activity)
            .setMessage(activity.getString(R.string.msg_downloading_remote))
            .setCancelable(false)
            .show()

        activity.lifecycleScope.launch(Dispatchers.IO) {
            val res = PublishManager.downloadGitHubFile(item, activity)
            withContext(Dispatchers.Main) {
                loadingDialog.dismiss()
                val text = res.data
                if (res.success && text != null) {
                    openImportedTextInNewTab(
                        fileName = item.name,
                        content = text,
                        remoteGitHubPath = item.path,
                        remoteGitHubSha = item.sha,
                        replaceExistingIndex = replaceExistingIndex
                    )
                } else {
                    activity.showSmartNotification(
                        activity.getString(R.string.toast_import_failed, res.errorMessage ?: activity.getString(R.string.err_unknown)),
                        isLongError = true
                    )
                }
            }
        }
    }

    fun openNotionImportBrowser() {
        if (EditorSettings.notionToken.trim().isEmpty()) {
            Toast.makeText(activity, activity.getString(R.string.toast_notion_not_configured), Toast.LENGTH_SHORT).show()
            showPublishAccountsDialog(
                initialTab = AccountConfigTab.NOTION,
                onSaved = { openNotionImportBrowser() }
            )
            return
        }
        val loadingDialog = AlertDialog.Builder(activity)
            .setMessage(activity.getString(R.string.msg_loading_remote_list))
            .setCancelable(false)
            .show()

        activity.lifecycleScope.launch(Dispatchers.IO) {
            val res = PublishManager.listNotionPages(context = activity)
            withContext(Dispatchers.Main) {
                loadingDialog.dismiss()
                if (!res.success) {
                    activity.showSmartNotification(
                        activity.getString(R.string.toast_import_failed, res.errorMessage ?: activity.getString(R.string.err_unknown)),
                        isLongError = true
                    )
                    return@withContext
                }
                val pages = PublishManager.sortNotionPagesAsTree(res.data.orEmpty())
                if (pages.isEmpty()) {
                    Toast.makeText(activity, activity.getString(R.string.toast_remote_list_empty), Toast.LENGTH_SHORT).show()
                    return@withContext
                }
                val labels = pages.map { page ->
                    PublishManager.formatNotionPageTreeLabel(page, includeDate = true)
                }.toTypedArray()

                AlertDialog.Builder(activity)
                    .setTitle(activity.getString(R.string.dialog_notion_pages_title))
                    .setItems(labels) { _, idx ->
                        pages.getOrNull(idx)?.let { downloadAndOpenNotionPage(it) }
                    }
                    .setNegativeButton(activity.getString(R.string.btn_close), null)
                    .showManaged()
            }
        }
    }

    fun downloadAndOpenNotionPage(page: NotionPageSummary) {
        val dup = MainActivity.checkDuplicateNotionPageId(activity.tabs, page.id)
        when (dup.action) {
            MainActivity.DuplicateOpenAction.SWITCH_EXISTING -> {
                activity.switchToTab(dup.existingIndex)
                activity.editorView.requestFocus()
                Toast.makeText(activity, activity.getString(R.string.toast_switched_existing_tab), Toast.LENGTH_SHORT).show()
                return
            }
            MainActivity.DuplicateOpenAction.PROMPT_MODIFIED -> {
                AlertDialog.Builder(activity)
                    .setTitle(activity.getString(R.string.dialog_duplicate_modified_title))
                    .setMessage(activity.getString(R.string.dialog_duplicate_modified_msg, page.title))
                    .setPositiveButton(activity.getString(R.string.btn_switch_existing_tab)) { _, _ ->
                        activity.switchToTab(dup.existingIndex)
                        activity.editorView.requestFocus()
                    }
                    .setNegativeButton(activity.getString(R.string.btn_reload_original)) { _, _ ->
                        loadNotionPageWithProgress(page, replaceExistingIndex = dup.existingIndex)
                    }
                    .showManaged()
                return
            }
            MainActivity.DuplicateOpenAction.OPEN_NEW -> {
                loadNotionPageWithProgress(page, replaceExistingIndex = -1)
            }
        }
    }

    private fun loadNotionPageWithProgress(page: NotionPageSummary, replaceExistingIndex: Int) {
        val loadingDialog = AlertDialog.Builder(activity)
            .setMessage(activity.getString(R.string.msg_downloading_remote))
            .setCancelable(false)
            .show()

        activity.lifecycleScope.launch(Dispatchers.IO) {
            val res = PublishManager.downloadNotionPageAsMarkdown(page.id, activity)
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
                    activity.showSmartNotification(
                        activity.getString(R.string.toast_import_failed, res.errorMessage ?: activity.getString(R.string.err_unknown)),
                        isLongError = true
                    )
                }
            }
        }
    }

    internal fun reloadGitHubTabWithProgress(tabIndex: Int, remotePath: String, fileName: String) {
        val loadingDialog = activity.showLoadingProgressDialog(activity.getString(R.string.dialog_loading_file, fileName))
        activity.lifecycleScope.launch(Dispatchers.IO) {
            val res = PublishManager.downloadGitHubFile(
                GitHubContentItem(name = fileName, path = remotePath, type = "file"),
                activity
            )
            withContext(Dispatchers.Main) {
                activity.dismissDialogSafely(loadingDialog)
                if (activity.isFinishing || activity.isDestroyed) return@withContext
                val text = res.data
                if (res.success && text != null) {
                    val normalizedPath = remotePath.trim('/')
                    val targetIdx = if (activity.tabs.getOrNull(tabIndex)?.remoteGitHubPath?.trim('/') == normalizedPath) {
                        tabIndex
                    } else {
                        activity.tabs.indexOfFirst { it.remoteGitHubPath?.trim('/') == normalizedPath }
                    }
                    if (targetIdx >= 0) {
                        openImportedTextInNewTab(
                            fileName = fileName,
                            content = text,
                            remoteGitHubPath = remotePath,
                            replaceExistingIndex = targetIdx,
                            isReload = true
                        )
                    }
                } else {
                    activity.showSmartNotification(
                        activity.getString(R.string.toast_reload_remote_failed, res.errorMessage ?: activity.getString(R.string.err_unknown)),
                        isLongError = true
                    )
                }
            }
        }
    }

    internal fun reloadNotionTabWithProgress(tabIndex: Int, pageId: String, notionTitle: String?, fileName: String) {
        val loadingDialog = activity.showLoadingProgressDialog(activity.getString(R.string.dialog_loading_file, fileName))
        activity.lifecycleScope.launch(Dispatchers.IO) {
            val res = PublishManager.downloadNotionPageAsMarkdown(pageId, activity)
            withContext(Dispatchers.Main) {
                activity.dismissDialogSafely(loadingDialog)
                if (activity.isFinishing || activity.isDestroyed) return@withContext
                val markdown = res.data
                if (res.success && markdown != null) {
                    val normId = PublishManager.normalizeNotionPageId(pageId)
                    val targetIdx = if (activity.tabs.getOrNull(tabIndex)?.notionPageId?.let { PublishManager.normalizeNotionPageId(it) } == normId) {
                        tabIndex
                    } else {
                        activity.tabs.indexOfFirst { it.notionPageId?.let { id -> PublishManager.normalizeNotionPageId(id) } == normId }
                    }
                    if (targetIdx >= 0) {
                        openImportedTextInNewTab(
                            fileName = fileName,
                            content = markdown,
                            notionPageId = normId,
                            notionTitle = notionTitle,
                            replaceExistingIndex = targetIdx,
                            isReload = true
                        )
                    }
                } else {
                    activity.showSmartNotification(
                        activity.getString(R.string.toast_reload_remote_failed, res.errorMessage ?: activity.getString(R.string.err_unknown)),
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
        remoteGitHubSha: String? = null,
        notionPageId: String? = null,
        notionTitle: String? = null,
        replaceExistingIndex: Int = -1,
        isReload: Boolean = false
    ) {
        val normalized = content.replace("\r\n", "\n").replace("\r", "\n")
        val lines = ArrayList(normalized.split('\n'))
        if (lines.isEmpty()) lines.add("")
        val cleanNotionId = notionPageId?.takeIf { it.isNotBlank() }
        val cleanNotionTitle = notionTitle?.takeIf { it.isNotBlank() }
        val targetIndex = if (replaceExistingIndex in activity.tabs.indices) {
            val existing = activity.tabs[replaceExistingIndex]
            existing.title = fileName
            existing.remoteGitHubPath = remoteGitHubPath
            existing.remoteGitHubSha = remoteGitHubSha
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
            activity.tabs.add(
                TabSession(
                    title = fileName,
                    remoteGitHubPath = remoteGitHubPath,
                    remoteGitHubSha = remoteGitHubSha,
                    notionPageId = cleanNotionId,
                    notionTitle = cleanNotionTitle,
                    encoding = Charsets.UTF_8,
                    lines = lines,
                    isModified = false
                )
            )
            activity.tabs.size - 1
        }
        activity.switchToTab(targetIndex)
        activity.saveOpenTabsState()
        if (isReload && replaceExistingIndex in activity.tabs.indices) {
            activity.editorView.requestFocus()
            Toast.makeText(activity, activity.getString(R.string.toast_reload_remote_success, fileName), Toast.LENGTH_SHORT).show()
        } else {
            Toast.makeText(activity, activity.getString(R.string.toast_import_success, fileName), Toast.LENGTH_SHORT).show()
        }
    }

    fun showWebDavConfigDialog(onSaved: (() -> Unit)? = null) {
        showPublishAccountsDialog(onSaved = onSaved, initialTab = AccountConfigTab.WEBDAV)
    }

    fun showWebDavBrowserDialog(isSaveMode: Boolean, initialDirOverride: String? = null) {
        val activeTab = activity.tabs.getOrNull(activity.currentTabIndex)
        if (isSaveMode && activeTab == null) {
            Toast.makeText(activity, activity.getString(R.string.toast_no_open_tab_to_upload), Toast.LENGTH_SHORT).show()
            return
        }

        val initialUrl = initialDirOverride?.trim()?.takeIf { it.isNotEmpty() }
            ?.let { WebDavClient.normalizeDirUrl(it) }
            ?: MainActivity.resolveInitialWebDavDirUrl(activity.tabs, activity.currentTabIndex, EditorSettings.webDavBaseUrl)
        if (initialUrl.isBlank()) {
            showWebDavConfigDialog {
                if (EditorSettings.webDavBaseUrl.isNotBlank()) {
                    showWebDavBrowserDialog(isSaveMode, initialDirOverride)
                }
            }
            return
        }

        var currentDirUrl = initialUrl

        val rootLayout = LinearLayout(activity).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(32, 18, 32, 12)
        }

        val topCtrlRow = LinearLayout(activity).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        val pathTv = TextView(activity).apply {
            text = currentDirUrl
            textSize = 11.5f
            typeface = Typeface.DEFAULT_BOLD
            setTextColor(Color.parseColor("#0284C7"))
            layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
        }
        val btnUpDir = Button(activity).apply { text = activity.getString(R.string.webdav_btn_up) }
        val btnCfg = Button(activity).apply { text = activity.getString(R.string.webdav_btn_server_cfg) }
        topCtrlRow.addView(pathTv)
        topCtrlRow.addView(btnUpDir)
        topCtrlRow.addView(btnCfg)
        rootLayout.addView(topCtrlRow)

        val saveFileNameInput = EditText(activity).apply {
            hint = activity.getString(R.string.webdav_remote_filename_hint)
            setText(activeTab?.title ?: "")
            visibility = if (isSaveMode) View.VISIBLE else View.GONE
        }
        if (isSaveMode) {
            rootLayout.addView(saveFileNameInput)
        }

        val statusTv = TextView(activity).apply {
            text = activity.getString(R.string.webdav_loading_list)
            textSize = 12f
            setPadding(4, 8, 4, 8)
        }
        rootLayout.addView(statusTv)

        val listScroll = ScrollView(activity).apply {
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                (activity.resources.displayMetrics.heightPixels * 0.42f).toInt()
            )
            setBackgroundColor(Color.parseColor("#F8FAFC"))
        }
        val listContainer = LinearLayout(activity).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(6, 6, 6, 6)
        }
        listScroll.addView(listContainer)
        rootLayout.addView(listScroll)

        val builder = AlertDialog.Builder(activity)
            .setTitle(activity.getString(if (isSaveMode) R.string.webdav_dialog_upload_title else R.string.webdav_dialog_open_title))
            .setView(rootLayout)
            .setNegativeButton(activity.getString(R.string.btn_close), null)

        if (isSaveMode) {
            builder.setPositiveButton(activity.getString(R.string.webdav_btn_save_here)) { _, _ ->
                val rawName = saveFileNameInput.text.toString().trim()
                if (rawName.isEmpty()) {
                    Toast.makeText(activity, activity.getString(R.string.toast_enter_filename), Toast.LENGTH_SHORT).show()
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
            statusTv.text = activity.getString(R.string.webdav_loading)
            listContainer.removeAllViews()

            activity.lifecycleScope.launch(Dispatchers.IO) {
                try {
                    val items = WebDavClient.listDirectory(
                        currentDirUrl,
                        EditorSettings.webDavUsername,
                        EditorSettings.webDavPassword,
                        activity
                    )
                    withContext(Dispatchers.Main) {
                        statusTv.text = activity.getString(
                            R.string.webdav_folder_file_count,
                            items.count { it.isDirectory },
                            items.count { !it.isDirectory }
                        )
                        listContainer.removeAllViews()
                        if (items.isEmpty()) {
                            listContainer.addView(TextView(activity).apply {
                                text = activity.getString(R.string.webdav_empty_folder)
                                setPadding(16, 24, 16, 24)
                            })
                        }
                        for (item in items) {
                            val rowTv = TextView(activity).apply {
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
                            val div = View(activity).apply {
                                setBackgroundColor(Color.parseColor("#E2E8F0"))
                                layoutParams = LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, 1)
                            }
                            listContainer.addView(rowTv)
                            listContainer.addView(div)
                        }
                    }
                } catch (e: Exception) {
                    withContext(Dispatchers.Main) {
                        statusTv.text = activity.getString(R.string.webdav_conn_error, e.message ?: "")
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

        activity.registerAndShowManagedDialog(dialog)
        loadDir(currentDirUrl)
    }

    fun openWebDavFileInNewTab(fileUrl: String, fileName: String) {
        val dup = MainActivity.checkDuplicateWebDavUrl(activity.tabs, fileUrl)
        when (dup.action) {
            MainActivity.DuplicateOpenAction.SWITCH_EXISTING -> {
                activity.switchToTab(dup.existingIndex)
                activity.editorView.requestFocus()
                Toast.makeText(activity, activity.getString(R.string.toast_switched_existing_tab), Toast.LENGTH_SHORT).show()
                return
            }
            MainActivity.DuplicateOpenAction.PROMPT_MODIFIED -> {
                AlertDialog.Builder(activity)
                    .setTitle(activity.getString(R.string.dialog_duplicate_modified_title))
                    .setMessage(activity.getString(R.string.dialog_duplicate_modified_msg, fileName))
                    .setPositiveButton(activity.getString(R.string.btn_switch_existing_tab)) { _, _ ->
                        activity.switchToTab(dup.existingIndex)
                        activity.editorView.requestFocus()
                    }
                    .setNegativeButton(activity.getString(R.string.btn_reload_original)) { _, _ ->
                        loadWebDavFileWithProgress(fileUrl, fileName, replaceExistingIndex = dup.existingIndex)
                    }
                    .showManaged()
                return
            }
            MainActivity.DuplicateOpenAction.OPEN_NEW -> {
                loadWebDavFileWithProgress(fileUrl, fileName, replaceExistingIndex = -1)
            }
        }
    }

    internal fun loadWebDavFileWithProgress(fileUrl: String, fileName: String, replaceExistingIndex: Int) {
        if (WebDavClient.isInsecureHttpWithCredentials(fileUrl, EditorSettings.webDavUsername, EditorSettings.webDavPassword)) {
            Toast.makeText(activity, activity.getString(R.string.warn_webdav_insecure_http_auth), Toast.LENGTH_LONG).show()
        }
        activity.statusText.text = activity.getString(R.string.status_webdav_downloading)
        val loadingDialog = activity.showLoadingProgressDialog(activity.getString(R.string.dialog_loading_file, fileName))
        activity.fileIoExecutor.execute {
            try {
                val start = System.currentTimeMillis()
                val dl = WebDavClient.downloadBytesWithEtag(
                    fileUrl,
                    EditorSettings.webDavUsername,
                    EditorSettings.webDavPassword
                )
                val tempSession = TabSession(title = fileName, webDavUrl = fileUrl, webDavEtag = dl.etag)
                LargeTextEditorView.loadFromStreamIntoSession(tempSession, ByteArrayInputStream(dl.bytes))
                val elapsed = System.currentTimeMillis() - start

                activity.runOnUiThread {
                    activity.dismissDialogSafely(loadingDialog)
                    if (activity.isFinishing || activity.isDestroyed) return@runOnUiThread
                    if (replaceExistingIndex in activity.tabs.indices) {
                        val existing = activity.tabs[replaceExistingIndex]
                        existing.title = fileName
                        existing.webDavUrl = fileUrl
                        TabSessionManager.applyLoadedSessionAtomically(existing, tempSession)
                        activity.switchToTab(replaceExistingIndex)
                    } else {
                        activity.tabs.add(tempSession)
                        activity.switchToTab(activity.tabs.size - 1)
                    }
                    activity.saveOpenTabsState()
                    activity.encodingText.text = "${activity.formatEncodingLabel(tempSession.encoding, tempSession.hasBom)} (DAV ${elapsed}ms)"
                    activity.editorView.requestFocus()
                    Toast.makeText(activity, activity.getString(R.string.toast_webdav_open_success, fileName), Toast.LENGTH_SHORT).show()
                }
            } catch (e: Exception) {
                activity.runOnUiThread {
                    activity.dismissDialogSafely(loadingDialog)
                    if (activity.isFinishing || activity.isDestroyed) return@runOnUiThread
                    activity.statusText.text = activity.getString(R.string.status_webdav_open_failed)
                    activity.showSmartNotification(
                        activity.getString(R.string.toast_webdav_download_error, e.message ?: ""),
                        isLongError = true
                    )
                }
            }
        }
    }

    fun uploadCurrentTabToWebDav(fileUrl: String, fileName: String, allowLossyEncoding: Boolean = false) {
        val tab = activity.tabs.getOrNull(activity.currentTabIndex) ?: return
        if (WebDavClient.isInsecureHttpWithCredentials(fileUrl, EditorSettings.webDavUsername, EditorSettings.webDavPassword)) {
            Toast.makeText(activity, activity.getString(R.string.warn_webdav_insecure_http_auth), Toast.LENGTH_LONG).show()
        }
        val snapshotLines = tab.lines.toList()
        val charset = tab.encoding
        val hasBom = tab.hasBom
        val lineEnd = if (tab.lineEnding == "CRLF") "\r\n" else "\n"
        val trailingNl = tab.hasTrailingNewline
        val savedRevision = tab.editRevision
        val expectedEtag = tab.webDavEtag

        if (!allowLossyEncoding && TabSessionManager.hasUnmappableCharacters(snapshotLines, charset, lineEnd, trailingNl)) {
            AlertDialog.Builder(activity)
                .setTitle(activity.getString(R.string.dialog_unmappable_encoding_title))
                .setMessage(activity.getString(R.string.dialog_unmappable_encoding_msg, charset.name()))
                .setPositiveButton(activity.getString(R.string.btn_save_as_utf8)) { _, _ ->
                    tab.encoding = Charsets.UTF_8
                    if (activity.tabs.getOrNull(activity.currentTabIndex) === tab) {
                        activity.editorView.detectedEncoding = Charsets.UTF_8
                    }
                    uploadCurrentTabToWebDav(fileUrl, fileName, allowLossyEncoding = true)
                }
                .setNeutralButton(activity.getString(R.string.btn_save_anyway)) { _, _ ->
                    uploadCurrentTabToWebDav(fileUrl, fileName, allowLossyEncoding = true)
                }
                .setNegativeButton(activity.getString(R.string.btn_cancel), null)
                .show()
            return
        }

        activity.statusText.text = activity.getString(R.string.status_webdav_uploading)

        val contentBytes = TabSessionManager.encodeTabSnapshotBytes(snapshotLines, charset, hasBom, lineEnd, trailingNl)
        activity.lifecycleScope.launch(Dispatchers.IO) {
            try {
                val newEtag = WebDavClient.uploadBytes(
                    fileUrl,
                    contentBytes,
                    EditorSettings.webDavUsername,
                    EditorSettings.webDavPassword,
                    activity,
                    expectedEtag = expectedEtag
                )
                withContext(Dispatchers.Main) {
                    tab.webDavUrl = fileUrl
                    tab.title = fileName
                    tab.syntaxLangOverride = null
                    if (newEtag != null) tab.webDavEtag = newEtag
                    tab.clearModifiedIfUnchangedSince(savedRevision)
                    if (activity.tabs.getOrNull(activity.currentTabIndex) === tab) {
                        activity.editorView.refreshLanguageDetection()
                        activity.editorView.invalidate()
                    }
                    activity.saveOpenTabsState()
                    activity.rebuildTabBar()
                    activity.applyEmptyStateTheme(activity.editorView.currentTheme)
                    activity.fileExplorerSidebar.applyTheme(activity.editorView.currentTheme)
                    activity.updateInteractiveStatusBar()
                    activity.statusText.text = activity.getString(R.string.status_webdav_saved, charset.name())
                    Toast.makeText(activity, activity.getString(R.string.toast_webdav_save_success, fileName), Toast.LENGTH_SHORT).show()
                }
            } catch (e: Exception) {
                withContext(Dispatchers.Main) {
                    activity.statusText.text = activity.getString(R.string.status_webdav_save_failed)
                    activity.showSmartNotification(
                        activity.getString(R.string.toast_webdav_upload_error, e.message ?: ""),
                        isLongError = true
                    )
                }
            }
        }
    }

    fun saveCurrentTabToGitHub(
        tab: TabSession,
        remotePath: String,
        bindSource: Boolean = true,
        onSuccess: (() -> Unit)? = null
    ) {
        activity.statusText.text = activity.getString(R.string.status_saving_github)
        val savedRevision = tab.editRevision
        val snapshotLines = tab.lines.toList()
        val rawMd = snapshotLines.joinToString("\n")
        val commitTitle = MarkdownConverter.extractTitle(snapshotLines, tab.title, activity.getString(R.string.doc_untitled_title))
        activity.lifecycleScope.launch(Dispatchers.IO) {
            val outcome = PublishManager.publish(
                activity,
                PublishRequest(
                    target = PublishTargetType.GITHUB,
                    title = commitTitle,
                    rawMarkdown = rawMd,
                    originalFileName = tab.title,
                    isDraft = false,
                    webDavFileUrl = tab.webDavUrl,
                    remoteGitHubPath = remotePath,
                    expectedGitHubSha = tab.remoteGitHubSha
                )
            ) {}
            withContext(Dispatchers.Main) {
                if (activity.isFinishing || activity.isDestroyed) return@withContext
                if (outcome.success) {
                    if (bindSource) {
                        tab.remoteGitHubPath = remotePath
                        if (!outcome.gitHubSha.isNullOrBlank()) {
                            tab.remoteGitHubSha = outcome.gitHubSha
                        }
                        tab.clearModifiedIfUnchangedSince(savedRevision)
                        activity.saveOpenTabsState()
                        activity.rebuildTabBar()
                        activity.updateInteractiveStatusBar()
                    }
                    activity.statusText.text = activity.getString(R.string.status_saved_github)
                    Toast.makeText(
                        activity,
                        activity.getString(R.string.toast_github_save_success, remotePath),
                        Toast.LENGTH_SHORT
                    ).show()
                    onSuccess?.invoke()
                } else {
                    activity.statusText.text = activity.getString(R.string.status_save_failed_short)
                    activity.showSmartNotification(
                        activity.getString(R.string.toast_save_failed, outcome.message),
                        isLongError = true
                    )
                }
            }
        }
    }

    fun saveCurrentTabToNotion(
        tab: TabSession,
        pageId: String,
        onSuccess: (() -> Unit)? = null
    ) {
        activity.statusText.text = activity.getString(R.string.status_saving_notion)
        val savedRevision = tab.editRevision
        val snapshotLines = tab.lines.toList()
        val rawMd = snapshotLines.joinToString("\n")
        val notionTitle = tab.notionTitle?.trim()?.takeIf { it.isNotEmpty() }
            ?: MarkdownConverter.extractTitle(snapshotLines, tab.title, activity.getString(R.string.doc_untitled_title))
        activity.lifecycleScope.launch(Dispatchers.IO) {
            val outcome = PublishManager.publish(
                activity,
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
                if (activity.isFinishing || activity.isDestroyed) return@withContext
                if (outcome.success) {
                    if (!outcome.notionPageId.isNullOrBlank()) {
                        tab.notionPageId = PublishManager.normalizeNotionPageId(outcome.notionPageId)
                    }
                    tab.notionTitle = notionTitle
                    tab.clearModifiedIfUnchangedSince(savedRevision)
                    activity.saveOpenTabsState()
                    activity.rebuildTabBar()
                    activity.updateInteractiveStatusBar()
                    if (activity.isFileExplorerSidebarInitialized()) {
                        val savedPageId = outcome.notionPageId?.takeIf { it.isNotBlank() } ?: pageId
                        activity.fileExplorerSidebar.notifyNotionPageSaved(savedPageId, notionTitle, parentPageId = null)
                    }
                    activity.statusText.text = activity.getString(R.string.status_saved_notion)
                    Toast.makeText(
                        activity,
                        activity.getString(R.string.toast_notion_save_success, notionTitle),
                        Toast.LENGTH_SHORT
                    ).show()
                    onSuccess?.invoke()
                } else {
                    activity.statusText.text = activity.getString(R.string.status_save_failed_short)
                    activity.showSmartNotification(
                        activity.getString(R.string.toast_save_failed, outcome.message),
                        isLongError = true
                    )
                }
            }
        }
    }
}
