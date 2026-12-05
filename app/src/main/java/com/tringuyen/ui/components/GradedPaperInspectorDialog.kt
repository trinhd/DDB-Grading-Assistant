package com.tringuyen.ui.components

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.gestures.detectTransformGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.HelpOutline
import androidx.compose.material.icons.filled.AutoFixHigh
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.DataUsage
import androidx.compose.material.icons.filled.Error
import androidx.compose.material.icons.filled.Image
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Terminal
import androidx.compose.material.icons.filled.Warning
import androidx.compose.material.icons.filled.ZoomInMap
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import coil.compose.AsyncImage
import com.tringuyen.model.GradeStatus
import com.tringuyen.model.ItemEvaluation
import com.tringuyen.model.StudentRecord
import com.tringuyen.ui.theme.GradeGreenCorrect
import com.tringuyen.ui.theme.GradeOrangePartial
import com.tringuyen.ui.theme.GradeRedWrong
import java.io.File

/**
 * Màn hình Xem bài làm đã chấm (lưu trong AnhBaiLamDaCham/{MSSV}):
 * - Hiển thị hình ảnh bài thi đã được vẽ các khung thông tin:
 *   + Khung thông tin SV (MSSV, Họ tên) + Tổng điểm ở trang đầu
 *   + Các khung Mục chấm màu Xanh lá (đúng hoàn toàn), Cam (có sai hoặc còn phân vân cần xác minh [?]), Đỏ (sai hoàn toàn)
 * - Có nút "Vẽ lại thông tin chấm" (để vẽ lại các khung thông tin chấm thi ở vị trí trống mới)
 * - Xem chi tiết từng Mục chấm và Nhật ký chấm thi kỹ thuật của bài thi này.
 */
@Composable
fun GradedPaperInspectorDialog(
    student: StudentRecord,
    onRedrawAnnotations: () -> Unit,
    onClose: () -> Unit
) {
    BackHandler { onClose() }

    val result = student.gradingResult
    val imagePaths = if (student.gradedImagePaths.isNotEmpty()) {
        student.gradedImagePaths
    } else {
        student.originalImagePaths
    }

    var selectedPageIndex by remember(imagePaths.size) { mutableIntStateOf(0) }
    var showTechnicalLog by remember { mutableStateOf(false) }
    var zoomScale by remember(selectedPageIndex) { mutableFloatStateOf(1f) }
    var offsetX by remember(selectedPageIndex) { mutableFloatStateOf(0f) }
    var offsetY by remember(selectedPageIndex) { mutableFloatStateOf(0f) }

    Surface(
        modifier = Modifier
            .fillMaxSize()
            .testTag("graded_paper_inspector_dialog"),
        color = MaterialTheme.colorScheme.background
    ) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .statusBarsPadding()
                .navigationBarsPadding()
        ) {
            // Thanh công cụ trên cùng gọn gàng, sát mép trên
            Surface(
                color = MaterialTheme.colorScheme.surface,
                tonalElevation = 3.dp,
                modifier = Modifier.fillMaxWidth()
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 10.dp, vertical = 6.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    OutlinedButton(
                        onClick = onClose,
                        contentPadding = androidx.compose.foundation.layout.PaddingValues(horizontal = 10.dp, vertical = 6.dp),
                        modifier = Modifier.testTag("btn_close_inspector")
                    ) {
                        Icon(
                            Icons.AutoMirrored.Filled.ArrowBack,
                            contentDescription = "Quay lại",
                            modifier = Modifier.size(16.dp)
                        )
                        Spacer(modifier = Modifier.width(4.dp))
                        Text("Quay lại", style = MaterialTheme.typography.labelLarge)
                    }

                    Column(
                        horizontalAlignment = Alignment.CenterHorizontally,
                        modifier = Modifier
                            .weight(1f)
                            .padding(horizontal = 6.dp)
                    ) {
                        Text(
                            text = "${student.fullName} (${student.mssv})",
                            style = MaterialTheme.typography.titleSmall,
                            fontWeight = FontWeight.Bold,
                            maxLines = 1
                        )
                        if (result != null) {
                            Text(
                                text = "Tổng điểm: ${result.totalEarnedScore} / ${result.totalMaxScore}đ",
                                style = MaterialTheme.typography.labelMedium,
                                fontWeight = FontWeight.Bold,
                                color = MaterialTheme.colorScheme.primary
                            )
                        }
                    }

                    if (result != null) {
                        Button(
                            onClick = {
                                zoomScale = 1f
                                offsetX = 0f
                                offsetY = 0f
                                onRedrawAnnotations()
                            },
                            contentPadding = androidx.compose.foundation.layout.PaddingValues(horizontal = 10.dp, vertical = 6.dp),
                            modifier = Modifier.testTag("btn_redraw_annotations"),
                            colors = ButtonDefaults.buttonColors(
                                containerColor = MaterialTheme.colorScheme.secondary
                            )
                        ) {
                            Icon(
                                Icons.Default.AutoFixHigh,
                                contentDescription = "Vẽ lại thông tin chấm",
                                modifier = Modifier.size(16.dp)
                            )
                            Spacer(modifier = Modifier.width(4.dp))
                            Text("Vẽ lại", style = MaterialTheme.typography.labelLarge)
                        }
                    }
                }
            }

            LazyColumn(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(horizontal = 12.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
                contentPadding = androidx.compose.foundation.layout.PaddingValues(vertical = 8.dp)
            ) {
                // Khung gộp gọn Chú thích màu + Thống kê Token của bài thi này (tiết kiệm tối đa diện tích đầu trang)
                item {
                    Card(
                        colors = CardDefaults.cardColors(
                            containerColor = MaterialTheme.colorScheme.surface
                        ),
                        shape = RoundedCornerShape(12.dp),
                        modifier = Modifier
                            .fillMaxWidth()
                            .border(
                                width = 1.dp,
                                color = MaterialTheme.colorScheme.outline.copy(alpha = 0.3f),
                                shape = RoundedCornerShape(12.dp)
                            )
                            .testTag("inspector_exam_tokens_card")
                    ) {
                        Column(
                            modifier = Modifier.padding(horizontal = 10.dp, vertical = 8.dp),
                            verticalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                                    LegendBadge(color = GradeGreenCorrect, text = "Đúng")
                                    LegendBadge(color = GradeOrangePartial, text = "Trừ/XM[?]")
                                    LegendBadge(color = GradeRedWrong, text = "Sai/0đ")
                                }
                                if (result != null) {
                                    val modelVisual = remember(result.modelUsed) { describeAiModel(result.modelUsed) }
                                    Row(verticalAlignment = Alignment.CenterVertically) {
                                        Icon(
                                            imageVector = modelVisual.icon,
                                            contentDescription = result.modelUsed,
                                            tint = modelVisual.tint,
                                            modifier = Modifier.size(14.dp)
                                        )
                                        Spacer(modifier = Modifier.width(4.dp))
                                        Text(
                                            text = result.modelUsed,
                                            style = MaterialTheme.typography.labelSmall,
                                            fontWeight = FontWeight.SemiBold,
                                            color = modelVisual.tint
                                        )
                                    }
                                }
                            }

                            if (result != null) {
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                                ) {
                                    InspectorTokenPill(
                                        modifier = Modifier.weight(1f),
                                        label = "In Token",
                                        value = formatTokenCount(result.inputTokens),
                                        accent = MaterialTheme.colorScheme.primary
                                    )
                                    InspectorTokenPill(
                                        modifier = Modifier.weight(1f),
                                        label = "Out Token",
                                        value = formatTokenCount(result.outputTokens),
                                        accent = MaterialTheme.colorScheme.secondary
                                    )
                                    InspectorTokenPill(
                                        modifier = Modifier.weight(1f),
                                        label = "Tổng Token",
                                        value = formatTokenCount(result.totalTokens),
                                        accent = GradeGreenCorrect
                                    )
                                }
                            }
                        }
                    }
                }

                // Chọn trang ảnh bài thi nếu có nhiều trang
                if (imagePaths.size > 1) {
                    item {
                        LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            itemsIndexed(imagePaths) { idx, _ ->
                                FilterChip(
                                    selected = selectedPageIndex == idx,
                                    onClick = { selectedPageIndex = idx },
                                    label = { Text("Trang ${idx + 1}/${imagePaths.size}") },
                                    leadingIcon = {
                                        Icon(
                                            Icons.Default.Image,
                                            contentDescription = null,
                                            modifier = Modifier.size(16.dp)
                                        )
                                    }
                                )
                            }
                        }
                    }
                }

                // Khung hiển thị ảnh bài thi đã vẽ khung thông tin chấm (tự khớp tỷ lệ khung ảnh, không để khoảng đen thừa trên/dưới)
                item {
                    val activePath = imagePaths.getOrNull(selectedPageIndex)
                    val pageAspectRatio = remember(activePath) {
                        if (activePath != null && File(activePath).exists()) {
                            val opts = android.graphics.BitmapFactory.Options().apply {
                                inJustDecodeBounds = true
                            }
                            android.graphics.BitmapFactory.decodeFile(activePath, opts)
                            if (opts.outWidth > 0 && opts.outHeight > 0) {
                                (opts.outWidth.toFloat() / opts.outHeight.toFloat()).coerceIn(0.55f, 1.8f)
                            } else {
                                0.75f
                            }
                        } else {
                            0.75f
                        }
                    }

                    Card(
                        shape = RoundedCornerShape(14.dp),
                        elevation = CardDefaults.cardElevation(defaultElevation = 3.dp),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .background(Color(0xFF050308))
                        ) {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(horizontal = 10.dp, vertical = 6.dp),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Text(
                                    text = if (student.gradedImagePaths.isNotEmpty()) {
                                        "Ảnh bài làm đã chấm (Trang ${selectedPageIndex + 1}/${imagePaths.size})"
                                    } else {
                                        "Ảnh bài làm gốc (Chưa chấm - Trang ${selectedPageIndex + 1})"
                                    },
                                    style = MaterialTheme.typography.labelMedium,
                                    color = Color.White
                                )
                                if (zoomScale != 1f) {
                                    FilledTonalButton(
                                        onClick = {
                                            zoomScale = 1f
                                            offsetX = 0f
                                            offsetY = 0f
                                        },
                                        contentPadding = androidx.compose.foundation.layout.PaddingValues(horizontal = 8.dp, vertical = 2.dp),
                                        modifier = Modifier.height(28.dp)
                                    ) {
                                        Icon(
                                            Icons.Default.ZoomInMap,
                                            contentDescription = "Thu nhỏ",
                                            modifier = Modifier.size(14.dp)
                                        )
                                        Spacer(modifier = Modifier.width(4.dp))
                                        Text("100%", style = MaterialTheme.typography.labelSmall)
                                    }
                                }
                            }

                            if (activePath != null && File(activePath).exists()) {
                                Box(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .aspectRatio(pageAspectRatio)
                                        .clip(RoundedCornerShape(bottomStart = 14.dp, bottomEnd = 14.dp))
                                        .pointerInput(selectedPageIndex) {
                                            detectTransformGestures { _, pan, zoom, _ ->
                                                zoomScale = (zoomScale * zoom).coerceIn(1f, 3.5f)
                                                if (zoomScale > 1f) {
                                                    offsetX += pan.x
                                                    offsetY += pan.y
                                                } else {
                                                    offsetX = 0f
                                                    offsetY = 0f
                                                }
                                            }
                                        },
                                    contentAlignment = Alignment.TopCenter
                                ) {
                                    AsyncImage(
                                        model = File(activePath),
                                        contentDescription = "Ảnh bài làm đã chấm",
                                        contentScale = ContentScale.Fit,
                                        modifier = Modifier
                                            .fillMaxSize()
                                            .graphicsLayer(
                                                scaleX = zoomScale,
                                                scaleY = zoomScale,
                                                translationX = offsetX,
                                                translationY = offsetY
                                            )
                                    )
                                }
                            } else {
                                Box(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .height(180.dp),
                                    contentAlignment = Alignment.Center
                                ) {
                                    Text(
                                        text = "Chưa có ảnh bài làm cho sinh viên này.",
                                        color = Color.White
                                    )
                                }
                            }
                        }
                    }
                }

                // Danh sách chi tiết từng Mục chấm & Nhật ký kỹ thuật
                if (result != null) {
                    item {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text(
                                text = "Chi tiết từng Mục chấm (${result.itemEvaluations.size} mục)",
                                style = MaterialTheme.typography.titleMedium,
                                fontWeight = FontWeight.Bold
                            )
                            OutlinedButton(
                                onClick = { showTechnicalLog = !showTechnicalLog },
                                modifier = Modifier.testTag("btn_toggle_technical_log")
                            ) {
                                Icon(
                                    Icons.Default.Terminal,
                                    contentDescription = "Nhật ký kỹ thuật",
                                    modifier = Modifier.size(16.dp)
                                )
                                Spacer(modifier = Modifier.width(5.dp))
                                Text(if (showTechnicalLog) "Ẩn NK" else "Xem NK")
                            }
                        }
                    }

                    if (showTechnicalLog) {
                        item {
                            Card(
                                colors = CardDefaults.cardColors(
                                    containerColor = MaterialTheme.colorScheme.surfaceVariant
                                ),
                                shape = RoundedCornerShape(12.dp),
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                Text(
                                    text = result.technicalLog,
                                    style = MaterialTheme.typography.labelMedium,
                                    color = MaterialTheme.colorScheme.onSurface,
                                    modifier = Modifier.padding(14.dp)
                                )
                            }
                        }
                    }

                    items(result.itemEvaluations) { eval ->
                        EvaluationDetailCard(eval = eval)
                    }
                }

                item { Spacer(modifier = Modifier.height(24.dp)) }
            }
        }
    }
}

@Composable
private fun InspectorTokenPill(
    modifier: Modifier = Modifier,
    label: String,
    value: String,
    accent: Color
) {
    Surface(
        modifier = modifier,
        shape = RoundedCornerShape(8.dp),
        color = accent.copy(alpha = 0.1f)
    ) {
        Column(
            modifier = Modifier.padding(horizontal = 8.dp, vertical = 6.dp),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            Text(
                text = label,
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1
            )
            Text(
                text = value,
                style = MaterialTheme.typography.titleSmall,
                fontWeight = FontWeight.Bold,
                color = accent,
                maxLines = 1
            )
        }
    }
}

@Composable
private fun LegendBadge(color: Color, text: String) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        Box(
            modifier = Modifier
                .size(12.dp)
                .clip(RoundedCornerShape(3.dp))
                .background(color)
        )
        Spacer(modifier = Modifier.width(5.dp))
        Text(
            text = text,
            style = MaterialTheme.typography.bodySmall,
            fontWeight = FontWeight.Medium
        )
    }
}

@Composable
private fun EvaluationDetailCard(eval: ItemEvaluation) {
    val (borderColor, badgeText, statusIcon) = when (eval.status) {
        GradeStatus.CORRECT -> Triple(GradeGreenCorrect, "Đúng hoàn toàn", Icons.Default.CheckCircle)
        GradeStatus.PARTIAL_OR_VERIFY -> {
            if (eval.needsVerification) {
                Triple(GradeOrangePartial, "❓ Cần người chấm xác minh", Icons.AutoMirrored.Filled.HelpOutline)
            } else {
                Triple(GradeOrangePartial, "Có sai / Trừ điểm một phần", Icons.Default.Warning)
            }
        }
        GradeStatus.WRONG -> Triple(GradeRedWrong, "Sai hoàn toàn", Icons.Default.Error)
    }

    Card(
        shape = RoundedCornerShape(14.dp),
        modifier = Modifier
            .fillMaxWidth()
            .border(1.5.dp, borderColor, RoundedCornerShape(14.dp)),
        colors = CardDefaults.cardColors(
            containerColor = MaterialTheme.colorScheme.surface
        )
    ) {
        Column(modifier = Modifier.padding(14.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier.weight(1f)
                ) {
                    Icon(
                        imageVector = statusIcon,
                        contentDescription = badgeText,
                        tint = borderColor,
                        modifier = Modifier.size(20.dp)
                    )
                    Spacer(modifier = Modifier.width(8.dp))
                    Text(
                        text = "[${eval.itemId}] ${eval.questionTitle}",
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.Bold
                    )
                }
                Surface(
                    color = borderColor.copy(alpha = 0.15f),
                    shape = RoundedCornerShape(8.dp)
                ) {
                    Text(
                        text = "${eval.earnedScore} / ${eval.maxScore}đ",
                        style = MaterialTheme.typography.labelLarge,
                        color = borderColor,
                        fontWeight = FontWeight.Bold,
                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp)
                    )
                }
            }

            Spacer(modifier = Modifier.height(8.dp))
            if (eval.studentEvidence.isNotBlank() && !eval.studentEvidence.equals("Không làm", ignoreCase = true)) {
                Text(
                    text = "• Bằng chứng bài làm: \"${eval.studentEvidence}\"",
                    style = MaterialTheme.typography.bodySmall,
                    fontWeight = FontWeight.Medium,
                    color = MaterialTheme.colorScheme.primary
                )
                Spacer(modifier = Modifier.height(4.dp))
            }
            Text(
                text = "• Trừ điểm: ${eval.deductionReason}",
                style = MaterialTheme.typography.bodyMedium,
                color = if (eval.earnedScore < eval.maxScore) borderColor else MaterialTheme.colorScheme.onSurfaceVariant
            )
            Spacer(modifier = Modifier.height(4.dp))
            Text(
                text = "• Nhận xét: ${eval.comment}",
                style = MaterialTheme.typography.bodyMedium
            )

            val verifyDisplay = eval.verificationNote.ifBlank { eval.comment }
            if (eval.needsVerification && verifyDisplay.isNotBlank()) {
                Spacer(modifier = Modifier.height(8.dp))
                Surface(
                    color = GradeOrangePartial.copy(alpha = 0.15f),
                    shape = RoundedCornerShape(8.dp),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Row(
                        modifier = Modifier.padding(10.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Icon(
                            Icons.AutoMirrored.Filled.HelpOutline,
                            contentDescription = "Cần xác minh",
                            tint = GradeOrangePartial,
                            modifier = Modifier.size(18.dp)
                        )
                        Spacer(modifier = Modifier.width(8.dp))
                        Text(
                            text = "Phân vân cần người chấm quyết định: $verifyDisplay",
                            style = MaterialTheme.typography.bodySmall,
                            fontWeight = FontWeight.SemiBold,
                            color = GradeOrangePartial
                        )
                    }
                }
            }
        }
    }
}
