package com.nhom9.quanlychitieu.ui.auth

import android.content.Intent
import android.os.Bundle
import android.view.View
import android.view.inputmethod.EditorInfo
import android.widget.EditText
import android.widget.TextView
import androidx.activity.addCallback
import androidx.appcompat.app.AppCompatActivity
import androidx.core.content.ContextCompat
import androidx.core.view.ViewCompat
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.isVisible
import androidx.lifecycle.ViewModelProvider
import com.nhom9.quanlychitieu.R
import com.nhom9.quanlychitieu.data.AccountSession
import com.nhom9.quanlychitieu.data.AuthRepository
import com.nhom9.quanlychitieu.ui.components.UiChrome

class LoginActivity : AppCompatActivity() {
    private lateinit var viewModel: AuthViewModel
    private lateinit var email: EditText
    private lateinit var password: EditText

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        AccountSession.initialize(this)
        viewModel = ViewModelProvider(this)[AuthViewModel::class.java]
        if (viewModel.state.value?.pending == null && AuthRepository.isSignedIn()) {
            AccountSession.openHome(this)
            return
        }

        setContentView(R.layout.activity_login)
        UiChrome.setup(this, R.id.main_login, includeIme = true)
        ViewCompat.setAccessibilityHeading(findViewById(R.id.txtLoginTitle), true)

        email = findViewById(R.id.edtLoginEmail)
        password = findViewById(R.id.edtLoginPassword)
        findViewById<View>(R.id.txtLoginAnonymousHelp).isVisible =
            AuthRepository.currentUser()?.isAnonymous == true || AccountSession.hasUnclaimedLegacy(this)
        findViewById<View>(R.id.btnLogin).setOnClickListener { login() }
        findViewById<View>(R.id.btnOpenRegister).setOnClickListener {
            startActivity(
                Intent(this, RegisterActivity::class.java)
                    .putExtra(RegisterActivity.EXTRA_EMAIL, email.text.toString().trim())
            )
        }
        findViewById<View>(R.id.btnForgotPassword).setOnClickListener {
            viewModel.resetPassword(email.text.toString())
        }
        password.setOnEditorActionListener { _, actionId, _ ->
            if (actionId != EditorInfo.IME_ACTION_DONE) return@setOnEditorActionListener false
            login()
            true
        }
        onBackPressedDispatcher.addCallback(this) {
            if (viewModel.state.value?.pending == null) finish()
        }
        viewModel.state.observe(this, ::render)
    }

    private fun login() {
        viewModel.login(email.text.toString(), password.text.toString())
    }

    private fun render(state: AuthViewModel.State) {
        if (isFinishing) return
        if (state.signedIn) {
            AccountSession.openHome(this)
            return
        }

        val busy = state.pending != null
        if (busy) {
            WindowCompat.getInsetsController(window, window.decorView)
                .hide(WindowInsetsCompat.Type.ime())
        }
        findViewById<View>(R.id.progressLogin).isVisible = busy
        findViewById<TextView>(R.id.txtLoginStatus).apply {
            val message = state.pending?.let { getString(it) } ?: state.message
            val color = if (state.isError) R.color.red_expense else R.color.text_secondary
            text = message
            isVisible = message != null
            setTextColor(ContextCompat.getColor(context, color))
        }
        findViewById<View>(R.id.inputLoginEmail).isEnabled = !busy
        findViewById<View>(R.id.inputLoginPassword).isEnabled = !busy
        for (id in intArrayOf(R.id.btnLogin, R.id.btnOpenRegister, R.id.btnForgotPassword)) {
            findViewById<View>(id).apply {
                isEnabled = !busy
                alpha = if (busy) 0.54f else 1f
            }
        }
    }
}
