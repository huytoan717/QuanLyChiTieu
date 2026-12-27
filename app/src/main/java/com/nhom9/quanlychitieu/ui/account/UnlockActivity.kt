package com.nhom9.quanlychitieu.ui.account

import android.os.Bundle
import android.view.Gravity
import android.view.WindowManager
import android.widget.Button
import android.widget.LinearLayout
import android.widget.TextView
import androidx.activity.OnBackPressedCallback
import androidx.appcompat.app.AppCompatActivity
import androidx.biometric.BiometricPrompt
import com.nhom9.quanlychitieu.R
import com.nhom9.quanlychitieu.data.AccountSession
import com.nhom9.quanlychitieu.data.AppLock
import com.nhom9.quanlychitieu.data.AuthRepository

class UnlockActivity : AppCompatActivity() {
    private var prompt: BiometricPrompt? = null
    private lateinit var status: TextView
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        window.addFlags(WindowManager.LayoutParams.FLAG_SECURE)
        if (!AccountSession.requireLogin(this)) return
        if (!AppLock.needsUnlock(this)) { finish(); return }
        val content = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER
            setPadding(32, 48, 32, 48)
        }
        status = TextView(this).apply { setText(R.string.app_lock_locked); textSize = 22f; gravity = Gravity.CENTER }
        content.addView(status)
        content.addView(Button(this).apply { setText(R.string.app_lock_unlock); setOnClickListener { authenticate() } })
        content.addView(Button(this).apply {
            setText(R.string.ui_logout)
            setOnClickListener {
                AuthRepository.logout(this@UnlockActivity)
                AccountSession.requireLogin(this@UnlockActivity)
            }
        })
        setContentView(content)
        onBackPressedDispatcher.addCallback(this, object : OnBackPressedCallback(true) {
            override fun handleOnBackPressed() { moveTaskToBack(true) }
        })
        authenticate()
    }

    private fun authenticate() {
        if (prompt != null) return
        if (!AppLock.canAuthenticate(this)) {
            status.setText(R.string.app_lock_unavailable)
            return
        }
        prompt = AppLock.authenticate(this) { success, message ->
            prompt = null
            if (success) { AppLock.unlock(); finish() }
            else status.text = message ?: getString(R.string.app_lock_still_locked)
        }
    }
}
