package com.nhom9.quanlychitieu

import android.app.Application
import android.content.res.Configuration
import android.view.View
import androidx.appcompat.app.AppCompatDelegate
import androidx.core.os.LocaleListCompat
import androidx.lifecycle.ViewModelProvider
import androidx.test.core.app.ActivityScenario
import androidx.test.espresso.Espresso.onView
import androidx.test.espresso.action.ViewActions.*
import androidx.test.espresso.assertion.ViewAssertions.matches
import androidx.test.espresso.matcher.ViewMatchers.*
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.google.android.gms.tasks.Tasks
import com.google.firebase.auth.EmailAuthProvider
import com.nhom9.quanlychitieu.data.AuthRepository
import com.nhom9.quanlychitieu.ui.account.AccountActivity
import com.nhom9.quanlychitieu.ui.account.ProfileViewModel
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.hamcrest.Matchers.endsWith
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit

@RunWith(AndroidJUnit4::class)
class AccountSettingsUiTest {
    @Test fun currencyThemeAndLanguageAreUsableAndPreservedOnRecreation() {
        IsolatedTransactionTest().use { fixture ->
            ActivityScenario.launch(AccountActivity::class.java).use { scenario ->
                try {
                    onView(withId(R.id.btnCurrency)).perform(scrollTo(), click())
                    onView(withText(R.string.settings_currency_title)).perform(click())
                    onView(withHint(R.string.settings_currency_amount)).perform(replaceText("50000"))
                    onView(withHint(R.string.settings_currency_rate)).perform(replaceText("25000"), closeSoftKeyboard())
                    onView(withText(R.string.settings_currency_convert)).perform(click())
                    onView(withText(endsWith("2.00 USD"))).check(matches(isDisplayed()))
                    onView(withText(R.string.settings_close)).perform(click())
                    var lightLabel = ""
                    scenario.onActivity {
                        lightLabel = it.resources.getStringArray(R.array.settings_theme_names)[1]
                    }
                    onView(withId(R.id.btnThemeMode)).perform(scrollTo(), click())
                    onView(withText(lightLabel)).perform(click())
                    scenario.onActivity {
                        assertEquals(Configuration.UI_MODE_NIGHT_NO, it.resources.configuration.uiMode and Configuration.UI_MODE_NIGHT_MASK)
                    }
                    onView(withId(R.id.btnLanguage)).perform(scrollTo(), click())
                    onView(withText("English")).perform(click())
                    onView(withId(R.id.btnEditProfile)).check(matches(withText(R.string.settings_edit_profile)))
                    scenario.onActivity { assertEquals("en", it.resources.configuration.locales[0].language) }
                    scenario.recreate()
                    scenario.onActivity { assertEquals("en", it.resources.configuration.locales[0].language) }
                    fixture.withStore { assertTrue(it.all().isEmpty()) }
                } finally {
                    scenario.onActivity {
                        it.getSharedPreferences("appearance", 0).edit().putInt("theme", AppCompatDelegate.MODE_NIGHT_YES).commit()
                        AppCompatDelegate.setDefaultNightMode(AppCompatDelegate.MODE_NIGHT_YES)
                        AppCompatDelegate.setApplicationLocales(LocaleListCompat.forLanguageTags("vi"))
                    }
                }
            }
        }
    }

    @Test fun profileAndPasswordChangesUseFirebaseAndRejectWrongCurrentPassword() {
        IsolatedTransactionTest().use {
            ActivityScenario.launch(AccountActivity::class.java).use { scenario ->
                lateinit var model: ProfileViewModel
                scenario.onActivity { model = ViewModelProvider(it)[ProfileViewModel::class.java] }
                awaitProfile(model) { model.saveName("Người dùng kiểm thử") }
                assertEquals("Người dùng kiểm thử", AuthRepository.currentUser()?.displayName)
                awaitProfile(model) { model.changePassword("wrong-current-password", "NewFixture123!", "NewFixture123!") }
                val user = requireNotNull(AuthRepository.currentUser())
                Tasks.await(user.reauthenticate(EmailAuthProvider.getCredential(user.email!!, "LocalFixture123!")), 20, TimeUnit.SECONDS)
                awaitProfile(model) { model.changePassword("LocalFixture123!", "NewFixture123!", "NewFixture123!") }
                Tasks.await(user.reauthenticate(EmailAuthProvider.getCredential(user.email!!, "NewFixture123!")), 20, TimeUnit.SECONDS)
            }
        }
    }

    private fun awaitProfile(model: ProfileViewModel, action: () -> Unit) {
        val latch = CountDownLatch(1)
        var began = false
        val observer = androidx.lifecycle.Observer<Boolean> {
            if (it) began = true
            else if (began) latch.countDown()
        }
        val instrumentation = InstrumentationRegistry.getInstrumentation()
        instrumentation.runOnMainSync { model.busy.observeForever(observer); action() }
        try { assertTrue(latch.await(25, TimeUnit.SECONDS)) }
        finally { instrumentation.runOnMainSync { model.busy.removeObserver(observer) } }
    }
}
