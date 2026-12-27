package com.nhom9.quanlychitieu.data

import android.app.Activity
import android.content.Context
import android.content.Intent
import android.widget.Toast
import androidx.core.content.edit
import com.google.firebase.auth.FirebaseAuth
import com.nhom9.quanlychitieu.R
import com.nhom9.quanlychitieu.ui.auth.LoginActivity
import com.nhom9.quanlychitieu.ui.main.MainActivity
import java.security.MessageDigest

/** Chọn dữ liệu của đúng tài khoản; đăng xuất không xóa dữ liệu đã lưu. */
object AccountSession {
    private var foregroundUid: String? = null

    fun onBackground() { foregroundUid = null }

    fun initialize(context: Context) {
        val prefs = context.getSharedPreferences("account_session", Context.MODE_PRIVATE)
        if (prefs.getBoolean("legacy_checked", false)) return
        val uid = FirebaseAuth.getInstance().currentUser?.uid
        val hasOldData = context.getDatabasePath("transactions.db").exists() ||
            context.getSharedPreferences("spending_caps_prefs", Context.MODE_PRIVATE).all.isNotEmpty()
        // Persist legacy ownership before authentication can change the active account.
        prefs.edit(commit = true) {
            putBoolean("legacy_checked", true)
            if (hasOldData) {
                if (uid != null) putString("legacy_uid", uid)
                else putBoolean("unclaimed_legacy", true)
            }
        }
    }

    fun hasUnclaimedLegacy(context: Context): Boolean {
        return context.getSharedPreferences("account_session", Context.MODE_PRIVATE)
            .getBoolean("unclaimed_legacy", false)
    }

    fun claimLegacyForRegistration(context: Context, uid: String) {
        if (!hasUnclaimedLegacy(context)) return
        // Finish the ownership write before opening this account's financial data.
        context.getSharedPreferences("account_session", Context.MODE_PRIVATE).edit(commit = true) {
            putString("legacy_uid", uid)
            putBoolean("unclaimed_legacy", false)
        }
    }

    fun databaseName(context: Context, uid: String): String {
        return if (isLegacyOwner(context, uid)) "transactions.db" else "transactions_${fileKey(uid)}.db"
    }

    fun preferencesName(context: Context, uid: String): String {
        return if (isLegacyOwner(context, uid)) "spending_caps_prefs" else "spending_caps_${fileKey(uid)}"
    }

    private fun isLegacyOwner(context: Context, uid: String): Boolean {
        return context.getSharedPreferences("account_session", Context.MODE_PRIVATE)
            .getString("legacy_uid", null) == uid
    }

    private fun fileKey(uid: String): String {
        return MessageDigest.getInstance("SHA-256").digest(uid.toByteArray(Charsets.UTF_8))
            .joinToString("") { "%02x".format(it) }
    }

    fun requireLogin(activity: Activity): Boolean {
        val uid = AuthRepository.currentUser()?.takeUnless { it.isAnonymous }?.uid
        if (uid != null) {
            try {
                FinanceRestore(activity.applicationContext, uid).recover()
            } catch (error: Exception) {
                android.util.Log.e("FinanceRestore", "Could not resume account restore", error)
                Toast.makeText(activity, R.string.settings_restore_incomplete, Toast.LENGTH_LONG).show()
                activity.finish()
                return false
            }
            if (foregroundUid != uid) {
                foregroundUid = uid
                try {
                    if (PlanningStore(activity, uid).applyDueContributions() > 0) {
                        TransactionRepository.get(activity).refresh()
                    }
                } catch (error: Exception) {
                    android.util.Log.e("PlanningStore", "Could not apply due contributions", error)
                    Toast.makeText(activity, R.string.settings_contribution_failed, Toast.LENGTH_LONG).show()
                }
            }
            FinanceSync.start(activity)
            return true
        }
        foregroundUid = null
        activity.startActivity(Intent(activity, LoginActivity::class.java)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK))
        activity.finish()
        return false
    }

    fun openHome(activity: Activity) {
        activity.startActivity(Intent(activity, MainActivity::class.java)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK))
        activity.finish()
    }
}
