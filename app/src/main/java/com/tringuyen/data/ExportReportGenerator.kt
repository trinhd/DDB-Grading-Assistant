package com.tringuyen.data

import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.Typeface
import android.graphics.pdf.PdfDocument
import com.tringuyen.model.AnswerKeyAnalysis
import com.tringuyen.model.GradeStatus
import com.tringuyen.model.RubricItem
import com.tringuyen.model.StudentRecord
import java.io.File
import java.io.FileOutputStream
import java.text.NumberFormat
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * Bước 5: Xuất kết quả chấm thi:
 * 1. Tập tin CSV đặt tại thư mục KetQuaChamThi, tên file: KetQuaChamThi_<timestamp>.csv
 *    - Các cột: MSSV; Họ và tên; Điểm tổng; và mỗi câu hỏi/mục chấm chia làm 03 cột:
 *      (Điểm câu; Nhận xét; Trừ điểm)
 *    - Dùng dấu chấm phẩy (;) để phân tách các cột, chuỗi chữ được bao bọc bởi dấu nháy kép (").
 * 2. Tập tin PDF đặt tại thư mục KetQuaChamThi, tên file: BaoCaoChamThi_<timestamp>.pdf
 *    - Chứa thông tin thống kê báo cáo và tất cả biểu đồ thống kê về phổ điểm thi chung của lớp,
 *      thống kê phổ điểm của từng câu hỏi, từng mục chấm, và bảng tổng hợp kết quả.
 */
object ExportReportGenerator {

    data class ExportBundleResult(
        val csvFile: File,
        val pdfFile: File,
        val timestampStr: String
    )

    fun exportCsvAndPdf(
        students: List<StudentRecord>,
        answerKey: AnswerKeyAnalysis,
        storageManager: WorkspaceStorageManager,
        totalProcessInputTokens: Long = 0L,
        totalProcessOutputTokens: Long = 0L
    ): ExportBundleResult {
        val ts = SimpleDateFormat("yyyyMMdd_HHmmss", Locale.getDefault()).format(Date())
        val outDir = storageManager.ketQuaChamThiDir

        val csvFile = File(outDir, "KetQuaChamThi_$ts.csv")
        val pdfFile = File(outDir, "BaoCaoChamThi_$ts.pdf")

        writeResultsCsv(csvFile, students, answerKey)
        writeStatisticsPdf(
            pdfFile = pdfFile,
            students = students,
            answerKey = answerKey,
            timestampStr = ts,
            totalProcessInputTokens = totalProcessInputTokens,
            totalProcessOutputTokens = totalProcessOutputTokens
        )

        return ExportBundleResult(
            csvFile = csvFile,
            pdfFile = pdfFile,
            timestampStr = ts
        )
    }

    /**
     * Tạo file KetQuaChamThi_<timestamp>.csv dùng dấu chấm phẩy (;) và chuỗi bọc trong dấu nháy kép (")
     */
    fun writeResultsCsv(
        csvFile: File,
        students: List<StudentRecord>,
        answerKey: AnswerKeyAnalysis
    ) {
        val sb = StringBuilder()
        // Thêm UTF-8 BOM để Excel trên Windows/macOS đọc tiếng Việt có dấu chuẩn 100%
        sb.append("\uFEFF")

        // Dòng tiêu đề
        val headers = mutableListOf(
            quoteCsv("MSSV"),
            quoteCsv("Họ và tên"),
            quoteCsv("Điểm tổng")
        )
        answerKey.items.forEach { item ->
            val label = "${item.id} - ${item.questionTitle}"
            headers.add(quoteCsv("Điểm ($label)"))
            headers.add(quoteCsv("Nhận xét ($label)"))
            headers.add(quoteCsv("Trừ điểm ($label)"))
        }
        sb.appendLine(headers.joinToString(";"))

        // Dữ liệu từng sinh viên
        students.forEach { student ->
            val result = student.gradingResult
            val row = mutableListOf<String>()
            row.add(quoteCsv(student.mssv))
            row.add(quoteCsv(student.fullName))

            if (result != null) {
                row.add(quoteCsv(formatDecimal(result.totalEarnedScore)))
                answerKey.items.forEach { rubricItem ->
                    val eval = result.itemEvaluations.find { it.itemId == rubricItem.id }
                    if (eval != null) {
                        row.add(quoteCsv("${formatDecimal(eval.earnedScore)}/${formatDecimal(eval.maxScore)}"))
                        val commentWithVerify = if (eval.needsVerification) {
                            if (eval.verificationNote.isNotBlank() && eval.verificationNote != eval.comment) {
                                "${eval.comment} [CẦN XÁC MINH: ${eval.verificationNote}]"
                            } else {
                                "[CẦN XÁC MINH] ${eval.comment}"
                            }
                        } else {
                            eval.comment
                        }
                        row.add(quoteCsv(commentWithVerify))
                        row.add(quoteCsv(eval.deductionReason))
                    } else {
                        row.add(quoteCsv("0/${formatDecimal(rubricItem.maxScore)}"))
                        row.add(quoteCsv("Chưa có dữ liệu mục này"))
                        row.add(quoteCsv("-${formatDecimal(rubricItem.maxScore)}đ"))
                    }
                }
            } else {
                row.add(quoteCsv("Chưa chấm"))
                answerKey.items.forEach { _ ->
                    row.add(quoteCsv(""))
                    row.add(quoteCsv("Chưa chấm bài"))
                    row.add(quoteCsv(""))
                }
            }
            sb.appendLine(row.joinToString(";"))
        }

        csvFile.writeText(sb.toString(), Charsets.UTF_8)
    }

    /**
     * Tạo file BaoCaoChamThi_<timestamp>.pdf chứa đầy đủ thống kê báo cáo & biểu đồ phổ điểm chung + từng câu/mục chấm
     */
    fun writeStatisticsPdf(
        pdfFile: File,
        students: List<StudentRecord>,
        answerKey: AnswerKeyAnalysis,
        timestampStr: String,
        totalProcessInputTokens: Long = 0L,
        totalProcessOutputTokens: Long = 0L
    ) {
        val doc = PdfDocument()
        val pageWidth = 595 // Chuẩn A4 (595 x 842 pt)
        val pageHeight = 842

        val gradedStudents = students.filter { it.gradingResult != null }
        val scores = gradedStudents.mapNotNull { it.gradingResult?.totalEarnedScore }
        val avgScore = if (scores.isNotEmpty()) scores.average() else 0.0
        val maxScore = scores.maxOrNull() ?: 0.0
        val minScore = scores.minOrNull() ?: 0.0
        val passCount = scores.count { it >= (answerKey.totalScore * 0.5) }
        val verifyCount = gradedStudents.count { st ->
            st.gradingResult?.itemEvaluations?.any { it.needsVerification } == true
        }
        val effectiveInputTokens = maxOf(
            totalProcessInputTokens,
            gradedStudents.sumOf { it.gradingResult?.inputTokens?.toLong() ?: 0L } + answerKey.inputTokens.toLong()
        )
        val effectiveOutputTokens = maxOf(
            totalProcessOutputTokens,
            gradedStudents.sumOf { it.gradingResult?.outputTokens?.toLong() ?: 0L } + answerKey.outputTokens.toLong()
        )

        // =================== TRANG 1: TỔNG QUAN & BIỂU ĐỒ PHỔ ĐIỂM THI + BIỂU ĐỒ TỪNG MỤC CHẤM ===================
        val pageInfo1 = PdfDocument.PageInfo.Builder(pageWidth, pageHeight, 1).create()
        val page1 = doc.startPage(pageInfo1)
        val c1 = page1.canvas

        drawPdfHeader(
            canvas = c1,
            pageWidth = pageWidth,
            answerKey = answerKey,
            timestampStr = timestampStr,
            totalInputTokens = effectiveInputTokens,
            totalOutputTokens = effectiveOutputTokens
        )

        // Khung KPI tổng quan
        val kpiTop = 94f
        drawSummaryKpiCards(
            canvas = c1,
            top = kpiTop,
            totalStudents = students.size,
            gradedCount = gradedStudents.size,
            avgScore = avgScore,
            maxScore = maxScore,
            minScore = minScore,
            passCount = passCount,
            verifyCount = verifyCount
        )

        // Biểu đồ 1: Phổ điểm thi toàn lớp (Histogram 5 mức điểm)
        val chart1Top = 176f
        drawOverallScoreDistributionChart(
            canvas = c1,
            left = 36f,
            top = chart1Top,
            right = pageWidth - 36f,
            bottom = chart1Top + 168f,
            scores = scores,
            totalMax = answerKey.totalScore
        )

        // Biểu đồ 2: Thống kê điểm trung bình & tỷ lệ Đúng / Có sai & Cần xác minh / Sai của từng Câu hỏi / Mục chấm
        val chart2Top = 356f
        drawPerItemPerformanceChart(
            canvas = c1,
            left = 36f,
            top = chart2Top,
            right = pageWidth - 36f,
            bottom = pageHeight - 36f,
            gradedStudents = gradedStudents,
            rubricItems = answerKey.items
        )

        drawPdfFooter(c1, pageWidth, pageHeight, 1)
        doc.finishPage(page1)

        // =================== TRANG 2: PHỔ ĐIỂM CHI TIẾT TỪNG MỤC CHẤM & BẢNG KẾT QUẢ SINH VIÊN ===================
        val pageInfo2 = PdfDocument.PageInfo.Builder(pageWidth, pageHeight, 2).create()
        val page2 = doc.startPage(pageInfo2)
        val c2 = page2.canvas

        drawPdfHeader(
            canvas = c2,
            pageWidth = pageWidth,
            answerKey = answerKey,
            timestampStr = timestampStr,
            totalInputTokens = effectiveInputTokens,
            totalOutputTokens = effectiveOutputTokens
        )

        // Bảng phân phối phổ điểm chi tiết của từng Mục chấm
        var currentY = 102f
        currentY = drawPerItemScoreBreakdownTable(
            canvas = c2,
            startY = currentY,
            pageWidth = pageWidth,
            gradedStudents = gradedStudents,
            rubricItems = answerKey.items
        )

        // Bảng tổng hợp điểm từng sinh viên
        drawStudentSummaryTable(
            canvas = c2,
            startY = currentY + 18f,
            pageWidth = pageWidth,
            maxBottom = pageHeight - 48f,
            students = students,
            rubricItems = answerKey.items
        )

        drawPdfFooter(c2, pageWidth, pageHeight, 2)
        doc.finishPage(page2)

        FileOutputStream(pdfFile).use { fos ->
            doc.writeTo(fos)
        }
        doc.close()
    }

    private fun drawPdfHeader(
        canvas: Canvas,
        pageWidth: Int,
        answerKey: AnswerKeyAnalysis,
        timestampStr: String,
        totalInputTokens: Long,
        totalOutputTokens: Long
    ) {
        val headerBg = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.parseColor("#0F172A")
            style = Paint.Style.FILL
        }
        canvas.drawRect(0f, 0f, pageWidth.toFloat(), 86f, headerBg)

        val titlePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.parseColor("#38BDF8")
            textSize = 15.5f
            typeface = Typeface.create(Typeface.SANS_SERIF, Typeface.BOLD)
        }
        canvas.drawText("BÁO CÁO THỐNG KÊ KẾT QUẢ CHẤM THI - DDB GRADING ASSISTANT", 36f, 28f, titlePaint)

        val subPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.WHITE
            textSize = 10.5f
            typeface = Typeface.create(Typeface.SANS_SERIF, Typeface.NORMAL)
        }
        canvas.drawText(
            "Môn học: ${answerKey.courseName}  |  Đáp án: ${answerKey.sourceFileName} (${answerKey.items.size} mục chấm)",
            36f,
            48f,
            subPaint
        )
        val totalTokens = totalInputTokens + totalOutputTokens
        val nf = NumberFormat.getIntegerInstance(Locale.US)
        subPaint.color = Color.parseColor("#94A3B8")
        subPaint.textSize = 9.5f
        canvas.drawText(
            "Mã phiên: $timestampStr  |  Token toàn quá trình — Input: ${nf.format(totalInputTokens)}  •  Output: ${nf.format(totalOutputTokens)}  •  Tổng: ${nf.format(totalTokens)}",
            36f,
            68f,
            subPaint
        )
    }

    private fun drawSummaryKpiCards(
        canvas: Canvas,
        top: Float,
        totalStudents: Int,
        gradedCount: Int,
        avgScore: Double,
        maxScore: Double,
        minScore: Double,
        passCount: Int,
        verifyCount: Int
    ) {
        val metrics = listOf(
            "Sĩ số / Đã chấm" to "$gradedCount / $totalStudents SV",
            "Điểm Trung bình" to formatDecimal(avgScore),
            "Cao nhất / Thấp nhất" to "${formatDecimal(maxScore)} / ${formatDecimal(minScore)}",
            "Tỷ lệ Đạt (>=50%)" to if (gradedCount > 0) "${(passCount * 100) / gradedCount}% ($passCount SV)" else "0%",
            "Cần xác minh" to "$verifyCount bài"
        )

        val cardWidth = 98f
        val gap = 8f
        var left = 36f
        val cardBg = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.parseColor("#F1F5F9")
            style = Paint.Style.FILL
        }
        val cardStroke = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.parseColor("#CBD5E1")
            style = Paint.Style.STROKE
            strokeWidth = 1f
        }
        val labelPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.parseColor("#475569")
            textSize = 9f
        }
        val valPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.parseColor("#0F172A")
            textSize = 12.5f
            typeface = Typeface.create(Typeface.SANS_SERIF, Typeface.BOLD)
        }

        metrics.forEach { (label, value) ->
            val rect = RectF(left, top, left + cardWidth, top + 72f)
            canvas.drawRoundRect(rect, 8f, 8f, cardBg)
            canvas.drawRoundRect(rect, 8f, 8f, cardStroke)
            canvas.drawText(label, left + 8f, top + 24f, labelPaint)
            canvas.drawText(value, left + 8f, top + 50f, valPaint)
            left += cardWidth + gap
        }
    }

    private fun drawOverallScoreDistributionChart(
        canvas: Canvas,
        left: Float,
        top: Float,
        right: Float,
        bottom: Float,
        scores: List<Double>,
        totalMax: Double
    ) {
        val boxRect = RectF(left, top, right, bottom)
        val bgPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.parseColor("#FFFFFF")
            style = Paint.Style.FILL
        }
        val borderPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.parseColor("#CBD5E1")
            style = Paint.Style.STROKE
            strokeWidth = 1.2f
        }
        canvas.drawRoundRect(boxRect, 10f, 10f, bgPaint)
        canvas.drawRoundRect(boxRect, 10f, 10f, borderPaint)

        val titlePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.parseColor("#0F172A")
            textSize = 12.5f
            typeface = Typeface.create(Typeface.SANS_SERIF, Typeface.BOLD)
        }
        canvas.drawText("1. BIỂU ĐỒ PHỔ ĐIỂM THI TOÀN LỚP (THANG ĐIỂM ${formatDecimal(totalMax)})", left + 14f, top + 22f, titlePaint)

        val buckets = listOf(
            "Kém (<4.0)" to scores.count { it < 4.0 },
            "Yếu (4.0-4.9)" to scores.count { it in 4.0..4.99 },
            "TB (5.0-6.4)" to scores.count { it in 5.0..6.49 },
            "Khá (6.5-7.9)" to scores.count { it in 6.5..7.99 },
            "Giỏi (8.0-10)" to scores.count { it >= 8.0 }
        )
        val bucketColors = listOf(
            Color.parseColor("#EF4444"),
            Color.parseColor("#F97316"),
            Color.parseColor("#EAB308"),
            Color.parseColor("#38BDF8"),
            Color.parseColor("#10B981")
        )

        val maxCount = (buckets.maxOfOrNull { it.second } ?: 1).coerceAtLeast(1)
        val chartLeft = left + 34f
        val chartBottom = bottom - 32f
        val chartTop = top + 46f
        val chartHeight = (chartBottom - chartTop).coerceAtLeast(50f)
        val slotWidth = (right - chartLeft - 20f) / buckets.size

        val labelPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.parseColor("#334155")
            textSize = 9.5f
            textAlign = Paint.Align.CENTER
        }
        val countPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.parseColor("#0F172A")
            textSize = 10.5f
            textAlign = Paint.Align.CENTER
            typeface = Typeface.create(Typeface.SANS_SERIF, Typeface.BOLD)
        }

        buckets.forEachIndexed { idx, (label, count) ->
            val cx = chartLeft + idx * slotWidth + slotWidth / 2f
            val barWidth = (slotWidth * 0.52f).coerceAtMost(54f)
            val barHeight = if (scores.isEmpty()) 4f else ((count.toFloat() / maxCount) * chartHeight).coerceAtLeast(4f)
            val barRect = RectF(cx - barWidth / 2f, chartBottom - barHeight, cx + barWidth / 2f, chartBottom)

            val barPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                color = bucketColors[idx]
                style = Paint.Style.FILL
            }
            canvas.drawRoundRect(barRect, 5f, 5f, barPaint)
            canvas.drawText("$count SV", cx, chartBottom - barHeight - 6f, countPaint)
            canvas.drawText(label, cx, chartBottom + 16f, labelPaint)
        }
    }

    private fun drawPerItemPerformanceChart(
        canvas: Canvas,
        left: Float,
        top: Float,
        right: Float,
        bottom: Float,
        gradedStudents: List<StudentRecord>,
        rubricItems: List<RubricItem>
    ) {
        val boxRect = RectF(left, top, right, bottom)
        val bgPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.WHITE
            style = Paint.Style.FILL
        }
        val borderPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.parseColor("#CBD5E1")
            style = Paint.Style.STROKE
            strokeWidth = 1.2f
        }
        canvas.drawRoundRect(boxRect, 10f, 10f, bgPaint)
        canvas.drawRoundRect(boxRect, 10f, 10f, borderPaint)

        val titlePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.parseColor("#0F172A")
            textSize = 12.5f
            typeface = Typeface.create(Typeface.SANS_SERIF, Typeface.BOLD)
        }
        canvas.drawText("2. THỐNG KÊ ĐIỂM TRUNG BÌNH & PHỔ TRẠNG THÁI TỪNG CÂU HỎI / MỤC CHẤM", left + 14f, top + 22f, titlePaint)

        val subPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.parseColor("#475569")
            textSize = 9.5f
        }
        canvas.drawText("Màu Xanh lá: Đúng hoàn toàn  |  Màu Cam: Đúng một phần / Cần xác minh  |  Màu Đỏ: Sai hoàn toàn", left + 14f, top + 38f, subPaint)

        if (rubricItems.isEmpty()) return

        val startY = top + 54f
        val availableHeight = (bottom - startY - 12f).coerceAtLeast(120f)
        val rowHeight = (availableHeight / rubricItems.size.coerceAtLeast(1)).coerceIn(33f, 52f)

        val itemTitlePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.parseColor("#0F172A")
            textSize = 9.8f
            typeface = Typeface.create(Typeface.SANS_SERIF, Typeface.BOLD)
        }
        val statTextPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.parseColor("#334155")
            textSize = 9.2f
        }
        val dividerPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.parseColor("#E2E8F0")
            strokeWidth = 0.8f
        }

        rubricItems.forEachIndexed { idx, item ->
            val y = startY + idx * rowHeight
            if (y + 26f > bottom - 4f) return@forEachIndexed

            val evals = gradedStudents.mapNotNull { st ->
                st.gradingResult?.itemEvaluations?.find { it.itemId == item.id }
            }
            val avgEarned = if (evals.isNotEmpty()) evals.map { it.earnedScore }.average() else 0.0
            val avgRatio = if (item.maxScore > 0) (avgEarned / item.maxScore).toFloat().coerceIn(0f, 1f) else 0f

            val greenCount = evals.count { it.status == GradeStatus.CORRECT }
            val orangeCount = evals.count { it.status == GradeStatus.PARTIAL_OR_VERIFY }
            val redCount = evals.count { it.status == GradeStatus.WRONG }

            val line1Y = y + 11.5f
            val lineGap = (rowHeight * 0.43f).coerceIn(14.5f, 17.5f)
            val line2Y = line1Y + lineGap

            // Dòng 1: Tên câu hỏi / mục chấm
            canvas.drawText(
                "[${item.id}] ${item.questionTitle.take(70)}",
                left + 14f,
                line1Y,
                itemTitlePaint
            )

            // Dòng 2 (Bên trái): Thống kê điểm trung bình & số lượng sinh viên từng mức
            canvas.drawText(
                "TB: ${formatDecimal(avgEarned)}/${formatDecimal(item.maxScore)}đ (${(avgRatio * 100).toInt()}%)  |  Đúng: $greenCount • Một phần/Xác minh: $orangeCount • Sai: $redCount",
                left + 14f,
                line2Y,
                statTextPaint
            )

            // Dòng 2 (Bên phải): Thanh tiến trình phổ điểm 3 màu nằm ngang hàng với dòng thống kê, không chiếm thêm dòng dọc thứ 3
            val barLeft = right - 172f
            val barRight = right - 16f
            val barWidth = barRight - barLeft
            val barTop = line2Y - 7.5f
            val barBottom = line2Y + 1.5f

            val trackPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                color = Color.parseColor("#E2E8F0")
                style = Paint.Style.FILL
            }
            canvas.drawRoundRect(RectF(barLeft, barTop, barRight, barBottom), 4f, 4f, trackPaint)

            if (evals.isNotEmpty()) {
                val total = evals.size.toFloat()
                val wGreen = (greenCount / total) * barWidth
                val wOrange = (orangeCount / total) * barWidth
                val wRed = (redCount / total) * barWidth

                var curX = barLeft
                if (wGreen > 0f) {
                    val p = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.parseColor("#10B981") }
                    canvas.drawRect(curX, barTop, curX + wGreen, barBottom, p)
                    curX += wGreen
                }
                if (wOrange > 0f) {
                    val p = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.parseColor("#F59E0B") }
                    canvas.drawRect(curX, barTop, curX + wOrange, barBottom, p)
                    curX += wOrange
                }
                if (wRed > 0f) {
                    val p = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.parseColor("#EF4444") }
                    canvas.drawRect(curX, barTop, curX + wRed, barBottom, p)
                }
            }

            // Đường kẻ phân cách nhẹ giữa các câu hỏi giúp tách biệt rõ ràng
            if (idx < rubricItems.size - 1) {
                val divY = y + rowHeight - 2.5f
                canvas.drawLine(left + 14f, divY, right - 16f, divY, dividerPaint)
            }
        }
    }

    private fun drawPerItemScoreBreakdownTable(
        canvas: Canvas,
        startY: Float,
        pageWidth: Int,
        gradedStudents: List<StudentRecord>,
        rubricItems: List<RubricItem>
    ): Float {
        val titlePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.parseColor("#0F172A")
            textSize = 12.5f
            typeface = Typeface.create(Typeface.SANS_SERIF, Typeface.BOLD)
        }
        canvas.drawText("3. BẢNG PHÂN TÍCH PHỔ ĐIỂM CHI TIẾT TỪNG MỤC CHẤM", 36f, startY, titlePaint)

        var y = startY + 12f
        val rowH = 22f
        val left = 36f
        val right = pageWidth - 36f

        val headerBg = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.parseColor("#1E293B") }
        canvas.drawRect(left, y, right, y + rowH, headerBg)

        val thPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.WHITE
            textSize = 9.5f
            typeface = Typeface.create(Typeface.SANS_SERIF, Typeface.BOLD)
        }
        canvas.drawText("Mã mục", left + 8f, y + 15f, thPaint)
        canvas.drawText("Tên câu hỏi / Mục chấm", left + 62f, y + 15f, thPaint)
        canvas.drawText("Điểm tối đa", left + 275f, y + 15f, thPaint)
        canvas.drawText("Điểm TB", left + 345f, y + 15f, thPaint)
        canvas.drawText("Cao/Thấp", left + 405f, y + 15f, thPaint)
        canvas.drawText("Đúng/Cam/Sai", left + 462f, y + 15f, thPaint)
        y += rowH

        val tdPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.parseColor("#0F172A")
            textSize = 9.5f
        }
        val linePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.parseColor("#CBD5E1")
            strokeWidth = 0.8f
        }

        rubricItems.forEachIndexed { idx, item ->
            val bg = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                color = if (idx % 2 == 0) Color.parseColor("#F8FAFC") else Color.WHITE
            }
            canvas.drawRect(left, y, right, y + rowH, bg)
            canvas.drawLine(left, y + rowH, right, y + rowH, linePaint)

            val evals = gradedStudents.mapNotNull { st ->
                st.gradingResult?.itemEvaluations?.find { it.itemId == item.id }
            }
            val avg = if (evals.isNotEmpty()) evals.map { it.earnedScore }.average() else 0.0
            val max = evals.maxOfOrNull { it.earnedScore } ?: 0.0
            val min = evals.minOfOrNull { it.earnedScore } ?: 0.0
            val g = evals.count { it.status == GradeStatus.CORRECT }
            val o = evals.count { it.status == GradeStatus.PARTIAL_OR_VERIFY }
            val r = evals.count { it.status == GradeStatus.WRONG }

            canvas.drawText(item.id, left + 8f, y + 15f, tdPaint)
            canvas.drawText(item.questionTitle.take(36), left + 62f, y + 15f, tdPaint)
            canvas.drawText("${formatDecimal(item.maxScore)}đ", left + 280f, y + 15f, tdPaint)
            canvas.drawText("${formatDecimal(avg)}đ", left + 348f, y + 15f, tdPaint)
            canvas.drawText("${formatDecimal(max)}/${formatDecimal(min)}", left + 405f, y + 15f, tdPaint)
            canvas.drawText("$g / $o / $r", left + 470f, y + 15f, tdPaint)

            y += rowH
        }
        return y
    }

    private fun drawStudentSummaryTable(
        canvas: Canvas,
        startY: Float,
        pageWidth: Int,
        maxBottom: Float,
        students: List<StudentRecord>,
        rubricItems: List<RubricItem>
    ) {
        val titlePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.parseColor("#0F172A")
            textSize = 12.5f
            typeface = Typeface.create(Typeface.SANS_SERIF, Typeface.BOLD)
        }
        canvas.drawText("4. DANH SÁCH KẾT QUẢ CHẤM THI SINH VIÊN", 36f, startY, titlePaint)

        var y = startY + 12f
        val rowH = 21f
        val left = 36f
        val right = pageWidth - 36f

        val headerBg = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.parseColor("#0F172A") }
        canvas.drawRect(left, y, right, y + rowH, headerBg)

        val thPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.WHITE
            textSize = 9.5f
            typeface = Typeface.create(Typeface.SANS_SERIF, Typeface.BOLD)
        }
        canvas.drawText("MSSV", left + 8f, y + 14f, thPaint)
        canvas.drawText("Họ và tên", left + 78f, y + 14f, thPaint)
        canvas.drawText("Tổng điểm", left + 220f, y + 14f, thPaint)
        canvas.drawText("Điểm từng mục chấm (${rubricItems.joinToString("/") { it.id }})", left + 290f, y + 14f, thPaint)
        y += rowH

        val tdPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.parseColor("#1E293B")
            textSize = 9.5f
        }
        val linePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.parseColor("#E2E8F0")
            strokeWidth = 0.8f
        }

        students.forEachIndexed { idx, st ->
            if (y + rowH > maxBottom) return@forEachIndexed
            val bg = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                color = if (idx % 2 == 0) Color.parseColor("#F8FAFC") else Color.WHITE
            }
            canvas.drawRect(left, y, right, y + rowH, bg)
            canvas.drawLine(left, y + rowH, right, y + rowH, linePaint)

            canvas.drawText(st.mssv, left + 8f, y + 14f, tdPaint)
            canvas.drawText(st.fullName.take(24), left + 78f, y + 14f, tdPaint)

            val res = st.gradingResult
            if (res != null) {
                canvas.drawText("${formatDecimal(res.totalEarnedScore)} / ${formatDecimal(res.totalMaxScore)}", left + 220f, y + 14f, tdPaint)
                val breakdown = rubricItems.joinToString("  |  ") { item ->
                    val ev = res.itemEvaluations.find { it.itemId == item.id }
                    val flag = if (ev?.needsVerification == true) "?" else ""
                    "${item.id}: ${formatDecimal(ev?.earnedScore ?: 0.0)}$flag"
                }
                canvas.drawText(breakdown.take(45), left + 290f, y + 14f, tdPaint)
            } else {
                canvas.drawText("Chưa chấm", left + 220f, y + 14f, tdPaint)
                canvas.drawText("Số trang ảnh gốc: ${st.originalImagePaths.size} trang", left + 290f, y + 14f, tdPaint)
            }
            y += rowH
        }
    }

    private fun drawPdfFooter(canvas: Canvas, pageWidth: Int, pageHeight: Int, pageNum: Int) {
        val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.parseColor("#64748B")
            textSize = 9f
        }
        canvas.drawText(
            "DDB Grading Assistant - Báo cáo tự động môn Cơ sở dữ liệu phân tán  •  Trang $pageNum / 2",
            36f,
            pageHeight - 18f,
            paint
        )
    }

    private fun quoteCsv(value: String): String {
        val escaped = value
            .replace("\r\n", " ")
            .replace("\n", " ")
            .replace("\"", "\"\"")
            .trim()
        return "\"$escaped\""
    }

    private fun formatDecimal(d: Double): String {
        return if (d % 1.0 == 0.0) {
            String.format(Locale.US, "%.1f", d)
        } else {
            String.format(Locale.US, "%.2f", d).trimEnd('0').trimEnd('.')
        }
    }
}
