package com.tringuyen.data

import android.content.Context
import android.graphics.Bitmap
import com.tringuyen.model.ActivityLogEntry
import com.tringuyen.model.AnswerKeyAnalysis
import com.tringuyen.model.ExamGradingResult
import com.tringuyen.model.StudentRecord
import com.tringuyen.model.ThemeMode
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.io.FileOutputStream

/**
 * Quản lý thư mục hoạt động trực tiếp trong ./files của phần mềm DDB Grading Assistant:
 * - ./files/AnhGocBaiLam/{MSSV}/trang_01_...jpg
 * - ./files/AnhBaiLamDaCham/{MSSV}/graded_page_1.jpg
 * - ./files/KetQuaChamThi/KetQuaChamThi_<timestamp>.csv & BaoCaoChamThi_<timestamp>.pdf
 * - ./files/ThongTinPhienLamViec/students_session.json, activity_logs.json, session_config.json...
 * - ./files/analyzed_answer_key.json
 */
class WorkspaceStorageManager(private val context: Context) {

    val rootWorkspaceDir: File by lazy {
        (context.getExternalFilesDir(null) ?: context.filesDir).apply {
            if (!exists()) mkdirs()
        }
    }

    val anhGocBaiLamDir: File
        get() = File(rootWorkspaceDir, "AnhGocBaiLam").apply { if (!exists()) mkdirs() }

    val anhBaiLamDaChamDir: File
        get() = File(rootWorkspaceDir, "AnhBaiLamDaCham").apply { if (!exists()) mkdirs() }

    val ketQuaChamThiDir: File
        get() = File(rootWorkspaceDir, "KetQuaChamThi").apply { if (!exists()) mkdirs() }

    val thongTinPhienLamViecDir: File
        get() = File(rootWorkspaceDir, "ThongTinPhienLamViec").apply { if (!exists()) mkdirs() }

    // Tập tin lưu kết quả phân tích đáp án đặt trong thư mục chung ./files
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
        val isSettingsVisible: Boolean,
        val totalProcessInputTokens: Long = 0L,
        val totalProcessOutputTokens: Long = 0L,
        val totalProcessCachedInputTokens: Long = 0L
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
                put("totalProcessInputTokens", config.totalProcessInputTokens)
                put("totalProcessOutputTokens", config.totalProcessOutputTokens)
                put("totalProcessCachedInputTokens", config.totalProcessCachedInputTokens)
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
                    "gemini-2.5-flash-lite",
                    "gemini-2.0-flash",
                    "gemini-1.5-pro",
                    "gemini-1.5-flash"
                ),
                userGradingNotes = "Châm chước lỗi ký hiệu nếu đúng bản chất CSDL phân tán. Kiểm tra kỹ ký hiệu đại số quan hệ, cây truy vấn tối ưu và mức độ trong suốt phân đoạn / ánh xạ địa phương.",
                themeMode = ThemeMode.SYSTEM,
                isSettingsVisible = true,
                totalProcessInputTokens = 0L,
                totalProcessOutputTokens = 0L,
                totalProcessCachedInputTokens = 0L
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
                models.addAll(listOf("gemini-2.5-flash", "gemini-2.5-pro", "gemini-2.5-flash-lite", "gemini-2.0-flash"))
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
                isSettingsVisible = obj.optBoolean("isSettingsVisible", true),
                totalProcessInputTokens = obj.optLong("totalProcessInputTokens", 0L).coerceAtLeast(0L),
                totalProcessOutputTokens = obj.optLong("totalProcessOutputTokens", 0L).coerceAtLeast(0L),
                totalProcessCachedInputTokens = obj.optLong("totalProcessCachedInputTokens", 0L).coerceAtLeast(0L)
            )
        }.getOrElse {
            SessionConfig(
                apiKey = defaultApiKey,
                selectedModel = "gemini-2.5-flash",
                availableModels = listOf("gemini-2.5-flash", "gemini-2.5-pro"),
                userGradingNotes = "",
                themeMode = ThemeMode.SYSTEM,
                isSettingsVisible = true,
                totalProcessInputTokens = 0L,
                totalProcessOutputTokens = 0L,
                totalProcessCachedInputTokens = 0L
            )
        }
    }

    // ------------------- ĐÁP ÁN (BƯỚC 1) -------------------

    fun hasSavedAnswerKey(): Boolean = answerKeyFile.exists()

    fun saveAnswerKey(analysis: AnswerKeyAnalysis) {
        ensureDirectoriesExist()
        val jsonStr = analysis.toJson().toString(2)
        answerKeyFile.writeText(jsonStr, Charsets.UTF_8)
        File(thongTinPhienLamViecDir, "analyzed_answer_key_backup.json").writeText(jsonStr, Charsets.UTF_8)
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
                obj.optString("sourceFileName", ""),
                obj.optString("sourceFormat", ""),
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
}
