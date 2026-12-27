package com.nhom9.quanlychitieu

import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.Rect
import android.os.SystemClock
import android.util.Base64
import android.view.View
import androidx.test.core.app.ApplicationProvider
import androidx.test.espresso.Espresso.onView
import androidx.test.espresso.Espresso.pressBack
import androidx.test.espresso.NoMatchingViewException
import androidx.test.espresso.UiController
import androidx.test.espresso.ViewAction
import androidx.test.espresso.action.ViewActions.click
import androidx.test.espresso.action.ViewActions.closeSoftKeyboard
import androidx.test.espresso.action.ViewActions.replaceText
import androidx.test.espresso.assertion.ViewAssertions.matches
import androidx.test.espresso.matcher.RootMatchers.isDialog
import androidx.test.espresso.matcher.ViewMatchers.*
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.google.android.gms.tasks.Tasks
import com.google.firebase.FirebaseApp
import com.google.firebase.auth.FirebaseAuth
import com.google.firebase.firestore.FirebaseFirestore
import com.google.firebase.firestore.FirebaseFirestoreException
import com.google.firebase.firestore.FirebaseFirestoreSettings
import com.google.firebase.firestore.MemoryCacheSettings
import com.google.firebase.firestore.Source
import com.nhom9.quanlychitieu.data.AccountSession
import com.nhom9.quanlychitieu.data.AuthRepository
import com.nhom9.quanlychitieu.data.FinanceRepository
import com.nhom9.quanlychitieu.data.FinanceRecordStore
import com.nhom9.quanlychitieu.data.FinanceSync
import com.nhom9.quanlychitieu.data.PlanningStore
import com.nhom9.quanlychitieu.data.TransactionRepository
import com.nhom9.quanlychitieu.data.TransactionStore
import com.nhom9.quanlychitieu.model.Category
import com.nhom9.quanlychitieu.model.SpendingCaps
import org.hamcrest.CoreMatchers.allOf
import org.hamcrest.Matcher
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Assume.assumeTrue
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File
import java.util.UUID
import java.util.concurrent.TimeUnit
import java.util.concurrent.ExecutionException

/** Chạy riêng trên máy ảo sạch với -e liveFirebaseProject <project-id>. */
@RunWith(AndroidJUnit4::class)
class LiveFirebaseAuthTest {
    @Test
    fun registerLogoutAndLoginOnRealFirebase() {
        val instrumentation = InstrumentationRegistry.getInstrumentation()
        val project = FirebaseApp.getInstance().options.projectId
        assumeTrue(InstrumentationRegistry.getArguments().getString("liveFirebaseProject") == project)
        val context = ApplicationProvider.getApplicationContext<Context>()
        val auth = FirebaseAuth.getInstance()
        assertNull("Use a clean test device; do not replace an existing account", auth.currentUser)
        val email = "codex-auth-${UUID.randomUUID()}@example.test"
        val password = "Aa1!${UUID.randomUUID()}"
        val name = "Kiểm thử Firebase thật"
        val evidence = JSONObject().put("projectId", project).put("email", email)
        val output = File(context.getExternalFilesDir(null), "live-auth-check").apply { mkdirs() }
        var registeredUid: String? = null
        try {
            val launcher = requireNotNull(context.packageManager.getLaunchIntentForPackage(context.packageName))
            context.startActivity(launcher.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK))
            waitFor(withId(R.id.main_login))
            tap(R.id.btnOpenRegister)
            waitFor(withId(R.id.main_register))
            enter(R.id.edtRegisterName, name)
            enter(R.id.edtRegisterEmail, email)
            enter(R.id.edtRegisterPassword, password)
            enter(R.id.edtRegisterConfirm, password)
            tap(R.id.btnRegister)
            waitFor(withId(R.id.txtHomeGreeting))
            val user = requireNotNull(auth.currentUser)
            registeredUid = user.uid
            assertEquals(name, user.displayName)
            assertEquals(email, user.email)
            assertFalse(user.isAnonymous)
            evidence.put("registration", true).put("uid", user.uid)

            val token = requireNotNull(Tasks.await(user.getIdToken(true), 30, TimeUnit.SECONDS).token)
            val header = JSONObject(String(Base64.decode(token.split('.')[0], Base64.URL_SAFE)))
            val claims = JSONObject(String(Base64.decode(token.split('.')[1], Base64.URL_SAFE)))
            assertEquals("RS256", header.getString("alg"))
            assertEquals(project, claims.getString("aud"))
            assertEquals("https://securetoken.google.com/$project", claims.getString("iss"))
            evidence.put("cloudTokenVerified", true)
            tap(R.id.btnTabAccount)
            waitFor(allOf(withId(R.id.txtAccountEmail), withText(email)))
            screenshot(output, "01-registered-account")
            tap(R.id.btnLogout)
            onView(withId(android.R.id.button1)).inRoot(isDialog()).perform(click())
            waitFor(withId(R.id.main_login))
            assertNull(auth.currentUser)
            evidence.put("logout", true)
            screenshot(output, "02-logged-out")

            enter(R.id.edtLoginEmail, email)
            enter(R.id.edtLoginPassword, "WrongPassword123!")
            tap(R.id.btnLogin)
            waitFor(allOf(withId(R.id.txtLoginStatus), withText(R.string.auth_invalid_credentials)))
            assertNull(auth.currentUser)
            evidence.put("wrongPasswordRejected", true)
            enter(R.id.edtLoginPassword, password)
            tap(R.id.btnLogin)
            waitFor(withId(R.id.txtHomeGreeting))
            assertEquals(registeredUid, auth.currentUser?.uid)
            evidence.put("loginSameUid", true)
            screenshot(output, "03-logged-in")
            verifyLiveSync(context, output, evidence, email, password)
        } finally {
            // Chỉ xóa tài khoản thử vừa tạo, không đụng tài khoản có sẵn.
            try {
                val user = auth.currentUser ?: if (registeredUid != null) {
                    Tasks.await(auth.signInWithEmailAndPassword(email, password), 30, TimeUnit.SECONDS).user
                } else null
                if (user != null && user.email == email) {
                    if (registeredUid != null) assertEquals(registeredUid, user.uid)
                    cleanTestData(context, user.uid, evidence)
                    Tasks.await(user.delete(), 30, TimeUnit.SECONDS)
                    evidence.put("testAccountDeleted", true)
                }
            } finally {
                instrumentation.runOnMainSync { AuthRepository.logout(context) }
                File(output, "result.json").writeText(evidence.toString(2))
            }
        }
    }

    private fun verifyLiveSync(context: Context, output: File, evidence: JSONObject, email: String, password: String) {
        val uid = requireNotNull(FirebaseAuth.getInstance().currentUser).uid
        val database = AccountSession.databaseName(context, uid)
        val db = FirebaseFirestore.getInstance()
        // A separate signed-in client proves that data reached the server, outside the app's cache.
        val probeApp = FirebaseApp.initializeApp(context, FirebaseApp.getInstance().options, "live-check-${UUID.randomUUID()}")
        val probeAuth = FirebaseAuth.getInstance(probeApp)
        val probe = FirebaseFirestore.getInstance(probeApp).apply {
            firestoreSettings = FirebaseFirestoreSettings.Builder()
                .setLocalCacheSettings(MemoryCacheSettings.newBuilder().build()).build()
        }
        try {
            assertEquals(uid, Tasks.await(probeAuth.signInWithEmailAndPassword(email, password), 30, TimeUnit.SECONDS).user?.uid)
            assertEquals("firestore.googleapis.com", db.firestoreSettings.host)
            val rows = probe.collection("users").document(uid).collection("transactions")
            val backup = probe.collection("users").document(uid).collection("backups").document("finance")
            val finance = probe.collection("users").document(uid).collection("finance")
            assertTrue(Tasks.await(rows.get(Source.SERVER), 30, TimeUnit.SECONDS).isEmpty)

            tap(R.id.btnTabAccount)
            tap(R.id.btnAddWallet)
            waitFor(withId(R.id.edtWalletName))
            enter(R.id.edtWalletName, "Ví Firebase")
            enter(R.id.edtWalletOpeningBalance, "500000")
            tap(R.id.btnSaveWallet)
            waitFor(allOf(withId(R.id.txtWalletName), withText("Ví Firebase")), scroll = true)
            tap(R.id.btnTabHome)
            tap(R.id.btnFabAdd)
            waitFor(withId(R.id.edtAmount))
            enter(R.id.edtAmount, "50000")
            enter(R.id.edtNote, "Bữa trưa Firebase")
            tap(R.id.btnSelectWallet)
            onView(withText("Ví Firebase")).inRoot(isDialog()).perform(click())
            tap(R.id.btnSaveTransaction)
            waitFor(withId(R.id.txtHomeGreeting))

            awaitCondition("New transaction must reach real Firestore") {
                Tasks.await(rows.get(Source.SERVER), 15, TimeUnit.SECONDS).documents.singleOrNull()?.getLong("amount") == 50_000L
            }
            val initial = Tasks.await(rows.get(Source.SERVER), 20, TimeUnit.SECONDS).documents.single()
            val document = rows.document(initial.id)
            val walletId = requireNotNull(initial.getString("sourceWallet"))
            evidence.put("transactionCreatedOnServer", true)
            evidence.put("transactionId", initial.id)
            onView(withText("Bữa trưa Firebase")).perform(reveal, click())
            waitFor(withId(R.id.txtDetailTitle))
            editTransaction("80000", "Bữa tối Firebase")
            awaitCondition("Edited values must reach the same document") {
                val row = Tasks.await(document.get(Source.SERVER), 15, TimeUnit.SECONDS)
                row.getLong("amount") == 80_000L && row.getString("note") == "Bữa tối Firebase"
            }
            evidence.put("transactionEditedOnServer", true)
            screenshot(output, "04-edited-and-synced")

            Tasks.await(db.disableNetwork(), 20, TimeUnit.SECONDS)
            editTransaction("95000", "Lưu khi mất mạng")
            awaitCondition("Offline edit must stay in SQLite's pending queue") {
                withStore(context, database) { it.pending().any { row -> row.transaction.id == initial.id } }
            }
            assertEquals(80_000L, Tasks.await(document.get(Source.SERVER), 20, TimeUnit.SECONDS).getLong("amount"))
            screenshot(output, "05-offline-edit-pending")
            Tasks.await(db.enableNetwork(), 20, TimeUnit.SECONDS)
            awaitCondition("Offline edit must sync after reconnecting") {
                Tasks.await(document.get(Source.SERVER), 15, TimeUnit.SECONDS).getLong("amount") == 95_000L &&
                    withStore(context, database) { it.pending().isEmpty() }
            }
            evidence.put("offlineEditSyncedAfterReconnect", true)

            // This write is from the independent client, like a second device using the same account.
            Tasks.await(document.update(mapOf("amount" to 120_000L, "note" to "Cập nhật từ thiết bị khác")), 20, TimeUnit.SECONDS)
            waitFor(allOf(withId(R.id.txtDetailNote), withText("Cập nhật từ thiết bị khác")), scroll = true)
            assertEquals(120_000L, withStore(context, database) { it.find(initial.id)?.amount })
            evidence.put("serverChangeReceivedInApp", true)
            screenshot(output, "06-server-change-in-app")

            val plans = PlanningStore(context, uid)
            plans.saveBudget(Category.FOOD, 700_000L)
            val goal = plans.saveGoal("Quỹ Firebase", 2_000_000L, "2027-12-31")
            plans.adjustGoalSavings(goal.id, 200_000L)
            val expectedCaps = SpendingCaps(true, 600_000L, true, 900_000L)
            FinanceRepository.saveSpendingCaps(context, uid, expectedCaps)
            pressBack()
            tap(R.id.btnTabAccount)
            tap(R.id.btnCloudSync)
            waitFor(withId(R.id.cloudBackupRoot))
            awaitCondition("All finance records must upload automatically") {
                Tasks.await(finance.get(Source.SERVER), 15, TimeUnit.SECONDS).documents
                    .mapNotNull { it.getString("kind") }.toSet().containsAll(setOf("wallets", "budgets", "goals", "caps")) &&
                    FinanceRecordStore(context, uid).pending().isEmpty()
            }
            waitFor(withText(R.string.cloud_backup_sync_up_to_date), scroll = true)
            val serverWallet = Tasks.await(finance.get(Source.SERVER), 20, TimeUnit.SECONDS).documents
                .single { it.getString("kind") == "wallets" && it.getString("id") == walletId }
            val savedWallet = JSONObject(requireNotNull(serverWallet.getString("content")))
            assertEquals("Ví Firebase", savedWallet.getString("name"))
            assertEquals(500_000L, savedWallet.getLong("openingBalance"))
            assertFalse(Tasks.await(backup.get(Source.SERVER), 20, TimeUnit.SECONDS).exists())
            evidence.put("financeAutoUploadedWithoutBackup", true)
            screenshot(output, "07-automatically-synced")

            // App sửa mục tiêu ngoại tuyến; thiết bị khác sửa ngân sách. Hai bản ghi đều phải được giữ.
            Tasks.await(db.disableNetwork(), 20, TimeUnit.SECONDS)
            plans.adjustGoalSavings(goal.id, 50_000L)
            val serverBudget = Tasks.await(finance.get(Source.SERVER), 20, TimeUnit.SECONDS).documents
                .single { it.getString("kind") == "budgets" }
            Tasks.await(serverBudget.reference.update(mapOf(
                "content" to JSONObject(serverBudget.getString("content")!!).put("limitAmount", 850_000L).toString(),
                "updatedAt" to com.google.firebase.firestore.FieldValue.serverTimestamp()
            )), 20, TimeUnit.SECONDS)
            val serverGoal = Tasks.await(finance.get(Source.SERVER), 20, TimeUnit.SECONDS).documents
                .single { it.getString("kind") == "goals" }
            assertEquals(200_000L, JSONObject(serverGoal.getString("content")!!).getLong("currentAmount"))
            assertTrue(FinanceRecordStore(context, uid).pending().any { it.kind == "goals" })
            Tasks.await(db.enableNetwork(), 20, TimeUnit.SECONDS)
            awaitCondition("Offline goal and independent remote budget must both survive") {
                FinanceRecordStore(context, uid).pending().isEmpty() && plans.budgets().single().limitAmount == 850_000L &&
                    JSONObject(Tasks.await(serverGoal.reference.get(Source.SERVER), 15, TimeUnit.SECONDS)
                        .getString("content")!!).getLong("currentAmount") == 250_000L
            }
            evidence.put("offlineFinanceAndOtherDeviceChangesPreserved", true)

            pressBack()
            logoutThroughApp()
            // Only this newly created account's local files are removed to simulate missing local data.
            withStore(context, database) { assertTrue(it.pending().isEmpty()) }
            assertTrue(context.deleteDatabase(database))
            context.deleteSharedPreferences(PlanningStore.preferencesName(uid))
            context.deleteSharedPreferences(AccountSession.preferencesName(context, uid))
            assertFalse(context.getDatabasePath(database).exists())
            enter(R.id.edtLoginEmail, email)
            enter(R.id.edtLoginPassword, password)
            tap(R.id.btnLogin)
            waitFor(withId(R.id.txtHomeGreeting))
            awaitCondition("Account's transaction must return after removing SQLite") {
                withStore(context, database) { it.find(initial.id)?.amount == 120_000L }
            }
            evidence.put("transactionReloadedAfterLocalReset", true)
            tap(R.id.btnTabAccount)
            tap(R.id.btnCloudSync)
            waitFor(withId(R.id.cloudBackupRoot))
            awaitCondition("Wallet, plans and caps must return without manual restore") {
                withStore(context, database) { it.wallets().any { wallet -> wallet.id == walletId && wallet.openingBalance == 500_000L } } &&
                    plans.budgets().singleOrNull()?.limitAmount == 850_000L &&
                    plans.savingsGoals().singleOrNull()?.currentAmount == 250_000L &&
                    FinanceRepository.getSpendingCaps(context, uid) == expectedCaps
            }
            waitFor(withText(R.string.cloud_backup_sync_up_to_date), scroll = true)
            withStore(context, database) { store ->
                val wallet = store.wallets().single { it.id == walletId }
                assertEquals("Ví Firebase", wallet.name)
                assertEquals(500_000L, wallet.openingBalance)
                assertEquals(380_000L, wallet.balance)
                assertEquals(1, store.all().size)
            }
            assertEquals(850_000L, plans.budgets().single().limitAmount)
            assertEquals(250_000L, plans.savingsGoals().single().currentAmount)
            assertEquals(expectedCaps, FinanceRepository.getSpendingCaps(context, uid))
            evidence.put("walletPlansAndCapsAutomaticallyRestored", true)
            screenshot(output, "08-automatically-restored")
            pressBack()
            waitFor(allOf(withId(R.id.txtWalletName), withText("Ví Firebase")), scroll = true)
            screenshot(output, "09-restored-wallet-balance")

            tap(R.id.btnTabHome)
            onView(withText("Cập nhật từ thiết bị khác")).perform(reveal, click())
            waitFor(withId(R.id.txtDetailTitle))
            tap(R.id.btnDeleteTransaction)
            onView(withId(android.R.id.button1)).inRoot(isDialog()).perform(click())
            waitFor(withId(R.id.txtHomeGreeting))
            awaitCondition("Deletion in app must remove the server document") {
                !Tasks.await(document.get(Source.SERVER), 15, TimeUnit.SECONDS).exists() &&
                    withStore(context, database) { it.all().isEmpty() && it.pending().isEmpty() }
            }
            evidence.put("transactionDeletedOnServer", true)
            screenshot(output, "10-deleted-and-synced")

            plans.deleteBudget(plans.budgets().single().id)
            plans.deleteGoal(goal.id)
            withStore(context, database) { store ->
                store.saveWallet(walletId, "Ví Firebase", 0)
                store.deleteWallet(walletId)
            }
            awaitCondition("Finance deletions must reach real Firestore automatically") {
                val removed = Tasks.await(finance.get(Source.SERVER), 15, TimeUnit.SECONDS).documents
                    .filter { it.getBoolean("deleted") == true }.map { it.getString("kind") }.toSet()
                removed.containsAll(setOf("wallets", "budgets", "goals")) && FinanceRecordStore(context, uid).pending().isEmpty()
            }
            evidence.put("financeDeletionsAutomaticallySynced", true)

            // Check account isolation against the live rules using a second disposable account.
            val other = requireNotNull(Tasks.await(probeAuth.createUserWithEmailAndPassword(
                "codex-isolation-${UUID.randomUUID()}@example.test", "Aa1!${UUID.randomUUID()}"), 30, TimeUnit.SECONDS).user)
            try {
                assertDenied { Tasks.await(rows.get(Source.SERVER), 20, TimeUnit.SECONDS) }
                assertDenied { Tasks.await(finance.get(Source.SERVER), 20, TimeUnit.SECONDS) }
                assertDenied { Tasks.await(serverWallet.reference.set(serverWallet.data!!), 20, TimeUnit.SECONDS) }
                assertDenied { Tasks.await(backup.get(Source.SERVER), 20, TimeUnit.SECONDS) }
                assertDenied { Tasks.await(backup.set(mapOf("version" to 1, "content" to "{}")), 20, TimeUnit.SECONDS) }
                evidence.put("otherAccountReadAndWriteDenied", true)
            } finally {
                Tasks.await(other.delete(), 30, TimeUnit.SECONDS)
                evidence.put("isolationAccountDeleted", true)
            }
        } finally {
            Tasks.await(db.enableNetwork(), 20, TimeUnit.SECONDS)
            probeAuth.signOut()
            Tasks.await(probe.terminate(), 20, TimeUnit.SECONDS)
            probeApp.delete()
        }
    }

    private fun editTransaction(amount: String, note: String) {
        tap(R.id.btnEditTransaction)
        waitFor(withId(R.id.edtAmount))
        enter(R.id.edtAmount, amount)
        enter(R.id.edtNote, note)
        tap(R.id.btnSaveTransaction)
        waitFor(allOf(withId(R.id.txtDetailNote), withText(note)), scroll = true)
    }

    private fun logoutThroughApp() {
        tap(R.id.btnLogout)
        onView(withId(android.R.id.button1)).inRoot(isDialog()).perform(click())
        waitFor(withId(R.id.main_login))
        assertNull(FirebaseAuth.getInstance().currentUser)
    }

    private fun cleanTestData(context: Context, uid: String, evidence: JSONObject) {
        InstrumentationRegistry.getInstrumentation().runOnMainSync { FinanceSync.stop(); TransactionRepository.resetSession() }
        TransactionStore.io.submit {}.get(20, TimeUnit.SECONDS)
        val db = FirebaseFirestore.getInstance()
        Tasks.await(db.enableNetwork(), 20, TimeUnit.SECONDS)
        Tasks.await(db.waitForPendingWrites(), 30, TimeUnit.SECONDS)
        for (collection in listOf("transactions", "backups", "finance")) {
            val rows = db.collection("users").document(uid).collection(collection)
            val documents = Tasks.await(rows.get(Source.SERVER), 20, TimeUnit.SECONDS).documents
            if (documents.isNotEmpty()) {
                val batch = db.batch()
                documents.forEach { batch.delete(it.reference) }
                Tasks.await(batch.commit(), 20, TimeUnit.SECONDS)
            }
            assertTrue(Tasks.await(rows.get(Source.SERVER), 20, TimeUnit.SECONDS).isEmpty)
        }
        evidence.put("testCloudDataDeleted", true)
        context.deleteDatabase(AccountSession.databaseName(context, uid))
        context.deleteSharedPreferences(PlanningStore.preferencesName(uid))
        context.deleteSharedPreferences(AccountSession.preferencesName(context, uid))
    }

    private fun <T> withStore(context: Context, name: String, read: (TransactionStore) -> T): T =
        TransactionStore.io.submit<T> { TransactionStore(context, name).use(read) }.get(20, TimeUnit.SECONDS)

    private fun awaitCondition(message: String, condition: () -> Boolean) {
        val deadline = SystemClock.uptimeMillis() + 45_000
        while (!condition()) {
            check(SystemClock.uptimeMillis() < deadline) { message }
            SystemClock.sleep(200)
        }
    }

    private fun assertDenied(request: () -> Unit) {
        try {
            request()
            fail("Another account must not access this user's data")
        } catch (error: ExecutionException) {
            assertEquals(FirebaseFirestoreException.Code.PERMISSION_DENIED,
                (error.cause as? FirebaseFirestoreException)?.code)
        }
    }

    private fun tap(id: Int) = onView(withId(id)).perform(reveal, click())

    private fun enter(id: Int, value: String) =
        onView(withId(id)).perform(reveal, replaceText(value), closeSoftKeyboard())

    private fun waitFor(matcher: Matcher<View>, scroll: Boolean = false) {
        val deadline = SystemClock.uptimeMillis() + 35000
        while (true) {
            try {
                if (scroll) onView(matcher).perform(reveal)
                onView(matcher).check(matches(isDisplayed()))
                return
            } catch (error: NoMatchingViewException) {
                if (SystemClock.uptimeMillis() >= deadline) throw error
            } catch (error: AssertionError) {
                if (SystemClock.uptimeMillis() >= deadline) throw error
            }
            SystemClock.sleep(100)
        }
    }

    private fun screenshot(output: File, name: String) {
        val instrumentation = InstrumentationRegistry.getInstrumentation()
        instrumentation.waitForIdleSync()
        val bitmap = requireNotNull(instrumentation.uiAutomation.takeScreenshot())
        try {
            File(output, "$name.png").outputStream().use { bitmap.compress(Bitmap.CompressFormat.PNG, 100, it) }
        } finally {
            bitmap.recycle()
        }
    }

    private val reveal = object : ViewAction {
        override fun getConstraints(): Matcher<View> = isAssignableFrom(View::class.java)
        override fun getDescription() = "scroll to the form control"
        override fun perform(controller: UiController, view: View) {
            view.requestRectangleOnScreen(Rect(0, 0, view.width, view.height), true)
            controller.loopMainThreadUntilIdle()
        }
    }
}
