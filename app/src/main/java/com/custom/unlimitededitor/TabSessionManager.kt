package com.custom.unlimitededitor

import android.app.AlertDialog
import android.content.Context
import android.content.DialogInterface
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.net.Uri
import android.provider.DocumentsContract
import android.provider.OpenableColumns
import android.util.TypedValue
import android.view.Gravity
import android.view.KeyEvent
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.HorizontalScrollView
import android.widget.LinearLayout
import android.widget.TextView
import android.widget.Toast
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
import java.nio.CharBuffer
import java.nio.charset.CharacterCodingException
import java.nio.charset.Charset
import java.nio.charset.CodingErrorAction
import kotlin.math.min

class TabSessionManager(private val activity: MainActivity) {

    internal var isRestoringTabs: Boolean = false
    private val preservedFailedDraftNames = HashSet<String>()
    private val pendingPostRestoreActions = ArrayList<() -> Unit>()

    fun runAfterRestore(action: () -> Unit) {
        if (!isRestoringTabs) {
            action()
        } else {
            pendingPostRestoreActions.add(action)
        }
    }

    private fun drainPendingPostRestoreActions() {
        if (pendingPostRestoreActions.isEmpty()) return
        val queued = ArrayList(pendingPostRestoreActions)
        pendingPostRestoreActions.clear()
        for (action in queued) {
            action()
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

    fun showRenameSafFileDialog(uri: Uri, currentName: String) {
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
                        val renamedUri = DocumentsContract.renameDocument(activity.contentResolver, uri, newName)
                            ?: throw IllegalStateException(activity.getString(R.string.err_unknown))
                        withContext(Dispatchers.Main) {
                            activity.dismissDialogSafely(loadingDialog)
                            if (activity.isFinishing || activity.isDestroyed) return@withContext
                            val oldUriStr = uri.toString()
                            for (tab in activity.tabs) {
                                if (tab.uri?.toString() == oldUriStr) {
                                    tab.uri = renamedUri
                                    tab.title = newName
                                    tab.syntaxLangOverride = null
                                }
                            }
                            if (activity.tabs.getOrNull(activity.currentTabIndex)?.uri?.toString() == renamedUri.toString()) {
                                activity.editorView.refreshLanguageDetection()
                                activity.editorView.invalidate()
                            }
                            activity.rebuildTabBar()
                            activity.updateInteractiveStatusBar()
                            saveOpenTabsState()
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

    fun confirmDeleteSafFile(uri: Uri, name: String) {
        AlertDialog.Builder(activity)
            .setTitle(activity.getString(R.string.dialog_remote_delete_title))
            .setMessage(activity.getString(R.string.dialog_remote_delete_msg, name))
            .setPositiveButton(activity.getString(R.string.explorer_action_delete)) { _, _ ->
                val loadingDialog = activity.showLoadingProgressDialog(activity.getString(R.string.msg_remote_deleting))
                activity.lifecycleScope.launch(Dispatchers.IO) {
                    try {
                        val deleted = DocumentsContract.deleteDocument(activity.contentResolver, uri)
                        if (!deleted) {
                            throw IllegalStateException(activity.getString(R.string.err_unknown))
                        }
                        withContext(Dispatchers.Main) {
                            activity.dismissDialogSafely(loadingDialog)
                            if (activity.isFinishing || activity.isDestroyed) return@withContext
                            val oldUriStr = uri.toString()
                            for (tab in activity.tabs) {
                                if (tab.uri?.toString() == oldUriStr) {
                                    tab.uri = null
                                    tab.isModified = true
                                }
                            }
                            activity.rebuildTabBar()
                            saveOpenTabsState()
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

    fun saveOpenTabsState() {
        if (isRestoringTabs) return
        val prefs = activity.getSharedPreferences("unlimited_editor_prefs", Context.MODE_PRIVATE)
        val draftDir = File(activity.filesDir, "session_drafts")
        if (!EditorSettings.restoreTabsOnStart) {
            draftDir.deleteRecursively()
            preservedFailedDraftNames.clear()
            prefs.edit().putString("saved_open_tabs", "[]").putInt("saved_active_tab", 0).commit()
            return
        }

        activity.editorView.saveToActiveTab()
        if (!draftDir.exists()) draftDir.mkdirs()

        val keepNames = HashSet<String>(preservedFailedDraftNames)
        val arr = JSONArray()
        for ((idx, tab) in activity.tabs.withIndex()) {
            val isSingleEmptyDefault = (activity.tabs.size == 1 &&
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
                put("lineEnding", tab.lineEnding)
                put("hasTrailingNewline", tab.hasTrailingNewline)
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
            if (needsDraftSnapshot && MainActivity.shouldSerializeDraftContent(tab.lines)) {
                val draftName = "draft_$idx.txt"
                if (writeDraftFileAtomically(draftDir, draftName, tab.lines)) {
                    keepNames.add(draftName)
                    obj.put("draftFile", draftName)
                }
            }
            arr.put(obj)
        }

        val saved = prefs.edit()
            .putString("saved_open_tabs", arr.toString())
            .putInt("saved_active_tab", activity.currentTabIndex)
            .commit()
        if (saved) {
            cleanupStaleDrafts(draftDir, keepNames)
        }
    }

    fun restoreSavedTabs(): Boolean {
        if (!EditorSettings.restoreTabsOnStart) return false
        val prefs = activity.getSharedPreferences("unlimited_editor_prefs", Context.MODE_PRIVATE)
        val raw = prefs.getString("saved_open_tabs", "[]") ?: "[]"
        val arr = JSONArray(raw)
        if (arr.length() == 0) return false

        val savedActive = prefs.getInt("saved_active_tab", 0)
        val draftDir = File(activity.filesDir, "session_drafts")
        isRestoringTabs = true

        activity.lifecycleScope.launch(Dispatchers.IO) {
            val restored = ArrayList<TabSession>()
            val failedDrafts = HashSet<String>()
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
                                LargeTextEditorView.loadFromStreamIntoSession(session, stream)
                            }
                            session.encoding = charset
                            session.hasBom = hasBom
                            session.isModified = wasModified
                            loaded = true
                        }
                    }

                    if (!loaded && uri != null) {
                        activity.contentResolver.openInputStream(uri)?.use { stream ->
                            LargeTextEditorView.loadFromStreamIntoSession(session, stream)
                        }
                        loaded = true
                    }

                    if (loaded) {
                        session.lineEnding = obj.optString("lineEnding", session.lineEnding)
                        session.hasTrailingNewline = obj.optBoolean("hasTrailingNewline", session.hasTrailingNewline)
                        session.cursorLine = obj.optInt("cursorLine", 0)
                        session.cursorCol = obj.optInt("cursorCol", 0)
                        session.scrollYOffset = obj.optDouble("scrollY", 0.0).toFloat()
                        restored.add(session)
                    } else if (draftName.isNotEmpty()) {
                        failedDrafts.add(draftName)
                    }
                } catch (_: Exception) {
                    if (draftName.isNotEmpty()) failedDrafts.add(draftName)
                }
            }

            withContext(Dispatchers.Main) {
                try {
                    preservedFailedDraftNames.addAll(failedDrafts)
                    val openedDuringRestore = ArrayList(activity.tabs)
                    val merged = mergeRestoredAndIncomingTabs(restored, openedDuringRestore)
                    activity.tabs.clear()
                    if (merged.isNotEmpty()) {
                        activity.tabs.addAll(merged)
                        switchToTab(savedActive.coerceIn(0, activity.tabs.lastIndex))
                    } else {
                        val defaultCs = try { Charset.forName(EditorSettings.defaultEncoding) } catch (_: Exception) { Charsets.UTF_8 }
                        activity.tabs.add(TabSession(title = activity.getString(R.string.tab_untitled), encoding = defaultCs))
                        switchToTab(0)
                    }
                } finally {
                    isRestoringTabs = false
                    drainPendingPostRestoreActions()
                }
            }
        }
        return true
    }

    fun reloadCurrentTabWithCharset(charset: Charset) {
        if (activity.currentTabIndex !in activity.tabs.indices) return
        val tab = activity.tabs[activity.currentTabIndex]
        val uri = tab.uri
        val davUrl = tab.webDavUrl

        if (uri == null && davUrl.isNullOrEmpty()) {
            activity.editorView.detectedEncoding = charset
            tab.encoding = charset
            activity.encodingText.text = activity.formatEncodingLabel(charset, activity.editorView.detectedHasBom)
            Toast.makeText(activity, activity.getString(R.string.toast_new_doc_encoding_changed, charset.name()), Toast.LENGTH_SHORT).show()
            return
        }

        activity.statusText.text = activity.getString(R.string.status_reopening_encoding, charset.name())
        val loadingDialog = activity.showLoadingProgressDialog(activity.getString(R.string.dialog_loading_file, tab.title))
        activity.fileIoExecutor.execute {
            try {
                val tempSession = TabSession(title = tab.title, uri = uri, webDavUrl = davUrl)
                if (!davUrl.isNullOrEmpty()) {
                    val bytes = WebDavClient.downloadBytes(
                        davUrl,
                        EditorSettings.webDavUsername,
                        EditorSettings.webDavPassword
                    )
                    LargeTextEditorView.loadFromStreamIntoSession(tempSession, ByteArrayInputStream(bytes), forcedCharset = charset)
                } else if (uri != null) {
                    val stream = activity.contentResolver.openInputStream(uri)
                        ?: throw IllegalStateException(activity.getString(R.string.err_cannot_open_file_stream))
                    stream.use {
                        LargeTextEditorView.loadFromStreamIntoSession(tempSession, it, forcedCharset = charset)
                    }
                }
                activity.runOnUiThread {
                    activity.dismissDialogSafely(loadingDialog)
                    if (activity.isFinishing || activity.isDestroyed) return@runOnUiThread
                    applyLoadedSessionAtomically(tab, tempSession)
                    if (activity.tabs.getOrNull(activity.currentTabIndex) === tab) {
                        activity.editorView.bindTabSession(tab)
                        activity.encodingText.text = activity.formatEncodingLabel(tab.encoding, tab.hasBom)
                    }
                    activity.rebuildTabBar()
                    activity.applyEmptyStateTheme(activity.editorView.currentTheme)
                    activity.fileExplorerSidebar.applyTheme(activity.editorView.currentTheme)
                    activity.updateInteractiveStatusBar()
                    saveOpenTabsState()
                    Toast.makeText(activity, activity.getString(R.string.toast_reopened_encoding, tab.encoding.name()), Toast.LENGTH_SHORT).show()
                }
            } catch (e: Exception) {
                activity.runOnUiThread {
                    activity.dismissDialogSafely(loadingDialog)
                    if (activity.isFinishing || activity.isDestroyed) return@runOnUiThread
                    activity.showSmartNotification(
                        activity.getString(R.string.toast_reopen_failed, e.message ?: ""),
                        isLongError = true
                    )
                }
            }
        }
    }

    fun buildWelcomeGuideLines(): ArrayList<String> {
        return arrayListOf(
            activity.getString(R.string.welcome_line_1, BuildConfig.VERSION_NAME),
            "",
            activity.getString(R.string.welcome_line_2),
            activity.getString(R.string.welcome_line_3),
            activity.getString(R.string.welcome_line_4),
            activity.getString(R.string.welcome_line_5),
            activity.getString(R.string.welcome_line_6),
            activity.getString(R.string.welcome_line_7),
            activity.getString(R.string.welcome_line_8),
            "",
            activity.getString(R.string.welcome_faq_header),
            activity.getString(R.string.welcome_faq_1),
            activity.getString(R.string.welcome_faq_2),
            activity.getString(R.string.welcome_faq_3),
            activity.getString(R.string.welcome_faq_4),
            activity.getString(R.string.welcome_faq_5),
            activity.getString(R.string.welcome_faq_6)
        )
    }

    fun openUserGuideTab() {
        val guideTitle = activity.getString(R.string.tab_welcome_title)
        val existingIdx = activity.tabs.indexOfFirst { it.title == guideTitle && it.uri == null }
        if (existingIdx >= 0) {
            switchToTab(existingIdx)
            return
        }
        val defaultCs = try { Charset.forName(EditorSettings.defaultEncoding) } catch (_: Exception) { Charsets.UTF_8 }
        activity.tabs.add(
            TabSession(
                title = activity.getString(R.string.tab_welcome_title),
                encoding = defaultCs,
                lines = buildWelcomeGuideLines()
            )
        )
        switchToTab(activity.tabs.size - 1)
    }

    fun createNewBlankTab() {
        val defaultCs = try { Charset.forName(EditorSettings.defaultEncoding) } catch (_: Exception) { Charsets.UTF_8 }
        val defaultEnding = if (EditorSettings.useCrLf) "CRLF" else "LF"
        val newTab = TabSession(
            title = activity.getString(R.string.tab_untitled_numbered, activity.tabs.size + 1),
            encoding = defaultCs,
            lineEnding = defaultEnding
        )
        activity.tabs.add(newTab)
        switchToTab(activity.tabs.size - 1)
    }

    fun switchToTab(index: Int) {
        if (index < 0 || index >= activity.tabs.size) return
        if (activity.currentTabIndex in activity.tabs.indices) {
            activity.editorView.saveToActiveTab()
        }
        activity.currentTabIndex = index
        val target = activity.tabs[index]
        activity.editorView.bindTabSession(target)
        activity.encodingText.text = activity.formatEncodingLabel(target.encoding, target.hasBom)
        activity.updateEmptyState()
        activity.rebuildTabBar()
        activity.applyEmptyStateTheme(activity.editorView.currentTheme)
        activity.fileExplorerSidebar.applyTheme(activity.editorView.currentTheme)
        activity.updateInteractiveStatusBar()
    }

    fun requestCloseTab(index: Int) {
        if (index !in activity.tabs.indices) return
        val tab = activity.tabs[index]
        if (tab.isModified) {
            AlertDialog.Builder(activity)
                .setTitle(activity.getString(R.string.dialog_unsaved_title))
                .setMessage(activity.getString(R.string.dialog_unsaved_close_msg, tab.title))
                .setPositiveButton(activity.getString(R.string.btn_save_and_close)) { _, _ ->
                    switchToTab(index)
                    saveCurrentTab()
                }
                .setNeutralButton(activity.getString(R.string.btn_dont_save)) { _, _ -> forceCloseTab(index) }
                .setNegativeButton(activity.getString(R.string.btn_cancel), null)
                .showManaged()
        } else {
            forceCloseTab(index)
        }
    }

    fun forceCloseTab(index: Int) {
        activity.tabs.removeAt(index)
        if (activity.tabs.isEmpty()) {
            activity.currentTabIndex = -1
            activity.rebuildTabBar()
            activity.applyEmptyStateTheme(activity.editorView.currentTheme)
            activity.fileExplorerSidebar.applyTheme(activity.editorView.currentTheme)
            activity.updateEmptyState()
            activity.updateInteractiveStatusBar()
            saveOpenTabsState()
            return
        }
        val nextIdx = min(index, activity.tabs.size - 1)
        activity.currentTabIndex = -1
        switchToTab(nextIdx)
        saveOpenTabsState()
    }

    fun showRenameTabDialog(index: Int) {
        val tab = activity.tabs.getOrNull(index) ?: return
        val theme = activity.editorView.currentTheme
        val input = EditText(activity).apply {
            setText(tab.title)
            val dotIdx = tab.title.lastIndexOf('.')
            if (dotIdx > 0) setSelection(0, dotIdx) else setSelection(tab.title.length)
            isSingleLine = true
        }
        val pad = activity.dpToPx(16)
        val wrapper = LinearLayout(activity).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(pad, activity.dpToPx(12), pad, 0)
            addView(input, LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            ))
        }

        val extLabel = TextView(activity).apply {
            text = activity.getString(R.string.dialog_rename_ext_label)
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 12f)
            setTextColor(theme.mutedText)
            setPadding(0, activity.dpToPx(12), 0, activity.dpToPx(8))
        }
        wrapper.addView(extLabel)

        val chipRow = LinearLayout(activity).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        val chipViews = ArrayList<Pair<String, TextView>>()
        fun refreshChipStyles(currentName: String) {
            val lower = currentName.trim().lowercase(java.util.Locale.ROOT)
            val strokeColor = if (theme == EditorTheme.EINK) theme.chromeBorder
                else EditorTheme.applyMutedAlpha(theme.chromeBorder, 160)
            for ((ext, chip) in chipViews) {
                val active = lower.endsWith(ext)
                chip.setTextColor(if (active) theme.textOnAccent else theme.text)
                chip.typeface = if (active) Typeface.DEFAULT_BOLD else Typeface.DEFAULT
                chip.background = GradientDrawable().apply {
                    cornerRadius = activity.dpToPx(8).toFloat()
                    setColor(if (active) theme.accent else theme.surfaceBg)
                    setStroke(activity.dpToPx(1), if (active) theme.accent else strokeColor)
                }
            }
        }
        for (ext in MainActivity.TAB_RENAME_QUICK_EXTENSIONS) {
            val chip = TextView(activity).apply {
                text = ext
                setTextSize(TypedValue.COMPLEX_UNIT_SP, 12.5f)
                gravity = Gravity.CENTER
                minimumHeight = activity.dpToPx(36)
                setPadding(activity.dpToPx(12), activity.dpToPx(8), activity.dpToPx(12), activity.dpToPx(8))
                isClickable = true
                isFocusable = true
                layoutParams = LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.WRAP_CONTENT,
                    LinearLayout.LayoutParams.WRAP_CONTENT
                ).apply { marginEnd = activity.dpToPx(8) }
                setOnClickListener {
                    val updated = MainActivity.applyExtensionToFileName(input.text.toString(), ext)
                    input.setText(updated)
                    input.setSelection(updated.length)
                    refreshChipStyles(updated)
                }
            }
            chipViews.add(ext to chip)
            chipRow.addView(chip)
        }
        refreshChipStyles(tab.title)

        val chipScroll = HorizontalScrollView(activity).apply {
            isHorizontalScrollBarEnabled = false
            addView(chipRow)
        }
        wrapper.addView(chipScroll, LinearLayout.LayoutParams(
            LinearLayout.LayoutParams.MATCH_PARENT,
            LinearLayout.LayoutParams.WRAP_CONTENT
        ))

        AlertDialog.Builder(activity)
            .setTitle(activity.getString(R.string.dialog_rename_tab))
            .setView(wrapper)
            .setPositiveButton(activity.getString(R.string.btn_apply)) { _, _ ->
                renameTab(index, input.text.toString())
            }
            .setNegativeButton(activity.getString(R.string.btn_cancel), null)
            .showManaged()
    }

    fun renameTab(index: Int, newTitle: String) {
        val tab = activity.tabs.getOrNull(index) ?: return
        if (!MainActivity.applyTabRename(tab, newTitle)) return
        if (index == activity.currentTabIndex) {
            activity.editorView.refreshLanguageDetection()
            activity.editorView.invalidate()
        }
        activity.rebuildTabBar()
        activity.updateInteractiveStatusBar()
        saveOpenTabsState()
    }

    fun requestExitApp() {
        saveOpenTabsState()
        val modifiedTabs = findTabsRequiringExitPrompt(activity.tabs, EditorSettings.restoreTabsOnStart)
        if (modifiedTabs.isEmpty()) {
            activity.finishAffinity()
            return
        }
        AlertDialog.Builder(activity)
            .setTitle(activity.getString(R.string.dialog_exit_title))
            .setMessage(activity.getString(R.string.dialog_exit_unsaved_msg, modifiedTabs.size))
            .setPositiveButton(activity.getString(R.string.btn_exit_without_saving)) { _, _ -> activity.finishAffinity() }
            .setNegativeButton(activity.getString(R.string.btn_cancel), null)
            .showManaged()
    }

    fun saveRecentFile(name: String, uri: Uri) {
        val prefs = activity.getSharedPreferences("unlimited_editor_prefs", Context.MODE_PRIVATE)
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

    fun getRecentFiles(): List<RecentFileItem> {
        val prefs = activity.getSharedPreferences("unlimited_editor_prefs", Context.MODE_PRIVATE)
        val raw = prefs.getString("recent_files", "[]") ?: "[]"
        val arr = JSONArray(raw)
        val result = ArrayList<RecentFileItem>()
        for (i in 0 until arr.length()) {
            val obj = arr.getJSONObject(i)
            result.add(RecentFileItem(obj.getString("name"), obj.getString("uri")))
        }
        return result
    }

    fun resolveFileName(uri: Uri): String {
        if (uri.scheme == "content") {
            try {
                activity.contentResolver.query(uri, null, null, null, null)?.use { cursor ->
                    val nameIdx = cursor.getColumnIndex(OpenableColumns.DISPLAY_NAME)
                    if (nameIdx >= 0 && cursor.moveToFirst()) {
                        cursor.getString(nameIdx)?.takeIf { it.isNotBlank() }?.let { return it }
                    }
                }
            } catch (_: Exception) { }
        }
        return uri.lastPathSegment?.substringAfterLast('/')?.takeIf { it.isNotBlank() } ?: "document.txt"
    }

    fun openUriInNewTab(uri: Uri, fallbackName: String? = null) {
        val fileName = fallbackName ?: resolveFileName(uri)
        val dup = MainActivity.checkDuplicateLocalUri(activity.tabs, uri.toString())
        when (dup.action) {
            MainActivity.DuplicateOpenAction.SWITCH_EXISTING -> {
                switchToTab(dup.existingIndex)
                activity.editorView.requestFocus()
                Toast.makeText(activity, activity.getString(R.string.toast_switched_existing_tab), Toast.LENGTH_SHORT).show()
                return
            }
            MainActivity.DuplicateOpenAction.PROMPT_MODIFIED -> {
                AlertDialog.Builder(activity)
                    .setTitle(activity.getString(R.string.dialog_duplicate_modified_title))
                    .setMessage(activity.getString(R.string.dialog_duplicate_modified_msg, fileName))
                    .setPositiveButton(activity.getString(R.string.btn_switch_existing_tab)) { _, _ ->
                        switchToTab(dup.existingIndex)
                        activity.editorView.requestFocus()
                    }
                    .setNegativeButton(activity.getString(R.string.btn_reload_original)) { _, _ ->
                        loadUriWithProgress(uri, fileName, replaceExistingIndex = dup.existingIndex)
                    }
                    .showManaged()
                return
            }
            MainActivity.DuplicateOpenAction.OPEN_NEW -> {
                loadUriWithProgress(uri, fileName, replaceExistingIndex = -1)
            }
        }
    }

    private fun loadUriWithProgress(uri: Uri, fileName: String, replaceExistingIndex: Int) {
        activity.statusText.text = activity.getString(R.string.status_loading_file)
        val loadingDialog = activity.showLoadingProgressDialog(activity.getString(R.string.dialog_loading_file, fileName))
        activity.fileIoExecutor.execute {
            try {
                val start = System.currentTimeMillis()
                val tempSession = TabSession(title = fileName, uri = uri)
                val stream = activity.contentResolver.openInputStream(uri)
                    ?: throw IllegalStateException(activity.getString(R.string.err_cannot_open_file_stream))
                stream.use {
                    LargeTextEditorView.loadFromStreamIntoSession(tempSession, it)
                }
                val elapsed = System.currentTimeMillis() - start
                activity.runOnUiThread {
                    activity.dismissDialogSafely(loadingDialog)
                    if (activity.isFinishing || activity.isDestroyed) return@runOnUiThread
                    saveRecentFile(fileName, uri)
                    if (replaceExistingIndex in activity.tabs.indices) {
                        val existing = activity.tabs[replaceExistingIndex]
                        existing.title = fileName
                        existing.uri = uri
                        applyLoadedSessionAtomically(existing, tempSession)
                        switchToTab(replaceExistingIndex)
                    } else {
                        activity.tabs.add(tempSession)
                        switchToTab(activity.tabs.size - 1)
                    }
                    saveOpenTabsState()
                    activity.encodingText.text = "${activity.formatEncodingLabel(tempSession.encoding, tempSession.hasBom)} (${elapsed}ms)"
                    activity.editorView.requestFocus()
                }
            } catch (_: SecurityException) {
                activity.runOnUiThread {
                    activity.dismissDialogSafely(loadingDialog)
                    if (activity.isFinishing || activity.isDestroyed) return@runOnUiThread
                    activity.showSmartNotification(activity.getString(R.string.err_file_permission), isLongError = true)
                }
            } catch (_: OutOfMemoryError) {
                activity.runOnUiThread {
                    activity.dismissDialogSafely(loadingDialog)
                    if (activity.isFinishing || activity.isDestroyed) return@runOnUiThread
                    activity.showSmartNotification(activity.getString(R.string.err_file_too_large_or_binary), isLongError = true)
                }
            } catch (e: Exception) {
                activity.runOnUiThread {
                    activity.dismissDialogSafely(loadingDialog)
                    if (activity.isFinishing || activity.isDestroyed) return@runOnUiThread
                    activity.showSmartNotification(activity.getString(R.string.err_file_open_failed, e.message ?: ""), isLongError = true)
                }
            }
        }
    }

    fun reloadCurrentTabFromDisk() {
        val tabIndex = activity.currentTabIndex
        val tab = activity.tabs.getOrNull(tabIndex) ?: return
        val route = MainActivity.resolveTabReloadRoute(tab)
        if (route == MainActivity.Companion.TabReloadRoute.NONE) {
            activity.showSmartNotification(activity.getString(R.string.toast_reload_no_source))
            return
        }
        val executeReload = {
            when (route) {
                MainActivity.Companion.TabReloadRoute.WEBDAV -> {
                    tab.webDavUrl?.takeIf { it.isNotBlank() }?.let { davUrl ->
                        activity.remoteStorageController.loadWebDavFileWithProgress(davUrl, tab.title, replaceExistingIndex = tabIndex)
                    }
                }
                MainActivity.Companion.TabReloadRoute.LOCAL_SAF -> {
                    tab.uri?.let { uri ->
                        loadUriWithProgress(uri, tab.title, replaceExistingIndex = tabIndex)
                    }
                }
                MainActivity.Companion.TabReloadRoute.GITHUB -> {
                    tab.remoteGitHubPath?.takeIf { it.isNotBlank() }?.let { remotePath ->
                        activity.remoteStorageController.reloadGitHubTabWithProgress(tabIndex, remotePath, tab.title)
                    }
                }
                MainActivity.Companion.TabReloadRoute.NOTION -> {
                    tab.notionPageId?.takeIf { it.isNotBlank() }?.let { pageId ->
                        activity.remoteStorageController.reloadNotionTabWithProgress(tabIndex, pageId, tab.notionTitle, tab.title)
                    }
                }
                MainActivity.Companion.TabReloadRoute.NONE -> Unit
            }
        }
        if (tab.isModified) {
            AlertDialog.Builder(activity)
                .setTitle(activity.getString(R.string.dialog_reload_confirm_title))
                .setMessage(activity.getString(R.string.dialog_reload_confirm_msg, tab.title))
                .setPositiveButton(activity.getString(R.string.btn_reload_original)) { _, _ -> executeReload() }
                .setNegativeButton(activity.getString(R.string.btn_cancel), null)
                .showManaged()
        } else {
            executeReload()
        }
    }

    fun saveCurrentTab() {
        val tab = activity.tabs.getOrNull(activity.currentTabIndex) ?: return
        activity.editorView.finalizeComposingAndSyncMarkdownTemplate()
        activity.editorView.saveToActiveTab()
        when (MainActivity.resolveTabSaveRoute(tab)) {
            MainActivity.Companion.TabSaveRoute.LOCAL_SAF -> tab.uri?.let { saveCurrentTabToUri(it) }
            MainActivity.Companion.TabSaveRoute.WEBDAV -> tab.webDavUrl?.let { activity.remoteStorageController.uploadCurrentTabToWebDav(it, tab.title) }
            MainActivity.Companion.TabSaveRoute.GITHUB -> tab.remoteGitHubPath?.let { activity.remoteStorageController.saveCurrentTabToGitHub(tab, it) }
            MainActivity.Companion.TabSaveRoute.NOTION -> tab.notionPageId?.let { activity.remoteStorageController.saveCurrentTabToNotion(tab, it) }
            MainActivity.Companion.TabSaveRoute.SAVE_AS_SAF -> activity.launchSaveAsPicker(tab.title)
        }
    }

    fun saveCurrentTabToUri(uri: Uri, allowLossyEncoding: Boolean = false) {
        val tab = activity.tabs.getOrNull(activity.currentTabIndex) ?: return
        val snapshotLines = tab.lines.toList()
        val charset = tab.encoding
        val hasBom = tab.hasBom
        val lineEnd = if (tab.lineEnding == "CRLF") "\r\n" else "\n"
        val trailingNl = tab.hasTrailingNewline
        val savedRevision = tab.editRevision

        if (!allowLossyEncoding && hasUnmappableCharacters(snapshotLines, charset, lineEnd, trailingNl)) {
            AlertDialog.Builder(activity)
                .setTitle(activity.getString(R.string.dialog_unmappable_encoding_title))
                .setMessage(activity.getString(R.string.dialog_unmappable_encoding_msg, charset.name()))
                .setPositiveButton(activity.getString(R.string.btn_save_as_utf8)) { _, _ ->
                    tab.encoding = Charsets.UTF_8
                    if (activity.tabs.getOrNull(activity.currentTabIndex) === tab) {
                        activity.editorView.detectedEncoding = Charsets.UTF_8
                    }
                    saveCurrentTabToUri(uri, allowLossyEncoding = true)
                }
                .setNeutralButton(activity.getString(R.string.btn_save_anyway)) { _, _ ->
                    saveCurrentTabToUri(uri, allowLossyEncoding = true)
                }
                .setNegativeButton(activity.getString(R.string.btn_cancel), null)
                .showManaged()
            return
        }

        activity.statusText.text = activity.getString(R.string.status_saving)
        activity.lifecycleScope.launch(Dispatchers.IO) {
            try {
                val bytes = encodeTabSnapshotBytes(snapshotLines, charset, hasBom, lineEnd, trailingNl)
                writeSnapshotToStream(bytes) {
                    activity.contentResolver.openOutputStream(uri, "wt")
                }
                val savedName = resolveFileName(uri)
                withContext(Dispatchers.Main) {
                    tab.uri = uri
                    tab.webDavUrl = null
                    tab.title = savedName
                    tab.syntaxLangOverride = null
                    tab.clearModifiedIfUnchangedSince(savedRevision)
                    if (activity.tabs.getOrNull(activity.currentTabIndex) === tab) {
                        activity.editorView.refreshLanguageDetection()
                        activity.editorView.invalidate()
                    }
                    saveRecentFile(savedName, uri)
                    saveOpenTabsState()
                    activity.rebuildTabBar()
                    activity.applyEmptyStateTheme(activity.editorView.currentTheme)
                    activity.fileExplorerSidebar.applyTheme(activity.editorView.currentTheme)
                    activity.updateInteractiveStatusBar()
                    activity.statusText.text = activity.getString(R.string.status_saved_with_encoding, charset.name())
                    Toast.makeText(activity, activity.getString(R.string.toast_file_saved, savedName), Toast.LENGTH_SHORT).show()
                }
            } catch (e: Exception) {
                withContext(Dispatchers.Main) {
                    activity.showSmartNotification(activity.getString(R.string.toast_save_failed_try_save_as), isLongError = true)
                }
            }
        }
    }

    companion object {
        fun encodeTabSnapshotBytes(
            lines: List<String>,
            charset: Charset,
            hasBom: Boolean,
            lineEnd: String,
            hasTrailingNewline: Boolean = false,
            strict: Boolean = false
        ): ByteArray {
            val bom = if (hasBom) CharsetDetector.bomBytes(charset) else ByteArray(0)
            val body = buildString {
                for (i in lines.indices) {
                    append(lines[i])
                    if (i + 1 < lines.size) append(lineEnd)
                }
                if (hasTrailingNewline) append(lineEnd)
            }
            val bodyBytes = if (strict) {
                val encoder = charset.newEncoder()
                    .onMalformedInput(CodingErrorAction.REPORT)
                    .onUnmappableCharacter(CodingErrorAction.REPORT)
                val encodedBuf = encoder.encode(CharBuffer.wrap(body))
                val arr = ByteArray(encodedBuf.remaining())
                encodedBuf.get(arr)
                arr
            } else {
                body.toByteArray(charset)
            }
            return if (bom.isNotEmpty()) bom + bodyBytes else bodyBytes
        }

        fun hasUnmappableCharacters(
            lines: List<String>,
            charset: Charset,
            lineEnd: String,
            hasTrailingNewline: Boolean = false
        ): Boolean {
            return try {
                encodeTabSnapshotBytes(lines, charset, false, lineEnd, hasTrailingNewline, strict = true)
                false
            } catch (_: CharacterCodingException) {
                true
            }
        }

        fun writeSnapshotToStream(
            bytes: ByteArray,
            openStream: () -> java.io.OutputStream?
        ) {
            val stream = openStream() ?: throw java.io.IOException("Output stream is null")
            stream.use { out ->
                out.write(bytes)
                out.flush()
            }
        }

        fun writeDraftFileAtomically(
            draftDir: File,
            targetName: String,
            lines: List<String>
        ): Boolean {
            val target = File(draftDir, targetName)
            val tmp = File(draftDir, "$targetName.tmp")
            return try {
                if (!draftDir.exists()) draftDir.mkdirs()
                tmp.bufferedWriter(Charsets.UTF_8).use { w ->
                    for (i in lines.indices) {
                        w.write(lines[i])
                        if (i + 1 < lines.size) w.newLine()
                    }
                    w.flush()
                }
                if (tmp.renameTo(target)) {
                    true
                } else {
                    val backup = File(draftDir, "$targetName.bak")
                    if (backup.exists()) backup.delete()
                    val hadTarget = target.exists()
                    if (hadTarget && !target.renameTo(backup)) {
                        tmp.delete()
                        return false
                    }
                    if (tmp.renameTo(target)) {
                        if (backup.exists()) backup.delete()
                        true
                    } else {
                        if (hadTarget && backup.exists()) backup.renameTo(target)
                        tmp.delete()
                        false
                    }
                }
            } catch (_: Exception) {
                try { if (tmp.exists()) tmp.delete() } catch (_: Exception) { }
                false
            }
        }

        fun cleanupStaleDrafts(draftDir: File, keepNames: Set<String>) {
            draftDir.listFiles()?.forEach { file ->
                if (file.name !in keepNames) {
                    try { file.delete() } catch (_: Exception) { }
                }
            }
        }

        fun findTabsRequiringExitPrompt(
            tabs: List<TabSession>,
            restoreTabsOnStart: Boolean
        ): List<TabSession> {
            return if (!restoreTabsOnStart) {
                tabs.filter { it.isModified }
            } else {
                tabs.filter { it.isModified && !MainActivity.shouldSerializeDraftContent(it.lines) }
            }
        }

        fun mergeRestoredAndIncomingTabs(
            restored: List<TabSession>,
            openedDuringRestore: List<TabSession>
        ): List<TabSession> {
            if (openedDuringRestore.isEmpty()) return restored
            if (restored.isEmpty()) return openedDuringRestore
            val merged = ArrayList<TabSession>(restored.size + openedDuringRestore.size)
            merged.addAll(restored)
            val seenUris = restored.mapNotNull { it.uri?.toString() }.toSet()
            for (tab in openedDuringRestore) {
                val uriStr = tab.uri?.toString()
                if (uriStr == null || uriStr !in seenUris) {
                    merged.add(tab)
                }
            }
            return merged
        }

        fun applyLoadedSessionAtomically(target: TabSession, loaded: TabSession) {
            target.encoding = loaded.encoding
            target.hasBom = loaded.hasBom
            target.lineEnding = loaded.lineEnding
            target.hasTrailingNewline = loaded.hasTrailingNewline
            target.webDavEtag = loaded.webDavEtag
            target.remoteGitHubSha = loaded.remoteGitHubSha
            target.lines.clear()
            target.lines.addAll(loaded.lines)
            if (target.lines.isEmpty()) target.lines.add("")
            target.bookmarks.clear()
            target.bookmarks.addAll(loaded.bookmarks)
            target.undoStack.clear()
            target.redoStack.clear()
            target.cursorLine = loaded.cursorLine.coerceIn(0, target.lines.lastIndex)
            target.cursorCol = loaded.cursorCol.coerceIn(0, target.lines[target.cursorLine].length)
            target.scrollYOffset = loaded.scrollYOffset
            target.isModified = false
            target.editRevision = 0L
        }
    }
}
