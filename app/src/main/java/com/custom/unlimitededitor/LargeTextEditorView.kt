package com.custom.unlimitededitor

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Rect
import android.graphics.Typeface
import android.os.Build
import android.text.Editable
import android.text.InputType
import android.text.SpannableStringBuilder
import android.util.AttributeSet
import android.view.GestureDetector
import android.view.InputDevice
import android.view.KeyEvent
import android.view.MotionEvent
import android.view.ScaleGestureDetector
import android.view.View
import android.view.ViewConfiguration
import android.view.inputmethod.BaseInputConnection
import android.view.inputmethod.EditorInfo
import android.view.inputmethod.InputConnection
import android.view.inputmethod.InputMethodManager
import android.widget.OverScroller
import java.io.BufferedReader
import java.io.ByteArrayInputStream
import java.io.InputStream
import java.io.InputStreamReader
import java.io.SequenceInputStream
import java.nio.ByteBuffer
import java.nio.charset.Charset
import java.nio.charset.CodingErrorAction
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min

class LargeTextEditorView @JvmOverloads constructor(
    context: Context, attrs: AttributeSet? = null
) : View(context, attrs) {

    private var lines = ArrayList<String>(100_000)
    private val lineWrapCache = ArrayList<IntArray?>(100_000)
    private var prefixCounts = IntArray(0)
    private var prefixValidCount = 0
    private var totalVisualLines = 0
    private var maxLinePixelWidth = 1000f
    private var lazyWrapMode = false
    private var cachedAvailWidth = 600f

    private var undoStack = ArrayDeque<EditRecord>()
    private var redoStack = ArrayDeque<EditRecord>()
    private var bookmarks = LinkedHashSet<Int>()
    private var isRestoringHistory = false
    private var activeTab: TabSession? = null
    private var detectedLang = SyntaxHighlighter.Lang.PLAIN

    var currentTheme = EditorTheme.JOTA_LIGHT
        private set
    var detectedEncoding: Charset = Charsets.UTF_8
    var detectedHasBom: Boolean = false
    var onStatusChanged: ((line: Int, totalLines: Int, col: Int, hasSelection: Boolean) -> Unit)? = null
    var onModifiedChanged: ((isModified: Boolean) -> Unit)? = null
    var onLanguageChanged: ((SyntaxHighlighter.Lang) -> Unit)? = null
    var onSlashSessionChanged: ((SlashSessionState?) -> Unit)? = null
    var onSlashKeyIntercept: ((keyCode: Int) -> Boolean)? = null

    data class SlashSessionState(
        val line: Int,
        val slashCol: Int,
        val query: String,
        val lang: SyntaxHighlighter.Lang,
        val cursorX: Float,
        val cursorY: Float,
        val lineHeight: Float
    )

    private var slashSessionActive = false
    private var slashSessionLine = -1
    private var slashSessionStartCol = -1

    private var cursorLine = 0
    private var cursorCol = 0
    private var selAnchorLine = -1
    private var selAnchorCol = -1
    var isSelectionMode = false
        private set

    private var composingStart = -1
    private var composingEnd = -1
    private val composingUndoTracker = ComposingUndoTracker()
    private val imeEditable = SpannableStringBuilder()
    private var imeHasUnflushedText = false
    private var imeBatchEditDepth = 0
    private var pendingImeSelectionSync = false
    private var pendingImeRestartInput = false
    private var lastEditedSyncDirection = MarkdownTemplateSyncEngine.SyncDirection.BOTTOM_TO_TOP
    private var lastEditedSyncLine = -1
    private var pendingTemplateSyncLine: Int? = null
    private val pendingTemplateSyncRunnable = Runnable {
        val targetLine = pendingTemplateSyncLine
        pendingTemplateSyncLine = null
        if (!canRunMarkdownTemplateSync(detectedLang, composingStart, imeBatchEditDepth)) {
            return@Runnable
        }
        val effectiveLine = if (lastEditedSyncDirection == MarkdownTemplateSyncEngine.SyncDirection.TOP_TO_BOTTOM &&
            lastEditedSyncLine in lines.indices
        ) {
            lastEditedSyncLine
        } else {
            targetLine
        }
        syncMarkdownTemplate(
            editedLineIndex = effectiveLine,
            recordUndo = true,
            preserveCursorAndScroll = true,
            direction = lastEditedSyncDirection
        )
    }

    private var fontSizeSp = EditorSettings.DEFAULT_FONT_SIZE_SP
    private var textSizePx = fontSizeSp * resources.displayMetrics.scaledDensity
    private var lineSpacingMultiplier = 1.48f
    var showLineNumbers = true
        private set
    var wordWrap = true
        private set
    var showWhitespace = false
        private set
    var syntaxHighlight = true
        private set
    var autoPairEnabled = EditorSettings.autoPairEnabled
        private set

    private val textPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { typeface = Typeface.DEFAULT }
    private val whitespacePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { typeface = Typeface.MONOSPACE }
    private val gutterPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        typeface = Typeface.MONOSPACE
        textAlign = Paint.Align.RIGHT
    }
    private val bookmarkPaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val dividerPaint = Paint().apply { strokeWidth = 1f }
    private val bgPaint = Paint()
    private val cursorPaint = Paint().apply { strokeWidth = 4.5f }

    private var scrollXOffset = 0f
    private var scrollYOffset = 0f
    private val scroller = OverScroller(context)

    private val touchSlop = ViewConfiguration.get(context).scaledTouchSlop
    private var pointerDownX = 0f
    private var pointerDownY = 0f
    private var pointerMoved = false
    private var pointerButtonState = 0
    private var isMouseDragSelecting = false
    private var isShiftClickSelecting = false
    var isHardwareShiftPressed = false
    private var pinchFontSizeChanged = false

    private val scaleDetector = ScaleGestureDetector(context, object : ScaleGestureDetector.SimpleOnScaleGestureListener() {
        override fun onScaleBegin(detector: ScaleGestureDetector): Boolean {
            pinchFontSizeChanged = false
            pointerMoved = true
            scroller.forceFinished(true)
            return true
        }

        override fun onScale(detector: ScaleGestureDetector): Boolean {
            val nextSp = computePinchScaledFontSizeSp(
                currentFontSizeSp = fontSizeSp,
                scaleFactor = detector.scaleFactor,
                scaledDensity = resources.displayMetrics.scaledDensity
            ) ?: return false
            fontSizeSp = nextSp
            pinchFontSizeChanged = true
            updateFontMetrics()
            rebuildAllWraps()
            invalidate()
            return true
        }

        override fun onScaleEnd(detector: ScaleGestureDetector) {
            if (pinchFontSizeChanged) {
                EditorSettings.fontSizeSp = fontSizeSp
                EditorSettings.save(context)
                pinchFontSizeChanged = false
            }
        }
    }).apply {
        isQuickScaleEnabled = false
    }

    private val gestureDetector = GestureDetector(context, object : GestureDetector.SimpleOnGestureListener() {
        override fun onDown(e: MotionEvent): Boolean {
            scroller.forceFinished(true)
            return true
        }

        override fun onLongPress(e: MotionEvent) {
            if (!pointerMoved && !isMouseDragSelecting) {
                requestFocus()
                moveCursorToTouch(e.x, e.y, keepSelection = false)
                selectCurrentWord()
            }
        }

        override fun onScroll(e1: MotionEvent?, e2: MotionEvent, distanceX: Float, distanceY: Float): Boolean {
            if (isMouseDragSelecting) return true
            if (pointerMoved) {
                scrollByOffset(if (wordWrap) 0f else distanceX, distanceY)
            }
            return true
        }

        override fun onFling(e1: MotionEvent?, e2: MotionEvent, velocityX: Float, velocityY: Float): Boolean {
            if (!pointerMoved || isMouseDragSelecting) return false
            val vpH = max(0f, (height - paddingTop - paddingBottom).toFloat())
            val maxY = computeMaxScrollY(totalVisualLines, getLineHeight(), vpH, 300f).toInt()
            val maxX = if (wordWrap) 0 else max(0f, maxLinePixelWidth - width + getGutterWidth() + 200f).toInt()
            scroller.fling(
                scrollXOffset.toInt(), scrollYOffset.toInt(),
                if (wordWrap) 0 else (-velocityX).toInt(), (-velocityY).toInt(),
                0, maxX, 0, maxY
            )
            postInvalidateOnAnimation()
            return true
        }
    })

    init {
        isFocusable = true
        isFocusableInTouchMode = true
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            defaultFocusHighlightEnabled = false
        }
        foreground = null
        applyAllSettings()
        setOnDragListener { _, event ->
            when (event.action) {
                android.view.DragEvent.ACTION_DRAG_STARTED -> {
                    event.clipDescription?.hasMimeType(android.content.ClipDescription.MIMETYPE_TEXT_PLAIN) == true ||
                        event.clipDescription?.hasMimeType(android.content.ClipDescription.MIMETYPE_TEXT_HTML) == true
                }
                android.view.DragEvent.ACTION_DRAG_LOCATION -> {
                    moveCursorToTouch(event.x, event.y, keepSelection = false)
                    invalidate()
                    true
                }
                android.view.DragEvent.ACTION_DROP -> {
                    moveCursorToTouch(event.x, event.y, keepSelection = false)
                    val droppedText = event.clipData?.getItemAt(0)?.coerceToText(context)?.toString()
                    if (!droppedText.isNullOrEmpty()) {
                        insertOrReplaceText(droppedText, isComposing = false)
                    }
                    requestFocus()
                    invalidate()
                    true
                }
                else -> false
            }
        }
    }

    fun applyAllSettings() {
        val themes = EditorTheme.values()
        val targetTheme = themes[EditorSettings.themeIndex.coerceIn(0, themes.lastIndex)]
        fontSizeSp = EditorSettings.fontSizeSp.coerceIn(EditorSettings.MIN_FONT_SIZE_SP, EditorSettings.MAX_FONT_SIZE_SP)
        textSizePx = spToPx(fontSizeSp)
        lineSpacingMultiplier = EditorSettings.lineSpacing
        wordWrap = EditorSettings.wordWrap
        showLineNumbers = EditorSettings.showLineNumbers
        showWhitespace = EditorSettings.showWhitespace
        syntaxHighlight = EditorSettings.syntaxHighlight
        autoPairEnabled = EditorSettings.autoPairEnabled
        textPaint.typeface = EditorSettings.getTypeface()
        if (wordWrap) scrollXOffset = 0f

        refreshLanguageDetection()
        applyTheme(targetTheme)
        updateFontMetrics()
        rebuildAllWraps()
        invalidate()
    }

    fun refreshLanguageDetection() {
        val prev = detectedLang
        val override = activeTab?.syntaxLangOverride
        if (override != null) {
            detectedLang = override
        } else {
            val title = activeTab?.title ?: ""
            val firstLine = lines.firstOrNull { it.isNotBlank() } ?: ""
            detectedLang = SyntaxHighlighter.detectLanguage(title, firstLine)
        }
        if (prev != detectedLang) {
            onLanguageChanged?.invoke(detectedLang)
        }
    }

    fun getSyntaxLanguage(): SyntaxHighlighter.Lang = detectedLang

    fun setSyntaxLanguage(lang: SyntaxHighlighter.Lang?) {
        activeTab?.syntaxLangOverride = lang
        refreshLanguageDetection()
        invalidate()
    }

    fun bindTabSession(session: TabSession) {
        val hadComposing = composingStart >= 0
        saveToActiveTab()
        activeTab = session
        lines = session.lines
        if (lines.isEmpty()) lines.add("")
        detectedEncoding = session.encoding
        detectedHasBom = session.hasBom
        cursorLine = min(lines.size - 1, max(0, session.cursorLine))
        cursorCol = min(lines[cursorLine].length, max(0, session.cursorCol))
        scrollYOffset = session.scrollYOffset
        scrollXOffset = 0f
        bookmarks = session.bookmarks
        undoStack = session.undoStack
        redoStack = session.redoStack
        refreshLanguageDetection()
        if (detectedLang == SyntaxHighlighter.Lang.MARKDOWN &&
            MarkdownTemplateSyncEngine.readSyncMode(lines) == "daily"
        ) {
            MarkdownTemplateSyncEngine.syncDocument(
                lines = lines,
                lang = detectedLang,
                checklistLabels = currentChecklistGateLabels()
            )?.let { synced ->
                lines.clear()
                lines.addAll(synced)
            }
        }
        cancelPendingTemplateSync()
        lastEditedSyncDirection = MarkdownTemplateSyncEngine.SyncDirection.BOTTOM_TO_TOP
        lastEditedSyncLine = -1
        dismissSlashSession()
        clearSelection()
        clearComposing()
        composingUndoTracker.reset()
        imeHasUnflushedText = false
        rebuildAllWraps()
        if (hadComposing) {
            (context.getSystemService(Context.INPUT_METHOD_SERVICE) as? InputMethodManager)?.restartInput(this)
        } else {
            syncImeSelection()
        }
        invalidate()
    }

    fun saveToActiveTab() {
        activeTab?.let { tab ->
            tab.encoding = detectedEncoding
            tab.hasBom = detectedHasBom
            tab.cursorLine = cursorLine
            tab.cursorCol = cursorCol
            tab.scrollYOffset = scrollYOffset
        }
    }

    private fun markModified() {
        activeTab?.let {
            it.editRevision++
            if (!it.isModified) {
                it.isModified = true
                onModifiedChanged?.invoke(true)
            }
        }
    }

    private fun getLineHeight(): Float = textSizePx * lineSpacingMultiplier

    private fun dpToPxF(dp: Float): Float = dp * resources.displayMetrics.density

    private fun getRightPaddingPx(): Float = dpToPxF(CONTENT_HORIZONTAL_PADDING_DP.toFloat())

    private fun getGutterMetrics(): GutterMetrics {
        val digitsWidth = if (showLineNumbers) {
            val digits = max(3, lines.size.toString().length)
            gutterPaint.measureText("0".repeat(digits))
        } else 0f
        return computeGutterMetricsPx(
            density = resources.displayMetrics.density,
            showLineNumbers = showLineNumbers,
            digitsWidthPx = digitsWidth
        )
    }

    private fun getGutterWidth(): Float = getGutterMetrics().gutterWidthPx

    private fun spToPx(sp: Float): Float = sp * resources.displayMetrics.scaledDensity

    private fun updateFontMetrics() {
        textSizePx = spToPx(fontSizeSp)
        textPaint.textSize = textSizePx
        whitespacePaint.textSize = textSizePx * 0.72f
        gutterPaint.textSize = textSizePx * 0.78f
    }

    fun applyTheme(theme: EditorTheme) {
        currentTheme = theme
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            defaultFocusHighlightEnabled = false
        }
        foreground = null
        setBackgroundColor(resolveEditorBackgroundColor(theme, isFocused))
        textPaint.color = theme.text
        whitespacePaint.color = theme.gutterText
        whitespacePaint.alpha = 130
        gutterPaint.color = if (theme == EditorTheme.EINK) theme.gutterText else EditorTheme.applyMutedAlpha(theme.gutterText, 196)
        bookmarkPaint.color = theme.accent
        dividerPaint.strokeWidth = dpToPxF(GUTTER_DIVIDER_WIDTH_DP.toFloat()).coerceAtLeast(1f)
        dividerPaint.color = resolveMinimalGutterDividerColor(theme)
        cursorPaint.color = theme.accent
        invalidate()
    }

    override fun onWindowFocusChanged(hasWindowFocus: Boolean) {
        super.onWindowFocusChanged(hasWindowFocus)
        if (!hasWindowFocus) {
            isHardwareShiftPressed = false
        }
    }

    override fun onFocusChanged(gainFocus: Boolean, direction: Int, previouslyFocusedRect: Rect?) {
        super.onFocusChanged(gainFocus, direction, previouslyFocusedRect)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            defaultFocusHighlightEnabled = false
        }
        foreground = null
        setBackgroundColor(resolveEditorBackgroundColor(currentTheme, gainFocus))
        invalidate()
    }

    fun cycleTheme(): EditorTheme {
        val values = EditorTheme.values()
        val nextIdx = (currentTheme.ordinal + 1) % values.size
        EditorSettings.themeIndex = nextIdx
        EditorSettings.save(context)
        val next = values[nextIdx]
        applyTheme(next)
        return next
    }

    fun changeFontSize(deltaSp: Float) {
        fontSizeSp = (fontSizeSp + deltaSp).coerceIn(EditorSettings.MIN_FONT_SIZE_SP, EditorSettings.MAX_FONT_SIZE_SP)
        EditorSettings.fontSizeSp = fontSizeSp
        EditorSettings.save(context)
        updateFontMetrics()
        rebuildAllWraps()
        ensureCursorVisible()
        invalidate()
    }

    fun resetFontSize() {
        fontSizeSp = EditorSettings.DEFAULT_FONT_SIZE_SP
        EditorSettings.fontSizeSp = fontSizeSp
        EditorSettings.save(context)
        updateFontMetrics()
        rebuildAllWraps()
        ensureCursorVisible()
        invalidate()
    }

    fun toggleLineNumbers(): Boolean {
        showLineNumbers = !showLineNumbers
        EditorSettings.showLineNumbers = showLineNumbers
        EditorSettings.save(context)
        rebuildAllWraps()
        invalidate()
        return showLineNumbers
    }

    fun toggleSelectionMode(): Boolean {
        isSelectionMode = !isSelectionMode
        if (isSelectionMode && !hasSelection()) {
            selAnchorLine = cursorLine
            selAnchorCol = cursorCol
        }
        notifyStatus()
        invalidate()
        return isSelectionMode
    }

    fun toggleBookmarkAt(lineIdx: Int = cursorLine): Boolean {
        if (lineIdx < 0 || lineIdx >= lines.size) return false
        val added = if (bookmarks.contains(lineIdx)) {
            bookmarks.remove(lineIdx)
            false
        } else {
            bookmarks.add(lineIdx)
            true
        }
        invalidate()
        return added
    }

    fun getBookmarksSorted(): List<Int> = bookmarks.filter { it in lines.indices }.sorted()

    fun getLinePreview(lineIdx: Int): String =
        lines.getOrNull(lineIdx)?.trim()?.take(40)?.ifEmpty { context.getString(R.string.editor_empty_line) } ?: ""

    override fun onSizeChanged(w: Int, h: Int, oldw: Int, oldh: Int) {
        super.onSizeChanged(w, h, oldw, oldh)
        if (w > 0 && w != oldw) rebuildAllWraps()
        if (w > 0 && h > 0 && (w != oldw || h != oldh)) {
            clampScroll()
            invalidate()
        }
    }

    override fun onDetachedFromWindow() {
        cancelPendingTemplateSync()
        super.onDetachedFromWindow()
    }

    private fun clampScroll() {
        val vpH = max(0f, (height - paddingTop - paddingBottom).toFloat())
        val maxY = computeMaxScrollY(totalVisualLines, getLineHeight(), vpH, 300f)
        scrollYOffset = min(maxY, max(0f, scrollYOffset))
        if (wordWrap) {
            scrollXOffset = 0f
        } else {
            val maxX = max(0f, maxLinePixelWidth - width + getGutterWidth() + 200f)
            scrollXOffset = min(maxX, max(0f, scrollXOffset))
        }
    }

    private fun computeWrapForLine(text: String, availWidth: Float): IntArray {
        if (!wordWrap) {
            return intArrayOf(0, text.length)
        }
        if (text.isEmpty() || availWidth <= 0f) return intArrayOf(0, 0)
        val temp = IntArray(max(8, (text.length / 10) * 2 + 4))
        var count = 0
        var start = 0
        var buf = temp
        while (start < text.length) {
            val n = textPaint.breakText(text, start, text.length, true, availWidth, null)
            val end = if (n <= 0) start + 1 else start + n
            if (count + 2 > buf.size) {
                buf = buf.copyOf(buf.size * 2)
            }
            buf[count++] = start
            buf[count++] = end
            start = end
        }
        return buf.copyOf(count)
    }

    private fun rebuildAllWraps() {
        val availWidth = max(120f, width - getGutterWidth() - getRightPaddingPx())
        cachedAvailWidth = availWidth
        lineWrapCache.clear()
        maxLinePixelWidth = 600f
        if (lines.size > LAZY_WRAP_THRESHOLD) {
            lazyWrapMode = true
            val n = lines.size
            if (prefixCounts.size < n + 1) {
                prefixCounts = IntArray(n + 1)
            }
            prefixCounts[0] = 0
            for (i in 0 until n) {
                lineWrapCache.add(null)
                prefixCounts[i + 1] = i + 1
            }
            prefixValidCount = n
            totalVisualLines = n
            val lh = getLineHeight()
            val firstVis = max(0, (scrollYOffset / lh).toInt())
            val visCount = max(32, (height / lh).toInt() + 16)
            ensureViewportWrapsComputed(firstVis - 8, firstVis + visCount)
            if (cursorLine in lines.indices) {
                ensureViewportWrapsComputed(cursorLine - 8, cursorLine + 8)
            }
        } else {
            lazyWrapMode = false
            for (i in lines.indices) {
                val l = lines[i]
                lineWrapCache.add(computeWrapForLine(l, availWidth))
                if (!wordWrap && l.isNotEmpty()) {
                    val w = textPaint.measureText(l)
                    if (w > maxLinePixelWidth) maxLinePixelWidth = w
                }
            }
            prefixValidCount = 0
            ensurePrefixUpTo(lines.size)
        }
        notifyStatus()
    }

    private fun ensureLineWrapComputed(lineIdx: Int): IntArray {
        val existing = lineWrapCache[lineIdx]
        if (existing != null) return existing
        val l = lines[lineIdx]
        val computed = computeWrapForLine(l, cachedAvailWidth)
        lineWrapCache[lineIdx] = computed
        if (!wordWrap && l.isNotEmpty()) {
            val w = textPaint.measureText(l)
            if (w > maxLinePixelWidth) maxLinePixelWidth = w
        }
        val subLines = max(1, computed.size / 2)
        val oldSubLines = prefixCounts[lineIdx + 1] - prefixCounts[lineIdx]
        if (subLines != oldSubLines) {
            val delta = subLines - oldSubLines
            for (k in (lineIdx + 1)..lines.size) {
                prefixCounts[k] += delta
            }
            totalVisualLines = prefixCounts[lines.size]
        }
        return computed
    }

    private fun ensureViewportWrapsComputed(startLine: Int, endLine: Int) {
        if (!lazyWrapMode || lines.isEmpty()) return
        val from = max(0, startLine)
        val to = min(lines.lastIndex, endLine)
        if (from > to) return
        var firstChanged = -1
        for (i in from..to) {
            if (lineWrapCache[i] == null) {
                val l = lines[i]
                lineWrapCache[i] = computeWrapForLine(l, cachedAvailWidth)
                if (!wordWrap && l.isNotEmpty()) {
                    val w = textPaint.measureText(l)
                    if (w > maxLinePixelWidth) maxLinePixelWidth = w
                }
                if (firstChanged < 0) firstChanged = i
            }
        }
        if (firstChanged >= 0) {
            prefixValidCount = firstChanged
            ensurePrefixUpTo(lines.size)
        }
    }

    private fun updateSingleLineWrap(lineIdx: Int) {
        val availWidth = max(120f, width - getGutterWidth() - getRightPaddingPx())
        cachedAvailWidth = availWidth
        val l = lines[lineIdx]
        lineWrapCache[lineIdx] = computeWrapForLine(l, availWidth)
        if (!wordWrap) {
            val w = textPaint.measureText(l)
            if (w > maxLinePixelWidth) maxLinePixelWidth = w
        }
        if (prefixValidCount > lineIdx) prefixValidCount = lineIdx
        ensurePrefixUpTo(lines.size)
    }

    private fun invalidateWrapsFrom(lineIdx: Int) {
        if (prefixValidCount > lineIdx) prefixValidCount = lineIdx
        ensurePrefixUpTo(lines.size)
    }

    private fun ensurePrefixUpTo(targetExclusive: Int) {
        val n = lines.size
        if (prefixCounts.size < n + 1) {
            prefixCounts = prefixCounts.copyOf(max(n + 1, prefixCounts.size * 2 + 16))
        }
        if (prefixValidCount == 0) prefixCounts[0] = 0
        val limit = min(n, targetExclusive)
        for (i in prefixValidCount until limit) {
            val cached = lineWrapCache[i]
            val subLines = if (cached != null) max(1, cached.size / 2) else 1
            prefixCounts[i + 1] = prefixCounts[i] + subLines
        }
        if (limit > prefixValidCount) prefixValidCount = limit
        if (prefixValidCount == n) totalVisualLines = prefixCounts[n]
    }

    private fun visualToLogical(vIdx: Int): Pair<Int, Int> {
        if (lines.isEmpty()) return 0 to 0
        var low = 0
        var high = lines.size - 1
        while (low <= high) {
            val mid = (low + high) ushr 1
            val startV = prefixCounts[mid]
            val endV = prefixCounts[mid + 1]
            if (vIdx < startV) high = mid - 1
            else if (vIdx >= endV) low = mid + 1
            else return mid to (vIdx - startV)
        }
        val last = lines.size - 1
        val lastWrap = ensureLineWrapComputed(last)
        return last to max(0, (lastWrap.size / 2) - 1)
    }

    private fun logicalToVisual(lIdx: Int, col: Int): Int {
        if (lines.isEmpty()) return 0
        val safeLine = min(lines.size - 1, max(0, lIdx))
        val wraps = ensureLineWrapComputed(safeLine)
        val subCount = max(1, wraps.size / 2)
        for (s in 0 until subCount) {
            val sEnd = wraps[s * 2 + 1]
            if (col <= sEnd || s == subCount - 1) return prefixCounts[safeLine] + s
        }
        return prefixCounts[safeLine]
    }

    fun loadFromStreamIntoSession(
        session: TabSession,
        inputStream: InputStream,
        forcedCharset: Charset? = null
    ) {
        Companion.loadFromStreamIntoSession(
            session = session,
            inputStream = inputStream,
            forcedCharset = forcedCharset,
            defaultEncodingName = EditorSettings.defaultEncoding
        )
    }

    fun getAllTextSequence(): Sequence<String> = lines.asSequence()
    fun getTotalLines(): Int = lines.size

    fun getDocumentStatsData(): DocumentStats {
        return computeDocumentStats(
            lines = lines,
            selectedText = getSelectedText(),
            visualLineCount = totalVisualLines,
            bookmarkCount = bookmarks.size
        )
    }

    fun getDocumentStats(): String {
        val stats = getDocumentStatsData()
        return context.getString(
            R.string.editor_stats_summary,
            stats.lineCount,
            stats.visualLineCount,
            stats.wordCount,
            stats.totalCharsWithSpaces,
            stats.totalCharsWithoutSpaces,
            stats.selectedChars,
            stats.bookmarkCount,
            "${detectedEncoding.name()}${if (detectedHasBom) " (BOM)" else ""}",
            if (EditorSettings.useCrLf) "CRLF (\\r\\n)" else "LF (\\n)",
            if (syntaxHighlight) detectedLang.name else "OFF"
        )
    }

    fun goToLineAndCol(targetLineOneBased: Int, targetColOneBased: Int = 1) {
        if (lines.isEmpty()) return
        dismissSlashSession()
        val prevLine = cursorLine
        val prevCol = cursorCol
        val (hadComposing, hadUnflushed) = finishComposingBeforeCursorMove()
        clearSelection()
        cursorLine = min(lines.size - 1, max(0, targetLineOneBased - 1))
        cursorCol = min(lines[cursorLine].length, max(0, targetColOneBased - 1))
        maybeSyncOnCursorLeave(prevLine, prevCol)
        ensureCursorVisible()
        syncImeAfterCursorMove(prevLine, prevCol, hadComposing, hadUnflushed, isPointerOrExplicitMove = true)
        notifyStatus()
        invalidate()
    }

    fun isValidRegex(query: String): Boolean {
        return try {
            Regex(query)
            true
        } catch (_: Exception) {
            false
        }
    }

    fun findNext(query: String, useRegex: Boolean = false, ignoreCase: Boolean = true): Boolean {
        if (query.isEmpty() || lines.isEmpty()) return false
        val regex = if (useRegex) (buildCompiledRegex(query, ignoreCase) ?: return false) else null

        for (offset in 0 until lines.size) {
            val idx = (cursorLine + offset) % lines.size
            val startSearch = if (offset == 0) min(lines[idx].length, cursorCol) else 0
            val lineText = lines[idx]

            if (regex != null) {
                val match = regex.find(lineText, startSearch)
                if (match != null) {
                    val mStart = match.range.first
                    val mEnd = match.range.last + 1
                    if (offset == 0 && mStart == mEnd && mStart == cursorCol) {
                        if (cursorCol < lineText.length) {
                            val nextMatch = regex.find(lineText, cursorCol + 1)
                            if (nextMatch != null) {
                                selAnchorLine = idx
                                selAnchorCol = nextMatch.range.first
                                cursorLine = idx
                                cursorCol = nextMatch.range.last + 1
                                clearComposing()
                                ensureCursorVisible()
                                notifyStatus()
                                invalidate()
                                return true
                            }
                        }
                        continue
                    }
                    selAnchorLine = idx
                    selAnchorCol = mStart
                    cursorLine = idx
                    cursorCol = mEnd
                    clearComposing()
                    ensureCursorVisible()
                    notifyStatus()
                    invalidate()
                    return true
                }
            } else {
                val found = lineText.indexOf(query, startSearch, ignoreCase = ignoreCase)
                if (found >= 0) {
                    selAnchorLine = idx
                    selAnchorCol = found
                    cursorLine = idx
                    cursorCol = found + query.length
                    clearComposing()
                    ensureCursorVisible()
                    notifyStatus()
                    invalidate()
                    return true
                }
            }
        }
        return false
    }

    fun findPrevious(query: String, useRegex: Boolean = false, ignoreCase: Boolean = true): Boolean {
        if (query.isEmpty() || lines.isEmpty()) return false
        val regex = if (useRegex) (buildCompiledRegex(query, ignoreCase) ?: return false) else null
        val normSel = getNormalizedSelection()
        val anchorLine = normSel?.first?.first ?: cursorLine
        val anchorCol = normSel?.first?.second ?: cursorCol

        for (offset in 0..lines.size) {
            val idx = ((anchorLine - offset) % lines.size + lines.size) % lines.size
            val lineText = lines[idx]
            val endLimit = if (offset == 0) min(lineText.length, anchorCol) else lineText.length

            if (regex != null) {
                val matches = regex.findAll(lineText.substring(0, endLimit)).toList()
                val lastMatch = matches.lastOrNull()
                if (lastMatch != null) {
                    selAnchorLine = idx
                    selAnchorCol = lastMatch.range.first
                    cursorLine = idx
                    cursorCol = lastMatch.range.last + 1
                    clearComposing()
                    ensureCursorVisible()
                    notifyStatus()
                    invalidate()
                    return true
                }
            } else {
                val searchFrom = endLimit - query.length
                if (searchFrom >= 0) {
                    val found = lineText.lastIndexOf(query, searchFrom, ignoreCase = ignoreCase)
                    if (found >= 0) {
                        selAnchorLine = idx
                        selAnchorCol = found
                        cursorLine = idx
                        cursorCol = found + query.length
                        clearComposing()
                        ensureCursorVisible()
                        notifyStatus()
                        invalidate()
                        return true
                    }
                }
            }
        }
        return false
    }

    fun replaceCurrent(query: String, replacement: String, useRegex: Boolean = false, ignoreCase: Boolean = true): Boolean {
        if (query.isEmpty()) return false
        if (hasSelection()) {
            val selected = getSelectedText()
            if (useRegex) {
                val regex = buildCompiledRegex(query, ignoreCase) ?: return false
                val entireMatch = regex.matchEntire(selected)
                if (entireMatch != null) {
                    val replacedText = try {
                        regex.replace(selected, replacement)
                    } catch (_: Exception) {
                        replacement
                    }
                    insertOrReplaceText(replacedText, isComposing = false)
                    return findNext(query, useRegex = true, ignoreCase = ignoreCase)
                }
            } else if (selected.equals(query, ignoreCase = ignoreCase)) {
                insertOrReplaceText(replacement, isComposing = false)
                return findNext(query, useRegex = false, ignoreCase = ignoreCase)
            }
        }
        return findNext(query, useRegex = useRegex, ignoreCase = ignoreCase)
    }

    fun replaceAll(query: String, replacement: String, useRegex: Boolean = false, ignoreCase: Boolean = true): Int {
        if (query.isEmpty() || lines.isEmpty()) return 0
        val flushed = finalizeComposingBeforeExternalEdit()
        val result = applyReplaceAllInPlace(lines, query, replacement, useRegex, ignoreCase, cursorLine, cursorCol)
        if (result.count > 0) {
            val prevLine = cursorLine
            val prevCol = cursorCol
            cursorLine = result.clampedLine
            cursorCol = result.clampedCol
            pushUndo(EditRecord(0, result.oldLines, ArrayList(lines), prevLine, prevCol, cursorLine, cursorCol))
            clearSelection()
            clearComposing()
            composingUndoTracker.reset()
            clearImeEditable()
            imeHasUnflushedText = false
            rebuildAllWraps()
            markModified()
            if (flushed) syncImeAfterComposingFlush() else syncImeSelection()
            notifyStatus()
            invalidate()
        } else if (flushed) {
            syncImeAfterComposingFlush()
        }
        return result.count
    }

    fun filterLines(
        pattern: String,
        useRegex: Boolean = false,
        ignoreCase: Boolean = true,
        invertMatch: Boolean = false
    ): List<Pair<Int, String>> {
        if (pattern.isEmpty() || lines.isEmpty()) return emptyList()
        val regex = if (useRegex) (buildCompiledRegex(pattern, ignoreCase) ?: return emptyList()) else null
        val result = ArrayList<Pair<Int, String>>()
        for (i in lines.indices) {
            val text = lines[i]
            val matched = if (regex != null) {
                regex.containsMatchIn(text)
            } else {
                text.contains(pattern, ignoreCase = ignoreCase)
            }
            val include = if (invertMatch) !matched else matched
            if (include) {
                result.add(i to text)
            }
        }
        return result
    }

    fun hasSelection(): Boolean =
        selAnchorLine >= 0 && selAnchorCol >= 0 && (selAnchorLine != cursorLine || selAnchorCol != cursorCol)

    fun clearSelection() {
        selAnchorLine = -1
        selAnchorCol = -1
        isSelectionMode = false
    }

    fun clearSelectionAndNotify() {
        dismissSlashSession()
        clearSelection()
        clearComposing()
        notifyStatus()
        invalidate()
    }

    private fun getNormalizedSelection(): Pair<Pair<Int, Int>, Pair<Int, Int>>? {
        if (!hasSelection()) return null
        val a = selAnchorLine to selAnchorCol
        val b = cursorLine to cursorCol
        return if (a.first < b.first || (a.first == b.first && a.second <= b.second)) a to b else b to a
    }

    fun selectAll() {
        if (lines.isEmpty()) return
        selAnchorLine = 0
        selAnchorCol = 0
        cursorLine = lines.size - 1
        cursorCol = lines[cursorLine].length
        clearComposing()
        notifyStatus()
        invalidate()
    }

    fun selectCurrentWord() {
        val line = lines.getOrNull(cursorLine) ?: return
        if (line.isEmpty()) return
        val pos = min(cursorCol, line.length - 1)
        var start = pos
        var end = pos + 1
        while (start > 0 && !line[start - 1].isWhitespace()) start--
        while (end < line.length && !line[end].isWhitespace()) end++
        selAnchorLine = cursorLine
        selAnchorCol = start
        cursorCol = end
        notifyStatus()
        invalidate()
    }

    fun getSelectedText(): String {
        val norm = getNormalizedSelection() ?: return ""
        val (start, end) = norm
        if (start.first == end.first) return lines[start.first].substring(start.second, end.second)
        val sb = StringBuilder()
        sb.append(lines[start.first].substring(start.second)).append('\n')
        for (l in start.first + 1 until end.first) sb.append(lines[l]).append('\n')
        sb.append(lines[end.first].substring(0, end.second))
        return sb.toString()
    }

    fun copySelection(): Boolean {
        val text = getSelectedText()
        if (text.isEmpty()) return false
        val cm = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
        cm.setPrimaryClip(ClipData.newPlainText("TextEdit", text))
        return true
    }

    fun cutSelection(): Boolean {
        if (!copySelection()) return false
        deleteSelectionInternal()
        return true
    }

    fun pasteClipboard(): Boolean {
        val cm = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
        val clip = cm.primaryClip ?: return false
        if (clip.itemCount == 0) return false
        val pasteText = clip.getItemAt(0).coerceToText(context)?.toString() ?: return false
        insertOrReplaceText(pasteText, isComposing = false)
        return true
    }

    private fun deleteSelectionInternal() {
        val norm = getNormalizedSelection() ?: return
        val (start, end) = norm
        val oldSlice = lines.subList(start.first, end.first + 1).toList()
        val merged = lines[start.first].substring(0, start.second) + lines[end.first].substring(end.second)

        for (i in end.first downTo start.first + 1) {
            lines.removeAt(i)
            lineWrapCache.removeAt(i)
        }
        lines[start.first] = merged
        updateSingleLineWrap(start.first)
        invalidateWrapsFrom(start.first)

        pushUndo(EditRecord(start.first, oldSlice, listOf(merged), cursorLine, cursorCol, start.first, start.second))
        cursorLine = start.first
        cursorCol = start.second
        clearSelection()
        clearComposing()
        composingUndoTracker.reset()
        imeHasUnflushedText = false
        markModified()
        if (composingStart < 0 && detectedLang == SyntaxHighlighter.Lang.MARKDOWN) {
            recordLastEditedSyncRegion(cursorLine)
            scheduleMarkdownTemplateSync(cursorLine)
        }
        ensureCursorVisible()
        syncImeSelection()
        notifyStatus()
        invalidate()
    }

    private fun pushUndo(record: EditRecord) {
        if (isRestoringHistory) return
        if (undoStack.size >= 100) undoStack.removeFirst()
        undoStack.addLast(record)
        redoStack.clear()
    }

    fun undo(): Boolean {
        cancelPendingTemplateSync()
        val rec = undoStack.removeLastOrNull() ?: return false
        dismissSlashSession()
        isRestoringHistory = true
        applyEditRecord(rec.startLine, rec.newLines.size, rec.oldLines, rec.prevCursorLine, rec.prevCursorCol)
        if (rec.prevSelAnchorLine in lines.indices) {
            selAnchorLine = rec.prevSelAnchorLine
            selAnchorCol = rec.prevSelAnchorCol.coerceIn(0, lines[rec.prevSelAnchorLine].length)
            notifyStatus()
            invalidate()
        }
        redoStack.addLast(rec)
        isRestoringHistory = false
        return true
    }

    fun redo(): Boolean {
        cancelPendingTemplateSync()
        val rec = redoStack.removeLastOrNull() ?: return false
        dismissSlashSession()
        isRestoringHistory = true
        applyEditRecord(rec.startLine, rec.oldLines.size, rec.newLines, rec.afterCursorLine, rec.afterCursorCol)
        undoStack.addLast(rec)
        isRestoringHistory = false
        return true
    }

    private fun applyEditRecord(startLine: Int, removeCount: Int, insertLines: List<String>, targetLine: Int, targetCol: Int) {
        val hadComposing = composingStart >= 0
        val availWidth = max(120f, width - getGutterWidth() - getRightPaddingPx())
        for (i in 0 until removeCount) {
            if (startLine < lines.size) {
                lines.removeAt(startLine)
                lineWrapCache.removeAt(startLine)
            }
        }
        for (i in insertLines.indices) {
            val l = insertLines[i]
            lines.add(startLine + i, l)
            lineWrapCache.add(startLine + i, computeWrapForLine(l, availWidth))
        }
        if (lines.isEmpty()) {
            lines.add("")
            lineWrapCache.add(intArrayOf(0, 0))
        }
        invalidateWrapsFrom(startLine)
        clearSelection()
        clearComposing()
        composingUndoTracker.reset()
        imeHasUnflushedText = false
        cursorLine = min(lines.size - 1, max(0, targetLine))
        cursorCol = min(lines[cursorLine].length, max(0, targetCol))
        ensureCursorVisible()
        if (hadComposing) {
            (context.getSystemService(Context.INPUT_METHOD_SERVICE) as? InputMethodManager)?.restartInput(this)
        } else {
            syncImeSelection()
        }
        notifyStatus()
        invalidate()
    }

    private fun finishComposingBeforeCursorMove(): Pair<Boolean, Boolean> {
        val hadComposing = composingStart >= 0
        val hadUnflushed = imeHasUnflushedText
        if (hadComposing) {
            val current = lines.getOrNull(cursorLine) ?: ""
            cursorCol = if (composingEnd in composingStart..current.length) {
                composingEnd
            } else {
                cursorCol.coerceIn(0, current.length)
            }
            clearComposing()
            val imm = context.getSystemService(Context.INPUT_METHOD_SERVICE) as? InputMethodManager
            imm?.updateSelection(this, cursorCol, cursorCol, -1, -1)
        } else {
            clearImeEditable()
        }
        imeHasUnflushedText = false
        return hadComposing to hadUnflushed
    }

    private fun syncImeAfterCursorMove(
        prevLine: Int,
        prevCol: Int,
        hadComposing: Boolean,
        hadUnflushed: Boolean,
        isPointerOrExplicitMove: Boolean
    ) {
        val decision = resolveCursorMoveImeSync(
            prevLine = prevLine,
            prevCol = prevCol,
            newLine = cursorLine,
            newCol = cursorCol,
            hadComposing = hadComposing,
            hadUnflushedText = hadUnflushed,
            isPointerOrExplicitMove = isPointerOrExplicitMove
        )
        if (decision.shouldRestartInput) {
            val imm = context.getSystemService(Context.INPUT_METHOD_SERVICE) as? InputMethodManager
            if (imm != null) {
                val normSel = getNormalizedSelection()
                val selStart: Int
                val selEnd: Int
                if (normSel != null && normSel.first.first == cursorLine && normSel.second.first == cursorLine) {
                    selStart = normSel.first.second
                    selEnd = normSel.second.second
                } else {
                    selStart = cursorCol
                    selEnd = cursorCol
                }
                pendingImeRestartInput = false
                pendingImeSelectionSync = false
                imm.updateSelection(this, selStart, selEnd, -1, -1)
                imm.restartInput(this)
            }
        } else if (decision.shouldUpdateSelection) {
            syncImeSelection()
        }
    }

    private fun moveCursorToTouch(x: Float, y: Float, keepSelection: Boolean, isDragMove: Boolean = false) {
        if (lines.isEmpty()) return
        if (totalVisualLines <= 0) rebuildAllWraps()
        if (totalVisualLines <= 0) return

        dismissSlashSession()
        val prevLine = cursorLine
        val prevCol = cursorCol
        val (hadComposing, hadUnflushed) = finishComposingBeforeCursorMove()
        if (keepSelection) {
            if (selAnchorLine < 0) {
                selAnchorLine = cursorLine
                selAnchorCol = cursorCol
            }
        } else {
            clearSelection()
        }

        val lh = getLineHeight()
        val vIdx = min(totalVisualLines - 1, max(0, ((y + scrollYOffset) / lh).toInt()))
        val (lIdx, subIdx) = visualToLogical(vIdx)
        cursorLine = lIdx

        val wraps = ensureLineWrapComputed(lIdx)
        val sStart = wraps[subIdx * 2]
        val sEnd = wraps[subIdx * 2 + 1]
        val textX = max(0f, x - getGutterWidth() + scrollXOffset)
        val sub = lines[lIdx].substring(sStart, sEnd)
        val rawOffset = textPaint.breakText(sub, true, textX, null)
        val snappedOffset = if (rawOffset < sub.length) {
            val wBefore = textPaint.measureText(sub, 0, rawOffset)
            val wChar = textPaint.measureText(sub, rawOffset, rawOffset + 1)
            if (textX - wBefore > wChar * 0.5f) rawOffset + 1 else rawOffset
        } else {
            rawOffset
        }
        cursorCol = min(lines[lIdx].length, sStart + snappedOffset)
        if (!isDragMove) {
            maybeSyncOnCursorLeave(prevLine, prevCol)
        }
        saveToActiveTab()
        if (isDragMove) {
            syncImeSelection()
        } else {
            syncImeAfterCursorMove(prevLine, prevCol, hadComposing, hadUnflushed, isPointerOrExplicitMove = true)
        }
        notifyStatus()
        invalidate()
    }

    fun showKeyboard() {
        val imm = context.getSystemService(Context.INPUT_METHOD_SERVICE) as? InputMethodManager
        imm?.showSoftInput(this, InputMethodManager.SHOW_IMPLICIT)
    }

    private fun ensureCursorVisible() {
        scroller.forceFinished(true)
        val lh = getLineHeight()
        val vIdx = logicalToVisual(cursorLine, cursorCol)
        val cursorY = vIdx * lh
        val vpH = max(0f, (height - paddingTop - paddingBottom).toFloat())
        scrollYOffset = computeVisibleScrollY(
            currentScrollY = scrollYOffset,
            cursorTopY = cursorY,
            lineHeight = lh,
            viewportHeight = vpH,
            totalVisualLines = totalVisualLines
        )
        if (!wordWrap) {
            val line = lines.getOrNull(cursorLine) ?: ""
            val cursorX = textPaint.measureText(line.substring(0, min(cursorCol, line.length)))
            val viewW = max(100f, width - getGutterWidth() - 40f)
            if (cursorX < scrollXOffset) scrollXOffset = max(0f, cursorX - 60f)
            else if (cursorX > scrollXOffset + viewW) scrollXOffset = cursorX - viewW + 60f
        }
    }

    private fun notifyStatus() {
        onStatusChanged?.invoke(cursorLine + 1, lines.size, cursorCol + 1, hasSelection())
    }

    private fun clearImeEditable() {
        BaseInputConnection.removeComposingSpans(imeEditable)
        if (imeEditable.isNotEmpty()) {
            imeEditable.clear()
        }
    }

    fun isSlashSessionActive(): Boolean = slashSessionActive

    fun dismissSlashSession() {
        if (!slashSessionActive && slashSessionLine < 0 && slashSessionStartCol < 0) return
        slashSessionActive = false
        slashSessionLine = -1
        slashSessionStartCol = -1
        onSlashSessionChanged?.invoke(null)
    }

    private fun computeCursorWindowCoordinates(): Triple<Float, Float, Float> {
        val lh = getLineHeight()
        val vIdx = logicalToVisual(cursorLine, cursorCol)
        val lineText = lines.getOrNull(cursorLine) ?: ""
        val wraps = ensureLineWrapComputed(cursorLine)
        var sStart = 0
        for (k in 0 until wraps.size / 2) {
            val ws = wraps[k * 2]
            val we = wraps[k * 2 + 1]
            if (cursorCol in ws..we) {
                sStart = ws
                break
            }
        }
        val safeEnd = cursorCol.coerceIn(sStart, lineText.length)
        val localX = getGutterWidth() - scrollXOffset + textPaint.measureText(lineText.substring(sStart, safeEnd))
        val localY = vIdx * lh - scrollYOffset
        val loc = IntArray(2)
        getLocationInWindow(loc)
        return Triple(loc[0] + localX, loc[1] + localY, lh)
    }

    private fun refreshSlashSessionAfterEdit() {
        if (lines.isEmpty() || hasSelection() || detectedLang == SyntaxHighlighter.Lang.PLAIN) {
            dismissSlashSession()
            return
        }
        val lineText = lines.getOrNull(cursorLine) ?: ""
        val match = SlashCommandProvider.detectActiveSlashToken(lineText, cursorCol, detectedLang)
        if (match == null || SlashCommandProvider.filterCommands(detectedLang, match.query).isEmpty()) {
            dismissSlashSession()
            return
        }
        slashSessionActive = true
        slashSessionLine = cursorLine
        slashSessionStartCol = match.slashCol
        val (wx, wy, lh) = computeCursorWindowCoordinates()
        onSlashSessionChanged?.invoke(
            SlashSessionState(
                line = cursorLine,
                slashCol = match.slashCol,
                query = match.query,
                lang = detectedLang,
                cursorX = wx,
                cursorY = wy,
                lineHeight = lh
            )
        )
    }

    fun applySlashCommand(command: SlashCommand): Boolean {
        if (!slashSessionActive || slashSessionLine !in lines.indices) {
            dismissSlashSession()
            return false
        }
        val flushed = finalizeComposingBeforeExternalEdit()
        val record = SlashCommandProvider.buildSlashCommandEditRecord(
            lines = lines,
            lineIndex = slashSessionLine,
            slashCol = slashSessionStartCol,
            cursorCol = cursorCol,
            command = command
        )
        dismissSlashSession()
        pushUndo(record)
        applyEditRecord(
            startLine = record.startLine,
            removeCount = record.oldLines.size,
            insertLines = record.newLines,
            targetLine = record.afterCursorLine,
            targetCol = record.afterCursorCol
        )
        markModified()
        if (record.startLine == 0) refreshLanguageDetection()
        ensureCursorVisible()
        if (flushed) syncImeAfterComposingFlush() else syncImeSelection()
        notifyStatus()
        invalidate()
        return true
    }

    fun clearComposing() {
        composingStart = -1
        composingEnd = -1
        clearImeEditable()
    }

    private fun finalizeComposingBeforeExternalEdit(): Boolean {
        if (composingStart < 0) return false
        val current = lines.getOrNull(cursorLine) ?: ""
        cursorCol = if (composingEnd in composingStart..current.length) {
            composingEnd
        } else {
            cursorCol.coerceIn(0, current.length)
        }
        composingUndoTracker.consumeForEditRecord(cursorLine, current, cursorCol)?.let { pushUndo(it) }
        clearComposing()
        imeHasUnflushedText = false
        clearImeEditable()
        return true
    }

    fun insertSymbolFromQuickBar(symbol: String) {
        val flushed = finalizeComposingBeforeExternalEdit()
        insertOrReplaceText(symbol, isComposing = false)
        if (flushed) {
            syncImeAfterComposingFlush()
        }
    }

    fun insertPairSymbol(open: String, close: String) {
        if (lines.isEmpty()) {
            lines.add("")
            lineWrapCache.add(intArrayOf(0, 0))
        }
        val flushed = finalizeComposingBeforeExternalEdit()
        val record = buildPairSymbolEditRecord(
            lines = lines,
            anchorLine = selAnchorLine,
            anchorCol = selAnchorCol,
            cursorLine = cursorLine,
            cursorCol = cursorCol,
            open = open,
            close = close
        )
        pushUndo(record)
        applyEditRecord(
            startLine = record.startLine,
            removeCount = record.oldLines.size,
            insertLines = record.newLines,
            targetLine = record.afterCursorLine,
            targetCol = record.afterCursorCol
        )
        markModified()
        if (record.startLine == 0) refreshLanguageDetection()
        ensureCursorVisible()
        if (flushed) syncImeAfterComposingFlush() else syncImeSelection()
        notifyStatus()
        invalidate()
    }

    fun toggleLineComment(commentToken: String) {
        if (lines.isEmpty() || commentToken.isEmpty()) return
        val flushed = finalizeComposingBeforeExternalEdit()
        val prevLine = cursorLine
        val prevCol = cursorCol
        val sel = getNormalizedSelection()
        if (sel != null) {
            val (startPos, endPos) = sel
            val fromLine = startPos.first.coerceIn(0, lines.lastIndex)
            val toLine = (if (endPos.first > fromLine && endPos.second == 0) endPos.first - 1 else endPos.first)
                .coerceIn(fromLine, lines.lastIndex)
            val oldLines = (fromLine..toLine).map { lines[it] }
            val (newLines, _) = toggleLineCommentOnLines(oldLines, commentToken)
            for (i in fromLine..toLine) {
                lines[i] = newLines[i - fromLine]
                updateSingleLineWrap(i)
            }
            val prevAnchorLine = selAnchorLine
            val prevAnchorCol = selAnchorCol
            cursorLine = toLine
            cursorCol = lines[toLine].length
            clearSelection()
            pushUndo(
                EditRecord(
                    startLine = fromLine,
                    oldLines = oldLines,
                    newLines = newLines,
                    prevCursorLine = prevLine,
                    prevCursorCol = prevCol,
                    afterCursorLine = cursorLine,
                    afterCursorCol = cursorCol,
                    prevSelAnchorLine = prevAnchorLine,
                    prevSelAnchorCol = prevAnchorCol
                )
            )
            markModified()
            ensureCursorVisible()
            if (flushed) syncImeAfterComposingFlush() else syncImeSelection()
            notifyStatus()
            invalidate()
            return
        }

        val current = lines[cursorLine]
        val (newLines, deltas) = toggleLineCommentOnLines(listOf(current), commentToken)
        val updated = newLines[0]
        lines[cursorLine] = updated
        cursorCol = (cursorCol + deltas[0]).coerceIn(0, updated.length)
        updateSingleLineWrap(cursorLine)
        pushUndo(EditRecord(prevLine, listOf(current), listOf(updated), prevLine, prevCol, cursorLine, cursorCol))
        markModified()
        ensureCursorVisible()
        if (flushed) syncImeAfterComposingFlush() else syncImeSelection()
        notifyStatus()
        invalidate()
    }

    private fun syncImeSelectionImmediate() {
        val imm = context.getSystemService(Context.INPUT_METHOD_SERVICE) as? InputMethodManager ?: return
        val normSel = getNormalizedSelection()
        val selStart: Int
        val selEnd: Int
        if (normSel != null && normSel.first.first == cursorLine && normSel.second.first == cursorLine) {
            selStart = normSel.first.second
            selEnd = normSel.second.second
        } else {
            selStart = cursorCol
            selEnd = cursorCol
        }
        val compStart = if (composingStart >= 0 && composingEnd >= composingStart) composingStart else -1
        val compEnd = if (compStart >= 0) composingEnd else -1
        imm.updateSelection(this, selStart, selEnd, compStart, compEnd)
    }

    private fun syncImeSelection() {
        if (imeBatchEditDepth > 0) {
            pendingImeSelectionSync = true
            return
        }
        syncImeSelectionImmediate()
    }

    private fun syncImeAfterDeletion(
        deleted: Boolean,
        hadComposing: Boolean,
        hadEditableContent: Boolean,
        forceRestart: Boolean = false
    ) {
        val action = resolveImeDeleteSyncAction(
            deleted = deleted,
            hadComposing = hadComposing,
            hadEditableContent = hadEditableContent,
            hadUnflushedInput = imeHasUnflushedText,
            forceRestart = forceRestart
        )
        if (!action.shouldClearComposing && !action.shouldClearEditable &&
            !action.shouldUpdateSelection && !action.shouldRestartInput
        ) {
            return
        }
        if (action.shouldClearComposing && composingStart >= 0) {
            clearComposing()
        } else if (action.shouldClearEditable) {
            clearImeEditable()
        }
        imeHasUnflushedText = false
        if (imeBatchEditDepth > 0) {
            if (action.shouldUpdateSelection) pendingImeSelectionSync = true
            if (action.shouldRestartInput) pendingImeRestartInput = true
            return
        }
        val imm = context.getSystemService(Context.INPUT_METHOD_SERVICE) as? InputMethodManager ?: return
        if (action.shouldUpdateSelection) {
            imm.updateSelection(this, cursorCol, cursorCol, -1, -1)
        }
        if (action.shouldRestartInput) {
            imm.restartInput(this)
        }
    }

    private fun syncImeAfterComposingFlush() {
        clearComposing()
        imeHasUnflushedText = false
        if (imeBatchEditDepth > 0) {
            pendingImeSelectionSync = true
            pendingImeRestartInput = true
            return
        }
        val imm = context.getSystemService(Context.INPUT_METHOD_SERVICE) as? InputMethodManager ?: return
        imm.updateSelection(this, cursorCol, cursorCol, -1, -1)
        imm.restartInput(this)
    }

    fun insertOrReplaceText(rawText: String, isComposing: Boolean) {
        if (rawText.isNotEmpty()) {
            pendingImeRestartInput = false
        }
        if (hasSelection()) deleteSelectionInternal()
        if (lines.isEmpty()) {
            lines.add("")
            lineWrapCache.add(intArrayOf(0, 0))
        }
        val prevLine = cursorLine
        val prevCol = cursorCol
        val current = lines[cursorLine]

        val flushedHangulComposing = shouldFinalizeHangulComposing(current, composingStart, composingEnd, rawText)
        val flushedNonHangulEnter = !isComposing && rawText == "\n" && !flushedHangulComposing && composingStart >= 0
        if (flushedHangulComposing || flushedNonHangulEnter) {
            cursorCol = resolveEnterWithComposing(current, composingStart, composingEnd, cursorCol)
            if (flushedNonHangulEnter) {
                composingUndoTracker.consumeForEditRecord(cursorLine, current, cursorCol)?.let { pushUndo(it) }
            }
            clearComposing()
            imeHasUnflushedText = false
        }

        val effectiveIsComposing = isComposing &&
            rawText.isNotEmpty() &&
            !flushedHangulComposing &&
            !isNonHangulNonWordDelimiter(rawText)

        if (!effectiveIsComposing && imeEditable.isNotEmpty()) {
            clearImeEditable()
        }

        val indentLen = current.takeWhile { it == ' ' || it == '\t' }.length
        val prefixIndent = current.substring(0, min(indentLen, cursorCol))

        if (!effectiveIsComposing && rawText == "\n" && composingStart < 0) {
            if (MarkdownTemplateSyncEngine.shouldInterceptTableRowEnter(lines, cursorLine, detectedLang)) {
                cancelPendingTemplateSync()
                dismissSlashSession()
                if (MarkdownTemplateSyncEngine.isWeeklyExpandableTableRow(lines, cursorLine)) {
                    val targetRow = cursorLine
                    val targetCol = cursorCol
                    if (flushedHangulComposing || imeBatchEditDepth > 0) {
                        syncImeAfterComposingFlush()
                        post {
                            if (canRunMarkdownTemplateSync(detectedLang, composingStart, imeBatchEditDepth)) {
                                applyWeeklyRowExpandOnEnter(targetRow, targetCol)
                            }
                        }
                    } else {
                        applyWeeklyRowExpandOnEnter(targetRow, targetCol)
                    }
                    notifyStatus()
                    invalidate()
                    return
                }
                lastEditedSyncDirection = MarkdownTemplateSyncEngine.SyncDirection.TOP_TO_BOTTOM
                lastEditedSyncLine = cursorLine
                if (flushedHangulComposing || imeBatchEditDepth > 0) {
                    val targetRow = cursorLine
                    syncImeAfterComposingFlush()
                    post {
                        if (canRunMarkdownTemplateSync(detectedLang, composingStart, imeBatchEditDepth)) {
                            syncMarkdownTemplate(
                                editedLineIndex = targetRow,
                                recordUndo = true,
                                preserveCursorAndScroll = false,
                                direction = MarkdownTemplateSyncEngine.SyncDirection.TOP_TO_BOTTOM
                            )
                        }
                    }
                } else {
                    syncMarkdownTemplate(
                        editedLineIndex = cursorLine,
                        recordUndo = true,
                        preserveCursorAndScroll = false,
                        direction = MarkdownTemplateSyncEngine.SyncDirection.TOP_TO_BOTTOM
                    )
                }
                notifyStatus()
                invalidate()
                return
            }
            if (MarkdownTemplateSyncEngine.handlePomodoroLastSessionEnter(lines, cursorLine, cursorCol, detectedLang) != null) {
                cancelPendingTemplateSync()
                dismissSlashSession()
                val targetRow = cursorLine
                val targetCol = cursorCol
                lastEditedSyncDirection = MarkdownTemplateSyncEngine.SyncDirection.BOTTOM_TO_TOP
                lastEditedSyncLine = targetRow
                if (flushedHangulComposing || imeBatchEditDepth > 0) {
                    syncImeAfterComposingFlush()
                    post {
                        if (canRunMarkdownTemplateSync(detectedLang, composingStart, imeBatchEditDepth)) {
                            applyPomodoroLastSessionEnter(targetRow, targetCol)
                        }
                    }
                } else {
                    applyPomodoroLastSessionEnter(targetRow, targetCol)
                }
                notifyStatus()
                invalidate()
                return
            }
            val listMatch = resolveSmartEnterListPrefix(current, indentLen, detectedLang)
            if (listMatch != null && cursorCol >= indentLen + listMatch.prefix.length) {
                if (listMatch.isEmptyItem && cursorCol == current.length) {
                    lines[cursorLine] = ""
                    lineWrapCache[cursorLine] = computeWrapForLine("", max(120f, width - getGutterWidth() - getRightPaddingPx()))
                    invalidateWrapsFrom(cursorLine)
                    cursorCol = 0
                    clearComposing()
                    pushUndo(EditRecord(prevLine, listOf(current), listOf(""), prevLine, prevCol, cursorLine, 0))
                    markModified()
                    if (prevLine == 0) refreshLanguageDetection()
                    ensureCursorVisible()
                    if (flushedHangulComposing) syncImeAfterComposingFlush() else syncImeSelection()
                    notifyStatus()
                    invalidate()
                    return
                }
            }
        }

        val text = if (!effectiveIsComposing && rawText == "\n") {
            val listMatch = if (composingStart < 0) resolveSmartEnterListPrefix(current, indentLen, detectedLang) else null
            if (listMatch != null && cursorCol >= indentLen + listMatch.prefix.length) {
                "\n$prefixIndent${listMatch.nextPrefix}"
            } else if (EditorSettings.autoIndent) {
                "\n$prefixIndent"
            } else {
                rawText
            }
        } else rawText

        val replaceStart = if (composingStart >= 0 && composingEnd >= composingStart && composingEnd <= current.length) composingStart else cursorCol
        val replaceEnd = if (composingStart >= 0 && composingEnd >= composingStart && composingEnd <= current.length) composingEnd else cursorCol

        val before = current.substring(0, replaceStart)
        val after = current.substring(replaceEnd)

        if (!effectiveIsComposing && rawText == " " && composingStart < 0) {
            val expanded = tryAutoExpandMarkdownCheckboxOnSpace(current, replaceStart, detectedLang)
            if (expanded != null) {
                val (updated, nextCol) = expanded
                lines[cursorLine] = updated
                cursorCol = nextCol
                imeHasUnflushedText = true
                updateSingleLineWrap(cursorLine)
                pushUndo(EditRecord(cursorLine, listOf(current), listOf(updated), prevLine, prevCol, cursorLine, cursorCol))
                markModified()
                if (prevLine == 0) refreshLanguageDetection()
                ensureCursorVisible()
                if (flushedHangulComposing) syncImeAfterComposingFlush() else syncImeSelection()
                notifyStatus()
                invalidate()
                return
            }
        }

        if (!effectiveIsComposing && rawText.length == 1 && composingStart < 0 && rawText[0].code < 128) {
            val pairs = getAutoPairMap()
            if (pairs != null) {
                val ch = rawText[0]
                val closingChars = pairs.values.toSet()
                val isTripleBacktick = ch == '`' && before.endsWith("`") && after.startsWith("`")
                if (ch in closingChars && after.startsWith(ch) && !isTripleBacktick) {
                    cursorCol = replaceStart + 1
                    ensureCursorVisible()
                    if (flushedHangulComposing) syncImeAfterComposingFlush() else syncImeSelection()
                    notifyStatus()
                    invalidate()
                    return
                }
                val closeCh = pairs[ch]
                if (closeCh != null) {
                    val updated = before + ch + closeCh + after
                    lines[cursorLine] = updated
                    cursorCol = replaceStart + 1
                    imeHasUnflushedText = true
                    updateSingleLineWrap(cursorLine)
                    pushUndo(EditRecord(cursorLine, listOf(current), listOf(updated), prevLine, prevCol, cursorLine, cursorCol))
                    markModified()
                    if (prevLine == 0) refreshLanguageDetection()
                    ensureCursorVisible()
                    if (flushedHangulComposing) syncImeAfterComposingFlush() else syncImeSelection()
                    notifyStatus()
                    invalidate()
                    return
                }
            }
        }

        if (text.contains('\n')) {
            val parts = text.split('\n')
            val newLines = ArrayList<String>(parts.size)
            newLines.add(before + parts.first())
            for (p in 1 until parts.size - 1) newLines.add(parts[p])
            val lastPart = parts.last()
            newLines.add(lastPart + after)

            val availWidth = max(120f, width - getGutterWidth() - getRightPaddingPx())
            lines[cursorLine] = newLines[0]
            lineWrapCache[cursorLine] = computeWrapForLine(newLines[0], availWidth)
            for (i in 1 until newLines.size) {
                lines.add(cursorLine + i, newLines[i])
                lineWrapCache.add(cursorLine + i, computeWrapForLine(newLines[i], availWidth))
            }
            invalidateWrapsFrom(cursorLine)

            cursorLine += parts.size - 1
            cursorCol = lastPart.length
            clearComposing()
            composingUndoTracker.reset()
            imeHasUnflushedText = true
            pushUndo(EditRecord(prevLine, listOf(current), newLines, prevLine, prevCol, cursorLine, cursorCol))
            markModified()
            if (detectedLang == SyntaxHighlighter.Lang.MARKDOWN && composingStart < 0) {
                syncMarkdownTemplate(editedLineIndex = prevLine, recordUndo = true)
            }
        } else {
            val updated = before + text + after
            if (effectiveIsComposing && text.isNotEmpty()) {
                composingUndoTracker.onComposingStartIfNeeded(cursorLine, current, prevCol)
            }
            lines[cursorLine] = updated
            cursorCol = replaceStart + text.length
            updateSingleLineWrap(cursorLine)

            if (effectiveIsComposing && text.isNotEmpty()) {
                cancelPendingTemplateSync()
                if (detectedLang == SyntaxHighlighter.Lang.MARKDOWN) {
                    recordLastEditedSyncRegion(cursorLine)
                }
                composingStart = replaceStart
                composingEnd = replaceStart + text.length
                imeHasUnflushedText = true
                markModified()
            } else {
                if (!effectiveIsComposing) {
                    val baseRecord = composingUndoTracker.consumeForEditRecord(cursorLine, updated, cursorCol)
                    if (baseRecord != null) {
                        pushUndo(baseRecord)
                    } else {
                        pushUndo(EditRecord(cursorLine, listOf(current), listOf(updated), prevLine, prevCol, cursorLine, cursorCol))
                    }
                    markModified()
                    if (text.isNotEmpty()) imeHasUnflushedText = true
                }
                clearComposing()
                if (detectedLang == SyntaxHighlighter.Lang.MARKDOWN) {
                    recordLastEditedSyncRegion(cursorLine)
                    scheduleMarkdownTemplateSync(cursorLine)
                }
            }
        }
        if (prevLine == 0) refreshLanguageDetection()
        ensureCursorVisible()
        if (flushedHangulComposing) syncImeAfterComposingFlush() else syncImeSelection()
        if (text.contains('\n') || rawText.contains(' ') || rawText.contains('\t')) {
            dismissSlashSession()
        } else if (!effectiveIsComposing) {
            refreshSlashSessionAfterEdit()
        }
        notifyStatus()
        invalidate()
    }

    private fun deleteBackwardCore(): Boolean {
        if (hasSelection()) {
            deleteSelectionInternal()
            return true
        }
        if (lines.isEmpty()) return false
        val prevLine = cursorLine
        val prevCol = cursorCol
        val current = lines[cursorLine]
        var deleted = false

        if ((composingStart >= 0 && composingEnd > composingStart && composingStart < current.length) || cursorCol > 0) {
            val emptyAutoPair = if (composingStart < 0 && cursorCol > 0) {
                val pairs = getAutoPairMap()
                pairs != null && cursorCol < current.length && pairs[current[cursorCol - 1]] == current[cursorCol]
            } else {
                false
            }
            val result = applyDeleteBackwardOnSingleLine(
                line = current,
                cursorCol = cursorCol,
                composingStart = composingStart,
                composingEnd = composingEnd,
                emptyAutoPair = emptyAutoPair
            )
            if (result.deleted) {
                lines[cursorLine] = result.line
                cursorCol = result.cursorCol
                clearComposing()
                updateSingleLineWrap(cursorLine)
                pushUndo(EditRecord(cursorLine, listOf(current), listOf(result.line), prevLine, prevCol, cursorLine, cursorCol))
                markModified()
                deleted = true
            }
        } else if (cursorLine > 0) {
            if (composingStart >= 0) clearComposing()
            val prev = lines[cursorLine - 1]
            val curr = lines.removeAt(cursorLine)
            lineWrapCache.removeAt(cursorLine)
            cursorLine--
            cursorCol = prev.length
            val merged = prev + curr
            lines[cursorLine] = merged
            updateSingleLineWrap(cursorLine)
            invalidateWrapsFrom(cursorLine)
            pushUndo(EditRecord(cursorLine, listOf(prev, curr), listOf(merged), prevLine, prevCol, cursorLine, cursorCol))
            markModified()
            deleted = true
        }
        if (deleted) {
            if (composingStart < 0 && detectedLang == SyntaxHighlighter.Lang.MARKDOWN) {
                recordLastEditedSyncRegion(cursorLine)
                scheduleMarkdownTemplateSync(cursorLine)
            }
            ensureCursorVisible()
            if (slashSessionActive) refreshSlashSessionAfterEdit()
            notifyStatus()
            invalidate()
        }
        return deleted
    }

    private fun deleteCodePointBackwardCore(): Boolean {
        if (hasSelection()) {
            deleteSelectionInternal()
            return true
        }
        if (lines.isEmpty()) return false
        val current = lines[cursorLine]
        if (composingStart < 0 && cursorCol >= 2 &&
            Character.isLowSurrogate(current[cursorCol - 1]) &&
            Character.isHighSurrogate(current[cursorCol - 2])
        ) {
            val prevLine = cursorLine
            val prevCol = cursorCol
            val updated = current.removeRange(cursorCol - 2, cursorCol)
            lines[cursorLine] = updated
            cursorCol -= 2
            updateSingleLineWrap(cursorLine)
            pushUndo(EditRecord(cursorLine, listOf(current), listOf(updated), prevLine, prevCol, cursorLine, cursorCol))
            markModified()
            ensureCursorVisible()
            notifyStatus()
            invalidate()
            return true
        }
        return deleteBackwardCore()
    }

    fun deleteBackward() {
        val hadComposing = composingStart >= 0
        val hadEditableContent = imeEditable.isNotEmpty()
        val deleted = deleteBackwardCore()
        syncImeAfterDeletion(
            deleted = deleted,
            hadComposing = hadComposing,
            hadEditableContent = hadEditableContent,
            forceRestart = false
        )
    }

    private fun deleteForwardCore(): Boolean {
        if (hasSelection()) {
            deleteSelectionInternal()
            return true
        }
        if (lines.isEmpty()) return false
        if (composingStart >= 0) clearComposing()
        val prevLine = cursorLine
        val prevCol = cursorCol
        val current = lines[cursorLine]
        var deleted = false
        if (cursorCol < current.length) {
            val updated = current.removeRange(cursorCol, cursorCol + 1)
            lines[cursorLine] = updated
            updateSingleLineWrap(cursorLine)
            pushUndo(EditRecord(cursorLine, listOf(current), listOf(updated), prevLine, prevCol, cursorLine, cursorCol))
            markModified()
            deleted = true
        } else if (cursorLine + 1 < lines.size) {
            val next = lines.removeAt(cursorLine + 1)
            lineWrapCache.removeAt(cursorLine + 1)
            val merged = current + next
            lines[cursorLine] = merged
            updateSingleLineWrap(cursorLine)
            invalidateWrapsFrom(cursorLine)
            pushUndo(EditRecord(cursorLine, listOf(current, next), listOf(merged), prevLine, prevCol, cursorLine, cursorCol))
            markModified()
            deleted = true
        }
        if (deleted) {
            if (composingStart < 0 && detectedLang == SyntaxHighlighter.Lang.MARKDOWN) {
                recordLastEditedSyncRegion(cursorLine)
                scheduleMarkdownTemplateSync(cursorLine)
            }
            ensureCursorVisible()
            if (slashSessionActive) refreshSlashSessionAfterEdit()
            notifyStatus()
            invalidate()
        }
        return deleted
    }

    private fun deleteCodePointForwardCore(): Boolean {
        if (hasSelection()) {
            deleteSelectionInternal()
            return true
        }
        if (lines.isEmpty()) return false
        if (composingStart >= 0) clearComposing()
        val current = lines[cursorLine]
        if (cursorCol + 1 < current.length &&
            Character.isHighSurrogate(current[cursorCol]) &&
            Character.isLowSurrogate(current[cursorCol + 1])
        ) {
            val prevLine = cursorLine
            val prevCol = cursorCol
            val updated = current.removeRange(cursorCol, cursorCol + 2)
            lines[cursorLine] = updated
            updateSingleLineWrap(cursorLine)
            pushUndo(EditRecord(cursorLine, listOf(current), listOf(updated), prevLine, prevCol, cursorLine, cursorCol))
            markModified()
            ensureCursorVisible()
            notifyStatus()
            invalidate()
            return true
        }
        return deleteForwardCore()
    }

    fun deleteForward() {
        val hadComposing = composingStart >= 0
        val hadEditableContent = imeEditable.isNotEmpty()
        val deleted = deleteForwardCore()
        syncImeAfterDeletion(
            deleted = deleted,
            hadComposing = hadComposing,
            hadEditableContent = hadEditableContent,
            forceRestart = false
        )
    }

    private fun isWordChar(ch: Char): Boolean = ch.isLetterOrDigit() || ch == '_'

    fun moveCursorByWord(forward: Boolean, extendSelection: Boolean = false) {
        if (lines.isEmpty()) return
        dismissSlashSession()
        val prevLine = cursorLine
        val prevCol = cursorCol
        val (hadComposing, hadUnflushed) = finishComposingBeforeCursorMove()
        val keepSel = isSelectionMode || extendSelection
        if (keepSel) {
            if (selAnchorLine < 0) {
                selAnchorLine = cursorLine
                selAnchorCol = cursorCol
            }
        } else {
            clearSelection()
        }

        val line = lines[cursorLine]
        if (forward) {
            if (cursorCol >= line.length) {
                if (cursorLine < lines.size - 1) {
                    cursorLine++
                    cursorCol = 0
                }
            } else {
                var c = cursorCol
                if (isWordChar(line[c])) {
                    while (c < line.length && isWordChar(line[c])) c++
                } else if (!line[c].isWhitespace()) {
                    while (c < line.length && !isWordChar(line[c]) && !line[c].isWhitespace()) c++
                }
                while (c < line.length && line[c].isWhitespace()) c++
                cursorCol = c
            }
        } else {
            if (cursorCol <= 0) {
                if (cursorLine > 0) {
                    cursorLine--
                    cursorCol = lines[cursorLine].length
                }
            } else {
                var c = cursorCol
                while (c > 0 && line[c - 1].isWhitespace()) c--
                if (c > 0) {
                    if (isWordChar(line[c - 1])) {
                        while (c > 0 && isWordChar(line[c - 1])) c--
                    } else {
                        while (c > 0 && !isWordChar(line[c - 1]) && !line[c - 1].isWhitespace()) c--
                    }
                }
                cursorCol = c
            }
        }
        maybeSyncOnCursorLeave(prevLine, prevCol)
        ensureCursorVisible()
        syncImeAfterCursorMove(prevLine, prevCol, hadComposing, hadUnflushed, isPointerOrExplicitMove = true)
        notifyStatus()
        invalidate()
    }

    private fun deleteWordBackwardCore(): Boolean {
        if (hasSelection()) {
            deleteSelectionInternal()
            return true
        }
        if (lines.isEmpty()) return false
        if (cursorCol == 0) {
            return deleteBackwardCore()
        }
        selAnchorLine = cursorLine
        selAnchorCol = cursorCol
        moveCursorByWord(forward = false, extendSelection = true)
        if (!hasSelection()) return false
        deleteSelectionInternal()
        return true
    }

    fun deleteWordBackward() {
        val hadComposing = composingStart >= 0
        val hadEditableContent = imeEditable.isNotEmpty()
        val deleted = deleteWordBackwardCore()
        syncImeAfterDeletion(
            deleted = deleted,
            hadComposing = hadComposing,
            hadEditableContent = hadEditableContent,
            forceRestart = true
        )
    }

    private fun deleteWordForwardCore(): Boolean {
        if (hasSelection()) {
            deleteSelectionInternal()
            return true
        }
        val line = lines.getOrNull(cursorLine) ?: return false
        if (cursorCol >= line.length) {
            return deleteForwardCore()
        }
        selAnchorLine = cursorLine
        selAnchorCol = cursorCol
        moveCursorByWord(forward = true, extendSelection = true)
        if (!hasSelection()) return false
        deleteSelectionInternal()
        return true
    }

    fun deleteWordForward() {
        val hadComposing = composingStart >= 0
        val hadEditableContent = imeEditable.isNotEmpty()
        val deleted = deleteWordForwardCore()
        syncImeAfterDeletion(
            deleted = deleted,
            hadComposing = hadComposing,
            hadEditableContent = hadEditableContent,
            forceRestart = true
        )
    }

    private fun handleDeleteKey(action: DeleteKeyAction): Boolean {
        return when (action) {
            DeleteKeyAction.BACKWARD_CHAR -> { deleteBackward(); true }
            DeleteKeyAction.BACKWARD_WORD -> { deleteWordBackward(); true }
            DeleteKeyAction.FORWARD_CHAR -> { deleteForward(); true }
            DeleteKeyAction.FORWARD_WORD -> { deleteWordForward(); true }
            DeleteKeyAction.NONE -> false
        }
    }

    fun moveCursorBy(dLine: Int, dCol: Int, extendSelection: Boolean = false) {
        if (lines.isEmpty()) return
        dismissSlashSession()
        val prevLine = cursorLine
        val prevCol = cursorCol
        val (hadComposing, hadUnflushed) = finishComposingBeforeCursorMove()
        val keepSel = isSelectionMode || extendSelection
        if (keepSel) {
            if (selAnchorLine < 0) {
                selAnchorLine = cursorLine
                selAnchorCol = cursorCol
            }
        } else {
            clearSelection()
        }

        if (dLine != 0) {
            cursorLine = min(lines.size - 1, max(0, cursorLine + dLine))
            cursorCol = min(cursorCol, lines[cursorLine].length)
        }
        if (dCol < 0) {
            if (cursorCol > 0) cursorCol--
            else if (cursorLine > 0) { cursorLine--; cursorCol = lines[cursorLine].length }
        } else if (dCol > 0) {
            if (cursorCol < lines[cursorLine].length) cursorCol++
            else if (cursorLine < lines.size - 1) { cursorLine++; cursorCol = 0 }
        }
        scroller.forceFinished(true)
        maybeSyncOnCursorLeave(prevLine, prevCol)
        ensureCursorVisible()
        saveToActiveTab()
        syncImeAfterCursorMove(prevLine, prevCol, hadComposing, hadUnflushed, isPointerOrExplicitMove = true)
        notifyStatus()
        invalidate()
    }

    fun moveCursorHomeEnd(toEnd: Boolean, extendSelection: Boolean = false) {
        if (lines.isEmpty()) return
        dismissSlashSession()
        val prevLine = cursorLine
        val prevCol = cursorCol
        val (hadComposing, hadUnflushed) = finishComposingBeforeCursorMove()
        val keepSel = isSelectionMode || extendSelection
        if (keepSel) {
            if (selAnchorLine < 0) {
                selAnchorLine = cursorLine
                selAnchorCol = cursorCol
            }
        } else {
            clearSelection()
        }
        cursorCol = if (toEnd) lines[cursorLine].length else 0
        maybeSyncOnCursorLeave(prevLine, prevCol)
        ensureCursorVisible()
        syncImeAfterCursorMove(prevLine, prevCol, hadComposing, hadUnflushed, isPointerOrExplicitMove = true)
        notifyStatus()
        invalidate()
    }

    override fun onCheckIsTextEditor(): Boolean = true

    fun indentCurrentOrSelectedLines() {
        if (lines.isEmpty()) return
        val flushed = finalizeComposingBeforeExternalEdit()
        val tabStr = EditorSettings.getTabString()
        val normSel = getNormalizedSelection()
        if (normSel != null && normSel.first.first != normSel.second.first) {
            val (startPos, endPos) = normSel
            val fromLine = startPos.first.coerceIn(0, lines.lastIndex)
            val toLine = (if (endPos.second == 0 && endPos.first > fromLine) endPos.first - 1 else endPos.first)
                .coerceIn(fromLine, lines.lastIndex)
            val prevAnchorLine = selAnchorLine
            val prevAnchorCol = selAnchorCol
            val prevCursorLine = cursorLine
            val prevCursorCol = cursorCol
            val oldLines = (fromLine..toLine).map { lines[it] }
            val newLines = oldLines.map { tabStr + it }
            for (i in fromLine..toLine) {
                lines[i] = newLines[i - fromLine]
                updateSingleLineWrap(i)
            }
            if (selAnchorLine in fromLine..toLine) {
                selAnchorCol = (selAnchorCol + tabStr.length).coerceIn(0, lines[selAnchorLine].length)
            }
            if (cursorLine in fromLine..toLine) {
                cursorCol = (cursorCol + tabStr.length).coerceIn(0, lines[cursorLine].length)
            }
            clearComposing()
            pushUndo(
                EditRecord(
                    startLine = fromLine,
                    oldLines = oldLines,
                    newLines = newLines,
                    prevCursorLine = prevCursorLine,
                    prevCursorCol = prevCursorCol,
                    afterCursorLine = cursorLine,
                    afterCursorCol = cursorCol,
                    prevSelAnchorLine = prevAnchorLine,
                    prevSelAnchorCol = prevAnchorCol
                )
            )
            markModified()
            ensureCursorVisible()
            if (flushed) syncImeAfterComposingFlush() else syncImeSelection()
            notifyStatus()
            invalidate()
        } else {
            insertOrReplaceText(tabStr, isComposing = false)
            if (flushed) syncImeAfterComposingFlush()
        }
    }

    fun outdentCurrentOrSelectedLines() = unindentSelectionOrCurrentLine()

    fun unindentSelectionOrCurrentLine() {
        if (lines.isEmpty()) return
        val hadComposing = composingStart >= 0
        clearComposing()
        val tabWidth = EditorSettings.tabWidth.coerceIn(1, 8)
        val normSel = getNormalizedSelection()
        if (normSel != null) {
            val (startPos, endPos) = normSel
            val fromLine = startPos.first.coerceIn(0, lines.lastIndex)
            val toLine = (if (endPos.second == 0 && endPos.first > fromLine) endPos.first - 1 else endPos.first)
                .coerceIn(fromLine, lines.lastIndex)
            val oldLines = (fromLine..toLine).map { lines[it] }
            val (newLines, removedList) = applyShiftTabOutdentOnLines(oldLines, tabWidth)
            if (removedList.all { it == 0 }) return
            val prevAnchorLine = selAnchorLine
            val prevAnchorCol = selAnchorCol
            val prevCursorLine = cursorLine
            val prevCursorCol = cursorCol
            for (i in fromLine..toLine) {
                lines[i] = newLines[i - fromLine]
                updateSingleLineWrap(i)
            }
            if (selAnchorLine in fromLine..toLine) {
                selAnchorCol = max(0, selAnchorCol - removedList[selAnchorLine - fromLine]).coerceAtMost(lines[selAnchorLine].length)
            }
            if (cursorLine in fromLine..toLine) {
                cursorCol = max(0, cursorCol - removedList[cursorLine - fromLine]).coerceAtMost(lines[cursorLine].length)
            }
            pushUndo(
                EditRecord(
                    startLine = fromLine,
                    oldLines = oldLines,
                    newLines = newLines,
                    prevCursorLine = prevCursorLine,
                    prevCursorCol = prevCursorCol,
                    afterCursorLine = cursorLine,
                    afterCursorCol = cursorCol,
                    prevSelAnchorLine = prevAnchorLine,
                    prevSelAnchorCol = prevAnchorCol
                )
            )
        } else {
            val current = lines[cursorLine]
            val (updated, removedCount) = outdentSingleLine(current, tabWidth)
            if (removedCount == 0) return
            val prevCursorCol = cursorCol
            lines[cursorLine] = updated
            cursorCol = max(0, cursorCol - removedCount).coerceAtMost(updated.length)
            updateSingleLineWrap(cursorLine)
            pushUndo(EditRecord(cursorLine, listOf(current), listOf(updated), cursorLine, prevCursorCol, cursorLine, cursorCol))
        }
        markModified()
        saveToActiveTab()
        ensureCursorVisible()
        if (hadComposing) syncImeAfterComposingFlush() else syncImeSelection()
        notifyStatus()
        invalidate()
    }

    override fun onCreateInputConnection(outAttrs: EditorInfo): InputConnection {
        outAttrs.inputType = resolveEditorInputType()
        outAttrs.imeOptions = EditorInfo.IME_FLAG_NO_EXTRACT_UI
        clearImeEditable()
        imeBatchEditDepth = 0
        pendingImeSelectionSync = false
        pendingImeRestartInput = false
        val normSel = getNormalizedSelection()
        if (normSel != null && normSel.first.first == cursorLine && normSel.second.first == cursorLine) {
            outAttrs.initialSelStart = normSel.first.second
            outAttrs.initialSelEnd = normSel.second.second
        } else {
            outAttrs.initialSelStart = cursorCol
            outAttrs.initialSelEnd = cursorCol
        }
        return object : BaseInputConnection(this, true) {
            override fun getEditable(): Editable = imeEditable

            override fun beginBatchEdit(): Boolean {
                imeBatchEditDepth++
                return super.beginBatchEdit()
            }

            override fun endBatchEdit(): Boolean {
                if (imeBatchEditDepth > 0) imeBatchEditDepth--
                val res = super.endBatchEdit()
                if (imeBatchEditDepth == 0) {
                    if (pendingImeRestartInput) {
                        pendingImeRestartInput = false
                        pendingImeSelectionSync = false
                        val imm = context.getSystemService(Context.INPUT_METHOD_SERVICE) as? InputMethodManager
                        imm?.updateSelection(this@LargeTextEditorView, cursorCol, cursorCol, -1, -1)
                        imm?.restartInput(this@LargeTextEditorView)
                    } else if (pendingImeSelectionSync) {
                        pendingImeSelectionSync = false
                        syncImeSelectionImmediate()
                    }
                }
                return res
            }

            override fun setComposingText(text: CharSequence?, newCursorPosition: Int): Boolean {
                val incoming = text?.toString() ?: ""
                clearImeEditable()
                insertOrReplaceText(incoming, isComposing = true)
                return true
            }

            override fun setComposingRegion(start: Int, end: Int): Boolean {
                clearImeEditable()
                return false
            }

            override fun setSelection(start: Int, end: Int): Boolean {
                val cur = lines.getOrNull(cursorLine) ?: return false
                val prevLine = cursorLine
                val prevCol = cursorCol
                val (hadComposing, hadUnflushed) = finishComposingBeforeCursorMove()
                val s = start.coerceIn(0, cur.length)
                val e = end.coerceIn(0, cur.length)
                if (s == e) {
                    clearSelection()
                    cursorCol = s
                } else {
                    selAnchorLine = cursorLine
                    selAnchorCol = s
                    cursorCol = e
                }
                maybeSyncOnCursorLeave(prevLine, prevCol)
                syncImeAfterCursorMove(prevLine, prevCol, hadComposing, hadUnflushed, isPointerOrExplicitMove = true)
                notifyStatus()
                invalidate()
                return true
            }

            override fun finishComposingText(): Boolean {
                if (composingStart >= 0) {
                    val cur = lines.getOrNull(cursorLine) ?: ""
                    composingUndoTracker.consumeForEditRecord(cursorLine, cur, cursorCol)?.let { pushUndo(it) }
                    clearComposing()
                    invalidate()
                    syncImeSelection()
                    if (detectedLang == SyntaxHighlighter.Lang.MARKDOWN) {
                        recordLastEditedSyncRegion(cursorLine)
                        scheduleMarkdownTemplateSync(cursorLine)
                    }
                } else {
                    clearImeEditable()
                }
                return true
            }

            override fun commitText(text: CharSequence?, newCursorPosition: Int): Boolean {
                val incoming = text?.toString() ?: ""
                clearImeEditable()
                insertOrReplaceText(incoming, isComposing = false)
                clearImeEditable()
                return true
            }

            override fun deleteSurroundingText(beforeLength: Int, afterLength: Int): Boolean {
                val hadComposing = composingStart >= 0
                val hadEditableContent = imeEditable.isNotEmpty()
                var deleted = false
                repeat(max(0, beforeLength)) {
                    if (deleteBackwardCore()) deleted = true
                }
                repeat(max(0, afterLength)) {
                    if (deleteForwardCore()) deleted = true
                }
                syncImeAfterDeletion(
                    deleted = deleted,
                    hadComposing = hadComposing,
                    hadEditableContent = hadEditableContent,
                    forceRestart = false
                )
                return true
            }

            override fun deleteSurroundingTextInCodePoints(beforeLength: Int, afterLength: Int): Boolean {
                val hadComposing = composingStart >= 0
                val hadEditableContent = imeEditable.isNotEmpty()
                var deleted = false
                repeat(max(0, beforeLength)) {
                    if (deleteCodePointBackwardCore()) deleted = true
                }
                repeat(max(0, afterLength)) {
                    if (deleteCodePointForwardCore()) deleted = true
                }
                syncImeAfterDeletion(
                    deleted = deleted,
                    hadComposing = hadComposing,
                    hadEditableContent = hadEditableContent,
                    forceRestart = false
                )
                return true
            }

            override fun sendKeyEvent(event: KeyEvent): Boolean {
                val isCtrl = event.isCtrlPressed || (event.metaState and KeyEvent.META_CTRL_MASK) != 0
                val isAlt = event.isAltPressed || (event.metaState and KeyEvent.META_ALT_MASK) != 0
                if (event.keyCode == KeyEvent.KEYCODE_SHIFT_LEFT || event.keyCode == KeyEvent.KEYCODE_SHIFT_RIGHT) {
                    isHardwareShiftPressed = (event.action == KeyEvent.ACTION_DOWN)
                }
                if (!isCtrl && !isAlt && event.keyCode == KeyEvent.KEYCODE_TAB) {
                    if (event.action == KeyEvent.ACTION_DOWN) {
                        val tabAction = resolveTabKeyAction(event.isShiftPressed || isHardwareShiftPressed, event.metaState)
                        if (tabAction == TabKeyAction.OUTDENT) {
                            unindentSelectionOrCurrentLine()
                        } else {
                            indentCurrentOrSelectedLines()
                        }
                    }
                    return true
                }
                if (event.action == KeyEvent.ACTION_DOWN) {
                    if (slashSessionActive && !isCtrl && !isAlt &&
                        (event.keyCode == KeyEvent.KEYCODE_ENTER || event.keyCode == KeyEvent.KEYCODE_NUMPAD_ENTER)
                    ) {
                        if (onSlashKeyIntercept?.invoke(event.keyCode) == true) {
                            return true
                        }
                    }
                    val deleteAction = resolveDeleteKeyAction(event.keyCode, isCtrl)
                    if (handleDeleteKey(deleteAction)) {
                        return true
                    }
                    if (event.keyCode == KeyEvent.KEYCODE_ENTER || event.keyCode == KeyEvent.KEYCODE_NUMPAD_ENTER) {
                        val flushed = finalizeComposingBeforeExternalEdit()
                        if (flushed) syncImeAfterComposingFlush()
                        insertOrReplaceText("\n", isComposing = false)
                        return true
                    }
                }
                return super.sendKeyEvent(event)
            }
        }
    }

    private fun scrollByOffset(dx: Float, dy: Float) {
        val vpH = max(0f, (height - paddingTop - paddingBottom).toFloat())
        val maxY = computeMaxScrollY(totalVisualLines, getLineHeight(), vpH, 300f)
        scrollYOffset = min(maxY, max(0f, scrollYOffset + dy))
        if (!wordWrap) {
            val maxX = max(0f, maxLinePixelWidth - width + getGutterWidth() + 200f)
            scrollXOffset = min(maxX, max(0f, scrollXOffset + dx))
        }
        invalidate()
    }

    override fun computeScroll() {
        if (scroller.computeScrollOffset()) {
            scrollXOffset = scroller.currX.toFloat()
            scrollYOffset = scroller.currY.toFloat()
            postInvalidateOnAnimation()
        }
    }

    override fun onTouchEvent(event: MotionEvent): Boolean {
        scaleDetector.onTouchEvent(event)
        if (scaleDetector.isInProgress) {
            pointerMoved = true
            return true
        }
        val isMouse = event.getToolType(0) == MotionEvent.TOOL_TYPE_MOUSE ||
            (event.source and InputDevice.SOURCE_MOUSE) == InputDevice.SOURCE_MOUSE
        val moveSlop = if (isMouse) 10f else max(touchSlop, 12).toFloat()

        when (event.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                if (!hasFocus()) requestFocus()
                pointerDownX = event.x
                pointerDownY = event.y
                pointerMoved = false
                pointerButtonState = event.buttonState
                val isLeftClick = (pointerButtonState and MotionEvent.BUTTON_PRIMARY) != 0 || pointerButtonState == 0
                val inGutter = showLineNumbers && event.x < getGutterMetrics().dividerXPx
                val isShift = resolveTouchShiftState(event.metaState, isHardwareShiftPressed)
                isShiftClickSelecting = isShift && isLeftClick && !inGutter
                isMouseDragSelecting = isMouse && isLeftClick && !inGutter
                if (isShiftClickSelecting) {
                    moveCursorToTouch(event.x, event.y, keepSelection = true)
                } else if (isMouseDragSelecting) {
                    moveCursorToTouch(event.x, event.y, keepSelection = false)
                    selAnchorLine = cursorLine
                    selAnchorCol = cursorCol
                }
            }
            MotionEvent.ACTION_MOVE -> {
                if (!pointerMoved && (abs(event.x - pointerDownX) > moveSlop || abs(event.y - pointerDownY) > moveSlop)) {
                    pointerMoved = true
                }
                if ((isMouseDragSelecting || isShiftClickSelecting) && pointerMoved) {
                    val lh = getLineHeight()
                    if (event.y < lh) scrollByOffset(0f, -lh * 0.6f)
                    else if (event.y > height - lh) scrollByOffset(0f, lh * 0.6f)
                    moveCursorToTouch(event.x, event.y, keepSelection = true, isDragMove = true)
                }
            }
            MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                val isRightClick = (pointerButtonState and MotionEvent.BUTTON_SECONDARY) != 0
                if (isShiftClickSelecting) {
                    isShiftClickSelecting = false
                    isMouseDragSelecting = false
                    showKeyboard()
                    performClick()
                } else if (isMouseDragSelecting) {
                    if (!pointerMoved) {
                        clearSelection()
                        moveCursorToTouch(event.x, event.y, keepSelection = false)
                        showKeyboard()
                    } else {
                        syncImeAfterCursorMove(
                            prevLine = -1,
                            prevCol = -1,
                            hadComposing = false,
                            hadUnflushed = false,
                            isPointerOrExplicitMove = true
                        )
                    }
                    isMouseDragSelecting = false
                    performClick()
                } else if (!pointerMoved && !isRightClick) {
                    requestFocus()
                    if (showLineNumbers && event.x < getGutterMetrics().dividerXPx) {
                        val lh = getLineHeight()
                        val vIdx = min(max(0, totalVisualLines - 1), max(0, ((event.y + scrollYOffset) / lh).toInt()))
                        if (totalVisualLines > 0) {
                            val (lIdx, _) = visualToLogical(vIdx)
                            toggleBookmarkAt(lIdx)
                        }
                    } else {
                        moveCursorToTouch(event.x, event.y, keepSelection = isSelectionMode)
                        showKeyboard()
                    }
                    performClick()
                }
            }
        }
        if (!isMouseDragSelecting && !isShiftClickSelecting) {
            gestureDetector.onTouchEvent(event)
        }
        return true
    }

    override fun performClick(): Boolean {
        super.performClick()
        return true
    }

    override fun onGenericMotionEvent(event: MotionEvent): Boolean {
        if ((event.source and InputDevice.SOURCE_CLASS_POINTER) != 0 &&
            event.action == MotionEvent.ACTION_SCROLL
        ) {
            val vScroll = event.getAxisValue(MotionEvent.AXIS_VSCROLL)
            val hScroll = event.getAxisValue(MotionEvent.AXIS_HSCROLL)
            val lh = getLineHeight()
            scrollByOffset(hScroll * 80f, -vScroll * lh * 3f)
            return true
        }
        return super.onGenericMotionEvent(event)
    }

    override fun onKeyDown(keyCode: Int, event: KeyEvent?): Boolean {
        if (keyCode == KeyEvent.KEYCODE_SHIFT_LEFT || keyCode == KeyEvent.KEYCODE_SHIFT_RIGHT) {
            isHardwareShiftPressed = true
        }
        val isCtrl = event != null && (event.isCtrlPressed || (event.metaState and KeyEvent.META_CTRL_MASK) != 0)
        val isShift = (event != null && (event.isShiftPressed || (event.metaState and KeyEvent.META_SHIFT_MASK) != 0)) || isHardwareShiftPressed
        val isAlt = event != null && (event.isAltPressed || (event.metaState and KeyEvent.META_ALT_MASK) != 0)
        if (isAlt) {
            return super.onKeyDown(keyCode, event)
        }
        val shift = isShift
        if (isCtrl) {
            return when (keyCode) {
                KeyEvent.KEYCODE_DPAD_LEFT -> { moveCursorByWord(forward = false, extendSelection = shift); true }
                KeyEvent.KEYCODE_DPAD_RIGHT -> { moveCursorByWord(forward = true, extendSelection = shift); true }
                KeyEvent.KEYCODE_DEL -> handleDeleteKey(resolveDeleteKeyAction(keyCode, true))
                KeyEvent.KEYCODE_FORWARD_DEL -> handleDeleteKey(resolveDeleteKeyAction(keyCode, true))
                KeyEvent.KEYCODE_MOVE_HOME -> {
                    dismissSlashSession()
                    val prevLine = cursorLine
                    val prevCol = cursorCol
                    val (hadComposing, hadUnflushed) = finishComposingBeforeCursorMove()
                    if (shift && selAnchorLine < 0) { selAnchorLine = cursorLine; selAnchorCol = cursorCol }
                    else if (!shift) clearSelection()
                    cursorLine = 0
                    cursorCol = 0
                    maybeSyncOnCursorLeave(prevLine, prevCol)
                    ensureCursorVisible()
                    syncImeAfterCursorMove(prevLine, prevCol, hadComposing, hadUnflushed, isPointerOrExplicitMove = true)
                    notifyStatus()
                    invalidate()
                    true
                }
                KeyEvent.KEYCODE_MOVE_END -> {
                    dismissSlashSession()
                    val prevLine = cursorLine
                    val prevCol = cursorCol
                    val (hadComposing, hadUnflushed) = finishComposingBeforeCursorMove()
                    if (shift && selAnchorLine < 0) { selAnchorLine = cursorLine; selAnchorCol = cursorCol }
                    else if (!shift) clearSelection()
                    cursorLine = max(0, lines.size - 1)
                    cursorCol = lines[cursorLine].length
                    maybeSyncOnCursorLeave(prevLine, prevCol)
                    ensureCursorVisible()
                    syncImeAfterCursorMove(prevLine, prevCol, hadComposing, hadUnflushed, isPointerOrExplicitMove = true)
                    notifyStatus()
                    invalidate()
                    true
                }
                KeyEvent.KEYCODE_C -> {
                    if (shift) { toggleMarkdownCheckbox(); true }
                    else super.onKeyDown(keyCode, event)
                }
                KeyEvent.KEYCODE_1 -> { toggleMarkdownHeading(1); true }
                KeyEvent.KEYCODE_2 -> { toggleMarkdownHeading(2); true }
                KeyEvent.KEYCODE_3 -> { toggleMarkdownHeading(3); true }
                KeyEvent.KEYCODE_K -> {
                    if (shift) { wrapSelectionWithCodeBlock(); true }
                    else super.onKeyDown(keyCode, event)
                }
                else -> super.onKeyDown(keyCode, event)
            }
        }
        val lh = getLineHeight()
        val pageJump = max(lh, height - lh * 2)
        val pageLines = max(1, (pageJump / lh).toInt())
        return when (keyCode) {
            KeyEvent.KEYCODE_ESCAPE -> {
                if (slashSessionActive) {
                    dismissSlashSession()
                } else if (hasSelection()) {
                    clearSelectionAndNotify()
                } else {
                    clearComposing()
                    invalidate()
                }
                true
            }
            KeyEvent.KEYCODE_PAGE_DOWN -> { moveCursorBy(pageLines, 0, shift); true }
            KeyEvent.KEYCODE_PAGE_UP -> { moveCursorBy(-pageLines, 0, shift); true }
            KeyEvent.KEYCODE_VOLUME_DOWN -> {
                if (EditorSettings.volumeKeyScroll) { scrollByOffset(0f, pageJump); true }
                else super.onKeyDown(keyCode, event)
            }
            KeyEvent.KEYCODE_VOLUME_UP -> {
                if (EditorSettings.volumeKeyScroll) { scrollByOffset(0f, -pageJump); true }
                else super.onKeyDown(keyCode, event)
            }
            KeyEvent.KEYCODE_DEL -> handleDeleteKey(resolveDeleteKeyAction(keyCode, false))
            KeyEvent.KEYCODE_FORWARD_DEL -> handleDeleteKey(resolveDeleteKeyAction(keyCode, false))
            KeyEvent.KEYCODE_ENTER, KeyEvent.KEYCODE_NUMPAD_ENTER -> {
                if (slashSessionActive && onSlashKeyIntercept?.invoke(keyCode) == true) {
                    true
                } else {
                    val flushed = finalizeComposingBeforeExternalEdit()
                    if (flushed) syncImeAfterComposingFlush()
                    insertOrReplaceText("\n", isComposing = false)
                    true
                }
            }
            KeyEvent.KEYCODE_TAB -> {
                val tabAction = resolveTabKeyAction(
                    isShiftPressed = event?.isShiftPressed == true || isHardwareShiftPressed,
                    metaState = event?.metaState ?: 0
                )
                if (tabAction == TabKeyAction.OUTDENT) {
                    unindentSelectionOrCurrentLine()
                } else {
                    indentCurrentOrSelectedLines()
                }
                true
            }
            KeyEvent.KEYCODE_DPAD_LEFT -> { moveCursorBy(0, -1, shift); true }
            KeyEvent.KEYCODE_DPAD_RIGHT -> { moveCursorBy(0, 1, shift); true }
            KeyEvent.KEYCODE_DPAD_UP -> {
                if (slashSessionActive && onSlashKeyIntercept?.invoke(keyCode) == true) true
                else { moveCursorBy(-1, 0, shift); true }
            }
            KeyEvent.KEYCODE_DPAD_DOWN -> {
                if (slashSessionActive && onSlashKeyIntercept?.invoke(keyCode) == true) true
                else { moveCursorBy(1, 0, shift); true }
            }
            KeyEvent.KEYCODE_MOVE_HOME -> { moveCursorHomeEnd(false, shift); true }
            KeyEvent.KEYCODE_MOVE_END -> { moveCursorHomeEnd(true, shift); true }
            else -> {
                val unicode = event?.unicodeChar ?: 0
                if (unicode > 0 && !Character.isISOControl(unicode)) {
                    insertOrReplaceText(unicode.toChar().toString(), isComposing = false)
                    true
                } else {
                    super.onKeyDown(keyCode, event)
                }
            }
        }
    }

    override fun onKeyUp(keyCode: Int, event: KeyEvent?): Boolean {
        if (keyCode == KeyEvent.KEYCODE_SHIFT_LEFT || keyCode == KeyEvent.KEYCODE_SHIFT_RIGHT) {
            isHardwareShiftPressed = false
        }
        if (keyCode == KeyEvent.KEYCODE_TAB) {
            val isCtrl = event != null && (event.isCtrlPressed || (event.metaState and KeyEvent.META_CTRL_MASK) != 0)
            val isAlt = event != null && (event.isAltPressed || (event.metaState and KeyEvent.META_ALT_MASK) != 0)
            if (!isCtrl && !isAlt) return true
        }
        return super.onKeyUp(keyCode, event)
    }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        if (totalVisualLines == 0 || lines.isEmpty()) return

        val lh = getLineHeight()
        val gutterMetrics = getGutterMetrics()
        val gutterW = gutterMetrics.gutterWidthPx
        val dividerX = gutterMetrics.dividerXPx

        val firstVisible = max(0, (scrollYOffset / lh).toInt())
        val visibleCount = (height / lh).toInt() + 2
        val lastVisible = min(totalVisualLines - 1, firstVisible + visibleCount)

        val normSel = getNormalizedSelection()
        val (initialLine, _) = visualToLogical(firstVisible)
        ensureViewportWrapsComputed(initialLine - 2, initialLine + visibleCount + 4)
        var (lIdx, subIdx) = visualToLogical(firstVisible)

        canvas.save()
        canvas.clipRect(if (showLineNumbers) dividerX else 0f, 0f, width.toFloat(), height.toFloat())

        val drawRows = ArrayList<Triple<Int, Int, Float>>(visibleCount + 2)

        for (vIdx in firstVisible..lastVisible) {
            if (lIdx >= lines.size) break
            val wraps = ensureLineWrapComputed(lIdx)
            val sStart = wraps[subIdx * 2]
            val sEnd = wraps[subIdx * 2 + 1]
            val topY = vIdx * lh - scrollYOffset
            val baselineY = topY + textSizePx
            val logicalText = lines[lIdx]
            val isLastSub = subIdx == (wraps.size / 2) - 1

            drawRows.add(Triple(lIdx, subIdx, topY))

            if (lIdx == cursorLine) {
                bgPaint.color = currentTheme.cursorLineBg
                canvas.drawRect(if (showLineNumbers) dividerX else 0f, topY, width.toFloat(), topY + lh, bgPaint)
            }

            if (normSel != null) {
                val (selS, selE) = normSel
                if (lIdx >= selS.first && lIdx <= selE.first) {
                    val lineSelStart = if (lIdx == selS.first) selS.second else 0
                    val lineSelEnd = if (lIdx == selE.first) selE.second else logicalText.length
                    val drawStart = max(sStart, lineSelStart)
                    val drawEnd = min(sEnd, lineSelEnd)
                    if (drawEnd > drawStart || (lIdx < selE.first && sEnd == logicalText.length)) {
                        val x1 = gutterW - scrollXOffset + textPaint.measureText(logicalText.substring(sStart, max(sStart, drawStart)))
                        val x2 = if (lIdx < selE.first && sEnd == logicalText.length) width.toFloat()
                                 else gutterW - scrollXOffset + textPaint.measureText(logicalText.substring(sStart, max(sStart, drawEnd)))
                        bgPaint.color = currentTheme.selectionBg
                        canvas.drawRect(x1, topY + 2f, max(x1 + 12f, x2), topY + lh - 2f, bgPaint)
                    }
                }
            }

            val segment = logicalText.substring(sStart, sEnd)
            val baseX = gutterW - scrollXOffset
            if (syntaxHighlight && detectedLang != SyntaxHighlighter.Lang.PLAIN) {
                SyntaxHighlighter.drawHighlightedSegment(
                    canvas, logicalText, sStart, sEnd, baseX, baselineY, textPaint, currentTheme, detectedLang
                )
            } else {
                canvas.drawText(segment, baseX, baselineY, textPaint)
            }

            if (showWhitespace) {
                var runX = baseX
                for (cIdx in segment.indices) {
                    val ch = segment[cIdx]
                    val cw = textPaint.measureText(segment, cIdx, cIdx + 1)
                    if (ch == ' ') {
                        canvas.drawText("\u00B7", runX + cw * 0.25f, baselineY, whitespacePaint)
                    } else if (ch == '\t') {
                        canvas.drawText("\u2192", runX + 2f, baselineY, whitespacePaint)
                    }
                    runX += cw
                }
                if (isLastSub) {
                    canvas.drawText("\u21B5", runX + 4f, baselineY, whitespacePaint)
                }
            }

            if (lIdx == cursorLine && cursorCol >= sStart && cursorCol <= sEnd) {
                if (cursorCol < sEnd || isLastSub) {
                    val beforeCursor = logicalText.substring(sStart, cursorCol)
                    val cursorX = baseX + textPaint.measureText(beforeCursor)
                    canvas.drawLine(cursorX, topY + 6f, cursorX, topY + lh - 6f, cursorPaint)

                    if (composingStart >= sStart && composingEnd <= sEnd && composingEnd > composingStart) {
                        val compStartX = baseX + textPaint.measureText(logicalText.substring(sStart, composingStart))
                        canvas.drawLine(compStartX, baselineY + 6f, cursorX, baselineY + 6f, cursorPaint)
                    }
                }
            }

            subIdx++
            if (subIdx >= max(1, wraps.size / 2)) {
                lIdx++
                subIdx = 0
            }
        }
        canvas.restore()

        if (showLineNumbers) {
            bgPaint.color = resolveMinimalGutterBgColor(currentTheme)
            canvas.drawRect(0f, 0f, dividerX, height.toFloat(), bgPaint)
            canvas.drawLine(dividerX, 0f, dividerX, height.toFloat(), dividerPaint)

            val normalGutterTextColor = if (currentTheme == EditorTheme.EINK) {
                currentTheme.gutterText
            } else {
                EditorTheme.applyMutedAlpha(currentTheme.gutterText, 196)
            }
            val bookmarkCx = dpToPxF(4f)
            val bookmarkRadius = dpToPxF(2.5f)
            for ((rowLine, rowSub, topY) in drawRows) {
                if (rowSub == 0) {
                    val baselineY = topY + textSizePx
                    if (bookmarks.contains(rowLine)) {
                        canvas.drawCircle(bookmarkCx, topY + lh * 0.5f, bookmarkRadius, bookmarkPaint)
                        gutterPaint.color = currentTheme.accent
                    } else {
                        gutterPaint.color = normalGutterTextColor
                    }
                    canvas.drawText("${rowLine + 1}", gutterMetrics.lineNumberRightXPx, baselineY, gutterPaint)
                }
            }
        }
    }

    private fun getAutoPairMap(): Map<Char, Char>? {
        return resolveAutoPairMap(detectedLang, autoPairEnabled)
    }

    private fun applyWeeklyRowExpandOnEnter(targetRow: Int, targetCol: Int): Boolean {
        val result = MarkdownTemplateSyncEngine.expandWeeklyTableRowOnEnter(
            lines = lines,
            rowLineIndex = targetRow,
            cursorCol = targetCol,
            lang = detectedLang
        ) ?: return false
        val prevL = cursorLine
        val prevC = cursorCol
        if (result.addedRow) {
            val oldLines = lines.toList()
            var firstDiff = 0
            val minSize = min(oldLines.size, result.lines.size)
            while (firstDiff < minSize && oldLines[firstDiff] == result.lines[firstDiff]) firstDiff++
            var oldEnd = oldLines.size
            var newEnd = result.lines.size
            while (oldEnd > firstDiff && newEnd > firstDiff && oldLines[oldEnd - 1] == result.lines[newEnd - 1]) {
                oldEnd--
                newEnd--
            }
            lines.clear()
            lines.addAll(result.lines)
            rebuildAllWraps()
            pushUndo(
                EditRecord(
                    firstDiff,
                    oldLines.subList(firstDiff, oldEnd).toList(),
                    result.lines.subList(firstDiff, newEnd).toList(),
                    prevL,
                    prevC,
                    result.targetLine,
                    result.targetCol
                )
            )
            markModified()
            saveToActiveTab()
        }
        cursorLine = result.targetLine.coerceIn(0, lines.lastIndex)
        cursorCol = result.targetCol.coerceIn(0, lines[cursorLine].length)
        clearComposing()
        clearImeEditable()
        imeHasUnflushedText = false
        ensureCursorVisible()
        syncImeAfterComposingFlush()
        return true
    }

    private fun applyPomodoroLastSessionEnter(targetRow: Int, targetCol: Int): Boolean {
        val result = MarkdownTemplateSyncEngine.handlePomodoroLastSessionEnter(
            lines = lines,
            cursorLine = targetRow,
            cursorCol = targetCol,
            lang = detectedLang
        ) ?: return false
        val prevL = cursorLine
        val prevC = cursorCol
        val oldLines = lines.toList()
        var firstDiff = 0
        val minSize = min(oldLines.size, result.lines.size)
        while (firstDiff < minSize && oldLines[firstDiff] == result.lines[firstDiff]) firstDiff++
        var oldEnd = oldLines.size
        var newEnd = result.lines.size
        while (oldEnd > firstDiff && newEnd > firstDiff && oldLines[oldEnd - 1] == result.lines[newEnd - 1]) {
            oldEnd--
            newEnd--
        }
        lines.clear()
        lines.addAll(result.lines)
        rebuildAllWraps()
        cursorLine = result.targetLine.coerceIn(0, lines.lastIndex)
        cursorCol = result.targetCol.coerceIn(0, lines[cursorLine].length)
        clearComposing()
        clearImeEditable()
        imeHasUnflushedText = false
        pushUndo(
            EditRecord(
                firstDiff,
                oldLines.subList(firstDiff, oldEnd).toList(),
                result.lines.subList(firstDiff, newEnd).toList(),
                prevL,
                prevC,
                cursorLine,
                cursorCol
            )
        )
        markModified()
        saveToActiveTab()
        ensureCursorVisible()
        syncImeAfterComposingFlush()
        return true
    }

    private fun currentChecklistGateLabels(): MarkdownTemplateSyncEngine.ChecklistGateLabels =
        MarkdownTemplateSyncEngine.ChecklistGateLabels(
            ready = context.getString(R.string.template_checklist_status_ready),
            pendingFmt = context.getString(R.string.template_checklist_status_pending_fmt)
        )

    private fun recordLastEditedSyncRegion(lineIndex: Int) {
        if (detectedLang != SyntaxHighlighter.Lang.MARKDOWN || !MarkdownTemplateSyncEngine.hasSyncOptIn(lines)) {
            return
        }
        if (MarkdownTemplateSyncEngine.isRuleAContentRow(lines, lineIndex) ||
            MarkdownTemplateSyncEngine.isPomodoroScheduleRow(lines, lineIndex) ||
            MarkdownTemplateSyncEngine.isSyncableMetadataTableRow(lines, lineIndex)
        ) {
            lastEditedSyncDirection = MarkdownTemplateSyncEngine.SyncDirection.TOP_TO_BOTTOM
            lastEditedSyncLine = lineIndex
        } else if (MarkdownTemplateSyncEngine.isCheckboxOrDetailLine(lines, lineIndex)) {
            lastEditedSyncDirection = MarkdownTemplateSyncEngine.SyncDirection.BOTTOM_TO_TOP
            lastEditedSyncLine = lineIndex
        }
    }

    private fun cancelPendingTemplateSync() {
        removeCallbacks(pendingTemplateSyncRunnable)
        pendingTemplateSyncLine = null
    }

    private fun scheduleMarkdownTemplateSync(targetLine: Int = cursorLine) {
        cancelPendingTemplateSync()
        val delayMs = resolveTemplateSyncDelayMs(
            lines = lines,
            cursorLine = targetLine,
            lang = detectedLang,
            composingStart = composingStart,
            imeBatchEditDepth = imeBatchEditDepth
        ) ?: return
        pendingTemplateSyncLine = targetLine
        postDelayed(pendingTemplateSyncRunnable, delayMs)
    }

    private fun maybeSyncOnCursorLeave(prevLine: Int, prevCol: Int) {
        if (!canRunMarkdownTemplateSync(detectedLang, composingStart, imeBatchEditDepth)) return
        if (!shouldSyncOnCursorLeave(lines, prevLine, prevCol, cursorLine, cursorCol, detectedLang)) return
        val leaveDirection = if (MarkdownTemplateSyncEngine.isRuleAContentRow(lines, prevLine) ||
            MarkdownTemplateSyncEngine.isPomodoroScheduleRow(lines, prevLine) ||
            MarkdownTemplateSyncEngine.isSyncableMetadataTableRow(lines, prevLine)
        ) {
            MarkdownTemplateSyncEngine.SyncDirection.TOP_TO_BOTTOM
        } else {
            MarkdownTemplateSyncEngine.SyncDirection.BOTTOM_TO_TOP
        }
        lastEditedSyncDirection = leaveDirection
        lastEditedSyncLine = prevLine
        syncMarkdownTemplate(
            editedLineIndex = prevLine,
            recordUndo = true,
            preserveCursorAndScroll = true,
            direction = leaveDirection
        )
    }

    private fun applySyncedLines(
        synced: List<String>,
        prevLine: Int,
        prevCol: Int,
        recordUndo: Boolean,
        extraOldStart: Int? = null,
        extraOldLine: String? = null,
        preserveCursorAndScroll: Boolean = false
    ): Boolean {
        val baseline = if (extraOldStart != null && extraOldLine != null) {
            ArrayList(lines).also { if (extraOldStart in it.indices) it[extraOldStart] = extraOldLine }
        } else {
            lines.toList()
        }
        val oldCursorLineText = lines.getOrNull(prevLine) ?: ""
        val savedScrollY = scrollYOffset
        var firstDiff = 0
        val minSize = min(baseline.size, synced.size)
        while (firstDiff < minSize && baseline[firstDiff] == synced[firstDiff]) {
            firstDiff++
        }
        if (firstDiff == baseline.size && firstDiff == synced.size) return false
        var oldEnd = baseline.size
        var newEnd = synced.size
        while (oldEnd > firstDiff && newEnd > firstDiff && baseline[oldEnd - 1] == synced[newEnd - 1]) {
            oldEnd--
            newEnd--
        }
        val oldSlice = baseline.subList(firstDiff, oldEnd).toList()
        val newSlice = synced.subList(firstDiff, newEnd).toList()
        val sizeChanged = lines.size != synced.size
        val lineDelta = newSlice.size - oldSlice.size
        val adjustedLine = if (oldEnd <= cursorLine) cursorLine + lineDelta else cursorLine
        val cursorRowRewritten = cursorLine in firstDiff until oldEnd || adjustedLine in firstDiff until newEnd

        lines.clear()
        lines.addAll(synced)
        if (lines.isEmpty()) lines.add("")
        cursorLine = adjustedLine.coerceIn(0, lines.lastIndex)
        cursorCol = if (cursorRowRewritten && prevLine in lines.indices) {
            MarkdownTemplateSyncEngine.resolveSafeCursorColAfterRowSync(
                oldLine = oldCursorLineText,
                newLine = lines[cursorLine],
                oldCol = prevCol
            )
        } else {
            cursorCol.coerceIn(0, lines[cursorLine].length)
        }
        if (sizeChanged) {
            rebuildAllWraps()
        } else {
            for (i in firstDiff until newEnd) {
                if (i in lines.indices) updateSingleLineWrap(i)
            }
            invalidateWrapsFrom(firstDiff)
        }
        if (cursorRowRewritten) {
            clearComposing()
            clearImeEditable()
            imeHasUnflushedText = false
        }
        if (recordUndo) {
            pushUndo(EditRecord(firstDiff, oldSlice, newSlice, prevLine, prevCol, cursorLine, cursorCol))
        }
        markModified()
        saveToActiveTab()
        if (preserveCursorAndScroll) {
            val vpH = max(0f, (height - paddingTop - paddingBottom).toFloat())
            val maxY = computeMaxScrollY(totalVisualLines, getLineHeight(), vpH, 300f)
            scrollYOffset = savedScrollY.coerceIn(0f, maxY)
        } else {
            ensureCursorVisible()
        }
        if (cursorRowRewritten) {
            syncImeAfterComposingFlush()
        }
        notifyStatus()
        invalidate()
        return true
    }

    fun finalizeComposingAndSyncMarkdownTemplate(): Boolean {
        cancelPendingTemplateSync()
        if (detectedLang != SyntaxHighlighter.Lang.MARKDOWN || !MarkdownTemplateSyncEngine.hasSyncOptIn(lines)) return false
        val flushed = finalizeComposingBeforeExternalEdit()
        if (flushed) {
            recordLastEditedSyncRegion(cursorLine)
            syncImeAfterComposingFlush()
        }
        val editedLine = if (lastEditedSyncDirection == MarkdownTemplateSyncEngine.SyncDirection.TOP_TO_BOTTOM &&
            lastEditedSyncLine in lines.indices
        ) {
            lastEditedSyncLine
        } else {
            null
        }
        return syncMarkdownTemplate(
            editedLineIndex = editedLine,
            recordUndo = true,
            preserveCursorAndScroll = true,
            direction = lastEditedSyncDirection
        )
    }

    fun syncMarkdownTemplate(
        editedLineIndex: Int? = null,
        recordUndo: Boolean = true,
        preserveCursorAndScroll: Boolean = false,
        direction: MarkdownTemplateSyncEngine.SyncDirection? = null
    ): Boolean {
        cancelPendingTemplateSync()
        if (!canRunMarkdownTemplateSync(detectedLang, composingStart, imeBatchEditDepth)) return false
        if (!MarkdownTemplateSyncEngine.hasSyncOptIn(lines)) return false
        val synced = MarkdownTemplateSyncEngine.syncDocument(
            lines = lines,
            lang = detectedLang,
            editedLineIndex = editedLineIndex,
            direction = direction,
            checklistLabels = currentChecklistGateLabels()
        ) ?: return false
        return applySyncedLines(
            synced = synced,
            prevLine = cursorLine,
            prevCol = cursorCol,
            recordUndo = recordUndo,
            preserveCursorAndScroll = preserveCursorAndScroll
        )
    }

    private fun commitSingleLineEdit(
        lineIndex: Int,
        oldLine: String,
        newLine: String,
        prevLine: Int,
        prevCol: Int,
        nextCursorCol: Int = cursorCol.coerceIn(0, newLine.length),
        ensureVisible: Boolean = false,
        syncIme: Boolean = true,
        flushedComposing: Boolean = false,
        saveTab: Boolean = false
    ) {
        lines[lineIndex] = newLine
        cursorCol = nextCursorCol.coerceIn(0, lines[cursorLine].length)
        updateSingleLineWrap(lineIndex)
        pushUndo(EditRecord(lineIndex, listOf(oldLine), listOf(newLine), prevLine, prevCol, cursorLine, cursorCol))
        markModified()
        if (saveTab) saveToActiveTab()
        if (ensureVisible) ensureCursorVisible()
        if (syncIme) {
            if (flushedComposing) syncImeAfterComposingFlush() else syncImeSelection()
        }
        notifyStatus()
        invalidate()
    }

    fun setTaskCheckboxAtLine(lineIndex: Int, desiredChecked: Boolean? = null): Boolean {
        return setTaskCheckboxAtLineWithSync(lineIndex, desiredChecked).first
    }

    fun setTaskCheckboxAtLineWithSync(lineIndex: Int, desiredChecked: Boolean? = null): Pair<Boolean, Boolean> {
        if (lineIndex !in lines.indices) return false to false
        val oldLine = lines[lineIndex]
        val updated = if (desiredChecked == null) {
            MarkdownConverter.toggleCheckboxInLine(oldLine)
        } else {
            MarkdownConverter.setCheckboxStateInLine(oldLine, desiredChecked)
        } ?: return false to false
        if (updated == oldLine) return false to false
        val prevLine = cursorLine
        val prevCol = cursorCol
        lines[lineIndex] = updated
        val synced = if (detectedLang == SyntaxHighlighter.Lang.MARKDOWN &&
            MarkdownTemplateSyncEngine.hasSyncOptIn(lines)
        ) {
            lastEditedSyncDirection = MarkdownTemplateSyncEngine.SyncDirection.BOTTOM_TO_TOP
            lastEditedSyncLine = lineIndex
            MarkdownTemplateSyncEngine.syncDocument(
                lines = lines,
                lang = detectedLang,
                editedLineIndex = lineIndex,
                direction = MarkdownTemplateSyncEngine.SyncDirection.BOTTOM_TO_TOP,
                checklistLabels = currentChecklistGateLabels()
            )
        } else {
            null
        }
        if (synced != null) {
            applySyncedLines(
                synced = synced,
                prevLine = prevLine,
                prevCol = prevCol,
                recordUndo = true,
                extraOldStart = lineIndex,
                extraOldLine = oldLine
            )
            return true to true
        }
        commitSingleLineEdit(
            lineIndex = lineIndex,
            oldLine = oldLine,
            newLine = updated,
            prevLine = prevLine,
            prevCol = prevCol,
            saveTab = true
        )
        return true to false
    }

    fun toggleWeeklyTableCellAt(lineIndex: Int, colIndex: Int): Boolean {
        val (_, updated) = MarkdownTemplateSyncEngine.toggleWeeklyTableCellStrike(
            lines = lines,
            lineIndex = lineIndex,
            colIndex = colIndex,
            lang = detectedLang
        ) ?: return false
        val oldLine = lines[lineIndex]
        if (updated == oldLine) return false
        val prevLine = cursorLine
        val prevCol = cursorCol
        commitSingleLineEdit(
            lineIndex = lineIndex,
            oldLine = oldLine,
            newLine = updated,
            prevLine = prevLine,
            prevCol = prevCol,
            saveTab = true
        )
        return true
    }

    fun toggleMarkdownCheckbox() {
        if (lines.isEmpty() || !canToggleMarkdownFormatting(detectedLang)) return
        val flushed = finalizeComposingBeforeExternalEdit()
        val prevLine = cursorLine
        val prevCol = cursorCol
        val sel = getNormalizedSelection()
        if (sel != null) {
            val (startPos, endPos) = sel
            val sL = startPos.first
            val eL = endPos.first
            val eC = endPos.second
            val fromLine = sL.coerceIn(0, lines.lastIndex)
            val toLine = (if (eL > fromLine && eC == 0) eL - 1 else eL).coerceIn(fromLine, lines.lastIndex)
            val oldLines = (fromLine..toLine).map { lines[it] }
            val newLines = oldLines.map { line ->
                val indentLen = line.takeWhile { it == ' ' || it == '\t' }.length
                val indent = line.substring(0, indentLen)
                val rest = line.substring(indentLen)
                val newRest = when {
                    rest.startsWith("- [ ] ") -> "- [x] " + rest.substring(6)
                    rest.startsWith("- [x] ") || rest.startsWith("- [X] ") -> rest.substring(6)
                    rest.startsWith("- ") -> "- [ ] " + rest.substring(2)
                    else -> "- [ ] $rest"
                }
                indent + newRest
            }
            for (i in fromLine..toLine) {
                lines[i] = newLines[i - fromLine]
                updateSingleLineWrap(i)
            }
            cursorLine = toLine
            cursorCol = lines[toLine].length
            clearSelection()
            pushUndo(EditRecord(fromLine, oldLines, newLines, prevLine, prevCol, cursorLine, cursorCol))
            markModified()
            if (detectedLang == SyntaxHighlighter.Lang.MARKDOWN) {
                lastEditedSyncDirection = MarkdownTemplateSyncEngine.SyncDirection.BOTTOM_TO_TOP
                lastEditedSyncLine = toLine
                syncMarkdownTemplate(
                    recordUndo = true,
                    direction = MarkdownTemplateSyncEngine.SyncDirection.BOTTOM_TO_TOP
                )
            }
            ensureCursorVisible()
            if (flushed) syncImeAfterComposingFlush() else syncImeSelection()
            notifyStatus()
            invalidate()
            return
        }

        val current = lines[cursorLine]
        val indentLen = current.takeWhile { it == ' ' || it == '\t' }.length
        val indent = current.substring(0, indentLen)
        val rest = current.substring(indentLen)

        val (newRest, colDelta) = when {
            rest.startsWith("- [ ] ") -> "- [x] " + rest.substring(6) to 0
            rest.startsWith("- [x] ") || rest.startsWith("- [X] ") -> rest.substring(6) to -6
            rest.startsWith("- ") -> "- [ ] " + rest.substring(2) to 4
            else -> "- [ ] $rest" to 6
        }

        val updated = indent + newRest
        lines[cursorLine] = updated
        cursorCol = (cursorCol + colDelta).coerceIn(0, updated.length)
        updateSingleLineWrap(cursorLine)
        pushUndo(EditRecord(prevLine, listOf(current), listOf(updated), prevLine, prevCol, cursorLine, cursorCol))
        markModified()
        if (detectedLang == SyntaxHighlighter.Lang.MARKDOWN) {
            lastEditedSyncDirection = MarkdownTemplateSyncEngine.SyncDirection.BOTTOM_TO_TOP
            lastEditedSyncLine = prevLine
            syncMarkdownTemplate(
                editedLineIndex = prevLine,
                recordUndo = true,
                direction = MarkdownTemplateSyncEngine.SyncDirection.BOTTOM_TO_TOP
            )
        }
        ensureCursorVisible()
        if (flushed) syncImeAfterComposingFlush() else syncImeSelection()
        notifyStatus()
        invalidate()
    }

    fun toggleMarkdownHeading(level: Int) {
        if (lines.isEmpty() || !canToggleMarkdownFormatting(detectedLang)) return
        val flushed = finalizeComposingBeforeExternalEdit()
        val targetLevel = level.coerceIn(1, 3)
        val targetPrefix = "#".repeat(targetLevel) + " "
        val prevLine = cursorLine
        val prevCol = cursorCol
        val current = lines[cursorLine]
        val indentLen = current.takeWhile { it == ' ' || it == '\t' }.length
        val indent = current.substring(0, indentLen)
        val rest = current.substring(indentLen)

        val existingMatch = Regex("""^(#{1,6})\s+""").find(rest)
        val (newRest, colDelta) = if (existingMatch != null) {
            val existingPrefix = existingMatch.value
            val body = rest.substring(existingPrefix.length)
            if (existingPrefix == targetPrefix) {
                body to -existingPrefix.length
            } else {
                targetPrefix + body to (targetPrefix.length - existingPrefix.length)
            }
        } else {
            targetPrefix + rest to targetPrefix.length
        }

        val updated = indent + newRest
        commitSingleLineEdit(
            lineIndex = cursorLine,
            oldLine = current,
            newLine = updated,
            prevLine = prevLine,
            prevCol = prevCol,
            nextCursorCol = (cursorCol + colDelta).coerceIn(0, updated.length),
            ensureVisible = true,
            flushedComposing = flushed
        )
    }

    fun wrapSelectionWithCodeBlock() {
        if (hasSelection()) {
            clearComposing()
            val record = buildCodeBlockWrapRecord(lines, selAnchorLine, selAnchorCol, cursorLine, cursorCol)
            pushUndo(record)
            applyEditRecord(record.startLine, record.oldLines.size, record.newLines, record.afterCursorLine, record.afterCursorCol)
            markModified()
        } else {
            insertOrReplaceText("```\n\n```", isComposing = false)
            if (cursorLine > 0) {
                cursorLine -= 1
                cursorCol = 0
                ensureCursorVisible()
                notifyStatus()
                invalidate()
            }
        }
    }

    fun applyLineTransform(transform: (List<String>) -> List<String>): Boolean {
        if (lines.isEmpty()) return false
        val normSel = getNormalizedSelection()
        val startLine = normSel?.first?.first ?: 0
        val endLine = normSel?.second?.first ?: lines.lastIndex
        val safeStart = startLine.coerceIn(0, lines.lastIndex)
        val safeEnd = endLine.coerceIn(safeStart, lines.lastIndex)

        val oldSlice = lines.subList(safeStart, safeEnd + 1).toList()
        val transformed = transform(oldSlice).ifEmpty { listOf("") }
        if (transformed == oldSlice) return false

        val prevLine = cursorLine
        val prevCol = cursorCol
        for (i in safeEnd downTo safeStart) {
            lines.removeAt(i)
        }
        lines.addAll(safeStart, transformed)
        if (lines.isEmpty()) lines.add("")

        val targetLine = safeStart.coerceIn(0, lines.lastIndex)
        val targetCol = 0
        pushUndo(EditRecord(safeStart, oldSlice, transformed, prevLine, prevCol, targetLine, targetCol))
        clearSelection()
        clearComposing()
        cursorLine = targetLine
        cursorCol = targetCol
        rebuildAllWraps()
        markModified()
        ensureCursorVisible()
        notifyStatus()
        invalidate()
        return true
    }

    data class DocumentStats(
        val totalCharsWithSpaces: Long,
        val totalCharsWithoutSpaces: Long,
        val wordCount: Long,
        val lineCount: Int,
        val visualLineCount: Int,
        val selectedChars: Int,
        val bookmarkCount: Int
    )

    enum class DeleteKeyAction {
        NONE,
        BACKWARD_CHAR,
        BACKWARD_WORD,
        FORWARD_CHAR,
        FORWARD_WORD
    }

    enum class TabKeyAction {
        INDENT,
        OUTDENT
    }

    data class SelectionState(
        val anchorLine: Int,
        val anchorCol: Int,
        val cursorLine: Int,
        val cursorCol: Int
    ) {
        val hasSelection: Boolean
            get() = anchorLine >= 0 && anchorCol >= 0 && (anchorLine != cursorLine || anchorCol != cursorCol)
    }

    data class ImeDeleteSyncAction(
        val shouldClearComposing: Boolean,
        val shouldClearEditable: Boolean,
        val shouldUpdateSelection: Boolean,
        val shouldRestartInput: Boolean
    )

    data class LineImeEditResult(
        val line: String,
        val cursorCol: Int,
        val composingStart: Int,
        val composingEnd: Int,
        val deleted: Boolean
    )

    class ImeSyncSession(initialLine: String = "", initialCursorCol: Int = initialLine.length) {
        var line: String = initialLine
            private set
        var cursorCol: Int = initialCursorCol.coerceIn(0, initialLine.length)
            private set
        var composingStart: Int = -1
            private set
        var composingEnd: Int = -1
            private set
        val editable: StringBuilder = StringBuilder()
        var hasUnflushedInput: Boolean = false
            private set
        var restartInputCount: Int = 0
            private set
        private val _selectionUpdates = mutableListOf<List<Int>>()
        val selectionUpdates: List<List<Int>> get() = _selectionUpdates

        fun simulateStaleImeEditable(staleText: String) {
            editable.clear()
            editable.append(staleText)
        }

        fun setComposingText(text: String) {
            val hadHangulFlush = shouldFinalizeHangulComposing(line, composingStart, composingEnd, text)
            val effectiveComposing = text.isNotEmpty() && !hadHangulFlush && !isNonHangulNonWordDelimiter(text)
            editable.clear()
            val res = applyImeTextOnSingleLine(line, cursorCol, composingStart, composingEnd, text, isComposing = true)
            line = res.line
            cursorCol = res.cursorCol
            composingStart = res.composingStart
            composingEnd = res.composingEnd
            if (effectiveComposing) {
                editable.append(text)
                hasUnflushedInput = true
            } else {
                editable.clear()
                if (text.isNotEmpty()) hasUnflushedInput = true
            }
            if (hadHangulFlush) {
                restartInputCount++
            }
            _selectionUpdates.add(listOf(cursorCol, cursorCol, composingStart, composingEnd))
        }

        fun commitText(text: String) {
            val hadHangulFlush = shouldFinalizeHangulComposing(line, composingStart, composingEnd, text)
            editable.clear()
            val res = applyImeTextOnSingleLine(line, cursorCol, composingStart, composingEnd, text, isComposing = false)
            line = res.line
            cursorCol = res.cursorCol
            composingStart = res.composingStart
            composingEnd = res.composingEnd
            editable.clear()
            if (text.isNotEmpty()) {
                hasUnflushedInput = true
            }
            if (hadHangulFlush) {
                restartInputCount++
            }
            _selectionUpdates.add(listOf(cursorCol, cursorCol, -1, -1))
        }

        private fun applyDeleteSync(
            deleted: Boolean,
            hadComposing: Boolean,
            hadEditableContent: Boolean,
            forceRestart: Boolean
        ) {
            val action = resolveImeDeleteSyncAction(
                deleted = deleted,
                hadComposing = hadComposing,
                hadEditableContent = hadEditableContent,
                hadUnflushedInput = hasUnflushedInput,
                forceRestart = forceRestart
            )
            if (!action.shouldClearComposing && !action.shouldClearEditable &&
                !action.shouldUpdateSelection && !action.shouldRestartInput
            ) {
                return
            }
            if (action.shouldClearComposing) {
                composingStart = -1
                composingEnd = -1
            }
            if (action.shouldClearEditable) {
                editable.clear()
            }
            hasUnflushedInput = false
            if (action.shouldUpdateSelection) {
                _selectionUpdates.add(listOf(cursorCol, cursorCol, -1, -1))
            }
            if (action.shouldRestartInput) {
                restartInputCount++
            }
        }

        fun deleteBackward(emptyAutoPair: Boolean = false) {
            val hadComposing = composingStart >= 0
            val hadEditableContent = editable.isNotEmpty()
            val res = applyDeleteBackwardOnSingleLine(
                line = line,
                cursorCol = cursorCol,
                composingStart = composingStart,
                composingEnd = composingEnd,
                emptyAutoPair = emptyAutoPair
            )
            line = res.line
            cursorCol = res.cursorCol
            composingStart = res.composingStart
            composingEnd = res.composingEnd
            applyDeleteSync(res.deleted, hadComposing, hadEditableContent, forceRestart = false)
        }

        fun deleteSurroundingText(beforeLength: Int, afterLength: Int) {
            val hadComposing = composingStart >= 0
            val hadEditableContent = editable.isNotEmpty()
            var anyDeleted = false
            repeat(max(0, beforeLength)) {
                val res = applyDeleteBackwardOnSingleLine(line, cursorCol, composingStart, composingEnd)
                line = res.line
                cursorCol = res.cursorCol
                composingStart = res.composingStart
                composingEnd = res.composingEnd
                if (res.deleted) anyDeleted = true
            }
            repeat(max(0, afterLength)) {
                if (cursorCol < line.length) {
                    if (composingStart >= 0) {
                        composingStart = -1
                        composingEnd = -1
                    }
                    line = line.removeRange(cursorCol, cursorCol + 1)
                    anyDeleted = true
                }
            }
            applyDeleteSync(anyDeleted, hadComposing, hadEditableContent, forceRestart = false)
        }

        fun deleteWordBackward() {
            val hadComposing = composingStart >= 0
            val hadEditableContent = editable.isNotEmpty()
            composingStart = -1
            composingEnd = -1
            if (cursorCol <= 0) {
                applyDeleteSync(false, hadComposing, hadEditableContent, forceRestart = true)
                return
            }
            var c = cursorCol
            while (c > 0 && line[c - 1].isWhitespace()) c--
            if (c > 0) {
                val isWord: (Char) -> Boolean = { ch -> ch.isLetterOrDigit() || ch == '_' }
                if (isWord(line[c - 1])) {
                    while (c > 0 && isWord(line[c - 1])) c--
                } else {
                    while (c > 0 && !isWord(line[c - 1]) && !line[c - 1].isWhitespace()) c--
                }
            }
            val deleted = c < cursorCol
            if (deleted) {
                line = line.removeRange(c, cursorCol)
                cursorCol = c
            }
            applyDeleteSync(deleted, hadComposing, hadEditableContent, forceRestart = true)
        }

        fun sendDeleteKeyEvent(keyCode: Int, isCtrlPressed: Boolean): Boolean {
            return when (resolveDeleteKeyAction(keyCode, isCtrlPressed)) {
                DeleteKeyAction.BACKWARD_CHAR -> { deleteBackward(); true }
                DeleteKeyAction.BACKWARD_WORD -> { deleteWordBackward(); true }
                else -> false
            }
        }
    }

    internal data class ReplaceAllResult(
        val count: Int,
        val oldLines: List<String>,
        val clampedLine: Int,
        val clampedCol: Int
    )

    internal class ComposingUndoTracker {
        var active: Boolean = false
            private set
        var originalLine: String = ""
            private set
        var originalLineIdx: Int = -1
            private set
        var originalCol: Int = 0
            private set

        fun onComposingStartIfNeeded(lineIdx: Int, lineText: String, col: Int) {
            if (!active || originalLineIdx != lineIdx) {
                active = true
                originalLineIdx = lineIdx
                originalLine = lineText
                originalCol = col
            }
        }

        fun consumeForEditRecord(currentLineIdx: Int, currentLineText: String, afterCol: Int): EditRecord? {
            if (!active) return null
            val savedIdx = originalLineIdx
            val savedLine = originalLine
            val savedCol = originalCol
            reset()
            if (savedIdx != currentLineIdx || savedLine == currentLineText) return null
            return EditRecord(savedIdx, listOf(savedLine), listOf(currentLineText), savedIdx, savedCol, currentLineIdx, afterCol)
        }

        fun reset() {
            active = false
            originalLine = ""
            originalLineIdx = -1
            originalCol = 0
        }
    }

    companion object {
        private fun buildCompiledRegex(query: String, ignoreCase: Boolean): Regex? {
            return try {
                if (ignoreCase) Regex(query, setOf(RegexOption.IGNORE_CASE)) else Regex(query)
            } catch (_: Exception) {
                null
            }
        }

        internal fun resolveEnterWithComposing(
            line: String,
            composingStart: Int,
            composingEnd: Int,
            cursorCol: Int
        ): Int {
            return if (composingStart >= 0 && composingEnd in composingStart..line.length) {
                composingEnd
            } else {
                cursorCol.coerceIn(0, line.length)
            }
        }

        internal fun applyReplaceAllInPlace(
            lines: MutableList<String>,
            query: String,
            replacement: String,
            useRegex: Boolean,
            ignoreCase: Boolean,
            cursorLine: Int,
            cursorCol: Int
        ): ReplaceAllResult {
            if (query.isEmpty() || lines.isEmpty()) {
                val safeLine = cursorLine.coerceIn(0, max(0, lines.lastIndex))
                val safeCol = if (lines.isEmpty()) 0 else cursorCol.coerceIn(0, lines[safeLine].length)
                return ReplaceAllResult(0, emptyList(), safeLine, safeCol)
            }
            val regex = if (useRegex) {
                buildCompiledRegex(query, ignoreCase)
                    ?: return ReplaceAllResult(-1, emptyList(), cursorLine.coerceIn(0, lines.lastIndex), cursorCol.coerceIn(0, lines[cursorLine.coerceIn(0, lines.lastIndex)].length))
            } else null
            var count = 0
            val oldCopy = ArrayList<String>(lines.size)
            for (i in lines.indices) {
                val src = lines[i]
                oldCopy.add(src)
                if (regex != null) {
                    val matches = regex.findAll(src).count()
                    if (matches > 0) {
                        count += matches
                        lines[i] = try {
                            regex.replace(src, replacement)
                        } catch (_: Exception) {
                            regex.replace(src) { replacement }
                        }
                    }
                } else if (src.contains(query, ignoreCase = ignoreCase)) {
                    var idx = 0
                    val sb = StringBuilder()
                    while (true) {
                        val found = src.indexOf(query, idx, ignoreCase = ignoreCase)
                        if (found < 0) {
                            sb.append(src.substring(idx))
                            break
                        }
                        sb.append(src.substring(idx, found)).append(replacement)
                        idx = found + query.length
                        count++
                    }
                    lines[i] = sb.toString()
                }
            }
            val safeLine = cursorLine.coerceIn(0, lines.lastIndex)
            val safeCol = cursorCol.coerceIn(0, lines[safeLine].length)
            return ReplaceAllResult(count, oldCopy, safeLine, safeCol)
        }
        fun loadFromStreamIntoSession(
            session: TabSession,
            inputStream: InputStream,
            forcedCharset: Charset? = null,
            defaultEncodingName: String = EditorSettings.defaultEncoding
        ) {
            val probeCap = CharsetDetector.PROBE_LIMIT
            val probeBuf = ByteArray(probeCap)
            var probeLen = 0
            while (probeLen < probeCap) {
                val read = inputStream.read(probeBuf, probeLen, probeCap - probeLen)
                if (read <= 0) break
                probeLen += read
            }
            val probeBytes = if (probeLen == probeCap) probeBuf else probeBuf.copyOf(probeLen)
            val detected = if (forcedCharset != null) {
                val bomLen = CharsetDetector.matchingBomLength(probeBytes, forcedCharset)
                DetectedEncoding(forcedCharset, bomLen > 0, bomLen)
            } else {
                CharsetDetector.detect(
                    probeBytes,
                    defaultEncodingName,
                    isTruncatedSample = (probeLen == probeCap)
                )
            }
            session.encoding = detected.charset
            session.hasBom = detected.hasBom
            session.lines.clear()
            session.undoStack.clear()
            session.redoStack.clear()
            session.bookmarks.clear()

            val offset = detected.bomLength.coerceIn(0, probeLen)
            val combinedStream = SequenceInputStream(
                ByteArrayInputStream(probeBytes, offset, probeLen - offset),
                inputStream
            )
            var sawCrLf = false
            var sawLfOnly = false
            var endsWithNewline = false
            var pendingCr = false
            val lineBuf = StringBuilder()
            val charBuf = CharArray(16384)
            InputStreamReader(combinedStream, detected.charset).use { reader ->
                while (true) {
                    val read = reader.read(charBuf)
                    if (read < 0) break
                    for (i in 0 until read) {
                        val ch = charBuf[i]
                        if (pendingCr) {
                            if (ch == '\n') {
                                sawCrLf = true
                                pendingCr = false
                                continue
                            } else {
                                sawLfOnly = true
                                pendingCr = false
                            }
                        }
                        when (ch) {
                            '\r' -> {
                                session.lines.add(lineBuf.toString())
                                lineBuf.setLength(0)
                                pendingCr = true
                                endsWithNewline = true
                            }
                            '\n' -> {
                                sawLfOnly = true
                                session.lines.add(lineBuf.toString())
                                lineBuf.setLength(0)
                                endsWithNewline = true
                            }
                            else -> {
                                lineBuf.append(ch)
                                endsWithNewline = false
                            }
                        }
                    }
                }
            }
            if (pendingCr) {
                sawLfOnly = true
            }
            if (lineBuf.isNotEmpty() || !endsWithNewline) {
                session.lines.add(lineBuf.toString())
            }
            if (session.lines.isEmpty()) session.lines.add("")
            session.lineEnding = when {
                sawCrLf -> "CRLF"
                sawLfOnly -> "LF"
                EditorSettings.useCrLf -> "CRLF"
                else -> "LF"
            }
            session.hasTrailingNewline = endsWithNewline
            session.cursorLine = 0
            session.cursorCol = 0
            session.scrollYOffset = 0f
            session.isModified = false
        }
        const val LAZY_WRAP_THRESHOLD = 10_000
        const val TABLE_SYNC_DEBOUNCE_MS = 650L
        const val DETAIL_SYNC_DEBOUNCE_MS = 400L

        internal fun canToggleMarkdownFormatting(lang: SyntaxHighlighter.Lang): Boolean =
            lang == SyntaxHighlighter.Lang.MARKDOWN

        fun canRunMarkdownTemplateSync(
            lang: SyntaxHighlighter.Lang,
            composingStart: Int,
            imeBatchEditDepth: Int = 0
        ): Boolean = lang == SyntaxHighlighter.Lang.MARKDOWN && composingStart < 0 && imeBatchEditDepth == 0

        fun resolveTemplateSyncDelayMs(
            lines: List<String>,
            cursorLine: Int,
            lang: SyntaxHighlighter.Lang,
            composingStart: Int,
            imeBatchEditDepth: Int = 0
        ): Long? {
            if (!canRunMarkdownTemplateSync(lang, composingStart, imeBatchEditDepth)) return null
            if (!MarkdownTemplateSyncEngine.hasSyncOptIn(lines)) return null
            if (MarkdownTemplateSyncEngine.isRuleAContentRow(lines, cursorLine)) return null
            return if (MarkdownTemplateSyncEngine.isEditableSyncTableRow(lines, cursorLine)) {
                TABLE_SYNC_DEBOUNCE_MS
            } else {
                DETAIL_SYNC_DEBOUNCE_MS
            }
        }

        fun shouldSyncOnCursorLeave(
            lines: List<String>,
            prevLine: Int,
            prevCol: Int,
            newLine: Int,
            newCol: Int,
            lang: SyntaxHighlighter.Lang
        ): Boolean {
            if (lang != SyntaxHighlighter.Lang.MARKDOWN ||
                !MarkdownTemplateSyncEngine.hasSyncOptIn(lines) ||
                prevLine !in lines.indices
            ) return false
            if (prevLine != newLine) {
                return MarkdownTemplateSyncEngine.isEditableSyncTableRow(lines, prevLine) ||
                    MarkdownTemplateSyncEngine.isCheckboxOrDetailLine(lines, prevLine)
            }
            if (MarkdownTemplateSyncEngine.isRuleAContentRow(lines, prevLine)) {
                val prevCell = MarkdownTemplateSyncEngine.tableCellIndexAtCol(lines[prevLine], prevCol)
                val nextCell = MarkdownTemplateSyncEngine.tableCellIndexAtCol(lines[prevLine], newCol)
                return prevCell != nextCell
            }
            return false
        }

        fun computeMaxScrollY(
            totalVisualLines: Int,
            lineHeight: Float,
            viewportHeight: Float,
            bottomOverscrollPx: Float = 0f
        ): Float {
            if (totalVisualLines <= 0 || lineHeight <= 0f || viewportHeight <= 0f) return 0f
            val contentHeight = totalVisualLines * lineHeight
            if (contentHeight <= viewportHeight) return 0f
            return max(0f, contentHeight - viewportHeight + bottomOverscrollPx)
        }

        fun computeVisibleScrollY(
            currentScrollY: Float,
            cursorTopY: Float,
            lineHeight: Float,
            viewportHeight: Float,
            totalVisualLines: Int
        ): Float {
            val safeScroll = max(0f, currentScrollY)
            if (viewportHeight <= 0f || lineHeight <= 0f) return safeScroll
            if (totalVisualLines <= 0) return 0f
            if (viewportHeight < lineHeight) {
                return max(0f, cursorTopY)
            }
            if (cursorTopY < safeScroll) {
                return max(0f, cursorTopY)
            }
            val cursorBottomY = cursorTopY + lineHeight
            if (cursorBottomY > safeScroll + viewportHeight) {
                return max(0f, cursorBottomY - viewportHeight)
            }
            return safeScroll
        }
        const val CONTENT_HORIZONTAL_PADDING_DP = 16
        const val GUTTER_INNER_PADDING_DP = 8
        const val GUTTER_TEXT_GAP_DP = 12
        const val GUTTER_DIVIDER_WIDTH_DP = 1

        data class GutterMetrics(
            val gutterWidthPx: Float,
            val dividerXPx: Float,
            val lineNumberRightXPx: Float,
            val rightPaddingPx: Float
        )

        fun computeGutterMetricsPx(
            density: Float,
            showLineNumbers: Boolean,
            digitsWidthPx: Float
        ): GutterMetrics {
            val d = if (density.isFinite() && density > 0f) density else 1f
            val hPad = CONTENT_HORIZONTAL_PADDING_DP * d
            if (!showLineNumbers) {
                return GutterMetrics(
                    gutterWidthPx = hPad,
                    dividerXPx = 0f,
                    lineNumberRightXPx = 0f,
                    rightPaddingPx = hPad
                )
            }
            val innerPad = GUTTER_INNER_PADDING_DP * d
            val textGap = GUTTER_TEXT_GAP_DP * d
            val dividerX = innerPad + digitsWidthPx + innerPad
            val lineNumRightX = dividerX - innerPad
            val gutterW = dividerX + textGap
            return GutterMetrics(
                gutterWidthPx = gutterW,
                dividerXPx = dividerX,
                lineNumberRightXPx = lineNumRightX,
                rightPaddingPx = hPad
            )
        }

        fun resolveMinimalGutterDividerColor(theme: EditorTheme): Int =
            if (theme == EditorTheme.EINK) theme.chromeBorder
            else EditorTheme.applyMutedAlpha(theme.chromeBorder, 128)

        fun resolveMinimalGutterBgColor(theme: EditorTheme): Int {
            val gR = (theme.gutterBg shr 16) and 0xFF
            val gG = (theme.gutterBg shr 8) and 0xFF
            val gB = theme.gutterBg and 0xFF
            val bR = (theme.bg shr 16) and 0xFF
            val bG = (theme.bg shr 8) and 0xFF
            val bB = theme.bg and 0xFF
            val r = (gR + bR) / 2
            val g = (gG + bG) / 2
            val b = (gB + bB) / 2
            return (0xFF shl 24) or (r shl 16) or (g shl 8) or b
        }
        val MARKDOWN_AUTO_PAIR_MAP: Map<Char, Char> = mapOf(
            '[' to ']',
            '(' to ')',
            '{' to '}',
            '"' to '"',
            '`' to '`'
        )
        val CODE_AUTO_PAIR_MAP: Map<Char, Char> = mapOf(
            '[' to ']',
            '(' to ')',
            '{' to '}',
            '"' to '"',
            '\'' to '\'',
            '`' to '`'
        )

        fun resolveAutoPairMap(lang: SyntaxHighlighter.Lang, autoPairEnabled: Boolean): Map<Char, Char>? {
            if (!autoPairEnabled) return null
            return when (lang) {
                SyntaxHighlighter.Lang.PLAIN -> null
                SyntaxHighlighter.Lang.MARKDOWN -> MARKDOWN_AUTO_PAIR_MAP
                else -> CODE_AUTO_PAIR_MAP
            }
        }

        fun resolveEditorBackgroundColor(theme: EditorTheme, isFocused: Boolean): Int =
            resolveEditorBackgroundColor(theme.bg, isFocused)

        fun resolveEditorBackgroundColor(themeBg: Int, isFocused: Boolean): Int =
            if (isFocused) themeBg else themeBg

        fun isDefaultFocusHighlightAllowedOnEditor(): Boolean = false

        fun computeDocumentStats(
            lines: List<String>,
            selectedText: String,
            visualLineCount: Int = lines.size,
            bookmarkCount: Int = 0
        ): DocumentStats {
            var totalChars = 0L
            var noSpaceChars = 0L
            var words = 0L
            for (line in lines) {
                totalChars += line.length
                var inWord = false
                for (ch in line) {
                    if (!ch.isWhitespace()) {
                        noSpaceChars++
                        if (!inWord) {
                            words++
                            inWord = true
                        }
                    } else {
                        inWord = false
                    }
                }
            }
            return DocumentStats(
                totalCharsWithSpaces = totalChars,
                totalCharsWithoutSpaces = noSpaceChars,
                wordCount = words,
                lineCount = lines.size,
                visualLineCount = visualLineCount,
                selectedChars = selectedText.length,
                bookmarkCount = bookmarkCount
            )
        }

        fun sortLinesAscending(target: List<String>): List<String> = target.sorted()

        fun sortLinesDescending(target: List<String>): List<String> = target.sortedDescending()

        fun removeDuplicateLines(target: List<String>): List<String> = target.distinct()

        fun trimTrailingAndRemoveBlankLines(target: List<String>): List<String> {
            val cleaned = target.map { it.trimEnd() }.filter { it.isNotEmpty() }
            return cleaned.ifEmpty { listOf("") }
        }

        fun buildCodeBlockWrapRecord(
            lines: List<String>,
            anchorLine: Int,
            anchorCol: Int,
            cursorLine: Int,
            cursorCol: Int
        ): EditRecord {
            val anchorFirst = anchorLine < cursorLine || (anchorLine == cursorLine && anchorCol <= cursorCol)
            val startLine = if (anchorFirst) anchorLine else cursorLine
            val startCol = if (anchorFirst) anchorCol else cursorCol
            val endLine = if (anchorFirst) cursorLine else anchorLine
            val endCol = if (anchorFirst) cursorCol else anchorCol

            val oldSlice = lines.subList(startLine, endLine + 1).toList()
            val before = oldSlice.first().substring(0, startCol)
            val after = oldSlice.last().substring(endCol)
            val selectedParts = if (startLine == endLine) {
                listOf(oldSlice.first().substring(startCol, endCol))
            } else {
                buildList {
                    add(oldSlice.first().substring(startCol))
                    for (i in 1 until oldSlice.size - 1) add(oldSlice[i])
                    add(oldSlice.last().substring(0, endCol))
                }
            }
            val newSlice = ArrayList<String>(selectedParts.size + 2)
            newSlice.add(before + "```")
            newSlice.addAll(selectedParts)
            newSlice.add("```" + after)

            return EditRecord(
                startLine = startLine,
                oldLines = oldSlice,
                newLines = newSlice,
                prevCursorLine = cursorLine,
                prevCursorCol = cursorCol,
                afterCursorLine = startLine + newSlice.size - 1,
                afterCursorCol = 3,
                prevSelAnchorLine = anchorLine,
                prevSelAnchorCol = anchorCol
            )
        }

        fun buildPairSymbolEditRecord(
            lines: List<String>,
            anchorLine: Int,
            anchorCol: Int,
            cursorLine: Int,
            cursorCol: Int,
            open: String,
            close: String
        ): EditRecord {
            val safeLines = if (lines.isEmpty()) listOf("") else lines
            val safeCurLine = cursorLine.coerceIn(0, safeLines.lastIndex)
            val safeCurCol = cursorCol.coerceIn(0, safeLines[safeCurLine].length)
            val hasSel = anchorLine >= 0 && anchorCol >= 0 &&
                (anchorLine != safeCurLine || anchorCol != safeCurCol)

            if (!hasSel) {
                val cur = safeLines[safeCurLine]
                val updated = cur.substring(0, safeCurCol) + open + close + cur.substring(safeCurCol)
                return EditRecord(
                    startLine = safeCurLine,
                    oldLines = listOf(cur),
                    newLines = listOf(updated),
                    prevCursorLine = safeCurLine,
                    prevCursorCol = safeCurCol,
                    afterCursorLine = safeCurLine,
                    afterCursorCol = safeCurCol + open.length
                )
            }

            val safeAnchorLine = anchorLine.coerceIn(0, safeLines.lastIndex)
            val safeAnchorCol = anchorCol.coerceIn(0, safeLines[safeAnchorLine].length)
            val anchorFirst = safeAnchorLine < safeCurLine ||
                (safeAnchorLine == safeCurLine && safeAnchorCol <= safeCurCol)
            val startLine = if (anchorFirst) safeAnchorLine else safeCurLine
            val startCol = if (anchorFirst) safeAnchorCol else safeCurCol
            val endLine = if (anchorFirst) safeCurLine else safeAnchorLine
            val endCol = if (anchorFirst) safeCurCol else safeAnchorCol

            val oldSlice = safeLines.subList(startLine, endLine + 1).toList()
            if (startLine == endLine) {
                val line = oldSlice[0]
                val before = line.substring(0, startCol)
                val selected = line.substring(startCol, endCol)
                val after = line.substring(endCol)
                val updated = before + open + selected + close + after
                return EditRecord(
                    startLine = startLine,
                    oldLines = oldSlice,
                    newLines = listOf(updated),
                    prevCursorLine = safeCurLine,
                    prevCursorCol = safeCurCol,
                    afterCursorLine = startLine,
                    afterCursorCol = startCol + open.length + selected.length + close.length,
                    prevSelAnchorLine = safeAnchorLine,
                    prevSelAnchorCol = safeAnchorCol
                )
            }

            val newSlice = oldSlice.toMutableList()
            val firstLine = oldSlice.first()
            val lastLine = oldSlice.last()
            newSlice[0] = firstLine.substring(0, startCol) + open + firstLine.substring(startCol)
            newSlice[newSlice.lastIndex] = lastLine.substring(0, endCol) + close + lastLine.substring(endCol)
            return EditRecord(
                startLine = startLine,
                oldLines = oldSlice,
                newLines = newSlice,
                prevCursorLine = safeCurLine,
                prevCursorCol = safeCurCol,
                afterCursorLine = endLine,
                afterCursorCol = endCol + close.length,
                prevSelAnchorLine = safeAnchorLine,
                prevSelAnchorCol = safeAnchorCol
            )
        }

        fun applyPairSymbolWithComposing(
            line: String,
            cursorCol: Int,
            composingStart: Int,
            composingEnd: Int,
            open: String,
            close: String
        ): LineImeEditResult {
            val insertPos = if (composingStart >= 0 && composingEnd in composingStart..line.length) {
                composingEnd
            } else {
                cursorCol.coerceIn(0, line.length)
            }
            val updated = line.substring(0, insertPos) + open + close + line.substring(insertPos)
            return LineImeEditResult(
                line = updated,
                cursorCol = insertPos + open.length,
                composingStart = -1,
                composingEnd = -1,
                deleted = true
            )
        }

        fun toggleLineCommentOnLines(
            targetLines: List<String>,
            token: String
        ): Pair<List<String>, List<Int>> {
            if (targetLines.isEmpty() || token.isEmpty()) return targetLines to List(targetLines.size) { 0 }
            val nonBlankLines = targetLines.filter { it.isNotBlank() }
            val basis = if (nonBlankLines.isNotEmpty()) nonBlankLines else targetLines
            val shouldUncomment = basis.all { line ->
                val indentLen = line.takeWhile { it == ' ' || it == '\t' }.length
                line.substring(indentLen).startsWith(token)
            }
            val outLines = ArrayList<String>(targetLines.size)
            val deltas = ArrayList<Int>(targetLines.size)
            for (line in targetLines) {
                val indentLen = line.takeWhile { it == ' ' || it == '\t' }.length
                val indent = line.substring(0, indentLen)
                val rest = line.substring(indentLen)
                if (shouldUncomment) {
                    when {
                        rest.startsWith("$token ") -> {
                            outLines.add(indent + rest.substring(token.length + 1))
                            deltas.add(-(token.length + 1))
                        }
                        rest.startsWith(token) -> {
                            outLines.add(indent + rest.substring(token.length))
                            deltas.add(-token.length)
                        }
                        else -> {
                            outLines.add(line)
                            deltas.add(0)
                        }
                    }
                } else {
                    if (targetLines.size > 1 && line.isBlank()) {
                        outLines.add(line)
                        deltas.add(0)
                    } else {
                        outLines.add(indent + token + " " + rest)
                        deltas.add(token.length + 1)
                    }
                }
            }
            return outLines to deltas
        }

        fun applyRecordLines(
            target: MutableList<String>,
            startLine: Int,
            removeCount: Int,
            insertLines: List<String>
        ) {
            for (i in 0 until removeCount) {
                if (startLine < target.size) target.removeAt(startLine)
            }
            for (i in insertLines.indices) {
                target.add(startLine + i, insertLines[i])
            }
            if (target.isEmpty()) target.add("")
        }

        fun computePinchScaledFontSizeSp(
            currentFontSizeSp: Float,
            scaleFactor: Float,
            scaledDensity: Float,
            minSp: Float = EditorSettings.MIN_FONT_SIZE_SP,
            maxSp: Float = EditorSettings.MAX_FONT_SIZE_SP,
            minDeltaPx: Float = 1.0f
        ): Float? {
            if (!scaleFactor.isFinite() || scaleFactor <= 0f) return null
            val safeDensity = if (scaledDensity.isFinite() && scaledDensity > 0f) scaledDensity else 1f
            val targetSp = (currentFontSizeSp * scaleFactor).coerceIn(minSp, maxSp)
            val deltaPx = abs(targetSp * safeDensity - currentFontSizeSp * safeDensity)
            return if (deltaPx < minDeltaPx) null else targetSp
        }

        fun resolveDeleteKeyAction(keyCode: Int, isCtrlPressed: Boolean): DeleteKeyAction {
            return when (keyCode) {
                KeyEvent.KEYCODE_DEL -> if (isCtrlPressed) DeleteKeyAction.BACKWARD_WORD else DeleteKeyAction.BACKWARD_CHAR
                KeyEvent.KEYCODE_FORWARD_DEL -> if (isCtrlPressed) DeleteKeyAction.FORWARD_WORD else DeleteKeyAction.FORWARD_CHAR
                else -> DeleteKeyAction.NONE
            }
        }

        data class CursorMoveImeSyncDecision(
            val shouldFinishComposingFirst: Boolean,
            val shouldUpdateSelection: Boolean,
            val shouldRestartInput: Boolean
        )

        fun resolveCursorMoveImeSync(
            prevLine: Int,
            prevCol: Int,
            newLine: Int,
            newCol: Int,
            hadComposing: Boolean,
            hadUnflushedText: Boolean,
            isPointerOrExplicitMove: Boolean
        ): CursorMoveImeSyncDecision {
            val positionChanged = (prevLine != newLine) || (prevCol != newCol)
            val shouldRestart = hadComposing || hadUnflushedText || (isPointerOrExplicitMove && positionChanged)
            return CursorMoveImeSyncDecision(
                shouldFinishComposingFirst = hadComposing,
                shouldUpdateSelection = positionChanged || hadComposing || isPointerOrExplicitMove,
                shouldRestartInput = shouldRestart
            )
        }

        fun resolveImeDeleteSyncAction(
            deleted: Boolean,
            hadComposing: Boolean,
            hadEditableContent: Boolean,
            hadUnflushedInput: Boolean,
            forceRestart: Boolean = false
        ): ImeDeleteSyncAction {
            if (!deleted && !hadComposing) {
                return ImeDeleteSyncAction(
                    shouldClearComposing = false,
                    shouldClearEditable = hadEditableContent,
                    shouldUpdateSelection = false,
                    shouldRestartInput = false
                )
            }
            return ImeDeleteSyncAction(
                shouldClearComposing = true,
                shouldClearEditable = true,
                shouldUpdateSelection = true,
                shouldRestartInput = hadComposing || hadEditableContent || hadUnflushedInput || forceRestart
            )
        }

        fun resolveTabKeyAction(isShiftPressed: Boolean, metaState: Int): TabKeyAction {
            val isShift = isShiftPressed || (metaState and KeyEvent.META_SHIFT_MASK) != 0
            return if (isShift) TabKeyAction.OUTDENT else TabKeyAction.INDENT
        }

        fun resolveTouchShiftState(eventMetaState: Int, isHardwareShiftPressed: Boolean): Boolean =
            (eventMetaState and KeyEvent.META_SHIFT_MASK) != 0 || isHardwareShiftPressed

        fun applyShiftClickSelection(
            current: SelectionState,
            clickedLine: Int,
            clickedCol: Int,
            isShift: Boolean
        ): SelectionState {
            return if (isShift) {
                val keepAnchorLine = if (current.anchorLine >= 0 && current.anchorCol >= 0) current.anchorLine else current.cursorLine
                val keepAnchorCol = if (current.anchorLine >= 0 && current.anchorCol >= 0) current.anchorCol else current.cursorCol
                SelectionState(
                    anchorLine = keepAnchorLine,
                    anchorCol = keepAnchorCol,
                    cursorLine = clickedLine,
                    cursorCol = clickedCol
                )
            } else {
                SelectionState(
                    anchorLine = -1,
                    anchorCol = -1,
                    cursorLine = clickedLine,
                    cursorCol = clickedCol
                )
            }
        }

        fun outdentSingleLine(line: String, tabWidth: Int): Pair<String, Int> {
            if (line.isEmpty()) return line to 0
            if (line[0] == '\t') {
                return line.substring(1) to 1
            }
            val maxSpaces = tabWidth.coerceIn(1, 8)
            var removeCount = 0
            while (removeCount < maxSpaces && removeCount < line.length && line[removeCount] == ' ') {
                removeCount++
            }
            return if (removeCount > 0) line.substring(removeCount) to removeCount else line to 0
        }

        fun applyTabIndentOnSingleLine(line: String, cursorCol: Int, tabStr: String): Pair<String, Int> {
            val safeCol = cursorCol.coerceIn(0, line.length)
            return (line.substring(0, safeCol) + tabStr + line.substring(safeCol)) to (safeCol + tabStr.length)
        }

        fun applyShiftTabOutdentOnSingleLine(line: String, cursorCol: Int, tabWidth: Int): Pair<String, Int> {
            val (updated, removed) = outdentSingleLine(line, tabWidth)
            val newCol = (cursorCol - removed).coerceIn(0, updated.length)
            return updated to newCol
        }

        fun applyShiftTabOutdentOnLines(targetLines: List<String>, tabWidth: Int): Pair<List<String>, List<Int>> {
            val newLines = ArrayList<String>(targetLines.size)
            val removedCounts = ArrayList<Int>(targetLines.size)
            for (line in targetLines) {
                val (updated, removed) = outdentSingleLine(line, tabWidth)
                newLines.add(updated)
                removedCounts.add(removed)
            }
            return newLines to removedCounts
        }

        private val MD_ORDERED_LIST_PREFIX_REGEX = Regex("""^(\d+)\.\s""")
        private val MD_EMPTY_QUOTE_REGEX = Regex("""^(?:>[ \t]*)+$""")
        private val MD_QUOTE_PREFIX_REGEX = Regex("""^((?:>[ \t]*)*>[ \t]+)""")

        data class ListPrefixMatch(
            val prefix: String,
            val nextPrefix: String,
            val isEmptyItem: Boolean
        )

        fun matchListPrefix(line: String, indentLen: Int): ListPrefixMatch? {
            val rest = line.substring(indentLen.coerceIn(0, line.length))
            return when {
                rest.startsWith("- [ ] ") -> ListPrefixMatch("- [ ] ", "- [ ] ", rest.length == 6)
                rest.startsWith("- [x] ") || rest.startsWith("- [X] ") -> ListPrefixMatch(rest.substring(0, 6), "- [ ] ", rest.length == 6)
                rest.startsWith("- ") -> ListPrefixMatch("- ", "- ", rest.length == 2)
                rest.startsWith("* ") -> ListPrefixMatch("* ", "* ", rest.length == 2)
                MD_EMPTY_QUOTE_REGEX.matches(rest) -> {
                    val nextPrefix = if (rest.endsWith(" ") || rest.endsWith("\t")) rest else "$rest "
                    ListPrefixMatch(rest, nextPrefix, isEmptyItem = true)
                }
                else -> {
                    val quoteMatch = MD_QUOTE_PREFIX_REGEX.find(rest)
                    if (quoteMatch != null) {
                        val p = quoteMatch.groupValues[1]
                        return ListPrefixMatch(p, p, rest.length == p.length)
                    }
                    val m = MD_ORDERED_LIST_PREFIX_REGEX.find(rest)
                    if (m != null) {
                        val num = m.groupValues[1].toIntOrNull() ?: 1
                        val p = m.value
                        ListPrefixMatch(p, "${num + 1}. ", rest.length == p.length)
                    } else null
                }
            }
        }

        fun tryAutoExpandMarkdownCheckboxOnSpace(
            line: String,
            cursorCol: Int,
            lang: SyntaxHighlighter.Lang
        ): Pair<String, Int>? {
            if (lang != SyntaxHighlighter.Lang.MARKDOWN) return null
            val safeCol = cursorCol.coerceIn(0, line.length)
            val before = line.substring(0, safeCol)
            val indentLen = before.takeWhile { it == ' ' || it == '\t' }.length
            val tokenBeforeCursor = before.substring(indentLen)
            if (tokenBeforeCursor != "[]" && tokenBeforeCursor != "[ ]") return null
            val indent = before.substring(0, indentLen)
            val after = line.substring(safeCol)
            val replacedPrefix = "$indent- [ ] "
            return (replacedPrefix + after) to replacedPrefix.length
        }

        fun applySmartEnterOnLines(
            targetLines: MutableList<String>,
            cursorLine: Int,
            cursorCol: Int,
            autoIndent: Boolean = true,
            lang: SyntaxHighlighter.Lang = SyntaxHighlighter.Lang.MARKDOWN
        ): Pair<Int, Int> {
            if (targetLines.isEmpty()) {
                targetLines.add("")
                targetLines.add("")
                return 1 to 0
            }
            val safeLine = cursorLine.coerceIn(0, targetLines.lastIndex)
            val current = targetLines[safeLine]
            val safeCol = cursorCol.coerceIn(0, current.length)
            val indentLen = current.takeWhile { it == ' ' || it == '\t' }.length
            val prefixIndent = current.substring(0, min(indentLen, safeCol))
            val listMatch = resolveSmartEnterListPrefix(current, indentLen, lang)
            if (listMatch != null && safeCol >= indentLen + listMatch.prefix.length) {
                if (listMatch.isEmptyItem && safeCol == current.length) {
                    targetLines[safeLine] = ""
                    return safeLine to 0
                }
                val insertText = "\n$prefixIndent${listMatch.nextPrefix}"
                val parts = insertText.split('\n')
                val firstLine = current.substring(0, safeCol) + parts[0]
                val secondLine = parts[1] + current.substring(safeCol)
                targetLines[safeLine] = firstLine
                targetLines.add(safeLine + 1, secondLine)
                return (safeLine + 1) to parts[1].length
            }
            val insertIndent = if (autoIndent) prefixIndent else ""
            val firstLine = current.substring(0, safeCol)
            val secondLine = insertIndent + current.substring(safeCol)
            targetLines[safeLine] = firstLine
            targetLines.add(safeLine + 1, secondLine)
            return (safeLine + 1) to insertIndent.length
        }

        fun isHangulChar(ch: Char): Boolean =
            ch in '\uAC00'..'\uD7A3' ||
                ch in '\u1100'..'\u11FF' ||
                ch in '\u3130'..'\u318F' ||
                ch in '\uA960'..'\uA97F' ||
                ch in '\uD7B0'..'\uD7FF'

        fun isNonHangulNonWordDelimiter(text: String): Boolean =
            text.isNotEmpty() && text.none { isHangulChar(it) || it.isLetterOrDigit() }

        internal fun resolveSmartEnterListPrefix(
            line: String,
            indentLen: Int,
            lang: SyntaxHighlighter.Lang
        ): ListPrefixMatch? = if (lang == SyntaxHighlighter.Lang.MARKDOWN) {
            matchListPrefix(line, indentLen)
        } else {
            null
        }

        private fun isCjkIdeograph(ch: Char): Boolean =
            ch in '\u4E00'..'\u9FFF' || ch in '\u3400'..'\u4DBF' || ch in '\uF900'..'\uFAFF'

        fun shouldFinalizeHangulComposing(
            line: String,
            composingStart: Int,
            composingEnd: Int,
            incomingText: String
        ): Boolean {
            if (composingStart < 0 || composingEnd <= composingStart || composingEnd > line.length || incomingText.isEmpty()) {
                return false
            }
            val composingText = line.substring(composingStart, composingEnd)
            return composingText.any(::isHangulChar) &&
                incomingText.none(::isHangulChar) &&
                incomingText.none(::isCjkIdeograph)
        }

        fun resolveEditorInputType(): Int =
            InputType.TYPE_CLASS_TEXT or
                InputType.TYPE_TEXT_FLAG_MULTI_LINE or
                InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS

        fun applyDeleteBackwardOnSingleLine(
            line: String,
            cursorCol: Int,
            composingStart: Int,
            composingEnd: Int,
            emptyAutoPair: Boolean = false
        ): LineImeEditResult {
            val safeCol = cursorCol.coerceIn(0, line.length)
            if (safeCol > 0) {
                val removeEnd = if (composingStart < 0 && emptyAutoPair && safeCol < line.length) {
                    safeCol + 1
                } else {
                    safeCol
                }
                val updated = line.removeRange(safeCol - 1, removeEnd)
                return LineImeEditResult(updated, safeCol - 1, -1, -1, true)
            }
            if (composingStart >= 0 && composingEnd > composingStart && composingStart < line.length) {
                val safeEnd = min(line.length, composingEnd)
                val updated = line.removeRange(composingStart, safeEnd)
                return LineImeEditResult(updated, composingStart, -1, -1, true)
            }
            return LineImeEditResult(line, safeCol, -1, -1, false)
        }

        fun applyImeTextOnSingleLine(
            line: String,
            cursorCol: Int,
            composingStart: Int,
            composingEnd: Int,
            text: String,
            isComposing: Boolean
        ): LineImeEditResult {
            var effCursorCol = cursorCol.coerceIn(0, line.length)
            var effCompStart = composingStart
            var effCompEnd = composingEnd
            val flushedHangul = shouldFinalizeHangulComposing(line, effCompStart, effCompEnd, text)
            if (flushedHangul) {
                effCursorCol = effCompEnd
                effCompStart = -1
                effCompEnd = -1
            }
            val effectiveIsComposing = isComposing &&
                text.isNotEmpty() &&
                !flushedHangul &&
                !isNonHangulNonWordDelimiter(text)
            val hasValidComposing = effCompStart >= 0 && effCompEnd >= effCompStart && effCompEnd <= line.length
            val replaceStart = if (hasValidComposing) effCompStart else effCursorCol
            val replaceEnd = if (hasValidComposing) effCompEnd else effCursorCol
            val updated = line.substring(0, replaceStart) + text + line.substring(replaceEnd)
            val nextCursorCol = replaceStart + text.length
            return if (effectiveIsComposing && text.isNotEmpty()) {
                LineImeEditResult(updated, nextCursorCol, replaceStart, nextCursorCol, true)
            } else {
                LineImeEditResult(updated, nextCursorCol, -1, -1, replaceStart != replaceEnd || text.isNotEmpty())
            }
        }
    }
}