package com.nhom9.quanlychitieu.ui.account

import android.os.Bundle
import android.net.ConnectivityManager
import android.net.Network
import android.net.NetworkCapabilities
import android.view.View
import android.widget.Button
import android.widget.LinearLayout
import android.widget.ProgressBar
import android.widget.ScrollView
import android.widget.TextView
import androidx.annotation.StringRes
import androidx.core.view.isVisible
import com.nhom9.quanlychitieu.R
import com.nhom9.quanlychitieu.data.AccountSession
import com.nhom9.quanlychitieu.data.FinanceSync
import com.nhom9.quanlychitieu.data.TransactionRepository
import com.nhom9.quanlychitieu.data.TransactionSnapshot
import com.nhom9.quanlychitieu.ui.components.SecureActivity
import com.nhom9.quanlychitieu.ui.components.UiChrome

class CloudBackupActivity : SecureActivity() {
    private var observation: AutoCloseable? = null
    private var transactions: TransactionSnapshot? = null
    private lateinit var status: TextView
    private lateinit var pending: TextView
    private lateinit var progress: ProgressBar
    private lateinit var retry: Button
    private val connectivity by lazy { getSystemService(ConnectivityManager::class.java) }
    private var networkCallback: ConnectivityManager.NetworkCallback? = null
    private var hasConnection = false

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        if (!AccountSession.requireLogin(this)) return
        val spacing = (20 * resources.displayMetrics.density).toInt()
        val content = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(spacing, spacing, spacing, spacing)
        }
        val scroll = ScrollView(this).apply {
            id = R.id.cloudBackupRoot
            addView(content)
        }
        setContentView(scroll)
        UiChrome.setup(this, scroll.id)

        fun label(@StringRes label: Int? = null, size: Float = 16f) = TextView(this).apply {
            label?.let { setText(it) }
            textSize = size
            setPadding(0, spacing / 2, 0, spacing / 2)
            content.addView(this)
        }

        content.addView(Button(this).apply {
            setText(R.string.activity_add_transaction_btn_back_contentdescription)
            setOnClickListener { finish() }
        })
        label(R.string.cloud_backup_title, 24f)
        label(R.string.cloud_backup_description)
        status = label(R.string.cloud_backup_sync_loading).apply {
            accessibilityLiveRegion = View.ACCESSIBILITY_LIVE_REGION_POLITE
        }
        pending = label().apply {
            accessibilityLiveRegion = View.ACCESSIBILITY_LIVE_REGION_POLITE
        }
        progress = ProgressBar(this, null, android.R.attr.progressBarStyleHorizontal).apply {
            isIndeterminate = true
            content.addView(this)
        }
        retry = Button(this).apply {
            setText(R.string.cloud_backup_sync_retry)
            setOnClickListener {
                TransactionRepository.get(this@CloudBackupActivity).retrySync()
                FinanceSync.retry()
            }
            content.addView(this)
        }
        render()
        FinanceSync.state.observe(this) { render() }
    }

    override fun onStart() {
        super.onStart()
        if (!::status.isInitialized || isFinishing) return
        observeConnection()
        observation = TransactionRepository.get(this).observe { snapshot ->
            transactions = snapshot
            render()
        }
    }

    override fun onStop() {
        networkCallback?.let { connectivity.unregisterNetworkCallback(it) }
        networkCallback = null
        observation?.close()
        observation = null
        transactions = null
        super.onStop()
    }

    private fun observeConnection() {
        hasConnection = connectivity.getNetworkCapabilities(connectivity.activeNetwork)
            ?.hasCapability(NetworkCapabilities.NET_CAPABILITY_VALIDATED) == true
        val callback = object : ConnectivityManager.NetworkCallback() {
            override fun onCapabilitiesChanged(network: Network, capabilities: NetworkCapabilities) {
                update(capabilities.hasCapability(NetworkCapabilities.NET_CAPABILITY_VALIDATED))
            }

            override fun onLost(network: Network) { update(false) }

            private fun update(online: Boolean) {
                runOnUiThread {
                    if (networkCallback === this) {
                        hasConnection = online
                        render()
                    }
                }
            }
        }
        networkCallback = callback
        connectivity.registerDefaultNetworkCallback(callback)
        render()
    }

    private fun render() {
        val snapshot = transactions
        val finance = FinanceSync.state.value ?: FinanceSync.State()
        val count = (snapshot?.pendingIds?.size ?: 0) + finance.pendingCount
        val failed = finance.failed || snapshot?.syncFailed == true
        val loadFailed = snapshot?.loadFailed == true
        val connected = finance.connected && snapshot?.connected == true
        // Firebase keeps a write pending while offline; it is not actively uploading yet.
        val syncing = hasConnection && !failed && !loadFailed && (finance.syncing || snapshot?.syncing == true)
        val message = when {
            loadFailed -> R.string.cloud_backup_sync_load_failed
            !hasConnection -> R.string.cloud_backup_sync_waiting
            failed -> R.string.cloud_backup_sync_failed
            syncing -> R.string.cloud_backup_sync_active
            count > 0 -> null
            snapshot == null -> R.string.cloud_backup_sync_loading
            !connected -> R.string.cloud_backup_sync_waiting
            else -> R.string.cloud_backup_sync_up_to_date
        }
        status.isVisible = message != null
        message?.let { status.setText(it) }
        pending.isVisible = count > 0
        if (count > 0) {
            pending.text = resources.getQuantityString(R.plurals.cloud_backup_changes_pending, count, count)
        }
        progress.isVisible = syncing
        retry.isVisible = loadFailed || (hasConnection &&
            (failed || (!syncing && snapshot != null && (!connected || count > 0))))
    }
}
