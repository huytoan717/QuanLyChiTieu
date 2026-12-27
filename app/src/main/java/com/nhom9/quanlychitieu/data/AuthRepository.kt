package com.nhom9.quanlychitieu.data

import android.content.Context
import androidx.core.content.ContextCompat
import com.google.firebase.FirebaseNetworkException
import com.google.firebase.FirebaseTooManyRequestsException
import com.google.firebase.auth.EmailAuthProvider
import com.google.firebase.auth.FirebaseAuth
import com.google.firebase.auth.FirebaseAuthException
import com.google.firebase.auth.FirebaseUser
import com.google.firebase.auth.UserProfileChangeRequest
import com.nhom9.quanlychitieu.R

/** Firebase giữ phiên đăng nhập. App không lưu mật khẩu trong SQLite hay Preferences. */
object AuthRepository {
    private val auth: FirebaseAuth get() = FirebaseAuth.getInstance()

    fun currentUser(): FirebaseUser? = auth.currentUser

    fun isSignedIn(): Boolean = auth.currentUser?.isAnonymous == false

    fun login(context: Context, email: String, password: String, callback: (Result<Unit>) -> Unit) {
        AccountSession.initialize(context)
        auth.signInWithEmailAndPassword(email.trim(), password).addOnCompleteListener { task ->
            if (task.isSuccessful) {
                resetLocalSession()
                callback(Result.success(Unit))
            } else {
                callback(Result.failure(friendlyError(context, task.exception)))
            }
        }
    }

    fun register(context: Context, name: String, email: String, password: String, callback: (Result<Unit>) -> Unit) {
        AccountSession.initialize(context)
        val guest = auth.currentUser
        val task = if (guest?.isAnonymous == true) {
            // Giữ nguyên UID và dữ liệu của người dùng bản cũ.
            guest.linkWithCredential(EmailAuthProvider.getCredential(email.trim(), password))
        } else if (guest != null) {
            // Lần trước đã tạo tài khoản nhưng lưu họ tên bị lỗi: thử lại trên cùng UID.
            if (!guest.email.equals(email.trim(), true)) {
                callback(Result.failure(IllegalStateException(
                    ContextCompat.getString(context, R.string.auth_registration_keep_email)
                )))
                return
            }
            auth.signInWithEmailAndPassword(email.trim(), password)
        } else {
            auth.createUserWithEmailAndPassword(email.trim(), password)
        }
        task.addOnCompleteListener { result ->
            val user = if (result.isSuccessful) result.result?.user else null
            if (user == null) {
                callback(Result.failure(friendlyError(context, result.exception)))
                return@addOnCompleteListener
            }
            AccountSession.claimLegacyForRegistration(context, user.uid)
            resetLocalSession()
            val profile = UserProfileChangeRequest.Builder().setDisplayName(name.trim()).build()
            user.updateProfile(profile).addOnCompleteListener { profileTask ->
                if (profileTask.isSuccessful) callback(Result.success(Unit))
                else callback(Result.failure(IllegalStateException(
                    ContextCompat.getString(context, R.string.auth_registration_profile_failed)
                )))
            }
        }
    }

    fun resetPassword(context: Context, email: String, callback: (Result<Unit>) -> Unit) {
        auth.sendPasswordResetEmail(email.trim()).addOnCompleteListener { task ->
            val code = (task.exception as? FirebaseAuthException)?.errorCode
            if (task.isSuccessful || code == "ERROR_USER_NOT_FOUND") callback(Result.success(Unit))
            else callback(Result.failure(friendlyError(context, task.exception)))
        }
    }

    fun logout(context: Context) {
        AccountSession.initialize(context)
        resetLocalSession()
        auth.signOut()
    }

    private fun resetLocalSession() {
        AppLock.lock()
        FinanceSync.stop()
        AccountSession.onBackground()
        TransactionRepository.resetSession()
        FinanceRepository.resetSession()
    }

    private fun friendlyError(context: Context, error: Exception?): Exception {
        val code = (error as? FirebaseAuthException)?.errorCode
        val message = when {
            error is FirebaseNetworkException -> R.string.auth_network_unavailable
            error is FirebaseTooManyRequestsException -> R.string.auth_too_many_requests
            code == "ERROR_EMAIL_ALREADY_IN_USE" || code == "ERROR_CREDENTIAL_ALREADY_IN_USE" -> R.string.auth_email_in_use
            code == "ERROR_WEAK_PASSWORD" -> R.string.auth_weak_password
            code == "ERROR_INVALID_EMAIL" -> R.string.auth_email_invalid
            code == "ERROR_USER_DISABLED" -> R.string.auth_account_disabled
            code in listOf("ERROR_WRONG_PASSWORD", "ERROR_USER_NOT_FOUND", "ERROR_INVALID_CREDENTIAL", "ERROR_INVALID_LOGIN_CREDENTIALS") -> R.string.auth_invalid_credentials
            code == "ERROR_OPERATION_NOT_ALLOWED" || code == "ERROR_CONFIGURATION_NOT_FOUND" -> R.string.auth_email_login_disabled
            else -> R.string.auth_request_failed
        }
        return IllegalStateException(ContextCompat.getString(context, message))
    }
}
