package com.duo.app.ui

import android.graphics.Bitmap
import android.graphics.Color
import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.CloudOff
import androidx.compose.material.icons.rounded.ContentCopy
import androidx.compose.material.icons.rounded.Logout
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.duo.app.data.DuoAuthSession
import com.duo.app.data.DuoOutboxDatabase
import com.duo.app.DuoApplication
import com.duo.app.data.DuoInputRules
import com.duo.app.data.LocalStore
import com.duo.app.data.SupabaseClient
import kotlinx.coroutines.launch
import com.google.zxing.BarcodeFormat
import com.google.zxing.MultiFormatWriter

@Composable
internal fun PairingScreen(store: LocalStore, onBack: () -> Unit) {
    var email by remember { mutableStateOf("") }
    var password by remember { mutableStateOf("") }
    var inviteCode by remember { mutableStateOf("") }
    var createdCode by remember { mutableStateOf("") }
    var qrBitmap by remember { mutableStateOf<Bitmap?>(null) }
    var status by remember { mutableStateOf("") }
    var loading by remember { mutableStateOf(false) }
    var accessToken by remember { mutableStateOf(store.readText("supabase_access_token")) }
    var refreshToken by remember { mutableStateOf(store.readText("supabase_refresh_token")) }
    val clipboard = LocalClipboardManager.current
    val scope = rememberCoroutineScope()
    val signedIn = accessToken.isNotBlank()

    fun saveSession(session: DuoAuthSession) {
        session.accessToken?.let {
            accessToken = it
            store.writeText("supabase_access_token", it)
        }
        session.refreshToken?.let {
            refreshToken = it
            store.writeText("supabase_refresh_token", it)
        }
        session.userId?.let { store.writeText("supabase_user_id", it) }
    }

    suspend fun currentToken(): String {
        if (refreshToken.isNotBlank()) {
            val refreshed = SupabaseClient.refreshSession(refreshToken)
            saveSession(refreshed)
            return refreshed.accessToken ?: accessToken
        }
        return accessToken
    }

    Column(
        Modifier.fillMaxSize().windowInsetsPadding(WindowInsets.safeDrawing).verticalScroll(rememberScrollState()).padding(20.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        TextButton(onClick = onBack) { Text("← Назад") }
        Text("Подключить второго", style = MaterialTheme.typography.headlineMedium)
        if (!SupabaseClient.isConfigured) {
            Card(shape = RoundedCornerShape(22.dp)) {
                Column(Modifier.fillMaxWidth().padding(18.dp)) {
                    Icon(Icons.Rounded.CloudOff, contentDescription = null,
                        tint = MaterialTheme.colorScheme.primary, modifier = Modifier.size(36.dp))
                    Spacer(Modifier.height(8.dp))
                    Text("Supabase ещё не настроен", style = MaterialTheme.typography.titleLarge)
                    Text(
                        "Добавьте SUPABASE_URL и SUPABASE_PUBLISHABLE_KEY в GitHub Actions Secrets и пересоберите APK. " +
                            "Пока эти значения пустые, регистрация и приглашения отключены.",
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }
        } else if (!signedIn) {
            Text("Сначала создайте аккаунт или войдите в существующий.", color = MaterialTheme.colorScheme.onSurfaceVariant)
            OutlinedTextField(
                value = email, onValueChange = { email = it.trim() },
                modifier = Modifier.fillMaxWidth(), label = { Text("Электронная почта") },
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Email, autoCorrect = false),
                singleLine = true
            )
            OutlinedTextField(
                value = password, onValueChange = { password = it },
                modifier = Modifier.fillMaxWidth(), label = { Text("Пароль") },
                visualTransformation = PasswordVisualTransformation(),
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password),
                singleLine = true
            )
            Button(
                onClick = {
                    scope.launch {
                        loading = true
                        status = ""
                        try {
                            val session = SupabaseClient.signIn(email, password)
                            if (session.accessToken.isNullOrBlank()) {
                                status = "Сервер не выдал сессию. Проверьте почту и настройки Auth."
                            } else {
                                saveSession(session)
                                status = "Вы вошли. Теперь можно создать или принять приглашение."
                            }
                        } catch (error: Exception) {
                            status = error.message ?: "Не удалось войти."
                        } finally { loading = false }
                    }
                },
                enabled = !loading && email.contains("@") && password.length >= 6,
                modifier = Modifier.fillMaxWidth()
            ) { Text(if (loading) "Подождите…" else "Войти") }
            OutlinedButton(
                onClick = {
                    scope.launch {
                        loading = true
                        status = ""
                        try {
                            val session = SupabaseClient.signUp(email, password)
                            if (session.accessToken.isNullOrBlank()) {
                                status = "Аккаунт создан. Подтвердите адрес электронной почты, затем войдите."
                            } else {
                                saveSession(session)
                                status = "Аккаунт создан и подключён."
                            }
                        } catch (error: Exception) {
                            status = error.message ?: "Не удалось создать аккаунт."
                        } finally { loading = false }
                    }
                },
                enabled = !loading && email.contains("@") && password.length >= 6,
                modifier = Modifier.fillMaxWidth()
            ) { Text("Создать аккаунт") }
        } else {
            Card(shape = RoundedCornerShape(20.dp)) {
                Column(Modifier.fillMaxWidth().padding(16.dp)) {
                    Text("Аккаунт подключён", style = MaterialTheme.typography.titleLarge)
                    Text("Сессия хранится в зашифрованном локальном хранилище.", color = MaterialTheme.colorScheme.onSurfaceVariant)
                    Spacer(Modifier.height(10.dp))
                    Button(
                        onClick = {
                            scope.launch {
                                loading = true
                                status = ""
                                try {
                                    val invite = SupabaseClient.createInvite(currentToken())
                                    createdCode = invite.code
                                    qrBitmap = createInviteQr(invite.code)
                                    store.writeText("supabase_pair_id", invite.pairId)
                                    status = "Код действует до ${invite.expiresAt}."
                                } catch (error: Exception) {
                                    status = error.message ?: "Не удалось создать приглашение."
                                } finally { loading = false }
                            }
                        },
                        enabled = !loading,
                        modifier = Modifier.fillMaxWidth()
                    ) { Text("Создать приглашение") }
                    if (createdCode.isNotBlank()) {
                        qrBitmap?.let { qr ->
                            Image(
                                bitmap = qr.asImageBitmap(),
                                contentDescription = "QR-код приглашения DUO",
                                modifier = Modifier.fillMaxWidth().height(210.dp),
                                contentScale = ContentScale.Fit
                            )
                        }
                        Row(verticalAlignment = androidx.compose.ui.Alignment.CenterVertically) {
                            Text(createdCode, style = MaterialTheme.typography.headlineMedium, modifier = Modifier.weight(1f))
                            IconButton(onClick = { clipboard.setText(AnnotatedString(createdCode)) }) {
                                Icon(Icons.Rounded.ContentCopy, contentDescription = "Скопировать код")
                            }
                        }
                    }
                    HorizontalDivider(Modifier.padding(vertical = 8.dp))
                    Text("Принять приглашение", style = MaterialTheme.typography.titleMedium)
                    OutlinedTextField(
                        value = inviteCode,
                        onValueChange = { inviteCode = DuoInputRules.sanitizeInviteCode(it) },
                        modifier = Modifier.fillMaxWidth(),
                        label = { Text("Код из 10 символов") },
                        singleLine = true
                    )
                    OutlinedButton(
                        onClick = {
                            scope.launch {
                                loading = true
                                status = ""
                                try {
                                    val pairId = SupabaseClient.acceptInvite(currentToken(), inviteCode)
                                    store.writeText("supabase_pair_id", pairId)
                                    status = "Подключение пары подтверждено. ID пространства: $pairId"
                                    inviteCode = ""
                                } catch (error: Exception) {
                                    status = error.message ?: "Не удалось принять приглашение."
                                } finally { loading = false }
                            }
                        },
                        enabled = !loading && DuoInputRules.isValidInviteCode(inviteCode),
                        modifier = Modifier.fillMaxWidth()
                    ) { Text("Подключиться по коду") }
                    TextButton(onClick = {
                        scope.launch {
                            loading = true
                            try {
                                val queued = DuoOutboxDatabase.get(DuoApplication.appContext).outbox().totalCount()
                                if (queued > 0) {
                                    status = "Выход временно недоступен: в защищённой очереди осталось $queued изменений. Подключитесь к интернету и дождитесь синхронизации, чтобы не потерять их."
                                    return@launch
                                }
                                if (accessToken.isNotBlank()) SupabaseClient.signOut(accessToken)
                                store.writeText("supabase_access_token", "")
                                store.writeText("supabase_refresh_token", "")
                                store.writeText("supabase_user_id", "")
                                store.writeText("supabase_pair_id", "")
                                accessToken = ""
                                refreshToken = ""
                                createdCode = ""
                                qrBitmap = null
                                status = "Вы вышли из аккаунта."
                            } catch (error: Exception) {
                                status = error.message ?: "Не удалось безопасно выйти из аккаунта."
                            } finally {
                                loading = false
                            }
                        }
                    }, enabled = !loading) {
                        Icon(Icons.Rounded.Logout, contentDescription = null)
                        Spacer(Modifier.width(6.dp))
                        Text("Выйти")
                    }
                }
            }
        }
        if (status.isNotBlank()) {
            Text(status, color = MaterialTheme.colorScheme.primary, fontSize = 13.sp)
        }
        Text(
            "Коды приглашения одноразовые и действуют 24 часа. Пароль не сохраняется в приложении.",
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            style = MaterialTheme.typography.bodySmall
        )
    }
}

private fun createInviteQr(value: String): Bitmap? = runCatching {
    val matrix = MultiFormatWriter().encode(value, BarcodeFormat.QR_CODE, 512, 512)
    Bitmap.createBitmap(512, 512, Bitmap.Config.ARGB_8888).apply {
        for (y in 0 until 512) {
            for (x in 0 until 512) {
                setPixel(x, y, if (matrix[x, y]) Color.BLACK else Color.WHITE)
            }
        }
    }
}.getOrNull()
