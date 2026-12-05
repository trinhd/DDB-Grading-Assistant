package com.tringuyen.ui.components

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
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
import androidx.compose.material.icons.filled.AutoFixHigh
import androidx.compose.material.icons.filled.CameraAlt
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.CloudSync
import androidx.compose.material.icons.filled.DataUsage
import androidx.compose.material.icons.filled.DeleteSweep
import androidx.compose.material.icons.filled.Download
import androidx.compose.material.icons.filled.EditNote
import androidx.compose.material.icons.filled.ExpandLess
import androidx.compose.material.icons.filled.ExpandMore
import androidx.compose.material.icons.filled.FileUpload
import androidx.compose.material.icons.filled.GroupAdd
import androidx.compose.material.icons.filled.Key
import androidx.compose.material.icons.filled.PhotoLibrary
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.RestartAlt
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
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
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
import com.tringuyen.model.AnswerKeyAnalysis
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
    onRequestClearClassList: () -> Unit,
    onStartOrStopGrading: () -> Unit,
    onExportResults: () -> Unit,
    onSelectFilterTab: (StudentFilterTab) -> Unit,
    onOpenCameraForStudent: (String) -> Unit,
    onAskRetakeFromScratch: (String) -> Unit,
    onPickGalleryForStudent: (String) -> Unit,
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
        // 1. KHUNG THÔNG TIN CÀI ĐẶT CHUNG + NÚT ẨN/HIỆN CÀI ĐẶT (Đồng bộ màu Sáng / Tối)
        item {
            Card(
                shape = RoundedCornerShape(16.dp),
                colors = CardDefaults.cardColors(
                    containerColor = MaterialTheme.colorScheme.surface
                ),
                elevation = CardDefaults.cardElevation(defaultElevation = 2.dp),
                modifier = Modifier
                    .fillMaxWidth()
                    .border(
                        width = 1.dp,
                        color = MaterialTheme.colorScheme.outline.copy(alpha = 0.35f),
                        shape = RoundedCornerShape(16.dp)
                    )
            ) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(14.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            modifier = Modifier.weight(1f)
                        ) {
                            Image(
                                painter = painterResource(id = R.drawable.img_app_logo),
                                contentDescription = "DDB Logo",
                                contentScale = ContentScale.Crop,
                                modifier = Modifier
                                    .size(40.dp)
                                    .clip(RoundedCornerShape(10.dp))
                            )
                            Spacer(modifier = Modifier.width(10.dp))
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = "Thông Tin Cài Đặt Chung",
                                    style = MaterialTheme.typography.titleMedium,
                                    color = MaterialTheme.colorScheme.primary,
                                    fontWeight = FontWeight.Bold,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                                Text(
                                    text = uiState.answerKeyAnalysis?.let {
                                        "Đáp án: ${it.sourceFileName} (${it.items.size} câu • ${formatScoreShort(it.totalScore)}đ)"
                                    } ?: "Đáp án: Chưa nhập",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                        }

                        Spacer(modifier = Modifier.width(8.dp))

                        FilledTonalButton(
                            onClick = onToggleSettings,
                            contentPadding = PaddingValues(horizontal = 10.dp, vertical = 6.dp),
                            modifier = Modifier.testTag("btn_toggle_settings")
                        ) {
                            Icon(
                                imageVector = if (uiState.isSettingsVisible) Icons.Default.ExpandLess else Icons.Default.ExpandMore,
                                contentDescription = "Ẩn/Hiện cài đặt",
                                modifier = Modifier.size(18.dp)
                            )
                            Spacer(modifier = Modifier.width(4.dp))
                            Text(
                                text = if (uiState.isSettingsVisible) "Ẩn CĐ" else "Hiện CĐ",
                                style = MaterialTheme.typography.labelLarge
                            )
                        }
                    }

                    val selectedModelVisual = remember(uiState.selectedModel) {
                        describeAiModel(uiState.selectedModel)
                    }
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            modifier = Modifier.weight(1f)
                        ) {
                            Icon(
                                imageVector = selectedModelVisual.icon,
                                contentDescription = "Biểu tượng mô hình AI",
                                tint = selectedModelVisual.tint,
                                modifier = Modifier.size(16.dp)
                            )
                            Spacer(modifier = Modifier.width(5.dp))
                            Text(
                                text = "${uiState.selectedModel} (${selectedModelVisual.tierBadge})",
                                style = MaterialTheme.typography.labelMedium,
                                color = selectedModelVisual.tint,
                                fontWeight = FontWeight.SemiBold,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                        Spacer(modifier = Modifier.width(8.dp))
                        Text(
                            text = "Đã chấm: $gradedCount/${allStudents.size} SV",
                            style = MaterialTheme.typography.labelLarge,
                            color = MaterialTheme.colorScheme.onSurface,
                            fontWeight = FontWeight.Bold
                        )
                    }

                    // Thống kê Token toàn bộ quá trình thi (Input, Output, Tổng)
                    Surface(
                        shape = RoundedCornerShape(10.dp),
                        color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.55f),
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("workspace_total_tokens_bar")
                    ) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 10.dp, vertical = 7.dp),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Icon(
                                    imageVector = Icons.Default.DataUsage,
                                    contentDescription = "Tổng Token toàn bộ quá trình thi",
                                    tint = MaterialTheme.colorScheme.primary,
                                    modifier = Modifier.size(15.dp)
                                )
                                Spacer(modifier = Modifier.width(5.dp))
                                Text(
                                    text = "Token cả kỳ thi:",
                                    style = MaterialTheme.typography.labelSmall,
                                    fontWeight = FontWeight.Bold,
                                    color = MaterialTheme.colorScheme.onSurface
                                )
                            }
                            val cacheBadge = if (uiState.totalProcessCachedInputTokens > 0L) {
                                " (Cache: ${formatTokenCount(uiState.totalProcessCachedInputTokens)})"
                            } else ""
                            Text(
                                text = "In ${formatTokenCount(uiState.totalProcessInputTokens)}$cacheBadge • Out ${formatTokenCount(uiState.totalProcessOutputTokens)} • Tổng ${formatTokenCount(uiState.totalProcessTokens)}",
                                style = MaterialTheme.typography.labelSmall,
                                fontWeight = FontWeight.SemiBold,
                                color = MaterialTheme.colorScheme.primary,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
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
                    onRequestClearClassList = onRequestClearClassList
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

        // 4. KHUNG TEXT HIỂN THỊ NHẬT KÝ HOẠT ĐỘNG CẬP NHẬT LIÊN TỤC (Đồng bộ chế độ Sáng/Tối)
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
                                        fontWeight = if (uiState.selectedStudentFilterTab == tab) FontWeight.Bold else FontWeight.Normal,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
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
                            .padding(22.dp),
                        horizontalAlignment = Alignment.CenterHorizontally
                    ) {
                        Text(
                            text = if (allStudents.isEmpty()) {
                                "Chưa có danh sách lớp. Vui lòng bấm 'Nhập DS lớp (.CSV)' ở Bước 2 để tải danh sách sinh viên."
                            } else {
                                "Không có sinh viên nào trong mục '${uiState.selectedStudentFilterTab.title}'."
                            },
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
    onRequestClearClassList: () -> Unit
) {
    var showApiKeyPlain by remember { mutableStateOf(false) }
    var modelDropdownExpanded by remember { mutableStateOf(false) }

    Card(
        shape = RoundedCornerShape(16.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
        elevation = CardDefaults.cardElevation(defaultElevation = 2.dp),
        modifier = Modifier
            .fillMaxWidth()
            .border(
                width = 1.dp,
                color = MaterialTheme.colorScheme.outline.copy(alpha = 0.25f),
                shape = RoundedCornerShape(16.dp)
            )
            .testTag("settings_panel_card")
    ) {
        Column(
            modifier = Modifier.padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            // 1. Khung nhập Gemini API Key + Nút Quét mô hình
            Text(
                text = "⚙️ Cấu Hình Gemini AI & Lưu Ý Chấm Bài",
                style = MaterialTheme.typography.titleSmall,
                fontWeight = FontWeight.Bold,
                color = MaterialTheme.colorScheme.primary
            )

            OutlinedTextField(
                value = uiState.apiKeyInput,
                onValueChange = onApiKeyChange,
                label = { Text("Gemini API Key") },
                placeholder = { Text("AIzaSy... (Nhập chuỗi API)") },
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

            // Nút Quét MH + Combobox chọn mô hình AI rộng toàn khung với danh sách bung ra rộng rãi, rõ tên mô hình
            val activeModelInfo = remember(uiState.selectedModel) {
                describeAiModel(uiState.selectedModel)
            }
            var comboboxRowWidthPx by remember { androidx.compose.runtime.mutableIntStateOf(0) }
            val density = LocalDensity.current

            Column(
                verticalArrangement = Arrangement.spacedBy(6.dp),
                modifier = Modifier
                    .fillMaxWidth()
                    .onSizeChanged { sz ->
                        comboboxRowWidthPx = sz.width
                    }
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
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
                            label = { Text("Mô hình AI (${uiState.availableModels.size})") },
                            leadingIcon = {
                                Icon(
                                    imageVector = activeModelInfo.icon,
                                    contentDescription = "Biểu tượng ${activeModelInfo.tierBadge}",
                                    tint = activeModelInfo.tint
                                )
                            },
                            trailingIcon = {
                                ExposedDropdownMenuDefaults.TrailingIcon(expanded = modelDropdownExpanded)
                            },
                            modifier = Modifier
                                .menuAnchor(MenuAnchorType.PrimaryNotEditable)
                                .fillMaxWidth()
                                .testTag("combobox_select_model")
                        )

                        val popupWidthDp = remember(comboboxRowWidthPx, density) {
                            if (comboboxRowWidthPx > 0) {
                                with(density) { comboboxRowWidthPx.toDp() }
                            } else {
                                360.dp
                            }
                        }

                        ExposedDropdownMenu(
                            expanded = modelDropdownExpanded,
                            onDismissRequest = { modelDropdownExpanded = false },
                            modifier = Modifier.width(popupWidthDp)
                        ) {
                            uiState.availableModels.forEach { modelName ->
                                val modelInfo = describeAiModel(modelName)
                                val isSelected = modelName == uiState.selectedModel
                                DropdownMenuItem(
                                    contentPadding = PaddingValues(horizontal = 12.dp, vertical = 8.dp),
                                    text = {
                                        Row(
                                            verticalAlignment = Alignment.CenterVertically,
                                            modifier = Modifier.fillMaxWidth()
                                        ) {
                                            Surface(
                                                shape = RoundedCornerShape(8.dp),
                                                color = modelInfo.tint.copy(alpha = 0.14f),
                                                modifier = Modifier.size(34.dp)
                                            ) {
                                                Box(contentAlignment = Alignment.Center) {
                                                    Icon(
                                                        imageVector = modelInfo.icon,
                                                        contentDescription = modelInfo.tierBadge,
                                                        modifier = Modifier.size(18.dp),
                                                        tint = modelInfo.tint
                                                    )
                                                }
                                            }
                                            Spacer(modifier = Modifier.width(10.dp))
                                            Column(
                                                modifier = Modifier.weight(1f),
                                                verticalArrangement = Arrangement.spacedBy(2.dp)
                                            ) {
                                                Row(
                                                    modifier = Modifier.fillMaxWidth(),
                                                    verticalAlignment = Alignment.CenterVertically,
                                                    horizontalArrangement = Arrangement.SpaceBetween
                                                ) {
                                                    Text(
                                                        text = modelName,
                                                        style = MaterialTheme.typography.bodyMedium,
                                                        fontWeight = if (isSelected) FontWeight.Bold else FontWeight.SemiBold,
                                                        color = if (isSelected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurface,
                                                        maxLines = 2,
                                                        overflow = TextOverflow.Ellipsis,
                                                        modifier = Modifier
                                                            .weight(1f)
                                                            .padding(end = 8.dp)
                                                    )
                                                    Surface(
                                                        shape = RoundedCornerShape(6.dp),
                                                        color = modelInfo.tint.copy(alpha = 0.16f)
                                                    ) {
                                                        Text(
                                                            text = modelInfo.tierBadge,
                                                            style = MaterialTheme.typography.labelSmall,
                                                            fontWeight = FontWeight.Bold,
                                                            color = modelInfo.tint,
                                                            modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp)
                                                        )
                                                    }
                                                }
                                                Text(
                                                    text = modelInfo.shortKeywords,
                                                    style = MaterialTheme.typography.bodySmall,
                                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                                    maxLines = 2,
                                                    overflow = TextOverflow.Ellipsis
                                                )
                                            }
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
                        contentPadding = PaddingValues(horizontal = 12.dp, vertical = 8.dp),
                        modifier = Modifier
                            .height(54.dp)
                            .testTag("btn_scan_models")
                    ) {
                        if (uiState.isScanningModels) {
                            CircularProgressIndicator(
                                modifier = Modifier.size(16.dp),
                                color = MaterialTheme.colorScheme.onPrimary,
                                strokeWidth = 2.dp
                            )
                        } else {
                            Icon(
                                Icons.Default.CloudSync,
                                contentDescription = "Quét mô hình",
                                modifier = Modifier.size(18.dp)
                            )
                        }
                        Spacer(modifier = Modifier.width(5.dp))
                        Text("Quét MH", maxLines = 1)
                    }
                }

                // Dòng từ khóa ngắn gọn của mô hình đang chọn
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier.padding(start = 4.dp)
                ) {
                    Surface(
                        shape = RoundedCornerShape(6.dp),
                        color = activeModelInfo.tint.copy(alpha = 0.16f)
                    ) {
                        Text(
                            text = activeModelInfo.tierBadge,
                            style = MaterialTheme.typography.labelSmall,
                            fontWeight = FontWeight.Bold,
                            color = activeModelInfo.tint,
                            modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp)
                        )
                    }
                    Spacer(modifier = Modifier.width(6.dp))
                    Text(
                        text = activeModelInfo.shortKeywords,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }

            // Khung Text để người dùng nhập thêm lưu ý, dặn dò khi chấm bài
            OutlinedTextField(
                value = uiState.userGradingNotes,
                onValueChange = onGradingNotesChange,
                label = { Text("Lưu ý, dặn dò thêm khi chấm bài") },
                placeholder = { Text("Ví dụ: Châm chước lỗi ký hiệu phép kết tự nhiên, kiểm tra kỹ cây truy vấn tối ưu...") },
                minLines = 2,
                maxLines = 4,
                leadingIcon = {
                    Icon(Icons.Default.EditNote, contentDescription = "Lưu ý chấm")
                },
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("input_user_grading_notes")
            )

            // Bước 1: Nhập Đáp án (Atomic Rubric .JSON / DOC / DOCX / PDF / MD / TXT) & Nút Phân tích lại + Khung Text hiển thị Câu hỏi & Điểm
            Text(
                text = "📘 Bước 1: Đáp Án & Barem (.JSON / PDF / Word / MD / TXT)",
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
                    contentPadding = PaddingValues(horizontal = 12.dp, vertical = 10.dp),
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
                    Text("Nhập Đáp án", maxLines = 1, overflow = TextOverflow.Ellipsis)
                }

                OutlinedButton(
                    onClick = onReanalyzeAnswerKey,
                    enabled = !uiState.isAnalyzingAnswerKey,
                    contentPadding = PaddingValues(horizontal = 12.dp, vertical = 10.dp),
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
                    Spacer(modifier = Modifier.width(5.dp))
                    Text("PT lại", maxLines = 1)
                }
            }

            // Khung Text hiển thị đã nhận được Câu hỏi số mấy (vd: Câu 1a, Câu 2b...) và số điểm tương ứng
            AnswerKeyQuestionsSummaryBox(
                answerKey = uiState.answerKeyAnalysis,
                isAnalyzing = uiState.isAnalyzingAnswerKey
            )

            // Bước 2: Nhập danh sách lớp (CSV) & Nút Xóa danh sách lớp cũ (Backup ZIP + Xóa sạch dữ liệu lớp cũ)
            Text(
                text = "👥 Bước 2: Danh Sách Lớp (.CSV: MSSV; Họ Tên)",
                style = MaterialTheme.typography.titleSmall,
                fontWeight = FontWeight.Bold
            )
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Button(
                    onClick = onImportStudentCsv,
                    enabled = !uiState.isClearingClass && !uiState.isGradingBatch,
                    contentPadding = PaddingValues(horizontal = 12.dp, vertical = 10.dp),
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
                    Text("Nhập DS lớp (.CSV)", maxLines = 1, overflow = TextOverflow.Ellipsis)
                }

                OutlinedButton(
                    onClick = onRequestClearClassList,
                    enabled = !uiState.isClearingClass && !uiState.isGradingBatch,
                    contentPadding = PaddingValues(horizontal = 12.dp, vertical = 10.dp),
                    modifier = Modifier.testTag("btn_clear_class_list")
                ) {
                    if (uiState.isClearingClass) {
                        CircularProgressIndicator(
                            modifier = Modifier.size(16.dp),
                            strokeWidth = 2.dp,
                            color = GradeRedWrong
                        )
                    } else {
                        Icon(
                            Icons.Default.DeleteSweep,
                            contentDescription = "Sao lưu và xóa danh sách lớp cũ",
                            tint = GradeRedWrong,
                            modifier = Modifier.size(18.dp)
                        )
                    }
                    Spacer(modifier = Modifier.width(5.dp))
                    Text(
                        text = "Xóa DS lớp",
                        color = GradeRedWrong,
                        maxLines = 1
                    )
                }
            }
        }
    }
}

/**
 * Khung Text hiển thị rõ đã nhận được Câu hỏi số mấy (vd: Câu 1a, Câu 1b, Câu 1c, Câu 2a, Câu 2b...)
 * và số điểm tương ứng với từng câu hỏi sau khi Nhập Đáp án.
 */
@Composable
private fun AnswerKeyQuestionsSummaryBox(
    answerKey: AnswerKeyAnalysis?,
    isAnalyzing: Boolean
) {
    Surface(
        shape = RoundedCornerShape(12.dp),
        color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.55f),
        modifier = Modifier
            .fillMaxWidth()
            .border(
                width = 1.dp,
                color = MaterialTheme.colorScheme.outline.copy(alpha = 0.3f),
                shape = RoundedCornerShape(12.dp)
            )
            .testTag("answer_key_summary_box")
    ) {
        Column(
            modifier = Modifier.padding(12.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Icon(
                        imageVector = Icons.Default.CheckCircle,
                        contentDescription = null,
                        tint = if (answerKey != null) GradeGreenCorrect else MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.size(16.dp)
                    )
                    Spacer(modifier = Modifier.width(6.dp))
                        Text(
                            text = if (isAnalyzing) {
                                "Đang nén Đáp án thành Atomic Rubric JSON (bước 0.25đ)..."
                            } else if (answerKey != null) {
                                val srcBadge = if (answerKey.isPrebuiltAtomicJson) "JSON nạp sẵn • 0 token" else "AI phân tích"
                                "Atomic Rubric ($srcBadge): ${answerKey.items.size} mục • ${answerKey.totalAtomicCriteriaCount} quy tắc (Bước ${formatScoreShort(answerKey.gradingStep)}đ • Tổng ${formatScoreShort(answerKey.totalScore)}đ)"
                            } else {
                                "Chưa nhận diện câu hỏi (Hãy nhập file Đáp án .JSON/PDF/Word/TXT)"
                            },
                            style = MaterialTheme.typography.labelLarge,
                            fontWeight = FontWeight.Bold,
                            color = MaterialTheme.colorScheme.onSurface
                        )
                    }
                }

                if (answerKey != null && answerKey.items.isNotEmpty()) {
                    val summaryLine = answerKey.items.joinToString("  •  ") { item ->
                        val label = extractCompactQuestionLabel(item.id, item.questionTitle)
                        "$label: ${formatScoreShort(item.maxScore)}đ"
                    }
                    Text(
                        text = summaryLine,
                        style = MaterialTheme.typography.bodySmall,
                        fontWeight = FontWeight.SemiBold,
                        color = MaterialTheme.colorScheme.primary
                    )

                    Column(
                        verticalArrangement = Arrangement.spacedBy(4.dp),
                        modifier = Modifier.padding(top = 2.dp)
                    ) {
                        answerKey.items.forEach { item ->
                            val label = extractCompactQuestionLabel(item.id, item.questionTitle)
                            val detailTitle = item.questionTitle
                                .removePrefix(label)
                                .removePrefix(":")
                                .removePrefix("-")
                                .trim()
                            val criteriaCount = item.atomicCriteria.size.coerceAtLeast(1)
                            val criteriaPreview = if (item.atomicCriteria.isNotEmpty()) {
                                " [" + item.atomicCriteria.joinToString(", ") { "${it.cId}: ${formatScoreShort(it.points)}đ" } + "]"
                            } else ""
                            Text(
                                text = buildString {
                                    append("• $label (${formatScoreShort(item.maxScore)}đ • $criteriaCount tiêu chí)$criteriaPreview")
                                    if (detailTitle.isNotBlank() && !detailTitle.equals(label, ignoreCase = true)) {
                                        append(" — $detailTitle")
                                    }
                                },
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                maxLines = 2,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                    }
                }
        }
    }
}

private fun extractCompactQuestionLabel(id: String, title: String): String {
    val cleanId = id.trim()
    if (cleanId.startsWith("Câu", ignoreCase = true) || cleanId.startsWith("Q", ignoreCase = true)) {
        return cleanId
    }
    val regex = Regex("(Câu\\s*\\d+[a-zA-Z]?(?:[._-]\\w+)?)", RegexOption.IGNORE_CASE)
    regex.find(title)?.let { return it.groupValues[1].trim() }
    val cCodeRegex = Regex("^C(\\d+)[_.]?([a-zA-Z0-9_]*)$", RegexOption.IGNORE_CASE)
    cCodeRegex.find(cleanId)?.let { m ->
        val num = m.groupValues[1]
        val sub = m.groupValues[2]
        return if (sub.isNotBlank()) "Câu $num$sub" else "Câu $num"
    }
    return cleanId.ifBlank { "Câu hỏi" }
}

private fun formatScoreShort(v: Double): String {
    return String.format(Locale.US, "%.2f", v).trimEnd('0').trimEnd('.')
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
        elevation = CardDefaults.cardElevation(defaultElevation = 2.dp),
        modifier = Modifier
            .fillMaxWidth()
            .border(
                width = 1.dp,
                color = MaterialTheme.colorScheme.outline.copy(alpha = 0.25f),
                shape = RoundedCornerShape(16.dp)
            )
    ) {
        Column(
            modifier = Modifier.padding(12.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                // Nút Chấm bài <-> Dừng chấm (Bước 4)
                Button(
                    onClick = onStartOrStopGrading,
                    contentPadding = PaddingValues(horizontal = 10.dp, vertical = 8.dp),
                    modifier = Modifier
                        .weight(1.1f)
                        .height(48.dp)
                        .testTag("btn_start_or_stop_grading"),
                    colors = ButtonDefaults.buttonColors(
                        containerColor = if (uiState.isGradingBatch) GradeRedWrong else GradeGreenCorrect
                    )
                ) {
                    Icon(
                        imageVector = if (uiState.isGradingBatch) Icons.Default.StopCircle else Icons.Default.PlayArrow,
                        contentDescription = if (uiState.isGradingBatch) "Dừng chấm" else "Chấm bài",
                        modifier = Modifier.size(18.dp)
                    )
                    Spacer(modifier = Modifier.width(6.dp))
                    Text(
                        text = if (uiState.isGradingBatch) {
                            if (uiState.isStopGradingRequested) "Đang dừng..." else "Dừng chấm"
                        } else {
                            "Chấm bài ($ungradedWithImagesCount)"
                        },
                        fontWeight = FontWeight.Bold,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }

                // Nút Xuất KQ CSV & PDF (Bước 5)
                Button(
                    onClick = onExportResults,
                    enabled = !uiState.isExporting,
                    contentPadding = PaddingValues(horizontal = 10.dp, vertical = 8.dp),
                    modifier = Modifier
                        .weight(0.9f)
                        .height(48.dp)
                        .testTag("btn_export_results_main"),
                    colors = ButtonDefaults.buttonColors(
                        containerColor = MaterialTheme.colorScheme.primary
                    )
                ) {
                    if (uiState.isExporting) {
                        CircularProgressIndicator(
                            modifier = Modifier.size(16.dp),
                            color = MaterialTheme.colorScheme.onPrimary,
                            strokeWidth = 2.dp
                        )
                    } else {
                        Icon(
                            Icons.Default.Download,
                            contentDescription = "Xuất kết quả",
                            modifier = Modifier.size(18.dp)
                        )
                    }
                    Spacer(modifier = Modifier.width(5.dp))
                    Text(
                        text = "Xuất KQ",
                        fontWeight = FontWeight.Bold,
                        maxLines = 1
                    )
                }
            }

            // Thanh tiến trình trạng thái (Progress bar) + Chỉ số % & Bước xử lý thời gian thực
            if (uiState.isGradingBatch || uiState.isAnalyzingAnswerKey || uiState.isScanningModels || uiState.isExporting) {
                val targetFraction = if (uiState.isGradingBatch && uiState.gradingProgressTotal > 0) {
                    if (uiState.gradingProgressFraction > 0f) {
                        uiState.gradingProgressFraction.coerceIn(0f, 1f)
                    } else {
                        ((uiState.gradingProgressCurrent - 1).coerceAtLeast(0).toFloat() / uiState.gradingProgressTotal.toFloat()).coerceIn(0f, 1f)
                    }
                } else {
                    0f
                }
                val animatedProgress by animateFloatAsState(
                    targetValue = targetFraction,
                    animationSpec = tween(durationMillis = 220, easing = LinearEasing),
                    label = "grading_progress_anim"
                )
                val progressPercent = (animatedProgress * 100f).toInt().coerceIn(0, 100)

                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(10.dp))
                        .background(MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.45f))
                        .padding(10.dp)
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            modifier = Modifier.weight(1f)
                        ) {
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
                                    uiState.isGradingBatch -> "🤖 Đang chấm SV: ${uiState.currentGradingMssv ?: "..."} (${uiState.gradingProgressCurrent}/${uiState.gradingProgressTotal})"
                                    uiState.isAnalyzingAnswerKey -> "📑 Đang phân tích Đáp án & Barem..."
                                    uiState.isScanningModels -> "☁️ Đang quét mô hình AI..."
                                    else -> "📊 Đang xuất CSV & PDF..."
                                },
                                style = MaterialTheme.typography.labelLarge,
                                fontWeight = FontWeight.Bold,
                                color = MaterialTheme.colorScheme.onSurface,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }

                        if (uiState.isGradingBatch && uiState.gradingProgressTotal > 0) {
                            Spacer(modifier = Modifier.width(8.dp))
                            Surface(
                                shape = RoundedCornerShape(6.dp),
                                color = MaterialTheme.colorScheme.primary
                            ) {
                                Text(
                                    text = "$progressPercent%",
                                    style = MaterialTheme.typography.labelMedium,
                                    fontWeight = FontWeight.ExtraBold,
                                    color = MaterialTheme.colorScheme.onPrimary,
                                    modifier = Modifier
                                        .padding(horizontal = 8.dp, vertical = 2.dp)
                                        .testTag("grading_progress_percent_badge")
                                )
                            }
                        }
                    }

                    if (uiState.isGradingBatch && uiState.gradingSubStepLabel.isNotBlank()) {
                        Spacer(modifier = Modifier.height(4.dp))
                        Text(
                            text = uiState.gradingSubStepLabel,
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }

                    Spacer(modifier = Modifier.height(8.dp))
                    if (uiState.isGradingBatch && uiState.gradingProgressTotal > 0) {
                        LinearProgressIndicator(
                            progress = { animatedProgress.coerceIn(0f, 1f) },
                            color = MaterialTheme.colorScheme.primary,
                            trackColor = MaterialTheme.colorScheme.surfaceVariant,
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(10.dp)
                                .clip(RoundedCornerShape(5.dp))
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
 * Đồng bộ hoàn toàn theo giao diện Sáng / Tối của hệ thống.
 */
@Composable
private fun LiveActivityLogBox(logs: List<ActivityLogEntry>) {
    val sdf = remember { SimpleDateFormat("HH:mm:ss", Locale.getDefault()) }
    val recentLogs = remember(logs) { logs.takeLast(6).reversed() }

    Card(
        shape = RoundedCornerShape(14.dp),
        colors = CardDefaults.cardColors(
            containerColor = MaterialTheme.colorScheme.surface
        ),
        elevation = CardDefaults.cardElevation(defaultElevation = 1.dp),
        modifier = Modifier
            .fillMaxWidth()
            .border(
                width = 1.dp,
                color = MaterialTheme.colorScheme.outline.copy(alpha = 0.35f),
                shape = RoundedCornerShape(14.dp)
            )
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
                        tint = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.size(16.dp)
                    )
                    Spacer(modifier = Modifier.width(6.dp))
                    Text(
                        text = "✨ Nhật Ký Hoạt Động Trực Tuyến",
                        style = MaterialTheme.typography.labelLarge,
                        color = MaterialTheme.colorScheme.primary,
                        fontWeight = FontWeight.Bold
                    )
                }
                Text(
                    text = "${logs.size} mục",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
            Spacer(modifier = Modifier.height(6.dp))

            if (recentLogs.isEmpty()) {
                Text(
                    text = "🚀 Hệ thống sẵn sàng! Hãy nhập Đáp án, Danh sách lớp và bấm Chấm bài.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            } else {
                recentLogs.forEach { entry ->
                    Text(
                        text = "${entry.category.emoji} [${sdf.format(Date(entry.timestamp))}] ${entry.message}",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurface,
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
 * - Bước 3: Nút Chụp ảnh / Chụp tiếp, Chọn ảnh, Xóa/Chụp lại (viết gọn để không bị tràn).
 * - Bước 4: Khi đã chấm xong, có nút "Xem bài" và "Vẽ lại".
 */
@Composable
private fun StudentExamCard(
    student: StudentRecord,
    isCurrentlyGrading: Boolean,
    onOpenCamera: () -> Unit,
    onAskRetakeFromScratch: () -> Unit,
    onPickGallery: () -> Unit,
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
        Column(modifier = Modifier.padding(12.dp)) {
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
                    val thumbPath = student.gradedImagePaths.firstOrNull()
                        ?: student.originalImagePaths.firstOrNull()
                    if (thumbPath != null && File(thumbPath).exists()) {
                        AsyncImage(
                            model = File(thumbPath),
                            contentDescription = "Ảnh bài làm ${student.mssv}",
                            contentScale = ContentScale.Crop,
                            modifier = Modifier
                                .size(44.dp)
                                .clip(RoundedCornerShape(10.dp))
                                .border(1.dp, cardBorderColor, RoundedCornerShape(10.dp))
                        )
                        Spacer(modifier = Modifier.width(10.dp))
                    }

                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = student.fullName,
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.Bold,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                        Text(
                            text = buildString {
                                append("MSSV: ${student.mssv}")
                                if (student.className.isNotBlank()) append(" • ${student.className}")
                                append(" • ${student.originalImagePaths.size} trang")
                            },
                            style = MaterialTheme.typography.labelMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }

                Spacer(modifier = Modifier.width(8.dp))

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
                            Spacer(modifier = Modifier.width(5.dp))
                            Text(
                                text = "Đang chấm",
                                style = MaterialTheme.typography.labelMedium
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
                            modifier = Modifier.padding(horizontal = 10.dp, vertical = 5.dp)
                        ) {
                            Text(
                                text = "${formatScoreShort(result.totalEarnedScore)}/${formatScoreShort(result.totalMaxScore)}đ",
                                style = MaterialTheme.typography.titleSmall,
                                fontWeight = FontWeight.Bold,
                                color = badgeColor
                            )
                            Text(
                                text = if (hasVerify) "❓ Xác minh" else "✓ Đã chấm",
                                style = MaterialTheme.typography.labelSmall,
                                color = badgeColor
                            )
                        }
                    }
                } else {
                    Surface(
                        color = MaterialTheme.colorScheme.surfaceVariant,
                        shape = RoundedCornerShape(10.dp)
                    ) {
                        Text(
                            text = if (student.hasOriginalImages) "Chưa chấm" else "Chưa có ảnh",
                            style = MaterialTheme.typography.labelMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.padding(horizontal = 9.dp, vertical = 5.dp)
                        )
                    }
                }
            }

            // Hiển thị thông tin Token Input / Output / Tổng của từng bài thi đã chấm
            if (result != null) {
                Spacer(modifier = Modifier.height(8.dp))
                val modelVisual = remember(result.modelUsed) { describeAiModel(result.modelUsed) }
                Surface(
                    shape = RoundedCornerShape(8.dp),
                    color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.55f),
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("student_tokens_${student.mssv}")
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 8.dp, vertical = 5.dp),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Icon(
                                imageVector = modelVisual.icon,
                                contentDescription = result.modelUsed,
                                tint = modelVisual.tint,
                                modifier = Modifier.size(14.dp)
                            )
                            Spacer(modifier = Modifier.width(4.dp))
                            Text(
                                text = "Token:",
                                style = MaterialTheme.typography.labelSmall,
                                fontWeight = FontWeight.Bold,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                        val cachedPart = if (result.cachedInputTokens > 0) {
                            " (Cache ${formatTokenCount(result.cachedInputTokens)})"
                        } else ""
                        Text(
                            text = "In ${formatTokenCount(result.inputTokens)}$cachedPart • Out ${formatTokenCount(result.outputTokens)} • Tổng ${formatTokenCount(result.totalTokens)}",
                            style = MaterialTheme.typography.labelSmall,
                            fontWeight = FontWeight.SemiBold,
                            color = MaterialTheme.colorScheme.onSurface,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }
            }

            Spacer(modifier = Modifier.height(10.dp))

            // Hàng 2 (Bước 3): Các nút nhập ảnh bài làm viết gọn
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                FilledTonalButton(
                    onClick = onOpenCamera,
                    modifier = Modifier
                        .weight(1f)
                        .testTag("btn_camera_${student.mssv}"),
                    contentPadding = PaddingValues(horizontal = 8.dp, vertical = 6.dp)
                ) {
                    Icon(
                        Icons.Default.CameraAlt,
                        contentDescription = "Chụp ảnh bài làm",
                        modifier = Modifier.size(16.dp)
                    )
                    Spacer(modifier = Modifier.width(4.dp))
                    Text(
                        text = if (student.hasOriginalImages) "Chụp+${student.originalImagePaths.size}" else "Chụp ảnh",
                        style = MaterialTheme.typography.labelMedium,
                        maxLines = 1
                    )
                }

                OutlinedButton(
                    onClick = onPickGallery,
                    modifier = Modifier
                        .weight(1f)
                        .testTag("btn_gallery_${student.mssv}"),
                    contentPadding = PaddingValues(horizontal = 8.dp, vertical = 6.dp)
                ) {
                    Icon(
                        Icons.Default.PhotoLibrary,
                        contentDescription = "Chọn ảnh có sẵn",
                        modifier = Modifier.size(16.dp)
                    )
                    Spacer(modifier = Modifier.width(4.dp))
                    Text(
                        text = "Chọn ảnh",
                        style = MaterialTheme.typography.labelMedium,
                        maxLines = 1
                    )
                }

                if (student.hasOriginalImages) {
                    OutlinedButton(
                        onClick = onAskRetakeFromScratch,
                        modifier = Modifier.testTag("btn_retake_${student.mssv}"),
                        contentPadding = PaddingValues(horizontal = 8.dp, vertical = 6.dp)
                    ) {
                        Icon(
                            Icons.Default.DeleteSweep,
                            contentDescription = "Chụp lại từ đầu",
                            modifier = Modifier.size(16.dp),
                            tint = GradeRedWrong
                        )
                        Spacer(modifier = Modifier.width(4.dp))
                        Text(
                            text = "Chụp lại",
                            style = MaterialTheme.typography.labelMedium,
                            color = GradeRedWrong,
                            maxLines = 1
                        )
                    }
                }
            }

            // Hàng 3 (Bước 4): Khi đã chấm xong -> Hiển thị nút "Xem bài" và "Vẽ lại" ngắn gọn
            if (student.isGraded) {
                Spacer(modifier = Modifier.height(8.dp))
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    Button(
                        onClick = onViewGradedPaper,
                        modifier = Modifier
                            .weight(1f)
                            .testTag("btn_view_graded_${student.mssv}"),
                        contentPadding = PaddingValues(horizontal = 8.dp, vertical = 6.dp)
                    ) {
                        Icon(
                            Icons.Default.Visibility,
                            contentDescription = "Xem bài đã chấm",
                            modifier = Modifier.size(16.dp)
                        )
                        Spacer(modifier = Modifier.width(4.dp))
                        Text(
                            text = "Xem bài",
                            style = MaterialTheme.typography.labelMedium,
                            maxLines = 1
                        )
                    }

                    FilledTonalButton(
                        onClick = onRedrawGradedPaper,
                        modifier = Modifier
                            .weight(1f)
                            .testTag("btn_redraw_${student.mssv}"),
                        contentPadding = PaddingValues(horizontal = 8.dp, vertical = 6.dp)
                    ) {
                        Icon(
                            Icons.Default.AutoFixHigh,
                            contentDescription = "Vẽ lại thông tin chấm",
                            modifier = Modifier.size(16.dp)
                        )
                        Spacer(modifier = Modifier.width(4.dp))
                        Text(
                            text = "Vẽ lại",
                            style = MaterialTheme.typography.labelMedium,
                            maxLines = 1
                        )
                    }

                    OutlinedButton(
                        onClick = onResetGrade,
                        modifier = Modifier.testTag("btn_reset_grade_${student.mssv}"),
                        contentPadding = PaddingValues(horizontal = 8.dp, vertical = 6.dp)
                    ) {
                        Icon(
                            Icons.Default.RestartAlt,
                            contentDescription = "Chấm lại",
                            modifier = Modifier.size(16.dp)
                        )
                        Spacer(modifier = Modifier.width(3.dp))
                        Text(
                            text = "Đặt lại",
                            style = MaterialTheme.typography.labelMedium,
                            maxLines = 1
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
                        contentDescription = "Xem ảnh gốc",
                        modifier = Modifier.size(16.dp)
                    )
                    Spacer(modifier = Modifier.width(6.dp))
                    Text(
                        text = "Xem ảnh gốc (${student.originalImagePaths.size} trang)",
                        style = MaterialTheme.typography.labelMedium,
                        maxLines = 1
                    )
                }
            }
        }
    }
}
