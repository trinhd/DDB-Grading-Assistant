package com.tringuyen.ui.components

import android.graphics.Canvas
import android.graphics.Movie
import android.os.Build
import android.os.SystemClock
import android.view.View
import android.widget.ImageView
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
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
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.AccessTime
import androidx.compose.material.icons.filled.Email
import androidx.compose.material.icons.filled.Info
import androidx.compose.material.icons.filled.Person
import androidx.compose.material.icons.filled.Verified
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import com.tringuyen.BuildConfig
import com.tringuyen.R

/**
 * Tab Giới thiệu (About):
 * - Hình minh họa: ảnh GIF animation đính kèm (res/raw/about_animation.gif)
 * - Tác giả: Nguyễn Hồ Duy Tri + Google AI Studio
 * - Liên hệ: tringuyen@uit.edu.vn
 * - Phiên bản: version hiện tại của phần mềm (BuildConfig.VERSION_NAME)
 * - Thời điểm biên dịch: timestamp tại thời điểm biên dịch theo định dạng dd/MM/yyyy HH:mm:ss (BuildConfig.BUILD_TIMESTAMP)
 */
@Composable
fun AboutTab() {
    LazyColumn(
        modifier = Modifier
            .fillMaxSize()
            .padding(horizontal = 16.dp)
            .testTag("about_tab"),
        verticalArrangement = Arrangement.spacedBy(14.dp),
        contentPadding = PaddingValues(vertical = 12.dp)
    ) {
        // 1. Hình minh họa: ảnh GIF animation đính kèm
        item {
            Card(
                shape = RoundedCornerShape(18.dp),
                colors = CardDefaults.cardColors(
                    containerColor = MaterialTheme.colorScheme.surface
                ),
                elevation = CardDefaults.cardElevation(defaultElevation = 2.dp),
                modifier = Modifier
                    .fillMaxWidth()
                    .border(
                        width = 1.dp,
                        color = MaterialTheme.colorScheme.outline.copy(alpha = 0.3f),
                        shape = RoundedCornerShape(18.dp)
                    )
            ) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(14.dp),
                    horizontalAlignment = Alignment.CenterHorizontally
                ) {
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .aspectRatio(16f / 9f)
                            .clip(RoundedCornerShape(14.dp))
                            .background(Color.Transparent)
                            .testTag("about_gif_container"),
                        contentAlignment = Alignment.Center
                    ) {
                        AnimatedGifIllustration(
                            rawResId = R.raw.about_animation,
                            modifier = Modifier.fillMaxSize()
                        )
                    }

                    Spacer(modifier = Modifier.height(12.dp))

                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.Center
                    ) {
                        Image(
                            painter = painterResource(id = R.drawable.img_app_logo),
                            contentDescription = "DDB Grading Assistant Logo",
                            contentScale = ContentScale.Crop,
                            modifier = Modifier
                                .size(44.dp)
                                .clip(RoundedCornerShape(10.dp))
                        )
                        Spacer(modifier = Modifier.width(10.dp))
                        Column {
                            Text(
                                text = "DDB Grading Assistant",
                                style = MaterialTheme.typography.titleLarge,
                                fontWeight = FontWeight.Bold,
                                color = MaterialTheme.colorScheme.primary
                            )
                            Text(
                                text = "Trợ lý AI chấm thi tự luận Cơ sở dữ liệu phân tán",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }
                }
            }
        }

        // 2. Thông tin Tác giả, Liên hệ, Phiên bản, Thời điểm biên dịch
        item {
            Card(
                shape = RoundedCornerShape(18.dp),
                colors = CardDefaults.cardColors(
                    containerColor = MaterialTheme.colorScheme.surface
                ),
                elevation = CardDefaults.cardElevation(defaultElevation = 2.dp),
                modifier = Modifier
                    .fillMaxWidth()
                    .border(
                        width = 1.dp,
                        color = MaterialTheme.colorScheme.outline.copy(alpha = 0.3f),
                        shape = RoundedCornerShape(18.dp)
                    )
            ) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(16.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Icon(
                            imageVector = Icons.Default.Info,
                            contentDescription = "Thông tin phần mềm",
                            tint = MaterialTheme.colorScheme.primary,
                            modifier = Modifier.size(20.dp)
                        )
                        Spacer(modifier = Modifier.width(8.dp))
                        Text(
                            text = "Thông Tin Phần Mềm",
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.Bold
                        )
                    }

                    HorizontalDivider(color = MaterialTheme.colorScheme.outline.copy(alpha = 0.2f))

                    AboutInfoRow(
                        icon = Icons.Default.Person,
                        label = "Tác giả",
                        value = "Nguyễn Hồ Duy Tri + Google AI Studio",
                        tag = "about_author"
                    )

                    HorizontalDivider(color = MaterialTheme.colorScheme.outline.copy(alpha = 0.15f))

                    AboutInfoRow(
                        icon = Icons.Default.Email,
                        label = "Liên hệ",
                        value = "tringuyen@uit.edu.vn\nduytri1009@gmail.com",
                        tag = "about_contact"
                    )

                    HorizontalDivider(color = MaterialTheme.colorScheme.outline.copy(alpha = 0.15f))

                    AboutInfoRow(
                        icon = Icons.Default.Verified,
                        label = "Phiên bản",
                        value = "${BuildConfig.VERSION_NAME} (Code: ${BuildConfig.VERSION_CODE})",
                        tag = "about_version"
                    )

                    HorizontalDivider(color = MaterialTheme.colorScheme.outline.copy(alpha = 0.15f))

                    AboutInfoRow(
                        icon = Icons.Default.AccessTime,
                        label = "Thời điểm biên dịch",
                        value = BuildConfig.BUILD_TIMESTAMP,
                        tag = "about_build_timestamp"
                    )
                }
            }
        }
    }
}

@Composable
private fun AboutInfoRow(
    icon: ImageVector,
    label: String,
    value: String,
    tag: String
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .testTag(tag),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Surface(
            color = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.6f),
            shape = RoundedCornerShape(10.dp),
            modifier = Modifier.size(38.dp)
        ) {
            Box(contentAlignment = Alignment.Center) {
                Icon(
                    imageVector = icon,
                    contentDescription = label,
                    tint = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.size(20.dp)
                )
            }
        }
        Spacer(modifier = Modifier.width(12.dp))
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = label,
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            Text(
                text = value,
                style = MaterialTheme.typography.bodyLarge,
                fontWeight = FontWeight.Bold,
                color = MaterialTheme.colorScheme.onSurface
            )
        }
    }
}

/**
 * Hiển thị ảnh GIF animation từ res/raw trên mọi phiên bản Android (API 24+).
 */
@Composable
private fun AnimatedGifIllustration(
    rawResId: Int,
    modifier: Modifier = Modifier
) {
    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
        AndroidView(
            modifier = modifier,
            factory = { ctx ->
                ImageView(ctx).apply {
                    scaleType = ImageView.ScaleType.FIT_CENTER
                    runCatching {
                        val source = android.graphics.ImageDecoder.createSource(ctx.resources, rawResId)
                        val drawable = android.graphics.ImageDecoder.decodeDrawable(source)
                        setImageDrawable(drawable)
                        if (drawable is android.graphics.drawable.AnimatedImageDrawable) {
                            drawable.repeatCount = android.graphics.drawable.AnimatedImageDrawable.REPEAT_INFINITE
                            drawable.start()
                        }
                    }
                }
            }
        )
    } else {
        AndroidView(
            modifier = modifier,
            factory = { ctx ->
                object : View(ctx) {
                    @Suppress("DEPRECATION")
                    private val movie: Movie? = runCatching {
                        ctx.resources.openRawResource(rawResId).use { Movie.decodeStream(it) }
                    }.getOrNull()
                    private var movieStart: Long = 0L

                    override fun onDraw(canvas: Canvas) {
                        super.onDraw(canvas)
                        val m = movie ?: return
                        val now = SystemClock.uptimeMillis()
                        if (movieStart == 0L) movieStart = now
                        val dur = m.duration().let { if (it <= 0) 1000 else it }
                        val relTime = ((now - movieStart) % dur).toInt()
                        m.setTime(relTime)
                        if (m.width() > 0 && m.height() > 0 && width > 0 && height > 0) {
                            val scale = minOf(width.toFloat() / m.width(), height.toFloat() / m.height())
                            canvas.save()
                            val dx = (width - m.width() * scale) / 2f
                            val dy = (height - m.height() * scale) / 2f
                            canvas.translate(dx, dy)
                            canvas.scale(scale, scale)
                            m.draw(canvas, 0f, 0f)
                            canvas.restore()
                        }
                        postInvalidateOnAnimation()
                    }
                }
            }
        )
    }
}
