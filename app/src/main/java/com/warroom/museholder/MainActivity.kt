package com.warroom.museholder

import android.os.Bundle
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
import org.mozilla.geckoview.GeckoRuntime
import org.mozilla.geckoview.GeckoSession
import org.mozilla.geckoview.GeckoSessionSettings
import org.mozilla.geckoview.GeckoView

data class ChatItem(val sender: String, val text: String)

class MainActivity : ComponentActivity() {
    private lateinit var runtime: GeckoRuntime
    private val sessions = mutableListOf<GeckoSession>()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        runtime = GeckoRuntime.create(this)

        // Buat 3 container terpisah untuk 3 akun Muse AI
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

        setContent {
            MaterialTheme(colorScheme = darkColorScheme()) {
                WarRoomApp(sessions)
            }
        }
    }
}

@Composable
fun WarRoomApp(sessions: List<GeckoSession>) {
    var selectedTab by remember { mutableIntStateOf(0) }
    val tabs = listOf("War Room", "Muse 1", "Muse 2", "Muse 3")
    var commandInput by remember { mutableStateOf("") }
    val chatFeed = remember { mutableStateListOf<ChatItem>() }

    Scaffold(
        topBar = {
            TabRow(selectedTabIndex = selectedTab) {
                tabs.forEachIndexed { index, title ->
                    Tab(
                        selected = selectedTab == index,
                        onClick = { selectedTab = index },
                        text = { Text(title) }
                    )
                }
            }
        }
    ) { padding ->
        Box(modifier = Modifier.padding(padding).fillMaxSize()) {
            if (selectedTab == 0) {
                // Layar War Room (Commander)
                Column(modifier = Modifier.fillMaxSize().padding(12.dp)) {
                    LazyColumn(modifier = Modifier.weight(1f)) {
                        items(chatFeed) { msg ->
                            Card(modifier = Modifier.fillMaxWidth().padding(vertical = 4.dp)) {
                                Column(modifier = Modifier.padding(10.dp)) {
                                    Text(msg.sender, style = MaterialTheme.typography.labelMedium)
                                    Text(msg.text, style = MaterialTheme.typography.bodyMedium)
                                }
                            }
                        }
                    }
                    Row(modifier = Modifier.fillMaxWidth().padding(top = 8.dp)) {
                        OutlinedTextField(
                            value = commandInput,
                            onValueChange = { commandInput = it },
                            placeholder = { Text("Kirim perintah ke 3 Muse...") },
                            modifier = Modifier.weight(1f)
                        )
                        Spacer(Modifier.width(8.dp))
                        Button(onClick = {
                            if (commandInput.isNotBlank()) {
                                chatFeed.add(ChatItem("Commander", commandInput))
                                commandInput = ""
                            }
                        }) {
                            Text("Kirim")
                        }
                    }
                }
            } else {
                // Layar Login masing-masing akun Muse (Tab 1, 2, 3)
                val currentSession = sessions[selectedTab - 1]
                AndroidView(
                    factory = { ctx ->
                        GeckoView(ctx).apply { setSession(currentSession) }
                    },
                    update = { view ->
                        if (view.session != currentSession) {
                            view.setSession(currentSession)
                        }
                    },
                    modifier = Modifier.fillMaxSize()
                )
            }
        }
    }
}
