package com.custom.unlimitededitor

import android.app.Dialog
import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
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
        onClosed: () -> Unit = {},
        onMerged: (leftUpdated: Boolean, rightUpdated: Boolean) -> Unit
    ): Dialog {
        val dialog = Dialog(context, android.R.style.Theme_DeviceDefault_Light_NoActionBar)
        dialog.requestWindowFeature(Window.FEATURE_NO_TITLE)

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

        var currentResult = compare(leftSourceLines, rightSourceLines ?: emptyList(), options = currentOptions())
        var activeBlockIdx = if (currentResult.blockStartRowIndices.isNotEmpty()) 0 else -1
        var onlyDiffMode = false
        var leftDirty = false
        var rightDirty = false

        val mergeUndoStack = ArrayDeque<MergeSnapshot>()
        val mergeRedoStack = ArrayDeque<MergeSnapshot>()

        val density = context.resources.displayMetrics.density
        val minimapWidthPx = (16f * density).toInt().coerceAtLeast(16)
        val isNarrowScreen = context.resources.configuration.screenWidthDp <= 600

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
        var visibleRows: List<SideBySideRow> = emptyList()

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
            if (activeBlockIdx < 0) return ""
            val blockRows = currentResult.rows.filter { it.blockId == activeBlockIdx }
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
            val blockInfo = if (currentResult.blockStartRowIndices.isEmpty()) {
                context.getString(R.string.diff_no_diff)
            } else {
                context.getString(
                    R.string.diff_selected_block,
                    activeBlockIdx + 1,
                    currentResult.blockStartRowIndices.size,
                    getActiveBlockLineRangeText()
                )
            }
            val truncInfo = if (currentResult.truncated) " " + context.getString(R.string.diff_truncated_top_3000) else ""
            val ignoredInfo = if (currentResult.ignoredCount > 0) {
                "  ${context.getString(R.string.diff_ignored_count, currentResult.ignoredCount)}"
            } else ""
            summaryTv.text = context.getString(
                R.string.diff_summary_bar,
                blockInfo,
                currentResult.changedCount,
                currentResult.addedCount,
                currentResult.deletedCount,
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

        fun renderRows() {
            rowsContainer.removeAllViews()
            rowViews.clear()
            updateSummary()

            val filtered = if (onlyDiffMode) {
                currentResult.rows.filter { it.type != RowType.EQUAL && it.type != RowType.IGNORED }
            } else {
                currentResult.rows
            }
            visibleRows = filtered
            minimapView.setDiffData(visibleRows, activeBlockIdx)

            if (currentResult.rows.isEmpty() || (currentResult.blockStartRowIndices.isEmpty() && onlyDiffMode)) {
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

            for (row in visibleRows) {
                val isSelectedBlock = (row.blockId >= 0 && row.blockId == activeBlockIdx)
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
                            activeBlockIdx = row.blockId
                            renderRows()
                        }
                    }
                }

                if (isFirstOfSelected) {
                    val activeBanner = TextView(context).apply {
                        text = context.getString(
                            R.string.diff_active_block_banner,
                            activeBlockIdx + 1,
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

                val leftCell = TextView(context).apply {
                    typeface = Typeface.MONOSPACE
                    textSize = 11.5f
                    if (isSelectedBlock) typeface = Typeface.create(Typeface.MONOSPACE, Typeface.BOLD)
                    setPadding(8, 7, 8, 7)
                    setBackgroundColor(leftBg)
                    setTextColor(leftTextColor)
                    text = TextUtils.concat("$marker$lNum ", leftContent)
                    layoutParams = if (isNarrowScreen) {
                        LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT)
                    } else {
                        LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.MATCH_PARENT, 1f)
                    }
                }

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

                val rightCell = TextView(context).apply {
                    typeface = Typeface.MONOSPACE
                    textSize = 11.5f
                    if (isSelectedBlock) typeface = Typeface.create(Typeface.MONOSPACE, Typeface.BOLD)
                    setPadding(8, 7, 8, 7)
                    setBackgroundColor(rightBg)
                    setTextColor(rightTextColor)
                    text = TextUtils.concat("$marker$rNum ", rightContent)
                    layoutParams = if (isNarrowScreen) {
                        LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT)
                    } else {
                        LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.MATCH_PARENT, 1f)
                    }
                }

                rowLayout.addView(leftCell)
                rowLayout.addView(centerDivider)
                rowLayout.addView(rightCell)
                outerWrap.addView(rowLayout)
                rowsContainer.addView(outerWrap)
                rowViews.add(outerWrap)
            }

            scrollView.post { updateMinimapViewport() }
        }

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
            val hitRow = visibleRows.getOrNull(visibleIdx)
            if (hitRow != null && hitRow.blockId >= 0 && hitRow.blockId != activeBlockIdx) {
                activeBlockIdx = hitRow.blockId
                scrubSelectionChanged = true
                minimapView.setActiveBlock(activeBlockIdx)
                updateSummary()
            }
            if (isFinished && scrubSelectionChanged) {
                scrubSelectionChanged = false
                val keepScrollY = scrollView.scrollY
                renderRows()
                scrollView.post {
                    scrollView.scrollTo(0, keepScrollY)
                    updateMinimapViewport()
                }
            }
        }

        fun scrollToActiveBlock() {
            if (activeBlockIdx < 0 || activeBlockIdx >= currentResult.blockStartRowIndices.size) return
            val targetRow = currentResult.blockStartRowIndices[activeBlockIdx]
            scrollView.post {
                val childIdx = if (onlyDiffMode) {
                    currentResult.rows.take(targetRow).count { it.type != RowType.EQUAL && it.type != RowType.IGNORED }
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
            currentResult = compare(leftSourceLines, rightSourceLines ?: emptyList(), options = currentOptions())
            activeBlockIdx = if (currentResult.blockStartRowIndices.isEmpty()) {
                -1
            } else {
                activeBlockIdx.coerceIn(0, currentResult.blockStartRowIndices.size - 1)
            }
            renderRows()
            scrollToActiveBlock()
        }

        fun jumpToBlock(delta: Int) {
            val totalBlocks = currentResult.blockStartRowIndices.size
            if (totalBlocks == 0) return
            activeBlockIdx = (activeBlockIdx + delta + totalBlocks) % totalBlocks
            renderRows()
            scrollToActiveBlock()
        }

        fun undoMerge(): Boolean {
            val snap = mergeUndoStack.removeLastOrNull() ?: run {
                Toast.makeText(context, context.getString(R.string.diff_toast_no_undo), Toast.LENGTH_SHORT).show()
                return false
            }
            mergeRedoStack.addLast(
                MergeSnapshot(
                    leftLines = leftSourceLines.toList(),
                    rightLines = rightSourceLines?.toList(),
                    activeBlockIdx = activeBlockIdx,
                    leftDirty = leftDirty,
                    rightDirty = rightDirty
                )
            )
            leftSourceLines.clear()
            leftSourceLines.addAll(snap.leftLines)
            if (rightSourceLines != null && snap.rightLines != null) {
                rightSourceLines.clear()
                rightSourceLines.addAll(snap.rightLines)
            }
            leftDirty = snap.leftDirty
            rightDirty = snap.rightDirty
            currentResult = compare(leftSourceLines, rightSourceLines ?: emptyList(), options = currentOptions())
            activeBlockIdx = if (currentResult.blockStartRowIndices.isEmpty()) -1
            else snap.activeBlockIdx.coerceIn(0, currentResult.blockStartRowIndices.size - 1)
            renderRows()
            scrollToActiveBlock()
            Toast.makeText(context, context.getString(R.string.diff_toast_undone), Toast.LENGTH_SHORT).show()
            return true
        }

        fun redoMerge(): Boolean {
            val snap = mergeRedoStack.removeLastOrNull() ?: run {
                Toast.makeText(context, context.getString(R.string.diff_toast_no_redo), Toast.LENGTH_SHORT).show()
                return false
            }
            mergeUndoStack.addLast(
                MergeSnapshot(
                    leftLines = leftSourceLines.toList(),
                    rightLines = rightSourceLines?.toList(),
                    activeBlockIdx = activeBlockIdx,
                    leftDirty = leftDirty,
                    rightDirty = rightDirty
                )
            )
            leftSourceLines.clear()
            leftSourceLines.addAll(snap.leftLines)
            if (rightSourceLines != null && snap.rightLines != null) {
                rightSourceLines.clear()
                rightSourceLines.addAll(snap.rightLines)
            }
            leftDirty = snap.leftDirty
            rightDirty = snap.rightDirty
            currentResult = compare(leftSourceLines, rightSourceLines ?: emptyList(), options = currentOptions())
            activeBlockIdx = if (currentResult.blockStartRowIndices.isEmpty()) -1
            else snap.activeBlockIdx.coerceIn(0, currentResult.blockStartRowIndices.size - 1)
            renderRows()
            scrollToActiveBlock()
            Toast.makeText(context, context.getString(R.string.diff_toast_redone), Toast.LENGTH_SHORT).show()
            return true
        }

        fun mergeActiveBlock(copyRightToLeft: Boolean) {
            if (activeBlockIdx < 0 || activeBlockIdx >= currentResult.blockStartRowIndices.size) return
            if (!copyRightToLeft && rightSourceLines == null) {
                Toast.makeText(context, context.getString(R.string.diff_toast_external_readonly), Toast.LENGTH_SHORT).show()
                return
            }

            val blocks = computeDiffBlocks(currentResult)
            val activeBlock = blocks.getOrNull(activeBlockIdx) ?: return

            if (mergeUndoStack.size >= 50) mergeUndoStack.removeFirst()
            mergeUndoStack.addLast(
                MergeSnapshot(
                    leftLines = leftSourceLines.toList(),
                    rightLines = rightSourceLines?.toList(),
                    activeBlockIdx = activeBlockIdx,
                    leftDirty = leftDirty,
                    rightDirty = rightDirty
                )
            )
            mergeRedoStack.clear()

            if (copyRightToLeft) {
                val mergedLeft = applyBlockToLeft(leftSourceLines, rightSourceLines ?: emptyList(), activeBlock)
                leftSourceLines.clear()
                leftSourceLines.addAll(mergedLeft.ifEmpty { listOf("") })
                leftDirty = true
                Toast.makeText(context, context.getString(R.string.diff_toast_merged_left), Toast.LENGTH_SHORT).show()
            } else {
                val targetRight = rightSourceLines!!
                val mergedRight = applyBlockToRight(leftSourceLines, targetRight, activeBlock)
                targetRight.clear()
                targetRight.addAll(mergedRight.ifEmpty { listOf("") })
                rightDirty = true
                Toast.makeText(context, context.getString(R.string.diff_toast_merged_right), Toast.LENGTH_SHORT).show()
            }

            currentResult = compare(leftSourceLines, rightSourceLines ?: emptyList(), options = currentOptions())
            activeBlockIdx = if (currentResult.blockStartRowIndices.isEmpty()) -1
            else min(activeBlockIdx, currentResult.blockStartRowIndices.size - 1)
            renderRows()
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

        dialog.setContentView(root)
        dialog.window?.setLayout(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT)

        dialog.setOnKeyListener { _, keyCode, event ->
            if (isDiffViewerCloseKey(keyCode)) {
                if (event.action == KeyEvent.ACTION_DOWN && event.repeatCount == 0) {
                    dialog.dismiss()
                }
                return@setOnKeyListener true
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
            if (leftDirty || rightDirty) {
                onMerged(leftDirty, rightDirty)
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
