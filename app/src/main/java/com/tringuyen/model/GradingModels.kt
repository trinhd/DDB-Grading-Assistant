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
    STATISTICS("Thống kê"),
    ABOUT("Giới thiệu")
}

enum class GradeStatus {
    CORRECT,          // Green (#10B981): Đúng hoàn toàn (earned == maxScore)
    PARTIAL_OR_VERIFY,// Orange (#F59E0B): Có sai hoặc còn phân vân cần người chấm xác minh
    WRONG             // Red (#EF4444): Sai hoàn toàn (earned == 0.0 && !needsVerification)
}

/**
 * Tiêu chí chấm điểm nguyên tử (Atomic Rubric Criterion - bước nhảy 0.25đ hoặc 0.5đ)
 * Giúp cắt bỏ 60%–80% văn bản thừa và biến tác vụ chấm thi tự luận thành kiểm tra checklist nhất quán.
 */
data class AtomicCriterion(
    val cId: String,
    val points: Double,
    val requirement: String,
    val acceptedVariants: List<String> = emptyList(),
    val deductionRule: String = ""
) {
    fun toJson(): JSONObject = JSONObject().apply {
        put("c_id", cId)
        put("points", points)
        put("requirement", requirement)
        val arr = JSONArray()
        acceptedVariants.forEach { arr.put(it) }
        put("accepted_variants", arr)
        put("deduction_rule", deductionRule)
    }

    companion object {
        fun fromJson(obj: JSONObject, fallbackId: String = "C1_1"): AtomicCriterion {
            val variantsArr = obj.optJSONArray("accepted_variants") ?: JSONArray()
            val variants = mutableListOf<String>()
            for (i in 0 until variantsArr.length()) {
                val v = variantsArr.optString(i).trim()
                if (v.isNotBlank()) variants.add(v)
            }
            return AtomicCriterion(
                cId = obj.optString("c_id", obj.optString("cId", fallbackId)).ifBlank { fallbackId },
                points = obj.optDouble("points", 0.25).coerceAtLeast(0.25),
                requirement = obj.optString("requirement", ""),
                acceptedVariants = variants,
                deductionRule = obj.optString("deduction_rule", obj.optString("deductionRule", ""))
            )
        }
    }
}

/**
 * Mục chấm (Câu hỏi hoặc từng Ý trong câu nếu có ghi trong đáp án),
 * tích hợp danh sách tiêu chí nguyên tử (atomicCriteria) để nén token tối đa khi gửi prompt chấm bài.
 */
data class RubricItem(
    val id: String,
    val questionTitle: String,
    val maxScore: Double,
    val expectedAnswer: String,
    val gradingGuide: String, // Cách chấm điểm: trừ điểm, châm chước, lưu ý
    val toleranceNotes: String,
    val atomicCriteria: List<AtomicCriterion> = emptyList(),
    val rawAtomicJson: String = "" // Lưu nguyên bản JSON mục chấm nếu nhập từ file Atomic Rubric JSON có sẵn
) {
    fun toJson(): JSONObject = JSONObject().apply {
        put("id", id)
        put("questionTitle", questionTitle)
        put("maxScore", maxScore)
        put("expectedAnswer", expectedAnswer)
        put("gradingGuide", gradingGuide)
        put("toleranceNotes", toleranceNotes)
        if (rawAtomicJson.isNotBlank()) {
            put("rawAtomicJson", rawAtomicJson)
        }
        val cArr = JSONArray()
        atomicCriteria.forEach { cArr.put(it.toJson()) }
        put("atomicCriteria", cArr)
    }

    /**
     * Bản JSON nén cô đọng (Atomic Rubric JSON) chỉ chứa các tiêu chí nguyên tử và quy tắc trừ điểm cốt lõi,
     * dùng để đặt vào phần đầu bất biến (Prefix Stability) khi chấm hàng loạt, cắt giảm 60%-80% token thừa.
     */
    fun toCompactAtomicRubricJson(): JSONObject {
        if (rawAtomicJson.isNotBlank()) {
            runCatching { return JSONObject(rawAtomicJson) }
        }
        return JSONObject().apply {
            put("q_id", id)
            put("title", questionTitle.take(110))
            put("max_score", maxScore)
            val cArr = JSONArray()
            if (atomicCriteria.isNotEmpty()) {
                atomicCriteria.forEach { cArr.put(it.toJson()) }
            } else {
                cArr.put(
                    JSONObject().apply {
                        put("c_id", "${id}_1")
                        put("points", maxScore)
                        put("requirement", expectedAnswer.take(240))
                        put("accepted_variants", JSONArray().put(toleranceNotes.take(140)))
                        put("deduction_rule", gradingGuide.take(200))
                    }
                )
            }
            put("criteria", cArr)
        }
    }

    companion object {
        fun fromJson(obj: JSONObject): RubricItem {
            val id = obj.optString("id", obj.optString("q_id", "C1"))
            val cArr = obj.optJSONArray("atomicCriteria") ?: obj.optJSONArray("criteria") ?: JSONArray()
            val criteriaList = mutableListOf<AtomicCriterion>()
            for (i in 0 until cArr.length()) {
                cArr.optJSONObject(i)?.let {
                    criteriaList.add(AtomicCriterion.fromJson(it, "${id}_${i + 1}"))
                }
            }
            return RubricItem(
                id = id,
                questionTitle = obj.optString("questionTitle", obj.optString("title", "Câu 1")),
                maxScore = obj.optDouble("maxScore", obj.optDouble("max_score", 1.0)),
                expectedAnswer = obj.optString("expectedAnswer", ""),
                gradingGuide = obj.optString("gradingGuide", ""),
                toleranceNotes = obj.optString("toleranceNotes", ""),
                atomicCriteria = criteriaList,
                rawAtomicJson = obj.optString("rawAtomicJson", "")
            )
        }
    }
}

/**
 * Đáp án đã phân tích và cố định (Pha 1: Nén đáp án 1 lần thành Atomic Rubric JSON)
 */
data class AnswerKeyAnalysis(
    val sourceFileName: String,
    val sourceFormat: String,
    val analyzedAtTimestamp: Long,
    val rawContent: String,
    val courseName: String,
    val totalScore: Double,
    val generalInstructions: String,
    val items: List<RubricItem>,
    val gradingStep: Double = 0.25,
    val inputTokens: Int = 0,
    val outputTokens: Int = 0,
    val cachedInputTokens: Int = 0,
    val directAtomicRubricJson: String = "" // Lưu nguyên bản tài liệu Atomic Rubric JSON nếu nhập trực tiếp file .json
) {
    val totalTokens: Int
        get() = inputTokens + outputTokens

    val totalAtomicCriteriaCount: Int
        get() = items.sumOf { it.atomicCriteria.size.coerceAtLeast(1) }

    val isPrebuiltAtomicJson: Boolean
        get() = directAtomicRubricJson.isNotBlank() || sourceFormat.equals("JSON", ignoreCase = true)

    fun toCompactAtomicRubricDocumentJson(): JSONObject {
        if (directAtomicRubricJson.isNotBlank()) {
            runCatching { return JSONObject(directAtomicRubricJson) }
        }
        return JSONObject().apply {
            put("course", courseName)
            put("total_score", totalScore)
            put("grading_step", gradingStep)
            put("general_rules", generalInstructions.take(360))
            val qArr = JSONArray()
            items.forEach { qArr.put(it.toCompactAtomicRubricJson()) }
            put("questions", qArr)
        }
    }

    fun toJson(): JSONObject = JSONObject().apply {
        put("sourceFileName", sourceFileName)
        put("sourceFormat", sourceFormat)
        put("analyzedAtTimestamp", analyzedAtTimestamp)
        put("rawContent", rawContent)
        put("courseName", courseName)
        put("totalScore", totalScore)
        put("generalInstructions", generalInstructions)
        put("gradingStep", gradingStep)
        put("inputTokens", inputTokens)
        put("outputTokens", outputTokens)
        put("cachedInputTokens", cachedInputTokens)
        if (directAtomicRubricJson.isNotBlank()) {
            put("directAtomicRubricJson", directAtomicRubricJson)
        }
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
                items = list,
                gradingStep = obj.optDouble("gradingStep", 0.25).coerceAtLeast(0.05),
                inputTokens = obj.optInt("inputTokens", 0).coerceAtLeast(0),
                outputTokens = obj.optInt("outputTokens", 0).coerceAtLeast(0),
                cachedInputTokens = obj.optInt("cachedInputTokens", 0).coerceAtLeast(0),
                directAtomicRubricJson = obj.optString("directAtomicRubricJson", "")
            )
        }
    }
}

/**
 * Kết quả chấm của từng Mục chấm trên bài thi của 1 Sinh viên.
 * Tuân thủ cơ chế "Bằng chứng trước - Điểm sau" (studentEvidence -> deductionReason -> comment -> earnedScore).
 */
data class ItemEvaluation(
    val itemId: String,
    val questionTitle: String,
    val studentEvidence: String = "", // Bằng chứng trích dẫn nguyên văn từ bài làm của sinh viên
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
        put("studentEvidence", studentEvidence)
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
            studentEvidence = obj.optString("studentEvidence", ""),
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
    val technicalLog: String, // Nhật ký chấm thi đầy đủ thông tin, quá trình xử lý, chi tiết kỹ thuật
    val inputTokens: Int = 0,
    val outputTokens: Int = 0,
    val cachedInputTokens: Int = 0,
    val extractedOcrTranscript: String = "" // Lưu bản nhận diện chữ viết tay để có thể tái sử dụng khi cần
) {
    val totalTokens: Int
        get() = inputTokens + outputTokens

    fun toJson(): JSONObject = JSONObject().apply {
        put("mssv", mssv)
        put("fullName", fullName)
        put("totalEarnedScore", totalEarnedScore)
        put("totalMaxScore", totalMaxScore)
        put("modelUsed", modelUsed)
        put("gradedAtTimestamp", gradedAtTimestamp)
        put("technicalLog", technicalLog)
        put("inputTokens", inputTokens)
        put("outputTokens", outputTokens)
        put("cachedInputTokens", cachedInputTokens)
        put("extractedOcrTranscript", extractedOcrTranscript)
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
                technicalLog = obj.optString("technicalLog", ""),
                inputTokens = obj.optInt("inputTokens", 0).coerceAtLeast(0),
                outputTokens = obj.optInt("outputTokens", 0).coerceAtLeast(0),
                cachedInputTokens = obj.optInt("cachedInputTokens", 0).coerceAtLeast(0),
                extractedOcrTranscript = obj.optString("extractedOcrTranscript", "")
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
    val gradingResult: ExamGradingResult? = null,
    val cachedOcrTranscript: String = "" // Lưu lại văn bản OCR bài làm đã nhận diện từ lần chấm trước
) {
    val isGraded: Boolean
        get() = gradingResult != null

    val hasOriginalImages: Boolean
        get() = originalImagePaths.isNotEmpty()

    fun toJson(): JSONObject = JSONObject().apply {
        put("mssv", mssv)
        put("fullName", fullName)
        put("className", className)
        put("cachedOcrTranscript", cachedOcrTranscript)
        gradingResult?.let { put("gradingResult", it.toJson()) }
    }

    companion object {
        fun fromJson(
            obj: JSONObject,
            originalPaths: List<String>,
            gradedPaths: List<String>
        ): StudentRecord {
            val resObj = obj.optJSONObject("gradingResult")
            val parsedRes = resObj?.let { ExamGradingResult.fromJson(it) }
            val savedTranscript = obj.optString("cachedOcrTranscript", "")
                .ifBlank { parsedRes?.extractedOcrTranscript.orEmpty() }
            return StudentRecord(
                mssv = obj.optString("mssv", ""),
                fullName = obj.optString("fullName", ""),
                className = obj.optString("className", ""),
                originalImagePaths = originalPaths,
                gradedImagePaths = gradedPaths,
                gradingResult = parsedRes,
                cachedOcrTranscript = savedTranscript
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
