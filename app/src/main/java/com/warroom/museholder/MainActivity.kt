package com.warroom.museholder

import android.os.Bundle
import android.view.View
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import kotlinx.coroutines.*
import org.json.JSONObject
import org.mozilla.geckoview.GeckoRuntime
import org.mozilla.geckoview.GeckoSession
import org.mozilla.geckoview.GeckoSessionSettings
import org.mozilla.geckoview.GeckoView
import org.mozilla.geckoview.WebExtension

data class ChatItem(val sender: String, val text: String)

class MainActivity : ComponentActivity() {
    private lateinit var runtime: GeckoRuntime
    private val sessions = mutableListOf<GeckoSession>()
    private val ports = arrayOfNulls<WebExtension.Port>(3)
    private val pendingReplies = arrayOfNulls<CompletableDeferred<String>>(3)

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
                                pendingReplies[index]?.complete(text)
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

    private suspend fun sendToMuse(index: Int, prompt: String, anchor: String): String {
        val port = ports[index]
            ?: return "[Belum terhubung. Buka tab ini dulu sampai halaman chat tampil]"

        val deferred = CompletableDeferred<String>()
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
            ?: "[Tidak merespons dalam 95 detik]"
    }
}

@Composable
fun WarRoomApp(
    sessions: List<GeckoSession>,
    onSendToMuse: suspend (Int, String, String) -> String
) {
    val museNames = listOf("Albedo", "Demiurge", "Sebastian")
    val tabs = listOf("War Room", "Albedo", "Demiurge", "Sebastian")

    var selectedTab by remember { mutableIntStateOf(0) }
    var relayMuseIndex by remember { mutableIntStateOf(0) }
    var commandInput by remember { mutableStateOf("") }
    var statusText by remember { mutableStateOf("Siap menerima perintah") }
    var isRunning by remember { mutableStateOf(false) }
    val chatFeed = remember { mutableStateListOf<ChatItem>() }
    val scope = rememberCoroutineScope()
    var activeJob by remember { mutableStateOf<Job?>(null) }

    val targetIndex = if (selectedTab in 1..3) selectedTab - 1 else relayMuseIndex
    val targetSession = sessions[targetIndex]

    LaunchedEffect(targetIndex) {
        sessions.forEachIndexed { idx, s ->
            s.setActive(idx == targetIndex)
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
                        Text(
                            text = statusText,
                            style = MaterialTheme.typography.labelMedium,
                            color = MaterialTheme.colorScheme.primary,
                            modifier = Modifier.padding(bottom = 8.dp)
                        )
                        LazyColumn(modifier = Modifier.weight(1f)) {
                            items(chatFeed) { msg ->
                                Card(modifier = Modifier.fillMaxWidth().padding(vertical = 4.dp)) {
                                    Column(modifier = Modifier.padding(10.dp)) {
                                        Text(
                                            msg.sender,
                                            style = MaterialTheme.typography.labelMedium,
                                            color = MaterialTheme.colorScheme.primary
                                        )
                                        Spacer(Modifier.height(2.dp))
                                        Text(msg.text, style = MaterialTheme.typography.bodyMedium)
                                    }
                                }
                            }
                        }
                        Row(modifier = Modifier.fillMaxWidth().padding(top = 8.dp)) {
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
                                        chatFeed.add(ChatItem("Commander", order))
                                        isRunning = true
                                        activeJob = scope.launch {
                                            val rounds = 2
                                            for (round in 1..rounds) {
                                                for (i in 0..2) {
                                                    val name = museNames[i]
                                                    relayMuseIndex = i
                                                    statusText = "Ronde $round: Menunggu $name menjawab..."
                                                    delay(900)

                                                    // Ambil 6 pesan terakhir agar mereka membaca seluruh konteks grup
                                                    val recentHistory = chatFeed.takeLast(6)
                                                        .joinToString("\n") { "${it.sender}: ${it.text}" }

                                                    val anchor = "Balas langsung sebagai $name:"
                                                    val prompt = buildString {
                                                        appendLine("[Ruang Obrolan Grup War Room]")
                                                        appendLine(recentHistory)
                                                        appendLine("---")
                                                        appendLine("Baca percakapan grup di atas. Tanggapi Commander atau rekanmu secara natural dan singkat.")
                                                        append(anchor)
                                                    }

                                                    val reply = onSendToMuse(i, prompt, anchor)
                                                    chatFeed.add(ChatItem(name, reply))
                                                    delay(1500)
                                                }
                                            }
                                            isRunning = false
                                            statusText = "Diskusi selesai ($rounds ronde)"
                                        }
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
