package com.tringuyen.data

import android.app.DownloadManager
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Environment
import com.tringuyen.BuildConfig
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONArray
import org.json.JSONObject
import java.util.concurrent.TimeUnit

data class GithubReleaseInfo(
    val tagName: String,
    val releaseTitle: String,
    val releaseNotes: String,
    val publishedAt: String,
    val htmlUrl: String,
    val apkDownloadUrl: String?,
    val apkFileName: String?,
    val apkSizeBytes: Long,
    val isNewerThanCurrent: Boolean,
    val hasPublishedRelease: Boolean = true
)

/**
 * Kiểm tra phiên bản mới nhất và tải bản cập nhật tự động từ kho lưu trữ GitHub:
 * https://github.com/trinhd/DDB-Grading-Assistant
 */
object GithubUpdateService {

    const val REPO_OWNER = "trinhd"
    const val REPO_NAME = "DDB-Grading-Assistant"
    const val REPO_WEB_URL = "https://github.com/$REPO_OWNER/$REPO_NAME"
    const val RELEASES_WEB_URL = "https://github.com/$REPO_OWNER/$REPO_NAME/releases"
    private const val LATEST_RELEASE_API_URL =
        "https://api.github.com/repos/$REPO_OWNER/$REPO_NAME/releases/latest"
    private const val ALL_RELEASES_API_URL =
        "https://api.github.com/repos/$REPO_OWNER/$REPO_NAME/releases"

    private val httpClient = OkHttpClient.Builder()
        .connectTimeout(20, TimeUnit.SECONDS)
        .readTimeout(25, TimeUnit.SECONDS)
        .build()

    suspend fun checkLatestRelease(): Result<GithubReleaseInfo> = withContext(Dispatchers.IO) {
        runCatching {
            val latestReq = Request.Builder()
                .url(LATEST_RELEASE_API_URL)
                .header("Accept", "application/vnd.github+json")
                .header("User-Agent", "DDB-Grading-Assistant-Android/${BuildConfig.VERSION_NAME}")
                .get()
                .build()

            httpClient.newCall(latestReq).execute().use { response ->
                val bodyStr = response.body?.string().orEmpty()
                if (response.isSuccessful && bodyStr.isNotBlank()) {
                    val releaseObj = JSONObject(bodyStr)
                    return@runCatching parseReleaseJson(releaseObj)
                }

                // Nếu /releases/latest trả về 404 (ví dụ chỉ có bản Pre-release hoặc chưa tạo Release nào),
                // kiểm tra tiếp danh sách /releases
                if (response.code == 404) {
                    return@runCatching checkFromAllReleasesList()
                }

                val errMsg = runCatching {
                    JSONObject(bodyStr).optString("message")
                }.getOrNull().orEmpty().ifBlank { "HTTP ${response.code}" }
                throw IllegalStateException("Không thể kết nối GitHub Releases ($errMsg).")
            }
        }
    }

    private fun checkFromAllReleasesList(): GithubReleaseInfo {
        val listReq = Request.Builder()
            .url(ALL_RELEASES_API_URL)
            .header("Accept", "application/vnd.github+json")
            .header("User-Agent", "DDB-Grading-Assistant-Android/${BuildConfig.VERSION_NAME}")
            .get()
            .build()

        httpClient.newCall(listReq).execute().use { response ->
            val bodyStr = response.body?.string().orEmpty()
            if (response.isSuccessful && bodyStr.trim().startsWith("[")) {
                val arr = JSONArray(bodyStr)
                if (arr.length() > 0) {
                    val firstRelease = arr.getJSONObject(0)
                    return parseReleaseJson(firstRelease)
                } else {
                    return GithubReleaseInfo(
                        tagName = BuildConfig.VERSION_NAME,
                        releaseTitle = "Chưa có bản phát hành trên GitHub",
                        releaseNotes = "Kho lưu trữ $REPO_OWNER/$REPO_NAME hiện chưa xuất bản bản Release nào. Khi bạn đẩy bản Release mới (ví dụ tag v1.1 kèm file .apk), ứng dụng sẽ tự động nhận diện và tải về.",
                        publishedAt = "",
                        htmlUrl = RELEASES_WEB_URL,
                        apkDownloadUrl = null,
                        apkFileName = null,
                        apkSizeBytes = 0L,
                        isNewerThanCurrent = false,
                        hasPublishedRelease = false
                    )
                }
            }

            if (response.code == 404) {
                return GithubReleaseInfo(
                    tagName = BuildConfig.VERSION_NAME,
                    releaseTitle = "Chưa tìm thấy Release công khai",
                    releaseNotes = "Kho lưu trữ https://github.com/$REPO_OWNER/$REPO_NAME hiện chưa có Release công khai hoặc đang ở chế độ Private.",
                    publishedAt = "",
                    htmlUrl = RELEASES_WEB_URL,
                    apkDownloadUrl = null,
                    apkFileName = null,
                    apkSizeBytes = 0L,
                    isNewerThanCurrent = false,
                    hasPublishedRelease = false
                )
            }

            throw IllegalStateException("Lỗi truy vấn danh sách Releases (HTTP ${response.code}).")
        }
    }

    private fun parseReleaseJson(obj: JSONObject): GithubReleaseInfo {
        val tagName = obj.optString("tag_name", "").trim()
        val releaseTitle = obj.optString("name", "").trim().ifBlank { "Bản phát hành $tagName" }
        val releaseNotes = obj.optString("body", "").trim().ifBlank { "Không có ghi chú chi tiết cho bản phát hành này." }
        val publishedAt = obj.optString("published_at", "").take(10)
        val htmlUrl = obj.optString("html_url", RELEASES_WEB_URL).ifBlank { RELEASES_WEB_URL }

        val assetsArr = obj.optJSONArray("assets") ?: JSONArray()
        var apkUrl: String? = null
        var apkName: String? = null
        var apkSize = 0L

        for (i in 0 until assetsArr.length()) {
            val asset = assetsArr.optJSONObject(i) ?: continue
            val name = asset.optString("name", "")
            val contentType = asset.optString("content_type", "")
            val downloadUrl = asset.optString("browser_download_url", "")
            if (downloadUrl.isNotBlank() &&
                (name.endsWith(".apk", ignoreCase = true) ||
                    contentType.contains("android.package-archive", ignoreCase = true))
            ) {
                apkUrl = downloadUrl
                apkName = name
                apkSize = asset.optLong("size", 0L)
                break
            }
        }

        // Nếu không tìm thấy file .apk đính kèm trong assets nhưng có asset đầu tiên, lấy asset đầu tiên làm dự phòng
        if (apkUrl == null && assetsArr.length() > 0) {
            val firstAsset = assetsArr.optJSONObject(0)
            if (firstAsset != null) {
                val dl = firstAsset.optString("browser_download_url", "")
                if (dl.isNotBlank()) {
                    apkUrl = dl
                    apkName = firstAsset.optString("name", "update.apk")
                    apkSize = firstAsset.optLong("size", 0L)
                }
            }
        }

        val isNewer = isRemoteVersionNewer(
            currentVersion = BuildConfig.VERSION_NAME,
            currentVersionCode = BuildConfig.VERSION_CODE,
            remoteTag = tagName
        )

        return GithubReleaseInfo(
            tagName = tagName.ifBlank { BuildConfig.VERSION_NAME },
            releaseTitle = releaseTitle,
            releaseNotes = releaseNotes,
            publishedAt = publishedAt,
            htmlUrl = htmlUrl,
            apkDownloadUrl = apkUrl,
            apkFileName = apkName,
            apkSizeBytes = apkSize,
            isNewerThanCurrent = isNewer,
            hasPublishedRelease = true
        )
    }

    /**
     * So sánh mã phiên bản trên GitHub (ví dụ "v1.1", "v1.0.2", "v2", "build-5") với phiên bản hiện tại của ứng dụng.
     */
    fun isRemoteVersionNewer(
        currentVersion: String,
        currentVersionCode: Int,
        remoteTag: String
    ): Boolean {
        val cleanRemote = remoteTag.trim().removePrefix("v").removePrefix("V").trim()
        val cleanCurrent = currentVersion.trim().removePrefix("v").removePrefix("V").trim()
        if (cleanRemote.isBlank() || cleanRemote.equals(cleanCurrent, ignoreCase = true)) {
            return false
        }

        val remoteParts = Regex("\\d+").findAll(cleanRemote).mapNotNull { it.value.toIntOrNull() }.toList()
        val currentParts = Regex("\\d+").findAll(cleanCurrent).mapNotNull { it.value.toIntOrNull() }.toList()

        // Nếu tag chỉ có 1 số nguyên lớn hơn versionCode (ví dụ tag "v2" khi versionCode = 1)
        if (remoteParts.size == 1 && currentParts.size > 1 && remoteParts[0] > currentVersionCode) {
            return true
        }

        val maxLen = maxOf(remoteParts.size, currentParts.size)
        for (i in 0 until maxLen) {
            val r = remoteParts.getOrElse(i) { 0 }
            val c = currentParts.getOrElse(i) { 0 }
            if (r > c) return true
            if (r < c) return false
        }

        return false
    }

    /**
     * Tự động tải gói cài đặt APK thông qua Android DownloadManager (hiển thị tiến trình trên thanh thông báo hệ thống)
     * và mở đường dẫn tải/trang phát hành để người dùng xác nhận cài đặt bản mới.
     */
    fun startAutoDownloadOrOpenRelease(
        context: Context,
        releaseInfo: GithubReleaseInfo
    ): String {
        val targetApkUrl = releaseInfo.apkDownloadUrl
        if (!targetApkUrl.isNullOrBlank()) {
            val fileName = releaseInfo.apkFileName?.ifBlank { null }
                ?: "DDB-Grading-Assistant-${releaseInfo.tagName}.apk"

            val enqueuedViaDownloadManager = runCatching {
                val dm = context.getSystemService(Context.DOWNLOAD_SERVICE) as? DownloadManager
                if (dm != null) {
                    val request = DownloadManager.Request(Uri.parse(targetApkUrl))
                        .setTitle("Cập nhật DDB Grading Assistant (${releaseInfo.tagName})")
                        .setDescription("Đang tải gói cài đặt $fileName từ GitHub Releases...")
                        .setNotificationVisibility(DownloadManager.Request.VISIBILITY_VISIBLE_NOTIFY_COMPLETED)
                        .setMimeType("application/vnd.android.package-archive")
                        .setAllowedOverMetered(true)
                        .setAllowedOverRoaming(true)
                        .setDestinationInExternalPublicDir(Environment.DIRECTORY_DOWNLOADS, fileName)
                    dm.enqueue(request)
                    true
                } else {
                    false
                }
            }.getOrDefault(false)

            // Đồng thời mở trình duyệt với link APK trực tiếp để hệ thống Android tự động bật hộp thoại cài đặt sau khi tải xong
            runCatching {
                val browserIntent = Intent(Intent.ACTION_VIEW, Uri.parse(targetApkUrl)).apply {
                    addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                }
                context.startActivity(browserIntent)
            }

            return if (enqueuedViaDownloadManager) {
                "Đang tự động tải '$fileName' về thư mục Tải xuống (Downloads). Sau khi tải xong, hãy chạm vào file APK trên thông báo để cài đặt cập nhật!"
            } else {
                "Đang mở đường dẫn tải trực tiếp gói cài đặt '$fileName'..."
            }
        } else {
            openUrlInBrowser(context, releaseInfo.htmlUrl)
            return "Đã mở trang phát hành GitHub Releases (${releaseInfo.tagName}) trên trình duyệt."
        }
    }

    fun openUrlInBrowser(context: Context, url: String) {
        runCatching {
            val intent = Intent(Intent.ACTION_VIEW, Uri.parse(url)).apply {
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            context.startActivity(intent)
        }
    }
}
