package com.nhom9.quanlychitieu

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import android.os.Looper
import com.nhom9.quanlychitieu.data.*
import com.nhom9.quanlychitieu.model.*
import org.json.JSONArray
import org.json.JSONObject
import org.junit.After
import org.junit.Assert.assertTrue
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith
import java.util.UUID

@RunWith(AndroidJUnit4::class)
class FinanceStorageTest {
    private val context = ApplicationProvider.getApplicationContext<Context>()

    private val uid = UUID.randomUUID().toString()
    private val accountDb = AccountSession.databaseName(context, uid)
    private val store = FinanceRecordStore(context, uid)
    private val plans = PlanningStore(context, uid)

    @After fun cleanUp() {
        context.deleteDatabase(accountDb)
        context.deleteSharedPreferences(PlanningStore.preferencesName(uid))
        context.deleteSharedPreferences(AccountSession.preferencesName(context, uid))
    }

    @Test fun freshWalletsAreCleanAndStaleAcknowledgementKeepsNewerEdit() {
        assertTrue(store.pending().isEmpty())
        val cash = store.all().first { it.kind == "wallets" }
        val fromCloud = cash.copy(content = JSONObject(cash.content).put("openingBalance", 90).toString())
        store.mergeRemote(listOf(fromCloud))
        TransactionStore(context, accountDb).use {
            assertEquals(90L, it.wallets().single { w -> w.id == cash.id }.openingBalance)
            it.saveWallet(cash.id, "Cash", 100)
        }
        val sent = store.pending().single()
        TransactionStore(context, accountDb).use { it.saveWallet(cash.id, "Cash", 250) }
        store.acknowledge(sent)
        store.mergeRemote(listOf(fromCloud))
        assertEquals(250L, JSONObject(store.pending().single().content).getLong("openingBalance"))
        store.acknowledge(store.pending().single())
        assertTrue(store.pending().isEmpty())
    }

    @Test fun planningAndCapsSurviveReopeningAndPendingDeletesBlockRemoteUpdates() {
        plans.saveBudget(Category.FOOD, 300)
        val goal = plans.saveGoal("Trip", 900, "2030-06-01")
        plans.adjustGoalSavings(goal.id, 125)
        val caps = SpendingCaps(false, 100, true, 400)
        assertTrue(FinanceRepository.saveSpendingCaps(context, uid, caps))
        val rows = FinanceRecordStore(context, uid).pending()
        assertEquals(setOf("goals", "budgets", "caps"), rows.map { it.kind }.toSet())
        assertEquals(Category.FOOD.id, rows.single { it.kind == "budgets" }.id)
        assertEquals("limits", rows.single { it.kind == "caps" }.id)
        val uploaded = rows.single { it.kind == "goals" }
        assertEquals(125L, JSONObject(uploaded.content).getLong("currentAmount"))
        plans.deleteGoal(goal.id)
        store.mergeRemote(listOf(uploaded))
        assertTrue(store.pending().single { it.id == goal.id }.deleted)
        assertTrue(plans.savingsGoals().isEmpty())
        assertEquals(caps, FinanceRepository.getSpendingCaps(context, uid))
        val other = UUID.randomUUID().toString()
        try {
            assertTrue(FinanceRecordStore(context, other).pending().isEmpty())
            FinanceRecordStore(context, other).mergeRemote(listOf(uploaded))
            assertEquals(125L, PlanningStore(context, other).savingsGoals().single().currentAmount)
            assertTrue(plans.savingsGoals().isEmpty())
        } finally {
            context.deleteDatabase(AccountSession.databaseName(context, other))
        }
    }

    @Test fun malformedRemoteBatchLeavesWalletsUntouchedAndValidMergeNotifiesOnMain() {
        val cash = store.all().first()
        val original = JSONObject(cash.content).getLong("openingBalance")
        val edited = cash.copy(content = JSONObject(cash.content).put("openingBalance", 250).toString())
        val malformed = FinanceRecord("caps", "limits", "{}")
        assertTrue(runCatching { store.mergeRemote(listOf(edited, malformed)) }.isFailure)
        val invalidMarker = JSONObject(edited.content).put("migrationPlaceholder", "true")
        assertTrue(runCatching { store.mergeRemote(listOf(edited.copy(content = invalidMarker.toString()))) }.isFailure)
        TransactionStore(context, accountDb).use {
            assertEquals(original, it.wallets().single { w -> w.id == cash.id }.openingBalance)
        }
        val callback = CountDownLatch(1)
        var mainThread = false
        store.observe {
            mainThread = Looper.myLooper() == Looper.getMainLooper()
            callback.countDown()
        }.use {
            store.mergeRemote(listOf(edited))
            assertTrue(callback.await(5, TimeUnit.SECONDS))
            assertTrue(mainThread)
        }
        TransactionStore(context, accountDb).use {
            assertEquals(250L, it.wallets().single { w -> w.id == cash.id }.openingBalance)
        }
    }

    @Test fun schemaThreeAndPreferencesMigrateOnceWithDeletedDefault() {
        TransactionStore(context, accountDb).use { db ->
            db.saveWallet(null, "Travel", 123)
            db.saveWallet("Tiền mặt", "Cash", 432)
            db.deleteWallet("Ví điện tử")
            db.writableDatabase.execSQL("DROP TABLE finance_records")
            db.writableDatabase.execSQL("DROP TABLE finance_migrations")
            db.writableDatabase.version = 3
        }
        val budget = JSONObject().put("id", "old").put("categoryId", Category.FOOD.id)
            .put("categoryName", Category.FOOD.displayName).put("limitAmount", 999)
        val oldJson = JSONObject().put("version", 1).put("budgets", JSONArray().put(budget))
            .put("goals", JSONArray()).toString()
        val oldPrefs = context.getSharedPreferences(PlanningStore.preferencesName(uid), Context.MODE_PRIVATE)
        assertTrue(oldPrefs.edit().putString("plans", oldJson).commit())
        val capPrefs = context.getSharedPreferences(AccountSession.preferencesName(context, uid), Context.MODE_PRIVATE)
        assertTrue(capPrefs.edit().putLong("maxDailyCap", 888).commit())
        val pending = store.pending()
        assertEquals(123L, JSONObject(pending.single { it.id == "Travel" }.content).getLong("openingBalance"))
        assertTrue(pending.single { it.id == "Ví điện tử" }.deleted)
        assertEquals("Cash", JSONObject(pending.single { it.id == "Tiền mặt" }.content).getString("name"))
        assertEquals(999L, plans.budgets().single().limitAmount)
        assertEquals(888L, FinanceRepository.getSpendingCaps(context, uid).maxDailyCap)
        plans.deleteBudget("old")
        assertTrue(PlanningStore(context, uid).budgets().isEmpty())
        assertEquals(oldJson, oldPrefs.getString("plans", null))
    }

    @Test fun remoteWalletDeleteWaitsForReferencingTransaction() {
        val cash = store.all().first()
        val edited = cash.copy(content = JSONObject(cash.content).put("openingBalance", 90).toString())
        store.mergeRemote(listOf(edited))
        val tx = SavedTransaction("tx", 10, TransactionType.INCOME, "Salary", "", cash.id, null, 1, false)
        TransactionStore(context, accountDb).use { it.createPending(tx) }
        store.mergeRemote(listOf(cash.copy(content = "", deleted = true)))
        TransactionStore(context, accountDb).use { walletStore ->
            assertEquals(100L, walletStore.wallets().single { it.id == cash.id }.balance)
            walletStore.delete(tx.id)
            assertTrue(walletStore.wallets().none { it.id == cash.id })
        }
        assertTrue(store.all().single { it.id == cash.id }.deleted)
    }

    @Test fun confirmedServerValuesReplaceMigrationSeedsButKeepLaterLocalEdits() {
        TransactionStore(context, accountDb).use {
            val tx = SavedTransaction("tx", 10, TransactionType.INCOME, "Salary", "", "Imported", null, 1, false)
            it.mergeRemote(listOf(tx), true)
            it.saveWallet(null, "Other", 22)
            it.writableDatabase.execSQL("DROP TABLE finance_records")
            it.writableDatabase.execSQL("DROP TABLE finance_migrations")
            it.writableDatabase.version = 3
        }
        val prefs = context.getSharedPreferences(AccountSession.preferencesName(context, uid), Context.MODE_PRIVATE)
        assertTrue(prefs.edit().putLong("maxDailyCap", 888).commit())
        val seeds = store.pending()
        val imported = store.all().single { it.id == "Imported" }
        val other = seeds.single { it.id == "Other" }
        val caps = seeds.single { it.kind == "caps" }
        TransactionStore(context, accountDb).use { it.saveWallet("Other", "Edited after migration", 55) }
        val cloud = imported.copy(content = JSONObject(imported.content).put("name", "Travel").put("openingBalance", 500).toString())
        store.mergeRemote(listOf(cloud, other, caps.copy(content = JSONObject(caps.content).put("daily", 999).toString())))
        TransactionStore(context, accountDb).use {
            val wallet = it.wallets().single { w -> w.id == "Imported" }
            assertEquals("Travel", wallet.name)
            assertEquals(510L, wallet.balance)
            assertEquals(55L, it.wallets().single { w -> w.id == "Other" }.openingBalance)
        }
        assertEquals(999L, FinanceRepository.getSpendingCaps(context, uid).maxDailyCap)
        assertEquals(listOf("Other"), store.pending().map { it.id })
    }

    private fun simulateVersionThree(dbName: String, opening: Long?) {
        TransactionStore(context, dbName).use { db ->
            if (opening != null) db.saveWallet(null, "Travel", opening)
            val tx = SavedTransaction("tx", 10, TransactionType.INCOME, "Salary", "", "Travel", null, 1, false)
            db.mergeRemote(listOf(tx), true)
            db.writableDatabase.execSQL("DROP TABLE finance_records")
            db.writableDatabase.execSQL("DROP TABLE finance_migrations")
            db.writableDatabase.version = 3
        }
    }

    @Test fun placeholderDeviceUpgradingFirstCannotEraseOwnerOpeningBalance() {
        simulateVersionThree(accountDb, opening = null)
        val owner = UUID.randomUUID().toString()
        val ownerDb = AccountSession.databaseName(context, owner)
        try {
            simulateVersionThree(ownerDb, opening = 500)
            val ownerStore = FinanceRecordStore(context, owner)
            ownerStore.mergeRemote(store.pending())
            TransactionStore(context, ownerDb).use {
                assertEquals(510L, it.wallets().single { w -> w.id == "Travel" }.balance)
            }
            store.mergeRemote(ownerStore.pending())
            TransactionStore(context, accountDb).use {
                assertEquals(510L, it.wallets().single { w -> w.id == "Travel" }.balance)
            }
            assertTrue(store.pending().isEmpty())
        } finally {
            context.deleteDatabase(ownerDb)
        }
    }

    @Test fun combinedLegacyBackupReplacesVersionThreeTransactionPlaceholder() {
        simulateVersionThree(accountDb, opening = null)
        val wallet = JSONObject().put("id", "Travel").put("name", "Trip").put("openingBalance", 500)
        val backup = JSONObject().put("version", 1).put("planning", plans.exportData())
            .put("wallets", JSONArray().put(wallet)).put("caps", JSONObject().put("singleEnabled", true)
                .put("single", 100).put("dailyEnabled", false).put("daily", 200))
        store.importLegacyBackup(backup.toString())
        TransactionStore(context, accountDb).use {
            val restored = it.wallets().single { w -> w.id == "Travel" }
            assertEquals("Trip", restored.name)
            assertEquals(510L, restored.balance)
        }
        assertTrue(store.pending().any { it.id == "Travel" })
    }

    @Test fun suffixedPlaceholderCannotReplaceRealMigrationMetadata() {
        simulateVersionThree(accountDb, opening = null)
        context.openOrCreateDatabase(accountDb, Context.MODE_PRIVATE, null).use { db ->
            db.execSQL("UPDATE wallets SET name='Travel (2)' WHERE id='Travel'")
        }
        val candidate = store.pending().single { it.id == "Travel" }
        val owner = UUID.randomUUID().toString()
        val ownerDb = AccountSession.databaseName(context, owner)
        try {
            simulateVersionThree(ownerDb, opening = 500)
            val ownerStore = FinanceRecordStore(context, owner)
            ownerStore.mergeRemote(listOf(candidate))
            TransactionStore(context, ownerDb).use {
                assertEquals(510L, it.wallets().single { w -> w.id == "Travel" }.balance)
            }
            assertTrue(JSONObject(candidate.content).getBoolean("migrationPlaceholder"))
            store.mergeRemote(ownerStore.pending())
            assertTrue(store.pending().isEmpty())
        } finally {
            context.deleteDatabase(ownerDb)
        }
    }

    @Test fun zeroWalletAfterLastRemoteTransactionIsRemovedStillReachesNewDevice() {
        simulateVersionThree(accountDb, opening = null)
        context.openOrCreateDatabase(accountDb, Context.MODE_PRIVATE, null).use { db ->
            db.execSQL("UPDATE transactions SET deleted=1")
        }
        val candidate = store.pending().single { it.id == "Travel" }
        assertTrue(JSONObject(candidate.content).getBoolean("migrationPlaceholder"))
        val other = UUID.randomUUID().toString()
        val otherDb = AccountSession.databaseName(context, other)
        try {
            FinanceRecordStore(context, other).mergeRemote(listOf(candidate))
            TransactionStore(context, otherDb).use {
                assertEquals(0L, it.wallets().single { w -> w.id == "Travel" }.balance)
            }
            TransactionStore(context, accountDb).use { it.saveWallet("Travel", "Travel", 0) }
            assertTrue(!JSONObject(store.pending().single().content).has("migrationPlaceholder"))
        } finally {
            context.deleteDatabase(otherDb)
        }
    }

    @Test fun longSuffixedMigrationLabelFitsWalletPayloadAndKeepsId() {
        val id = "x".repeat(60)
        simulateVersionThree(accountDb, opening = null)
        context.openOrCreateDatabase(accountDb, Context.MODE_PRIVATE, null).use { db ->
            db.execSQL("UPDATE wallets SET id=?, name=? WHERE id='Travel'", arrayOf(id, "$id (2)"))
            db.execSQL("UPDATE transactions SET source_wallet=? WHERE source_wallet='Travel'", arrayOf(id))
        }
        val candidate = store.pending().single { it.id == id }
        val row = JSONObject(candidate.content)
        assertTrue(row.getBoolean("migrationPlaceholder"))
        assertTrue("generated migration label exceeds 60 characters", row.getString("name").length <= 60)
        store.confirmWrite(candidate, candidate)
        TransactionStore(context, accountDb).use {
            val wallet = it.wallets().single { w -> w.id == id }
            assertTrue(wallet.name.length <= 60)
            assertEquals(10L, wallet.balance)
        }
    }

    @Test fun transactionArrivingBeforeWalletCreatesCleanPlaceholder() {
        val tx = SavedTransaction("tx", 10, TransactionType.INCOME, "Salary", "", "Imported", null, 1, false)
        TransactionStore(context, accountDb).use { it.mergeRemote(listOf(tx), true) }
        val placeholder = store.all().single { it.kind == "wallets" && it.id == "Imported" }
        assertTrue(store.pending().isEmpty())
        val cloud = JSONObject(placeholder.content).put("name", "Travel").put("openingBalance", 20)
        store.mergeRemote(listOf(placeholder.copy(content = cloud.toString())))
        TransactionStore(context, accountDb).use {
            val wallet = it.wallets().single { w -> w.id == "Imported" }
            assertEquals("Travel", wallet.name)
            assertEquals(30L, wallet.balance)
        }
    }

    @Test fun budgetEditDoesNotQueueCloudGoalWithDifferentJsonFieldOrder() {
        val goal = JSONObject().put("title", "Trip").put("id", "goal").put("currentAmount", 10)
            .put("targetDate", "2030-06-01").put("iconName", "ic_plane").put("targetAmount", 100)
        store.mergeRemote(listOf(FinanceRecord("goals", "goal", goal.toString())))
        plans.saveBudget(Category.FOOD, 55)
        assertEquals(listOf("budgets"), store.pending().map { it.kind })
    }

    @Test fun newGoalTitleIsLimitedButAnOlderLongTitleStillLoads() {
        val title = "a".repeat(121)
        assertTrue(runCatching { plans.saveGoal(title, 100, "2030-06-01") }.isFailure)
        plans.saveGoal("a".repeat(120), 100, "2030-06-01")
        val existing = store.pending().single()
        store.acknowledge(existing)
        val legacy = existing.copy(content = JSONObject(existing.content).put("title", title).toString())
        store.mergeRemote(listOf(legacy))
        assertEquals(title, plans.savingsGoals().single().title)
    }

    @Test fun invalidServerReadbackKeepsExactSentRevisionPending() {
        plans.saveBudget(Category.FOOD, 123)
        val sent = store.pending().single()
        val malformed = sent.copy(content = "{}")
        assertTrue(runCatching { store.confirmWrite(sent, malformed) }.isFailure)
        assertEquals(listOf(sent), store.pending())
        store.confirmWrite(sent, sent)
        assertTrue(store.pending().isEmpty())
    }

    @Test fun twoDevicesCanMoveOneBudgetToDifferentCategories() {
        val original = plans.saveBudget(Category.FOOD, 123)
        val base = store.pending().single()
        store.acknowledge(base)
        val other = UUID.randomUUID().toString()
        try {
            val otherStore = FinanceRecordStore(context, other)
            otherStore.mergeRemote(listOf(base))
            plans.saveBudget(Category.TRANSPORT, 100, original.id)
            PlanningStore(context, other).saveBudget(Category.EDUCATION, 200, original.id)
            store.mergeRemote(otherStore.pending())
            assertEquals(setOf(Category.TRANSPORT.id, Category.EDUCATION.id), plans.budgets().map { it.categoryId }.toSet())
        } finally {
            context.deleteDatabase(AccountSession.databaseName(context, other))
        }
    }

    @Test fun concurrentWalletNamesHaveDistinctEditableLabelsAndKeepRawNames() {
        fun wallet(id: String, name: String, amount: Long) =
            FinanceRecord.fromWallet(Wallet(id = id, name = name, openingBalance = amount))
        // Different insertion order on another device must yield the same labels.
        store.mergeRemote(listOf(wallet("b", "TRAVEL", 22), wallet("c", "Travel (2)", 33), wallet("a", "Travel", 11)))
        TransactionStore(context, accountDb).use {
            val wallets = it.wallets().associateBy { w -> w.id }
            assertEquals("Travel", wallets.getValue("a").name)
            assertEquals("TRAVEL (3)", wallets.getValue("b").name)
            assertEquals("Travel (2)", wallets.getValue("c").name)
            assertEquals(22L, wallets.getValue("b").balance)
            val raw = store.all().single { row -> row.id == "b" }
            assertEquals("TRAVEL", JSONObject(raw.content).getString("name"))
            assertTrue(store.pending().isEmpty())
            it.saveWallet("b", wallets.getValue("b").name, 44)
            assertEquals(44L, it.wallets().single { w -> w.id == "b" }.balance)
        }
    }

    @Test fun legacyBackupImportsOnlyCleanRecordsAndPreservesLocalTombstones() {
        val budget = plans.saveBudget(Category.FOOD, 99)
        val goal = plans.saveGoal("Trip", 1000, "2030-06-01")
        val savedPlans = plans.exportData()
        plans.deleteGoal(goal.id)
        plans.saveBudget(Category.FOOD, 777, budget.id)
        val backup = JSONObject().put("version", 1).put("planning", savedPlans)
            .put("wallets", JSONArray().put(JSONObject().put("id", "Travel").put("name", "Trip").put("openingBalance", 50)))
            .put("caps", JSONObject().put("singleEnabled", true).put("single", 20).put("dailyEnabled", false).put("daily", 80))
        store.importLegacyBackup(backup.toString())
        assertTrue(plans.savingsGoals().isEmpty())
        assertEquals(777L, plans.budgets().single().limitAmount)
        assertEquals(80L, FinanceRepository.getSpendingCaps(context, uid).maxDailyCap)
        assertTrue(store.pending().any { it.id == "Travel" })
        val invalid = backup.put("caps", JSONObject()).toString()
        val before = store.all()
        assertTrue(runCatching { store.importLegacyBackup(invalid) }.isFailure)
        assertEquals(before, store.all())
    }

    @Test fun savedWalletHasDurablePendingRecord() {
        val name = "finance-storage-${UUID.randomUUID()}.db"
        try {
            TransactionStore(context, name).use { it.saveWallet(null, "Travel", 123) }
            TransactionStore(context, name).use { store ->
                val db = store.readableDatabase
                val exists = db.rawQuery("SELECT name FROM sqlite_master WHERE name='finance_records'", null)
                    .use { it.count }
                assertEquals("finance record table must survive reopening", 1, exists)
                db.rawQuery("SELECT id FROM finance_records WHERE kind='wallets' AND dirty=1", null).use {
                    assertEquals(1, it.count)
                    it.moveToFirst()
                    assertEquals("Travel", it.getString(0))
                }
            }
        } finally {
            context.deleteDatabase(name)
        }
    }
}
