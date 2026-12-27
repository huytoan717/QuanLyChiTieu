package com.nhom9.quanlychitieu

import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.Rect
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import android.os.SystemClock
import android.view.View
import android.view.MotionEvent
import androidx.lifecycle.ViewModelProvider
import androidx.test.core.app.ApplicationProvider
import androidx.test.espresso.Espresso.onView
import androidx.test.espresso.UiController
import androidx.test.espresso.ViewAction
import androidx.test.espresso.action.ViewActions.*
import androidx.test.espresso.assertion.ViewAssertions.matches
import androidx.test.espresso.matcher.RootMatchers.isDialog
import androidx.test.espresso.matcher.ViewMatchers.*
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import androidx.test.runner.lifecycle.ActivityLifecycleMonitorRegistry
import androidx.test.runner.lifecycle.Stage
import com.google.android.gms.tasks.Tasks
import com.google.firebase.FirebaseApp
import com.google.firebase.auth.FirebaseAuth
import com.google.firebase.firestore.FirebaseFirestore
import com.google.firebase.firestore.Source
import com.nhom9.quanlychitieu.data.*
import com.nhom9.quanlychitieu.model.VndAmount
import com.nhom9.quanlychitieu.ui.auth.LoginActivity
import com.nhom9.quanlychitieu.ui.budget.BudgetActivity
import com.nhom9.quanlychitieu.ui.budget.BudgetViewModel
import com.nhom9.quanlychitieu.ui.wallet.WalletActivity
import com.nhom9.quanlychitieu.ui.account.CloudBackupActivity
import org.hamcrest.CoreMatchers.allOf
import org.hamcrest.CoreMatchers.containsString
import org.hamcrest.Matcher
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Assume.assumeTrue
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File
import java.util.concurrent.TimeUnit

/** Host script coordinates two real Android devices. Never run against an existing user account. */
@RunWith(AndroidJUnit4::class)
class TwoDeviceFirebaseTest {
    private val instrumentation = InstrumentationRegistry.getInstrumentation()
    private val context = ApplicationProvider.getApplicationContext<Context>()
    private val auth get() = FirebaseAuth.getInstance()
    private val db get() = FirebaseFirestore.getInstance()
    private val uid get() = requireNotNull(auth.currentUser).uid
    private val store get() = FinanceRecordStore(context, uid)
    private val output by lazy { File(context.filesDir, "two-device-check").apply { mkdirs() } }
    private val walletId = "Ví hai máy"

    @Test
    fun coordinatedRealDevices() {
        assumeTrue(InstrumentationRegistry.getArguments().getString("liveFirebaseProject") == FirebaseApp.getInstance().options.projectId)
        val configFile = File(output, "config.json")
        val config = JSONObject(configFile.readText())
        val email = config.getString("email")
        val password = config.getString("password")
        configFile.delete()
        check(email.startsWith("codex-two-device-") && email.endsWith("@example.test"))
        check(auth.currentUser == null || auth.currentUser?.email == email) { "Refusing to replace an existing account" }
        assertEquals("firestore.googleapis.com", db.firestoreSettings.host)
        var last = ""
        var finished = false
        var failures = 0
        File(output, "ready.json").writeText(JSONObject().put("ready", true).toString())
        val deadline = SystemClock.elapsedRealtime() + 40 * 60_000
        while (!finished && SystemClock.elapsedRealtime() < deadline) {
            val file = File(output, "command.json")
            val command = runCatching { JSONObject(file.readText()) }.getOrNull()
            if (command == null || command.getString("id") == last) {
                SystemClock.sleep(200)
                continue
            }
            last = command.getString("id")
            val reply = JSONObject().put("id", last)
            try {
                when (command.getString("action")) {
                    "register", "login" -> {
                        launch(LoginActivity::class.java)
                        if (auth.currentUser == null) {
                            waitView(withId(R.id.main_login))
                            if (command.getString("action") == "register") {
                                tap(R.id.btnOpenRegister)
                                waitView(withId(R.id.main_register))
                                enter(R.id.edtRegisterName, "Thử đồng bộ hai máy")
                                enter(R.id.edtRegisterEmail, email)
                                enter(R.id.edtRegisterPassword, password)
                                enter(R.id.edtRegisterConfirm, password)
                                tap(R.id.btnRegister)
                            } else {
                                enter(R.id.edtLoginEmail, email)
                                enter(R.id.edtLoginPassword, password)
                                tap(R.id.btnLogin)
                            }
                        }
                        waitView(withId(R.id.txtHomeGreeting))
                        assertEquals(email, auth.currentUser?.email)
                        reply.put("uid", uid)
                    }
                    "edit" -> edit(command)
                    "tapDuringRefresh" -> {
                        show("plans")
                        val goal = command.optBoolean("goal")
                        val list = if (goal) R.id.planningGoalList else R.id.planningBudgetList
                        val button = allOf(withId(R.id.planningEdit), isDescendantOfA(withId(list)))
                        onView(button).perform(reveal)
                        onView(button).perform(object : ViewAction {
                            override fun getConstraints(): Matcher<View> = isDisplayed()
                            override fun getDescription() = "tap Edit while an unchanged sync result refreshes the screen"
                            override fun perform(controller: UiController, view: View) {
                                val location = IntArray(2)
                                view.getLocationInWindow(location)
                                val x = location[0] + view.width / 2f
                                val y = location[1] + view.height / 2f
                                val root = view.rootView
                                val time = SystemClock.uptimeMillis()
                                val down = MotionEvent.obtain(time, time, MotionEvent.ACTION_DOWN, x, y, 0)
                                root.dispatchTouchEvent(down)
                                down.recycle()
                                val activity = ActivityLifecycleMonitorRegistry.getInstance()
                                    .getActivitiesInStage(Stage.RESUMED).single() as BudgetActivity
                                ViewModelProvider(activity)[BudgetViewModel::class.java].refresh()
                                val up = MotionEvent.obtain(time, time + 50, MotionEvent.ACTION_UP, x, y, 0)
                                root.dispatchTouchEvent(up)
                                up.recycle()
                                controller.loopMainThreadUntilIdle()
                            }
                        })
                        waitView(withId(if (goal) R.id.planningGoalTitleInput else R.id.planningLimitInput))
                        dialog(android.R.id.button2)
                    }
                    "show" -> show(command.getString("screen"))
                    "expect" -> {
                        val expected = command.getJSONObject("values")
                        await("Local values: $expected") { matchesValues(snapshot(), expected) }
                        if (command.optBoolean("server")) {
                            await("Server values: $expected") { matchesValues(serverSnapshot(), expected) }
                            assertFalse(Tasks.await(db.collection("users").document(uid).collection("backups")
                                .document("finance").get(Source.SERVER), 20, TimeUnit.SECONDS).exists())
                        }
                        if (command.has("screen")) {
                            if (!command.optBoolean("keepScreen")) show(command.getString("screen"))
                            assertScreen(command.getString("screen"), expected)
                        }
                    }
                    "delete" -> deleteFinance()
                    "logout" -> {
                        instrumentation.runOnMainSync { AuthRepository.logout(context) }
                        SystemClock.sleep(1500)
                        launch(LoginActivity::class.java)
                        waitView(withId(R.id.main_login))
                    }
                    "cleanup" -> {
                        assertEquals(email, auth.currentUser?.email)
                        val account = uid
                        instrumentation.runOnMainSync { FinanceSync.stop(); TransactionRepository.resetSession() }
                        TransactionStore.io.submit {}.get(20, TimeUnit.SECONDS)
                        Tasks.await(db.waitForPendingWrites(), 30, TimeUnit.SECONDS)
                        for (name in listOf("finance", "transactions", "backups")) {
                            val collection = db.collection("users").document(account).collection(name)
                            val documents = Tasks.await(collection.get(Source.SERVER), 20, TimeUnit.SECONDS).documents
                            if (documents.isNotEmpty()) {
                                val batch = db.batch()
                                documents.forEach { batch.delete(it.reference) }
                                Tasks.await(batch.commit(), 20, TimeUnit.SECONDS)
                            }
                            assertTrue(Tasks.await(collection.get(Source.SERVER), 20, TimeUnit.SECONDS).isEmpty)
                        }
                        Tasks.await(requireNotNull(auth.currentUser).delete(), 30, TimeUnit.SECONDS)
                        instrumentation.runOnMainSync { AuthRepository.logout(context) }
                        SystemClock.sleep(1500)
                        context.deleteDatabase(AccountSession.databaseName(context, account))
                        launch(LoginActivity::class.java)
                        waitView(withId(R.id.main_login))
                        reply.put("testCloudDataAndAccountDeleted", true)
                    }
                    "quit" -> finished = true
                    else -> error("Unknown command")
                }
                if (auth.currentUser != null) reply.put("state", snapshot())
                if (command.optBoolean("server")) reply.put("server", serverSnapshot())
                if (command.optBoolean("screenshot", true)) screenshot(last)
                reply.put("ok", true)
            } catch (error: Throwable) {
                failures++
                reply.put("ok", false).put("error", error.stackTraceToString())
                runCatching { screenshot("$last-error") }
                if (auth.currentUser != null) runCatching { reply.put("state", snapshot()) }
            }
            val temp = File(output, "reply.tmp")
            temp.writeText(reply.toString(2))
            check(temp.renameTo(File(output, "reply.json")))
        }
        assertTrue("Host must finish the scenario", finished)
        assertEquals("All host steps must pass", 0, failures)
    }

    private fun edit(command: JSONObject) {
        if (command.has("walletName")) {
            show("wallets")
            val old = store.all().find { it.kind == "wallets" && it.id == walletId && !it.deleted }
            if (old == null) tap(R.id.btnCreateWallet) else {
                onView(withContentDescription(context.getString(R.string.wallet_edit_description, old.wallet().name)))
                    .perform(reveal, click())
            }
            waitView(withId(R.id.edtWalletName))
            enter(R.id.edtWalletName, command.getString("walletName"))
            enter(R.id.edtWalletOpeningBalance, command.getLong("walletBalance").toString())
            tap(R.id.btnSaveWallet)
            waitView(allOf(withId(R.id.txtWalletName), withText(command.getString("walletName"))))
        }
        show("plans")
        val plans = PlanningStore(context, uid)
        if (command.has("budget")) {
            if (plans.budgets().isEmpty()) tap(R.id.btnAddBudget) else row(R.id.planningBudgetList, R.id.planningEdit)
            enter(R.id.planningLimitInput, command.getLong("budget").toString())
            dialog(android.R.id.button1)
        }
        if (command.has("goalTitle")) {
            val create = plans.savingsGoals().isEmpty()
            if (create) tap(R.id.btnAddSavingsGoal) else row(R.id.planningGoalList, R.id.planningEdit)
            enter(R.id.planningGoalTitleInput, command.getString("goalTitle"))
            enter(R.id.planningGoalAmountInput, command.getLong("goalTarget").toString())
            if (create) { tap(R.id.planningGoalDate); dialog(android.R.id.button1) }
            dialog(android.R.id.button1)
        }
        if (command.has("deposit")) {
            row(R.id.planningGoalList, R.id.planningDeposit)
            enter(R.id.planningAdjustmentAmount, command.getLong("deposit").toString())
            dialog(android.R.id.button1)
        }
        if (command.has("single")) {
            tap(R.id.btnConfigSpendingCaps)
            enter(R.id.edtSingleMaxCap, command.getLong("single").toString())
            enter(R.id.edtDailyMaxCap, command.getLong("daily").toString())
            tap(R.id.btnSaveCaps)
        }
        instrumentation.waitForIdleSync()
    }

    private fun deleteFinance() {
        show("plans")
        for (list in listOf(R.id.planningBudgetList, R.id.planningGoalList)) {
            row(list, R.id.planningEdit)
            dialog(android.R.id.button3)
            dialog(android.R.id.button1)
        }
        show("wallets")
        val wallet = store.all().single { it.kind == "wallets" && it.id == walletId }.wallet()
        onView(withContentDescription(context.getString(R.string.wallet_edit_description, wallet.name))).perform(reveal, click())
        waitView(withId(R.id.edtWalletName))
        enter(R.id.edtWalletOpeningBalance, "0")
        tap(R.id.btnSaveWallet)
        waitView(withId(R.id.main_wallet))
        onView(withContentDescription(context.getString(R.string.wallet_edit_description, wallet.name))).perform(reveal, click())
        waitView(withId(R.id.edtWalletName))
        tap(R.id.btnDeleteWallet)
        dialog(android.R.id.button1)
        waitView(withId(R.id.main_wallet))
    }

    private fun snapshot(): JSONObject {
        val result = values(store.all()).put("pending", store.pending().size)
        val connectivity = context.getSystemService(ConnectivityManager::class.java)
        result.put("online", connectivity.getNetworkCapabilities(connectivity.activeNetwork)
            ?.hasCapability(NetworkCapabilities.NET_CAPABILITY_VALIDATED) == true)
        return result
    }

    private fun serverSnapshot(): JSONObject {
        val documents = Tasks.await(db.collection("users").document(uid).collection("finance")
            .get(Source.SERVER), 20, TimeUnit.SECONDS).documents
        return values(documents.map { FinanceRecord(it.getString("kind")!!, it.getString("id")!!,
            it.getString("content")!!, deleted = it.getBoolean("deleted") == true) }).put("pending", 0).put("online", true)
    }

    private fun values(records: List<FinanceRecord>): JSONObject {
        val live = records.filterNot { it.deleted }
        val result = JSONObject().put("walletExists", false).put("budgetExists", false).put("goalExists", false)
            .put("tombstones", records.count { it.deleted })
        live.find { it.kind == "wallets" && it.id == walletId }?.wallet()?.let {
            result.put("walletExists", true).put("walletName", it.name).put("walletBalance", it.openingBalance)
        }
        live.singleOrNull { it.kind == "budgets" }?.json()?.let {
            result.put("budgetExists", true).put("budget", it.getLong("limitAmount"))
        }
        live.singleOrNull { it.kind == "goals" }?.json()?.let {
            result.put("goalExists", true).put("goalTitle", it.getString("title"))
                .put("goalTarget", it.getLong("targetAmount")).put("saved", it.getLong("currentAmount"))
        }
        live.singleOrNull { it.kind == "caps" }?.caps()?.let {
            result.put("single", it.maxSingleTransactionCap).put("daily", it.maxDailyCap)
        }
        return result
    }

    private fun matchesValues(actual: JSONObject, expected: JSONObject) =
        expected.keys().asSequence().all { actual.opt(it)?.toString() == expected.get(it).toString() }

    private fun show(screen: String) {
        when (screen) {
            "wallets" -> { launch(WalletActivity::class.java); waitView(withId(R.id.main_wallet)) }
            "plans" -> { launch(BudgetActivity::class.java); waitView(withId(R.id.main_budget)) }
            "sync" -> { launch(CloudBackupActivity::class.java); waitView(withId(R.id.cloudBackupRoot)) }
            else -> error("Unknown screen")
        }
    }

    private fun assertScreen(screen: String, expected: JSONObject) {
        if (screen == "sync" && expected.has("online")) {
            val status = if (!expected.getBoolean("online")) R.string.cloud_backup_sync_waiting
                else if (expected.optInt("pending", -1) == 0) R.string.cloud_backup_sync_up_to_date else null
            if (status != null) waitView(withText(status))
        }
        if (screen == "wallets" && expected.has("walletName")) {
            waitView(allOf(withId(R.id.txtWalletName), withText(expected.getString("walletName"))))
            waitView(allOf(withId(R.id.txtWalletBalance), withText(containsString(VndAmount.format(expected.getLong("walletBalance"))))))
        }
        if (screen == "plans") {
            if (expected.has("budget")) waitView(allOf(withId(R.id.planningItemAmount),
                isDescendantOfA(withId(R.id.planningBudgetList)), withText(containsString(VndAmount.format(expected.getLong("budget"))))))
            if (expected.has("goalTitle")) waitView(withText(expected.getString("goalTitle")))
            if (expected.has("saved")) waitView(allOf(withId(R.id.planningItemAmount),
                isDescendantOfA(withId(R.id.planningGoalList)), withText(containsString(VndAmount.format(expected.getLong("saved"))))))
            if (expected.has("single")) waitView(allOf(withId(R.id.txtSpendingCapSubtitle),
                withText(containsString(VndAmount.format(expected.getLong("single"))))))
        }
    }

    private fun launch(type: Class<*>) = context.startActivity(Intent(context, type)
        .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK))
    private fun tap(id: Int) = onView(withId(id)).perform(reveal, click())
    private fun enter(id: Int, value: String) = onView(withId(id)).perform(reveal, replaceText(value), closeSoftKeyboard())
    private fun dialog(id: Int) = onView(withId(id)).inRoot(isDialog()).perform(click())
    private fun row(list: Int, id: Int) = onView(allOf(withId(id), isDescendantOfA(withId(list)))).perform(reveal, click())
    private fun waitView(matcher: Matcher<View>) = await("View $matcher") {
        runCatching { onView(matcher).perform(reveal).check(matches(isDisplayed())) }.isSuccess
    }
    private fun await(message: String, condition: () -> Boolean) {
        val deadline = SystemClock.elapsedRealtime() + 75_000
        while (!condition()) {
            check(SystemClock.elapsedRealtime() < deadline) { message + "; actual=" + runCatching { snapshot() }.getOrNull() }
            SystemClock.sleep(250)
        }
    }
    private fun screenshot(name: String) {
        instrumentation.waitForIdleSync()
        val bitmap = requireNotNull(instrumentation.uiAutomation.takeScreenshot())
        File(output, "$name.png").outputStream().use { bitmap.compress(Bitmap.CompressFormat.PNG, 100, it) }
        bitmap.recycle()
    }
    private val reveal = object : ViewAction {
        override fun getConstraints(): Matcher<View> = isAssignableFrom(View::class.java)
        override fun getDescription() = "scroll into view"
        override fun perform(controller: UiController, view: View) {
            view.requestRectangleOnScreen(Rect(0, 0, view.width, view.height), true)
            controller.loopMainThreadUntilIdle()
        }
    }
}
