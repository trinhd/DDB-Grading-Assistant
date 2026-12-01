package com.tringuyen.data

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.DashPathEffect
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import android.graphics.Typeface
import android.text.Layout
import android.text.StaticLayout
import android.text.TextPaint
import com.tringuyen.model.ExamGradingResult
import com.tringuyen.model.GradeStatus
import com.tringuyen.model.ItemEvaluation
import java.io.File
import java.io.FileOutputStream
import kotlin.math.abs

/**
 * Vẽ khung thông tin chấm thi trực tiếp lên hình ảnh bài làm của Sinh viên:
 * - Trang đầu bài thi: Thêm khung thông tin SV (MSSV, Họ tên) và Tổng điểm bài thi.
 * - Với mỗi Mục chấm: Vẽ khung thông tin gồm Điểm (điểm chấm/tổng điểm), Nhận xét, Trừ điểm.
 * - Màu phân biệt:
 *   + Màu xanh lá (#10B981): Đúng hoàn toàn (GradeStatus.CORRECT)
 *   + Màu cam (#F59E0B): Có sai hoặc còn phân vân cần người chấm xác minh (vẽ thêm ký hiệu [? CẦN XÁC MINH] nổi bật để phân biệt)
 *   + Màu đỏ (#EF4444): Sai hoàn toàn (GradeStatus.WRONG)
 * - Thuật toán chống chồng lấn (Non-overlapping) & Ưu tiên chọn vị trí trống (Low ink variance), không che lấp nội dung bài thi.
 * - Hỗ trợ "Vẽ lại thông tin chấm" với layoutSeed để dịch chuyển/sắp xếp lại sang vùng trống khác nếu người dùng bấm nút Vẽ lại.
 */
object ExamImageAnnotator {

    fun annotateStudentExamPages(
        originalPaths: List<String>,
        gradingResult: ExamGradingResult,
        storageManager: WorkspaceStorageManager,
        layoutSeed: Int = 0
    ): List<String> {
        storageManager.clearStudentGradedImagesOnly(gradingResult.mssv)
        val outDir = storageManager.getStudentGradedDir(gradingResult.mssv)
        val savedPaths = mutableListOf<String>()

        originalPaths.forEachIndexed { pageIndex, origPath ->
            val srcFile = File(origPath)
            if (!srcFile.exists()) return@forEachIndexed
            val decoded = BitmapFactory.decodeFile(origPath) ?: return@forEachIndexed

            // Tạo bản sao Mutable ARGB_8888 để vẽ khung thông tin sắc nét
            val bitmap = decoded.copy(Bitmap.Config.ARGB_8888, true)
            val canvas = Canvas(bitmap)
            val w = bitmap.width.toFloat()
            val h = bitmap.height.toFloat()
            val scale = (minOf(w, h) / 1080f).coerceIn(0.65f, 2.2f)

            val occupiedRects = mutableListOf<RectF>()

            // 1. TRANG ĐẦU BÀI THI: Khung thông tin SV (MSSV, Họ tên) và Tổng điểm bài thi
            if (pageIndex == 0) {
                val headerRect = drawFirstPageStudentSummaryBox(
                    canvas = canvas,
                    bitmap = bitmap,
                    result = gradingResult,
                    scale = scale,
                    layoutSeed = layoutSeed
                )
                occupiedRects.add(expandRect(headerRect, 14f * scale))
            }

            // 2. Lấy danh sách các Mục chấm thuộc trang hiện tại
            // Nếu bài thi chỉ có 1 trang, vẽ toàn bộ các mục chấm lên trang 0
            val pageItems = if (originalPaths.size == 1) {
                gradingResult.itemEvaluations
            } else {
                val exact = gradingResult.itemEvaluations.filter { it.pageIndex == pageIndex }
                if (exact.isNotEmpty() || pageIndex > 0) exact else gradingResult.itemEvaluations
            }

            pageItems.forEachIndexed { itemIdx, eval ->
                val boxRect = drawEvaluationAnnotationBox(
                    canvas = canvas,
                    bitmap = bitmap,
                    eval = eval,
                    itemIndex = itemIdx,
                    totalItemsOnPage = pageItems.size,
                    occupiedRects = occupiedRects,
                    scale = scale,
                    layoutSeed = layoutSeed
                )
                occupiedRects.add(expandRect(boxRect, 12f * scale))
            }

            val outFile = File(outDir, "graded_trang_${String.format("%02d", pageIndex + 1)}_${System.currentTimeMillis()}.jpg")
            FileOutputStream(outFile).use { fos ->
                bitmap.compress(Bitmap.CompressFormat.JPEG, 92, fos)
            }
            savedPaths.add(outFile.absolutePath)
        }

        return savedPaths
    }

    /**
     * Vẽ khung thông tin SV (MSSV, Họ tên) và Tổng điểm bài thi ở trang đầu tiên
     */
    private fun drawFirstPageStudentSummaryBox(
        canvas: Canvas,
        bitmap: Bitmap,
        result: ExamGradingResult,
        scale: Float,
        layoutSeed: Int
    ): RectF {
        val w = bitmap.width.toFloat()
        val pad = 18f * scale
        val boxWidth = (w * 0.44f).coerceIn(320f * scale, w - 40f * scale)
        val boxHeight = 128f * scale

        // Ưu tiên góc trên bên phải hoặc góc trên bên trái tùy vùng nào trống hơn
        val topRightCandidate = RectF(w - boxWidth - pad, pad, w - pad, pad + boxHeight)
        val topLeftCandidate = RectF(pad, pad, pad + boxWidth, pad + boxHeight)

        val rightInkScore = estimateInkDensity(bitmap, topRightCandidate)
        val leftInkScore = estimateInkDensity(bitmap, topLeftCandidate)

        val targetRect = if ((layoutSeed % 2 == 1) || leftInkScore < rightInkScore - 0.15f) {
            if (layoutSeed % 2 == 1) topLeftCandidate else topRightCandidate
        } else {
            topRightCandidate
        }

        val hasVerify = result.itemEvaluations.any { it.needsVerification }
        val ratio = if (result.totalMaxScore > 0) result.totalEarnedScore / result.totalMaxScore else 0.0
        val borderColor = when {
            hasVerify -> Color.parseColor("#F59E0B")
            ratio >= 0.8 -> Color.parseColor("#10B981")
            ratio >= 0.5 -> Color.parseColor("#F59E0B")
            else -> Color.parseColor("#EF4444")
        }

        // Nền trắng ngà bán trong suốt để dễ đọc và không làm tối trang giấy
        val bgPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.argb(242, 15, 23, 42) // Navy slate đậm nổi bật
            style = Paint.Style.FILL
        }
        val borderPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = borderColor
            style = Paint.Style.STROKE
            strokeWidth = 4.5f * scale
        }

        val radius = 16f * scale
        canvas.drawRoundRect(targetRect, radius, radius, bgPaint)
        canvas.drawRoundRect(targetRect, radius, radius, borderPaint)

        // Thanh nhãn trên cùng
        val titlePaint = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.parseColor("#38BDF8")
            textSize = 18f * scale
            typeface = Typeface.create(Typeface.SANS_SERIF, Typeface.BOLD)
        }
        canvas.drawText(
            "KẾT QUẢ CHẤM THI - DDB AI",
            targetRect.left + 16f * scale,
            targetRect.top + 28f * scale,
            titlePaint
        )

        val infoPaint = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.WHITE
            textSize = 19f * scale
            typeface = Typeface.create(Typeface.SANS_SERIF, Typeface.BOLD)
        }
        canvas.drawText(
            "SV: ${result.fullName} (${result.mssv})",
            targetRect.left + 16f * scale,
            targetRect.top + 58f * scale,
            infoPaint
        )

        val scorePaint = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
            color = borderColor
            textSize = 26f * scale
            typeface = Typeface.create(Typeface.MONOSPACE, Typeface.BOLD)
        }
        val verifySuffix = if (hasVerify) "  [⚠ CẦN XÁC MINH]" else ""
        canvas.drawText(
            "TỔNG ĐIỂM: ${formatScore(result.totalEarnedScore)} / ${formatScore(result.totalMaxScore)}$verifySuffix",
            targetRect.left + 16f * scale,
            targetRect.top + 96f * scale,
            scorePaint
        )

        val modelPaint = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.parseColor("#94A3B8")
            textSize = 14f * scale
        }
        canvas.drawText(
            "Mô hình: ${result.modelUsed}",
            targetRect.left + 16f * scale,
            targetRect.top + 116f * scale,
            modelPaint
        )

        return targetRect
    }

    /**
     * Vẽ khung thông tin chấm cho 1 Mục chấm (Điểm, Nhận xét, Trừ điểm, Ký hiệu phân biệt):
     * - Không chồng lấn lên nhau
     * - Ưu tiên vùng trống ít nét chữ nhất
     */
    private fun drawEvaluationAnnotationBox(
        canvas: Canvas,
        bitmap: Bitmap,
        eval: ItemEvaluation,
        itemIndex: Int,
        totalItemsOnPage: Int,
        occupiedRects: List<RectF>,
        scale: Float,
        layoutSeed: Int
    ): RectF {
        val w = bitmap.width.toFloat()
        val h = bitmap.height.toFloat()

        val boxWidth = (w * 0.44f).coerceIn(300f * scale, w * 0.52f)
        val innerPad = 14f * scale
        val textContentWidth = (boxWidth - innerPad * 2).toInt().coerceAtLeast(180)

        // Xác định màu sắc theo đúng quy định:
        // - Xanh lá: đúng hoàn toàn
        // - Cam: có sai hoặc còn phân vân cần người chấm xác minh (vẽ thêm ký hiệu để phân biệt)
        // - Đỏ: sai hoàn toàn
        val (primaryHex, bgHex, statusBadge) = when (eval.status) {
            GradeStatus.CORRECT -> Triple("#10B981", "#F0FDF4", "✓ ĐÚNG HOÀN TOÀN")
            GradeStatus.PARTIAL_OR_VERIFY -> {
                if (eval.needsVerification) {
                    Triple("#F59E0B", "#FFFBEB", "❓⚠ PHÂN VÂN - CẦN XÁC MINH")
                } else {
                    Triple("#F59E0B", "#FFFBEB", "◐ ĐÚNG MỘT PHẦN / CÓ TRỪ ĐIỂM")
                }
            }
            GradeStatus.WRONG -> Triple("#EF4444", "#FEF2F2", "✗ SAI HOÀN TOÀN")
        }

        val primaryColor = Color.parseColor(primaryHex)
        val bgColor = Color.parseColor(bgHex)

        val headerTextPaint = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.WHITE
            textSize = 17f * scale
            typeface = Typeface.create(Typeface.SANS_SERIF, Typeface.BOLD)
        }

        val bodyTextPaint = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.parseColor("#0F172A")
            textSize = 15.5f * scale
            typeface = Typeface.create(Typeface.SANS_SERIF, Typeface.NORMAL)
        }

        val headerLine = "[${eval.itemId}] ${eval.questionTitle.take(36)}  •  ĐIỂM: ${formatScore(eval.earnedScore)}/${formatScore(eval.maxScore)}"
        val bodyContent = buildString {
            append("• Nhận xét: ${eval.comment}")
            append("\n• Trừ điểm: ${eval.deductionReason}")
            if (eval.needsVerification && eval.verificationNote.isNotBlank()) {
                append("\n• [?] Cần xác minh: ${eval.verificationNote}")
            }
        }

        val headerLayout = createStaticLayout(headerLine, headerTextPaint, textContentWidth)
        val bodyLayout = createStaticLayout(bodyContent, bodyTextPaint, textContentWidth)

        val bannerHeight = headerLayout.height + 28f * scale
        val totalBoxHeight = bannerHeight + bodyLayout.height + 24f * scale

        // Tìm vị trí tốt nhất không chồng lấn với các khung đã vẽ và có mật độ mực viết tay thấp nhất
        val bestRect = findBestNonOverlappingBlankPosition(
            bitmap = bitmap,
            boxWidth = boxWidth,
            boxHeight = totalBoxHeight,
            preferredXNorm = eval.boxXNorm,
            preferredYNorm = eval.boxYNorm,
            itemIndex = itemIndex,
            totalItems = totalItemsOnPage,
            occupiedRects = occupiedRects,
            scale = scale,
            layoutSeed = layoutSeed
        )

        // Vẽ bóng mờ nhẹ giúp khung tách biệt khỏi nền giấy
        val shadowPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.argb(40, 0, 0, 0)
            style = Paint.Style.FILL
        }
        val radius = 14f * scale
        canvas.drawRoundRect(
            RectF(bestRect.left + 4f * scale, bestRect.top + 4f * scale, bestRect.right + 4f * scale, bestRect.bottom + 4f * scale),
            radius,
            radius,
            shadowPaint
        )

        // Nền hộp thông tin chấm (độ đục 93% giúp chữ nhận xét cực rõ)
        val boxBgPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = bgColor
            alpha = 240
            style = Paint.Style.FILL
        }
        canvas.drawRoundRect(bestRect, radius, radius, boxBgPaint)

        // Thanh tiêu đề màu (Xanh lá / Cam / Đỏ)
        val headerRect = RectF(bestRect.left, bestRect.top, bestRect.right, bestRect.top + bannerHeight)
        val headerBgPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = primaryColor
            style = Paint.Style.FILL
        }
        canvas.drawRoundRect(headerRect, radius, radius, headerBgPaint)
        // Vuốt phẳng phần đáy thanh tiêu đề
        canvas.drawRect(
            bestRect.left,
            bestRect.top + bannerHeight - radius,
            bestRect.right,
            bestRect.top + bannerHeight,
            headerBgPaint
        )

        // Khung viền ngoài: Nếu là mục CẦN NGƯỜI CHẤM XÁC MINH (needsVerification) thì vẽ viền nét đứt kép + biểu tượng cảnh báo tam giác/dấu hỏi
        val borderPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = primaryColor
            style = Paint.Style.STROKE
            strokeWidth = if (eval.needsVerification) 4.5f * scale else 3f * scale
            if (eval.needsVerification) {
                pathEffect = DashPathEffect(floatArrayOf(14f * scale, 7f * scale), 0f)
            }
        }
        canvas.drawRoundRect(bestRect, radius, radius, borderPaint)

        // Vẽ ký hiệu đặc biệt phân biệt màu cam "Cần người chấm xác minh" vs "Có sai/trừ điểm"
        val badgePaint = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.WHITE
            textSize = 12.5f * scale
            typeface = Typeface.create(Typeface.MONOSPACE, Typeface.BOLD)
        }
        canvas.drawText(
            statusBadge,
            bestRect.left + innerPad,
            bestRect.top + 16f * scale,
            badgePaint
        )

        if (eval.needsVerification) {
            drawVerificationDiamondSymbol(
                canvas = canvas,
                cx = bestRect.right - 22f * scale,
                cy = bestRect.top + 22f * scale,
                size = 15f * scale
            )
        }

        // Vẽ tiêu đề mục chấm + Điểm
        canvas.save()
        canvas.translate(bestRect.left + innerPad, bestRect.top + 21f * scale)
        headerLayout.draw(canvas)
        canvas.restore()

        // Vẽ Nhận xét + Trừ điểm
        canvas.save()
        canvas.translate(bestRect.left + innerPad, bestRect.top + bannerHeight + 10f * scale)
        bodyLayout.draw(canvas)
        canvas.restore()

        return bestRect
    }

    /**
     * Vẽ ký hiệu hình thoi chấm hỏi [?] nổi bật cho các mục màu cam cần người chấm xác minh
     */
    private fun drawVerificationDiamondSymbol(canvas: Canvas, cx: Float, cy: Float, size: Float) {
        val path = Path().apply {
            moveTo(cx, cy - size)
            lineTo(cx + size, cy)
            lineTo(cx, cy + size)
            lineTo(cx - size, cy)
            close()
        }
        val fillPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.parseColor("#7C2D12")
            style = Paint.Style.FILL
        }
        val strokePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.WHITE
            style = Paint.Style.STROKE
            strokeWidth = 2f
        }
        canvas.drawPath(path, fillPaint)
        canvas.drawPath(path, strokePaint)

        val qPaint = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.WHITE
            textSize = size * 1.15f
            textAlign = Paint.Align.CENTER
            typeface = Typeface.create(Typeface.SANS_SERIF, Typeface.BOLD)
        }
        canvas.drawText("?", cx, cy + size * 0.4f, qPaint)
    }

    /**
     * Thuật toán tìm vị trí đặt khung thông tin:
     * 1. Tuyệt đối KHÔNG chồng lấn với các khung đã đặt trong `occupiedRects`
     * 2. Quét lưới các vị trí ứng viên trên trang giấy, chọn vị trí có mật độ chữ viết tay thấp nhất (vùng trống)
     *    và gần với tọa độ dọc của câu trả lời đó nhất.
     */
    private fun findBestNonOverlappingBlankPosition(
        bitmap: Bitmap,
        boxWidth: Float,
        boxHeight: Float,
        preferredXNorm: Float,
        preferredYNorm: Float,
        itemIndex: Int,
        totalItems: Int,
        occupiedRects: List<RectF>,
        scale: Float,
        layoutSeed: Int
    ): RectF {
        val w = bitmap.width.toFloat()
        val h = bitmap.height.toFloat()
        val margin = 16f * scale

        val maxLeft = (w - boxWidth - margin).coerceAtLeast(margin)
        val maxTop = (h - boxHeight - margin).coerceAtLeast(margin)

        val targetY = ((preferredYNorm.coerceIn(0.12f, 0.85f)) * h).coerceIn(margin, maxTop)

        // Các cột ngang ưu tiên: Lề phải (thường trống nhiều trên giấy thi tự luận), lề trái, và vị trí AI gợi ý
        val xCandidates = mutableListOf(
            maxLeft,                                  // Cột sát lề phải
            margin,                                   // Cột sát lề trái
            (preferredXNorm * w).coerceIn(margin, maxLeft),
            (w - boxWidth) / 2f                       // Giữa trang
        )
        if (layoutSeed > 0) {
            // Khi người dùng bấm "Vẽ lại thông tin chấm", xoay vòng ưu tiên cột ngang và dịch nhẹ tọa độ
            val shift = layoutSeed % xCandidates.size
            val rotated = xCandidates.drop(shift) + xCandidates.take(shift)
            xCandidates.clear()
            xCandidates.addAll(rotated)
        }

        // Tạo danh sách các tọa độ Y ứng viên trải đều từ trên xuống dưới
        val ySteps = 18
        val yCandidates = (0..ySteps).map { step ->
            val ratio = step.toFloat() / ySteps.toFloat()
            (margin + ratio * (maxTop - margin)).coerceIn(margin, maxTop)
        }.sortedBy { abs(it - targetY) }

        var bestCandidate: RectF? = null
        var bestScore = Float.MAX_VALUE

        for (y in yCandidates) {
            for (x in xCandidates) {
                val candidate = RectF(x, y, x + boxWidth, y + boxHeight)
                val overlaps = occupiedRects.any { RectF.intersects(it, candidate) }
                if (!overlaps) {
                    val inkDensity = estimateInkDensity(bitmap, candidate)
                    val distancePenalty = (abs(y - targetY) / h) * 0.35f
                    val seedJitter = if (layoutSeed > 0) (((x.toInt() + y.toInt() + layoutSeed * 37) % 10) * 0.01f) else 0f
                    val totalCost = inkDensity * 1.6f + distancePenalty + seedJitter
                    if (totalCost < bestScore) {
                        bestScore = totalCost
                        bestCandidate = candidate
                    }
                }
            }
        }

        if (bestCandidate != null) {
            return bestCandidate
        }

        // Nếu trang có quá nhiều mục chấm khiến mọi ô chuẩn đều chạm nhau, xếp chồng dọc theo thứ tự không đè lên nhau
        val slotHeight = (h - margin * 2) / totalItems.coerceAtLeast(1)
        val fallbackTop = (margin + itemIndex * slotHeight).coerceIn(margin, maxTop)
        val fallbackLeft = if (itemIndex % 2 == 0) maxLeft else margin
        return RectF(fallbackLeft, fallbackTop, fallbackLeft + boxWidth, fallbackTop + boxHeight)
    }

    /**
     * Đo mật độ nét chữ (độ tương phản/mực tối so với nền giấy sáng) trong vùng hình chữ nhật
     * Giá trị càng nhỏ nghĩa là vùng đó càng trống (không có chữ viết của sinh viên).
     */
    private fun estimateInkDensity(bitmap: Bitmap, rect: RectF): Float {
        val left = rect.left.toInt().coerceIn(0, bitmap.width - 1)
        val top = rect.top.toInt().coerceIn(0, bitmap.height - 1)
        val right = rect.right.toInt().coerceIn(left + 1, bitmap.width)
        val bottom = rect.bottom.toInt().coerceIn(top + 1, bitmap.height)

        var inkPixels = 0
        var totalSamples = 0
        val stepX = ((right - left) / 16).coerceAtLeast(4)
        val stepY = ((bottom - top) / 12).coerceAtLeast(4)

        var y = top
        while (y < bottom) {
            var x = left
            while (x < right) {
                val pixel = bitmap.getPixel(x, y)
                val r = Color.red(pixel)
                val g = Color.green(pixel)
                val b = Color.blue(pixel)
                val luminance = (0.299f * r + 0.587f * g + 0.114f * b)
                // Nếu pixel tối hoặc có màu mực xanh/đen đậm so với nền giấy (> 205)
                if (luminance < 195f || (b - r > 35)) {
                    inkPixels++
                }
                totalSamples++
                x += stepX
            }
            y += stepY
        }

        return if (totalSamples > 0) inkPixels.toFloat() / totalSamples.toFloat() else 0f
    }

    private fun expandRect(rect: RectF, padding: Float): RectF {
        return RectF(
            rect.left - padding,
            rect.top - padding,
            rect.right + padding,
            rect.bottom + padding
        )
    }

    private fun createStaticLayout(text: String, paint: TextPaint, width: Int): StaticLayout {
        return StaticLayout.Builder.obtain(text, 0, text.length, paint, width.coerceAtLeast(100))
            .setAlignment(Layout.Alignment.ALIGN_NORMAL)
            .setLineSpacing(2f, 1.05f)
            .setIncludePad(false)
            .build()
    }

    private fun formatScore(score: Double): String {
        return if (score % 1.0 == 0.0) {
            String.format("%.1f", score)
        } else {
            String.format("%.2f", score).trimEnd('0').trimEnd('.')
        }
    }
}
