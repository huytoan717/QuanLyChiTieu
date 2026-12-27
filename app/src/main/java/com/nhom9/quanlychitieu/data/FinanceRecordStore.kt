package com.nhom9.quanlychitieu.data

import android.content.Context
import android.database.DatabaseUtils
import android.database.sqlite.SQLiteDatabase
import android.os.Handler
import android.os.Looper
import androidx.core.database.sqlite.transaction
import com.nhom9.quanlychitieu.model.Wallet

class FinanceRecordStore(private val context: Context, private val uid: String) {
    init { require(uid.isNotBlank()) }
    private val databaseName = AccountSession.databaseName(context, uid)
    private val planning by lazy { PlanningStore(context, uid) }

    fun all(): List<FinanceRecord> = access { rows(it) }
    fun pending(): List<FinanceRecord> = access { rows(it, "dirty=1") }

    fun acknowledge(record: FinanceRecord) = access { db -> acknowledge(db, record) }

    private fun acknowledge(db: SQLiteDatabase, record: FinanceRecord) {
        db.execSQL("UPDATE finance_records SET dirty=0 WHERE kind=? AND id=? AND revision=? AND dirty=1",
            arrayOf<Any>(record.kind, record.id, record.revision))
    }

    fun observe(listener: () -> Unit): AutoCloseable {
        val callback = { listener() }
        synchronized(listeners) { listeners.getOrPut(databaseName) { mutableSetOf() }.add(callback) }
        return AutoCloseable {
            synchronized(listeners) {
                listeners[databaseName]?.remove(callback)
                if (listeners[databaseName]?.isEmpty() == true) listeners.remove(databaseName)
            }
        }
    }

    fun mergeRemote(records: List<FinanceRecord>) = merge(records, fromBackup = false)

    fun confirmWrite(sent: FinanceRecord, confirmed: FinanceRecord) {
        require(sent.kind == confirmed.kind && sent.id == confirmed.id)
        merge(listOf(confirmed), fromBackup = false, sent = sent)
    }

    fun importLegacyBackup(content: String) {
        val data = FinanceRestore(context, uid).parse(content)
        importLegacyRecords(data.wallets.map(FinanceRecord::fromWallet) + planning.records(data.planning) +
            FinanceRecord.fromCaps(data.caps))
    }

    internal fun importLegacyRecords(records: List<FinanceRecord>) = merge(records, fromBackup = true)

    private fun merge(records: List<FinanceRecord>, fromBackup: Boolean, sent: FinanceRecord? = null) {
        records.forEach { record ->
            require(record.kind in setOf("wallets", "budgets", "goals", "caps"))
            require(record.id.isNotBlank() && record.id.length <= 120)
            require(record.kind != "caps" || record.id == "limits")
            if (!record.deleted) when (record.kind) {
                "wallets" -> record.wallet()
                "caps" -> record.caps()
                else -> planning.validateRecord(record)
            }
        }
        require(records.distinctBy { it.kind to it.id }.size == records.size)
        access { db ->
            // A malformed readback or failed merge rolls back the acknowledgement too.
            if (sent != null) acknowledge(db, sent)
            val pending = rows(db, "dirty=1").associateBy { it.kind to it.id }
            val current = rows(db).associateBy { it.kind to it.id }
            for (record in records) {
                val key = record.kind to record.id
                val old = current[key]
                val local = pending[key]
                if (local != null) {
                    if (local.revision > 0) continue
                    // A generated wallet label and zero opening carry less information than saved metadata.
                    if (!local.isMigrationPlaceholder && (fromBackup || record.isMigrationPlaceholder)) continue
                }
                if (fromBackup && old?.deleted == true) continue
                if (!fromBackup && local == null && old?.deleted == record.deleted && old.content == record.content) continue
                if (record.kind == "wallets" && !record.deleted) {
                    val wallet = record.wallet()
                    db.execSQL("INSERT OR REPLACE INTO wallets(id,name,opening_balance) VALUES(?,?,?)",
                        arrayOf<Any>(wallet.id, wallet.name, wallet.openingBalance))
                }
                write(db, record, dirty = fromBackup)
            }
            removeUnusedDeletedWallets(db)
            planning.validateRecords(rows(db, "kind IN ('budgets','goals') AND deleted=0"))
        }
    }

    internal fun <T> access(block: (SQLiteDatabase) -> T): T = TransactionStore(context, databaseName).use { store ->
        val db = store.writableDatabase
        var changed = false
        val result = db.transaction {
            val before = DatabaseUtils.longForQuery(db, "SELECT total_changes()", null)
            migratePreferences(db)
            block(db).also {
                changed = DatabaseUtils.longForQuery(db, "SELECT total_changes()", null) != before
            }
        }
        if (changed) notifyChanged(databaseName)
        result
    }

    private fun migratePreferences(db: SQLiteDatabase) {
        if (DatabaseUtils.longForQuery(db, "SELECT count(*) FROM finance_migrations WHERE id=1", null) != 0L) return
        val prefs = context.getSharedPreferences(PlanningStore.preferencesName(uid), Context.MODE_PRIVATE)
        prefs.getString("plans", null)?.let { json -> planning.records(json).forEach { seed(db, it, true) } }
        val caps = context.getSharedPreferences(AccountSession.preferencesName(context, uid), Context.MODE_PRIVATE)
        if (listOf("isSingleCapEnabled", "maxSingleTransactionCap", "isDailyCapEnabled", "maxDailyCap").any(caps::contains)) {
            val record = FinanceRecord.fromCaps(FinanceRepository.readCaps(caps))
            record.caps()
            seed(db, record, true)
        }
        db.execSQL("INSERT INTO finance_migrations(id) VALUES(1)")
    }

    internal companion object {
        val defaultWallets = listOf("Tiền mặt", "Tài khoản cá nhân", "Ví điện tử")
        private val listeners = mutableMapOf<String, MutableSet<() -> Unit>>()
        private val main = Handler(Looper.getMainLooper())

        fun notifyChanged(databaseName: String) {
            val callbacks = synchronized(listeners) { listeners[databaseName]?.toList().orEmpty() }
            if (callbacks.isNotEmpty()) main.post {
                callbacks.forEach { callback ->
                    if (synchronized(listeners) { listeners[databaseName]?.contains(callback) == true }) callback()
                }
            }
        }

        fun createTables(db: SQLiteDatabase) {
            db.execSQL("""CREATE TABLE finance_records(
                kind TEXT NOT NULL, id TEXT NOT NULL, content TEXT NOT NULL,
                revision INTEGER NOT NULL, dirty INTEGER NOT NULL, deleted INTEGER NOT NULL, PRIMARY KEY(kind,id))""")
            db.execSQL("CREATE TABLE finance_migrations(id INTEGER PRIMARY KEY)")
            val missingDefaults = defaultWallets.toMutableSet()
            db.rawQuery("SELECT id,name,opening_balance FROM wallets", null).use { cursor ->
                while (cursor.moveToNext()) {
                    val wallet = Wallet(id = cursor.getString(0), name = cursor.getString(1), openingBalance = cursor.getLong(2))
                    val isDefault = missingDefaults.remove(wallet.id)
                    val untouchedDefault = isDefault && wallet.id == wallet.name && wallet.openingBalance == 0L
                    val record = if (untouchedDefault) FinanceRecord.fromWallet(wallet) else FinanceRecord.fromMigratedWallet(wallet)
                    if (wallet.name.length > 60 && record.isMigrationPlaceholder) {
                        db.execSQL("UPDATE wallets SET name=? WHERE id=?", arrayOf(record.wallet().name, wallet.id))
                    }
                    seed(db, record, dirty = !untouchedDefault)
                }
            }
            missingDefaults.forEach { write(db, FinanceRecord.tombstone("wallets", it), true) }
        }

        fun rows(db: SQLiteDatabase, selection: String? = null): List<FinanceRecord> =
            db.query("finance_records", arrayOf("kind","id","content","revision","deleted"), selection,
                null, null, null, "rowid").use { cursor -> buildList {
                while (cursor.moveToNext()) add(FinanceRecord(cursor.getString(0), cursor.getString(1),
                    cursor.getString(2), cursor.getLong(3), cursor.getInt(4) != 0))
            } }

        fun seed(db: SQLiteDatabase, row: FinanceRecord, dirty: Boolean) {
            // Keep existing edits and tombstones when a transaction arrives before its wallet.
            db.execSQL("""INSERT OR IGNORE INTO finance_records(kind,id,content,revision,dirty,deleted)
                VALUES(?,?,?,0,?,0)""", arrayOf<Any>(row.kind, row.id, row.content, if (dirty) 1 else 0))
        }

        fun write(db: SQLiteDatabase, row: FinanceRecord, dirty: Boolean) {
            val dirtyFlag = if (dirty) 1 else 0
            val deletedFlag = if (row.deleted) 1 else 0
            db.execSQL("""INSERT OR IGNORE INTO finance_records(kind,id,content,revision,dirty,deleted)
                VALUES(?,?,'',0,0,0)""", arrayOf(row.kind, row.id))
            db.execSQL("UPDATE finance_records SET content=?,revision=revision+1,dirty=?,deleted=? WHERE kind=? AND id=?",
                arrayOf<Any>(row.content, dirtyFlag, deletedFlag, row.kind, row.id))
        }

        fun removeUnusedDeletedWallets(db: SQLiteDatabase) {
            db.execSQL("""DELETE FROM wallets WHERE id IN (SELECT id FROM finance_records WHERE kind='wallets' AND deleted=1)
                AND NOT EXISTS (SELECT 1 FROM transactions WHERE deleted=0 AND (source_wallet=wallets.id OR destination_wallet=wallets.id))""")
        }
    }
}
