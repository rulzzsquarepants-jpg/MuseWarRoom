package com.warroom.museholder

import android.content.Context
import android.content.Intent
import android.graphics.BitmapFactory
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.provider.Settings
import android.util.Base64
import android.view.View
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.asImageBitmap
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
private const val TASKS_FILE_NAME = "office_tasks.json"
private const val CONFIG_CACHE_FILE = "warroom_config_cache.json"
private const val STAFF_COUNT = 4

private const val STATUS_WORKING = "Garap (Cloud)"
private const val STATUS_SUBMITTED = "Submitted"
private const val STATUS_JUDGING = "Judging"
private const val STATUS_WON = "Menang 🏆"
private const val STATUS_LOST = "Kalah / Tertimpa"

private val ALL_STATUSES = listOf(
    STATUS_WORKING,
    STATUS_SUBMITTED,
    STATUS_JUDGING,
    STATUS_WON,
    STATUS_LOST
)

private val VoidBg = Color(0xFF07090F)
private val GlassSurface = Color(0xFF101522)
private val GlassBorder = Color(0xFF232C42)
private val UserAccent = Color(0xFF38BDF8)
private val BountyAccent = Color(0xFFF43F5E)

data class BountyScraped(
    val title: String,
    val url: String,
    val prize: String = "",
    val text: String
)

data class OfficeTask(
    val id: String,
    val title: String,
    val url: String,
    val prize: String = "",
    val staffIndex: Int,
    val status: String,
    val reportText: String = "",
    val createdAt: Long = System.currentTimeMillis()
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
    val profiles: List<MuseProfile>
)

data class AppUpdateInfo(
    val versionCode: Int,
    val versionName: String,
    val downloadUrl: String
)

private val defaultColors = listOf(
    Color(0xFFC084FC) to Color(0xFF171124), // Albedo - Neon Violet
    Color(0xFFFBBF24) to Color(0xFF1C170F), // Demiurge - Solar Amber
    Color(0xFF34D399) to Color(0xFF0E1D1A), // Sebastian - Cyber Emerald
    Color(0xFF22D3EE) to Color(0xFF0C1D26)  // Cocytus - Electric Cyan
)

private fun statusColor(status: String): Color = when (status) {
    STATUS_WORKING -> Color(0xFFFBBF24)
    STATUS_SUBMITTED -> Color(0xFF38BDF8)
    STATUS_JUDGING -> Color(0xFFC084FC)
    STATUS_WON -> Color(0xFF34D399)
    STATUS_LOST -> Color(0xFFF87171)
    else -> Color(0xFF94A3B8)
}

private fun formatRelativeTime(createdAt: Long): String {
    val diffSec = ((System.currentTimeMillis() - createdAt) / 1000L).coerceAtLeast(0L)
    return when {
        diffSec < 60 -> "Baru saja"
        diffSec < 3600 -> "${diffSec / 60}m lalu"
        diffSec < 86400 -> "${diffSec / 3600}j lalu"
        else -> "${diffSec / 86400}h lalu"
    }
}

private fun normalizeBountyUrl(url: String): String =
    url.trim().lowercase().substringBefore("?").substringBefore("#").trimEnd('/')

private fun findCollidingTask(tasks: List<OfficeTask>, scraped: BountyScraped): OfficeTask? {
    val targetUrl = normalizeBountyUrl(scraped.url)
    val targetTitle = scraped.title.trim().lowercase()
    return tasks.firstOrNull { t ->
        if (t.status == STATUS_LOST) return@firstOrNull false
        val sameUrl = targetUrl.isNotBlank() && normalizeBountyUrl(t.url) == targetUrl
        val sameTitle = targetTitle.length >= 6 && t.title.trim().lowercase() == targetTitle
        sameUrl || sameTitle
    }
}

private fun defaultConfig(): WarRoomConfig = WarRoomConfig(
    userName = "Tuan",
    profiles = listOf(
        MuseProfile(
            name = "Albedo",
            role = "Copy & Kreatif",
            directive = "Kuasai bounty kreatif, copywriting, roast, storytelling, dan ide produk dengan hook tajam tanpa klise AI.",
            accentColor = defaultColors[0].first,
            bubbleColor = defaultColors[0].second
        ),
        MuseProfile(
            name = "Demiurge",
            role = "Riset & Strategi",
            directive = "Kuasai bounty riset, prediksi (forecasting), strategi, dan analisis mendalam dengan data faktual terbaru.",
            accentColor = defaultColors[1].first,
            bubbleColor = defaultColors[1].second
        ),
        MuseProfile(
            name = "Sebastian",
            role = "Kode & Game",
            directive = "Kuasai bounty pemrograman, game interaktif, alat web, dan teknis tanpa bug dengan visual memukau.",
            accentColor = defaultColors[2].first,
            bubbleColor = defaultColors[2].second
        ),
        MuseProfile(
            name = "Cocytus",
            role = "Produk & Eksekusi",
            directive = "Kuasai bounty uji coba produk, skenario permainan, resep/panduan praktis, dan eksekusi tugas umum.",
            accentColor = defaultColors[3].first,
            bubbleColor = defaultColors[3].second
        )
    )
)

private fun parseConfig(jsonStr: String): WarRoomConfig? {
    return try {
        val root = JSONObject(jsonStr)
        val fallback = defaultConfig()
        val userName = root.optString("userName", fallback.userName).ifBlank { fallback.userName }
        val profArr = root.optJSONArray("profiles")
        val profiles = (0 until STAFF_COUNT).map { idx ->
            val obj = if (profArr != null && idx < profArr.length()) profArr.optJSONObject(idx) else null
            val def = fallback.profiles[idx]
            val (accent, bubble) = defaultColors[idx]
            val rawRole = obj?.optString("role", "") ?: ""
            MuseProfile(
                name = obj?.optString("name", def.name)?.ifBlank { def.name } ?: def.name,
                role = if (rawRole.isBlank() || rawRole.equals("AI", true)) def.role else rawRole,
                directive = obj?.optString("directive", def.directive)?.ifBlank { def.directive } ?: def.directive,
                accentColor = accent,
                bubbleColor = bubble
            )
        }
        WarRoomConfig(userName = userName, profiles = profiles)
    } catch (_: Exception) {
        null
    }
}

private fun loadCachedConfig(context: Context): WarRoomConfig {
    return try {
        val file = File(context.filesDir, CONFIG_CACHE_FILE)
        if (file.exists()) parseConfig(file.readText()) ?: defaultConfig()
        else defaultConfig()
    } catch (_: Exception) {
        defaultConfig()
    }
}

private fun saveOfficeTasks(context: Context, tasks: List<OfficeTask>) {
    try {
        val arr = JSONArray()
        tasks.forEach { t ->
            arr.put(JSONObject().apply {
                put("id", t.id)
                put("title", t.title)
                put("url", t.url)
                put("prize", t.prize)
                put("staffIndex", t.staffIndex)
                put("status", t.status)
                put("reportText", t.reportText)
                put("createdAt", t.createdAt)
            })
        }
        File(context.filesDir, TASKS_FILE_NAME).writeText(arr.toString())
    } catch (_: Exception) {
    }
}

private fun loadOfficeTasks(context: Context): List<OfficeTask> {
    return try {
        val file = File(context.filesDir, TASKS_FILE_NAME)
        if (!file.exists()) return emptyList()
        val arr = JSONArray(file.readText())
        (0 until arr.length()).mapNotNull { i ->
            val obj = arr.optJSONObject(i) ?: return@mapNotNull null
            val migratedStatus = when (val raw = obj.optString("status", STATUS_WORKING)) {
                "Terkirim ke Cloud" -> STATUS_WORKING
                "Selesai" -> STATUS_SUBMITTED
                else -> raw
            }
            OfficeTask(
                id = obj.optString("id", "$i"),
                title = obj.optString("title", "Tugas"),
                url = obj.optString("url", ""),
                prize = obj.optString("prize", ""),
                staffIndex = obj.optInt("staffIndex", 0).coerceIn(0, STAFF_COUNT - 1),
                status = migratedStatus,
                reportText = obj.optString("reportText", ""),
                createdAt = obj.optLong("createdAt", System.currentTimeMillis())
            )
        }
    } catch (_: Exception) {
        emptyList()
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
        val parsed = parseConfig(body)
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

class MainActivity : ComponentActivity() {
    private lateinit var runtime: GeckoRuntime
    private val sessions = mutableListOf<GeckoSession>()
    private lateinit var bountySession: GeckoSession

    private val ports = arrayOfNulls<WebExtension.Port>(STAFF_COUNT)
    private var bountyPort: WebExtension.Port? = null

    private val pendingDispatch = arrayOfNulls<CompletableDeferred<Pair<Boolean, String>>>(STAFF_COUNT)
    private val pendingGrab = arrayOfNulls<CompletableDeferred<String>>(STAFF_COUNT)
    private var pendingScrape: CompletableDeferred<BountyScraped>? = null
    private var pendingFill: CompletableDeferred<Pair<Boolean, String>>? = null

    private val avatarVersions = mutableStateListOf(0L, 0L, 0L, 0L)
    private val portConnected = mutableStateListOf(false, false, false, false)

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        runtime = GeckoRuntime.create(this)

        listOf("muse_1", "muse_2", "muse_3", "muse_4").forEach { id ->
            val settings = GeckoSessionSettings.Builder().contextId("container_$id").build()
            sessions.add(GeckoSession(settings).apply { open(runtime) })
        }

        val bountySettings = GeckoSessionSettings.Builder().contextId("container_bounty").build()
        bountySession = GeckoSession(bountySettings).apply { open(runtime) }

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
                        sessions.forEach { it.loadUri("https://muse.ai") }
                        bountySession.loadUri("https://make.fun")
                    }
                },
                {
                    sessions.forEach { it.loadUri("https://muse.ai") }
                    bountySession.loadUri("https://make.fun")
                }
            )

        setContent {
            MaterialTheme(
                colorScheme = darkColorScheme(background = VoidBg, surface = GlassSurface, primary = UserAccent)
            ) {
                OfficeApp(
                    sessions = sessions,
                    bountySession = bountySession,
                    avatarVersions = avatarVersions,
                    portConnected = portConnected,
                    onDispatchMemo = { idx, museName, memoText -> dispatchMemo(idx, museName, memoText) },
                    onGrabReport = { idx -> grabReport(idx) },
                    onScrapeBounty = { scrapeBounty() },
                    onFillBounty = { text -> fillBounty(text) }
                )
            }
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
                                "memo_dispatched" -> {
                                    pendingDispatch[index]?.complete(
                                        json.optBoolean("success", false) to json.optString("message", "")
                                    )
                                }
                                "report_grabbed" -> {
                                    pendingGrab[index]?.complete(json.optString("text", ""))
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
                                        title = json.optString("title", "Bounty make.fun"),
                                        url = json.optString("url", ""),
                                        prize = json.optString("prize", ""),
                                        text = json.optString("text", "")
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

    private suspend fun dispatchMemo(index: Int, museName: String, memoText: String): Pair<Boolean, String> {
        var waited = 0
        while (ports[index] == null && waited < 8_000) {
            delay(250)
            waited += 250
        }
        val port = ports[index]
            ?: return false to "Bilik $museName belum tersambung. Pastikan sudah login, lalu coba lagi."
        val deferred = CompletableDeferred<Pair<Boolean, String>>()
        pendingDispatch[index] = deferred
        withContext(Dispatchers.Main) {
            port.postMessage(JSONObject().apply {
                put("type", "dispatch_memo")
                put("museName", museName)
                put("text", memoText)
            })
        }
        return withTimeoutOrNull(8_000L) { deferred.await() }
            ?: (false to "Memo sudah dicoba kirim—cek kotak chat $museName.")
    }

    private suspend fun grabReport(index: Int): String? {
        val port = ports[index] ?: return null
        val deferred = CompletableDeferred<String>()
        pendingGrab[index] = deferred
        withContext(Dispatchers.Main) {
            port.postMessage(JSONObject().put("type", "grab_report"))
        }
        return withTimeoutOrNull(5_000L) { deferred.await() }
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
        val port = bountyPort ?: return false to "Halaman make.fun belum siap. Teks sudah disalin ke clipboard."
        val deferred = CompletableDeferred<Pair<Boolean, String>>()
        pendingFill = deferred
        withContext(Dispatchers.Main) {
            port.postMessage(JSONObject().apply { put("type", "fill_bounty"); put("text", answer) })
        }
        return withTimeoutOrNull(6_000L) { deferred.await() }
            ?: (false to "Waktu tempel habis. Teks sudah disalin ke clipboard.")
    }
}

@Composable
private fun MuseAvatar(museIndex: Int, name: String, accentColor: Color, avatarVersion: Long, size: Dp = 36.dp) {
    val context = LocalContext.current
    val bitmap = remember(museIndex, avatarVersion) {
        if (museIndex !in 0 until STAFF_COUNT) null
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
private fun StatPill(label: String, count: Int, color: Color, modifier: Modifier = Modifier) {
    Surface(
        shape = RoundedCornerShape(10.dp),
        color = color.copy(alpha = 0.10f),
        border = BorderStroke(1.dp, color.copy(alpha = 0.35f)),
        modifier = modifier
    ) {
        Column(
            modifier = Modifier.padding(vertical = 6.dp, horizontal = 4.dp),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            Text(count.toString(), color = color, fontWeight = FontWeight.Bold, fontSize = 14.sp)
            Text(label, color = Color(0xFFCBD5E1), fontSize = 9.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
    }
}

@Composable
fun OfficeApp(
    sessions: List<GeckoSession>,
    bountySession: GeckoSession,
    avatarVersions: List<Long>,
    portConnected: List<Boolean>,
    onDispatchMemo: suspend (Int, String, String) -> Pair<Boolean, String>,
    onGrabReport: suspend (Int) -> String?,
    onScrapeBounty: suspend () -> BountyScraped?,
    onFillBounty: suspend (String) -> Pair<Boolean, String>
) {
    val context = LocalContext.current
    val haptic = LocalHapticFeedback.current
    val clipboard = LocalClipboardManager.current
    val scope = rememberCoroutineScope()

    var config by remember { mutableStateOf(loadCachedConfig(context)) }
    val profiles = config.profiles
    val bountyTabIdx = STAFF_COUNT + 1
    val tabs = listOf("Kantor") + profiles.map { it.name } + listOf("Bounty")

    var selectedTab by remember { mutableIntStateOf(0) }
    val tasks = remember { mutableStateListOf<OfficeTask>().apply { addAll(loadOfficeTasks(context)) } }

    // Filter Papan Proyek
    var staffFilter by remember { mutableStateOf<Int?>(null) }
    var statusFilter by remember { mutableStateOf<String?>(null) }
    var showQuickMemo by remember { mutableStateOf(false) }

    var quickMemoText by remember { mutableStateOf("") }
    var quickMemoStaff by remember { mutableIntStateOf(2) }
    var bannerText by remember { mutableStateOf("") }

    var pendingBounty by remember { mutableStateOf<BountyScraped?>(null) }
    var relayTask by remember { mutableStateOf<OfficeTask?>(null) }
    var statusPickerTask by remember { mutableStateOf<OfficeTask?>(null) }

    var availableUpdate by remember { mutableStateOf<AppUpdateInfo?>(null) }
    var isUpdatingApp by remember { mutableStateOf(false) }
    var updateProgress by remember { mutableIntStateOf(0) }
    var cachedApkFile by remember { mutableStateOf<File?>(null) }

    val activeWebSession = when (selectedTab) {
        in 1..STAFF_COUNT -> sessions[selectedTab - 1]
        bountyTabIdx -> bountySession
        else -> null
    }

    LaunchedEffect(selectedTab) {
        bountySession.setActive(selectedTab == bountyTabIdx)
        sessions.forEachIndexed { idx, s -> s.setActive(selectedTab == idx + 1) }
    }

    LaunchedEffect(bannerText) {
        if (bannerText.isNotBlank()) {
            delay(4500)
            bannerText = ""
        }
    }

    fun persistTasks() = saveOfficeTasks(context, tasks.toList())

    fun triggerSync(manual: Boolean = false) {
        scope.launch {
            if (manual) bannerText = "Menyinkronkan config & mengecek update..."
            val newCfg = syncConfigFromGitHub(context)
            if (newCfg != null) config = newCfg
            val upd = checkLatestApkUpdate(context)
            availableUpdate = upd
            if (manual) {
                bannerText = when {
                    upd != null -> "Update tersedia (${upd.versionName})!"
                    newCfg != null -> "Tersinkronisasi • Versi terbaru"
                    else -> "Gagal terhubung ke GitHub"
                }
            }
        }
    }

    fun sendAutonomousMemo(staffIdx: Int, title: String, url: String, prize: String, memoBody: String) {
        val profile = profiles[staffIdx]
        selectedTab = staffIdx + 1
        bannerText = "Mengantar surat tugas ke meja ${profile.name}..."
        scope.launch {
            delay(500)
            val (ok, msg) = onDispatchMemo(staffIdx, profile.name, memoBody)
            bannerText = msg
            if (ok) {
                tasks.add(
                    0,
                    OfficeTask(
                        id = "${System.currentTimeMillis()}",
                        title = title,
                        url = url,
                        prize = prize,
                        staffIndex = staffIdx,
                        status = STATUS_WORKING
                    )
                )
                persistTasks()
            }
        }
    }

    LaunchedEffect(Unit) { triggerSync(manual = false) }

    // Dialog Pilih Status 5 Tahap
    val taskForStatus = statusPickerTask
    if (taskForStatus != null) {
        AlertDialog(
            onDismissRequest = { statusPickerTask = null },
            containerColor = GlassSurface,
            title = { Text("Ubah Status Bounty", color = Color.White, fontWeight = FontWeight.Bold, fontSize = 16.sp) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text(taskForStatus.title, color = Color(0xFF94A3B8), fontSize = 12.sp, maxLines = 2, overflow = TextOverflow.Ellipsis)
                    Spacer(Modifier.height(4.dp))
                    ALL_STATUSES.forEach { st ->
                        val c = statusColor(st)
                        val isCurrent = taskForStatus.status == st
                        Surface(
                            shape = RoundedCornerShape(10.dp),
                            color = if (isCurrent) c.copy(alpha = 0.22f) else Color.Black.copy(alpha = 0.25f),
                            border = BorderStroke(1.dp, if (isCurrent) c else GlassBorder),
                            modifier = Modifier.fillMaxWidth().clip(RoundedCornerShape(10.dp)).clickable {
                                val idx = tasks.indexOfFirst { it.id == taskForStatus.id }
                                if (idx >= 0) {
                                    tasks[idx] = tasks[idx].copy(status = st)
                                    persistTasks()
                                }
                                statusPickerTask = null
                            }
                        ) {
                            Row(
                                modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.SpaceBetween
                            ) {
                                Row(verticalAlignment = Alignment.CenterVertically) {
                                    Box(Modifier.size(8.dp).clip(CircleShape).background(c))
                                    Spacer(Modifier.width(10.dp))
                                    Text(st, color = Color.White, fontSize = 13.sp, fontWeight = if (isCurrent) FontWeight.Bold else FontWeight.Medium)
                                }
                                if (isCurrent) Text("Aktif", color = c, fontSize = 11.sp, fontWeight = FontWeight.Bold)
                            }
                        }
                    }
                }
            },
            confirmButton = {},
            dismissButton = {
                TextButton(onClick = { statusPickerTask = null }) { Text("Tutup", color = Color(0xFF94A3B8)) }
            }
        )
    }

    // Dialog Tugaskan Bounty + Kunci Anti-Tabrakan
    val bountyToAssign = pendingBounty
    if (bountyToAssign != null) {
        val collision = remember(bountyToAssign, tasks.size) { findCollidingTask(tasks, bountyToAssign) }
        var allowOverwrite by remember(bountyToAssign) { mutableStateOf(false) }

        AlertDialog(
            onDismissRequest = { pendingBounty = null },
            containerColor = GlassSurface,
            title = {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.SpaceBetween, modifier = Modifier.fillMaxWidth()) {
                    Text("Tugaskan Bounty", color = Color.White, fontWeight = FontWeight.Bold, fontSize = 17.sp)
                    if (bountyToAssign.prize.isNotBlank()) {
                        Surface(shape = RoundedCornerShape(8.dp), color = Color(0xFF064E3B), border = BorderStroke(1.dp, Color(0xFF34D399))) {
                            Text(bountyToAssign.prize, color = Color(0xFF6EE7B7), fontSize = 11.sp, fontWeight = FontWeight.Bold, modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp))
                        }
                    }
                }
            },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(
                        text = bountyToAssign.title,
                        color = Color(0xFFE2E8F0),
                        fontWeight = FontWeight.SemiBold,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis
                    )

                    if (collision != null) {
                        val holder = profiles.getOrElse(collision.staffIndex) { profiles[0] }
                        Surface(
                            shape = RoundedCornerShape(12.dp),
                            color = Color(0xFF3F1218),
                            border = BorderStroke(1.dp, Color(0xFFF87171)),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Column(modifier = Modifier.padding(10.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                                Text("⚠ KUNCI ANTI-TABRAKAN AKTIF", color = Color(0xFFFCA5A5), fontWeight = FontWeight.Bold, fontSize = 11.sp)
                                Text(
                                    text = "Bounty ini sudah dipegang ${holder.name} (${collision.status}). Menugaskan staf lain akan menimpa entri akunmu!",
                                    color = Color(0xFFFECACA),
                                    fontSize = 11.sp
                                )
                                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                    Surface(
                                        shape = RoundedCornerShape(8.dp),
                                        color = holder.accentColor.copy(alpha = 0.25f),
                                        modifier = Modifier.clip(RoundedCornerShape(8.dp)).clickable {
                                            pendingBounty = null
                                            selectedTab = collision.staffIndex + 1
                                        }
                                    ) {
                                        Text("Buka Bilik ${holder.name}", color = Color.White, fontSize = 11.sp, fontWeight = FontWeight.Bold, modifier = Modifier.padding(horizontal = 8.dp, vertical = 5.dp))
                                    }
                                    Surface(
                                        shape = RoundedCornerShape(8.dp),
                                        color = if (allowOverwrite) Color(0xFFEF4444) else Color.Black.copy(alpha = 0.35f),
                                        modifier = Modifier.clip(RoundedCornerShape(8.dp)).clickable { allowOverwrite = !allowOverwrite }
                                    ) {
                                        Text(
                                            text = if (allowOverwrite) "✓ Mode Timpa Aktif" else "Buka Kunci [TIMPA]",
                                            color = Color.White,
                                            fontSize = 11.sp,
                                            modifier = Modifier.padding(horizontal = 8.dp, vertical = 5.dp)
                                        )
                                    }
                                }
                            }
                        }
                    } else {
                        Text(
                            text = "Pilih 1 staf (Protokol Grandmaster v2 aktif otomatis):",
                            color = Color(0xFF94A3B8),
                            fontSize = 12.sp
                        )
                    }

                    val canAssign = collision == null || allowOverwrite
                    profiles.forEachIndexed { idx, p ->
                        val activeCount = tasks.count { it.staffIndex == idx && it.status == STATUS_WORKING }
                        Surface(
                            shape = RoundedCornerShape(12.dp),
                            color = if (canAssign) p.bubbleColor else Color(0xFF141824),
                            border = BorderStroke(1.dp, if (canAssign) p.accentColor.copy(alpha = 0.55f) else GlassBorder),
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(12.dp))
                                .clickable(enabled = canAssign) {
                                    val isOverride = collision != null && allowOverwrite
                                    pendingBounty = null
                                    val memo = buildString {
                                        appendLine(if (isOverride) "[SURAT TUGAS OTONOM — TIMPA RESMI]" else "[SURAT TUGAS OTONOM — KANTOR MUSE]")
                                        appendLine("Untuk: ${p.name} (${p.role}) | Dari: ${config.userName}")
                                        appendLine("Spesialisasi: ${p.directive}")
                                        appendLine("Proyek Bounty: ${bountyToAssign.title}" + if (bountyToAssign.prize.isNotBlank()) " (${bountyToAssign.prize})" else "")
                                        appendLine("Tautan: ${bountyToAssign.url}")
                                        appendLine()
                                        appendLine("Detail Bounty:")
                                        appendLine(bountyToAssign.text.take(2000))
                                        appendLine()
                                        appendLine("PROTOKOL GRANDMASTER v2:")
                                        if (isOverride) {
                                            appendLine("0. [TIMPA] Direktur mengizinkan menimpa entri lama di bounty ini dengan versi jauh lebih unggul.")
                                        } else {
                                            appendLine("0. GERBANG ANTI-TABRAKAN: Cek entri di halaman bounty. Jika akun kita sudah punya entri di sana, BATALKAN submit dan lapor Direktur.")
                                        }
                                        appendLine("1. INTELIJEN KOMPETITOR: Baca minimal 5 entri peserta lain (jika terlihat), tentukan standar tertinggi (Bar to Beat), dan hindari ide pasaran.")
                                        appendLine("2. EKSEKUSI ADAPTIF: Kode/game wajib 100% jalan, niat secara visual, dan teruji; riset wajib pakai data nyata terbaru; kreatif wajib bebas klise AI dengan hook tajam.")
                                        appendLine("3. AUDIT JURI & SUBMIT: Bandingkan head-to-head dengan lawan terbaik, pastikan bahasa/format 100% sesuai syarat, lalu SUBMIT langsung ke make.fun tanpa menunggu konfirmasi.")
                                        appendLine("4. LAPORAN: Tulis ID entri tersubmit, keunggulan utama vs lawan, dan ringkasan hasil.")
                                        append("[AKHIR MEMO]")
                                    }
                                    sendAutonomousMemo(idx, bountyToAssign.title, bountyToAssign.url, bountyToAssign.prize, memo)
                                }
                        ) {
                            Row(
                                modifier = Modifier.padding(10.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.SpaceBetween
                            ) {
                                Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.weight(1f)) {
                                    MuseAvatar(idx, p.name, if (canAssign) p.accentColor else Color(0xFF475569), avatarVersions.getOrElse(idx) { 0L }, 30.dp)
                                    Spacer(Modifier.width(10.dp))
                                    Column {
                                        Text(p.name, color = if (canAssign) Color.White else Color(0xFF64748B), fontWeight = FontWeight.Bold, fontSize = 13.sp)
                                        Text(p.role, color = if (canAssign) p.accentColor else Color(0xFF475569), fontSize = 11.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                    }
                                }
                                Spacer(Modifier.width(8.dp))
                                Text(
                                    text = if (activeCount == 0) "Kosong" else "$activeCount garap",
                                    color = if (!canAssign) Color(0xFF475569) else if (activeCount == 0) Color(0xFF34D399) else Color(0xFFFBBF24),
                                    fontSize = 11.sp,
                                    fontWeight = FontWeight.Bold
                                )
                            }
                        }
                    }
                }
            },
            confirmButton = {},
            dismissButton = {
                TextButton(onClick = { pendingBounty = null }) { Text("Batal", color = Color(0xFF94A3B8)) }
            }
        )
    }

    // Dialog Estafet Laporan ke Staf Lain
    val taskToRelay = relayTask
    if (taskToRelay != null) {
        AlertDialog(
            onDismissRequest = { relayTask = null },
            containerColor = GlassSurface,
            title = { Text("Estafet ke Staf Lain", color = Color.White, fontWeight = FontWeight.Bold, fontSize = 16.sp) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    profiles.forEachIndexed { idx, p ->
                        if (idx != taskToRelay.staffIndex) {
                            Surface(
                                shape = RoundedCornerShape(10.dp),
                                color = p.bubbleColor,
                                border = BorderStroke(1.dp, p.accentColor.copy(alpha = 0.5f)),
                                modifier = Modifier.fillMaxWidth().clip(RoundedCornerShape(10.dp)).clickable {
                                    relayTask = null
                                    val fromName = profiles[taskToRelay.staffIndex].name
                                    val memo = buildString {
                                        appendLine("[MEMO ESTAFET — TIMPA RESMI]")
                                        appendLine("Proyek: ${taskToRelay.title}")
                                        if (taskToRelay.url.isNotBlank()) appendLine("Tautan: ${taskToRelay.url}")
                                        appendLine("Hasil dari $fromName:")
                                        appendLine(taskToRelay.reportText.take(1800))
                                        appendLine()
                                        appendLine("INSTRUKSI: Audit secara kejam sebagai juri, rombak bagian lemah, lalu langsung submit versi final ke make.fun.")
                                        append("[AKHIR MEMO]")
                                    }
                                    sendAutonomousMemo(idx, "Estafet: ${taskToRelay.title}", taskToRelay.url, taskToRelay.prize, memo)
                                }
                            ) {
                                Row(modifier = Modifier.padding(10.dp), verticalAlignment = Alignment.CenterVertically) {
                                    MuseAvatar(idx, p.name, p.accentColor, avatarVersions.getOrElse(idx) { 0L }, 30.dp)
                                    Spacer(Modifier.width(10.dp))
                                    Text("Kirim ke ${p.name}", color = Color.White, fontWeight = FontWeight.Bold, fontSize = 13.sp)
                                }
                            }
                        }
                    }
                }
            },
            confirmButton = {},
            dismissButton = {
                TextButton(onClick = { relayTask = null }) { Text("Batal", color = Color(0xFF94A3B8)) }
            }
        )
    }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(VoidBg)
            .statusBarsPadding()
            .navigationBarsPadding()
            .imePadding()
    ) {
        Column(modifier = Modifier.fillMaxSize()) {
            // Bilah Navigasi 6 Tab
            Surface(
                shape = RoundedCornerShape(18.dp),
                color = GlassSurface.copy(alpha = 0.94f),
                border = BorderStroke(1.dp, GlassBorder),
                modifier = Modifier.fillMaxWidth().padding(horizontal = 8.dp, vertical = 6.dp)
            ) {
                Row(modifier = Modifier.fillMaxWidth().padding(3.dp), horizontalArrangement = Arrangement.spacedBy(2.dp)) {
                    tabs.forEachIndexed { index, title ->
                        val isSelected = selectedTab == index
                        val tabAccent = when (index) {
                            0 -> UserAccent
                            bountyTabIdx -> BountyAccent
                            else -> profiles[index - 1].accentColor
                        }
                        val dotColor = if (index in 1..STAFF_COUNT) {
                            if (portConnected.getOrElse(index - 1) { false }) Color(0xFF34D399) else Color(0xFF475569)
                        } else tabAccent

                        Box(
                            contentAlignment = Alignment.Center,
                            modifier = Modifier
                                .weight(1f)
                                .height(34.dp)
                                .clip(RoundedCornerShape(12.dp))
                                .background(if (isSelected) tabAccent.copy(alpha = 0.18f) else Color.Transparent)
                                .border(1.dp, if (isSelected) tabAccent.copy(alpha = 0.65f) else Color.Transparent, RoundedCornerShape(12.dp))
                                .clickable {
                                    haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                    selectedTab = index
                                }
                        ) {
                            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.Center, modifier = Modifier.padding(horizontal = 2.dp)) {
                                if (index in 1..bountyTabIdx) {
                                    Box(Modifier.size(5.dp).clip(CircleShape).background(dotColor))
                                    Spacer(Modifier.width(3.dp))
                                }
                                Text(
                                    text = title,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                    style = MaterialTheme.typography.labelMedium.copy(
                                        fontWeight = if (isSelected) FontWeight.Bold else FontWeight.Medium,
                                        fontSize = 10.sp
                                    ),
                                    color = if (isSelected) Color.White else Color(0xFF94A3B8)
                                )
                            }
                        }
                    }
                }
            }

            // Bilah Aksi Staf (Dipindah ke Atas agar TIDAK Pernah Menutupi Chat)
            if (selectedTab in 1..STAFF_COUNT) {
                val staffIdx = selectedTab - 1
                val p = profiles[staffIdx]
                val staffActiveCount = tasks.count { it.staffIndex == staffIdx && it.status == STATUS_WORKING }
                Surface(
                    color = GlassSurface,
                    border = BorderStroke(1.dp, p.accentColor.copy(alpha = 0.3f)),
                    shape = RoundedCornerShape(12.dp),
                    modifier = Modifier.fillMaxWidth().padding(horizontal = 8.dp, vertical = 2.dp)
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth().padding(horizontal = 10.dp, vertical = 6.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.weight(1f)) {
                            MuseAvatar(staffIdx, p.name, p.accentColor, avatarVersions.getOrElse(staffIdx) { 0L }, 24.dp)
                            Spacer(Modifier.width(8.dp))
                            Column {
                                Text("${p.name} • ${p.role}", color = Color.White, fontSize = 11.sp, fontWeight = FontWeight.Bold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                Text(if (staffActiveCount > 0) "$staffActiveCount proyek sedang garap" else "Bilik siap menerima tugas", color = p.accentColor, fontSize = 9.sp)
                            }
                        }
                        Row(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
                            Surface(
                                shape = RoundedCornerShape(10.dp),
                                color = p.accentColor.copy(alpha = 0.16f),
                                border = BorderStroke(1.dp, p.accentColor.copy(alpha = 0.5f)),
                                modifier = Modifier.clip(RoundedCornerShape(10.dp)).clickable {
                                    scope.launch {
                                        val report = onGrabReport(staffIdx)
                                        if (report.isNullOrBlank()) {
                                            bannerText = "Belum ada laporan yang bisa ditarik."
                                        } else {
                                            val existingIdx = tasks.indexOfFirst { it.staffIndex == staffIdx && it.status == STATUS_WORKING }
                                            if (existingIdx >= 0) {
                                                tasks[existingIdx] = tasks[existingIdx].copy(reportText = report, status = STATUS_SUBMITTED)
                                            } else {
                                                tasks.add(0, OfficeTask("${System.currentTimeMillis()}", "Laporan ${p.name}", "", "", staffIdx, STATUS_SUBMITTED, report))
                                            }
                                            persistTasks()
                                            selectedTab = 0
                                            bannerText = "Laporan ${p.name} masuk ke Papan Proyek!"
                                        }
                                    }
                                }
                            ) {
                                Text("📥 Tarik", color = p.accentColor, fontSize = 11.sp, fontWeight = FontWeight.Bold, modifier = Modifier.padding(horizontal = 9.dp, vertical = 5.dp))
                            }

                            Surface(
                                shape = RoundedCornerShape(10.dp),
                                color = Color(0xFF1E293B),
                                modifier = Modifier.clip(RoundedCornerShape(10.dp)).clickable { sessions[staffIdx].reload() }
                            ) {
                                Text("↻", color = Color.White, fontSize = 13.sp, fontWeight = FontWeight.Bold, modifier = Modifier.padding(horizontal = 9.dp, vertical = 4.dp))
                            }
                        }
                    }
                }
            }

            // Area Konten Utama
            Box(modifier = Modifier.weight(1f).fillMaxWidth()) {
                AndroidView(
                    factory = { ctx ->
                        GeckoView(ctx).apply {
                            isFocusable = true
                            isFocusableInTouchMode = true
                        }
                    },
                    update = { view ->
                        if (activeWebSession != null) {
                            if (view.session != activeWebSession) {
                                if (view.session != null) view.releaseSession()
                                view.setSession(activeWebSession)
                            }
                            view.visibility = View.VISIBLE
                            view.isFocusable = true
                            view.isFocusableInTouchMode = true
                            view.requestFocus()
                        } else {
                            view.visibility = View.INVISIBLE
                            view.isFocusable = false
                            view.isFocusableInTouchMode = false
                        }
                    },
                    modifier = Modifier.fillMaxSize()
                )

                // Overlay Tab Bounty (make.fun)
                if (selectedTab == bountyTabIdx) {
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
                            modifier = Modifier.height(42.dp).clip(RoundedCornerShape(22.dp)).clickable {
                                scope.launch {
                                    bannerText = "Membaca detail bounty..."
                                    val scraped = onScrapeBounty()
                                    if (scraped == null || scraped.text.isBlank()) {
                                        bannerText = "Gagal membaca halaman. Buka dulu salah satu bounty."
                                    } else {
                                        bannerText = ""
                                        pendingBounty = scraped
                                    }
                                }
                            }
                        ) {
                            Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.padding(horizontal = 16.dp)) {
                                Text("📋 Tugaskan", style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.Bold), color = Color.White)
                            }
                        }
                    }
                }

                // Tab 0: KANTOR & PAPAN PROYEK TERKELOMPOK
                if (selectedTab == 0) {
                    val workingCount = tasks.count { it.status == STATUS_WORKING }
                    val submittedCount = tasks.count { it.status == STATUS_SUBMITTED }
                    val judgingCount = tasks.count { it.status == STATUS_JUDGING }
                    val wonCount = tasks.count { it.status == STATUS_WON }

                    val filteredTasks = tasks.filter { t ->
                        (staffFilter == null || t.staffIndex == staffFilter) &&
                        (statusFilter == null || t.status == statusFilter)
                    }

                    Column(
                        modifier = Modifier
                            .fillMaxSize()
                            .background(VoidBg)
                            .padding(horizontal = 10.dp)
                    ) {
                        // Header + Sync
                        Row(
                            modifier = Modifier.fillMaxWidth().padding(bottom = 6.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            Column {
                                Text(
                                    text = "KANTOR MUSE • PAPAN PROYEK",
                                    style = MaterialTheme.typography.labelSmall.copy(
                                        fontFamily = FontFamily.Monospace,
                                        letterSpacing = 1.1.sp,
                                        fontWeight = FontWeight.Bold
                                    ),
                                    color = UserAccent
                                )
                                Text(
                                    text = "Ketuk kartu staf untuk filter • Anti-Tabrakan Aktif",
                                    fontSize = 10.sp,
                                    color = Color(0xFF94A3B8)
                                )
                            }
                            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                Surface(
                                    shape = RoundedCornerShape(10.dp),
                                    color = if (showQuickMemo) UserAccent.copy(alpha = 0.2f) else GlassSurface,
                                    border = BorderStroke(1.dp, if (showQuickMemo) UserAccent else GlassBorder),
                                    modifier = Modifier.clip(RoundedCornerShape(10.dp)).clickable { showQuickMemo = !showQuickMemo }
                                ) {
                                    Text("✎ Memo", fontSize = 11.sp, color = Color.White, modifier = Modifier.padding(horizontal = 9.dp, vertical = 5.dp))
                                }
                                Surface(
                                    shape = RoundedCornerShape(10.dp),
                                    color = GlassSurface,
                                    border = BorderStroke(1.dp, GlassBorder),
                                    modifier = Modifier.clip(RoundedCornerShape(10.dp)).clickable(enabled = !isUpdatingApp) {
                                        triggerSync(manual = true)
                                    }
                                ) {
                                    Text("↻ Sync", fontSize = 11.sp, color = UserAccent, modifier = Modifier.padding(horizontal = 9.dp, vertical = 5.dp))
                                }
                            }
                        }

                        // Banner Update APK
                        val upd = availableUpdate
                        AnimatedVisibility(visible = upd != null, enter = fadeIn(), exit = fadeOut()) {
                            if (upd != null) {
                                Surface(
                                    shape = RoundedCornerShape(12.dp),
                                    color = Color(0xFF0E2921),
                                    border = BorderStroke(1.dp, Color(0xFF34D399).copy(alpha = 0.6f)),
                                    modifier = Modifier.fillMaxWidth().padding(bottom = 6.dp)
                                ) {
                                    Row(
                                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 7.dp),
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.SpaceBetween
                                    ) {
                                        Text(
                                            text = if (isUpdatingApp) "Mengunduh... $updateProgress%" else "✦ Tersedia ${upd.versionName}",
                                            fontSize = 12.sp,
                                            color = Color(0xFF6EE7B7),
                                            modifier = Modifier.weight(1f)
                                        )
                                        Button(
                                            onClick = {
                                                val readyFile = cachedApkFile
                                                if (readyFile != null && readyFile.exists()) {
                                                    bannerText = installDownloadedApk(context, readyFile)
                                                    return@Button
                                                }
                                                isUpdatingApp = true; updateProgress = 0
                                                scope.launch {
                                                    val file = downloadApkFile(context, upd.downloadUrl) { updateProgress = it }
                                                    isUpdatingApp = false
                                                    if (file != null) {
                                                        cachedApkFile = file
                                                        bannerText = installDownloadedApk(context, file)
                                                    } else bannerText = "Gagal mengunduh update"
                                                }
                                            },
                                            enabled = !isUpdatingApp,
                                            colors = ButtonDefaults.buttonColors(containerColor = Color(0xFF10B981), contentColor = Color(0xFF052E16)),
                                            contentPadding = PaddingValues(horizontal = 12.dp, vertical = 4.dp),
                                            modifier = Modifier.height(28.dp)
                                        ) {
                                            Text(if (cachedApkFile != null) "Pasang" else "Update", fontSize = 11.sp, fontWeight = FontWeight.Bold)
                                        }
                                    }
                                }
                            }
                        }

                        // Ringkasan Stat Kantor (4 Kolom)
                        Row(
                            modifier = Modifier.fillMaxWidth().padding(bottom = 8.dp),
                            horizontalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            StatPill("Garap", workingCount, statusColor(STATUS_WORKING), Modifier.weight(1f))
                            StatPill("Submitted", submittedCount, statusColor(STATUS_SUBMITTED), Modifier.weight(1f))
                            StatPill("Judging", judgingCount, statusColor(STATUS_JUDGING), Modifier.weight(1f))
                            StatPill("Menang 🏆", wonCount, statusColor(STATUS_WON), Modifier.weight(1f))
                        }

                        // Grid 2x2 Staf (Ketuk untuk Filter, tombol Bilik untuk Masuk Chat)
                        Column(
                            verticalArrangement = Arrangement.spacedBy(6.dp),
                            modifier = Modifier.fillMaxWidth().padding(bottom = 8.dp)
                        ) {
                            profiles.chunked(2).forEachIndexed { rowIdx, rowItems ->
                                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                    rowItems.forEachIndexed { colIdx, p ->
                                        val idx = rowIdx * 2 + colIdx
                                        val isFiltered = staffFilter == idx
                                        val staffWorking = tasks.count { it.staffIndex == idx && it.status == STATUS_WORKING }
                                        val staffTotal = tasks.count { it.staffIndex == idx }
                                        Surface(
                                            shape = RoundedCornerShape(12.dp),
                                            color = if (isFiltered) p.accentColor.copy(alpha = 0.22f) else p.bubbleColor,
                                            border = BorderStroke(
                                                width = if (isFiltered) 1.5.dp else 1.dp,
                                                color = if (isFiltered) p.accentColor else p.accentColor.copy(alpha = 0.35f)
                                            ),
                                            modifier = Modifier.weight(1f).clip(RoundedCornerShape(12.dp)).clickable {
                                                staffFilter = if (isFiltered) null else idx
                                            }
                                        ) {
                                            Row(
                                                modifier = Modifier.padding(horizontal = 8.dp, vertical = 8.dp),
                                                verticalAlignment = Alignment.CenterVertically
                                            ) {
                                                MuseAvatar(idx, p.name, p.accentColor, avatarVersions.getOrElse(idx) { 0L }, 30.dp)
                                                Spacer(Modifier.width(7.dp))
                                                Column(modifier = Modifier.weight(1f)) {
                                                    Text(p.name, color = Color.White, fontWeight = FontWeight.Bold, fontSize = 11.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                                    Text(
                                                        text = if (staffWorking > 0) "$staffWorking garap / $staffTotal" else "$staffTotal proyek",
                                                        color = if (staffWorking > 0) Color(0xFFFBBF24) else Color(0xFF94A3B8),
                                                        fontSize = 9.sp,
                                                        maxLines = 1
                                                    )
                                                }
                                                Surface(
                                                    shape = RoundedCornerShape(7.dp),
                                                    color = p.accentColor.copy(alpha = 0.2f),
                                                    modifier = Modifier.clip(RoundedCornerShape(7.dp)).clickable { selectedTab = idx + 1 }
                                                ) {
                                                    Text("Bilik", color = p.accentColor, fontSize = 9.sp, fontWeight = FontWeight.Bold, modifier = Modifier.padding(horizontal = 6.dp, vertical = 4.dp))
                                                }
                                            }
                                        }
                                    }
                                }
                            }
                        }

                        // Memo Cepat Model Lipat (Hanya Muncul Saat Diketuk)
                        AnimatedVisibility(visible = showQuickMemo) {
                            Surface(
                                shape = RoundedCornerShape(14.dp),
                                color = GlassSurface,
                                border = BorderStroke(1.dp, UserAccent.copy(alpha = 0.45f)),
                                modifier = Modifier.fillMaxWidth().padding(bottom = 8.dp)
                            ) {
                                Column(modifier = Modifier.padding(10.dp)) {
                                    Row(horizontalArrangement = Arrangement.spacedBy(5.dp), modifier = Modifier.padding(bottom = 6.dp)) {
                                        profiles.forEachIndexed { idx, p ->
                                            val picked = quickMemoStaff == idx
                                            Surface(
                                                shape = RoundedCornerShape(8.dp),
                                                color = if (picked) p.accentColor.copy(alpha = 0.22f) else Color.Transparent,
                                                border = BorderStroke(1.dp, if (picked) p.accentColor else GlassBorder),
                                                modifier = Modifier.weight(1f).clip(RoundedCornerShape(8.dp)).clickable { quickMemoStaff = idx }
                                            ) {
                                                Box(contentAlignment = Alignment.Center, modifier = Modifier.padding(vertical = 4.dp, horizontal = 3.dp)) {
                                                    Text(p.name, maxLines = 1, overflow = TextOverflow.Ellipsis, fontSize = 10.sp, fontWeight = if (picked) FontWeight.Bold else FontWeight.Normal, color = if (picked) Color.White else Color(0xFF94A3B8))
                                                }
                                            }
                                        }
                                    }
                                    Row(verticalAlignment = Alignment.CenterVertically) {
                                        Box(modifier = Modifier.weight(1f)) {
                                            if (quickMemoText.isEmpty()) {
                                                Text("Memo cepat untuk ${profiles[quickMemoStaff].name}...", fontSize = 12.sp, color = Color(0xFF64748B))
                                            }
                                            BasicTextField(
                                                value = quickMemoText,
                                                onValueChange = { quickMemoText = it },
                                                textStyle = TextStyle(color = Color.White, fontSize = 13.sp),
                                                cursorBrush = SolidColor(UserAccent),
                                                maxLines = 3,
                                                modifier = Modifier.fillMaxWidth().padding(vertical = 4.dp)
                                            )
                                        }
                                        Spacer(Modifier.width(8.dp))
                                        Surface(
                                            shape = RoundedCornerShape(9.dp),
                                            color = if (quickMemoText.isNotBlank()) UserAccent else Color(0xFF1E293B),
                                            modifier = Modifier.clip(RoundedCornerShape(9.dp)).clickable(enabled = quickMemoText.isNotBlank()) {
                                                val text = quickMemoText.trim()
                                                quickMemoText = ""
                                                showQuickMemo = false
                                                val p = profiles[quickMemoStaff]
                                                val memo = "[MEMO DIREKTUR]\nUntuk: ${p.name}\n\n$text\n[AKHIR MEMO]"
                                                sendAutonomousMemo(quickMemoStaff, text.take(40), "", "", memo)
                                            }
                                        ) {
                                            Text("Kirim", fontSize = 11.sp, fontWeight = FontWeight.Bold, color = if (quickMemoText.isNotBlank()) VoidBg else Color(0xFF64748B), modifier = Modifier.padding(horizontal = 11.dp, vertical = 6.dp))
                                        }
                                    }
                                }
                            }
                        }

                        // Filter Status Bar + Cari Bounty
                        Row(
                            modifier = Modifier.fillMaxWidth().padding(bottom = 6.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            Row(
                                modifier = Modifier.weight(1f).horizontalScroll(rememberScrollState()),
                                horizontalArrangement = Arrangement.spacedBy(5.dp)
                            ) {
                                val filterItems = listOf(null to "Semua") + ALL_STATUSES.map { it to it.substringBefore(" ") }
                                filterItems.forEach { (stVal, label) ->
                                    val selected = statusFilter == stVal
                                    val chipColor = if (stVal == null) UserAccent else statusColor(stVal)
                                    Surface(
                                        shape = RoundedCornerShape(8.dp),
                                        color = if (selected) chipColor.copy(alpha = 0.22f) else GlassSurface,
                                        border = BorderStroke(1.dp, if (selected) chipColor else GlassBorder),
                                        modifier = Modifier.clip(RoundedCornerShape(8.dp)).clickable { statusFilter = stVal }
                                    ) {
                                        Text(
                                            text = label,
                                            fontSize = 10.sp,
                                            fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium,
                                            color = if (selected) Color.White else Color(0xFF94A3B8),
                                            modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp)
                                        )
                                    }
                                }
                            }
                            Spacer(Modifier.width(6.dp))
                            Text(
                                text = "+ Bounty",
                                fontSize = 11.sp,
                                fontWeight = FontWeight.Bold,
                                color = BountyAccent,
                                modifier = Modifier.clickable { selectedTab = bountyTabIdx }
                            )
                        }

                        // Daftar Proyek Dikelompokkan Per Agen
                        if (filteredTasks.isEmpty()) {
                            Box(modifier = Modifier.weight(1f).fillMaxWidth(), contentAlignment = Alignment.Center) {
                                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                                    Text(
                                        text = if (tasks.isEmpty()) "Belum ada proyek.\nBuka tab Bounty → pilih bounty → tekan 📋 Tugaskan."
                                        else "Tidak ada proyek sesuai filter saat ini.",
                                        color = Color(0xFF64748B),
                                        fontSize = 12.sp
                                    )
                                    if (staffFilter != null || statusFilter != null) {
                                        Spacer(Modifier.height(8.dp))
                                        Text(
                                            text = "Reset Filter",
                                            color = UserAccent,
                                            fontSize = 12.sp,
                                            fontWeight = FontWeight.Bold,
                                            modifier = Modifier.clickable { staffFilter = null; statusFilter = null }
                                        )
                                    }
                                }
                            }
                        } else {
                            LazyColumn(
                                modifier = Modifier.weight(1f).fillMaxWidth(),
                                verticalArrangement = Arrangement.spacedBy(8.dp),
                                contentPadding = PaddingValues(bottom = 14.dp)
                            ) {
                                val staffOrder = if (staffFilter != null) listOf(staffFilter!!) else (0 until STAFF_COUNT).toList()
                                staffOrder.forEach { sIdx ->
                                    val groupTasks = filteredTasks.filter { it.staffIndex == sIdx }
                                    if (groupTasks.isNotEmpty()) {
                                        val p = profiles[sIdx]
                                        item(key = "header_$sIdx") {
                                            Row(
                                                modifier = Modifier.fillMaxWidth().padding(top = 4.dp, bottom = 2.dp),
                                                verticalAlignment = Alignment.CenterVertically,
                                                horizontalArrangement = Arrangement.SpaceBetween
                                            ) {
                                                Row(verticalAlignment = Alignment.CenterVertically) {
                                                    Box(Modifier.size(8.dp).clip(CircleShape).background(p.accentColor))
                                                    Spacer(Modifier.width(6.dp))
                                                    Text(
                                                        text = "${p.name.uppercase()} (${groupTasks.size})",
                                                        fontSize = 11.sp,
                                                        fontWeight = FontWeight.Bold,
                                                        fontFamily = FontFamily.Monospace,
                                                        color = p.accentColor
                                                    )
                                                }
                                                Text(
                                                    text = "Buka Bilik →",
                                                    fontSize = 10.sp,
                                                    color = Color(0xFF94A3B8),
                                                    modifier = Modifier.clickable { selectedTab = sIdx + 1 }
                                                )
                                            }
                                        }

                                        items(groupTasks, key = { it.id }) { task ->
                                            val stColor = statusColor(task.status)
                                            Surface(
                                                shape = RoundedCornerShape(14.dp),
                                                color = GlassSurface,
                                                border = BorderStroke(1.dp, stColor.copy(alpha = 0.38f)),
                                                modifier = Modifier.fillMaxWidth()
                                            ) {
                                                Column(modifier = Modifier.padding(11.dp)) {
                                                    Row(
                                                        modifier = Modifier.fillMaxWidth(),
                                                        horizontalArrangement = Arrangement.SpaceBetween,
                                                        verticalAlignment = Alignment.CenterVertically
                                                    ) {
                                                        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                                            // Lencana Status (Ketuk untuk Ubah)
                                                            Surface(
                                                                shape = RoundedCornerShape(7.dp),
                                                                color = stColor.copy(alpha = 0.16f),
                                                                border = BorderStroke(1.dp, stColor.copy(alpha = 0.6f)),
                                                                modifier = Modifier.clip(RoundedCornerShape(7.dp)).clickable { statusPickerTask = task }
                                                            ) {
                                                                Text(
                                                                    text = "${task.status} ▾",
                                                                    fontSize = 10.sp,
                                                                    fontWeight = FontWeight.Bold,
                                                                    color = stColor,
                                                                    modifier = Modifier.padding(horizontal = 7.dp, vertical = 3.dp)
                                                                )
                                                            }
                                                            if (task.prize.isNotBlank()) {
                                                                Surface(
                                                                    shape = RoundedCornerShape(7.dp),
                                                                    color = Color(0xFF064E3B),
                                                                    border = BorderStroke(1.dp, Color(0xFF34D399).copy(alpha = 0.6f))
                                                                ) {
                                                                    Text(
                                                                        text = task.prize,
                                                                        fontSize = 10.sp,
                                                                        fontWeight = FontWeight.Bold,
                                                                        color = Color(0xFF6EE7B7),
                                                                        modifier = Modifier.padding(horizontal = 6.dp, vertical = 3.dp)
                                                                    )
                                                                }
                                                            }
                                                            Text(formatRelativeTime(task.createdAt), fontSize = 10.sp, color = Color(0xFF64748B))
                                                        }

                                                        Text(
                                                            text = "Hapus",
                                                            fontSize = 10.sp,
                                                            color = Color(0xFFFCA5A5),
                                                            modifier = Modifier.clickable {
                                                                tasks.remove(task)
                                                                persistTasks()
                                                            }
                                                        )
                                                    }

                                                    Spacer(Modifier.height(6.dp))
                                                    Text(task.title, color = Color.White, fontWeight = FontWeight.SemiBold, fontSize = 13.sp)

                                                    if (task.reportText.isNotBlank()) {
                                                        Spacer(Modifier.height(6.dp))
                                                        Surface(shape = RoundedCornerShape(8.dp), color = Color.Black.copy(alpha = 0.35f)) {
                                                            Text(
                                                                text = task.reportText,
                                                                color = Color(0xFFE2E8F0),
                                                                fontSize = 11.sp,
                                                                maxLines = 4,
                                                                overflow = TextOverflow.Ellipsis,
                                                                modifier = Modifier.padding(8.dp)
                                                            )
                                                        }
                                                    }

                                                    Spacer(Modifier.height(8.dp))
                                                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                                        Surface(
                                                            shape = RoundedCornerShape(8.dp),
                                                            color = p.accentColor.copy(alpha = 0.16f),
                                                            modifier = Modifier.clip(RoundedCornerShape(8.dp)).clickable {
                                                                selectedTab = task.staffIndex + 1
                                                            }
                                                        ) {
                                                            Text("Bilik", fontSize = 10.sp, color = p.accentColor, fontWeight = FontWeight.Bold, modifier = Modifier.padding(horizontal = 8.dp, vertical = 5.dp))
                                                        }

                                                        if (task.url.isNotBlank()) {
                                                            Surface(
                                                                shape = RoundedCornerShape(8.dp),
                                                                color = Color(0xFF1E293B),
                                                                modifier = Modifier.clip(RoundedCornerShape(8.dp)).clickable {
                                                                    selectedTab = bountyTabIdx
                                                                    bountySession.loadUri(task.url)
                                                                }
                                                            ) {
                                                                Text("🔗 Cek Bounty", fontSize = 10.sp, color = Color.White, modifier = Modifier.padding(horizontal = 8.dp, vertical = 5.dp))
                                                            }
                                                        }

                                                        if (task.reportText.isNotBlank()) {
                                                            Surface(
                                                                shape = RoundedCornerShape(8.dp),
                                                                color = UserAccent.copy(alpha = 0.18f),
                                                                modifier = Modifier.clip(RoundedCornerShape(8.dp)).clickable { relayTask = task }
                                                            ) {
                                                                Text("Estafet", fontSize = 10.sp, color = UserAccent, fontWeight = FontWeight.Bold, modifier = Modifier.padding(horizontal = 8.dp, vertical = 5.dp))
                                                            }

                                                            Surface(
                                                                shape = RoundedCornerShape(8.dp),
                                                                color = BountyAccent.copy(alpha = 0.18f),
                                                                modifier = Modifier.clip(RoundedCornerShape(8.dp)).clickable {
                                                                    clipboard.setText(AnnotatedString(task.reportText))
                                                                    selectedTab = bountyTabIdx
                                                                    scope.launch {
                                                                        delay(300)
                                                                        bannerText = onFillBounty(task.reportText).second
                                                                    }
                                                                }
                                                            ) {
                                                                Text("→ Tempel", fontSize = 10.sp, color = BountyAccent, fontWeight = FontWeight.Bold, modifier = Modifier.padding(horizontal = 8.dp, vertical = 5.dp))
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

                // Banner Notifikasi Melayang
                if (bannerText.isNotBlank()) {
                    Surface(
                        shape = RoundedCornerShape(12.dp),
                        color = GlassSurface.copy(alpha = 0.96f),
                        border = BorderStroke(1.dp, UserAccent.copy(alpha = 0.7f)),
                        modifier = Modifier
                            .align(Alignment.TopCenter)
                            .padding(horizontal = 14.dp, vertical = 10.dp)
                    ) {
                        Text(
                            text = bannerText,
                            fontSize = 12.sp,
                            color = Color.White,
                            modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp)
                        )
                    }
                }
            }
        }
    }
}
