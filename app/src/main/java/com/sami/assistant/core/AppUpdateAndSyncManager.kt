package com.sami.assistant.core

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.provider.Settings
import androidx.core.content.FileProvider
import com.sami.assistant.BuildConfig
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.File
import java.io.FileOutputStream
import java.net.URI
import java.util.concurrent.TimeUnit

@Serializable
data class RemoteSyncConfig(
    val configVersion: Int = 3,
    val latestApkVersionCode: Int = BuildConfig.VERSION_CODE,
    val latestApkVersionName: String = BuildConfig.VERSION_NAME,
    val addressTitle: String = "স্যার",
    val defaultModel: String = "gemini-4-hydrogen",
    val availableModels: List<String> = listOf("gemini-4-hydrogen", "gemini-3.5-flash-lite", "gemini-3.1-flash-lite"),
    val greetingBn: String = "আসসালামু আলাইকুম, স্যার! আমি সামি। আপনার নির্দেশের অপেক্ষায় আছি।",
    val personaPrompts: Map<String, String> = emptyMap(),
    val quickCommands: List<String> = emptyList(),
    val updatedAtIso: String = ""
)

data class AppUpdateInfo(
    val hasUpdate: Boolean,
    val currentVersionCode: Int,
    val currentVersionName: String,
    val latestVersionCode: Int,
    val latestVersionName: String,
    val apkDownloadUrl: String?,
    val releasePageUrl: String?,
    val noticeBengali: String
)

sealed class SyncAndUpdateOutcome {
    data class Ready(
        val config: RemoteSyncConfig?,
        val update: AppUpdateInfo,
        val sourceLabel: String
    ) : SyncAndUpdateOutcome()

    data class OfflineOrError(val messageBengali: String) : SyncAndUpdateOutcome()
}

class AppUpdateAndSyncManager(
    private val context: Context,
    private val vault: SecureVault
) {
    private val json = Json { ignoreUnknownKeys = true; isLenient = true }
    private val httpClient = OkHttpClient.Builder()
        .connectTimeout(12, TimeUnit.SECONDS)
        .readTimeout(45, TimeUnit.SECONDS)
        .followRedirects(true)
        .build()

    fun loadCachedConfig(): RemoteSyncConfig? {
        val raw = vault.getString(SecureVault.KEY_REMOTE_CONFIG_JSON, "")
        if (raw.isBlank()) return null
        return runCatching { json.decodeFromString<RemoteSyncConfig>(raw) }.getOrNull()
    }

    fun canRequestPackageInstalls(): Boolean {
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            context.packageManager.canRequestPackageInstalls()
        } else {
            true
        }
    }

    fun openInstallPermissionSettings() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val intent = Intent(
                Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES,
                Uri.parse("package:${context.packageName}")
            ).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            context.startActivity(intent)
        }
    }

    fun validateRepoSlug(raw: String): String? {
        val cleaned = raw.trim()
        val regex = Regex("^[A-Za-z0-9_.-]{1,39}/[A-Za-z0-9_.-]{1,100}$")
        if (!regex.matches(cleaned) || cleaned.contains("..")) return null
        return cleaned
    }

    fun validateHttpsOrigin(raw: String): String? {
        val cleaned = raw.trim().trimEnd('/')
        if (cleaned.isBlank()) return null
        return runCatching {
            val uri = URI(cleaned)
            if (uri.scheme?.lowercase() != "https") return null
            val host = uri.host?.lowercase() ?: return null
            if (host == "localhost" || host == "127.0.0.1" || host.startsWith("192.168.") || host.startsWith("10.")) {
                return null
            }
            "https://$host${if (uri.port in 1..65535 && uri.port != 443) ":${uri.port}" else ""}"
        }.getOrNull()
    }

    private fun isTrustedDownloadUrl(rawUrl: String, syncOrigin: String?): Boolean {
        return runCatching {
            val uri = URI(rawUrl.trim())
            if (uri.scheme?.lowercase() != "https") return false
            val host = uri.host?.lowercase() ?: return false
            val syncHost = syncOrigin?.let { runCatching { URI(it).host?.lowercase() }.getOrNull() }
            host == "github.com" ||
                host.endsWith(".githubusercontent.com") ||
                host == "api.github.com" ||
                (syncHost != null && host == syncHost)
        }.getOrDefault(false)
    }

    suspend fun syncAndCheckUpdates(
        syncBaseUrl: String,
        githubRepoSlug: String
    ): SyncAndUpdateOutcome = withContext(Dispatchers.IO) {
        val cleanOrigin = validateHttpsOrigin(syncBaseUrl)
        val cleanRepo = validateRepoSlug(githubRepoSlug)

        var syncedConfig: RemoteSyncConfig? = null
        var sourceLabel = "স্থানীয় ক্যাশ"

        // 1. Try direct server remote-config endpoint (live sync on Republish)
        if (cleanOrigin != null) {
            val req = Request.Builder()
                .url("$cleanOrigin/api/sami/remote-config")
                .header("Accept", "application/json")
                .build()
            runCatching {
                httpClient.newCall(req).execute().use { resp ->
                    if (resp.isSuccessful) {
                        val body = resp.body?.string().orEmpty()
                        if (body.trimStart().startsWith("{")) {
                            val parsed = json.decodeFromString<RemoteSyncConfig>(body)
                            syncedConfig = parsed
                            sourceLabel = "রিপাবলিশ সার্ভার সিঙ্ক ✓"
                            vault.putString(SecureVault.KEY_REMOTE_CONFIG_JSON, json.encodeToString(parsed))
                            vault.putString(SecureVault.KEY_REMOTE_CONFIG_VERSION, parsed.configVersion.toString())
                        }
                    }
                }
            }
        }

        // 2. Check GitHub Latest Release (works for both APK auto-update and fallback remote-config)
        val currentCode = BuildConfig.VERSION_CODE
        val currentName = BuildConfig.VERSION_NAME
        var updateInfo = AppUpdateInfo(
            hasUpdate = false,
            currentVersionCode = currentCode,
            currentVersionName = currentName,
            latestVersionCode = syncedConfig?.latestApkVersionCode ?: currentCode,
            latestVersionName = syncedConfig?.latestApkVersionName ?: currentName,
            apkDownloadUrl = null,
            releasePageUrl = cleanRepo?.let { "https://github.com/$it/releases/latest" },
            noticeBengali = if (cleanRepo == null) {
                "GitHub রিপো সেট করা নেই (উদাহরণ: username/sami-redmi15-android)।"
            } else {
                "আপনার অ্যাপটি সর্বশেষ ভার্সনে আছে ✓"
            }
        )

        if (cleanRepo != null) {
            val relReq = Request.Builder()
                .url("https://api.github.com/repos/$cleanRepo/releases/latest")
                .header("Accept", "application/vnd.github+json")
                .build()
            runCatching {
                httpClient.newCall(relReq).execute().use { resp ->
                    if (!resp.isSuccessful) {
                        updateInfo = updateInfo.copy(
                            noticeBengali = if (resp.code == 404) {
                                "GitHub-এ এখনো কোনো Release নেই (প্রাইভেট রিপো হলে ব্রাউজার দিয়ে খুলুন)।"
                            } else {
                                "আপডেট যাচাই করা যায়নি (${resp.code})।"
                            }
                        )
                        return@use
                    }
                    val root = json.parseToJsonElement(resp.body?.string().orEmpty()).jsonObject
                    val tagName = root["tag_name"]?.jsonPrimitive?.content.orEmpty()
                    val htmlUrl = root["html_url"]?.jsonPrimitive?.content
                    val assets = root["assets"]?.jsonArray.orEmpty()

                    var apkUrl: String? = null
                    var manifestUrl: String? = null
                    var configAssetUrl: String? = null

                    for (asset in assets) {
                        val obj = asset.jsonObject
                        val name = obj["name"]?.jsonPrimitive?.content.orEmpty()
                        val dl = obj["browser_download_url"]?.jsonPrimitive?.content.orEmpty()
                        if (name.endsWith(".apk", ignoreCase = true) && isTrustedDownloadUrl(dl, cleanOrigin)) {
                            apkUrl = dl
                        } else if (name == "update-manifest.json" && isTrustedDownloadUrl(dl, cleanOrigin)) {
                            manifestUrl = dl
                        } else if (name == "sami-remote-config.json" && isTrustedDownloadUrl(dl, cleanOrigin)) {
                            configAssetUrl = dl
                        }
                    }

                    var remoteCode = parseTagVersionCode(tagName)
                    var remoteName = tagName.removePrefix("v").ifBlank { currentName }

                    if (manifestUrl != null) {
                        runCatching {
                            httpClient.newCall(Request.Builder().url(manifestUrl).build()).execute().use { mResp ->
                                if (mResp.isSuccessful) {
                                    val mObj = json.parseToJsonElement(mResp.body?.string().orEmpty()).jsonObject
                                    remoteCode = mObj["versionCode"]?.jsonPrimitive?.intOrNull ?: remoteCode
                                    remoteName = mObj["versionName"]?.jsonPrimitive?.content ?: remoteName
                                }
                            }
                        }
                    }

                    if (syncedConfig == null && configAssetUrl != null) {
                        runCatching {
                            httpClient.newCall(Request.Builder().url(configAssetUrl).build()).execute().use { cResp ->
                                if (cResp.isSuccessful) {
                                    val cBody = cResp.body?.string().orEmpty()
                                    val parsed = json.decodeFromString<RemoteSyncConfig>(cBody)
                                    syncedConfig = parsed
                                    sourceLabel = "GitHub রিমোট সিঙ্ক ✓"
                                    vault.putString(SecureVault.KEY_REMOTE_CONFIG_JSON, json.encodeToString(parsed))
                                    vault.putString(SecureVault.KEY_REMOTE_CONFIG_VERSION, parsed.configVersion.toString())
                                }
                            }
                        }
                    }

                    val hasNewApk = apkUrl != null && remoteCode > currentCode
                    updateInfo = AppUpdateInfo(
                        hasUpdate = hasNewApk,
                        currentVersionCode = currentCode,
                        currentVersionName = currentName,
                        latestVersionCode = maxOf(remoteCode, currentCode),
                        latestVersionName = if (remoteCode > currentCode) remoteName else currentName,
                        apkDownloadUrl = apkUrl,
                        releasePageUrl = htmlUrl ?: updateInfo.releasePageUrl,
                        noticeBengali = if (hasNewApk) {
                            "নতুন APK ভার্সন v$remoteName পাওয়া গেছে! ১-ট্যাপে আপডেট করতে পারবেন।"
                        } else {
                            "আপনার অ্যাপটি সর্বশেষ ভার্সনে আছে (v$currentName) ✓"
                        }
                    )
                }
            }.onFailure {
                return@withContext SyncAndUpdateOutcome.OfflineOrError(
                    "ইন্টারনেট সংযোগ না থাকায় আপডেট যাচাই করা যায়নি—অফলাইন মোড সক্রিয় আছে।"
                )
            }
        }

        vault.putString(SecureVault.KEY_LAST_SYNC_AT, System.currentTimeMillis().toString())
        SyncAndUpdateOutcome.Ready(
            config = syncedConfig ?: loadCachedConfig(),
            update = updateInfo,
            sourceLabel = sourceLabel
        )
    }

    suspend fun downloadAndLaunchApkInstall(
        downloadUrl: String,
        syncOrigin: String?,
        onProgress: (Int) -> Unit
    ): Result<Unit> = withContext(Dispatchers.IO) {
        if (!isTrustedDownloadUrl(downloadUrl, validateHttpsOrigin(syncOrigin.orEmpty()))) {
            return@withContext Result.failure(IllegalArgumentException("অননুমোদিত ডাউনলোড উৎস ব্লক করা হয়েছে।"))
        }

        val updatesDir = File(context.cacheDir, "updates").apply { mkdirs() }
        val targetApk = File(updatesDir, "SAMI-update.apk")
        if (targetApk.exists()) targetApk.delete()

        return@withContext runCatching {
            val req = Request.Builder().url(downloadUrl).build()
            httpClient.newCall(req).execute().use { resp ->
                if (!resp.isSuccessful) {
                    throw IllegalStateException("APK ডাউনলোড ব্যর্থ হয়েছে (HTTP ${resp.code})।")
                }
                val body = resp.body ?: throw IllegalStateException("খালি ফাইল পাওয়া গেছে।")
                val total = body.contentLength()
                var downloaded = 0L
                body.byteStream().use { input ->
                    FileOutputStream(targetApk).use { output ->
                        val buf = ByteArray(16 * 1024)
                        while (true) {
                            val read = input.read(buf)
                            if (read <= 0) break
                            output.write(buf, 0, read)
                            downloaded += read
                            if (downloaded > 150_000_000L) {
                                throw IllegalStateException("APK ফাইলের আকার সীমা ছাড়িয়েছে।")
                            }
                            if (total > 0) {
                                onProgress(((downloaded * 100) / total).toInt().coerceIn(0, 100))
                            }
                        }
                    }
                }
            }

            if (targetApk.length() < 1_000_000L) {
                targetApk.delete()
                throw IllegalStateException("APK ফাইলটি অসম্পূর্ণ মনে হচ্ছে।")
            }

            // Verify ZIP/APK header ("PK\u0003\u0004")
            val header = ByteArray(4)
            targetApk.inputStream().use { it.read(header) }
            if (header[0] != 0x50.toByte() || header[1] != 0x4B.toByte()) {
                targetApk.delete()
                throw IllegalStateException("ডাউনলোড হওয়া ফাইলটি বৈধ APK নয়।")
            }

            val contentUri = FileProvider.getUriForFile(
                context,
                "${context.packageName}.fileprovider",
                targetApk
            )
            val installIntent = Intent(Intent.ACTION_VIEW).apply {
                setDataAndType(contentUri, "application/vnd.android.package-archive")
                addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            withContext(Dispatchers.Main) {
                context.startActivity(installIntent)
            }
        }
    }

    private fun parseTagVersionCode(tagName: String): Int {
        val parts = tagName.removePrefix("v").split(".")
        return parts.lastOrNull()?.toIntOrNull() ?: BuildConfig.VERSION_CODE
    }
}
