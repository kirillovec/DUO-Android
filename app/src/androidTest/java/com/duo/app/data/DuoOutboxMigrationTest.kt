package com.duo.app.data

import android.content.Context
import androidx.room.Dao
import androidx.room.Entity
import androidx.room.Database
import androidx.room.Insert
import androidx.room.PrimaryKey
import androidx.room.Room
import androidx.room.RoomDatabase
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import kotlinx.coroutines.runBlocking
import net.sqlcipher.database.SQLiteDatabase
import net.sqlcipher.database.SupportFactory
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Test
import org.junit.runner.RunWith

@Entity(tableName = "duo_outbox")
data class LegacyOutboxV1(
    @PrimaryKey val operationId: String,
    val ownerUserId: String,
    val path: String,
    val payloadJson: String,
    val preferHeader: String,
    val createdAtMillis: Long,
    val attempts: Int,
    val lastError: String?,
    val isPermanentFailure: Boolean
)

@Dao
interface LegacyOutboxV1Dao {
    @Insert
    suspend fun insert(operation: LegacyOutboxV1)
}

@Database(entities = [LegacyOutboxV1::class], version = 1, exportSchema = false)
abstract class LegacyOutboxV1Database : RoomDatabase() {
    abstract fun outbox(): LegacyOutboxV1Dao
}

@Database(entities = [PendingDuoOperation::class], version = 2, exportSchema = false)
abstract class LegacyOutboxV2Database : RoomDatabase() {
    abstract fun outbox(): DuoOutboxDao
}

@RunWith(AndroidJUnit4::class)
class DuoOutboxMigrationTest {
    private val context: Context
        get() = InstrumentationRegistry.getInstrumentation().targetContext

    @Test
    fun migratesVersion1ThroughVersion3AndSupportsEncryptedCache() = runBlocking {
        val dbName = "duo-outbox-v1-migration-test.db"
        context.deleteDatabase(dbName)
        SQLiteDatabase.loadLibs(context)
        val passphrase = SQLiteDatabase.getBytes("duo-v1-test-key".toCharArray())

        val legacy = Room.databaseBuilder(context, LegacyOutboxV1Database::class.java, dbName)
            .openHelperFactory(SupportFactory(passphrase.copyOf()))
            .build()
        legacy.outbox().insert(
            LegacyOutboxV1(
                operationId = "v1-operation",
                ownerUserId = "user-a",
                path = "/rest/v1/duo_tasks",
                payloadJson = "{}",
                preferHeader = "return=minimal",
                createdAtMillis = 100L,
                attempts = 0,
                lastError = null,
                isPermanentFailure = false
            )
        )
        legacy.close()

        val migrated = Room.databaseBuilder(context, DuoOutboxDatabase::class.java, dbName)
            .openHelperFactory(SupportFactory(passphrase.copyOf()))
            .addMigrations(DuoOutboxDatabase.MIGRATION_1_2, DuoOutboxDatabase.MIGRATION_2_3)
            .build()

        val pending = migrated.outbox().pending()
        assertEquals(1, pending.size)
        assertEquals("v1-operation", pending.single().operationId)
        assertEquals("json", pending.single().operationType)

        migrated.cache().put(
            CachedDuoResponse(
                cacheKey = "messages:pair-a",
                ownerUserId = "user-a",
                pairId = "pair-a",
                payloadJson = "[{\"id\":\"cached\"}]",
                cachedAtMillis = 200L
            )
        )
        assertNotNull(migrated.cache().get("messages:pair-a", "user-a", "pair-a"))
        assertEquals(null, migrated.cache().get("messages:pair-a", "user-b", "pair-a"))
        migrated.close()
        context.deleteDatabase(dbName)
    }

    @Test
    fun migratesVersion2DeleteOperationsToVersion3() = runBlocking {
        val dbName = "duo-outbox-v2-migration-test.db"
        context.deleteDatabase(dbName)
        SQLiteDatabase.loadLibs(context)
        val passphrase = SQLiteDatabase.getBytes("duo-v2-test-key".toCharArray())

        val legacy = Room.databaseBuilder(context, LegacyOutboxV2Database::class.java, dbName)
            .openHelperFactory(SupportFactory(passphrase.copyOf()))
            .build()
        legacy.outbox().enqueue(
            PendingDuoOperation(
                operationId = "delete-operation",
                ownerUserId = "user-a",
                path = "/rest/v1/duo_tasks?id=eq.00000000-0000-0000-0000-000000000001",
                payloadJson = "{}",
                preferHeader = "return=minimal",
                createdAtMillis = 300L,
                operationType = "delete"
            )
        )
        legacy.close()

        val migrated = Room.databaseBuilder(context, DuoOutboxDatabase::class.java, dbName)
            .openHelperFactory(SupportFactory(passphrase.copyOf()))
            .addMigrations(DuoOutboxDatabase.MIGRATION_1_2, DuoOutboxDatabase.MIGRATION_2_3)
            .build()

        val pending = migrated.outbox().pending()
        assertEquals(1, pending.size)
        assertEquals("delete", pending.single().operationType)
        assertEquals("delete-operation", pending.single().operationId)
        migrated.close()
        context.deleteDatabase(dbName)
    }
}
