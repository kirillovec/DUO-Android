package com.duo.app.ui

import java.io.IOException
import java.io.ByteArrayOutputStream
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
internal fun MemoriesScreen(store: LocalStore) {
    var localItems by remember { mutableStateOf(store.read("memories")) }
    var remoteItems by remember { mutableStateOf<List<DuoMemory>>(emptyList()) }
    var photoBitmaps by remember { mutableStateOf<Map<String, ImageBitmap>>(emptyMap()) }
    var title by remember { mutableStateOf("") }
    var status by remember { mutableStateOf("") }
    var loading by remember { mutableStateOf(false) }
    val pairId = store.readText("supabase_pair_id")
    val userId = store.readText("supabase_user_id")
    val context = LocalContext.current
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

    suspend fun refreshMemories() {
        val token = activeToken()
        if (pairId.isBlank() || token.isBlank()) return
        val loaded = SupabaseClient.loadMemories(pairId, token)
        remoteItems = loaded
        val images = mutableMapOf<String, ImageBitmap>()
        loaded.forEach { memory ->
            memory.mediaPath?.let { path ->
                runCatching {
                    val bytes = SupabaseClient.downloadMemoryPhoto(path, token)
                    val options = BitmapFactory.Options().apply { inSampleSize = 3 }
                    BitmapFactory.decodeByteArray(bytes, 0, bytes.size, options)?.asImageBitmap()
                }.getOrNull()?.let { images[memory.id] = it }
            }
        }
        photoBitmaps = images
        status = "Обновлено · ${loaded.size} воспоминаний"
    }

    val photoPicker = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.PickVisualMedia()
    ) { uri: Uri? ->
        if (uri != null) {
            scope.launch {
                loading = true
                try {
                    if (pairId.isBlank() || userId.isBlank()) throw IOException("Сначала подключите второго участника.")
                    val bytes = context.contentResolver.openInputStream(uri)?.use { input ->
                        ByteArrayOutputStream().use { output ->
                            val buffer = ByteArray(16 * 1024)
                            var total = 0
                            while (true) {
                                val count = input.read(buffer)
                                if (count < 0) break
                                total += count
                                if (total > 20 * 1024 * 1024) {
                                    throw IOException("Фото больше 20 МБ.")
                                }
                                output.write(buffer, 0, count)
                            }
                            output.toByteArray()
                        }
                    } ?: throw IOException("Не удалось прочитать выбранное фото.")
                    val mime = context.contentResolver.getType(uri) ?: "image/jpeg"
                    val extension = when (mime) {
                        "image/png" -> "png"
                        "image/webp" -> "webp"
                        "image/heic" -> "heic"
                        else -> "jpg"
                    }
                    val token = activeToken()
                    val upload = SupabaseClient.uploadMemoryPhoto(
                        pairId, userId, "${UUID.randomUUID()}.$extension", mime, bytes, token
                    )
                    val memory = SupabaseClient.createMemory(
                        pairId, userId, title.trim().ifBlank { "Фото" }, token, upload.path
                    )
                    remoteItems = remoteItems + memory
                    val options = BitmapFactory.Options().apply { inSampleSize = 3 }
                    BitmapFactory.decodeByteArray(bytes, 0, bytes.size, options)?.asImageBitmap()?.let { bitmap ->
                        photoBitmaps = photoBitmaps + (memory.id to bitmap)
                    }
                    title = ""
                    status = if (upload.queued) {
                        "Фото сохранено в защищённой очереди и загрузится после восстановления сети."
                    } else {
                        "Фото загружено в закрытое хранилище пары."
                    }
                } catch (error: Exception) {
                    status = error.message ?: "Не удалось загрузить фото."
                } finally { loading = false }
            }
        }
    }

    LaunchedEffect(pairId) {
        if (pairId.isNotBlank()) {
            runCatching { refreshMemories() }
                .onFailure { status = it.message ?: "Не удалось загрузить воспоминания." }
        }
    }

    Column(Modifier.fillMaxSize().padding(20.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text("Наш мир", fontSize = 28.sp, fontWeight = FontWeight.Bold)
                Text(
                    if (pairId.isBlank()) "Личные заметки на этом устройстве."
                    else "Общие воспоминания и фото вашей пары.",
                    color = muted, fontSize = 12.sp
                )
            }
            if (pairId.isNotBlank()) {
                IconButton(onClick = {
                    scope.launch {
                        loading = true
                        runCatching { refreshMemories() }
                            .onFailure { status = it.message ?: "Ошибка синхронизации." }
                        loading = false
                    }
                }, enabled = !loading) { Icon(Icons.Rounded.Refresh, contentDescription = "Обновить") }
            }
        }
        if (status.isNotBlank()) Text(status, color = muted, fontSize = 11.sp)
        OutlinedTextField(
            title, { title = it.take(300) },
            modifier = Modifier.fillMaxWidth(),
            label = { Text("Название воспоминания") },
            shape = RoundedCornerShape(16.dp)
        )
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
            Button(
                onClick = {
                    val value = title.trim()
                    if (value.isNotEmpty()) {
                        if (pairId.isNotBlank() && userId.isNotBlank() && store.readText("supabase_access_token").isNotBlank()) {
                            scope.launch {
                                loading = true
                                try {
                                    val item = SupabaseClient.createMemory(pairId, userId, value, activeToken())
                                    remoteItems = remoteItems + item
                                    status = "Воспоминание сохранено для вашей пары."
                                } catch (error: Exception) {
                                    if (error is QueuedOfflineException) {
                                        status = "Воспоминание сохранено в защищённой очереди и отправится при восстановлении сети."
                                    } else {
                                        localItems = localItems + value
                                        store.write("memories", localItems)
                                        status = "Нет связи. Воспоминание сохранено локально."
                                    }
                                } finally { title = ""; loading = false }
                            }
                        } else {
                            localItems = localItems + value
                            store.write("memories", localItems)
                            title = ""
                        }
                    }
                },
                enabled = title.isNotBlank() && !loading,
                modifier = Modifier.weight(1f)
            ) { Text("Сохранить текст") }
            OutlinedButton(
                onClick = { photoPicker.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)) },
                enabled = pairId.isNotBlank() && userId.isNotBlank() && !loading,
                modifier = Modifier.weight(1f)
            ) { Text(if (loading) "Загрузка…" else "Добавить фото") }
        }
        if (pairId.isBlank()) Text("Для общей фотогалереи сначала подключите второго участника.", color = muted, fontSize = 11.sp)
        Spacer(Modifier.height(12.dp))
        if (remoteItems.isEmpty() && localItems.isEmpty()) {
            Text("Пока нет записей. Сохраните первый важный момент.", color = muted)
        }
        LazyColumn(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            itemsIndexed(remoteItems) { _, item ->
                Card(colors = CardDefaults.cardColors(containerColor = panel), shape = RoundedCornerShape(16.dp)) {
                    Column(Modifier.fillMaxWidth().padding(14.dp)) {
                        Text(item.title)
                        photoBitmaps[item.id]?.let { bitmap ->
                            Spacer(Modifier.height(8.dp))
                            Image(
                                bitmap = bitmap,
                                contentDescription = item.title,
                                modifier = Modifier.fillMaxWidth().height(190.dp),
                                contentScale = ContentScale.Crop
                            )
                        }
                        Text(if (item.mediaPath != null) "Фото в закрытом хранилище" else "Общее воспоминание", color = muted, fontSize = 10.sp)
                    }
                }
            }
            itemsIndexed(localItems) { index, item ->
                Card(colors = CardDefaults.cardColors(containerColor = panel), shape = RoundedCornerShape(16.dp)) {
                    Row(Modifier.fillMaxWidth().padding(14.dp), verticalAlignment = Alignment.CenterVertically) {
                        Column(Modifier.weight(1f)) {
                            Text(item)
                            Text("Только на этом устройстве", color = muted, fontSize = 10.sp)
                        }
                        IconButton(onClick = {
                            localItems = localItems.filterIndexed { i, _ -> i != index }
                            store.write("memories", localItems)
                        }) { Icon(Icons.Rounded.Delete, contentDescription = "Удалить") }
                    }
                }
            }
        }
    }
}
