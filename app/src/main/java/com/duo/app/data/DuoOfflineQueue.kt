package com.duo.app.data

import android.content.Context
import android.util.Base64
import androidx.room.Dao
import androidx.room.ColumnInfo
import androidx.room.Database
import androidx.room.migration.Migration
import androidx.sqlite.db.SupportSQLiteDatabase
import androidx.room.Entity
import androidx.room.Insert
import androidx.room.Index
import androidx.room.OnConflictStrategy
import androidx.room.PrimaryKey
import androidx.room.Query
import androidx.room.Room
import androidx.room.RoomDatabase
import androidx.security.crypto.EncryptedSharedPreferences
import androidx.security.crypto.MasterKey
import androidx.work.BackoffPolicy
import androidx.work.Constraints
import androidx.work.CoroutineWorker
import androidx.work.ExistingWorkPolicy
import androidx.work.NetworkType
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import net.sqlcipher.database.SQLiteDatabase
import net.sqlcipher.database.SupportFactory
import java.io.IOException
import java.security.SecureRandom
import java.util.UUID
import java.util.concurrent.TimeUnit

@Entity(tableName = "duo_outbox")
data class PendingDuoOperation(
    @PrimaryKey val operationId: String,
    val ownerUserId: String,
    val path: String,
    val payloadJson: String,
    val preferHeader: String,
    val createdAtMillis: Long,
    val attempts: Int = 0,
    val lastError: String? = null,
    val isPermanentFailure: Boolean = false,
    @ColumnInfo(defaultValue = "'json'") val operationType: String = "json",
    val payloadBytes: ByteArray? = null,
    val mimeType: String? = null
)

@Entity(tableName = "duo_cache", indices = [Index(value = ["ownerUserId", "pairId"])])
data class CachedDuoResponse(
    @PrimaryKey val cacheKey: String,
    val ownerUserId: String,
    val pairId: String,
    val payloadJson: String,
    val cachedAtMillis: Long
)

@Dao
interface DuoCacheDao {
    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun put(entry: CachedDuoResponse)

    @Query("SELECT payloadJson FROM duo_cache WHERE cacheKey = :cacheKey AND ownerUserId = :ownerUserId AND pairId = :pairId LIMIT 1")
    suspend fun get(cacheKey: String, ownerUserId: String, pairId: String): String?

    @Query("DELETE FROM duo_cache")
    suspend fun clearAll()
}

@Dao
interface DuoOutboxDao {
    @Insert(onConflict = OnConflictStrategy.IGNORE)
    suspend fun enqueue(operation: PendingDuoOperation)

    @Query("SELECT * FROM duo_outbox WHERE isPermanentFailure = 0 ORDER BY createdAtMillis ASC LIMIT 50")
    suspend fun pending(): List<PendingDuoOperation>

    @Query("UPDATE duo_outbox SET attempts = attempts + 1, lastError = :error, isPermanentFailure = :permanent WHERE operationId = :id")
    suspend fun recordFailure(id: String, error: String, permanent: Boolean)

    @Query("DELETE FROM duo_outbox WHERE operationId = :id")
    suspend fun remove(id: String)

    @Query("SELECT COUNT(*) FROM duo_outbox WHERE isPermanentFailure = 0")
    suspend fun pendingCount(): Int

    @Query("SELECT COUNT(*) FROM duo_outbox WHERE isPermanentFailure = 1")
    suspend fun failedCount(): Int

    @Query("SELECT path FROM duo_outbox WHERE ownerUserId = :ownerUserId AND operationType = 'delete' AND isPermanentFailure = 0")
    suspend fun pendingDeletePaths(ownerUserId: String): List<String>

    @Query("SELECT COUNT(*) FROM duo_outbox")
    suspend fun totalCount(): Int

    @Query("SELECT COALESCE(SUM(length(payloadBytes)), 0) FROM duo_outbox WHERE operationType = 'photo_upload'")
    suspend fun queuedPhotoBytes(): Long

    @Query("DELETE FROM duo_outbox WHERE isPermanentFailure = 1")
    suspend fun clearPermanentFailures()

    @Query("DELETE FROM duo_outbox")
    suspend fun clearAll()
}

@Database(entities = [PendingDuoOperation::class, CachedDuoResponse::class], version = 3, exportSchema = false)
abstract class DuoOutboxDatabase : RoomDatabase() {
    abstract fun outbox(): DuoOutboxDao
    abstract fun cache(): DuoCacheDao

    companion object {
        internal val MIGRATION_1_2 = object : Migration(1, 2) {
            override fun migrate(database: SupportSQLiteDatabase) {
                database.execSQL("ALTER TABLE duo_outbox ADD COLUMN operationType TEXT NOT NULL DEFAULT 'json'")
                database.execSQL("ALTER TABLE duo_outbox ADD COLUMN payloadBytes BLOB")
                database.execSQL("ALTER TABLE duo_outbox ADD COLUMN mimeType TEXT")
            }
        }

        internal val MIGRATION_2_3 = object : Migration(2, 3) {
            override fun migrate(database: SupportSQLiteDatabase) {
                database.execSQL(
                    "CREATE TABLE IF NOT EXISTS duo_cache (" +
                        "cacheKey TEXT NOT NULL PRIMARY KEY, " +
                        "ownerUserId TEXT NOT NULL, " +
                        "pairId TEXT NOT NULL, " +
                        "payloadJson TEXT NOT NULL, " +
                        "cachedAtMillis INTEGER NOT NULL)"
                )
                database.execSQL("CREATE INDEX IF NOT EXISTS index_duo_cache_ownerUserId_pairId ON duo_cache(ownerUserId, pairId)")
            }
        }

        @Volatile private var instance: DuoOutboxDatabase? = null

        fun get(context: Context): DuoOutboxDatabase = instance ?: synchronized(this) {
            instance ?: build(context.applicationContext).also { instance = it }
        }

        private fun build(context: Context): DuoOutboxDatabase {
            SQLiteDatabase.loadLibs(context)
            val masterKey = MasterKey.Builder(context)
                .setKeyScheme(MasterKey.KeyScheme.AES256_GCM)
                .build()
            @Suppress("DEPRECATION")
            val encryptedPrefs = EncryptedSharedPreferences.create(
                context,
                "duo_db_key_v1",
                masterKey,
                EncryptedSharedPreferences.PrefKeyEncryptionScheme.AES256_SIV,
                EncryptedSharedPreferences.PrefValueEncryptionScheme.AES256_GCM
            )
            var encoded = encryptedPrefs.getString("sqlcipher_passphrase", null)
            if (encoded.isNullOrBlank()) {
                val random = ByteArray(32).also { SecureRandom().nextBytes(it) }
                encoded = Base64.encodeToString(random, Base64.NO_WRAP)
                check(encryptedPrefs.edit().putString("sqlcipher_passphrase", encoded).commit()) {
                    "Could not persist encrypted database key"
                }
            }
            val passphrase = SQLiteDatabase.getBytes(encoded.toCharArray())
            return Room.databaseBuilder(context, DuoOutboxDatabase::class.java, "duo_outbox.db")
                .openHelperFactory(SupportFactory(passphrase))
                .addMigrations(MIGRATION_1_2, MIGRATION_2_3)
                .build()
        }
    }
}

object DuoOfflineQueue {
    fun schedule(context: Context) {
        val appContext = context.applicationContext
        val constraints = Constraints.Builder()
            .setRequiredNetworkType(NetworkType.CONNECTED)
            .build()
        val work = OneTimeWorkRequestBuilder<DuoOutboxWorker>()
            .setConstraints(constraints)
            .setBackoffCriteria(BackoffPolicy.EXPONENTIAL, 30, TimeUnit.SECONDS)
            .build()
        WorkManager.getInstance(appContext).enqueueUniqueWork(
            "duo-offline-outbox",
            ExistingWorkPolicy.APPEND_OR_REPLACE,
            work
        )
    }

    suspend fun clearPermanentFailures(context: Context) {
        withContext(Dispatchers.IO) { DuoOutboxDatabase.get(context.applicationContext).outbox().clearPermanentFailures() }
    }

    suspend fun clear(context: Context) {
        val appContext = context.applicationContext
        WorkManager.getInstance(appContext).cancelUniqueWork("duo-offline-outbox")
        withContext(Dispatchers.IO) {
            val database = DuoOutboxDatabase.get(appContext)
            database.outbox().clearAll()
            database.cache().clearAll()
        }
    }

    suspend fun cacheResponse(context: Context, cacheKey: String, pairId: String, payloadJson: String) {
        withContext(Dispatchers.IO) {
            if (payloadJson.toByteArray(Charsets.UTF_8).size > 5 * 1024 * 1024) return@withContext
            val appContext = context.applicationContext
            val ownerUserId = LocalStore(appContext).readText("supabase_user_id")
            if (ownerUserId.isBlank()) return@withContext
            DuoOutboxDatabase.get(appContext).cache().put(
                CachedDuoResponse(
                    cacheKey = cacheKey,
                    ownerUserId = ownerUserId,
                    pairId = pairId,
                    payloadJson = payloadJson,
                    cachedAtMillis = System.currentTimeMillis()
                )
            )
        }
    }

    suspend fun readCachedResponse(context: Context, cacheKey: String, pairId: String): String? =
        withContext(Dispatchers.IO) {
            val appContext = context.applicationContext
            val ownerUserId = LocalStore(appContext).readText("supabase_user_id")
            if (ownerUserId.isBlank()) return@withContext null
            DuoOutboxDatabase.get(appContext).cache().get(cacheKey, ownerUserId, pairId)
        }

    suspend fun pendingDeleteIds(context: Context, table: String): Set<String> =
        withContext(Dispatchers.IO) {
            val appContext = context.applicationContext
            val ownerUserId = LocalStore(appContext).readText("supabase_user_id")
            if (ownerUserId.isBlank()) return@withContext emptySet()
            DuoOutboxDatabase.get(appContext).outbox().pendingDeletePaths(ownerUserId)
                .asSequence()
                .filter { it.startsWith("/rest/v1/$table?") }
                .mapNotNull { path ->
                    Regex("[?&]id=eq\\.([^&]+)").find(path)?.groupValues?.getOrNull(1)
                }
                .toSet()
        }

    suspend fun clearCache(context: Context) {
        withContext(Dispatchers.IO) {
            DuoOutboxDatabase.get(context.applicationContext).cache().clearAll()
        }
    }

    suspend fun enqueuePhoto(
        context: Context,
        objectPath: String,
        mimeType: String,
        bytes: ByteArray
    ): Boolean = withContext(Dispatchers.IO) {
        if (bytes.isEmpty() || bytes.size > 20 * 1024 * 1024) return@withContext false
        val appContext = context.applicationContext
        val ownerUserId = LocalStore(appContext).readText("supabase_user_id")
        if (ownerUserId.isBlank()) return@withContext false
        val dao = DuoOutboxDatabase.get(appContext).outbox()
        if (dao.queuedPhotoBytes() + bytes.size > 200L * 1024L * 1024L) return@withContext false

        dao.enqueue(
            PendingDuoOperation(
                operationId = UUID.randomUUID().toString(),
                ownerUserId = ownerUserId,
                path = objectPath,
                payloadJson = "{}",
                preferHeader = "",
                createdAtMillis = System.currentTimeMillis(),
                operationType = "photo_upload",
                payloadBytes = bytes.copyOf(),
                mimeType = mimeType
            )
        )
        schedule(appContext)
        true
    }

    suspend fun enqueueDelete(context: Context, path: String): Boolean = withContext(Dispatchers.IO) {
        val appContext = context.applicationContext
        val ownerUserId = LocalStore(appContext).readText("supabase_user_id")
        if (ownerUserId.isBlank()) return@withContext false

        DuoOutboxDatabase.get(appContext).outbox().enqueue(
            PendingDuoOperation(
                operationId = UUID.randomUUID().toString(),
                ownerUserId = ownerUserId,
                path = path,
                payloadJson = "{}",
                preferHeader = "return=minimal",
                createdAtMillis = System.currentTimeMillis(),
                operationType = "delete"
            )
        )
        schedule(appContext)
        true
    }

    suspend fun enqueue(
        context: Context,
        path: String,
        payloadJson: String,
        preferHeader: String
    ): Boolean = withContext(Dispatchers.IO) {
        val appContext = context.applicationContext
        val ownerUserId = LocalStore(appContext).readText("supabase_user_id")
        if (ownerUserId.isBlank()) return@withContext false

        DuoOutboxDatabase.get(appContext).outbox().enqueue(
            PendingDuoOperation(
                operationId = UUID.randomUUID().toString(),
                ownerUserId = ownerUserId,
                path = path,
                payloadJson = payloadJson,
                preferHeader = preferHeader,
                createdAtMillis = System.currentTimeMillis()
            )
        )
        schedule(appContext)
        true
    }
}

class DuoOutboxWorker(
    appContext: Context,
    params: WorkerParameters
) : CoroutineWorker(appContext, params) {
    override suspend fun doWork(): Result {
        val store = LocalStore(applicationContext)
        val dao = DuoOutboxDatabase.get(applicationContext).outbox()
        val operations = dao.pending()
        if (operations.isEmpty()) return Result.success()

        val currentUserId = store.readText("supabase_user_id")
        val accessToken = try {
            val refreshToken = store.readText("supabase_refresh_token")
            if (refreshToken.isNotBlank()) {
                val session = SupabaseClient.refreshSession(refreshToken)
                session.accessToken?.let { store.writeText("supabase_access_token", it) }
                session.refreshToken?.let { store.writeText("supabase_refresh_token", it) }
            }
            store.readText("supabase_access_token").takeIf { it.isNotBlank() }
        } catch (error: Exception) {
            val permanent = error is DuoHttpException &&
                error.statusCode in 400..499 && error.statusCode != 429
            operations.forEach {
                dao.recordFailure(
                    it.operationId,
                    error.message ?: "Session refresh failed",
                    permanent = permanent
                )
            }
            return if (permanent) Result.success() else Result.retry()
        } ?: run {
            operations.forEach {
                dao.recordFailure(it.operationId, "No valid session is available for this queued account", permanent = true)
            }
            return Result.success()
        }

        for (operation in operations) {
            if (operation.ownerUserId != currentUserId || currentUserId.isBlank()) {
                dao.recordFailure(operation.operationId, "Operation belongs to a different signed-in account", permanent = true)
                continue
            }
            try {
                when (operation.operationType) {
                    "photo_upload" -> {
                        val bytes = operation.payloadBytes
                            ?: throw IOException("Queued photo payload is missing")
                        SupabaseClient.replayQueuedPhotoUpload(
                            operation.path,
                            operation.mimeType ?: "image/jpeg",
                            bytes,
                            accessToken
                        )
                    }
                    "delete" -> SupabaseClient.replayQueuedDeleteRequest(operation.path, accessToken)
                    else -> SupabaseClient.replayQueuedRequest(
                        operation.path,
                        operation.payloadJson,
                        operation.preferHeader,
                        accessToken
                    )
                }
                dao.remove(operation.operationId)
            } catch (error: DuoHttpException) {
                dao.recordFailure(operation.operationId, error.message ?: "HTTP ${error.statusCode}", permanent = error.statusCode != 401 && error.statusCode != 429 && error.statusCode < 500)
                if (error.statusCode == 401 || error.statusCode == 429 || error.statusCode >= 500) return Result.retry()
            } catch (error: Exception) {
                dao.recordFailure(operation.operationId, error.message ?: "Network request failed", permanent = false)
                return Result.retry()
            }
        }

        return if (dao.pending().isEmpty()) Result.success() else Result.retry()
    }
}
