package com.nhom9.quanlychitieu.data

import android.content.Context
import androidx.biometric.BiometricManager
import androidx.biometric.BiometricPrompt
import androidx.appcompat.app.AppCompatActivity
import androidx.core.content.ContextCompat
import androidx.core.content.edit
import com.nhom9.quanlychitieu.R

/** Chỉ ghi nhớ mở khóa trong tiến trình; mở lại app phải xác thực lại. */
object AppLock {
    private var unlockedUid: String? = null
    private const val authenticators = BiometricManager.Authenticators.BIOMETRIC_WEAK or
        BiometricManager.Authenticators.DEVICE_CREDENTIAL

    private fun preferences(context: Context) = context.getSharedPreferences("device_lock", Context.MODE_PRIVATE)
    fun enabled(context: Context): Boolean = AuthRepository.currentUser()?.uid?.let {
        preferences(context).getBoolean(it, false)
    } ?: false
    fun needsUnlock(context: Context) = enabled(context) && unlockedUid != AuthRepository.currentUser()?.uid
    fun lock() { unlockedUid = null }
    fun unlock() { unlockedUid = AuthRepository.currentUser()?.uid }
    fun canAuthenticate(context: Context): Boolean =
        BiometricManager.from(context).canAuthenticate(authenticators) == BiometricManager.BIOMETRIC_SUCCESS

    fun setEnabled(context: Context, enabled: Boolean) {
        val uid = AuthRepository.currentUser()?.uid ?: return
        preferences(context).edit { putBoolean(uid, enabled) }
        unlock()
    }

    fun createPrompt(activity: AppCompatActivity, onResult: (Boolean, String?) -> Unit): BiometricPrompt =
        BiometricPrompt(activity, ContextCompat.getMainExecutor(activity),
            object : BiometricPrompt.AuthenticationCallback() {
                override fun onAuthenticationSucceeded(result: BiometricPrompt.AuthenticationResult) {
                    onResult(true, null)
                }
                override fun onAuthenticationError(errorCode: Int, errString: CharSequence) {
                    onResult(false, errString.toString())
                }
            })

    fun authenticate(activity: AppCompatActivity, prompt: BiometricPrompt) {
        prompt.authenticate(BiometricPrompt.PromptInfo.Builder()
            .setTitle(activity.getText(R.string.app_lock_prompt_title))
            .setSubtitle(activity.getText(R.string.app_lock_prompt_subtitle))
            .setAllowedAuthenticators(authenticators).build())
    }

    fun authenticate(activity: AppCompatActivity, onResult: (Boolean, String?) -> Unit): BiometricPrompt =
        createPrompt(activity, onResult).also { authenticate(activity, it) }
}
