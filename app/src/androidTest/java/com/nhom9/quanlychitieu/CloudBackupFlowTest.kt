package com.nhom9.quanlychitieu

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import androidx.test.platform.app.InstrumentationRegistry
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.google.android.gms.tasks.Tasks
import com.google.firebase.auth.FirebaseAuth
import com.google.firebase.firestore.FirebaseFirestore
import com.google.firebase.firestore.Source
import com.nhom9.quanlychitieu.data.*
import com.nhom9.quanlychitieu.model.*
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import java.util.UUID
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit

@RunWith(AndroidJUnit4::class)
class CloudBackupFlowTest {
    private val context = ApplicationProvider.getApplicationContext<Context>()
    private val instrumentation = InstrumentationRegistry.getInstrumentation()

    @Test fun backupRestoresWalletPlansAndCapsWithoutLosingPendingTransactions() {
        val auth = FirebaseAuth.getInstance()
        val user = Tasks.await(auth.createUserWithEmailAndPassword("backup-${UUID.randomUUID()}@example.test", "Fixture123!"), 20, TimeUnit.SECONDS).user!!
        TransactionRepository.resetSession()
        val database = AccountSession.databaseName(context, user.uid)
        val plans = PlanningStore(context, user.uid)
        val emptyPlans = plans.exportData()
        try {
            TransactionStore(context, database).use { it.saveWallet("Tiền mặt", "Ví dự phòng", 900_000L) }
            plans.saveBudget(Category.FOOD, 700_000L)
            FinanceRepository.saveSpendingCaps(context, user.uid, SpendingCaps(true, 1_000_000_000_001L, true, Long.MAX_VALUE))
            val cloud = CloudBackupRepository(context)
            awaitResult<Unit> { cloud.upload(it) }.getOrThrow()
            val backup = awaitResult<CloudBackupRepository.Backup?> { cloud.download(it) }.getOrThrow()!!
            FinanceRecordStore(context, user.uid).access { sql ->
                sql.execSQL("UPDATE finance_records SET content=? WHERE kind='caps'",
                    arrayOf("{\"singleEnabled\":true,\"single\":100,\"dailyEnabled\":true,\"daily\":0}"))
            }
            assertTrue(awaitResult<Unit> { cloud.upload(it) }.isFailure)
            assertEquals(backup, awaitResult<CloudBackupRepository.Backup?> { cloud.download(it) }.getOrThrow())
            TransactionStore(context, database).use {
                it.saveWallet("Tiền mặt", "Ví đã thay tên", 50_000L)
                it.createPending(SavedTransaction("pending-${UUID.randomUUID()}", 20_000L, TransactionType.EXPENSE,
                    Category.FOOD.displayName, "Giữ giao dịch ngoại tuyến", "Tiền mặt", null, System.currentTimeMillis(), false))
            }
            plans.importData(emptyPlans)
            FinanceRepository.saveSpendingCaps(context, user.uid, SpendingCaps(false, 100L, false, 100L))
            awaitResult<Unit> { cloud.restore(backup, it) }.getOrThrow()
            TransactionStore(context, database).use {
                assertEquals("Ví dự phòng", it.wallets().first { w -> w.id == "Tiền mặt" }.name)
                assertEquals(880_000L, it.wallets().first { w -> w.id == "Tiền mặt" }.balance)
                assertEquals(1, it.pending().size)
            }
            assertEquals(700_000L, plans.budgets().single().limitAmount)
            assertEquals(SpendingCaps(true, 1_000_000_000_001L, true, Long.MAX_VALUE),
                FinanceRepository.getSpendingCaps(context, user.uid))
            assertTrue(awaitResult<Unit> { cloud.restore(CloudBackupRepository.Backup("{}", 0), it) }.isFailure)
            assertEquals(700_000L, plans.budgets().single().limitAmount)
            assertTrue(Tasks.await(FirebaseFirestore.getInstance().collection("users").document(user.uid)
                .collection("backups").document("finance").get(Source.SERVER), 20, TimeUnit.SECONDS).exists())
        } finally {
            TransactionRepository.resetSession()
            plans.importData(emptyPlans)
            context.deleteDatabase(database)
            context.deleteSharedPreferences(AccountSession.preferencesName(context, user.uid))
            Tasks.await(FirebaseFirestore.getInstance().collection("users").document(user.uid).collection("backups").document("finance").delete(), 20, TimeUnit.SECONDS)
            Tasks.await(user.delete(), 20, TimeUnit.SECONDS)
            auth.signOut()
        }
    }

    @Test fun appLockIsScopedToAccountAndRelocksWhenRequested() {
        IsolatedTransactionTest().use {
            AppLock.setEnabled(context, true)
            assertFalse(AppLock.needsUnlock(context))
            AppLock.lock()
            assertTrue(AppLock.needsUnlock(context))
            AppLock.unlock()
            assertFalse(AppLock.needsUnlock(context))
            AppLock.setEnabled(context, false)
            AppLock.lock()
            assertFalse(AppLock.needsUnlock(context))
        }
        IsolatedTransactionTest().use { assertFalse(AppLock.enabled(context)) }
    }

    private fun <T> awaitResult(action: ((Result<T>) -> Unit) -> Unit): Result<T> {
        val latch = CountDownLatch(1)
        var answer: Result<T>? = null
        instrumentation.runOnMainSync { action { answer = it; latch.countDown() } }
        assertTrue("Operation timed out", latch.await(35, TimeUnit.SECONDS))
        return requireNotNull(answer)
    }
}
