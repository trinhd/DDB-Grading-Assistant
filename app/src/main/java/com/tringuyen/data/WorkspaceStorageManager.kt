package com.tringuyen.data

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.Typeface
import com.tringuyen.model.ActivityLogEntry
import com.tringuyen.model.AnswerKeyAnalysis
import com.tringuyen.model.ExamGradingResult
import com.tringuyen.model.ItemEvaluation
import com.tringuyen.model.LogCategory
import com.tringuyen.model.RubricItem
import com.tringuyen.model.StudentRecord
import com.tringuyen.model.ThemeMode
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.io.FileOutputStream

/**
 * Quản lý thư mục lớn của phần mềm DDB Grading Assistant:
 * - AnhGocBaiLam/{MSSV}/page_1.jpg...
 * - AnhBaiLamDaCham/{MSSV}/graded_page_1.jpg...
 * - KetQuaChamThi/KetQuaChamThi_<timestamp>.csv & BaoCaoChamThi_<timestamp>.pdf
 * - ThongTinPhienLamViec/answer_key_analysis.json, students_list.json, activity_logs.json, session_config.json...
 */
class WorkspaceStorageManager(private val context: Context) {

    val rootWorkspaceDir: File by lazy {
        val base = context.getExternalFilesDir(null) ?: context.filesDir
        File(base, "DDB_Grading_Workspace").apply { if (!exists()) mkdirs() }
    }

    val anhGocBaiLamDir: File
        get() = File(rootWorkspaceDir, "AnhGocBaiLam").apply { if (!exists()) mkdirs() }

    val anhBaiLamDaChamDir: File
        get() = File(rootWorkspaceDir, "AnhBaiLamDaCham").apply { if (!exists()) mkdirs() }

    val ketQuaChamThiDir: File
        get() = File(rootWorkspaceDir, "KetQuaChamThi").apply { if (!exists()) mkdirs() }

    val thongTinPhienLamViecDir: File
        get() = File(rootWorkspaceDir, "ThongTinPhienLamViec").apply { if (!exists()) mkdirs() }

    // Tập tin lưu kết quả phân tích đáp án ở thư mục chung và ThongTinPhienLamViec
    val answerKeyFile: File
        get() = File(rootWorkspaceDir, "analyzed_answer_key.json")

    private val rawAnswerKeyCacheFile: File
        get() = File(thongTinPhienLamViecDir, "raw_answer_key_source.json")

    val studentsFile: File
        get() = File(thongTinPhienLamViecDir, "students_session.json")

    val activityLogsFile: File
        get() = File(thongTinPhienLamViecDir, "activity_logs.json")

    val sessionConfigFile: File
        get() = File(thongTinPhienLamViecDir, "session_config.json")

    val gradingLogsDir: File
        get() = File(thongTinPhienLamViecDir, "NhatKyChamChiTiet").apply { if (!exists()) mkdirs() }

    init {
        ensureDirectoriesExist()
    }

    fun ensureDirectoriesExist() {
        rootWorkspaceDir.mkdirs()
        anhGocBaiLamDir.mkdirs()
        anhBaiLamDaChamDir.mkdirs()
        ketQuaChamThiDir.mkdirs()
        thongTinPhienLamViecDir.mkdirs()
        gradingLogsDir.mkdirs()
    }

    // ------------------- CẤU HÌNH PHIÊN LÀM VIỆC -------------------

    data class SessionConfig(
        val apiKey: String,
        val selectedModel: String,
        val availableModels: List<String>,
        val userGradingNotes: String,
        val themeMode: ThemeMode,
        val isSettingsVisible: Boolean
    )

    fun saveSessionConfig(config: SessionConfig) {
        runCatching {
            val obj = JSONObject().apply {
                put("apiKey", config.apiKey)
                put("selectedModel", config.selectedModel)
                val modelsArr = JSONArray()
                config.availableModels.forEach { modelsArr.put(it) }
                put("availableModels", modelsArr)
                put("userGradingNotes", config.userGradingNotes)
                put("themeMode", config.themeMode.name)
                put("isSettingsVisible", config.isSettingsVisible)
            }
            sessionConfigFile.writeText(obj.toString(2), Charsets.UTF_8)
        }
    }

    fun loadSessionConfig(defaultApiKey: String): SessionConfig {
        if (!sessionConfigFile.exists()) {
            return SessionConfig(
                apiKey = defaultApiKey,
                selectedModel = "gemini-2.5-flash",
                availableModels = listOf(
                    "gemini-2.5-flash",
                    "gemini-2.5-pro",
                    "gemini-2.0-flash",
                    "gemini-1.5-pro",
                    "gemini-1.5-flash"
                ),
                userGradingNotes = "Châm chước lỗi ký hiệu phép kết tự nhiên hoặc viết tắt tên bảng trong biểu thức Đại số quan hệ phân tán nếu đúng bản chất. Kiểm tra kỹ điều kiện đầy đủ, tách biệt và tái cấu trúc trong Phân mảnh ngang/dọc.",
                themeMode = ThemeMode.SYSTEM,
                isSettingsVisible = true
            )
        }
        return runCatching {
            val obj = JSONObject(sessionConfigFile.readText(Charsets.UTF_8))
            val arr = obj.optJSONArray("availableModels") ?: JSONArray()
            val models = mutableListOf<String>()
            for (i in 0 until arr.length()) {
                val m = arr.optString(i)
                if (m.isNotBlank()) models.add(m)
            }
            if (models.isEmpty()) {
                models.addAll(listOf("gemini-2.5-flash", "gemini-2.5-pro", "gemini-2.0-flash"))
            }
            val savedKey = obj.optString("apiKey", "")
            SessionConfig(
                apiKey = if (savedKey.isNotBlank()) savedKey else defaultApiKey,
                selectedModel = obj.optString("selectedModel", models.first()),
                availableModels = models,
                userGradingNotes = obj.optString(
                    "userGradingNotes",
                    "Châm chước lỗi ký hiệu nếu đúng bản chất CSDL phân tán."
                ),
                themeMode = runCatching {
                    ThemeMode.valueOf(obj.optString("themeMode", ThemeMode.SYSTEM.name))
                }.getOrDefault(ThemeMode.SYSTEM),
                isSettingsVisible = obj.optBoolean("isSettingsVisible", true)
            )
        }.getOrElse {
            SessionConfig(
                apiKey = defaultApiKey,
                selectedModel = "gemini-2.5-flash",
                availableModels = listOf("gemini-2.5-flash", "gemini-2.5-pro"),
                userGradingNotes = "",
                themeMode = ThemeMode.SYSTEM,
                isSettingsVisible = true
            )
        }
    }

    // ------------------- ĐÁP ÁN (BƯỚC 1) -------------------

    fun hasSavedAnswerKey(): Boolean = answerKeyFile.exists()

    fun saveAnswerKey(analysis: AnswerKeyAnalysis) {
        ensureDirectoriesExist()
        val jsonStr = analysis.toJson().toString(2)
        answerKeyFile.writeText(jsonStr, Charsets.UTF_8)
        // Backup copy in ThongTinPhienLamViec
        File(thongTinPhienLamViecDir, "analyzed_answer_key_backup.json").writeText(jsonStr, Charsets.UTF_8)
        // Also cache raw content so "Phân tích lại đáp án" can delete answerKeyFile and re-analyze from raw source
        val rawObj = JSONObject().apply {
            put("sourceFileName", analysis.sourceFileName)
            put("sourceFormat", analysis.sourceFormat)
            put("rawContent", analysis.rawContent)
        }
        rawAnswerKeyCacheFile.writeText(rawObj.toString(2), Charsets.UTF_8)
    }

    fun loadSavedAnswerKey(): AnswerKeyAnalysis? {
        if (!answerKeyFile.exists()) return null
        return runCatching {
            val obj = JSONObject(answerKeyFile.readText(Charsets.UTF_8))
            AnswerKeyAnalysis.fromJson(obj)
        }.getOrNull()
    }

    fun getCachedRawAnswerSource(): Triple<String, String, String>? {
        if (!rawAnswerKeyCacheFile.exists()) return null
        return runCatching {
            val obj = JSONObject(rawAnswerKeyCacheFile.readText(Charsets.UTF_8))
            Triple(
                obj.optString("sourceFileName", "DapAn_CSDLPT.docx"),
                obj.optString("sourceFormat", "DOCX"),
                obj.optString("rawContent", "")
            )
        }.getOrNull()
    }

    fun deleteSavedAnswerKeyFile(): Boolean {
        val backup = File(thongTinPhienLamViecDir, "analyzed_answer_key_backup.json")
        if (backup.exists()) backup.delete()
        return if (answerKeyFile.exists()) answerKeyFile.delete() else true
    }

    // ------------------- DANH SÁCH SINH VIÊN & ẢNH BÀI LÀM (BƯỚC 2 & 3) -------------------

    fun getStudentOriginalDir(mssv: String): File {
        val safeMssv = mssv.replace(Regex("[^a-zA-Z0-9_-]"), "_")
        return File(anhGocBaiLamDir, safeMssv).apply { if (!exists()) mkdirs() }
    }

    fun getStudentGradedDir(mssv: String): File {
        val safeMssv = mssv.replace(Regex("[^a-zA-Z0-9_-]"), "_")
        return File(anhBaiLamDaChamDir, safeMssv).apply { if (!exists()) mkdirs() }
    }

    fun listOriginalImagesForStudent(mssv: String): List<String> {
        val dir = getStudentOriginalDir(mssv)
        val files = dir.listFiles { f ->
            f.isFile && (f.name.endsWith(".jpg", true) || f.name.endsWith(".png", true) || f.name.endsWith(".jpeg", true))
        } ?: return emptyList()
        return files.sortedBy { it.name }.map { it.absolutePath }
    }

    fun listGradedImagesForStudent(mssv: String): List<String> {
        val dir = getStudentGradedDir(mssv)
        val files = dir.listFiles { f ->
            f.isFile && (f.name.endsWith(".jpg", true) || f.name.endsWith(".png", true) || f.name.endsWith(".jpeg", true))
        } ?: return emptyList()
        return files.sortedBy { it.name }.map { it.absolutePath }
    }

    fun clearStudentOriginalAndGradedImages(mssv: String) {
        getStudentOriginalDir(mssv).listFiles()?.forEach { it.delete() }
        getStudentGradedDir(mssv).listFiles()?.forEach { it.delete() }
    }

    fun clearStudentGradedImagesOnly(mssv: String) {
        getStudentGradedDir(mssv).listFiles()?.forEach { it.delete() }
    }

    fun saveStudentOriginalPageBitmap(mssv: String, bitmap: Bitmap): File {
        val dir = getStudentOriginalDir(mssv)
        val existingCount = listOriginalImagesForStudent(mssv).size
        val nextPageNum = existingCount + 1
        val targetFile = File(dir, "trang_${String.format("%02d", nextPageNum)}_${System.currentTimeMillis()}.jpg")
        FileOutputStream(targetFile).use { out ->
            bitmap.compress(Bitmap.CompressFormat.JPEG, 92, out)
        }
        return targetFile
    }

    fun saveStudents(students: List<StudentRecord>) {
        ensureDirectoriesExist()
        runCatching {
            val arr = JSONArray()
            students.forEach { arr.put(it.toJson()) }
            studentsFile.writeText(arr.toString(2), Charsets.UTF_8)
        }
    }

    fun loadStudents(): List<StudentRecord> {
        if (!studentsFile.exists()) return emptyList()
        return runCatching {
            val arr = JSONArray(studentsFile.readText(Charsets.UTF_8))
            val list = mutableListOf<StudentRecord>()
            for (i in 0 until arr.length()) {
                val obj = arr.optJSONObject(i) ?: continue
                val mssv = obj.optString("mssv", "")
                if (mssv.isNotBlank()) {
                    val orig = listOriginalImagesForStudent(mssv)
                    val graded = listGradedImagesForStudent(mssv)
                    list.add(StudentRecord.fromJson(obj, orig, graded))
                }
            }
            list
        }.getOrDefault(emptyList())
    }

    fun saveStudentTechnicalGradingLog(result: ExamGradingResult) {
        runCatching {
            val safeMssv = result.mssv.replace(Regex("[^a-zA-Z0-9_-]"), "_")
            val logFile = File(gradingLogsDir, "NhatKyCham_${safeMssv}_${result.gradedAtTimestamp}.txt")
            val logJsonFile = File(gradingLogsDir, "ChiTietCham_${safeMssv}.json")
            logFile.writeText(result.technicalLog, Charsets.UTF_8)
            logJsonFile.writeText(result.toJson().toString(2), Charsets.UTF_8)
        }
    }

    // ------------------- NHẬT KÝ HOẠT ĐỘNG -------------------

    fun saveActivityLogs(logs: List<ActivityLogEntry>) {
        runCatching {
            val arr = JSONArray()
            logs.takeLast(250).forEach { arr.put(it.toJson()) }
            activityLogsFile.writeText(arr.toString(2), Charsets.UTF_8)
        }
    }

    fun loadActivityLogs(): List<ActivityLogEntry> {
        if (!activityLogsFile.exists()) return emptyList()
        return runCatching {
            val arr = JSONArray(activityLogsFile.readText(Charsets.UTF_8))
            val list = mutableListOf<ActivityLogEntry>()
            for (i in 0 until arr.length()) {
                arr.optJSONObject(i)?.let { list.add(ActivityLogEntry.fromJson(it)) }
            }
            list
        }.getOrDefault(emptyList())
    }

    // ------------------- DỮ LIỆU MẪU MÔN CƠ SỞ DỮ LIỆU PHÂN TÁN -------------------

    fun createSampleDdbAnswerKey(): AnswerKeyAnalysis {
        val rawText = """
            ĐÁP ÁN & BAREM CHẤM THI CUỐI KỲ
            Môn học: Cơ sở dữ liệu phân tán (Distributed Database Systems)
            Thời gian: 90 phút - Tổng điểm: 10.0 điểm
            
            [Câu 1 - Ý 1.1] (2.0 điểm): Thiết kế phân mảnh ngang nguyên thủy (Primary Horizontal Fragmentation) cho quan hệ SINHVIEN(MaSV, HoTen, MaKhoa, DiemTB) theo khoa CNTT và HTTT.
            - Đáp án chuẩn:
              + Mảnh SV1 = σ_{MaKhoa='CNTT'}(SINHVIEN) (0.5đ)
              + Mảnh SV2 = σ_{MaKhoa='HTTT'}(SINHVIEN) (0.5đ)
              + Kiểm tra 3 tính chất đúng đắn: Đầy đủ (Completeness), Tái cấu trúc bằng phép hợp SINHVIEN = SV1 ∪ SV2 (Reconstruction), Tách biệt SV1 ∩ SV2 = ∅ (Disjointness) (1.0đ).
            - Cách chấm & trừ điểm: Thiếu kiểm tra tính đúng đắn trừ 0.75đ. Nhầm ký hiệu chọn σ thành chiếu π trừ 0.5đ. Châm chước nếu SV viết điều kiện bằng lời rõ ràng.
            
            [Câu 1 - Ý 1.2] (1.5 điểm): Thiết kế phân mảnh ngang dẫn xuất (Derived Horizontal Fragmentation) cho quan hệ DANGKY(MaSV, MaMH, HocKy, Diem) dựa trên SINHVIEN.
            - Đáp án chuẩn:
              + DK1 = DANGKY ⋉ SV1 và DK2 = DANGKY ⋉ SV2 (sử dụng phép nửa kết Semi-join ⋉ theo thuộc tính MaSV).
            - Cách chấm & trừ điểm: Dùng phép kết tự nhiên ⋈ thay vì nửa kết ⋉ trừ 0.25đ (hoặc châm chước nếu có chiếu lại trên lược đồ DANGKY). Sai thuộc tính kết trừ 0.75đ.
            
            [Câu 2 - Ý 2.1] (2.0 điểm): Phân mảnh dọc (Vertical Fragmentation) cho quan hệ NHANVIEN(MaNV, HoTen, ChucVu, Luong, Thuong, MaPB) và kiểm tra tính tái cấu trúc.
            - Đáp án chuẩn:
              + NV1 = π_{MaNV, HoTen, ChucVu, MaPB}(NHANVIEN) (0.75đ)
              + NV2 = π_{MaNV, Luong, Thuong}(NHANVIEN) (0.75đ)
              + Phải lặp lại khóa chính MaNV ở tất cả các mảnh dọc để tái cấu trúc qua phép kết tự nhiên NHANVIEN = NV1 ⋈ NV2 (0.5đ).
            - Cách chấm & trừ điểm: Quên đưa khóa chính MaNV vào mảnh thứ 2 bị trừ 1.0đ vì mất khả năng tái cấu trúc không mất mát.
            
            [Câu 3 - Ý 3.1] (2.5 điểm): Tối ưu hóa truy vấn phân tán bằng chương trình nửa kết (Semijoin Program) giảm chi phí truyền thông giữa Site 1 và Site 2.
            - Đáp án chuẩn:
              + Bước 1: Chiếu thuộc tính kết π_{MaPB}(PHONGBAN) tại Site 1 và gửi sang Site 2 (0.75đ)
              + Bước 2: Thực hiện rút gọn NHANVIEN' = NHANVIEN ⋉ π_{MaPB}(PHONGBAN) tại Site 2 (1.0đ)
              + Bước 3: Gửi NHANVIEN' đã rút gọn về Site 1 để kết hoàn chỉnh và tính tổng chi phí truyền (0.75đ).
            - Cách chấm & trừ điểm: Gửi thẳng toàn bộ bảng lớn chưa rút gọn qua mạng trừ 1.25đ. Tính sai kích thước tập chiếu trừ 0.5đ.
            
            [Câu 4 - Ý 4.1] (2.0 điểm): Giao thức cam kết hai pha (2PC - Two-Phase Commit) và xử lý sự cố khi Coordinator hoặc Participant bị lỗi ở Pha 1 / Pha 2.
            - Đáp án chuẩn:
              + Pha 1 (Voting/Prepare): Coordinator gửi PREPARE, các Participant ghi log UNDO/REDO và trả lời VOTE_COMMIT hoặc VOTE_ABORT (1.0đ).
              + Pha 2 (Decision): Nếu 100% VOTE_COMMIT -> gửi GLOBAL_COMMIT; nếu có ít nhất 1 VOTE_ABORT hoặc timeout -> gửi GLOBAL_ABORT (1.0đ).
            - Cách chấm & trừ điểm: Thiếu giải thích trạng thái阻塞 (Blocking) của 2PC khi Coordinator sập sau khi Participant đã gửi VOTE_COMMIT trừ 0.5đ.
        """.trimIndent()

        val items = listOf(
            RubricItem(
                id = "C1_1",
                questionTitle = "Câu 1.1: Phân mảnh ngang nguyên thủy (SINHVIEN)",
                maxScore = 2.0,
                expectedAnswer = "SV1 = σ_{MaKhoa='CNTT'}(SINHVIEN); SV2 = σ_{MaKhoa='HTTT'}(SINHVIEN). Đảm bảo 3 tính chất: Đầy đủ, Tái cấu trúc (SV1 ∪ SV2), Tách biệt (SV1 ∩ SV2 = ∅).",
                gradingGuide = "Biểu thức σ đúng: 1.0đ. Chứng minh đủ 3 tính chất Đầy đủ, Tái cấu trúc, Tách biệt: 1.0đ. Thiếu kiểm tra tính chất trừ 0.75đ.",
                toleranceNotes = "Châm chước nếu viết từ khóa SELECT hoặc ghi lời điều kiện rõ ràng."
            ),
            RubricItem(
                id = "C1_2",
                questionTitle = "Câu 1.2: Phân mảnh ngang dẫn xuất (DANGKY ⋉ SINHVIEN)",
                maxScore = 1.5,
                expectedAnswer = "DK1 = DANGKY ⋉_{MaSV} SV1; DK2 = DANGKY ⋉_{MaSV} SV2. Tái cấu trúc bằng phép hợp DK1 ∪ DK2.",
                gradingGuide = "Đúng công thức nửa kết ⋉ theo MaSV: 1.5đ. Dùng kết tự nhiên ⋈ không chiếu lại trừ 0.25đ. Sai thuộc tính kết trừ 0.75đ.",
                toleranceNotes = "Chấp nhận ký hiệu SEMIJOIN hoặc viết π_{DANGKY}(DANGKY ⋈ SVi)."
            ),
            RubricItem(
                id = "C2_1",
                questionTitle = "Câu 2.1: Phân mảnh dọc & Khóa chính tái cấu trúc (NHANVIEN)",
                maxScore = 2.0,
                expectedAnswer = "NV1 = π_{MaNV, HoTen, ChucVu, MaPB}(NHANVIEN); NV2 = π_{MaNV, Luong, Thuong}(NHANVIEN). Tái cấu trúc: NV1 ⋈_{MaNV} NV2.",
                gradingGuide = "Tách đúng 2 mảnh dọc có giữ khóa chính MaNV: 1.5đ. Nêu đúng phép kết tự nhiên tái cấu trúc: 0.5đ. Thiếu MaNV ở 1 mảnh trừ 1.0đ.",
                toleranceNotes = "Thứ tự liệt kê thuộc tính trong phép chiếu π không ảnh hưởng điểm."
            ),
            RubricItem(
                id = "C3_1",
                questionTitle = "Câu 3.1: Tối ưu hóa truy vấn bằng Semijoin Program",
                maxScore = 2.5,
                expectedAnswer = "Gửi π_{MaPB}(PHONGBAN) từ Site 1 -> Site 2; tính NHANVIEN' = NHANVIEN ⋉ π_{MaPB}(PHONGBAN); gửi NHANVIEN' về Site 1 để kết. So sánh chi phí truyền.",
                gradingGuide = "Nêu đúng 3 bước Semijoin: 1.75đ. Tính đúng chi phí truyền thông giảm được: 0.75đ. Gửi bảng lớn trực tiếp trừ 1.25đ.",
                toleranceNotes = "Châm chước sai số tính toán nhỏ nếu công thức tính byte truyền đúng."
            ),
            RubricItem(
                id = "C4_1",
                questionTitle = "Câu 4.1: Giao thức 2PC (Two-Phase Commit) & Xử lý lỗi",
                maxScore = 2.0,
                expectedAnswer = "Pha 1 Voting (PREPARE -> VOTE_COMMIT/VOTE_ABORT + ghi log); Pha 2 Decision (GLOBAL_COMMIT nếu tất cả đồng ý, ngược lại GLOBAL_ABORT). Nêu hiện tượng Blocking khi Coordinator lỗi.",
                gradingGuide = "Trình bày đúng Pha 1 & Pha 2: 1.5đ. Phân tích đúng cơ chế phục hồi/blocking khi lỗi mạng hoặc Coordinator sập: 0.5đ.",
                toleranceNotes = "Vẽ sơ đồ thời gian (timeline) đúng quy trình được tính đủ điểm lý thuyết."
            )
        )

        return AnswerKeyAnalysis(
            sourceFileName = "DapAn_ThiCuoiKy_CSDLPhanTan.docx",
            sourceFormat = "DOCX",
            analyzedAtTimestamp = System.currentTimeMillis(),
            rawContent = rawText,
            courseName = "Cơ sở dữ liệu phân tán (Distributed Databases)",
            totalScore = 10.0,
            generalInstructions = "Chấm theo từng mục chấm (Câu/Ý). Châm chước lỗi ký hiệu đại số quan hệ viết tay nếu đúng bản chất. Những chỗ chữ viết tay quá mờ hoặc tẩy xóa không rõ ký hiệu σ/π/⋉ phải đánh dấu cần người chấm xác minh.",
            items = items
        )
    }

    fun createSampleDdbClassStudents(): List<StudentRecord> {
        val sampleStudents = listOf(
            Triple("21520101", "Nguyễn Minh Hoàng", "HTTT2021"),
            Triple("21520214", "Trần Thu Hà", "CNTT2021"),
            Triple("21520389", "Lê Quốc Bảo", "HTTT2021"),
            Triple("21520452", "Phạm Ngọc Ánh", "KTPM2021"),
            Triple("21520599", "Võ Đăng Khoa", "CNTT2021")
        )
        return sampleStudents.mapIndexed { idx, (mssv, name, cls) ->
            // Tạo sẵn ảnh bài làm chữ viết tay mẫu cho 3 sinh viên đầu để người dùng có thể trải nghiệm Chấm bài AI hoặc Chụp thêm ảnh ngay lập tức
            val existingOrig = listOriginalImagesForStudent(mssv)
            val origPaths = if (existingOrig.isNotEmpty()) {
                existingOrig
            } else if (idx < 3) {
                generateSampleHandwrittenExamPages(mssv, name, idx)
            } else {
                emptyList()
            }
            StudentRecord(
                mssv = mssv,
                fullName = name,
                className = cls,
                originalImagePaths = origPaths,
                gradedImagePaths = listGradedImagesForStudent(mssv),
                gradingResult = null
            )
        }
    }

    /**
     * Tạo trang bài làm tự luận viết tay môn CSDL phân tán chân thực trong AnhGocBaiLam/{MSSV}
     * để người dùng có thể test ngay tính năng Chấm bài AI hoặc chụp ảnh mới đè lên.
     */
    fun generateSampleHandwrittenExamPages(mssv: String, fullName: String, variantIndex: Int): List<String> {
        val dir = getStudentOriginalDir(mssv)
        dir.listFiles()?.forEach { it.delete() }

        val width = 1080
        val height = 1520
        val bitmap = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bitmap)

        // Màu giấy thi ngả vàng nhẹ
        canvas.drawColor(Color.parseColor("#FCFBF7"))

        // Kẻ dòng giấy thi
        val linePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.parseColor("#CBD5E1")
            strokeWidth = 1.5f
        }
        for (y in 200..1460 step 46) {
            canvas.drawLine(60f, y.toFloat(), (width - 60).toFloat(), y.toFloat(), linePaint)
        }

        // Lề đỏ giấy thi
        val marginPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.parseColor("#FCA5A5")
            strokeWidth = 2.5f
        }
        canvas.drawLine(135f, 60f, 135f, (height - 60).toFloat(), marginPaint)

        // Khung phách đầu trang giấy thi
        val headerPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.parseColor("#1E293B")
            textSize = 28f
            typeface = Typeface.create(Typeface.SERIF, Typeface.BOLD)
        }
        canvas.drawText("BÀI THI TỰ LUẬN: CƠ SỞ DỮ LIỆU PHÂN TÁN", 160f, 100f, headerPaint)
        headerPaint.textSize = 24f
        headerPaint.typeface = Typeface.create(Typeface.MONOSPACE, Typeface.NORMAL)
        canvas.drawText("MSSV: $mssv   |   Họ tên: $fullName", 160f, 145f, headerPaint)

        // Chữ viết tay mực xanh đậm (hơi nghiêng mô phỏng chữ viết tay sinh viên)
        val inkPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.parseColor("#1D4ED8")
            textSize = 25f
            typeface = Typeface.create(Typeface.SANS_SERIF, Typeface.ITALIC)
        }

        val lines = when (variantIndex % 3) {
            0 -> listOf(
                "Câu 1.1: Phân mảnh ngang nguyên thủy quan hệ SINHVIEN:",
                "  SV1 = sigma_{MaKhoa = 'CNTT'}(SINHVIEN)",
                "  SV2 = sigma_{MaKhoa = 'HTTT'}(SINHVIEN)",
                "  Kiểm tra tính chất: + Đầy đủ: mọi SV thuộc CNTT hoặc HTTT.",
                "  + Tái cấu trúc: SINHVIEN = SV1 U SV2.  + Tách biệt: SV1 giao SV2 = rỗng.",
                "",
                "Câu 1.2: Phân mảnh ngang dẫn xuất bảng DANGKY:",
                "  DK1 = DANGKY semijoin_{MaSV} SV1",
                "  DK2 = DANGKY semijoin_{MaSV} SV2",
                "",
                "Câu 2.1: Phân mảnh dọc bảng NHANVIEN:",
                "  NV1 = pi_{MaNV, HoTen, ChucVu, MaPB}(NHANVIEN)",
                "  NV2 = pi_{MaNV, Luong, Thuong}(NHANVIEN)",
                "  Lặp lại khóa chính MaNV ở cả 2 mảnh để tái cấu trúc NV = NV1 |x| NV2.",
                "",
                "Câu 3.1: Chương trình Semijoin tối ưu truy vấn Site 1 & Site 2:",
                "  B1: Chiếu pi_{MaPB}(PHONGBAN) tại Site 1 gửi sang Site 2.",
                "  B2: Tại Site 2 tính NHANVIEN' = NHANVIEN semijoin pi_{MaPB}(PHONGBAN).",
                "  B3: Gửi NHANVIEN' về Site 1 kết với PHONGBAN -> giảm 75% chi phí mạng.",
                "",
                "Câu 4.1: Giao thức 2PC (Two-Phase Commit):",
                "  - Pha 1 (Voting): Coordinator gửi PREPARE, các Site ghi log & trả lời VOTE_COMMIT.",
                "  - Pha 2 (Decision): Nếu tất cả đồng ý -> gửi GLOBAL_COMMIT, nếu có VOTE_ABORT",
                "    thì gửi GLOBAL_ABORT. Nhược điểm: bị Blocking nếu Coordinator sập."
            )
            1 -> listOf(
                "Câu 1.1: Phân mảnh ngang bảng SINHVIEN:",
                "  SV1 = sigma_{MaKhoa='CNTT'}(SINHVIEN)",
                "  SV2 = sigma_{MaKhoa='HTTT'}(SINHVIEN)",
                "  (Quên chưa chứng minh 3 tính chất Đầy đủ, Tách biệt, Tái cấu trúc)",
                "",
                "Câu 1.2: Phân mảnh dẫn xuất DANGKY:",
                "  DK1 = DANGKY |x| SV1  (dùng phép kết tự nhiên, chữ hơi mờ phần chiếu)",
                "  DK2 = DANGKY |x| SV2",
                "",
                "Câu 2.1: Phân mảnh dọc NHANVIEN:",
                "  NV1 = pi_{MaNV, HoTen, ChucVu, MaPB}(NHANVIEN)",
                "  NV2 = pi_{Luong, Thuong}(NHANVIEN)  <-- quên lặp lại khóa MaNV ở mảnh 2",
                "",
                "Câu 3.1: Tối ưu truy vấn phân tán Semijoin:",
                "  B1: Gửi pi_{MaPB}(PHONGBAN) từ Site 1 qua Site 2.",
                "  B2: Lọc NHANVIEN' = NHANVIEN semijoin pi_{MaPB}(PHONGBAN).",
                "  B3: Gửi NHANVIEN' về Site 1 để kết hoàn chỉnh.",
                "",
                "Câu 4.1: Giao thức 2PC:",
                "  Pha 1: Coordinator hỏi PREPARE, Participant phản hồi YES/NO.",
                "  Pha 2: Coordinator phát lệnh COMMIT hoặc ABORT cho toàn mạng."
            )
            else -> listOf(
                "Câu 1.1: Phân mảnh ngang SINHVIEN:",
                "  SV1 = pi_{MaKhoa='CNTT'}(SINHVIEN)  <-- nhầm ký hiệu chiếu pi thay vì chọn sigma",
                "  SV2 = pi_{MaKhoa='HTTT'}(SINHVIEN)",
                "",
                "Câu 1.2: Phân mảnh ngang dẫn xuất DANGKY:",
                "  DK1 = DANGKY semijoin_{MaMH} SV1 <-- sai thuộc tính kết (MaMH thay vì MaSV)",
                "",
                "Câu 2.1: Phân mảnh dọc NHANVIEN:",
                "  NV1 = pi_{MaNV, HoTen, ChucVu, MaPB}(NHANVIEN)",
                "  NV2 = pi_{MaNV, Luong, Thuong}(NHANVIEN)",
                "  Tái cấu trúc bằng phép kết tự nhiên NV1 |x|_{MaNV} NV2.",
                "",
                "Câu 3.1: Truyền trực tiếp toàn bộ bảng NHANVIEN từ Site 2 sang Site 1",
                "  rồi mới thực hiện phép kết (không dùng Semijoin rút gọn trước).",
                "",
                "Câu 4.1: Giao thức cam kết 2 pha (2PC):",
                "  Pha chuẩn bị & Pha quyết định. Chữ viết tay đoạn xử lý Coordinator lỗi",
                "  bị gạch xóa nhiều lần rất khó đọc, cần giảng viên kiểm tra lại."
            )
        }

        var currentY = 236f
        lines.forEachIndexed { i, line ->
            val jitterX = ((i * 7) % 11 - 5).toFloat()
            canvas.save()
            canvas.rotate(((i % 3) - 1) * 0.25f, 155f, currentY)
            canvas.drawText(line, 150f + jitterX, currentY, inkPaint)
            canvas.restore()
            currentY += 46f
        }

        val outFile = File(dir, "trang_01_mau.jpg")
        FileOutputStream(outFile).use { out ->
            bitmap.compress(Bitmap.CompressFormat.JPEG, 90, out)
        }
        return listOf(outFile.absolutePath)
    }
}
