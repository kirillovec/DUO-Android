package com.duo.app.ui

import android.content.Intent
import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.*
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.duo.app.data.DuoAuthSession
import com.duo.app.data.LocalStore
import com.duo.app.data.DuoOutboxDatabase
import com.duo.app.data.DuoOfflineQueue
import com.duo.app.data.SupabaseClient
import kotlinx.coroutines.launch
import java.time.LocalDate

@Composable
internal fun SettingsScreen(store: LocalStore, onBack: () -> Unit) {
    var confirmDeleteLocal by remember { mutableStateOf(false) }
    var confirmDeleteCloud by remember { mutableStateOf(false) }
    var confirmClearFailed by remember { mutableStateOf(false) }
    var status by remember { mutableStateOf("") }
    var loading by remember { mutableStateOf(false) }
    var exportPairId by remember { mutableStateOf("") }
    var exportToken by remember { mutableStateOf("") }
    var pendingOperations by remember { mutableIntStateOf(0) }
    var failedOperations by remember { mutableIntStateOf(0) }
    val context = LocalContext.current
    val scope = rememberCoroutineScope()

    LaunchedEffect(Unit) {
        runCatching {
            val dao = DuoOutboxDatabase.get(context).outbox()
            pendingOperations = dao.pendingCount()
            failedOperations = dao.failedCount()
        }
    }

    val exportLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.CreateDocument("application/zip")
    ) { uri ->
        if (uri == null) {
            status = "Экспорт отменён."
        } else {
            scope.launch {
                loading = true
                status = "Скачиваем записи и фотографии…"
                try {
                    val stream = context.contentResolver.openOutputStream(uri)
                        ?: error("Не удалось открыть файл для записи")
                    SupabaseClient.writeCloudExport(exportPairId, exportToken, stream)
                    status = "Полная облачная резервная копия сохранена."
                } catch (error: Exception) {
                    status = error.message ?: "Не удалось сохранить облачный архив."
                } finally {
                    loading = false
                }
            }
        }
    }

    suspend fun freshAccessToken(): String {
        val current = store.readText("supabase_access_token")
        val refresh = store.readText("supabase_refresh_token")
        if (refresh.isBlank()) return current.takeIf { it.isNotBlank() }
            ?: error("Сначала войдите в аккаунт в разделе подключения пары.")
        val session: DuoAuthSession = SupabaseClient.refreshSession(refresh)
        val token = session.accessToken?.takeIf { it.isNotBlank() }
            ?: current.takeIf { it.isNotBlank() }
            ?: error("Сессия истекла. Войдите снова.")
        store.writeText("supabase_access_token", token)
        session.refreshToken?.let { store.writeText("supabase_refresh_token", it) }
        return token
    }

    Column(
        Modifier.fillMaxSize().windowInsetsPadding(WindowInsets.safeDrawing).padding(20.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            IconButton(onClick = onBack) { Icon(Icons.Rounded.ArrowBack, contentDescription = "Назад") }
            Text("Настройки и данные", fontSize = 24.sp, fontWeight = FontWeight.Bold)
        }
        SectionCard(
            "Локальная защита",
            "Локальные записи и токены шифруются через Android Keystore. При включённом Supabase общие данные передаются по HTTPS и защищены RLS.",
            Icons.Rounded.Lock
        )
        SectionCard(
            "Синхронизация",
            "Облачные функции требуют действующей сессии и подключения Supabase. При временной потере сети изменения сохраняются в зашифрованной очереди Room и повторяются через WorkManager.",
            Icons.Rounded.Cloud
        )
        Text("Ожидают отправки: $pendingOperations · Требуют внимания: $failedOperations", color = muted, fontSize = 12.sp)
        if (failedOperations > 0) {
            OutlinedButton(
                onClick = { confirmClearFailed = true },
                modifier = Modifier.fillMaxWidth(),
                colors = ButtonDefaults.outlinedButtonColors(contentColor = MaterialTheme.colorScheme.error)
            ) { Text("Удалить $failedOperations неотправляемых операций") }
        }
        Button(
            onClick = {
                scope.launch {
                    loading = true
                    status = "Подготавливаем облачный архив…"
                    try {
                        val pairId = store.readText("supabase_pair_id")
                            .takeIf { it.isNotBlank() }
                            ?: error("Аккаунт ещё не подключён к паре.")
                        val token = freshAccessToken()
                        exportPairId = pairId
                        exportToken = token
                        exportLauncher.launch("anna-duo-cloud-export-${LocalDate.now()}.zip")
                        status = "Выберите место сохранения ZIP-архива."
                    } catch (error: Exception) {
                        status = error.message ?: "Не удалось экспортировать облачные данные."
                    } finally {
                        loading = false
                    }
                }
            },
            enabled = !loading && SupabaseClient.isConfigured,
            modifier = Modifier.fillMaxWidth()
        ) {
            Icon(Icons.Rounded.CloudDownload, contentDescription = null)
            Spacer(Modifier.width(8.dp))
            Text(if (loading) "Подождите…" else "Экспортировать все облачные данные")
        }
        OutlinedButton(
            onClick = {
                val share = android.content.Intent(android.content.Intent.ACTION_SEND).apply {
                    type = "text/plain"
                    putExtra(android.content.Intent.EXTRA_SUBJECT, "Локальная резервная копия DUO")
                    putExtra(android.content.Intent.EXTRA_TEXT, store.exportData())
                }
                context.startActivity(android.content.Intent.createChooser(share, "Экспорт локальных данных"))
            },
            modifier = Modifier.fillMaxWidth()
        ) {
            Icon(Icons.Rounded.IosShare, contentDescription = null)
            Spacer(Modifier.width(8.dp))
            Text("Экспортировать только локальные данные")
        }
        OutlinedButton(
            onClick = { confirmDeleteCloud = true },
            enabled = !loading && SupabaseClient.isConfigured &&
                store.readText("supabase_access_token").isNotBlank(),
            modifier = Modifier.fillMaxWidth(),
            colors = ButtonDefaults.outlinedButtonColors(contentColor = MaterialTheme.colorScheme.error)
        ) {
            Icon(Icons.Rounded.PersonRemove, contentDescription = null)
            Spacer(Modifier.width(8.dp))
            Text("Удалить облачный аккаунт")
        }
        OutlinedButton(
            onClick = { confirmDeleteLocal = true },
            modifier = Modifier.fillMaxWidth(),
            colors = ButtonDefaults.outlinedButtonColors(contentColor = MaterialTheme.colorScheme.error)
        ) {
            Icon(Icons.Rounded.DeleteForever, contentDescription = null)
            Spacer(Modifier.width(8.dp))
            Text("Удалить локальные данные")
        }
        Text(
            "Облачный экспорт содержит сообщения, воспоминания, задачи, покупки, события, расходы, настроение, желания, ответы и доступные фотографии. Архив может содержать личную информацию — храните его безопасно.",
            color = muted, fontSize = 12.sp
        )
        if (status.isNotBlank()) {
            Text(status, color = MaterialTheme.colorScheme.primary, fontSize = 13.sp)
        }
        TextButton(onClick = {
            context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse("https://kirillovec.github.io/DUO-Android/privacy-policy.html")))
        }) { Text("Политика конфиденциальности") }
        TextButton(onClick = {
            context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse("https://kirillovec.github.io/DUO-Android/account-deletion.html")))
        }) { Text("Веб-страница удаления аккаунта") }
    }

    if (confirmClearFailed) {
        AlertDialog(
            onDismissRequest = { confirmClearFailed = false },
            title = { Text("Удалить неотправляемые изменения?") },
            text = { Text("Будут удалены только операции, помеченные как окончательно неуспешные. Ожидающие отправки операции останутся в очереди. Эти неотправленные изменения нельзя будет восстановить.") },
            confirmButton = {
                TextButton(onClick = {
                    scope.launch {
                        DuoOfflineQueue.clearPermanentFailures(context)
                        failedOperations = 0
                        confirmClearFailed = false
                        status = "Окончательно неотправляемые операции удалены."
                    }
                }) { Text("Удалить", color = MaterialTheme.colorScheme.error) }
            },
            dismissButton = {
                TextButton(onClick = { confirmClearFailed = false }) { Text("Отмена") }
            }
        )
    }

    if (confirmDeleteCloud) {
        AlertDialog(
            onDismissRequest = { if (!loading) confirmDeleteCloud = false },
            title = { Text("Удалить облачный аккаунт?") },
            text = {
                Text(
                    "Это действие необратимо. Ваш аккаунт и персональные данные будут удалены. " +
                        "Если второй участник остаётся в паре, общее пространство, сообщения, фото и записи сохранятся для него, " +
                        "а сведения об авторстве вашего аккаунта будут обезличены. Если вы последний участник, общее пространство и его данные будут удалены. " +
                        "Сначала экспортируйте нужные данные."
                )
            },
            confirmButton = {
                TextButton(
                    enabled = !loading,
                    onClick = {
                        scope.launch {
                            loading = true
                            status = "Удаляем аккаунт и связанные данные…"
                            try {
                                val queued = DuoOutboxDatabase.get(context).outbox().totalCount()
                                if (queued > 0) {
                                    status = "Сначала дождитесь синхронизации: в защищённой очереди осталось $queued изменений. Экспортируйте нужные данные и повторите удаление после отправки очереди."
                                    return@launch
                                }
                                val token = freshAccessToken()
                                SupabaseClient.deleteCloudAccount(token)
                                DuoOfflineQueue.clear(context)
                                store.clearAll()
                                confirmDeleteCloud = false
                                onBack()
                            } catch (error: Exception) {
                                status = error.message ?: "Не удалось удалить облачный аккаунт."
                            } finally {
                                loading = false
                            }
                        }
                    }
                ) { Text(if (loading) "Удаляем…" else "Удалить аккаунт", color = MaterialTheme.colorScheme.error) }
            },
            dismissButton = {
                TextButton(onClick = { confirmDeleteCloud = false }, enabled = !loading) { Text("Отмена") }
            }
        )
    }

    if (confirmDeleteLocal) {
        AlertDialog(
            onDismissRequest = { confirmDeleteLocal = false },
            title = { Text("Удалить локальные данные DUO?") },
            text = { Text("Будут удалены локальные сообщения, воспоминания, задачи, покупки, события, расходы, настроение, желания, ответы и сохранённые токены входа. Облачные данные на сервере не удаляются.") },
            confirmButton = {
                TextButton(onClick = {
                    scope.launch {
                        DuoOfflineQueue.clear(context)
                        store.clearAll()
                        confirmDeleteLocal = false
                        onBack()
                    }
                }) { Text("Удалить", color = MaterialTheme.colorScheme.error) }
            },
            dismissButton = {
                TextButton(onClick = { confirmDeleteLocal = false }) { Text("Отмена") }
            }
        )
    }
}
