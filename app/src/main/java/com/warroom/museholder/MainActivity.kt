package com.warroom.museholder

import android.content.ContentValues
import android.content.Context
import android.content.Intent
import android.graphics.BitmapFactory
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.Environment
import android.provider.MediaStore
import android.provider.OpenableColumns
import android.provider.Settings
import android.util.Base64
import android.view.View
import android.view.ViewGroup
import android.widget.FrameLayout
import androidx.activity.ComponentActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.*
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.content.FileProvider
import kotlinx.coroutines.*
import org.json.JSONArray
import org.json.JSONObject
import org.mozilla.geckoview.GeckoRuntime
import org.mozilla.geckoview.GeckoSession
import org.mozilla.geckoview.GeckoSessionSettings
import org.mozilla.geckoview.GeckoView
import org.mozilla.geckoview.WebExtension
import java.io.File
import java.io.FileOutputStream
import java.net.HttpURLConnection
import java.net.URL

private const val GITHUB_REPO = "rulzzsquarepants-jpg/MuseWarRoom"
private const val CONFIG_URL = "https://raw.githubusercontent.com/$GITHUB_REPO/main/warroom_config.json"
private const val LATEST_RELEASE_API = "https://api.github.com/repos/$GITHUB_REPO/releases/latest"
private const val STATE_FILE_NAME = "warroom_state.json"
private const val CONFIG_CACHE_FILE = "warroom_config_cache.json"
private const val MAX_UPLOAD_BYTES = 12 * 1024 * 1024

private val VoidBg = Color(0xFF07090F)
private val GlassSurface = Color(0xFF101522)
private val GlassBorder = Color(0xFF232C42)
private val UserAccent = Color(0xFF38BDF8)
private val UserBubble = Color(0xFF0E223A)
private val BountyAccent = Color(0xFFF43F5E)

data class AttachmentItem(
    val type: String,
    val name: String,
    val url: String = "",
    val localPath: String = "",
    val mimeType: String = ""
)

data class MuseReply(
    val text: String,
    val attachments: List<AttachmentItem> = emptyList()
)

data class BountyScraped(
    val title: String,
    val url: String,
    val text: String
)

data class ChatItem(
    val sender: String,
    val role: String,
    val text: String,
    val attachments: List<AttachmentItem> = emptyList()
)

data class MuseProfile(
    val name: String,
    val role: String,
    val directive: String,
    val accentColor: Color,
    val bubbleColor: Color
)

data class WarRoomConfig(
    val userName: String,
    val rules: List<String>,
    val profiles: List<MuseProfile>
)

data class AppUpdateInfo(
    val versionCode: Int,
    val versionName: String,
    val downloadUrl: String
)

data class SavedWarRoomState(
    val messages: List<ChatItem> = emptyList(),
    val pendingQueue: List<Int> = emptyList()
)

private val defaultColors = listOf(
    Color(0xFFC084FC) to Color(0xFF171124),
    Color(0xFFFBBF24) to Color(0xFF1C170F),
    Color(0xFF34D399) to Color(0xFF0E1D1A)
)

private fun defaultWarRoomConfig(): WarRoomConfig = WarRoomConfig(
    userName = "Tuan",
    rules = listOf(
        "Jawab natural, lugas, cerdas, dan langsung ke inti.",
        "Jika pesan Tuan hanya sapaan atau obrolan santai, balas singkat 1-2 kalimat saja.",
        "HANYA bahas pesan terbaru Tuan. Jangan mengungkit topik lama.",
        "Jangan membeo jawaban rekan sebelumnya."
    ),
    profiles = listOf(
        MuseProfile("Albedo", "", "Kamu asisten AI umum yang serba bisa.", defaultColors[0].first, defaultColors[0].second),
        MuseProfile("Demiurge", "", "Kamu asisten AI umum yang serba bisa.", defaultColors[1].first, defaultColors[1].second),
        MuseProfile("Sebastian", "", "Kamu asisten AI umum yang serba bisa.", defaultColors[2].first, defaultColors[2].second)
    )
)

private fun parseWarRoomConfig(jsonStr: String): WarRoomConfig? {
    return try {
        val root = JSONObject(jsonStr)
        val fallback = defaultWarRoomConfig()
        val userName = root.optString("userName", fallback.userName).ifBlank { fallback.userName }
        val rulesArr = root.optJSONArray("rules")
        val rules = if (rulesArr != null && rulesArr.length() > 0) {
            (0 until rulesArr.length()).mapNotNull { rulesArr.optString(it).takeIf { s -> s.isNotBlank() } }
        } else fallback.rules
        val profArr = root.optJSONArray("profiles")
        val profiles = if (profArr != null && profArr.length() >= 3) {
            (0 until 3).map { idx ->
                val obj = profArr.optJSONObject(idx)
                val def = fallback.profiles[idx]
                val (accent, bubble) = defaultColors[idx]
                val rawRole = obj?.optString("role", "") ?: ""
                val cleanRole = if (rawRole.equals("AI", ignoreCase = true)) "" else rawRole
                MuseProfile(
                    name = obj?.optString("name", def.name)?.ifBlank { def.name } ?: def.name,
                    role = cleanRole,
                    directive = obj?.optString("directive", def.directive)?.ifBlank { def.directive } ?: def.directive,
                    accentColor = accent,
                    bubbleColor = bubble
                )
            }
        } else fallback.profiles
        WarRoomConfig(userName = userName, rules = rules, profiles = profiles)
    } catch (_: Exception) {
        null
    }
}

private fun loadCachedConfig(context: Context): WarRoomConfig {
    return try {
        val file = File(context.filesDir, CONFIG_CACHE_FILE)
        if (file.exists()) parseWarRoomConfig(file.readText()) ?: defaultWarRoomConfig()
        else defaultWarRoomConfig()
    } catch (_: Exception) {
        defaultWarRoomConfig()
    }
}

private fun openUrlConnection(urlStr: String): HttpURLConnection {
    var currentUrl = urlStr
    repeat(5) {
        val conn = (URL(currentUrl).openConnection() as HttpURLConnection).apply {
            instanceFollowRedirects = false
            connectTimeout = 15_000
            readTimeout = 30_000
            setRequestProperty("User-Agent", "MuseWarRoom-Android")
        }
        val code = conn.responseCode
        if (code in 301..303 || code == 307 || code == 308) {
            val loc = conn.getHeaderField("Location")
            conn.disconnect()
            if (loc.isNullOrBlank()) return conn
            currentUrl = loc
        } else {
            return conn
        }
    }
    return URL(currentUrl).openConnection() as HttpURLConnection
}

private suspend fun syncConfigFromGitHub(context: Context): WarRoomConfig? = withContext(Dispatchers.IO) {
    try {
        val conn = openUrlConnection("$CONFIG_URL?t=${System.currentTimeMillis()}")
        if (conn.responseCode != 200) {
            conn.disconnect()
            return@withContext null
        }
        val body = conn.inputStream.bufferedReader().use { it.readText() }
        conn.disconnect()
        val parsed = parseWarRoomConfig(body)
        if (parsed != null) File(context.filesDir, CONFIG_CACHE_FILE).writeText(body)
        parsed
    } catch (_: Exception) {
        null
    }
}

private fun getCurrentVersionCode(context: Context): Int {
    return try {
        val info = context.packageManager.getPackageInfo(context.packageName, 0)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) info.longVersionCode.toInt()
        else @Suppress("DEPRECATION") info.versionCode
    } catch (_: Exception) {
        1
    }
}

private suspend fun checkLatestApkUpdate(context: Context): AppUpdateInfo? = withContext(Dispatchers.IO) {
    try {
        val conn = openUrlConnection(LATEST_RELEASE_API)
        if (conn.responseCode != 200) {
            conn.disconnect()
            return@withContext null
        }
        val body = conn.inputStream.bufferedReader().use { it.readText() }
        conn.disconnect()
        val root = JSONObject(body)
        val tagName = root.optString("tag_name", "")
        val remoteCode = tagName.removePrefix("v").toIntOrNull() ?: return@withContext null
        if (remoteCode <= getCurrentVersionCode(context)) return@withContext null
        val assets = root.optJSONArray("assets") ?: return@withContext null
        var apkUrl = ""
        for (i in 0 until assets.length()) {
            val asset = assets.optJSONObject(i) ?: continue
            if (asset.optString("name", "").endsWith(".apk", ignoreCase = true)) {
                apkUrl = asset.optString("browser_download_url", "")
                break
            }
        }
        if (apkUrl.isBlank()) return@withContext null
        AppUpdateInfo(remoteCode, root.optString("name", tagName).ifBlank { tagName }, apkUrl)
    } catch (_: Exception) {
        null
    }
}

private suspend fun downloadApkFile(context: Context, url: String, onProgress: (Int) -> Unit): File? = withContext(Dispatchers.IO) {
    try {
        val conn = openUrlConnection(url)
        if (conn.responseCode != 200) {
            conn.disconnect()
            return@withContext null
        }
        val totalBytes = conn.contentLengthLong
        val dir = File(context.cacheDir, "updates").apply { mkdirs() }
        val outFile = File(dir, "MuseWarRoom-update.apk")
        conn.inputStream.use { input ->
            FileOutputStream(outFile).use { output ->
                val buffer = ByteArray(16 * 1024)
                var downloaded = 0L
                var lastPct = -1
                while (true) {
                    val read = input.read(buffer)
                    if (read == -1) break
                    output.write(buffer, 0, read)
                    downloaded += read
                    if (totalBytes > 0) {
                        val pct = ((downloaded * 100) / totalBytes).toInt().coerceIn(0, 100)
                        if (pct != lastPct) {
                            lastPct = pct
                            withContext(Dispatchers.Main) { onProgress(pct) }
                        }
                    }
                }
            }
        }
        conn.disconnect()
        outFile
    } catch (_: Exception) {
        null
    }
}

private fun installDownloadedApk(context: Context, apkFile: File): String {
    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O && !context.packageManager.canRequestPackageInstalls()) {
        val intent = Intent(Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES, Uri.parse("package:${context.packageName}"))
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        context.startActivity(intent)
        return "Aktifkan izin 'Instal aplikasi tidak dikenal', lalu ketuk Update lagi"
    }
    val uri = FileProvider.getUriForFile(context, "${context.packageName}.fileprovider", apkFile)
    val intent = Intent(Intent.ACTION_VIEW).apply {
        setDataAndType(uri, "application/vnd.android.package-archive")
        addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
    }
    context.startActivity(intent)
    return "Membuka pemasang pembaruan..."
}

private fun importPickedUri(context: Context, uri: Uri): Pair<AttachmentItem?, String> {
    return try {
        val resolver = context.contentResolver
        val mime = resolver.getType(uri) ?: "application/octet-stream"
        var displayName = "lampiran"
        resolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { cursor ->
            if (cursor.moveToFirst()) {
                val idx = cursor.getColumnIndex(OpenableColumns.DISPLAY_NAME)
                if (idx >= 0) displayName = cursor.getString(idx) ?: displayName
            }
        }
        val bytes = resolver.openInputStream(uri)?.use { it.readBytes() } ?: return null to "Gagal membaca file"
        if (bytes.size > MAX_UPLOAD_BYTES) return null to "File terlalu besar (maksimal 12 MB)"
        val dir = File(context.filesDir, "attachments").apply { mkdirs() }
        val safeName = displayName.replace(Regex("[^a-zA-Z0-9._-]"), "_")
        val outFile = File(dir, "${System.currentTimeMillis()}_$safeName")
        outFile.writeBytes(bytes)
        val type = when {
            mime.startsWith("image/") -> "image"
            mime.startsWith("video/") -> "video"
            else -> "file"
        }
        AttachmentItem(type, displayName, localPath = outFile.absolutePath, mimeType = mime) to "Lampiran siap: $displayName"
    } catch (e: Exception) {
        null to "Gagal memuat file: ${e.message}"
    }
}

private fun saveWarRoomState(context: Context, messages: List<ChatItem>, pendingQueue: List<Int>) {
    try {
        val arr = JSONArray()
        messages.forEach { msg ->
            val attArr = JSONArray()
            msg.attachments.forEach { att ->
                attArr.put(JSONObject().apply {
                    put("type", att.type); put("name", att.name); put("url", att.url)
                    put("localPath", att.localPath); put("mimeType", att.mimeType)
                })
            }
            arr.put(JSONObject().apply {
                put("sender", msg.sender); put("role", msg.role); put("text", msg.text); put("attachments", attArr)
            })
        }
        val queueArr = JSONArray().apply { pendingQueue.forEach { put(it) } }
        val root = JSONObject().apply { put("pendingQueue", queueArr); put("messages", arr) }
        File(context.filesDir, STATE_FILE_NAME).writeText(root.toString())
    } catch (_: Exception) {
    }
}

private fun loadWarRoomState(context: Context): SavedWarRoomState {
    return try {
        val file = File(context.filesDir, STATE_FILE_NAME)
        if (!file.exists()) return SavedWarRoomState()
        val root = JSONObject(file.readText())
        val arr = root.optJSONArray("messages") ?: JSONArray()
        val list = mutableListOf<ChatItem>()
        for (i in 0 until arr.length()) {
            val obj = arr.optJSONObject(i) ?: continue
            val attArr = obj.optJSONArray("attachments") ?: JSONArray()
            val attachments = mutableListOf<AttachmentItem>()
            for (j in 0 until attArr.length()) {
                val a = attArr.optJSONObject(j) ?: continue
                attachments.add(
                    AttachmentItem(
                        a.optString("type", "file"),
                        a.optString("name", "lampiran"),
                        a.optString("url", ""),
                        a.optString("localPath", ""),
                        a.optString("mimeType", "")
                    )
                )
            }
            list.add(ChatItem(obj.optString("sender", ""), obj.optString("role", ""), obj.optString("text", ""), attachments))
        }
        val queueArr = root.optJSONArray("pendingQueue") ?: JSONArray()
        val queue = (0 until queueArr.length()).mapNotNull { queueArr.optInt(it, -1).takeIf { idx -> idx in 0..2 } }
        SavedWarRoomState(list, queue)
    } catch (_: Exception) {
        SavedWarRoomState()
    }
}

private fun exportLocalFileToDownloads(context: Context, localPath: String, fileName: String): String {
    return try {
        val srcFile = File(localPath)
        if (!srcFile.exists()) return "File lokal tidak ditemukan"
        val bytes = srcFile.readBytes()
        val safeName = fileName.replace(Regex("[^a-zA-Z0-9._-]"), "_")
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            val values = ContentValues().apply {
                put(MediaStore.Downloads.DISPLAY_NAME, safeName)
                put(MediaStore.Downloads.RELATIVE_PATH, Environment.DIRECTORY_DOWNLOADS + "/MuseWarRoom")
            }
            val uri = context.contentResolver.insert(MediaStore.Downloads.EXTERNAL_CONTENT_URI, values)
                ?: return "Gagal menyimpan ke Downloads"
            context.contentResolver.openOutputStream(uri)?.use { it.write(bytes) }
            "Tersimpan di Downloads/MuseWarRoom/$safeName"
        } else {
            val dir = context.getExternalFilesDir(Environment.DIRECTORY_DOWNLOADS) ?: context.filesDir
            val outFile = File(dir, safeName)
            outFile.writeBytes(bytes)
            "Tersimpan di ${outFile.name}"
        }
    } catch (e: Exception) {
        "Gagal menyimpan: ${e.message}"
    }
}

private fun resolveReplyQueue(text: String, profiles: List<MuseProfile>): Pair<List<Int>, Boolean> {
    val lower = text.lowercase()
    val tagged = profiles.indices.mapNotNull { idx ->
        val pos = lower.indexOf("@${profiles[idx].name.lowercase()}")
        if (pos >= 0) idx to pos else null
    }.sortedBy { it.second }.map { it.first }
    if (tagged.isNotEmpty()) return tagged to true

    val mentioned = profiles.indices.mapNotNull { idx ->
        val pos = lower.indexOf(profiles[idx].name.lowercase())
        if (pos >= 0) idx to pos else null
    }.sortedBy { it.second }.map { it.first }
    val remaining = profiles.indices.filterNot { it in mentioned }
    return (mentioned + remaining) to false
}

class MainActivity : ComponentActivity() {
    private lateinit var runtime: GeckoRuntime
    private val sessions = mutableListOf<GeckoSession>()
    private lateinit var bountySession: GeckoSession

    private val ports = arrayOfNulls<WebExtension.Port>(3)
    private var bountyPort: WebExtension.Port? = null

    private val pendingReplies = arrayOfNulls<CompletableDeferred<MuseReply>>(3)
    private var pendingScrape: CompletableDeferred<BountyScraped>? = null
    private var pendingFill: CompletableDeferred<Pair<Boolean, String>>? = null

    private val avatarVersions = mutableStateListOf(0L, 0L, 0L)
    private val portConnected = mutableStateListOf(false, false, false)
    private val bridgeError = mutableStateOf("")

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        runtime = GeckoRuntime.create(this)

        listOf("muse_1", "muse_2", "muse_3").forEach { id ->
            val settings = GeckoSessionSettings.Builder().contextId("container_$id").build()
            sessions.add(GeckoSession(settings).apply {
                open(runtime)
                setActive(true)
            })
        }

        val bountySettings = GeckoSessionSettings.Builder().contextId("container_bounty").build()
        bountySession = GeckoSession(bountySettings).apply {
            open(runtime)
            setActive(false)
        }

        runtime.webExtensionController
            .ensureBuiltIn("resource://android/assets/muse_bridge/", "muse-bridge@warroom.app")
            .accept(
                { extension ->
                    if (extension != null) {
                        sessions.forEachIndexed { index, session ->
                            attachBridge(session, extension, index)
                            session.loadUri("https://muse.ai")
                        }
                        attachBountyBridge(bountySession, extension)
                        bountySession.loadUri("https://make.fun")
                    } else {
                        runOnUiThread { bridgeError.value = "Ekstensi muse_bridge gagal dimuat (null)" }
                        sessions.forEach { it.loadUri("https://muse.ai") }
                        bountySession.loadUri("https://make.fun")
                    }
                },
                { err ->
                    runOnUiThread { bridgeError.value = "Bridge error: ${err?.message ?: "unknown"}" }
                    sessions.forEach { it.loadUri("https://muse.ai") }
                    bountySession.loadUri("https://make.fun")
                }
            )

        setContent {
            MaterialTheme(
                colorScheme = darkColorScheme(background = VoidBg, surface = GlassSurface, primary = UserAccent)
            ) {
                WarRoomApp(
                    sessions = sessions,
                    bountySession = bountySession,
                    avatarVersions = avatarVersions,
                    portConnected = portConnected,
                    bridgeError = bridgeError.value,
                    onSendToMuse = { index, prompt, anchor, museName, attachments, isDeepMode ->
                        sendToMuse(index, prompt, anchor, museName, attachments, isDeepMode)
                    },
                    onScrapeBounty = { scrapeBounty() },
                    onFillBounty = { answer -> fillBounty(answer) }
                )
            }
        }
    }

    private fun saveIncomingBase64(base64: String, name: String): String {
        if (base64.isBlank()) return ""
        return try {
            val dir = File(filesDir, "attachments").apply { mkdirs() }
            val safeName = name.replace(Regex("[^a-zA-Z0-9._-]"), "_")
            val outFile = File(dir, "${System.currentTimeMillis()}_$safeName")
            outFile.writeBytes(Base64.decode(base64, Base64.DEFAULT))
            outFile.absolutePath
        } catch (_: Exception) {
            ""
        }
    }

    private fun saveAvatarBase64(index: Int, base64: String): Boolean {
        if (base64.isBlank()) return false
        return try {
            val dir = File(filesDir, "avatars").apply { mkdirs() }
            val outFile = File(dir, "muse_$index.png")
            val bytes = Base64.decode(base64, Base64.DEFAULT)
            if (bytes.size < 400) return false
            outFile.writeBytes(bytes)
            true
        } catch (_: Exception) {
            false
        }
    }

    private fun attachBridge(session: GeckoSession, extension: WebExtension, index: Int) {
        session.webExtensionController.setMessageDelegate(
            extension,
            object : WebExtension.MessageDelegate {
                override fun onConnect(port: WebExtension.Port) {
                    ports[index] = port
                    runOnUiThread { portConnected[index] = true }
                    port.setDelegate(object : WebExtension.PortDelegate {
                        override fun onPortMessage(message: Any, port: WebExtension.Port) {
                            val json = message as? JSONObject ?: return
                            when (json.optString("type")) {
                                "avatar" -> {
                                    if (saveAvatarBase64(index, json.optString("dataBase64", ""))) {
                                        runOnUiThread { avatarVersions[index] = System.currentTimeMillis() }
                                    }
                                }
                                "reply" -> {
                                    val text = json.optString("text", "")
                                    val attArr = json.optJSONArray("attachments") ?: JSONArray()
                                    val attachments = mutableListOf<AttachmentItem>()
                                    for (i in 0 until attArr.length()) {
                                        val obj = attArr.optJSONObject(i) ?: continue
                                        val name = obj.optString("name", "lampiran_$i")
                                        val url = obj.optString("url", "")
                                        val localPath = saveIncomingBase64(obj.optString("dataBase64", ""), name)
                                        if (localPath.isNotEmpty() || url.isNotEmpty()) {
                                            attachments.add(AttachmentItem(obj.optString("type", "file"), name, url, localPath))
                                        }
                                    }
                                    pendingReplies[index]?.complete(MuseReply(text, attachments))
                                }
                            }
                        }

                        override fun onDisconnect(port: WebExtension.Port) {
                            if (ports[index] == port) {
                                ports[index] = null
                                runOnUiThread { portConnected[index] = false }
                            }
                        }
                    })
                }
            },
            "muse_bridge"
        )
    }

    private fun attachBountyBridge(session: GeckoSession, extension: WebExtension) {
        session.webExtensionController.setMessageDelegate(
            extension,
            object : WebExtension.MessageDelegate {
                override fun onConnect(port: WebExtension.Port) {
                    bountyPort = port
                    port.setDelegate(object : WebExtension.PortDelegate {
                        override fun onPortMessage(message: Any, port: WebExtension.Port) {
                            val json = message as? JSONObject ?: return
                            when (json.optString("type")) {
                                "bounty_scraped" -> pendingScrape?.complete(
                                    BountyScraped(
                                        json.optString("title", "Bounty make.fun"),
                                        json.optString("url", ""),
                                        json.optString("text", "")
                                    )
                                )
                                "bounty_filled" -> pendingFill?.complete(
                                    json.optBoolean("success", false) to json.optString("message", "")
                                )
                            }
                        }

                        override fun onDisconnect(port: WebExtension.Port) {
                            if (bountyPort == port) bountyPort = null
                        }
                    })
                }
            },
            "muse_bridge"
        )
    }

    private suspend fun scrapeBounty(): BountyScraped? {
        var waited = 0
        while (bountyPort == null && waited < 6_000) { delay(250); waited += 250 }
        val port = bountyPort ?: return null
        val deferred = CompletableDeferred<BountyScraped>()
        pendingScrape = deferred
        withContext(Dispatchers.Main) { port.postMessage(JSONObject().put("type", "scrape_bounty")) }
        return withTimeoutOrNull(6_000L) { deferred.await() }
    }

    private suspend fun fillBounty(answer: String): Pair<Boolean, String> {
        var waited = 0
        while (bountyPort == null && waited < 6_000) { delay(250); waited += 250 }
        val port = bountyPort ?: return false to "Halaman make.fun belum siap. Jawaban sudah disalin ke clipboard."
        val deferred = CompletableDeferred<Pair<Boolean, String>>()
        pendingFill = deferred
        withContext(Dispatchers.Main) {
            port.postMessage(JSONObject().apply { put("type", "fill_bounty"); put("text", answer) })
        }
        return withTimeoutOrNull(6_000L) { deferred.await() }
            ?: (false to "Waktu tempel habis. Jawaban sudah disalin ke clipboard.")
    }

    private suspend fun sendToMuse(
        index: Int,
        prompt: String,
        anchor: String,
        museName: String,
        attachments: List<AttachmentItem>,
        isDeepMode: Boolean
    ): MuseReply {
        withContext(Dispatchers.Main) { sessions[index].setActive(true) }

        var waited = 0
        var reloadedOnce = false
        while (ports[index] == null && waited < 22_000) {
            if (waited >= 4_500 && !reloadedOnce) {
                reloadedOnce = true
                withContext(Dispatchers.Main) { sessions[index].reload() }
            }
            delay(300)
            waited += 300
        }

        val port = ports[index]
            ?: return MuseReply("[Tab $museName belum tersambung. Buka tab $museName dulu untuk cek apakah sudah login]")

        val deferred = CompletableDeferred<MuseReply>()
        pendingReplies[index] = deferred

        val attJsonArr = withContext(Dispatchers.IO) {
            val arr = JSONArray()
            attachments.forEach { att ->
                val f = File(att.localPath)
                if (f.exists() && f.length() <= MAX_UPLOAD_BYTES) {
                    arr.put(JSONObject().apply {
                        put("name", att.name)
                        put("mimeType", att.mimeType.ifBlank { "application/octet-stream" })
                        put("dataBase64", Base64.encodeToString(f.readBytes(), Base64.NO_WRAP))
                    })
                }
            }
            arr
        }

        val payload = JSONObject().apply {
            put("type", "send")
            put("text", prompt)
            put("anchor", anchor)
            put("museName", museName)
            put("isDeepMode", isDeepMode)
            put("attachments", attJsonArr)
        }

        withContext(Dispatchers.Main) { port.postMessage(payload) }

        val timeoutMs = if (isDeepMode) 310_000L else 95_000L
        val timeoutMsg = if (isDeepMode) "[Tidak merespons dalam 5 menit]" else "[Tidak merespons dalam 95 detik]"
        return withTimeoutOrNull(timeoutMs) { deferred.await() } ?: MuseReply(timeoutMsg)
    }
}

@Composable
private fun MuseAvatar(museIndex: Int, name: String, accentColor: Color, avatarVersion: Long, size: Dp = 36.dp) {
    val context = LocalContext.current
    val bitmap = remember(museIndex, avatarVersion) {
        if (museIndex !in 0..2) null
        else File(context.filesDir, "avatars/muse_$museIndex.png")
            .takeIf { it.exists() }
            ?.let { BitmapFactory.decodeFile(it.absolutePath)?.asImageBitmap() }
    }
    Box(
        contentAlignment = Alignment.Center,
        modifier = Modifier
            .size(size)
            .clip(CircleShape)
            .background(accentColor.copy(alpha = 0.16f))
            .border(1.5.dp, accentColor.copy(alpha = 0.85f), CircleShape)
    ) {
        if (bitmap != null) {
            Image(bitmap = bitmap, contentDescription = name, contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize().clip(CircleShape))
        } else {
            Text(
                text = name.take(1).uppercase(),
                style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.Bold, fontSize = (size.value * 0.4f).sp),
                color = accentColor
            )
        }
    }
}

@Composable
private fun NeuralAmbientBackground(activeColor: Color, isThinking: Boolean) {
    val animatedGlow by animateColorAsState(targetValue = activeColor, animationSpec = tween(700), label = "auroraColor")
    val pulse by rememberInfiniteTransition(label = "bgPulse").animateFloat(
        initialValue = 0.75f, targetValue = 1.15f,
        animationSpec = infiniteRepeatable(tween(if (isThinking) 1400 else 3600, easing = FastOutSlowInEasing), RepeatMode.Reverse),
        label = "pulseVal"
    )
    Canvas(modifier = Modifier.fillMaxSize()) {
        drawRect(VoidBg)
        drawCircle(
            brush = Brush.radialGradient(
                listOf(animatedGlow.copy(alpha = if (isThinking) 0.19f else 0.10f), Color.Transparent),
                center = Offset(size.width * 0.5f, size.height * 0.08f),
                radius = size.width * 0.85f * pulse
            ),
            radius = size.width * 0.85f * pulse,
            center = Offset(size.width * 0.5f, size.height * 0.08f)
        )
        val step = 42.dp.toPx()
        val gridColor = Color.White.copy(alpha = 0.022f)
        var x = 0f; while (x < size.width) { drawLine(gridColor, Offset(x, 0f), Offset(x, size.height), 1f); x += step }
        var y = 0f; while (y < size.height) { drawLine(gridColor, Offset(0f, y), Offset(size.width, y), 1f); y += step }
    }
}

@Composable
private fun NeuralWaveIndicator(color: Color) {
    val t = rememberInfiniteTransition(label = "wave")
    val b1 by t.animateFloat(0.3f, 1f, infiniteRepeatable(tween(420), RepeatMode.Reverse), label = "b1")
    val b2 by t.animateFloat(0.3f, 1f, infiniteRepeatable(tween(420, 140), RepeatMode.Reverse), label = "b2")
    val b3 by t.animateFloat(0.3f, 1f, infiniteRepeatable(tween(420, 280), RepeatMode.Reverse), label = "b3")
    Row(horizontalArrangement = Arrangement.spacedBy(3.dp), verticalAlignment = Alignment.CenterVertically, modifier = Modifier.height(16.dp)) {
        listOf(b1, b2, b3).forEach { f ->
            Box(Modifier.width(3.dp).height((14f * f).dp).clip(CircleShape).background(color))
        }
    }
}

@Composable
fun WarRoomApp(
    sessions: List<GeckoSession>,
    bountySession: GeckoSession,
    avatarVersions: List<Long>,
    portConnected: List<Boolean>,
    bridgeError: String,
    onSendToMuse: suspend (Int, String, String, String, List<AttachmentItem>, Boolean) -> MuseReply,
    onScrapeBounty: suspend () -> BountyScraped?,
    onFillBounty: suspend (String) -> Pair<Boolean, String>
) {
    val context = LocalContext.current
    val haptic = LocalHapticFeedback.current
    val initialState = remember { loadWarRoomState(context) }
    var config by remember { mutableStateOf(loadCachedConfig(context)) }
    val profiles = config.profiles

    val tabs = listOf("Room") + profiles.map { it.name } + listOf("Bounty")
    var selectedTab by remember { mutableIntStateOf(0) }
    val activeResponders = remember { mutableStateListOf<Int>() }
    var commandInput by remember { mutableStateOf("") }
    val pendingAttachments = remember { mutableStateListOf<AttachmentItem>() }
    var statusText by remember { mutableStateOf("Neural Link Aktif • Siap") }
    var bountyBanner by remember { mutableStateOf("") }
    var isRunning by remember { mutableStateOf(false) }
    var availableUpdate by remember { mutableStateOf<AppUpdateInfo?>(null) }
    var isUpdatingApp by remember { mutableStateOf(false) }
    var updateProgress by remember { mutableIntStateOf(0) }
    var cachedApkFile by remember { mutableStateOf<File?>(null) }

    val chatFeed = remember { mutableStateListOf<ChatItem>().apply { addAll(initialState.messages) } }
    val listState = rememberLazyListState()
    val scope = rememberCoroutineScope()
    var activeJob by remember { mutableStateOf<Job?>(null) }
    val clipboardManager = LocalClipboardManager.current

    val filePickerLauncher = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) {
            scope.launch(Dispatchers.IO) {
                val (item, msg) = importPickedUri(context, uri)
                withContext(Dispatchers.Main) {
                    if (item != null) pendingAttachments.add(item)
                    statusText = msg
                }
            }
        }
    }

    val ambientColor = when {
        isRunning && activeResponders.isNotEmpty() -> profiles[activeResponders.first()].accentColor
        selectedTab in 1..3 -> profiles[selectedTab - 1].accentColor
        selectedTab == 4 -> BountyAccent
        else -> Color(0xFF7C3AED)
    }

    LaunchedEffect(selectedTab) {
        // Semua 3 Muse dijaga tetap aktif agar kurir & respons real-time tanpa perlu buka tab
        sessions.forEach { it.setActive(true) }
        bountySession.setActive(selectedTab == 4)
    }

    LaunchedEffect(bountyBanner) {
        if (bountyBanner.isNotBlank()) { delay(5000); bountyBanner = "" }
    }

    LaunchedEffect(chatFeed.size, isRunning) {
        if (chatFeed.isNotEmpty()) {
            val lastVisible = listState.layoutInfo.visibleItemsInfo.lastOrNull()?.index ?: 0
            if (chatFeed.size <= 2 || lastVisible >= chatFeed.size - 3) {
                listState.animateScrollToItem(chatFeed.size - 1)
            }
        }
    }

    fun persist(remainingQueue: List<Int> = emptyList()) {
        saveWarRoomState(context, chatFeed.toList(), remainingQueue)
    }

    fun triggerSync(manual: Boolean = false) {
        scope.launch {
            if (manual) statusText = "Menyinkronkan config & mengecek update..."
            val newCfg = syncConfigFromGitHub(context)
            if (newCfg != null) config = newCfg
            val upd = checkLatestApkUpdate(context)
            availableUpdate = upd
            if (manual) {
                statusText = when {
                    upd != null -> "Update tersedia (${upd.versionName})! Ketuk Update."
                    newCfg != null -> "Tersinkronisasi • Aplikasi versi terbaru"
                    else -> "Gagal terhubung ke GitHub"
                }
            }
        }
    }

    fun runReplyQueue(
        queue: List<Int>,
        isTaggedCall: Boolean,
        outgoingAttachments: List<AttachmentItem> = emptyList(),
        isBountyMode: Boolean = false
    ) {
        if (queue.isEmpty()) return
        activeJob?.cancel()
        isRunning = true
        activeResponders.clear()
        persist(queue)

        activeJob = scope.launch {
            if (!isBountyMode && queue.size > 1) {
                // MODE CEPAT PARALEL: Kirim serentak ke semua Muse yang dituju
                activeResponders.addAll(queue)
                statusText = "Mode Cepat • Mengirim serentak ke ${queue.size} AI..."
                val snapshotHistory = chatFeed.takeLast(3).joinToString("\n") { msg ->
                    val shortText = if (msg.text.length > 350) msg.text.take(350) + "..." else msg.text
                    "${msg.sender}: $shortText"
                }
                val jobs = queue.map { i ->
                    launch {
                        val currentCfg = config
                        val profile = currentCfg.profiles[i]
                        val teamNames = currentCfg.profiles.joinToString(", ") { it.name }
                        val turnId = ((System.currentTimeMillis() + i * 37) % 10000).toInt()
                        val anchor = "[#$turnId] Balas sebagai ${profile.name}:"
                        val prompt = buildString {
                            appendLine("Kamu ${profile.name} di grup AI bersama $teamNames (pengguna: ${currentCfg.userName}).")
                            appendLine("Jawab singkat, natural, langsung ke inti. JANGAN browsing atau jalankan tool apa pun.")
                            appendLine()
                            appendLine(snapshotHistory)
                            appendLine()
                            append(anchor)
                        }
                        val reply = onSendToMuse(i, prompt, anchor, profile.name, outgoingAttachments, false)
                        if (isActive) {
                            chatFeed.add(ChatItem(profile.name, profile.role, reply.text, reply.attachments))
                            activeResponders.remove(i)
                            persist(activeResponders.toList())
                        }
                    }
                }
                jobs.joinAll()
            } else {
                // MODE BERANTAI (Bounty / 1 Muse): Saling membaca hasil sebelumnya
                val remaining = queue.toMutableList()
                while (remaining.isNotEmpty() && isActive) {
                    val i = remaining.first()
                    val currentCfg = config
                    val profile = currentCfg.profiles[i]
                    activeResponders.clear()
                    activeResponders.add(i)
                    val progress = "${queue.size - remaining.size + 1}/${queue.size}"
                    val modeTag = if (isBountyMode) "Bounty" else "Node"
                    statusText = "$modeTag $progress • ${profile.name} sedang memproses..."

                    val recentHistory = if (isBountyMode) {
                        chatFeed.takeLast(6).joinToString("\n\n") { msg ->
                            val attNote = if (msg.attachments.isNotEmpty()) "\n[Lampiran: ${msg.attachments.joinToString { it.name }}]" else ""
                            "${msg.sender}: ${msg.text}$attNote"
                        }
                    } else {
                        chatFeed.takeLast(3).joinToString("\n") { msg ->
                            val shortText = if (msg.text.length > 350) msg.text.take(350) + "..." else msg.text
                            "${msg.sender}: $shortText"
                        }
                    }

                    val teamNames = currentCfg.profiles.joinToString(", ") { it.name }
                    val turnId = ((System.currentTimeMillis() + i * 37) % 10000).toInt()
                    val anchor = "[#$turnId] Balas sebagai ${profile.name}:"

                    val prompt = if (isBountyMode) {
                        buildString {
                            appendLine("[War Room — Mode Bounty]")
                            appendLine("Kamu adalah ${profile.name}. Rekanmu: $teamNames. Pengguna: '${currentCfg.userName}'.")
                            appendLine("Instruksi: ${profile.directive}")
                            appendLine()
                            appendLine(recentHistory)
                            appendLine("---")
                            currentCfg.rules.forEachIndexed { idx, rule -> appendLine("${idx + 1}. $rule") }
                            append(anchor)
                        }
                    } else {
                        buildString {
                            appendLine("Kamu ${profile.name} di grup AI bersama $teamNames (pengguna: ${currentCfg.userName}).")
                            appendLine("Jawab singkat, natural, langsung ke inti. JANGAN browsing atau jalankan tool apa pun.")
                            appendLine()
                            appendLine(recentHistory)
                            appendLine()
                            append(anchor)
                        }
                    }

                    val reply = onSendToMuse(i, prompt, anchor, profile.name, outgoingAttachments, isBountyMode)
                    if (!isActive) break

                    chatFeed.add(ChatItem(profile.name, profile.role, reply.text, reply.attachments))
                    remaining.removeAt(0)
                    persist(remaining)
                    if (remaining.isNotEmpty()) delay(200)
                }
            }

            isRunning = false
            activeResponders.clear()
            statusText = if (isTaggedCall) "Selesai • Pakai @Nama untuk panggil cepat" else "Semua AI sudah merespons"
            persist(emptyList())
        }
    }

    fun sendOrder(rawText: String, isBountyMode: Boolean = false) {
        val order = rawText.trim()
        val atts = pendingAttachments.toList()
        if ((order.isEmpty() && atts.isEmpty()) || isRunning) return
        haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
        commandInput = ""
        pendingAttachments.clear()
        val displayOrder = order.ifBlank { "Tolong periksa lampiran ini." }
        chatFeed.add(ChatItem(config.userName, "", displayOrder, atts))
        val (queue, isTagged) = resolveReplyQueue(displayOrder, profiles)
        val autoBounty = isBountyMode || displayOrder.contains("[MISI BOUNTY", ignoreCase = true) || displayOrder.contains("make.fun", ignoreCase = true)
        runReplyQueue(queue, isTagged, atts, autoBounty)
    }

    fun launchBountyInRoom() {
        if (isRunning) {
            bountyBanner = "Room sedang sibuk memproses. Tunggu selesai dulu."
            return
        }
        scope.launch {
            bountyBanner = "Menyedot soal bounty dari halaman..."
            val scraped = onScrapeBounty()
            if (scraped == null || scraped.text.isBlank()) {
                bountyBanner = "Gagal membaca halaman. Pastikan halaman bounty sudah terbuka penuh."
                return@launch
            }
            val p0 = profiles[0].name; val p1 = profiles[1].name; val p2 = profiles[2].name
            val missionPrompt = buildString {
                appendLine("[MISI BOUNTY MAKE.FUN]")
                appendLine("Judul: ${scraped.title}")
                appendLine("Tautan: ${scraped.url}")
                appendLine()
                appendLine("Detail halaman bounty:")
                appendLine(scraped.text.take(1800))
                appendLine()
                appendLine("TUGAS TIM:")
                appendLine("- $p0: Buat draf jawaban terbaik yang tajam, orisinal, dan sesuai syarat bounty.")
                appendLine("- $p1: Kritik kelemahan draf $p0 dan ajukan versi lebih tajam.")
                append("- $p2: Gabungkan yang terbaik lalu keluarkan HANYA 1 JAWABAN FINAL bersih tanpa basa-basi.")
            }
            bountyBanner = ""
            selectedTab = 0
            sendOrder(missionPrompt, isBountyMode = true)
        }
    }

    LaunchedEffect(Unit) { triggerSync(manual = false) }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(VoidBg)
            .statusBarsPadding()
            .navigationBarsPadding()
            .imePadding()
    ) {
        Column(modifier = Modifier.fillMaxSize()) {
            // Bilah Navigasi (5 Tab)
            Surface(
                shape = RoundedCornerShape(18.dp),
                color = GlassSurface.copy(alpha = 0.92f),
                border = BorderStroke(1.dp, GlassBorder),
                modifier = Modifier.fillMaxWidth().padding(horizontal = 10.dp, vertical = 8.dp)
            ) {
                Row(modifier = Modifier.fillMaxWidth().padding(4.dp), horizontalArrangement = Arrangement.spacedBy(3.dp)) {
                    tabs.forEachIndexed { index, title ->
                        val isSelected = selectedTab == index
                        val tabAccent = when (index) {
                            0 -> UserAccent
                            4 -> BountyAccent
                            else -> profiles[index - 1].accentColor
                        }
                        val isConnected = if (index in 1..3) portConnected.getOrElse(index - 1) { false } else true
                        val dotColor = if (index in 1..3) {
                            if (isConnected) Color(0xFF34D399) else Color(0xFF475569)
                        } else tabAccent

                        Box(
                            contentAlignment = Alignment.Center,
                            modifier = Modifier
                                .weight(1f)
                                .height(36.dp)
                                .clip(RoundedCornerShape(13.dp))
                                .background(if (isSelected) tabAccent.copy(alpha = 0.18f) else Color.Transparent)
                                .border(1.dp, if (isSelected) tabAccent.copy(alpha = 0.65f) else Color.Transparent, RoundedCornerShape(13.dp))
                                .clickable {
                                    haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                    selectedTab = index
                                }
                        ) {
                            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.Center, modifier = Modifier.padding(horizontal = 2.dp)) {
                                if (index in 1..4) {
                                    Box(Modifier.size(6.dp).clip(CircleShape).background(dotColor))
                                    Spacer(Modifier.width(4.dp))
                                }
                                Text(
                                    text = title,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                    style = MaterialTheme.typography.labelMedium.copy(
                                        fontWeight = if (isSelected) FontWeight.Bold else FontWeight.Medium,
                                        fontSize = 11.sp
                                    ),
                                    color = if (isSelected) Color.White else Color(0xFF94A3B8)
                                )
                            }
                        }
                    }
                }
            }

            // Area Konten Utama
            Box(modifier = Modifier.weight(1f).fillMaxWidth()) {
                // 4 GeckoView terpisah yang tetap VISIBLE (digeser keluar layar saat tidak dipilih agar tidak dibekukan Android)
                AndroidView(
                    factory = { ctx ->
                        FrameLayout(ctx).apply {
                            val allSessions = sessions + bountySession
                            allSessions.forEach { sess ->
                                val gv = GeckoView(ctx).apply {
                                    layoutParams = FrameLayout.LayoutParams(
                                        ViewGroup.LayoutParams.MATCH_PARENT,
                                        ViewGroup.LayoutParams.MATCH_PARENT
                                    )
                                    setSession(sess)
                                }
                                addView(gv)
                            }
                        }
                    },
                    update = { container ->
                        val activeWebIdx = if (selectedTab in 1..4) selectedTab - 1 else -1
                        val offscreenX = (container.width.takeIf { it > 0 } ?: 3000) * 3f
                        for (i in 0 until container.childCount) {
                            val gv = container.getChildAt(i)
                            val isShown = i == activeWebIdx
                            gv.visibility = View.VISIBLE
                            gv.translationX = if (isShown) 0f else offscreenX
                            gv.isEnabled = isShown
                            gv.isFocusable = isShown
                            gv.isFocusableInTouchMode = isShown
                            if (isShown) {
                                gv.bringToFront()
                                gv.requestFocus()
                            }
                        }
                    },
                    modifier = Modifier.fillMaxSize()
                )

                // Tombol Reload Melayang untuk Tab Muse 1..3 (diposisikan lebih tinggi agar tidak menutupi tombol kirim)
                if (selectedTab in 1..3) {
                    Surface(
                        shape = CircleShape,
                        color = GlassSurface.copy(alpha = 0.92f),
                        border = BorderStroke(1.dp, GlassBorder),
                        modifier = Modifier
                            .align(Alignment.BottomEnd)
                            .padding(end = 12.dp, bottom = 128.dp)
                            .size(40.dp)
                            .clip(CircleShape)
                            .clickable {
                                haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                sessions[selectedTab - 1].reload()
                            }
                    ) {
                        Box(contentAlignment = Alignment.Center) {
                            Text("↻", color = Color.White, fontSize = 18.sp, fontWeight = FontWeight.Bold)
                        }
                    }
                }

                // Overlay Tab Bounty
                if (selectedTab == 4) {
                    if (bountyBanner.isNotBlank()) {
                        Surface(
                            shape = RoundedCornerShape(12.dp),
                            color = GlassSurface.copy(alpha = 0.95f),
                            border = BorderStroke(1.dp, BountyAccent.copy(alpha = 0.7f)),
                            modifier = Modifier.align(Alignment.TopCenter).padding(horizontal = 14.dp, vertical = 10.dp)
                        ) {
                            Text(bountyBanner, style = MaterialTheme.typography.labelSmall, color = Color.White, modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp))
                        }
                    }
                    Row(
                        modifier = Modifier.align(Alignment.BottomEnd).padding(end = 12.dp, bottom = 14.dp),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Surface(
                            shape = CircleShape, color = GlassSurface.copy(alpha = 0.94f), border = BorderStroke(1.dp, GlassBorder),
                            modifier = Modifier.size(42.dp).clip(CircleShape).clickable { bountySession.goBack() }
                        ) { Box(contentAlignment = Alignment.Center) { Text("←", color = Color.White, fontSize = 16.sp, fontWeight = FontWeight.Bold) } }

                        Surface(
                            shape = CircleShape, color = GlassSurface.copy(alpha = 0.94f), border = BorderStroke(1.dp, GlassBorder),
                            modifier = Modifier.size(42.dp).clip(CircleShape).clickable { bountySession.loadUri("https://make.fun") }
                        ) { Box(contentAlignment = Alignment.Center) { Text("⌂", color = Color.White, fontSize = 17.sp, fontWeight = FontWeight.Bold) } }

                        Surface(
                            shape = RoundedCornerShape(22.dp), color = BountyAccent, shadowElevation = 6.dp,
                            modifier = Modifier.height(42.dp).clip(RoundedCornerShape(22.dp)).clickable { launchBountyInRoom() }
                        ) {
                            Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.padding(horizontal = 16.dp)) {
                                Text("⚡ Garap di Room", style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.Bold), color = Color.White)
                            }
                        }
                    }
                }

                // Tampilan Tab Room
                if (selectedTab == 0) {
                    Box(modifier = Modifier.fillMaxSize()) {
                        NeuralAmbientBackground(activeColor = ambientColor, isThinking = isRunning)

                        Column(modifier = Modifier.fillMaxSize().padding(horizontal = 12.dp)) {
                            if (bridgeError.isNotBlank()) {
                                Surface(
                                    shape = RoundedCornerShape(10.dp),
                                    color = Color(0xFF3F1218),
                                    border = BorderStroke(1.dp, Color(0xFFF87171)),
                                    modifier = Modifier.fillMaxWidth().padding(bottom = 6.dp)
                                ) {
                                    Text(bridgeError, style = MaterialTheme.typography.labelSmall, color = Color(0xFFFECACA), modifier = Modifier.padding(8.dp))
                                }
                            }

                            // Status Bar
                            Row(
                                modifier = Modifier.fillMaxWidth().padding(bottom = 8.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.SpaceBetween
                            ) {
                                Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.weight(1f)) {
                                    if (isRunning) {
                                        NeuralWaveIndicator(color = ambientColor)
                                        Spacer(Modifier.width(8.dp))
                                    } else {
                                        val readyCount = portConnected.count { it }
                                        Box(Modifier.size(7.dp).clip(CircleShape).background(if (readyCount > 0) Color(0xFF34D399) else Color(0xFFFBBF24)))
                                        Spacer(Modifier.width(8.dp))
                                    }
                                    Text(
                                        text = if (!isRunning && statusText.startsWith("Neural Link")) "Node aktif: ${portConnected.count { it }}/3 • Siap" else statusText,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                        style = MaterialTheme.typography.labelSmall.copy(fontFamily = FontFamily.Monospace, fontSize = 11.sp),
                                        color = Color(0xFFCBD5E1)
                                    )
                                }

                                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                    Surface(
                                        shape = RoundedCornerShape(10.dp), color = GlassSurface.copy(alpha = 0.85f), border = BorderStroke(1.dp, GlassBorder),
                                        modifier = Modifier.clip(RoundedCornerShape(10.dp)).clickable(enabled = !isUpdatingApp) { triggerSync(manual = true) }
                                    ) { Text("↻ Sync", style = MaterialTheme.typography.labelSmall.copy(fontSize = 11.sp), color = UserAccent, modifier = Modifier.padding(horizontal = 9.dp, vertical = 5.dp)) }

                                    if (!isRunning && chatFeed.isNotEmpty()) {
                                        Surface(
                                            shape = RoundedCornerShape(10.dp), color = Color(0xFF2A141A), border = BorderStroke(1.dp, Color(0xFFF87171).copy(alpha = 0.4f)),
                                            modifier = Modifier.clip(RoundedCornerShape(10.dp)).clickable {
                                                chatFeed.clear()
                                                File(context.filesDir, "attachments").deleteRecursively()
                                                statusText = "Ruang dibersihkan"
                                                persist(emptyList())
                                            }
                                        ) { Text("Reset", style = MaterialTheme.typography.labelSmall.copy(fontSize = 11.sp), color = Color(0xFFFCA5A5), modifier = Modifier.padding(horizontal = 9.dp, vertical = 5.dp)) }
                                    }
                                }
                            }

                            // Banner Update APK
                            val upd = availableUpdate
                            AnimatedVisibility(visible = upd != null, enter = fadeIn(), exit = fadeOut()) {
                                if (upd != null) {
                                    Surface(
                                        shape = RoundedCornerShape(14.dp), color = Color(0xFF0E2921), border = BorderStroke(1.dp, Color(0xFF34D399).copy(alpha = 0.6f)),
                                        modifier = Modifier.fillMaxWidth().padding(bottom = 8.dp)
                                    ) {
                                        Row(modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.SpaceBetween) {
                                            Text(
                                                text = if (isUpdatingApp) "Mengunduh pembaruan... $updateProgress%" else "✦ Tersedia ${upd.versionName}",
                                                style = MaterialTheme.typography.labelMedium, color = Color(0xFF6EE7B7), modifier = Modifier.weight(1f)
                                            )
                                            Spacer(Modifier.width(8.dp))
                                            Button(
                                                onClick = {
                                                    val readyFile = cachedApkFile
                                                    if (readyFile != null && readyFile.exists()) {
                                                        statusText = installDownloadedApk(context, readyFile)
                                                        return@Button
                                                    }
                                                    isUpdatingApp = true; updateProgress = 0
                                                    scope.launch {
                                                        val file = downloadApkFile(context, upd.downloadUrl) { updateProgress = it }
                                                        isUpdatingApp = false
                                                        if (file != null) {
                                                            cachedApkFile = file
                                                            statusText = installDownloadedApk(context, file)
                                                        } else statusText = "Gagal mengunduh APK update"
                                                    }
                                                },
                                                enabled = !isUpdatingApp,
                                                colors = ButtonDefaults.buttonColors(containerColor = Color(0xFF10B981), contentColor = Color(0xFF052E16)),
                                                contentPadding = PaddingValues(horizontal = 12.dp, vertical = 4.dp),
                                                modifier = Modifier.height(30.dp)
                                            ) {
                                                Text(if (cachedApkFile != null) "Pasang" else "Update", style = MaterialTheme.typography.labelSmall, fontWeight = FontWeight.Bold)
                                            }
                                        }
                                    }
                                }
                            }

                            // Feed Chat
                            LazyColumn(
                                state = listState,
                                modifier = Modifier.weight(1f).fillMaxWidth(),
                                contentPadding = PaddingValues(top = 4.dp, bottom = 10.dp),
                                verticalArrangement = Arrangement.spacedBy(10.dp)
                            ) {
                                items(chatFeed) { msg ->
                                    val isUser = msg.sender == config.userName || msg.sender == "Tuan" || msg.sender == "Commander"
                                    val profileIndex = profiles.indexOfFirst { it.name.equals(msg.sender, ignoreCase = true) }
                                    val profile = profiles.getOrNull(profileIndex)
                                    val accentColor = if (isUser) UserAccent else (profile?.accentColor ?: Color(0xFFA78BFA))
                                    val bubbleColor = if (isUser) UserBubble else (profile?.bubbleColor ?: GlassSurface)

                                    Row(
                                        modifier = Modifier.fillMaxWidth(),
                                        horizontalArrangement = if (isUser) Arrangement.End else Arrangement.Start,
                                        verticalAlignment = Alignment.Top
                                    ) {
                                        if (isUser) {
                                            Surface(
                                                modifier = Modifier.fillMaxWidth(0.84f),
                                                shape = RoundedCornerShape(18.dp, 18.dp, 4.dp, 18.dp),
                                                color = Color(0xFF112C4E),
                                                border = BorderStroke(1.dp, UserAccent.copy(alpha = 0.45f))
                                            ) {
                                                Column(modifier = Modifier.padding(horizontal = 14.dp, vertical = 11.dp)) {
                                                    Text(msg.sender, style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.Bold), color = UserAccent)
                                                    Spacer(Modifier.height(4.dp))
                                                    Text(msg.text, style = MaterialTheme.typography.bodyMedium.copy(lineHeight = 20.sp), color = Color(0xFFF8FAFC))
                                                    if (msg.attachments.isNotEmpty()) {
                                                        Spacer(Modifier.height(6.dp))
                                                        msg.attachments.forEach { att ->
                                                            Text("📎 ${att.name}", style = MaterialTheme.typography.labelSmall, color = Color(0xFFBAE6FD), maxLines = 1, overflow = TextOverflow.Ellipsis)
                                                        }
                                                    }
                                                }
                                            }
                                        } else {
                                            MuseAvatar(profileIndex, msg.sender, accentColor, avatarVersions.getOrElse(profileIndex) { 0L }, 36.dp)
                                            Spacer(Modifier.width(8.dp))
                                            Surface(
                                                modifier = Modifier.weight(1f),
                                                shape = RoundedCornerShape(6.dp, 18.dp, 18.dp, 18.dp),
                                                color = bubbleColor.copy(alpha = 0.90f),
                                                border = BorderStroke(1.dp, accentColor.copy(alpha = 0.35f))
                                            ) {
                                                Column(modifier = Modifier.padding(12.dp)) {
                                                    Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                                                        Text(msg.sender, style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.Bold), color = accentColor)
                                                        Row(horizontalArrangement = Arrangement.spacedBy(5.dp)) {
                                                            Surface(
                                                                shape = RoundedCornerShape(8.dp), color = BountyAccent.copy(alpha = 0.16f),
                                                                modifier = Modifier.clip(RoundedCornerShape(8.dp)).clickable {
                                                                    clipboardManager.setText(AnnotatedString(msg.text))
                                                                    selectedTab = 4
                                                                    scope.launch {
                                                                        delay(250)
                                                                        bountyBanner = onFillBounty(msg.text).second
                                                                    }
                                                                }
                                                            ) { Text("→ Bounty", style = MaterialTheme.typography.labelSmall.copy(fontSize = 10.sp, fontWeight = FontWeight.Bold), color = BountyAccent, modifier = Modifier.padding(horizontal = 7.dp, vertical = 3.dp)) }

                                                            Surface(
                                                                shape = RoundedCornerShape(8.dp), color = accentColor.copy(alpha = 0.12f),
                                                                modifier = Modifier.clip(RoundedCornerShape(8.dp)).clickable {
                                                                    clipboardManager.setText(AnnotatedString(msg.text))
                                                                    statusText = "Pesan ${msg.sender} disalin"
                                                                }
                                                            ) { Text("Salin", style = MaterialTheme.typography.labelSmall.copy(fontSize = 10.sp), color = accentColor, modifier = Modifier.padding(horizontal = 7.dp, vertical = 3.dp)) }
                                                        }
                                                    }
                                                    Spacer(Modifier.height(6.dp))
                                                    Text(msg.text, style = MaterialTheme.typography.bodyMedium.copy(lineHeight = 21.sp), color = Color(0xFFF1F5F9))

                                                    if (msg.attachments.isNotEmpty()) {
                                                        Spacer(Modifier.height(8.dp))
                                                        msg.attachments.forEach { att ->
                                                            if (att.type == "image" && att.localPath.isNotEmpty()) {
                                                                val bmp = remember(att.localPath) { BitmapFactory.decodeFile(att.localPath)?.asImageBitmap() }
                                                                if (bmp != null) {
                                                                    Image(bitmap = bmp, contentDescription = att.name, contentScale = ContentScale.Fit, modifier = Modifier.fillMaxWidth().heightIn(max = 240.dp).clip(RoundedCornerShape(10.dp)))
                                                                    Spacer(Modifier.height(6.dp))
                                                                }
                                                            }
                                                            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                                                                Text("📎 ${att.name}", style = MaterialTheme.typography.labelSmall, color = Color(0xFFE2E8F0), maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f))
                                                                if (att.localPath.isNotEmpty()) {
                                                                    Text("Simpan", style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.Bold), color = accentColor, modifier = Modifier.clickable {
                                                                        statusText = exportLocalFileToDownloads(context, att.localPath, att.name)
                                                                    }.padding(horizontal = 8.dp, vertical = 3.dp))
                                                                }
                                                            }
                                                        }
                                                    }
                                                }
                                            }
                                        }
                                    }
                                }

                                if (isRunning && activeResponders.isNotEmpty()) {
                                    item {
                                        val firstIdx = activeResponders.first()
                                        val firstProfile = profiles[firstIdx]
                                        val typingNames = activeResponders.map { profiles[it].name }.joinToString(", ")
                                        Row(verticalAlignment = Alignment.CenterVertically) {
                                            MuseAvatar(firstIdx, firstProfile.name, firstProfile.accentColor, avatarVersions.getOrElse(firstIdx) { 0L }, 36.dp)
                                            Spacer(Modifier.width(8.dp))
                                            Surface(shape = RoundedCornerShape(14.dp), color = firstProfile.bubbleColor.copy(alpha = 0.75f), border = BorderStroke(1.dp, firstProfile.accentColor.copy(alpha = 0.45f))) {
                                                Row(modifier = Modifier.padding(horizontal = 14.dp, vertical = 10.dp), verticalAlignment = Alignment.CenterVertically) {
                                                    NeuralWaveIndicator(color = firstProfile.accentColor)
                                                    Spacer(Modifier.width(10.dp))
                                                    Text("$typingNames sedang menyusun respons...", style = MaterialTheme.typography.labelMedium, color = firstProfile.accentColor)
                                                }
                                            }
                                        }
                                    }
                                }
                            }

                            // Pratinjau Lampiran
                            if (pendingAttachments.isNotEmpty()) {
                                Row(modifier = Modifier.fillMaxWidth().padding(top = 6.dp), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                    pendingAttachments.forEachIndexed { idx, att ->
                                        Surface(shape = RoundedCornerShape(10.dp), color = UserBubble, border = BorderStroke(1.dp, UserAccent.copy(alpha = 0.5f))) {
                                            Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.padding(horizontal = 8.dp, vertical = 5.dp)) {
                                                Text("📎 ${att.name}", style = MaterialTheme.typography.labelSmall, color = Color(0xFFE0F2FE), maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.widthIn(max = 140.dp))
                                                Spacer(Modifier.width(6.dp))
                                                Text("✕", style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.Bold), color = Color(0xFFFCA5A5), modifier = Modifier.clickable { pendingAttachments.removeAt(idx) })
                                            }
                                        }
                                    }
                                }
                            }

                            // Chip @Mention
                            Row(modifier = Modifier.fillMaxWidth().padding(top = 6.dp, bottom = 6.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                profiles.forEach { profile ->
                                    val tagToken = "@${profile.name}"
                                    val isTaggedNow = commandInput.contains(tagToken, ignoreCase = true)
                                    Surface(
                                        shape = RoundedCornerShape(12.dp),
                                        color = if (isTaggedNow) profile.accentColor.copy(alpha = 0.22f) else GlassSurface.copy(alpha = 0.85f),
                                        border = BorderStroke(1.dp, if (isTaggedNow) profile.accentColor else profile.accentColor.copy(alpha = 0.38f)),
                                        modifier = Modifier.clip(RoundedCornerShape(12.dp)).clickable(enabled = !isRunning) {
                                            commandInput = if (isTaggedNow) commandInput.replace(Regex("(?i)$tagToken\\s*"), "").trimStart()
                                            else if (commandInput.isBlank()) "$tagToken " else "$commandInput $tagToken "
                                        }
                                    ) {
                                        Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.padding(horizontal = 10.dp, vertical = 5.dp)) {
                                            Box(Modifier.size(6.dp).clip(CircleShape).background(profile.accentColor))
                                            Spacer(Modifier.width(6.dp))
                                            Text(tagToken, style = MaterialTheme.typography.labelSmall.copy(fontWeight = if (isTaggedNow) FontWeight.Bold else FontWeight.Medium), color = if (isTaggedNow) Color.White else profile.accentColor)
                                        }
                                    }
                                }
                            }

                            // Command Dock
                            Surface(
                                shape = RoundedCornerShape(24.dp),
                                color = GlassSurface.copy(alpha = 0.95f),
                                border = BorderStroke(1.dp, if (isRunning) Color(0xFFF87171).copy(alpha = 0.55f) else if (commandInput.isNotBlank() || pendingAttachments.isNotEmpty()) UserAccent.copy(alpha = 0.65f) else GlassBorder),
                                modifier = Modifier.fillMaxWidth().padding(bottom = 8.dp)
                            ) {
                                Row(modifier = Modifier.fillMaxWidth().padding(6.dp), verticalAlignment = Alignment.CenterVertically) {
                                    Box(
                                        contentAlignment = Alignment.Center,
                                        modifier = Modifier.size(38.dp).clip(CircleShape).background(Color(0xFF1A2234)).border(1.dp, GlassBorder, CircleShape)
                                            .clickable(enabled = !isRunning) { filePickerLauncher.launch(arrayOf("*/*")) }
                                    ) {
                                        Canvas(modifier = Modifier.size(16.dp)) {
                                            val c = if (!isRunning) Color(0xFFE2E8F0) else Color(0xFF475569)
                                            val st = 2.2.dp.toPx()
                                            drawLine(c, Offset(size.width * 0.5f, size.height * 0.12f), Offset(size.width * 0.5f, size.height * 0.88f), st, StrokeCap.Round)
                                            drawLine(c, Offset(size.width * 0.12f, size.height * 0.5f), Offset(size.width * 0.88f, size.height * 0.5f), st, StrokeCap.Round)
                                        }
                                    }
                                    Spacer(Modifier.width(10.dp))
                                    Box(modifier = Modifier.weight(1f), contentAlignment = Alignment.CenterStart) {
                                        if (commandInput.isEmpty()) {
                                            Text(if (isRunning) "AI sedang memproses..." else "Ketik perintah atau @Nama...", style = MaterialTheme.typography.bodyMedium, color = Color(0xFF64748B))
                                        }
                                        BasicTextField(
                                            value = commandInput,
                                            onValueChange = { if (!isRunning) commandInput = it },
                                            enabled = !isRunning,
                                            textStyle = TextStyle(color = Color(0xFFF8FAFC), fontSize = 15.sp, lineHeight = 20.sp),
                                            cursorBrush = SolidColor(UserAccent),
                                            maxLines = 4,
                                            modifier = Modifier.fillMaxWidth().padding(vertical = 6.dp)
                                        )
                                    }
                                    Spacer(Modifier.width(8.dp))
                                    if (isRunning) {
                                        Box(
                                            contentAlignment = Alignment.Center,
                                            modifier = Modifier.size(40.dp).clip(CircleShape).background(Color(0xFFEF4444)).clickable {
                                                activeJob?.cancel()
                                                isRunning = false
                                                activeResponders.clear()
                                                statusText = "Dihentikan oleh ${config.userName}"
                                                persist(emptyList())
                                            }
                                        ) { Box(Modifier.size(13.dp).clip(RoundedCornerShape(3.dp)).background(Color.White)) }
                                    } else {
                                        val canSend = commandInput.isNotBlank() || pendingAttachments.isNotEmpty()
                                        Box(
                                            contentAlignment = Alignment.Center,
                                            modifier = Modifier.size(40.dp).clip(CircleShape)
                                                .background(if (canSend) Brush.linearGradient(listOf(Color(0xFF38BDF8), Color(0xFF818CF8))) else SolidColor(Color(0xFF1E293B)))
                                                .clickable(enabled = canSend) { sendOrder(commandInput) }
                                        ) {
                                            Canvas(modifier = Modifier.size(18.dp)) {
                                                val arrowColor = if (canSend) Color(0xFF07090F) else Color(0xFF475569)
                                                val p = Path().apply {
                                                    moveTo(size.width * 0.5f, size.height * 0.15f)
                                                    lineTo(size.width * 0.5f, size.height * 0.85f)
                                                    moveTo(size.width * 0.2f, size.height * 0.45f)
                                                    lineTo(size.width * 0.5f, size.height * 0.15f)
                                                    lineTo(size.width * 0.8f, size.height * 0.45f)
                                                }
                                                drawPath(p, arrowColor, style = Stroke(2.6.dp.toPx(), cap = StrokeCap.Round))
                                            }
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}
