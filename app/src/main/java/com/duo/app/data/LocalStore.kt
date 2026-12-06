package com.duo.app.data

import android.content.Context
import android.content.SharedPreferences
import androidx.security.crypto.EncryptedSharedPreferences
import androidx.security.crypto.MasterKey
import org.json.JSONArray
import org.json.JSONObject

@Suppress("DEPRECATION")
class LocalStore(context: Context) {
    private val appContext = context.applicationContext
    private val prefs: SharedPreferences = createEncryptedPreferences(appContext)

    init { migrateLegacyData() }

    private fun createEncryptedPreferences(context: Context): SharedPreferences {
        val masterKey = MasterKey.Builder(context)
            .setKeyScheme(MasterKey.KeyScheme.AES256_GCM)
            .build()
        return EncryptedSharedPreferences.create(
            context,
            "duo_secure_v1",
            masterKey,
            EncryptedSharedPreferences.PrefKeyEncryptionScheme.AES256_SIV,
            EncryptedSharedPreferences.PrefValueEncryptionScheme.AES256_GCM
        )
    }

    private fun migrateLegacyData() {
        val legacy = appContext.getSharedPreferences("duo_local_v1", Context.MODE_PRIVATE)
        if (prefs.getBoolean("legacy_migrated", false)) return
        val editor = prefs.edit()
        listOf("messages", "memories", "tasks", "shopping", "events", "expenses", "mood", "wishes", "answers").forEach { key ->
            if (!prefs.contains(key)) legacy.getString(key, null)?.let { editor.putString(key, it) }
        }
        val migrationSaved = editor.putBoolean("legacy_migrated", true).commit()
        if (migrationSaved) legacy.edit().clear().commit()
    }

    fun read(key: String): List<String> {
        val array = runCatching { JSONArray(prefs.getString(key, "[]")) }.getOrElse { JSONArray() }
        return buildList { for (i in 0 until array.length()) add(array.optString(i)) }
    }

    fun write(key: String, values: List<String>) {
        val array = JSONArray()
        values.forEach { array.put(it) }
        prefs.edit().putString(key, array.toString()).apply()
    }

    fun add(key: String, value: String) = write(key, read(key) + value)

    fun readText(key: String, defaultValue: String = ""): String =
        prefs.getString(key, defaultValue).orEmpty()

    fun writeText(key: String, value: String) {
        prefs.edit().putString(key, value).apply()
    }

    fun exportData(): String = JSONObject().apply {
        listOf("messages", "memories", "tasks", "shopping", "events", "expenses", "mood", "wishes", "answers").forEach { key ->
            put(key, JSONArray(read(key)))
        }
        put("format", "duo-local-export-v1")
    }.toString(2)

    fun clearAll() {
        prefs.edit().clear().putBoolean("legacy_migrated", true).apply()
    }
}
