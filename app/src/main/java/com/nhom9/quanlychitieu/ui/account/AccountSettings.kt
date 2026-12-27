package com.nhom9.quanlychitieu.ui.account

import android.text.InputType
import android.view.View
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.TextView
import android.widget.Toast
import androidx.annotation.StringRes
import androidx.appcompat.app.AlertDialog
import androidx.appcompat.app.AppCompatDelegate
import androidx.appcompat.widget.SwitchCompat
import androidx.core.content.edit
import androidx.core.os.LocaleListCompat
import com.nhom9.quanlychitieu.R
import com.nhom9.quanlychitieu.data.AppLock
import com.nhom9.quanlychitieu.data.AuthRepository
import com.nhom9.quanlychitieu.model.VndAmount
import java.math.BigDecimal
import java.math.RoundingMode

/** Các hộp thoại cài đặt nhỏ, dùng chung dữ liệu tài khoản hiện tại. */
class AccountSettings(private val activity: AccountActivity, private val profile: ProfileViewModel) {
    private var activeDialog: AlertDialog? = null
        set(value) {
            field = value
            value?.setOnDismissListener { if (activeDialog === value) activeDialog = null }
        }

    fun setup() {
        activity.findViewById<View>(R.id.btnThemeMode).setOnClickListener { theme() }
        activity.findViewById<View>(R.id.btnLanguage).setOnClickListener { language() }
        activity.findViewById<View>(R.id.btnCurrency).setOnClickListener { currencySettings() }
        activity.findViewById<View>(R.id.btnSupport).setOnClickListener { help() }
        activity.findViewById<View>(R.id.btnEditProfile).setOnClickListener { editName() }
        activity.findViewById<View>(R.id.btnChangePassword).setOnClickListener { password() }
        val lock = activity.findViewById<SwitchCompat>(R.id.switchBiometric)
        lock.isChecked = AppLock.enabled(activity)
        lock.isEnabled = profile.pendingLockChange == null
        // Reattach the result to this activity after rotation without starting another prompt.
        val prompt = AppLock.createPrompt(activity) { success, message ->
            val change = profile.pendingLockChange
            profile.pendingLockChange = null
            if (change != null && change.uid == AuthRepository.currentUser()?.uid) {
                if (success) AppLock.setEnabled(activity, change.enabled)
                else Toast.makeText(
                    activity, message ?: activity.getString(R.string.settings_lock_unchanged), Toast.LENGTH_LONG
                ).show()
            }
            lock.isChecked = AppLock.enabled(activity)
            lock.isEnabled = true
        }
        lock.setOnClickListener {
            val desired = lock.isChecked
            lock.isChecked = AppLock.enabled(activity)
            if (profile.pendingLockChange != null) return@setOnClickListener
            val uid = AuthRepository.currentUser()?.uid ?: return@setOnClickListener
            if (!AppLock.canAuthenticate(activity)) {
                alert(R.string.settings_lock_missing_title, R.string.settings_lock_missing_message)
            } else {
                profile.pendingLockChange = ProfileViewModel.LockChange(uid, desired)
                lock.isEnabled = false
                AppLock.authenticate(activity, prompt)
            }
        }
    }

    private fun theme() {
        val modes = intArrayOf(AppCompatDelegate.MODE_NIGHT_YES, AppCompatDelegate.MODE_NIGHT_NO, AppCompatDelegate.MODE_NIGHT_FOLLOW_SYSTEM)
        val selected = modes.indexOf(AppCompatDelegate.getDefaultNightMode()).coerceAtLeast(0)
        activeDialog = AlertDialog.Builder(activity).setTitle(R.string.settings_theme_title)
            .setSingleChoiceItems(R.array.settings_theme_names, selected) { dialog, index ->
                activity.getSharedPreferences("appearance", 0).edit { putInt("theme", modes[index]) }
                dialog.dismiss()
                AppCompatDelegate.setDefaultNightMode(modes[index])
            }.setNegativeButton(android.R.string.cancel, null).show()
    }

    private fun language() {
        val selected = if (AppCompatDelegate.getApplicationLocales().toLanguageTags().startsWith("en")) 1 else 0
        activeDialog = AlertDialog.Builder(activity).setTitle(R.string.settings_language_title)
            .setSingleChoiceItems(R.array.settings_language_names, selected) { dialog, index ->
                dialog.dismiss()
                AppCompatDelegate.setApplicationLocales(LocaleListCompat.forLanguageTags(if (index == 0) "vi" else "en"))
            }.setNegativeButton(android.R.string.cancel, null).show()
    }

    private fun form(): LinearLayout = LinearLayout(activity).apply {
        orientation = LinearLayout.VERTICAL
        val padding = (20 * resources.displayMetrics.density).toInt()
        setPadding(padding, 8, padding, 8)
    }
    private fun field(container: LinearLayout, @StringRes hint: Int, password: Boolean = false): EditText = EditText(activity).apply {
        setHint(hint)
        inputType = if (password) InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_PASSWORD else InputType.TYPE_CLASS_TEXT
        if (password) isSaveEnabled = false
        minHeight = (48 * resources.displayMetrics.density).toInt()
        container.addView(this)
    }

    private fun editName() {
        val content = form()
        val name = field(content, R.string.auth_name).apply { setText(AuthRepository.currentUser()?.displayName.orEmpty()) }
        val dialog = AlertDialog.Builder(activity).setTitle(R.string.settings_edit_profile).setView(content)
            .setPositiveButton(R.string.settings_save, null).setNegativeButton(android.R.string.cancel, null).show()
        activeDialog = dialog
        dialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener {
            if (name.text.toString().trim().length !in 2..60) name.error = activity.getString(R.string.settings_name_length)
            else { profile.saveName(name.text.toString()); dialog.dismiss() }
        }
    }

    private fun password() {
        val content = form()
        val current = field(content, R.string.settings_current_password, true)
        val next = field(content, R.string.settings_new_password, true)
        val confirmation = field(content, R.string.settings_confirm_new_password, true)
        val dialog = AlertDialog.Builder(activity).setTitle(R.string.settings_change_password).setView(content)
            .setPositiveButton(R.string.settings_change_password, null).setNegativeButton(android.R.string.cancel, null).show()
        activeDialog = dialog
        dialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener {
            when {
                current.text.isNullOrBlank() -> current.error = activity.getString(R.string.settings_current_password_required)
                next.text.length < 6 -> next.error = activity.getString(R.string.settings_password_min_length)
                next.text.toString() != confirmation.text.toString() -> confirmation.error = activity.getString(R.string.settings_password_mismatch)
                else -> { profile.changePassword(current.text.toString(), next.text.toString(), confirmation.text.toString()); dialog.dismiss() }
            }
        }
    }

    private fun currencySettings() {
        val entries = arrayOf(activity.getString(R.string.settings_vnd_format),
            activity.getString(R.string.settings_currency_title))
        activeDialog = AlertDialog.Builder(activity).setTitle(R.string.settings_currency_menu)
            .setItems(entries) { _, choice -> if (choice == 0) selectFormat() else convertCurrency() }
            .setNegativeButton(android.R.string.cancel, null).show()
    }

    private fun selectFormat() {
        activeDialog = AlertDialog.Builder(activity).setTitle(R.string.settings_vnd_format)
            .setSingleChoiceItems(arrayOf("25.000 VNĐ", "25000 VNĐ"), if (VndAmount.grouped) 0 else 1) { dialog, index ->
                VndAmount.grouped = index == 0
                activity.getSharedPreferences("appearance", 0).edit {
                    putBoolean(VndAmount.GROUPED_PREFERENCE, VndAmount.grouped)
                }
                dialog.dismiss()
                activity.recreate()
            }.setNegativeButton(android.R.string.cancel, null).show()
    }

    private fun convertCurrency() {
        val content = form()
        content.addView(TextView(activity).apply {
            setText(R.string.settings_currency_info)
        })
        val amount = field(content, R.string.settings_currency_amount).apply { inputType = InputType.TYPE_CLASS_NUMBER }
        val preferences = activity.getSharedPreferences("appearance", 0)
        val currency = field(content, R.string.settings_currency_code).apply {
            setText(preferences.getString("converter_currency", "USD"))
        }
        val rate = field(content, R.string.settings_currency_rate).apply {
            inputType = InputType.TYPE_CLASS_NUMBER or InputType.TYPE_NUMBER_FLAG_DECIMAL
            setText(preferences.getString("converter_rate", ""))
        }
        val result = TextView(activity).apply { textSize = 18f; content.addView(this) }
        val dialog = AlertDialog.Builder(activity).setTitle(R.string.settings_currency_title).setView(content)
            .setPositiveButton(R.string.settings_currency_convert, null).setNegativeButton(R.string.settings_close, null).show()
        activeDialog = dialog
        dialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener {
            val vnd = VndAmount.parseNonNegative(amount.text.toString())
            val exchangeRate = rate.text.toString().replace(',', '.').toBigDecimalOrNull()
            val code = currency.text.toString().trim().uppercase(java.util.Locale.ROOT)
            when {
                vnd == null -> amount.error = activity.getString(R.string.settings_currency_amount_invalid)
                !code.matches(Regex("[A-Z]{3}")) -> currency.error = activity.getString(R.string.settings_currency_code_invalid)
                exchangeRate == null || exchangeRate <= BigDecimal.ZERO -> rate.error = activity.getString(R.string.settings_currency_rate_invalid)
                else -> {
                    preferences.edit {
                        putString("converter_currency", code)
                        putString("converter_rate", rate.text.toString())
                    }
                    val converted = BigDecimal.valueOf(vnd).divide(exchangeRate, 2, RoundingMode.HALF_UP).toPlainString()
                    result.text = activity.getString(R.string.settings_currency_result, VndAmount.format(vnd), converted, code)
                }
            }
        }
    }

    private fun help() = alert(R.string.settings_help_title, R.string.settings_help_body)

    private fun alert(@StringRes title: Int, @StringRes message: Int) {
        activeDialog = AlertDialog.Builder(activity).setTitle(title).setMessage(message)
            .setPositiveButton(R.string.settings_close, null).show()
    }
    fun close() { activeDialog?.dismiss(); activeDialog = null }
}
