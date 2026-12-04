package com.tringuyen.data

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.util.Base64
import com.tringuyen.BuildConfig
import com.tringuyen.model.AnswerKeyAnalysis
import com.tringuyen.model.AtomicCriterion
import com.tringuyen.model.ExamGradingResult
import com.tringuyen.model.ItemEvaluation
import com.tringuyen.model.RubricItem
import com.tringuyen.model.StudentRecord
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONArray
import org.json.JSONObject
import java.io.ByteArrayOutputStream
import java.io.File
import java.util.concurrent.TimeUnit
import kotlin.math.roundToInt

/**
 * Kết nối trực tiếp tới Google Gemini Cloud Server bằng chuỗi API Key người dùng nhập
 * hoặc từ BuildConfig.GEMINI_API_KEY, áp dụng bộ kỹ thuật tối ưu Token & Khóa độ nhất quán:
 *
 * 1. Pha 1 (Nén đáp án 1 lần -> Atomic Rubric JSON):
 *    Phân rã đáp án thành các tiêu chí nguyên tử (bước nhảy 0.25đ hoặc 0.5đ), loại bỏ 60%-80% văn bản thừa.
 * 2. Pha 2 (Chiến lược gọi API tiết kiệm Token tối đa):
 *    - Stateless calls (Phi trạng thái, không dùng Chat Session).
 *    - Prefix Stability (Bất biến phần đầu): Đặt System Instruction + Atomic Rubric JSON + Few-shot Calibration
 *      cố định ở đầu (không chèn MSSV, tên SV, hay timestamp vào phần đầu) để tận dụng tối đa Context Caching.
 *    - Tái sử dụng bản nhận diện OCR (cachedOcrTranscript) làm ngữ cảnh bổ trợ khi chấm lại.
 * 3. Pha 3 (Kỹ thuật khóa độ nhất quán):
 *    - Structured Outputs (responseSchema) với thứ tự trường "Bằng chứng trước - Điểm sau"
 *      (studentEvidence -> deductionReason -> comment -> needsVerification -> verificationNote -> earnedScore).
 *    - Khóa tham số sinh temperature = 0.0.
 *    - Ứng dụng Kotlin tự làm tròn theo bước điểm 0.25đ (gradingStep) và tự cộng tổng điểm.
 */
class GeminiCloudService {

    data class TokenUsageMetrics(
        val inputTokens: Int,
        val outputTokens: Int,
        val cachedInputTokens: Int
    )

    private val httpClient = OkHttpClient.Builder()
        .connectTimeout(45, TimeUnit.SECONDS)
        .readTimeout(90, TimeUnit.SECONDS)
        .writeTimeout(60, TimeUnit.SECONDS)
        .build()

    private val jsonMediaType = "application/json; charset=utf-8".toMediaType()

    fun resolveEffectiveApiKey(userEnteredKey: String): String {
        val cleaned = userEnteredKey.trim()
        if (cleaned.isNotBlank() && cleaned != "MY_GEMINI_API_KEY") {
            return cleaned
        }
        val buildConfigKey = runCatching { BuildConfig.GEMINI_API_KEY.trim() }.getOrDefault("")
        if (buildConfigKey.isNotBlank() && buildConfigKey != "MY_GEMINI_API_KEY") {
            return buildConfigKey
        }
        return ""
    }

    /**
     * Quét tất cả các mô hình Gemini có hỗ trợ generateContent từ Google AI Cloud Server
     */
    suspend fun scanAvailableModels(apiKeyInput: String): Result<List<String>> = withContext(Dispatchers.IO) {
        val effectiveKey = resolveEffectiveApiKey(apiKeyInput)
        if (effectiveKey.isBlank()) {
            return@withContext Result.failure(
                IllegalArgumentException("Vui lòng nhập chuỗi Gemini API Key vào khung cài đặt hoặc cấu hình trong Secrets Panel trước khi quét mô hình.")
            )
        }

        runCatching {
            val url = "https://generativelanguage.googleapis.com/v1beta/models?key=$effectiveKey&pageSize=100"
            val request = Request.Builder()
                .url(url)
                .get()
                .build()

            httpClient.newCall(request).execute().use { response ->
                val bodyStr = response.body?.string().orEmpty()
                if (!response.isSuccessful) {
                    val errDetail = runCatching {
                        JSONObject(bodyStr).optJSONObject("error")?.optString("message")
                    }.getOrNull() ?: "HTTP ${response.code}: $bodyStr"
                    throw IllegalStateException("Không thể kết nối máy chủ Gemini: $errDetail")
                }

                val root = JSONObject(bodyStr)
                val modelsArr = root.optJSONArray("models") ?: JSONArray()
                val usableModels = mutableListOf<String>()

                for (i in 0 until modelsArr.length()) {
                    val mObj = modelsArr.optJSONObject(i) ?: continue
                    val rawName = mObj.optString("name", "").removePrefix("models/")
                    val methods = mObj.optJSONArray("supportedGenerationMethods") ?: JSONArray()
                    var supportsGenerate = false
                    for (j in 0 until methods.length()) {
                        if (methods.optString(j) == "generateContent") {
                            supportsGenerate = true
                            break
                        }
                    }
                    if (supportsGenerate && rawName.startsWith("gemini", ignoreCase = true)) {
                        usableModels.add(rawName)
                    }
                }

                // Sắp xếp ưu tiên các dòng gemini-2.5, gemini-2.0, gemini-1.5 lên đầu
                val sorted = usableModels.distinct().sortedWith(
                    compareByDescending<String> { it.contains("2.5") }
                        .thenByDescending { it.contains("2.0") }
                        .thenByDescending { it.contains("flash") }
                        .thenBy { it }
                )

                if (sorted.isEmpty()) {
                    throw IllegalStateException("API Key hợp lệ nhưng không tìm thấy mô hình Gemini hỗ trợ generateContent.")
                }
                sorted
            }
        }
    }

    /**
     * Pha 1 (Bước 1): Nén đáp án 1 lần thành "Atomic Rubric JSON" (Barem nguyên tử với bước nhảy 0.25đ).
     * Phân rã từng câu hỏi (Câu 1a, 1b, 1c, 2a, 2b...) thành các tiêu chí nguyên tử nhỏ nhất (atomicCriteria),
     * loại bỏ văn bản thừa và khóa temperature = 0.0.
     */
    suspend fun analyzeAnswerKeyWithAi(
        apiKeyInput: String,
        modelName: String,
        fileName: String,
        format: String,
        rawText: String,
        pdfBase64: String? = null,
        renderedBitmaps: List<Bitmap> = emptyList(),
        userNotes: String = ""
    ): Result<AnswerKeyAnalysis> = withContext(Dispatchers.IO) {
        // Nếu tập tin là Atomic Rubric JSON có sẵn (ví dụ CSDLPT_CK_25-26_HK2_DA_FULLFULL.json),
        // nạp trực tiếp nguyên bản 100% mà không tốn Token gọi AI
        DocumentImportParser.tryParseAtomicRubricJson(fileName, rawText)?.let { prebuiltAtomic ->
            return@withContext Result.success(prebuiltAtomic)
        }

        val effectiveKey = resolveEffectiveApiKey(apiKeyInput)
        if (effectiveKey.isBlank()) {
            return@withContext runCatching {
                parseAnswerKeyStructuredLocally(fileName, format, rawText)
            }
        }

        runCatching {
            val cleanModel = modelName.removePrefix("models/").ifBlank { "gemini-2.5-flash" }
            val url = "https://generativelanguage.googleapis.com/v1beta/models/$cleanModel:generateContent?key=$effectiveKey"

            val systemPrompt = """
                Bạn là Chuyên gia khảo thí và Giảng viên môn Cơ sở dữ liệu phân tán (Distributed Database Systems).
                Nhiệm vụ của bạn là thực hiện PHA 1: NÉN ĐÁP ÁN THÀNH ATOMIC RUBRIC JSON (Barem nguyên tử, bước nhảy 0.25đ) từ tài liệu ĐÁP ÁN & BAREM được cung cấp.
                
                Yêu cầu bắt buộc:
                1. Nếu trong một câu lớn (ví dụ "Câu 1 (5 điểm)", "Câu 2 (5 điểm)") có các ý nhỏ a), b), c)... có điểm riêng (ví dụ "a) (1đ)", "b) (1đ)", "c) (3đ)"), BẮT BUỘC phải tách riêng từng ý thành các mục độc lập: "Câu 1a", "Câu 1b", "Câu 1c", "Câu 2a", "Câu 2b"...
                2. Cố định chính xác điểm tối đa (maxScore) của từng câu/ý.
                3. PHÂN RÃ NGUYÊN TỬ (Atomic Criteria): Với mỗi câu/ý, hãy chia nhỏ thang điểm thành danh sách `atomicCriteria` có bước điểm 0.25đ, 0.5đ hoặc 1.0đ sao cho tổng `points` của các `atomicCriteria` bằng đúng `maxScore` của câu/ý đó.
                   Mỗi tiêu chí nguyên tử gồm:
                   - `c_id`: Mã tiêu chí ngắn gọn (ví dụ "C1a_1", "C1a_2", "C1b_1", "C2b_2")
                   - `points`: Số điểm của tiêu chí nguyên tử (bội số của 0.25, ví dụ 0.25, 0.5, 0.75, 1.0)
                   - `requirement`: Yêu cầu cốt lõi ngắn gọn, cô đọng (bỏ lời dẫn rườm rà)
                   - `accepted_variants`: Danh sách các cách viết/ký hiệu tương đương được chấp nhận trọn điểm (ví dụ ký hiệu đại số quan hệ, cây truy vấn, Trigger/Procedure tương đương)
                   - `deduction_rule`: Quy tắc trừ điểm cụ thể của tiêu chí đó (ví dụ "Thiếu kiểm tra 3 điều kiện phân mảnh trừ 0.75đ", "Viết bằng CHECK thay vì TRIGGER/PROCEDURE chỉ đạt tối đa 1.0đ cho toàn câu 2b")
                4. Lưu ý dặn dò thêm từ giảng viên: "${userNotes.ifBlank { "Chấm sát bản chất CSDL phân tán." }}"
                5. Trả về đúng định dạng JSON theo schema đã quy định.
            """.trimIndent()

            val partsArray = JSONArray()
            partsArray.put(JSONObject().put("text", systemPrompt))

            if (rawText.isNotBlank()) {
                partsArray.put(JSONObject().put("text", "NỘI DUNG TÀI LIỆU ĐÁP ÁN ($fileName - $format):\n$rawText"))
            }

            if (!pdfBase64.isNullOrBlank()) {
                partsArray.put(
                    JSONObject().put(
                        "inline_data",
                        JSONObject()
                            .put("mime_type", "application/pdf")
                            .put("data", pdfBase64)
                    )
                )
            } else if (renderedBitmaps.isNotEmpty()) {
                renderedBitmaps.take(10).forEach { bmp ->
                    val b64 = encodeBitmapToBase64(bmp, maxDim = 1400)
                    partsArray.put(
                        JSONObject().put(
                            "inline_data",
                            JSONObject()
                                .put("mime_type", "image/jpeg")
                                .put("data", b64)
                        )
                    )
                }
            }

            val payload = JSONObject().apply {
                put("contents", JSONArray().put(JSONObject().put("parts", partsArray)))
                put(
                    "generationConfig",
                    JSONObject()
                        .put("responseMimeType", "application/json")
                        .put("temperature", 0.0)
                        .put("responseSchema", buildAnswerKeyResponseSchema())
                )
            }

            val request = Request.Builder()
                .url(url)
                .post(payload.toString().toRequestBody(jsonMediaType))
                .build()

            httpClient.newCall(request).execute().use { response ->
                val bodyStr = response.body?.string().orEmpty()
                if (!response.isSuccessful) {
                    val errMsg = runCatching {
                        JSONObject(bodyStr).optJSONObject("error")?.optString("message")
                    }.getOrNull() ?: "HTTP ${response.code}"
                    throw IllegalStateException("Lỗi gọi Gemini phân tích đáp án: $errMsg")
                }

                val jsonText = extractCandidateText(bodyStr)
                val parsedObj = JSONObject(cleanJsonFence(jsonText))
                val gradingStep = parsedObj.optDouble("gradingStep", 0.25).let {
                    if (it in 0.05..1.0) it else 0.25
                }
                val itemsArr = parsedObj.optJSONArray("items") ?: JSONArray()
                val rubricItems = mutableListOf<RubricItem>()
                for (i in 0 until itemsArr.length()) {
                    val itemObj = itemsArr.optJSONObject(i) ?: continue
                    val rawId = itemObj.optString("id", "Câu ${i + 1}").trim().ifBlank { "Câu ${i + 1}" }
                    val rawTitle = itemObj.optString("questionTitle", rawId).trim().ifBlank { rawId }
                    val maxScore = quantizeToStep(itemObj.optDouble("maxScore", 1.0).coerceAtLeast(0.25), gradingStep)

                    val criteriaArr = itemObj.optJSONArray("atomicCriteria") ?: JSONArray()
                    val parsedCriteria = mutableListOf<AtomicCriterion>()
                    for (cIdx in 0 until criteriaArr.length()) {
                        val cObj = criteriaArr.optJSONObject(cIdx) ?: continue
                        parsedCriteria.add(
                            AtomicCriterion.fromJson(cObj, fallbackId = "${rawId.replace(" ", "")}_${cIdx + 1}")
                        )
                    }
                    val finalCriteria = if (parsedCriteria.isNotEmpty()) {
                        parsedCriteria
                    } else {
                        synthesizeAtomicCriteria(
                            itemId = rawId,
                            maxScore = maxScore,
                            expectedAnswer = itemObj.optString("expectedAnswer", ""),
                            gradingGuide = itemObj.optString("gradingGuide", ""),
                            toleranceNotes = itemObj.optString("toleranceNotes", "")
                        )
                    }

                    rubricItems.add(
                        RubricItem(
                            id = rawId,
                            questionTitle = rawTitle,
                            maxScore = maxScore,
                            expectedAnswer = itemObj.optString("expectedAnswer", ""),
                            gradingGuide = itemObj.optString("gradingGuide", ""),
                            toleranceNotes = itemObj.optString("toleranceNotes", ""),
                            atomicCriteria = finalCriteria
                        )
                    )
                }

                if (rubricItems.isEmpty()) {
                    throw IllegalStateException("Mô hình AI không trích xuất được câu hỏi nào từ tài liệu.")
                }

                val tokenUsage = extractTokenUsage(bodyStr)
                val total = rubricItems.sumOf { it.maxScore }.let { if (it > 0) it else parsedObj.optDouble("totalScore", 10.0) }
                AnswerKeyAnalysis(
                    sourceFileName = fileName,
                    sourceFormat = format,
                    analyzedAtTimestamp = System.currentTimeMillis(),
                    rawContent = rawText,
                    courseName = parsedObj.optString("courseName", "Cơ sở dữ liệu phân tán"),
                    totalScore = total,
                    generalInstructions = parsedObj.optString("generalInstructions", ""),
                    items = rubricItems,
                    gradingStep = gradingStep,
                    inputTokens = tokenUsage.inputTokens,
                    outputTokens = tokenUsage.outputTokens,
                    cachedInputTokens = tokenUsage.cachedInputTokens
                )
            }
        }
    }

    /**
     * Phân tích cấu trúc đáp án cục bộ (hỗ trợ tách Câu 1, Câu 2 và các ý nhỏ a), b), c)... kèm tạo Atomic Criteria 0.25đ)
     */
    fun parseAnswerKeyStructuredLocally(
        fileName: String,
        format: String,
        rawText: String
    ): AnswerKeyAnalysis {
        DocumentImportParser.tryParseAtomicRubricJson(fileName, rawText)?.let { prebuiltAtomic ->
            return prebuiltAtomic
        }
        val normalized = rawText.replace("\r\n", "\n")
        val questionSplitRegex = Regex("(?=\\n\\s*(?:\\[?Câu|Câu hỏi|Bài|Question)\\s*\\d+)", RegexOption.IGNORE_CASE)
        val majorBlocks = normalized.split(questionSplitRegex)
            .map { it.trim() }
            .filter { it.isNotBlank() }

        val extractedItems = mutableListOf<RubricItem>()
        val majorNumRegex = Regex("^(?:\\[?Câu|Câu hỏi|Bài|Question)\\s*(\\d+)([a-zA-Z])?(?:\\s*\\((\\d+(?:[.,]\\d+)?)\\s*(?:điểm|đ)\\))?", RegexOption.IGNORE_CASE)
        val subPartSplitRegex = Regex("(?=\\n\\s*([a-fA-F])\\)\\s+)")
        val subHeaderRegex = Regex("^([a-fA-F])\\)\\s*(.+)")
        val scoreInTextRegex = Regex("\\((\\d+(?:[.,]\\d+)?)\\s*(?:điểm|đ)\\)", RegexOption.IGNORE_CASE)

        for (block in majorBlocks) {
            val firstLine = block.lines().firstOrNull()?.trim().orEmpty()
            val majorMatch = majorNumRegex.find(firstLine) ?: continue
            val qNum = majorMatch.groupValues[1]
            val inlineSub = majorMatch.groupValues[2]

            val subBlocks = block.split(subPartSplitRegex).map { it.trim() }.filter { it.isNotBlank() }
            val subMatches = subBlocks.filter { subHeaderRegex.containsMatchIn(it.lines().firstOrNull()?.trim().orEmpty()) }

            if (inlineSub.isBlank() && subMatches.isNotEmpty()) {
                for (subBlock in subMatches) {
                    val lines = subBlock.lines().map { it.trim() }.filter { it.isNotBlank() }
                    val subFirst = lines.firstOrNull().orEmpty()
                    val sm = subHeaderRegex.find(subFirst) ?: continue
                    val letter = sm.groupValues[1].lowercase()
                    val titleBody = sm.groupValues[2].replace(scoreInTextRegex, "").trim()
                    val scoreMatch = scoreInTextRegex.find(subFirst) ?: scoreInTextRegex.find(subBlock)
                    val score = quantizeToStep(
                        scoreMatch?.groupValues?.get(1)?.replace(',', '.')?.toDoubleOrNull() ?: 1.0,
                        0.25
                    )
                    val itemCode = "Câu ${qNum}${letter}"
                    val answerLines = lines.drop(1).filter { !it.contains("Cách chấm", true) && !it.startsWith("-") }
                    val guideLines = lines.drop(1).filter { it.contains("Cách chấm", true) || it.startsWith("-") || it.contains("Lưu ý", true) }
                    val expectedStr = answerLines.joinToString("\n").ifBlank { subBlock }
                    val guideStr = guideLines.joinToString("\n").ifBlank { "Chấm theo đúng barem đáp án $itemCode." }
                    val toleranceStr = "Châm chước trình bày viết tay nếu đúng bản chất CSDL phân tán."

                    extractedItems.add(
                        RubricItem(
                            id = itemCode,
                            questionTitle = "$itemCode: ${titleBody.take(90).ifBlank { "Ý $letter của Câu $qNum" }}",
                            maxScore = score,
                            expectedAnswer = expectedStr,
                            gradingGuide = guideStr,
                            toleranceNotes = toleranceStr,
                            atomicCriteria = synthesizeAtomicCriteria(itemCode, score, expectedStr, guideStr, toleranceStr)
                        )
                    )
                }
            } else {
                val lines = block.lines().map { it.trim() }.filter { it.isNotBlank() }
                val scoreMatch = scoreInTextRegex.find(firstLine) ?: scoreInTextRegex.find(block)
                val score = quantizeToStep(
                    scoreMatch?.groupValues?.get(1)?.replace(',', '.')?.toDoubleOrNull() ?: 2.0,
                    0.25
                )
                val label = if (inlineSub.isNotBlank()) "Câu ${qNum}${inlineSub.lowercase()}" else "Câu $qNum"
                val cleanHeader = firstLine.replace(scoreInTextRegex, "").trim()
                val answerLines = lines.drop(1).filter { !it.contains("Cách chấm", true) && !it.contains("trừ điểm", true) }
                val guideLines = lines.drop(1).filter { it.contains("Cách chấm", true) || it.contains("trừ điểm", true) || it.contains("Lưu ý", true) }
                val expectedStr = answerLines.joinToString("\n").ifBlank { block }
                val guideStr = guideLines.joinToString("\n").ifBlank { "Chấm theo đúng các ý trong đáp án; trừ điểm tương ứng với các bước thiếu hoặc sai." }
                val toleranceStr = "Châm chước nếu sinh viên diễn đạt hoặc ký hiệu tương đương đúng bản chất."

                extractedItems.add(
                    RubricItem(
                        id = label,
                        questionTitle = cleanHeader.take(95).ifBlank { label },
                        maxScore = score,
                        expectedAnswer = expectedStr,
                        gradingGuide = guideStr,
                        toleranceNotes = toleranceStr,
                        atomicCriteria = synthesizeAtomicCriteria(label, score, expectedStr, guideStr, toleranceStr)
                    )
                )
            }
        }

        if (extractedItems.isEmpty()) {
            val fallbackExpected = rawText.take(1500)
            val fallbackGuide = "Chấm sát theo nội dung đáp án"
            val fallbackTolerance = "Châm chước trình bày"
            val fallbackItem = RubricItem(
                id = "Câu 1",
                questionTitle = "Câu 1: Nội dung đáp án từ $fileName",
                maxScore = 10.0,
                expectedAnswer = fallbackExpected,
                gradingGuide = fallbackGuide,
                toleranceNotes = fallbackTolerance,
                atomicCriteria = synthesizeAtomicCriteria("Câu 1", 10.0, fallbackExpected, fallbackGuide, fallbackTolerance)
            )
            return AnswerKeyAnalysis(
                sourceFileName = fileName,
                sourceFormat = format,
                analyzedAtTimestamp = System.currentTimeMillis(),
                rawContent = rawText,
                courseName = "Cơ sở dữ liệu phân tán",
                totalScore = 10.0,
                generalInstructions = "Đã phân tích cấu trúc đáp án nguyên tử từ tập tin $fileName ($format).",
                items = listOf(fallbackItem),
                gradingStep = 0.25
            )
        }

        return AnswerKeyAnalysis(
            sourceFileName = fileName,
            sourceFormat = format,
            analyzedAtTimestamp = System.currentTimeMillis(),
            rawContent = rawText,
            courseName = "Cơ sở dữ liệu phân tán",
            totalScore = extractedItems.sumOf { it.maxScore },
            generalInstructions = "Phân tích đáp án hoàn tất với ${extractedItems.size} câu hỏi/ý chấm và ${extractedItems.sumOf { it.atomicCriteria.size }} tiêu chí nguyên tử cố định.",
            items = extractedItems,
            gradingStep = 0.25
        )
    }

    /**
     * Tự động phân rã một mục chấm thành các tiêu chí nguyên tử (bước nhảy 0.25đ / 0.5đ) từ văn bản hướng dẫn chấm.
     */
    private fun synthesizeAtomicCriteria(
        itemId: String,
        maxScore: Double,
        expectedAnswer: String,
        gradingGuide: String,
        toleranceNotes: String
    ): List<AtomicCriterion> {
        val cleanPrefix = itemId.replace(Regex("\\s+"), "")
        val bulletLines = (gradingGuide.lines() + expectedAnswer.lines())
            .map { it.trim().removePrefix("-").removePrefix("•").removePrefix("+").trim() }
            .filter { it.length >= 10 }
            .distinct()
            .take(4)

        if (bulletLines.size <= 1) {
            return listOf(
                AtomicCriterion(
                    cId = "${cleanPrefix}_1",
                    points = maxScore,
                    requirement = expectedAnswer.take(220).ifBlank { "Đáp ứng đầy đủ yêu cầu của $itemId" },
                    acceptedVariants = listOf(toleranceNotes.take(120).ifBlank { "Ký hiệu đại số quan hệ hoặc SQL tương đương" }),
                    deductionRule = gradingGuide.take(180).ifBlank { "Trừ điểm theo bước 0.25đ cho mỗi ý thiếu hoặc sai" }
                )
            )
        }

        val count = bulletLines.size
        val basePoints = quantizeToStep((maxScore / count).coerceAtLeast(0.25), 0.25)
        val result = mutableListOf<AtomicCriterion>()
        var allocated = 0.0

        bulletLines.forEachIndexed { idx, line ->
            val pts = if (idx == count - 1) {
                quantizeToStep((maxScore - allocated).coerceAtLeast(0.25), 0.25)
            } else {
                val p = basePoints.coerceAtMost((maxScore - allocated - 0.25 * (count - 1 - idx)).coerceAtLeast(0.25))
                quantizeToStep(p, 0.25)
            }
            allocated += pts
            result.add(
                AtomicCriterion(
                    cId = "${cleanPrefix}_${idx + 1}",
                    points = pts,
                    requirement = line.take(180),
                    acceptedVariants = listOf(toleranceNotes.take(100).ifBlank { "Diễn đạt/ký hiệu tương đương đúng bản chất" }),
                    deductionRule = gradingGuide.take(160).ifBlank { "Sai hoặc thiếu ý này trừ ${pts}đ (hoặc từng phần 0.25đ)" }
                )
            )
        }
        return result
    }

    /**
     * Pha 2 & Pha 3 (Bước 4): Chấm bài thi tự luận của 1 Sinh viên với bộ kỹ thuật tối ưu Token & Khóa độ nhất quán:
     * - Stateless request (Phi trạng thái).
     * - Prefix Stability (Bất biến phần đầu):
     *   + `system_instruction` chứa: Quy tắc chấm cố định + Atomic Rubric JSON đã nén + Few-shot Calibration (2 ví dụ mẫu môn CSDLPT) + Lưu ý giảng viên.
     *   + TUYỆT ĐỐI KHÔNG chứa MSSV, Họ tên, số trang hay timestamp ở phần đầu để luôn trúng Implicit Context Cache của Gemini.
     * - Phần cuối `contents` mới đưa thông tin bài làm của sinh viên (kèm bản OCR đã lưu từ lần trước nếu có + ảnh bài làm).
     * - Ép `responseSchema` với thứ tự trường: `studentEvidence` (Bằng chứng trước) -> `deductionReason` -> `comment` -> `needsVerification` -> `verificationNote` -> `earnedScore` (Điểm sau).
     * - Khóa `temperature = 0.0`.
     * - App Kotlin tự kiểm tra ràng buộc điểm theo bước `gradingStep = 0.25` và tự cộng tổng điểm.
     */
    suspend fun gradeStudentExamWithAi(
        apiKeyInput: String,
        modelName: String,
        student: StudentRecord,
        answerKey: AnswerKeyAnalysis,
        userGradingNotes: String
    ): Result<ExamGradingResult> = withContext(Dispatchers.IO) {
        val startTime = System.currentTimeMillis()
        val effectiveKey = resolveEffectiveApiKey(apiKeyInput)

        if (student.originalImagePaths.isEmpty()) {
            return@withContext Result.failure(
                IllegalStateException("Sinh viên ${student.mssv} (${student.fullName}) chưa có ảnh bài làm trong thư mục AnhGocBaiLam/${student.mssv}.")
            )
        }

        if (effectiveKey.isBlank()) {
            return@withContext Result.failure(
                IllegalArgumentException("Chưa có Gemini API Key. Vui lòng nhập chuỗi Gemini API Key vào phần Cài đặt trước khi bấm Chấm bài.")
            )
        }

        runCatching {
            val cleanModel = modelName.removePrefix("models/").ifBlank { "gemini-2.5-flash" }
            val url = "https://generativelanguage.googleapis.com/v1beta/models/$cleanModel:generateContent?key=$effectiveKey"

            // 1. TẠO PHẦN ĐẦU BẤT BIẾN (INVARIANT PREFIX) CHO SYSTEM INSTRUCTION ĐỂ TỐI ĐA HÓA CONTEXT CACHING
            // Tuyệt đối không đưa MSSV, tên sinh viên, số thứ tự bài hay timestamp vào khối này!
            val compactAtomicRubricJson = answerKey.toCompactAtomicRubricDocumentJson().toString(2)
            val invariantSystemPrefix = buildInvariantGradingSystemInstruction(
                answerKey = answerKey,
                compactAtomicRubricJson = compactAtomicRubricJson,
                userGradingNotes = userGradingNotes
            )

            // 2. PHẦN CUỐI BIẾN THIÊN (CHỈ CHỨA BÀI LÀM CỦA SINH VIÊN ĐANG CHẤM)
            val userPartsArray = JSONArray()
            val studentSubmissionHeader = buildString {
                appendLine("=== BÀI LÀM CỦA SINH VIÊN CẦN CHẤM ===")
                appendLine("- MSSV: ${student.mssv}")
                appendLine("- Họ và tên: ${student.fullName}")
                appendLine("- Tổng số trang ảnh bài làm: ${student.originalImagePaths.size} trang (pageIndex từ 0 đến ${student.originalImagePaths.size - 1}).")
                if (student.cachedOcrTranscript.isNotBlank()) {
                    appendLine("- Bản nhận diện chữ viết tay đã lưu từ lần quét trước (dùng để đối chiếu nhanh cùng ảnh):")
                    appendLine(student.cachedOcrTranscript.take(1800))
                }
            }
            userPartsArray.put(JSONObject().put("text", studentSubmissionHeader))

            val imageTechDetails = mutableListOf<String>()
            student.originalImagePaths.forEachIndexed { idx, path ->
                val file = File(path)
                if (file.exists()) {
                    val bmp = BitmapFactory.decodeFile(path)
                    if (bmp != null) {
                        val b64 = encodeBitmapToBase64(bmp, maxDim = 1560)
                        imageTechDetails.add("Trang ${idx + 1}: ${file.name} (${bmp.width}x${bmp.height}px, Base64=${b64.length / 1024}KB)")
                        userPartsArray.put(
                            JSONObject().put("text", "Ảnh trang bài thi thứ ${idx + 1} (pageIndex = $idx):")
                        )
                        userPartsArray.put(
                            JSONObject().put(
                                "inline_data",
                                JSONObject()
                                    .put("mime_type", "image/jpeg")
                                    .put("data", b64)
                            )
                        )
                    }
                }
            }

            val payload = JSONObject().apply {
                put(
                    "system_instruction",
                    JSONObject().put(
                        "parts",
                        JSONArray().put(JSONObject().put("text", invariantSystemPrefix))
                    )
                )
                put(
                    "contents",
                    JSONArray().put(
                        JSONObject()
                            .put("role", "user")
                            .put("parts", userPartsArray)
                    )
                )
                put(
                    "generationConfig",
                    JSONObject()
                        .put("responseMimeType", "application/json")
                        .put("temperature", 0.0)
                        .put("responseSchema", buildExamGradingResponseSchema())
                )
            }

            val request = Request.Builder()
                .url(url)
                .post(payload.toString().toRequestBody(jsonMediaType))
                .build()

            httpClient.newCall(request).execute().use { response ->
                val elapsedMs = System.currentTimeMillis() - startTime
                val bodyStr = response.body?.string().orEmpty()
                if (!response.isSuccessful) {
                    val errMsg = runCatching {
                        JSONObject(bodyStr).optJSONObject("error")?.optString("message")
                    }.getOrNull() ?: "HTTP ${response.code}: $bodyStr"
                    throw IllegalStateException("Lỗi AI chấm bài SV ${student.mssv}: $errMsg")
                }

                val candidateText = extractCandidateText(bodyStr)
                val jsonObj = JSONObject(cleanJsonFence(candidateText))
                val evalsArr = jsonObj.optJSONArray("itemEvaluations") ?: JSONArray()
                val step = answerKey.gradingStep.let { if (it in 0.05..1.0) it else 0.25 }

                val parsedMap = mutableMapOf<String, ItemEvaluation>()
                for (i in 0 until evalsArr.length()) {
                    val eObj = evalsArr.optJSONObject(i) ?: continue
                    val id = eObj.optString("itemId", "").trim()
                    val rawEvidence = trimToMaxWords(eObj.optString("studentEvidence", ""), 65)
                    val rawComment = trimToMaxWords(eObj.optString("comment", "Đã chấm theo barem nguyên tử."), 75)
                    val rawDeduct = trimToMaxWords(
                        eObj.optString("deductionReason", "Không trừ điểm (0đ)").ifBlank { "Không trừ điểm (0đ)" },
                        75
                    )
                    val eval = ItemEvaluation(
                        itemId = id.ifBlank { "C${i + 1}" },
                        questionTitle = eObj.optString("questionTitle", "Câu ${i + 1}"),
                        studentEvidence = rawEvidence,
                        earnedScore = quantizeToStep(eObj.optDouble("earnedScore", 0.0).coerceAtLeast(0.0), step),
                        maxScore = eObj.optDouble("maxScore", 1.0).coerceAtLeast(0.25),
                        comment = rawComment,
                        deductionReason = rawDeduct,
                        needsVerification = eObj.optBoolean("needsVerification", false),
                        verificationNote = trimToMaxWords(eObj.optString("verificationNote", ""), 50),
                        pageIndex = eObj.optInt("pageIndex", 0).coerceIn(0, (student.originalImagePaths.size - 1).coerceAtLeast(0)),
                        boxXNorm = eObj.optDouble("boxXNorm", 0.52).toFloat().coerceIn(0.04f, 0.72f),
                        boxYNorm = eObj.optDouble("boxYNorm", 0.18 + i * 0.15).toFloat().coerceIn(0.12f, 0.86f)
                    )
                    parsedMap[eval.itemId] = eval
                }

                // 3. CODE ỨNG DỤNG KOTLIN TỰ KIỂM TRA RÀNG BUỘC BƯỚC ĐIỂM 0.25Đ VÀ TỰ CỘNG TỔNG ĐIỂM
                val finalEvaluations = answerKey.items.mapIndexed { idx, rubric ->
                    val matched = parsedMap[rubric.id]
                        ?: parsedMap.entries.firstOrNull { it.key.equals(rubric.id, ignoreCase = true) }?.value
                        ?: parsedMap.values.elementAtOrNull(idx)
                    if (matched != null) {
                        val clampedAndSteppedScore = quantizeToStep(
                            matched.earnedScore.coerceIn(0.0, rubric.maxScore),
                            step
                        ).coerceIn(0.0, rubric.maxScore)
                        matched.copy(
                            itemId = rubric.id,
                            questionTitle = rubric.questionTitle,
                            earnedScore = clampedAndSteppedScore,
                            maxScore = rubric.maxScore
                        )
                    } else {
                        ItemEvaluation(
                            itemId = rubric.id,
                            questionTitle = rubric.questionTitle,
                            studentEvidence = "Không tìm thấy bài làm của mục này trên các trang ảnh.",
                            earnedScore = 0.0,
                            maxScore = rubric.maxScore,
                            comment = "Không tìm thấy phần trả lời của sinh viên cho mục này trên ảnh bài thi.",
                            deductionReason = "-${rubric.maxScore}đ: Bỏ trống hoặc không có bài làm.",
                            needsVerification = true,
                            verificationNote = "Cần người chấm kiểm tra xem SV có viết ở mặt sau hoặc trang khác không.",
                            pageIndex = 0,
                            boxXNorm = 0.52f,
                            boxYNorm = (0.18f + idx * 0.15f).coerceIn(0.14f, 0.85f)
                        )
                    }
                }

                // Ứng dụng tự cộng tổng điểm từ các mục chấm (không phụ thuộc vào điểm tổng do AI tự cộng)
                val totalEarned = quantizeToStep(
                    finalEvaluations.sumOf { it.earnedScore }.coerceIn(0.0, answerKey.totalScore),
                    step
                )

                val tokenUsage = extractTokenUsage(bodyStr)
                val totalTokensUsed = tokenUsage.inputTokens + tokenUsage.outputTokens

                val ocrSummary = jsonObj.optString("ocrSummary", "")
                val techNotes = jsonObj.optString("technicalNotes", "")
                val combinedTranscript = buildString {
                    if (ocrSummary.isNotBlank()) appendLine(ocrSummary)
                    finalEvaluations.forEach { ev ->
                        if (ev.studentEvidence.isNotBlank()) {
                            appendLine("[${ev.itemId}] ${ev.studentEvidence}")
                        }
                    }
                }.trim()

                val rawAnswerChars = answerKey.rawContent.length.coerceAtLeast(1)
                val atomicChars = compactAtomicRubricJson.length
                val savedRatioPercent = ((1.0 - (atomicChars.toDouble() / rawAnswerChars.toDouble())) * 100.0)
                    .roundToInt()
                    .coerceIn(0, 88)

                val technicalLog = buildString {
                    appendLine("==================================================================")
                    appendLine("NHẬT KÝ KỸ THUẬT CHẤM THI TỰ LUẬN - DDB GRADING ASSISTANT")
                    appendLine("==================================================================")
                    appendLine("Thời gian chấm : ${java.text.SimpleDateFormat("yyyy-MM-dd HH:mm:ss.SSS", java.util.Locale.getDefault()).format(java.util.Date())}")
                    appendLine("Sinh viên      : ${student.mssv} - ${student.fullName}")
                    appendLine("Mô hình AI     : $cleanModel (temperature = 0.0 | Stateless)")
                    appendLine("Thời gian xử lý: ${elapsedMs}ms (HTTP ${response.code})")
                    appendLine("Token sử dụng  : Input = ${tokenUsage.inputTokens} (Trúng Cache = ${tokenUsage.cachedInputTokens}) | Output = ${tokenUsage.outputTokens} | Tổng = $totalTokensUsed")
                    appendLine("Nén Atomic JSON: ${answerKey.items.size} câu/ý (${answerKey.totalAtomicCriteriaCount} tiêu chí nguyên tử, bước điểm ${step}đ, nén giảm ~$savedRatioPercent% văn bản gốc)")
                    appendLine("Kỹ thuật khóa  : Prefix Stability + Evidence-First Schema + Few-shot Calibration + App tự cộng tổng điểm")
                    appendLine("Lưu ý người dùng: ${userGradingNotes.ifBlank { "(Không có)" }}")
                    appendLine("------------------------------------------------------------------")
                    appendLine("1. THÔNG TIN ẢNH ĐẦU VÀO (AnhGocBaiLam/${student.mssv}):")
                    imageTechDetails.forEach { appendLine("   - $it") }
                    appendLine("------------------------------------------------------------------")
                    appendLine("2. KẾT QUẢ NHẬN DIỆN CHỮ VIẾT TAY (OCR & BẰNG CHỨNG TRÍCH DẪN):")
                    appendLine("   ${ocrSummary.ifBlank { "Đã trích xuất bằng chứng trực tiếp trên từng mục chấm." }}")
                    appendLine("------------------------------------------------------------------")
                    appendLine("3. CHI TIẾT CHẤM TỪNG MỤC (BẰNG CHỨNG TRƯỚC -> ĐIỂM SAU):")
                    finalEvaluations.forEach { ev ->
                        appendLine("   * [${ev.itemId}] ${ev.questionTitle}")
                        appendLine("     - Bằng chứng : ${ev.studentEvidence.ifBlank { "(Không trích xuất được chữ rõ ràng)" }}")
                        appendLine("     - Trừ điểm   : ${ev.deductionReason}")
                        appendLine("     - Nhận xét   : ${ev.comment}")
                        appendLine("     - Điểm chốt  : ${ev.earnedScore} / ${ev.maxScore} (Trạng thái: ${ev.status})")
                        if (ev.needsVerification) {
                            appendLine("     - [!] CẦN XÁC MINH: ${ev.verificationNote}")
                        }
                        appendLine("     - Vị trí vẽ  : Trang ${ev.pageIndex + 1} (x=${ev.boxXNorm}, y=${ev.boxYNorm})")
                    }
                    appendLine("------------------------------------------------------------------")
                    appendLine("4. GHI CHÚ KỸ THUẬT TỪ MÔ HÌNH AI:")
                    appendLine("   $techNotes")
                    appendLine("==================================================================")
                    appendLine("TỔNG ĐIỂM BÀI THI (DO APP TỰ CỘNG THEO BƯỚC ${step}Đ): $totalEarned / ${answerKey.totalScore}")
                    appendLine("==================================================================")
                }

                ExamGradingResult(
                    mssv = student.mssv,
                    fullName = student.fullName,
                    totalEarnedScore = totalEarned,
                    totalMaxScore = answerKey.totalScore,
                    modelUsed = cleanModel,
                    gradedAtTimestamp = System.currentTimeMillis(),
                    itemEvaluations = finalEvaluations,
                    technicalLog = technicalLog,
                    inputTokens = tokenUsage.inputTokens,
                    outputTokens = tokenUsage.outputTokens,
                    cachedInputTokens = tokenUsage.cachedInputTokens,
                    extractedOcrTranscript = combinedTranscript
                )
            }
        }
    }

    /**
     * Xây dựng phần đầu bất biến (Prefix Stability) cho `system_instruction`:
     * 1. Quy tắc chấm cố định
     * 2. Atomic Rubric JSON cố định
     * 3. Few-shot Calibration (2 ví dụ mẫu neo độ khắt khe môn CSDL phân tán)
     * 4. Lưu ý cố định của giảng viên
     * Tuyệt đối KHÔNG chứa MSSV, tên sinh viên, số trang hay timestamp để đảm bảo 100% Prefix Stability cho Context Caching.
     */
    private fun buildInvariantGradingSystemInstruction(
        answerKey: AnswerKeyAnalysis,
        compactAtomicRubricJson: String,
        userGradingNotes: String
    ): String {
        val itemIdsOrder = answerKey.items.joinToString(", ") { it.id }
        return """
            === 1. SYSTEM INSTRUCTION: QUY TẮC CHẤM CỐ ĐỊNH (STATELESS & EVIDENCE-FIRST) ===
            Bạn là Hệ thống AI Khảo thí Chấm thi Tự luận môn "${answerKey.courseName}" (DDB Grading Assistant).
            Nguyên tắc chấm bắt buộc:
            - Chấm độc lập theo đúng danh sách ${answerKey.items.size} mục chấm cố định: [$itemIdsOrder].
            - Bước điểm nguyên tử (grading_step): ${answerKey.gradingStep} điểm (mọi mức điểm thành phần và điểm mục chấm phải là bội số của ${answerKey.gradingStep}).
            - Nếu Atomic Rubric JSON có cấu trúc `context_compact` (lược đồ `schema`, phân mảnh `fragments`, định vị `sites`) và `grading_items` (gồm `reference` và `rules` với `knockout_zero`, `unit_penalties`, `tiered_penalties`, `strict_notes`), BẮT BUỘC áp dụng chính xác chế độ trừ điểm (`deductive_clamped_per_item`):
              + Kiểm tra `knockout_zero` trước: nếu bài làm vi phạm điều kiện điểm liệt của mục đó thì cho 0.0đ mục đó và nêu rõ mã lỗi.
              + Đếm số lỗi cụ thể trên bài làm, tra cứu đúng mã lỗi trong `unit_penalties` (trừ theo từng lỗi `deduct_per_err` hoặc mức cố định `deduct`) và `tiered_penalties` (tra khung `range` số lỗi để lấy mức `deduct` hoặc `set_item_zero`), cộng tổng điểm trừ rồi lấy `max_score - tổng_điểm_trừ` (không âm).
              + Tuân thủ nghiêm ngặt các `strict_notes` (ví dụ ký hiệu `≤`, `∧`, thứ tự kết trên cây truy vấn, thuộc tính kết mảnh dọc A và B).
            - TUÂN THỦ CƠ CHẾ "BẰNG CHỨNG TRƯỚC - ĐIỂM SAU" (Evidence-First):
              + Bước A (`studentEvidence`): Đọc chữ viết tay trên ảnh, trích dẫn ngắn gọn nguyên văn biểu thức đại số quan hệ, câu lệnh SQL/Trigger, đồ thị truy vấn hoặc lập luận mà sinh viên đã viết ở mục đó.
              + Bước B (`deductionReason`): Đối chiếu bằng chứng vừa trích dẫn với từng quy tắc/tiêu chí (`code` / `c_id`) trong Atomic Rubric để chỉ rõ mã lỗi/ý thiếu và mức điểm bị trừ (ví dụ "-0.25đ [Q1b_OPS]: Viết '<=' thay vì '≤'" hoặc "Không trừ điểm (0đ)" nếu đạt toàn bộ tiêu chí). Không quá 75 chữ.
              + Bước C (`comment`): Tóm tắt nhận xét ngắn gọn, khách quan (không quá 75 chữ).
              + Bước D (`needsVerification` & `verificationNote`): Nếu chữ viết tay quá xấu/tẩy xóa mờ không rõ ký hiệu (σ, π, ⋈, ⋉, ≤, ∧) hoặc cách giải khác lạ còn phân vân, BẮT BUỘC đặt `needsVerification = true` và ghi rõ điểm phân vân vào `verificationNote` để Giảng viên quyết định.
              + Bước E (`earnedScore`): Chốt số điểm đạt được của mục đó dựa trên bằng chứng và mức trừ điểm ở trên (không vượt quá `maxScore`). Không cần tính tổng điểm toàn bài vì ứng dụng Android sẽ tự cộng tổng điểm.

            === 2. ATOMIC RUBRIC JSON CỐ ĐỊNH (BAREM NGUYÊN TỬ) ===
            $compactAtomicRubricJson

            === 3. FEW-SHOT CALIBRATION (NEO ĐỘ KHẮT KHE MÔN CSDL PHÂN TÁN) ===
            [Ví dụ mẫu 1 - Cách viết tương đương vẫn đạt trọn điểm]:
            - Tình huống: Ở câu tối ưu hóa truy vấn phân tán hoặc rút gọn phân mảnh ngang (Câu 1b/1c), sinh viên dùng ký hiệu phép nửa kết (⋉ / SEMIJOIN) hoặc đẩy phép chọn σ và phép chiếu π xuống từng mảnh trước khi hợp (∪) với thứ tự biểu thức hơi khác đáp án nhưng tương đương hoàn toàn về mặt đại số quan hệ và chi phí truyền thông.
            - Xử lý chuẩn:
              + `studentEvidence`: "SV viết Q_i = π_...(σ_...(SINHVIEN_i ⋈ DANGKY_i)) rồi lấy hợp Q1 ∪ Q2 ∪ Q3, dùng nửa kết ⋉ để giảm dữ liệu truyền giữa các site."
              + `deductionReason`: "Không trừ điểm (0đ) - Ký hiệu đại số quan hệ tương đương bản chất đáp án."
              + `earnedScore`: Đạt 100% điểm tối đa của tiêu chí đó.

            [Ví dụ mẫu 2 - Sai lỗi điển hình bị trừ đúng mức quy định trong Barem]:
            - Tình huống: Ở câu phân mảnh (Câu 2a) sinh viên viết đúng biểu thức phân mảnh dọc/ngang dẫn xuất nhưng quên chứng minh 3 tính chất đúng đắn (Đầy đủ, Tái tạo, Tách biệt); hoặc ở câu ràng buộc toàn vẹn phân tán (Câu 2b) sinh viên chỉ viết ràng buộc `CHECK` cục bộ mà không dùng `TRIGGER`/`PROCEDURE` xét tính phân tán giữa các mảnh.
            - Xử lý chuẩn:
              + `studentEvidence`: "Câu 2a chỉ ghi biểu thức π và ⋉, không có phần chứng minh 3 điều kiện. Câu 2b viết ALTER TABLE ADD CONSTRAINT CHECK (...)."
              + `deductionReason`: "Câu 2a: -0.75đ do thiếu kiểm tra 3 tính chất phân mảnh. Câu 2b: -1.0đ do dùng CHECK thay vì Trigger/Procedure phân tán (tối đa 1.0đ)."
              + `earnedScore`: Trừ chính xác theo `deduction_rule` của từng `c_id`, không chấm cảm tính.

            === 4. LƯU Ý & DẶN DÒ CỐ ĐỊNH CỦA GIẢNG VIÊN ===
            ${userGradingNotes.ifBlank { "Chấm công tâm, bám sát các tiêu chí nguyên tử trong Atomic Rubric JSON." }}
        """.trimIndent()
    }

    /**
     * Schema JSON ép đầu ra cho Pha 1 (Phân tích & Nén Đáp án thành Atomic Rubric JSON)
     */
    private fun buildAnswerKeyResponseSchema(): JSONObject {
        val criterionSchema = JSONObject().apply {
            put("type", "OBJECT")
            put(
                "properties",
                JSONObject().apply {
                    put("c_id", JSONObject().put("type", "STRING"))
                    put("points", JSONObject().put("type", "NUMBER"))
                    put("requirement", JSONObject().put("type", "STRING"))
                    put(
                        "accepted_variants",
                        JSONObject()
                            .put("type", "ARRAY")
                            .put("items", JSONObject().put("type", "STRING"))
                    )
                    put("deduction_rule", JSONObject().put("type", "STRING"))
                }
            )
            put("required", JSONArray().put("c_id").put("points").put("requirement").put("deduction_rule"))
        }

        val rubricItemSchema = JSONObject().apply {
            put("type", "OBJECT")
            put(
                "properties",
                JSONObject().apply {
                    put("id", JSONObject().put("type", "STRING"))
                    put("questionTitle", JSONObject().put("type", "STRING"))
                    put("maxScore", JSONObject().put("type", "NUMBER"))
                    put("expectedAnswer", JSONObject().put("type", "STRING"))
                    put("gradingGuide", JSONObject().put("type", "STRING"))
                    put("toleranceNotes", JSONObject().put("type", "STRING"))
                    put(
                        "atomicCriteria",
                        JSONObject()
                            .put("type", "ARRAY")
                            .put("items", criterionSchema)
                    )
                }
            )
            put(
                "required",
                JSONArray()
                    .put("id")
                    .put("questionTitle")
                    .put("maxScore")
                    .put("expectedAnswer")
                    .put("gradingGuide")
                    .put("toleranceNotes")
                    .put("atomicCriteria")
            )
        }

        return JSONObject().apply {
            put("type", "OBJECT")
            put(
                "properties",
                JSONObject().apply {
                    put("courseName", JSONObject().put("type", "STRING"))
                    put("totalScore", JSONObject().put("type", "NUMBER"))
                    put("gradingStep", JSONObject().put("type", "NUMBER"))
                    put("generalInstructions", JSONObject().put("type", "STRING"))
                    put(
                        "items",
                        JSONObject()
                            .put("type", "ARRAY")
                            .put("items", rubricItemSchema)
                    )
                }
            )
            put(
                "required",
                JSONArray()
                    .put("courseName")
                    .put("totalScore")
                    .put("gradingStep")
                    .put("generalInstructions")
                    .put("items")
            )
        }
    }

    /**
     * Schema JSON ép đầu ra cho Pha 2 & 3 (Chấm bài thi) theo đúng thứ tự tuần tự "Bằng chứng trước - Điểm sau":
     * `itemId` -> `questionTitle` -> `studentEvidence` -> `deductionReason` -> `comment` ->
     * `needsVerification` -> `verificationNote` -> `earnedScore` -> `maxScore` -> `pageIndex` -> `boxXNorm` -> `boxYNorm`
     */
    private fun buildExamGradingResponseSchema(): JSONObject {
        val evalItemSchema = JSONObject().apply {
            put("type", "OBJECT")
            put(
                "properties",
                JSONObject().apply {
                    put("itemId", JSONObject().put("type", "STRING"))
                    put("questionTitle", JSONObject().put("type", "STRING"))
                    put("studentEvidence", JSONObject().put("type", "STRING"))
                    put("deductionReason", JSONObject().put("type", "STRING"))
                    put("comment", JSONObject().put("type", "STRING"))
                    put("needsVerification", JSONObject().put("type", "BOOLEAN"))
                    put("verificationNote", JSONObject().put("type", "STRING"))
                    put("earnedScore", JSONObject().put("type", "NUMBER"))
                    put("maxScore", JSONObject().put("type", "NUMBER"))
                    put("pageIndex", JSONObject().put("type", "INTEGER"))
                    put("boxXNorm", JSONObject().put("type", "NUMBER"))
                    put("boxYNorm", JSONObject().put("type", "NUMBER"))
                }
            )
            put(
                "propertyOrdering",
                JSONArray()
                    .put("itemId")
                    .put("questionTitle")
                    .put("studentEvidence")
                    .put("deductionReason")
                    .put("comment")
                    .put("needsVerification")
                    .put("verificationNote")
                    .put("earnedScore")
                    .put("maxScore")
                    .put("pageIndex")
                    .put("boxXNorm")
                    .put("boxYNorm")
            )
            put(
                "required",
                JSONArray()
                    .put("itemId")
                    .put("questionTitle")
                    .put("studentEvidence")
                    .put("deductionReason")
                    .put("comment")
                    .put("needsVerification")
                    .put("verificationNote")
                    .put("earnedScore")
                    .put("maxScore")
                    .put("pageIndex")
                    .put("boxXNorm")
                    .put("boxYNorm")
            )
        }

        return JSONObject().apply {
            put("type", "OBJECT")
            put(
                "properties",
                JSONObject().apply {
                    put("ocrSummary", JSONObject().put("type", "STRING"))
                    put(
                        "itemEvaluations",
                        JSONObject()
                            .put("type", "ARRAY")
                            .put("items", evalItemSchema)
                    )
                    put("technicalNotes", JSONObject().put("type", "STRING"))
                }
            )
            put(
                "propertyOrdering",
                JSONArray()
                    .put("ocrSummary")
                    .put("itemEvaluations")
                    .put("technicalNotes")
            )
            put(
                "required",
                JSONArray()
                    .put("ocrSummary")
                    .put("itemEvaluations")
                    .put("technicalNotes")
            )
        }
    }

    /**
     * Làm tròn điểm về bội số gần nhất của bước điểm nguyên tử (ví dụ 0.25đ).
     */
    private fun quantizeToStep(score: Double, step: Double = 0.25): Double {
        val safeStep = if (step > 0.0) step else 0.25
        val steps = (score / safeStep).roundToInt()
        return (Math.round(steps * safeStep * 100.0) / 100.0).coerceAtLeast(0.0)
    }

    /**
     * Đọc thông tin usageMetadata (Input tokens, Output tokens và Cached Input tokens) trả về từ Gemini API.
     */
    private fun extractTokenUsage(responseBody: String): TokenUsageMetrics {
        val root = runCatching { JSONObject(responseBody) }.getOrNull() ?: return TokenUsageMetrics(0, 0, 0)
        val usage = root.optJSONObject("usageMetadata") ?: return TokenUsageMetrics(0, 0, 0)
        val promptTokens = usage.optInt("promptTokenCount", 0).coerceAtLeast(0)
        val candidateTokens = usage.optInt("candidatesTokenCount", 0).coerceAtLeast(0)
        val thoughtsTokens = usage.optInt("thoughtsTokenCount", 0).coerceAtLeast(0)
        val cachedTokens = usage.optInt("cachedContentTokenCount", 0).coerceAtLeast(0)
        val totalReported = usage.optInt("totalTokenCount", 0).coerceAtLeast(0)
        val combinedOut = candidateTokens + thoughtsTokens
        val outputTokens = if (combinedOut > 0) {
            combinedOut
        } else {
            (totalReported - promptTokens).coerceAtLeast(0)
        }
        return TokenUsageMetrics(
            inputTokens = promptTokens,
            outputTokens = outputTokens,
            cachedInputTokens = cachedTokens
        )
    }

    private fun extractCandidateText(responseBody: String): String {
        val root = JSONObject(responseBody)
        val candidates = root.optJSONArray("candidates")
            ?: throw IllegalStateException("Phản hồi từ Gemini không có candidates: $responseBody")
        if (candidates.length() == 0) {
            throw IllegalStateException("Mô hình Gemini trả về danh sách candidates rỗng.")
        }
        val content = candidates.getJSONObject(0).optJSONObject("content")
            ?: throw IllegalStateException("Candidate không chứa trường content.")
        val parts = content.optJSONArray("parts") ?: JSONArray()
        val sb = StringBuilder()
        for (i in 0 until parts.length()) {
            sb.append(parts.getJSONObject(i).optString("text", ""))
        }
        return sb.toString().trim()
    }

    private fun cleanJsonFence(raw: String): String {
        var s = raw.trim()
        if (s.startsWith("```json", ignoreCase = true)) {
            s = s.removePrefix("```json").removePrefix("```JSON").trim()
        } else if (s.startsWith("```")) {
            s = s.removePrefix("```").trim()
        }
        if (s.endsWith("```")) {
            s = s.removeSuffix("```").trim()
        }
        return s
    }

    private fun encodeBitmapToBase64(bitmap: Bitmap, maxDim: Int = 1500): String {
        val w = bitmap.width
        val h = bitmap.height
        val scaled = if (w > maxDim || h > maxDim) {
            val ratio = minOf(maxDim.toFloat() / w, maxDim.toFloat() / h)
            val nw = (w * ratio).toInt().coerceAtLeast(1)
            val nh = (h * ratio).toInt().coerceAtLeast(1)
            Bitmap.createScaledBitmap(bitmap, nw, nh, true)
        } else {
            bitmap
        }
        val baos = ByteArrayOutputStream()
        scaled.compress(Bitmap.CompressFormat.JPEG, 85, baos)
        return Base64.encodeToString(baos.toByteArray(), Base64.NO_WRAP)
    }

    /**
     * Giới hạn độ dài Nhận xét và Trừ điểm không quá 75 chữ theo đúng yêu cầu đề bài.
     */
    fun trimToMaxWords(text: String, maxWords: Int = 75): String {
        val words = text.trim().split(Regex("\\s+")).filter { it.isNotBlank() }
        return if (words.size <= maxWords) {
            text.trim()
        } else {
            words.take(maxWords).joinToString(" ") + "..."
        }
    }
}
