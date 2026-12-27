package com.nhom9.quanlychitieu.data

import android.content.Context
import android.os.Handler
import android.os.Looper
import com.nhom9.quanlychitieu.model.SavedTransaction
import com.nhom9.quanlychitieu.model.Wallet
import java.util.concurrent.CopyOnWriteArrayList

data class TransactionSnapshot(
    val transactions: List<SavedTransaction>,
    val pendingIds: Set<String>,
    val syncFailed: Boolean = false,
    val loadFailed: Boolean = false,
    val wallets: List<Wallet> = emptyList(),
    val connected: Boolean = false,
    val syncing: Boolean = false
)

/** One local source for every screen; remote changes never overwrite pending local work. */
class TransactionRepository(
    context: Context,
    private val databaseName: String = "transactions.db",
    private val remote: TransactionRemote = FirestoreTransactionRemote()
) : AutoCloseable {
    private val appContext = context.applicationContext
    private val main = Handler(Looper.getMainLooper())
    private val listeners = CopyOnWriteArrayList<(TransactionSnapshot) -> Unit>()
    private var started = false
    private var syncing = false
    private var syncFailed = false
    private var connected = false
    @Volatile private var closed = false

    fun observe(listener: (TransactionSnapshot) -> Unit): AutoCloseable {
        listeners.add(listener)
        TransactionStore.io.execute { publish(); startSync() }
        return AutoCloseable { listeners.remove(listener) }
    }

    fun read(id: String, onComplete: (Result<SavedTransaction?>) -> Unit) {
        TransactionStore.io.execute {
            val result = runCatching { store { it.find(id) } }
            main.post { if (!closed) onComplete(result) }
        }
    }

    fun readAll(onComplete: (Result<List<SavedTransaction>>) -> Unit) {
        TransactionStore.io.execute {
            val result = runCatching { store { it.all() } }
            main.post { if (!closed) onComplete(result) }
        }
    }

    fun readSnapshot(onComplete: (Result<TransactionSnapshot>) -> Unit) {
        TransactionStore.io.execute {
            val result = runCatching { store {
                TransactionSnapshot(it.all(), it.pending().map { row -> row.transaction.id }.toSet(),
                    syncFailed, wallets = it.wallets(), connected = connected, syncing = syncing)
            } }
            main.post { if (!closed) onComplete(result) }
        }
    }

    fun refresh() { TransactionStore.io.execute { publish() } }

    fun containsDraft(id: String, onComplete: (Result<Boolean>) -> Unit) {
        TransactionStore.io.execute {
            val result = runCatching { store { it.containsDraft(id) } }
            main.post { if (!closed) onComplete(result) }
        }
    }

    fun create(transaction: SavedTransaction, onComplete: (Result<Unit>) -> Unit) =
        mutate(onComplete) { it.createPending(transaction) }

    fun update(transaction: SavedTransaction, expected: SavedTransaction?, onComplete: (Result<Unit>) -> Unit) =
        mutate(onComplete) { it.update(transaction, expected) }

    fun delete(id: String, onComplete: (Result<Unit>) -> Unit) = mutate(onComplete) { it.delete(id) }

    fun saveWallet(id: String?, name: String, openingBalance: Long, onComplete: (Result<Unit>) -> Unit) =
        mutate(onComplete) { it.saveWallet(id, name, openingBalance) }

    fun deleteWallet(id: String, onComplete: (Result<Unit>) -> Unit) =
        mutate(onComplete) { it.deleteWallet(id) }

    internal fun seedDebugSamples(onComplete: (Result<Int>) -> Unit) {
        TransactionStore.io.execute {
            var inserted = 0
            val result = runCatching {
                store { store ->
                    val wallets = store.wallets()
                    require(wallets.isNotEmpty()) { "Cần ít nhất một ví để nạp dữ liệu mẫu." }
                    val samples = DebugSampleTransactions.build(wallets)
                    samples.forEach { sample ->
                        if (!store.containsDraft(sample.id)) {
                            store.createPending(sample)
                            inserted++
                        }
                    }
                }
                inserted
            }
            publish()
            main.post { if (!closed) onComplete(result) }
            if (result.isSuccess && inserted > 0) startSync()
        }
    }

    private fun mutate(onComplete: (Result<Unit>) -> Unit, action: (TransactionStore) -> Unit) {
        TransactionStore.io.execute {
            val result = runCatching { store(action) }
            publish()
            main.post { if (!closed) onComplete(result) }
            if (result.isSuccess) startSync()
        }
    }

    fun retrySync() {
        TransactionStore.io.execute {
            syncFailed = false
            connected = false
            if (!syncing) {
                remote.close()
                started = false
            }
            startSync()
            publish()
        }
    }

    private fun startSync() {
        if (closed) return
        if (!started) {
            started = true
            main.post {
                if (!closed) remote.listen({ rows, authoritative, complete ->
                    TransactionStore.io.execute {
                        if (!closed) {
                            connected = authoritative && complete
                            val result = runCatching { store { it.mergeRemote(rows, authoritative, complete) } }
                            if (result.isFailure) syncFailed = true
                            publish()
                            flush()
                        }
                    }
                }, {
                    TransactionStore.io.execute { connected = false; syncFailed = true; publish() }
                })
            }
        }
        flush()
    }

    private fun flush() {
        if (closed || syncing) return
        val pending = runCatching { store { it.pending().firstOrNull() } }.getOrElse {
            syncFailed = true
            publish()
            return
        } ?: return
        syncing = true
        publish()
        main.post {
            if (!closed) remote.write(pending) { success ->
                TransactionStore.io.execute {
                    if (!closed) {
                        syncing = false
                        syncFailed = !success
                        val acknowledged = success && runCatching { store { it.acknowledge(pending) } }.isSuccess
                        if (success && !acknowledged) syncFailed = true
                        publish()
                        if (acknowledged) flush()
                    }
                }
            }
        }
    }

    private fun publish() {
        if (closed) return
        val snapshot = runCatching {
            store { TransactionSnapshot(it.all(), it.pending().map { p -> p.transaction.id }.toSet(),
                syncFailed, wallets = it.wallets(), connected = connected, syncing = syncing) }
        }.getOrElse { TransactionSnapshot(emptyList(), emptySet(), syncFailed, loadFailed = true) }
        main.post { if (!closed) listeners.forEach { it(snapshot) } }
    }

    private fun <T> store(action: (TransactionStore) -> T): T =
        TransactionStore(appContext, databaseName).use(action)

    override fun close() {
        closed = true
        listeners.clear()
        remote.close()
    }

    companion object {
        @Volatile private var instance: TransactionRepository? = null

        fun get(context: Context): TransactionRepository = instance ?: synchronized(this) {
            instance ?: run {
                val uid = requireNotNull(AuthRepository.currentUser()?.uid) { "Bạn chưa đăng nhập." }
                TransactionRepository(context, AccountSession.databaseName(context, uid),
                    FirestoreTransactionRemote(uid)).also { instance = it }
            }
        }

        fun resetSession() = synchronized(this) {
            instance?.close()
            instance = null
        }

        /** Allows an isolated database/transport in instrumentation, without touching user data. */
        internal fun replaceInstance(repository: TransactionRepository?): TransactionRepository? = synchronized(this) {
            val previous = instance
            instance = repository
            previous
        }
    }
}
