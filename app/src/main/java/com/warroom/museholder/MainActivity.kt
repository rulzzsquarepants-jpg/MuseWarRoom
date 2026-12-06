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
import android.util.Base64
import android.view.View
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import kotlinx.coroutines.*
import org.json.JSONArray
import org.json.JSONObject
import org.mozilla.geckoview.GeckoRuntime
import org.mozilla.geckoview.GeckoSession
import org.mozilla.geckoview.GeckoSessionSettings
import org.mozilla.geckoview.GeckoView
import org.mozilla.geckoview.WebExtension
import java.io.File

data class AttachmentItem(
    val type: String, // "image" atau "file"
    val name: String,
    val url: String = "",
    val localPath: String = ""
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

data class SavedWarRoomState(
    val messages: List<ChatItem> = emptyList(),
    val isTaskRunning: Boolean = false,
    val currentRound: Int = 1,
    val lastTriggerText: String = ""
)

private const val STATE_FILE_NAME = "warroom_state.json"

private fun saveWarRoomState(
    context: Context,
    messages: List<ChatItem>,
    isTaskRunning: Boolean,
    currentRound: Int,
    lastTriggerText: String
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
                })
            }
            arr.put(JSONObject().apply {
                put("sender", msg.sender)
                put("role", msg.role)
                put("text", msg.text)
                put("attachments", attArr)
            })
        }
        val root = JSONObject().apply {
            put("isTaskRunning", isTaskRunning)
            put("currentRound", currentRound)
            put("lastTriggerText", lastTriggerText)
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
                        localPath = a.optString("localPath", "")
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
        SavedWarRoomState(
            messages = list,
            isTaskRunning = root.optBoolean("isTaskRunning", false),
            currentRound = root.optInt("currentRound", 1),
            lastTriggerText = root.optString("lastTriggerText", "")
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

class MainActivity : ComponentActivity() {
    private lateinit var runtime: GeckoRuntime
    private val sessions = mutableListOf<GeckoSession>()
    private val ports = arrayOfNulls<WebExtension.Port>(3)
    private val pendingReplies = arrayOfNulls<CompletableDeferred<MuseReply>>(3)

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
            MaterialTheme(colorScheme = darkColorScheme()) {
                WarRoomApp(
                    sessions = sessions,
                    onSendToMuse = { index, prompt, anchor -> sendToMuse(index, prompt, anchor) }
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

    private fun attachBridge(session: GeckoSession, extension: WebExtension, index: Int) {
        session.webExtensionController.setMessageDelegate(
            extension,
            object : WebExtension.MessageDelegate {
                override fun onConnect(port: WebExtension.Port) {
                    ports[index] = port
                    port.setDelegate(object : WebExtension.PortDelegate {
                        override fun onPortMessage(message: Any, port: WebExtension.Port) {
                            val json = message as? JSONObject ?: return
                            if (json.optString("type") == "reply") {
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

                        override fun onDisconnect(port: WebExtension.Port) {
                            if (ports[index] == port) ports[index] = null
                        }
                    })
                }
            },
            "muse_bridge"
        )
    }

    private suspend fun sendToMuse(index: Int, prompt: String, anchor: String): MuseReply {
        var waited = 0
        while (ports[index] == null && waited < 30_000) {
            delay(500)
            waited += 500
        }

        val port = ports[index]
            ?: return MuseReply("[Belum terhubung. Buka tab ini dulu sampai halaman chat tampil]")

        val deferred = CompletableDeferred<MuseReply>()
        pendingReplies[index] = deferred

        val payload = JSONObject().apply {
            put("type", "send")
            put("text", prompt)
            put("anchor", anchor)
        }

        withContext(Dispatchers.Main) {
            port.postMessage(payload)
        }

        return withTimeoutOrNull(95_000L) { deferred.await() }
            ?: MuseReply("[Tidak merespons dalam 95 detik]")
    }
}

private fun determineSpeakingOrder(text: String, profiles: List<MuseProfile>): List<Int> {
    val lower = text.lowercase()
    val mentioned = profiles.indices
        .mapNotNull { idx ->
            val pos = lower.indexOf(profiles[idx].name.lowercase())
            if (pos >= 0) idx to pos else null
        }
        .sortedBy { it.second }
        .map { it.first }

    val remaining = profiles.indices.filterNot { it in mentioned }
    return mentioned + remaining
}

@Composable
fun WarRoomApp(
    sessions: List<GeckoSession>,
    onSendToMuse: suspend (Int, String, String) -> MuseReply
) {
    val context = LocalContext.current
    val initialState = remember { loadWarRoomState(context) }

    val profiles = remember {
        listOf(
            MuseProfile(
                name = "Albedo",
                role = "Eksekutor",
                directive = "Fokus pada eksekusi nyata, draf konten, dan detail teknis. Jika diminta membuat sesuatu, langsung tulis hasilnya di sini. Koreksi ide yang terlalu mengawang.",
                accentColor = Color(0xFFE08AFF),
                bubbleColor = Color(0xFF281D2E)
            ),
            MuseProfile(
                name = "Demiurge",
                role = "Strategi",
                directive = "Fokus pada strategi, nilai jual, dan celah risiko. Berani menyanggah atau mempertajam hasil rekan lain, lalu langsung berikan versi perbaikan atau kerangka strateginya.",
                accentColor = Color(0xFFFFB74D),
                bubbleColor = Color(0xFF2C2318)
            ),
            MuseProfile(
                name = "Sebastian",
                role = "Kualitas",
                directive = "Fokus pada sudut pandang pembeli/pengguna dan kerapian akhir. Uji kelemahan hasil dari Albedo atau Demiurge, lalu langsung tulis revisi atau rangkuman finalnya.",
                accentColor = Color(0xFF69F0AE),
                bubbleColor = Color(0xFF182922)
            )
        )
    }

    val tabs = listOf("War Room", "Albedo", "Demiurge", "Sebastian")
    var selectedTab by remember { mutableIntStateOf(0) }
    var relayMuseIndex by remember { mutableIntStateOf(0) }
    var commandInput by remember { mutableStateOf("") }
    var statusText by remember {
        mutableStateOf(
            if (initialState.isTaskRunning) "Melanjutkan tugas tertunda..."
            else "Siap menerima perintah"
        )
    }
    var isRunning by remember { mutableStateOf(initialState.isTaskRunning) }
    var currentRound by remember { mutableIntStateOf(initialState.currentRound) }
    var lastTrigger by remember { mutableStateOf(initialState.lastTriggerText) }
    val chatFeed = remember {
        mutableStateListOf<ChatItem>().apply { addAll(initialState.messages) }
    }
    val listState = rememberLazyListState()
    val scope = rememberCoroutineScope()
    var activeJob by remember { mutableStateOf<Job?>(null) }
    val clipboardManager = LocalClipboardManager.current

    val targetIndex = if (selectedTab in 1..3) selectedTab - 1 else relayMuseIndex
    val targetSession = sessions[targetIndex]

    LaunchedEffect(targetIndex) {
        sessions.forEachIndexed { idx, s ->
            s.setActive(idx == targetIndex)
        }
    }

    LaunchedEffect(chatFeed.size) {
        if (chatFeed.isNotEmpty()) {
            listState.animateScrollToItem(chatFeed.size - 1)
        }
    }

    fun persist(running: Boolean = isRunning, round: Int = currentRound, trigger: String = lastTrigger) {
        saveWarRoomState(
            context = context,
            messages = chatFeed.toList(),
            isTaskRunning = running,
            currentRound = round,
            lastTriggerText = trigger
        )
    }

    fun startContinuousDiscussion(startRound: Int, triggerText: String) {
        activeJob?.cancel()
        isRunning = true
        currentRound = startRound
        lastTrigger = triggerText
        persist(running = true, round = startRound, trigger = triggerText)

        activeJob = scope.launch {
            var round = startRound
            var latestText = triggerText

            while (isActive) {
                currentRound = round
                val order = determineSpeakingOrder(latestText, profiles)
                for (i in order) {
                    if (!isActive) break
                    val profile = profiles[i]
                    relayMuseIndex = i
                    statusText = "Ronde $round: ${profile.name} (${profile.role}) sedang merespons..."
                    delay(1000)

                    val recentHistory = chatFeed.takeLast(10)
                        .joinToString("\n\n") { msg ->
                            val attNote = if (msg.attachments.isNotEmpty()) {
                                "\n[Lampiran: ${msg.attachments.joinToString { it.name }}]"
                            } else ""
                            "${msg.sender}: ${msg.text}$attNote"
                        }

                    val anchor = "Tulis balasan atau hasil kerjamu langsung sebagai ${profile.name}:"
                    val prompt = buildString {
                        appendLine("[Grup Diskusi War Room]")
                        appendLine("Anggota: Commander (Pemimpin), Albedo (Eksekutor), Demiurge (Strategi), Sebastian (Kualitas).")
                        appendLine("Peranmu (${profile.name}): ${profile.directive}")
                        appendLine()
                        appendLine("Riwayat obrolan grup terbaru:")
                        appendLine(recentHistory)
                        appendLine("---")
                        appendLine("ATURAN WAJIB:")
                        appendLine("1. Dilarang hanya menjawab 'siap', 'saya sependapat', atau 'akan saya siapkan'.")
                        appendLine("2. Jika ada tugas/permintaan hasil (teks, foto, atau file), LANGSUNG buat dan kirimkan hasilnya di pesan ini agar rekan lain bisa langsung meninjaunya.")
                        appendLine("3. Tanggapi, kritik, atau sempurnakan langsung pesan/hasil dari rekan sebelumnya seperti diskusi tim sungguhan.")
                        append(anchor)
                    }

                    val reply = onSendToMuse(i, prompt, anchor)
                    if (!isActive) break

                    chatFeed.add(ChatItem(profile.name, profile.role, reply.text, reply.attachments))
                    latestText = reply.text
                    lastTrigger = reply.text
                    persist(running = true, round = round, trigger = reply.text)
                    delay(1500)
                }
                round++
            }
        }
    }

    LaunchedEffect(Unit) {
        if (initialState.isTaskRunning && chatFeed.isNotEmpty()) {
            val resumeTrigger = initialState.lastTriggerText.ifBlank { chatFeed.last().text }
            statusText = "Melanjutkan tugas dari Ronde ${initialState.currentRound}..."
            delay(2000)
            startContinuousDiscussion(
                startRound = initialState.currentRound,
                triggerText = resumeTrigger
            )
        }
    }

    Scaffold(
        modifier = Modifier
            .fillMaxSize()
            .statusBarsPadding()
            .navigationBarsPadding()
            .imePadding(),
        topBar = {
            TabRow(selectedTabIndex = selectedTab) {
                tabs.forEachIndexed { index, title ->
                    Tab(
                        selected = selectedTab == index,
                        onClick = { selectedTab = index },
                        text = { Text(title, maxLines = 1) }
                    )
                }
            }
        }
    ) { padding ->
        Box(modifier = Modifier.padding(padding).fillMaxSize()) {
            AndroidView(
                factory = { ctx ->
                    GeckoView(ctx).apply {
                        isFocusable = true
                        isFocusableInTouchMode = true
                        setSession(targetSession)
                    }
                },
                update = { view ->
                    if (view.session != targetSession) {
                        if (view.session != null) view.releaseSession()
                        view.setSession(targetSession)
                    }
                    val showWeb = selectedTab != 0
                    view.visibility = if (showWeb) View.VISIBLE else View.INVISIBLE
                    view.isFocusable = showWeb
                    view.isFocusableInTouchMode = showWeb
                    if (showWeb) view.requestFocus()
                },
                modifier = Modifier.fillMaxSize()
            )

            if (selectedTab == 0) {
                Surface(
                    modifier = Modifier.fillMaxSize(),
                    color = MaterialTheme.colorScheme.background
                ) {
                    Column(modifier = Modifier.fillMaxSize().padding(12.dp)) {
                        Row(
                            modifier = Modifier.fillMaxWidth().padding(bottom = 8.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            Text(
                                text = statusText,
                                style = MaterialTheme.typography.labelMedium,
                                color = MaterialTheme.colorScheme.primary,
                                modifier = Modifier.weight(1f)
                            )
                            if (!isRunning && chatFeed.isNotEmpty()) {
                                TextButton(
                                    onClick = {
                                        chatFeed.clear()
                                        File(context.filesDir, "attachments").deleteRecursively()
                                        currentRound = 1
                                        lastTrigger = ""
                                        statusText = "Riwayat dibersihkan. Siap menerima perintah"
                                        persist(running = false, round = 1, trigger = "")
                                    },
                                    contentPadding = PaddingValues(horizontal = 8.dp, vertical = 2.dp),
                                    modifier = Modifier.height(30.dp)
                                ) {
                                    Text(
                                        "Reset",
                                        style = MaterialTheme.typography.labelSmall,
                                        color = MaterialTheme.colorScheme.error
                                    )
                                }
                            }
                        }

                        LazyColumn(
                            state = listState,
                            modifier = Modifier.weight(1f),
                            verticalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            items(chatFeed) { msg ->
                                val isCommander = msg.sender == "Commander"
                                val profile = profiles.find { it.name == msg.sender }
                                val accentColor = if (isCommander) Color(0xFF82B1FF) else (profile?.accentColor ?: MaterialTheme.colorScheme.primary)
                                val bubbleColor = if (isCommander) Color(0xFF1D2C4D) else (profile?.bubbleColor ?: MaterialTheme.colorScheme.surfaceVariant)

                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = if (isCommander) Arrangement.End else Arrangement.Start
                                ) {
                                    Card(
                                        modifier = Modifier.fillMaxWidth(if (isCommander) 0.85f else 0.94f),
                                        shape = RoundedCornerShape(
                                            topStart = 14.dp,
                                            topEnd = 14.dp,
                                            bottomStart = if (isCommander) 14.dp else 4.dp,
                                            bottomEnd = if (isCommander) 4.dp else 14.dp
                                        ),
                                        colors = CardDefaults.cardColors(containerColor = bubbleColor),
                                        border = BorderStroke(1.dp, accentColor.copy(alpha = 0.45f))
                                    ) {
                                        Column(modifier = Modifier.padding(12.dp)) {
                                            Row(
                                                modifier = Modifier.fillMaxWidth(),
                                                horizontalArrangement = Arrangement.SpaceBetween,
                                                verticalAlignment = Alignment.CenterVertically
                                            ) {
                                                Text(
                                                    text = if (msg.role.isNotEmpty()) "${msg.sender} • ${msg.role}" else msg.sender,
                                                    style = MaterialTheme.typography.labelMedium,
                                                    fontWeight = FontWeight.Bold,
                                                    color = accentColor
                                                )
                                                if (!isCommander) {
                                                    TextButton(
                                                        onClick = {
                                                            clipboardManager.setText(AnnotatedString(msg.text))
                                                            statusText = "Pesan ${msg.sender} disalin ke clipboard"
                                                        },
                                                        contentPadding = PaddingValues(horizontal = 6.dp, vertical = 0.dp),
                                                        modifier = Modifier.height(24.dp)
                                                    ) {
                                                        Text(
                                                            "Salin",
                                                            style = MaterialTheme.typography.labelSmall,
                                                            color = accentColor
                                                        )
                                                    }
                                                }
                                            }
                                            Spacer(Modifier.height(4.dp))
                                            Text(
                                                text = msg.text,
                                                style = MaterialTheme.typography.bodyMedium,
                                                color = Color(0xFFF2F2F2)
                                            )

                                            // Tampilkan foto & file lampiran yang dikirim Muse
                                            if (msg.attachments.isNotEmpty()) {
                                                Spacer(Modifier.height(8.dp))
                                                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                                                    msg.attachments.forEach { att ->
                                                        if (att.type == "image" && att.localPath.isNotEmpty()) {
                                                            val bitmap = remember(att.localPath) {
                                                                BitmapFactory.decodeFile(att.localPath)?.asImageBitmap()
                                                            }
                                                            if (bitmap != null) {
                                                                Image(
                                                                    bitmap = bitmap,
                                                                    contentDescription = att.name,
                                                                    contentScale = ContentScale.Fit,
                                                                    modifier = Modifier
                                                                        .fillMaxWidth()
                                                                        .heightIn(max = 260.dp)
                                                                        .clip(RoundedCornerShape(10.dp))
                                                                )
                                                            }
                                                        }

                                                        Surface(
                                                            shape = RoundedCornerShape(8.dp),
                                                            color = Color.Black.copy(alpha = 0.28f),
                                                            border = BorderStroke(1.dp, accentColor.copy(alpha = 0.35f)),
                                                            modifier = Modifier.fillMaxWidth()
                                                        ) {
                                                            Row(
                                                                modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp),
                                                                verticalAlignment = Alignment.CenterVertically,
                                                                horizontalArrangement = Arrangement.SpaceBetween
                                                            ) {
                                                                Text(
                                                                    text = if (att.type == "image") "Foto: ${att.name}" else "File: ${att.name}",
                                                                    style = MaterialTheme.typography.labelSmall,
                                                                    color = Color.White,
                                                                    modifier = Modifier.weight(1f)
                                                                )
                                                                Spacer(Modifier.width(8.dp))
                                                                if (att.localPath.isNotEmpty()) {
                                                                    TextButton(
                                                                        onClick = {
                                                                            statusText = exportLocalFileToDownloads(context, att.localPath, att.name)
                                                                        },
                                                                        contentPadding = PaddingValues(horizontal = 8.dp, vertical = 0.dp),
                                                                        modifier = Modifier.height(26.dp)
                                                                    ) {
                                                                        Text("Simpan", style = MaterialTheme.typography.labelSmall, color = accentColor)
                                                                    }
                                                                } else if (att.url.isNotEmpty()) {
                                                                    TextButton(
                                                                        onClick = {
                                                                            try {
                                                                                val intent = Intent(Intent.ACTION_VIEW, Uri.parse(att.url))
                                                                                context.startActivity(intent)
                                                                            } catch (_: Exception) {
                                                                                statusText = "Tidak bisa membuka tautan file"
                                                                            }
                                                                        },
                                                                        contentPadding = PaddingValues(horizontal = 8.dp, vertical = 0.dp),
                                                                        modifier = Modifier.height(26.dp)
                                                                    ) {
                                                                        Text("Buka", style = MaterialTheme.typography.labelSmall, color = accentColor)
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

                        Row(
                            modifier = Modifier.fillMaxWidth().padding(top = 8.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            OutlinedTextField(
                                value = commandInput,
                                onValueChange = { commandInput = it },
                                placeholder = { Text("Kirim perintah ke War Room...") },
                                enabled = !isRunning,
                                modifier = Modifier.weight(1f)
                            )
                            Spacer(Modifier.width(8.dp))
                            if (isRunning) {
                                Button(
                                    onClick = {
                                        activeJob?.cancel()
                                        isRunning = false
                                        statusText = "Diskusi dihentikan oleh Commander"
                                        persist(running = false)
                                    },
                                    colors = ButtonDefaults.buttonColors(
                                        containerColor = MaterialTheme.colorScheme.error
                                    )
                                ) {
                                    Text("Stop")
                                }
                            } else {
                                Button(onClick = {
                                    val order = commandInput.trim()
                                    if (order.isNotEmpty()) {
                                        commandInput = ""
                                        chatFeed.add(ChatItem("Commander", "Pemimpin", order))
                                        startContinuousDiscussion(startRound = 1, triggerText = order)
                                    }
                                }) {
                                    Text("Kirim")
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}
