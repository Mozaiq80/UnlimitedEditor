package com.custom.unlimitededitor

import android.content.Context
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.net.Uri
import android.provider.DocumentsContract
import android.text.TextUtils
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.BaseAdapter
import android.widget.LinearLayout
import android.widget.ListView
import android.widget.TextView
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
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
    private val onOpenPublishAccounts: () -> Unit,
    private val onOpenGitHubFile: (GitHubContentItem) -> Unit,
    private val onOpenNotionPage: (NotionPageSummary) -> Unit,
    private val onCloseSidebar: () -> Unit
) : LinearLayout(context) {

    enum class Mode { SAF, WEBDAV, GITHUB, NOTION }

    companion object {
        val ALL_MODES: List<Mode> = listOf(Mode.SAF, Mode.WEBDAV, Mode.GITHUB, Mode.NOTION)

        fun resolveModeStateAfterSwitch(targetMode: Mode): Mode = targetMode

        fun resolveGitHubParentPath(effectivePath: String): String =
            effectivePath.trim('/').substringBeforeLast('/', "")

        fun isGitHubConfigured(ownerRepo: String, token: String): Boolean =
            ownerRepo.trim().isNotEmpty() && token.trim().isNotEmpty()

        fun isNotionConfigured(token: String): Boolean =
            token.trim().isNotEmpty()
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

    private val adapter = object : BaseAdapter() {
        override fun getCount(): Int = nodes.size
        override fun getItem(position: Int): ExplorerNode = nodes[position]
        override fun getItemId(position: Int): Long = position.toLong()

        override fun getView(position: Int, convertView: View?, parent: ViewGroup?): View {
            val node = nodes[position]
            val row = LinearLayout(context).apply {
                orientation = HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
                setPadding(16, 12, 16, 12)
                setBackgroundColor(currentTheme.chromeBg)
            }
            val icon = TextView(context).apply {
                text = when {
                    node.isParentLink -> "⬆"
                    node.isDirectory -> "📁"
                    else -> "📄"
                }
                textSize = 13f
                setPadding(0, 0, 12, 0)
            }
            val label = TextView(context).apply {
                text = node.name
                textSize = 13f
                setTextColor(if (node.isDirectory || node.isParentLink) currentTheme.accent else currentTheme.text)
                typeface = if (node.isDirectory || node.isParentLink) Typeface.DEFAULT_BOLD else Typeface.DEFAULT
                maxLines = 1
                ellipsize = TextUtils.TruncateAt.END
                layoutParams = LayoutParams(0, LayoutParams.WRAP_CONTENT, 1f)
            }
            row.addView(icon)
            row.addView(label)
            return row
        }
    }

    init {
        orientation = VERTICAL

        headerRow = LinearLayout(context).apply {
            orientation = HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(8, 8, 8, 4)
        }

        fun makeTabBtn(label: String, cd: String, mode: Mode): TextView {
            return TextView(context).apply {
                text = label
                contentDescription = cd
                textSize = 11f
                typeface = Typeface.DEFAULT_BOLD
                gravity = Gravity.CENTER
                maxLines = 1
                isSingleLine = true
                ellipsize = TextUtils.TruncateAt.END
                setPadding(6, 8, 6, 8)
                layoutParams = LayoutParams(0, LayoutParams.WRAP_CONTENT, 1f).apply {
                    setMargins(2, 0, 2, 0)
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
            setPadding(10, 2, 8, 6)
        }

        pathLabel = TextView(context).apply {
            textSize = 11.5f
            maxLines = 1
            ellipsize = TextUtils.TruncateAt.START
            setPadding(4, 4, 8, 4)
            layoutParams = LayoutParams(0, LayoutParams.WRAP_CONTENT, 1f)
        }

        btnRefresh = TextView(context).apply {
            text = "↻"
            contentDescription = context.getString(R.string.explorer_btn_refresh)
            textSize = 14f
            gravity = Gravity.CENTER
            setPadding(10, 6, 10, 6)
            setOnClickListener { refresh() }
        }

        btnAction = TextView(context).apply {
            text = "📂"
            textSize = 14f
            gravity = Gravity.CENTER
            setPadding(10, 6, 10, 6)
            setOnClickListener {
                when (currentMode) {
                    Mode.SAF -> onPickSafFolder()
                    Mode.WEBDAV -> onOpenWebDavConfig()
                    Mode.GITHUB, Mode.NOTION -> onOpenPublishAccounts()
                }
            }
        }

        btnClose = TextView(context).apply {
            text = "✕"
            contentDescription = context.getString(R.string.btn_close)
            textSize = 14f
            gravity = Gravity.CENTER
            setPadding(10, 6, 10, 6)
            setOnClickListener { onCloseSidebar() }
        }

        toolPathRow.addView(pathLabel)
        toolPathRow.addView(btnRefresh)
        toolPathRow.addView(btnAction)
        toolPathRow.addView(btnClose)

        divider = View(context)

        emptyHint = TextView(context).apply {
            textSize = 12.5f
            gravity = Gravity.CENTER
            setPadding(24, 36, 24, 16)
            setOnClickListener {
                when (currentMode) {
                    Mode.SAF -> onPickSafFolder()
                    Mode.WEBDAV -> onOpenWebDavConfig()
                    Mode.GITHUB, Mode.NOTION -> onOpenPublishAccounts()
                }
            }
        }

        emptyActionBtn = TextView(context).apply {
            text = context.getString(R.string.explorer_btn_open_account_settings)
            textSize = 12.5f
            typeface = Typeface.DEFAULT_BOLD
            gravity = Gravity.CENTER
            setPadding(24, 14, 24, 14)
            visibility = View.GONE
            layoutParams = LayoutParams(LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT).apply {
                gravity = Gravity.CENTER_HORIZONTAL
            }
            setOnClickListener { onOpenPublishAccounts() }
        }

        emptyContainer = LinearLayout(context).apply {
            orientation = VERTICAL
            gravity = Gravity.CENTER_HORIZONTAL
            visibility = View.GONE
            addView(emptyHint, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT))
            addView(emptyActionBtn)
        }

        listView = ListView(context).apply {
            dividerHeight = 1
            adapter = this@FileExplorerSidebar.adapter
            setOnItemClickListener { _, _, position, _ ->
                if (position !in nodes.indices) return@setOnItemClickListener
                val node = nodes[position]
                handleNodeClick(node)
            }
        }

        addView(headerRow, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT))
        addView(toolPathRow, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT))
        addView(divider, LayoutParams(LayoutParams.MATCH_PARENT, 1))
        addView(emptyContainer, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT))
        addView(listView, LayoutParams(LayoutParams.MATCH_PARENT, 0, 1f))

        applyTheme(currentTheme)
    }

    fun applyTheme(theme: EditorTheme) {
        currentTheme = theme
        setBackgroundColor(theme.chromeBg)
        headerRow.setBackgroundColor(theme.chromeBg)
        toolPathRow.setBackgroundColor(theme.chromeBg)
        pathLabel.setTextColor(theme.gutterText)
        divider.setBackgroundColor(theme.chromeBorder)
        btnRefresh.setTextColor(theme.text)
        btnAction.text = if (currentMode == Mode.SAF) "📂" else "⚙"
        btnAction.setTextColor(theme.text)
        btnClose.setTextColor(theme.text)
        emptyHint.setTextColor(theme.accent)
        emptyActionBtn.setTextColor(theme.accent)
        emptyActionBtn.background = GradientDrawable().apply {
            setColor(theme.bg)
            cornerRadius = 10f
            setStroke(2, theme.accent)
        }

        fun styleTab(tv: TextView, active: Boolean) {
            tv.setTextColor(if (active) theme.accent else theme.gutterText)
            tv.background = GradientDrawable().apply {
                setColor(if (active) theme.bg else theme.chromeBg)
                cornerRadius = 8f
                if (active) setStroke(1, theme.chromeBorder)
            }
        }
        styleTab(btnModeSaf, currentMode == Mode.SAF)
        styleTab(btnModeWebDav, currentMode == Mode.WEBDAV)
        styleTab(btnModeGitHub, currentMode == Mode.GITHUB)
        styleTab(btnModeNotion, currentMode == Mode.NOTION)

        adapter.notifyDataSetChanged()
    }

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
        loadGeneration++
        when (currentMode) {
            Mode.SAF -> loadSafCurrent(loadGeneration)
            Mode.WEBDAV -> loadWebDavCurrent(loadGeneration)
            Mode.GITHUB -> loadGitHubCurrent(loadGeneration)
            Mode.NOTION -> loadNotionCurrent(loadGeneration)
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
            showEmptyState(context.getString(R.string.explorer_config_webdav_hint), showAccountBtn = false)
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

    private fun loadNotionCurrent(generation: Long) {
        if (!isNotionConfigured(EditorSettings.notionToken)) {
            nodes.clear()
            adapter.notifyDataSetChanged()
            pathLabel.text = context.getString(R.string.explorer_no_notion)
            showEmptyState(context.getString(R.string.explorer_config_notion_hint), showAccountBtn = true)
            return
        }

        hideEmptyState()
        pathLabel.text = context.getString(R.string.msg_loading_remote_list)

        scope.launch(Dispatchers.IO) {
            val res = PublishManager.listNotionPages(context = context)
            withContext(Dispatchers.Main) {
                if (generation != loadGeneration || currentMode != Mode.NOTION) return@withContext
                if (!res.success) {
                    nodes.clear()
                    adapter.notifyDataSetChanged()
                    pathLabel.text = context.getString(R.string.explorer_tab_notion)
                    showEmptyState(res.errorMessage ?: context.getString(R.string.err_unknown), showAccountBtn = true)
                    return@withContext
                }
                val pages = res.data.orEmpty()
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
                }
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
