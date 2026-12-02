package com.tringuyen.data

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.util.Base64
import com.tringuyen.BuildConfig
import com.tringuyen.model.AnswerKeyAnalysis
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

/**
 * Kết nối trực tiếp tới Google Gemini Cloud Server bằng chuỗi API Key người dùng nhập
 * hoặc từ BuildConfig.GEMINI_API_KEY:
 * 1. Quét danh sách tất cả các mô hình có thể dùng (GET /v1beta/models)
 * 2. Phân tích file Đáp án (DOC/DOCX/PDF/MD/TXT) thành danh sách Mục chấm cố định
 * 3. Chấm bài thi tự luận chữ viết tay môn Cơ sở dữ liệu phân tán theo từng Mục chấm
 */
class GeminiCloudService {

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
     * Bước 1: Phân tích đáp án bằng AI Gemini để cố định các câu hỏi/mục chấm, điểm từng câu,
     * đáp án chuẩn và cách chấm điểm (trừ điểm, châm chước, lưu ý).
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
        val effectiveKey = resolveEffectiveApiKey(apiKeyInput)
        if (effectiveKey.isBlank()) {
            // Nếu người dùng chưa nhập API Key nhưng import file văn bản có cấu trúc rõ ràng,
            // thực hiện phân tích cấu trúc thông minh kết hợp thông báo rõ ràng
            return@withContext runCatching {
                parseAnswerKeyStructuredLocally(fileName, format, rawText)
            }
        }

        runCatching {
            val cleanModel = modelName.removePrefix("models/").ifBlank { "gemini-2.5-flash" }
            val url = "https://generativelanguage.googleapis.com/v1beta/models/$cleanModel:generateContent?key=$effectiveKey"

            val systemPrompt = """
                Bạn là Chuyên gia khảo thí và Giảng viên môn Cơ sở dữ liệu phân tán (Distributed Database Systems).
                Nhiệm vụ của bạn là phân tích tài liệu ĐÁP ÁN & BAREM CHẤM THI được cung cấp để cố định danh sách các Câu hỏi / Ý nhỏ chấm điểm độc lập (ví dụ: Câu 1a, Câu 1b, Câu 1c, Câu 2a, Câu 2b...).
                Yêu cầu bắt buộc:
                1. Nếu trong một câu lớn (ví dụ "Câu 1 (5 điểm)") được chia thành các ý nhỏ a), b), c)... có điểm riêng (ví dụ "a) ... (1đ)", "b) ... (1đ)", "c) ... (3đ)"), BẮT BUỘC phải tách riêng từng ý thành các mục độc lập và đặt tên rõ ràng theo dạng "Câu 1a", "Câu 1b", "Câu 1c", "Câu 2a", "Câu 2b"... (KHÔNG gộp chung cả Câu 1 nếu có ý a, b, c).
                2. Cố định chính xác số điểm tối đa (maxScore) của từng câu/ý (ví dụ Câu 1a: 1.0, Câu 1b: 1.0, Câu 1c: 3.0, Câu 2a: 3.0, Câu 2b: 2.0).
                3. Trích xuất đầy đủ đáp án chuẩn (expectedAnswer), cách chấm điểm & quy tắc trừ điểm chi tiết (gradingGuide), và các lưu ý châm chước (toleranceNotes).
                4. Lưu ý dặn dò thêm từ người chấm: "$userNotes"
                5. Trả về đúng định dạng JSON chuẩn với cấu trúc:
                {
                  "courseName": "Cơ sở dữ liệu phân tán",
                  "totalScore": 10.0,
                  "generalInstructions": "Tóm tắt lược đồ toàn cục, lược đồ phân mảnh, định vị và nguyên tắc chấm chung",
                  "items": [
                    {
                      "id": "Câu 1a",
                      "questionTitle": "Câu 1a: Kiểm tra ngữ nghĩa câu truy vấn Q (đồ thị truy vấn)",
                      "maxScore": 1.0,
                      "expectedAnswer": "Nội dung đáp án chuẩn chi tiết",
                      "gradingGuide": "Quy tắc cho điểm và các mức trừ điểm cụ thể",
                      "toleranceNotes": "Các trường hợp châm chước hoặc lưu ý đặc biệt"
                    }
                  ]
                }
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
                        .put("temperature", 0.15)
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
                val itemsArr = parsedObj.optJSONArray("items") ?: JSONArray()
                val rubricItems = mutableListOf<RubricItem>()
                for (i in 0 until itemsArr.length()) {
                    val itemObj = itemsArr.optJSONObject(i) ?: continue
                    val rawId = itemObj.optString("id", "Câu ${i + 1}").trim()
                    val rawTitle = itemObj.optString("questionTitle", rawId).trim()
                    rubricItems.add(
                        RubricItem(
                            id = rawId.ifBlank { "Câu ${i + 1}" },
                            questionTitle = rawTitle.ifBlank { rawId },
                            maxScore = itemObj.optDouble("maxScore", 1.0),
                            expectedAnswer = itemObj.optString("expectedAnswer", ""),
                            gradingGuide = itemObj.optString("gradingGuide", ""),
                            toleranceNotes = itemObj.optString("toleranceNotes", "")
                        )
                    )
                }

                if (rubricItems.isEmpty()) {
                    throw IllegalStateException("Mô hình AI không trích xuất được câu hỏi nào từ tài liệu.")
                }

                val total = rubricItems.sumOf { it.maxScore }.let { if (it > 0) it else parsedObj.optDouble("totalScore", 10.0) }
                AnswerKeyAnalysis(
                    sourceFileName = fileName,
                    sourceFormat = format,
                    analyzedAtTimestamp = System.currentTimeMillis(),
                    rawContent = rawText,
                    courseName = parsedObj.optString("courseName", "Cơ sở dữ liệu phân tán"),
                    totalScore = total,
                    generalInstructions = parsedObj.optString("generalInstructions", ""),
                    items = rubricItems
                )
            }
        }
    }

    /**
     * Phân tích cấu trúc đáp án cục bộ (hỗ trợ tách Câu 1, Câu 2 và các ý nhỏ a), b), c)... kèm điểm số như (1đ), (3đ), (2.5 điểm))
     */
    fun parseAnswerKeyStructuredLocally(
        fileName: String,
        format: String,
        rawText: String
    ): AnswerKeyAnalysis {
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

            // Kiểm tra xem trong Câu lớn này có các ý nhỏ a), b), c) không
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
                    val score = scoreMatch?.groupValues?.get(1)?.replace(',', '.')?.toDoubleOrNull() ?: 1.0
                    val itemCode = "Câu ${qNum}${letter}"
                    val answerLines = lines.drop(1).filter { !it.contains("Cách chấm", true) && !it.startsWith("-") }
                    val guideLines = lines.drop(1).filter { it.contains("Cách chấm", true) || it.startsWith("-") || it.contains("Lưu ý", true) }

                    extractedItems.add(
                        RubricItem(
                            id = itemCode,
                            questionTitle = "$itemCode: ${titleBody.take(90).ifBlank { "Ý $letter của Câu $qNum" }}",
                            maxScore = score,
                            expectedAnswer = answerLines.joinToString("\n").ifBlank { subBlock },
                            gradingGuide = guideLines.joinToString("\n").ifBlank { "Chấm theo đúng barem đáp án $itemCode." },
                            toleranceNotes = "Châm chước trình bày viết tay nếu đúng bản chất CSDL phân tán."
                        )
                    )
                }
            } else {
                val lines = block.lines().map { it.trim() }.filter { it.isNotBlank() }
                val scoreMatch = scoreInTextRegex.find(firstLine) ?: scoreInTextRegex.find(block)
                val score = scoreMatch?.groupValues?.get(1)?.replace(',', '.')?.toDoubleOrNull() ?: 2.0
                val label = if (inlineSub.isNotBlank()) "Câu ${qNum}${inlineSub.lowercase()}" else "Câu $qNum"
                val cleanHeader = firstLine.replace(scoreInTextRegex, "").trim()
                val answerLines = lines.drop(1).filter { !it.contains("Cách chấm", true) && !it.contains("trừ điểm", true) }
                val guideLines = lines.drop(1).filter { it.contains("Cách chấm", true) || it.contains("trừ điểm", true) || it.contains("Lưu ý", true) }

                extractedItems.add(
                    RubricItem(
                        id = label,
                        questionTitle = cleanHeader.take(95).ifBlank { label },
                        maxScore = score,
                        expectedAnswer = answerLines.joinToString("\n").ifBlank { block },
                        gradingGuide = guideLines.joinToString("\n").ifBlank { "Chấm theo đúng các ý trong đáp án; trừ điểm tương ứng với các bước thiếu hoặc sai." },
                        toleranceNotes = "Châm chước nếu sinh viên diễn đạt hoặc ký hiệu tương đương đúng bản chất."
                    )
                )
            }
        }

        if (extractedItems.isEmpty()) {
            val fallbackItem = RubricItem(
                id = "Câu 1",
                questionTitle = "Câu 1: Nội dung đáp án từ $fileName",
                maxScore = 10.0,
                expectedAnswer = rawText.take(1500),
                gradingGuide = "Chấm sát theo nội dung đáp án",
                toleranceNotes = "Châm chước trình bày"
            )
            return AnswerKeyAnalysis(
                sourceFileName = fileName,
                sourceFormat = format,
                analyzedAtTimestamp = System.currentTimeMillis(),
                rawContent = rawText,
                courseName = "Cơ sở dữ liệu phân tán",
                totalScore = 10.0,
                generalInstructions = "Đã phân tích cấu trúc đáp án từ tập tin $fileName ($format).",
                items = listOf(fallbackItem)
            )
        }

        return AnswerKeyAnalysis(
            sourceFileName = fileName,
            sourceFormat = format,
            analyzedAtTimestamp = System.currentTimeMillis(),
            rawContent = rawText,
            courseName = "Cơ sở dữ liệu phân tán",
            totalScore = extractedItems.sumOf { it.maxScore },
            generalInstructions = "Phân tích đáp án hoàn tất với ${extractedItems.size} câu hỏi/ý chấm cố định.",
            items = extractedItems
        )
    }

    /**
     * Bước 4: Chấm bài thi tự luận của 1 Sinh viên bằng mô hình AI Gemini đã chọn:
     * - Nhận vào các trang ảnh chụp bài làm (dọc hoặc ngang, chữ viết tay xấu/khó đọc)
     * - Bám sát Đáp án, Barem cách chấm và Lưu ý, dặn dò của người dùng
     * - Chỗ nào chưa chắc chắn thì ghi nhận lỗi, phân tích ngắn gọn để Người chấm quyết định (needsVerification = true), không tự ý quyết định
     * - Với mỗi Mục chấm: Điểm (earnedScore/maxScore), Nhận xét (<= 75 chữ), Trừ điểm (lý do/lỗi kèm số điểm trừ, <= 75 chữ)
     * - Trả về nhật ký kỹ thuật chi tiết quá trình xử lý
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

            val rubricJsonStr = JSONArray().apply {
                answerKey.items.forEach { put(it.toJson()) }
            }.toString(2)

            val prompt = """
                Bạn là Hệ thống AI Chấm thi Tự luận môn "${answerKey.courseName}" (DDB Grading Assistant).
                Hãy chấm bài làm viết tay của sinh viên:
                - MSSV: ${student.mssv}
                - Họ và tên: ${student.fullName}
                - Số trang ảnh bài làm: ${student.originalImagePaths.size} trang (đánh số pageIndex từ 0 đến ${student.originalImagePaths.size - 1}).
                
                === ĐÁP ÁN & BAREM CỐ ĐỊNH (${answerKey.items.size} MỤC CHẤM, TỔNG ${answerKey.totalScore} ĐIỂM) ===
                $rubricJsonStr
                
                === HƯỚNG DẪN CHUNG TỪ ĐÁP ÁN ===
                ${answerKey.generalInstructions}
                
                === LƯU Ý, DẶN DÒ ĐẶC BIỆT CỦA NGƯỜI CHẤM ===
                ${userGradingNotes.ifBlank { "Chấm công tâm, bám sát đáp án và barem." }}
                
                === QUY TẮC CHẤM BẮT BUỘC ===
                1. Đọc kỹ chữ viết tay trên tất cả các trang ảnh bài làm (ảnh có thể chụp dọc hoặc ngang, chữ viết tay có thể khó đọc hoặc tẩy xóa).
                2. Chấm đầy đủ TẤT CẢ ${answerKey.items.size} Mục chấm theo đúng thứ tự `itemId` trong Đáp án.
                3. Chỗ nào chữ viết tay quá mờ, gạch xóa không rõ ký hiệu (ví dụ σ, π, ⋉, ⋈), hoặc lập luận lưỡng lự CHƯA CHẮC CHẮN:
                   - Đặt `"needsVerification": true`
                   - Ghi rõ vào `"verificationNote"` phân tích ngắn gọn lỗi/điểm phân vân để Người chấm quyết định, KHÔNG tự ý quyết định.
                4. Với MỖI Mục chấm, trả về:
                   - `"itemId"`: Mã mục chấm khớp với đáp án
                   - `"questionTitle"`: Tên câu/mục chấm
                   - `"earnedScore"`: Số điểm đạt được (từ 0.0 đến maxScore)
                   - `"maxScore"`: Số điểm tối đa của mục chấm đó
                   - `"comment"`: Nhận xét bài làm của SV ở mục này (NGẮN GỌN, KHÔNG QUÁ 75 CHỮ)
                   - `"deductionReason"`: Lý do / các lỗi bị trừ điểm kèm số điểm trừ tương ứng, ví dụ "-0.75đ: Thiếu kiểm tra 3 tính chất phân mảnh" hoặc "Không trừ điểm (0đ)" nếu đúng hoàn toàn (NGẮN GỌN, KHÔNG QUÁ 75 CHỮ)
                   - `"needsVerification"`: true nếu còn phân vân cần người chấm xác minh, false nếu đã rõ ràng
                   - `"verificationNote"`: Ghi chú ngắn gọn chỗ cần người chấm xác minh (để trống nếu needsVerification = false)
                   - `"pageIndex"`: Chỉ số trang bài thi có câu trả lời này (0 đến ${student.originalImagePaths.size - 1})
                   - `"boxXNorm"`: Tọa độ ngang gợi ý (0.05 đến 0.65) ở vùng trống gần câu trả lời để vẽ khung nhận xét không che chữ viết
                   - `"boxYNorm"`: Tọa độ dọc gợi ý (0.15 đến 0.85) tương ứng với vị trí câu trả lời trên trang đó
                5. Trả về kết quả JSON theo đúng cấu trúc:
                {
                  "ocrSummary": "Tóm tắt nội dung chữ viết tay đọc được từ bài làm",
                  "itemEvaluations": [ ... ],
                  "technicalNotes": "Chi tiết quá trình đối sánh đáp án và phân tích từng bước"
                }
            """.trimIndent()

            val partsArray = JSONArray()
            partsArray.put(JSONObject().put("text", prompt))

            val imageTechDetails = mutableListOf<String>()
            student.originalImagePaths.forEachIndexed { idx, path ->
                val file = File(path)
                if (file.exists()) {
                    val bmp = BitmapFactory.decodeFile(path)
                    if (bmp != null) {
                        val b64 = encodeBitmapToBase64(bmp, maxDim = 1560)
                        imageTechDetails.add("Trang ${idx + 1}: ${file.name} (${bmp.width}x${bmp.height}px, Base64=${b64.length / 1024}KB)")
                        partsArray.put(
                            JSONObject().put("text", "Ảnh trang bài thi thứ ${idx + 1} (pageIndex = $idx):")
                        )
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
            }

            val payload = JSONObject().apply {
                put("contents", JSONArray().put(JSONObject().put("parts", partsArray)))
                put(
                    "generationConfig",
                    JSONObject()
                        .put("responseMimeType", "application/json")
                        .put("temperature", 0.1)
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

                val parsedMap = mutableMapOf<String, ItemEvaluation>()
                for (i in 0 until evalsArr.length()) {
                    val eObj = evalsArr.optJSONObject(i) ?: continue
                    val id = eObj.optString("itemId", "")
                    val rawComment = trimToMaxWords(eObj.optString("comment", "Đã chấm theo barem."), 75)
                    val rawDeduct = trimToMaxWords(
                        eObj.optString("deductionReason", "Không trừ điểm").ifBlank { "Không trừ điểm" },
                        75
                    )
                    val eval = ItemEvaluation(
                        itemId = id.ifBlank { "C${i + 1}" },
                        questionTitle = eObj.optString("questionTitle", "Câu ${i + 1}"),
                        earnedScore = eObj.optDouble("earnedScore", 0.0).coerceAtLeast(0.0),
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

                // Đảm bảo khớp 100% với tất cả các mục chấm cố định trong đáp án
                val finalEvaluations = answerKey.items.mapIndexed { idx, rubric ->
                    val matched = parsedMap[rubric.id]
                        ?: parsedMap.values.elementAtOrNull(idx)
                    if (matched != null) {
                        val clampedScore = matched.earnedScore.coerceIn(0.0, rubric.maxScore)
                        matched.copy(
                            itemId = rubric.id,
                            questionTitle = rubric.questionTitle,
                            earnedScore = clampedScore,
                            maxScore = rubric.maxScore
                        )
                    } else {
                        ItemEvaluation(
                            itemId = rubric.id,
                            questionTitle = rubric.questionTitle,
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

                val totalEarned = (Math.round(finalEvaluations.sumOf { it.earnedScore } * 100.0) / 100.0)
                    .coerceIn(0.0, answerKey.totalScore)

                val ocrSummary = jsonObj.optString("ocrSummary", "")
                val techNotes = jsonObj.optString("technicalNotes", "")

                val technicalLog = buildString {
                    appendLine("==================================================================")
                    appendLine("NHẬT KÝ KỸ THUẬT CHẤM THI TỰ LUẬN - DDB GRADING ASSISTANT")
                    appendLine("==================================================================")
                    appendLine("Thời gian chấm : ${java.text.SimpleDateFormat("yyyy-MM-dd HH:mm:ss.SSS", java.util.Locale.getDefault()).format(java.util.Date())}")
                    appendLine("Sinh viên      : ${student.mssv} - ${student.fullName}")
                    appendLine("Mô hình AI     : $cleanModel")
                    appendLine("Thời gian xử lý: ${elapsedMs}ms (HTTP ${response.code})")
                    appendLine("Đáp án sử dụng : ${answerKey.sourceFileName} (${answerKey.items.size} mục chấm)")
                    appendLine("Lưu ý người dùng: ${userGradingNotes.ifBlank { "(Không có)" }}")
                    appendLine("------------------------------------------------------------------")
                    appendLine("1. THÔNG TIN ẢNH ĐẦU VÀO (AnhGocBaiLam/${student.mssv}):")
                    imageTechDetails.forEach { appendLine("   - $it") }
                    appendLine("------------------------------------------------------------------")
                    appendLine("2. KẾT QUẢ NHẬN DIỆN CHỮ VIẾT TAY (OCR & PHÂN TÍCH NGỮ NGHĨA):")
                    appendLine("   ${ocrSummary.ifBlank { "Đã phân tích trực tiếp chữ viết tay đa phương thức." }}")
                    appendLine("------------------------------------------------------------------")
                    appendLine("3. CHI TIẾT CHẤM TỪNG MỤC:")
                    finalEvaluations.forEach { ev ->
                        appendLine("   * [${ev.itemId}] ${ev.questionTitle}")
                        appendLine("     - Điểm số    : ${ev.earnedScore} / ${ev.maxScore} (Trạng thái: ${ev.status})")
                        appendLine("     - Nhận xét   : ${ev.comment}")
                        appendLine("     - Trừ điểm   : ${ev.deductionReason}")
                        if (ev.needsVerification) {
                            appendLine("     - [!] CẦN XÁC MINH: ${ev.verificationNote}")
                        }
                        appendLine("     - Vị trí vẽ  : Trang ${ev.pageIndex + 1} (x=${ev.boxXNorm}, y=${ev.boxYNorm})")
                    }
                    appendLine("------------------------------------------------------------------")
                    appendLine("4. GHI CHÚ KỸ THUẬT TỪ MÔ HÌNH AI:")
                    appendLine("   $techNotes")
                    appendLine("==================================================================")
                    appendLine("TỔNG ĐIỂM BÀI THI: $totalEarned / ${answerKey.totalScore}")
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
                    technicalLog = technicalLog
                )
            }
        }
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
