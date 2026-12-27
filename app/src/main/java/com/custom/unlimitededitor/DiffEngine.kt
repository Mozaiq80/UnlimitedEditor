package com.custom.unlimitededitor

import android.app.Dialog
import android.content.Context
import android.content.res.Configuration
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
import kotlin.math.abs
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

    fun applyTheme(palette: DiffEngine.DiffThemePalette) {
        trackPaint.color = palette.minimapTrackBg
        trackBorderPaint.color = palette.minimapTrackBorder
        activeBlockBorderPaint.color = palette.activeBlockBorder
        viewportFillPaint.color = palette.minimapViewportFill
        viewportBorderPaint.color = palette.minimapViewportBorder
        invalidate()
    }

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

    const val PORTRAIT_SPLIT_MAX_WIDTH_DP = 600

    enum class DiffSplitMode { VERTICAL_SPLIT, HORIZONTAL_SPLIT }

    data class DiffSplitLayoutSpec(
        val mode: DiffSplitMode,
        val isPortraitSplit: Boolean,
        val containerOrientation: Int,
        val leftPanelWidth: Int,
        val leftPanelHeight: Int,
        val leftPanelWeight: Float,
        val rightPanelWidth: Int,
        val rightPanelHeight: Int,
        val rightPanelWeight: Float,
        val dividerThicknessDp: Int,
        val useCenterMinimapOverlay: Boolean
    )

    private var activeConfigChangeHandler: ((Configuration) -> Unit)? = null
    private var activeThemeChangeHandler: ((EditorTheme) -> Unit)? = null

    data class DiffThemePalette(
        val rootBg: Int,
        val toolbarBg: Int,
        val summaryBg: Int,
        val summaryText: Int,
        val btnBg: Int,
        val btnText: Int,
        val btnStroke: Int,
        val btnActiveBg: Int,
        val btnActiveText: Int,
        val btnActiveStroke: Int,
        val btnMergeLeftBg: Int,
        val btnMergeLeftText: Int,
        val btnMergeRightBg: Int,
        val btnMergeRightText: Int,
        val btnCloseBg: Int,
        val btnCloseText: Int,
        val activeHeaderBg: Int,
        val activeHeaderText: Int,
        val inactiveHeaderBg: Int,
        val inactiveHeaderText: Int,
        val dividerColor: Int,
        val rowEqualBg: Int,
        val rowEqualText: Int,
        val rowIgnoredBg: Int,
        val rowIgnoredText: Int,
        val rowChangedBg: Int,
        val rowChangedSelectedBg: Int,
        val rowDelBg: Int,
        val rowDelSelectedBg: Int,
        val rowAddBg: Int,
        val rowAddSelectedBg: Int,
        val rowPaddingBg: Int,
        val rowPaddingText: Int,
        val inlineChangedHighlight: Int,
        val inlineChangedSelectedHighlight: Int,
        val currentLineBorder: Int,
        val currentLineTintBg: Int,
        val activeBlockBorder: Int,
        val editBarBg: Int,
        val editInputBg: Int,
        val editInputText: Int,
        val editInputHint: Int,
        val editInputStroke: Int,
        val editLabelText: Int,
        val editOppositeText: Int,
        val minimapTrackBg: Int,
        val minimapTrackBorder: Int,
        val minimapViewportFill: Int,
        val minimapViewportBorder: Int
    )

    fun blendAlphaOver(baseColor: Int, overlayRgb: Int, alpha: Int): Int {
        val a = alpha.coerceIn(0, 255)
        val inv = 255 - a
        val bR = (baseColor shr 16) and 0xFF
        val bG = (baseColor shr 8) and 0xFF
        val bB = baseColor and 0xFF
        val oR = (overlayRgb shr 16) and 0xFF
        val oG = (overlayRgb shr 8) and 0xFF
        val oB = overlayRgb and 0xFF
        val r = (oR * a + bR * inv) / 255
        val g = (oG * a + bG * inv) / 255
        val b = (oB * a + bB * inv) / 255
        return (0xFF shl 24) or (r shl 16) or (g shl 8) or b
    }

    private fun darkenRgb(color: Int, factor: Float): Int {
        val f = factor.coerceIn(0f, 1f)
        val r = (((color shr 16) and 0xFF) * f).toInt().coerceIn(0, 255)
        val g = (((color shr 8) and 0xFF) * f).toInt().coerceIn(0, 255)
        val b = ((color and 0xFF) * f).toInt().coerceIn(0, 255)
        return (0xFF shl 24) or (r shl 16) or (g shl 8) or b
    }

    fun resolveDiffThemePalette(theme: EditorTheme): DiffThemePalette {
        val isDark = theme.isDark
        val accentForWhiteText = if (EditorTheme.computeLuminance255(theme.accent) >= 145) {
            darkenRgb(theme.accent, 0.72f)
        } else {
            theme.accent
        }
        val changedRgb = 0xEAB308
        val addRgb = 0x22C55E
        val delRgb = 0xEF4444
        val activeAccentRgb = accentForWhiteText and 0x00FFFFFF
        val base = theme.bg
        val muted = theme.mutedText
        val surface = theme.surfaceBg
        val divider = theme.chromeBorder
        return DiffThemePalette(
            rootBg = base,
            toolbarBg = theme.chromeBg,
            summaryBg = theme.topBarBg,
            summaryText = theme.topBarText,
            btnBg = surface,
            btnText = theme.text,
            btnStroke = divider,
            btnActiveBg = blendAlphaOver(surface, activeAccentRgb, if (isDark) 72 else 36),
            btnActiveText = if (isDark) theme.text else accentForWhiteText,
            btnActiveStroke = accentForWhiteText,
            btnMergeLeftBg = blendAlphaOver(surface, activeAccentRgb, if (isDark) 60 else 30),
            btnMergeLeftText = theme.text,
            btnMergeRightBg = blendAlphaOver(surface, addRgb, if (isDark) 58 else 32),
            btnMergeRightText = theme.text,
            btnCloseBg = blendAlphaOver(surface, delRgb, if (isDark) 64 else 30),
            btnCloseText = theme.text,
            activeHeaderBg = accentForWhiteText,
            activeHeaderText = 0xFFFFFFFF.toInt(),
            inactiveHeaderBg = surface,
            inactiveHeaderText = muted,
            dividerColor = divider,
            rowEqualBg = base,
            rowEqualText = theme.text,
            rowIgnoredBg = blendAlphaOver(base, divider and 0x00FFFFFF, if (isDark) 36 else 56),
            rowIgnoredText = muted,
            rowChangedBg = blendAlphaOver(base, changedRgb, if (isDark) 44 else 42),
            rowChangedSelectedBg = blendAlphaOver(base, changedRgb, if (isDark) 74 else 72),
            rowDelBg = blendAlphaOver(base, delRgb, if (isDark) 46 else 36),
            rowDelSelectedBg = blendAlphaOver(base, delRgb, if (isDark) 76 else 66),
            rowAddBg = blendAlphaOver(base, addRgb, if (isDark) 42 else 36),
            rowAddSelectedBg = blendAlphaOver(base, addRgb, if (isDark) 70 else 66),
            rowPaddingBg = blendAlphaOver(base, divider and 0x00FFFFFF, if (isDark) 42 else 68),
            rowPaddingText = muted,
            inlineChangedHighlight = blendAlphaOver(base, changedRgb, if (isDark) 108 else 96),
            inlineChangedSelectedHighlight = blendAlphaOver(base, changedRgb, if (isDark) 148 else 138),
            currentLineBorder = accentForWhiteText,
            currentLineTintBg = blendAlphaOver(base, activeAccentRgb, if (isDark) 48 else 26),
            activeBlockBorder = accentForWhiteText,
            editBarBg = theme.chromeBg,
            editInputBg = base,
            editInputText = theme.text,
            editInputHint = muted,
            editInputStroke = divider,
            editLabelText = if (isDark) theme.text else accentForWhiteText,
            editOppositeText = muted,
            minimapTrackBg = surface,
            minimapTrackBorder = divider,
            minimapViewportFill = EditorTheme.applyMutedAlpha(theme.text, if (isDark) 48 else 38),
            minimapViewportBorder = EditorTheme.applyMutedAlpha(theme.text, if (isDark) 150 else 135)
        )
    }

    fun onDiffDialogThemeChanged(theme: EditorTheme) {
        activeThemeChangeHandler?.invoke(theme)
    }

    fun isPortraitDiffLayout(screenWidthDp: Int): Boolean =
        screenWidthDp <= PORTRAIT_SPLIT_MAX_WIDTH_DP

    fun resolveDiffSplitLayout(
        screenWidthDp: Int,
        minimapPosition: Int = EditorSettings.DIFF_MINIMAP_CENTER
    ): DiffSplitLayoutSpec {
        val portrait = isPortraitDiffLayout(screenWidthDp)
        return if (portrait) {
            DiffSplitLayoutSpec(
                mode = DiffSplitMode.VERTICAL_SPLIT,
                isPortraitSplit = true,
                containerOrientation = LinearLayout.VERTICAL,
                leftPanelWidth = ViewGroup.LayoutParams.MATCH_PARENT,
                leftPanelHeight = 0,
                leftPanelWeight = 1f,
                rightPanelWidth = ViewGroup.LayoutParams.MATCH_PARENT,
                rightPanelHeight = 0,
                rightPanelWeight = 1f,
                dividerThicknessDp = 1,
                useCenterMinimapOverlay = false
            )
        } else {
            DiffSplitLayoutSpec(
                mode = DiffSplitMode.HORIZONTAL_SPLIT,
                isPortraitSplit = false,
                containerOrientation = LinearLayout.HORIZONTAL,
                leftPanelWidth = 0,
                leftPanelHeight = ViewGroup.LayoutParams.MATCH_PARENT,
                leftPanelWeight = 1f,
                rightPanelWidth = 0,
                rightPanelHeight = ViewGroup.LayoutParams.MATCH_PARENT,
                rightPanelWeight = 1f,
                dividerThicknessDp = 1,
                useCenterMinimapOverlay = (minimapPosition == EditorSettings.DIFF_MINIMAP_CENTER)
            )
        }
    }

    private inline fun computeSyncedScrollYIndexed(
        sourceScrollY: Int,
        sourceMaxScrollY: Int,
        rowCount: Int,
        targetMaxScrollY: Int,
        sourceTop: (Int) -> Int,
        sourceHeight: (Int) -> Int,
        targetTop: (Int) -> Int,
        targetHeight: (Int) -> Int
    ): Int {
        if (sourceScrollY <= 0 || rowCount <= 0 || targetMaxScrollY <= 0) return 0
        if (sourceMaxScrollY > 0 && sourceScrollY >= sourceMaxScrollY) return targetMaxScrollY

        var matchedIdx = rowCount - 1
        for (i in 0 until rowCount) {
            if (sourceTop(i) + sourceHeight(i) > sourceScrollY) {
                matchedIdx = i
                break
            }
        }
        val sTop = sourceTop(matchedIdx)
        val sHeight = sourceHeight(matchedIdx)
        val frac = if (sHeight > 0) {
            ((sourceScrollY - sTop).toFloat() / sHeight.toFloat()).coerceIn(0f, 1f)
        } else {
            0f
        }
        val mapped = targetTop(matchedIdx) + (frac * targetHeight(matchedIdx).coerceAtLeast(0)).toInt()
        return mapped.coerceIn(0, targetMaxScrollY)
    }

    fun computeSyncedScrollY(
        sourceScrollY: Int,
        sourceMaxScrollY: Int,
        sourceRowTops: IntArray,
        sourceRowHeights: IntArray,
        targetRowTops: IntArray,
        targetRowHeights: IntArray,
        targetMaxScrollY: Int
    ): Int {
        val count = min(
            min(sourceRowTops.size, sourceRowHeights.size),
            min(targetRowTops.size, targetRowHeights.size)
        )
        return computeSyncedScrollYIndexed(
            sourceScrollY = sourceScrollY,
            sourceMaxScrollY = sourceMaxScrollY,
            rowCount = count,
            targetMaxScrollY = targetMaxScrollY,
            sourceTop = { sourceRowTops[it] },
            sourceHeight = { sourceRowHeights[it] },
            targetTop = { targetRowTops[it] },
            targetHeight = { targetRowHeights[it] }
        )
    }

    fun onDiffDialogConfigurationChanged(newConfig: Configuration) {
        activeConfigChangeHandler?.invoke(newConfig)
    }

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
        val currentLineIndex: Int,
        val activeSide: DiffSide,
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
        var currentLineIndex: Int = currentResult.blockStartRowIndices.firstOrNull()
            ?: if (currentResult.rows.isNotEmpty()) 0 else -1
        var activeSide: DiffSide = DiffSide.LEFT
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

        private fun clampCursorAndSyncBlock() {
            currentLineIndex = if (currentResult.rows.isEmpty()) {
                -1
            } else {
                currentLineIndex.coerceIn(0, currentResult.rows.lastIndex)
            }
            val rowBlock = currentResult.rows.getOrNull(currentLineIndex)?.blockId ?: -1
            if (rowBlock >= 0) {
                activeBlockIdx = rowBlock
            } else if (currentResult.blockStartRowIndices.isEmpty()) {
                activeBlockIdx = -1
            } else {
                activeBlockIdx = activeBlockIdx.coerceIn(0, currentResult.blockStartRowIndices.size - 1)
            }
        }

        fun moveCurrentLine(delta: Int, onlyDiffMode: Boolean = false): Int {
            val rows = currentResult.rows
            if (rows.isEmpty()) {
                currentLineIndex = -1
                return -1
            }
            val candidateIndices = if (onlyDiffMode) {
                rows.indices.filter { rows[it].type != RowType.EQUAL && rows[it].type != RowType.IGNORED }
            } else {
                rows.indices.toList()
            }
            if (candidateIndices.isEmpty()) {
                currentLineIndex = -1
                return -1
            }
            val curPos = candidateIndices.indexOf(currentLineIndex)
            val nextPos = if (curPos < 0) {
                if (delta >= 0) 0 else candidateIndices.lastIndex
            } else {
                (curPos + delta).coerceIn(0, candidateIndices.lastIndex)
            }
            currentLineIndex = candidateIndices[nextPos]
            clampCursorAndSyncBlock()
            return currentLineIndex
        }

        fun jumpDiffBlock(delta: Int): Int {
            val totalBlocks = currentResult.blockStartRowIndices.size
            if (totalBlocks == 0) return currentLineIndex
            activeBlockIdx = if (activeBlockIdx < 0) 0 else (activeBlockIdx + delta + totalBlocks) % totalBlocks
            currentLineIndex = currentResult.blockStartRowIndices[activeBlockIdx]
            return currentLineIndex
        }

        fun toggleActiveSide(): DiffSide {
            activeSide = if (activeSide == DiffSide.LEFT) DiffSide.RIGHT else DiffSide.LEFT
            return activeSide
        }

        fun selectLine(rowIndex: Int, side: DiffSide? = null) {
            if (side != null) activeSide = side
            if (currentResult.rows.isEmpty()) {
                currentLineIndex = -1
                return
            }
            currentLineIndex = rowIndex.coerceIn(0, currentResult.rows.lastIndex)
            clampCursorAndSyncBlock()
        }

        fun currentEditTarget(): InlineLineEditTarget? =
            resolveEditTarget(currentLineIndex, activeSide)

        fun editCurrentLine(newText: String): Boolean =
            editLine(currentLineIndex, activeSide, newText)

        private fun captureSnapshot(): MergeSnapshot = MergeSnapshot(
            leftLines = leftLines.toList(),
            rightLines = if (canEditRight) rightLines?.toList() else null,
            activeBlockIdx = activeBlockIdx,
            currentLineIndex = currentLineIndex,
            activeSide = activeSide,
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
            activeSide = snap.activeSide
            currentResult = compare(leftLines, rightLines ?: emptyList(), options = options)
            activeBlockIdx = if (currentResult.blockStartRowIndices.isEmpty()) -1
            else snap.activeBlockIdx.coerceIn(0, currentResult.blockStartRowIndices.size - 1)
            currentLineIndex = if (currentResult.rows.isEmpty()) -1
            else snap.currentLineIndex.coerceIn(0, currentResult.rows.lastIndex)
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
            currentLineIndex = rowIndex
            clampCursorAndSyncBlock()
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
            if (activeBlockIdx >= 0) {
                currentLineIndex = currentResult.blockStartRowIndices[activeBlockIdx]
            } else {
                clampCursorAndSyncBlock()
            }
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
            clampCursorAndSyncBlock()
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

        val minActive = min(nA, mA)
        var prefix = 0
        while (prefix < minActive && aKeys[prefix] == bKeys[prefix]) prefix++
        var suffix = 0
        while (suffix < minActive - prefix && aKeys[nA - 1 - suffix] == bKeys[mA - 1 - suffix]) suffix++

        val matches = ArrayList<Pair<Int, Int>>(minActive)
        for (k in 0 until prefix) {
            matches.add(leftActive[k] to rightActive[k])
        }

        val midN = nA - prefix - suffix
        val midM = mA - prefix - suffix
        if (midN > 0 && midM > 0) {
            val dp = Array(midN + 1) { IntArray(midM + 1) }
            for (i in midN - 1 downTo 0) {
                val aKey = aKeys[prefix + i]
                for (j in midM - 1 downTo 0) {
                    dp[i][j] = if (aKey == bKeys[prefix + j]) dp[i + 1][j + 1] + 1 else max(dp[i + 1][j], dp[i][j + 1])
                }
            }
            var u = 0
            var v = 0
            while (u < midN && v < midM) {
                if (aKeys[prefix + u] == bKeys[prefix + v]) {
                    matches.add(leftActive[prefix + u] to rightActive[prefix + v])
                    u++
                    v++
                } else if (dp[u + 1][v] >= dp[u][v + 1]) {
                    u++
                } else {
                    v++
                }
            }
        }

        for (k in 0 until suffix) {
            matches.add(leftActive[nA - suffix + k] to rightActive[mA - suffix + k])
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
        initialTheme: EditorTheme = EditorTheme.values()[EditorSettings.themeIndex.coerceIn(0, EditorTheme.values().lastIndex)],
        onCycleTheme: (() -> EditorTheme)? = null,
        onMerged: (leftUpdated: Boolean, rightUpdated: Boolean) -> Unit
    ): Dialog {
        var currentTheme = initialTheme
        var palette = resolveDiffThemePalette(currentTheme)

        val dialog = Dialog(context, android.R.style.Theme_DeviceDefault_NoActionBar)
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
        var loadedRowIndex = -1
        var loadedSide: DiffSide = session.activeSide
        var loadedLineText = ""
        var isSyncingEditInput = false

        var currentDensity = context.resources.displayMetrics.density
        var minimapWidthPx = (16f * currentDensity).toInt().coerceAtLeast(16)
        var panelDividerHeightPx = max(1, (1f * currentDensity).toInt())
        var isPortraitSplit = isPortraitDiffLayout(context.resources.configuration.screenWidthDp)
        val imm = context.getSystemService(Context.INPUT_METHOD_SERVICE) as? InputMethodManager

        var handleConfigChangedFn: ((Configuration?) -> Unit)? = null
        val root = object : LinearLayout(context) {
            override fun onConfigurationChanged(newConfig: Configuration?) {
                super.onConfigurationChanged(newConfig)
                handleConfigChangedFn?.invoke(newConfig)
            }
        }.apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundColor(palette.rootBg)
            isFocusable = true
            isFocusableInTouchMode = true
        }

        fun applyBtnStyle(btn: TextView, bgColor: Int, textColor: Int, strokeColor: Int) {
            btn.setTextColor(textColor)
            btn.background = GradientDrawable().apply {
                cornerRadius = 12f
                setColor(bgColor)
                setStroke(max(1, currentDensity.toInt()), strokeColor)
            }
        }

        fun makeActionBtn(label: String, onClick: () -> Unit): TextView {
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
                applyBtnStyle(this, palette.btnBg, palette.btnText, palette.btnStroke)
                setOnClickListener { onClick() }
            }
        }

        val toolbarScroll = HorizontalScrollView(context).apply {
            isHorizontalScrollBarEnabled = false
            isFocusable = false
            setBackgroundColor(palette.toolbarBg)
        }
        val toolbar = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            setPadding(12, 10, 12, 10)
            gravity = Gravity.CENTER_VERTICAL
            isFocusable = false
        }

        val summaryTv = TextView(context).apply {
            textSize = 12.5f
            typeface = Typeface.DEFAULT_BOLD
            setTextColor(palette.summaryText)
            setPadding(18, 12, 18, 12)
            setBackgroundColor(palette.summaryBg)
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

        val splitPanelsContainer = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            isFocusable = false
        }
        val leftPanel = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            isFocusable = false
        }
        val leftScrollView = ScrollView(context).apply {
            isFocusable = false
        }
        val leftRowsContainer = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            isFocusable = false
        }
        leftScrollView.addView(leftRowsContainer)
        val panelDivider = View(context).apply {
            setBackgroundColor(palette.dividerColor)
        }
        val rightPanel = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            isFocusable = false
        }
        val rightScrollView = ScrollView(context).apply {
            isFocusable = false
        }
        val rightRowsContainer = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            isFocusable = false
        }
        rightScrollView.addView(rightRowsContainer)

        val contentFrame = FrameLayout(context).apply {
            isFocusable = false
        }

        val minimapView = DiffLocationMinimapView(context).apply {
            isFocusable = false
            contentDescription = context.getString(R.string.diff_minimap_desc)
            applyTheme(palette)
        }

        val bodyContainer = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            isFocusable = false
            layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f)
        }

        val rowViews = ArrayList<LinearLayout>()
        val leftRowViews = ArrayList<LinearLayout>()
        val rightRowViews = ArrayList<LinearLayout>()
        var visibleEntries: List<Pair<Int, SideBySideRow>> = emptyList()
        var isSyncingScroll = false

        fun runWithScrollSyncGuard(action: () -> Unit) {
            if (isSyncingScroll) return
            isSyncingScroll = true
            try {
                action()
            } finally {
                isSyncingScroll = false
            }
        }

        fun detachFromParent(view: View) {
            (view.parent as? ViewGroup)?.removeView(view)
        }

        fun syncScrollViewToPeer(
            source: ScrollView,
            sourceContainer: View,
            sourceRows: List<View>,
            target: ScrollView,
            targetContainer: View,
            targetRows: List<View>
        ) {
            val rowCount = min(sourceRows.size, targetRows.size)
            val sourceMax = max(0, sourceContainer.height - source.height)
            val targetMax = max(0, targetContainer.height - target.height)
            val targetY = computeSyncedScrollYIndexed(
                sourceScrollY = source.scrollY.coerceAtLeast(0),
                sourceMaxScrollY = sourceMax,
                rowCount = rowCount,
                targetMaxScrollY = targetMax,
                sourceTop = { sourceRows[it].top },
                sourceHeight = { sourceRows[it].height },
                targetTop = { targetRows[it].top },
                targetHeight = { targetRows[it].height }
            )
            runWithScrollSyncGuard {
                target.scrollTo(0, targetY)
            }
        }

        data class SavedScrollPositions(val landscapeY: Int, val leftY: Int, val rightY: Int)

        fun captureScrollPositions(): SavedScrollPositions = SavedScrollPositions(
            landscapeY = scrollView.scrollY,
            leftY = leftScrollView.scrollY,
            rightY = rightScrollView.scrollY
        )

        val inlineEditBar = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            visibility = View.VISIBLE
            setBackgroundColor(palette.editBarBg)
        }
        val inlineTopDivider = View(context).apply {
            setBackgroundColor(palette.activeBlockBorder)
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                max(2, (2f * currentDensity).toInt())
            )
        }
        val inlineInfoRow = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding((12 * currentDensity).toInt(), (6 * currentDensity).toInt(), (12 * currentDensity).toInt(), (2 * currentDensity).toInt())
        }
        val inlineTargetLabel = TextView(context).apply {
            textSize = 12f
            typeface = Typeface.DEFAULT_BOLD
            setTextColor(palette.editLabelText)
            setPadding(0, 0, (10 * currentDensity).toInt(), 0)
        }
        val inlineOppositePreview = TextView(context).apply {
            textSize = 11.5f
            typeface = Typeface.MONOSPACE
            setTextColor(palette.editOppositeText)
            maxLines = 1
            ellipsize = TextUtils.TruncateAt.END
            layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
        }
        inlineInfoRow.addView(inlineTargetLabel)
        inlineInfoRow.addView(inlineOppositePreview)

        val inlineInputRow = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding((10 * currentDensity).toInt(), (2 * currentDensity).toInt(), (10 * currentDensity).toInt(), (8 * currentDensity).toInt())
        }
        val inlineEditInput = EditText(context).apply {
            typeface = Typeface.MONOSPACE
            textSize = 13f
            setSingleLine(true)
            inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS
            imeOptions = EditorInfo.IME_ACTION_DONE
            hint = context.getString(R.string.diff_inline_edit_hint)
            contentDescription = context.getString(R.string.diff_inline_edit_input_desc)
            setTextColor(palette.editInputText)
            setHintTextColor(palette.editInputHint)
            setPadding((10 * currentDensity).toInt(), (8 * currentDensity).toInt(), (10 * currentDensity).toInt(), (8 * currentDensity).toInt())
            background = GradientDrawable().apply {
                cornerRadius = 8f
                setColor(palette.editInputBg)
                setStroke(max(1, currentDensity.toInt()), palette.editInputStroke)
            }
            layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f).apply {
                marginEnd = (6 * currentDensity).toInt()
            }
        }
        inlineEditBar.addView(inlineTopDivider)
        inlineEditBar.addView(inlineInfoRow)
        inlineEditBar.addView(inlineInputRow)

        fun updateMinimapViewport() {
            val activeScroll = if (isPortraitSplit) leftScrollView else scrollView
            val activeContainer = if (isPortraitSplit) leftRowsContainer else rowsContainer
            val contentH = activeContainer.height
            val viewportH = activeScroll.height
            if (contentH <= 0 || viewportH <= 0) {
                minimapView.setViewportFractions(0f, 1f)
                return
            }
            val scrollY = activeScroll.scrollY.coerceAtLeast(0)
            val startFrac = (scrollY.toFloat() / contentH.toFloat()).coerceIn(0f, 1f)
            val endFrac = ((scrollY + viewportH).toFloat() / contentH.toFloat()).coerceIn(startFrac, 1f)
            minimapView.setViewportFractions(startFrac, endFrac)
        }

        fun restoreScrollPositions(saved: SavedScrollPositions) {
            if (isPortraitSplit) {
                runWithScrollSyncGuard {
                    leftScrollView.scrollTo(0, saved.leftY)
                    rightScrollView.scrollTo(0, saved.rightY)
                }
            } else {
                scrollView.scrollTo(0, saved.landscapeY)
            }
            updateMinimapViewport()
        }

        fun findTopVisibleRowIndex(): Int {
            val activeScroll = if (isPortraitSplit) leftScrollView else scrollView
            val activeRows = if (isPortraitSplit) leftRowViews else rowViews
            if (activeRows.isEmpty()) return 0
            val scrollY = activeScroll.scrollY.coerceAtLeast(0)
            for (i in activeRows.indices) {
                if (activeRows[i].bottom > scrollY) return i
            }
            return activeRows.lastIndex
        }

        scrollView.setOnScrollChangeListener { _, _, _, _, _ ->
            if (!isPortraitSplit) updateMinimapViewport()
        }
        leftScrollView.setOnScrollChangeListener { _, _, _, _, _ ->
            if (!isPortraitSplit || isSyncingScroll) return@setOnScrollChangeListener
            syncScrollViewToPeer(leftScrollView, leftRowsContainer, leftRowViews, rightScrollView, rightRowsContainer, rightRowViews)
            updateMinimapViewport()
        }
        rightScrollView.setOnScrollChangeListener { _, _, _, _, _ ->
            if (!isPortraitSplit || isSyncingScroll) return@setOnScrollChangeListener
            syncScrollViewToPeer(rightScrollView, rightRowsContainer, rightRowViews, leftScrollView, leftRowsContainer, leftRowViews)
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

        val headerBar = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            setBackgroundColor(palette.toolbarBg)
        }
        val leftHeader = TextView(context).apply {
            textSize = 12f
            maxLines = 1
            ellipsize = TextUtils.TruncateAt.END
            setPadding(14, 10, 14, 10)
        }
        val rightHeader = TextView(context).apply {
            textSize = 12f
            maxLines = 1
            ellipsize = TextUtils.TruncateAt.END
            setPadding(14, 10, 14, 10)
        }
        val headerCenterSpacer = View(context).apply {
            setBackgroundColor(palette.toolbarBg)
            layoutParams = LinearLayout.LayoutParams(minimapWidthPx, 1)
        }

        fun updatePanelHeaders() {
            val editingBadge = context.getString(R.string.diff_badge_editing)
            val leftActive = session.activeSide == DiffSide.LEFT
            val rightActive = session.activeSide == DiffSide.RIGHT
            val leftBase = context.getString(R.string.diff_header_left, leftTitle)
            val rightBase = context.getString(R.string.diff_header_right, rightTitle)

            leftHeader.text = if (leftActive) "$editingBadge $leftBase" else leftBase
            leftHeader.typeface = if (leftActive) Typeface.DEFAULT_BOLD else Typeface.DEFAULT
            leftHeader.setTextColor(if (leftActive) palette.activeHeaderText else palette.inactiveHeaderText)
            leftHeader.setBackgroundColor(if (leftActive) palette.activeHeaderBg else palette.inactiveHeaderBg)

            rightHeader.text = if (rightActive && session.canEditRight) "$editingBadge $rightBase" else rightBase
            rightHeader.typeface = if (rightActive) Typeface.DEFAULT_BOLD else Typeface.DEFAULT
            rightHeader.setTextColor(if (rightActive) palette.activeHeaderText else palette.inactiveHeaderText)
            rightHeader.setBackgroundColor(if (rightActive) palette.activeHeaderBg else palette.inactiveHeaderBg)
        }

        fun applySplitAndMinimapLayout() {
            val layoutSpec = resolveDiffSplitLayout(
                screenWidthDp = if (isPortraitSplit) PORTRAIT_SPLIT_MAX_WIDTH_DP else PORTRAIT_SPLIT_MAX_WIDTH_DP + 1,
                minimapPosition = minimapPosition
            )
            detachFromParent(leftHeader)
            detachFromParent(rightHeader)
            detachFromParent(headerCenterSpacer)
            detachFromParent(leftScrollView)
            detachFromParent(rightScrollView)
            detachFromParent(leftPanel)
            detachFromParent(rightPanel)
            detachFromParent(panelDivider)
            detachFromParent(scrollView)
            detachFromParent(splitPanelsContainer)
            detachFromParent(minimapView)
            detachFromParent(contentFrame)

            headerBar.removeAllViews()
            leftPanel.removeAllViews()
            rightPanel.removeAllViews()
            splitPanelsContainer.removeAllViews()
            contentFrame.removeAllViews()
            bodyContainer.removeAllViews()

            val useCenterOverlay = layoutSpec.useCenterMinimapOverlay
            headerCenterSpacer.layoutParams = LinearLayout.LayoutParams(minimapWidthPx, 1)
            headerCenterSpacer.visibility = if (useCenterOverlay) View.VISIBLE else View.GONE

            if (layoutSpec.isPortraitSplit) {
                headerBar.visibility = View.GONE
                leftPanel.addView(
                    leftHeader,
                    LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT)
                )
                leftPanel.addView(
                    leftScrollView,
                    LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f)
                )
                rightPanel.addView(
                    rightHeader,
                    LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT)
                )
                rightPanel.addView(
                    rightScrollView,
                    LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f)
                )

                splitPanelsContainer.orientation = layoutSpec.containerOrientation
                splitPanelsContainer.addView(
                    leftPanel,
                    LinearLayout.LayoutParams(layoutSpec.leftPanelWidth, layoutSpec.leftPanelHeight, layoutSpec.leftPanelWeight)
                )
                splitPanelsContainer.addView(
                    panelDivider,
                    LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, panelDividerHeightPx)
                )
                splitPanelsContainer.addView(
                    rightPanel,
                    LinearLayout.LayoutParams(layoutSpec.rightPanelWidth, layoutSpec.rightPanelHeight, layoutSpec.rightPanelWeight)
                )

                contentFrame.addView(
                    splitPanelsContainer,
                    FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT)
                )
            } else {
                headerBar.visibility = View.VISIBLE
                headerBar.orientation = layoutSpec.containerOrientation
                headerBar.addView(
                    leftHeader,
                    LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
                )
                headerBar.addView(headerCenterSpacer)
                headerBar.addView(
                    rightHeader,
                    LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
                )

                contentFrame.addView(
                    scrollView,
                    FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT)
                )
            }
            updatePanelHeaders()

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
                    if (layoutSpec.isPortraitSplit) {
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

        fun syncBottomEditBarFromSession(keepSelectionAtEnd: Boolean = false) {
            if (session.currentResult.rows.isEmpty() || session.currentLineIndex !in session.currentResult.rows.indices) {
                inlineEditBar.visibility = View.GONE
                loadedRowIndex = -1
                loadedLineText = ""
                return
            }
            val target = session.currentEditTarget() ?: return
            val side = session.activeSide
            val editable = (side == DiffSide.LEFT || session.canEditRight)
            inlineEditBar.visibility = View.VISIBLE
            loadedRowIndex = target.rowIndex
            loadedSide = side
            loadedLineText = target.initialText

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

            isSyncingEditInput = true
            inlineEditInput.isEnabled = editable
            if (inlineEditInput.text.toString() != target.initialText) {
                inlineEditInput.setText(target.initialText)
            }
            if (keepSelectionAtEnd || inlineEditInput.hasFocus()) {
                inlineEditInput.setSelection(inlineEditInput.text.length)
            }
            isSyncingEditInput = false
        }

        fun commitPendingLineEdit(showToast: Boolean): Boolean {
            if (isSyncingEditInput) return false
            if (loadedRowIndex < 0) return false
            if (loadedSide == DiffSide.RIGHT && !session.canEditRight) return false
            val currentInputText = inlineEditInput.text.toString()
            if (currentInputText == loadedLineText) return false
            val applied = session.editLine(loadedRowIndex, loadedSide, currentInputText)
            if (applied) {
                loadedLineText = currentInputText
                onLiveBufferChanged?.invoke(session.leftDirty, session.rightDirty)
                if (showToast) {
                    Toast.makeText(context, context.getString(R.string.diff_toast_line_applied), Toast.LENGTH_SHORT).show()
                }
            }
            return applied
        }

        fun exitLineEditFocus(restoreUncommitted: Boolean = false) {
            if (restoreUncommitted) {
                isSyncingEditInput = true
                inlineEditInput.setText(loadedLineText)
                isSyncingEditInput = false
            }
            inlineEditInput.clearFocus()
            imm?.hideSoftInputFromWindow(inlineEditInput.windowToken, 0)
            root.requestFocus()
            renderRowsFn()
        }

        fun enterLineEditFocus() {
            if (session.activeSide == DiffSide.RIGHT && !session.canEditRight) {
                Toast.makeText(context, context.getString(R.string.diff_toast_external_readonly), Toast.LENGTH_SHORT).show()
                return
            }
            syncBottomEditBarFromSession(keepSelectionAtEnd = true)
            inlineEditInput.requestFocus()
            inlineEditInput.setSelection(inlineEditInput.text.length)
            imm?.showSoftInput(inlineEditInput, InputMethodManager.SHOW_IMPLICIT)
            renderRowsFn()
        }

        fun scrollToCurrentLine() {
            if (session.currentLineIndex < 0) return
            val visiblePos = visibleEntries.indexOfFirst { it.first == session.currentLineIndex }
            if (visiblePos < 0) return
            if (isPortraitSplit) {
                val activeScroll = if (session.activeSide == DiffSide.LEFT) leftScrollView else rightScrollView
                val peerScroll = if (session.activeSide == DiffSide.LEFT) rightScrollView else leftScrollView
                val activeRows = if (session.activeSide == DiffSide.LEFT) leftRowViews else rightRowViews
                val peerRows = if (session.activeSide == DiffSide.LEFT) rightRowViews else leftRowViews
                activeScroll.post {
                    val activeView = activeRows.getOrNull(visiblePos)
                    val peerView = peerRows.getOrNull(visiblePos)
                    if (activeView != null) {
                        val vpH = activeScroll.height
                        if (vpH > 0 && (activeView.top < activeScroll.scrollY || activeView.bottom > activeScroll.scrollY + vpH)) {
                            val targetY = max(0, activeView.top - vpH / 3)
                            activeScroll.scrollTo(0, targetY)
                            if (peerView != null) {
                                val peerVpH = peerScroll.height
                                runWithScrollSyncGuard {
                                    peerScroll.scrollTo(0, max(0, peerView.top - max(0, peerVpH / 3)))
                                }
                            }
                        }
                    }
                    updateMinimapViewport()
                }
            } else {
                scrollView.post {
                    rowViews.getOrNull(visiblePos)?.let { rowView ->
                        val vpH = scrollView.height
                        if (vpH > 0 && (rowView.top < scrollView.scrollY || rowView.bottom > scrollView.scrollY + vpH)) {
                            scrollView.scrollTo(0, max(0, rowView.top - vpH / 3))
                        }
                    }
                    updateMinimapViewport()
                }
            }
        }

        fun applyInlineEditAndExit() {
            val savedScroll = captureScrollPositions()
            commitPendingLineEdit(showToast = true)
            exitLineEditFocus(restoreUncommitted = false)
            syncBottomEditBarFromSession()
            val postView = if (isPortraitSplit) leftScrollView else scrollView
            postView.post { restoreScrollPositions(savedScroll) }
        }

        val btnInlineApply = makeActionBtn(context.getString(R.string.diff_inline_btn_apply)) {
            applyInlineEditAndExit()
        }
        val btnInlineCancel = makeActionBtn(context.getString(R.string.diff_inline_btn_cancel)) {
            exitLineEditFocus(restoreUncommitted = true)
        }
        inlineInputRow.addView(inlineEditInput)
        inlineInputRow.addView(btnInlineApply)
        inlineInputRow.addView(btnInlineCancel)

        inlineEditInput.setOnEditorActionListener { _, actionId, event ->
            if (actionId == EditorInfo.IME_ACTION_DONE ||
                (event != null && event.keyCode == KeyEvent.KEYCODE_ENTER && event.action == KeyEvent.ACTION_DOWN)
            ) {
                applyInlineEditAndExit()
                true
            } else {
                false
            }
        }

        fun renderRows() {
            rowsContainer.removeAllViews()
            rowViews.clear()
            leftRowsContainer.removeAllViews()
            leftRowViews.clear()
            rightRowsContainer.removeAllViews()
            rightRowViews.clear()
            updateSummary()
            updatePanelHeaders()

            val allEntries = session.currentResult.rows.mapIndexed { idx, row -> idx to row }
            val filteredEntries = if (onlyDiffMode) {
                allEntries.filter { (_, row) -> row.type != RowType.EQUAL && row.type != RowType.IGNORED }
            } else {
                allEntries
            }
            visibleEntries = filteredEntries
            minimapView.setDiffData(filteredEntries.map { it.second }, session.activeBlockIdx)

            if (session.currentResult.rows.isEmpty() || (session.currentResult.blockStartRowIndices.isEmpty() && onlyDiffMode)) {
                val emptyMsg = context.getString(R.string.diff_files_identical)
                if (isPortraitSplit) {
                    leftRowsContainer.addView(TextView(context).apply {
                        text = emptyMsg
                        textSize = 14f
                        setTextColor(palette.rowEqualText)
                        gravity = Gravity.CENTER
                        setPadding(24, 60, 24, 60)
                    })
                    rightRowsContainer.addView(TextView(context).apply {
                        text = emptyMsg
                        textSize = 14f
                        setTextColor(palette.rowEqualText)
                        gravity = Gravity.CENTER
                        setPadding(24, 60, 24, 60)
                    })
                    leftScrollView.post { updateMinimapViewport() }
                } else {
                    rowsContainer.addView(TextView(context).apply {
                        text = emptyMsg
                        textSize = 14f
                        setTextColor(palette.rowEqualText)
                        gravity = Gravity.CENTER
                        setPadding(24, 60, 24, 60)
                    })
                    scrollView.post { updateMinimapViewport() }
                }
                return
            }

            val useCenterMinimapGap = !isPortraitSplit && minimapPosition == EditorSettings.DIFF_MINIMAP_CENTER

            fun buildEditableCell(
                fullRowIndex: Int,
                side: DiffSide,
                bgColor: Int,
                textColor: Int,
                displayText: CharSequence,
                isCurrentRow: Boolean,
                isEditable: Boolean
            ): LinearLayout {
                val isFocusedCell = isCurrentRow && side == session.activeSide
                val cellWrap = LinearLayout(context).apply {
                    orientation = LinearLayout.HORIZONTAL
                    gravity = Gravity.CENTER_VERTICAL
                    isFocusable = false
                    if (isFocusedCell) {
                        background = GradientDrawable().apply {
                            setColor(blendAlphaOver(bgColor, palette.currentLineBorder and 0x00FFFFFF, if (currentTheme.isDark) 42 else 24))
                            setStroke(max(2, (2f * currentDensity).toInt()), palette.currentLineBorder)
                        }
                    } else if (isCurrentRow) {
                        setBackgroundColor(blendAlphaOver(bgColor, palette.currentLineBorder and 0x00FFFFFF, if (currentTheme.isDark) 18 else 10))
                    } else {
                        setBackgroundColor(bgColor)
                    }
                    layoutParams = if (isPortraitSplit) {
                        LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT)
                    } else {
                        LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.MATCH_PARENT, 1f)
                    }
                    setOnClickListener {
                        if (loadedRowIndex != fullRowIndex || loadedSide != side) {
                            commitPendingLineEdit(showToast = false)
                        }
                        session.selectLine(fullRowIndex, side)
                        renderRowsFn()
                        syncBottomEditBarFromSession()
                    }
                    setOnLongClickListener {
                        if (loadedRowIndex != fullRowIndex || loadedSide != side) {
                            commitPendingLineEdit(showToast = false)
                        }
                        session.selectLine(fullRowIndex, side)
                        enterLineEditFocus()
                        true
                    }
                }
                val textTv = TextView(context).apply {
                    typeface = if (isFocusedCell) {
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
                if (isEditable && isFocusedCell) {
                    val editIcon = TextView(context).apply {
                        text = "\u270E"
                        textSize = 11f
                        gravity = Gravity.CENTER
                        setTextColor(palette.currentLineBorder)
                        setPadding((6 * currentDensity).toInt(), (4 * currentDensity).toInt(), (8 * currentDensity).toInt(), (4 * currentDensity).toInt())
                        contentDescription = context.getString(R.string.diff_edit_line_desc)
                        isFocusable = false
                        setOnClickListener {
                            session.selectLine(fullRowIndex, side)
                            enterLineEditFocus()
                        }
                    }
                    cellWrap.addView(editIcon)
                }
                return cellWrap
            }

            fun makeRowWrap(): LinearLayout =
                LinearLayout(context).apply {
                    orientation = LinearLayout.VERTICAL
                    isFocusable = false
                    layoutParams = LinearLayout.LayoutParams(
                        ViewGroup.LayoutParams.MATCH_PARENT,
                        ViewGroup.LayoutParams.WRAP_CONTENT
                    )
                }

            for ((fullRowIndex, row) in visibleEntries) {
                val isSelectedBlock = (row.blockId >= 0 && row.blockId == session.activeBlockIdx)
                val isCurrentRow = (fullRowIndex == session.currentLineIndex)

                val leftBg: Int
                val rightBg: Int
                val leftTextColor: Int
                val rightTextColor: Int

                when (row.type) {
                    RowType.EQUAL -> {
                        leftBg = palette.rowEqualBg
                        rightBg = palette.rowEqualBg
                        leftTextColor = palette.rowEqualText
                        rightTextColor = palette.rowEqualText
                    }
                    RowType.IGNORED -> {
                        leftBg = palette.rowIgnoredBg
                        rightBg = palette.rowIgnoredBg
                        leftTextColor = palette.rowIgnoredText
                        rightTextColor = palette.rowIgnoredText
                    }
                    RowType.CHANGED -> {
                        leftBg = if (isSelectedBlock) palette.rowChangedSelectedBg else palette.rowChangedBg
                        rightBg = if (isSelectedBlock) palette.rowChangedSelectedBg else palette.rowChangedBg
                        leftTextColor = palette.rowEqualText
                        rightTextColor = palette.rowEqualText
                    }
                    RowType.DEL -> {
                        leftBg = if (isSelectedBlock) palette.rowDelSelectedBg else palette.rowDelBg
                        rightBg = palette.rowPaddingBg
                        leftTextColor = palette.rowEqualText
                        rightTextColor = palette.rowPaddingText
                    }
                    RowType.ADD -> {
                        leftBg = palette.rowPaddingBg
                        rightBg = if (isSelectedBlock) palette.rowAddSelectedBg else palette.rowAddBg
                        leftTextColor = palette.rowPaddingText
                        rightTextColor = palette.rowEqualText
                    }
                }

                val leftMarker = if (isCurrentRow && session.activeSide == DiffSide.LEFT) "\u25B6" else " "
                val rightMarker = if (isCurrentRow && session.activeSide == DiffSide.RIGHT) "\u25B6" else " "
                val lNum = row.leftLineIdx?.plus(1)?.toString()?.padStart(4, ' ') ?: "    "
                val rNum = row.rightLineIdx?.plus(1)?.toString()?.padStart(4, ' ') ?: "    "

                val inlineHighlightColor = if (isSelectedBlock) {
                    palette.inlineChangedSelectedHighlight
                } else {
                    palette.inlineChangedHighlight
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
                    displayText = TextUtils.concat("$leftMarker$lNum ", leftContent),
                    isCurrentRow = isCurrentRow,
                    isEditable = true
                )

                val rightCell = buildEditableCell(
                    fullRowIndex = fullRowIndex,
                    side = DiffSide.RIGHT,
                    bgColor = rightBg,
                    textColor = rightTextColor,
                    displayText = TextUtils.concat("$rightMarker$rNum ", rightContent),
                    isCurrentRow = isCurrentRow,
                    isEditable = session.canEditRight
                )

                if (isPortraitSplit) {
                    val leftOuterWrap = makeRowWrap()
                    leftOuterWrap.addView(leftCell)
                    leftOuterWrap.addView(View(context).apply {
                        setBackgroundColor(palette.dividerColor)
                        layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 1)
                    })
                    leftRowsContainer.addView(leftOuterWrap)
                    leftRowViews.add(leftOuterWrap)

                    val rightOuterWrap = makeRowWrap()
                    rightOuterWrap.addView(rightCell)
                    rightOuterWrap.addView(View(context).apply {
                        setBackgroundColor(palette.dividerColor)
                        layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 1)
                    })
                    rightRowsContainer.addView(rightOuterWrap)
                    rightRowViews.add(rightOuterWrap)
                } else {
                    val outerWrap = makeRowWrap()
                    val rowLayout = LinearLayout(context).apply {
                        orientation = LinearLayout.HORIZONTAL
                        isFocusable = false
                        layoutParams = LinearLayout.LayoutParams(
                            ViewGroup.LayoutParams.MATCH_PARENT,
                            ViewGroup.LayoutParams.WRAP_CONTENT
                        )
                    }
                    val centerDivider = View(context).apply {
                        setBackgroundColor(
                            when {
                                useCenterMinimapGap -> Color.TRANSPARENT
                                isSelectedBlock -> palette.activeBlockBorder
                                else -> palette.dividerColor
                            }
                        )
                        layoutParams = LinearLayout.LayoutParams(
                            if (useCenterMinimapGap) minimapWidthPx else max(1, currentDensity.toInt()),
                            LinearLayout.LayoutParams.MATCH_PARENT
                        )
                    }
                    rowLayout.addView(leftCell)
                    rowLayout.addView(centerDivider)
                    rowLayout.addView(rightCell)
                    outerWrap.addView(rowLayout)
                    outerWrap.addView(View(context).apply {
                        setBackgroundColor(EditorTheme.applyMutedAlpha(palette.dividerColor, 72))
                        layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 1)
                    })
                    rowsContainer.addView(outerWrap)
                    rowViews.add(outerWrap)
                }
            }

            val postView = if (isPortraitSplit) leftScrollView else scrollView
            postView.post { updateMinimapViewport() }
        }
        renderRowsFn = ::renderRows

        var scrubSelectionChanged = false
        minimapView.onScrubRow = { visibleIdx, isFinished ->
            if (isPortraitSplit) {
                runWithScrollSyncGuard {
                    leftRowViews.getOrNull(visibleIdx)?.let { view ->
                        val vpH = leftScrollView.height
                        val centerOffset = if (vpH > 0) max(0, (vpH - min(view.height, vpH / 2)) / 2) else 0
                        leftScrollView.scrollTo(0, max(0, view.top - centerOffset))
                    }
                    rightRowViews.getOrNull(visibleIdx)?.let { view ->
                        val vpH = rightScrollView.height
                        val centerOffset = if (vpH > 0) max(0, (vpH - min(view.height, vpH / 2)) / 2) else 0
                        rightScrollView.scrollTo(0, max(0, view.top - centerOffset))
                    }
                }
                updateMinimapViewport()
            } else {
                rowViews.getOrNull(visibleIdx)?.let { view ->
                    val viewportH = scrollView.height
                    val centerOffset = if (viewportH > 0) {
                        max(0, (viewportH - min(view.height, viewportH / 2)) / 2)
                    } else 0
                    scrollView.scrollTo(0, max(0, view.top - centerOffset))
                    updateMinimapViewport()
                }
            }
            val hitEntry = visibleEntries.getOrNull(visibleIdx)
            if (hitEntry != null && hitEntry.first != session.currentLineIndex) {
                commitPendingLineEdit(showToast = false)
                session.selectLine(hitEntry.first)
                scrubSelectionChanged = true
                minimapView.setActiveBlock(session.activeBlockIdx)
                updateSummary()
            }
            if (isFinished && scrubSelectionChanged) {
                scrubSelectionChanged = false
                val savedScroll = captureScrollPositions()
                renderRowsFn()
                syncBottomEditBarFromSession()
                val postView = if (isPortraitSplit) leftScrollView else scrollView
                postView.post { restoreScrollPositions(savedScroll) }
            }
        }

        fun moveLineBy(delta: Int) {
            val prevIdx = session.currentLineIndex
            val committed = commitPendingLineEdit(showToast = false)
            if (committed) {
                session.selectLine(prevIdx)
            }
            session.moveCurrentLine(delta, onlyDiffMode)
            renderRowsFn()
            syncBottomEditBarFromSession(keepSelectionAtEnd = inlineEditInput.hasFocus())
            scrollToCurrentLine()
        }

        fun jumpToBlock(delta: Int) {
            commitPendingLineEdit(showToast = false)
            val totalBlocks = session.currentResult.blockStartRowIndices.size
            if (totalBlocks == 0) return
            session.jumpDiffBlock(delta)
            renderRowsFn()
            syncBottomEditBarFromSession(keepSelectionAtEnd = inlineEditInput.hasFocus())
            scrollToCurrentLine()
        }

        fun switchActivePanel(targetSide: DiffSide? = null) {
            commitPendingLineEdit(showToast = false)
            if (targetSide != null) {
                session.activeSide = targetSide
            } else {
                session.toggleActiveSide()
            }
            val savedScroll = captureScrollPositions()
            renderRowsFn()
            syncBottomEditBarFromSession(keepSelectionAtEnd = inlineEditInput.hasFocus())
            val postView = if (isPortraitSplit) leftScrollView else scrollView
            postView.post { restoreScrollPositions(savedScroll) }
        }

        leftHeader.setOnClickListener { switchActivePanel(DiffSide.LEFT) }
        rightHeader.setOnClickListener { switchActivePanel(DiffSide.RIGHT) }

        fun recomputeForOptions() {
            commitPendingLineEdit(showToast = false)
            session.updateOptions(currentOptions())
            renderRowsFn()
            syncBottomEditBarFromSession()
            scrollToCurrentLine()
        }

        fun undoMerge(): Boolean {
            if (!session.undo()) {
                Toast.makeText(context, context.getString(R.string.diff_toast_no_undo), Toast.LENGTH_SHORT).show()
                return false
            }
            onLiveBufferChanged?.invoke(session.leftDirty, session.rightDirty)
            renderRowsFn()
            syncBottomEditBarFromSession()
            scrollToCurrentLine()
            Toast.makeText(context, context.getString(R.string.diff_toast_undone), Toast.LENGTH_SHORT).show()
            return true
        }

        fun redoMerge(): Boolean {
            if (!session.redo()) {
                Toast.makeText(context, context.getString(R.string.diff_toast_no_redo), Toast.LENGTH_SHORT).show()
                return false
            }
            onLiveBufferChanged?.invoke(session.leftDirty, session.rightDirty)
            renderRowsFn()
            syncBottomEditBarFromSession()
            scrollToCurrentLine()
            Toast.makeText(context, context.getString(R.string.diff_toast_redone), Toast.LENGTH_SHORT).show()
            return true
        }

        fun mergeActiveBlock(copyRightToLeft: Boolean) {
            commitPendingLineEdit(showToast = false)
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
            syncBottomEditBarFromSession()
            scrollToCurrentLine()
        }

        fun updateToggleBtnStyle(btn: TextView, active: Boolean) {
            if (active) {
                applyBtnStyle(btn, palette.btnActiveBg, palette.btnActiveText, palette.btnActiveStroke)
            } else {
                applyBtnStyle(btn, palette.btnBg, palette.btnText, palette.btnStroke)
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
            commitPendingLineEdit(showToast = false)
            onlyDiffMode = !onlyDiffMode
            btnFilter.text = context.getString(if (onlyDiffMode) R.string.diff_btn_show_all else R.string.diff_btn_only_diff)
            updateToggleBtnStyle(btnFilter, onlyDiffMode)
            if (onlyDiffMode) {
                val curRow = session.currentResult.rows.getOrNull(session.currentLineIndex)
                if (curRow == null || curRow.type == RowType.EQUAL || curRow.type == RowType.IGNORED) {
                    session.moveCurrentLine(1, onlyDiffMode = true)
                }
            }
            renderRows()
            syncBottomEditBarFromSession()
            scrollToCurrentLine()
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
            applyBtnStyle(
                btnMinimapPos,
                if (minimapPosition == EditorSettings.DIFF_MINIMAP_HIDDEN) palette.rowIgnoredBg else palette.btnBg,
                if (minimapPosition == EditorSettings.DIFF_MINIMAP_HIDDEN) palette.rowIgnoredText else palette.btnText,
                palette.btnStroke
            )
            val savedScroll = captureScrollPositions()
            applySplitAndMinimapLayout()
            renderRows()
            val postView = if (isPortraitSplit) leftScrollView else scrollView
            postView.post { restoreScrollPositions(savedScroll) }
        }

        val btnMergeLeft = makeActionBtn(context.getString(R.string.diff_btn_merge_left)) { mergeActiveBlock(copyRightToLeft = true) }
        val btnMergeRight = makeActionBtn(context.getString(R.string.diff_btn_merge_right)) { mergeActiveBlock(copyRightToLeft = false) }
        val btnUndoMerge = makeActionBtn(context.getString(R.string.quick_undo)) { undoMerge() }
        val btnRedoMerge = makeActionBtn(context.getString(R.string.quick_redo)) { redoMerge() }
        val btnClose = makeActionBtn(context.getString(R.string.btn_close)) {
            commitPendingLineEdit(showToast = false)
            dialog.dismiss()
        }

        fun applyDialogTheme(nextTheme: EditorTheme) {
            currentTheme = nextTheme
            palette = resolveDiffThemePalette(nextTheme)
            root.setBackgroundColor(palette.rootBg)
            toolbarScroll.setBackgroundColor(palette.toolbarBg)
            summaryTv.setBackgroundColor(palette.summaryBg)
            summaryTv.setTextColor(palette.summaryText)
            headerBar.setBackgroundColor(palette.toolbarBg)
            headerCenterSpacer.setBackgroundColor(palette.toolbarBg)
            panelDivider.setBackgroundColor(palette.dividerColor)
            inlineEditBar.setBackgroundColor(palette.editBarBg)
            inlineTopDivider.setBackgroundColor(palette.activeBlockBorder)
            inlineTargetLabel.setTextColor(palette.editLabelText)
            inlineOppositePreview.setTextColor(palette.editOppositeText)
            inlineEditInput.setTextColor(palette.editInputText)
            inlineEditInput.setHintTextColor(palette.editInputHint)
            inlineEditInput.background = GradientDrawable().apply {
                cornerRadius = 8f
                setColor(palette.editInputBg)
                setStroke(max(1, currentDensity.toInt()), palette.editInputStroke)
            }
            applyBtnStyle(btnPrev, palette.btnBg, palette.btnText, palette.btnStroke)
            applyBtnStyle(btnNext, palette.btnBg, palette.btnText, palette.btnStroke)
            updateToggleBtnStyle(btnFilter, onlyDiffMode)
            updateToggleBtnStyle(btnIgnoreWs, ignoreWhitespace)
            updateToggleBtnStyle(btnIgnoreBlank, ignoreBlankLines)
            applyBtnStyle(
                btnMinimapPos,
                if (minimapPosition == EditorSettings.DIFF_MINIMAP_HIDDEN) palette.rowIgnoredBg else palette.btnBg,
                if (minimapPosition == EditorSettings.DIFF_MINIMAP_HIDDEN) palette.rowIgnoredText else palette.btnText,
                palette.btnStroke
            )
            applyBtnStyle(btnMergeLeft, palette.btnMergeLeftBg, palette.btnMergeLeftText, palette.btnStroke)
            applyBtnStyle(btnMergeRight, palette.btnMergeRightBg, palette.btnMergeRightText, palette.btnStroke)
            applyBtnStyle(btnUndoMerge, palette.btnBg, palette.btnText, palette.btnStroke)
            applyBtnStyle(btnRedoMerge, palette.btnBg, palette.btnText, palette.btnStroke)
            applyBtnStyle(btnClose, palette.btnCloseBg, palette.btnCloseText, palette.btnStroke)
            applyBtnStyle(btnInlineApply, palette.activeHeaderBg, palette.activeHeaderText, palette.activeHeaderBg)
            applyBtnStyle(btnInlineCancel, palette.btnBg, palette.btnText, palette.btnStroke)
            minimapView.applyTheme(palette)
            val savedScroll = captureScrollPositions()
            renderRows()
            val postView = if (isPortraitSplit) leftScrollView else scrollView
            postView.post { restoreScrollPositions(savedScroll) }
        }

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

        applySplitAndMinimapLayout()

        val configChangeHandler: (Configuration) -> Unit = configHandler@{ newConfig ->
            val widthDp = if (newConfig.screenWidthDp > 0) {
                newConfig.screenWidthDp
            } else {
                context.resources.configuration.screenWidthDp
            }
            val nextPortrait = isPortraitDiffLayout(widthDp)
            val nextDensity = context.resources.displayMetrics.density
            if (nextPortrait == isPortraitSplit && nextDensity == currentDensity) return@configHandler

            val anchorVisibleIdx = findTopVisibleRowIndex()
            isPortraitSplit = nextPortrait
            currentDensity = nextDensity
            minimapWidthPx = (16f * currentDensity).toInt().coerceAtLeast(16)
            panelDividerHeightPx = max(1, (1f * currentDensity).toInt())

            dialog.window?.setLayout(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT)
            applySplitAndMinimapLayout()
            renderRows()

            val postView = if (isPortraitSplit) leftScrollView else scrollView
            postView.post {
                if (anchorVisibleIdx > 0) {
                    if (isPortraitSplit) {
                        runWithScrollSyncGuard {
                            leftRowViews.getOrNull(anchorVisibleIdx)?.let { leftScrollView.scrollTo(0, it.top) }
                            rightRowViews.getOrNull(anchorVisibleIdx)?.let { rightScrollView.scrollTo(0, it.top) }
                        }
                    } else {
                        rowViews.getOrNull(anchorVisibleIdx)?.let { scrollView.scrollTo(0, it.top) }
                    }
                    updateMinimapViewport()
                } else {
                    scrollToCurrentLine()
                }
            }
        }
        handleConfigChangedFn = { newConfig ->
            configChangeHandler(newConfig ?: context.resources.configuration)
        }

        val themeChangeHandler: (EditorTheme) -> Unit = { nextTheme ->
            applyDialogTheme(nextTheme)
        }

        root.addView(toolbarScroll, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))
        root.addView(summaryTv, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))
        root.addView(headerBar, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))
        root.addView(bodyContainer)
        root.addView(inlineEditBar, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))

        dialog.setContentView(root)
        dialog.window?.setLayout(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT)

        dialog.setOnKeyListener { _, keyCode, event ->
            val isCtrl = event.isCtrlPressed || (event.metaState and KeyEvent.META_CTRL_MASK) != 0
            val isAlt = event.isAltPressed || (event.metaState and KeyEvent.META_ALT_MASK) != 0
            val isShift = event.isShiftPressed || (event.metaState and KeyEvent.META_SHIFT_MASK) != 0

            if (event.action == KeyEvent.ACTION_DOWN && isCtrl && !isAlt && keyCode == KeyEvent.KEYCODE_T) {
                val nextTheme = if (onCycleTheme != null) {
                    onCycleTheme.invoke()
                } else {
                    val values = EditorTheme.values()
                    val nextIdx = (values.indexOf(currentTheme) + 1) % values.size
                    EditorSettings.themeIndex = nextIdx
                    values[nextIdx]
                }
                applyDialogTheme(nextTheme)
                return@setOnKeyListener true
            }

            if (keyCode == KeyEvent.KEYCODE_F8) {
                if (event.action == KeyEvent.ACTION_DOWN && event.repeatCount == 0) {
                    commitPendingLineEdit(showToast = false)
                    dialog.dismiss()
                }
                return@setOnKeyListener true
            }

            if (keyCode == KeyEvent.KEYCODE_ESCAPE) {
                if (event.action == KeyEvent.ACTION_DOWN && event.repeatCount == 0) {
                    if (inlineEditInput.hasFocus()) {
                        exitLineEditFocus(restoreUncommitted = true)
                    } else {
                        commitPendingLineEdit(showToast = false)
                        dialog.dismiss()
                    }
                }
                return@setOnKeyListener true
            }

            if (keyCode == KeyEvent.KEYCODE_F6 && !isCtrl && !isAlt) {
                if (event.action == KeyEvent.ACTION_DOWN) {
                    switchActivePanel()
                }
                return@setOnKeyListener true
            }

            if (inlineEditInput.hasFocus()) {
                if (event.action == KeyEvent.ACTION_DOWN) {
                    if (keyCode == KeyEvent.KEYCODE_TAB && !isCtrl && !isAlt) {
                        val tabStr = EditorSettings.getTabString()
                        val start = inlineEditInput.selectionStart.coerceAtLeast(0)
                        val end = inlineEditInput.selectionEnd.coerceAtLeast(0)
                        inlineEditInput.text?.replace(min(start, end), max(start, end), tabStr)
                        return@setOnKeyListener true
                    }
                    if ((keyCode == KeyEvent.KEYCODE_ENTER || keyCode == KeyEvent.KEYCODE_NUMPAD_ENTER) && !isCtrl && !isAlt && !isShift) {
                        applyInlineEditAndExit()
                        return@setOnKeyListener true
                    }
                    if ((keyCode == KeyEvent.KEYCODE_DPAD_UP || keyCode == KeyEvent.KEYCODE_DPAD_DOWN) && !isCtrl && !isAlt) {
                        val delta = if (keyCode == KeyEvent.KEYCODE_DPAD_UP) -1 else 1
                        if (isShift) jumpToBlock(delta) else moveLineBy(delta)
                        return@setOnKeyListener true
                    }
                    if (isCtrl && keyCode == KeyEvent.KEYCODE_Z) {
                        if (isShift) redoMerge() else undoMerge()
                        return@setOnKeyListener true
                    }
                    if (isCtrl && keyCode == KeyEvent.KEYCODE_Y) {
                        redoMerge()
                        return@setOnKeyListener true
                    }
                }
                return@setOnKeyListener false
            }

            if (event.action != KeyEvent.ACTION_DOWN) return@setOnKeyListener false

            if (isAlt || isCtrl) {
                when (keyCode) {
                    KeyEvent.KEYCODE_DPAD_DOWN -> { jumpToBlock(1); return@setOnKeyListener true }
                    KeyEvent.KEYCODE_DPAD_UP -> { jumpToBlock(-1); return@setOnKeyListener true }
                    KeyEvent.KEYCODE_DPAD_LEFT -> { mergeActiveBlock(copyRightToLeft = true); return@setOnKeyListener true }
                    KeyEvent.KEYCODE_DPAD_RIGHT -> { mergeActiveBlock(copyRightToLeft = false); return@setOnKeyListener true }
                }
            }

            if (!isAlt && !isCtrl) {
                when (keyCode) {
                    KeyEvent.KEYCODE_DPAD_DOWN -> {
                        if (isShift) jumpToBlock(1) else moveLineBy(1)
                        return@setOnKeyListener true
                    }
                    KeyEvent.KEYCODE_DPAD_UP -> {
                        if (isShift) jumpToBlock(-1) else moveLineBy(-1)
                        return@setOnKeyListener true
                    }
                    KeyEvent.KEYCODE_ENTER, KeyEvent.KEYCODE_NUMPAD_ENTER -> {
                        enterLineEditFocus()
                        return@setOnKeyListener true
                    }
                }
            }

            if (isCtrl) {
                when (keyCode) {
                    KeyEvent.KEYCODE_Z -> {
                        if (isShift) redoMerge() else undoMerge()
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
            if (activeConfigChangeHandler === configChangeHandler) {
                activeConfigChangeHandler = null
            }
            if (activeThemeChangeHandler === themeChangeHandler) {
                activeThemeChangeHandler = null
            }
            imm?.hideSoftInputFromWindow(inlineEditInput.windowToken, 0)
            if (session.leftDirty || session.rightDirty) {
                onMerged(session.leftDirty, session.rightDirty)
            }
            onClosed()
        }

        activeConfigChangeHandler = configChangeHandler
        activeThemeChangeHandler = themeChangeHandler
        applyDialogTheme(currentTheme)
        syncBottomEditBarFromSession()
        scrollToCurrentLine()
        dialog.show()
        root.requestFocus()
        return dialog
    }
}
