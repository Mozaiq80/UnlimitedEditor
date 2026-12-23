package com.custom.unlimitededitor

import android.app.Dialog
import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.text.InputType
import android.text.SpannableString
import android.text.Spanned
import android.text.TextUtils
import android.text.style.BackgroundColorSpan
import android.view.Gravity
import android.view.KeyEvent
import android.view.MotionEvent
import android.view.View
import android.view.ViewGroup
import android.view.Window
import android.view.WindowManager
import android.view.inputmethod.EditorInfo
import android.view.inputmethod.InputMethodManager
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.HorizontalScrollView
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import android.widget.Toast
import kotlin.math.max
import kotlin.math.min

class DiffLocationMinimapView(context: Context) : View(context) {

    private val density = context.resources.displayMetrics.density
    private val trackPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.parseColor("#E2E8F0")
        style = Paint.Style.FILL
    }
    private val trackBorderPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.parseColor("#CBD5E1")
        style = Paint.Style.STROKE
        strokeWidth = max(1f, density)
    }
    private val changedPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.parseColor("#EAB308")
        style = Paint.Style.FILL
    }
    private val addedPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.parseColor("#22C55E")
        style = Paint.Style.FILL
    }
    private val deletedPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.parseColor("#EF4444")
        style = Paint.Style.FILL
    }
    private val activeBlockBorderPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.parseColor("#0284C7")
        style = Paint.Style.STROKE
        strokeWidth = max(2f, 2f * density)
    }
    private val viewportFillPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.argb(46, 15, 23, 42)
        style = Paint.Style.FILL
    }
    private val viewportBorderPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.argb(145, 15, 23, 42)
        style = Paint.Style.STROKE
        strokeWidth = max(1f, density)
    }
    private val drawRect = RectF()

    private var rows: List<DiffEngine.SideBySideRow> = emptyList()
    private var activeBlockId: Int = -1
    private var viewportStartFraction: Float = 0f
    private var viewportEndFraction: Float = 1f

    var onScrubRow: ((rowIndex: Int, isFinished: Boolean) -> Unit)? = null

    fun setDiffData(visibleRows: List<DiffEngine.SideBySideRow>, activeBlock: Int) {
        rows = visibleRows
        activeBlockId = activeBlock
        invalidate()
    }

    fun setActiveBlock(activeBlock: Int) {
        if (activeBlockId != activeBlock) {
            activeBlockId = activeBlock
            invalidate()
        }
    }

    fun setViewportFractions(startFraction: Float, endFraction: Float) {
        val clampedStart = startFraction.coerceIn(0f, 1f)
        val clampedEnd = endFraction.coerceIn(clampedStart, 1f)
        if (viewportStartFraction != clampedStart || viewportEndFraction != clampedEnd) {
            viewportStartFraction = clampedStart
            viewportEndFraction = clampedEnd
            invalidate()
        }
    }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        val w = width.toFloat()
        val h = height.toFloat()
        if (w <= 0f || h <= 0f) return

        canvas.drawRect(0f, 0f, w, h, trackPaint)
        canvas.drawLine(0.5f, 0f, 0.5f, h, trackBorderPaint)
        canvas.drawLine(w - 0.5f, 0f, w - 0.5f, h, trackBorderPaint)

        val total = rows.size
        if (total > 0) {
            val totalF = total.toFloat()
            val padX = 2f * density
            val minBandH = max(2.5f * density, h / totalF)

            var activeFirst = -1
            var activeLast = -1
            var i = 0
            while (i < total) {
                val row = rows[i]
                if (activeBlockId >= 0 && row.blockId == activeBlockId) {
                    if (activeFirst < 0) activeFirst = i
                    activeLast = i
                }
                val paint = when (row.type) {
                    DiffEngine.RowType.CHANGED -> changedPaint
                    DiffEngine.RowType.ADD -> addedPaint
                    DiffEngine.RowType.DEL -> deletedPaint
                    DiffEngine.RowType.EQUAL, DiffEngine.RowType.IGNORED -> null
                }
                if (paint == null) {
                    i++
                    continue
                }
                val runStart = i
                val runType = row.type
                while (i + 1 < total && rows[i + 1].type == runType) {
                    i++
                    if (activeBlockId >= 0 && rows[i].blockId == activeBlockId) {
                        if (activeFirst < 0) activeFirst = i
                        activeLast = i
                    }
                }
                val top = (runStart / totalF) * h
                val bottom = max(top + minBandH, ((i + 1) / totalF) * h).coerceAtMost(h)
                drawRect.set(padX, top, max(padX + 1f, w - padX), bottom)
                canvas.drawRect(drawRect, paint)
                i++
            }

            if (activeFirst >= 0 && activeLast >= activeFirst) {
                val borderInset = activeBlockBorderPaint.strokeWidth * 0.5f
                val aTop = (activeFirst / totalF) * h
                val aBottom = max(aTop + max(4f * density, minBandH), ((activeLast + 1) / totalF) * h).coerceAtMost(h)
                drawRect.set(
                    borderInset,
                    aTop.coerceIn(borderInset, max(borderInset, h - borderInset)),
                    max(borderInset + 1f, w - borderInset),
                    aBottom.coerceIn(borderInset, max(borderInset, h - borderInset))
                )
                canvas.drawRect(drawRect, activeBlockBorderPaint)
            }
        }

        val minVpH = min(h, 12f * density)
        var vpTop = viewportStartFraction * h
        var vpBottom = viewportEndFraction * h
        if (vpBottom - vpTop < minVpH) {
            val mid = (vpTop + vpBottom) * 0.5f
            vpTop = (mid - minVpH * 0.5f).coerceIn(0f, max(0f, h - minVpH))
            vpBottom = (vpTop + minVpH).coerceAtMost(h)
        }
        val vpInset = viewportBorderPaint.strokeWidth * 0.5f
        drawRect.set(
            vpInset,
            vpTop.coerceIn(vpInset, max(vpInset, h - vpInset)),
            max(vpInset + 1f, w - vpInset),
            vpBottom.coerceIn(vpInset, max(vpInset, h - vpInset))
        )
        canvas.drawRect(drawRect, viewportFillPaint)
        canvas.drawRect(drawRect, viewportBorderPaint)
    }

    override fun onTouchEvent(event: MotionEvent): Boolean {
        if (rows.isEmpty() || height <= 0) return super.onTouchEvent(event)
        when (event.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                parent?.requestDisallowInterceptTouchEvent(true)
                val targetRow = DiffEngine.mapMinimapYToRowIndex(event.y, height.toFloat(), rows.size)
                onScrubRow?.invoke(targetRow, false)
                return true
            }
            MotionEvent.ACTION_MOVE -> {
                val targetRow = DiffEngine.mapMinimapYToRowIndex(event.y, height.toFloat(), rows.size)
                onScrubRow?.invoke(targetRow, false)
                return true
            }
            MotionEvent.ACTION_UP -> {
                val targetRow = DiffEngine.mapMinimapYToRowIndex(event.y, height.toFloat(), rows.size)
                onScrubRow?.invoke(targetRow, true)
                performClick()
                return true
            }
            MotionEvent.ACTION_CANCEL -> {
                val targetRow = DiffEngine.mapMinimapYToRowIndex(event.y, height.toFloat(), rows.size)
                onScrubRow?.invoke(targetRow, true)
                return true
            }
        }
        return super.onTouchEvent(event)
    }

    override fun performClick(): Boolean {
        super.performClick()
        return true
    }
}

object DiffEngine {

    enum class RowType { EQUAL, CHANGED, ADD, DEL, IGNORED }

    enum class DiffSide { LEFT, RIGHT }

    data class InlineLineEditTarget(
        val side: DiffSide,
        val rowIndex: Int,
        val lineIndex: Int?,
        val insertIndex: Int,
        val initialText: String,
        val oppositeText: String
    )

    data class DiffOptions(
        val ignoreWhitespace: Boolean = false,
        val ignoreBlankLines: Boolean = false
    )

    data class InlineDiffRange(
        val start: Int,
        val endExclusive: Int
    )

    data class SideBySideRow(
        val type: RowType,
        val leftLineIdx: Int?,
        val rightLineIdx: Int?,
        val leftText: String,
        val rightText: String,
        val blockId: Int
    )

    data class DiffResult(
        val rows: List<SideBySideRow>,
        val blockStartRowIndices: List<Int>,
        val changedCount: Int,
        val addedCount: Int,
        val deletedCount: Int,
        val truncated: Boolean,
        val ignoredCount: Int = 0
    )

    data class DiffBlock(
        val blockId: Int,
        val startRowIdx: Int,
        val endRowIdx: Int,
        val leftStart: Int,
        val leftEnd: Int,
        val rightStart: Int,
        val rightEnd: Int
    )

    private const val SIMILARITY_THRESHOLD = 0.45
    private const val MAX_ALIGN_CELLS = 40_000
    private const val MAX_LCS_CHARS = 160

    fun normalizeLineForCompare(line: String, ignoreWhitespace: Boolean): String {
        if (!ignoreWhitespace) return line
        val sb = StringBuilder(line.length)
        for (ch in line) {
            if (!ch.isWhitespace()) sb.append(ch)
        }
        return sb.toString()
    }

    fun computeInlineDiffRange(src: String, other: String): InlineDiffRange? {
        if (src.isEmpty() || src == other) return null
        val minLen = min(src.length, other.length)
        var prefix = 0
        while (prefix < minLen && src[prefix] == other[prefix]) {
            prefix++
        }
        var suffix = 0
        while (suffix < (minLen - prefix) &&
            src[src.length - 1 - suffix] == other[other.length - 1 - suffix]
        ) {
            suffix++
        }
        val diffEnd = src.length - suffix
        if (diffEnd <= prefix) return null
        return InlineDiffRange(prefix, diffEnd)
    }

    fun computeLineSimilarity(left: String, right: String): Double {
        if (left == right) return 1.0
        val a = left.trim()
        val b = right.trim()
        if (a.isEmpty() && b.isEmpty()) return 1.0
        if (a.isEmpty() || b.isEmpty()) return 0.0
        if (a == b) return 1.0

        val minLen = min(a.length, b.length)
        var prefix = 0
        while (prefix < minLen && a[prefix] == b[prefix]) {
            prefix++
        }
        var suffix = 0
        while (suffix < (minLen - prefix) &&
            a[a.length - 1 - suffix] == b[b.length - 1 - suffix]
        ) {
            suffix++
        }
        val midAStart = prefix
        val midAEnd = a.length - suffix
        val midBStart = prefix
        val midBEnd = b.length - suffix

        val lcsMid = if (midAEnd > midAStart && midBEnd > midBStart) {
            computeCharLcsLength(
                a,
                midAStart,
                min(midAEnd, midAStart + MAX_LCS_CHARS),
                b,
                midBStart,
                min(midBEnd, midBStart + MAX_LCS_CHARS)
            )
        } else 0

        val common = prefix + suffix + lcsMid
        return (2.0 * common) / (a.length + b.length).toDouble()
    }

    private fun computeCharLcsLength(
        a: String,
        aStart: Int,
        aEnd: Int,
        b: String,
        bStart: Int,
        bEnd: Int
    ): Int {
        val lenA = aEnd - aStart
        val lenB = bEnd - bStart
        if (lenA <= 0 || lenB <= 0) return 0
        var prev = IntArray(lenB + 1)
        var curr = IntArray(lenB + 1)
        for (i in 0 until lenA) {
            val chA = a[aStart + i]
            for (j in 0 until lenB) {
                curr[j + 1] = if (chA == b[bStart + j]) {
                    prev[j] + 1
                } else {
                    max(prev[j + 1], curr[j])
                }
            }
            val tmp = prev
            prev = curr
            curr = tmp
        }
        return prev[lenB]
    }

    fun alignSimilarLines(
        leftLines: List<String>,
        rightLines: List<String>,
        similarityThreshold: Double = SIMILARITY_THRESHOLD
    ): List<Pair<Int?, Int?>> {
        val p = leftLines.size
        val q = rightLines.size
        if (p == 0 && q == 0) return emptyList()
        if (p == 0) return List(q) { null to it }
        if (q == 0) return List(p) { it to null }
        if (p == 1 && q == 1) return listOf(0 to 0)

        if (p.toLong() * q.toLong() > MAX_ALIGN_CELLS) {
            val count = max(p, q)
            return List(count) { k ->
                (if (k < p) k else null) to (if (k < q) k else null)
            }
        }

        val sim = Array(p) { i ->
            DoubleArray(q) { j ->
                computeLineSimilarity(leftLines[i], rightLines[j])
            }
        }
        val dp = Array(p + 1) { DoubleArray(q + 1) }
        for (i in p - 1 downTo 0) {
            for (j in q - 1 downTo 0) {
                var best = max(dp[i + 1][j], dp[i][j + 1])
                if (sim[i][j] >= similarityThreshold) {
                    val matchScore = sim[i][j] + dp[i + 1][j + 1]
                    if (matchScore >= best) best = matchScore
                }
                dp[i][j] = best
            }
        }

        val anchors = ArrayList<Pair<Int, Int>>()
        var i = 0
        var j = 0
        while (i < p && j < q) {
            val s = sim[i][j]
            val skipL = dp[i + 1][j]
            val skipR = dp[i][j + 1]
            if (s >= similarityThreshold && s + dp[i + 1][j + 1] >= max(skipL, skipR) - 1e-9) {
                anchors.add(i to j)
                i++
                j++
            } else if (skipL >= skipR) {
                i++
            } else {
                j++
            }
        }

        val aligned = ArrayList<Pair<Int?, Int?>>(p + q)
        fun emitUnmatchedGap(lFrom: Int, lTo: Int, rFrom: Int, rTo: Int) {
            val lCount = lTo - lFrom
            val rCount = rTo - rFrom
            val pairCount = max(lCount, rCount)
            for (k in 0 until pairCount) {
                val lIdx = if (k < lCount) lFrom + k else null
                val rIdx = if (k < rCount) rFrom + k else null
                aligned.add(lIdx to rIdx)
            }
        }

        var prevL = 0
        var prevR = 0
        for ((aL, aR) in anchors) {
            emitUnmatchedGap(prevL, aL, prevR, aR)
            aligned.add(aL to aR)
            prevL = aL + 1
            prevR = aR + 1
        }
        emitUnmatchedGap(prevL, p, prevR, q)
        return aligned
    }

    fun mapMinimapYToRowIndex(touchY: Float, viewHeight: Float, totalRows: Int): Int {
        if (totalRows <= 0 || viewHeight <= 0f) return 0
        val ratio = (touchY / viewHeight).coerceIn(0f, 1f)
        return (ratio * totalRows).toInt().coerceIn(0, totalRows - 1)
    }

    fun computeDiffBlocks(diff: DiffResult): List<DiffBlock> {
        if (diff.blockStartRowIndices.isEmpty()) return emptyList()
        val blocks = ArrayList<DiffBlock>(diff.blockStartRowIndices.size)
        for (blockId in diff.blockStartRowIndices.indices) {
            val startRow = diff.blockStartRowIndices[blockId]
            var endRow = startRow
            while (endRow + 1 < diff.rows.size && diff.rows[endRow + 1].blockId == blockId) {
                endRow++
            }
            val blockRows = diff.rows.subList(startRow, endRow + 1)
            val leftIndices = blockRows.mapNotNull { it.leftLineIdx }
            val rightIndices = blockRows.mapNotNull { it.rightLineIdx }

            val (leftStart, leftEnd) = if (leftIndices.isNotEmpty()) {
                leftIndices.first() to (leftIndices.last() + 1)
            } else {
                val prevLeft = diff.rows.take(startRow).mapNotNull { it.leftLineIdx }.lastOrNull()
                val pos = (prevLeft ?: -1) + 1
                pos to pos
            }

            val (rightStart, rightEnd) = if (rightIndices.isNotEmpty()) {
                rightIndices.first() to (rightIndices.last() + 1)
            } else {
                val prevRight = diff.rows.take(startRow).mapNotNull { it.rightLineIdx }.lastOrNull()
                val pos = (prevRight ?: -1) + 1
                pos to pos
            }

            blocks.add(
                DiffBlock(
                    blockId = blockId,
                    startRowIdx = startRow,
                    endRowIdx = endRow,
                    leftStart = leftStart,
                    leftEnd = leftEnd,
                    rightStart = rightStart,
                    rightEnd = rightEnd
                )
            )
        }
        return blocks
    }

    fun computeDiffBlocks(
        leftLines: List<String>,
        rightLines: List<String>,
        maxCompareLines: Int = 3000,
        options: DiffOptions = DiffOptions()
    ): List<DiffBlock> {
        return computeDiffBlocks(compare(leftLines, rightLines, maxCompareLines, options))
    }

    fun applyBlockToLeft(
        leftLines: List<String>,
        rightLines: List<String>,
        block: DiffBlock
    ): MutableList<String> {
        val lStart = block.leftStart.coerceIn(0, leftLines.size)
        val lEnd = block.leftEnd.coerceIn(lStart, leftLines.size)
        val rStart = block.rightStart.coerceIn(0, rightLines.size)
        val rEnd = block.rightEnd.coerceIn(rStart, rightLines.size)

        val merged = ArrayList<String>(leftLines.size - (lEnd - lStart) + (rEnd - rStart))
        merged.addAll(leftLines.subList(0, lStart))
        merged.addAll(rightLines.subList(rStart, rEnd))
        merged.addAll(leftLines.subList(lEnd, leftLines.size))
        return merged
    }

    fun applyBlockToRight(
        leftLines: List<String>,
        rightLines: List<String>,
        block: DiffBlock
    ): MutableList<String> {
        val rStart = block.rightStart.coerceIn(0, rightLines.size)
        val rEnd = block.rightEnd.coerceIn(rStart, rightLines.size)
        val lStart = block.leftStart.coerceIn(0, leftLines.size)
        val lEnd = block.leftEnd.coerceIn(lStart, leftLines.size)

        val merged = ArrayList<String>(rightLines.size - (rEnd - rStart) + (lEnd - lStart))
        merged.addAll(rightLines.subList(0, rStart))
        merged.addAll(leftLines.subList(lStart, lEnd))
        merged.addAll(rightLines.subList(rEnd, rightLines.size))
        return merged
    }

    private data class MergeSnapshot(
        val leftLines: List<String>,
        val rightLines: List<String>?,
        val activeBlockIdx: Int,
        val leftDirty: Boolean,
        val rightDirty: Boolean
    )

    fun resolveInlineEditTarget(
        rows: List<SideBySideRow>,
        rowIndex: Int,
        side: DiffSide,
        leftSize: Int,
        rightSize: Int
    ): InlineLineEditTarget? {
        if (rowIndex !in rows.indices) return null
        val row = rows[rowIndex]
        return when (side) {
            DiffSide.LEFT -> {
                val existingIdx = row.leftLineIdx
                val insertIdx = if (existingIdx != null) {
                    existingIdx
                } else {
                    val prevLeft = (rowIndex - 1 downTo 0).firstNotNullOfOrNull { rows[it].leftLineIdx }
                    ((prevLeft ?: -1) + 1).coerceIn(0, leftSize)
                }
                InlineLineEditTarget(
                    side = DiffSide.LEFT,
                    rowIndex = rowIndex,
                    lineIndex = existingIdx,
                    insertIndex = insertIdx,
                    initialText = if (existingIdx != null) row.leftText else "",
                    oppositeText = row.rightText
                )
            }
            DiffSide.RIGHT -> {
                val existingIdx = row.rightLineIdx
                val insertIdx = if (existingIdx != null) {
                    existingIdx
                } else {
                    val prevRight = (rowIndex - 1 downTo 0).firstNotNullOfOrNull { rows[it].rightLineIdx }
                    ((prevRight ?: -1) + 1).coerceIn(0, rightSize)
                }
                InlineLineEditTarget(
                    side = DiffSide.RIGHT,
                    rowIndex = rowIndex,
                    lineIndex = existingIdx,
                    insertIndex = insertIdx,
                    initialText = if (existingIdx != null) row.rightText else "",
                    oppositeText = row.leftText
                )
            }
        }
    }

    class DiffEditSession(
        val leftLines: MutableList<String>,
        val rightLines: MutableList<String>?,
        val rightReadOnly: Boolean = (rightLines == null),
        initialOptions: DiffOptions = DiffOptions()
    ) {
        var options: DiffOptions = initialOptions
            private set
        var currentResult: DiffResult = compare(leftLines, rightLines ?: emptyList(), options = options)
            private set
        var activeBlockIdx: Int = if (currentResult.blockStartRowIndices.isNotEmpty()) 0 else -1
        var leftDirty: Boolean = false
            private set
        var rightDirty: Boolean = false
            private set

        val canEditRight: Boolean
            get() = rightLines != null && !rightReadOnly

        private val undoStack = ArrayDeque<MergeSnapshot>()
        private val redoStack = ArrayDeque<MergeSnapshot>()

        fun canUndo(): Boolean = undoStack.isNotEmpty()
        fun canRedo(): Boolean = redoStack.isNotEmpty()

        private fun captureSnapshot(): MergeSnapshot = MergeSnapshot(
            leftLines = leftLines.toList(),
            rightLines = if (canEditRight) rightLines?.toList() else null,
            activeBlockIdx = activeBlockIdx,
            leftDirty = leftDirty,
            rightDirty = rightDirty
        )

        private fun pushUndoSnapshot() {
            if (undoStack.size >= 50) undoStack.removeFirst()
            undoStack.addLast(captureSnapshot())
            redoStack.clear()
        }

        private fun restoreSnapshot(snap: MergeSnapshot) {
            leftLines.clear()
            leftLines.addAll(snap.leftLines)
            if (canEditRight && rightLines != null && snap.rightLines != null) {
                rightLines.clear()
                rightLines.addAll(snap.rightLines)
            }
            leftDirty = snap.leftDirty
            rightDirty = snap.rightDirty
            currentResult = compare(leftLines, rightLines ?: emptyList(), options = options)
            activeBlockIdx = if (currentResult.blockStartRowIndices.isEmpty()) -1
            else snap.activeBlockIdx.coerceIn(0, currentResult.blockStartRowIndices.size - 1)
        }

        fun resolveEditTarget(rowIndex: Int, side: DiffSide): InlineLineEditTarget? {
            return resolveInlineEditTarget(
                rows = currentResult.rows,
                rowIndex = rowIndex,
                side = side,
                leftSize = leftLines.size,
                rightSize = rightLines?.size ?: 0
            )
        }

        fun editLine(rowIndex: Int, side: DiffSide, newText: String): Boolean {
            if (side == DiffSide.RIGHT && !canEditRight) return false
            val targetBuffer = if (side == DiffSide.LEFT) leftLines else (rightLines ?: return false)
            val target = resolveEditTarget(rowIndex, side) ?: return false

            val normalized = newText.replace("\r\n", "\n").replace('\r', '\n')
            val cleanLines = normalized.split('\n')

            val existingIdx = target.lineIndex
            if (existingIdx != null && existingIdx in targetBuffer.indices &&
                cleanLines.size == 1 && targetBuffer[existingIdx] == cleanLines[0]
            ) {
                return false
            }

            pushUndoSnapshot()
            if (existingIdx != null && existingIdx in targetBuffer.indices) {
                if (cleanLines.size == 1) {
                    targetBuffer[existingIdx] = cleanLines[0]
                } else {
                    targetBuffer.removeAt(existingIdx)
                    targetBuffer.addAll(existingIdx, cleanLines)
                }
            } else {
                val safeInsert = target.insertIndex.coerceIn(0, targetBuffer.size)
                targetBuffer.addAll(safeInsert, cleanLines)
            }

            if (side == DiffSide.LEFT) leftDirty = true else rightDirty = true
            currentResult = compare(leftLines, rightLines ?: emptyList(), options = options)
            activeBlockIdx = if (currentResult.blockStartRowIndices.isEmpty()) -1
            else activeBlockIdx.coerceIn(0, currentResult.blockStartRowIndices.size - 1)
            return true
        }

        fun mergeActiveBlock(copyRightToLeft: Boolean): Boolean {
            if (activeBlockIdx < 0 || activeBlockIdx >= currentResult.blockStartRowIndices.size) return false
            if (!copyRightToLeft && !canEditRight) return false

            val blocks = computeDiffBlocks(currentResult)
            val activeBlock = blocks.getOrNull(activeBlockIdx) ?: return false

            pushUndoSnapshot()
            if (copyRightToLeft) {
                val mergedLeft = applyBlockToLeft(leftLines, rightLines ?: emptyList(), activeBlock)
                leftLines.clear()
                leftLines.addAll(mergedLeft.ifEmpty { listOf("") })
                leftDirty = true
            } else {
                val targetRight = rightLines ?: return false
                val mergedRight = applyBlockToRight(leftLines, targetRight, activeBlock)
                targetRight.clear()
                targetRight.addAll(mergedRight.ifEmpty { listOf("") })
                rightDirty = true
            }

            currentResult = compare(leftLines, rightLines ?: emptyList(), options = options)
            activeBlockIdx = if (currentResult.blockStartRowIndices.isEmpty()) -1
            else min(activeBlockIdx, currentResult.blockStartRowIndices.size - 1)
            return true
        }

        fun undo(): Boolean {
            val snap = undoStack.removeLastOrNull() ?: return false
            redoStack.addLast(captureSnapshot())
            restoreSnapshot(snap)
            return true
        }

        fun redo(): Boolean {
            val snap = redoStack.removeLastOrNull() ?: return false
            undoStack.addLast(captureSnapshot())
            restoreSnapshot(snap)
            return true
        }

        fun updateOptions(newOptions: DiffOptions) {
            options = newOptions
            currentResult = compare(leftLines, rightLines ?: emptyList(), options = options)
            activeBlockIdx = if (currentResult.blockStartRowIndices.isEmpty()) -1
            else activeBlockIdx.coerceIn(0, currentResult.blockStartRowIndices.size - 1)
        }
    }

    fun compare(
        leftLines: List<String>,
        rightLines: List<String>,
        maxCompareLines: Int = 3000,
        options: DiffOptions = DiffOptions()
    ): DiffResult {
        val truncated = leftLines.size > maxCompareLines || rightLines.size > maxCompareLines
        val a = if (leftLines.size > maxCompareLines) leftLines.subList(0, maxCompareLines) else leftLines
        val b = if (rightLines.size > maxCompareLines) rightLines.subList(0, maxCompareLines) else rightLines

        val n = a.size
        val m = b.size

        val leftActive = ArrayList<Int>(n)
        for (i in 0 until n) {
            if (!options.ignoreBlankLines || a[i].isNotBlank()) leftActive.add(i)
        }
        val rightActive = ArrayList<Int>(m)
        for (j in 0 until m) {
            if (!options.ignoreBlankLines || b[j].isNotBlank()) rightActive.add(j)
        }

        val nA = leftActive.size
        val mA = rightActive.size
        val aKeys = Array(nA) { idx -> normalizeLineForCompare(a[leftActive[idx]], options.ignoreWhitespace) }
        val bKeys = Array(mA) { idx -> normalizeLineForCompare(b[rightActive[idx]], options.ignoreWhitespace) }

        val dp = Array(nA + 1) { IntArray(mA + 1) }
        for (i in nA - 1 downTo 0) {
            for (j in mA - 1 downTo 0) {
                dp[i][j] = if (aKeys[i] == bKeys[j]) dp[i + 1][j + 1] + 1 else max(dp[i + 1][j], dp[i][j + 1])
            }
        }

        val matches = ArrayList<Pair<Int, Int>>(min(nA, mA))
        var u = 0
        var v = 0
        while (u < nA && v < mA) {
            if (aKeys[u] == bKeys[v]) {
                matches.add(leftActive[u] to rightActive[v])
                u++
                v++
            } else if (dp[u + 1][v] >= dp[u][v + 1]) {
                u++
            } else {
                v++
            }
        }

        val rows = ArrayList<SideBySideRow>(max(n, m))
        val blockStarts = ArrayList<Int>()
        var changedCnt = 0
        var addedCnt = 0
        var deletedCnt = 0
        var ignoredCnt = 0

        fun emitBlankIgnoredSegment(lFrom: Int, lTo: Int, rFrom: Int, rTo: Int) {
            val lCount = lTo - lFrom
            val rCount = rTo - rFrom
            val pairCount = max(lCount, rCount)
            for (k in 0 until pairCount) {
                val lIdx = if (k < lCount) lFrom + k else null
                val rIdx = if (k < rCount) rFrom + k else null
                when {
                    lIdx != null && rIdx != null -> {
                        val lText = a[lIdx]
                        val rText = b[rIdx]
                        if (lText == rText) {
                            rows.add(SideBySideRow(RowType.EQUAL, lIdx, rIdx, lText, rText, -1))
                        } else {
                            rows.add(SideBySideRow(RowType.IGNORED, lIdx, rIdx, lText, rText, -1))
                            ignoredCnt++
                        }
                    }
                    lIdx != null -> {
                        rows.add(SideBySideRow(RowType.IGNORED, lIdx, null, a[lIdx], "", -1))
                        ignoredCnt++
                    }
                    rIdx != null -> {
                        rows.add(SideBySideRow(RowType.IGNORED, null, rIdx, "", b[rIdx], -1))
                        ignoredCnt++
                    }
                }
            }
        }

        fun emitDiffBlock(lFrom: Int, lTo: Int, rFrom: Int, rTo: Int) {
            val lSlice = a.subList(lFrom, lTo)
            val rSlice = b.subList(rFrom, rTo)
            if (lSlice.isEmpty() && rSlice.isEmpty()) return

            val blockId = blockStarts.size
            blockStarts.add(rows.size)

            val alignedPairs = alignSimilarLines(lSlice, rSlice)
            for ((relL, relR) in alignedPairs) {
                val lIdx = relL?.let { lFrom + it }
                val rIdx = relR?.let { rFrom + it }
                when {
                    lIdx != null && rIdx != null -> {
                        rows.add(SideBySideRow(RowType.CHANGED, lIdx, rIdx, a[lIdx], b[rIdx], blockId))
                        changedCnt++
                    }
                    lIdx != null -> {
                        rows.add(SideBySideRow(RowType.DEL, lIdx, null, a[lIdx], "", blockId))
                        deletedCnt++
                    }
                    rIdx != null -> {
                        rows.add(SideBySideRow(RowType.ADD, null, rIdx, "", b[rIdx], blockId))
                        addedCnt++
                    }
                }
            }
        }

        fun emitUnmatchedGap(lFrom: Int, lTo: Int, rFrom: Int, rTo: Int) {
            if (lFrom >= lTo && rFrom >= rTo) return
            if (!options.ignoreBlankLines) {
                emitDiffBlock(lFrom, lTo, rFrom, rTo)
                return
            }

            var lStart = lFrom
            while (lStart < lTo && a[lStart].isBlank()) lStart++
            var rStart = rFrom
            while (rStart < rTo && b[rStart].isBlank()) rStart++
            emitBlankIgnoredSegment(lFrom, lStart, rFrom, rStart)

            if (lStart == lTo && rStart == rTo) return

            var lEnd = lTo
            while (lEnd > lStart && a[lEnd - 1].isBlank()) lEnd--
            var rEnd = rTo
            while (rEnd > rStart && b[rEnd - 1].isBlank()) rEnd--

            emitDiffBlock(lStart, lEnd, rStart, rEnd)
            emitBlankIgnoredSegment(lEnd, lTo, rEnd, rTo)
        }

        var prevL = 0
        var prevR = 0
        for ((matchL, matchR) in matches) {
            emitUnmatchedGap(prevL, matchL, prevR, matchR)
            val lText = a[matchL]
            val rText = b[matchR]
            if (lText == rText) {
                rows.add(SideBySideRow(RowType.EQUAL, matchL, matchR, lText, rText, -1))
            } else {
                rows.add(SideBySideRow(RowType.IGNORED, matchL, matchR, lText, rText, -1))
                ignoredCnt++
            }
            prevL = matchL + 1
            prevR = matchR + 1
        }
        emitUnmatchedGap(prevL, n, prevR, m)

        return DiffResult(rows, blockStarts, changedCnt, addedCnt, deletedCnt, truncated, ignoredCnt)
    }

    private fun buildInlineHighlight(src: String, other: String, highlightColor: Int): CharSequence {
        val range = computeInlineDiffRange(src, other) ?: return src
        return SpannableString(src).apply {
            setSpan(
                BackgroundColorSpan(highlightColor),
                range.start,
                range.endExclusive,
                Spanned.SPAN_EXCLUSIVE_EXCLUSIVE
            )
        }
    }

    fun isDiffViewerCloseKey(keyCode: Int): Boolean =
        keyCode == KeyEvent.KEYCODE_F8 || keyCode == KeyEvent.KEYCODE_ESCAPE

    fun showWinMergeDialog(
        context: Context,
        leftTitle: String,
        rightTitle: String,
        leftSourceLines: MutableList<String>,
        rightSourceLines: MutableList<String>?,
        rightReadOnly: Boolean = (rightSourceLines == null),
        onLiveBufferChanged: ((leftUpdated: Boolean, rightUpdated: Boolean) -> Unit)? = null,
        onClosed: () -> Unit = {},
        onMerged: (leftUpdated: Boolean, rightUpdated: Boolean) -> Unit
    ): Dialog {
        val dialog = Dialog(context, android.R.style.Theme_DeviceDefault_Light_NoActionBar)
        dialog.requestWindowFeature(Window.FEATURE_NO_TITLE)
        dialog.window?.setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE)

        var ignoreWhitespace = false
        var ignoreBlankLines = false
        var minimapPosition = EditorSettings.diffMinimapPosition.coerceIn(
            EditorSettings.DIFF_MINIMAP_CENTER,
            EditorSettings.DIFF_MINIMAP_HIDDEN
        )
        fun currentOptions() = DiffOptions(
            ignoreWhitespace = ignoreWhitespace,
            ignoreBlankLines = ignoreBlankLines
        )

        val session = DiffEditSession(
            leftLines = leftSourceLines,
            rightLines = rightSourceLines,
            rightReadOnly = rightReadOnly,
            initialOptions = currentOptions()
        )
        var onlyDiffMode = false
        var editingRowIndex = -1
        var editingSide: DiffSide? = null

        val density = context.resources.displayMetrics.density
        val minimapWidthPx = (16f * density).toInt().coerceAtLeast(16)
        val isNarrowScreen = context.resources.configuration.screenWidthDp <= 600
        val imm = context.getSystemService(Context.INPUT_METHOD_SERVICE) as? InputMethodManager

        val root = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundColor(Color.parseColor("#F8FAFC"))
            isFocusable = true
            isFocusableInTouchMode = true
        }

        fun applyBtnStyle(btn: TextView, bgHex: String, textHex: String, strokeHex: String = "#CBD5E1") {
            btn.setTextColor(Color.parseColor(textHex))
            btn.background = GradientDrawable().apply {
                cornerRadius = 12f
                setColor(Color.parseColor(bgHex))
                setStroke(2, Color.parseColor(strokeHex))
            }
        }

        fun makeActionBtn(label: String, bgHex: String = "#FFFFFF", textHex: String = "#0F172A", onClick: () -> Unit): TextView {
            return TextView(context).apply {
                text = label
                textSize = 12f
                typeface = Typeface.DEFAULT_BOLD
                setPadding(20, 12, 20, 12)
                isFocusable = false
                layoutParams = LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.WRAP_CONTENT,
                    LinearLayout.LayoutParams.WRAP_CONTENT
                ).apply { setMargins(4, 2, 4, 2) }
                applyBtnStyle(this, bgHex, textHex)
                setOnClickListener { onClick() }
            }
        }

        val toolbarScroll = HorizontalScrollView(context).apply {
            isHorizontalScrollBarEnabled = false
            isFocusable = false
            setBackgroundColor(Color.parseColor("#E2E8F0"))
        }
        val toolbar = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            setPadding(12, 10, 12, 10)
            gravity = Gravity.CENTER_VERTICAL
            isFocusable = false
        }

        val summaryTv = TextView(context).apply {
            textSize = 13.5f
            typeface = Typeface.DEFAULT_BOLD
            setTextColor(Color.parseColor("#F8FAFC"))
            setPadding(18, 12, 18, 12)
            setBackgroundColor(Color.parseColor("#1E293B"))
            isFocusable = false
        }

        val scrollView = ScrollView(context).apply {
            isFocusable = false
            layoutParams = FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.MATCH_PARENT
            )
        }
        val rowsContainer = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            isFocusable = false
        }
        scrollView.addView(rowsContainer)

        val contentFrame = FrameLayout(context).apply {
            isFocusable = false
        }
        contentFrame.addView(scrollView)

        val minimapView = DiffLocationMinimapView(context).apply {
            isFocusable = false
            contentDescription = context.getString(R.string.diff_minimap_desc)
        }

        val bodyContainer = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            isFocusable = false
            layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f)
        }

        val rowViews = ArrayList<LinearLayout>()
        var visibleEntries: List<Pair<Int, SideBySideRow>> = emptyList()

        val inlineEditBar = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            visibility = View.GONE
            setBackgroundColor(Color.parseColor("#F1F5F9"))
        }
        val inlineTopDivider = View(context).apply {
            setBackgroundColor(Color.parseColor("#0284C7"))
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                max(2, (2f * density).toInt())
            )
        }
        val inlineInfoRow = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding((12 * density).toInt(), (6 * density).toInt(), (12 * density).toInt(), (2 * density).toInt())
        }
        val inlineTargetLabel = TextView(context).apply {
            textSize = 12f
            typeface = Typeface.DEFAULT_BOLD
            setTextColor(Color.parseColor("#0369A1"))
            setPadding(0, 0, (10 * density).toInt(), 0)
        }
        val inlineOppositePreview = TextView(context).apply {
            textSize = 11.5f
            typeface = Typeface.MONOSPACE
            setTextColor(Color.parseColor("#475569"))
            maxLines = 1
            ellipsize = TextUtils.TruncateAt.END
            layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
        }
        inlineInfoRow.addView(inlineTargetLabel)
        inlineInfoRow.addView(inlineOppositePreview)

        val inlineInputRow = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding((10 * density).toInt(), (2 * density).toInt(), (10 * density).toInt(), (8 * density).toInt())
        }
        val inlineEditInput = EditText(context).apply {
            typeface = Typeface.MONOSPACE
            textSize = 13f
            setSingleLine(true)
            inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS
            imeOptions = EditorInfo.IME_ACTION_DONE
            hint = context.getString(R.string.diff_inline_edit_hint)
            contentDescription = context.getString(R.string.diff_inline_edit_input_desc)
            setTextColor(Color.parseColor("#0F172A"))
            setHintTextColor(Color.parseColor("#94A3B8"))
            setPadding((10 * density).toInt(), (8 * density).toInt(), (10 * density).toInt(), (8 * density).toInt())
            background = GradientDrawable().apply {
                cornerRadius = 8f
                setColor(Color.WHITE)
                setStroke(max(1, density.toInt()), Color.parseColor("#94A3B8"))
            }
            layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f).apply {
                marginEnd = (6 * density).toInt()
            }
        }
        inlineEditBar.addView(inlineTopDivider)
        inlineEditBar.addView(inlineInfoRow)
        inlineEditBar.addView(inlineInputRow)

        fun updateMinimapViewport() {
            val contentH = rowsContainer.height
            val viewportH = scrollView.height
            if (contentH <= 0 || viewportH <= 0) {
                minimapView.setViewportFractions(0f, 1f)
                return
            }
            val scrollY = scrollView.scrollY.coerceAtLeast(0)
            val startFrac = (scrollY.toFloat() / contentH.toFloat()).coerceIn(0f, 1f)
            val endFrac = ((scrollY + viewportH).toFloat() / contentH.toFloat()).coerceIn(startFrac, 1f)
            minimapView.setViewportFractions(startFrac, endFrac)
        }

        scrollView.setOnScrollChangeListener { _, _, _, _, _ ->
            updateMinimapViewport()
        }

        fun getActiveBlockLineRangeText(): String {
            if (session.activeBlockIdx < 0) return ""
            val blockRows = session.currentResult.rows.filter { it.blockId == session.activeBlockIdx }
            val lNums = blockRows.mapNotNull { it.leftLineIdx?.plus(1) }
            val rNums = blockRows.mapNotNull { it.rightLineIdx?.plus(1) }
            val lStr = when {
                lNums.isEmpty() -> context.getString(R.string.diff_line_none)
                lNums.size == 1 -> context.getString(R.string.diff_line_single, lNums.first())
                else -> context.getString(R.string.diff_line_range, lNums.first(), lNums.last())
            }
            val rStr = when {
                rNums.isEmpty() -> context.getString(R.string.diff_line_none)
                rNums.size == 1 -> context.getString(R.string.diff_line_single, rNums.first())
                else -> context.getString(R.string.diff_line_range, rNums.first(), rNums.last())
            }
            return " " + context.getString(R.string.diff_block_line_range, lStr, rStr)
        }

        fun updateSummary() {
            val blockInfo = if (session.currentResult.blockStartRowIndices.isEmpty()) {
                context.getString(R.string.diff_no_diff)
            } else {
                context.getString(
                    R.string.diff_selected_block,
                    session.activeBlockIdx + 1,
                    session.currentResult.blockStartRowIndices.size,
                    getActiveBlockLineRangeText()
                )
            }
            val truncInfo = if (session.currentResult.truncated) " " + context.getString(R.string.diff_truncated_top_3000) else ""
            val ignoredInfo = if (session.currentResult.ignoredCount > 0) {
                "  ${context.getString(R.string.diff_ignored_count, session.currentResult.ignoredCount)}"
            } else ""
            summaryTv.text = context.getString(
                R.string.diff_summary_bar,
                blockInfo,
                session.currentResult.changedCount,
                session.currentResult.addedCount,
                session.currentResult.deletedCount,
                ignoredInfo,
                truncInfo
            )
        }

        val headerCenterSpacer = View(context).apply {
            setBackgroundColor(Color.parseColor("#334155"))
            layoutParams = LinearLayout.LayoutParams(minimapWidthPx, 1)
        }

        fun applyMinimapLayout() {
            (minimapView.parent as? ViewGroup)?.removeView(minimapView)
            (contentFrame.parent as? ViewGroup)?.removeView(contentFrame)
            bodyContainer.removeAllViews()

            val useCenterOverlay = minimapPosition == EditorSettings.DIFF_MINIMAP_CENTER && !isNarrowScreen
            headerCenterSpacer.visibility = if (useCenterOverlay) View.VISIBLE else View.GONE

            when (minimapPosition) {
                EditorSettings.DIFF_MINIMAP_HIDDEN -> {
                    minimapView.visibility = View.GONE
                    bodyContainer.addView(
                        contentFrame,
                        LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT)
                    )
                }
                EditorSettings.DIFF_MINIMAP_LEFT -> {
                    minimapView.visibility = View.VISIBLE
                    bodyContainer.addView(
                        minimapView,
                        LinearLayout.LayoutParams(minimapWidthPx, ViewGroup.LayoutParams.MATCH_PARENT)
                    )
                    bodyContainer.addView(
                        contentFrame,
                        LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.MATCH_PARENT, 1f)
                    )
                }
                else -> {
                    minimapView.visibility = View.VISIBLE
                    if (isNarrowScreen) {
                        bodyContainer.addView(
                            contentFrame,
                            LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.MATCH_PARENT, 1f)
                        )
                        bodyContainer.addView(
                            minimapView,
                            LinearLayout.LayoutParams(minimapWidthPx, ViewGroup.LayoutParams.MATCH_PARENT)
                        )
                    } else {
                        bodyContainer.addView(
                            contentFrame,
                            LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT)
                        )
                        contentFrame.addView(
                            minimapView,
                            FrameLayout.LayoutParams(
                                minimapWidthPx,
                                ViewGroup.LayoutParams.MATCH_PARENT,
                                Gravity.CENTER_HORIZONTAL
                            )
                        )
                    }
                }
            }
        }

        lateinit var renderRowsFn: () -> Unit

        fun closeInlineEditor(rerender: Boolean = true) {
            if (inlineEditBar.visibility == View.GONE && editingSide == null) return
            editingRowIndex = -1
            editingSide = null
            inlineEditBar.visibility = View.GONE
            imm?.hideSoftInputFromWindow(inlineEditInput.windowToken, 0)
            root.requestFocus()
            if (rerender) {
                val keepScrollY = scrollView.scrollY
                renderRowsFn()
                scrollView.post {
                    scrollView.scrollTo(0, keepScrollY)
                    updateMinimapViewport()
                }
            }
        }

        fun openInlineEditor(fullRowIndex: Int, side: DiffSide) {
            if (side == DiffSide.RIGHT && !session.canEditRight) {
                Toast.makeText(context, context.getString(R.string.diff_toast_external_readonly), Toast.LENGTH_SHORT).show()
                return
            }
            val row = session.currentResult.rows.getOrNull(fullRowIndex) ?: return
            val target = session.resolveEditTarget(fullRowIndex, side) ?: return
            if (row.blockId >= 0) {
                session.activeBlockIdx = row.blockId
            }
            editingRowIndex = fullRowIndex
            editingSide = side

            val lineNum = (target.lineIndex ?: target.insertIndex) + 1
            inlineTargetLabel.text = when {
                side == DiffSide.LEFT && target.lineIndex != null ->
                    context.getString(R.string.diff_inline_edit_target_left, lineNum)
                side == DiffSide.LEFT ->
                    context.getString(R.string.diff_inline_insert_target_left, lineNum)
                target.lineIndex != null ->
                    context.getString(R.string.diff_inline_edit_target_right, lineNum)
                else ->
                    context.getString(R.string.diff_inline_insert_target_right, lineNum)
            }
            val oppositeLabel = target.oppositeText.ifEmpty { context.getString(R.string.editor_empty_line) }
            inlineOppositePreview.text = context.getString(R.string.diff_inline_opposite_preview, oppositeLabel)

            inlineEditInput.setText(target.initialText)
            inlineEditInput.setSelection(target.initialText.length)
            inlineEditBar.visibility = View.VISIBLE

            val keepScrollY = scrollView.scrollY
            renderRowsFn()
            scrollView.post {
                val visiblePos = visibleEntries.indexOfFirst { it.first == fullRowIndex }
                if (visiblePos >= 0) {
                    rowViews.getOrNull(visiblePos)?.let { rowView ->
                        val vpH = scrollView.height
                        if (vpH > 0 && (rowView.top < scrollView.scrollY || rowView.bottom > scrollView.scrollY + vpH)) {
                            scrollView.smoothScrollTo(0, max(0, rowView.top - vpH / 3))
                        } else {
                            scrollView.scrollTo(0, keepScrollY)
                        }
                    }
                }
                updateMinimapViewport()
                inlineEditInput.requestFocus()
                imm?.showSoftInput(inlineEditInput, InputMethodManager.SHOW_IMPLICIT)
            }
        }

        fun applyInlineEdit() {
            val side = editingSide ?: return
            val rowIdx = editingRowIndex
            val keepScrollY = scrollView.scrollY
            val applied = session.editLine(rowIdx, side, inlineEditInput.text.toString())
            closeInlineEditor(rerender = false)
            if (applied) {
                onLiveBufferChanged?.invoke(session.leftDirty, session.rightDirty)
                Toast.makeText(context, context.getString(R.string.diff_toast_line_applied), Toast.LENGTH_SHORT).show()
            }
            renderRowsFn()
            scrollView.post {
                scrollView.scrollTo(0, keepScrollY)
                updateMinimapViewport()
            }
        }

        val btnInlineApply = makeActionBtn(context.getString(R.string.diff_inline_btn_apply), "#0284C7", "#FFFFFF") {
            applyInlineEdit()
        }
        val btnInlineCancel = makeActionBtn(context.getString(R.string.diff_inline_btn_cancel), "#FFFFFF", "#334155") {
            closeInlineEditor()
        }
        inlineInputRow.addView(inlineEditInput)
        inlineInputRow.addView(btnInlineApply)
        inlineInputRow.addView(btnInlineCancel)

        inlineEditInput.setOnEditorActionListener { _, actionId, event ->
            if (actionId == EditorInfo.IME_ACTION_DONE ||
                (event != null && event.keyCode == KeyEvent.KEYCODE_ENTER && event.action == KeyEvent.ACTION_DOWN)
            ) {
                applyInlineEdit()
                true
            } else {
                false
            }
        }

        fun renderRows() {
            rowsContainer.removeAllViews()
            rowViews.clear()
            updateSummary()

            val allEntries = session.currentResult.rows.mapIndexed { idx, row -> idx to row }
            val filteredEntries = if (onlyDiffMode) {
                allEntries.filter { (_, row) -> row.type != RowType.EQUAL && row.type != RowType.IGNORED }
            } else {
                allEntries
            }
            visibleEntries = filteredEntries
            minimapView.setDiffData(filteredEntries.map { it.second }, session.activeBlockIdx)

            if (session.currentResult.rows.isEmpty() || (session.currentResult.blockStartRowIndices.isEmpty() && onlyDiffMode)) {
                rowsContainer.addView(TextView(context).apply {
                    text = context.getString(R.string.diff_files_identical)
                    textSize = 14f
                    gravity = Gravity.CENTER
                    setPadding(24, 60, 24, 60)
                })
                scrollView.post { updateMinimapViewport() }
                return
            }

            var renderedFirstRowOfActiveBlock = false
            val useCenterMinimapGap = !isNarrowScreen && minimapPosition == EditorSettings.DIFF_MINIMAP_CENTER

            fun buildEditableCell(
                fullRowIndex: Int,
                side: DiffSide,
                bgColor: Int,
                textColor: Int,
                displayText: CharSequence,
                isSelectedBlock: Boolean,
                isEditable: Boolean
            ): LinearLayout {
                val isActiveEdit = (fullRowIndex == editingRowIndex && side == editingSide)
                val cellWrap = LinearLayout(context).apply {
                    orientation = LinearLayout.HORIZONTAL
                    gravity = Gravity.CENTER_VERTICAL
                    isFocusable = false
                    if (isActiveEdit) {
                        background = GradientDrawable().apply {
                            setColor(bgColor)
                            setStroke(max(2, (2f * density).toInt()), Color.parseColor("#0284C7"))
                        }
                    } else {
                        setBackgroundColor(bgColor)
                    }
                    layoutParams = if (isNarrowScreen) {
                        LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT)
                    } else {
                        LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.MATCH_PARENT, 1f)
                    }
                    setOnClickListener { openInlineEditor(fullRowIndex, side) }
                    setOnLongClickListener {
                        openInlineEditor(fullRowIndex, side)
                        true
                    }
                }
                val textTv = TextView(context).apply {
                    typeface = if (isSelectedBlock) {
                        Typeface.create(Typeface.MONOSPACE, Typeface.BOLD)
                    } else {
                        Typeface.MONOSPACE
                    }
                    textSize = 11.5f
                    setPadding(8, 7, 4, 7)
                    setTextColor(textColor)
                    text = displayText
                    layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
                }
                cellWrap.addView(textTv)
                if (isEditable) {
                    val editIcon = TextView(context).apply {
                        text = "\u270E"
                        textSize = 11f
                        gravity = Gravity.CENTER
                        setTextColor(if (isActiveEdit) Color.parseColor("#0284C7") else Color.parseColor("#64748B"))
                        setPadding((6 * density).toInt(), (4 * density).toInt(), (8 * density).toInt(), (4 * density).toInt())
                        contentDescription = context.getString(R.string.diff_edit_line_desc)
                        isFocusable = false
                        setOnClickListener { openInlineEditor(fullRowIndex, side) }
                    }
                    cellWrap.addView(editIcon)
                }
                return cellWrap
            }

            for ((fullRowIndex, row) in visibleEntries) {
                val isSelectedBlock = (row.blockId >= 0 && row.blockId == session.activeBlockIdx)
                val isFirstOfSelected = isSelectedBlock && !renderedFirstRowOfActiveBlock
                if (isFirstOfSelected) renderedFirstRowOfActiveBlock = true

                val outerWrap = LinearLayout(context).apply {
                    orientation = LinearLayout.VERTICAL
                    isFocusable = false
                    layoutParams = LinearLayout.LayoutParams(
                        ViewGroup.LayoutParams.MATCH_PARENT,
                        ViewGroup.LayoutParams.WRAP_CONTENT
                    )
                    if (isSelectedBlock) {
                        setBackgroundColor(Color.parseColor("#0284C7"))
                        setPadding(8, if (isFirstOfSelected) 6 else 0, 8, 4)
                    }
                    if (row.blockId >= 0) {
                        setOnClickListener {
                            session.activeBlockIdx = row.blockId
                            renderRowsFn()
                        }
                    }
                }

                if (isFirstOfSelected) {
                    val activeBanner = TextView(context).apply {
                        text = context.getString(
                            R.string.diff_active_block_banner,
                            session.activeBlockIdx + 1,
                            getActiveBlockLineRangeText()
                        )
                        textSize = 11f
                        typeface = Typeface.DEFAULT_BOLD
                        setTextColor(Color.WHITE)
                        setBackgroundColor(Color.parseColor("#0369A1"))
                        setPadding(12, 4, 12, 4)
                    }
                    outerWrap.addView(activeBanner)
                }

                val rowLayout = LinearLayout(context).apply {
                    orientation = if (isNarrowScreen) LinearLayout.VERTICAL else LinearLayout.HORIZONTAL
                    isFocusable = false
                    layoutParams = LinearLayout.LayoutParams(
                        ViewGroup.LayoutParams.MATCH_PARENT,
                        ViewGroup.LayoutParams.WRAP_CONTENT
                    )
                }

                val leftBg: Int
                val rightBg: Int
                val leftTextColor: Int
                val rightTextColor: Int

                when (row.type) {
                    RowType.EQUAL -> {
                        leftBg = Color.parseColor("#FFFFFF")
                        rightBg = Color.parseColor("#FFFFFF")
                        leftTextColor = Color.parseColor("#334155")
                        rightTextColor = Color.parseColor("#334155")
                    }
                    RowType.IGNORED -> {
                        leftBg = Color.parseColor("#F1F5F9")
                        rightBg = Color.parseColor("#F1F5F9")
                        leftTextColor = Color.parseColor("#94A3B8")
                        rightTextColor = Color.parseColor("#94A3B8")
                    }
                    RowType.CHANGED -> {
                        leftBg = if (isSelectedBlock) Color.parseColor("#FEF08A") else Color.parseColor("#FEF9C3")
                        rightBg = if (isSelectedBlock) Color.parseColor("#FEF08A") else Color.parseColor("#FEF9C3")
                        leftTextColor = Color.parseColor("#713F12")
                        rightTextColor = Color.parseColor("#713F12")
                    }
                    RowType.DEL -> {
                        leftBg = if (isSelectedBlock) Color.parseColor("#FECACA") else Color.parseColor("#FEE2E2")
                        rightBg = Color.parseColor("#E2E8F0")
                        leftTextColor = Color.parseColor("#7F1D1D")
                        rightTextColor = Color.parseColor("#94A3B8")
                    }
                    RowType.ADD -> {
                        leftBg = Color.parseColor("#E2E8F0")
                        rightBg = if (isSelectedBlock) Color.parseColor("#BBF7D0") else Color.parseColor("#DCFCE7")
                        leftTextColor = Color.parseColor("#94A3B8")
                        rightTextColor = Color.parseColor("#14532D")
                    }
                }

                val marker = if (isSelectedBlock) "\u25B6" else " "
                val lNum = row.leftLineIdx?.plus(1)?.toString()?.padStart(4, ' ') ?: "    "
                val rNum = row.rightLineIdx?.plus(1)?.toString()?.padStart(4, ' ') ?: "    "

                val inlineHighlightColor = if (isSelectedBlock) {
                    Color.parseColor("#F59E0B")
                } else {
                    Color.parseColor("#FACC15")
                }

                val leftContent: CharSequence = if (row.type == RowType.CHANGED && row.leftLineIdx != null && row.rightLineIdx != null) {
                    buildInlineHighlight(row.leftText, row.rightText, inlineHighlightColor)
                } else row.leftText

                val rightContent: CharSequence = if (row.type == RowType.CHANGED && row.leftLineIdx != null && row.rightLineIdx != null) {
                    buildInlineHighlight(row.rightText, row.leftText, inlineHighlightColor)
                } else row.rightText

                val leftCell = buildEditableCell(
                    fullRowIndex = fullRowIndex,
                    side = DiffSide.LEFT,
                    bgColor = leftBg,
                    textColor = leftTextColor,
                    displayText = TextUtils.concat("$marker$lNum ", leftContent),
                    isSelectedBlock = isSelectedBlock,
                    isEditable = true
                )

                val centerDivider = View(context).apply {
                    setBackgroundColor(
                        when {
                            useCenterMinimapGap -> Color.TRANSPARENT
                            isSelectedBlock -> Color.parseColor("#0284C7")
                            else -> Color.parseColor("#94A3B8")
                        }
                    )
                    layoutParams = if (isNarrowScreen) {
                        LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, 2)
                    } else {
                        LinearLayout.LayoutParams(
                            if (useCenterMinimapGap) minimapWidthPx else 4,
                            LinearLayout.LayoutParams.MATCH_PARENT
                        )
                    }
                }

                val rightCell = buildEditableCell(
                    fullRowIndex = fullRowIndex,
                    side = DiffSide.RIGHT,
                    bgColor = rightBg,
                    textColor = rightTextColor,
                    displayText = TextUtils.concat("$marker$rNum ", rightContent),
                    isSelectedBlock = isSelectedBlock,
                    isEditable = session.canEditRight
                )

                rowLayout.addView(leftCell)
                rowLayout.addView(centerDivider)
                rowLayout.addView(rightCell)
                outerWrap.addView(rowLayout)
                rowsContainer.addView(outerWrap)
                rowViews.add(outerWrap)
            }

            scrollView.post { updateMinimapViewport() }
        }
        renderRowsFn = ::renderRows

        var scrubSelectionChanged = false
        minimapView.onScrubRow = { visibleIdx, isFinished ->
            rowViews.getOrNull(visibleIdx)?.let { view ->
                val viewportH = scrollView.height
                val centerOffset = if (viewportH > 0) {
                    max(0, (viewportH - min(view.height, viewportH / 2)) / 2)
                } else 0
                val targetY = max(0, view.top - centerOffset)
                scrollView.scrollTo(0, targetY)
                updateMinimapViewport()
            }
            val hitRow = visibleEntries.getOrNull(visibleIdx)?.second
            if (hitRow != null && hitRow.blockId >= 0 && hitRow.blockId != session.activeBlockIdx) {
                session.activeBlockIdx = hitRow.blockId
                scrubSelectionChanged = true
                minimapView.setActiveBlock(session.activeBlockIdx)
                updateSummary()
            }
            if (isFinished && scrubSelectionChanged) {
                scrubSelectionChanged = false
                val keepScrollY = scrollView.scrollY
                renderRowsFn()
                scrollView.post {
                    scrollView.scrollTo(0, keepScrollY)
                    updateMinimapViewport()
                }
            }
        }

        fun scrollToActiveBlock() {
            if (session.activeBlockIdx < 0 || session.activeBlockIdx >= session.currentResult.blockStartRowIndices.size) return
            val targetRow = session.currentResult.blockStartRowIndices[session.activeBlockIdx]
            scrollView.post {
                val childIdx = if (onlyDiffMode) {
                    session.currentResult.rows.take(targetRow).count { it.type != RowType.EQUAL && it.type != RowType.IGNORED }
                } else targetRow
                rowViews.getOrNull(childIdx)?.let { view ->
                    val viewportH = scrollView.height
                    val centerOffset = if (viewportH > 0) {
                        max(80, (viewportH - min(view.height, viewportH / 2)) / 2)
                    } else 100
                    scrollView.smoothScrollTo(0, max(0, view.top - centerOffset))
                }
                updateMinimapViewport()
            }
        }

        fun recomputeForOptions() {
            closeInlineEditor(rerender = false)
            session.updateOptions(currentOptions())
            renderRowsFn()
            scrollToActiveBlock()
        }

        fun jumpToBlock(delta: Int) {
            val totalBlocks = session.currentResult.blockStartRowIndices.size
            if (totalBlocks == 0) return
            session.activeBlockIdx = (session.activeBlockIdx + delta + totalBlocks) % totalBlocks
            renderRowsFn()
            scrollToActiveBlock()
        }

        fun undoMerge(): Boolean {
            closeInlineEditor(rerender = false)
            if (!session.undo()) {
                Toast.makeText(context, context.getString(R.string.diff_toast_no_undo), Toast.LENGTH_SHORT).show()
                return false
            }
            onLiveBufferChanged?.invoke(session.leftDirty, session.rightDirty)
            renderRowsFn()
            scrollToActiveBlock()
            Toast.makeText(context, context.getString(R.string.diff_toast_undone), Toast.LENGTH_SHORT).show()
            return true
        }

        fun redoMerge(): Boolean {
            closeInlineEditor(rerender = false)
            if (!session.redo()) {
                Toast.makeText(context, context.getString(R.string.diff_toast_no_redo), Toast.LENGTH_SHORT).show()
                return false
            }
            onLiveBufferChanged?.invoke(session.leftDirty, session.rightDirty)
            renderRowsFn()
            scrollToActiveBlock()
            Toast.makeText(context, context.getString(R.string.diff_toast_redone), Toast.LENGTH_SHORT).show()
            return true
        }

        fun mergeActiveBlock(copyRightToLeft: Boolean) {
            closeInlineEditor(rerender = false)
            if (session.activeBlockIdx < 0 || session.activeBlockIdx >= session.currentResult.blockStartRowIndices.size) return
            if (!copyRightToLeft && !session.canEditRight) {
                Toast.makeText(context, context.getString(R.string.diff_toast_external_readonly), Toast.LENGTH_SHORT).show()
                return
            }
            if (!session.mergeActiveBlock(copyRightToLeft)) return
            onLiveBufferChanged?.invoke(session.leftDirty, session.rightDirty)
            Toast.makeText(
                context,
                context.getString(if (copyRightToLeft) R.string.diff_toast_merged_left else R.string.diff_toast_merged_right),
                Toast.LENGTH_SHORT
            ).show()
            renderRowsFn()
            scrollToActiveBlock()
        }

        fun updateToggleBtnStyle(btn: TextView, active: Boolean) {
            if (active) {
                applyBtnStyle(btn, "#DBEAFE", "#1D4ED8", "#3B82F6")
            } else {
                applyBtnStyle(btn, "#FFFFFF", "#0F172A", "#CBD5E1")
            }
        }

        fun minimapPositionLabel(pos: Int): String = when (pos) {
            EditorSettings.DIFF_MINIMAP_LEFT -> context.getString(R.string.diff_minimap_left)
            EditorSettings.DIFF_MINIMAP_HIDDEN -> context.getString(R.string.diff_minimap_hidden)
            else -> context.getString(R.string.diff_minimap_center)
        }

        val btnPrev = makeActionBtn(context.getString(R.string.diff_btn_prev)) { jumpToBlock(-1) }
        val btnNext = makeActionBtn(context.getString(R.string.diff_btn_next)) { jumpToBlock(1) }
        lateinit var btnFilter: TextView
        btnFilter = makeActionBtn(context.getString(R.string.diff_btn_only_diff)) {
            onlyDiffMode = !onlyDiffMode
            btnFilter.text = context.getString(if (onlyDiffMode) R.string.diff_btn_show_all else R.string.diff_btn_only_diff)
            updateToggleBtnStyle(btnFilter, onlyDiffMode)
            renderRows()
        }
        lateinit var btnIgnoreWs: TextView
        btnIgnoreWs = makeActionBtn(context.getString(R.string.diff_ignore_whitespace)) {
            ignoreWhitespace = !ignoreWhitespace
            updateToggleBtnStyle(btnIgnoreWs, ignoreWhitespace)
            recomputeForOptions()
        }
        lateinit var btnIgnoreBlank: TextView
        btnIgnoreBlank = makeActionBtn(context.getString(R.string.diff_ignore_blank_lines)) {
            ignoreBlankLines = !ignoreBlankLines
            updateToggleBtnStyle(btnIgnoreBlank, ignoreBlankLines)
            recomputeForOptions()
        }
        lateinit var btnMinimapPos: TextView
        btnMinimapPos = makeActionBtn(minimapPositionLabel(minimapPosition)) {
            minimapPosition = EditorSettings.nextDiffMinimapPosition(minimapPosition)
            EditorSettings.diffMinimapPosition = minimapPosition
            EditorSettings.save(context)
            btnMinimapPos.text = minimapPositionLabel(minimapPosition)
            if (minimapPosition == EditorSettings.DIFF_MINIMAP_HIDDEN) {
                applyBtnStyle(btnMinimapPos, "#E2E8F0", "#64748B", "#CBD5E1")
            } else {
                applyBtnStyle(btnMinimapPos, "#FFFFFF", "#0F172A", "#CBD5E1")
            }
            val keepScrollY = scrollView.scrollY
            applyMinimapLayout()
            renderRows()
            scrollView.post {
                scrollView.scrollTo(0, keepScrollY)
                updateMinimapViewport()
            }
        }
        if (minimapPosition == EditorSettings.DIFF_MINIMAP_HIDDEN) {
            applyBtnStyle(btnMinimapPos, "#E2E8F0", "#64748B", "#CBD5E1")
        }

        val btnMergeLeft = makeActionBtn(context.getString(R.string.diff_btn_merge_left), "#E0F2FE", "#0369A1") { mergeActiveBlock(copyRightToLeft = true) }
        val btnMergeRight = makeActionBtn(context.getString(R.string.diff_btn_merge_right), "#DCFCE7", "#15803D") { mergeActiveBlock(copyRightToLeft = false) }
        val btnUndoMerge = makeActionBtn(context.getString(R.string.quick_undo)) { undoMerge() }
        val btnRedoMerge = makeActionBtn(context.getString(R.string.quick_redo)) { redoMerge() }
        val btnClose = makeActionBtn(context.getString(R.string.btn_close), "#FEE2E2", "#B91C1C") { dialog.dismiss() }

        listOf(
            btnPrev,
            btnNext,
            btnFilter,
            btnIgnoreWs,
            btnIgnoreBlank,
            btnMinimapPos,
            btnMergeLeft,
            btnMergeRight,
            btnUndoMerge,
            btnRedoMerge,
            btnClose
        ).forEach { toolbar.addView(it) }
        toolbarScroll.addView(toolbar)

        val headerBar = LinearLayout(context).apply {
            orientation = if (isNarrowScreen) LinearLayout.VERTICAL else LinearLayout.HORIZONTAL
            setBackgroundColor(Color.parseColor("#334155"))
            setPadding(12, 8, 12, 8)
        }
        val leftHeader = TextView(context).apply {
            text = " " + context.getString(R.string.diff_header_left, leftTitle)
            textSize = 12f
            typeface = Typeface.DEFAULT_BOLD
            setTextColor(Color.WHITE)
            layoutParams = if (isNarrowScreen) {
                LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT)
            } else {
                LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
            }
        }
        val rightHeader = TextView(context).apply {
            text = " " + context.getString(R.string.diff_header_right, rightTitle)
            textSize = 12f
            typeface = Typeface.DEFAULT_BOLD
            setTextColor(Color.WHITE)
            layoutParams = if (isNarrowScreen) {
                LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT)
            } else {
                LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
            }
        }
        headerBar.addView(leftHeader)
        if (!isNarrowScreen) headerBar.addView(headerCenterSpacer)
        headerBar.addView(rightHeader)

        applyMinimapLayout()

        root.addView(toolbarScroll, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))
        root.addView(summaryTv, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))
        root.addView(headerBar, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))
        root.addView(bodyContainer)
        root.addView(inlineEditBar, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))

        dialog.setContentView(root)
        dialog.window?.setLayout(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT)

        dialog.setOnKeyListener { _, keyCode, event ->
            if (isDiffViewerCloseKey(keyCode)) {
                if (event.action == KeyEvent.ACTION_DOWN && event.repeatCount == 0) {
                    if (keyCode == KeyEvent.KEYCODE_ESCAPE && inlineEditBar.visibility == View.VISIBLE) {
                        closeInlineEditor()
                    } else {
                        dialog.dismiss()
                    }
                }
                return@setOnKeyListener true
            }

            if (inlineEditInput.hasFocus()) {
                if (event.action == KeyEvent.ACTION_DOWN &&
                    (keyCode == KeyEvent.KEYCODE_ENTER || keyCode == KeyEvent.KEYCODE_NUMPAD_ENTER) &&
                    !event.isCtrlPressed && !event.isAltPressed && !event.isShiftPressed
                ) {
                    applyInlineEdit()
                    return@setOnKeyListener true
                }
                return@setOnKeyListener false
            }

            if (event.action != KeyEvent.ACTION_DOWN) return@setOnKeyListener false

            if (event.isAltPressed || event.isCtrlPressed) {
                when (keyCode) {
                    KeyEvent.KEYCODE_DPAD_DOWN -> { jumpToBlock(1); return@setOnKeyListener true }
                    KeyEvent.KEYCODE_DPAD_UP -> { jumpToBlock(-1); return@setOnKeyListener true }
                    KeyEvent.KEYCODE_DPAD_LEFT -> { mergeActiveBlock(copyRightToLeft = true); return@setOnKeyListener true }
                    KeyEvent.KEYCODE_DPAD_RIGHT -> { mergeActiveBlock(copyRightToLeft = false); return@setOnKeyListener true }
                }
            }

            if (!event.isAltPressed && !event.isCtrlPressed && !event.isShiftPressed) {
                when (keyCode) {
                    KeyEvent.KEYCODE_DPAD_DOWN -> { jumpToBlock(1); return@setOnKeyListener true }
                    KeyEvent.KEYCODE_DPAD_UP -> { jumpToBlock(-1); return@setOnKeyListener true }
                }
            }

            if (event.isCtrlPressed) {
                when (keyCode) {
                    KeyEvent.KEYCODE_Z -> {
                        if (event.isShiftPressed) redoMerge() else undoMerge()
                        return@setOnKeyListener true
                    }
                    KeyEvent.KEYCODE_Y -> {
                        redoMerge()
                        return@setOnKeyListener true
                    }
                }
            }

            false
        }

        dialog.setOnDismissListener {
            imm?.hideSoftInputFromWindow(inlineEditInput.windowToken, 0)
            if (session.leftDirty || session.rightDirty) {
                onMerged(session.leftDirty, session.rightDirty)
            }
            onClosed()
        }

        renderRows()
        scrollToActiveBlock()
        dialog.show()
        root.requestFocus()
        return dialog
    }
}
