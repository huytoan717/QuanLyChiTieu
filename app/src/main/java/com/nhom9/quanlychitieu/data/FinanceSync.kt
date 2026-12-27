package com.nhom9.quanlychitieu.data

import android.content.Context
import android.app.Application
import android.os.Handler
import android.os.Looper
import androidx.lifecycle.LiveData
import androidx.lifecycle.MutableLiveData

/** SQLite lưu trước; Firebase tự gửi lại khi có mạng và nhận thay đổi của cùng tài khoản. */
object FinanceSync {
    data class State(
        val pendingCount: Int = 0,
        val syncing: Boolean = false,
        val connected: Boolean = false,
        val failed: Boolean = false,
        val lastSyncedAt: Long? = null
    )

    private val main = Handler(Looper.getMainLooper())
    private val currentState = MutableLiveData(State())
    val state: LiveData<State> = currentState
    @Volatile private var session: Session? = null

    fun start(context: Context) {
        val uid = AuthRepository.currentUser()?.takeUnless { it.isAnonymous }?.uid ?: return
        if (session?.uid == uid) return
        stop()
        session = Session(context.applicationContext as Application, uid).also { it.start() }
    }

    fun stop() {
        session?.close()
        session = null
        main.post { if (session == null) currentState.value = State() }
    }

    fun retry() {
        val old = session ?: return
        val context = old.context
        stop()
        start(context)
    }

    private class Session(val context: Application, val uid: String) {
        private val store = FinanceRecordStore(context, uid)
        private val remote = FirestoreFinanceRemote(uid)
        private var observation: AutoCloseable? = null
        @Volatile private var closed = false
        private var ready = false
        private var readingBackup = false
        private var writing = false
        private var connected = false
        private var failed = false
        private val failedWrites = mutableMapOf<Pair<String, String>, Long>()
        private var lastSyncedAt: Long? = null
        private var retryScheduled = false
        private val retryAction = Runnable { if (active()) retry() }

        private fun active() = !closed && AuthRepository.currentUser()?.uid == uid

        // Dùng chung một hàng đợi với giao dịch để các lần đọc/ghi SQLite có thứ tự rõ ràng.
        private fun work(action: () -> Unit) {
            TransactionStore.io.execute {
                if (active()) try { action() } catch (error: Exception) {
                    android.util.Log.e("FinanceSync", "Could not sync finance data", error)
                    fail()
                }
            }
        }

        fun start() {
            observation = store.observe { work { publish(); flush() } }
            work { publish() }
            remote.listen { result, confirmed -> work {
                connected = confirmed && result.isSuccess
                if (result.isFailure) { fail(); return@work }
                if (!confirmed) { publish(); return@work }
                val records = result.getOrThrow()
                store.mergeRemote(records)
                TransactionRepository.get(context).refresh()
                failed = failedWrites.isNotEmpty()
                if (records.isNotEmpty() || ready) {
                    ready = true
                    flush()
                } else if (!readingBackup) {
                    readingBackup = true
                    remote.readLegacyBackup { backup -> work {
                        readingBackup = false
                        // Nếu bộ dữ liệu mới đã xuất hiện, không nhập lại bản sao lưu cũ.
                        if (!ready) {
                            val content = backup.getOrThrow()
                            if (content != null) {
                                store.importLegacyBackup(content)
                                finishBootstrap()
                            } else {
                                readHistoricalCollections()
                            }
                        }
                        flush()
                        publish()
                    } }
                }
                publish()
            } }
        }

        private fun readHistoricalCollections() {
            readingBackup = true
            FinanceRepository.readLegacyPlanning(context, uid) { result -> work {
                readingBackup = false
                if (!ready) {
                    store.importLegacyRecords(result.getOrThrow())
                    finishBootstrap()
                }
            } }
        }

        private fun finishBootstrap() {
            ready = true
            failed = failedWrites.isNotEmpty()
            TransactionRepository.get(context).refresh()
            flush()
            publish()
        }

        private fun flush() {
            if (!active() || !ready || writing) return
            val pending = store.pending()
            failedWrites.entries.removeAll { (key, revision) ->
                pending.none { it.kind == key.first && it.id == key.second && it.revision == revision }
            }
            // Một bản ghi lỗi không chặn các bản khác. Thử lại nó ở lượt kế tiếp.
            val record = pending.firstOrNull { failedWrites[it.kind to it.id] != it.revision } ?: return
            writing = true
            publish()
            remote.write(record) { result -> work {
                writing = false
                // Xác nhận và nhập bản máy chủ trong cùng giao dịch SQLite.
                val saved = result.mapCatching { store.confirmWrite(record, it) }
                if (saved.isFailure) {
                    failedWrites[record.kind to record.id] = record.revision
                    fail()
                    flush()
                    return@work
                }
                TransactionRepository.get(context).refresh()
                failed = failedWrites.isNotEmpty()
                connected = true
                lastSyncedAt = System.currentTimeMillis()
                publish()
                flush()
            } }
        }

        private fun fail() {
            failed = true
            connected = false
            publish()
            if (!retryScheduled) {
                retryScheduled = true
                main.postDelayed(retryAction, 15_000)
            }
        }

        private fun publish() {
            val pending = runCatching { store.pending().size }
            if (pending.isFailure) failed = true
            val value = State(pending.getOrDefault(0), writing, connected, failed, lastSyncedAt)
            main.post { if (active()) currentState.value = value }
        }

        fun close() {
            closed = true
            observation?.close()
            remote.close()
            main.removeCallbacks(retryAction)
        }
    }
}
