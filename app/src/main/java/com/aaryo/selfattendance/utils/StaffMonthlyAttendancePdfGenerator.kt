package com.aaryo.selfattendance.utils

import android.content.ContentValues
import android.content.Context
import android.content.Intent
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.Typeface
import android.graphics.pdf.PdfDocument
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.provider.MediaStore
import android.widget.Toast
import androidx.core.content.FileProvider
import com.aaryo.selfattendance.data.model.Employee
import com.aaryo.selfattendance.data.model.StaffAttendance
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.io.FileOutputStream
import java.time.DayOfWeek
import java.time.LocalDate
import java.time.YearMonth
import java.time.format.DateTimeFormatter
import java.time.format.TextStyle
import java.util.Locale

/**
 * Generates executive-grade Monthly Staff Attendance PDFs for Business Mode:
 * 1. All-Staff Monthly Attendance Register (Landscape A4, Day 1..31 matrix, multi-page)
 * 2. Individual Staff Monthly Attendance Sheet (Portrait A4, complete day-by-day log)
 */
object StaffMonthlyAttendancePdfGenerator {

    enum class ExportAction {
        SHARE,
        VIEW
    }

    data class ExportResult(
        val success: Boolean,
        val fileName: String = "",
        val savedToDownloads: Boolean = false,
        val errorMessage: String? = null
    )

    // ── Brand & Status Colors ─────────────────────────────────────────────────
    private val COLOR_NAVY        = Color.rgb(15, 23, 42)
    private val COLOR_ROYAL       = Color.rgb(30, 58, 138)
    private val COLOR_SLATE_DARK  = Color.rgb(30, 41, 59)
    private val COLOR_SLATE_MUTED = Color.rgb(100, 116, 139)
    private val COLOR_BORDER      = Color.rgb(203, 213, 225)
    private val COLOR_ROW_ALT     = Color.rgb(248, 250, 252)
    private val COLOR_HDR_BG      = Color.rgb(226, 232, 240)
    private val COLOR_TOTAL_BG    = Color.rgb(238, 242, 255)
    private val COLOR_SUNDAY_BG   = Color.rgb(255, 241, 242)

    private val COLOR_PRESENT_TXT = Color.rgb(21, 128, 61)
    private val COLOR_PRESENT_BG  = Color.rgb(220, 252, 231)
    private val COLOR_HALF_TXT    = Color.rgb(180, 83, 9)
    private val COLOR_HALF_BG     = Color.rgb(254, 243, 199)
    private val COLOR_ABSENT_TXT  = Color.rgb(185, 28, 28)
    private val COLOR_ABSENT_BG   = Color.rgb(254, 226, 226)
    private val COLOR_OT_TXT      = Color.rgb(29, 78, 216)
    private val COLOR_OT_BG       = Color.rgb(219, 234, 254)
    private val COLOR_LEAVE_TXT   = Color.rgb(109, 40, 217)
    private val COLOR_LEAVE_BG    = Color.rgb(237, 233, 254)
    private val COLOR_WO_TXT      = Color.rgb(13, 148, 136)
    private val COLOR_WO_BG       = Color.rgb(204, 251, 241)
    private val COLOR_HOL_TXT     = Color.rgb(67, 56, 202)
    private val COLOR_HOL_BG      = Color.rgb(224, 231, 255)
    private val COLOR_EMPTY_TXT   = Color.rgb(148, 163, 184)

    /**
     * Generates a multi-page Landscape A4 Monthly Attendance Register PDF for ALL staff.
     */
    suspend fun exportAllStaffMonthlyAttendancePdf(
        context: Context,
        businessName: String,
        monthYear: String,
        employees: List<Employee>,
        monthAttendance: List<StaffAttendance>,
        action: ExportAction = ExportAction.SHARE
    ): ExportResult {
        if (employees.isEmpty()) {
            withContext(Dispatchers.Main) {
                Toast.makeText(context, "Koi staff nahi mila. Pehle staff add karein.", Toast.LENGTH_SHORT).show()
            }
            return ExportResult(success = false, errorMessage = "No staff available")
        }

        val ym = runCatching { YearMonth.parse(monthYear) }.getOrDefault(YearMonth.now())
        val daysInMonth = ym.lengthOfMonth()
        val monthTitle = "${ym.month.getDisplayName(TextStyle.FULL, Locale.getDefault())} ${ym.year}"
        val todayStr = LocalDate.now().format(DateTimeFormatter.ofPattern("dd MMM yyyy"))

        val generated = withContext(Dispatchers.IO) {
            runCatching {
                val pageW = 842
                val pageH = 595
                val marginL = 20f
                val marginR = 822f

                // Map: employeeId -> (dayOfMonth -> StaffAttendance)
                val attByEmpDay = mutableMapOf<Long, MutableMap<Int, StaffAttendance>>()
                monthAttendance.forEach { rec ->
                    val parsed = runCatching { LocalDate.parse(rec.date) }.getOrNull()
                    if (parsed != null && parsed.year == ym.year && parsed.monthValue == ym.monthValue) {
                        attByEmpDay.getOrPut(rec.employeeId) { mutableMapOf() }[parsed.dayOfMonth] = rec
                    }
                }

                val rowsPerPage = 17
                val chunks = employees.chunked(rowsPerPage)
                val totalPages = chunks.size.coerceAtLeast(1)

                val pdf = PdfDocument()

                // Column layout
                val colNumX = marginL
                val colNumW = 22f
                val colNameX = colNumX + colNumW
                val colNameW = 106f
                val daysStartX = colNameX + colNameW
                val daysTotalW = 518.5f
                val dayColW = daysTotalW / daysInMonth
                val sumStartX = daysStartX + daysTotalW
                val colPW = 25f
                val colHW = 24f
                val colAW = 24f
                val colWoW = 24f
                val colLW = 24f
                val colOtW = marginR - (sumStartX + colPW + colHW + colAW + colWoW + colLW)

                // Reusable paints
                val fillPaint = Paint(Paint.ANTI_ALIAS_FLAG)
                val borderPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                    color = COLOR_BORDER
                    style = Paint.Style.STROKE
                    strokeWidth = 0.7f
                }
                val bannerTitlePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                    color = Color.WHITE
                    textSize = 15f
                    typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
                }
                val bannerSubPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                    color = Color.rgb(203, 213, 225)
                    textSize = 9.5f
                }
                val hdrBoldPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                    color = COLOR_NAVY
                    textSize = 8.2f
                    typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
                }
                val dayNumPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                    color = COLOR_NAVY
                    textSize = 7.4f
                    typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
                    textAlign = Paint.Align.CENTER
                }
                val namePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                    color = COLOR_NAVY
                    textSize = 8.2f
                    typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
                }
                val rolePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                    color = COLOR_SLATE_MUTED
                    textSize = 6.5f
                }
                val cellPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                    textSize = 7.5f
                    typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
                    textAlign = Paint.Align.CENTER
                }
                val sumPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                    color = COLOR_SLATE_DARK
                    textSize = 8f
                    typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
                    textAlign = Paint.Align.CENTER
                }
                val footerPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                    color = COLOR_SLATE_MUTED
                    textSize = 8f
                }

                // Grand totals across all employees
                var grandPresent = 0
                var grandHalf = 0
                var grandAbsent = 0
                var grandWeeklyOff = 0
                var grandLeave = 0
                var grandOtHours = 0.0

                chunks.forEachIndexed { pageIdx, empChunk ->
                    val pageNum = pageIdx + 1
                    val page = pdf.startPage(PdfDocument.PageInfo.Builder(pageW, pageH, pageNum).create())
                    val canvas = page.canvas

                    // 1. Top Executive Banner
                    fillPaint.color = COLOR_NAVY
                    canvas.drawRoundRect(RectF(marginL, 16f, marginR, 70f), 8f, 8f, fillPaint)

                    val bizTitle = businessName.ifBlank { "MY BUSINESS" }.uppercase(Locale.getDefault())
                    canvas.drawText("$bizTitle — MONTHLY STAFF ATTENDANCE REGISTER", marginL + 14f, 40f, bannerTitlePaint)
                    canvas.drawText(
                        "Period: $monthTitle   |   Total Staff: ${employees.size}   |   Days: $daysInMonth   |   Generated: $todayStr",
                        marginL + 14f,
                        57f,
                        bannerSubPaint
                    )

                    // 2. Legend Strip
                    val legendY = 86f
                    drawLegendBadge(canvas, marginL, legendY, "P", "Present", COLOR_PRESENT_BG, COLOR_PRESENT_TXT)
                    drawLegendBadge(canvas, marginL + 74f, legendY, "H", "Half Day", COLOR_HALF_BG, COLOR_HALF_TXT)
                    drawLegendBadge(canvas, marginL + 154f, legendY, "A", "Absent", COLOR_ABSENT_BG, COLOR_ABSENT_TXT)
                    drawLegendBadge(canvas, marginL + 226f, legendY, "WO", "Weekly Off", COLOR_WO_BG, COLOR_WO_TXT)
                    drawLegendBadge(canvas, marginL + 318f, legendY, "HO", "Holiday", COLOR_HOL_BG, COLOR_HOL_TXT)
                    drawLegendBadge(canvas, marginL + 398f, legendY, "OT", "Overtime", COLOR_OT_BG, COLOR_OT_TXT)
                    drawLegendBadge(canvas, marginL + 482f, legendY, "L", "Paid Leave", COLOR_LEAVE_BG, COLOR_LEAVE_TXT)
                    drawLegendBadge(canvas, marginL + 572f, legendY, "-", "Unmarked", COLOR_ROW_ALT, COLOR_EMPTY_TXT)
                    drawLegendBadge(canvas, marginL + 662f, legendY, "SUN", "Sunday", COLOR_SUNDAY_BG, COLOR_ABSENT_TXT)

                    // 3. Table Header
                    val tblTop = 98f
                    val hdrH = 24f
                    fillPaint.color = COLOR_HDR_BG
                    canvas.drawRect(marginL, tblTop, marginR, tblTop + hdrH, fillPaint)

                    // Sunday highlight in header
                    for (day in 1..daysInMonth) {
                        val date = ym.atDay(day)
                        val cx = daysStartX + (day - 1) * dayColW
                        if (date.dayOfWeek == DayOfWeek.SUNDAY) {
                            fillPaint.color = COLOR_SUNDAY_BG
                            canvas.drawRect(cx, tblTop, cx + dayColW, tblTop + hdrH, fillPaint)
                        }
                        dayNumPaint.color = if (date.dayOfWeek == DayOfWeek.SUNDAY) COLOR_ABSENT_TXT else COLOR_NAVY
                        canvas.drawText(day.toString(), cx + dayColW / 2f, tblTop + 10.5f, dayNumPaint)
                        val dow = date.dayOfWeek.getDisplayName(TextStyle.NARROW, Locale.ENGLISH)
                        val oldSize = dayNumPaint.textSize
                        dayNumPaint.textSize = 6.2f
                        canvas.drawText(dow, cx + dayColW / 2f, tblTop + 19.5f, dayNumPaint)
                        dayNumPaint.textSize = oldSize
                    }

                    canvas.drawText("#", colNumX + 6f, tblTop + 15f, hdrBoldPaint)
                    canvas.drawText("Staff Name", colNameX + 4f, tblTop + 15f, hdrBoldPaint)

                    sumPaint.color = COLOR_PRESENT_TXT
                    canvas.drawText("P", sumStartX + colPW / 2f, tblTop + 15f, sumPaint)
                    sumPaint.color = COLOR_HALF_TXT
                    canvas.drawText("H", sumStartX + colPW + colHW / 2f, tblTop + 15f, sumPaint)
                    sumPaint.color = COLOR_ABSENT_TXT
                    canvas.drawText("A", sumStartX + colPW + colHW + colAW / 2f, tblTop + 15f, sumPaint)
                    sumPaint.color = COLOR_WO_TXT
                    canvas.drawText("WO", sumStartX + colPW + colHW + colAW + colWoW / 2f, tblTop + 15f, sumPaint)
                    sumPaint.color = COLOR_LEAVE_TXT
                    canvas.drawText("L", sumStartX + colPW + colHW + colAW + colWoW + colLW / 2f, tblTop + 15f, sumPaint)
                    sumPaint.color = COLOR_OT_TXT
                    canvas.drawText("OT", sumStartX + colPW + colHW + colAW + colWoW + colLW + colOtW / 2f, tblTop + 15f, sumPaint)

                    canvas.drawRect(marginL, tblTop, marginR, tblTop + hdrH, borderPaint)

                    // 4. Employee Rows
                    val rowH = 22f
                    var y = tblTop + hdrH

                    empChunk.forEachIndexed { idxInPage, emp ->
                        val globalIdx = pageIdx * rowsPerPage + idxInPage + 1
                        val empDays = attByEmpDay[emp.id].orEmpty()

                        if (idxInPage % 2 == 1) {
                            fillPaint.color = COLOR_ROW_ALT
                            canvas.drawRect(marginL, y, marginR, y + rowH, fillPaint)
                        }

                        var pCount = 0
                        var hCount = 0
                        var aCount = 0
                        var woCount = 0
                        var lCount = 0
                        var otHrs = 0.0

                        // Draw day cells
                        for (day in 1..daysInMonth) {
                            val date = ym.atDay(day)
                            val cx = daysStartX + (day - 1) * dayColW
                            val rec = empDays[day]

                            if (rec != null) {
                                when (rec.status) {
                                    StaffAttendance.STATUS_PRESENT -> pCount++
                                    StaffAttendance.STATUS_HALF_DAY -> hCount++
                                    StaffAttendance.STATUS_ABSENT -> aCount++
                                    StaffAttendance.STATUS_WEEKLY_OFF,
                                    StaffAttendance.STATUS_HOLIDAY -> woCount++
                                    StaffAttendance.STATUS_PAID_LEAVE -> lCount++
                                    StaffAttendance.STATUS_OVERTIME -> {
                                        pCount++
                                        otHrs += rec.overtimeHours
                                    }
                                }
                                if (rec.overtimeHours > 0 && rec.status != StaffAttendance.STATUS_OVERTIME) {
                                    otHrs += rec.overtimeHours
                                }

                                val (code, bg, txt) = statusShortBadge(rec.status)
                                fillPaint.color = bg
                                canvas.drawRect(cx + 0.6f, y + 1f, cx + dayColW - 0.6f, y + rowH - 1f, fillPaint)
                                cellPaint.color = txt
                                canvas.drawText(code, cx + dayColW / 2f, y + 14f, cellPaint)
                            } else {
                                if (date.dayOfWeek == DayOfWeek.SUNDAY) {
                                    fillPaint.color = COLOR_SUNDAY_BG
                                    canvas.drawRect(cx + 0.5f, y + 0.5f, cx + dayColW - 0.5f, y + rowH - 0.5f, fillPaint)
                                }
                                cellPaint.color = COLOR_EMPTY_TXT
                                canvas.drawText("-", cx + dayColW / 2f, y + 14f, cellPaint)
                            }
                            canvas.drawLine(cx, y, cx, y + rowH, borderPaint)
                        }

                        grandPresent += pCount
                        grandHalf += hCount
                        grandAbsent += aCount
                        grandWeeklyOff += woCount
                        grandLeave += lCount
                        grandOtHours += otHrs

                        // Serial & Name
                        canvas.drawText(globalIdx.toString(), colNumX + 5f, y + 14f, hdrBoldPaint)
                        canvas.drawText(fitText(emp.name, namePaint, colNameW - 6f), colNameX + 4f, y + 10.5f, namePaint)
                        if (emp.designation.isNotBlank()) {
                            canvas.drawText(fitText(emp.designation, rolePaint, colNameW - 6f), colNameX + 4f, y + 18.5f, rolePaint)
                        }

                        // Summary columns
                        sumPaint.color = COLOR_PRESENT_TXT
                        canvas.drawText(pCount.toString(), sumStartX + colPW / 2f, y + 14f, sumPaint)
                        sumPaint.color = COLOR_HALF_TXT
                        canvas.drawText(hCount.toString(), sumStartX + colPW + colHW / 2f, y + 14f, sumPaint)
                        sumPaint.color = COLOR_ABSENT_TXT
                        canvas.drawText(aCount.toString(), sumStartX + colPW + colHW + colAW / 2f, y + 14f, sumPaint)
                        sumPaint.color = COLOR_WO_TXT
                        canvas.drawText(woCount.toString(), sumStartX + colPW + colHW + colAW + colWoW / 2f, y + 14f, sumPaint)
                        sumPaint.color = COLOR_LEAVE_TXT
                        canvas.drawText(lCount.toString(), sumStartX + colPW + colHW + colAW + colWoW + colLW / 2f, y + 14f, sumPaint)
                        sumPaint.color = COLOR_OT_TXT
                        val otLabel = if (otHrs > 0.0) formatHours(otHrs) else "0"
                        canvas.drawText(otLabel, sumStartX + colPW + colHW + colAW + colWoW + colLW + colOtW / 2f, y + 14f, sumPaint)

                        // Vertical separators for #, Name, Summary cols
                        canvas.drawLine(colNameX, y, colNameX, y + rowH, borderPaint)
                        canvas.drawLine(sumStartX, y, sumStartX, y + rowH, borderPaint)
                        canvas.drawLine(sumStartX + colPW, y, sumStartX + colPW, y + rowH, borderPaint)
                        canvas.drawLine(sumStartX + colPW + colHW, y, sumStartX + colPW + colHW, y + rowH, borderPaint)
                        canvas.drawLine(sumStartX + colPW + colHW + colAW, y, sumStartX + colPW + colHW + colAW, y + rowH, borderPaint)
                        canvas.drawLine(sumStartX + colPW + colHW + colAW + colWoW, y, sumStartX + colPW + colHW + colAW + colWoW, y + rowH, borderPaint)
                        canvas.drawLine(sumStartX + colPW + colHW + colAW + colWoW + colLW, y, sumStartX + colPW + colHW + colAW + colWoW + colLW, y + rowH, borderPaint)

                        canvas.drawRect(marginL, y, marginR, y + rowH, borderPaint)
                        y += rowH
                    }

                    // 5. On final page, draw Grand Totals row + Signatures
                    if (pageIdx == chunks.lastIndex) {
                        val totH = 24f
                        fillPaint.color = COLOR_TOTAL_BG
                        canvas.drawRect(marginL, y, marginR, y + totH, fillPaint)
                        canvas.drawRect(marginL, y, marginR, y + totH, borderPaint)

                        hdrBoldPaint.color = COLOR_ROYAL
                        canvas.drawText("TOTAL (${employees.size} Staff)", colNameX + 4f, y + 15f, hdrBoldPaint)
                        hdrBoldPaint.color = COLOR_NAVY

                        sumPaint.color = COLOR_PRESENT_TXT
                        canvas.drawText(grandPresent.toString(), sumStartX + colPW / 2f, y + 15f, sumPaint)
                        sumPaint.color = COLOR_HALF_TXT
                        canvas.drawText(grandHalf.toString(), sumStartX + colPW + colHW / 2f, y + 15f, sumPaint)
                        sumPaint.color = COLOR_ABSENT_TXT
                        canvas.drawText(grandAbsent.toString(), sumStartX + colPW + colHW + colAW / 2f, y + 15f, sumPaint)
                        sumPaint.color = COLOR_WO_TXT
                        canvas.drawText(grandWeeklyOff.toString(), sumStartX + colPW + colHW + colAW + colWoW / 2f, y + 15f, sumPaint)
                        sumPaint.color = COLOR_LEAVE_TXT
                        canvas.drawText(grandLeave.toString(), sumStartX + colPW + colHW + colAW + colWoW + colLW / 2f, y + 15f, sumPaint)
                        sumPaint.color = COLOR_OT_TXT
                        canvas.drawText(formatHours(grandOtHours), sumStartX + colPW + colHW + colAW + colWoW + colLW + colOtW / 2f, y + 15f, sumPaint)

                        // Signature lines
                        val sigY = 556f
                        canvas.drawLine(marginL + 20f, sigY, marginL + 190f, sigY, borderPaint)
                        canvas.drawLine(marginR - 190f, sigY, marginR - 20f, sigY, borderPaint)
                        canvas.drawText("Prepared By (Manager / HR)", marginL + 35f, sigY + 13f, footerPaint)
                        canvas.drawText("Authorized Signatory (Employer)", marginR - 178f, sigY + 13f, footerPaint)
                    }

                    // Page Footer
                    canvas.drawText(
                        "Generated via Self Attendance Pro  •  Page $pageNum of $totalPages",
                        marginL,
                        584f,
                        footerPaint
                    )

                    pdf.finishPage(page)
                }

                val safeMonth = monthYear.replace(Regex("[^a-zA-Z0-9_-]"), "_")
                val fileName = "Staff_Attendance_Register_${safeMonth}.pdf"
                savePdfAndResolve(context, pdf, fileName)
            }
        }

        return handleExportOutcome(
            context = context,
            outcome = generated,
            subject = "Monthly Staff Attendance Register - $monthTitle ($businessName)",
            shareText = "Monthly Staff Attendance Register for $monthTitle ($businessName) — ${employees.size} staff.",
            chooserTitle = "Share Monthly Attendance PDF",
            action = action
        )
    }

    /**
     * Generates a sleek Portrait A4 Individual Staff Monthly Attendance Sheet PDF
     * with summary KPIs and a complete Day 1..31 day-by-day attendance log.
     */
    suspend fun exportSingleStaffMonthlyAttendancePdf(
        context: Context,
        businessName: String,
        monthYear: String,
        employee: Employee,
        attendanceList: List<StaffAttendance>,
        action: ExportAction = ExportAction.SHARE
    ): ExportResult {
        val ym = runCatching { YearMonth.parse(monthYear) }.getOrDefault(YearMonth.now())
        val daysInMonth = ym.lengthOfMonth()
        val monthTitle = "${ym.month.getDisplayName(TextStyle.FULL, Locale.getDefault())} ${ym.year}"
        val todayStr = LocalDate.now().format(DateTimeFormatter.ofPattern("dd MMM yyyy"))

        val generated = withContext(Dispatchers.IO) {
            runCatching {
                val pageW = 595
                val pageH = 842
                val marginL = 24f
                val marginR = 571f

                val attByDay = mutableMapOf<Int, StaffAttendance>()
                var pCount = 0
                var hCount = 0
                var aCount = 0
                var woCount = 0
                var lCount = 0
                var otHrs = 0.0

                attendanceList.forEach { rec ->
                    val parsed = runCatching { LocalDate.parse(rec.date) }.getOrNull()
                    if (parsed != null && parsed.year == ym.year && parsed.monthValue == ym.monthValue) {
                        attByDay[parsed.dayOfMonth] = rec
                        when (rec.status) {
                            StaffAttendance.STATUS_PRESENT -> pCount++
                            StaffAttendance.STATUS_HALF_DAY -> hCount++
                            StaffAttendance.STATUS_ABSENT -> aCount++
                            StaffAttendance.STATUS_WEEKLY_OFF,
                            StaffAttendance.STATUS_HOLIDAY -> woCount++
                            StaffAttendance.STATUS_PAID_LEAVE -> lCount++
                            StaffAttendance.STATUS_OVERTIME -> {
                                pCount++
                                otHrs += rec.overtimeHours
                            }
                        }
                        if (rec.overtimeHours > 0 && rec.status != StaffAttendance.STATUS_OVERTIME) {
                            otHrs += rec.overtimeHours
                        }
                    }
                }

                val effectivePresent = pCount + (hCount * 0.5) + lCount
                val markedWorkingDays = pCount + hCount + aCount + lCount
                val attendancePct = if (markedWorkingDays > 0) ((effectivePresent / markedWorkingDays) * 100.0).toInt() else 0

                val pdf = PdfDocument()
                val page = pdf.startPage(PdfDocument.PageInfo.Builder(pageW, pageH, 1).create())
                val canvas = page.canvas

                val fillPaint = Paint(Paint.ANTI_ALIAS_FLAG)
                val borderPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                    color = COLOR_BORDER
                    style = Paint.Style.STROKE
                    strokeWidth = 0.8f
                }
                val titlePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                    color = Color.WHITE
                    textSize = 15.5f
                    typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
                }
                val subWhitePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                    color = Color.rgb(203, 213, 225)
                    textSize = 9.5f
                }
                val labelPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                    color = COLOR_SLATE_MUTED
                    textSize = 8.5f
                }
                val boldPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                    color = COLOR_NAVY
                    textSize = 9.5f
                    typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
                }
                val bodyPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                    color = COLOR_SLATE_DARK
                    textSize = 8.5f
                }

                // 1. Header Banner
                fillPaint.color = COLOR_NAVY
                canvas.drawRoundRect(RectF(marginL, 18f, marginR, 88f), 10f, 10f, fillPaint)
                canvas.drawText(businessName.ifBlank { "MY BUSINESS" }.uppercase(Locale.getDefault()), marginL + 16f, 44f, titlePaint)
                canvas.drawText("MONTHLY STAFF ATTENDANCE REPORT — $monthTitle", marginL + 16f, 62f, subWhitePaint)
                canvas.drawText("Generated on: $todayStr", marginL + 16f, 77f, subWhitePaint)

                // 2. Employee Info Card
                val empTop = 98f
                val empBottom = 160f
                fillPaint.color = COLOR_ROW_ALT
                canvas.drawRoundRect(RectF(marginL, empTop, marginR, empBottom), 8f, 8f, fillPaint)
                canvas.drawRoundRect(RectF(marginL, empTop, marginR, empBottom), 8f, 8f, borderPaint)

                canvas.drawText("Employee Name:", marginL + 12f, empTop + 18f, labelPaint)
                canvas.drawText(fitText(employee.name, boldPaint, 165f), marginL + 92f, empTop + 18f, boldPaint)
                canvas.drawText("Designation:", marginL + 280f, empTop + 18f, labelPaint)
                canvas.drawText(fitText(employee.designation.ifBlank { "Staff" }, boldPaint, 180f), marginL + 345f, empTop + 18f, boldPaint)

                canvas.drawText("Phone:", marginL + 12f, empTop + 36f, labelPaint)
                canvas.drawText(employee.phone.ifBlank { "N/A" }, marginL + 92f, empTop + 36f, bodyPaint)
                canvas.drawText("Assigned Shift:", marginL + 280f, empTop + 36f, labelPaint)
                canvas.drawText("${employee.shiftName} (${employee.shiftStartTime}-${employee.shiftEndTime})", marginL + 345f, empTop + 36f, bodyPaint)

                canvas.drawText("Salary Type:", marginL + 12f, empTop + 52f, labelPaint)
                canvas.drawText(employee.salaryType.replace("_", " "), marginL + 92f, empTop + 52f, bodyPaint)
                canvas.drawText("Joining Date:", marginL + 280f, empTop + 52f, labelPaint)
                canvas.drawText(employee.joiningDate.ifBlank { "N/A" }, marginL + 345f, empTop + 52f, bodyPaint)

                // 3. 6-Tile KPI Strip
                val kpiTop = 170f
                val kpiH = 50f
                val kpiGap = 6f
                val kpiW = ((marginR - marginL) - (kpiGap * 5)) / 6f
                val kpis = listOf(
                    Triple("Present", "$pCount", Pair(COLOR_PRESENT_BG, COLOR_PRESENT_TXT)),
                    Triple("Half Day", "$hCount", Pair(COLOR_HALF_BG, COLOR_HALF_TXT)),
                    Triple("Absent", "$aCount", Pair(COLOR_ABSENT_BG, COLOR_ABSENT_TXT)),
                    Triple("Off / Leave", "${woCount + lCount}", Pair(COLOR_WO_BG, COLOR_WO_TXT)),
                    Triple("Overtime", "${formatHours(otHrs)}h", Pair(COLOR_OT_BG, COLOR_OT_TXT)),
                    Triple("Rate", "$attendancePct%", Pair(COLOR_TOTAL_BG, COLOR_ROYAL))
                )
                val kpiValPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                    textSize = 14f
                    typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
                    textAlign = Paint.Align.CENTER
                }
                val kpiLblPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                    textSize = 7.8f
                    typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
                    textAlign = Paint.Align.CENTER
                }

                kpis.forEachIndexed { idx, (label, value, colors) ->
                    val x = marginL + idx * (kpiW + kpiGap)
                    fillPaint.color = colors.first
                    canvas.drawRoundRect(RectF(x, kpiTop, x + kpiW, kpiTop + kpiH), 7f, 7f, fillPaint)
                    kpiValPaint.color = colors.second
                    kpiLblPaint.color = colors.second
                    canvas.drawText(value, x + kpiW / 2f, kpiTop + 26f, kpiValPaint)
                    canvas.drawText(label, x + kpiW / 2f, kpiTop + 41f, kpiLblPaint)
                }

                // 4. Day-by-Day Attendance Table (2 Side-by-Side Columns: 1..16 & 17..daysInMonth)
                val secY = 238f
                canvas.drawText("DAY-BY-DAY ATTENDANCE LOG ($monthTitle)", marginL, secY, boldPaint)

                val tblTop = secY + 8f
                val colGap = 11f
                val panelW = ((marginR - marginL) - colGap) / 2f
                val leftX = marginL
                val rightX = marginL + panelW + colGap

                drawDayPanel(canvas, leftX, tblTop, panelW, 1..16, ym, attByDay, fillPaint, borderPaint)
                drawDayPanel(canvas, rightX, tblTop, panelW, 17..daysInMonth, ym, attByDay, fillPaint, borderPaint)

                // 5. Signatures & Footer
                val sigY = 776f
                canvas.drawLine(marginL + 16f, sigY, marginL + 190f, sigY, borderPaint)
                canvas.drawLine(marginR - 190f, sigY, marginR - 16f, sigY, borderPaint)
                canvas.drawText("Employer / Manager Signature", marginL + 32f, sigY + 14f, labelPaint)
                canvas.drawText("Employee Signature", marginR - 150f, sigY + 14f, labelPaint)

                canvas.drawText("Generated via Self Attendance Pro  •  $monthTitle", marginL, 822f, labelPaint)

                pdf.finishPage(page)

                val safeName = employee.name.replace(Regex("[^a-zA-Z0-9_-]"), "_").ifBlank { "Staff" }
                val safeMonth = monthYear.replace(Regex("[^a-zA-Z0-9_-]"), "_")
                val fileName = "Attendance_${safeName}_${safeMonth}.pdf"
                savePdfAndResolve(context, pdf, fileName)
            }
        }

        return handleExportOutcome(
            context = context,
            outcome = generated,
            subject = "Monthly Attendance Report - ${employee.name} ($monthTitle)",
            shareText = "Monthly Attendance Report for ${employee.name} ($monthTitle) — $businessName.",
            chooserTitle = "Share Staff Attendance PDF",
            action = action
        )
    }

    // ── Drawing Helpers ───────────────────────────────────────────────────────

    private fun drawDayPanel(
        canvas: Canvas,
        startX: Float,
        startY: Float,
        panelW: Float,
        dayRange: IntRange,
        ym: YearMonth,
        attByDay: Map<Int, StaffAttendance>,
        fillPaint: Paint,
        borderPaint: Paint
    ) {
        val hdrH = 22f
        val rowH = 28.5f
        val endX = startX + panelW

        val hdrPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = COLOR_NAVY
            textSize = 8.2f
            typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
        }
        val rowTxtPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = COLOR_SLATE_DARK
            textSize = 8.3f
        }
        val badgeTxtPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            textSize = 7.8f
            typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
            textAlign = Paint.Align.CENTER
        }

        // Panel Header
        fillPaint.color = COLOR_HDR_BG
        canvas.drawRect(startX, startY, endX, startY + hdrH, fillPaint)
        canvas.drawRect(startX, startY, endX, startY + hdrH, borderPaint)

        val dateColX = startX + 6f
        val dayColX = startX + 54f
        val statusColX = startX + 94f
        val otColX = startX + 186f

        canvas.drawText("Date", dateColX, startY + 14f, hdrPaint)
        canvas.drawText("Day", dayColX, startY + 14f, hdrPaint)
        canvas.drawText("Status", statusColX + 16f, startY + 14f, hdrPaint)
        canvas.drawText("OT / Note", otColX, startY + 14f, hdrPaint)

        val monthShort = ym.month.getDisplayName(TextStyle.SHORT, Locale.ENGLISH)
        var y = startY + hdrH

        dayRange.forEachIndexed { idx, day ->
            val date = ym.atDay(day)
            val isSunday = date.dayOfWeek == DayOfWeek.SUNDAY
            val rec = attByDay[day]

            fillPaint.color = when {
                isSunday -> COLOR_SUNDAY_BG
                idx % 2 == 1 -> COLOR_ROW_ALT
                else -> Color.WHITE
            }
            canvas.drawRect(startX, y, endX, y + rowH, fillPaint)

            rowTxtPaint.color = if (isSunday) COLOR_ABSENT_TXT else COLOR_NAVY
            rowTxtPaint.typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
            canvas.drawText(String.format(Locale.US, "%02d %s", day, monthShort), dateColX, y + 18f, rowTxtPaint)

            rowTxtPaint.typeface = Typeface.DEFAULT
            rowTxtPaint.color = if (isSunday) COLOR_ABSENT_TXT else COLOR_SLATE_MUTED
            val dowShort = date.dayOfWeek.getDisplayName(TextStyle.SHORT, Locale.ENGLISH)
            canvas.drawText(dowShort, dayColX, y + 18f, rowTxtPaint)

            // Status Pill
            val (label, bg, fg) = if (rec != null) statusFullBadge(rec.status) else Triple("Not Marked", COLOR_ROW_ALT, COLOR_EMPTY_TXT)
            val pillRect = RectF(statusColX, y + 6f, statusColX + 82f, y + rowH - 6f)
            fillPaint.color = bg
            canvas.drawRoundRect(pillRect, 4f, 4f, fillPaint)
            badgeTxtPaint.color = fg
            canvas.drawText(label, pillRect.centerX(), y + 17.5f, badgeTxtPaint)

            // OT / Notes
            val infoText = buildString {
                if (rec != null && rec.overtimeHours > 0) {
                    append("+${formatHours(rec.overtimeHours)}h OT")
                }
                if (rec != null && rec.notes.isNotBlank()) {
                    if (isNotEmpty()) append(" • ")
                    append(rec.notes)
                }
            }.ifBlank { if (isSunday && rec == null) "Sunday" else "—" }

            rowTxtPaint.color = if (rec != null && rec.overtimeHours > 0) COLOR_OT_TXT else COLOR_SLATE_MUTED
            canvas.drawText(fitText(infoText, rowTxtPaint, endX - otColX - 5f), otColX, y + 18f, rowTxtPaint)

            canvas.drawRect(startX, y, endX, y + rowH, borderPaint)
            y += rowH
        }
    }

    private fun drawLegendBadge(
        canvas: Canvas,
        x: Float,
        baselineY: Float,
        code: String,
        label: String,
        bgColor: Int,
        txtColor: Int
    ) {
        val fill = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = bgColor }
        val codePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = txtColor
            textSize = 7.5f
            typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
            textAlign = Paint.Align.CENTER
        }
        val lblPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = COLOR_SLATE_DARK
            textSize = 8f
        }
        val pillW = if (code.length > 2) 26f else 18f
        canvas.drawRoundRect(RectF(x, baselineY - 10f, x + pillW, baselineY + 3f), 3f, 3f, fill)
        canvas.drawText(code, x + pillW / 2f, baselineY - 1f, codePaint)
        canvas.drawText("= $label", x + pillW + 4f, baselineY - 1f, lblPaint)
    }

    private fun statusShortBadge(status: String): Triple<String, Int, Int> = when (status) {
        StaffAttendance.STATUS_PRESENT    -> Triple("P", COLOR_PRESENT_BG, COLOR_PRESENT_TXT)
        StaffAttendance.STATUS_HALF_DAY   -> Triple("H", COLOR_HALF_BG, COLOR_HALF_TXT)
        StaffAttendance.STATUS_ABSENT     -> Triple("A", COLOR_ABSENT_BG, COLOR_ABSENT_TXT)
        StaffAttendance.STATUS_OVERTIME   -> Triple("OT", COLOR_OT_BG, COLOR_OT_TXT)
        StaffAttendance.STATUS_PAID_LEAVE -> Triple("L", COLOR_LEAVE_BG, COLOR_LEAVE_TXT)
        StaffAttendance.STATUS_WEEKLY_OFF -> Triple("WO", COLOR_WO_BG, COLOR_WO_TXT)
        StaffAttendance.STATUS_HOLIDAY    -> Triple("HO", COLOR_HOL_BG, COLOR_HOL_TXT)
        else                              -> Triple("-", COLOR_ROW_ALT, COLOR_EMPTY_TXT)
    }

    private fun statusFullBadge(status: String): Triple<String, Int, Int> = when (status) {
        StaffAttendance.STATUS_PRESENT    -> Triple("Present", COLOR_PRESENT_BG, COLOR_PRESENT_TXT)
        StaffAttendance.STATUS_HALF_DAY   -> Triple("Half Day", COLOR_HALF_BG, COLOR_HALF_TXT)
        StaffAttendance.STATUS_ABSENT     -> Triple("Absent", COLOR_ABSENT_BG, COLOR_ABSENT_TXT)
        StaffAttendance.STATUS_OVERTIME   -> Triple("Overtime", COLOR_OT_BG, COLOR_OT_TXT)
        StaffAttendance.STATUS_PAID_LEAVE -> Triple("Paid Leave", COLOR_LEAVE_BG, COLOR_LEAVE_TXT)
        StaffAttendance.STATUS_WEEKLY_OFF -> Triple("Weekly Off", COLOR_WO_BG, COLOR_WO_TXT)
        StaffAttendance.STATUS_HOLIDAY    -> Triple("Holiday", COLOR_HOL_BG, COLOR_HOL_TXT)
        else                              -> Triple("Not Marked", COLOR_ROW_ALT, COLOR_EMPTY_TXT)
    }

    private fun formatHours(hours: Double): String {
        return if (hours == hours.toLong().toDouble()) hours.toLong().toString()
        else String.format(Locale.US, "%.1f", hours)
    }

    private fun fitText(text: String, paint: Paint, maxWidth: Float): String {
        if (paint.measureText(text) <= maxWidth) return text
        val ellipsis = "…"
        var end = text.length
        while (end > 1 && paint.measureText(text.substring(0, end) + ellipsis) > maxWidth) {
            end--
        }
        return text.substring(0, end) + ellipsis
    }

    // ── Storage & Share / Open Helpers ────────────────────────────────────────

    private data class SavedPdf(
        val shareFile: File,
        val fileName: String,
        val savedToDownloads: Boolean
    )

    private fun savePdfAndResolve(context: Context, pdf: PdfDocument, fileName: String): SavedPdf {
        val docsDir = context.getExternalFilesDir(Environment.DIRECTORY_DOCUMENTS)
            ?: File(context.filesDir, "Documents")
        if (!docsDir.exists()) docsDir.mkdirs()

        val file = File(docsDir, fileName)
        var savedToDownloads = false

        try {
            FileOutputStream(file).use { out ->
                pdf.writeTo(out)
                out.flush()
            }

            // Also save a permanent user-visible copy into Downloads on Android 10+ (zero permissions)
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                runCatching {
                    val values = ContentValues().apply {
                        put(MediaStore.MediaColumns.DISPLAY_NAME, fileName)
                        put(MediaStore.MediaColumns.MIME_TYPE, "application/pdf")
                        put(MediaStore.MediaColumns.RELATIVE_PATH, "${Environment.DIRECTORY_DOWNLOADS}/SelfAttendance")
                    }
                    val resolver = context.contentResolver
                    val uri = resolver.insert(MediaStore.Downloads.EXTERNAL_CONTENT_URI, values)
                    if (uri != null) {
                        resolver.openOutputStream(uri)?.use { dlOut ->
                            file.inputStream().use { it.copyTo(dlOut) }
                        }
                        savedToDownloads = true
                    }
                }
            }
        } finally {
            pdf.close()
        }

        return SavedPdf(shareFile = file, fileName = fileName, savedToDownloads = savedToDownloads)
    }

    private suspend fun handleExportOutcome(
        context: Context,
        outcome: Result<SavedPdf>,
        subject: String,
        shareText: String,
        chooserTitle: String,
        action: ExportAction
    ): ExportResult {
        return outcome.fold(
            onSuccess = { saved ->
                val uri: Uri = try {
                    FileProvider.getUriForFile(context, "${context.packageName}.provider", saved.shareFile)
                } catch (_: Exception) {
                    FileProvider.getUriForFile(context, "${context.packageName}.fileprovider", saved.shareFile)
                }

                withContext(Dispatchers.Main) {
                    val toastMsg = if (saved.savedToDownloads) {
                        "PDF saved in Downloads/SelfAttendance: ${saved.fileName}"
                    } else {
                        "PDF ready: ${saved.fileName}"
                    }
                    Toast.makeText(context, toastMsg, Toast.LENGTH_LONG).show()

                    if (action == ExportAction.VIEW) {
                        val viewIntent = Intent(Intent.ACTION_VIEW).apply {
                            setDataAndType(uri, "application/pdf")
                            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                        }
                        try {
                            context.startActivity(Intent.createChooser(viewIntent, "Open Attendance PDF").apply {
                                addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                            })
                        } catch (_: Exception) {
                            launchShare(context, uri, subject, shareText, chooserTitle)
                        }
                    } else {
                        launchShare(context, uri, subject, shareText, chooserTitle)
                    }
                }

                ExportResult(
                    success = true,
                    fileName = saved.fileName,
                    savedToDownloads = saved.savedToDownloads
                )
            },
            onFailure = { err ->
                withContext(Dispatchers.Main) {
                    Toast.makeText(context, "PDF error: ${err.message}", Toast.LENGTH_LONG).show()
                }
                ExportResult(success = false, errorMessage = err.message)
            }
        )
    }

    private fun launchShare(
        context: Context,
        uri: Uri,
        subject: String,
        shareText: String,
        chooserTitle: String
    ) {
        val shareIntent = Intent(Intent.ACTION_SEND).apply {
            type = "application/pdf"
            putExtra(Intent.EXTRA_STREAM, uri)
            putExtra(Intent.EXTRA_SUBJECT, subject)
            putExtra(Intent.EXTRA_TEXT, shareText)
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        try {
            context.startActivity(Intent.createChooser(shareIntent, chooserTitle).apply {
                addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            })
        } catch (_: Exception) {
            Toast.makeText(context, "No PDF viewer or share app available", Toast.LENGTH_SHORT).show()
        }
    }
}
