package rocks.myburgh.bokyqr.data

import android.content.Context
import android.content.SharedPreferences
import androidx.security.crypto.EncryptedSharedPreferences
import androidx.security.crypto.MasterKey
import rocks.myburgh.bokyqr.core.HistoryCodec
import rocks.myburgh.bokyqr.core.HistoryRecord
import rocks.myburgh.bokyqr.core.MAX_HISTORY_ITEMS

/**
 * Opt-in encrypted on-device scan history.
 *
 * Uses the exact same Android Keystore `MasterKey` + `EncryptedSharedPreferences` pattern as
 * [Secrets], and lives under `sharedpref` so `backup_rules.xml` and `data_extraction_rules.xml`
 * exclude it from cloud backup and device transfer automatically.
 *
 * All reads and writes must happen on `Dispatchers.IO`, never on the main thread. History recording
 * is off by default and gated by `:core.historyRecordingAllowed`.
 */
class HistoryStore private constructor(private val prefs: SharedPreferences) {

    private val lock = Any()

    fun hasRecords(): Boolean = synchronized(lock) {
        readAll().isNotEmpty()
    }

    fun readAll(): List<HistoryRecord> = synchronized(lock) {
        HistoryCodec.decode(prefs.getString(KEY_RECORDS, "").orEmpty())
    }

    fun append(record: HistoryRecord): List<HistoryRecord> = synchronized(lock) {
        val current = HistoryCodec.decode(prefs.getString(KEY_RECORDS, "").orEmpty())
        val updated = HistoryCodec.appendRecord(current, record, MAX_HISTORY_ITEMS)
        prefs.edit().putString(KEY_RECORDS, HistoryCodec.encode(updated)).commit()
        updated
    }

    fun deleteAt(timestampMillis: Long, payload: String): List<HistoryRecord> = synchronized(lock) {
        val current = HistoryCodec.decode(prefs.getString(KEY_RECORDS, "").orEmpty())
        var removed = false
        val updated = current.filter { item ->
            if (!removed && item.timestampMillis == timestampMillis && item.payload == payload) {
                removed = true
                false
            } else {
                true
            }
        }
        prefs.edit().putString(KEY_RECORDS, HistoryCodec.encode(updated)).commit()
        updated
    }

    fun clear() = synchronized(lock) {
        prefs.edit().remove(KEY_RECORDS).commit()
        Unit
    }

    companion object {
        private const val FILE_NAME = "bokyqr_history"
        private const val KEY_RECORDS = "records_json"

        @Volatile
        private var instance: HistoryStore? = null

        fun getOrNull(context: Context): HistoryStore? = try {
            get(context)
        } catch (_: Exception) {
            null
        }

        fun get(context: Context): HistoryStore {
            instance?.let { return it }
            return synchronized(this) {
                instance ?: create(context.applicationContext).also { instance = it }
            }
        }

        private fun create(context: Context): HistoryStore {
            val masterKey = MasterKey.Builder(context)
                .setKeyScheme(MasterKey.KeyScheme.AES256_GCM)
                .build()
            val prefs = EncryptedSharedPreferences.create(
                context,
                FILE_NAME,
                masterKey,
                EncryptedSharedPreferences.PrefKeyEncryptionScheme.AES256_SIV,
                EncryptedSharedPreferences.PrefValueEncryptionScheme.AES256_GCM,
            )
            return HistoryStore(prefs)
        }
    }
}
