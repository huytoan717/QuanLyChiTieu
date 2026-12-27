package com.nhom9.quanlychitieu.ui.auth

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

class RegisterActivity : AppCompatActivity() {
    private lateinit var viewModel: AuthViewModel
    private lateinit var name: EditText
    private lateinit var email: EditText
    private lateinit var password: EditText
    private lateinit var confirmation: EditText

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        AccountSession.initialize(this)
        viewModel = ViewModelProvider(this)[AuthViewModel::class.java]
        if (viewModel.state.value?.pending == null && AuthRepository.isSignedIn() &&
            !AuthRepository.currentUser()?.displayName.isNullOrBlank()) {
            AccountSession.openHome(this)
            return
        }
        setContentView(R.layout.activity_register)
        UiChrome.setup(this, R.id.main_register, includeIme = true)
        ViewCompat.setAccessibilityHeading(findViewById(R.id.txtRegisterTitle), true)

        name = findViewById(R.id.edtRegisterName)
        email = findViewById(R.id.edtRegisterEmail)
        password = findViewById(R.id.edtRegisterPassword)
        confirmation = findViewById(R.id.edtRegisterConfirm)
        if (savedInstanceState == null) email.setText(intent.getStringExtra(EXTRA_EMAIL))

        findViewById<View>(R.id.txtRegisterAnonymousHelp).isVisible =
            AuthRepository.currentUser()?.isAnonymous == true || AccountSession.hasUnclaimedLegacy(this)
        findViewById<View>(R.id.btnRegister).setOnClickListener { register() }
        findViewById<View>(R.id.btnBackLogin).setOnClickListener { finish() }
        confirmation.setOnEditorActionListener { _, actionId, _ ->
            if (actionId != EditorInfo.IME_ACTION_DONE) return@setOnEditorActionListener false
            register()
            true
        }
        onBackPressedDispatcher.addCallback(this) {
            if (viewModel.state.value?.pending == null) finish()
        }
        viewModel.state.observe(this, ::render)
    }

    private fun register() {
        viewModel.register(
            name.text.toString(),
            email.text.toString(),
            password.text.toString(),
            confirmation.text.toString()
        )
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
        findViewById<View>(R.id.progressRegister).isVisible = busy
        findViewById<TextView>(R.id.txtRegisterStatus).apply {
            val message = state.pending?.let { getString(it) } ?: state.message
            val color = if (state.isError) R.color.red_expense else R.color.text_secondary
            text = message
            isVisible = message != null
            setTextColor(ContextCompat.getColor(context, color))
        }
        findViewById<View>(R.id.inputRegisterName).isEnabled = !busy
        findViewById<View>(R.id.inputRegisterEmail).isEnabled = !busy
        findViewById<View>(R.id.inputRegisterPassword).isEnabled = !busy
        findViewById<View>(R.id.inputRegisterConfirm).isEnabled = !busy
        for (id in intArrayOf(R.id.btnRegister, R.id.btnBackLogin)) {
            findViewById<View>(id).apply {
                isEnabled = !busy
                alpha = if (busy) 0.54f else 1f
            }
        }
    }

    companion object {
        const val EXTRA_EMAIL = "email"
    }
}
