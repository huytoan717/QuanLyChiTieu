package com.nhom9.quanlychitieu.ui.account

import android.content.Intent
import android.content.pm.ApplicationInfo
import android.os.Bundle
import android.view.View
import android.widget.LinearLayout
import android.widget.TextView
import android.widget.Toast
import androidx.appcompat.app.AlertDialog
import androidx.appcompat.app.AppCompatActivity
import com.nhom9.quanlychitieu.ui.components.SecureActivity
import androidx.activity.viewModels
import com.nhom9.quanlychitieu.data.TransactionExport
import androidx.core.view.ViewCompat
import androidx.core.view.isVisible
import com.nhom9.quanlychitieu.R
import com.nhom9.quanlychitieu.data.AccountSession
import com.nhom9.quanlychitieu.data.AuthRepository
import com.nhom9.quanlychitieu.data.TransactionRepository
import com.nhom9.quanlychitieu.data.TransactionSnapshot
import com.nhom9.quanlychitieu.model.VndAmount
import com.nhom9.quanlychitieu.model.WalletBalance
import com.nhom9.quanlychitieu.ui.components.BottomNavHelper
import com.nhom9.quanlychitieu.ui.components.UiChrome
import com.nhom9.quanlychitieu.ui.wallet.EditWalletActivity
import com.nhom9.quanlychitieu.ui.wallet.WalletActivity
import com.nhom9.quanlychitieu.ui.wallet.showWalletRows

class AccountActivity : SecureActivity() {
    private var observation: AutoCloseable? = null
    private var openingWalletScreen = false
    private var logoutDialog: AlertDialog? = null
    private var seedDialog: AlertDialog? = null
    private var seedingSamples = false
    private val profileModel: ProfileViewModel by viewModels()
    private lateinit var settings: AccountSettings

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        if (!AccountSession.requireLogin(this)) return
        setContentView(R.layout.activity_account)
        UiChrome.setup(this, R.id.main_account)
        BottomNavHelper.setup(this, selectedTabIndex = 3)
        ViewCompat.setAccessibilityHeading(findViewById(R.id.txtAccountWalletHeading), true)

        setupClickListeners()
        settings = AccountSettings(this, profileModel)
        settings.setup()
        profileModel.message.observe(this) { message ->
            if (message != null) {
                Toast.makeText(this, message, Toast.LENGTH_LONG).show()
                profileModel.message.value = null
                renderProfile()
            }
        }
        profileModel.busy.observe(this) { busy ->
            findViewById<View>(R.id.btnEditProfile).isEnabled = !busy
            findViewById<View>(R.id.btnChangePassword).isEnabled = !busy
        }
    }

    private fun setupClickListeners() {
        findViewById<View>(R.id.btnLogout).setOnClickListener { confirmLogout() }

        findViewById<android.view.View>(R.id.btnExportData)?.setOnClickListener {
            TransactionExport.start(this)
        }

        findViewById<android.view.View>(R.id.btnCloudSync)?.setOnClickListener {
            startActivity(Intent(this, CloudBackupActivity::class.java))
        }

        findViewById<View>(R.id.btnAddWallet).setOnClickListener {
            openWalletScreen(EditWalletActivity::class.java)
        }
        findViewById<View>(R.id.btnManageWallets).setOnClickListener {
            openWalletScreen(WalletActivity::class.java)
        }

        val isDebuggable = (applicationInfo.flags and ApplicationInfo.FLAG_DEBUGGABLE) != 0
        if (isDebuggable) {
            findViewById<View>(R.id.debugSampleDivider)?.isVisible = true
            findViewById<View>(R.id.btnSeedSampleData)?.apply {
                isVisible = true
                setOnClickListener { confirmSeedDebugSamples() }
            }
        }
    }

    override fun onStart() {
        super.onStart()
        if (isFinishing || !AccountSession.requireLogin(this)) return
        observation = TransactionRepository.get(this).observe(::renderWallets)
    }

    override fun onResume() {
        super.onResume()
        if (isFinishing || !AccountSession.requireLogin(this)) return
        openingWalletScreen = false
        renderProfile()
        BottomNavHelper.setup(this, selectedTabIndex = 3)
    }

    override fun onStop() {
        observation?.close()
        observation = null
        super.onStop()
    }

    override fun onDestroy() {
        if (::settings.isInitialized) settings.close()
        logoutDialog?.dismiss()
        seedDialog?.dismiss()
        super.onDestroy()
    }

    private fun renderProfile() {
        val user = AuthRepository.currentUser()
        findViewById<TextView>(R.id.txtAccountName).text =
            user?.displayName?.takeIf { it.isNotBlank() }
                ?: getString(R.string.layout_account_header_2_text)
        findViewById<TextView>(R.id.txtAccountEmail).apply {
            text = user?.email.orEmpty()
            isVisible = text.isNotBlank()
        }
    }

    private fun confirmLogout() {
        if (logoutDialog?.isShowing == true) return
        logoutDialog = AlertDialog.Builder(this)
            .setTitle(R.string.ui_logout)
            .setMessage(R.string.auth_logout_confirmation)
            .setNegativeButton(R.string.auth_logout_cancel, null)
            .setPositiveButton(R.string.ui_logout) { _, _ ->
                AuthRepository.logout(this)
                AccountSession.requireLogin(this)
            }
            .show()
    }

    private fun confirmSeedDebugSamples() {
        if (seedingSamples || seedDialog?.isShowing == true) return
        seedDialog = AlertDialog.Builder(this)
            .setTitle(R.string.debug_seed_confirm_title)
            .setMessage(R.string.debug_seed_confirm_message)
            .setNegativeButton(R.string.transaction_cancel, null)
            .setPositiveButton(R.string.debug_seed_confirm_positive) { _, _ -> seedDebugSamples() }
            .setOnDismissListener { seedDialog = null }
            .show()
    }

    private fun seedDebugSamples() {
        val button = findViewById<View>(R.id.btnSeedSampleData)
        seedingSamples = true
        button?.isEnabled = false
        TransactionRepository.get(this).seedDebugSamples { result ->
            if (isFinishing || isDestroyed) return@seedDebugSamples
            seedingSamples = false
            button?.isEnabled = true
            val message = result.fold(
                onSuccess = { added ->
                    if (added > 0) getString(R.string.debug_seed_added, added)
                    else getString(R.string.debug_seed_already_present)
                },
                onFailure = { it.message ?: getString(R.string.debug_seed_failed) }
            )
            Toast.makeText(this, message, Toast.LENGTH_LONG).show()
        }
    }

    private fun renderWallets(snapshot: TransactionSnapshot) {
        val wallets = if (snapshot.loadFailed) emptyList() else snapshot.wallets
        val status = when {
            snapshot.loadFailed -> R.string.wallet_load_failed
            wallets.isEmpty() -> R.string.wallet_empty
            else -> null
        }
        findViewById<TextView>(R.id.txtAccountWalletStatus).apply {
            isVisible = status != null
            status?.let { setText(it) }
        }
        findViewById<TextView>(R.id.txtWalletTotal).text = if (snapshot.loadFailed) {
            getString(R.string.wallet_total_unavailable)
        } else {
            getString(R.string.ui_transaction_amount_transfer, VndAmount.format(WalletBalance.total(wallets)))
        }
        findViewById<View>(R.id.btnAddWallet).apply {
            isEnabled = !snapshot.loadFailed
            alpha = if (isEnabled) 1f else 0.54f
        }
        findViewById<LinearLayout>(R.id.accountWalletList).apply {
            isVisible = wallets.isNotEmpty()
            showWalletRows(this, wallets)
        }
    }

    private fun openWalletScreen(activity: Class<out AppCompatActivity>) {
        if (openingWalletScreen) return
        openingWalletScreen = true
        startActivity(Intent(this, activity))
    }
}
