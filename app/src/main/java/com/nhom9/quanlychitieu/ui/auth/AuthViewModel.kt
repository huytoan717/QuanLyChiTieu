package com.nhom9.quanlychitieu.ui.auth

import android.app.Application
import androidx.annotation.StringRes
import androidx.core.content.ContextCompat
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.LiveData
import androidx.lifecycle.MutableLiveData
import com.nhom9.quanlychitieu.R
import com.nhom9.quanlychitieu.data.AuthRepository
import com.nhom9.quanlychitieu.model.AuthValidation

class AuthViewModel(private val application: Application) : AndroidViewModel(application) {
    data class State(
        @StringRes val pending: Int? = null,
        val message: String? = null,
        val isError: Boolean = false,
        val signedIn: Boolean = false
    )

    private val mutableState = MutableLiveData(State())
    val state: LiveData<State> = mutableState

    fun login(email: String, password: String) {
        val error = AuthValidation.loginError(email, password)
        startRequest(error, R.string.auth_logging_in, State(signedIn = true)) { callback ->
            AuthRepository.login(application, email.trim(), password, callback)
        }
    }

    fun register(name: String, email: String, password: String, confirmation: String) {
        val error = AuthValidation.registerError(name, email, password, confirmation)
        startRequest(error, R.string.auth_registering, State(signedIn = true)) { callback ->
            AuthRepository.register(application, name.trim(), email.trim(), password, callback)
        }
    }

    fun resetPassword(email: String) {
        val error = AuthValidation.emailError(email)
        val success = State(message = ContextCompat.getString(application, R.string.auth_reset_sent))
        startRequest(error, R.string.auth_sending_reset, success) { callback ->
            AuthRepository.resetPassword(application, email.trim(), callback)
        }
    }

    private fun startRequest(
        @StringRes validationError: Int?,
        @StringRes pending: Int,
        success: State,
        request: ((Result<Unit>) -> Unit) -> Unit
    ) {
        if (state.value?.pending != null || state.value?.signedIn == true) return
        if (validationError != null) {
            mutableState.value = State(message = ContextCompat.getString(application, validationError), isError = true)
            return
        }

        mutableState.value = State(pending = pending)
        request { result ->
            val error = result.exceptionOrNull()
            mutableState.value = if (error == null) {
                success
            } else {
                State(
                    message = error.message ?: ContextCompat.getString(application, R.string.auth_request_failed),
                    isError = true
                )
            }
        }
    }
}
