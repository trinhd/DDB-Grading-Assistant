package com.tringuyen.data

import android.content.Context
import android.graphics.Bitmap
import android.net.Uri
import android.os.ParcelFileDescriptor
import android.provider.OpenableColumns
import android.util.Base64
import android.util.Xml
import com.tringuyen.model.StudentRecord
import org.xmlpull.v1.XmlPullParser
import java.io.BufferedReader
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.FileOutputStream
import java.io.InputStreamReader
import java.nio.charset.Charset
import java.util.zip.ZipInputStream

/**
 * Trích xuất nội dung từ tập tin Đáp án (DOC, DOCX, PDF, Markdown, TXT)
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
                ImportedDocument(fileName, format, text)
            }
        }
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
