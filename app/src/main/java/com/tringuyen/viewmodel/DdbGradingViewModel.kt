package com.tringuyen.viewmodel

import android.app.Application
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.net.Uri
import androidx.core.content.FileProvider
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.tringuyen.BuildConfig
import com.tringuyen.data.DocumentImportParser
import com.tringuyen.data.ExamImageAnnotator
import com.tringuyen.data.ExportReportGenerator
import com.tringuyen.data.GeminiCloudService
import com.tringuyen.data.WorkspaceStorageManager
import com.tringuyen.model.ActivityLogEntry
import com.tringuyen.model.AnswerKeyAnalysis
import com.tringuyen.model.LogCategory
import com.tringuyen.model.MainNavTab
import com.tringuyen.model.StudentFilterTab
import com.tringuyen.model.StudentRecord
import com.tringuyen.model.ThemeMode
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File

data class DdbUiState(
    val themeMode: ThemeMode = ThemeMode.SYSTEM,
    val isSettingsVisible: Boolean = true,
    val apiKeyInput: String = "",
    val availableModels: List<String> = listOf(
        "gemini-2.5-flash",
        "gemini-2.5-pro",
        "gemini-2.5-flash-lite",
        "gemini-2.0-flash",
        "gemini-1.5-pro",
        "gemini-1.5-flash"
    ),
    val selectedModel: String = "gemini-2.5-flash",
    val isScanningModels: Boolean = false,
    val userGradingNotes: String = "",

    // Bước 1: Đáp án & Barem
    val answerKeyAnalysis: AnswerKeyAnalysis? = null,
    val isAnalyzingAnswerKey: Boolean = false,
    val showReanalyzeConfirmDialog: Boolean = false,

    // Bước 2 & 3: Danh sách lớp & Ảnh bài làm
    val students: List<StudentRecord> = emptyList(),
    val selectedStudentFilterTab: StudentFilterTab = StudentFilterTab.ALL,
    val activeCameraStudentMssv: String? = null,
    val showRetakeConfirmStudentMssv: String? = null,
    val showClearClassConfirmDialog: Boolean = false,
    val isClearingClass: Boolean = false,
    val lastBackupZipPath: String? = null,

    // Bước 4: Tiến trình chấm bài
    val isGradingBatch: Boolean = false,
    val isStopGradingRequested: Boolean = false,
    val currentGradingMssv: String? = null,
    val gradingProgressCurrent: Int = 0,
    val gradingProgressTotal: Int = 0,
    val gradingProgressFraction: Float = 0f,
    val gradingSubStepLabel: String = "",
    val statusBannerMessage: String = "Sẵn sàng chấm thi môn Cơ sở dữ liệu phân tán",

    // Xem chi tiết bài làm đã chấm / Vẽ lại thông tin chấm
    val inspectingStudentMssv: String? = null,
    val redrawSeedMap: Map<String, Int> = emptyMap(),

    // Bước 5: Xuất kết quả CSV & PDF
    val isExporting: Boolean = false,
    val lastExportedCsvPath: String? = null,
    val lastExportedPdfPath: String? = null,

    // Nhật ký hoạt động & Điều hướng
    val activityLogs: List<ActivityLogEntry> = emptyList(),
    val currentNavTab: MainNavTab = MainNavTab.WORKSPACE,
    val workspaceRootPath: String = "",

    // Thống kê Token toàn bộ quá trình thi (Phân tích đáp án + Chấm tất cả bài thi)
    val totalProcessInputTokens: Long = 0L,
    val totalProcessOutputTokens: Long = 0L,
    val totalProcessCachedInputTokens: Long = 0L
) {
    val totalProcessTokens: Long
        get() = totalProcessInputTokens + totalProcessOutputTokens
}

class DdbGradingViewModel(application: Application) : AndroidViewModel(application) {

    val storageManager = WorkspaceStorageManager(application.applicationContext)
    private val geminiService = GeminiCloudService()

    private val _uiState = MutableStateFlow(DdbUiState())
    val uiState: StateFlow<DdbUiState> = _uiState.asStateFlow()

    init {
        restoreFullWorkspaceSession()
    }

    /**
     * Tự động kiểm tra và khôi phục phiên làm việc từ thư mục ./files:
     * - ./files/ThongTinPhienLamViec (cấu hình, danh sách SV nếu người dùng đã nhập trước đó, nhật ký hoạt động)
     * - ./files/analyzed_answer_key.json (tập tin đáp án đã phân tích trước đó, không nạp sẵn dữ liệu mẫu)
     * - ./files/AnhGocBaiLam & ./files/AnhBaiLamDaCham
     */
    private fun restoreFullWorkspaceSession() {
        viewModelScope.launch(Dispatchers.IO) {
            storageManager.ensureDirectoriesExist()
            val defaultKey = runCatching {
                val k = BuildConfig.GEMINI_API_KEY.trim()
                if (k != "MY_GEMINI_API_KEY") k else ""
            }.getOrDefault("")

            val savedConfig = storageManager.loadSessionConfig(defaultKey)
            val savedLogs = storageManager.loadActivityLogs()

            // Bước 1: Chỉ tải lại tập tin đáp án nếu người dùng đã từng nhập và phân tích trước đó
            val answerKey = storageManager.loadSavedAnswerKey()

            // Bước 2: Chỉ tải lại danh sách sinh viên nếu người dùng đã từng nhập CSV trước đó
            val studentsList = storageManager.loadStudents()

            val minProcessInputTokens = studentsList.sumOf { it.gradingResult?.inputTokens?.toLong() ?: 0L } +
                (answerKey?.inputTokens?.toLong() ?: 0L)
            val minProcessOutputTokens = studentsList.sumOf { it.gradingResult?.outputTokens?.toLong() ?: 0L } +
                (answerKey?.outputTokens?.toLong() ?: 0L)
            val minProcessCachedTokens = studentsList.sumOf { it.gradingResult?.cachedInputTokens?.toLong() ?: 0L } +
                (answerKey?.cachedInputTokens?.toLong() ?: 0L)

            _uiState.update { state ->
                state.copy(
                    themeMode = savedConfig.themeMode,
                    isSettingsVisible = savedConfig.isSettingsVisible,
                    apiKeyInput = savedConfig.apiKey,
                    availableModels = savedConfig.availableModels,
                    selectedModel = savedConfig.selectedModel,
                    userGradingNotes = savedConfig.userGradingNotes,
                    answerKeyAnalysis = answerKey,
                    students = studentsList,
                    activityLogs = savedLogs,
                    workspaceRootPath = storageManager.rootWorkspaceDir.absolutePath,
                    totalProcessInputTokens = maxOf(savedConfig.totalProcessInputTokens, minProcessInputTokens),
                    totalProcessOutputTokens = maxOf(savedConfig.totalProcessOutputTokens, minProcessOutputTokens),
                    totalProcessCachedInputTokens = maxOf(savedConfig.totalProcessCachedInputTokens, minProcessCachedTokens)
                )
            }

            if (answerKey != null) {
                val summary = answerKey.items.joinToString(", ") { "${it.id} (${it.maxScore}đ)" }
                appendLog(
                    LogCategory.STORAGE,
                    "Đã tự động tải lại Đáp án '${answerKey.sourceFileName}': $summary (Tổng: ${answerKey.totalScore}đ)."
                )
            } else {
                appendLog(
                    LogCategory.INFO,
                    "Chưa có dữ liệu Đáp án. Vui lòng bấm 'Nhập Đáp án' ở Bước 1 để tải file PDF/Word/MD/TXT."
                )
            }

            if (studentsList.isNotEmpty()) {
                val gradedCount = studentsList.count { it.isGraded }
                appendLog(
                    LogCategory.STORAGE,
                    "Đã tải lại danh sách lớp gồm ${studentsList.size} sinh viên (Đã chấm: $gradedCount, Chưa chấm: ${studentsList.size - gradedCount})."
                )
            } else {
                appendLog(
                    LogCategory.INFO,
                    "Danh sách lớp đang trống. Vui lòng bấm 'Nhập DS lớp' ở Bước 2 để tải file CSV (MSSV; Họ và tên)."
                )
            }
        }
    }

    private fun persistConfig() {
        val s = _uiState.value
        storageManager.saveSessionConfig(
            WorkspaceStorageManager.SessionConfig(
                apiKey = s.apiKeyInput,
                selectedModel = s.selectedModel,
                availableModels = s.availableModels,
                userGradingNotes = s.userGradingNotes,
                themeMode = s.themeMode,
                isSettingsVisible = s.isSettingsVisible,
                totalProcessInputTokens = s.totalProcessInputTokens,
                totalProcessOutputTokens = s.totalProcessOutputTokens,
                totalProcessCachedInputTokens = s.totalProcessCachedInputTokens
            )
        )
    }

    fun appendLog(category: LogCategory, message: String, technicalDetail: String = "") {
        val entry = ActivityLogEntry(
            id = "${System.currentTimeMillis()}_${System.nanoTime() % 10000}",
            timestamp = System.currentTimeMillis(),
            category = category,
            message = message,
            technicalDetail = technicalDetail
        )
        _uiState.update { state ->
            val updated = (state.activityLogs + entry).takeLast(250)
            storageManager.saveActivityLogs(updated)
            state.copy(
                activityLogs = updated,
                statusBannerMessage = "${category.emoji} $message"
            )
        }
    }

    // ------------------- GIAO DIỆN & CÀI ĐẶT -------------------

    fun cycleThemeMode() {
        val nextMode = _uiState.value.themeMode.next()
        _uiState.update { it.copy(themeMode = nextMode) }
        persistConfig()
        appendLog(LogCategory.INFO, "Đã chuyển giao diện sang: ${nextMode.label}.")
    }

    fun toggleSettingsVisibility() {
        val nextVal = !_uiState.value.isSettingsVisible
        _uiState.update { it.copy(isSettingsVisible = nextVal) }
        persistConfig()
    }

    fun updateApiKeyInput(newKey: String) {
        _uiState.update { it.copy(apiKeyInput = newKey) }
        persistConfig()
    }

    fun selectModel(modelName: String) {
        _uiState.update { it.copy(selectedModel = modelName) }
        persistConfig()
        appendLog(LogCategory.AI, "Đã chọn mô hình AI chấm thi: $modelName")
    }

    fun updateUserGradingNotes(notes: String) {
        _uiState.update { it.copy(userGradingNotes = notes) }
        persistConfig()
    }

    fun selectNavTab(tab: MainNavTab) {
        _uiState.update { it.copy(currentNavTab = tab) }
    }

    fun selectStudentFilterTab(tab: StudentFilterTab) {
        _uiState.update { it.copy(selectedStudentFilterTab = tab) }
    }

    fun scanCloudModels() {
        if (_uiState.value.isScanningModels) return
        viewModelScope.launch {
            _uiState.update { it.copy(isScanningModels = true) }
            appendLog(LogCategory.AI, "Đang kết nối Gemini Cloud để quét danh sách mô hình...")

            val result = geminiService.scanAvailableModels(_uiState.value.apiKeyInput)
            result.onSuccess { models ->
                val chosen = if (models.contains(_uiState.value.selectedModel)) {
                    _uiState.value.selectedModel
                } else {
                    models.first()
                }
                _uiState.update {
                    it.copy(
                        isScanningModels = false,
                        availableModels = models,
                        selectedModel = chosen
                    )
                }
                persistConfig()
                appendLog(
                    LogCategory.SUCCESS,
                    "Quét thành công ${models.size} mô hình Gemini! Đang chọn: $chosen"
                )
            }.onFailure { err ->
                _uiState.update { it.copy(isScanningModels = false) }
                appendLog(
                    LogCategory.ERROR,
                    "Quét mô hình thất bại: ${err.localizedMessage ?: "Lỗi kết nối API"}"
                )
            }
        }
    }

    // ------------------- BƯỚC 1: NHẬP & PHÂN TÍCH ĐÁP ÁN -------------------

    fun importAnswerKeyUri(context: Context, uri: Uri) {
        viewModelScope.launch {
            _uiState.update { it.copy(isAnalyzingAnswerKey = true) }
            try {
                val imported = withContext(Dispatchers.IO) {
                    DocumentImportParser.importAnswerKeyDocument(context, uri)
                }
                val prebuiltJsonAnalysis = withContext(Dispatchers.IO) {
                    DocumentImportParser.tryParseAtomicRubricJson(imported.fileName, imported.extractedText)
                }
                if (prebuiltJsonAnalysis != null) {
                    withContext(Dispatchers.IO) {
                        storageManager.deleteSavedAnswerKeyFile()
                        storageManager.saveAnswerKey(prebuiltJsonAnalysis)
                    }
                    _uiState.update {
                        it.copy(
                            answerKeyAnalysis = prebuiltJsonAnalysis,
                            isAnalyzingAnswerKey = false
                        )
                    }
                    val qSummary = prebuiltJsonAnalysis.items.joinToString(", ") { "${it.id}: ${it.maxScore}đ" }
                    appendLog(
                        LogCategory.SUCCESS,
                        "Đã xóa đáp án cũ và nạp trực tiếp Atomic Rubric JSON mới '${imported.fileName}' (${prebuiltJsonAnalysis.items.size} mục chấm, ${prebuiltJsonAnalysis.totalAtomicCriteriaCount} quy tắc/tiêu chí nguyên tử, bước ${prebuiltJsonAnalysis.gradingStep}đ, tổng ${prebuiltJsonAnalysis.totalScore}đ, tốn 0 token AI): $qSummary"
                    )
                    return@launch
                }

                appendLog(
                    LogCategory.INFO,
                    "Đã đọc tập tin đáp án mới '${imported.fileName}' (${imported.format}). Đang phân tích các câu hỏi và số điểm..."
                )

                val analysisResult = geminiService.analyzeAnswerKeyWithAi(
                    apiKeyInput = _uiState.value.apiKeyInput,
                    modelName = _uiState.value.selectedModel,
                    fileName = imported.fileName,
                    format = imported.format,
                    rawText = imported.extractedText,
                    pdfBase64 = imported.pdfBase64,
                    renderedBitmaps = imported.renderedPageBitmaps,
                    userNotes = _uiState.value.userGradingNotes
                )

                analysisResult.onSuccess { analysis ->
                    withContext(Dispatchers.IO) {
                        storageManager.deleteSavedAnswerKeyFile()
                        storageManager.saveAnswerKey(analysis)
                    }
                    _uiState.update {
                        it.copy(
                            answerKeyAnalysis = analysis,
                            isAnalyzingAnswerKey = false,
                            totalProcessInputTokens = it.totalProcessInputTokens + analysis.inputTokens,
                            totalProcessOutputTokens = it.totalProcessOutputTokens + analysis.outputTokens,
                            totalProcessCachedInputTokens = it.totalProcessCachedInputTokens + analysis.cachedInputTokens
                        )
                    }
                    persistConfig()
                    val qSummary = analysis.items.joinToString(", ") { "${it.id}: ${it.maxScore}đ" }
                    val tokenSuffix = if (analysis.totalTokens > 0) {
                        " [Token: In ${analysis.inputTokens} | Out ${analysis.outputTokens} | Tổng ${analysis.totalTokens}]"
                    } else ""
                    appendLog(
                        LogCategory.SUCCESS,
                        "Đã xóa đáp án cũ và nén Đáp án mới thành Atomic Rubric (${analysis.items.size} câu/ý, ${analysis.totalAtomicCriteriaCount} tiêu chí nguyên tử, bước ${analysis.gradingStep}đ, tổng ${analysis.totalScore}đ): $qSummary$tokenSuffix"
                    )
                }.onFailure { e ->
                    val localAnalysis = withContext(Dispatchers.IO) {
                        storageManager.deleteSavedAnswerKeyFile()
                        geminiService.parseAnswerKeyStructuredLocally(
                            fileName = imported.fileName,
                            format = imported.format,
                            rawText = imported.extractedText
                        ).also { storageManager.saveAnswerKey(it) }
                    }
                    _uiState.update {
                        it.copy(
                            answerKeyAnalysis = localAnalysis,
                            isAnalyzingAnswerKey = false
                        )
                    }
                    val qSummary = localAnalysis.items.joinToString(", ") { "${it.id}: ${it.maxScore}đ" }
                    appendLog(
                        LogCategory.WARNING,
                        "Đã thay thế đáp án cũ bằng cấu trúc đáp án mới ($qSummary). Lưu ý AI Cloud: ${e.localizedMessage}"
                    )
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                _uiState.update { it.copy(isAnalyzingAnswerKey = false) }
                appendLog(LogCategory.ERROR, "Lỗi nhập tập tin đáp án: ${e.localizedMessage}")
            }
        }
    }

    fun requestReanalyzeAnswerKey() {
        if (_uiState.value.answerKeyAnalysis == null && !storageManager.hasSavedAnswerKey()) {
            appendLog(LogCategory.WARNING, "Chưa có tập tin đáp án nào được nhập để phân tích lại.")
            return
        }
        _uiState.update { it.copy(showReanalyzeConfirmDialog = true) }
    }

    fun dismissReanalyzeConfirmDialog() {
        _uiState.update { it.copy(showReanalyzeConfirmDialog = false) }
    }

    fun confirmReanalyzeAnswerKey() {
        viewModelScope.launch {
            val currentKey = _uiState.value.answerKeyAnalysis
            _uiState.update {
                it.copy(
                    showReanalyzeConfirmDialog = false,
                    isAnalyzingAnswerKey = true
                )
            }

            withContext(Dispatchers.IO) {
                storageManager.deleteSavedAnswerKeyFile()
            }
            appendLog(
                LogCategory.STORAGE,
                "Đã xóa tập tin đáp án cũ (./files/analyzed_answer_key.json). Đang phân tích lại đáp án..."
            )

            val cachedSource = withContext(Dispatchers.IO) { storageManager.getCachedRawAnswerSource() }
            val fileName = currentKey?.sourceFileName ?: cachedSource?.first.orEmpty()
            val format = currentKey?.sourceFormat ?: cachedSource?.second.orEmpty()
            val rawContent = currentKey?.rawContent?.ifBlank { cachedSource?.third.orEmpty() }.orEmpty()

            if (rawContent.isBlank() && fileName.isBlank()) {
                _uiState.update {
                    it.copy(
                        answerKeyAnalysis = null,
                        isAnalyzingAnswerKey = false
                    )
                }
                appendLog(LogCategory.WARNING, "Đã xóa đáp án cũ. Vui lòng chọn tập tin đáp án mới để phân tích.")
                return@launch
            }

            val result = geminiService.analyzeAnswerKeyWithAi(
                apiKeyInput = _uiState.value.apiKeyInput,
                modelName = _uiState.value.selectedModel,
                fileName = fileName,
                format = format,
                rawText = rawContent,
                userNotes = _uiState.value.userGradingNotes
            )

            result.onSuccess { newAnalysis ->
                withContext(Dispatchers.IO) {
                    storageManager.saveAnswerKey(newAnalysis)
                }
                _uiState.update {
                    it.copy(
                        answerKeyAnalysis = newAnalysis,
                        isAnalyzingAnswerKey = false,
                        totalProcessInputTokens = it.totalProcessInputTokens + newAnalysis.inputTokens,
                        totalProcessOutputTokens = it.totalProcessOutputTokens + newAnalysis.outputTokens,
                        totalProcessCachedInputTokens = it.totalProcessCachedInputTokens + newAnalysis.cachedInputTokens
                    )
                }
                persistConfig()
                val qSummary = newAnalysis.items.joinToString(", ") { "${it.id}: ${it.maxScore}đ" }
                val tokenSuffix = if (newAnalysis.totalTokens > 0) {
                    " [Token: In ${newAnalysis.inputTokens} | Out ${newAnalysis.outputTokens} | Tổng ${newAnalysis.totalTokens}]"
                } else ""
                appendLog(
                    LogCategory.SUCCESS,
                    "Đã phân tích & nén lại Atomic Rubric thành công ($qSummary, ${newAnalysis.totalAtomicCriteriaCount} tiêu chí nguyên tử, tổng ${newAnalysis.totalScore}đ)$tokenSuffix."
                )
            }.onFailure { err ->
                val fallback = withContext(Dispatchers.IO) {
                    geminiService.parseAnswerKeyStructuredLocally(fileName, format, rawContent).also {
                        storageManager.saveAnswerKey(it)
                    }
                }
                _uiState.update {
                    it.copy(
                        answerKeyAnalysis = fallback,
                        isAnalyzingAnswerKey = false
                    )
                }
                appendLog(
                    LogCategory.WARNING,
                    "Đã tạo lại tập tin phân tích đáp án (${fallback.items.size} câu/ý). Chi tiết AI: ${err.localizedMessage}"
                )
            }
        }
    }

    // ------------------- BƯỚC 2: NHẬP & XÓA DANH SÁCH LỚP (CSV) -------------------

    fun importStudentListCsvUri(context: Context, uri: Uri) {
        viewModelScope.launch {
            try {
                val fileName = DocumentImportParser.getFileName(context, uri)
                val parsedStudents = withContext(Dispatchers.IO) {
                    DocumentImportParser.parseStudentListCsv(context, uri, storageManager)
                }
                if (parsedStudents.isEmpty()) {
                    appendLog(
                        LogCategory.ERROR,
                        "Tập tin CSV '$fileName' không có dòng dữ liệu hợp lệ (cần ít nhất 2 cột: MSSV và Họ tên)."
                    )
                    return@launch
                }

                val existingMap = _uiState.value.students.associateBy { it.mssv }
                val mergedStudents = parsedStudents.map { newSt ->
                    val old = existingMap[newSt.mssv]
                    if (old != null) {
                        newSt.copy(
                            originalImagePaths = storageManager.listOriginalImagesForStudent(newSt.mssv),
                            gradedImagePaths = storageManager.listGradedImagesForStudent(newSt.mssv),
                            gradingResult = old.gradingResult
                        )
                    } else {
                        newSt
                    }
                }

                withContext(Dispatchers.IO) {
                    storageManager.saveStudents(mergedStudents)
                }

                _uiState.update { it.copy(students = mergedStudents) }
                appendLog(
                    LogCategory.SUCCESS,
                    "Đã nhập danh sách lớp từ '$fileName' gồm ${mergedStudents.size} sinh viên vào ./files/ThongTinPhienLamViec."
                )
            } catch (e: Exception) {
                appendLog(LogCategory.ERROR, "Lỗi đọc tập tin CSV danh sách lớp: ${e.localizedMessage}")
            }
        }
    }

    fun requestClearClassList() {
        val state = _uiState.value
        if (state.isGradingBatch) {
            appendLog(LogCategory.WARNING, "Đang trong quá trình chấm bài. Vui lòng bấm 'Dừng chấm' trước khi xóa danh sách lớp.")
            return
        }
        val hasAnyDiskFiles = storageManager.studentsFile.exists() ||
            (storageManager.anhGocBaiLamDir.listFiles()?.isNotEmpty() == true) ||
            (storageManager.anhBaiLamDaChamDir.listFiles()?.isNotEmpty() == true) ||
            (storageManager.ketQuaChamThiDir.listFiles()?.isNotEmpty() == true)
        if (state.students.isEmpty() && !hasAnyDiskFiles) {
            appendLog(LogCategory.INFO, "Danh sách lớp hiện đang trống, sẵn sàng để nhập lớp mới.")
            return
        }
        _uiState.update { it.copy(showClearClassConfirmDialog = true) }
    }

    fun dismissClearClassConfirmDialog() {
        _uiState.update { it.copy(showClearClassConfirmDialog = false) }
    }

    fun confirmBackupAndClearClassList() {
        if (_uiState.value.isClearingClass) return
        viewModelScope.launch {
            val currentState = _uiState.value
            val classHint = currentState.students
                .firstOrNull { it.className.isNotBlank() }
                ?.className
                .orEmpty()
            val oldStudentCount = currentState.students.size
            val preservedAnswerKey = currentState.answerKeyAnalysis

            _uiState.update {
                it.copy(
                    showClearClassConfirmDialog = false,
                    isClearingClass = true
                )
            }

            try {
                val backupRes = withContext(Dispatchers.IO) {
                    storageManager.backupAndClearCurrentClassData(classHint)
                }

                val answerKeyInTokens = preservedAnswerKey?.inputTokens?.toLong() ?: 0L
                val answerKeyOutTokens = preservedAnswerKey?.outputTokens?.toLong() ?: 0L
                val answerKeyCachedTokens = preservedAnswerKey?.cachedInputTokens?.toLong() ?: 0L

                _uiState.update {
                    it.copy(
                        students = emptyList(),
                        selectedStudentFilterTab = StudentFilterTab.ALL,
                        activeCameraStudentMssv = null,
                        showRetakeConfirmStudentMssv = null,
                        inspectingStudentMssv = null,
                        redrawSeedMap = emptyMap(),
                        lastExportedCsvPath = null,
                        lastExportedPdfPath = null,
                        activityLogs = emptyList(),
                        isClearingClass = false,
                        lastBackupZipPath = backupRes.backupZipFile.absolutePath,
                        totalProcessInputTokens = answerKeyInTokens,
                        totalProcessOutputTokens = answerKeyOutTokens,
                        totalProcessCachedInputTokens = answerKeyCachedTokens
                    )
                }
                persistConfig()

                val preservedKeySummary = preservedAnswerKey?.let {
                    "Giữ nguyên Đáp án đã nén '${it.sourceFileName}' (${it.items.size} mục • ${it.totalScore}đ)"
                } ?: "Giữ nguyên Cấu hình AI & Lưu ý chấm bài"

                appendLog(
                    LogCategory.STORAGE,
                    "Đã nén backup lớp cũ ($oldStudentCount SV, ${backupRes.archivedEntryCount} file) vào ./files/BackupLopCu/${backupRes.backupZipFile.name} và xóa sạch dữ liệu lớp cũ. $preservedKeySummary để sẵn sàng chấm lớp mới!"
                )
            } catch (e: Exception) {
                _uiState.update { it.copy(isClearingClass = false) }
                appendLog(
                    LogCategory.ERROR,
                    "Lỗi khi nén backup & xóa danh sách lớp cũ: ${e.localizedMessage}"
                )
            }
        }
    }

    // ------------------- BƯỚC 3: CHỤP ẢNH BÀI LÀM HOẶC CHỌN ẢNH CÓ SẴN -------------------

    fun openCameraForStudent(mssv: String, clearExistingFirst: Boolean = false) {
        viewModelScope.launch {
            if (clearExistingFirst) {
                withContext(Dispatchers.IO) {
                    storageManager.clearStudentOriginalAndGradedImages(mssv)
                }
                refreshStudentFilesInState(mssv, resetGradingResult = true)
                appendLog(
                    LogCategory.CAMERA,
                    "Đã xóa ảnh bài làm cũ của SV $mssv để chụp lại từ đầu."
                )
            }
            _uiState.update {
                it.copy(
                    activeCameraStudentMssv = mssv,
                    showRetakeConfirmStudentMssv = null
                )
            }
        }
    }

    fun askConfirmRetakeFromScratch(mssv: String) {
        _uiState.update { it.copy(showRetakeConfirmStudentMssv = mssv) }
    }

    fun dismissRetakeConfirmDialog() {
        _uiState.update { it.copy(showRetakeConfirmStudentMssv = null) }
    }

    fun closeCameraCaptureSession() {
        val mssv = _uiState.value.activeCameraStudentMssv
        _uiState.update { it.copy(activeCameraStudentMssv = null) }
        if (mssv != null) {
            val count = storageManager.listOriginalImagesForStudent(mssv).size
            appendLog(
                LogCategory.CAMERA,
                "Hoàn thành chụp ảnh bài thi cho SV $mssv ($count trang tại ./files/AnhGocBaiLam/$mssv)."
            )
        }
    }

    fun saveCapturedExamPageBitmap(mssv: String, bitmap: Bitmap) {
        viewModelScope.launch(Dispatchers.IO) {
            val savedFile = storageManager.saveStudentOriginalPageBitmap(mssv, bitmap)
            refreshStudentFilesInState(mssv, resetGradingResult = false)
            appendLog(
                LogCategory.CAMERA,
                "Đã lưu trang ảnh '${savedFile.name}' vào ./files/AnhGocBaiLam/$mssv."
            )
        }
    }

    fun importGalleryImagesForStudent(context: Context, mssv: String, uris: List<Uri>) {
        if (uris.isEmpty()) return
        viewModelScope.launch(Dispatchers.IO) {
            var addedCount = 0
            uris.forEach { uri ->
                runCatching {
                    context.contentResolver.openInputStream(uri)?.use { stream ->
                        val bmp = BitmapFactory.decodeStream(stream)
                        if (bmp != null) {
                            storageManager.saveStudentOriginalPageBitmap(mssv, bmp)
                            addedCount++
                        }
                    }
                }
            }
            refreshStudentFilesInState(mssv, resetGradingResult = false)
            appendLog(
                LogCategory.CAMERA,
                "Đã thêm $addedCount ảnh bài làm vào ./files/AnhGocBaiLam/$mssv."
            )
        }
    }

    private fun refreshStudentFilesInState(mssv: String, resetGradingResult: Boolean) {
        val origPaths = storageManager.listOriginalImagesForStudent(mssv)
        val gradedPaths = storageManager.listGradedImagesForStudent(mssv)
        _uiState.update { state ->
            val updatedList = state.students.map { st ->
                if (st.mssv == mssv) {
                    st.copy(
                        originalImagePaths = origPaths,
                        gradedImagePaths = gradedPaths,
                        gradingResult = if (resetGradingResult) null else st.gradingResult,
                        cachedOcrTranscript = if (resetGradingResult) "" else st.cachedOcrTranscript
                    )
                } else st
            }
            storageManager.saveStudents(updatedList)
            state.copy(students = updatedList)
        }
    }

    // ------------------- BƯỚC 4: CHẤM BÀI HÀNG LOẠT & DỪNG CHẤM -------------------

    fun startOrStopBatchGrading() {
        val currentState = _uiState.value
        if (currentState.isGradingBatch) {
            _uiState.update { it.copy(isStopGradingRequested = true) }
            appendLog(
                LogCategory.WARNING,
                "Đã nhận lệnh DỪNG CHẤM. Hệ thống sẽ dừng lại ngay sau khi chấm xong bài hiện tại (${currentState.currentGradingMssv ?: "..."})."
            )
            return
        }

        val answerKey = currentState.answerKeyAnalysis
        if (answerKey == null) {
            appendLog(LogCategory.ERROR, "Chưa có Đáp án! Vui lòng nhập đáp án ở Bước 1 trước khi chấm bài.")
            return
        }

        val ungradedWithImages = currentState.students.filter { !it.isGraded && it.hasOriginalImages }
        if (ungradedWithImages.isEmpty()) {
            val ungradedTotal = currentState.students.count { !it.isGraded }
            if (ungradedTotal == 0 && currentState.students.isNotEmpty()) {
                appendLog(LogCategory.INFO, "Tất cả ${currentState.students.size} sinh viên trong danh sách lớp đều đã được chấm điểm!")
            } else {
                appendLog(
                    LogCategory.WARNING,
                    "Không có bài thi chưa chấm nào có ảnh bài làm. Hãy chụp ảnh hoặc chọn ảnh cho sinh viên ở Bước 3."
                )
            }
            return
        }

        val effectiveKey = geminiService.resolveEffectiveApiKey(currentState.apiKeyInput)
        if (effectiveKey.isBlank()) {
            appendLog(
                LogCategory.ERROR,
                "Vui lòng nhập chuỗi Gemini API Key vào khung cài đặt trước khi bấm Chấm bài."
            )
            return
        }

        viewModelScope.launch {
            val totalCount = ungradedWithImages.size.coerceAtLeast(1)
            fun computeBatchFraction(studentIndex: Int, subFraction: Float): Float {
                return ((studentIndex.toFloat() + subFraction.coerceIn(0f, 1f)) / totalCount.toFloat())
                    .coerceIn(0f, 1f)
            }

            _uiState.update {
                it.copy(
                    isGradingBatch = true,
                    isStopGradingRequested = false,
                    gradingProgressCurrent = 0,
                    gradingProgressTotal = totalCount,
                    gradingProgressFraction = 0.01f,
                    gradingSubStepLabel = "Khởi tạo phiên chấm loạt $totalCount bài thi..."
                )
            }

            appendLog(
                LogCategory.AI,
                "Bắt đầu chấm loạt $totalCount bài thi bằng mô hình '${currentState.selectedModel}'..."
            )

            for ((index, student) in ungradedWithImages.withIndex()) {
                _uiState.update {
                    it.copy(
                        currentGradingMssv = student.mssv,
                        gradingProgressCurrent = index + 1,
                        gradingProgressFraction = computeBatchFraction(index, 0.06f),
                        gradingSubStepLabel = "Chuẩn bị & mã hóa ${student.originalImagePaths.size} trang ảnh bài làm..."
                    )
                }

                appendLog(
                    LogCategory.AI,
                    "Đang chấm (${index + 1}/$totalCount): SV ${student.fullName} (${student.mssv}) gồm ${student.originalImagePaths.size} trang..."
                )

                // Ticker cập nhật mượt thanh tiến trình và thời gian thực trong lúc chờ phản hồi từ Gemini Cloud
                val tickerStartTime = System.currentTimeMillis()
                val progressTickerJob = launch {
                    var subFraction = 0.10f
                    while (isActive) {
                        delay(220)
                        val elapsedSec = ((System.currentTimeMillis() - tickerStartTime) / 1000.0)
                        // Tiến dần mượt mà từ 10% lên tối đa 84% của tiến độ sinh viên hiện tại trong khi chờ AI phản hồi
                        subFraction = (subFraction + (0.84f - subFraction) * 0.085f).coerceIn(0.10f, 0.84f)
                        val stageDesc = when {
                            subFraction < 0.28f -> "Đang tải ảnh lên Gemini & đối chiếu Barem..."
                            subFraction < 0.58f -> "AI đang đọc chữ viết tay & chấm từng câu (${String.format("%.1f", elapsedSec)}s)..."
                            else -> "AI đang tổng hợp điểm & kiểm tra bước 0.25đ (${String.format("%.1f", elapsedSec)}s)..."
                        }
                        _uiState.update {
                            it.copy(
                                gradingProgressFraction = computeBatchFraction(index, subFraction),
                                gradingSubStepLabel = stageDesc
                            )
                        }
                    }
                }

                val gradeRes = try {
                    geminiService.gradeStudentExamWithAi(
                        apiKeyInput = _uiState.value.apiKeyInput,
                        modelName = _uiState.value.selectedModel,
                        student = student,
                        answerKey = answerKey,
                        userGradingNotes = _uiState.value.userGradingNotes
                    )
                } finally {
                    progressTickerJob.cancel()
                }

                gradeRes.onSuccess { examResult ->
                    _uiState.update {
                        it.copy(
                            gradingProgressFraction = computeBatchFraction(index, 0.88f),
                            gradingSubStepLabel = "Đang vẽ khung điểm & nhận xét lên ${student.originalImagePaths.size} trang ảnh..."
                        )
                    }

                    val gradedPaths = withContext(Dispatchers.IO) {
                        storageManager.saveStudentTechnicalGradingLog(examResult)
                        ExamImageAnnotator.annotateStudentExamPages(
                            originalPaths = student.originalImagePaths,
                            gradingResult = examResult,
                            storageManager = storageManager,
                            layoutSeed = 0
                        )
                    }

                    _uiState.update { state ->
                        val updatedStudents = state.students.map { st ->
                            if (st.mssv == student.mssv) {
                                st.copy(
                                    gradedImagePaths = gradedPaths,
                                    gradingResult = examResult,
                                    cachedOcrTranscript = examResult.extractedOcrTranscript.ifBlank { st.cachedOcrTranscript }
                                )
                            } else st
                        }
                        storageManager.saveStudents(updatedStudents)
                        state.copy(
                            students = updatedStudents,
                            gradingProgressFraction = computeBatchFraction(index, 1.0f),
                            gradingSubStepLabel = "Hoàn tất SV ${student.mssv}: ${examResult.totalEarnedScore}/${examResult.totalMaxScore}đ",
                            totalProcessInputTokens = state.totalProcessInputTokens + examResult.inputTokens,
                            totalProcessOutputTokens = state.totalProcessOutputTokens + examResult.outputTokens,
                            totalProcessCachedInputTokens = state.totalProcessCachedInputTokens + examResult.cachedInputTokens
                        )
                    }
                    persistConfig()

                    val verifyItems = examResult.itemEvaluations.count { it.needsVerification }
                    val verifyNote = if (verifyItems > 0) " (Có $verifyItems mục màu cam cần xác minh)" else ""
                    val cacheNote = if (examResult.cachedInputTokens > 0) " (Cache: ${examResult.cachedInputTokens})" else ""
                    val tokenNote = if (examResult.totalTokens > 0) {
                        " | Token: In ${examResult.inputTokens}$cacheNote, Out ${examResult.outputTokens}, Tổng ${examResult.totalTokens}"
                    } else ""
                    appendLog(
                        LogCategory.SUCCESS,
                        "Đã chấm xong SV ${student.fullName} (${student.mssv}): ${examResult.totalEarnedScore}/${examResult.totalMaxScore}đ$verifyNote$tokenNote.",
                        technicalDetail = examResult.technicalLog
                    )
                    delay(180)
                }.onFailure { err ->
                    _uiState.update {
                        it.copy(
                            gradingProgressFraction = computeBatchFraction(index, 1.0f),
                            gradingSubStepLabel = "Lỗi chấm SV ${student.mssv}"
                        )
                    }
                    appendLog(
                        LogCategory.ERROR,
                        "Lỗi khi chấm bài SV ${student.fullName} (${student.mssv}): ${err.localizedMessage}"
                    )
                }

                if (_uiState.value.isStopGradingRequested) {
                    appendLog(
                        LogCategory.WARNING,
                        "Đã dừng quá trình chấm bài theo yêu cầu sau khi hoàn tất bài của SV ${student.mssv}."
                    )
                    break
                }
            }

            _uiState.update {
                it.copy(
                    isGradingBatch = false,
                    isStopGradingRequested = false,
                    currentGradingMssv = null,
                    gradingProgressFraction = 0f,
                    gradingSubStepLabel = ""
                )
            }
            appendLog(LogCategory.INFO, "Hoàn tất phiên chấm bài.")
        }
    }

    fun redrawStudentGradedAnnotations(mssv: String) {
        val student = _uiState.value.students.find { it.mssv == mssv } ?: return
        val result = student.gradingResult ?: return
        viewModelScope.launch {
            val nextSeed = (_uiState.value.redrawSeedMap[mssv] ?: 0) + 1
            appendLog(
                LogCategory.STORAGE,
                "Đang vẽ lại các khung thông tin chấm thi (vị trí vùng trống #${nextSeed + 1}) cho SV ${student.fullName} ($mssv)..."
            )
            val newGradedPaths = withContext(Dispatchers.IO) {
                ExamImageAnnotator.annotateStudentExamPages(
                    originalPaths = student.originalImagePaths,
                    gradingResult = result,
                    storageManager = storageManager,
                    layoutSeed = nextSeed
                )
            }
            _uiState.update { state ->
                val updatedStudents = state.students.map { st ->
                    if (st.mssv == mssv) st.copy(gradedImagePaths = newGradedPaths) else st
                }
                storageManager.saveStudents(updatedStudents)
                state.copy(
                    students = updatedStudents,
                    redrawSeedMap = state.redrawSeedMap + (mssv to nextSeed)
                )
            }
            appendLog(
                LogCategory.SUCCESS,
                "Đã vẽ lại khung thông tin chấm cho SV ${student.fullName} ($mssv) tại ./files/AnhBaiLamDaCham/$mssv."
            )
        }
    }

    fun resetSingleStudentGrade(mssv: String) {
        viewModelScope.launch(Dispatchers.IO) {
            storageManager.clearStudentGradedImagesOnly(mssv)
            _uiState.update { state ->
                val updated = state.students.map { st ->
                    if (st.mssv == mssv) {
                        val savedOcr = st.gradingResult?.extractedOcrTranscript?.ifBlank { st.cachedOcrTranscript }
                            ?: st.cachedOcrTranscript
                        st.copy(
                            gradedImagePaths = emptyList(),
                            gradingResult = null,
                            cachedOcrTranscript = savedOcr
                        )
                    } else st
                }
                storageManager.saveStudents(updated)
                state.copy(students = updated)
            }
            appendLog(LogCategory.INFO, "Đã đặt lại trạng thái 'Chưa chấm' cho SV $mssv (giữ lại bản trích xuất OCR bài làm để đối chiếu nhanh khi chấm lại).")
        }
    }

    fun openInspectGradedStudent(mssv: String) {
        _uiState.update { it.copy(inspectingStudentMssv = mssv) }
    }

    fun closeInspectGradedStudent() {
        _uiState.update { it.copy(inspectingStudentMssv = null) }
    }

    // ------------------- BƯỚC 5: XUẤT KẾT QUẢ CSV & BÁO CÁO THỐNG KÊ PDF -------------------

    fun exportAllResultsCsvAndPdf() {
        val state = _uiState.value
        val answerKey = state.answerKeyAnalysis
        if (answerKey == null) {
            appendLog(LogCategory.ERROR, "Chưa có dữ liệu Đáp án để xuất kết quả.")
            return
        }
        if (state.students.isEmpty()) {
            appendLog(LogCategory.ERROR, "Danh sách sinh viên đang trống.")
            return
        }

        viewModelScope.launch {
            _uiState.update { it.copy(isExporting = true) }
            appendLog(
                LogCategory.EXPORT,
                "Đang tạo tập tin KetQuaChamThi_<timestamp>.csv và BaoCaoChamThi_<timestamp>.pdf vào ./files/KetQuaChamThi..."
            )
            try {
                val bundle = withContext(Dispatchers.IO) {
                    ExportReportGenerator.exportCsvAndPdf(
                        students = state.students,
                        answerKey = answerKey,
                        storageManager = storageManager,
                        totalProcessInputTokens = state.totalProcessInputTokens,
                        totalProcessOutputTokens = state.totalProcessOutputTokens
                    )
                }
                _uiState.update {
                    it.copy(
                        isExporting = false,
                        lastExportedCsvPath = bundle.csvFile.absolutePath,
                        lastExportedPdfPath = bundle.pdfFile.absolutePath
                    )
                }
                appendLog(
                    LogCategory.SUCCESS,
                    "Xuất kết quả thành công!\n• CSV: ${bundle.csvFile.name}\n• PDF: ${bundle.pdfFile.name}\nLưu tại: ./files/KetQuaChamThi"
                )
            } catch (e: Exception) {
                _uiState.update { it.copy(isExporting = false) }
                appendLog(LogCategory.ERROR, "Lỗi khi xuất kết quả CSV/PDF: ${e.localizedMessage}")
            }
        }
    }

    fun shareExportedFile(context: Context, filePath: String, mimeType: String) {
        runCatching {
            val file = File(filePath)
            if (!file.exists()) {
                appendLog(LogCategory.ERROR, "Không tìm thấy tập tin: $filePath")
                return
            }
            val uri = FileProvider.getUriForFile(
                context,
                "${context.packageName}.fileprovider",
                file
            )
            val intent = Intent(Intent.ACTION_SEND).apply {
                type = mimeType
                putExtra(Intent.EXTRA_STREAM, uri)
                addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
            }
            context.startActivity(Intent.createChooser(intent, "Chia sẻ tập tin kết quả chấm thi"))
        }.onFailure { e ->
            appendLog(LogCategory.ERROR, "Không thể mở hộp thoại chia sẻ: ${e.localizedMessage}")
        }
    }
}
