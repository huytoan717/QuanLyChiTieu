package com.nhom9.quanlychitieu

import android.content.Context
import android.content.ContextWrapper
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.Rect
import android.os.SystemClock
import android.view.View
import androidx.test.core.app.ApplicationProvider
import androidx.test.espresso.Espresso.onView
import androidx.test.espresso.Espresso.pressBackUnconditionally
import androidx.test.espresso.NoMatchingViewException
import androidx.test.espresso.UiController
import androidx.test.espresso.ViewAction
import androidx.test.espresso.action.ViewActions.click
import androidx.test.espresso.action.ViewActions.closeSoftKeyboard
import androidx.test.espresso.action.ViewActions.replaceText
import androidx.test.espresso.assertion.ViewAssertions.doesNotExist
import androidx.test.espresso.assertion.ViewAssertions.matches
import androidx.test.espresso.matcher.RootMatchers.isDialog
import androidx.test.espresso.matcher.ViewMatchers.isAssignableFrom
import androidx.test.espresso.matcher.ViewMatchers.isDisplayed
import androidx.test.espresso.matcher.ViewMatchers.withId
import androidx.test.espresso.matcher.ViewMatchers.withText
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import androidx.test.runner.lifecycle.ActivityLifecycleMonitorRegistry
import androidx.test.runner.lifecycle.Stage
import com.google.android.gms.tasks.Tasks
import com.google.firebase.FirebaseApp
import com.google.firebase.auth.FirebaseAuth
import com.google.firebase.auth.FirebaseAuthInvalidCredentialsException
import com.google.firebase.auth.FirebaseAuthInvalidUserException
import com.nhom9.quanlychitieu.data.AccountSession
import com.nhom9.quanlychitieu.data.AuthRepository
import com.nhom9.quanlychitieu.data.TransactionStore
import com.nhom9.quanlychitieu.ui.auth.LoginActivity
import com.nhom9.quanlychitieu.ui.auth.RegisterActivity
import com.nhom9.quanlychitieu.ui.main.MainActivity
import org.hamcrest.CoreMatchers.allOf
import org.hamcrest.Matcher
import org.json.JSONObject
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File
import java.net.HttpURLConnection
import java.net.URI
import java.util.UUID
import java.util.concurrent.ArrayBlockingQueue
import java.util.concurrent.ExecutionException
import java.util.concurrent.TimeUnit

@RunWith(AndroidJUnit4::class)
class AuthFlowTest {
    private val context = ApplicationProvider.getApplicationContext<Context>()
    private val instrumentation = InstrumentationRegistry.getInstrumentation()
    private val auth = FirebaseAuth.getInstance()

    @Before
    @After
    fun clearSession() {
        instrumentation.runOnMainSync { AuthRepository.logout(context) }
    }

    @Test
    fun emailRegistrationLoginLogoutAndReset() {
        val name = "Nguyễn Minh Anh"
        val email = "minhanh@example.test"
        removePreviousReportAccount(email)
        launchApp()
        waitFor(withId(R.id.main_login))
        screenshot("00-login")

        fillRegistration(name, email)
        screenshot("01-register-filled")
        tap(R.id.btnRegister)
        waitForHome(name)
        val uid = requireNotNull(auth.currentUser).uid
        screenshot("02-register-success-home")

        openAccount(name, email)
        screenshot("03-account")
        tap(R.id.btnLogout)
        screenshot("04-logout-confirm")
        confirmLogout()
        screenshot("05-logged-out")

        pressBackUnconditionally()
        val activitiesAfterBack = mutableListOf<String>()
        instrumentation.runOnMainSync {
            ActivityLifecycleMonitorRegistry.getInstance().getActivitiesInStage(Stage.RESUMED)
                .mapTo(activitiesAfterBack) { it.javaClass.name }
        }
        assertTrue(activitiesAfterBack.all { it == LoginActivity::class.java.name })
        context.startActivity(Intent(context, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
        waitFor(withId(R.id.main_login))
        assertFalse(AuthRepository.isSignedIn())

        fillLogin(email)
        screenshot("06-login-filled")
        tap(R.id.btnLogin)
        waitForHome(name)
        assertEquals(uid, auth.currentUser?.uid)
        screenshot("07-login-success")

        launchApp()
        waitForHome(name)
        openAccount(name, email)
        logout()

        fillLogin(email, "InvalidTestPassword123!")
        tap(R.id.btnLogin)
        waitFor(allOf(withId(R.id.txtLoginStatus), withText(R.string.auth_invalid_credentials)), scroll = true)
        screenshot("08-login-error")
        assertFalse(AuthRepository.isSignedIn())

        fillRegistration(name, email)
        tap(R.id.btnRegister)
        waitFor(allOf(withId(R.id.txtRegisterStatus), withText(R.string.auth_email_in_use)), scroll = true)
        screenshot("09-duplicate-email")
        assertFalse(AuthRepository.isSignedIn())
        tap(R.id.btnBackLogin)
        replace(R.id.edtLoginEmail, email)
        val previousCodes = passwordResetCodes(email)
        tap(R.id.btnForgotPassword)
        waitFor(allOf(withId(R.id.txtLoginStatus), withText(R.string.auth_reset_sent)))
        assertTrue("Firebase Auth Emulator did not generate a new reset code", (passwordResetCodes(email) - previousCodes).isNotEmpty())
        screenshot("10-reset-email")
    }

    @Test
    fun walletsStayWithTheirAccountAndSurviveLoginAgain() {
        val firstEmail = "mot-${UUID.randomUUID().toString().take(8)}@example.test"
        val secondEmail = "hai-${UUID.randomUUID().toString().take(8)}@example.test"
        val firstName = "Tài khoản Một"
        val secondName = "Tài khoản Hai"
        val firstWallet = "Ví cá nhân Một"
        val secondWallet = "Ví cá nhân Hai"
        launchApp()

        fillRegistration(firstName, firstEmail)
        submitRegistrationTwiceAndRecreate()
        waitForHome(firstName)
        val firstUid = requireNotNull(auth.currentUser).uid
        openAccount(firstName, firstEmail)
        addWallet(firstWallet)
        logout()

        fillRegistration(secondName, secondEmail)
        tap(R.id.btnRegister)
        waitForHome(secondName)
        val secondUid = requireNotNull(auth.currentUser).uid
        assertNotEquals(firstUid, secondUid)
        openAccount(secondName, secondEmail)
        waitForWallets("Tiền mặt", firstWallet)
        addWallet(secondWallet)
        waitForWallets(secondWallet, firstWallet)
        screenshot("11-wallet-account-two")
        logout()

        fillLogin(firstEmail)
        tap(R.id.btnLogin)
        waitForHome(firstName)
        assertEquals(firstUid, auth.currentUser?.uid)
        openAccount(firstName, firstEmail)
        waitForWallets(firstWallet, secondWallet)
        screenshot("12-wallet-account-one")
    }

    @Test
    fun anonymousUpgradeKeepsTheLegacyWalletAndUid() {
        val legacyContext = legacyStorage()
        val legacyDatabase = "transactions.db"
        assertFalse("Legacy test database must start empty", legacyContext.getDatabasePath(legacyDatabase).exists())
        val legacyWallet = "Ví từ phiên bản cũ"
        val legacyBalance = 750_000L
        val legacyPrefs = legacyContext.getSharedPreferences("account_session", Context.MODE_PRIVATE)

        try {
            val guest = requireNotNull(Tasks.await(auth.signInAnonymously(), 20, TimeUnit.SECONDS).user)
            TransactionStore(legacyContext, legacyDatabase).use { it.saveWallet(null, legacyWallet, legacyBalance) }
            legacyPrefs.edit().clear().commit()
            AccountSession.initialize(legacyContext)
            assertFalse(AuthRepository.isSignedIn())
            assertEquals(legacyDatabase, AccountSession.databaseName(legacyContext, guest.uid))

            val email = "legacy-${UUID.randomUUID()}@example.test"
            awaitAuthResult { callback ->
                AuthRepository.register(legacyContext, "Người dùng cũ", email, PASSWORD, callback)
            }
            assertTrue(AuthRepository.isSignedIn())
            assertEquals(guest.uid, auth.currentUser?.uid)
            assertEquals(legacyDatabase, AccountSession.databaseName(legacyContext, guest.uid))
            assertEquals("spending_caps_prefs", AccountSession.preferencesName(legacyContext, guest.uid))
            TransactionStore(legacyContext, legacyDatabase).use { store ->
                assertEquals(legacyBalance, store.wallets().single { it.name == legacyWallet }.balance)
            }

            Tasks.await(requireNotNull(auth.currentUser).delete(), 20, TimeUnit.SECONDS)
            val other = requireNotNull(Tasks.await(
                auth.createUserWithEmailAndPassword("other-${UUID.randomUUID()}@example.test", PASSWORD),
                20,
                TimeUnit.SECONDS
            ).user)
            assertNotEquals(legacyDatabase, AccountSession.databaseName(legacyContext, other.uid))
            assertNotEquals("spending_caps_prefs", AccountSession.preferencesName(legacyContext, other.uid))
        } finally {
            removeLegacyTestData(legacyContext, legacyDatabase)
        }
    }

    @Test
    fun unclaimedLegacyWalletMovesOnlyToANewRegistration() {
        val legacyContext = legacyStorage()
        val legacyDatabase = "transactions.db"
        assertFalse("Legacy test database must start empty", legacyContext.getDatabasePath(legacyDatabase).exists())
        val wallet = "Ví chưa có tài khoản"
        val email = "existing-${UUID.randomUUID()}@example.test"

        try {
            val existing = requireNotNull(Tasks.await(auth.createUserWithEmailAndPassword(email, PASSWORD), 20, TimeUnit.SECONDS).user)
            auth.signOut()
            TransactionStore(legacyContext, legacyDatabase).use { it.saveWallet(null, wallet, 250_000L) }
            AccountSession.initialize(legacyContext)
            assertTrue(AccountSession.hasUnclaimedLegacy(legacyContext))

            awaitAuthResult { callback -> AuthRepository.login(legacyContext, email, PASSWORD, callback) }
            assertEquals(existing.uid, auth.currentUser?.uid)
            AccountSession.initialize(legacyContext)
            assertTrue(AccountSession.hasUnclaimedLegacy(legacyContext))
            assertNotEquals(legacyDatabase, AccountSession.databaseName(legacyContext, existing.uid))
            Tasks.await(requireNotNull(auth.currentUser).delete(), 20, TimeUnit.SECONDS)

            val newEmail = "new-${UUID.randomUUID()}@example.test"
            awaitAuthResult { callback ->
                AuthRepository.register(legacyContext, "Người dùng mới", newEmail, PASSWORD, callback)
            }
            val newUid = requireNotNull(auth.currentUser).uid
            assertFalse(AccountSession.hasUnclaimedLegacy(legacyContext))
            assertEquals(legacyDatabase, AccountSession.databaseName(legacyContext, newUid))
            TransactionStore(legacyContext, legacyDatabase).use { store ->
                assertEquals(250_000L, store.wallets().single { it.name == wallet }.balance)
            }
        } finally {
            removeLegacyTestData(legacyContext, legacyDatabase)
        }
    }

    private fun legacyStorage(): Context = object : ContextWrapper(context.createDeviceProtectedStorageContext()) {
        override fun getApplicationContext(): Context = this
    }

    private fun removeLegacyTestData(legacyContext: Context, database: String) {
        try {
            auth.currentUser?.let { Tasks.await(it.delete(), 20, TimeUnit.SECONDS) }
        } finally {
            legacyContext.deleteDatabase(database)
            legacyContext.getSharedPreferences("account_session", Context.MODE_PRIVATE).edit().clear().commit()
        }
    }

    private fun awaitAuthResult(request: ((Result<Unit>) -> Unit) -> Unit) {
        val result = ArrayBlockingQueue<Result<Unit>>(1)
        instrumentation.runOnMainSync { request { result.add(it) } }
        requireNotNull(result.poll(20, TimeUnit.SECONDS)) { "Firebase Auth Emulator request timed out" }.getOrThrow()
    }

    private fun launchApp() {
        val launcher = requireNotNull(context.packageManager.getLaunchIntentForPackage(context.packageName))
        context.startActivity(launcher.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK))
    }

    private fun fillRegistration(name: String, email: String) {
        waitFor(withId(R.id.main_login))
        tap(R.id.btnOpenRegister)
        waitFor(withId(R.id.main_register))
        replace(R.id.edtRegisterName, name)
        replace(R.id.edtRegisterEmail, email)
        replace(R.id.edtRegisterPassword, PASSWORD)
        replace(R.id.edtRegisterConfirm, PASSWORD)
    }

    private fun fillLogin(email: String, password: String = PASSWORD) {
        waitFor(withId(R.id.main_login))
        replace(R.id.edtLoginEmail, email)
        replace(R.id.edtLoginPassword, password)
    }

    private fun openAccount(name: String, email: String) {
        tap(R.id.btnTabAccount)
        waitFor(allOf(withId(R.id.txtAccountName), withText(name)))
        waitFor(allOf(withId(R.id.txtAccountEmail), withText(email)))
    }

    private fun waitForHome(name: String) {
        waitFor(allOf(withId(R.id.txtHomeGreeting), withText(context.getString(R.string.auth_home_greeting, name))))
    }

    private fun confirmLogout() {
        onView(withId(android.R.id.button1)).inRoot(isDialog()).perform(click())
        waitFor(withId(R.id.main_login))
        assertFalse(AuthRepository.isSignedIn())
    }

    private fun logout() {
        tap(R.id.btnLogout)
        confirmLogout()
    }

    private fun addWallet(name: String) {
        tap(R.id.btnAddWallet)
        waitFor(withId(R.id.main_edit_wallet))
        replace(R.id.edtWalletName, name)
        replace(R.id.edtWalletOpeningBalance, "500000")
        tap(R.id.btnSaveWallet)
        waitFor(allOf(withId(R.id.txtWalletName), withText(name)), scroll = true)
    }

    private fun waitForWallets(visible: String, missing: String) {
        waitFor(allOf(withId(R.id.txtWalletName), withText(visible)), scroll = true)
        onView(allOf(withId(R.id.txtWalletName), withText(missing))).check(doesNotExist())
    }

    private fun submitRegistrationTwiceAndRecreate() {
        instrumentation.runOnMainSync {
            val activity = ActivityLifecycleMonitorRegistry.getInstance().getActivitiesInStage(Stage.RESUMED)
                .filterIsInstance<RegisterActivity>().single()
            val submit = activity.findViewById<View>(R.id.btnRegister)
            submit.performClick()
            assertFalse("Registration must prevent a second tap while pending", submit.isEnabled)
            submit.performClick()
            activity.recreate()
        }
    }

    private fun removePreviousReportAccount(email: String) {
        val user = try {
            Tasks.await(auth.signInWithEmailAndPassword(email, PASSWORD), 20, TimeUnit.SECONDS).user
        } catch (e: ExecutionException) {
            if (e.cause is FirebaseAuthInvalidCredentialsException || e.cause is FirebaseAuthInvalidUserException) return
            throw e
        }
        try {
            Tasks.await(requireNotNull(user).delete(), 20, TimeUnit.SECONDS)
        } finally {
            auth.signOut()
        }
    }

    private fun passwordResetCodes(email: String): Set<String> {
        val project = requireNotNull(FirebaseApp.getInstance().options.projectId)
        val url = URI("http://${FirebaseTestRunner.HOST}:${FirebaseTestRunner.AUTH_PORT}/emulator/v1/projects/$project/oobCodes").toURL()
        val connection = (url.openConnection() as HttpURLConnection).apply {
            connectTimeout = 5000
            readTimeout = 5000
        }
        try {
            val body = connection.inputStream.bufferedReader().use { it.readText() }
            val codes = JSONObject(body).getJSONArray("oobCodes")
            return buildSet {
                for (index in 0 until codes.length()) {
                    val code = codes.getJSONObject(index)
                    if (code.optString("email") == email && code.optString("requestType") == "PASSWORD_RESET") {
                        add(code.getString("oobCode"))
                    }
                }
            }
        } finally {
            connection.disconnect()
        }
    }

    private fun tap(id: Int) {
        onView(withId(id)).perform(reveal, click())
    }

    private fun replace(id: Int, value: String) {
        onView(withId(id)).perform(reveal, replaceText(value), closeSoftKeyboard())
    }

    private fun waitFor(matcher: Matcher<View>, scroll: Boolean = false) {
        val deadline = SystemClock.uptimeMillis() + 15000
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

    private fun screenshot(name: String) {
        if (InstrumentationRegistry.getArguments().getString("authScreenshots") != "true") return
        instrumentation.waitForIdleSync()
        SystemClock.sleep(500)
        val output = File(requireNotNull(context.getExternalFilesDir(null)), "auth-report").apply { mkdirs() }
        val bitmap = requireNotNull(instrumentation.uiAutomation.takeScreenshot())
        try {
            File(output, "$name.png").outputStream().use { bitmap.compress(Bitmap.CompressFormat.PNG, 100, it) }
        } finally {
            bitmap.recycle()
        }
    }

    private val reveal = object : ViewAction {
        override fun getConstraints(): Matcher<View> = isAssignableFrom(View::class.java)
        override fun getDescription() = "scroll the view into the visible area"
        override fun perform(controller: UiController, view: View) {
            view.requestRectangleOnScreen(Rect(0, 0, view.width, view.height), true)
            controller.loopMainThreadUntilIdle()
        }
    }

    companion object {
        private const val PASSWORD = "LocalAuthTest123!"
    }
}
