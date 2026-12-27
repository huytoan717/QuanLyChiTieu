package com.nhom9.quanlychitieu.data

import com.nhom9.quanlychitieu.model.SpendingCaps
import com.nhom9.quanlychitieu.model.Wallet
import org.json.JSONObject
import org.json.JSONTokener

data class FinanceRecord(
    val kind: String,
    val id: String,
    val content: String,
    val revision: Long = 0,
    val deleted: Boolean = false
) {
    internal val isMigrationPlaceholder: Boolean
        get() = kind == "wallets" && !deleted && json().opt("migrationPlaceholder") == true

    internal fun json(): JSONObject {
        val tokens = JSONTokener(content)
        val row = tokens.nextValue() as? JSONObject ?: throw IllegalArgumentException("Invalid finance record")
        require(tokens.nextClean() == '\u0000')
        return row
    }

    internal fun wallet(): Wallet {
        val row = json()
        require(row.get("id") == id)
        require(!row.has("migrationPlaceholder") || row.get("migrationPlaceholder") is Boolean)
        val name = row.get("name") as String
        val opening = row.integer("openingBalance")
        require(name.isNotBlank() && name.length <= 60 && opening in 0..1_000_000_000_000L)
        return Wallet(id = id, name = name, openingBalance = opening)
    }

    internal fun caps(): SpendingCaps {
        val row = json()
        val single = row.integer("single")
        val daily = row.integer("daily")
        require(single > 0 && daily > 0)
        return SpendingCaps(row.get("singleEnabled") as Boolean, single, row.get("dailyEnabled") as Boolean, daily)
    }

    private fun JSONObject.integer(key: String): Long = when (val number = get(key)) {
        is Int -> number.toLong()
        is Long -> number
        else -> throw IllegalArgumentException("Invalid integer: $key")
    }

    internal companion object {
        fun fromWallet(wallet: Wallet) = FinanceRecord("wallets", wallet.id, JSONObject()
            .put("id", wallet.id).put("name", wallet.name).put("openingBalance", wallet.openingBalance).toString())

        fun fromMigratedWallet(wallet: Wallet): FinanceRecord {
            val record = fromWallet(wallet)
            if (wallet.openingBalance != 0L) return record
            // Version 3 used either the wallet ID or “ID (2)”, “ID (3)”, … for an imported wallet.
            val number = wallet.name.removePrefix("${wallet.id} (").removeSuffix(")").toIntOrNull()
            val hasGeneratedName = wallet.name == wallet.id ||
                (number != null && number >= 2 && wallet.name == "${wallet.id} ($number)")
            if (!hasGeneratedName) return record
            val row = record.json().put("migrationPlaceholder", true)
            if (wallet.name.length > 60) row.put("name", wallet.id.take(60))
            return record.copy(content = row.toString())
        }

        fun fromCaps(caps: SpendingCaps) = FinanceRecord("caps", "limits", JSONObject()
            .put("singleEnabled", caps.isSingleCapEnabled).put("single", caps.maxSingleTransactionCap)
            .put("dailyEnabled", caps.isDailyCapEnabled).put("daily", caps.maxDailyCap).toString())

        fun tombstone(kind: String, id: String) = FinanceRecord(kind, id, "", deleted = true)
    }
}
