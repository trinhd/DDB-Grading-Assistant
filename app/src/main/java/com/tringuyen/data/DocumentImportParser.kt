package com.tringuyen.data

import android.content.Context
import android.graphics.Bitmap
import android.net.Uri
import android.os.ParcelFileDescriptor
import android.provider.OpenableColumns
import android.util.Base64
import android.util.Xml
import com.tringuyen.model.AnswerKeyAnalysis
import com.tringuyen.model.AtomicCriterion
import com.tringuyen.model.RubricItem
import com.tringuyen.model.StudentRecord
import org.json.JSONArray
import org.json.JSONObject
import org.xmlpull.v1.XmlPullParser
import java.io.BufferedReader
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.FileOutputStream
import java.io.InputStreamReader
import java.nio.charset.Charset
import java.util.Locale
import java.util.zip.ZipInputStream

/**
 * Trích xuất nội dung từ tập tin Đáp án (JSON Atomic Rubric, DOC, DOCX, PDF, Markdown, TXT)
 * và phân tích tập tin Danh sách lớp (CSV có ít nhất 2 cột MSSV và Họ tên).
 */
object DocumentImportParser {

    data class ImportedDocument(
        val fileName: String,
        val format: String,
        val extractedText: String,
        val pdfBase64: String? = null,
        val renderedPageBitmaps: List<Bitmap> = emptyList()
    )

    fun getFileName(context: Context, uri: Uri): String {
        var result: String? = null
        if (uri.scheme == "content") {
            context.contentResolver.query(uri, null, null, null, null)?.use { cursor ->
                if (cursor.moveToFirst()) {
                    val idx = cursor.getColumnIndex(OpenableColumns.DISPLAY_NAME)
                    if (idx >= 0) {
                        result = cursor.getString(idx)
                    }
                }
            }
        }
        if (result == null) {
            result = uri.path
            val cut = result?.lastIndexOf('/') ?: -1
            if (cut != -1) {
                result = result?.substring(cut + 1)
            }
        }
        return result ?: "DapAn_CSDLPT.txt"
    }

    fun importAnswerKeyDocument(context: Context, uri: Uri): ImportedDocument {
        val fileName = getFileName(context, uri)
        val lower = fileName.lowercase()
        val format = when {
            lower.endsWith(".json") -> "JSON"
            lower.endsWith(".docx") -> "DOCX"
            lower.endsWith(".doc") -> "DOC"
            lower.endsWith(".pdf") -> "PDF"
            lower.endsWith(".md") || lower.endsWith(".markdown") -> "MARKDOWN"
            else -> "TXT"
        }

        val bytes = context.contentResolver.openInputStream(uri)?.use { it.readBytes() }
            ?: throw IllegalArgumentException("Không thể đọc dữ liệu từ tập tin $fileName")

        return when (format) {
            "DOCX" -> {
                val text = extractTextFromDocxBytes(bytes)
                ImportedDocument(fileName, "DOCX", text)
            }
            "DOC" -> {
                // Kiểm tra nếu thực chất là DOCX (ZIP header PK)
                val text = if (bytes.size >= 4 && bytes[0] == 0x50.toByte() && bytes[1] == 0x4B.toByte()) {
                    extractTextFromDocxBytes(bytes)
                } else {
                    extractTextFromBinaryDoc(bytes)
                }
                ImportedDocument(fileName, "DOC", text)
            }
            "PDF" -> {
                val renderedBitmaps = renderPdfPages(context, bytes)
                val textExtract = extractSelectableTextFromPdfBytes(bytes)
                val b64 = if (bytes.size <= 15 * 1024 * 1024) {
                    Base64.encodeToString(bytes, Base64.NO_WRAP)
                } else null
                ImportedDocument(
                    fileName = fileName,
                    format = "PDF",
                    extractedText = textExtract.ifBlank { "[Tập tin PDF gồm ${renderedBitmaps.size} trang đã được chuyển sang dữ liệu đa phương thức cho Gemini]" },
                    pdfBase64 = b64,
                    renderedPageBitmaps = renderedBitmaps
                )
            }
            else -> {
                val text = String(bytes, Charsets.UTF_8).removePrefix("\uFEFF")
                val detectedFormat = if (format != "JSON" && looksLikeAtomicRubricJson(text)) "JSON" else format
                ImportedDocument(fileName, detectedFormat, text)
            }
        }
    }

    fun looksLikeAtomicRubricJson(rawText: String): Boolean {
        val trimmed = rawText.trim()
        if (!trimmed.startsWith("{")) return false
        return runCatching {
            val obj = JSONObject(trimmed)
            obj.has("grading_items") || obj.has("questions") || obj.has("items") || obj.has("exam_meta")
        }.getOrDefault(false)
    }

    /**
     * Phân tích trực tiếp tập tin Atomic Rubric JSON có sẵn (ví dụ CSDLPT_CK_25-26_HK2_DA_FULLFULL.json):
     * - Hỗ trợ cấu trúc `exam_meta` + `context_compact` + `grading_items` (với `reference` & `rules`: `knockout_zero`, `unit_penalties`, `tiered_penalties`)
     * - Hỗ trợ cấu trúc `exam_id` + `grading_step` + `questions` -> `criteria`
     * - Hỗ trợ cấu trúc `AnswerKeyAnalysis` (`items` -> `atomicCriteria`)
     * Không tiêu tốn Token AI (0 Input / 0 Output token) và giữ nguyên 100% độ chính xác của barem gốc.
     */
    fun tryParseAtomicRubricJson(
        fileName: String,
        rawText: String
    ): AnswerKeyAnalysis? {
        val cleaned = rawText.trim().removePrefix("\uFEFF")
        if (!cleaned.startsWith("{")) return null

        return runCatching {
            val root = JSONObject(cleaned)

            // 1. Đọc thông tin meta (exam_meta hoặc cấp root)
            val metaObj = root.optJSONObject("exam_meta")
            val examId = metaObj?.optString("id", "")
                ?.ifBlank { root.optString("exam_id", "") }
                .orEmpty()
            val gradingStep = (metaObj?.optDouble("step", Double.NaN)
                ?.takeIf { !it.isNaN() }
                ?: root.optDouble("grading_step", root.optDouble("gradingStep", 0.25)))
                .let { if (it in 0.05..2.0) it else 0.25 }
            val scoringMode = metaObj?.optString("scoring_mode", "")
                ?.ifBlank { root.optString("scoring_mode", "deductive_clamped_per_item") }
                .orEmpty()

            val courseName = root.optString("courseName", root.optString("course", ""))
                .ifBlank {
                    if (examId.isNotBlank()) "Cơ sở dữ liệu phân tán ($examId)" else "Cơ sở dữ liệu phân tán"
                }

            // 2. Đọc context_compact (lược đồ schema, phân mảnh fragments, định vị sites) nếu có
            val contextObj = root.optJSONObject("context_compact")
            val generalInstructions = buildString {
                if (examId.isNotBlank()) {
                    appendLine("Mã đề / Barem: $examId (Bước điểm: ${gradingStep}đ | Chế độ: $scoringMode)")
                }
                val explicitGeneral = root.optString("generalInstructions", root.optString("general_rules", "")).trim()
                if (explicitGeneral.isNotBlank()) {
                    appendLine(explicitGeneral)
                }
                if (contextObj != null) {
                    contextObj.optJSONObject("schema")?.let { schemaObj ->
                        val tables = mutableListOf<String>()
                        val keys = schemaObj.keys()
                        while (keys.hasNext()) {
                            val k = keys.next()
                            val colsArr = schemaObj.optJSONArray(k)
                            val cols = mutableListOf<String>()
                            if (colsArr != null) {
                                for (i in 0 until colsArr.length()) cols.add(colsArr.optString(i))
                            }
                            tables.add("$k(${cols.joinToString(", ")})")
                        }
                        if (tables.isNotEmpty()) {
                            appendLine("• Lược đồ toàn cục: ${tables.joinToString("; ")}")
                        }
                    }
                    contextObj.optJSONObject("fragments")?.let { fragObj ->
                        val frags = mutableListOf<String>()
                        val keys = fragObj.keys()
                        while (keys.hasNext()) {
                            val k = keys.next()
                            val v = fragObj.opt(k)
                            frags.add("$k: $v")
                        }
                        if (frags.isNotEmpty()) {
                            appendLine("• Phân mảnh: ${frags.joinToString(" | ")}")
                        }
                    }
                    contextObj.optJSONObject("sites")?.let { sitesObj ->
                        val sites = mutableListOf<String>()
                        val keys = sitesObj.keys()
                        while (keys.hasNext()) {
                            val k = keys.next()
                            val v = sitesObj.optJSONArray(k)
                            val list = mutableListOf<String>()
                            if (v != null) {
                                for (i in 0 until v.length()) list.add(v.optString(i))
                            }
                            sites.add("Site $k: [${list.joinToString(", ")}]")
                        }
                        if (sites.isNotEmpty()) {
                            appendLine("• Định vị các mảnh: ${sites.joinToString(" ; ")}")
                        }
                    }
                }
            }.trim().ifBlank {
                "Barem nguyên tử (Atomic Rubric JSON) đã nạp trực tiếp từ tập tin $fileName."
            }

            // 3. Đọc danh sách các mục chấm từ `grading_items`, `questions`, hoặc `items`
            val itemsArray = root.optJSONArray("grading_items")
                ?: root.optJSONArray("questions")
                ?: root.optJSONArray("items")
                ?: return@runCatching null

            val rubricItems = mutableListOf<RubricItem>()

            for (i in 0 until itemsArray.length()) {
                val itemObj = itemsArray.optJSONObject(i) ?: continue
                val rawId = itemObj.optString("id", itemObj.optString("q_id", "Câu ${i + 1}")).trim()
                    .ifBlank { "Câu ${i + 1}" }
                val rawTitle = itemObj.optString("title", itemObj.optString("questionTitle", rawId)).trim()
                    .ifBlank { rawId }
                val displayTitle = if (rawTitle.startsWith(rawId, ignoreCase = true)) {
                    rawTitle
                } else {
                    "$rawId: $rawTitle"
                }
                val itemMaxScore = itemObj.optDouble("max_score", itemObj.optDouble("maxScore", 1.0))
                    .coerceAtLeast(0.25)

                // Trích xuất đáp án chuẩn (reference / expectedAnswer)
                val referenceObj = itemObj.optJSONObject("reference")
                val expectedAnswerStr = when {
                    referenceObj != null -> formatReferenceObjectReadable(referenceObj)
                    itemObj.has("expectedAnswer") -> itemObj.optString("expectedAnswer", "")
                    else -> itemObj.toString()
                }

                // Trích xuất quy tắc chấm & trừ điểm (rules / criteria / atomicCriteria / gradingGuide)
                val rulesObj = itemObj.optJSONObject("rules")
                val criteriaArr = itemObj.optJSONArray("criteria") ?: itemObj.optJSONArray("atomicCriteria")

                val atomicList = mutableListOf<AtomicCriterion>()
                val guideLines = mutableListOf<String>()
                val toleranceLines = mutableListOf<String>()

                if (referenceObj != null) {
                    referenceObj.optJSONArray("accepted_variants")?.let { arr ->
                        for (vIdx in 0 until arr.length()) {
                            val v = arr.optString(vIdx).trim()
                            if (v.isNotBlank()) toleranceLines.add(v)
                        }
                    }
                    referenceObj.optJSONArray("strict_notes")?.let { arr ->
                        for (sIdx in 0 until arr.length()) {
                            val s = arr.optString(sIdx).trim()
                            if (s.isNotBlank()) guideLines.add("Lưu ý bắt buộc: $s")
                        }
                    }
                    val keyInsight = referenceObj.optString("key_insight", "").trim()
                    if (keyInsight.isNotBlank()) {
                        toleranceLines.add(keyInsight)
                    }
                }

                if (rulesObj != null) {
                    // Knockout zero rules
                    rulesObj.optJSONArray("knockout_zero")?.let { koArr ->
                        val koList = mutableListOf<String>()
                        for (kIdx in 0 until koArr.length()) {
                            val ko = koArr.optString(kIdx).trim()
                            if (ko.isNotBlank()) koList.add(ko)
                        }
                        if (koList.isNotEmpty()) {
                            val koText = "Điểm 0 toàn mục nếu: ${koList.joinToString("; ")}"
                            guideLines.add(koText)
                            atomicList.add(
                                AtomicCriterion(
                                    cId = "${rawId}_KO",
                                    points = itemMaxScore,
                                    requirement = "Điều kiện tiên quyết (không vi phạm lỗi điểm liệt)",
                                    acceptedVariants = toleranceLines.take(2),
                                    deductionRule = koText
                                )
                            )
                        }
                    }

                    // Unit penalties
                    rulesObj.optJSONArray("unit_penalties")?.let { upArr ->
                        for (uIdx in 0 until upArr.length()) {
                            val uObj = upArr.optJSONObject(uIdx) ?: continue
                            val code = uObj.optString("code", "${rawId}_U${uIdx + 1}")
                            val desc = uObj.optString("desc", "")
                            val deduct = when {
                                uObj.has("deduct_per_err") -> uObj.optDouble("deduct_per_err", gradingStep)
                                uObj.has("deduct") -> uObj.optDouble("deduct", gradingStep)
                                else -> gradingStep
                            }
                            val perErrLabel = if (uObj.has("deduct_per_err")) {
                                "-${formatScore(deduct)}đ/lỗi"
                            } else {
                                "-${formatScore(deduct)}đ"
                            }
                            val minErr = uObj.optInt("min_errors", 0)
                            val minErrNote = if (minErr > 1) " (từ $minErr lỗi trở lên)" else ""
                            val ruleDesc = "[$code] $desc$minErrNote: $perErrLabel"
                            guideLines.add(ruleDesc)

                            atomicList.add(
                                AtomicCriterion(
                                    cId = code,
                                    points = deduct.coerceAtLeast(gradingStep),
                                    requirement = desc,
                                    acceptedVariants = toleranceLines.take(2),
                                    deductionRule = "$desc$minErrNote -> Trừ $perErrLabel"
                                )
                            )
                        }
                    }

                    // Tiered penalties
                    rulesObj.optJSONArray("tiered_penalties")?.let { tpArr ->
                        for (tIdx in 0 until tpArr.length()) {
                            val tObj = tpArr.optJSONObject(tIdx) ?: continue
                            val code = tObj.optString("code", "${rawId}_T${tIdx + 1}")
                            val desc = tObj.optString("desc", "")
                            val tiersArr = tObj.optJSONArray("tiers") ?: JSONArray()
                            val tierSummaries = mutableListOf<String>()
                            for (trIdx in 0 until tiersArr.length()) {
                                val trObj = tiersArr.optJSONObject(trIdx) ?: continue
                                val rangeArr = trObj.optJSONArray("range")
                                val rMin = rangeArr?.optInt(0) ?: 1
                                val rMax = rangeArr?.optInt(1) ?: rMin
                                val rangeLabel = if (rMin == rMax) "$rMin lỗi" else "$rMin..$rMax lỗi"
                                val penaltyLabel = if (trObj.optBoolean("set_item_zero", false)) {
                                    "0đ toàn mục"
                                } else {
                                    "-${formatScore(trObj.optDouble("deduct", 0.0))}đ"
                                }
                                tierSummaries.add("$rangeLabel: $penaltyLabel")
                            }
                            val tierRuleStr = "[$code] $desc (${tierSummaries.joinToString(", ")})"
                            guideLines.add(tierRuleStr)

                            atomicList.add(
                                AtomicCriterion(
                                    cId = code,
                                    points = itemMaxScore,
                                    requirement = desc,
                                    acceptedVariants = toleranceLines.take(2),
                                    deductionRule = tierSummaries.joinToString("; ")
                                )
                            )
                        }
                    }
                } else if (criteriaArr != null) {
                    for (cIdx in 0 until criteriaArr.length()) {
                        val cObj = criteriaArr.optJSONObject(cIdx) ?: continue
                        val crit = AtomicCriterion.fromJson(cObj, "${rawId}_${cIdx + 1}")
                        atomicList.add(crit)
                        guideLines.add("[${crit.cId} - ${formatScore(crit.points)}đ] ${crit.requirement} (Trừ điểm: ${crit.deductionRule})")
                        if (crit.acceptedVariants.isNotEmpty()) {
                            toleranceLines.addAll(crit.acceptedVariants)
                        }
                    }
                }

                if (atomicList.isEmpty()) {
                    atomicList.add(
                        AtomicCriterion(
                            cId = "${rawId}_1",
                            points = itemMaxScore,
                            requirement = rawTitle,
                            acceptedVariants = toleranceLines,
                            deductionRule = itemObj.optString("gradingGuide", "Trừ điểm theo bước ${gradingStep}đ")
                        )
                    )
                }

                val finalGuide = guideLines.joinToString("\n").ifBlank {
                    itemObj.optString("gradingGuide", "Chấm theo quy tắc nguyên tử của mục $rawId.")
                }
                val finalTolerance = toleranceLines.distinct().joinToString("; ").ifBlank {
                    itemObj.optString("toleranceNotes", "Chấp nhận các biến thể tương đương được liệt kê trong reference.")
                }

                rubricItems.add(
                    RubricItem(
                        id = rawId,
                        questionTitle = displayTitle,
                        maxScore = itemMaxScore,
                        expectedAnswer = expectedAnswerStr,
                        gradingGuide = finalGuide,
                        toleranceNotes = finalTolerance,
                        atomicCriteria = atomicList,
                        rawAtomicJson = itemObj.toString()
                    )
                )
            }

            if (rubricItems.isEmpty()) return@runCatching null

            val totalScore = rubricItems.sumOf { it.maxScore }.let { sum ->
                if (sum > 0.0) sum else (metaObj?.optDouble("max_score", 10.0) ?: root.optDouble("totalScore", 10.0))
            }

            AnswerKeyAnalysis(
                sourceFileName = fileName,
                sourceFormat = "JSON",
                analyzedAtTimestamp = System.currentTimeMillis(),
                rawContent = cleaned,
                courseName = courseName,
                totalScore = totalScore,
                generalInstructions = generalInstructions,
                items = rubricItems,
                gradingStep = gradingStep,
                inputTokens = 0,
                outputTokens = 0,
                cachedInputTokens = 0,
                directAtomicRubricJson = cleaned
            )
        }.getOrNull()
    }

    private fun formatReferenceObjectReadable(refObj: JSONObject): String {
        val lines = mutableListOf<String>()
        val keys = refObj.keys()
        while (keys.hasNext()) {
            val key = keys.next()
            val value = refObj.opt(key) ?: continue
            when (value) {
                is JSONObject -> {
                    val subPairs = mutableListOf<String>()
                    val subKeys = value.keys()
                    while (subKeys.hasNext()) {
                        val sk = subKeys.next()
                        subPairs.add("$sk: ${value.opt(sk)}")
                    }
                    lines.add("• $key: ${subPairs.joinToString(" | ")}")
                }
                is JSONArray -> {
                    val items = mutableListOf<String>()
                    for (i in 0 until value.length()) {
                        items.add(value.opt(i).toString())
                    }
                    lines.add("• $key: ${items.joinToString("; ")}")
                }
                else -> lines.add("• $key: $value")
            }
        }
        return lines.joinToString("\n")
    }

    private fun formatScore(v: Double): String {
        return String.format(Locale.US, "%.2f", v).trimEnd('0').trimEnd('.')
    }

    /**
     * Đọc nội dung văn bản từ file Word .docx (OpenXML word/document.xml)
     */
    private fun extractTextFromDocxBytes(bytes: ByteArray): String {
        val sb = StringBuilder()
        runCatching {
            ZipInputStream(bytes.inputStream()).use { zis ->
                var entry = zis.nextEntry
                while (entry != null) {
                    if (entry.name == "word/document.xml") {
                        val parser = Xml.newPullParser()
                        parser.setInput(zis, "UTF-8")
                        var eventType = parser.eventType
                        while (eventType != XmlPullParser.END_DOCUMENT) {
                            when (eventType) {
                                XmlPullParser.START_TAG -> {
                                    when (parser.name) {
                                        "t" -> sb.append(parser.nextText())
                                        "tab" -> sb.append("\t")
                                        "br", "cr" -> sb.append("\n")
                                    }
                                }
                                XmlPullParser.END_TAG -> {
                                    if (parser.name == "p" || parser.name == "tr") {
                                        sb.append("\n")
                                    } else if (parser.name == "tc") {
                                        sb.append(" | ")
                                    }
                                }
                            }
                            eventType = parser.next()
                        }
                        break
                    }
                    entry = zis.nextEntry
                }
            }
        }
        val result = sb.toString().trim()
        return if (result.isNotBlank()) result else String(bytes, Charsets.UTF_8)
    }

    /**
     * Trích xuất chuỗi văn bản Unicode/UTF-8 từ file Word .doc nhị phân cũ (OLE2)
     */
    private fun extractTextFromBinaryDoc(bytes: ByteArray): String {
        // Thử đọc các đoạn UTF-16LE hoặc UTF-8 có độ dài hợp lệ
        val utf8Candidate = String(bytes, Charsets.UTF_8)
            .replace(Regex("[\\x00-\\x08\\x0B\\x0C\\x0E-\\x1F]"), " ")
            .replace(Regex("\\s{3,}"), "\n")
            .trim()
        // Lọc các dòng có ký tự chữ cái có nghĩa
        val meaningfulLines = utf8Candidate.lines()
            .map { it.trim() }
            .filter { line -> line.length >= 3 && line.count { it.isLetterOrDigit() } >= line.length / 2 }
        return if (meaningfulLines.isNotEmpty()) {
            meaningfulLines.joinToString("\n")
        } else {
            utf8Candidate.take(8000)
        }
    }

    private fun renderPdfPages(context: Context, pdfBytes: ByteArray): List<Bitmap> {
        val bitmaps = mutableListOf<Bitmap>()
        runCatching {
            val tempFile = File(context.cacheDir, "temp_import_key_${System.currentTimeMillis()}.pdf")
            FileOutputStream(tempFile).use { it.write(pdfBytes) }
            ParcelFileDescriptor.open(tempFile, ParcelFileDescriptor.MODE_READ_ONLY)?.use { pfd ->
                android.graphics.pdf.PdfRenderer(pfd).use { renderer ->
                    val maxPages = minOf(renderer.pageCount, 12)
                    for (i in 0 until maxPages) {
                        renderer.openPage(i).use { page ->
                            val scale = 2
                            val bmp = Bitmap.createBitmap(
                                (page.width * scale).coerceAtLeast(600),
                                (page.height * scale).coerceAtLeast(800),
                                Bitmap.Config.ARGB_8888
                            )
                            bmp.eraseColor(android.graphics.Color.WHITE)
                            page.render(bmp, null, null, android.graphics.pdf.PdfRenderer.Page.RENDER_MODE_FOR_DISPLAY)
                            bitmaps.add(bmp)
                        }
                    }
                }
            }
            tempFile.delete()
        }
        return bitmaps
    }

    private fun extractSelectableTextFromPdfBytes(bytes: ByteArray): String {
        // Trích xuất nhanh các chuỗi text literal trong luồng PDF nếu không nén
        val raw = String(bytes, Charset.forName("ISO-8859-1"))
        val matches = Regex("\\(([^()\\\\]{3,200})\\)\\s*Tj").findAll(raw)
        val extracted = matches.map { it.groupValues[1] }.joinToString(" ")
        return extracted.trim()
    }

    /**
     * Phân tích tập tin CSV danh sách lớp:
     * Bao gồm ít nhất 02 thông tin là Mã số sinh viên (MSSV) và Họ tên.
     * Hỗ trợ dấu phẩy (,), chấm phẩy (;), hoặc tab (\t), có hoặc không có dòng tiêu đề.
     */
    fun parseStudentListCsv(
        context: Context,
        uri: Uri,
        storageManager: WorkspaceStorageManager
    ): List<StudentRecord> {
        val content = context.contentResolver.openInputStream(uri)?.use { stream ->
            BufferedReader(InputStreamReader(stream, Charsets.UTF_8)).readText()
        }?.removePrefix("\uFEFF") ?: throw IllegalArgumentException("Không thể đọc tập tin CSV")

        return parseStudentListCsvString(content, storageManager)
    }

    fun parseStudentListCsvString(
        csvContent: String,
        storageManager: WorkspaceStorageManager
    ): List<StudentRecord> {
        val lines = csvContent.lines()
            .map { it.trim().removePrefix("\uFEFF") }
            .filter { it.isNotBlank() }
        if (lines.isEmpty()) return emptyList()

        // Tự động nhận diện ký tự phân tách cột (; hoặc , hoặc \t)
        val firstLine = lines.first()
        val delimiter = when {
            firstLine.count { it == ';' } >= firstLine.count { it == ',' } && firstLine.contains(';') -> ';'
            firstLine.contains('\t') -> '\t'
            else -> ','
        }

        val parsedRows = lines.map { splitCsvLine(it, delimiter) }.filter { it.size >= 2 }
        if (parsedRows.isEmpty()) return emptyList()

        // Kiểm tra xem dòng đầu có phải dòng tiêu đề (MSSV, Họ tên...) không
        var mssvCol = 0
        var hoTenCol = 1
        var hoDemCol = -1
        var tenCol = -1
        var lopCol = -1
        var startRowIndex = 0

        val headerCandidate = parsedRows.first().map { it.lowercase().trim() }
        val looksLikeHeader = headerCandidate.any {
            it.contains("mssv") || it.contains("mã") || it.contains("ma sv") ||
                it.contains("masv") || it.contains("id") || it.contains("họ") || it.contains("tên") || it.contains("name")
        }

        if (looksLikeHeader) {
            startRowIndex = 1
            headerCandidate.forEachIndexed { idx, colName ->
                when {
                    colName.contains("mssv") || colName.contains("masv") || colName.contains("mã sv") ||
                        colName.contains("mã số") || colName == "id" || colName == "ma" -> mssvCol = idx
                    colName.contains("họ và tên") || colName.contains("họ tên") || colName.contains("hoten") ||
                        colName.contains("fullname") || colName == "tên sinh viên" -> hoTenCol = idx
                    colName == "họ" || colName.contains("họ đệm") || colName == "ho" -> hoDemCol = idx
                    colName == "tên" || colName == "ten" -> tenCol = idx
                    colName.contains("lớp") || colName.contains("lop") || colName.contains("class") -> lopCol = idx
                }
            }
        }

        val students = mutableListOf<StudentRecord>()
        for (i in startRowIndex until parsedRows.size) {
            val row = parsedRows[i]
            val mssv = row.getOrNull(mssvCol)?.trim().orEmpty()
            val fullName = if (hoDemCol >= 0 && tenCol >= 0 && hoDemCol != tenCol) {
                val ho = row.getOrNull(hoDemCol)?.trim().orEmpty()
                val ten = row.getOrNull(tenCol)?.trim().orEmpty()
                "$ho $ten".trim()
            } else {
                row.getOrNull(hoTenCol)?.trim().orEmpty()
            }
            val className = if (lopCol >= 0) {
                row.getOrNull(lopCol)?.trim().orEmpty()
            } else if (row.size >= 3 && mssvCol == 0 && hoTenCol == 1) {
                row.getOrNull(2)?.trim().orEmpty()
            } else ""

            if (mssv.isNotBlank() && fullName.isNotBlank()) {
                val origImages = storageManager.listOriginalImagesForStudent(mssv)
                val gradedImages = storageManager.listGradedImagesForStudent(mssv)
                students.add(
                    StudentRecord(
                        mssv = mssv,
                        fullName = fullName,
                        className = className,
                        originalImagePaths = origImages,
                        gradedImagePaths = gradedImages,
                        gradingResult = null
                    )
                )
            }
        }
        return students
    }

    private fun splitCsvLine(line: String, delimiter: Char): List<String> {
        val result = mutableListOf<String>()
        val current = StringBuilder()
        var inQuotes = false
        var i = 0
        while (i < line.length) {
            val c = line[i]
            when {
                c == '"' -> {
                    if (inQuotes && i + 1 < line.length && line[i + 1] == '"') {
                        current.append('"')
                        i++
                    } else {
                        inQuotes = !inQuotes
                    }
                }
                c == delimiter && !inQuotes -> {
                    result.add(current.toString().trim())
                    current.clear()
                }
                else -> current.append(c)
            }
            i++
        }
        result.add(current.toString().trim())
        return result
    }
}
