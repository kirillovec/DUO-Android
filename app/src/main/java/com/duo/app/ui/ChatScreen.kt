package com.duo.app.ui

import java.io.IOException
import java.util.UUID
import android.graphics.BitmapFactory
import android.net.Uri
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.compose.foundation.Image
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
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.duo.app.data.DuoAnswer
import com.duo.app.data.DuoMessage
import com.duo.app.data.DuoMemory
import com.duo.app.data.DuoMood
import com.duo.app.data.DuoShoppingItem
import com.duo.app.data.DuoTask
import com.duo.app.data.DuoWish
import com.duo.app.data.LocalStore
import com.duo.app.data.QueuedOfflineException
import com.duo.app.data.SupabaseClient
import kotlinx.coroutines.launch

@Composable
internal fun ChatScreen(store: LocalStore) {
    var localMessages by remember { mutableStateOf(store.read("messages")) }
    var remoteMessages by remember { mutableStateOf<List<DuoMessage>>(emptyList()) }
    var draft by remember { mutableStateOf("") }
    var syncStatus by remember { mutableStateOf("") }
    var loading by remember { mutableStateOf(false) }
    val pairId = store.readText("supabase_pair_id")
    val userId = store.readText("supabase_user_id")
    val scope = rememberCoroutineScope()

    suspend fun activeToken(): String {
        val refresh = store.readText("supabase_refresh_token")
        if (refresh.isNotBlank()) {
            val session = SupabaseClient.refreshSession(refresh)
            session.accessToken?.let { store.writeText("supabase_access_token", it) }
            session.refreshToken?.let { store.writeText("supabase_refresh_token", it) }
            return session.accessToken ?: store.readText("supabase_access_token")
        }
        return store.readText("supabase_access_token")
    }

    suspend fun refreshMessages() {
        if (pairId.isBlank()) {
            syncStatus = "Сначала подключите второго участника."
            return
        }
        val token = activeToken()
        if (token.isBlank()) {
            syncStatus = "Войдите в аккаунт, чтобы открыть общий чат."
            return
        }
        remoteMessages = SupabaseClient.loadMessages(pairId, token)
        syncStatus = "Синхронизировано · ${remoteMessages.size} сообщений"
    }

    LaunchedEffect(pairId) {
        if (pairId.isNotBlank()) {
            runCatching { refreshMessages() }
                .onFailure { syncStatus = it.message ?: "Не удалось загрузить переписку." }
        }
    }

    Column(Modifier.fillMaxSize().padding(16.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text("Ваш личный чат", fontSize = 26.sp, fontWeight = FontWeight.Bold)
                Text(
                    if (pairId.isBlank()) "Локальный черновик — сообщения пока не отправляются второму человеку."
                    else "Общий чат пары. Обновляйте список, чтобы получить новые сообщения.",
                    color = muted, fontSize = 12.sp
                )
            }
            if (pairId.isNotBlank()) {
                IconButton(
                    onClick = {
                        scope.launch {
                            loading = true
                            runCatching { refreshMessages() }
                                .onFailure { syncStatus = it.message ?: "Ошибка синхронизации." }
                            loading = false
                        }
                    },
                    enabled = !loading
                ) { Icon(Icons.Rounded.Refresh, contentDescription = "Обновить чат") }
            }
        }
        if (syncStatus.isNotBlank()) Text(syncStatus, color = muted, fontSize = 11.sp)
        Spacer(Modifier.height(12.dp))
        if (remoteMessages.isEmpty() && localMessages.isEmpty()) {
            Box(Modifier.weight(1f).fillMaxWidth(), contentAlignment = Alignment.Center) {
                Text("Здесь начнётся ваша переписка.", color = muted)
            }
        } else {
            LazyColumn(
                Modifier.weight(1f).fillMaxWidth(),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                itemsIndexed(remoteMessages) { _, message ->
                    val mine = message.senderId == userId
                    Row(
                        Modifier.fillMaxWidth(),
                        horizontalArrangement = if (mine) Arrangement.End else Arrangement.Start
                    ) {
                        Surface(
                            color = if (mine) panel else Color(0xFF302A3A),
                            shape = RoundedCornerShape(18.dp)
                        ) {
                            Column(Modifier.padding(horizontal = 14.dp, vertical = 10.dp)) {
                                Text(message.body)
                                Text(if (mine) "Вы" else "Второй участник", color = muted, fontSize = 9.sp)
                            }
                        }
                    }
                }
                itemsIndexed(localMessages) { _, message ->
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
                        Surface(color = panel, shape = RoundedCornerShape(18.dp)) {
                            Column(Modifier.padding(horizontal = 14.dp, vertical = 10.dp)) {
                                Text(message)
                                Text("Сохранено на этом устройстве", color = muted, fontSize = 9.sp)
                            }
                        }
                    }
                }
            }
        }
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            OutlinedTextField(
                value = draft, onValueChange = { draft = it.take(1000) },
                modifier = Modifier.weight(1f), placeholder = { Text("Сообщение…") },
                keyboardOptions = KeyboardOptions(imeAction = ImeAction.Send),
                shape = RoundedCornerShape(18.dp)
            )
            IconButton(
                onClick = {
                    val value = draft.trim()
                    if (value.isNotEmpty()) {
                        if (pairId.isNotBlank() && userId.isNotBlank() && store.readText("supabase_access_token").isNotBlank()) {
                            scope.launch {
                                loading = true
                                try {
                                    val sent = SupabaseClient.sendMessage(pairId, userId, value, activeToken())
                                    remoteMessages = (remoteMessages + sent).distinctBy { it.id }.sortedBy { it.createdAt }
                                    draft = ""
                                    syncStatus = "Сообщение отправлено"
                                } catch (error: Exception) {
                                    if (error is QueuedOfflineException) {
                                        syncStatus = "Сообщение сохранено в защищённой очереди и отправится при восстановлении сети."
                                    } else {
                                        localMessages = localMessages + value
                                        store.write("messages", localMessages)
                                        syncStatus = "Нет связи с сервером. Сообщение сохранено локально."
                                    }
                                    draft = ""
                                } finally { loading = false }
                            }
                        } else {
                            localMessages = localMessages + value
                            store.write("messages", localMessages)
                            draft = ""
                        }
                    }
                },
                enabled = draft.isNotBlank() && !loading
            ) { Icon(Icons.Rounded.Send, contentDescription = "Отправить сообщение") }
        }
    }
}
