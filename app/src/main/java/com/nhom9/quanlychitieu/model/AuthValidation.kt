package com.nhom9.quanlychitieu.model

import androidx.annotation.StringRes
import com.nhom9.quanlychitieu.R

object AuthValidation {
    @StringRes
    fun emailError(email: String): Int? {
        val value = email.trim()
        if (value.isEmpty()) return R.string.auth_email_required
        if (!Regex("^[^\\s@]+@[^\\s@]+\\.[^\\s@]+$").matches(value)) {
            return R.string.auth_email_invalid
        }
        return null
    }

    @StringRes
    fun loginError(email: String, password: String): Int? {
        emailError(email)?.let { return it }
        if (password.isEmpty()) return R.string.auth_password_required
        return null
    }

    @StringRes
    fun registerError(name: String, email: String, password: String, confirmation: String): Int? {
        if (name.trim().isEmpty()) return R.string.auth_name_required
        if (name.trim().length > 60) return R.string.auth_name_too_long
        loginError(email, password)?.let { return it }
        if (password.length < 6) return R.string.auth_password_too_short
        if (password != confirmation) return R.string.auth_password_mismatch
        return null
    }
}
