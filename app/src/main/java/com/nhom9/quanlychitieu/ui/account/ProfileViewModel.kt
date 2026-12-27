package com.nhom9.quanlychitieu.ui.account

import androidx.lifecycle.ViewModel
import androidx.lifecycle.MutableLiveData
import com.google.firebase.auth.EmailAuthProvider
import com.google.firebase.auth.UserProfileChangeRequest
import com.nhom9.quanlychitieu.R
import com.nhom9.quanlychitieu.data.AuthRepository

class ProfileViewModel : ViewModel() {
    data class LockChange(val uid: String, val enabled: Boolean)

    // The system authentication dialog survives rotation; keep its requested change with it.
    var pendingLockChange: LockChange? = null
    val busy = MutableLiveData(false)
    val message = MutableLiveData<Int?>(null)

    fun saveName(name: String) {
        if (busy.value == true) return
        val user = AuthRepository.currentUser() ?: return
        if (name.trim().length !in 2..60) { message.value = R.string.settings_name_length; return }
        busy.value = true
        user.updateProfile(UserProfileChangeRequest.Builder().setDisplayName(name.trim()).build())
            .addOnCompleteListener {
                busy.value = false
                message.value = if (it.isSuccessful) R.string.settings_name_saved else R.string.settings_name_save_failed
            }
    }

    fun changePassword(current: String, next: String, confirmation: String) {
        if (busy.value == true) return
        if (current.isBlank() || next.length < 6 || next != confirmation) {
            message.value = R.string.settings_password_inputs_invalid
            return
        }
        val user = AuthRepository.currentUser() ?: return
        val email = user.email ?: return
        busy.value = true
        user.reauthenticate(EmailAuthProvider.getCredential(email, current)).addOnCompleteListener { auth ->
            if (!auth.isSuccessful || AuthRepository.currentUser()?.uid != user.uid) {
                busy.value = false
                message.value = R.string.settings_password_auth_failed
            } else user.updatePassword(next).addOnCompleteListener {
                busy.value = false
                message.value = if (it.isSuccessful) R.string.settings_password_updated else R.string.settings_password_change_failed
            }
        }
    }
}
