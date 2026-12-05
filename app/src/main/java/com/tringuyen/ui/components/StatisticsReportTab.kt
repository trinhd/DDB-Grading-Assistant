package com.tringuyen.ui.components

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Analytics
import androidx.compose.material.icons.filled.BarChart
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.DataUsage
import androidx.compose.material.icons.filled.Download
import androidx.compose.material.icons.filled.PictureAsPdf
import androidx.compose.material.icons.filled.Share
import androidx.compose.material.icons.filled.TableView
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.tringuyen.model.AnswerKeyAnalysis
import com.tringuyen.model.GradeStatus
import com.tringuyen.model.RubricItem
import com.tringuyen.model.StudentRecord
import com.tringuyen.ui.theme.GradeGreenCorrect
import com.tringuyen.ui.theme.GradeOrangePartial
import com.tringuyen.ui.theme.GradeRedWrong
import java.io.File
import java.util.Locale

/**
 * Tab Thống kê kết quả chung của lớp:
 * - Bao gồm các biểu đồ thống kê về phổ điểm thi toàn lớp
 * - Thống kê phổ điểm của từng câu hỏi, từng mục chấm (Đúng hoàn toàn / Đúng một phần & Cần xác minh / Sai hoàn toàn)
 * - Nút Xuất kết quả ở Bước 5: Tạo 01 file CSV (KetQuaChamThi_<timestamp>.csv) và 01 file PDF (BaoCaoChamThi_<timestamp>.pdf)
 *   đặt tại thư mục KetQuaChamThi.
 */
@Composable
fun StatisticsReportTab(
    students: List<StudentRecord>,
    answerKey: AnswerKeyAnalysis?,
    totalProcessInputTokens: Long,
    totalProcessOutputTokens: Long,
    totalProcessCachedInputTokens: Long = 0L,
    isExporting: Boolean,
    lastExportedCsvPath: String?,
    lastExportedPdfPath: String?,
    onExportAllResults: () -> Unit,
    onShareFile: (String, String) -> Unit
) {
    val gradedStudents = students.filter { it.gradingResult != null }
    val scores = gradedStudents.mapNotNull { it.gradingResult?.totalEarnedScore }
    val totalMax = answerKey?.totalScore ?: 10.0
    val avgScore = if (scores.isNotEmpty()) scores.average() else 0.0
    val maxScore = scores.maxOrNull() ?: 0.0
    val minScore = scores.minOrNull() ?: 0.0
    val passCount = scores.count { it >= totalMax * 0.5 }
    val verifyCount = gradedStudents.count { st ->
        st.gradingResult?.itemEvaluations?.any { it.needsVerification } == true
    }

    LazyColumn(
        modifier = Modifier
            .fillMaxSize()
            .padding(horizontal = 16.dp)
            .testTag("statistics_report_tab"),
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        item {
            Spacer(modifier = Modifier.height(6.dp))
            // Khung Bước 5: Xuất kết quả ra CSV & PDF vào thư mục KetQuaChamThi
            Card(
                shape = RoundedCornerShape(18.dp),
                colors = CardDefaults.cardColors(
                    containerColor = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.45f)
                ),
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(modifier = Modifier.padding(16.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Icon(
                            Icons.Default.Analytics,
                            contentDescription = "Xuất báo cáo",
                            tint = MaterialTheme.colorScheme.primary,
                            modifier = Modifier.size(24.dp)
                        )
                        Spacer(modifier = Modifier.width(8.dp))
                        Text(
                            text = "Bước 5: Xuất Kết Quả (CSV) & Báo Cáo Thống Kê (PDF)",
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.Bold
                        )
                    }
                    Spacer(modifier = Modifier.height(6.dp))
                    Text(
                        text = "• Tạo 01 file CSV dùng dấu chấm phẩy (;) và chuỗi bọc trong nháy kép (\") tại ./files/KetQuaChamThi/KetQuaChamThi_<timestamp>.csv\n• Tạo 01 file PDF chứa báo cáo thống kê phổ điểm tại ./files/KetQuaChamThi/BaoCaoChamThi_<timestamp>.pdf",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    Spacer(modifier = Modifier.height(12.dp))

                    Button(
                        onClick = onExportAllResults,
                        enabled = !isExporting,
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(48.dp)
                            .testTag("btn_export_csv_pdf_stats"),
                        colors = ButtonDefaults.buttonColors(
                            containerColor = MaterialTheme.colorScheme.primary
                        )
                    ) {
                        Icon(Icons.Default.Download, contentDescription = "Xuất kết quả")
                        Spacer(modifier = Modifier.width(8.dp))
                        Text(
                            text = if (isExporting) "Đang xuất CSV & PDF..." else "Xuất CSV & PDF",
                            fontWeight = FontWeight.Bold
                        )
                    }

                    if (!lastExportedCsvPath.isNullOrBlank() || !lastExportedPdfPath.isNullOrBlank()) {
                        Spacer(modifier = Modifier.height(12.dp))
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            if (!lastExportedCsvPath.isNullOrBlank()) {
                                FilledTonalButton(
                                    onClick = { onShareFile(lastExportedCsvPath, "text/csv") },
                                    modifier = Modifier
                                        .weight(1f)
                                        .testTag("btn_share_exported_csv")
                                ) {
                                    Icon(
                                        Icons.Default.TableView,
                                        contentDescription = "Mở/Chia sẻ CSV",
                                        modifier = Modifier.size(18.dp)
                                    )
                                    Spacer(modifier = Modifier.width(6.dp))
                                    Text(
                                        text = File(lastExportedCsvPath).name.take(20),
                                        maxLines = 1
                                    )
                                }
                            }
                            if (!lastExportedPdfPath.isNullOrBlank()) {
                                FilledTonalButton(
                                    onClick = { onShareFile(lastExportedPdfPath, "application/pdf") },
                                    modifier = Modifier
                                        .weight(1f)
                                        .testTag("btn_share_exported_pdf")
                                ) {
                                    Icon(
                                        Icons.Default.PictureAsPdf,
                                        contentDescription = "Mở/Chia sẻ PDF",
                                        modifier = Modifier.size(18.dp)
                                    )
                                    Spacer(modifier = Modifier.width(6.dp))
                                    Text(
                                        text = File(lastExportedPdfPath).name.take(20),
                                        maxLines = 1
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }

        // Các thẻ chỉ số KPI tổng quan lớp học
        item {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                StatKpiCard(
                    modifier = Modifier.weight(1f),
                    label = "Đã chấm / Sĩ số",
                    value = "${gradedStudents.size} / ${students.size}",
                    sub = if (students.isNotEmpty()) "${(gradedStudents.size * 100) / students.size}% hoàn tất" else "0%"
                )
                StatKpiCard(
                    modifier = Modifier.weight(1f),
                    label = "Điểm Trung bình",
                    value = formatScoreVal(avgScore),
                    sub = "Cao: ${formatScoreVal(maxScore)} • Thấp: ${formatScoreVal(minScore)}"
                )
                StatKpiCard(
                    modifier = Modifier.weight(1f),
                    label = "Tỷ lệ Đạt (>=5đ)",
                    value = if (gradedStudents.isNotEmpty()) "${(passCount * 100) / gradedStudents.size}%" else "0%",
                    sub = "Cần xác minh: $verifyCount bài"
                )
            }
        }

        // Thống kê Token Input / Output / Tổng (Input + Output) của toàn bộ quá trình thi
        item {
            val examsInputSum = gradedStudents.sumOf { it.gradingResult?.inputTokens?.toLong() ?: 0L }
            val examsOutputSum = gradedStudents.sumOf { it.gradingResult?.outputTokens?.toLong() ?: 0L }
            val examsCachedSum = gradedStudents.sumOf { it.gradingResult?.cachedInputTokens?.toLong() ?: 0L }
            val keyInput = answerKey?.inputTokens?.toLong() ?: 0L
            val keyOutput = answerKey?.outputTokens?.toLong() ?: 0L
            val keyCached = answerKey?.cachedInputTokens?.toLong() ?: 0L
            val effInput = maxOf(totalProcessInputTokens, examsInputSum + keyInput)
            val effOutput = maxOf(totalProcessOutputTokens, examsOutputSum + keyOutput)
            val effCached = maxOf(totalProcessCachedInputTokens, examsCachedSum + keyCached)

            ProcessTokenStatsCard(
                totalInputTokens = effInput,
                totalOutputTokens = effOutput,
                totalCachedInputTokens = effCached,
                examsInputTokens = examsInputSum,
                examsOutputTokens = examsOutputSum,
                gradedCount = gradedStudents.size,
                answerKeyInputTokens = keyInput,
                answerKeyOutputTokens = keyOutput,
                atomicCriteriaCount = answerKey?.totalAtomicCriteriaCount ?: 0,
                gradingStep = answerKey?.gradingStep ?: 0.25
            )
        }

        // Biểu đồ 1: Phổ điểm thi toàn lớp (Histogram 5 nhóm học lực)
        item {
            OverallScoreDistributionCard(scores = scores, totalMax = totalMax)
        }

        // Biểu đồ 2: Thống kê phổ điểm của từng câu hỏi, từng mục chấm (gộp gọn trong 1 Card, khoảng cách sát nhau)
        if (answerKey != null && answerKey.items.isNotEmpty()) {
            item {
                Card(
                    shape = RoundedCornerShape(16.dp),
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(
                        modifier = Modifier.padding(12.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Text(
                            text = "Phổ Điểm Chi Tiết Từng Câu Hỏi / Mục Chấm (${answerKey.items.size} mục)",
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.Bold
                        )

                        answerKey.items.forEach { item ->
                            PerRubricItemDistributionCard(
                                item = item,
                                gradedStudents = gradedStudents
                            )
                        }
                    }
                }
            }
        }

        item { Spacer(modifier = Modifier.height(14.dp)) }
    }
}

@Composable
private fun StatKpiCard(
    modifier: Modifier = Modifier,
    label: String,
    value: String,
    sub: String
) {
    Card(
        modifier = modifier,
        shape = RoundedCornerShape(14.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)
    ) {
        Column(modifier = Modifier.padding(12.dp)) {
            Text(
                text = label,
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            Spacer(modifier = Modifier.height(4.dp))
            Text(
                text = value,
                style = MaterialTheme.typography.headlineMedium,
                color = MaterialTheme.colorScheme.primary,
                fontWeight = FontWeight.Bold
            )
            Spacer(modifier = Modifier.height(2.dp))
            Text(
                text = sub,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
    }
}

@Composable
private fun ProcessTokenStatsCard(
    totalInputTokens: Long,
    totalOutputTokens: Long,
    totalCachedInputTokens: Long,
    examsInputTokens: Long,
    examsOutputTokens: Long,
    gradedCount: Int,
    answerKeyInputTokens: Long,
    answerKeyOutputTokens: Long,
    atomicCriteriaCount: Int,
    gradingStep: Double
) {
    val grandTotal = totalInputTokens + totalOutputTokens
    val examsTotal = examsInputTokens + examsOutputTokens
    val avgPerExam = if (gradedCount > 0) examsTotal / gradedCount else 0L

    Card(
        shape = RoundedCornerShape(16.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
        modifier = Modifier
            .fillMaxWidth()
            .border(
                width = 1.dp,
                color = MaterialTheme.colorScheme.outline.copy(alpha = 0.3f),
                shape = RoundedCornerShape(16.dp)
            )
            .testTag("stats_process_tokens_card")
    ) {
        Column(
            modifier = Modifier.padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(
                    imageVector = Icons.Default.DataUsage,
                    contentDescription = "Thống kê Token AI",
                    tint = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.size(20.dp)
                )
                Spacer(modifier = Modifier.width(8.dp))
                Text(
                    text = "Thống Kê Token AI (Toàn Bộ Quá Trình Thi)",
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.Bold
                )
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                TokenMetricBox(
                    modifier = Modifier.weight(1f),
                    label = "Token Input tổng",
                    value = formatTokenCount(totalInputTokens),
                    accent = MaterialTheme.colorScheme.primary
                )
                TokenMetricBox(
                    modifier = Modifier.weight(1f),
                    label = "Token Output tổng",
                    value = formatTokenCount(totalOutputTokens),
                    accent = MaterialTheme.colorScheme.secondary
                )
                TokenMetricBox(
                    modifier = Modifier.weight(1f),
                    label = "Tổng (In + Out)",
                    value = formatTokenCount(grandTotal),
                    accent = GradeGreenCorrect
                )
            }

            Surface(
                shape = RoundedCornerShape(10.dp),
                color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.55f),
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(
                    modifier = Modifier.padding(horizontal = 10.dp, vertical = 8.dp),
                    verticalArrangement = Arrangement.spacedBy(3.dp)
                ) {
                    Text(
                        text = "• Chấm bài ($gradedCount bài): In ${formatTokenCount(examsInputTokens)} | Out ${formatTokenCount(examsOutputTokens)} | Tổng ${formatTokenCount(examsTotal)}",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurface
                    )
                    if (totalCachedInputTokens > 0L) {
                        Text(
                            text = "• Token Input trúng Context Cache (Prefix Stability): ${formatTokenCount(totalCachedInputTokens)} token",
                            style = MaterialTheme.typography.bodySmall,
                            fontWeight = FontWeight.SemiBold,
                            color = GradeGreenCorrect
                        )
                    }
                    if (gradedCount > 0) {
                        Text(
                            text = "• Trung bình mỗi bài đã chấm: ~${formatTokenCount(avgPerExam)} token/bài",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                    if (answerKeyInputTokens + answerKeyOutputTokens > 0L) {
                        Text(
                            text = "• Phân tích & Nén Atomic Rubric: In ${formatTokenCount(answerKeyInputTokens)} | Out ${formatTokenCount(answerKeyOutputTokens)} | Tổng ${formatTokenCount(answerKeyInputTokens + answerKeyOutputTokens)}",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                    Text(
                        text = "• Kỹ thuật tối ưu đang bật: Atomic Rubric ($atomicCriteriaCount tiêu chí, bước ${formatScoreVal(gradingStep)}đ) • Prefix Stability • Bằng chứng trước - Điểm sau • temp = 0.0",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.primary
                    )
                }
            }
        }
    }
}

@Composable
private fun TokenMetricBox(
    modifier: Modifier = Modifier,
    label: String,
    value: String,
    accent: Color
) {
    Surface(
        modifier = modifier,
        shape = RoundedCornerShape(10.dp),
        color = accent.copy(alpha = 0.1f)
    ) {
        Column(
            modifier = Modifier.padding(horizontal = 8.dp, vertical = 8.dp),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            Text(
                text = label,
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1
            )
            Spacer(modifier = Modifier.height(2.dp))
            Text(
                text = value,
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.Bold,
                color = accent,
                maxLines = 1
            )
        }
    }
}

@Composable
private fun OverallScoreDistributionCard(
    scores: List<Double>,
    totalMax: Double
) {
    val buckets = listOf(
        Triple("Kém\n(<4.0)", scores.count { it < 4.0 }, GradeRedWrong),
        Triple("Yếu\n(4.0-4.9)", scores.count { it in 4.0..4.99 }, Color(0xFFF97316)),
        Triple("TB\n(5.0-6.4)", scores.count { it in 5.0..6.49 }, GradeOrangePartial),
        Triple("Khá\n(6.5-7.9)", scores.count { it in 6.5..7.99 }, Color(0xFFC084FC)),
        Triple("Giỏi\n(8.0-10)", scores.count { it >= 8.0 }, GradeGreenCorrect)
    )
    val maxBucket = (buckets.maxOfOrNull { it.second } ?: 1).coerceAtLeast(1)

    Card(
        shape = RoundedCornerShape(16.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(modifier = Modifier.padding(16.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(
                    Icons.Default.BarChart,
                    contentDescription = "Biểu đồ phổ điểm",
                    tint = MaterialTheme.colorScheme.primary
                )
                Spacer(modifier = Modifier.width(8.dp))
                Text(
                    text = "Biểu Đồ Phổ Điểm Thi Toàn Lớp (Thang ${formatScoreVal(totalMax)}đ)",
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.Bold
                )
            }
            Spacer(modifier = Modifier.height(14.dp))

            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(165.dp),
                horizontalArrangement = Arrangement.SpaceEvenly,
                verticalAlignment = Alignment.Bottom
            ) {
                buckets.forEach { (label, count, barColor) ->
                    val ratio = if (scores.isEmpty()) 0.05f else (count.toFloat() / maxBucket).coerceAtLeast(0.06f)
                    Column(
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.Bottom,
                        modifier = Modifier.weight(1f)
                    ) {
                        Text(
                            text = "$count SV",
                            style = MaterialTheme.typography.labelMedium,
                            fontWeight = FontWeight.Bold,
                            color = barColor
                        )
                        Spacer(modifier = Modifier.height(4.dp))
                        Box(
                            modifier = Modifier
                                .width(34.dp)
                                .height((96 * ratio).dp)
                                .clip(RoundedCornerShape(topStart = 8.dp, topEnd = 8.dp))
                                .background(barColor)
                        )
                        Spacer(modifier = Modifier.height(6.dp))
                        Text(
                            text = label,
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun PerRubricItemDistributionCard(
    item: RubricItem,
    gradedStudents: List<StudentRecord>
) {
    val evals = gradedStudents.mapNotNull { st ->
        st.gradingResult?.itemEvaluations?.find { it.itemId == item.id }
    }
    val avgEarned = if (evals.isNotEmpty()) evals.map { it.earnedScore }.average() else 0.0
    val maxEarned = evals.maxOfOrNull { it.earnedScore } ?: 0.0
    val minEarned = evals.minOfOrNull { it.earnedScore } ?: 0.0

    val correctCount = evals.count { it.status == GradeStatus.CORRECT }
    val partialOrVerifyCount = evals.count { it.status == GradeStatus.PARTIAL_OR_VERIFY }
    val verifyOnlyCount = evals.count { it.needsVerification }
    val wrongCount = evals.count { it.status == GradeStatus.WRONG }

    // Phân bố điểm theo 4 mức tỷ lệ phần trăm của mục chấm này (0%, 1-49%, 50-99%, 100%)
    val b0 = evals.count { it.earnedScore <= 0.001 }
    val bLow = evals.count { it.earnedScore > 0.001 && it.earnedScore < item.maxScore * 0.5 }
    val bMid = evals.count { it.earnedScore >= item.maxScore * 0.5 && it.earnedScore < item.maxScore - 0.001 }
    val bFull = evals.count { it.earnedScore >= item.maxScore - 0.001 }

    Surface(
        shape = RoundedCornerShape(12.dp),
        color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.45f),
        modifier = Modifier
            .fillMaxWidth()
            .border(
                width = 1.dp,
                color = MaterialTheme.colorScheme.outline.copy(alpha = 0.25f),
                shape = RoundedCornerShape(12.dp)
            )
    ) {
        Column(
            modifier = Modifier.padding(horizontal = 10.dp, vertical = 8.dp),
            verticalArrangement = Arrangement.spacedBy(4.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = "[${item.id}] ${item.questionTitle}",
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.Bold,
                    maxLines = 1,
                    modifier = Modifier
                        .weight(1f)
                        .padding(end = 8.dp)
                )
                Surface(
                    color = MaterialTheme.colorScheme.primaryContainer,
                    shape = RoundedCornerShape(6.dp)
                ) {
                    Text(
                        text = "TB: ${formatScoreVal(avgEarned)}/${formatScoreVal(item.maxScore)}đ",
                        style = MaterialTheme.typography.labelMedium,
                        fontWeight = FontWeight.Bold,
                        color = MaterialTheme.colorScheme.onPrimaryContainer,
                        modifier = Modifier.padding(horizontal = 8.dp, vertical = 2.dp)
                    )
                }
            }

            Text(
                text = "Cao nhất: ${formatScoreVal(maxEarned)}đ • Thấp nhất: ${formatScoreVal(minEarned)}đ • Cần xác minh: $verifyOnlyCount bài",
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1
            )

            // Thanh Stacked Bar tỷ lệ 3 màu (Xanh lá - Cam - Đỏ)
            val total = evals.size.coerceAtLeast(1).toFloat()
            Canvas(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(10.dp)
                    .clip(RoundedCornerShape(5.dp))
            ) {
                val w = size.width
                val h = size.height
                drawRoundRect(
                    color = Color(0xFF334155).copy(alpha = 0.22f),
                    size = Size(w, h),
                    cornerRadius = CornerRadius(5f, 5f)
                )
                if (evals.isNotEmpty()) {
                    val wGreen = (correctCount / total) * w
                    val wOrange = (partialOrVerifyCount / total) * w
                    val wRed = (wrongCount / total) * w
                    var x = 0f
                    if (wGreen > 0f) {
                        drawRect(color = GradeGreenCorrect, topLeft = Offset(x, 0f), size = Size(wGreen, h))
                        x += wGreen
                    }
                    if (wOrange > 0f) {
                        drawRect(color = GradeOrangePartial, topLeft = Offset(x, 0f), size = Size(wOrange, h))
                        x += wOrange
                    }
                    if (wRed > 0f) {
                        drawRect(color = GradeRedWrong, topLeft = Offset(x, 0f), size = Size(wRed, h))
                    }
                }
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = "✓ 100%: $bFull SV",
                    style = MaterialTheme.typography.labelSmall,
                    color = GradeGreenCorrect,
                    fontWeight = FontWeight.SemiBold,
                    maxLines = 1
                )
                Text(
                    text = "◐ 50-99%: $bMid • <50%: $bLow SV",
                    style = MaterialTheme.typography.labelSmall,
                    color = GradeOrangePartial,
                    fontWeight = FontWeight.SemiBold,
                    maxLines = 1
                )
                Text(
                    text = "✗ 0đ: $b0 SV",
                    style = MaterialTheme.typography.labelSmall,
                    color = GradeRedWrong,
                    fontWeight = FontWeight.SemiBold,
                    maxLines = 1
                )
            }
        }
    }
}

private fun formatScoreVal(v: Double): String {
    return String.format(Locale.US, "%.2f", v).trimEnd('0').trimEnd('.')
}
