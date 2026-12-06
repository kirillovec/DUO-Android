package com.duo.app.data

import com.duo.app.BuildConfig
import java.io.OutputStream
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream
import java.net.URLEncoder
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.io.IOException
import java.io.ByteArrayOutputStream
import java.net.HttpURLConnection
import java.net.URL
import java.util.UUID

data class DuoAuthSession(
    val accessToken: String?,
    val refreshToken: String?,
    val userId: String?
)

data class DuoInvite(
    val pairId: String,
    val code: String,
    val expiresAt: String
)

data class DuoMessage(
    val id: String,
    val senderId: String,
    val body: String,
    val createdAt: String
)

data class DuoMemory(val id: String, val title: String, val note: String, val mediaPath: String?, val createdAt: String)
data class DuoPhotoUploadResult(val path: String, val queued: Boolean)
data class DuoTask(val id: String, val title: String, val details: String, val done: Boolean, val createdAt: String)
data class DuoWish(val id: String, val title: String, val done: Boolean, val createdAt: String)
data class DuoMood(val id: String, val userId: String, val mood: Int, val note: String, val createdAt: String)
data class DuoShoppingItem(val id: String, val title: String, val quantity: String, val bought: Boolean, val createdAt: String)
data class DuoAnswer(val id: String, val questionKey: String, val userId: String, val answer: String, val createdAt: String)
data class DuoEvent(val id: String, val title: String, val details: String, val startsAt: String, val createdAt: String)
data class DuoExpense(val id: String, val title: String, val amountMinor: Long, val currency: String, val spentAt: String)

class DuoHttpException(val statusCode: Int, message: String) : IOException(message)
class QueuedOfflineException : IOException("Нет соединения. Изменение сохранено в защищённой очереди и будет отправлено автоматически.")

object SupabaseClient {
    // Supabase rotates refresh tokens. Reuse a refresh result briefly when two
    // UI screens race with the same persisted token.
    private val refreshMutex = Mutex()
    private var lastRefreshInput: String? = null
    private var lastRefreshSession: DuoAuthSession? = null
    private var lastRefreshAtMs: Long = 0L

    val isConfigured: Boolean
        get() = BuildConfig.SUPABASE_URL.isNotBlank() &&
            BuildConfig.SUPABASE_PUBLISHABLE_KEY.isNotBlank()

    suspend fun signUp(email: String, password: String): DuoAuthSession =
        authRequest("signup", JSONObject().put("email", email).put("password", password))

    suspend fun signIn(email: String, password: String): DuoAuthSession =
        authRequest("token?grant_type=password", JSONObject().put("email", email).put("password", password))

    suspend fun refreshSession(refreshToken: String): DuoAuthSession = refreshMutex.withLock {
        val now = System.currentTimeMillis()
        if (refreshToken == lastRefreshInput && now - lastRefreshAtMs < 10_000L) {
            lastRefreshSession?.let { return@withLock it }
        }

        val refreshed = try {
            authRequest(
                "token?grant_type=refresh_token",
                JSONObject().put("refresh_token", refreshToken)
            )
        } catch (error: IOException) {
            if (error is DuoHttpException) throw error
            // A network outage must not prevent use of a still-valid access token.
            // If that token is expired, the subsequent protected request returns 401
            // and is deliberately not served from the offline cache.
            val store = LocalStore(com.duo.app.DuoApplication.appContext)
            val cachedAccessToken = store.readText("supabase_access_token")
            if (cachedAccessToken.isBlank()) throw error
            DuoAuthSession(
                accessToken = cachedAccessToken,
                refreshToken = refreshToken,
                userId = store.readText("supabase_user_id").takeIf { it.isNotBlank() }
            )
        }
        lastRefreshInput = refreshToken
        lastRefreshSession = refreshed
        lastRefreshAtMs = System.currentTimeMillis()
        refreshed
    }

    suspend fun signOut(accessToken: String) {
        try {
            request("/auth/v1/logout", JSONObject(), accessToken)
        } finally {
            refreshMutex.withLock {
                lastRefreshInput = null
                lastRefreshSession = null
                lastRefreshAtMs = 0L
            }
            runCatching { DuoOfflineQueue.clearCache(com.duo.app.DuoApplication.appContext) }
        }
    }

    suspend fun loadMessages(pairId: String, accessToken: String): List<DuoMessage> {
        val raw = getCachedRequest(
            pairId, "messages",
            "/rest/v1/duo_messages?select=id,sender_id,body,created_at&pair_id=eq.$pairId&order=created_at.asc",
            accessToken
        )
        val rows = JSONArray(raw)
        return buildList {
            for (index in 0 until rows.length()) {
                val row = rows.getJSONObject(index)
                add(
                    DuoMessage(
                        id = row.getString("id"),
                        senderId = row.optString("sender_id"),
                        body = row.getString("body"),
                        createdAt = row.getString("created_at")
                    )
                )
            }
        }
    }

    suspend fun sendMessage(pairId: String, senderId: String, body: String, accessToken: String): DuoMessage {
        val id = UUID.randomUUID().toString()
        val raw = request(
            "/rest/v1/duo_messages?on_conflict=id&select=id,sender_id,body,created_at",
            JSONObject()
                .put("id", id)
                .put("pair_id", pairId)
                .put("sender_id", senderId)
                .put("body", body),
            accessToken,
            "resolution=ignore-duplicates,return=representation",
            queueOnNetworkFailure = true
        )
        val rows = JSONArray(raw)
        if (rows.length() == 0) throw IOException("Сервер не подтвердил отправку сообщения")
        val row = rows.getJSONObject(0)
        return DuoMessage(
            id = row.getString("id"),
            senderId = row.getString("sender_id"),
            body = row.getString("body"),
            createdAt = row.getString("created_at")
        )
    }

    suspend fun uploadMemoryPhoto(
        pairId: String,
        userId: String,
        fileName: String,
        mimeType: String,
        bytes: ByteArray,
        accessToken: String
    ): DuoPhotoUploadResult {
        if (!isConfigured) throw IOException("Supabase не настроен.")
        if (bytes.size > 20 * 1024 * 1024) throw IOException("Фото больше 20 МБ.")
        val objectPath = "$pairId/$userId/$fileName"
        return try {
            uploadPhotoObject(objectPath, mimeType, bytes, accessToken, upsert = false)
            DuoPhotoUploadResult(objectPath, queued = false)
        } catch (error: IOException) {
            val retryable = error !is DuoHttpException ||
                error.statusCode == 401 || error.statusCode == 429 || error.statusCode >= 500
            val queued = retryable && runCatching {
                DuoOfflineQueue.enqueuePhoto(
                    com.duo.app.DuoApplication.appContext,
                    objectPath,
                    mimeType,
                    bytes
                )
            }.getOrDefault(false)
            if (queued) DuoPhotoUploadResult(objectPath, queued = true) else throw error
        }
    }

    internal suspend fun replayQueuedPhotoUpload(
        objectPath: String,
        mimeType: String,
        bytes: ByteArray,
        accessToken: String
    ) {
        uploadPhotoObject(objectPath, mimeType, bytes, accessToken, upsert = true)
    }

    private suspend fun uploadPhotoObject(
        objectPath: String,
        mimeType: String,
        bytes: ByteArray,
        accessToken: String,
        upsert: Boolean
    ) = withContext(Dispatchers.IO) {
        val endpoint = BuildConfig.SUPABASE_URL.trimEnd('/') +
            "/storage/v1/object/duo-private/$objectPath"
        val connection = (URL(endpoint).openConnection() as HttpURLConnection).apply {
            requestMethod = "POST"
            connectTimeout = 20_000
            readTimeout = 30_000
            doOutput = true
            setRequestProperty("apikey", BuildConfig.SUPABASE_PUBLISHABLE_KEY)
            setRequestProperty("Authorization", "Bearer $accessToken")
            setRequestProperty("Content-Type", mimeType)
            setRequestProperty("x-upsert", upsert.toString())
        }
        try {
            connection.outputStream.use { it.write(bytes) }
            val status = connection.responseCode
            if (status !in 200..299) {
                val response = connection.errorStream?.bufferedReader()?.use { it.readText() }.orEmpty()
                val message = runCatching {
                    JSONObject(response).optString("message").ifBlank { "Ошибка загрузки фото: HTTP $status" }
                }.getOrDefault("Ошибка загрузки фото: HTTP $status")
                throw DuoHttpException(status, message)
            }
        } finally {
            connection.disconnect()
        }
    }

    suspend fun downloadMemoryPhoto(objectPath: String, accessToken: String): ByteArray =
        withContext(Dispatchers.IO) {
            if (!isConfigured) throw IOException("Supabase не настроен.")
            val endpoint = BuildConfig.SUPABASE_URL.trimEnd('/') + "/storage/v1/object/authenticated/duo-private/$objectPath"
            val connection = (URL(endpoint).openConnection() as HttpURLConnection).apply {
                requestMethod = "GET"
                connectTimeout = 15_000
                readTimeout = 30_000
                setRequestProperty("apikey", BuildConfig.SUPABASE_PUBLISHABLE_KEY)
                setRequestProperty("Authorization", "Bearer $accessToken")
            }
            try {
                val status = connection.responseCode
                if (status !in 200..299) throw IOException("Не удалось загрузить фото: HTTP $status")
                val maxPhotoBytes = 25L * 1024L * 1024L
                val declaredLength = connection.getHeaderFieldLong("Content-Length", -1L)
                if (declaredLength > maxPhotoBytes) {
                    throw IOException("Фото превышает допустимый размер 25 МБ для экспорта.")
                }
                connection.inputStream.use { input ->
                    ByteArrayOutputStream().use { output ->
                        val buffer = ByteArray(16 * 1024)
                        var total = 0L
                        while (true) {
                            val count = input.read(buffer)
                            if (count < 0) break
                            total += count
                            if (total > maxPhotoBytes) {
                                throw IOException("Фото превышает допустимый размер 25 МБ для экспорта.")
                            }
                            output.write(buffer, 0, count)
                        }
                        output.toByteArray()
                    }
                }
            } finally { connection.disconnect() }
        }

    suspend fun loadMemories(pairId: String, accessToken: String): List<DuoMemory> {
        val rows = JSONArray(getCachedRequest(
            pairId, "memories",
            "/rest/v1/duo_memories?select=id,title,note,media_path,created_at&pair_id=eq.$pairId&order=created_at.asc",
            accessToken
        ))
        return buildList {
            for (i in 0 until rows.length()) {
                val row = rows.getJSONObject(i)
                add(DuoMemory(row.getString("id"), row.optString("title"), row.optString("note"), row.optString("media_path").takeIf { it.isNotBlank() && it != "null" }, row.getString("created_at")))
            }
        }
    }

    suspend fun createMemory(pairId: String, userId: String, title: String, accessToken: String, mediaPath: String? = null): DuoMemory {
        val id = UUID.randomUUID().toString()
        val rows = JSONArray(request(
            "/rest/v1/duo_memories?on_conflict=id&select=id,title,note,media_path,created_at",
            JSONObject().put("id", id).put("pair_id", pairId).put("created_by", userId).put("title", title).put("note", "").apply { if (mediaPath != null) put("media_path", mediaPath) },
            accessToken,
            "resolution=ignore-duplicates,return=representation",
            queueOnNetworkFailure = true
        ))
        if (rows.length() == 0) throw IOException("Сервер не подтвердил сохранение воспоминания")
        val row = rows.getJSONObject(0)
        return DuoMemory(row.getString("id"), row.optString("title"), row.optString("note"), row.optString("media_path").takeIf { it.isNotBlank() && it != "null" }, row.getString("created_at"))
    }

    suspend fun loadTasks(pairId: String, accessToken: String): List<DuoTask> {
        val rows = JSONArray(getCachedRequest(
            pairId, "tasks",
            "/rest/v1/duo_tasks?select=id,title,details,is_done,created_at&pair_id=eq.$pairId&order=created_at.asc",
            accessToken
        ))
        val pendingDeletes = runCatching { DuoOfflineQueue.pendingDeleteIds(com.duo.app.DuoApplication.appContext, "duo_tasks") }.getOrDefault(emptySet())
        return buildList {
            for (i in 0 until rows.length()) {
                val row = rows.getJSONObject(i)
                val id = row.getString("id")
                if (id !in pendingDeletes) add(DuoTask(id, row.getString("title"), row.optString("details"), row.optBoolean("is_done"), row.getString("created_at")))
            }
        }
    }

    suspend fun createTask(pairId: String, userId: String, title: String, accessToken: String): DuoTask {
        val id = UUID.randomUUID().toString()
        val rows = JSONArray(request(
            "/rest/v1/duo_tasks?on_conflict=id&select=id,title,details,is_done,created_at",
            JSONObject().put("id", id).put("pair_id", pairId).put("created_by", userId).put("title", title),
            accessToken,
            "resolution=ignore-duplicates,return=representation",
            queueOnNetworkFailure = true
        ))
        if (rows.length() == 0) throw IOException("Сервер не подтвердил создание задачи")
        val row = rows.getJSONObject(0)
        return DuoTask(row.getString("id"), row.getString("title"), row.optString("details"), row.optBoolean("is_done"), row.getString("created_at"))
    }

    suspend fun deleteTask(taskId: String, accessToken: String) {
        deleteRequest("/rest/v1/duo_tasks?id=eq.${URLEncoder.encode(taskId, "UTF-8")}", accessToken, queueOnNetworkFailure = true)
    }

    suspend fun setTaskDone(taskId: String, done: Boolean, accessToken: String) {
        request(
            "/rest/v1/rpc/duo_set_task_done",
            JSONObject().put("input_task_id", taskId).put("input_is_done", done),
            accessToken,
            queueOnNetworkFailure = true
        )
    }

    suspend fun loadEvents(pairId: String, accessToken: String): List<DuoEvent> {
        val rows = JSONArray(getCachedRequest(
            pairId, "events",
            "/rest/v1/duo_events?select=id,title,details,starts_at,created_at&pair_id=eq.$pairId&order=starts_at.asc",
            accessToken
        ))
        val pendingDeletes = runCatching { DuoOfflineQueue.pendingDeleteIds(com.duo.app.DuoApplication.appContext, "duo_events") }.getOrDefault(emptySet())
        return buildList {
            for (i in 0 until rows.length()) {
                val row = rows.getJSONObject(i)
                val id = row.getString("id")
                if (id !in pendingDeletes) add(DuoEvent(id, row.getString("title"), row.optString("details"), row.getString("starts_at"), row.getString("created_at")))
            }
        }
    }

    suspend fun createEvent(pairId: String, userId: String, title: String, startsAt: String, accessToken: String): DuoEvent {
        val id = UUID.randomUUID().toString()
        val rows = JSONArray(request(
            "/rest/v1/duo_events?on_conflict=id&select=id,title,details,starts_at,created_at",
            JSONObject().put("id", id).put("pair_id", pairId).put("created_by", userId).put("title", title).put("starts_at", startsAt),
            accessToken,
            "resolution=ignore-duplicates,return=representation",
            queueOnNetworkFailure = true
        ))
        if (rows.length() == 0) throw IOException("Сервер не подтвердил создание события")
        val row = rows.getJSONObject(0)
        return DuoEvent(row.getString("id"), row.getString("title"), row.optString("details"), row.getString("starts_at"), row.getString("created_at"))
    }

    suspend fun deleteEvent(eventId: String, accessToken: String) {
        deleteRequest("/rest/v1/duo_events?id=eq.${URLEncoder.encode(eventId, "UTF-8")}", accessToken, queueOnNetworkFailure = true)
    }

    suspend fun loadExpenses(pairId: String, accessToken: String): List<DuoExpense> {
        val rows = JSONArray(getCachedRequest(
            pairId, "expenses",
            "/rest/v1/duo_expenses?select=id,title,amount_minor,currency,spent_at&pair_id=eq.$pairId&order=spent_at.desc",
            accessToken
        ))
        return buildList {
            for (i in 0 until rows.length()) {
                val row = rows.getJSONObject(i)
                add(DuoExpense(row.getString("id"), row.getString("title"), row.getLong("amount_minor"), row.optString("currency", "RUB"), row.getString("spent_at")))
            }
        }
    }

    suspend fun createExpense(pairId: String, userId: String, title: String, amountMinor: Long, spentAt: String, accessToken: String): DuoExpense {
        val id = UUID.randomUUID().toString()
        val rows = JSONArray(request(
            "/rest/v1/duo_expenses?on_conflict=id&select=id,title,amount_minor,currency,spent_at",
            JSONObject().put("id", id).put("pair_id", pairId).put("created_by", userId).put("title", title)
                .put("amount_minor", amountMinor).put("currency", "RUB").put("spent_at", spentAt),
            accessToken,
            "resolution=ignore-duplicates,return=representation",
            queueOnNetworkFailure = true
        ))
        if (rows.length() == 0) throw IOException("Сервер не подтвердил расход")
        val row = rows.getJSONObject(0)
        return DuoExpense(row.getString("id"), row.getString("title"), row.getLong("amount_minor"), row.optString("currency", "RUB"), row.getString("spent_at"))
    }

    suspend fun loadShoppingItems(pairId: String, accessToken: String): List<DuoShoppingItem> {
        val rows = JSONArray(getCachedRequest(
            pairId, "shopping",
            "/rest/v1/duo_shopping_items?select=id,title,quantity,is_bought,created_at&pair_id=eq.$pairId&order=created_at.asc",
            accessToken
        ))
        val pendingDeletes = runCatching { DuoOfflineQueue.pendingDeleteIds(com.duo.app.DuoApplication.appContext, "duo_shopping_items") }.getOrDefault(emptySet())
        return buildList {
            for (i in 0 until rows.length()) {
                val row = rows.getJSONObject(i)
                val id = row.getString("id")
                if (id !in pendingDeletes) add(DuoShoppingItem(id, row.getString("title"), row.optString("quantity"), row.optBoolean("is_bought"), row.getString("created_at")))
            }
        }
    }

    suspend fun createShoppingItem(pairId: String, userId: String, title: String, accessToken: String): DuoShoppingItem {
        val id = UUID.randomUUID().toString()
        val rows = JSONArray(request(
            "/rest/v1/duo_shopping_items?on_conflict=id&select=id,title,quantity,is_bought,created_at",
            JSONObject().put("id", id).put("pair_id", pairId).put("created_by", userId).put("title", title),
            accessToken,
            "resolution=ignore-duplicates,return=representation",
            queueOnNetworkFailure = true
        ))
        if (rows.length() == 0) throw IOException("Сервер не подтвердил добавление покупки")
        val row = rows.getJSONObject(0)
        return DuoShoppingItem(row.getString("id"), row.getString("title"), row.optString("quantity"), row.optBoolean("is_bought"), row.getString("created_at"))
    }

    suspend fun deleteShoppingItem(itemId: String, accessToken: String) {
        deleteRequest("/rest/v1/duo_shopping_items?id=eq.${URLEncoder.encode(itemId, "UTF-8")}", accessToken, queueOnNetworkFailure = true)
    }

    suspend fun setShoppingBought(itemId: String, bought: Boolean, accessToken: String) {
        request(
            "/rest/v1/rpc/duo_set_shopping_bought",
            JSONObject().put("input_item_id", itemId).put("input_is_bought", bought),
            accessToken,
            queueOnNetworkFailure = true
        )
    }

    suspend fun loadAnswers(pairId: String, accessToken: String): List<DuoAnswer> {
        val rows = JSONArray(getCachedRequest(
            pairId, "answers",
            "/rest/v1/duo_answers?select=id,question_key,user_id,answer,created_at&pair_id=eq.$pairId&order=created_at.desc&limit=50",
            accessToken
        ))
        return buildList {
            for (i in 0 until rows.length()) {
                val row = rows.getJSONObject(i)
                add(DuoAnswer(row.getString("id"), row.getString("question_key"), row.optString("user_id"), row.getString("answer"), row.getString("created_at")))
            }
        }
    }

    suspend fun createAnswer(pairId: String, userId: String, questionKey: String, answer: String, accessToken: String): DuoAnswer {
        val rows = JSONArray(request(
            "/rest/v1/duo_answers?on_conflict=pair_id,user_id,question_key&select=id,question_key,user_id,answer,created_at",
            JSONObject().put("pair_id", pairId).put("user_id", userId)
                .put("question_key", questionKey).put("answer", answer),
            accessToken,
            "resolution=merge-duplicates,return=representation",
            queueOnNetworkFailure = true
        ))
        if (rows.length() == 0) throw IOException("Сервер не подтвердил сохранение ответа")
        val row = rows.getJSONObject(0)
        return DuoAnswer(row.getString("id"), row.getString("question_key"), row.getString("user_id"), row.getString("answer"), row.getString("created_at"))
    }

    suspend fun loadMoods(pairId: String, accessToken: String): List<DuoMood> {
        val rows = JSONArray(getCachedRequest(
            pairId, "moods",
            "/rest/v1/duo_moods?select=id,user_id,mood,note,created_at&pair_id=eq.$pairId&order=created_at.desc&limit=10",
            accessToken
        ))
        return buildList {
            for (i in 0 until rows.length()) {
                val row = rows.getJSONObject(i)
                add(DuoMood(row.getString("id"), row.optString("user_id"), row.getInt("mood"), row.optString("note"), row.getString("created_at")))
            }
        }
    }

    suspend fun recordMood(pairId: String, userId: String, mood: Int, accessToken: String) {
        val id = UUID.randomUUID().toString()
        request(
            "/rest/v1/duo_moods?on_conflict=id",
            JSONObject().put("id", id).put("pair_id", pairId).put("user_id", userId).put("mood", mood),
            accessToken,
            "resolution=ignore-duplicates,return=minimal",
            queueOnNetworkFailure = true
        )
    }

    suspend fun loadWishes(pairId: String, accessToken: String): List<DuoWish> {
        val rows = JSONArray(getCachedRequest(
            pairId, "wishes",
            "/rest/v1/duo_wishes?select=id,title,is_done,created_at&pair_id=eq.$pairId&order=created_at.asc",
            accessToken
        ))
        val pendingDeletes = runCatching { DuoOfflineQueue.pendingDeleteIds(com.duo.app.DuoApplication.appContext, "duo_wishes") }.getOrDefault(emptySet())
        return buildList {
            for (i in 0 until rows.length()) {
                val row = rows.getJSONObject(i)
                val id = row.getString("id")
                if (id !in pendingDeletes) add(DuoWish(id, row.getString("title"), row.optBoolean("is_done"), row.getString("created_at")))
            }
        }
    }

    suspend fun createWish(pairId: String, userId: String, title: String, accessToken: String): DuoWish {
        val id = UUID.randomUUID().toString()
        val rows = JSONArray(request(
            "/rest/v1/duo_wishes?on_conflict=id&select=id,title,is_done,created_at",
            JSONObject().put("id", id).put("pair_id", pairId).put("created_by", userId).put("title", title),
            accessToken,
            "resolution=ignore-duplicates,return=representation",
            queueOnNetworkFailure = true
        ))
        if (rows.length() == 0) throw IOException("Сервер не подтвердил сохранение желания")
        val row = rows.getJSONObject(0)
        return DuoWish(row.getString("id"), row.getString("title"), row.optBoolean("is_done"), row.getString("created_at"))
    }

    suspend fun deleteWish(wishId: String, accessToken: String) {
        deleteRequest("/rest/v1/duo_wishes?id=eq.${URLEncoder.encode(wishId, "UTF-8")}", accessToken, queueOnNetworkFailure = true)
    }

    suspend fun setWishDone(wishId: String, done: Boolean, accessToken: String) {
        request(
            "/rest/v1/rpc/duo_set_wish_done",
            JSONObject().put("input_wish_id", wishId).put("input_is_done", done),
            accessToken,
            queueOnNetworkFailure = true
        )
    }

    suspend fun writeCloudExport(pairId: String, accessToken: String, outputStream: OutputStream) =
        withContext(Dispatchers.IO) {
            val safePairId = URLEncoder.encode(pairId, "UTF-8")
            val tableNames = listOf(
                "duo_pairs", "duo_pair_members", "duo_messages", "duo_memories",
                "duo_tasks", "duo_events", "duo_shopping_items", "duo_expenses",
                "duo_moods", "duo_wishes", "duo_answers"
            )
            val photoPaths = mutableListOf<String>()
            val exportedAt = java.time.Instant.now().toString()
            val authUser = JSONObject(getRequest("/auth/v1/user", accessToken))
            val zip = ZipOutputStream(outputStream.buffered())
            try {
                for (table in tableNames) {
                    zip.putNextEntry(ZipEntry("data/$table.json"))
                    zip.write("[".toByteArray(Charsets.UTF_8))
                    var offset = 0
                    var first = true
                    while (true) {
                        val order = when (table) {
                            "duo_pair_members" -> "&order=joined_at.asc,user_id.asc"
                            "duo_pairs" -> "&order=id.asc"
                            else -> "&order=created_at.asc,id.asc"
                        }
                        val query = when (table) {
                            "duo_pairs" -> "/rest/v1/duo_pairs?select=id,name,created_by,created_at&id=eq.$safePairId&limit=1000&offset=$offset$order"
                            else -> "/rest/v1/$table?select=*&pair_id=eq.$safePairId&limit=1000&offset=$offset$order"
                        }
                        val page = JSONArray(getRequest(query, accessToken))
                        for (index in 0 until page.length()) {
                            val row = page.getJSONObject(index)
                            if (table == "duo_memories") {
                                row.optString("media_path")
                                    .takeIf { it.isNotBlank() && it != "null" }
                                    ?.let(photoPaths::add)
                            }
                            if (!first) zip.write(",".toByteArray(Charsets.UTF_8))
                            zip.write(row.toString().toByteArray(Charsets.UTF_8))
                            first = false
                        }
                        if (page.length() < 1000) break
                        offset += page.length()
                    }
                    zip.write("]".toByteArray(Charsets.UTF_8))
                    zip.closeEntry()
                }

                val photoManifest = JSONArray()
                var totalPhotoBytes = 0L
                photoPaths.distinct().forEachIndexed { index, path ->
                    val bytes = downloadMemoryPhoto(path, accessToken)
                    totalPhotoBytes += bytes.size
                    if (totalPhotoBytes > 500L * 1024L * 1024L) {
                        throw IOException("Общий размер фотографий превышает лимит экспорта 500 МБ.")
                    }
                    val safeName = path.substringAfterLast('/')
                        .replace(Regex("[^A-Za-z0-9._-]"), "_")
                        .ifBlank { "photo" }
                    val archivePath = "photos/${index + 1}-$safeName"
                    zip.putNextEntry(ZipEntry(archivePath))
                    zip.write(bytes)
                    zip.closeEntry()
                    photoManifest.put(
                        JSONObject()
                            .put("storagePath", path)
                            .put("archivePath", archivePath)
                            .put("sizeBytes", bytes.size)
                            .put("mimeType", when {
                                path.endsWith(".png", true) -> "image/png"
                                path.endsWith(".webp", true) -> "image/webp"
                                path.endsWith(".heic", true) -> "image/heic"
                                else -> "image/jpeg"
                            })
                    )
                }

                val manifest = JSONObject()
                    .put("format", "duo-cloud-export-v1")
                    .put("exportedAt", exportedAt)
                    .put("pairId", pairId)
                    .put("account", authUser)
                    .put("tables", JSONArray(tableNames))
                    .put("photos", photoManifest)
                zip.putNextEntry(ZipEntry("manifest.json"))
                zip.write(manifest.toString(2).toByteArray(Charsets.UTF_8))
                zip.closeEntry()
                zip.finish()
            } finally {
                zip.close()
            }
        }

    suspend fun deleteCloudAccount(accessToken: String) {
        val response = JSONObject(request("/functions/v1/delete-account", JSONObject(), accessToken))
        if (!response.optBoolean("deleted")) {
            throw IOException(response.optString("error").ifBlank { "Сервер не подтвердил удаление аккаунта" })
        }
    }

    suspend fun createInvite(accessToken: String): DuoInvite {
        val raw = request(
            "/rest/v1/rpc/duo_create_pair_invite",
            JSONObject(),
            accessToken
        )
        val rows = JSONArray(raw)
        if (rows.length() == 0) throw IOException("Сервер не вернул код приглашения")
        val row = rows.getJSONObject(0)
        return DuoInvite(
            pairId = row.getString("pair_id"),
            code = row.getString("invite_code"),
            expiresAt = row.getString("expires_at")
        )
    }

    suspend fun acceptInvite(accessToken: String, code: String): String {
        val raw = request(
            "/rest/v1/rpc/duo_accept_pair_invite",
            JSONObject().put("input_code", code.trim().uppercase()),
            accessToken
        )
        return raw.trim().removeSurrounding("\"").ifBlank {
            throw IOException("Сервер не подтвердил подключение пары")
        }
    }

    private suspend fun authRequest(path: String, body: JSONObject): DuoAuthSession {
        val response = JSONObject(request("/auth/v1/$path", body, null))
        val user = response.optJSONObject("user")
        return DuoAuthSession(
            accessToken = response.optString("access_token").takeIf { it.isNotBlank() },
            refreshToken = response.optString("refresh_token").takeIf { it.isNotBlank() },
            userId = user?.optString("id")?.takeIf { it.isNotBlank() }
        )
    }


    private suspend fun getRequest(path: String, accessToken: String): String =
        withContext(Dispatchers.IO) {
            if (!isConfigured) throw IOException("Supabase не настроен.")
            val endpoint = BuildConfig.SUPABASE_URL.trimEnd('/') + path
            val connection = (URL(endpoint).openConnection() as HttpURLConnection).apply {
                requestMethod = "GET"
                connectTimeout = 15_000
                readTimeout = 20_000
                setRequestProperty("apikey", BuildConfig.SUPABASE_PUBLISHABLE_KEY)
                setRequestProperty("Authorization", "Bearer $accessToken")
                setRequestProperty("Accept", "application/json")
            }
            try {
                val status = connection.responseCode
                val stream = if (status in 200..299) connection.inputStream else connection.errorStream
                val response = stream?.bufferedReader(Charsets.UTF_8)?.use { it.readText() }.orEmpty()
                if (status !in 200..299) {
                    val message = runCatching {
                        val json = JSONObject(response)
                        json.optString("message").ifBlank { json.optString("hint").ifBlank { "HTTP $status" } }
                    }.getOrDefault("HTTP $status")
                    throw DuoHttpException(status, message)
                }
                response
            } finally {
                connection.disconnect()
            }
        }

    private suspend fun getCachedRequest(pairId: String, collection: String, path: String, accessToken: String): String {
        val cacheKey = "$collection:$pairId"
        return try {
            getRequest(path, accessToken).also { response ->
                runCatching {
                    DuoOfflineQueue.cacheResponse(
                        com.duo.app.DuoApplication.appContext,
                        cacheKey,
                        pairId,
                        response
                    )
                }
            }
        } catch (error: DuoHttpException) {
            if (error.statusCode in 400..499 && error.statusCode != 429) throw error
            runCatching {
                DuoOfflineQueue.readCachedResponse(
                    com.duo.app.DuoApplication.appContext,
                    cacheKey,
                    pairId
                )
            }.getOrNull() ?: throw error
        } catch (error: IOException) {
            runCatching {
                DuoOfflineQueue.readCachedResponse(
                    com.duo.app.DuoApplication.appContext,
                    cacheKey,
                    pairId
                )
            }.getOrNull() ?: throw error
        }
    }

    internal suspend fun replayQueuedRequest(path: String, payloadJson: String, prefer: String, accessToken: String) {
        request(path, JSONObject(payloadJson), accessToken, prefer, queueOnNetworkFailure = false)
    }

    internal suspend fun replayQueuedDeleteRequest(path: String, accessToken: String) {
        deleteRequest(path, accessToken, queueOnNetworkFailure = false)
    }

    private suspend fun deleteRequest(path: String, accessToken: String, queueOnNetworkFailure: Boolean): String =
        withContext(Dispatchers.IO) {
            if (!isConfigured) throw IOException("Supabase не настроен.")
            val endpoint = BuildConfig.SUPABASE_URL.trimEnd('/') + path
            val connection = (URL(endpoint).openConnection() as HttpURLConnection).apply {
                requestMethod = "DELETE"
                connectTimeout = 15_000
                readTimeout = 20_000
                setRequestProperty("apikey", BuildConfig.SUPABASE_PUBLISHABLE_KEY)
                setRequestProperty("Authorization", "Bearer $accessToken")
                setRequestProperty("Accept", "application/json")
                setRequestProperty("Prefer", "return=minimal")
            }

            try {
                val status = connection.responseCode
                val stream = if (status in 200..299) connection.inputStream else connection.errorStream
                val response = stream?.bufferedReader(Charsets.UTF_8)?.use { it.readText() }.orEmpty()
                if (status !in 200..299) {
                    val message = runCatching {
                        val json = JSONObject(response)
                        json.optString("message").ifBlank { json.optString("hint").ifBlank { "HTTP $status" } }
                    }.getOrDefault("HTTP $status")
                    throw DuoHttpException(status, message)
                }
                response
            } catch (error: IOException) {
                if (queueOnNetworkFailure && accessToken.isNotBlank() && (error !is DuoHttpException || error.statusCode == 401 || error.statusCode == 429 || error.statusCode >= 500)) {
                    val queued = runCatching {
                        DuoOfflineQueue.enqueueDelete(
                            com.duo.app.DuoApplication.appContext,
                            path
                        )
                    }.getOrDefault(false)
                    if (queued) throw QueuedOfflineException()
                }
                throw error
            } finally {
                connection.disconnect()
            }
        }

    private suspend fun request(
        path: String,
        body: JSONObject,
        accessToken: String?,
        prefer: String? = null,
        queueOnNetworkFailure: Boolean = false
    ): String = withContext(Dispatchers.IO) {
            if (!isConfigured) throw IOException("Supabase не настроен. Добавьте URL и publishable key в настройки сборки.")
            val endpoint = BuildConfig.SUPABASE_URL.trimEnd('/') + path
            val connection = (URL(endpoint).openConnection() as HttpURLConnection).apply {
                requestMethod = "POST"
                connectTimeout = 15_000
                readTimeout = 20_000
                doOutput = true
                setRequestProperty("apikey", BuildConfig.SUPABASE_PUBLISHABLE_KEY)
                setRequestProperty("Content-Type", "application/json")
                setRequestProperty("Accept", "application/json")
                if (!prefer.isNullOrBlank()) setRequestProperty("Prefer", prefer)
                if (!accessToken.isNullOrBlank()) {
                    setRequestProperty("Authorization", "Bearer $accessToken")
                }
            }

            try {
                connection.outputStream.use {
                    it.write(body.toString().toByteArray(Charsets.UTF_8))
                }
                val status = connection.responseCode
                val stream = if (status in 200..299) connection.inputStream else connection.errorStream
                val response = stream?.bufferedReader(Charsets.UTF_8)?.use { it.readText() }.orEmpty()
                if (status !in 200..299) {
                    val message = runCatching {
                        val json = JSONObject(response)
                        json.optString("msg").ifBlank {
                            json.optString("message").ifBlank {
                                json.optString("error_description").ifBlank { "HTTP $status" }
                            }
                        }
                    }.getOrDefault("HTTP $status")
                    throw DuoHttpException(status, message)
                }
                response
            } catch (error: IOException) {
                if (queueOnNetworkFailure && !accessToken.isNullOrBlank() && (error !is DuoHttpException || error.statusCode == 401 || error.statusCode == 429 || error.statusCode >= 500)) {
                    val queued = runCatching {
                        DuoOfflineQueue.enqueue(
                            com.duo.app.DuoApplication.appContext,
                            path,
                            body.toString(),
                            prefer.orEmpty()
                        )
                    }.getOrDefault(false)
                    if (queued) throw QueuedOfflineException()
                }
                throw error
            } finally {
                connection.disconnect()
            }
        }
}
