package com.tringuyen

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Analytics
import androidx.compose.material.icons.filled.Assignment
import androidx.compose.material.icons.filled.BrightnessAuto
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.DarkMode
import androidx.compose.material.icons.filled.DeleteForever
import androidx.compose.material.icons.filled.FolderSpecial
import androidx.compose.material.icons.filled.Grading
import androidx.compose.material.icons.filled.LightMode
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Storage
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import com.tringuyen.model.MainNavTab
import com.tringuyen.model.ThemeMode
import com.tringuyen.ui.components.ActivityLogAndFoldersTab
import com.tringuyen.ui.components.AnswerKeyDetailTab
import com.tringuyen.ui.components.ExamCameraCaptureDialog
import com.tringuyen.ui.components.GradedPaperInspectorDialog
import com.tringuyen.ui.components.GradingWorkspaceTab
import com.tringuyen.ui.components.StatisticsReportTab
import com.tringuyen.ui.theme.DDBGradingTheme
import com.tringuyen.ui.theme.GradeRedWrong
import com.tringuyen.viewmodel.DdbGradingViewModel

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        setContent {
            val gradingViewModel: DdbGradingViewModel = viewModel()
            val uiState by gradingViewModel.uiState.collectAsStateWithLifecycle()

            DDBGradingTheme(themeMode = uiState.themeMode) {
                DdbGradingAssistantApp(
                    viewModel = gradingViewModel
                )
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun DdbGradingAssistantApp(
    viewModel: DdbGradingViewModel
) {
    val context = LocalContext.current
    val uiState by viewModel.uiState.collectAsStateWithLifecycle()

    // Xử lý nút Back khi đang ở tab phụ (quay về tab Chấm thi chính)
    if (uiState.currentNavTab != MainNavTab.WORKSPACE) {
        BackHandler {
            viewModel.selectNavTab(MainNavTab.WORKSPACE)
        }
    }

    // 1. Launcher Bước 1: Chọn tập tin Đáp án (Word .doc/.docx, PDF, Markdown .md, hoặc TXT)
    val answerKeyPickerLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument()
    ) { uri ->
        if (uri != null) {
            viewModel.importAnswerKeyUri(context, uri)
        }
    }

    // 2. Launcher Bước 2: Chọn tập tin Danh sách lớp (.CSV)
    val studentCsvPickerLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument()
    ) { uri ->
        if (uri != null) {
            viewModel.importStudentListCsvUri(context, uri)
        }
    }

    // 3. Launcher Bước 3: Chọn nhiều ảnh chụp sẵn từ thư viện (Zero-permission Android Photo Picker)
    var targetStudentForGallery by remember { mutableStateOf<String?>(null) }
    val photoPickerLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.PickMultipleVisualMedia(10)
    ) { uris ->
        val mssv = targetStudentForGallery
        if (mssv != null && uris.isNotEmpty()) {
            viewModel.importGalleryImagesForStudent(context, mssv, uris)
        }
    }

    // Nếu người dùng đang mở khung Camera chụp ảnh bài thi cho 1 Sinh viên
    val activeCameraStudent = uiState.activeCameraStudentMssv?.let { mssv ->
        uiState.students.find { it.mssv == mssv }
    }
    if (activeCameraStudent != null) {
        ExamCameraCaptureDialog(
            student = activeCameraStudent,
            onPageCaptured = { bmp ->
                viewModel.saveCapturedExamPageBitmap(activeCameraStudent.mssv, bmp)
            },
            onGenerateSamplePage = {
                viewModel.generateSampleHandwrittenPageForStudent(activeCameraStudent.mssv)
            },
            onConfirmComplete = {
                viewModel.closeCameraCaptureSession()
            }
        )
        return
    }

    // Nếu người dùng đang mở màn hình Xem bài làm đã chấm & Vẽ lại thông tin chấm
    val inspectingStudent = uiState.inspectingStudentMssv?.let { mssv ->
        uiState.students.find { it.mssv == mssv }
    }
    if (inspectingStudent != null) {
        GradedPaperInspectorDialog(
            student = inspectingStudent,
            onRedrawAnnotations = {
                viewModel.redrawStudentGradedAnnotations(inspectingStudent.mssv)
            },
            onClose = {
                viewModel.closeInspectGradedStudent()
            }
        )
        return
    }

    Scaffold(
        contentWindowInsets = WindowInsets.safeDrawing,
        topBar = {
            TopAppBar(
                colors = TopAppBarDefaults.topAppBarColors(
                    containerColor = MaterialTheme.colorScheme.surface
                ),
                title = {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Icon(
                            imageVector = Icons.Default.Storage,
                            contentDescription = "DDB Icon",
                            tint = MaterialTheme.colorScheme.primary,
                            modifier = Modifier.size(22.dp)
                        )
                        Spacer(modifier = Modifier.width(8.dp))
                        Column {
                            Text(
                                text = "DDB Grading Assistant",
                                style = MaterialTheme.typography.titleMedium,
                                fontWeight = FontWeight.Bold,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                            Text(
                                text = "AI Chấm thi Cơ sở dữ liệu phân tán",
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                maxLines = 1
                            )
                        }
                    }
                },
                actions = {
                    // Nút chỉnh giao diện Sáng / Tối / Theo cài đặt hệ thống (Bấm 1 lần chuyển sang lựa chọn tiếp theo trong 3 lựa chọn)
                    val (themeIcon, themeShortLabel) = when (uiState.themeMode) {
                        ThemeMode.SYSTEM -> Icons.Default.BrightnessAuto to "Hệ thống"
                        ThemeMode.LIGHT -> Icons.Default.LightMode to "Sáng"
                        ThemeMode.DARK -> Icons.Default.DarkMode to "Tối"
                    }
                    FilledTonalButton(
                        onClick = { viewModel.cycleThemeMode() },
                        contentPadding = PaddingValues(horizontal = 10.dp, vertical = 6.dp),
                        modifier = Modifier
                            .padding(end = 8.dp)
                            .testTag("btn_cycle_theme_mode")
                    ) {
                        Icon(
                            imageVector = themeIcon,
                            contentDescription = "Chuyển giao diện Sáng/Tối/Hệ thống",
                            modifier = Modifier.size(16.dp)
                        )
                        Spacer(modifier = Modifier.width(5.dp))
                        Text(
                            text = themeShortLabel,
                            style = MaterialTheme.typography.labelLarge
                        )
                    }
                }
            )
        },
        bottomBar = {
            NavigationBar {
                MainNavTab.entries.forEach { tab ->
                    val navIcon = when (tab) {
                        MainNavTab.WORKSPACE -> Icons.Default.Grading
                        MainNavTab.ANSWER_KEY -> Icons.Default.Assignment
                        MainNavTab.STATISTICS -> Icons.Default.Analytics
                        MainNavTab.LOGS -> Icons.Default.FolderSpecial
                    }
                    NavigationBarItem(
                        selected = uiState.currentNavTab == tab,
                        onClick = { viewModel.selectNavTab(tab) },
                        modifier = Modifier.testTag("bottom_nav_${tab.name.lowercase()}"),
                        icon = {
                            Icon(imageVector = navIcon, contentDescription = tab.title)
                        },
                        label = {
                            Text(
                                text = tab.title,
                                fontWeight = if (uiState.currentNavTab == tab) FontWeight.Bold else FontWeight.Normal
                            )
                        }
                    )
                }
            }
        }
    ) { innerPadding ->
        Box(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding)
        ) {
            when (uiState.currentNavTab) {
                MainNavTab.WORKSPACE -> {
                    GradingWorkspaceTab(
                        uiState = uiState,
                        onToggleSettings = { viewModel.toggleSettingsVisibility() },
                        onApiKeyChange = { viewModel.updateApiKeyInput(it) },
                        onScanModels = { viewModel.scanCloudModels() },
                        onSelectModel = { viewModel.selectModel(it) },
                        onGradingNotesChange = { viewModel.updateUserGradingNotes(it) },
                        onImportAnswerKey = {
                            answerKeyPickerLauncher.launch(
                                arrayOf(
                                    "application/pdf",
                                    "application/msword",
                                    "application/vnd.openxmlformats-officedocument.wordprocessingml.document",
                                    "text/plain",
                                    "text/markdown",
                                    "*/*"
                                )
                            )
                        },
                        onReanalyzeAnswerKey = { viewModel.requestReanalyzeAnswerKey() },
                        onImportStudentCsv = {
                            studentCsvPickerLauncher.launch(
                                arrayOf("text/csv", "text/comma-separated-values", "text/plain", "*/*")
                            )
                        },
                        onLoadSampleStudents = { viewModel.loadSampleStudentsWithHandwrittenExams() },
                        onStartOrStopGrading = { viewModel.startOrStopBatchGrading() },
                        onExportResults = { viewModel.exportAllResultsCsvAndPdf() },
                        onSelectFilterTab = { viewModel.selectStudentFilterTab(it) },
                        onOpenCameraForStudent = { mssv ->
                            viewModel.openCameraForStudent(mssv, clearExistingFirst = false)
                        },
                        onAskRetakeFromScratch = { mssv ->
                            viewModel.askConfirmRetakeFromScratch(mssv)
                        },
                        onPickGalleryForStudent = { mssv ->
                            targetStudentForGallery = mssv
                            photoPickerLauncher.launch(
                                PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)
                            )
                        },
                        onGenerateSamplePageForStudent = { mssv ->
                            viewModel.generateSampleHandwrittenPageForStudent(mssv)
                        },
                        onViewGradedPaper = { mssv ->
                            viewModel.openInspectGradedStudent(mssv)
                        },
                        onRedrawGradedPaper = { mssv ->
                            viewModel.redrawStudentGradedAnnotations(mssv)
                        },
                        onResetStudentGrade = { mssv ->
                            viewModel.resetSingleStudentGrade(mssv)
                        }
                    )
                }

                MainNavTab.ANSWER_KEY -> {
                    AnswerKeyDetailTab(
                        answerKey = uiState.answerKeyAnalysis,
                        isAnalyzing = uiState.isAnalyzingAnswerKey,
                        onImportAnswerKeyClick = {
                            answerKeyPickerLauncher.launch(
                                arrayOf(
                                    "application/pdf",
                                    "application/msword",
                                    "application/vnd.openxmlformats-officedocument.wordprocessingml.document",
                                    "text/plain",
                                    "text/markdown",
                                    "*/*"
                                )
                            )
                        },
                        onReanalyzeClick = { viewModel.requestReanalyzeAnswerKey() }
                    )
                }

                MainNavTab.STATISTICS -> {
                    StatisticsReportTab(
                        students = uiState.students,
                        answerKey = uiState.answerKeyAnalysis,
                        isExporting = uiState.isExporting,
                        lastExportedCsvPath = uiState.lastExportedCsvPath,
                        lastExportedPdfPath = uiState.lastExportedPdfPath,
                        onExportAllResults = { viewModel.exportAllResultsCsvAndPdf() },
                        onShareFile = { path, mime ->
                            viewModel.shareExportedFile(context, path, mime)
                        }
                    )
                }

                MainNavTab.LOGS -> {
                    ActivityLogAndFoldersTab(
                        logs = uiState.activityLogs,
                        storageManager = viewModel.storageManager
                    )
                }
            }
        }
    }

    // Hộp thoại xác nhận khi người dùng bấm nút "Phân tích lại đáp án" (Bước 1)
    if (uiState.showReanalyzeConfirmDialog) {
        AlertDialog(
            onDismissRequest = { viewModel.dismissReanalyzeConfirmDialog() },
            title = {
                Text(
                    text = "Xác nhận phân tích lại đáp án",
                    fontWeight = FontWeight.Bold
                )
            },
            text = {
                Text(
                    text = "Phần mềm sẽ xóa tập tin đáp án đã lưu trong thư mục chung (analyzed_answer_key.json), tiến hành phân tích lại đáp án bằng AI và tạo lại tập tin mới. Bạn có chắc chắn muốn thực hiện?"
                )
            },
            confirmButton = {
                Button(
                    onClick = { viewModel.confirmReanalyzeAnswerKey() },
                    modifier = Modifier.testTag("btn_confirm_reanalyze_dialog")
                ) {
                    Icon(Icons.Default.Refresh, contentDescription = null, modifier = Modifier.size(16.dp))
                    Spacer(modifier = Modifier.width(6.dp))
                    Text("Xóa & Phân tích lại")
                }
            },
            dismissButton = {
                OutlinedButton(
                    onClick = { viewModel.dismissReanalyzeConfirmDialog() },
                    modifier = Modifier.testTag("btn_cancel_reanalyze_dialog")
                ) {
                    Icon(Icons.Default.Close, contentDescription = null, modifier = Modifier.size(16.dp))
                    Spacer(modifier = Modifier.width(6.dp))
                    Text("Hủy bỏ")
                }
            }
        )
    }

    // Hộp thoại xác nhận xóa ảnh bài thi cũ rồi chụp lại từ đầu (Bước 3)
    val retakeMssv = uiState.showRetakeConfirmStudentMssv
    if (retakeMssv != null) {
        val stName = uiState.students.find { it.mssv == retakeMssv }?.fullName ?: retakeMssv
        AlertDialog(
            onDismissRequest = { viewModel.dismissRetakeConfirmDialog() },
            title = {
                Text(
                    text = "Xác nhận chụp lại bài thi từ đầu",
                    fontWeight = FontWeight.Bold
                )
            },
            text = {
                Text(
                    text = "Toàn bộ các trang ảnh bài thi cũ của sinh viên $stName ($retakeMssv) trong thư mục AnhGocBaiLam/$retakeMssv sẽ bị xóa để chụp lại từ đầu. Bạn có đồng ý không?"
                )
            },
            confirmButton = {
                Button(
                    onClick = {
                        viewModel.openCameraForStudent(retakeMssv, clearExistingFirst = true)
                    },
                    colors = ButtonDefaults.buttonColors(containerColor = GradeRedWrong),
                    modifier = Modifier.testTag("btn_confirm_retake_dialog")
                ) {
                    Icon(Icons.Default.DeleteForever, contentDescription = null, modifier = Modifier.size(16.dp))
                    Spacer(modifier = Modifier.width(6.dp))
                    Text("Xóa ảnh cũ & Chụp lại")
                }
            },
            dismissButton = {
                OutlinedButton(
                    onClick = { viewModel.dismissRetakeConfirmDialog() },
                    modifier = Modifier.testTag("btn_cancel_retake_dialog")
                ) {
                    Icon(Icons.Default.Close, contentDescription = null, modifier = Modifier.size(16.dp))
                    Spacer(modifier = Modifier.width(6.dp))
                    Text("Hủy bỏ")
                }
            }
        )
    }
}
