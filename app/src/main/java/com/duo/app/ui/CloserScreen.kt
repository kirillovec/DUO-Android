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
internal fun CloserScreen(store: LocalStore) {
    var mood by remember { mutableStateOf(store.read("mood").lastOrNull() ?: "🙂 Хорошо") }
    var localWishes by remember { mutableStateOf(store.read("wishes")) }
    var remoteWishes by remember { mutableStateOf<List<DuoWish>>(emptyList()) }
    var remoteMoods by remember { mutableStateOf<List<DuoMood>>(emptyList()) }
    var savedAnswers by remember { mutableStateOf(store.read("answers")) }
    var remoteAnswers by remember { mutableStateOf<List<DuoAnswer>>(emptyList()) }
    var answer by remember { mutableStateOf("") }
    val questions = listOf(
        "Какой момент вместе ты хотел(а) бы повторить?",
        "Что я делаю такого, от чего тебе становится спокойно?",
        "Куда нам стоит отправиться вдвоём?",
        "Какой маленький ритуал ты хотел(а) бы завести?",
        "За что ты сегодня благодарен(на) нашим отношениям?",
        "Как я могу поддержать тебя на этой неделе?",
        "Какое наше общее достижение тебя радует?",
        "Что нового ты хотел(а) бы попробовать вместе?"
    )
    var questionIndex by remember { mutableIntStateOf(java.time.LocalDate.now().dayOfYear % questions.size) }
    var draft by remember { mutableStateOf("") }
    var status by remember { mutableStateOf("") }
    var loading by remember { mutableStateOf(false) }
    var deleteWishId by remember { mutableStateOf<String?>(null) }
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

    suspend fun refreshWishes() {
        val token = activeToken()
        if (pairId.isBlank() || token.isBlank()) return
        remoteWishes = SupabaseClient.loadWishes(pairId, token)
        remoteMoods = SupabaseClient.loadMoods(pairId, token)
        remoteAnswers = SupabaseClient.loadAnswers(pairId, token)
        status = "Обновлено · ${remoteWishes.size} желаний · ${remoteMoods.size} отметок · ${remoteAnswers.size} ответов"
    }

    LaunchedEffect(pairId) {
        if (pairId.isNotBlank()) {
            runCatching { refreshWishes() }
                .onFailure { status = it.message ?: "Не удалось загрузить общие данные." }
        }
    }

    Column(Modifier.fillMaxSize().padding(20.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text("Ближе", fontSize = 28.sp, fontWeight = FontWeight.Bold)
                Text("Небольшие вещи, которые помогают быть ближе.", color = muted, fontSize = 12.sp)
            }
            if (pairId.isNotBlank()) {
                IconButton(onClick = {
                    scope.launch {
                        loading = true
                        runCatching { refreshWishes() }
                            .onFailure { status = it.message ?: "Ошибка синхронизации." }
                        loading = false
                    }
                }, enabled = !loading) { Icon(Icons.Rounded.Refresh, contentDescription = "Обновить") }
            }
        }
        if (status.isNotBlank()) Text(status, color = muted, fontSize = 11.sp)
        Card(colors = CardDefaults.cardColors(containerColor = panel), shape = RoundedCornerShape(18.dp)) {
            Column(Modifier.fillMaxWidth().padding(16.dp)) {
                Text("ВОПРОС ДЛЯ ДВОИХ", color = MaterialTheme.colorScheme.primary, fontSize = 10.sp, fontWeight = FontWeight.Bold)
                Spacer(Modifier.height(8.dp))
                Text(questions[questionIndex], fontSize = 17.sp, fontWeight = FontWeight.SemiBold)
                OutlinedTextField(
                    answer, { answer = it.take(1000) },
                    modifier = Modifier.fillMaxWidth(),
                    label = { Text("Ваш ответ") }
                )
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedButton(onClick = { questionIndex = (questionIndex + 1) % questions.size }) {
                        Text("Другой вопрос")
                    }
                    Button(
                        onClick = {
                            val answerValue = answer.trim()
                            if (answerValue.isNotBlank()) {
                                val question = questions[questionIndex]
                                savedAnswers = savedAnswers + "$question\n$answerValue"
                                store.write("answers", savedAnswers)
                                if (pairId.isNotBlank() && userId.isNotBlank()) {
                                    scope.launch {
                                        loading = true
                                        try {
                                            val questionKey = question
                                            val saved = SupabaseClient.createAnswer(pairId, userId, questionKey, answerValue, activeToken())
                                            remoteAnswers = listOf(saved) + remoteAnswers.filterNot { it.questionKey == saved.questionKey && it.userId == saved.userId }
                                            status = "Ответ сохранён и доступен участнику пары."
                                        } catch (error: Exception) {
                                            status = if (error is QueuedOfflineException) {
                                                "Ответ сохранён в защищённой очереди."
                                            } else {
                                                "Ответ сохранён локально: ${error.message ?: "сервер недоступен"}"
                                            }
                                        } finally {
                                            answer = ""
                                            loading = false
                                        }
                                    }
                                } else {
                                    answer = ""
                                    status = "Ответ сохранён на этом устройстве."
                                }
                            }
                        },
                        enabled = answer.isNotBlank() && !loading
                    ) { Text("Сохранить ответ") }
                }
            }
        }
        val currentQuestionKey = questions[questionIndex]
        remoteAnswers.filter { it.questionKey == currentQuestionKey }.forEach { entry ->
            Text(
                "${if (entry.userId == userId) "Вы" else "Партнёр"}: ${entry.answer}",
                color = muted, fontSize = 12.sp
            )
        }
        if (savedAnswers.isNotEmpty()) {
            Text("Ваши прошлые ответы: ${savedAnswers.size}", color = muted, fontSize = 11.sp)
        }
        Spacer(Modifier.height(18.dp))
        Text("Как вы себя чувствуете сегодня?", fontWeight = FontWeight.SemiBold)
        Spacer(Modifier.height(8.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            listOf("😔 Тяжело", "😐 Обычно", "🙂 Хорошо", "😍 Отлично").forEach { option ->
                FilterChip(
                    selected = mood == option,
                    onClick = {
                        mood = option
                        store.write("mood", listOf(option))
                        if (pairId.isNotBlank() && userId.isNotBlank()) {
                            scope.launch {
                                loading = true
                                try {
                                    val token = activeToken()
                                    val value = when (option) {
                                        "😔 Тяжело" -> 1
                                        "😐 Обычно" -> 2
                                        "🙂 Хорошо" -> 3
                                        else -> 4
                                    }
                                    SupabaseClient.recordMood(pairId, userId, value, token)
                                    remoteMoods = SupabaseClient.loadMoods(pairId, token)
                                    status = "Настроение сохранено для вашей пары."
                                } catch (error: Exception) {
                                    status = if (error is QueuedOfflineException) {
                                        "Настроение сохранено в защищённой очереди."
                                    } else {
                                        "Сохранено локально: ${error.message ?: "сервер недоступен"}"
                                    }
                                } finally { loading = false }
                            }
                        }
                    },
                    label = { Text(option, fontSize = 10.sp) }
                )
            }
        }
        if (remoteMoods.isNotEmpty()) {
            Spacer(Modifier.height(10.dp))
            Text("Настроение в паре", fontWeight = FontWeight.SemiBold)
            remoteMoods.take(2).forEach { entry ->
                val label = when (entry.mood) {
                    1 -> "😔 Тяжело"
                    2 -> "😐 Обычно"
                    3 -> "🙂 Хорошо"
                    else -> "😍 Отлично"
                }
                Text("${if (entry.userId == userId) "Вы" else "Партнёр"}: $label", color = muted, fontSize = 12.sp)
            }
        }
        Spacer(Modifier.height(20.dp))
        Text("Список желаний", fontWeight = FontWeight.SemiBold)
        OutlinedTextField(
            draft, { draft = it.take(200) },
            modifier = Modifier.fillMaxWidth(),
            label = { Text("Что хотите сделать вместе?") },
            shape = RoundedCornerShape(16.dp)
        )
        Button(
            onClick = {
                val value = draft.trim()
                if (value.isNotEmpty()) {
                    if (pairId.isNotBlank() && userId.isNotBlank() && store.readText("supabase_access_token").isNotBlank()) {
                        scope.launch {
                            loading = true
                            try {
                                val wish = SupabaseClient.createWish(pairId, userId, value, activeToken())
                                remoteWishes = remoteWishes + wish
                                status = "Желание добавлено в общий список."
                            } catch (error: Exception) {
                                if (error is QueuedOfflineException) {
                                    status = "Желание сохранено в защищённой очереди."
                                } else {
                                    localWishes = localWishes + value
                                    store.write("wishes", localWishes)
                                    status = "Нет связи. Желание сохранено локально."
                                }
                            } finally {
                                draft = ""
                                loading = false
                            }
                        }
                    } else {
                        localWishes = localWishes + value
                        store.write("wishes", localWishes)
                        draft = ""
                    }
                }
            },
            enabled = draft.isNotBlank() && !loading,
            modifier = Modifier.fillMaxWidth()
        ) { Text(if (loading) "Сохранение…" else "Добавить желание") }
        Spacer(Modifier.height(8.dp))
        LazyColumn(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            itemsIndexed(remoteWishes) { index, wish ->
                Card(colors = CardDefaults.cardColors(containerColor = panel), shape = RoundedCornerShape(14.dp)) {
                    Row(Modifier.fillMaxWidth().padding(start = 14.dp), verticalAlignment = Alignment.CenterVertically) {
                        Column(Modifier.weight(1f)) {
                            Text(wish.title)
                            Text(if (wish.done) "Выполнено" else "Общее желание", color = muted, fontSize = 10.sp)
                        }
                        if (!wish.done) {
                            IconButton(onClick = {
                                scope.launch {
                                    loading = true
                                    try {
                                        SupabaseClient.setWishDone(wish.id, true, activeToken())
                                        remoteWishes = remoteWishes.toMutableList().also { it[index] = wish.copy(done = true) }
                                        status = "Желание отмечено выполненным."
                                    } catch (error: Exception) {
                                        status = error.message ?: "Не удалось обновить желание."
                                    } finally { loading = false }
                                }
                            }, enabled = !loading) {
                                Icon(Icons.Rounded.CheckCircle, contentDescription = "Отметить выполненным")
                            }
                        }
                        IconButton(onClick = { deleteWishId = wish.id }, enabled = !loading) {
                            Icon(Icons.Rounded.Delete, contentDescription = "Удалить желание")
                        }
                    }
                }
            }
            itemsIndexed(localWishes) { index, wish ->
                Card(colors = CardDefaults.cardColors(containerColor = panel), shape = RoundedCornerShape(14.dp)) {
                    Row(Modifier.fillMaxWidth().padding(start = 14.dp), verticalAlignment = Alignment.CenterVertically) {
                        Column(Modifier.weight(1f)) {
                            Text(wish)
                            Text("Только на этом устройстве", color = muted, fontSize = 10.sp)
                        }
                        IconButton(onClick = {
                            localWishes = localWishes.filterIndexed { i, _ -> i != index }
                            store.write("wishes", localWishes)
                        }) { Icon(Icons.Rounded.Delete, contentDescription = "Удалить желание") }
                    }
                }
            }
        }
    }
    deleteWishId?.let { wishId ->
        ConfirmDeleteDialog(
            title = "Удалить желание?",
            message = "Желание будет удалено из общего списка пары.",
            onDismiss = { deleteWishId = null },
            onConfirm = {
                deleteWishId = null
                scope.launch {
                    loading = true
                    try {
                        SupabaseClient.deleteWish(wishId, activeToken())
                        remoteWishes = remoteWishes.filterNot { it.id == wishId }
                        status = "Желание удалено."
                    } catch (error: Exception) {
                        if (error is QueuedOfflineException) {
                            remoteWishes = remoteWishes.filterNot { it.id == wishId }
                            status = "Удаление желания сохранено в защищённой очереди."
                        } else status = error.message ?: "Не удалось удалить желание."
                    } finally { loading = false }
                }
            }
        )
    }
}