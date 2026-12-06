package com.duo.app.ui

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

@Composable
internal fun HomeScreen(
    onPair: () -> Unit,
    onSettings: () -> Unit,
    pairConnected: Boolean,
    messages: Int,
    memories: Int,
    tasks: Int,
    shopping: Int
) {
    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(22.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp)
    ) {
        item {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    "DUO",
                    color = MaterialTheme.colorScheme.primary,
                    fontSize = 15.sp,
                    fontWeight = FontWeight.Bold,
                    letterSpacing = 5.sp
                )
                Spacer(Modifier.weight(1f))
                IconButton(onClick = onSettings) {
                    Icon(Icons.Rounded.Settings, contentDescription = "Настройки и данные")
                }
            }
            Spacer(Modifier.height(18.dp))
            Text("Ваш общий мир.", fontSize = 30.sp, fontWeight = FontWeight.Bold)
            Text("Место, которое принадлежит только вам двоим.", color = muted, fontSize = 14.sp)
        }
        item {
            Card(
                colors = CardDefaults.cardColors(containerColor = Color(0xFF282139)),
                shape = RoundedCornerShape(24.dp),
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(Modifier.padding(20.dp)) {
                    Text("ВАШЕ ПРОСТРАНСТВО", color = Color(0xFFC9B7FF), fontSize = 11.sp, letterSpacing = 2.sp)
                    Spacer(Modifier.height(12.dp))
                    Text(
                        if (pairConnected) "Ваше пространство подключено" else "Создайте ваше пространство вдвоём",
                        fontSize = 21.sp,
                        fontWeight = FontWeight.SemiBold
                    )
                    Text(
                        if (pairConnected) "Приглашение принято. Следующий этап — синхронизация общих данных."
                        else "Войдите или зарегистрируйтесь, чтобы создать приглашение для второго участника.",
                        color = Color(0xFFD0C9DC),
                        fontSize = 13.sp
                    )
                    Spacer(Modifier.height(14.dp))
                    OutlinedButton(onClick = onPair, modifier = Modifier.fillMaxWidth()) {
                        Icon(Icons.Rounded.QrCode2, null)
                        Spacer(Modifier.width(8.dp))
                        Text(if (pairConnected) "Управлять подключением" else "Подключить второго")
                    }
                }
            }
        }
        item {
            SectionCard(
                "Ваши данные на устройстве",
                "$messages сообщений · $memories воспоминаний · $tasks дел · $shopping покупок",
                Icons.Rounded.Storage
            )
        }
        item {
            SectionCard(
                "Приватность",
                "При настроенном Supabase чат, воспоминания, задачи, покупки и желания доступны обоим участникам. Фото, календарь и бюджет ещё не подключены.",
                Icons.Rounded.Lock
            )
        }
        item {
            Text(
                "Вы можете пользоваться заметками, списком дел и личным черновиком чата уже сейчас.",
                color = muted,
                fontSize = 12.sp
            )
        }
    }
}
