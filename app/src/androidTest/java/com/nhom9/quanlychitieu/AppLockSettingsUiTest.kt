package com.nhom9.quanlychitieu

import androidx.appcompat.widget.SwitchCompat
import androidx.biometric.BiometricPrompt
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.test.core.app.ActivityScenario
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.nhom9.quanlychitieu.data.AppLock
import com.nhom9.quanlychitieu.ui.account.AccountActivity
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotSame
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class AppLockSettingsUiTest {
    @Test fun enablingLockAfterRotationUpdatesTheVisibleSwitch() {
        IsolatedTransactionTest().use { fixture ->
            assumeTrue("Configure a device PIN to exercise the real biometric prompt", AppLock.canAuthenticate(fixture.context))
            ActivityScenario.launch(AccountActivity::class.java).use { scenario ->
                try {
                    lateinit var previousCallback: BiometricPrompt.AuthenticationCallback
                    scenario.onActivity { activity ->
                        activity.findViewById<SwitchCompat>(R.id.switchBiometric).performClick()
                        assertFalse("Authentication must finish before enabling the lock", AppLock.enabled(activity))
                        previousCallback = callback(activity)
                    }
                    scenario.recreate()
                    scenario.onActivity { activity ->
                        val currentCallback = callback(activity)
                        assertNotSame("The recreated activity must receive the result", previousCallback, currentCallback)
                        currentCallback.onAuthenticationSucceeded(successResult())
                        assertTrue(AppLock.enabled(activity))
                        assertTrue(activity.findViewById<SwitchCompat>(R.id.switchBiometric).isChecked)
                    }
                } finally {
                    scenario.onActivity { activity ->
                        AppLock.setEnabled(activity, false)
                        cancelSystemPrompt(activity)
                    }
                }
            }
        }
    }

    @Test fun cancelingLockAfterRotationKeepsItDisabledAndAllowsRetry() {
        IsolatedTransactionTest().use { fixture ->
            assumeTrue("Configure a device PIN to exercise the real biometric prompt", AppLock.canAuthenticate(fixture.context))
            ActivityScenario.launch(AccountActivity::class.java).use { scenario ->
                try {
                    scenario.onActivity { activity ->
                        activity.findViewById<SwitchCompat>(R.id.switchBiometric).performClick()
                    }
                    scenario.recreate()
                    scenario.onActivity { activity ->
                        callback(activity).onAuthenticationError(BiometricPrompt.ERROR_USER_CANCELED, "Canceled")
                        val toggle = activity.findViewById<SwitchCompat>(R.id.switchBiometric)
                        assertFalse(AppLock.enabled(activity))
                        assertFalse(toggle.isChecked)
                        assertTrue("Cancel must allow another attempt", toggle.isEnabled)
                    }
                } finally {
                    scenario.onActivity { activity -> cancelSystemPrompt(activity) }
                }
            }
        }
    }

    // Complete the real AndroidX session without depending on an enrolled physical fingerprint.
    // Its ViewModel retains the callback across Activity recreation, which caused this regression.
    private fun callback(activity: AccountActivity): BiometricPrompt.AuthenticationCallback {
        val type = Class.forName("androidx.biometric.BiometricViewModel").asSubclass(ViewModel::class.java)
        val model = ViewModelProvider(activity)[type]
        return type.getDeclaredMethod("getClientCallback").apply { isAccessible = true }
            .invoke(model) as BiometricPrompt.AuthenticationCallback
    }

    private fun successResult(): BiometricPrompt.AuthenticationResult =
        BiometricPrompt.AuthenticationResult::class.java.getDeclaredConstructor(
            BiometricPrompt.CryptoObject::class.java, Integer.TYPE
        ).apply { isAccessible = true }.newInstance(null, BiometricPrompt.AUTHENTICATION_RESULT_TYPE_DEVICE_CREDENTIAL)

    private fun cancelSystemPrompt(activity: AccountActivity) {
        BiometricPrompt(activity, object : BiometricPrompt.AuthenticationCallback() {}).cancelAuthentication()
    }
}
