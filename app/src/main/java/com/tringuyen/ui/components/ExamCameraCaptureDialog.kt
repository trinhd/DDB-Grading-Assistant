package com.tringuyen.ui.components

import android.Manifest
import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Matrix
import android.view.OrientationEventListener
import android.view.Surface
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.camera.core.AspectRatio
import androidx.camera.core.Camera
import androidx.camera.core.CameraSelector
import androidx.camera.core.FocusMeteringAction
import androidx.camera.core.ImageCapture
import androidx.camera.core.ImageCaptureException
import androidx.camera.core.ImageProxy
import androidx.camera.core.Preview
import androidx.camera.core.resolutionselector.AspectRatioStrategy
import androidx.camera.core.resolutionselector.ResolutionSelector
import androidx.camera.lifecycle.ProcessCameraProvider
import androidx.camera.view.PreviewView
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.CameraAlt
import androidx.compose.material.icons.filled.CenterFocusStrong
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.CropLandscape
import androidx.compose.material.icons.filled.CropPortrait
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.content.ContextCompat
import androidx.lifecycle.compose.LocalLifecycleOwner
import coil.compose.AsyncImage
import com.tringuyen.model.StudentRecord
import kotlinx.coroutines.delay
import java.io.File
import java.util.concurrent.TimeUnit

/**
 * Bước 3: Khung chụp ảnh bài thi theo đúng tỷ lệ 4:3 của camera chính điện thoại.
 * - Tự động nhận diện chiều cầm máy (Dọc hay Ngang) thông qua cảm biến định hướng (OrientationEventListener)
 *   và hiển thị trong khung thông tin nhỏ (loại bỏ nút bấm xoay thủ công).
 * - Cho phép người dùng chạm trực tiếp vào màn hình khung ngắm để lấy nét & đo sáng (Tap-to-Focus AF/AE)
 *   vào vùng chữ viết tay cần chụp rõ.
 * - Các trang bài thi gốc được lưu trực tiếp vào ./files/AnhGocBaiLam/{MSSV}.
 */
@Composable
fun ExamCameraCaptureDialog(
    student: StudentRecord,
    onPageCaptured: (Bitmap) -> Unit,
    onConfirmComplete: () -> Unit
) {
    BackHandler { onConfirmComplete() }

    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current

    var hasCameraPermission by remember {
        mutableStateOf(
            ContextCompat.checkSelfPermission(context, Manifest.permission.CAMERA) ==
                PackageManager.PERMISSION_GRANTED
        )
    }

    val permissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission()
    ) { granted ->
        hasCameraPermission = granted
    }

    LaunchedEffect(Unit) {
        if (!hasCameraPermission) {
            permissionLauncher.launch(Manifest.permission.CAMERA)
        }
    }

    // Tự động nhận diện chiều Dọc / Ngang từ cảm biến gia tốc / định hướng thiết bị
    var isSensorLandscape by remember { mutableStateOf(false) }
    var sensorSurfaceRotation by remember { mutableIntStateOf(Surface.ROTATION_0) }

    val resolutionSelector4x3 = remember {
        ResolutionSelector.Builder()
            .setAspectRatioStrategy(
                AspectRatioStrategy(
                    AspectRatio.RATIO_4_3,
                    AspectRatioStrategy.FALLBACK_RULE_AUTO
                )
            )
            .build()
    }
    val imageCapture = remember {
        ImageCapture.Builder()
            .setCaptureMode(ImageCapture.CAPTURE_MODE_MINIMIZE_LATENCY)
            .setResolutionSelector(resolutionSelector4x3)
            .build()
    }

    DisposableEffect(context) {
        val orientationListener = object : OrientationEventListener(context) {
            override fun onOrientationChanged(orientation: Int) {
                if (orientation == ORIENTATION_UNKNOWN) return
                val newRotation = when (orientation) {
                    in 45..134 -> Surface.ROTATION_270
                    in 135..224 -> Surface.ROTATION_180
                    in 225..314 -> Surface.ROTATION_90
                    else -> Surface.ROTATION_0
                }
                val landscapeNow = (newRotation == Surface.ROTATION_90 || newRotation == Surface.ROTATION_270)
                if (sensorSurfaceRotation != newRotation) {
                    sensorSurfaceRotation = newRotation
                    imageCapture.targetRotation = newRotation
                }
                if (isSensorLandscape != landscapeNow) {
                    isSensorLandscape = landscapeNow
                }
            }
        }
        if (orientationListener.canDetectOrientation()) {
            orientationListener.enable()
        }
        onDispose {
            orientationListener.disable()
        }
    }

    var isCapturing by remember { mutableStateOf(false) }
    var cameraErrorText by remember { mutableStateOf<String?>(null) }

    // Tham chiếu Camera và PreviewView để xử lý chạm lấy nét (Tap-to-Focus)
    var activeCamera by remember { mutableStateOf<Camera?>(null) }
    var activePreviewView by remember { mutableStateOf<PreviewView?>(null) }
    var focusTapOffset by remember { mutableStateOf<Offset?>(null) }
    var focusTriggerId by remember { mutableLongStateOf(0L) }
    var isFocusLockedSuccess by remember { mutableStateOf(false) }

    LaunchedEffect(focusTriggerId) {
        if (focusTriggerId > 0L) {
            delay(1350L)
            focusTapOffset = null
            isFocusLockedSuccess = false
        }
    }

    Surface(
        modifier = Modifier
            .fillMaxSize()
            .testTag("camera_capture_screen"),
        color = MaterialTheme.colorScheme.background
    ) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .statusBarsPadding()
                .navigationBarsPadding()
                .padding(14.dp),
            verticalArrangement = Arrangement.SpaceBetween
        ) {
            // Thanh tiêu đề thông tin SV + Khung nhỏ báo hiệu chiều chụp (Dọc / Ngang) theo cảm biến
            Card(
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                shape = RoundedCornerShape(14.dp),
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(modifier = Modifier.padding(12.dp)) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = "Chụp bài: ${student.fullName}",
                                style = MaterialTheme.typography.titleMedium,
                                fontWeight = FontWeight.Bold,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                            Text(
                                text = "MSSV: ${student.mssv} • ./files/AnhGocBaiLam/${student.mssv}",
                                style = MaterialTheme.typography.labelMedium,
                                color = MaterialTheme.colorScheme.primary,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                        Spacer(modifier = Modifier.width(8.dp))

                        // Khung nhỏ hiển thị thông tin chiều chụp Ngang hay Dọc theo cảm biến (không phải nút xoay)
                        Surface(
                            shape = RoundedCornerShape(10.dp),
                            color = MaterialTheme.colorScheme.secondaryContainer,
                            modifier = Modifier
                                .border(
                                    width = 1.dp,
                                    color = MaterialTheme.colorScheme.outline.copy(alpha = 0.45f),
                                    shape = RoundedCornerShape(10.dp)
                                )
                                .testTag("sensor_orientation_badge")
                        ) {
                            Row(
                                modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Icon(
                                    imageVector = if (isSensorLandscape) {
                                        Icons.Default.CropLandscape
                                    } else {
                                        Icons.Default.CropPortrait
                                    },
                                    contentDescription = "Cảm biến chiều chụp",
                                    tint = MaterialTheme.colorScheme.onSecondaryContainer,
                                    modifier = Modifier.size(16.dp)
                                )
                                Spacer(modifier = Modifier.width(5.dp))
                                Column {
                                    Text(
                                        text = if (isSensorLandscape) "Ngang (4:3)" else "Dọc (3:4)",
                                        style = MaterialTheme.typography.labelMedium,
                                        fontWeight = FontWeight.Bold,
                                        color = MaterialTheme.colorScheme.onSecondaryContainer
                                    )
                                    Text(
                                        text = "Theo cảm biến",
                                        style = MaterialTheme.typography.labelSmall,
                                        color = MaterialTheme.colorScheme.onSecondaryContainer.copy(alpha = 0.78f)
                                    )
                                }
                            }
                        }
                    }
                }
            }

            // Khung ngắm Camera chính + Chạm màn hình để lấy nét vùng ảnh (Tap-to-Focus)
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .weight(1f)
                    .padding(vertical = 8.dp),
                contentAlignment = Alignment.Center
            ) {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .aspectRatio(3f / 4f)
                        .clip(RoundedCornerShape(18.dp))
                        .border(2.dp, MaterialTheme.colorScheme.primary, RoundedCornerShape(18.dp))
                        .background(Color(0xFF050308))
                        .pointerInput(hasCameraPermission, cameraErrorText) {
                            if (!hasCameraPermission || cameraErrorText != null) return@pointerInput
                            detectTapGestures { tapOffset ->
                                focusTapOffset = tapOffset
                                isFocusLockedSuccess = false
                                focusTriggerId = System.currentTimeMillis()

                                val previewView = activePreviewView
                                val camera = activeCamera
                                if (previewView != null && camera != null) {
                                    runCatching {
                                        val pointFactory = previewView.meteringPointFactory
                                        val afPoint = pointFactory.createPoint(tapOffset.x, tapOffset.y)
                                        val focusAction = FocusMeteringAction.Builder(
                                            afPoint,
                                            FocusMeteringAction.FLAG_AF or FocusMeteringAction.FLAG_AE
                                        )
                                            .setAutoCancelDuration(4, TimeUnit.SECONDS)
                                            .build()
                                        val future = camera.cameraControl.startFocusAndMetering(focusAction)
                                        future.addListener(
                                            {
                                                runCatching {
                                                    val res = future.get()
                                                    isFocusLockedSuccess = res?.isFocusSuccessful == true
                                                }
                                            },
                                            ContextCompat.getMainExecutor(context)
                                        )
                                    }
                                }
                            }
                        }
                        .testTag("camera_preview_tap_focus_box"),
                    contentAlignment = Alignment.Center
                ) {
                    if (hasCameraPermission && cameraErrorText == null) {
                        AndroidView(
                            modifier = Modifier.fillMaxSize(),
                            factory = { ctx ->
                                val previewView = PreviewView(ctx).apply {
                                    implementationMode = PreviewView.ImplementationMode.COMPATIBLE
                                    scaleType = PreviewView.ScaleType.FIT_CENTER
                                }
                                activePreviewView = previewView
                                val cameraProviderFuture = ProcessCameraProvider.getInstance(ctx)
                                cameraProviderFuture.addListener({
                                    runCatching {
                                        val cameraProvider = cameraProviderFuture.get()
                                        val preview = Preview.Builder()
                                            .setResolutionSelector(resolutionSelector4x3)
                                            .build()
                                            .also { it.setSurfaceProvider(previewView.surfaceProvider) }

                                        cameraProvider.unbindAll()
                                        activeCamera = cameraProvider.bindToLifecycle(
                                            lifecycleOwner,
                                            CameraSelector.DEFAULT_BACK_CAMERA,
                                            preview,
                                            imageCapture
                                        )
                                    }.onFailure { err ->
                                        cameraErrorText = "Không tìm thấy camera vật lý (${err.localizedMessage}). Bạn có thể dùng nút 'Chọn ảnh' ở ngoài danh sách."
                                    }
                                }, ContextCompat.getMainExecutor(ctx))
                                previewView
                            }
                        )
                    } else {
                        Column(
                            modifier = Modifier.padding(24.dp),
                            horizontalAlignment = Alignment.CenterHorizontally
                        ) {
                            Icon(
                                imageVector = Icons.Default.CameraAlt,
                                contentDescription = "Camera",
                                tint = MaterialTheme.colorScheme.primary,
                                modifier = Modifier.size(48.dp)
                            )
                            Spacer(modifier = Modifier.height(12.dp))
                            Text(
                                text = cameraErrorText
                                    ?: "Cần cấp quyền Camera để chụp trực tiếp bài thi tự luận của sinh viên.",
                                style = MaterialTheme.typography.bodyMedium,
                                color = Color.White
                            )
                            Spacer(modifier = Modifier.height(14.dp))
                            if (!hasCameraPermission) {
                                Button(onClick = { permissionLauncher.launch(Manifest.permission.CAMERA) }) {
                                    Icon(Icons.Default.CameraAlt, contentDescription = null)
                                    Spacer(modifier = Modifier.width(6.dp))
                                    Text("Cấp quyền Camera")
                                }
                            }
                        }
                    }

                    // Khung căn chỉnh trang giấy thi
                    Box(
                        modifier = Modifier
                            .fillMaxSize()
                            .padding(18.dp)
                            .border(
                                width = 1.dp,
                                color = Color.White.copy(alpha = 0.42f),
                                shape = RoundedCornerShape(8.dp)
                            )
                    )

                    // Nhãn hướng dẫn nhỏ ở góc trên khung ngắm: Chạm để lấy nét & trạng thái cảm biến
                    Surface(
                        shape = RoundedCornerShape(20.dp),
                        color = Color.Black.copy(alpha = 0.62f),
                        modifier = Modifier
                            .align(Alignment.TopCenter)
                            .padding(top = 10.dp)
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Icon(
                                imageVector = Icons.Default.CenterFocusStrong,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.primary,
                                modifier = Modifier.size(14.dp)
                            )
                            Spacer(modifier = Modifier.width(5.dp))
                            Text(
                                text = if (focusTapOffset != null) {
                                    if (isFocusLockedSuccess) "Đã khóa nét vùng chọn" else "Đang lấy nét vùng chọn..."
                                } else {
                                    "Chạm vào vùng bài viết để lấy nét • Đang chụp: ${if (isSensorLandscape) "Ngang" else "Dọc"}"
                                },
                                style = MaterialTheme.typography.labelSmall,
                                color = Color.White
                            )
                        }
                    }

                    // Vòng tròn/khung ngắm phản hồi trực quan tại vị trí người dùng chạm lấy nét
                    val currentTap = focusTapOffset
                    val ringScale by animateFloatAsState(
                        targetValue = if (currentTap != null) 1f else 1.35f,
                        animationSpec = tween(durationMillis = 220),
                        label = "focus_ring_scale"
                    )
                    if (currentTap != null) {
                        val focusRingColor = if (isFocusLockedSuccess) {
                            Color(0xFF10B981)
                        } else {
                            MaterialTheme.colorScheme.primary
                        }
                        Canvas(modifier = Modifier.fillMaxSize()) {
                            val outerRadius = 34.dp.toPx() * ringScale
                            val innerRadius = 8.dp.toPx()
                            drawCircle(
                                color = focusRingColor,
                                radius = outerRadius,
                                center = currentTap,
                                style = Stroke(width = 2.5.dp.toPx())
                            )
                            drawCircle(
                                color = focusRingColor.copy(alpha = 0.25f),
                                radius = outerRadius * 0.65f,
                                center = currentTap
                            )
                            drawCircle(
                                color = Color.White,
                                radius = innerRadius,
                                center = currentTap,
                                style = Stroke(width = 1.5.dp.toPx())
                            )
                        }
                    }
                }
            }

            // Dải xem trước các trang đã chụp của sinh viên này
            if (student.originalImagePaths.isNotEmpty()) {
                LazyRow(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(bottom = 8.dp),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    itemsIndexed(student.originalImagePaths) { idx, path ->
                        Box(
                            modifier = Modifier
                                .size(width = 60.dp, height = 80.dp)
                                .clip(RoundedCornerShape(8.dp))
                                .border(1.5.dp, Color(0xFF10B981), RoundedCornerShape(8.dp))
                        ) {
                            AsyncImage(
                                model = File(path),
                                contentDescription = "Trang ${idx + 1}",
                                contentScale = ContentScale.Crop,
                                modifier = Modifier.fillMaxSize()
                            )
                            Box(
                                modifier = Modifier
                                    .align(Alignment.BottomCenter)
                                    .fillMaxWidth()
                                    .background(Color.Black.copy(alpha = 0.7f))
                                    .padding(vertical = 2.dp),
                                contentAlignment = Alignment.Center
                            ) {
                                Text(
                                    text = "Tr.${idx + 1}",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = Color.White
                                )
                            }
                        }
                    }
                }
            }

            // Cụm nút điều khiển: Chụp trang bài thi và Xong
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Button(
                    onClick = {
                        if (hasCameraPermission && cameraErrorText == null && !isCapturing) {
                            isCapturing = true
                            val capturedInLandscape = isSensorLandscape
                            imageCapture.takePicture(
                                ContextCompat.getMainExecutor(context),
                                object : ImageCapture.OnImageCapturedCallback() {
                                    override fun onCaptureSuccess(image: ImageProxy) {
                                        val bmp = imageProxyToBitmap(image, capturedInLandscape)
                                        image.close()
                                        isCapturing = false
                                        if (bmp != null) {
                                            onPageCaptured(bmp)
                                        }
                                    }

                                    override fun onError(exception: ImageCaptureException) {
                                        isCapturing = false
                                    }
                                }
                            )
                        }
                    },
                    enabled = hasCameraPermission && cameraErrorText == null && !isCapturing,
                    modifier = Modifier
                        .weight(1f)
                        .height(50.dp)
                        .testTag("btn_capture_exam_page"),
                    colors = ButtonDefaults.buttonColors(containerColor = MaterialTheme.colorScheme.primary)
                ) {
                    if (isCapturing) {
                        CircularProgressIndicator(
                            modifier = Modifier.size(18.dp),
                            color = MaterialTheme.colorScheme.onPrimary,
                            strokeWidth = 2.dp
                        )
                    } else {
                        Icon(Icons.Default.CameraAlt, contentDescription = "Chụp trang")
                    }
                    Spacer(modifier = Modifier.width(6.dp))
                    Text(
                        text = "Chụp Tr.${student.originalImagePaths.size + 1} (${if (isSensorLandscape) "Ngang" else "Dọc"})",
                        fontWeight = FontWeight.Bold
                    )
                }

                Button(
                    onClick = onConfirmComplete,
                    modifier = Modifier
                        .weight(1f)
                        .height(50.dp)
                        .testTag("btn_confirm_complete_capture"),
                    colors = ButtonDefaults.buttonColors(containerColor = Color(0xFF10B981))
                ) {
                    Icon(Icons.Default.CheckCircle, contentDescription = "Hoàn thành chụp")
                    Spacer(modifier = Modifier.width(6.dp))
                    Text(
                        text = "Xong (${student.originalImagePaths.size} tr)",
                        fontWeight = FontWeight.Bold
                    )
                }
            }
        }
    }
}

private fun imageProxyToBitmap(image: ImageProxy, capturedInLandscape: Boolean): Bitmap? {
    return runCatching {
        val buffer = image.planes[0].buffer
        val bytes = ByteArray(buffer.remaining())
        buffer.get(bytes)
        val raw = BitmapFactory.decodeByteArray(bytes, 0, bytes.size) ?: return null
        val rotationDegrees = image.imageInfo.rotationDegrees
        val matrix = Matrix()
        if (rotationDegrees != 0) {
            matrix.postRotate(rotationDegrees.toFloat())
        }
        var rotated = Bitmap.createBitmap(raw, 0, 0, raw.width, raw.height, matrix, true)
        if (capturedInLandscape && rotated.height > rotated.width) {
            val m2 = Matrix().apply { postRotate(90f) }
            rotated = Bitmap.createBitmap(rotated, 0, 0, rotated.width, rotated.height, m2, true)
        } else if (!capturedInLandscape && rotated.width > rotated.height) {
            val m2 = Matrix().apply { postRotate(90f) }
            rotated = Bitmap.createBitmap(rotated, 0, 0, rotated.width, rotated.height, m2, true)
        }
        rotated
    }.getOrNull()
}
