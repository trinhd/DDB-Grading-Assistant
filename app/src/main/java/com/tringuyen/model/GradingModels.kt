package com.tringuyen.model

import org.json.JSONArray
import org.json.JSONObject

enum class ThemeMode(val label: String) {
    SYSTEM("Theo hệ thống"),
    LIGHT("Giao diện Sáng"),
    DARK("Giao diện Tối");

    fun next(): ThemeMode = when (this) {
        SYSTEM -> LIGHT
        LIGHT -> DARK
        DARK -> SYSTEM
    }
}

enum class StudentFilterTab(val title: String) {
    ALL("Tất cả"),
    GRADED("Đã chấm"),
    UNGRADED("Chưa chấm")
}

enum class MainNavTab(val title: String) {
    WORKSPACE("Chấm thi"),
    ANSWER_KEY("Đáp án"),
    STATISTICS("Thống kê"),
    LOGS("Nhật ký")
}

enum class GradeStatus {
    CORRECT,          // Green (#10B981): Đúng hoàn toàn (earned == maxScore)
    PARTIAL_OR_VERIFY,// Orange (#F59E0B): Có sai hoặc còn phân vân cần người chấm xác minh
    WRONG             // Red (#EF4444): Sai hoàn toàn (earned == 0.0 && !needsVerification)
}

/**
 * Mục chấm (Câu hỏi hoặc từng Ý trong câu nếu có ghi trong đáp án)
 */
data class RubricItem(
    val id: String,
    val questionTitle: String,
    val maxScore: Double,
    val expectedAnswer: String,
    val gradingGuide: String, // Cách chấm điểm: trừ điểm, châm chước, lưu ý
    val toleranceNotes: String
) {
    fun toJson(): JSONObject = JSONObject().apply {
        put("id", id)
        put("questionTitle", questionTitle)
        put("maxScore", maxScore)
        put("expectedAnswer", expectedAnswer)
        put("gradingGuide", gradingGuide)
        put("toleranceNotes", toleranceNotes)
    }

    companion object {
        fun fromJson(obj: JSONObject): RubricItem = RubricItem(
            id = obj.optString("id", "C1"),
            questionTitle = obj.optString("questionTitle", "Câu 1"),
            maxScore = obj.optDouble("maxScore", 1.0),
            expectedAnswer = obj.optString("expectedAnswer", ""),
            gradingGuide = obj.optString("gradingGuide", ""),
            toleranceNotes = obj.optString("toleranceNotes", "")
        )
    }
}

/**
 * Đáp án đã phân tích và cố định
 */
data class AnswerKeyAnalysis(
    val sourceFileName: String,
    val sourceFormat: String,
    val analyzedAtTimestamp: Long,
    val rawContent: String,
    val courseName: String,
    val totalScore: Double,
    val generalInstructions: String,
    val items: List<RubricItem>
) {
    fun toJson(): JSONObject = JSONObject().apply {
        put("sourceFileName", sourceFileName)
        put("sourceFormat", sourceFormat)
        put("analyzedAtTimestamp", analyzedAtTimestamp)
        put("rawContent", rawContent)
        put("courseName", courseName)
        put("totalScore", totalScore)
        put("generalInstructions", generalInstructions)
        val arr = JSONArray()
        items.forEach { arr.put(it.toJson()) }
        put("items", arr)
    }

    companion object {
        fun fromJson(obj: JSONObject): AnswerKeyAnalysis {
            val arr = obj.optJSONArray("items") ?: JSONArray()
            val list = mutableListOf<RubricItem>()
            for (i in 0 until arr.length()) {
                arr.optJSONObject(i)?.let { list.add(RubricItem.fromJson(it)) }
            }
            return AnswerKeyAnalysis(
                sourceFileName = obj.optString("sourceFileName", "DapAn_CSDLPT.docx"),
                sourceFormat = obj.optString("sourceFormat", "DOCX"),
                analyzedAtTimestamp = obj.optLong("analyzedAtTimestamp", System.currentTimeMillis()),
                rawContent = obj.optString("rawContent", ""),
                courseName = obj.optString("courseName", "Cơ sở dữ liệu phân tán"),
                totalScore = obj.optDouble("totalScore", 10.0),
                generalInstructions = obj.optString("generalInstructions", ""),
                items = list
            )
        }
    }
}

/**
 * Kết quả chấm của từng Mục chấm trên bài thi của 1 Sinh viên
 */
data class ItemEvaluation(
    val itemId: String,
    val questionTitle: String,
    val earnedScore: Double,
    val maxScore: Double,
    val comment: String,        // Nhận xét ngắn gọn, không quá 75 chữ
    val deductionReason: String,// Trừ điểm: lý do/lỗi bị trừ điểm kèm số điểm trừ, không quá 75 chữ
    val needsVerification: Boolean, // Chỗ chưa chắc chắn, phân vân cần người chấm xác minh
    val verificationNote: String,   // Ghi nhận lỗi/phân tích ngắn gọn để người chấm quyết định
    val pageIndex: Int,             // Trang bài thi xuất hiện mục này (0-based)
    val boxXNorm: Float,            // Vị trí gợi ý vẽ khung (0f..1f) ưu tiên vùng trống
    val boxYNorm: Float
) {
    val status: GradeStatus
        get() = when {
            needsVerification -> GradeStatus.PARTIAL_OR_VERIFY
            earnedScore >= maxScore - 0.001 -> GradeStatus.CORRECT
            earnedScore <= 0.001 -> GradeStatus.WRONG
            else -> GradeStatus.PARTIAL_OR_VERIFY
        }

    fun toJson(): JSONObject = JSONObject().apply {
        put("itemId", itemId)
        put("questionTitle", questionTitle)
        put("earnedScore", earnedScore)
        put("maxScore", maxScore)
        put("comment", comment)
        put("deductionReason", deductionReason)
        put("needsVerification", needsVerification)
        put("verificationNote", verificationNote)
        put("pageIndex", pageIndex)
        put("boxXNorm", boxXNorm.toDouble())
        put("boxYNorm", boxYNorm.toDouble())
    }

    companion object {
        fun fromJson(obj: JSONObject): ItemEvaluation = ItemEvaluation(
            itemId = obj.optString("itemId", "C1"),
            questionTitle = obj.optString("questionTitle", "Câu 1"),
            earnedScore = obj.optDouble("earnedScore", 0.0),
            maxScore = obj.optDouble("maxScore", 1.0),
            comment = obj.optString("comment", ""),
            deductionReason = obj.optString("deductionReason", "Không trừ điểm"),
            needsVerification = obj.optBoolean("needsVerification", false),
            verificationNote = obj.optString("verificationNote", ""),
            pageIndex = obj.optInt("pageIndex", 0),
            boxXNorm = obj.optDouble("boxXNorm", 0.55).toFloat(),
            boxYNorm = obj.optDouble("boxYNorm", 0.25).toFloat()
        )
    }
}

/**
 * Kết quả chấm toàn bài của 1 Sinh viên
 */
data class ExamGradingResult(
    val mssv: String,
    val fullName: String,
    val totalEarnedScore: Double,
    val totalMaxScore: Double,
    val modelUsed: String,
    val gradedAtTimestamp: Long,
    val itemEvaluations: List<ItemEvaluation>,
    val technicalLog: String // Nhật ký chấm thi đầy đủ thông tin, quá trình xử lý, chi tiết kỹ thuật
) {
    fun toJson(): JSONObject = JSONObject().apply {
        put("mssv", mssv)
        put("fullName", fullName)
        put("totalEarnedScore", totalEarnedScore)
        put("totalMaxScore", totalMaxScore)
        put("modelUsed", modelUsed)
        put("gradedAtTimestamp", gradedAtTimestamp)
        put("technicalLog", technicalLog)
        val arr = JSONArray()
        itemEvaluations.forEach { arr.put(it.toJson()) }
        put("itemEvaluations", arr)
    }

    companion object {
        fun fromJson(obj: JSONObject): ExamGradingResult {
            val arr = obj.optJSONArray("itemEvaluations") ?: JSONArray()
            val list = mutableListOf<ItemEvaluation>()
            for (i in 0 until arr.length()) {
                arr.optJSONObject(i)?.let { list.add(ItemEvaluation.fromJson(it)) }
            }
            return ExamGradingResult(
                mssv = obj.optString("mssv", ""),
                fullName = obj.optString("fullName", ""),
                totalEarnedScore = obj.optDouble("totalEarnedScore", 0.0),
                totalMaxScore = obj.optDouble("totalMaxScore", 10.0),
                modelUsed = obj.optString("modelUsed", ""),
                gradedAtTimestamp = obj.optLong("gradedAtTimestamp", System.currentTimeMillis()),
                itemEvaluations = list,
                technicalLog = obj.optString("technicalLog", "")
            )
        }
    }
}

/**
 * Sinh viên trong danh sách lớp
 */
data class StudentRecord(
    val mssv: String,
    val fullName: String,
    val className: String = "",
    val originalImagePaths: List<String> = emptyList(),
    val gradedImagePaths: List<String> = emptyList(),
    val gradingResult: ExamGradingResult? = null
) {
    val isGraded: Boolean
        get() = gradingResult != null

    val hasOriginalImages: Boolean
        get() = originalImagePaths.isNotEmpty()

    fun toJson(): JSONObject = JSONObject().apply {
        put("mssv", mssv)
        put("fullName", fullName)
        put("className", className)
        gradingResult?.let { put("gradingResult", it.toJson()) }
    }

    companion object {
        fun fromJson(
            obj: JSONObject,
            originalPaths: List<String>,
            gradedPaths: List<String>
        ): StudentRecord {
            val resObj = obj.optJSONObject("gradingResult")
            return StudentRecord(
                mssv = obj.optString("mssv", ""),
                fullName = obj.optString("fullName", ""),
                className = obj.optString("className", ""),
                originalImagePaths = originalPaths,
                gradedImagePaths = gradedPaths,
                gradingResult = resObj?.let { ExamGradingResult.fromJson(it) }
            )
        }
    }
}

enum class LogCategory(val emoji: String) {
    INFO("💡"),
    SUCCESS("✅"),
    WARNING("⚠️"),
    ERROR("❌"),
    AI("🤖"),
    CAMERA("📸"),
    EXPORT("📊"),
    STORAGE("🗂️")
}

data class ActivityLogEntry(
    val id: String,
    val timestamp: Long,
    val category: LogCategory,
    val message: String,
    val technicalDetail: String = ""
) {
    fun toJson(): JSONObject = JSONObject().apply {
        put("id", id)
        put("timestamp", timestamp)
        put("category", category.name)
        put("message", message)
        put("technicalDetail", technicalDetail)
    }

    companion object {
        fun fromJson(obj: JSONObject): ActivityLogEntry = ActivityLogEntry(
            id = obj.optString("id", System.nanoTime().toString()),
            timestamp = obj.optLong("timestamp", System.currentTimeMillis()),
            category = runCatching {
                LogCategory.valueOf(obj.optString("category", "INFO"))
            }.getOrDefault(LogCategory.INFO),
            message = obj.optString("message", ""),
            technicalDetail = obj.optString("technicalDetail", "")
        )
    }
}
