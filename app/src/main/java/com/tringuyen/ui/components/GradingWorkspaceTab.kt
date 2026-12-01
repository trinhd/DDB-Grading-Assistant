package com.tringuyen.ui.components

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.AddAPhoto
import androidx.compose.material.icons.filled.AutoAwesome
import androidx.compose.material.icons.filled.AutoFixHigh
import androidx.compose.material.icons.filled.CameraAlt
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.CloudSync
import androidx.compose.material.icons.filled.DeleteSweep
import androidx.compose.material.icons.filled.Description
import androidx.compose.material.icons.filled.Download
import androidx.compose.material.icons.filled.EditNote
import androidx.compose.material.icons.filled.ExpandLess
import androidx.compose.material.icons.filled.ExpandMore
import androidx.compose.material.icons.filled.FileUpload
import androidx.compose.material.icons.filled.GroupAdd
import androidx.compose.material.icons.filled.HelpOutline
import androidx.compose.material.icons.filled.Key
import androidx.compose.material.icons.filled.PhotoLibrary
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.RestartAlt
import androidx.compose.material.icons.filled.SmartToy
import androidx.compose.material.icons.filled.StopCircle
import androidx.compose.material.icons.filled.Terminal
import androidx.compose.material.icons.filled.Visibility
import androidx.compose.material.icons.filled.VisibilityOff
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExposedDropdownMenuBox
import androidx.compose.material3.ExposedDropdownMenuDefaults
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.MenuAnchorType
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Tab
import androidx.compose.material3.TabRow
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import coil.compose.AsyncImage
import com.tringuyen.R
import com.tringuyen.model.ActivityLogEntry
import com.tringuyen.model.StudentFilterTab
import com.tringuyen.model.StudentRecord
import com.tringuyen.ui.theme.GradeGreenCorrect
import com.tringuyen.ui.theme.GradeOrangePartial
import com.tringuyen.ui.theme.GradeRedWrong
import com.tringuyen.viewmodel.DdbUiState
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun GradingWorkspaceTab(
    uiState: DdbUiState,
    onToggleSettings: () -> Unit,
    onApiKeyChange: (String) -> Unit,
    onScanModels: () -> Unit,
    onSelectModel: (String) -> Unit,
    onGradingNotesChange: (String) -> Unit,
    onImportAnswerKey: () -> Unit,
    onReanalyzeAnswerKey: () -> Unit,
    onImportStudentCsv: () -> Unit,
    onLoadSampleStudents: () -> Unit,
    onStartOrStopGrading: () -> Unit,
    onExportResults: () -> Unit,
    onSelectFilterTab: (StudentFilterTab) -> Unit,
    onOpenCameraForStudent: (String) -> Unit,
    onAskRetakeFromScratch: (String) -> Unit,
    onPickGalleryForStudent: (String) -> Unit,
    onGenerateSamplePageForStudent: (String) -> Unit,
    onViewGradedPaper: (String) -> Unit,
    onRedrawGradedPaper: (String) -> Unit,
    onResetStudentGrade: (String) -> Unit
) {
    val allStudents = uiState.students
    val gradedCount = allStudents.count { it.isGraded }
    val ungradedCount = allStudents.size - gradedCount

    val filteredStudents = remember(allStudents, uiState.selectedStudentFilterTab) {
        when (uiState.selectedStudentFilterTab) {
            StudentFilterTab.ALL -> allStudents
            StudentFilterTab.GRADED -> allStudents.filter { it.isGraded }
            StudentFilterTab.UNGRADED -> allStudents.filter { !it.isGraded }
        }
    }

    LazyColumn(
        modifier = Modifier
            .fillMaxSize()
            .padding(horizontal = 14.dp)
            .testTag("grading_workspace_tab"),
        verticalArrangement = Arrangement.spacedBy(12.dp),
        contentPadding = PaddingValues(vertical = 10.dp)
    ) {
        // 1. HERO BANNER + NÚT ẨN/HIỆN CÀI ĐẶT
        item {
            Card(
                shape = RoundedCornerShape(18.dp),
                modifier = Modifier.fillMaxWidth()
            ) {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(128.dp)
                ) {
                    Image(
                        painter = painterResource(id = R.drawable.img_hero_ddb_banner),
                        contentDescription = "DDB Grading Assistant Hero Banner",
                        contentScale = ContentScale.Crop,
                        modifier = Modifier.fillMaxSize()
                    )
                    Box(
                        modifier = Modifier
                            .fillMaxSize()
                            .background(
                                Brush.horizontalGradient(
                                    colors = listOf(
                                        Color(0xFF0B1120).copy(alpha = 0.92f),
                                        Color(0xFF0B1120).copy(alpha = 0.65f)
                                    )
                                )
                            )
                            .padding(14.dp)
                    ) {
                        Column(
                            modifier = Modifier.fillMaxSize(),
                            verticalArrangement = Arrangement.SpaceBetween
                        ) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.Top
                            ) {
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(
                                        text = "Chấm Thi Tự Luận CSDL Phân Tán",
                                        style = MaterialTheme.typography.titleMedium,
                                        color = Color(0xFF38BDF8),
                                        fontWeight = FontWeight.Bold
                                    )
                                    Text(
                                        text = uiState.answerKeyAnalysis?.let {
                                            "Đáp án: ${it.sourceFileName} • ${it.items.size} mục (${it.totalScore}đ)"
                                        } ?: "Chưa tải đáp án",
                                        style = MaterialTheme.typography.bodySmall,
                                        color = Color.White
                                    )
                                }
                                FilledTonalButton(
                                    onClick = onToggleSettings,
                                    modifier = Modifier.testTag("btn_toggle_settings")
                                ) {
                                    Icon(
                                        imageVector = if (uiState.isSettingsVisible) Icons.Default.ExpandLess else Icons.Default.ExpandMore,
                                        contentDescription = "Ẩn/Hiện cài đặt",
                                        modifier = Modifier.size(18.dp)
                                    )
                                    Spacer(modifier = Modifier.width(4.dp))
                                    Text(
                                        text = if (uiState.isSettingsVisible) "Ẩn cài đặt" else "Hiện cài đặt",
                                        style = MaterialTheme.typography.labelLarge
                                    )
                                }
                            }

                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Text(
                                    text = "Mô hình: ${uiState.selectedModel}",
                                    style = MaterialTheme.typography.labelMedium,
                                    color = Color(0xFF10B981)
                                )
                                Text(
                                    text = "Đã chấm: $gradedCount/${allStudents.size} SV",
                                    style = MaterialTheme.typography.labelLarge,
                                    color = Color.White,
                                    fontWeight = FontWeight.Bold
                                )
                            }
                        }
                    }
                }
            }
        }

        // 2. KHUNG CÀI ĐẶT AI, ĐÁP ÁN & LƯU Ý DẶN DÒ (CÓ THỂ ẨN/HIỆN ĐỂ GỌN GÀNG HƠN)
        item {
            AnimatedVisibility(visible = uiState.isSettingsVisible) {
                SettingsAndImportSection(
                    uiState = uiState,
                    onApiKeyChange = onApiKeyChange,
                    onScanModels = onScanModels,
                    onSelectModel = onSelectModel,
                    onGradingNotesChange = onGradingNotesChange,
                    onImportAnswerKey = onImportAnswerKey,
                    onReanalyzeAnswerKey = onReanalyzeAnswerKey,
                    onImportStudentCsv = onImportStudentCsv,
                    onLoadSampleStudents = onLoadSampleStudents
                )
            }
        }

        // 3. BƯỚC 4 & BƯỚC 5: THANH ĐIỀU KHIỂN CHẤM BÀI (CHẤM BÀI <-> DỪNG CHẤM) & XUẤT KẾT QUẢ + PROGRESS BAR
        item {
            GradingActionAndProgressCard(
                uiState = uiState,
                ungradedWithImagesCount = allStudents.count { !it.isGraded && it.hasOriginalImages },
                onStartOrStopGrading = onStartOrStopGrading,
                onExportResults = onExportResults
            )
        }

        // 4. KHUNG TEXT HIỂN THỊ NHẬT KÝ HOẠT ĐỘNG CẬP NHẬT LIÊN TỤC (KÈM ICON VUI VẺ, SỐNG ĐỘNG)
        item {
            LiveActivityLogBox(logs = uiState.activityLogs)
        }

        // 5. DANH SÁCH SINH VIÊN CHIA LÀM 3 TAB: TẤT CẢ, ĐÃ CHẤM, CHƯA CHẤM
        item {
            Card(
                shape = RoundedCornerShape(16.dp),
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                modifier = Modifier.fillMaxWidth()
            ) {
                Column {
                    TabRow(
                        selectedTabIndex = uiState.selectedStudentFilterTab.ordinal,
                        containerColor = MaterialTheme.colorScheme.surface
                    ) {
                        StudentFilterTab.entries.forEach { tab ->
                            val count = when (tab) {
                                StudentFilterTab.ALL -> allStudents.size
                                StudentFilterTab.GRADED -> gradedCount
                                StudentFilterTab.UNGRADED -> ungradedCount
                            }
                            Tab(
                                selected = uiState.selectedStudentFilterTab == tab,
                                onClick = { onSelectFilterTab(tab) },
                                modifier = Modifier.testTag("student_filter_tab_${tab.name.lowercase()}"),
                                text = {
                                    Text(
                                        text = "${tab.title} ($count)",
                                        fontWeight = if (uiState.selectedStudentFilterTab == tab) FontWeight.Bold else FontWeight.Normal
                                    )
                                }
                            )
                        }
                    }
                }
            }
        }

        // Danh sách thẻ Sinh viên
        if (filteredStudents.isEmpty()) {
            item {
                Card(
                    shape = RoundedCornerShape(14.dp),
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(24.dp),
                        horizontalAlignment = Alignment.CenterHorizontally
                    ) {
                        Text(
                            text = "Không có sinh viên nào trong mục '${uiState.selectedStudentFilterTab.title}'.",
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
            }
        } else {
            items(filteredStudents, key = { it.mssv }) { student ->
                StudentExamCard(
                    student = student,
                    isCurrentlyGrading = uiState.isGradingBatch && uiState.currentGradingMssv == student.mssv,
                    onOpenCamera = { onOpenCameraForStudent(student.mssv) },
                    onAskRetakeFromScratch = { onAskRetakeFromScratch(student.mssv) },
                    onPickGallery = { onPickGalleryForStudent(student.mssv) },
                    onGenerateSamplePage = { onGenerateSamplePageForStudent(student.mssv) },
                    onViewGradedPaper = { onViewGradedPaper(student.mssv) },
                    onRedrawGradedPaper = { onRedrawGradedPaper(student.mssv) },
                    onResetGrade = { onResetStudentGrade(student.mssv) }
                )
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun SettingsAndImportSection(
    uiState: DdbUiState,
    onApiKeyChange: (String) -> Unit,
    onScanModels: () -> Unit,
    onSelectModel: (String) -> Unit,
    onGradingNotesChange: (String) -> Unit,
    onImportAnswerKey: () -> Unit,
    onReanalyzeAnswerKey: () -> Unit,
    onImportStudentCsv: () -> Unit,
    onLoadSampleStudents: () -> Unit
) {
    var showApiKeyPlain by remember { mutableStateOf(false) }
    var modelDropdownExpanded by remember { mutableStateOf(false) }

    Card(
        shape = RoundedCornerShape(16.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
        elevation = CardDefaults.cardElevation(defaultElevation = 2.dp),
        modifier = Modifier
            .fillMaxWidth()
            .testTag("settings_panel_card")
    ) {
        Column(
            modifier = Modifier.padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            // 1. Khung nhập Gemini API Key + Nút Quét mô hình
            Text(
                text = "⚙️ Cấu Hình Kết Nối Gemini AI & Lưu Ý Chấm Bài",
                style = MaterialTheme.typography.titleSmall,
                fontWeight = FontWeight.Bold,
                color = MaterialTheme.colorScheme.primary
            )

            OutlinedTextField(
                value = uiState.apiKeyInput,
                onValueChange = onApiKeyChange,
                label = { Text("Khung nhập Gemini API Key") },
                placeholder = { Text("AIzaSy... (Nhập API Key để quét mô hình & chấm bài)") },
                singleLine = true,
                visualTransformation = if (showApiKeyPlain) VisualTransformation.None else PasswordVisualTransformation(),
                leadingIcon = {
                    Icon(Icons.Default.Key, contentDescription = "API Key")
                },
                trailingIcon = {
                    OutlinedButton(
                        onClick = { showApiKeyPlain = !showApiKeyPlain },
                        contentPadding = PaddingValues(horizontal = 8.dp, vertical = 4.dp),
                        modifier = Modifier.padding(end = 6.dp)
                    ) {
                        Icon(
                            imageVector = if (showApiKeyPlain) Icons.Default.VisibilityOff else Icons.Default.Visibility,
                            contentDescription = "Ẩn/Hiện khóa",
                            modifier = Modifier.size(16.dp)
                        )
                        Spacer(modifier = Modifier.width(4.dp))
                        Text(if (showApiKeyPlain) "Ẩn" else "Hiện", style = MaterialTheme.typography.labelSmall)
                    }
                },
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("input_gemini_api_key")
            )

            // Nút Quét mô hình + Combobox chọn mô hình AI
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(10.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                ExposedDropdownMenuBox(
                    expanded = modelDropdownExpanded,
                    onExpandedChange = { modelDropdownExpanded = !modelDropdownExpanded },
                    modifier = Modifier.weight(1f)
                ) {
                    OutlinedTextField(
                        value = uiState.selectedModel,
                        onValueChange = {},
                        readOnly = true,
                        singleLine = true,
                        label = { Text("Chọn mô hình AI (${uiState.availableModels.size})") },
                        leadingIcon = {
                            Icon(Icons.Default.SmartToy, contentDescription = "Mô hình AI")
                        },
                        trailingIcon = {
                            ExposedDropdownMenuDefaults.TrailingIcon(expanded = modelDropdownExpanded)
                        },
                        modifier = Modifier
                            .menuAnchor(MenuAnchorType.PrimaryNotEditable)
                            .fillMaxWidth()
                            .testTag("combobox_select_model")
                    )

                    ExposedDropdownMenu(
                        expanded = modelDropdownExpanded,
                        onDismissRequest = { modelDropdownExpanded = false }
                    ) {
                        uiState.availableModels.forEach { modelName ->
                            DropdownMenuItem(
                                text = {
                                    Row(verticalAlignment = Alignment.CenterVertically) {
                                        Icon(
                                            Icons.Default.AutoAwesome,
                                            contentDescription = null,
                                            modifier = Modifier.size(16.dp),
                                            tint = MaterialTheme.colorScheme.primary
                                        )
                                        Spacer(modifier = Modifier.width(8.dp))
                                        Text(modelName)
                                    }
                                },
                                onClick = {
                                    onSelectModel(modelName)
                                    modelDropdownExpanded = false
                                }
                            )
                        }
                    }
                }

                Button(
                    onClick = onScanModels,
                    enabled = !uiState.isScanningModels,
                    modifier = Modifier
                        .height(56.dp)
                        .testTag("btn_scan_models")
                ) {
                    if (uiState.isScanningModels) {
                        CircularProgressIndicator(
                            modifier = Modifier.size(18.dp),
                            color = MaterialTheme.colorScheme.onPrimary,
                            strokeWidth = 2.dp
                        )
                    } else {
                        Icon(Icons.Default.CloudSync, contentDescription = "Quét mô hình")
                    }
                    Spacer(modifier = Modifier.width(6.dp))
                    Text("Quét mô hình")
                }
            }

            // Khung Text để người dùng nhập thêm lưu ý, dặn dò khi chấm bài
            OutlinedTextField(
                value = uiState.userGradingNotes,
                onValueChange = onGradingNotesChange,
                label = { Text("Lưu ý, dặn dò thêm cho AI khi chấm bài") },
                placeholder = { Text("Ví dụ: Châm chước lỗi ký hiệu phép kết tự nhiên, trừ 0.5đ nếu thiếu kiểm tra tính tái cấu trúc...") },
                minLines = 2,
                maxLines = 4,
                leadingIcon = {
                    Icon(Icons.Default.EditNote, contentDescription = "Lưu ý chấm")
                },
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("input_user_grading_notes")
            )

            // Bước 1: Nhập Đáp án (DOC/DOCX/PDF/MD/TXT) & Nút Phân tích lại đáp án
            Text(
                text = "📘 Bước 1: Đáp Án & Barem Chấm Điểm",
                style = MaterialTheme.typography.titleSmall,
                fontWeight = FontWeight.Bold
            )
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Button(
                    onClick = onImportAnswerKey,
                    enabled = !uiState.isAnalyzingAnswerKey,
                    modifier = Modifier
                        .weight(1f)
                        .testTag("btn_import_answer_key")
                ) {
                    Icon(
                        Icons.Default.FileUpload,
                        contentDescription = "Nhập Đáp án",
                        modifier = Modifier.size(18.dp)
                    )
                    Spacer(modifier = Modifier.width(6.dp))
                    Text("Nhập Đáp án (DOCX/PDF/MD/TXT)", maxLines = 1, overflow = TextOverflow.Ellipsis)
                }

                OutlinedButton(
                    onClick = onReanalyzeAnswerKey,
                    enabled = !uiState.isAnalyzingAnswerKey,
                    modifier = Modifier.testTag("btn_reanalyze_answer_key")
                ) {
                    if (uiState.isAnalyzingAnswerKey) {
                        CircularProgressIndicator(
                            modifier = Modifier.size(16.dp),
                            strokeWidth = 2.dp
                        )
                    } else {
                        Icon(
                            Icons.Default.Refresh,
                            contentDescription = "Phân tích lại đáp án",
                            modifier = Modifier.size(18.dp)
                        )
                    }
                    Spacer(modifier = Modifier.width(6.dp))
                    Text("Phân tích lại")
                }
            }

            // Bước 2: Nhập danh sách lớp (CSV)
            Text(
                text = "👥 Bước 2: Danh Sách Lớp (Tập Tin CSV: MSSV, Họ Tên)",
                style = MaterialTheme.typography.titleSmall,
                fontWeight = FontWeight.Bold
            )
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Button(
                    onClick = onImportStudentCsv,
                    modifier = Modifier
                        .weight(1f)
                        .testTag("btn_import_students_csv")
                ) {
                    Icon(
                        Icons.Default.GroupAdd,
                        contentDescription = "Nhập CSV danh sách lớp",
                        modifier = Modifier.size(18.dp)
                    )
                    Spacer(modifier = Modifier.width(6.dp))
                    Text("Nhập Danh sách lớp (CSV)")
                }

                OutlinedButton(
                    onClick = onLoadSampleStudents,
                    modifier = Modifier.testTag("btn_load_sample_students")
                ) {
                    Icon(
                        Icons.Default.Description,
                        contentDescription = "Dữ liệu mẫu",
                        modifier = Modifier.size(18.dp)
                    )
                    Spacer(modifier = Modifier.width(6.dp))
                    Text("Nạp lớp mẫu")
                }
            }
        }
    }
}

@Composable
private fun GradingActionAndProgressCard(
    uiState: DdbUiState,
    ungradedWithImagesCount: Int,
    onStartOrStopGrading: () -> Unit,
    onExportResults: () -> Unit
) {
    val infiniteTransition = rememberInfiniteTransition(label = "grading_pulse")
    val pulseAlpha by infiniteTransition.animateFloat(
        initialValue = 0.45f,
        targetValue = 1.0f,
        animationSpec = infiniteRepeatable(
            animation = tween(750, easing = LinearEasing),
            repeatMode = RepeatMode.Reverse
        ),
        label = "pulse_alpha"
    )

    Card(
        shape = RoundedCornerShape(16.dp),
        colors = CardDefaults.cardColors(
            containerColor = MaterialTheme.colorScheme.surface
        ),
        elevation = CardDefaults.cardElevation(defaultElevation = 3.dp),
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(
            modifier = Modifier.padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                // Nút Chấm bài <-> Dừng chấm (Bước 4)
                Button(
                    onClick = onStartOrStopGrading,
                    modifier = Modifier
                        .weight(1.15f)
                        .height(52.dp)
                        .testTag("btn_start_or_stop_grading"),
                    colors = ButtonDefaults.buttonColors(
                        containerColor = if (uiState.isGradingBatch) GradeRedWrong else GradeGreenCorrect
                    )
                ) {
                    Icon(
                        imageVector = if (uiState.isGradingBatch) Icons.Default.StopCircle else Icons.Default.PlayArrow,
                        contentDescription = if (uiState.isGradingBatch) "Dừng chấm" else "Chấm bài"
                    )
                    Spacer(modifier = Modifier.width(8.dp))
                    Text(
                        text = if (uiState.isGradingBatch) {
                            if (uiState.isStopGradingRequested) "Đang chờ dừng..." else "Dừng chấm"
                        } else {
                            "Chấm bài ($ungradedWithImagesCount)"
                        },
                        fontWeight = FontWeight.Bold
                    )
                }

                // Nút Xuất kết quả CSV & PDF (Bước 5)
                Button(
                    onClick = onExportResults,
                    enabled = !uiState.isExporting,
                    modifier = Modifier
                        .weight(1f)
                        .height(52.dp)
                        .testTag("btn_export_results_main"),
                    colors = ButtonDefaults.buttonColors(
                        containerColor = MaterialTheme.colorScheme.primary
                    )
                ) {
                    if (uiState.isExporting) {
                        CircularProgressIndicator(
                            modifier = Modifier.size(18.dp),
                            color = MaterialTheme.colorScheme.onPrimary,
                            strokeWidth = 2.dp
                        )
                    } else {
                        Icon(Icons.Default.Download, contentDescription = "Xuất kết quả")
                    }
                    Spacer(modifier = Modifier.width(6.dp))
                    Text(
                        text = "Xuất kết quả",
                        fontWeight = FontWeight.Bold
                    )
                }
            }

            // Thanh tiến trình trạng thái (Progress bar) + Animation khi đang hoạt động
            if (uiState.isGradingBatch || uiState.isAnalyzingAnswerKey || uiState.isScanningModels || uiState.isExporting) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(10.dp))
                        .background(MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.35f))
                        .padding(10.dp)
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Box(
                                modifier = Modifier
                                    .size(10.dp)
                                    .alpha(pulseAlpha)
                                    .clip(CircleShape)
                                    .background(MaterialTheme.colorScheme.primary)
                            )
                            Spacer(modifier = Modifier.width(8.dp))
                            Text(
                                text = when {
                                    uiState.isGradingBatch -> "🤖 Đang chấm bài SV: ${uiState.currentGradingMssv ?: "..."} (${uiState.gradingProgressCurrent}/${uiState.gradingProgressTotal})"
                                    uiState.isAnalyzingAnswerKey -> "📑 Đang phân tích cấu trúc Đáp án & Barem chấm điểm..."
                                    uiState.isScanningModels -> "☁️ Đang quét danh sách mô hình AI từ Google Cloud..."
                                    else -> "📊 Đang kết xuất tập tin CSV & PDF báo cáo thống kê..."
                                },
                                style = MaterialTheme.typography.labelLarge,
                                fontWeight = FontWeight.Bold
                            )
                        }
                    }
                    Spacer(modifier = Modifier.height(8.dp))
                    if (uiState.isGradingBatch && uiState.gradingProgressTotal > 0) {
                        val progress = uiState.gradingProgressCurrent.toFloat() / uiState.gradingProgressTotal.toFloat()
                        LinearProgressIndicator(
                            progress = { progress.coerceIn(0f, 1f) },
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(8.dp)
                                .clip(RoundedCornerShape(4.dp))
                                .testTag("grading_progress_bar")
                        )
                    } else {
                        LinearProgressIndicator(
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(8.dp)
                                .clip(RoundedCornerShape(4.dp))
                                .testTag("indeterminate_progress_bar")
                        )
                    }
                }
            }
        }
    }
}

/**
 * Khung Text hiển thị nhật ký hoạt động, cập nhật liên tục các bước đang thực hiện kèm icon vui vẻ, sống động.
 */
@Composable
private fun LiveActivityLogBox(logs: List<ActivityLogEntry>) {
    val sdf = remember { SimpleDateFormat("HH:mm:ss", Locale.getDefault()) }
    val recentLogs = remember(logs) { logs.takeLast(5).reversed() }

    Card(
        shape = RoundedCornerShape(14.dp),
        colors = CardDefaults.cardColors(containerColor = Color(0xFF0B1120)),
        modifier = Modifier
            .fillMaxWidth()
            .border(1.dp, Color(0xFF1E293B), RoundedCornerShape(14.dp))
            .testTag("live_activity_log_box")
    ) {
        Column(modifier = Modifier.padding(12.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Icon(
                        Icons.Default.Terminal,
                        contentDescription = "Nhật ký hoạt động",
                        tint = Color(0xFF38BDF8),
                        modifier = Modifier.size(16.dp)
                    )
                    Spacer(modifier = Modifier.width(6.dp))
                    Text(
                        text = "✨ Nhật Ký Hoạt Động Trực Tuyến",
                        style = MaterialTheme.typography.labelLarge,
                        color = Color(0xFF38BDF8),
                        fontWeight = FontWeight.Bold
                    )
                }
                Text(
                    text = "Lưu tự động • ${logs.size} mục",
                    style = MaterialTheme.typography.labelSmall,
                    color = Color(0xFF94A3B8)
                )
            }
            Spacer(modifier = Modifier.height(6.dp))

            if (recentLogs.isEmpty()) {
                Text(
                    text = "🚀 Hệ thống sẵn sàng! Hãy kiểm tra Đáp án, Danh sách lớp và bấm Chấm bài.",
                    style = MaterialTheme.typography.bodySmall,
                    color = Color(0xFFE2E8F0)
                )
            } else {
                recentLogs.forEach { entry ->
                    Text(
                        text = "${entry.category.emoji} [${sdf.format(Date(entry.timestamp))}] ${entry.message}",
                        style = MaterialTheme.typography.bodySmall,
                        color = Color(0xFFE2E8F0),
                        modifier = Modifier.padding(vertical = 2.dp)
                    )
                }
            }
        }
    }
}

/**
 * Thẻ hiển thị thông tin ngắn gọn của từng Sinh viên:
 * - Gồm: MSSV, Họ tên, Điểm (nếu đã chấm xong).
 * - Bước 3: Nút Chụp ảnh bài làm (chụp tiếp các trang còn thiếu hoặc chụp lại từ đầu) + Chọn từ ảnh chụp sẵn.
 * - Bước 4: Nếu đã chấm xong, có nút "Xem bài làm đã chấm" và nút "Vẽ lại thông tin chấm".
 */
@Composable
private fun StudentExamCard(
    student: StudentRecord,
    isCurrentlyGrading: Boolean,
    onOpenCamera: () -> Unit,
    onAskRetakeFromScratch: () -> Unit,
    onPickGallery: () -> Unit,
    onGenerateSamplePage: () -> Unit,
    onViewGradedPaper: () -> Unit,
    onRedrawGradedPaper: () -> Unit,
    onResetGrade: () -> Unit
) {
    val result = student.gradingResult
    val hasVerify = result?.itemEvaluations?.any { it.needsVerification } == true

    val cardBorderColor = when {
        isCurrentlyGrading -> MaterialTheme.colorScheme.primary
        result != null && hasVerify -> GradeOrangePartial
        result != null -> GradeGreenCorrect
        else -> MaterialTheme.colorScheme.outline.copy(alpha = 0.3f)
    }

    Card(
        shape = RoundedCornerShape(16.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
        modifier = Modifier
            .fillMaxWidth()
            .border(1.5.dp, cardBorderColor, RoundedCornerShape(16.dp))
            .testTag("student_card_${student.mssv}")
    ) {
        Column(modifier = Modifier.padding(14.dp)) {
            // Hàng 1: MSSV, Họ tên, và Điểm số (nếu đã chấm xong)
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier.weight(1f)
                ) {
                    // Ảnh thu nhỏ trang đầu bài làm nếu có
                    val thumbPath = student.gradedImagePaths.firstOrNull()
                        ?: student.originalImagePaths.firstOrNull()
                    if (thumbPath != null && File(thumbPath).exists()) {
                        AsyncImage(
                            model = File(thumbPath),
                            contentDescription = "Ảnh bài làm ${student.mssv}",
                            contentScale = ContentScale.Crop,
                            modifier = Modifier
                                .size(48.dp)
                                .clip(RoundedCornerShape(10.dp))
                                .border(1.dp, cardBorderColor, RoundedCornerShape(10.dp))
                        )
                        Spacer(modifier = Modifier.width(10.dp))
                    }

                    Column {
                        Text(
                            text = student.fullName,
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.Bold
                        )
                        Text(
                            text = buildString {
                                append("MSSV: ${student.mssv}")
                                if (student.className.isNotBlank()) append(" • Lớp: ${student.className}")
                                append(" • ${student.originalImagePaths.size} trang ảnh")
                            },
                            style = MaterialTheme.typography.labelMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }

                // Huy hiệu Điểm số (nếu đã chấm xong) hoặc Trạng thái
                if (isCurrentlyGrading) {
                    Surface(
                        color = MaterialTheme.colorScheme.primaryContainer,
                        shape = RoundedCornerShape(10.dp)
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            CircularProgressIndicator(
                                modifier = Modifier.size(14.dp),
                                strokeWidth = 2.dp
                            )
                            Spacer(modifier = Modifier.width(6.dp))
                            Text(
                                text = "Đang chấm...",
                                style = MaterialTheme.typography.labelLarge
                            )
                        }
                    }
                } else if (result != null) {
                    val badgeColor = if (hasVerify) GradeOrangePartial else GradeGreenCorrect
                    Surface(
                        color = badgeColor.copy(alpha = 0.16f),
                        shape = RoundedCornerShape(10.dp)
                    ) {
                        Column(
                            horizontalAlignment = Alignment.End,
                            modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp)
                        ) {
                            Text(
                                text = "${result.totalEarnedScore} / ${result.totalMaxScore}đ",
                                style = MaterialTheme.typography.titleMedium,
                                fontWeight = FontWeight.Bold,
                                color = badgeColor
                            )
                            if (hasVerify) {
                                Text(
                                    text = "❓ Cần xác minh",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = GradeOrangePartial
                                )
                            } else {
                                Text(
                                    text = "✓ Đã chấm",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = GradeGreenCorrect
                                )
                            }
                        }
                    }
                } else {
                    Surface(
                        color = MaterialTheme.colorScheme.surfaceVariant,
                        shape = RoundedCornerShape(10.dp)
                    ) {
                        Text(
                            text = if (student.hasOriginalImages) "Chưa chấm" else "Chưa có ảnh",
                            style = MaterialTheme.typography.labelLarge,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp)
                        )
                    }
                }
            }

            Spacer(modifier = Modifier.height(10.dp))

            // Hàng 2 (Bước 3): Các nút nhập ảnh bài làm của Sinh viên (Chụp ảnh / Chụp tiếp, Chụp lại từ đầu, Chọn ảnh có sẵn)
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                FilledTonalButton(
                    onClick = onOpenCamera,
                    modifier = Modifier
                        .weight(1f)
                        .testTag("btn_camera_${student.mssv}"),
                    contentPadding = PaddingValues(horizontal = 10.dp, vertical = 6.dp)
                ) {
                    Icon(
                        Icons.Default.CameraAlt,
                        contentDescription = "Chụp ảnh bài làm",
                        modifier = Modifier.size(16.dp)
                    )
                    Spacer(modifier = Modifier.width(6.dp))
                    Text(
                        text = if (student.hasOriginalImages) "Chụp tiếp (${student.originalImagePaths.size})" else "Chụp ảnh",
                        style = MaterialTheme.typography.labelLarge
                    )
                }

                OutlinedButton(
                    onClick = onPickGallery,
                    modifier = Modifier
                        .weight(1f)
                        .testTag("btn_gallery_${student.mssv}"),
                    contentPadding = PaddingValues(horizontal = 10.dp, vertical = 6.dp)
                ) {
                    Icon(
                        Icons.Default.PhotoLibrary,
                        contentDescription = "Chọn ảnh có sẵn",
                        modifier = Modifier.size(16.dp)
                    )
                    Spacer(modifier = Modifier.width(6.dp))
                    Text("Chọn ảnh", style = MaterialTheme.typography.labelLarge)
                }

                if (student.hasOriginalImages) {
                    OutlinedButton(
                        onClick = onAskRetakeFromScratch,
                        modifier = Modifier.testTag("btn_retake_${student.mssv}"),
                        contentPadding = PaddingValues(horizontal = 10.dp, vertical = 6.dp)
                    ) {
                        Icon(
                            Icons.Default.DeleteSweep,
                            contentDescription = "Chụp lại từ đầu",
                            modifier = Modifier.size(16.dp),
                            tint = GradeRedWrong
                        )
                        Spacer(modifier = Modifier.width(4.dp))
                        Text("Chụp lại", style = MaterialTheme.typography.labelLarge, color = GradeRedWrong)
                    }
                } else {
                    OutlinedButton(
                        onClick = onGenerateSamplePage,
                        modifier = Modifier.testTag("btn_sample_page_${student.mssv}"),
                        contentPadding = PaddingValues(horizontal = 10.dp, vertical = 6.dp)
                    ) {
                        Icon(
                            Icons.Default.Description,
                            contentDescription = "Bài mẫu",
                            modifier = Modifier.size(16.dp)
                        )
                        Spacer(modifier = Modifier.width(4.dp))
                        Text("Ảnh mẫu", style = MaterialTheme.typography.labelLarge)
                    }
                }
            }

            // Hàng 3 (Bước 4): Khi đã chấm xong -> Hiển thị nút "Xem bài làm đã chấm" và nút "Vẽ lại thông tin chấm"
            if (student.isGraded) {
                Spacer(modifier = Modifier.height(8.dp))
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Button(
                        onClick = onViewGradedPaper,
                        modifier = Modifier
                            .weight(1.1f)
                            .testTag("btn_view_graded_${student.mssv}"),
                        contentPadding = PaddingValues(horizontal = 10.dp, vertical = 6.dp)
                    ) {
                        Icon(
                            Icons.Default.Visibility,
                            contentDescription = "Xem bài làm đã chấm",
                            modifier = Modifier.size(16.dp)
                        )
                        Spacer(modifier = Modifier.width(6.dp))
                        Text("Xem bài đã chấm", style = MaterialTheme.typography.labelLarge)
                    }

                    FilledTonalButton(
                        onClick = onRedrawGradedPaper,
                        modifier = Modifier
                            .weight(1f)
                            .testTag("btn_redraw_${student.mssv}"),
                        contentPadding = PaddingValues(horizontal = 10.dp, vertical = 6.dp)
                    ) {
                        Icon(
                            Icons.Default.AutoFixHigh,
                            contentDescription = "Vẽ lại thông tin chấm",
                            modifier = Modifier.size(16.dp)
                        )
                        Spacer(modifier = Modifier.width(6.dp))
                        Text("Vẽ lại thông tin", style = MaterialTheme.typography.labelLarge)
                    }

                    OutlinedButton(
                        onClick = onResetGrade,
                        modifier = Modifier.testTag("btn_reset_grade_${student.mssv}"),
                        contentPadding = PaddingValues(horizontal = 8.dp, vertical = 6.dp)
                    ) {
                        Icon(
                            Icons.Default.RestartAlt,
                            contentDescription = "Đặt lại chưa chấm",
                            modifier = Modifier.size(16.dp)
                        )
                    }
                }
            } else if (student.hasOriginalImages) {
                Spacer(modifier = Modifier.height(6.dp))
                OutlinedButton(
                    onClick = onViewGradedPaper,
                    modifier = Modifier.fillMaxWidth(),
                    contentPadding = PaddingValues(horizontal = 10.dp, vertical = 4.dp)
                ) {
                    Icon(
                        Icons.Default.Visibility,
                        contentDescription = "Xem ảnh bài làm gốc",
                        modifier = Modifier.size(16.dp)
                    )
                    Spacer(modifier = Modifier.width(6.dp))
                    Text(
                        "Xem ảnh bài làm gốc (${student.originalImagePaths.size} trang trong AnhGocBaiLam/${student.mssv})",
                        style = MaterialTheme.typography.labelMedium
                    )
                }
            }
        }
    }
}
