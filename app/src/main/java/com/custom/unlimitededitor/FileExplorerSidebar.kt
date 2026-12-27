package com.custom.unlimitededitor

import android.content.Context
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.ColorDrawable
import android.graphics.drawable.GradientDrawable
import android.net.Uri
import android.provider.DocumentsContract
import android.text.TextUtils
import android.util.TypedValue
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.BaseAdapter
import android.widget.LinearLayout
import android.widget.ListView
import android.widget.TextView
import androidx.appcompat.widget.PopupMenu
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

data class ExplorerNode(
    val name: String,
    val isDirectory: Boolean,
    val safUri: Uri? = null,
    val webDavUrl: String? = null,
    val githubItem: GitHubContentItem? = null,
    val notionPage: NotionPageSummary? = null,
    val isParentLink: Boolean = false
)

class FileExplorerSidebar(
    private val context: Context,
    private val scope: CoroutineScope,
    private val onPickSafFolder: () -> Unit,
    private val onOpenSafFile: (Uri, String) -> Unit,
    private val onOpenWebDavConfig: () -> Unit,
    private val onOpenWebDavFile: (String, String) -> Unit,
    private val onOpenPublishAccounts: (Mode) -> Unit,
    private val onOpenGitHubFile: (GitHubContentItem) -> Unit,
    private val onOpenNotionPage: (NotionPageSummary) -> Unit,
    private val onRenameSafFile: (Uri, String) -> Unit,
    private val onDeleteSafFile: (Uri, String) -> Unit,
    private val onRenameWebDavFile: (String, String) -> Unit,
    private val onDeleteWebDavFile: (String, String) -> Unit,
    private val onRenameGitHubFile: (GitHubContentItem) -> Unit,
    private val onDeleteGitHubFile: (GitHubContentItem) -> Unit,
    private val onRenameNotionPage: (NotionPageSummary) -> Unit,
    private val onDeleteNotionPage: (NotionPageSummary) -> Unit,
    private val onSaveCurrentTabToSelectedStorage: (Mode) -> Unit,
    private val onCloseSidebar: () -> Unit
) : LinearLayout(context) {

    enum class Mode { SAF, WEBDAV, GITHUB, NOTION }

    companion object {
        const val DEFAULT_SIDEBAR_WIDTH_DP = 260
        const val NOTION_SEARCH_REFRESH_DELAY_MS = 800L
        const val NOTION_PENDING_MUTATION_TTL_MS = 15_000L

        data class PendingNotionMutation(
            val page: NotionPageSummary? = null,
            val timestampMs: Long
        )

        val ALL_MODES: List<Mode> = listOf(Mode.SAF, Mode.WEBDAV, Mode.GITHUB, Mode.NOTION)

        fun applyOptimisticNotionUpsert(
            currentPages: List<NotionPageSummary>,
            pageId: String,
            title: String,
            parentPageId: String? = null,
            lastEditedTime: String = ""
        ): List<NotionPageSummary> {
            val normId = PublishManager.normalizeNotionPageId(pageId)
            if (normId.isEmpty()) return PublishManager.sortNotionPagesAsTree(currentPages)
            val normParent = parentPageId?.let { PublishManager.normalizeNotionPageId(it) }?.ifEmpty { null }
            val cleanTitle = title.trim().ifEmpty { "Untitled" }
            val updated = ArrayList<NotionPageSummary>(currentPages.size + 1)
            var found = false
            for (page in currentPages) {
                val existingId = PublishManager.normalizeNotionPageId(page.id)
                if (existingId == normId) {
                    updated.add(
                        page.copy(
                            id = normId,
                            title = cleanTitle,
                            parentPageId = normParent ?: page.parentPageId,
                            lastEditedTime = lastEditedTime.ifEmpty { page.lastEditedTime }
                        )
                    )
                    found = true
                } else {
                    updated.add(page)
                }
            }
            if (!found) {
                updated.add(
                    0,
                    NotionPageSummary(
                        id = normId,
                        title = cleanTitle,
                        lastEditedTime = lastEditedTime,
                        parentPageId = normParent
                    )
                )
            }
            return PublishManager.sortNotionPagesAsTree(updated)
        }

        fun applyOptimisticNotionDelete(
            currentPages: List<NotionPageSummary>,
            pageId: String
        ): List<NotionPageSummary> {
            val normId = PublishManager.normalizeNotionPageId(pageId)
            if (normId.isEmpty()) return PublishManager.sortNotionPagesAsTree(currentPages)
            val filtered = currentPages.filter { PublishManager.normalizeNotionPageId(it.id) != normId }
            return PublishManager.sortNotionPagesAsTree(filtered)
        }

        fun reconcileNotionPagesWithPending(
            serverPages: List<NotionPageSummary>,
            pendingMutations: MutableMap<String, PendingNotionMutation>,
            nowMs: Long = System.currentTimeMillis(),
            ttlMs: Long = NOTION_PENDING_MUTATION_TTL_MS
        ): List<NotionPageSummary> {
            val byId = LinkedHashMap<String, NotionPageSummary>(serverPages.size + pendingMutations.size)
            for (page in serverPages) {
                val normId = PublishManager.normalizeNotionPageId(page.id)
                if (normId.isEmpty() || byId.containsKey(normId)) continue
                val normParent = page.parentPageId?.let { PublishManager.normalizeNotionPageId(it) }?.ifEmpty { null }
                byId[normId] = page.copy(id = normId, parentPageId = normParent)
            }

            val toPrepend = ArrayList<NotionPageSummary>()
            val it = pendingMutations.entries.iterator()
            while (it.hasNext()) {
                val (normId, mutation) = it.next()
                if (nowMs - mutation.timestampMs > ttlMs) {
                    it.remove()
                    continue
                }
                val pendingPage = mutation.page
                if (pendingPage == null) {
                    if (!byId.containsKey(normId)) {
                        it.remove()
                    } else {
                        byId.remove(normId)
                    }
                } else {
                    val serverPage = byId[normId]
                    if (serverPage != null) {
                        if (serverPage.title == pendingPage.title) {
                            it.remove()
                        } else {
                            byId[normId] = serverPage.copy(
                                title = pendingPage.title,
                                parentPageId = pendingPage.parentPageId ?: serverPage.parentPageId
                            )
                        }
                    } else {
                        toPrepend.add(pendingPage)
                    }
                }
            }

            val merged = ArrayList<NotionPageSummary>(toPrepend.size + byId.size)
            merged.addAll(toPrepend)
            merged.addAll(byId.values)
            return PublishManager.sortNotionPagesAsTree(merged)
        }

        fun computeScaledSidebarWidthPx(density: Float, widthDp: Int = DEFAULT_SIDEBAR_WIDTH_DP): Int =
            (widthDp * density.coerceAtLeast(0.75f)).toInt()

        fun resolveModeStateAfterSwitch(targetMode: Mode): Mode = targetMode

        fun resolveGitHubParentPath(effectivePath: String): String =
            effectivePath.trim('/').substringBeforeLast('/', "")

        fun isGitHubConfigured(ownerRepo: String, token: String): Boolean =
            ownerRepo.trim().isNotEmpty() && token.trim().isNotEmpty()

        fun isNotionConfigured(token: String): Boolean =
            token.trim().isNotEmpty()

        fun isNodeManageable(mode: Mode, node: ExplorerNode): Boolean {
            if (node.isParentLink) return false
            if (mode != Mode.NOTION && node.isDirectory) return false
            return when (mode) {
                Mode.SAF -> node.safUri != null
                Mode.WEBDAV -> !node.webDavUrl.isNullOrBlank()
                Mode.GITHUB -> node.githubItem != null
                Mode.NOTION -> node.notionPage != null
            }
        }
    }

    private var currentMode = Mode.SAF
    private var currentTheme = EditorTheme.values()[EditorSettings.themeIndex.coerceIn(EditorTheme.values().indices)]
    private var loadGeneration: Long = 0L

    private var safTreeUri: Uri? = null
    private val safStack = ArrayList<Pair<Uri, String>>() // docUri, displayName

    private var webDavCurrentUrl: String = ""
    private val webDavStack = ArrayList<String>()

    private var githubCurrentPath: String? = null
    private var githubEffectivePath: String = ""

    private var cachedNotionPages: List<NotionPageSummary> = emptyList()
    private val pendingNotionMutations = LinkedHashMap<String, PendingNotionMutation>()
    private var notionRefreshDelayJob: Job? = null

    private val nodes = ArrayList<ExplorerNode>()

    private val headerRow: LinearLayout
    private val toolPathRow: LinearLayout
    private val btnModeSaf: TextView
    private val btnModeWebDav: TextView
    private val btnModeGitHub: TextView
    private val btnModeNotion: TextView
    private val btnRefresh: TextView
    private val btnAction: TextView
    private val btnClose: TextView
    private val pathLabel: TextView
    private val listView: ListView
    private val emptyContainer: LinearLayout
    private val emptyHint: TextView
    private val emptyActionBtn: TextView
    private val divider: View
    private val footerDivider: View
    private val btnSaveToStorage: TextView

    private fun dp(value: Float): Int =
        (value * resources.displayMetrics.density).toInt().coerceAtLeast(1)

    private fun canManageNode(node: ExplorerNode): Boolean = isNodeManageable(currentMode, node)

    private fun showNodeActionMenu(anchor: View, node: ExplorerNode) {
        if (!canManageNode(node)) return
        val popup = PopupMenu(context, anchor)
        popup.menu.add(0, 1, 0, context.getString(R.string.explorer_action_rename))
        popup.menu.add(0, 2, 1, context.getString(R.string.explorer_action_delete))
        popup.setOnMenuItemClickListener { menuItem ->
            when (menuItem.itemId) {
                1 -> {
                    when (currentMode) {
                        Mode.SAF -> node.safUri?.let { onRenameSafFile(it, node.name) }
                        Mode.WEBDAV -> node.webDavUrl?.let { onRenameWebDavFile(it, node.name) }
                        Mode.GITHUB -> node.githubItem?.let { onRenameGitHubFile(it) }
                        Mode.NOTION -> node.notionPage?.let { onRenameNotionPage(it) }
                    }
                    true
                }
                2 -> {
                    when (currentMode) {
                        Mode.SAF -> node.safUri?.let { onDeleteSafFile(it, node.name) }
                        Mode.WEBDAV -> node.webDavUrl?.let { onDeleteWebDavFile(it, node.name) }
                        Mode.GITHUB -> node.githubItem?.let { onDeleteGitHubFile(it) }
                        Mode.NOTION -> node.notionPage?.let { onDeleteNotionPage(it) }
                    }
                    true
                }
                else -> false
            }
        }
        popup.show()
    }

    private val adapter = object : BaseAdapter() {
        override fun getCount(): Int = nodes.size
        override fun getItem(position: Int): ExplorerNode = nodes[position]
        override fun getItemId(position: Int): Long = position.toLong()

        override fun getView(position: Int, convertView: View?, parent: ViewGroup?): View {
            val node = nodes[position]
            val manageable = canManageNode(node)
            val row = LinearLayout(context).apply {
                orientation = HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
                minimumHeight = dp(44f)
                setPadding(dp(12f), dp(8f), if (manageable) dp(4f) else dp(12f), dp(8f))
                setBackgroundColor(currentTheme.surfaceBg)
            }
            val icon = TextView(context).apply {
                text = when {
                    node.isParentLink -> "⬆"
                    node.isDirectory -> "📁"
                    else -> "📄"
                }
                setTextSize(TypedValue.COMPLEX_UNIT_SP, 14f)
                setPadding(0, 0, dp(8f), 0)
            }
            val label = TextView(context).apply {
                text = node.name
                setTextSize(TypedValue.COMPLEX_UNIT_SP, 14f)
                setTextColor(if (node.isDirectory || node.isParentLink) currentTheme.infoText else currentTheme.text)
                typeface = if (node.isDirectory || node.isParentLink) Typeface.DEFAULT_BOLD else Typeface.DEFAULT
                maxLines = 1
                ellipsize = TextUtils.TruncateAt.END
                layoutParams = LayoutParams(0, LayoutParams.WRAP_CONTENT, 1f)
            }
            row.addView(icon)
            row.addView(label)
            if (manageable) {
                val moreBtn = TextView(context).apply {
                    text = "\u22EE"
                    contentDescription = context.getString(R.string.explorer_item_more)
                    setTextSize(TypedValue.COMPLEX_UNIT_SP, 16f)
                    typeface = Typeface.DEFAULT_BOLD
                    gravity = Gravity.CENTER
                    setTextColor(currentTheme.mutedText)
                    minimumWidth = dp(40f)
                    minimumHeight = dp(40f)
                    setPadding(dp(8f), dp(4f), dp(8f), dp(4f))
                    isFocusable = false
                    isFocusableInTouchMode = false
                    layoutParams = LayoutParams(LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT)
                    setOnClickListener { showNodeActionMenu(it, node) }
                }
                row.addView(moreBtn)
            }
            return row
        }
    }

    init {
        orientation = VERTICAL

        headerRow = LinearLayout(context).apply {
            orientation = HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(8f), dp(8f), dp(8f), dp(4f))
        }

        fun makeTabBtn(label: String, cd: String, mode: Mode): TextView {
            return TextView(context).apply {
                text = label
                contentDescription = cd
                setTextSize(TypedValue.COMPLEX_UNIT_SP, 12f)
                typeface = Typeface.DEFAULT
                gravity = Gravity.CENTER
                maxLines = 1
                isSingleLine = true
                ellipsize = TextUtils.TruncateAt.END
                setPadding(dp(4f), dp(8f), dp(4f), dp(8f))
                layoutParams = LayoutParams(0, LayoutParams.WRAP_CONTENT, 1f).apply {
                    setMargins(dp(2f), 0, dp(2f), 0)
                }
                setOnClickListener { switchMode(mode) }
            }
        }

        btnModeSaf = makeTabBtn(
            context.getString(R.string.explorer_tab_local_short),
            context.getString(R.string.explorer_tab_local),
            Mode.SAF
        )
        btnModeWebDav = makeTabBtn(
            context.getString(R.string.explorer_tab_webdav),
            context.getString(R.string.explorer_tab_webdav),
            Mode.WEBDAV
        )
        btnModeGitHub = makeTabBtn(
            context.getString(R.string.explorer_tab_github),
            context.getString(R.string.explorer_tab_github),
            Mode.GITHUB
        )
        btnModeNotion = makeTabBtn(
            context.getString(R.string.explorer_tab_notion),
            context.getString(R.string.explorer_tab_notion),
            Mode.NOTION
        )

        headerRow.addView(btnModeSaf)
        headerRow.addView(btnModeWebDav)
        headerRow.addView(btnModeGitHub)
        headerRow.addView(btnModeNotion)

        toolPathRow = LinearLayout(context).apply {
            orientation = HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(12f), dp(4f), dp(8f), dp(8f))
        }

        pathLabel = TextView(context).apply {
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 12f)
            typeface = Typeface.DEFAULT
            maxLines = 1
            ellipsize = TextUtils.TruncateAt.START
            setPadding(0, dp(4f), dp(8f), dp(4f))
            layoutParams = LayoutParams(0, LayoutParams.WRAP_CONTENT, 1f)
        }

        btnRefresh = TextView(context).apply {
            text = "↻"
            contentDescription = context.getString(R.string.explorer_btn_refresh)
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 14f)
            gravity = Gravity.CENTER
            setPadding(dp(8f), dp(8f), dp(8f), dp(8f))
            setOnClickListener { refresh() }
        }

        btnAction = TextView(context).apply {
            text = "📂"
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 14f)
            gravity = Gravity.CENTER
            setPadding(dp(8f), dp(8f), dp(8f), dp(8f))
            setOnClickListener {
                when (currentMode) {
                    Mode.SAF -> onPickSafFolder()
                    Mode.WEBDAV -> onOpenWebDavConfig()
                    Mode.GITHUB, Mode.NOTION -> onOpenPublishAccounts(currentMode)
                }
            }
        }

        btnClose = TextView(context).apply {
            text = "✕"
            contentDescription = context.getString(R.string.btn_close)
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 14f)
            gravity = Gravity.CENTER
            setPadding(dp(8f), dp(8f), dp(8f), dp(8f))
            setOnClickListener { onCloseSidebar() }
        }

        toolPathRow.addView(pathLabel)
        toolPathRow.addView(btnRefresh)
        toolPathRow.addView(btnAction)
        toolPathRow.addView(btnClose)

        divider = View(context)

        emptyHint = TextView(context).apply {
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 12f)
            typeface = Typeface.DEFAULT
            gravity = Gravity.CENTER
            setPadding(dp(16f), dp(24f), dp(16f), dp(12f))
            setOnClickListener {
                when (currentMode) {
                    Mode.SAF -> onPickSafFolder()
                    Mode.WEBDAV -> onOpenWebDavConfig()
                    Mode.GITHUB, Mode.NOTION -> onOpenPublishAccounts(currentMode)
                }
            }
        }

        emptyActionBtn = TextView(context).apply {
            text = context.getString(R.string.explorer_btn_open_account_settings)
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 14f)
            typeface = Typeface.DEFAULT_BOLD
            gravity = Gravity.CENTER
            setPadding(dp(16f), dp(8f), dp(16f), dp(8f))
            visibility = View.GONE
            layoutParams = LayoutParams(LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT).apply {
                gravity = Gravity.CENTER_HORIZONTAL
            }
            setOnClickListener {
                when (currentMode) {
                    Mode.SAF -> onPickSafFolder()
                    Mode.WEBDAV -> onOpenWebDavConfig()
                    Mode.GITHUB, Mode.NOTION -> onOpenPublishAccounts(currentMode)
                }
            }
        }

        emptyContainer = LinearLayout(context).apply {
            orientation = VERTICAL
            gravity = Gravity.CENTER_HORIZONTAL
            visibility = View.GONE
            addView(emptyHint, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT))
            addView(emptyActionBtn)
        }

        listView = ListView(context).apply {
            dividerHeight = dp(1f)
            adapter = this@FileExplorerSidebar.adapter
            setOnItemClickListener { _, _, position, _ ->
                if (position !in nodes.indices) return@setOnItemClickListener
                val node = nodes[position]
                handleNodeClick(node)
            }
            setOnItemLongClickListener { _, view, position, _ ->
                if (position in nodes.indices && canManageNode(nodes[position])) {
                    showNodeActionMenu(view, nodes[position])
                    true
                } else {
                    false
                }
            }
        }

        footerDivider = View(context)
        btnSaveToStorage = TextView(context).apply {
            text = context.getString(R.string.explorer_btn_save_to_storage)
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 14f)
            typeface = Typeface.DEFAULT_BOLD
            gravity = Gravity.CENTER
            maxLines = 2
            isClickable = true
            isFocusable = true
            setOnClickListener { onSaveCurrentTabToSelectedStorage(currentMode) }
        }

        addView(headerRow, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT))
        addView(toolPathRow, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT))
        addView(divider, LayoutParams(LayoutParams.MATCH_PARENT, dp(1f)))
        addView(emptyContainer, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT))
        addView(listView, LayoutParams(LayoutParams.MATCH_PARENT, 0, 1f))
        addView(footerDivider, LayoutParams(LayoutParams.MATCH_PARENT, dp(1f)))
        addView(btnSaveToStorage, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT).apply {
            val m = dp(12f)
            setMargins(m, m, m, m)
        })

        applyDisplayMetricsToStaticViews()
        applyTheme(currentTheme)
    }

    private fun applyDisplayMetricsToStaticViews() {
        headerRow.setPadding(dp(8f), dp(8f), dp(8f), dp(4f))
        val modeTabButtons = listOf(btnModeSaf, btnModeWebDav, btnModeGitHub, btnModeNotion)
        val tabMarginH = dp(2f)
        for (btn in modeTabButtons) {
            btn.setTextSize(TypedValue.COMPLEX_UNIT_SP, 12f)
            btn.setPadding(dp(4f), dp(8f), dp(4f), dp(8f))
            btn.minimumHeight = dp(36f)
            btn.minHeight = dp(36f)
            (btn.layoutParams as? LayoutParams)?.setMargins(tabMarginH, 0, tabMarginH, 0)
        }

        toolPathRow.setPadding(dp(12f), dp(4f), dp(8f), dp(8f))
        pathLabel.setTextSize(TypedValue.COMPLEX_UNIT_SP, 12f)
        pathLabel.setPadding(0, dp(4f), dp(8f), dp(4f))

        val toolButtons = listOf(btnRefresh, btnAction, btnClose)
        for (btn in toolButtons) {
            btn.setTextSize(TypedValue.COMPLEX_UNIT_SP, 14f)
            btn.setPadding(dp(8f), dp(8f), dp(8f), dp(8f))
            btn.minimumWidth = dp(36f)
            btn.minWidth = dp(36f)
            btn.minimumHeight = dp(36f)
            btn.minHeight = dp(36f)
        }

        divider.layoutParams = (divider.layoutParams as? LayoutParams)?.apply {
            height = dp(1f)
        } ?: LayoutParams(LayoutParams.MATCH_PARENT, dp(1f))

        emptyHint.setTextSize(TypedValue.COMPLEX_UNIT_SP, 12f)
        emptyHint.setPadding(dp(16f), dp(24f), dp(16f), dp(12f))

        emptyActionBtn.setTextSize(TypedValue.COMPLEX_UNIT_SP, 14f)
        emptyActionBtn.setPadding(dp(16f), dp(8f), dp(16f), dp(8f))
        emptyActionBtn.minimumHeight = dp(40f)
        emptyActionBtn.minHeight = dp(40f)

        listView.dividerHeight = dp(1f)

        footerDivider.layoutParams = (footerDivider.layoutParams as? LayoutParams)?.apply {
            height = dp(1f)
        } ?: LayoutParams(LayoutParams.MATCH_PARENT, dp(1f))
        btnSaveToStorage.setTextSize(TypedValue.COMPLEX_UNIT_SP, 14f)
        btnSaveToStorage.setPadding(dp(16f), dp(12f), dp(16f), dp(12f))
        btnSaveToStorage.minimumHeight = dp(44f)
        btnSaveToStorage.minHeight = dp(44f)
        (btnSaveToStorage.layoutParams as? LayoutParams)?.let {
            val m = dp(12f)
            it.setMargins(m, m, m, m)
        }
    }

    fun refreshCurrentList() {
        listView.adapter = adapter
        adapter.notifyDataSetChanged()
        listView.invalidateViews()
        requestLayout()
    }

    fun onDisplayMetricsChanged() {
        applyDisplayMetricsToStaticViews()
        applyTheme(currentTheme)
        refreshCurrentList()
        invalidate()
    }

    fun applyTheme(theme: EditorTheme) {
        currentTheme = theme
        setBackgroundColor(theme.surfaceBg)
        headerRow.setBackgroundColor(theme.surfaceBg)
        toolPathRow.setBackgroundColor(theme.surfaceBg)
        pathLabel.setTextColor(theme.mutedText)
        divider.setBackgroundColor(theme.chromeBorder)
        listView.divider = ColorDrawable(theme.chromeBorder)
        listView.dividerHeight = dp(1f)
        val iconBtnRadius = dp(8f).toFloat()
        for (iconBtn in listOf(btnRefresh, btnAction, btnClose)) {
            iconBtn.setTextColor(theme.text)
            iconBtn.background = GradientDrawable().apply {
                setColor(Color.TRANSPARENT)
                cornerRadius = iconBtnRadius
            }
        }
        btnAction.text = if (currentMode == Mode.SAF) "📂" else "⚙"
        emptyHint.setTextColor(theme.mutedText)
        emptyActionBtn.setTextColor(theme.infoText)
        emptyActionBtn.background = GradientDrawable().apply {
            setColor(theme.bg)
            cornerRadius = dp(8f).toFloat()
            setStroke(dp(1f), theme.infoText)
        }
        footerDivider.setBackgroundColor(theme.chromeBorder)
        btnSaveToStorage.setTextColor(theme.textOnAccent)
        btnSaveToStorage.background = GradientDrawable().apply {
            setColor(theme.accent)
            cornerRadius = dp(8f).toFloat()
        }

        fun styleTab(tv: TextView, active: Boolean) {
            tv.setTextColor(if (active) theme.infoText else theme.mutedText)
            tv.typeface = if (active) Typeface.DEFAULT_BOLD else Typeface.DEFAULT
            tv.background = GradientDrawable().apply {
                setColor(if (active) theme.bg else Color.TRANSPARENT)
                cornerRadius = dp(8f).toFloat()
                if (active) setStroke(dp(1f), theme.chromeBorder)
            }
        }
        styleTab(btnModeSaf, currentMode == Mode.SAF)
        styleTab(btnModeWebDav, currentMode == Mode.WEBDAV)
        styleTab(btnModeGitHub, currentMode == Mode.GITHUB)
        styleTab(btnModeNotion, currentMode == Mode.NOTION)

        adapter.notifyDataSetChanged()
    }

    fun getCurrentMode(): Mode = currentMode

    fun getCurrentWebDavDirUrl(): String = webDavCurrentUrl.ifBlank { EditorSettings.webDavBaseUrl.trim() }

    fun getCurrentGitHubDirPath(): String = githubEffectivePath

    fun switchMode(mode: Mode) {
        currentMode = resolveModeStateAfterSwitch(mode)
        applyTheme(currentTheme)
        refresh()
    }

    fun setSafRoot(treeUri: Uri) {
        safTreeUri = treeUri
        safStack.clear()
        val rootDocId = DocumentsContract.getTreeDocumentId(treeUri)
        val rootDocUri = DocumentsContract.buildDocumentUriUsingTree(treeUri, rootDocId)
        safStack.add(rootDocUri to (rootDocId.substringAfterLast(':')))
        if (currentMode == Mode.SAF) {
            refresh()
        }
    }

    fun refresh() {
        notionRefreshDelayJob?.cancel()
        notionRefreshDelayJob = null
        loadGeneration++
        when (currentMode) {
            Mode.SAF -> loadSafCurrent(loadGeneration)
            Mode.WEBDAV -> loadWebDavCurrent(loadGeneration)
            Mode.GITHUB -> loadGitHubCurrent(loadGeneration)
            Mode.NOTION -> loadNotionCurrent(loadGeneration)
        }
    }

    fun scheduleNotionRefresh(delayMs: Long = NOTION_SEARCH_REFRESH_DELAY_MS) {
        notionRefreshDelayJob?.cancel()
        notionRefreshDelayJob = null
        if (currentMode != Mode.NOTION || !isNotionConfigured(EditorSettings.notionToken)) return
        notionRefreshDelayJob = scope.launch(Dispatchers.Main) {
            delay(delayMs)
            notionRefreshDelayJob = null
            if (currentMode != Mode.NOTION || !isNotionConfigured(EditorSettings.notionToken)) return@launch
            loadGeneration++
            loadNotionCurrent(loadGeneration, showLoadingLabel = false)
        }
    }

    fun notifyNotionPageSaved(pageId: String, title: String, parentPageId: String? = null) {
        val normId = PublishManager.normalizeNotionPageId(pageId)
        if (normId.isEmpty()) {
            scheduleNotionRefresh()
            return
        }
        val normParent = parentPageId?.let { PublishManager.normalizeNotionPageId(it) }?.ifEmpty { null }
        val existingParent = cachedNotionPages
            .firstOrNull { PublishManager.normalizeNotionPageId(it.id) == normId }
            ?.parentPageId
        val resolvedParent = normParent ?: existingParent
        val cleanTitle = title.trim().ifEmpty { "Untitled" }
        pendingNotionMutations[normId] = PendingNotionMutation(
            page = NotionPageSummary(
                id = normId,
                title = cleanTitle,
                lastEditedTime = "",
                parentPageId = resolvedParent
            ),
            timestampMs = System.currentTimeMillis()
        )
        cachedNotionPages = applyOptimisticNotionUpsert(cachedNotionPages, normId, cleanTitle, resolvedParent)
        if (currentMode == Mode.NOTION) {
            renderNotionPages(cachedNotionPages)
            scheduleNotionRefresh()
        }
    }

    fun notifyNotionPageDeleted(pageId: String) {
        val normId = PublishManager.normalizeNotionPageId(pageId)
        if (normId.isEmpty()) {
            scheduleNotionRefresh()
            return
        }
        pendingNotionMutations[normId] = PendingNotionMutation(
            page = null,
            timestampMs = System.currentTimeMillis()
        )
        cachedNotionPages = applyOptimisticNotionDelete(cachedNotionPages, normId)
        if (currentMode == Mode.NOTION) {
            renderNotionPages(cachedNotionPages)
            scheduleNotionRefresh()
        }
    }

    private fun showEmptyState(message: String, showAccountBtn: Boolean) {
        emptyHint.text = message
        emptyActionBtn.visibility = if (showAccountBtn) View.VISIBLE else View.GONE
        emptyContainer.visibility = View.VISIBLE
        listView.visibility = View.GONE
    }

    private fun hideEmptyState() {
        emptyContainer.visibility = View.GONE
        emptyActionBtn.visibility = View.GONE
        listView.visibility = View.VISIBLE
    }

    private fun loadSafCurrent(generation: Long) {
        val tree = safTreeUri
        if (tree == null || safStack.isEmpty()) {
            nodes.clear()
            adapter.notifyDataSetChanged()
            pathLabel.text = context.getString(R.string.explorer_no_folder)
            showEmptyState(context.getString(R.string.explorer_pick_folder_hint), showAccountBtn = false)
            return
        }

        hideEmptyState()

        val (currentDocUri, _) = safStack.last()
        pathLabel.text = safStack.joinToString(" / ") { it.second.ifEmpty { "Root" } }

        scope.launch(Dispatchers.IO) {
            val loaded = ArrayList<ExplorerNode>()
            if (safStack.size > 1) {
                loaded.add(ExplorerNode("..", isDirectory = true, isParentLink = true))
            }
            val parentDocId = DocumentsContract.getDocumentId(currentDocUri)
            val childrenUri = DocumentsContract.buildChildDocumentsUriUsingTree(tree, parentDocId)
            val projection = arrayOf(
                DocumentsContract.Document.COLUMN_DOCUMENT_ID,
                DocumentsContract.Document.COLUMN_DISPLAY_NAME,
                DocumentsContract.Document.COLUMN_MIME_TYPE
            )
            val dirs = ArrayList<ExplorerNode>()
            val files = ArrayList<ExplorerNode>()
            try {
                context.contentResolver.query(childrenUri, projection, null, null, null)?.use { cursor ->
                    val idIdx = cursor.getColumnIndex(DocumentsContract.Document.COLUMN_DOCUMENT_ID)
                    val nameIdx = cursor.getColumnIndex(DocumentsContract.Document.COLUMN_DISPLAY_NAME)
                    val mimeIdx = cursor.getColumnIndex(DocumentsContract.Document.COLUMN_MIME_TYPE)
                    while (cursor.moveToNext()) {
                        val docId = if (idIdx >= 0) cursor.getString(idIdx) else continue
                        val name = if (nameIdx >= 0) cursor.getString(nameIdx) ?: docId else docId
                        val mime = if (mimeIdx >= 0) cursor.getString(mimeIdx) ?: "" else ""
                        val isDir = mime == DocumentsContract.Document.MIME_TYPE_DIR
                        val childUri = DocumentsContract.buildDocumentUriUsingTree(tree, docId)
                        val node = ExplorerNode(name = name, isDirectory = isDir, safUri = childUri)
                        if (isDir) dirs.add(node) else files.add(node)
                    }
                }
            } catch (_: Exception) {
            }
            dirs.sortBy { it.name.lowercase() }
            files.sortBy { it.name.lowercase() }
            loaded.addAll(dirs)
            loaded.addAll(files)

            withContext(Dispatchers.Main) {
                if (generation != loadGeneration || currentMode != Mode.SAF) return@withContext
                nodes.clear()
                nodes.addAll(loaded)
                adapter.notifyDataSetChanged()
            }
        }
    }

    private fun loadWebDavCurrent(generation: Long) {
        val baseUrl = EditorSettings.webDavBaseUrl.trim()
        if (baseUrl.isEmpty()) {
            nodes.clear()
            adapter.notifyDataSetChanged()
            pathLabel.text = context.getString(R.string.explorer_no_webdav)
            showEmptyState(context.getString(R.string.explorer_config_webdav_hint), showAccountBtn = true)
            return
        }

        if (webDavCurrentUrl.isEmpty()) {
            webDavCurrentUrl = if (baseUrl.endsWith("/")) baseUrl else "$baseUrl/"
            webDavStack.clear()
            webDavStack.add(webDavCurrentUrl)
        }

        hideEmptyState()
        pathLabel.text = webDavCurrentUrl

        val targetUrl = webDavCurrentUrl
        scope.launch(Dispatchers.IO) {
            try {
                val entries = WebDavClient.listDirectory(
                    targetUrl,
                    EditorSettings.webDavUsername,
                    EditorSettings.webDavPassword,
                    context
                )
                withContext(Dispatchers.Main) {
                    if (generation != loadGeneration || currentMode != Mode.WEBDAV) return@withContext
                    nodes.clear()
                    if (webDavStack.size > 1) {
                        nodes.add(ExplorerNode("..", isDirectory = true, isParentLink = true))
                    }
                    val dirs = entries.filter { it.isDirectory }.sortedBy { it.name.lowercase() }
                    val files = entries.filter { !it.isDirectory }.sortedBy { it.name.lowercase() }
                    dirs.forEach {
                        nodes.add(ExplorerNode(it.name, isDirectory = true, webDavUrl = it.fullUrl))
                    }
                    files.forEach {
                        nodes.add(ExplorerNode(it.name, isDirectory = false, webDavUrl = it.fullUrl))
                    }
                    adapter.notifyDataSetChanged()
                }
            } catch (err: Exception) {
                withContext(Dispatchers.Main) {
                    if (generation != loadGeneration || currentMode != Mode.WEBDAV) return@withContext
                    nodes.clear()
                    adapter.notifyDataSetChanged()
                    showEmptyState(err.message ?: context.getString(R.string.explorer_no_webdav), showAccountBtn = false)
                }
            }
        }
    }

    private fun loadGitHubCurrent(generation: Long) {
        if (!isGitHubConfigured(EditorSettings.ghOwnerRepo, EditorSettings.ghToken)) {
            nodes.clear()
            adapter.notifyDataSetChanged()
            pathLabel.text = context.getString(R.string.explorer_no_github)
            showEmptyState(context.getString(R.string.explorer_config_github_hint), showAccountBtn = true)
            return
        }

        hideEmptyState()
        val requestPath = githubCurrentPath
        pathLabel.text = context.getString(R.string.msg_loading_remote_list)

        scope.launch(Dispatchers.IO) {
            val res = PublishManager.listGitHubContents(requestPath, context)
            withContext(Dispatchers.Main) {
                if (generation != loadGeneration || currentMode != Mode.GITHUB) return@withContext
                if (!res.success) {
                    nodes.clear()
                    adapter.notifyDataSetChanged()
                    pathLabel.text = EditorSettings.ghOwnerRepo.trim()
                    showEmptyState(res.errorMessage ?: context.getString(R.string.err_unknown), showAccountBtn = true)
                    return@withContext
                }
                val items = res.data.orEmpty()
                val effectivePath = (requestPath ?: items.firstOrNull()?.path?.substringBeforeLast('/', "") ?: "").trim('/')
                githubEffectivePath = effectivePath
                val repoLabel = EditorSettings.ghOwnerRepo.trim().removePrefix("https://github.com/").trim('/')
                pathLabel.text = if (effectivePath.isEmpty()) "$repoLabel/" else "$repoLabel/$effectivePath"

                nodes.clear()
                if (effectivePath.isNotEmpty()) {
                    nodes.add(
                        ExplorerNode(
                            name = context.getString(R.string.explorer_parent_dir),
                            isDirectory = true,
                            isParentLink = true
                        )
                    )
                }
                for (item in items) {
                    nodes.add(
                        ExplorerNode(
                            name = item.name,
                            isDirectory = (item.type == "dir"),
                            githubItem = item
                        )
                    )
                }
                adapter.notifyDataSetChanged()

                if (nodes.isEmpty()) {
                    showEmptyState(context.getString(R.string.toast_remote_list_empty), showAccountBtn = false)
                }
            }
        }
    }

    private fun renderNotionPages(pages: List<NotionPageSummary>) {
        pathLabel.text = context.getString(R.string.explorer_notion_pages_header, pages.size)
        nodes.clear()
        for (page in pages) {
            nodes.add(
                ExplorerNode(
                    name = PublishManager.formatNotionPageTreeLabel(page, includeDate = false),
                    isDirectory = false,
                    notionPage = page
                )
            )
        }
        adapter.notifyDataSetChanged()
        if (nodes.isEmpty()) {
            showEmptyState(context.getString(R.string.toast_remote_list_empty), showAccountBtn = true)
        } else {
            hideEmptyState()
        }
    }

    private fun loadNotionCurrent(generation: Long, showLoadingLabel: Boolean = true) {
        if (!isNotionConfigured(EditorSettings.notionToken)) {
            nodes.clear()
            adapter.notifyDataSetChanged()
            pathLabel.text = context.getString(R.string.explorer_no_notion)
            showEmptyState(context.getString(R.string.explorer_config_notion_hint), showAccountBtn = true)
            return
        }

        if (showLoadingLabel) {
            hideEmptyState()
            pathLabel.text = context.getString(R.string.msg_loading_remote_list)
        }

        scope.launch(Dispatchers.IO) {
            val res = PublishManager.listNotionPages(context = context)
            withContext(Dispatchers.Main) {
                if (generation != loadGeneration || currentMode != Mode.NOTION) return@withContext
                if (!res.success) {
                    if (!showLoadingLabel && cachedNotionPages.isNotEmpty()) {
                        return@withContext
                    }
                    nodes.clear()
                    adapter.notifyDataSetChanged()
                    pathLabel.text = context.getString(R.string.explorer_tab_notion)
                    showEmptyState(res.errorMessage ?: context.getString(R.string.err_unknown), showAccountBtn = true)
                    return@withContext
                }
                val reconciled = reconcileNotionPagesWithPending(res.data.orEmpty(), pendingNotionMutations)
                cachedNotionPages = reconciled
                renderNotionPages(reconciled)
            }
        }
    }

    private fun handleNodeClick(node: ExplorerNode) {
        when (currentMode) {
            Mode.SAF -> {
                if (node.isParentLink) {
                    if (safStack.size > 1) {
                        safStack.removeAt(safStack.lastIndex)
                        refresh()
                    }
                } else if (node.isDirectory && node.safUri != null) {
                    safStack.add(node.safUri to node.name)
                    refresh()
                } else if (!node.isDirectory && node.safUri != null) {
                    onOpenSafFile(node.safUri, node.name)
                }
            }
            Mode.WEBDAV -> {
                if (node.isParentLink) {
                    if (webDavStack.size > 1) {
                        webDavStack.removeAt(webDavStack.lastIndex)
                        webDavCurrentUrl = webDavStack.last()
                        refresh()
                    }
                } else if (node.isDirectory && node.webDavUrl != null) {
                    val nextUrl = if (node.webDavUrl.endsWith("/")) node.webDavUrl else "${node.webDavUrl}/"
                    webDavStack.add(nextUrl)
                    webDavCurrentUrl = nextUrl
                    refresh()
                } else if (!node.isDirectory && node.webDavUrl != null) {
                    onOpenWebDavFile(node.webDavUrl, node.name)
                }
            }
            Mode.GITHUB -> {
                if (node.isParentLink) {
                    githubCurrentPath = resolveGitHubParentPath(githubEffectivePath)
                    refresh()
                } else {
                    val item = node.githubItem ?: return
                    if (node.isDirectory) {
                        githubCurrentPath = item.path
                        refresh()
                    } else {
                        onOpenGitHubFile(item)
                    }
                }
            }
            Mode.NOTION -> {
                val page = node.notionPage ?: return
                onOpenNotionPage(page)
            }
        }
    }
}
