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
import com.tringuyen.model.ExamGradingResult
import com.tringuyen.model.LogCategory
import com.tringuyen.model.MainNavTab
import com.tringuyen.model.StudentFilterTab
import com.tringuyen.model.StudentRecord
import com.tringuyen.model.ThemeMode
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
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

    // Bước 4: Tiến trình chấm bài
    val isGradingBatch: Boolean = false,
    val isStopGradingRequested: Boolean = false,
    val currentGradingMssv: String? = null,
    val gradingProgressCurrent: Int = 0,
    val gradingProgressTotal: Int = 0,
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
    val workspaceRootPath: String = ""
)

class DdbGradingViewModel(application: Application) : AndroidViewModel(application) {

    val storageManager = WorkspaceStorageManager(application.applicationContext)
    private val geminiService = GeminiCloudService()

    private val _uiState = MutableStateFlow(DdbUiState())
    val uiState: StateFlow<DdbUiState> = _uiState.asStateFlow()

    init {
        restoreFullWorkspaceSession()
    }

    /**
     * Tự động kiểm tra và khôi phục toàn bộ phiên làm việc từ thư mục lớn:
     * - ThongTinPhienLamViec (cấu hình, danh sách SV, nhật ký hoạt động)
     * - Tập tin đáp án đã phân tích trong thư mục chung (không cần chọn/phân tích lại)
     * - Thư mục AnhGocBaiLam & AnhBaiLamDaCham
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

            // Bước 1: Kiểm tra tập tin đáp án đã lưu trong thư mục chung
            var answerKey = storageManager.loadSavedAnswerKey()
            var loadedKeyFromDisk = true
            if (answerKey == null) {
                loadedKeyFromDisk = false
                answerKey = storageManager.createSampleDdbAnswerKey()
                storageManager.saveAnswerKey(answerKey)
            }

            // Bước 2: Kiểm tra danh sách sinh viên đã lưu
            var studentsList = storageManager.loadStudents()
            var loadedStudentsFromDisk = true
            if (studentsList.isEmpty()) {
                loadedStudentsFromDisk = false
                studentsList = storageManager.createSampleDdbClassStudents()
                storageManager.saveStudents(studentsList)
            }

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
                    workspaceRootPath = storageManager.rootWorkspaceDir.absolutePath
                )
            }

            if (loadedKeyFromDisk) {
                appendLog(
                    LogCategory.STORAGE,
                    "Tự động tải lại tập tin Đáp án đã phân tích từ thư mục chung: ${answerKey.sourceFileName} (${answerKey.items.size} mục chấm, tổng ${answerKey.totalScore}đ)."
                )
            } else {
                appendLog(
                    LogCategory.INFO,
                    "Khởi tạo bộ Đáp án mẫu môn Cơ sở dữ liệu phân tán (${answerKey.items.size} mục chấm). Bạn có thể bấm 'Nhập Đáp án' để tải file DOC/DOCX/PDF/MD/TXT mới."
                )
            }

            if (loadedStudentsFromDisk) {
                val gradedCount = studentsList.count { it.isGraded }
                appendLog(
                    LogCategory.STORAGE,
                    "Khôi phục danh sách lớp gồm ${studentsList.size} sinh viên (Đã chấm: $gradedCount, Chưa chấm: ${studentsList.size - gradedCount})."
                )
            } else {
                appendLog(
                    LogCategory.INFO,
                    "Đã nạp danh sách lớp mẫu (${studentsList.size} SV kèm 3 bài làm viết tay mẫu trong AnhGocBaiLam). Bạn có thể nhập file CSV danh sách lớp bất kỳ lúc nào."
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
                isSettingsVisible = s.isSettingsVisible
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

    /**
     * Nút chỉnh giao diện sáng/tối/theo cài đặt hệ thống. Bấm 1 lần chuyển sang lựa chọn tiếp theo trong 3 lựa chọn.
     */
    fun cycleThemeMode() {
        val nextMode = _uiState.value.themeMode.next()
        _uiState.update { it.copy(themeMode = nextMode) }
        persistConfig()
        appendLog(LogCategory.INFO, "Đã chuyển chế độ hiển thị sang: ${nextMode.label}.")
    }

    /**
     * Nút Ẩn/Hiện cài đặt giúp giao diện gọn gàng hơn
     */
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

    /**
     * Nút Quét mô hình: Kết nối đến server cloud từ chuỗi API Key, lấy tất cả các mô hình có thể dùng đưa vào combobox
     */
    fun scanCloudModels() {
        if (_uiState.value.isScanningModels) return
        viewModelScope.launch {
            _uiState.update { it.copy(isScanningModels = true) }
            appendLog(LogCategory.AI, "Đang kết nối Google Gemini Cloud Server để quét danh sách mô hình khả dụng...")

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
                    "Quét thành công ${models.size} mô hình Gemini từ Cloud Server! Mô hình hiện tại: $chosen"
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
                appendLog(
                    LogCategory.INFO,
                    "Đã đọc tập tin đáp án '${imported.fileName}' (Định dạng: ${imported.format}). Đang tiến hành phân tích các mục chấm & barem..."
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
                        storageManager.saveAnswerKey(analysis)
                    }
                    _uiState.update {
                        it.copy(
                            answerKeyAnalysis = analysis,
                            isAnalyzingAnswerKey = false
                        )
                    }
                    appendLog(
                        LogCategory.SUCCESS,
                        "Phân tích & cố định Đáp án thành công: ${analysis.items.size} mục chấm, tổng điểm ${analysis.totalScore}đ. Đã lưu tập tin vào thư mục chung."
                    )
                }.onFailure { e ->
                    // Nếu gọi AI lỗi do chưa nhập key hoặc lỗi mạng, dùng bộ phân tích cấu trúc cục bộ để không làm gián đoạn công việc
                    val localAnalysis = withContext(Dispatchers.IO) {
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
                    appendLog(
                        LogCategory.WARNING,
                        "Đã phân tích cấu trúc đáp án (${localAnalysis.items.size} mục chấm) và lưu vào thư mục chung. Lưu ý AI Cloud: ${e.localizedMessage}"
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
        _uiState.update { it.copy(showReanalyzeConfirmDialog = true) }
    }

    fun dismissReanalyzeConfirmDialog() {
        _uiState.update { it.copy(showReanalyzeConfirmDialog = false) }
    }

    /**
     * Khi người dùng bấm nút Phân tích lại đáp án và xác nhận:
     * Xóa tập tin đáp án đã lưu trong thư mục chung, phân tích lại đáp án và tạo lại tập tin này.
     */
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
                "Đã xóa tập tin đáp án cũ (analyzed_answer_key.json). Đang tiến hành phân tích lại đáp án với mô hình ${_uiState.value.selectedModel}..."
            )

            val cachedSource = withContext(Dispatchers.IO) { storageManager.getCachedRawAnswerSource() }
            val fileName = currentKey?.sourceFileName ?: cachedSource?.first ?: "DapAn_CSDLPT.docx"
            val format = currentKey?.sourceFormat ?: cachedSource?.second ?: "DOCX"
            val rawContent = currentKey?.rawContent?.ifBlank { cachedSource?.third.orEmpty() }
                ?: storageManager.createSampleDdbAnswerKey().rawContent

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
                        isAnalyzingAnswerKey = false
                    )
                }
                appendLog(
                    LogCategory.SUCCESS,
                    "Đã phân tích lại đáp án và tạo mới tập tin trong thư mục chung (${newAnalysis.items.size} mục chấm, tổng ${newAnalysis.totalScore}đ)."
                )
            }.onFailure { err ->
                val fallback = withContext(Dispatchers.IO) {
                    val rebuilt = if (rawContent.isNotBlank()) {
                        geminiService.parseAnswerKeyStructuredLocally(fileName, format, rawContent)
                    } else {
                        storageManager.createSampleDdbAnswerKey()
                    }
                    storageManager.saveAnswerKey(rebuilt)
                    rebuilt
                }
                _uiState.update {
                    it.copy(
                        answerKeyAnalysis = fallback,
                        isAnalyzingAnswerKey = false
                    )
                }
                appendLog(
                    LogCategory.WARNING,
                    "Đã tạo lại tập tin phân tích đáp án (${fallback.items.size} mục chấm). Chi tiết AI: ${err.localizedMessage}"
                )
            }
        }
    }

    // ------------------- BƯỚC 2: NHẬP DANH SÁCH LỚP (CSV) -------------------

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

                // Giữ lại kết quả chấm nếu MSSV đã tồn tại từ trước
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
                    "Đã nhập và lưu danh sách lớp từ '$fileName' gồm ${mergedStudents.size} sinh viên vào ThongTinPhienLamViec."
                )
            } catch (e: Exception) {
                appendLog(LogCategory.ERROR, "Lỗi đọc tập tin CSV danh sách lớp: ${e.localizedMessage}")
            }
        }
    }

    fun loadSampleStudentsWithHandwrittenExams() {
        viewModelScope.launch(Dispatchers.IO) {
            val sampleList = storageManager.createSampleDdbClassStudents()
            storageManager.saveStudents(sampleList)
            _uiState.update { it.copy(students = sampleList) }
            appendLog(
                LogCategory.SUCCESS,
                "Đã khôi phục danh sách 5 sinh viên mẫu kèm ảnh bài thi tự luận viết tay môn CSDL phân tán."
            )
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
                    "Đã xóa ảnh bài làm cũ của SV $mssv để chụp lại bài thi từ đầu."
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
                "Hoàn thành chụp ảnh bài thi cho SV $mssv (Tổng cộng: $count trang lưu tại AnhGocBaiLam/$mssv)."
            )
        }
    }

    fun saveCapturedExamPageBitmap(mssv: String, bitmap: Bitmap) {
        viewModelScope.launch(Dispatchers.IO) {
            val savedFile = storageManager.saveStudentOriginalPageBitmap(mssv, bitmap)
            refreshStudentFilesInState(mssv, resetGradingResult = false)
            appendLog(
                LogCategory.CAMERA,
                "Đã lưu trang ảnh bài thi '${savedFile.name}' vào thư mục AnhGocBaiLam/$mssv."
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
                "Đã thêm $addedCount ảnh bài làm từ thư viện vào AnhGocBaiLam/$mssv."
            )
        }
    }

    fun generateSampleHandwrittenPageForStudent(mssv: String) {
        viewModelScope.launch(Dispatchers.IO) {
            val student = _uiState.value.students.find { it.mssv == mssv } ?: return@launch
            val idx = _uiState.value.students.indexOfFirst { it.mssv == mssv }.coerceAtLeast(0)
            storageManager.generateSampleHandwrittenExamPages(mssv, student.fullName, idx)
            refreshStudentFilesInState(mssv, resetGradingResult = true)
            appendLog(
                LogCategory.CAMERA,
                "Đã tạo trang bài thi viết tay mẫu môn CSDL phân tán cho SV ${student.fullName} ($mssv)."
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
                        gradingResult = if (resetGradingResult) null else st.gradingResult
                    )
                } else st
            }
            storageManager.saveStudents(updatedList)
            state.copy(students = updatedList)
        }
    }

    // ------------------- BƯỚC 4: CHẤM BÀI HÀNG LOẠT & DỪNG CHẤM -------------------

    /**
     * Nút Chấm bài:
     * - Lần lượt sử dụng mô hình AI đã chọn để chấm toàn bộ các bài thi chưa từng được chấm trước đó (và đã có ảnh bài làm).
     * - Kèm theo các lưu ý, dặn dò của người dùng khi chấm.
     * - Sau khi bấm Chấm bài, nút đổi thành Dừng chấm.
     * - Khi bấm Dừng chấm, phần mềm sẽ dừng lại ngay sau khi chấm xong bài thi hiện tại.
     */
    fun startOrStopBatchGrading() {
        val currentState = _uiState.value
        if (currentState.isGradingBatch) {
            // Người dùng bấm nút Dừng chấm
            _uiState.update { it.copy(isStopGradingRequested = true) }
            appendLog(
                LogCategory.WARNING,
                "Đã nhận lệnh DỪNG CHẤM. Hệ thống sẽ dừng lại ngay sau khi chấm xong bài thi hiện tại (${currentState.currentGradingMssv ?: "..."})."
            )
            return
        }

        val answerKey = currentState.answerKeyAnalysis
        if (answerKey == null) {
            appendLog(LogCategory.ERROR, "Chưa có Đáp án! Vui lòng nhập và phân tích đáp án ở Bước 1 trước khi chấm bài.")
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
                    "Không có bài thi chưa chấm nào có ảnh bài làm. Hãy chụp ảnh hoặc chọn ảnh bài làm cho sinh viên ở Bước 3."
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
            _uiState.update {
                it.copy(
                    isGradingBatch = true,
                    isStopGradingRequested = false,
                    gradingProgressCurrent = 0,
                    gradingProgressTotal = ungradedWithImages.size
                )
            }

            appendLog(
                LogCategory.AI,
                "Bắt đầu chấm loạt ${ungradedWithImages.size} bài thi chưa chấm bằng mô hình '${currentState.selectedModel}'..."
            )

            for ((index, student) in ungradedWithImages.withIndex()) {
                _uiState.update {
                    it.copy(
                        currentGradingMssv = student.mssv,
                        gradingProgressCurrent = index + 1
                    )
                }

                appendLog(
                    LogCategory.AI,
                    "Đang chấm bài (${index + 1}/${ungradedWithImages.size}): SV ${student.fullName} (${student.mssv}) gồm ${student.originalImagePaths.size} trang ảnh..."
                )

                val gradeRes = geminiService.gradeStudentExamWithAi(
                    apiKeyInput = _uiState.value.apiKeyInput,
                    modelName = _uiState.value.selectedModel,
                    student = student,
                    answerKey = answerKey,
                    userGradingNotes = _uiState.value.userGradingNotes
                )

                gradeRes.onSuccess { examResult ->
                    // Vẽ khung thông tin chấm lên ảnh bài làm và lưu vào AnhBaiLamDaCham/{MSSV}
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
                                    gradingResult = examResult
                                )
                            } else st
                        }
                        storageManager.saveStudents(updatedStudents)
                        state.copy(students = updatedStudents)
                    }

                    val verifyItems = examResult.itemEvaluations.count { it.needsVerification }
                    val verifyNote = if (verifyItems > 0) " (Có $verifyItems mục màu cam cần người chấm xác minh)" else ""
                    appendLog(
                        LogCategory.SUCCESS,
                        "Đã chấm xong SV ${student.fullName} (${student.mssv}): ${examResult.totalEarnedScore}/${examResult.totalMaxScore}đ$verifyNote. Đã lưu ảnh vào AnhBaiLamDaCham/${student.mssv}.",
                        technicalDetail = examResult.technicalLog
                    )
                }.onFailure { err ->
                    appendLog(
                        LogCategory.ERROR,
                        "Lỗi khi chấm bài SV ${student.fullName} (${student.mssv}): ${err.localizedMessage}"
                    )
                }

                // Kiểm tra nếu người dùng đã bấm nút "Dừng chấm" thì dừng lại ngay sau khi hoàn tất bài hiện tại
                if (_uiState.value.isStopGradingRequested) {
                    appendLog(
                        LogCategory.WARNING,
                        "Đã dừng quá trình chấm bài theo yêu cầu của người dùng sau khi hoàn tất bài của SV ${student.mssv}."
                    )
                    break
                }
            }

            _uiState.update {
                it.copy(
                    isGradingBatch = false,
                    isStopGradingRequested = false,
                    currentGradingMssv = null
                )
            }
            appendLog(LogCategory.INFO, "Hoàn tất phiên chấm bài tự động.")
        }
    }

    /**
     * Nút "Vẽ lại thông tin chấm" trên bài làm đã chấm của Sinh viên:
     * Chạy lại thuật toán sắp xếp khung thông tin Điểm, Nhận xét, Trừ điểm với layoutSeed mới
     * để làm mới vị trí các khung không chồng lấn trên vùng trống của trang giấy.
     */
    fun redrawStudentGradedAnnotations(mssv: String) {
        val student = _uiState.value.students.find { it.mssv == mssv } ?: return
        val result = student.gradingResult ?: return
        viewModelScope.launch {
            val nextSeed = (_uiState.value.redrawSeedMap[mssv] ?: 0) + 1
            appendLog(
                LogCategory.STORAGE,
                "Đang vẽ lại các khung thông tin chấm thi (tối ưu vị trí vùng trống #${nextSeed + 1}) cho SV ${student.fullName} ($mssv)..."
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
                "Đã vẽ lại khung thông tin chấm cho SV ${student.fullName} ($mssv) tại thư mục AnhBaiLamDaCham/$mssv."
            )
        }
    }

    /**
     * Cho phép chấm lại 1 sinh viên cụ thể nếu người dùng yêu cầu
     */
    fun resetSingleStudentGrade(mssv: String) {
        viewModelScope.launch(Dispatchers.IO) {
            storageManager.clearStudentGradedImagesOnly(mssv)
            _uiState.update { state ->
                val updated = state.students.map { st ->
                    if (st.mssv == mssv) st.copy(gradedImagePaths = emptyList(), gradingResult = null) else st
                }
                storageManager.saveStudents(updated)
                state.copy(students = updated)
            }
            appendLog(LogCategory.INFO, "Đã đặt lại trạng thái 'Chưa chấm' cho SV $mssv để sẵn sàng chấm lại.")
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
                "Đang tạo tập tin KetQuaChamThi_<timestamp>.csv và BaoCaoChamThi_<timestamp>.pdf vào thư mục KetQuaChamThi..."
            )
            try {
                val bundle = withContext(Dispatchers.IO) {
                    ExportReportGenerator.exportCsvAndPdf(
                        students = state.students,
                        answerKey = answerKey,
                        storageManager = storageManager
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
                    "Xuất kết quả thành công!\n• CSV: ${bundle.csvFile.name}\n• PDF: ${bundle.pdfFile.name}\nLưu tại thư mục: KetQuaChamThi"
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
