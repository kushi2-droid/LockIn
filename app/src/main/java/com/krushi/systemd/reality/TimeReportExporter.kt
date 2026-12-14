package com.krushi.systemd.reality

import android.content.ContentValues
import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.DashPathEffect
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.Typeface
import android.graphics.pdf.PdfDocument
import android.net.Uri
import android.os.Environment
import android.provider.MediaStore
import android.text.TextPaint
import android.text.TextUtils
import androidx.compose.ui.graphics.toArgb
import androidx.core.content.res.ResourcesCompat
import com.krushi.systemd.BuildConfig
import com.krushi.systemd.R
import com.krushi.systemd.ui.components.PROGRESS_SEGMENTS
import com.krushi.systemd.ui.components.calculateFilledSegments
import com.krushi.systemd.ui.theme.LockInColors
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.OutputStream
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale

data class ExportedReportResult(
    val uri: Uri,
    val displayName: String,
    val folderPath: String,
    val formatLabel: String
)

/**
 * Offline Matte Hardware receipt-style Time Report renderer exporting PNG (MediaStore.Images)
 * and PDF (MediaStore.Downloads) from a shared vector Canvas layout.
 */
object TimeReportExporter {

    private const val LOGICAL_WIDTH = 1080
    private const val MIN_LOGICAL_HEIGHT = 1480
    private const val CARD_OUTER_X = 108f
    private const val CARD_OUTER_Y = 112f
    private const val CARD_RADIUS = 26f
    private const val CARD_INNER_PAD = 52f
    private const val PDF_PAGE_WIDTH = 595

    private val STAMP_FMT = DateTimeFormatter.ofPattern("HHmmss", Locale.US)

    suspend fun exportPng(
        context: Context,
        report: RealityReportData,
        nowEpochMs: Long = System.currentTimeMillis()
    ): Result<ExportedReportResult> = withContext(Dispatchers.IO) {
        runCatching {
            val appContext = context.applicationContext
            val logicalHeight = computeLogicalHeight(report)
            val bitmap = Bitmap.createBitmap(LOGICAL_WIDTH, logicalHeight, Bitmap.Config.ARGB_8888)
            try {
                val canvas = Canvas(bitmap)
                drawReportCanvas(appContext, canvas, logicalHeight.toFloat(), report)

                val displayName = buildFileName(report, nowEpochMs, "png")
                val relativePath = "${Environment.DIRECTORY_PICTURES}/LockIn"
                val values = ContentValues().apply {
                    put(MediaStore.Images.Media.DISPLAY_NAME, displayName)
                    put(MediaStore.Images.Media.MIME_TYPE, "image/png")
                    put(MediaStore.Images.Media.RELATIVE_PATH, relativePath)
                    put(MediaStore.Images.Media.IS_PENDING, 1)
                }
                val uri = writeMediaStoreFile(
                    context = appContext,
                    collectionUri = MediaStore.Images.Media.EXTERNAL_CONTENT_URI,
                    values = values
                ) { out ->
                    if (!bitmap.compress(Bitmap.CompressFormat.PNG, 100, out)) {
                        error("Failed to compress PNG report")
                    }
                }
                ExportedReportResult(
                    uri = uri,
                    displayName = displayName,
                    folderPath = "Pictures/LockIn",
                    formatLabel = "PNG"
                )
            } finally {
                bitmap.recycle()
            }
        }
    }

    suspend fun exportPdf(
        context: Context,
        report: RealityReportData,
        nowEpochMs: Long = System.currentTimeMillis()
    ): Result<ExportedReportResult> = withContext(Dispatchers.IO) {
        runCatching {
            val appContext = context.applicationContext
            val logicalHeight = computeLogicalHeight(report)
            val scale = PDF_PAGE_WIDTH.toFloat() / LOGICAL_WIDTH.toFloat()
            val pdfHeight = (logicalHeight * scale).toInt().coerceAtLeast(842)
            val document = PdfDocument()
            try {
                val pageInfo = PdfDocument.PageInfo.Builder(PDF_PAGE_WIDTH, pdfHeight, 1).create()
                val page = document.startPage(pageInfo)
                page.canvas.save()
                page.canvas.scale(scale, scale)
                drawReportCanvas(appContext, page.canvas, logicalHeight.toFloat(), report)
                page.canvas.restore()
                document.finishPage(page)

                val displayName = buildFileName(report, nowEpochMs, "pdf")
                val relativePath = "${Environment.DIRECTORY_DOWNLOADS}/LockIn"
                val values = ContentValues().apply {
                    put(MediaStore.Downloads.DISPLAY_NAME, displayName)
                    put(MediaStore.Downloads.MIME_TYPE, "application/pdf")
                    put(MediaStore.Downloads.RELATIVE_PATH, relativePath)
                    put(MediaStore.Downloads.IS_PENDING, 1)
                }
                val uri = writeMediaStoreFile(
                    context = appContext,
                    collectionUri = MediaStore.Downloads.EXTERNAL_CONTENT_URI,
                    values = values
                ) { out ->
                    document.writeTo(out)
                }
                ExportedReportResult(
                    uri = uri,
                    displayName = displayName,
                    folderPath = "Downloads/LockIn",
                    formatLabel = "PDF"
                )
            } finally {
                document.close()
            }
        }
    }

    private fun buildFileName(report: RealityReportData, epochMs: Long, ext: String): String {
        val stamp = STAMP_FMT.format(Instant.ofEpochMilli(epochMs).atZone(ZoneId.systemDefault()))
        return "lockin_report_${report.endDate}_$stamp.$ext"
    }

    private fun writeMediaStoreFile(
        context: Context,
        collectionUri: Uri,
        values: ContentValues,
        writer: (OutputStream) -> Unit
    ): Uri {
        val resolver = context.contentResolver
        val uri = resolver.insert(collectionUri, values)
            ?: error("MediaStore refused to create export entry")
        try {
            resolver.openOutputStream(uri)?.use { out ->
                writer(out)
                out.flush()
            } ?: error("Failed to open output stream for export")
            val publishValues = ContentValues().apply {
                put(MediaStore.MediaColumns.IS_PENDING, 0)
            }
            resolver.update(uri, publishValues, null, null)
            return uri
        } catch (t: Throwable) {
            runCatching { resolver.delete(uri, null, null) }
            throw t
        }
    }

    private fun computeLogicalHeight(report: RealityReportData): Int {
        val visibleApps = report.appBars.take(8).size.coerceAtLeast(1)
        val extra = if (visibleApps > 2) (visibleApps - 2) * 96 else 0
        return maxOf(MIN_LOGICAL_HEIGHT, 1480 + extra)
    }

    private fun drawReportCanvas(
        context: Context,
        canvas: Canvas,
        logicalHeight: Float,
        report: RealityReportData
    ) {
        val monoBold = runCatching {
            ResourcesCompat.getFont(context, R.font.jetbrains_mono_bold)
        }.getOrNull() ?: Typeface.create(Typeface.MONOSPACE, Typeface.BOLD)
        val monoRegular = runCatching {
            ResourcesCompat.getFont(context, R.font.jetbrains_mono_regular)
        }.getOrNull() ?: Typeface.create(Typeface.MONOSPACE, Typeface.NORMAL)
        val sansRegular = Typeface.create(Typeface.SANS_SERIF, Typeface.NORMAL)
        val sansBold = Typeface.create(Typeface.SANS_SERIF, Typeface.BOLD)

        val matteColor = LockInColors.Matte.toArgb()
        val cardColor = LockInColors.Card.toArgb()
        val inkColor = LockInColors.Ink.toArgb()
        val mutedColor = LockInColors.Muted.toArgb()
        val lineColor = LockInColors.Line.toArgb()
        val emptySegmentColor = LockInColors.MorningSlotEmpty.toArgb()
        val orangeColor = LockInColors.Orange.toArgb()
        val greenColor = LockInColors.Green.toArgb()

        // Outer matte sheet
        canvas.drawRect(0f, 0f, LOGICAL_WIDTH.toFloat(), logicalHeight, Paint().apply { color = matteColor })

        // Four corner registration crosshairs
        drawCornerCrosshairs(canvas, LOGICAL_WIDTH.toFloat(), logicalHeight, mutedColor)

        val cardLeft = CARD_OUTER_X
        val cardRight = LOGICAL_WIDTH - CARD_OUTER_X
        val cardTop = CARD_OUTER_Y
        val cardBottom = logicalHeight - CARD_OUTER_Y
        val cardRect = RectF(cardLeft, cardTop, cardRight, cardBottom)

        // Subtle matte shadow + white receipt card + hairline border
        val cardPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = cardColor
            setShadowLayer(22f, 0f, 8f, 0x1A000000)
        }
        val borderPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = lineColor
            style = Paint.Style.STROKE
            strokeWidth = 2f
        }
        canvas.drawRoundRect(cardRect, CARD_RADIUS, CARD_RADIUS, cardPaint)
        canvas.drawRoundRect(cardRect, CARD_RADIUS, CARD_RADIUS, borderPaint)

        val dashedPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = lineColor
            style = Paint.Style.STROKE
            strokeWidth = 2f
            pathEffect = DashPathEffect(floatArrayOf(9f, 8f), 0f)
        }

        val innerLeft = cardLeft + CARD_INNER_PAD
        val innerRight = cardRight - CARD_INNER_PAD
        val innerWidth = innerRight - innerLeft

        val eyebrowPaint = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
            color = mutedColor
            typeface = monoBold
            textSize = 21f
            letterSpacing = 0.04f
        }
        val heroNumberPaint = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
            color = inkColor
            typeface = monoBold
            textSize = 136f
            letterSpacing = -0.04f
        }
        val heroLabelPaint = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
            color = inkColor
            typeface = monoBold
            textSize = 42f
        }
        val sublinePaint = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
            color = mutedColor
            typeface = monoRegular
            textSize = 22f
        }
        val basisLinePaint = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
            color = inkColor
            typeface = sansBold
            textSize = 22f
        }
        val sectionHeaderPaint = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
            color = mutedColor
            typeface = monoBold
            textSize = 20f
            letterSpacing = 0.06f
        }
        val rowTitlePaint = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
            color = inkColor
            typeface = sansRegular
            textSize = 25f
        }
        val rowValuePaint = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
            color = inkColor
            typeface = monoBold
            textSize = 25f
        }
        val badgeTextPaint = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
            color = cardColor
            typeface = monoBold
            textSize = 18f
            letterSpacing = 0.05f
        }
        val footerPaint = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
            color = mutedColor
            typeface = monoRegular
            textSize = 19f
            letterSpacing = 0.08f
            textAlign = Paint.Align.CENTER
        }

        val orangePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = orangeColor }
        val emptySegPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = emptySegmentColor }
        val greenPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = greenColor }
        val barcodePaint = Paint().apply { color = inkColor }

        var y = cardTop + 62f

        // Header strip: LOCKIN REPORT // WEEKLY LOG       DEC 08 - DEC 14, 2026
        val dateText = report.dateRangeLabel.uppercase(Locale.US)
        val dateWidth = eyebrowPaint.measureText(dateText)
        canvas.drawText("LOCKIN REPORT // WEEKLY LOG", innerLeft, y, eyebrowPaint)
        canvas.drawText(dateText, innerRight - dateWidth, y, eyebrowPaint)
        y += 28f
        canvas.drawLine(innerLeft, y, innerRight, y, dashedPaint)

        // Hero metric: 10.9   WAKING / YEARS
        y += 126f
        val yrsText = WakingYearsMath.formatWakingYearsNumber(report.wakingYears)
        canvas.drawText(yrsText, innerLeft, y, heroNumberPaint)
        val numWidth = heroNumberPaint.measureText(yrsText)
        val labelX = innerLeft + numWidth + 24f
        canvas.drawText("WAKING", labelX, y - 54f, heroLabelPaint)
        canvas.drawText("YEARS", labelX, y - 6f, heroLabelPaint)

        // Share & basis lines
        y += 42f
        val windowAvgNote = if (report.hasFullSevenDays) {
            "7-day daily avg"
        } else {
            val d = report.daysBasedOn
            if (d == 1) "1-day avg, under 7 days" else "${d}-day avg, under 7 days"
        }
        canvas.drawText(
            "${report.wakingSharePercent}% of waking life ($windowAvgNote)",
            innerLeft,
            y,
            sublinePaint
        )
        y += 30f
        canvas.drawText(report.basisLine, innerLeft, y, basisLinePaint)
        y += 34f
        canvas.drawLine(innerLeft, y, innerRight, y, dashedPaint)

        // App breakdown: DAILY AVERAGE · BLOCKED APPS (DAILY)
        y += 44f
        canvas.drawText("DAILY AVERAGE · BLOCKED APPS (DAILY)", innerLeft, y, sectionHeaderPaint)
        y += 42f

        val visibleApps = report.appBars.take(8)
        if (visibleApps.isEmpty()) {
            canvas.drawText(
                "No blocked app foreground time recorded in this window.",
                innerLeft,
                y,
                sublinePaint
            )
            y += 54f
        } else {
            val totalAvgMs = report.dailyAverageBlockedMs.coerceAtLeast(1L)
            for (app in visibleApps) {
                val avgStr = "${WakingYearsMath.formatHoursMinutes(app.dailyAverageMs)} / day"
                val avgWidth = rowValuePaint.measureText(avgStr)
                val maxLabelW = (innerWidth - avgWidth - 20f).coerceAtLeast(140f)
                val ellipsized = TextUtils.ellipsize(
                    app.label,
                    rowTitlePaint,
                    maxLabelW,
                    TextUtils.TruncateAt.END
                ).toString()

                canvas.drawText(ellipsized, innerLeft, y, rowTitlePaint)
                canvas.drawText(avgStr, innerRight - avgWidth, y, rowValuePaint)
                y += 16f

                // 8-segment orange bar matching Design & Matte Hardware receipt
                val filledCount = calculateFilledSegments(app.dailyAverageMs, totalAvgMs)
                val segGap = 6f
                val segWidth = (innerWidth - segGap * (PROGRESS_SEGMENTS - 1)) / PROGRESS_SEGMENTS.toFloat()
                val segHeight = 16f
                for (i in 0 until PROGRESS_SEGMENTS) {
                    val segLeft = innerLeft + i * (segWidth + segGap)
                    val segRect = RectF(segLeft, y, segLeft + segWidth, y + segHeight)
                    canvas.drawRoundRect(
                        segRect,
                        6f,
                        6f,
                        if (i < filledCount) orangePaint else emptySegPaint
                    )
                }
                y += segHeight + 44f
            }
        }

        y -= 10f
        canvas.drawLine(innerLeft, y, innerRight, y, dashedPaint)

        // Weekly summary: WEEKLY SUMMARY · THIS WEEK
        y += 46f
        canvas.drawText("WEEKLY SUMMARY · THIS WEEK", innerLeft, y, sectionHeaderPaint)
        y += 46f

        val tasksText = if (report.tasksTotalThisWeek > 0) {
            "${report.tasksDoneThisWeek} / ${report.tasksTotalThisWeek}"
        } else {
            "${report.tasksDoneThisWeek}"
        }

        // Row 1: Focus time (weekly) with green status dot
        val focusStr = WakingYearsMath.formatHoursMinutes(report.focusTimeThisWeekMs)
        canvas.drawText("Focus time (weekly)", innerLeft, y, rowTitlePaint)
        val dotRadius = 7f
        val focusW = rowValuePaint.measureText(focusStr)
        canvas.drawCircle(innerRight - dotRadius, y - 8f, dotRadius, greenPaint)
        canvas.drawText(focusStr, innerRight - dotRadius * 2f - 14f - focusW, y, rowValuePaint)
        y += 50f

        // Row 2: Tasks done (weekly)
        canvas.drawText("Tasks done (weekly)", innerLeft, y, rowTitlePaint)
        val tasksW = rowValuePaint.measureText(tasksText)
        canvas.drawText(tasksText, innerRight - tasksW, y, rowValuePaint)
        y += 50f

        // Row 3: Proofs accepted (weekly) with green VERIFIED badge
        canvas.drawText("Proofs accepted (weekly)", innerLeft, y, rowTitlePaint)
        val badgeLabel = "VERIFIED"
        val badgePadX = 12f
        val badgeW = badgeTextPaint.measureText(badgeLabel) + badgePadX * 2f
        val badgeH = 30f
        val badgeLeft = innerRight - badgeW
        val badgeRect = RectF(badgeLeft, y - 22f, innerRight, y - 22f + badgeH)
        canvas.drawRoundRect(badgeRect, 7f, 7f, greenPaint)
        canvas.drawText(badgeLabel, badgeLeft + badgePadX, y - 1f, badgeTextPaint)
        val proofsStr = "${report.proofsAcceptedThisWeek}"
        val proofsW = rowValuePaint.measureText(proofsStr)
        canvas.drawText(proofsStr, badgeLeft - 14f - proofsW, y, rowValuePaint)
        y += 50f

        // Row 4: Parent alerts (weekly)
        canvas.drawText("Parent alerts (weekly)", innerLeft, y, rowTitlePaint)
        val alertsStr = "${report.parentAlertsSentThisWeek}"
        val alertsW = rowValuePaint.measureText(alertsStr)
        canvas.drawText(alertsStr, innerRight - alertsW, y, rowValuePaint)

        // Barcode footer anchored near bottom of card
        val centerX = LOGICAL_WIDTH / 2f
        val barcodeTop = maxOf(y + 56f, cardBottom - 166f)
        drawReceiptBarcode(
            canvas = canvas,
            centerX = centerX,
            topY = barcodeTop,
            width = 340f,
            height = 56f,
            seed = report.endDate.toEpochDay() * 31L + report.wakingSharePercent,
            paint = barcodePaint
        )
        canvas.drawText(
            "EXPORTED ON-DEVICE · V${BuildConfig.VERSION_NAME.uppercase(Locale.US)}",
            centerX,
            barcodeTop + 88f,
            footerPaint
        )
    }

    private fun drawCornerCrosshairs(
        canvas: Canvas,
        width: Float,
        height: Float,
        color: Int
    ) {
        val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            this.color = color
            alpha = 145
            style = Paint.Style.STROKE
            strokeWidth = 2f
        }
        val offset = 46f
        val r = 14f
        val arm = 22f
        val points = listOf(
            offset to offset,
            (width - offset) to offset,
            offset to (height - offset),
            (width - offset) to (height - offset)
        )
        for ((cx, cy) in points) {
            canvas.drawCircle(cx, cy, r, paint)
            canvas.drawLine(cx - arm, cy, cx + arm, cy, paint)
            canvas.drawLine(cx, cy - arm, cx, cy + arm, paint)
        }
    }

    private fun drawReceiptBarcode(
        canvas: Canvas,
        centerX: Float,
        topY: Float,
        width: Float,
        height: Float,
        seed: Long,
        paint: Paint
    ) {
        var state = seed xor 0x5DEECE66DL
        val weights = ArrayList<Int>()
        var totalUnits = 0
        // Guard start pattern + payload bars + guard end pattern
        weights.addAll(listOf(2, 1, 2, 1))
        for (i in 0 until 26) {
            state = (state * 1103515245L + 12345L) and 0x7FFFFFFFL
            val bar = ((state shr 16) % 3L).toInt() + 1
            val gap = ((state shr 20) % 2L).toInt() + 1
            weights.add(bar)
            weights.add(gap)
        }
        weights.addAll(listOf(2, 1, 2))
        totalUnits = weights.sum()

        val unitW = width / totalUnits.toFloat()
        var x = centerX - width / 2f
        for ((idx, units) in weights.withIndex()) {
            val w = units * unitW
            if (idx % 2 == 0) {
                canvas.drawRect(x, topY, x + w, topY + height, paint)
            }
            x += w
        }
    }
}
