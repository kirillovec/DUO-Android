package com.duo.app.ui

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Delete
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.duo.app.data.LocalStore
import com.duo.app.data.DuoEvent
import com.duo.app.data.DuoInputRules
import com.duo.app.data.DuoExpense
import com.duo.app.data.SupabaseClient
import com.duo.app.data.QueuedOfflineException
import kotlinx.coroutines.launch
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.ZoneId
import java.time.format.DateTimeFormatter

private val calendarPanel = Color(0xFF211C2B)
private val calendarMuted = Color(0xFFAAA3B7)

@Composable
internal fun CalendarScreen(store: LocalStore, modifier: Modifier = Modifier) {
    var localEvents by remember { mutableStateOf(store.read("events")) }
    var remoteEvents by remember { mutableStateOf<List<DuoEvent>>(emptyList()) }
    var title by remember { mutableStateOf("") }
    var dateTime by remember {
        mutableStateOf(LocalDateTime.now().plusDays(1).withSecond(0).withNano(0)
            .format(DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm")))
    }
    var status by remember { mutableStateOf("") }
    var loading by remember { mutableStateOf(false) }
    var deleteEventId by remember { mutableStateOf<String?>(null) }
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

    suspend fun refreshEvents() {
        val token = activeToken()
        if (pairId.isBlank() || token.isBlank()) return
        remoteEvents = SupabaseClient.loadEvents(pairId, token)
        status = "Обновлено · ${remoteEvents.size} событий"
    }

    LaunchedEffect(pairId) {
        if (pairId.isNotBlank()) runCatching { refreshEvents() }
            .onFailure { status = it.message ?: "Не удалось загрузить календарь." }
    }

    Column(modifier.fillMaxSize().padding(20.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text("Календарь пары", fontSize = 25.sp, fontWeight = androidx.compose.ui.text.font.FontWeight.Bold)
                Text(if (pairId.isBlank()) "Личные планы на этом устройстве." else "Общие события и планы.", color = calendarMuted, fontSize = 12.sp)
            }
            if (pairId.isNotBlank()) IconButton(onClick = {
                scope.launch {
                    loading = true
                    runCatching { refreshEvents() }.onFailure { status = it.message ?: "Ошибка обновления." }
                    loading = false
                }
            }, enabled = !loading) { Icon(Icons.Rounded.Refresh, contentDescription = "Обновить") }
        }
        if (status.isNotBlank()) Text(status, color = calendarMuted, fontSize = 11.sp)
        OutlinedTextField(title, { title = it.take(240) }, modifier = Modifier.fillMaxWidth(), label = { Text("Название события") })
        OutlinedTextField(
            dateTime, { dateTime = it.take(16) },
            modifier = Modifier.fillMaxWidth(),
            label = { Text("Дата и время · ГГГГ-ММ-ДД ЧЧ:ММ") },
            singleLine = true
        )
        Button(
            onClick = {
                val value = title.trim()
                val startsAt = DuoInputRules.parseEventStart(dateTime)
                if (value.isBlank() || startsAt == null) {
                    status = "Проверьте название и формат даты/времени."
                } else if (pairId.isNotBlank() && userId.isNotBlank()) {
                    scope.launch {
                        loading = true
                        try {
                            val event = SupabaseClient.createEvent(pairId, userId, value, startsAt, activeToken())
                            remoteEvents = (remoteEvents + event).sortedBy { it.startsAt }
                            status = "Событие добавлено в общий календарь."
                            title = ""
                        } catch (error: Exception) {
                            if (error is QueuedOfflineException) {
                                status = "Событие сохранено в защищённой очереди."
                            } else {
                                val local = "$value · $dateTime"
                                localEvents = localEvents + local
                                store.write("events", localEvents)
                                status = "Нет связи. Событие сохранено локально."
                            }
                            title = ""
                        } finally { loading = false }
                    }
                } else {
                    localEvents = localEvents + "$value · $dateTime"
                    store.write("events", localEvents)
                    title = ""
                }
            },
            enabled = title.isNotBlank() && !loading,
            modifier = Modifier.fillMaxWidth()
        ) { Text("Добавить событие") }
        LazyColumn(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            itemsIndexed(remoteEvents) { _, event ->
                Card(colors = CardDefaults.cardColors(containerColor = calendarPanel), shape = RoundedCornerShape(14.dp)) {
                    Row(Modifier.fillMaxWidth().padding(start = 14.dp), verticalAlignment = Alignment.CenterVertically) {
                        Column(Modifier.weight(1f).padding(vertical = 14.dp)) {
                            Text(event.title)
                            Text(event.startsAt.replace("T", " ").take(16), color = calendarMuted, fontSize = 11.sp)
                        }
                        IconButton(onClick = { deleteEventId = event.id }, enabled = !loading) {
                            Icon(Icons.Rounded.Delete, contentDescription = "Удалить событие")
                        }
                    }
                }
            }
            itemsIndexed(localEvents) { _, event ->
                Card(colors = CardDefaults.cardColors(containerColor = calendarPanel), shape = RoundedCornerShape(14.dp)) {
                    Text(event, Modifier.padding(14.dp))
                }
            }
        }
    }
    deleteEventId?.let { eventId ->
        ConfirmDeleteDialog(
            title = "Удалить событие?",
            message = "Событие будет удалено из общего календаря пары.",
            onDismiss = { deleteEventId = null },
            onConfirm = {
                deleteEventId = null
                scope.launch {
                    loading = true
                    try {
                        SupabaseClient.deleteEvent(eventId, activeToken())
                        remoteEvents = remoteEvents.filterNot { it.id == eventId }
                        status = "Событие удалено."
                    } catch (error: Exception) {
                        if (error is QueuedOfflineException) {
                            remoteEvents = remoteEvents.filterNot { it.id == eventId }
                            status = "Удаление события сохранено в защищённой очереди."
                        } else status = error.message ?: "Не удалось удалить событие."
                    } finally { loading = false }
                }
            }
        )
    }
}

@Composable
internal fun BudgetScreen(store: LocalStore, modifier: Modifier = Modifier) {
    var localExpenses by remember { mutableStateOf(store.read("expenses")) }
    var remoteExpenses by remember { mutableStateOf<List<DuoExpense>>(emptyList()) }
    var title by remember { mutableStateOf("") }
    var amount by remember { mutableStateOf("") }
    var spentAt by remember { mutableStateOf(LocalDate.now().toString()) }
    var status by remember { mutableStateOf("") }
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

    suspend fun refreshExpenses() {
        val token = activeToken()
        if (pairId.isBlank() || token.isBlank()) return
        remoteExpenses = SupabaseClient.loadExpenses(pairId, token)
        status = "Обновлено · ${remoteExpenses.size} расходов"
    }

    LaunchedEffect(pairId) {
        if (pairId.isNotBlank()) runCatching { refreshExpenses() }
            .onFailure { status = it.message ?: "Не удалось загрузить бюджет." }
    }

    val totalMinor = remoteExpenses.sumOf { it.amountMinor }
    Column(modifier.fillMaxSize().padding(20.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text("Общий бюджет", fontSize = 25.sp, fontWeight = androidx.compose.ui.text.font.FontWeight.Bold)
                Text(if (pairId.isBlank()) "Локальный учёт расходов." else "Совместные расходы в RUB.", color = calendarMuted, fontSize = 12.sp)
            }
            if (pairId.isNotBlank()) IconButton(onClick = {
                scope.launch {
                    loading = true
                    runCatching { refreshExpenses() }.onFailure { status = it.message ?: "Ошибка обновления." }
                    loading = false
                }
            }, enabled = !loading) { Icon(Icons.Rounded.Refresh, contentDescription = "Обновить") }
        }
        if (pairId.isNotBlank()) Text("Итого: %.2f ₽".format(totalMinor / 100.0), fontSize = 22.sp)
        if (status.isNotBlank()) Text(status, color = calendarMuted, fontSize = 11.sp)
        OutlinedTextField(title, { title = it.take(200) }, modifier = Modifier.fillMaxWidth(), label = { Text("На что потратили") })
        OutlinedTextField(
            amount, { amount = it.filter { ch -> ch.isDigit() || ch == ',' || ch == '.' }.take(12) },
            modifier = Modifier.fillMaxWidth(), label = { Text("Сумма в рублях") }, singleLine = true
        )
        OutlinedTextField(spentAt, { spentAt = it.take(10) }, modifier = Modifier.fillMaxWidth(), label = { Text("Дата · ГГГГ-ММ-ДД") }, singleLine = true)
        Button(
            onClick = {
                val minor = DuoInputRules.parseAmountMinor(amount)
                val validDate = DuoInputRules.isValidIsoDate(spentAt)
                if (title.isBlank() || minor == null || minor <= 0 || !validDate) {
                    status = "Проверьте название, сумму и дату."
                } else if (pairId.isNotBlank() && userId.isNotBlank()) {
                    scope.launch {
                        loading = true
                        try {
                            val expense = SupabaseClient.createExpense(pairId, userId, title.trim(), minor, spentAt, activeToken())
                            remoteExpenses = (remoteExpenses + expense).sortedByDescending { it.spentAt }
                            status = "Расход добавлен."
                            title = ""; amount = ""
                        } catch (error: Exception) {
                            if (error is QueuedOfflineException) {
                                status = "Расход сохранён в защищённой очереди."
                            } else {
                                val local = "$title · $amount ₽ · $spentAt"
                                localExpenses = localExpenses + local
                                store.write("expenses", localExpenses)
                                status = "Нет связи. Расход сохранён локально."
                            }
                            title = ""; amount = ""
                        } finally { loading = false }
                    }
                } else {
                    val local = "$title · $amount ₽ · $spentAt"
                    localExpenses = localExpenses + local
                    store.write("expenses", localExpenses)
                    title = ""; amount = ""
                }
            },
            enabled = title.isNotBlank() && amount.isNotBlank() && !loading,
            modifier = Modifier.fillMaxWidth()
        ) { Text("Добавить расход") }
        LazyColumn(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            itemsIndexed(remoteExpenses) { _, expense ->
                Card(colors = CardDefaults.cardColors(containerColor = calendarPanel), shape = RoundedCornerShape(14.dp)) {
                    Row(Modifier.fillMaxWidth().padding(14.dp), verticalAlignment = Alignment.CenterVertically) {
                        Column(Modifier.weight(1f)) {
                            Text(expense.title)
                            Text(expense.spentAt, color = calendarMuted, fontSize = 10.sp)
                        }
                        Text("%.2f ₽".format(expense.amountMinor / 100.0), fontWeight = androidx.compose.ui.text.font.FontWeight.SemiBold)
                    }
                }
            }
            itemsIndexed(localExpenses) { _, expense ->
                Card(colors = CardDefaults.cardColors(containerColor = calendarPanel), shape = RoundedCornerShape(14.dp)) {
                    Text(expense, Modifier.padding(14.dp))
                }
            }
        }
    }
}
