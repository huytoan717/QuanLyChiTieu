package com.nhom9.quanlychitieu

import android.content.Context
import androidx.test.core.app.ActivityScenario
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.nhom9.quanlychitieu.data.*
import com.nhom9.quanlychitieu.model.*
import com.nhom9.quanlychitieu.ui.account.NotificationsActivity
import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import java.io.IOException
import java.util.Calendar
import java.util.UUID

@RunWith(AndroidJUnit4::class)
class FinanceRestoreRecoveryTest {
    private val context = ApplicationProvider.getApplicationContext<Context>()
    private val uid = UUID.randomUUID().toString()
    private val name = AccountSession.databaseName(context, uid)

    private fun payload(plans: String, walletCount: Int = 1): String {
        val wallets = JSONArray()
        repeat(walletCount) { i ->
            wallets.put(JSONObject().put("id", "w$i").put("name", "Wallet $i").put("openingBalance", 1L))
        }
        return JSONObject().put("version", 1).put("planning", plans).put("wallets", wallets)
            .put("caps", JSONObject().put("singleEnabled", true).put("single", 1_000_000_000_001L)
                .put("dailyEnabled", true).put("daily", Long.MAX_VALUE)).toString()
    }

    @Test fun freshInstanceReplaysInterruptedRestoreAndKeepsLaterEdits() {
        val plans = PlanningStore(context, uid)
        val empty = plans.exportData()
        plans.saveBudget(Category.FOOD, 8_000L)
        val content = payload(plans.exportData())
        plans.importData(empty)
        val originalCaps = SpendingCaps(false, 10, false, 20)
        FinanceRepository.saveSpendingCaps(context, uid, originalCaps)
        try {
            val interrupted = FinanceRestore(context, uid) { throw IOException("Stopped before writing caps") }
            assertTrue(runCatching { interrupted.restore(content) {} }.exceptionOrNull() is IOException)
            assertEquals(8_000L, PlanningStore(context, uid).budgets().single().limitAmount)
            assertEquals(originalCaps, FinanceRepository.getSpendingCaps(context, uid))
            TransactionStore(context, name).use { db ->
                assertTrue(db.wallets().any { it.id == "w0" })
                db.readableDatabase.rawQuery("SELECT count(*) FROM pending_finance_restore", null).use {
                    assertTrue(it.moveToFirst()); assertEquals(1, it.getInt(0))
                }
            }
            FinanceRestore(context, uid).recover()
            assertEquals(Long.MAX_VALUE, FinanceRepository.getSpendingCaps(context, uid).maxDailyCap)
            TransactionStore(context, name).use { db ->
                db.readableDatabase.rawQuery("SELECT count(*) FROM pending_finance_restore", null).use {
                    assertTrue(it.moveToFirst()); assertEquals(0, it.getInt(0))
                }
            }
            FinanceRepository.saveSpendingCaps(context, uid, originalCaps)
            FinanceRestore(context, uid).recover()
            assertEquals(originalCaps, FinanceRepository.getSpendingCaps(context, uid))
        } finally {
            context.deleteDatabase(name)
            context.deleteSharedPreferences(PlanningStore.preferencesName(uid))
            context.deleteSharedPreferences(AccountSession.preferencesName(context, uid))
        }
    }

    @Test fun backupSupportsMoreThanOneThousandWalletsWithinPayloadLimit() {
        val json = payload(PlanningStore(context, uid).exportData(), 1001)
        assertEquals(1001, FinanceRestore(context, uid).parse(json).wallets.size)
    }

    @Test fun legacyCapsOnlyCanBeImportedAndConfiguredDefaultsHavePriority() {
        val legacy = mapOf("maxSingleTransactionCap" to 9_000L, "maxDailyCap" to 8_000L,
            "isSingleCapEnabled" to true, "dailyCapEnabled" to false)
        try {
            assertTrue(FinanceRepository.importLegacyData(context, uid, emptyList(), emptyList(), legacy))
            assertEquals(SpendingCaps(true, 9_000L, false, 8_000L), FinanceRepository.getSpendingCaps(context, uid))
            FinanceRepository.saveSpendingCaps(context, uid, SpendingCaps())
            assertFalse(FinanceRepository.importLegacyData(context, uid, emptyList(), emptyList(), legacy))
            assertEquals(SpendingCaps(), FinanceRepository.getSpendingCaps(context, uid))
        } finally {
            context.deleteSharedPreferences(AccountSession.preferencesName(context, uid))
        }
    }

    @Test fun openingNotificationsAppliesDueContributionOnceWithoutOpeningBudget() {
        IsolatedTransactionTest().use { fixture ->
            val owner = requireNotNull(AuthRepository.currentUser()).uid
            val plans = PlanningStore(context, owner)
            try {
                val firstOfMonth = Calendar.getInstance().apply { set(Calendar.DAY_OF_MONTH, 1) }
                plans.saveGoal("Train pass", 50L, "2030-01-01", MonthlyContribution(50L, 1), today = firstOfMonth)
                ActivityScenario.launch(NotificationsActivity::class.java).use { screen ->
                    screen.onActivity { assertEquals(50L, plans.savingsGoals().single().currentAmount) }
                    screen.recreate()
                    screen.onActivity { assertEquals(50L, plans.savingsGoals().single().currentAmount) }
                    fixture.withStore { assertTrue(it.all().isEmpty()) }
                }
            } finally {
                context.deleteSharedPreferences(PlanningStore.preferencesName(owner))
            }
        }
    }
}
