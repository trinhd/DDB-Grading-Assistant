package com.tringuyen.ui.theme

import androidx.compose.ui.graphics.Color

// Soft Pastel Pink & Lavender Purple + Deep Obsidian Black Palette
// Deep Dark Mode Surfaces (True Deep Black / Obsidian with subtle plum tint)
val ObsidianBlack950 = Color(0xFF040307) // Màu đen sâu tuyệt đối cho nền chính Dark Mode
val ObsidianSurface900 = Color(0xFF0B0911) // Nền Card / Surface sâu trong Dark Mode
val ObsidianSurface850 = Color(0xFF130F1D) // Nền SurfaceContainer / Card nổi nhẹ
val ObsidianVariant800 = Color(0xFF1C162B) // SurfaceVariant (tím đen trầm)
val ObsidianOutline700 = Color(0xFF3A2E52) // Đường viền tím trầm trong Dark Mode

// Light Mode Surfaces (Soft Pastel Pink & Lavender Tints)
val PastelPinkBg50 = Color(0xFFFFF7FA) // Nền chính hồng phấn rất dịu
val PastelPinkSurface100 = Color(0xFFFFFBFC) // Nền Card trắng ánh hồng nhẹ
val PastelLavenderVariant100 = Color(0xFFF6EEFA) // Khung phụ hồng tím pastel nhạt
val PastelLavenderContainer150 = Color(0xFFF2E6FA) // Container tím nhạt
val PastelOutline300 = Color(0xFFDDC7E8) // Viền hồng tím dịu
val PlumText900 = Color(0xFF23152E) // Chữ chính tím than đậm rõ nét trên nền sáng
val PlumText700 = Color(0xFF5D466D) // Chữ phụ tím trầm trên nền sáng
val LavenderText100 = Color(0xFFF9F2FC) // Chữ chính trắng ánh hồng tím trên nền tối sâu
val LavenderText200 = Color(0xFFDCCCE8) // Chữ phụ tím phấn nhạt trên nền tối sâu

// Primary & Secondary Brand Colors: Soft Pink (Hồng nhạt) & Soft Lavender Purple (Tím nhạt)
val PastelPinkPrimaryDark = Color(0xFFF9A8D4) // Hồng nhạt tươi sáng nổi bật trên nền đen sâu
val PastelPinkPrimaryLight = Color(0xFFD65A98) // Hồng pastel đậm vừa đủ độ tương phản cho nút bấm chế độ Sáng
val PastelPinkContainerLight = Color(0xFFFCE4F1) // Nền container hồng phấn nhạt
val PastelPinkContainerDark = Color(0xFF471832) // Nền container hồng trầm trên nền đen sâu

val PastelPurpleSecondaryDark = Color(0xFFD8B4FE) // Tím lavender nhạt nổi bật trên nền đen sâu
val PastelPurpleSecondaryLight = Color(0xFF8E5EC6) // Tím lavender dịu cho chế độ Sáng
val PastelPurpleContainerLight = Color(0xFFF1E6FF) // Nền container tím nhạt
val PastelPurpleContainerDark = Color(0xFF2E1A4A) // Nền container tím trầm trên nền đen sâu

// Giữ alias tương thích nếu có tham chiếu cũ
val Navy900 = ObsidianBlack950
val Navy800 = ObsidianSurface900
val Navy700 = ObsidianVariant800
val Slate600 = ObsidianOutline700
val Slate400 = PastelOutline300
val Slate200 = LavenderText200
val Slate100 = PastelLavenderVariant100
val Slate50 = PastelPinkBg50
val CyanPrimaryDark = PastelPinkPrimaryDark
val CyanPrimaryLight = PastelPinkPrimaryLight
val IndigoAccentDark = PastelPurpleSecondaryDark
val IndigoAccentLight = PastelPurpleSecondaryLight

// Grading Status Semantic Colors (Đúng / Đúng một phần hoặc Cần xác minh / Sai)
val GradeGreenCorrect = Color(0xFF10B981)
val GradeGreenContainerLight = Color(0xFFD1FAE5)
val GradeGreenContainerDark = Color(0xFF053B2C)

val GradeOrangePartial = Color(0xFFF59E0B)
val GradeOrangeContainerLight = Color(0xFFFEF3C7)
val GradeOrangeContainerDark = Color(0xFF5C280B)

val GradeRedWrong = Color(0xFFEF4444)
val GradeRedContainerLight = Color(0xFFFEE2E2)
val GradeRedContainerDark = Color(0xFF5E1414)
