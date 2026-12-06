package com.duo.app.ui

import java.io.IOException
import java.util.UUID
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.foundation.Image
import androidx.activity.result.contract.ActivityResultContracts
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.compose.rememberLauncherForActivityResult
import android.net.Uri
import android.graphics.BitmapFactory
import android.content.Context
import android.content.Intent
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import org.json.JSONArray
import org.json.JSONObject
import com.duo.app.data.DuoMessage
import com.duo.app.data.DuoMemory
import com.duo.app.data.DuoTask
import com.duo.app.data.DuoWish
import com.duo.app.data.DuoMood
import com.duo.app.data.DuoAnswer
import com.duo.app.data.DuoShoppingItem
import com.duo.app.data.LocalStore
import com.duo.app.data.SupabaseClient
import kotlinx.coroutines.launch

private enum class Tab(val title: String) {
    HOME("Главная"), CHAT("Чат"), MEMORIES("Наш мир"),
    PLANS("Наша жизнь"), CLOSER("Ближе")
}

@Composable
fun DuoApp() {
    var selected by remember { mutableStateOf(Tab.HOME) }
    var showPairing by remember { mutableStateOf(false) }
    var showSettings by remember { mutableStateOf(false) }
    val context = LocalContext.current
    val store = remember { LocalStore(context) }

    if (showPairing) {
        PairingScreen(store = store, onBack = { showPairing = false })
        return
    }
    if (showSettings) {
        SettingsScreen(store, onBack = { showSettings = false })
        return
    }

    Scaffold(
        containerColor = MaterialTheme.colorScheme.background,
        bottomBar = {
            NavigationBar(containerColor = Color(0xFF17141E)) {
                val icons = listOf(Icons.Rounded.Home, Icons.Rounded.ChatBubble,
                    Icons.Rounded.PhotoLibrary, Icons.Rounded.CalendarMonth, Icons.Rounded.Favorite)
                Tab.values().forEachIndexed { index, tab ->
                    NavigationBarItem(
                        selected = selected == tab,
                        onClick = { selected = tab },
                        icon = { Icon(icons[index], contentDescription = tab.title) },
                        label = { Text(tab.title, fontSize = 10.sp) }
                    )
                }
            }
        }
    ) { padding ->
        Column(Modifier.fillMaxSize().padding(padding)) {
            when (selected) {
                Tab.HOME -> HomeScreen(
                    onPair = { showPairing = true },
                    onSettings = { showSettings = true },
                    pairConnected = store.readText("supabase_pair_id").isNotBlank(),
                    messages = store.read("messages").size,
                    memories = store.read("memories").size,
                    tasks = store.read("tasks").size,
                    shopping = store.read("shopping").size
                )
                Tab.CHAT -> ChatScreen(store)
                Tab.MEMORIES -> MemoriesScreen(store)
                Tab.PLANS -> PlansScreen(store)
                Tab.CLOSER -> CloserScreen(store)
            }
        }
    }
}
