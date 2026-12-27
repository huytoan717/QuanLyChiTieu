package com.nhom9.quanlychitieu

import android.content.Context
import android.content.Intent
import android.os.SystemClock
import androidx.test.core.app.ActivityScenario
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.google.android.gms.tasks.Tasks
import com.google.firebase.auth.FirebaseAuth
import com.google.firebase.firestore.FirebaseFirestore
import com.google.firebase.firestore.Source
import com.nhom9.quanlychitieu.data.AccountSession
import com.nhom9.quanlychitieu.data.AuthRepository
import com.nhom9.quanlychitieu.data.FinanceRepository
import com.nhom9.quanlychitieu.data.FinanceRecord
import com.nhom9.quanlychitieu.data.FinanceRecordStore
import com.nhom9.quanlychitieu.data.FinanceSync
import com.nhom9.quanlychitieu.data.FirestoreFinanceRemote
import com.nhom9.quanlychitieu.data.PlanningStore
import com.nhom9.quanlychitieu.data.TransactionRepository
import com.nhom9.quanlychitieu.data.TransactionStore
import com.nhom9.quanlychitieu.model.Category
import com.nhom9.quanlychitieu.model.SpendingCaps
import com.nhom9.quanlychitieu.ui.main.MainActivity
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import java.security.MessageDigest
import java.util.UUID
import java.util.concurrent.ArrayBlockingQueue
import java.util.concurrent.TimeUnit

@RunWith(AndroidJUnit4::class)
class AutoFinanceSyncTest {
    private val context = ApplicationProvider.getApplicationContext<Context>()
    private val instrumentation = InstrumentationRegistry.getInstrumentation()
    private val auth = FirebaseAuth.getInstance()
    private val db = FirebaseFirestore.getInstance()

    @Test fun changesUploadAutomaticallyWithoutOpeningBackupScreen() = withAccount { uid ->
        ActivityScenario.launch<MainActivity>(Intent(context, MainActivity::class.java)).use {
            val saved = ArrayBlockingQueue<Result<Unit>>(1)
            instrumentation.runOnMainSync {
                TransactionRepository.get(context).saveWallet(null, "Ví tự động", 400_000L) { saved.add(it) }
            }
            requireNotNull(saved.poll(10, TimeUnit.SECONDS)).getOrThrow()
            val plans = PlanningStore(context, uid)
            plans.saveBudget(Category.FOOD, 700_000L)
            val goal = plans.saveGoal("Du lịch", 2_000_000L, "2027-12-31")
            plans.adjustGoalSavings(goal.id, 120_000L)
            assertTrue(FinanceRepository.saveSpendingCaps(context, uid, SpendingCaps(true, 333_000L, true, 777_000L)))
            awaitCondition("Wallet, budget, goal and caps must upload without manual backup") {
                val rows = Tasks.await(db.collection("users").document(uid).collection("finance").get(Source.SERVER), 10, TimeUnit.SECONDS)
                rows.documents.mapNotNull { it.getString("kind") }.toSet().containsAll(setOf("wallets", "budgets", "goals", "caps"))
            }
            val rows = Tasks.await(db.collection("users").document(uid).collection("finance").get(Source.SERVER), 10, TimeUnit.SECONDS)
            assertEquals(400_000L, JSONObject(rows.documents.single { it.getString("kind") == "wallets" &&
                it.getString("id") == "Ví tự động" }.getString("content")!!).getLong("openingBalance"))
            assertEquals(120_000L, JSONObject(rows.documents.single { it.getString("kind") == "goals" }
                .getString("content")!!).getLong("currentAmount"))
        }
    }

    @Test fun existingServerDataAppearsOnFreshLocalAccount() = withAccount { uid ->
        val content = JSONObject().put("id", "budget-remote").put("categoryId", Category.FOOD.id)
            .put("categoryName", Category.FOOD.displayName).put("limitAmount", 820_000L).toString()
        val key = "budgets_" + MessageDigest.getInstance("SHA-256").digest(Category.FOOD.id.toByteArray())
            .joinToString("") { "%02x".format(it) }
        Tasks.await(db.collection("users").document(uid).collection("finance").document(key).set(mapOf(
            "version" to 1, "userId" to uid, "key" to key, "kind" to "budgets", "id" to Category.FOOD.id,
            "content" to content, "deleted" to false, "updatedAt" to com.google.firebase.firestore.FieldValue.serverTimestamp()
        )), 10, TimeUnit.SECONDS)
        ActivityScenario.launch<MainActivity>(Intent(context, MainActivity::class.java)).use {
            awaitCondition("Existing cloud budget must appear automatically after login") {
                PlanningStore(context, uid).budgets().singleOrNull()?.limitAmount == 820_000L
            }
        }
    }

    @Test fun editsAndDeletesSyncInBothDirections() = withAccount { uid ->
        ActivityScenario.launch<MainActivity>(Intent(context, MainActivity::class.java)).use {
            val plans = PlanningStore(context, uid)
            val budget = plans.saveBudget(Category.FOOD, 100)
            val goal = plans.saveGoal("Trip", 900, "2030-12-31")
            val records = FinanceRecordStore(context, uid)
            TransactionStore(context, AccountSession.databaseName(context, uid)).use { store ->
                store.saveWallet(null, "Travel", 1000)
            }
            awaitCondition("Initial records uploaded") { records.pending().isEmpty() }
            val wallet = records.all().single { row -> row.id == "Travel" }
            val cloudGoal = records.all().single { row -> row.id == goal.id }
            writeRemote(uid, wallet.copy(content = JSONObject(wallet.content).put("name", "Renamed")
                .put("openingBalance", 2000).toString()))
            writeRemote(uid, cloudGoal.copy(content = JSONObject(cloudGoal.content).put("currentAmount", 250).toString()))
            writeRemote(uid, FinanceRecord.fromCaps(SpendingCaps(false, 333, true, 999)))
            awaitCondition("Remote wallet, goal and caps update locally") {
                plans.savingsGoals().single().currentAmount == 250L &&
                    FinanceRepository.getSpendingCaps(context, uid).maxDailyCap == 999L &&
                    TransactionStore(context, AccountSession.databaseName(context, uid)).use { store ->
                        store.wallets().any { row -> row.id == "Travel" && row.name == "Renamed" && row.balance == 2000L }
                    }
            }
            plans.deleteBudget(budget.id)
            plans.deleteGoal(goal.id)
            TransactionStore(context, AccountSession.databaseName(context, uid)).use { store ->
                store.saveWallet(wallet.id, "Renamed", 0)
                store.deleteWallet(wallet.id)
            }
            awaitCondition("All deletions reach server") {
                val docs = Tasks.await(db.collection("users").document(uid).collection("finance").get(Source.SERVER), 10, TimeUnit.SECONDS)
                docs.documents.count { row -> row.getBoolean("deleted") == true } == 3 && records.pending().isEmpty()
            }
            writeRemote(uid, FinanceRecord.tombstone("caps", "limits"))
            awaitCondition("Remote reset restores default caps") {
                FinanceRepository.getSpendingCaps(context, uid) == SpendingCaps()
            }
            instrumentation.runOnMainSync { FinanceSync.stop(); FinanceSync.start(context) }
            awaitCondition("Restart confirms server") { FinanceSync.state.value?.connected == true }
            assertTrue(plans.budgets().isEmpty())
            assertTrue(plans.savingsGoals().isEmpty())
        }
    }

    @Test fun offlineChangesSurviveSyncRestartAndUploadAfterReconnect() = withAccount { uid ->
        ActivityScenario.launch<MainActivity>(Intent(context, MainActivity::class.java)).use {
            val plans = PlanningStore(context, uid)
            val goal = plans.saveGoal("Trip", 900, "2030-12-31")
            val records = FinanceRecordStore(context, uid)
            awaitCondition("Initial upload") { records.pending().isEmpty() }
            Tasks.await(db.disableNetwork(), 10, TimeUnit.SECONDS)
            try {
                plans.adjustGoalSavings(goal.id, 150)
                plans.saveBudget(Category.FOOD, 350)
                instrumentation.runOnMainSync { FinanceSync.stop(); FinanceSync.start(context) }
                assertEquals(setOf("goals", "budgets"), records.pending().map { row -> row.kind }.toSet())
                assertEquals(150L, PlanningStore(context, uid).savingsGoals().single().currentAmount)
            } finally {
                Tasks.await(db.enableNetwork(), 10, TimeUnit.SECONDS)
            }
            awaitCondition("Reopened sync uploads durable changes") { records.pending().isEmpty() }
            val rows = Tasks.await(db.collection("users").document(uid).collection("finance").get(Source.SERVER), 10, TimeUnit.SECONDS)
            assertEquals(150L, JSONObject(rows.documents.single { row -> row.getString("kind") == "goals" }.getString("content")!!).getLong("currentAmount"))
            assertEquals(350L, JSONObject(rows.documents.single { row -> row.getString("kind") == "budgets" }.getString("content")!!).getLong("limitAmount"))
        }
    }

    @Test fun legacyBackupMigratesAutomaticallyOnlyWhenNewCollectionIsEmpty() = withAccount { uid ->
        val plansJson = JSONObject().put("version", 1).put("budgets", org.json.JSONArray())
            .put("goals", org.json.JSONArray()).toString()
        val caps = FinanceRecord.fromCaps(SpendingCaps(false, 400, true, 800))
        val backup = JSONObject().put("version", 1).put("planning", plansJson)
            .put("wallets", org.json.JSONArray().put(JSONObject().put("id", "Legacy").put("name", "Old wallet").put("openingBalance", 600)))
            .put("caps", JSONObject(caps.content)).toString()
        Tasks.await(db.collection("users").document(uid).collection("backups").document("finance")
            .set(mapOf("version" to 1, "content" to backup)), 10, TimeUnit.SECONDS)
        ActivityScenario.launch<MainActivity>(Intent(context, MainActivity::class.java)).use {
            val records = FinanceRecordStore(context, uid)
            awaitCondition("Old backup imported and sent as separate records") {
                records.all().any { row -> row.id == "Legacy" } && records.pending().isEmpty()
            }
            assertEquals(800L, FinanceRepository.getSpendingCaps(context, uid).maxDailyCap)
            TransactionStore(context, AccountSession.databaseName(context, uid)).use { store ->
                store.saveWallet("Legacy", "Old wallet", 0)
                store.deleteWallet("Legacy")
            }
            awaitCondition("Delete synced") { records.pending().isEmpty() }
            instrumentation.runOnMainSync { FinanceSync.stop(); FinanceSync.start(context) }
            awaitCondition("Restart confirms server") { FinanceSync.state.value?.connected == true }
            assertTrue(records.all().single { row -> row.id == "Legacy" }.deleted)
        }
    }

    private fun writeRemote(uid: String, record: FinanceRecord) {
        val key = FirestoreFinanceRemote.key(record.kind, record.id)
        Tasks.await(db.collection("users").document(uid).collection("finance").document(key).set(mapOf(
            "version" to 1, "userId" to uid, "key" to key, "kind" to record.kind, "id" to record.id,
            "content" to record.content, "deleted" to record.deleted,
            "updatedAt" to com.google.firebase.firestore.FieldValue.serverTimestamp()
        )), 10, TimeUnit.SECONDS)
    }

    @Test fun rejectedLegacyRecordDoesNotBlockOtherChanges() = withAccount { uid ->
        val invalidGoal = JSONObject().put("id", "too-large").put("title", "x".repeat(100_001))
            .put("targetAmount", 500).put("currentAmount", 0).put("targetDate", "2030-12-31").put("iconName", "ic_plane")
        val records = FinanceRecordStore(context, uid)
        records.access { sql -> FinanceRecordStore.write(sql, FinanceRecord("goals", "too-large", invalidGoal.toString()), true) }
        PlanningStore(context, uid).saveBudget(Category.FOOD, 555)
        instrumentation.runOnMainSync { FinanceSync.start(context) }
        awaitCondition("Rejected old record must not block valid budget") {
            Tasks.await(db.collection("users").document(uid).collection("finance").get(Source.SERVER), 10, TimeUnit.SECONDS)
                .documents.any { row -> row.getString("kind") == "budgets" } &&
                records.pending().map { row -> row.id } == listOf("too-large") && FinanceSync.state.value?.failed == true
        }
        assertEquals("too-large", records.pending().single().id)
        assertTrue(FinanceSync.state.value?.failed == true)
    }

    @Test fun historicalCollectionsRestoreAutomaticallyWithoutCombinedBackup() = withAccount { uid ->
        // Only the local emulator accepts this administrator fixture token.
        assertEquals("127.0.0.1:8080", db.firestoreSettings.host)
        val fields = JSONObject().put("categoryId", JSONObject().put("stringValue", Category.FOOD.id))
            .put("categoryName", JSONObject().put("stringValue", Category.FOOD.displayName))
            .put("limitAmount", JSONObject().put("integerValue", "123456"))
        val project = com.google.firebase.FirebaseApp.getInstance().options.projectId
        val url = java.net.URL("http://127.0.0.1:8080/v1/projects/$project/databases/(default)/documents/users/$uid/budgets?documentId=legacy")
        val connection = url.openConnection() as java.net.HttpURLConnection
        try {
            connection.requestMethod = "POST"
            connection.setRequestProperty("Authorization", "Bearer owner")
            connection.setRequestProperty("Content-Type", "application/json")
            connection.doOutput = true
            connection.outputStream.use { it.write(JSONObject().put("fields", fields).toString().toByteArray()) }
            assertEquals(200, connection.responseCode)
        } finally { connection.disconnect() }
        ActivityScenario.launch<MainActivity>(Intent(context, MainActivity::class.java)).use {
            awaitCondition("Historical collection must migrate without any button") {
                PlanningStore(context, uid).budgets().singleOrNull()?.limitAmount == 123456L &&
                    FinanceRecordStore(context, uid).pending().isEmpty()
            }
        }
    }

    @Test fun changingAccountsKeepsPendingChangesWithTheirOwner() = withAccount { firstUid ->
        val firstEmail = requireNotNull(auth.currentUser?.email)
        instrumentation.runOnMainSync { FinanceSync.start(context) }
        awaitCondition("First account connected") { FinanceSync.state.value?.connected == true }
        Tasks.await(db.disableNetwork(), 10, TimeUnit.SECONDS)
        PlanningStore(context, firstUid).saveGoal("Private first goal", 900, "2030-12-31")
        assertTrue(FinanceRecordStore(context, firstUid).pending().isNotEmpty())
        instrumentation.runOnMainSync { AuthRepository.logout(context) }
        val second = requireNotNull(Tasks.await(auth.createUserWithEmailAndPassword(
            "second-${UUID.randomUUID()}@example.test", "Fixture123!"), 15, TimeUnit.SECONDS).user)
        try {
            instrumentation.runOnMainSync { FinanceSync.start(context) }
            PlanningStore(context, second.uid).saveBudget(Category.SHOPPING, 321)
            Tasks.await(db.enableNetwork(), 10, TimeUnit.SECONDS)
            awaitCondition("Second account's own budget uploads") {
                FinanceRecordStore(context, second.uid).pending().isEmpty()
            }
            val secondRows = Tasks.await(db.collection("users").document(second.uid).collection("finance")
                .get(Source.SERVER), 10, TimeUnit.SECONDS)
            assertEquals(listOf("budgets"), secondRows.documents.map { it.getString("kind") })
            assertTrue(PlanningStore(context, second.uid).savingsGoals().isEmpty())
        } finally {
            Tasks.await(db.enableNetwork(), 10, TimeUnit.SECONDS)
            instrumentation.runOnMainSync { AuthRepository.logout(context) }
            TransactionStore.io.submit {}.get(10, TimeUnit.SECONDS)
            context.deleteDatabase(AccountSession.databaseName(context, second.uid))
        }
        Tasks.await(auth.signInWithEmailAndPassword(firstEmail, "Fixture123!"), 15, TimeUnit.SECONDS)
        instrumentation.runOnMainSync { FinanceSync.start(context) }
        awaitCondition("First account resumes its own pending goal") {
            FinanceRecordStore(context, firstUid).pending().isEmpty()
        }
        val firstRows = Tasks.await(db.collection("users").document(firstUid).collection("finance").get(Source.SERVER), 10, TimeUnit.SECONDS)
        assertEquals(listOf("goals"), firstRows.documents.map { it.getString("kind") })
        assertEquals("Private first goal", PlanningStore(context, firstUid).savingsGoals().single().title)
    }

    @Test fun migratedPlaceholderCannotOverwriteExistingServerWalletOrDeletion() = withAccount { uid ->
        val content = JSONObject().put("id", "Travel").put("name", "Trip").put("openingBalance", 700).toString()
        val real = FinanceRecord("wallets", "Travel", content)
        writeRemote(uid, real)
        val placeholder = real.copy(content = JSONObject().put("id", "Travel").put("name", "Travel (2)")
            .put("openingBalance", 0).put("migrationPlaceholder", true).toString())
        FirestoreFinanceRemote(uid).use { remote ->
            fun send(): FinanceRecord {
                val answer = ArrayBlockingQueue<Result<FinanceRecord>>(1)
                instrumentation.runOnMainSync { remote.write(placeholder) { answer.add(it) } }
                return requireNotNull(answer.poll(10, TimeUnit.SECONDS)).getOrThrow()
            }
            val existing = send()
            assertEquals(700L, JSONObject(existing.content).getLong("openingBalance"))
            writeRemote(uid, real.copy(content = "", deleted = true))
            assertTrue("Provisional migration cannot resurrect deleted wallet", send().deleted)
        }
    }

    private fun withAccount(check: (String) -> Unit) {
        instrumentation.runOnMainSync { AuthRepository.logout(context) }
        val user = requireNotNull(Tasks.await(auth.createUserWithEmailAndPassword(
            "auto-sync-${UUID.randomUUID()}@example.test", "Fixture123!"), 15, TimeUnit.SECONDS).user)
        try { check(user.uid) } finally {
            instrumentation.runOnMainSync { AuthRepository.logout(context) }
            TransactionStore.io.submit {}.get(10, TimeUnit.SECONDS)
            context.deleteDatabase(AccountSession.databaseName(context, user.uid))
            context.deleteSharedPreferences(PlanningStore.preferencesName(user.uid))
            context.deleteSharedPreferences(AccountSession.preferencesName(context, user.uid))
            // Emulator-only fixtures are left server-side until its disposable suite is stopped.
        }
    }

    private fun awaitCondition(message: String, condition: () -> Boolean) {
        val deadline = SystemClock.uptimeMillis() + 6000
        while (!condition()) {
            assertTrue(message, SystemClock.uptimeMillis() < deadline)
            SystemClock.sleep(100)
        }
    }
}
