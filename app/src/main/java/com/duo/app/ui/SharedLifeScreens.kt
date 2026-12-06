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
import com.duo.app.data.SupabaseClient
import com.duo.app.data.QueuedOfflineException
import kotlinx.coroutines.launch

@Composable
internal fun PlansScreen(store: LocalStore) {
    var section by remember { mutableStateOf("tasks") }
    Column(Modifier.fillMaxSize()) {
        Column(
            Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 8.dp),
            verticalArrangement = Arrangement.spacedBy(4.dp)
        ) {
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                FilterChip(selected = section == "tasks", onClick = { section = "tasks" }, label = { Text("Задачи") })
                FilterChip(selected = section == "shopping", onClick = { section = "shopping" }, label = { Text("Покупки") })
            }
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                FilterChip(selected = section == "calendar", onClick = { section = "calendar" }, label = { Text("Календарь") })
                FilterChip(selected = section == "budget", onClick = { section = "budget" }, label = { Text("Бюджет") })
            }
        }
        when (section) {
            "tasks" -> TasksScreen(store, Modifier.weight(1f))
            "shopping" -> ShoppingScreen(store, Modifier.weight(1f))
            "calendar" -> CalendarScreen(store, Modifier.weight(1f))
            else -> BudgetScreen(store, Modifier.weight(1f))
        }
    }
}

@Composable
internal fun ShoppingScreen(store: LocalStore, modifier: Modifier = Modifier) {
    var localItems by remember { mutableStateOf(store.read("shopping")) }
    var remoteItems by remember { mutableStateOf<List<DuoShoppingItem>>(emptyList()) }
    var draft by remember { mutableStateOf("") }
    var status by remember { mutableStateOf("") }
    var loading by remember { mutableStateOf(false) }
    var deleteItemId by remember { mutableStateOf<String?>(null) }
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

    suspend fun refreshItems() {
        val token = activeToken()
        if (pairId.isBlank() || token.isBlank()) return
        remoteItems = SupabaseClient.loadShoppingItems(pairId, token)
        status = "Обновлено · ${remoteItems.size} покупок"
    }

    LaunchedEffect(pairId) {
        if (pairId.isNotBlank()) {
            runCatching { refreshItems() }
                .onFailure { status = it.message ?: "Не удалось загрузить покупки." }
        }
    }

    Column(modifier.fillMaxSize().padding(20.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text("Список покупок", fontSize = 25.sp, fontWeight = FontWeight.Bold)
                Text(if (pairId.isBlank()) "Локальный список." else "Общий список вашей пары.", color = muted, fontSize = 12.sp)
            }
            if (pairId.isNotBlank()) {
                IconButton(onClick = {
                    scope.launch {
                        loading = true
                        runCatching { refreshItems() }
                            .onFailure { status = it.message ?: "Ошибка синхронизации." }
                        loading = false
                    }
                }, enabled = !loading) { Icon(Icons.Rounded.Refresh, contentDescription = "Обновить") }
            }
        }
        if (status.isNotBlank()) Text(status, color = muted, fontSize = 11.sp)
        Spacer(Modifier.height(12.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
            OutlinedTextField(
                draft, { draft = it.take(160) },
                modifier = Modifier.weight(1f),
                label = { Text("Что купить?") },
                shape = RoundedCornerShape(16.dp)
            )
            IconButton(
                onClick = {
                    val value = draft.trim()
                    if (value.isNotEmpty()) {
                        if (pairId.isNotBlank() && userId.isNotBlank() && store.readText("supabase_access_token").isNotBlank()) {
                            scope.launch {
                                loading = true
                                try {
                                    val item = SupabaseClient.createShoppingItem(pairId, userId, value, activeToken())
                                    remoteItems = remoteItems + item
                                    status = "Добавлено в общий список."
                                } catch (error: Exception) {
                                    if (error is QueuedOfflineException) {
                                        status = "Покупка сохранена в защищённой очереди."
                                    } else {
                                        localItems = localItems + value
                                        store.write("shopping", localItems)
                                        status = "Нет связи. Покупка сохранена локально."
                                    }
                                } finally {
                                    draft = ""
                                    loading = false
                                }
                            }
                        } else {
                            localItems = localItems + value
                            store.write("shopping", localItems)
                            draft = ""
                        }
                    }
                },
                enabled = draft.isNotBlank() && !loading
            ) { Icon(Icons.Rounded.AddCircle, contentDescription = "Добавить покупку") }
        }
        Spacer(Modifier.height(12.dp))
        LazyColumn(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            itemsIndexed(remoteItems) { index, item ->
                Card(colors = CardDefaults.cardColors(containerColor = panel), shape = RoundedCornerShape(16.dp)) {
                    Row(Modifier.fillMaxWidth().padding(start = 14.dp), verticalAlignment = Alignment.CenterVertically) {
                        Column(Modifier.weight(1f)) {
                            Text(item.title)
                            Text(if (item.bought) "Куплено" else "Общая покупка", color = muted, fontSize = 10.sp)
                        }
                        if (!item.bought) {
                            IconButton(onClick = {
                                scope.launch {
                                    loading = true
                                    try {
                                        SupabaseClient.setShoppingBought(item.id, true, activeToken())
                                        remoteItems = remoteItems.toMutableList().also { it[index] = item.copy(bought = true) }
                                        status = "Отмечено как купленное."
                                    } catch (error: Exception) {
                                        status = error.message ?: "Не удалось обновить покупку."
                                    } finally { loading = false }
                                }
                            }, enabled = !loading) {
                                Icon(Icons.Rounded.CheckCircle, contentDescription = "Отметить купленным")
                            }
                        }
                        IconButton(onClick = { deleteItemId = item.id }, enabled = !loading) {
                            Icon(Icons.Rounded.Delete, contentDescription = "Удалить покупку")
                        }
                    }
                }
            }
            itemsIndexed(localItems) { index, item ->
                Card(colors = CardDefaults.cardColors(containerColor = panel), shape = RoundedCornerShape(16.dp)) {
                    Row(Modifier.fillMaxWidth().padding(start = 14.dp), verticalAlignment = Alignment.CenterVertically) {
                        Column(Modifier.weight(1f)) {
                            Text(item)
                            Text("Только на этом устройстве", color = muted, fontSize = 10.sp)
                        }
                        IconButton(onClick = {
                            localItems = localItems.filterIndexed { i, _ -> i != index }
                            store.write("shopping", localItems)
                        }) { Icon(Icons.Rounded.CheckCircle, contentDescription = "Убрать покупку") }
                    }
                }
            }
        }
    }
    deleteItemId?.let { itemId ->
        ConfirmDeleteDialog(
            title = "Удалить покупку?",
            message = "Покупка будет удалена у обоих участников пары.",
            onDismiss = { deleteItemId = null },
            onConfirm = {
                deleteItemId = null
                scope.launch {
                    loading = true
                    try {
                        SupabaseClient.deleteShoppingItem(itemId, activeToken())
                        remoteItems = remoteItems.filterNot { it.id == itemId }
                        status = "Покупка удалена."
                    } catch (error: Exception) {
                        if (error is QueuedOfflineException) {
                            remoteItems = remoteItems.filterNot { it.id == itemId }
                            status = "Удаление покупки сохранено в защищённой очереди."
                        } else status = error.message ?: "Не удалось удалить покупку."
                    } finally { loading = false }
                }
            }
        )
    }
}

@Composable
internal fun TasksScreen(store: LocalStore, modifier: Modifier = Modifier) {
    var localTasks by remember { mutableStateOf(store.read("tasks")) }
    var remoteTasks by remember { mutableStateOf<List<DuoTask>>(emptyList()) }
    var draft by remember { mutableStateOf("") }
    var status by remember { mutableStateOf("") }
    var loading by remember { mutableStateOf(false) }
    var deleteTaskId by remember { mutableStateOf<String?>(null) }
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

    suspend fun refreshTasks() {
        val token = activeToken()
        if (pairId.isBlank() || token.isBlank()) return
        remoteTasks = SupabaseClient.loadTasks(pairId, token)
        status = "Обновлено · ${remoteTasks.size} дел"
    }

    LaunchedEffect(pairId) {
        if (pairId.isNotBlank()) {
            runCatching { refreshTasks() }
                .onFailure { status = it.message ?: "Не удалось загрузить список дел." }
        }
    }

    Column(modifier.fillMaxSize().padding(20.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text("Наша жизнь", fontSize = 28.sp, fontWeight = FontWeight.Bold)
                Text(
                    if (pairId.isBlank()) "Список дел на этом устройстве."
                    else "Общие задачи вашей пары.",
                    color = muted, fontSize = 12.sp
                )
            }
            if (pairId.isNotBlank()) {
                IconButton(onClick = {
                    scope.launch {
                        loading = true
                        runCatching { refreshTasks() }
                            .onFailure { status = it.message ?: "Ошибка синхронизации." }
                        loading = false
                    }
                }, enabled = !loading) { Icon(Icons.Rounded.Refresh, contentDescription = "Обновить") }
            }
        }
        if (status.isNotBlank()) Text(status, color = muted, fontSize = 11.sp)
        Spacer(Modifier.height(12.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
            OutlinedTextField(
                draft, { draft = it.take(200) },
                modifier = Modifier.weight(1f),
                label = { Text("Добавить дело") },
                shape = RoundedCornerShape(16.dp)
            )
            IconButton(
                onClick = {
                    val value = draft.trim()
                    if (value.isNotEmpty()) {
                        if (pairId.isNotBlank() && userId.isNotBlank() && store.readText("supabase_access_token").isNotBlank()) {
                            scope.launch {
                                loading = true
                                try {
                                    val task = SupabaseClient.createTask(pairId, userId, value, activeToken())
                                    remoteTasks = remoteTasks + task
                                    status = "Задача добавлена в общее пространство."
                                } catch (error: Exception) {
                                    if (error is QueuedOfflineException) {
                                        status = "Задача сохранена в защищённой очереди."
                                    } else {
                                        localTasks = localTasks + value
                                        store.write("tasks", localTasks)
                                        status = "Нет связи. Дело сохранено локально."
                                    }
                                } finally {
                                    draft = ""
                                    loading = false
                                }
                            }
                        } else {
                            localTasks = localTasks + value
                            store.write("tasks", localTasks)
                            draft = ""
                        }
                    }
                },
                enabled = draft.isNotBlank() && !loading
            ) { Icon(Icons.Rounded.AddCircle, contentDescription = "Добавить") }
        }
        Spacer(Modifier.height(12.dp))
        if (remoteTasks.isEmpty() && localTasks.isEmpty()) Text("Добавьте первое совместное дело.", color = muted)
        LazyColumn(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            itemsIndexed(remoteTasks) { index, task ->
                Card(colors = CardDefaults.cardColors(containerColor = panel), shape = RoundedCornerShape(16.dp)) {
                    Row(Modifier.fillMaxWidth().padding(start = 14.dp), verticalAlignment = Alignment.CenterVertically) {
                        Column(Modifier.weight(1f)) {
                            Text(task.title)
                            Text(if (task.done) "Выполнено" else "Общая задача", color = muted, fontSize = 10.sp)
                        }
                        if (!task.done) {
                            IconButton(onClick = {
                                scope.launch {
                                    loading = true
                                    try {
                                        SupabaseClient.setTaskDone(task.id, true, activeToken())
                                        remoteTasks = remoteTasks.toMutableList().also { it[index] = task.copy(done = true) }
                                        status = "Задача отмечена выполненной."
                                    } catch (error: Exception) {
                                        status = error.message ?: "Не удалось обновить задачу."
                                    } finally { loading = false }
                                }
                            }, enabled = !loading) {
                                Icon(Icons.Rounded.CheckCircle, contentDescription = "Отметить выполненным")
                            }
                        }
                        IconButton(onClick = { deleteTaskId = task.id }, enabled = !loading) {
                            Icon(Icons.Rounded.Delete, contentDescription = "Удалить задачу")
                        }
                    }
                }
            }
            itemsIndexed(localTasks) { index, task ->
                Card(colors = CardDefaults.cardColors(containerColor = panel), shape = RoundedCornerShape(16.dp)) {
                    Row(Modifier.fillMaxWidth().padding(start = 14.dp), verticalAlignment = Alignment.CenterVertically) {
                        Column(Modifier.weight(1f)) {
                            Text(task)
                            Text("Только на этом устройстве", color = muted, fontSize = 10.sp)
                        }
                        IconButton(onClick = {
                            localTasks = localTasks.filterIndexed { i, _ -> i != index }
                            store.write("tasks", localTasks)
                        }) { Icon(Icons.Rounded.CheckCircle, contentDescription = "Убрать выполненное дело") }
                    }
                }
            }
        }
        Text("Календарь, покупки и бюджет — следующие разделы для синхронизации.", color = muted, fontSize = 12.sp)
    }
    deleteTaskId?.let { taskId ->
        ConfirmDeleteDialog(
            title = "Удалить задачу?",
            message = "Задача будет удалена у обоих участников пары.",
            onDismiss = { deleteTaskId = null },
            onConfirm = {
                deleteTaskId = null
                scope.launch {
                    loading = true
                    try {
                        SupabaseClient.deleteTask(taskId, activeToken())
                        remoteTasks = remoteTasks.filterNot { it.id == taskId }
                        status = "Задача удалена."
                    } catch (error: Exception) {
                        if (error is QueuedOfflineException) {
                            remoteTasks = remoteTasks.filterNot { it.id == taskId }
                            status = "Удаление задачи сохранено в защищённой очереди."
                        } else status = error.message ?: "Не удалось удалить задачу."
                    } finally { loading = false }
                }
            }
        )
    }
}
