package com.nhom9.quanlychitieu.data

import android.content.Context
import android.os.Handler
import android.os.SystemClock
import android.os.Looper
import com.google.android.gms.tasks.Task
import com.google.firebase.firestore.FirebaseFirestore
import com.google.firebase.firestore.FieldValue
import com.google.firebase.firestore.Source
import org.json.JSONArray
import org.json.JSONObject

/** Giao dịch đồng bộ riêng. Bản sao lưu này chứa thông tin ví, kế hoạch và hạn mức. */
class CloudBackupRepository(context: Context) {
    private val context = context.applicationContext
    private val uid = requireNotNull(AuthRepository.currentUser()?.uid)
    private val main = Handler(Looper.getMainLooper())
    private val document = FirebaseFirestore.getInstance().collection("users").document(uid)
        .collection("backups").document("finance")

    data class Backup(val content: String, val createdAt: Long)

    private fun checkAccount() {
        check(AuthRepository.currentUser()?.uid == uid) { "Tài khoản đã thay đổi. Vui lòng mở lại màn hình." }
    }

    fun upload(onComplete: (Result<Unit>) -> Unit) {
        ready().exceptionOrNull()?.let { onComplete(Result.failure(it)); return }
        TransactionRepository.get(context).readSnapshot { result ->
            val snapshot = result.getOrElse { onComplete(Result.failure(it)); return@readSnapshot }
            if (snapshot.pendingIds.isNotEmpty() || snapshot.syncFailed) {
                onComplete(Result.failure(IllegalStateException(
                    "Giao dịch chưa đồng bộ xong. Nhấn Thử đồng bộ, chờ hoàn tất rồi sao lưu lại.")))
                return@readSnapshot
            }
            val content = runCatching {
                checkAccount()
                FinanceRestore(context, uid).recover()
                val caps = FinanceRepository.getSpendingCaps(context, uid)
                val wallets = JSONArray()
                snapshot.wallets.forEach { wallet -> wallets.put(JSONObject()
                    .put("id", wallet.id).put("name", wallet.name).put("openingBalance", wallet.openingBalance)) }
                JSONObject().put("version", 1).put("wallets", wallets)
                    .put("planning", PlanningStore(context, uid).exportData())
                    .put("caps", JSONObject().put("singleEnabled", caps.isSingleCapEnabled)
                        .put("single", caps.maxSingleTransactionCap).put("dailyEnabled", caps.isDailyCapEnabled)
                        .put("daily", caps.maxDailyCap)).toString().also(::validate)
            }.getOrElse { onComplete(Result.failure(it)); return@readSnapshot }
            // Đọc máy chủ trước để không báo thành công khi thiết bị đang mất mạng.
            waitFor(document.get(Source.SERVER)) { connection ->
                if (connection.isFailure) onComplete(Result.failure(requireNotNull(connection.exceptionOrNull())))
                else if (AuthRepository.currentUser()?.uid != uid) onComplete(Result.failure(IllegalStateException("Phiên đăng nhập đã đổi.")))
                else {
                    val expected = connection.getOrThrow().data
                    val deadline = SystemClock.elapsedRealtime() + 25_000
                    val save = FirebaseFirestore.getInstance().runTransaction { transaction ->
                        val current = transaction.get(document)
                        checkAccount()
                        check(SystemClock.elapsedRealtime() < deadline) { "Yêu cầu sao lưu đã hết hạn." }
                        check(current.data == expected) { "Bản sao lưu đã thay đổi trên thiết bị khác. Vui lòng thử lại." }
                        transaction.set(document, mapOf("version" to 1, "content" to content,
                            "updatedAt" to FieldValue.serverTimestamp()))
                        Unit
                    }
                    waitFor(save) { onComplete(it) }
                }
            }
        }
    }

    fun download(onComplete: (Result<Backup?>) -> Unit) {
        ready().exceptionOrNull()?.let { onComplete(Result.failure(it)); return }
        waitFor(document.get(Source.SERVER)) { result -> onComplete(result.mapCatching { doc ->
            checkAccount()
            if (!doc.exists()) null else {
                val content = requireNotNull(doc.getString("content")) { "Bản sao lưu không hợp lệ." }
                validate(content)
                Backup(content, doc.getTimestamp("updatedAt")?.toDate()?.time ?: 0)
            }
        }) }
    }

    fun validate(content: String) {
        FinanceRestore(context, uid).parse(content)
    }

    fun restore(backup: Backup, onComplete: (Result<Unit>) -> Unit) {
        TransactionStore.io.execute {
            val result = runCatching {
                checkAccount()
                FinanceRestore(context, uid).restore(backup.content, ::checkAccount)
            }
            main.post {
                if (AuthRepository.currentUser()?.uid == uid) {
                    if (result.isSuccess) TransactionRepository.get(context).refresh()
                    onComplete(result)
                } else onComplete(Result.failure(IllegalStateException("Phiên đăng nhập đã đổi.")))
            }
        }
    }

    private fun ready(): Result<Unit> = runCatching {
        checkAccount()
        FinanceRestore(context, uid).recover()
    }

    private fun <T> waitFor(task: Task<T>, callback: (Result<T>) -> Unit) {
        var finished = false
        val timeout = Runnable {
            if (!finished) {
                finished = true
                callback(Result.failure(IllegalStateException(
                    "Chưa nhận được xác nhận từ Firebase. Kiểm tra mạng và quyền Firestore rồi thử lại.")))
            }
        }
        main.postDelayed(timeout, 25_000)
        task.addOnCompleteListener {
            if (!finished) {
                finished = true
                main.removeCallbacks(timeout)
                callback(if (it.isSuccessful) Result.success(it.result)
                    else Result.failure(IllegalStateException("Không kết nối được Firebase. Kiểm tra mạng hoặc quyền Firestore.", it.exception)))
            }
        }
    }
}
