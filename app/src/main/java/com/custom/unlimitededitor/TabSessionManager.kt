package com.custom.unlimitededitor

import android.app.AlertDialog
import android.content.Context
import android.content.DialogInterface
import android.net.Uri
import android.provider.DocumentsContract
import android.provider.OpenableColumns
import android.view.KeyEvent
import android.widget.EditText
import android.widget.FrameLayout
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
import java.nio.charset.Charset
import kotlin.math.min

class TabSessionManager(private val activity: MainActivity) {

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
        val prefs = activity.getSharedPreferences("unlimited_editor_prefs", Context.MODE_PRIVATE)
        val draftDir = File(activity.filesDir, "session_drafts")
        if (!EditorSettings.restoreTabsOnStart) {
            draftDir.deleteRecursively()
            prefs.edit().putString("saved_open_tabs", "[]").putInt("saved_active_tab", 0).commit()
            return
        }

        activity.editorView.saveToActiveTab()
        if (!draftDir.exists()) draftDir.mkdirs()
        draftDir.listFiles()?.forEach { it.delete() }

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
            .putInt("saved_active_tab", activity.currentTabIndex)
            .commit()
    }

    fun restoreSavedTabs(): Boolean {
        if (!EditorSettings.restoreTabsOnStart) return false
        val prefs = activity.getSharedPreferences("unlimited_editor_prefs", Context.MODE_PRIVATE)
        val raw = prefs.getString("saved_open_tabs", "[]") ?: "[]"
        val arr = JSONArray(raw)
        if (arr.length() == 0) return false

        val savedActive = prefs.getInt("saved_active_tab", 0)
        val draftDir = File(activity.filesDir, "session_drafts")

        activity.lifecycleScope.launch(Dispatchers.IO) {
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
                                activity.editorView.loadFromStreamIntoSession(session, stream)
                            }
                            session.encoding = charset
                            session.hasBom = hasBom
                            session.isModified = wasModified
                            loaded = true
                        }
                    }

                    if (!loaded && uri != null) {
                        activity.contentResolver.openInputStream(uri)?.use { stream ->
                            activity.editorView.loadFromStreamIntoSession(session, stream)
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
                activity.tabs.clear()
                if (restored.isNotEmpty()) {
                    activity.tabs.addAll(restored)
                    switchToTab(savedActive.coerceIn(0, activity.tabs.lastIndex))
                } else {
                    val defaultCs = try { Charset.forName(EditorSettings.defaultEncoding) } catch (_: Exception) { Charsets.UTF_8 }
                    activity.tabs.add(TabSession(title = activity.getString(R.string.tab_untitled), encoding = defaultCs))
                    switchToTab(0)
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
                if (!davUrl.isNullOrEmpty()) {
                    val bytes = WebDavClient.downloadBytes(
                        davUrl,
                        EditorSettings.webDavUsername,
                        EditorSettings.webDavPassword
                    )
                    activity.editorView.loadFromStreamIntoSession(tab, ByteArrayInputStream(bytes), forcedCharset = charset)
                } else if (uri != null) {
                    val stream = activity.contentResolver.openInputStream(uri)
                        ?: throw IllegalStateException(activity.getString(R.string.err_cannot_open_file_stream))
                    stream.use {
                        activity.editorView.loadFromStreamIntoSession(tab, it, forcedCharset = charset)
                    }
                }
                activity.runOnUiThread {
                    activity.dismissDialogSafely(loadingDialog)
                    if (activity.isFinishing || activity.isDestroyed) return@runOnUiThread
                    activity.editorView.bindTabSession(tab)
                    activity.encodingText.text = activity.formatEncodingLabel(tab.encoding, tab.hasBom)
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
        val newTab = TabSession(title = activity.getString(R.string.tab_untitled_numbered, activity.tabs.size + 1), encoding = defaultCs)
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
        val input = EditText(activity).apply {
            setText(tab.title)
            setSelection(tab.title.length)
            isSingleLine = true
        }
        val pad = (20 * activity.resources.displayMetrics.density).toInt()
        val wrapper = FrameLayout(activity).apply {
            setPadding(pad, pad / 2, pad, 0)
            addView(input)
        }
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
        val modifiedTabs = activity.tabs.filter { it.isModified }
        if (modifiedTabs.isEmpty() || EditorSettings.restoreTabsOnStart) {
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
                val targetSession = if (replaceExistingIndex in activity.tabs.indices) {
                    activity.tabs[replaceExistingIndex].also {
                        it.title = fileName
                        it.uri = uri
                    }
                } else {
                    TabSession(title = fileName, uri = uri)
                }
                val stream = activity.contentResolver.openInputStream(uri)
                    ?: throw IllegalStateException(activity.getString(R.string.err_cannot_open_file_stream))
                stream.use {
                    activity.editorView.loadFromStreamIntoSession(targetSession, it)
                }
                val elapsed = System.currentTimeMillis() - start
                activity.runOnUiThread {
                    activity.dismissDialogSafely(loadingDialog)
                    if (activity.isFinishing || activity.isDestroyed) return@runOnUiThread
                    saveRecentFile(fileName, uri)
                    if (replaceExistingIndex in activity.tabs.indices) {
                        switchToTab(replaceExistingIndex)
                    } else {
                        activity.tabs.add(targetSession)
                        switchToTab(activity.tabs.size - 1)
                    }
                    saveOpenTabsState()
                    activity.encodingText.text = "${activity.formatEncodingLabel(targetSession.encoding, targetSession.hasBom)} (${elapsed}ms)"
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
        activity.editorView.saveToActiveTab()
        when (MainActivity.resolveTabSaveRoute(tab)) {
            MainActivity.Companion.TabSaveRoute.LOCAL_SAF -> tab.uri?.let { saveCurrentTabToUri(it) }
            MainActivity.Companion.TabSaveRoute.WEBDAV -> tab.webDavUrl?.let { activity.remoteStorageController.uploadCurrentTabToWebDav(it, tab.title) }
            MainActivity.Companion.TabSaveRoute.GITHUB -> tab.remoteGitHubPath?.let { activity.remoteStorageController.saveCurrentTabToGitHub(tab, it) }
            MainActivity.Companion.TabSaveRoute.NOTION -> tab.notionPageId?.let { activity.remoteStorageController.saveCurrentTabToNotion(tab, it) }
            MainActivity.Companion.TabSaveRoute.SAVE_AS_SAF -> activity.launchSaveAsPicker(tab.title)
        }
    }

    fun saveCurrentTabToUri(uri: Uri) {
        val tab = activity.tabs.getOrNull(activity.currentTabIndex) ?: return
        val charset = activity.editorView.detectedEncoding
        val lineEnd = if (EditorSettings.useCrLf) "\r\n" else "\n"
        activity.statusText.text = activity.getString(R.string.status_saving)
        activity.lifecycleScope.launch(Dispatchers.IO) {
            try {
                activity.contentResolver.openOutputStream(uri, "wt")?.use { out ->
                    if (activity.editorView.detectedHasBom) {
                        val bom = CharsetDetector.bomBytes(charset)
                        if (bom.isNotEmpty()) out.write(bom)
                    }
                    BufferedWriter(OutputStreamWriter(out, charset), 65536).use { writer ->
                        val seq = activity.editorView.getAllTextSequence().iterator()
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
                    activity.editorView.refreshLanguageDetection()
                    activity.editorView.invalidate()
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
}
