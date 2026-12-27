package com.nhom9.quanlychitieu.data

import android.app.Activity
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.provider.DocumentsContract
import com.nhom9.quanlychitieu.ui.report.ExportTransactionsActivity
import java.io.File
import java.io.IOException

internal enum class TransactionExportFormat(val mimeType: String, val extension: String) {
    CSV("text/csv", "csv"),
    XLSX("application/vnd.openxmlformats-officedocument.spreadsheetml.sheet", "xlsx"),
    PDF("application/pdf", "pdf")
}

object TransactionExport {
    internal const val ownerExtra = "export_owner"

    fun start(context: Context) {
        val uid = AuthRepository.currentUser()?.takeUnless { it.isAnonymous }?.uid ?: return
        context.startActivity(Intent(context, ExportTransactionsActivity::class.java).apply {
            putExtra(ownerExtra, uid)
            if (context !is Activity) addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        })
    }

    internal fun save(
        context: Context,
        uri: Uri,
        format: TransactionExportFormat,
        snapshot: TransactionSnapshot,
        stillAllowed: () -> Boolean
    ) {
        var staged: File? = null
        try {
            check(stillAllowed())
            val walletNames = snapshot.wallets.associate { it.id to it.name }
            val rows = snapshot.transactions.map { transaction ->
                val source = transaction.sourceWallet
                val destination = transaction.destinationWallet.orEmpty()
                TransactionExportRow(transaction, walletNames[source] ?: source, walletNames[destination] ?: destination)
            }
            val file = File.createTempFile("transaction-export-", ".${format.extension}", context.cacheDir)
            staged = file
            file.outputStream().use { output ->
                when (format) {
                    TransactionExportFormat.CSV -> TransactionExportWriters.writeCsv(output, rows)
                    TransactionExportFormat.XLSX -> TransactionExportWriters.writeXlsx(output, rows)
                    TransactionExportFormat.PDF -> TransactionExportPdf.write(output, rows)
                }
            }

            check(stillAllowed())
            val resolver = context.contentResolver
            val output = resolver.openOutputStream(uri, "wt") ?: throw IOException("Cannot open export document")
            output.use {
                file.inputStream().use { input ->
                    val buffer = ByteArray(DEFAULT_BUFFER_SIZE)
                    var count = input.read(buffer)
                    while (count >= 0) {
                        check(stillAllowed())
                        it.write(buffer, 0, count)
                        count = input.read(buffer)
                    }
                }
            }
            check(stillAllowed())
        } catch (error: Exception) {
            discard(context, uri)
            throw error
        } finally {
            staged?.delete()
        }
    }

    internal fun discard(context: Context, newlyCreatedUri: Uri) {
        runCatching { DocumentsContract.deleteDocument(context.contentResolver, newlyCreatedUri) }
    }
}
