package com.tringuyen.ui.components

import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Bolt
import androidx.compose.material.icons.filled.Hub
import androidx.compose.material.icons.filled.Memory
import androidx.compose.material.icons.filled.Psychology
import androidx.compose.material.icons.filled.RemoveRedEye
import androidx.compose.material.icons.filled.Science
import androidx.compose.material.icons.filled.Speed
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import java.text.NumberFormat
import java.util.Locale

data class AiModelVisualInfo(
    val icon: ImageVector,
    val tint: Color,
    val tierBadge: String,
    val shortKeywords: String
)

/**
 * Cung cấp biểu tượng chính xác theo dòng mô hình AI và các từ khóa mô tả ngắn gọn
 * giúp giảng viên dễ dàng lựa chọn mô hình phù hợp khi chấm bài thi tự luận.
 */
fun describeAiModel(modelName: String): AiModelVisualInfo {
    val lower = modelName.lowercase(Locale.ROOT)
    val isPreviewOrExp = lower.contains("exp") || lower.contains("preview")

    return when {
        lower.contains("thinking") || lower.contains("reason") -> AiModelVisualInfo(
            icon = Icons.Default.Psychology,
            tint = Color(0xFF9333EA),
            tierBadge = "Suy luận",
            shortKeywords = "Tư duy từng bước • Bài phức tạp • Chính xác cao"
        )

        lower.contains("pro") -> AiModelVisualInfo(
            icon = Icons.Default.Psychology,
            tint = Color(0xFF7C3AED),
            tierBadge = if (isPreviewOrExp) "Pro • Mới" else "Chuyên sâu",
            shortKeywords = if (lower.contains("2.5") || lower.contains("3")) {
                "Tư duy sâu • Chính xác cao • Đọc chữ khó tốt"
            } else {
                "Phân tích kỹ • Hiểu ngữ cảnh dài • Chính xác"
            }
        )

        lower.contains("lite") || lower.contains("8b") || lower.contains("nano") -> AiModelVisualInfo(
            icon = Icons.Default.Speed,
            tint = Color(0xFF10B981),
            tierBadge = "Siêu nhẹ",
            shortKeywords = "Siêu nhanh • Tiết kiệm token • Chi phí thấp"
        )

        lower.contains("image") || lower.contains("vision") -> AiModelVisualInfo(
            icon = Icons.Default.RemoveRedEye,
            tint = Color(0xFF06B6D4),
            tierBadge = "Thị giác",
            shortKeywords = "Chuyên phân tích ảnh • Nhận diện chữ viết tay"
        )

        lower.contains("flash") -> {
            val isRecommended = lower.contains("2.5") || lower.contains("3")
            AiModelVisualInfo(
                icon = Icons.Default.Bolt,
                tint = if (isRecommended) Color(0xFFF59E0B) else Color(0xFF0EA5E9),
                tierBadge = when {
                    isPreviewOrExp -> "Nhanh • Mới"
                    isRecommended -> "Khuyên dùng"
                    else -> "Tốc độ"
                },
                shortKeywords = if (isRecommended) {
                    "Nhanh • Cân bằng • Chấm ảnh viết tay tốt"
                } else {
                    "Nhanh • Ổn định • Đa phương thức"
                }
            )
        }

        lower.contains("gemma") -> AiModelVisualInfo(
            icon = Icons.Default.Memory,
            tint = Color(0xFF14B8A6),
            tierBadge = "Mở • Nhẹ",
            shortKeywords = "Gọn nhẹ • Xử lý văn bản cơ bản"
        )

        isPreviewOrExp -> AiModelVisualInfo(
            icon = Icons.Default.Science,
            tint = Color(0xFFEC4899),
            tierBadge = "Thử nghiệm",
            shortKeywords = "Bản thử nghiệm • Tính năng AI mới"
        )

        else -> AiModelVisualInfo(
            icon = Icons.Default.Hub,
            tint = Color(0xFF0284C7),
            tierBadge = "Gemini AI",
            shortKeywords = "Đa phương thức • Chấm bài tự luận"
        )
    }
}

fun formatTokenCount(count: Long): String {
    return NumberFormat.getIntegerInstance(Locale.US).format(count.coerceAtLeast(0L))
}

fun formatTokenCount(count: Int): String = formatTokenCount(count.toLong())
