package com.nhom9.quanlychitieu.data

import com.google.firebase.firestore.DocumentSnapshot
import com.google.firebase.firestore.FieldValue
import com.google.firebase.firestore.FirebaseFirestore
import com.google.firebase.firestore.ListenerRegistration
import com.google.firebase.firestore.MetadataChanges
import com.google.firebase.firestore.Source
import java.security.MessageDigest

/** Mỗi ví, ngân sách, mục tiêu và bộ hạn mức là một tài liệu riêng. */
internal class FirestoreFinanceRemote(private val uid: String) : AutoCloseable {
    private val database = FirebaseFirestore.getInstance()
    private val user = database.collection("users").document(uid)
    private val records = user.collection("finance")
    private var listener: ListenerRegistration? = null

    fun listen(onData: (Result<List<FinanceRecord>>, Boolean) -> Unit) {
        listener?.remove()
        listener = records.addSnapshotListener(MetadataChanges.INCLUDE) { snapshot, error ->
            if (error != null || snapshot == null) {
                onData(Result.failure(error ?: IllegalStateException("Missing snapshot")), false)
            } else if (snapshot.metadata.isFromCache || snapshot.metadata.hasPendingWrites()) {
                // Dữ liệu cache chưa xác nhận được trạng thái trên máy chủ.
                onData(Result.success(emptyList()), false)
            } else {
                onData(runCatching { snapshot.documents.map(::read) }, true)
            }
        }
    }

    fun readLegacyBackup(onComplete: (Result<String?>) -> Unit) {
        user.collection("backups").document("finance").get(Source.SERVER).addOnCompleteListener { task ->
            onComplete(runCatching {
                if (!task.isSuccessful) throw task.exception ?: IllegalStateException("Backup read failed")
                task.result.getString("content")
            })
        }
    }

    fun write(record: FinanceRecord, onComplete: (Result<FinanceRecord>) -> Unit) {
        if (AuthRepository.currentUser()?.uid != uid) {
            onComplete(Result.failure(IllegalStateException("Account changed")))
            return
        }
        val key = key(record.kind, record.id)
        val document = records.document(key)
        val data = mapOf(
            "version" to 1, "userId" to uid, "key" to key,
            "kind" to record.kind, "id" to record.id, "content" to record.content,
            "deleted" to record.deleted, "updatedAt" to FieldValue.serverTimestamp()
        )
        // Ví tạm từ bản cũ chỉ được tạo nếu chưa có dữ liệu: không ghi đè ví thật hoặc bản đã xóa.
        val save = if (record.isMigrationPlaceholder) database.runTransaction { transaction ->
            if (!transaction.get(document).exists()) transaction.set(document, data)
            Unit
        } else document.set(data)
        save.addOnFailureListener { onComplete(Result.failure(it)) }
            .addOnSuccessListener {
                // Đọc lại để không bỏ sót bản sửa mới từ thiết bị khác trong lúc đang gửi.
                document.get(Source.SERVER).addOnCompleteListener { task ->
                    onComplete(runCatching {
                        if (!task.isSuccessful) throw task.exception ?: IllegalStateException("Read back failed")
                        read(task.result)
                    })
                }
            }
    }

    private fun read(doc: DocumentSnapshot): FinanceRecord {
        require(doc.getLong("version") == 1L && doc.getString("userId") == uid)
        val kind = requireNotNull(doc.getString("kind"))
        val id = requireNotNull(doc.getString("id"))
        require(kind in setOf("wallets", "budgets", "goals", "caps"))
        require(id.isNotBlank() && id.length <= 120 && (kind != "caps" || id == "limits"))
        require(doc.id == key(kind, id) && doc.getString("key") == doc.id)
        return FinanceRecord(kind, id, requireNotNull(doc.getString("content")),
            deleted = requireNotNull(doc.getBoolean("deleted")))
    }

    override fun close() { listener?.remove(); listener = null }

    companion object {
        fun key(kind: String, id: String): String = kind + "_" +
            MessageDigest.getInstance("SHA-256").digest(id.toByteArray(Charsets.UTF_8))
                .joinToString("") { "%02x".format(it) }
    }
}
