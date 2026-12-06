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
    val isParentLink: Boolean = false
)

class FileExplorerSidebar(
    private val context: Context,
    private val scope: CoroutineScope,
    private val onPickSafFolder: () -> Unit,
    private val onOpenSafFile: (Uri, String) -> Unit,
    private val onOpenWebDavConfig: () -> Unit,
    private val onOpenWebDavFile: (String, String) -> Unit,
    private val onCloseSidebar: () -> Unit
) : LinearLayout(context) {

    enum class Mode { SAF, WEBDAV }

    private var currentMode = Mode.SAF
    private var currentTheme = EditorTheme.values()[EditorSettings.themeIndex.coerceIn(EditorTheme.values().indices)]

    private var safTreeUri: Uri? = null
    private val safStack = ArrayList<Pair<Uri, String>>() // docUri, displayName

    private var webDavCurrentUrl: String = ""
    private val webDavStack = ArrayList<String>()

    private val nodes = ArrayList<ExplorerNode>()

    private val headerRow: LinearLayout
    private val btnModeSaf: TextView
    private val btnModeWebDav: TextView
    private val btnAction: TextView
    private val btnClose: TextView
    private val pathLabel: TextView
    private val listView: ListView
    private val emptyHint: TextView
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
            setPadding(10, 8, 10, 8)
        }

        btnModeSaf = TextView(context).apply {
            text = context.getString(R.string.explorer_tab_local)
            textSize = 12f
            typeface = Typeface.DEFAULT_BOLD
            setPadding(14, 8, 14, 8)
            setOnClickListener { switchMode(Mode.SAF) }
        }

        btnModeWebDav = TextView(context).apply {
            text = context.getString(R.string.explorer_tab_webdav)
            textSize = 12f
            typeface = Typeface.DEFAULT_BOLD
            setPadding(14, 8, 14, 8)
            setOnClickListener { switchMode(Mode.WEBDAV) }
        }

        btnAction = TextView(context).apply {
            text = "📂"
            textSize = 14f
            setPadding(12, 6, 12, 6)
            setOnClickListener {
                if (currentMode == Mode.SAF) onPickSafFolder() else onOpenWebDavConfig()
            }
        }

        btnClose = TextView(context).apply {
            text = "✕"
            textSize = 14f
            setPadding(12, 6, 12, 6)
            setOnClickListener { onCloseSidebar() }
        }

        headerRow.addView(btnModeSaf)
        headerRow.addView(btnModeWebDav)
        headerRow.addView(View(context), LayoutParams(0, 1, 1f))
        headerRow.addView(btnAction)
        headerRow.addView(btnClose)

        pathLabel = TextView(context).apply {
            textSize = 11.5f
            maxLines = 1
            ellipsize = TextUtils.TruncateAt.START
            setPadding(14, 4, 14, 6)
        }

        divider = View(context)

        emptyHint = TextView(context).apply {
            textSize = 12.5f
            gravity = Gravity.CENTER
            setPadding(24, 48, 24, 24)
            visibility = View.GONE
            setOnClickListener {
                if (currentMode == Mode.SAF) onPickSafFolder() else onOpenWebDavConfig()
            }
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
        addView(pathLabel, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT))
        addView(divider, LayoutParams(LayoutParams.MATCH_PARENT, 1))
        addView(emptyHint, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT))
        addView(listView, LayoutParams(LayoutParams.MATCH_PARENT, 0, 1f))

        applyTheme(currentTheme)
    }

    fun applyTheme(theme: EditorTheme) {
        currentTheme = theme
        setBackgroundColor(theme.chromeBg)
        headerRow.setBackgroundColor(theme.chromeBg)
        pathLabel.setTextColor(theme.gutterText)
        divider.setBackgroundColor(theme.chromeBorder)
        btnAction.setTextColor(theme.text)
        btnClose.setTextColor(theme.text)
        emptyHint.setTextColor(theme.accent)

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

        adapter.notifyDataSetChanged()
    }

    fun switchMode(mode: Mode) {
        currentMode = mode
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
        if (currentMode == Mode.SAF) {
            loadSafCurrent()
        } else {
            loadWebDavCurrent()
        }
    }

    private fun loadSafCurrent() {
        val tree = safTreeUri
        if (tree == null || safStack.isEmpty()) {
            nodes.clear()
            adapter.notifyDataSetChanged()
            pathLabel.text = context.getString(R.string.explorer_no_folder)
            emptyHint.text = context.getString(R.string.explorer_pick_folder_hint)
            emptyHint.visibility = View.VISIBLE
            listView.visibility = View.GONE
            return
        }

        emptyHint.visibility = View.GONE
        listView.visibility = View.VISIBLE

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
                nodes.clear()
                nodes.addAll(loaded)
                adapter.notifyDataSetChanged()
            }
        }
    }

    private fun loadWebDavCurrent() {
        val baseUrl = EditorSettings.webDavBaseUrl.trim()
        if (baseUrl.isEmpty()) {
            nodes.clear()
            adapter.notifyDataSetChanged()
            pathLabel.text = context.getString(R.string.explorer_no_webdav)
            emptyHint.text = context.getString(R.string.explorer_config_webdav_hint)
            emptyHint.visibility = View.VISIBLE
            listView.visibility = View.GONE
            return
        }

        if (webDavCurrentUrl.isEmpty()) {
            webDavCurrentUrl = if (baseUrl.endsWith("/")) baseUrl else "$baseUrl/"
            webDavStack.clear()
            webDavStack.add(webDavCurrentUrl)
        }

        emptyHint.visibility = View.GONE
        listView.visibility = View.VISIBLE
        pathLabel.text = webDavCurrentUrl

        val targetUrl = webDavCurrentUrl
        scope.launch(Dispatchers.IO) {
            try {
                val entries = WebDavClient.listDirectory(
                    targetUrl,
                    EditorSettings.webDavUsername,
                    EditorSettings.webDavPassword
                )
                withContext(Dispatchers.Main) {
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
                    nodes.clear()
                    emptyHint.text = err.message ?: context.getString(R.string.explorer_no_webdav)
                    emptyHint.visibility = View.VISIBLE
                    adapter.notifyDataSetChanged()
                }
            }
        }
    }

    private fun handleNodeClick(node: ExplorerNode) {
        if (currentMode == Mode.SAF) {
            if (node.isParentLink) {
                if (safStack.size > 1) {
                    safStack.removeAt(safStack.lastIndex)
                    loadSafCurrent()
                }
            } else if (node.isDirectory && node.safUri != null) {
                safStack.add(node.safUri to node.name)
                loadSafCurrent()
            } else if (!node.isDirectory && node.safUri != null) {
                onOpenSafFile(node.safUri, node.name)
            }
        } else {
            if (node.isParentLink) {
                if (webDavStack.size > 1) {
                    webDavStack.removeAt(webDavStack.lastIndex)
                    webDavCurrentUrl = webDavStack.last()
                    loadWebDavCurrent()
                }
            } else if (node.isDirectory && node.webDavUrl != null) {
                val nextUrl = if (node.webDavUrl.endsWith("/")) node.webDavUrl else "${node.webDavUrl}/"
                webDavStack.add(nextUrl)
                webDavCurrentUrl = nextUrl
                loadWebDavCurrent()
            } else if (!node.isDirectory && node.webDavUrl != null) {
                onOpenWebDavFile(node.webDavUrl, node.name)
            }
        }
    }
}
