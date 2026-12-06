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
private const val MAX_UPLOAD_BYTES = 12 * 1024 * 1024 // 12 MB batas aman jembatan browser

// Palet Neural Obsidian
private val VoidBg = Color(0xFF07090F)
private val GlassSurface = Color(0xFF101522)
private val GlassBorder = Color(0xFF232C42)
private val UserAccent = Color(0xFF38BDF8)
private val UserBubble = Color(0xFF0E223A)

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
    Color(0xFFC084FC) to Color(0xFF171124), // Albedo - Neon Violet
    Color(0xFFFBBF24) to Color(0xFF1C170F), // Demiurge - Solar Amber
    Color(0xFF34D399) to Color(0xFF0E1D1A)  // Sebastian - Cyber Emerald
)

private fun defaultWarRoomConfig(): WarRoomConfig = WarRoomConfig(
    userName = "Tuan",
    rules = listOf(
        "Jawab natural, lugas, cerdas, dan langsung ke inti seperti asisten AI umum.",
        "Sesuaikan panjang jawaban: jika pesan Tuan hanya sapaan, obrolan santai, atau instruksi ringan, balas singkat 1-2 kalimat saja.",
        "HANYA bahas topik dari pesan terbaru Tuan. Dilarang mengungkit proyek, arsip, atau topik lama yang sudah selesai/ditutup.",
        "Jangan mengulang atau membeo jawaban rekan sebelumnya. Berikan jawaban atau sudut pandangmu sendiri secara bebas dan natural.",
        "Jika Tuan memberi tugas nyata atau minta hasil (teks, draf, foto, file), langsung kerjakan dan tampilkan hasilnya di sini."
    ),
    profiles = listOf(
        MuseProfile(
            name = "Albedo",
            role = "",
            directive = "Kamu adalah asisten AI umum yang serba bisa. Bantu Tuan secara langsung, natural, dan bebas tanpa batasan peran khusus.",
            accentColor = defaultColors[0].first,
            bubbleColor = defaultColors[0].second
        ),
        MuseProfile(
            name = "Demiurge",
            role = "",
            directive = "Kamu adalah asisten AI umum yang serba bisa. Bantu Tuan secara langsung, natural, dan bebas tanpa batasan peran khusus.",
            accentColor = defaultColors[1].first,
            bubbleColor = defaultColors[1].second
        ),
        MuseProfile(
            name = "Sebastian",
            role = "",
            directive = "Kamu adalah asisten AI umum yang serba bisa. Bantu Tuan secara langsung, natural, dan bebas tanpa batasan peran khusus.",
            accentColor = defaultColors[2].first,
            bubbleColor = defaultColors[2].second
        )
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
        if (parsed != null) {
            File(context.filesDir, CONFIG_CACHE_FILE).writeText(body)
        }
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
        val localCode = getCurrentVersionCode(context)
        if (remoteCode <= localCode) return@withContext null

        val assets = root.optJSONArray("assets") ?: return@withContext null
        var apkUrl = ""
        for (i in 0 until assets.length()) {
            val asset = assets.optJSONObject(i) ?: continue
            val name = asset.optString("name", "")
            if (name.endsWith(".apk", ignoreCase = true)) {
                apkUrl = asset.optString("browser_download_url", "")
                break
            }
        }
        if (apkUrl.isBlank()) return@withContext null

        val title = root.optString("name", tagName).ifBlank { tagName }
        AppUpdateInfo(versionCode = remoteCode, versionName = title, downloadUrl = apkUrl)
    } catch (_: Exception) {
        null
    }
}

private suspend fun downloadApkFile(
    context: Context,
    url: String,
    onProgress: (Int) -> Unit
): File? = withContext(Dispatchers.IO) {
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
        val intent = Intent(
            Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES,
            Uri.parse("package:${context.packageName}")
        ).apply {
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        context.startActivity(intent)
        return "Aktifkan izin 'Instal aplikasi tidak dikenal', lalu ketuk Update lagi"
    }

    val uri = FileProvider.getUriForFile(
        context,
        "${context.packageName}.fileprovider",
        apkFile
    )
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

        val bytes = resolver.openInputStream(uri)?.use { it.readBytes() }
            ?: return null to "Gagal membaca file"

        if (bytes.size > MAX_UPLOAD_BYTES) {
            return null to "File terlalu besar (maksimal 12 MB)"
        }

        val dir = File(context.filesDir, "attachments").apply { mkdirs() }
        val safeName = displayName.replace(Regex("[^a-zA-Z0-9._-]"), "_")
        val outFile = File(dir, "${System.currentTimeMillis()}_$safeName")
        outFile.writeBytes(bytes)

        val type = when {
            mime.startsWith("image/") -> "image"
            mime.startsWith("video/") -> "video"
            else -> "file"
        }

        AttachmentItem(
            type = type,
            name = displayName,
            localPath = outFile.absolutePath,
            mimeType = mime
        ) to "Lampiran siap: $displayName"
    } catch (e: Exception) {
        null to "Gagal memuat file: ${e.message}"
    }
}

private fun saveWarRoomState(
    context: Context,
    messages: List<ChatItem>,
    pendingQueue: List<Int>
) {
    try {
        val arr = JSONArray()
        messages.forEach { msg ->
            val attArr = JSONArray()
            msg.attachments.forEach { att ->
                attArr.put(JSONObject().apply {
                    put("type", att.type)
                    put("name", att.name)
                    put("url", att.url)
                    put("localPath", att.localPath)
                    put("mimeType", att.mimeType)
                })
            }
            arr.put(JSONObject().apply {
                put("sender", msg.sender)
                put("role", msg.role)
                put("text", msg.text)
                put("attachments", attArr)
            })
        }
        val queueArr = JSONArray()
        pendingQueue.forEach { queueArr.put(it) }

        val root = JSONObject().apply {
            put("pendingQueue", queueArr)
            put("messages", arr)
        }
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
                        type = a.optString("type", "file"),
                        name = a.optString("name", "lampiran"),
                        url = a.optString("url", ""),
                        localPath = a.optString("localPath", ""),
                        mimeType = a.optString("mimeType", "")
                    )
                )
            }
            list.add(
                ChatItem(
                    sender = obj.optString("sender", ""),
                    role = obj.optString("role", ""),
                    text = obj.optString("text", ""),
                    attachments = attachments
                )
            )
        }

        val queueArr = root.optJSONArray("pendingQueue") ?: JSONArray()
        val queue = mutableListOf<Int>()
        for (i in 0 until queueArr.length()) {
            val idx = queueArr.optInt(i, -1)
            if (idx in 0..2) queue.add(idx)
        }

        SavedWarRoomState(
            messages = list,
            pendingQueue = queue
        )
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
    val tagged = profiles.indices
        .mapNotNull { idx ->
            val pos = lower.indexOf("@${profiles[idx].name.lowercase()}")
            if (pos >= 0) idx to pos else null
        }
        .sortedBy { it.second }
        .map { it.first }

    if (tagged.isNotEmpty()) {
        return tagged to true
    }

    val mentioned = profiles.indices
        .mapNotNull { idx ->
            val pos = lower.indexOf(profiles[idx].name.lowercase())
            if (pos >= 0) idx to pos else null
        }
        .sortedBy { it.second }
        .map { it.first }

    val remaining = profiles.indices.filterNot { it in mentioned }
    return (mentioned + remaining) to false
}

class MainActivity : ComponentActivity() {
    private lateinit var runtime: GeckoRuntime
    private val sessions = mutableListOf<GeckoSession>()
    private val ports = arrayOfNulls<WebExtension.Port>(3)
    private val pendingReplies = arrayOfNulls<CompletableDeferred<MuseReply>>(3)
    private val avatarVersions = mutableStateListOf(0L, 0L, 0L)

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        runtime = GeckoRuntime.create(this)

        val slotIds = listOf("muse_1", "muse_2", "muse_3")
        slotIds.forEach { id ->
            val settings = GeckoSessionSettings.Builder()
                .contextId("container_$id")
                .build()
            val session = GeckoSession(settings).apply {
                open(runtime)
                loadUri("https://muse.ai")
            }
            sessions.add(session)
        }

        runtime.webExtensionController
            .ensureBuiltIn("resource://android/assets/muse_bridge/", "muse-bridge@warroom.app")
            .accept(
                { extension ->
                    if (extension != null) {
                        sessions.forEachIndexed { index, session ->
                            attachBridge(session, extension, index)
                        }
                    }
                },
                { /* ignore */ }
            )

        setContent {
            MaterialTheme(
                colorScheme = darkColorScheme(
                    background = VoidBg,
                    surface = GlassSurface,
                    primary = UserAccent
                )
            ) {
                WarRoomApp(
                    sessions = sessions,
                    avatarVersions = avatarVersions,
                    onSendToMuse = { index, prompt, anchor, museName, attachments ->
                        sendToMuse(index, prompt, anchor, museName, attachments)
                    }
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
            val bytes = Base64.decode(base64, Base64.DEFAULT)
            outFile.writeBytes(bytes)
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
            if (bytes.size < 200) return false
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
                    port.setDelegate(object : WebExtension.PortDelegate {
                        override fun onPortMessage(message: Any, port: WebExtension.Port) {
                            val json = message as? JSONObject ?: return
                            when (json.optString("type")) {
                                "avatar" -> {
                                    val b64 = json.optString("dataBase64", "")
                                    if (saveAvatarBase64(index, b64)) {
                                        runOnUiThread {
                                            avatarVersions[index] = System.currentTimeMillis()
                                        }
                                    }
                                }
                                "reply" -> {
                                    val text = json.optString("text", "")
                                    val attArr = json.optJSONArray("attachments") ?: JSONArray()
                                    val attachments = mutableListOf<AttachmentItem>()

                                    for (i in 0 until attArr.length()) {
                                        val obj = attArr.optJSONObject(i) ?: continue
                                        val type = obj.optString("type", "file")
                                        val name = obj.optString("name", "lampiran_$i")
                                        val url = obj.optString("url", "")
                                        val b64 = obj.optString("dataBase64", "")
                                        val localPath = saveIncomingBase64(b64, name)
                                        if (localPath.isNotEmpty() || url.isNotEmpty()) {
                                            attachments.add(
                                                AttachmentItem(
                                                    type = type,
                                                    name = name,
                                                    url = url,
                                                    localPath = localPath
                                                )
                                            )
                                        }
                                    }

                                    pendingReplies[index]?.complete(MuseReply(text, attachments))
                                }
                            }
                        }

                        override fun onDisconnect(port: WebExtension.Port) {
                            if (ports[index] == port) ports[index] = null
                        }
                    })
                }
            },
            "muse_bridge"
        )
    }

    private suspend fun sendToMuse(
        index: Int,
        prompt: String,
        anchor: String,
        museName: String,
        attachments: List<AttachmentItem>
    ): MuseReply {
        var waited = 0
        while (ports[index] == null && waited < 25_000) {
            delay(300)
            waited += 300
        }

        val port = ports[index]
            ?: return MuseReply("[Belum terhubung. Buka tab ini dulu sampai halaman chat tampil]")

        val deferred = CompletableDeferred<MuseReply>()
        pendingReplies[index] = deferred

        val attJsonArr = withContext(Dispatchers.IO) {
            val arr = JSONArray()
            attachments.forEach { att ->
                val f = File(att.localPath)
                if (f.exists() && f.length() <= MAX_UPLOAD_BYTES) {
                    val b64 = Base64.encodeToString(f.readBytes(), Base64.NO_WRAP)
                    arr.put(JSONObject().apply {
                        put("name", att.name)
                        put("mimeType", att.mimeType.ifBlank { "application/octet-stream" })
                        put("dataBase64", b64)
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
            put("attachments", attJsonArr)
        }

        withContext(Dispatchers.Main) {
            port.postMessage(payload)
        }

        return withTimeoutOrNull(95_000L) { deferred.await() }
            ?: MuseReply("[Tidak merespons dalam 95 detik]")
    }
}

@Composable
private fun MuseAvatar(
    museIndex: Int,
    name: String,
    accentColor: Color,
    avatarVersion: Long,
    size: Dp = 36.dp
) {
    val context = LocalContext.current
    val bitmap = remember(museIndex, avatarVersion) {
        if (museIndex !in 0..2) null
        else {
            val file = File(context.filesDir, "avatars/muse_$museIndex.png")
            if (file.exists()) BitmapFactory.decodeFile(file.absolutePath)?.asImageBitmap()
            else null
        }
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
            Image(
                bitmap = bitmap,
                contentDescription = name,
                contentScale = ContentScale.Crop,
                modifier = Modifier.fillMaxSize().clip(CircleShape)
            )
        } else {
            Text(
                text = name.take(1).uppercase(),
                style = MaterialTheme.typography.labelMedium.copy(
                    fontWeight = FontWeight.Bold,
                    fontSize = (size.value * 0.4f).sp
                ),
                color = accentColor
            )
        }
    }
}

@Composable
private fun NeuralAmbientBackground(activeColor: Color, isThinking: Boolean) {
    val animatedGlow by animateColorAsState(
        targetValue = activeColor,
        animationSpec = tween(700),
        label = "auroraColor"
    )
    val infiniteTransition = rememberInfiniteTransition(label = "bgPulse")
    val pulse by infiniteTransition.animateFloat(
        initialValue = 0.75f,
        targetValue = 1.15f,
        animationSpec = infiniteRepeatable(
            animation = tween(if (isThinking) 1400 else 3600, easing = FastOutSlowInEasing),
            repeatMode = RepeatMode.Reverse
        ),
        label = "pulseVal"
    )

    Canvas(modifier = Modifier.fillMaxSize()) {
        drawRect(VoidBg)

        drawCircle(
            brush = Brush.radialGradient(
                colors = listOf(
                    animatedGlow.copy(alpha = if (isThinking) 0.19f else 0.10f),
                    Color.Transparent
                ),
                center = Offset(size.width * 0.5f, size.height * 0.08f),
                radius = size.width * 0.85f * pulse
            ),
            radius = size.width * 0.85f * pulse,
            center = Offset(size.width * 0.5f, size.height * 0.08f)
        )

        drawCircle(
            brush = Brush.radialGradient(
                colors = listOf(
                    UserAccent.copy(alpha = 0.07f),
                    Color.Transparent
                ),
                center = Offset(size.width * 0.85f, size.height * 0.92f),
                radius = size.width * 0.7f
            ),
            radius = size.width * 0.7f,
            center = Offset(size.width * 0.85f, size.height * 0.92f)
        )

        val step = 42.dp.toPx()
        val gridColor = Color.White.copy(alpha = 0.022f)
        var x = 0f
        while (x < size.width) {
            drawLine(gridColor, Offset(x, 0f), Offset(x, size.height), strokeWidth = 1f)
            x += step
        }
        var y = 0f
        while (y < size.height) {
            drawLine(gridColor, Offset(0f, y), Offset(size.width, y), strokeWidth = 1f)
            y += step
        }
    }
}

@Composable
private fun NeuralWaveIndicator(color: Color) {
    val transition = rememberInfiniteTransition(label = "wave")
    val bar1 by transition.animateFloat(
        initialValue = 0.3f, targetValue = 1f,
        animationSpec = infiniteRepeatable(tween(420), RepeatMode.Reverse), label = "b1"
    )
    val bar2 by transition.animateFloat(
        initialValue = 0.3f, targetValue = 1f,
        animationSpec = infiniteRepeatable(tween(420, delayMillis = 140), RepeatMode.Reverse), label = "b2"
    )
    val bar3 by transition.animateFloat(
        initialValue = 0.3f, targetValue = 1f,
        animationSpec = infiniteRepeatable(tween(420, delayMillis = 280), RepeatMode.Reverse), label = "b3"
    )
    val bar4 by transition.animateFloat(
        initialValue = 0.3f, targetValue = 1f,
        animationSpec = infiniteRepeatable(tween(420, delayMillis = 420), RepeatMode.Reverse), label = "b4"
    )

    Row(
        horizontalArrangement = Arrangement.spacedBy(3.dp),
        verticalAlignment = Alignment.CenterVertically,
        modifier = Modifier.height(16.dp)
    ) {
        listOf(bar1, bar2, bar3, bar4).forEach { fraction ->
            Box(
                modifier = Modifier
                    .width(3.dp)
                    .height((14f * fraction).dp)
                    .clip(CircleShape)
                    .background(color)
            )
        }
    }
}

@Composable
private fun NeuralEmptyCore(
    profiles: List<MuseProfile>,
    avatarVersions: List<Long>,
    onQuickPrompt: (String) -> Unit
) {
    val transition = rememberInfiniteTransition(label = "coreOrbit")
    val pulse by transition.animateFloat(
        initialValue = 0.88f, targetValue = 1.08f,
        animationSpec = infiniteRepeatable(tween(2400, easing = FastOutSlowInEasing), RepeatMode.Reverse),
        label = "corePulse"
    )

    Column(
        modifier = Modifier.fillMaxSize().padding(horizontal = 20.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center
    ) {
        Box(
            contentAlignment = Alignment.Center,
            modifier = Modifier.size(110.dp)
        ) {
            Canvas(modifier = Modifier.fillMaxSize()) {
                val c = center
                drawCircle(
                    brush = Brush.radialGradient(
                        colors = listOf(UserAccent.copy(alpha = 0.28f), Color.Transparent),
                        center = c,
                        radius = size.minDimension * 0.5f * pulse
                    ),
                    radius = size.minDimension * 0.5f * pulse,
                    center = c
                )
                drawCircle(
                    color = Color(0xFFC084FC).copy(alpha = 0.45f),
                    radius = size.minDimension * 0.42f,
                    center = c,
                    style = Stroke(width = 2f)
                )
                drawCircle(
                    color = UserAccent.copy(alpha = 0.65f),
                    radius = size.minDimension * 0.28f * pulse,
                    center = c,
                    style = Stroke(width = 2.5f)
                )
            }
            Text(text = "✦", fontSize = 24.sp, color = Color.White)
        }

        Spacer(Modifier.height(12.dp))
        Text(
            text = "MUSE NEURAL ROOM",
            style = MaterialTheme.typography.titleSmall.copy(
                fontFamily = FontFamily.Monospace,
                letterSpacing = 2.5.sp,
                fontWeight = FontWeight.Bold
            ),
            color = Color.White
        )
        Spacer(Modifier.height(10.dp))

        Row(horizontalArrangement = Arrangement.spacedBy(14.dp)) {
            profiles.forEachIndexed { idx, p ->
                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    MuseAvatar(
                        museIndex = idx,
                        name = p.name,
                        accentColor = p.accentColor,
                        avatarVersion = avatarVersions.getOrElse(idx) { 0L },
                        size = 40.dp
                    )
                    Spacer(Modifier.height(4.dp))
                    Text(
                        text = p.name,
                        style = MaterialTheme.typography.labelSmall,
                        color = Color(0xFF94A3B8)
                    )
                }
            }
        }

        Spacer(Modifier.height(22.dp))
        val suggestions = listOf(
            "Bandingkan sudut pandang kalian tentang satu ide bisnis hari ini",
            "Bantu saya brainstorming konten yang segar dan tidak pasaran",
            "Halo semua, siap mulai sesi baru?"
        )
        Column(
            verticalArrangement = Arrangement.spacedBy(8.dp),
            modifier = Modifier.fillMaxWidth()
        ) {
            suggestions.forEach { text ->
                Surface(
                    shape = RoundedCornerShape(14.dp),
                    color = GlassSurface.copy(alpha = 0.78f),
                    border = BorderStroke(1.dp, GlassBorder),
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(14.dp))
                        .clickable { onQuickPrompt(text) }
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 14.dp, vertical = 11.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text("⚡", fontSize = 13.sp, color = UserAccent)
                        Spacer(Modifier.width(10.dp))
                        Text(
                            text = text,
                            style = MaterialTheme.typography.bodySmall,
                            color = Color(0xFFE2E8F0)
                        )
                    }
                }
            }
        }
    }
}

@Composable
fun WarRoomApp(
    sessions: List<GeckoSession>,
    avatarVersions: List<Long>,
    onSendToMuse: suspend (Int, String, String, String, List<AttachmentItem>) -> MuseReply
) {
    val context = LocalContext.current
    val haptic = LocalHapticFeedback.current
    val initialState = remember { loadWarRoomState(context) }
    var config by remember { mutableStateOf(loadCachedConfig(context)) }
    val profiles = config.profiles

    val tabs = listOf("Room") + profiles.map { it.name }
    var selectedTab by remember { mutableIntStateOf(0) }
    var relayMuseIndex by remember { mutableIntState
