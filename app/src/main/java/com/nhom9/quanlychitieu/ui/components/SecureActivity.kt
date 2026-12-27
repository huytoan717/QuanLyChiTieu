package com.nhom9.quanlychitieu.ui.components

import android.content.Intent
import android.view.View
import android.view.WindowManager
import androidx.appcompat.app.AppCompatActivity
import com.nhom9.quanlychitieu.data.AppLock
import com.nhom9.quanlychitieu.data.AccountSession
import com.nhom9.quanlychitieu.ui.account.UnlockActivity

/** Chặn truy cập các màn hình tài chính khi app đang khóa. */
open class SecureActivity : AppCompatActivity() {
    override fun onResume() {
        super.onResume()
        if (isFinishing || !AccountSession.requireLogin(this)) return
        if (AppLock.enabled(this)) window.addFlags(WindowManager.LayoutParams.FLAG_SECURE)
        else window.clearFlags(WindowManager.LayoutParams.FLAG_SECURE)
        if (AppLock.needsUnlock(this)) {
            window.decorView.visibility = View.INVISIBLE
            startActivity(Intent(this, UnlockActivity::class.java))
        } else window.decorView.visibility = View.VISIBLE
    }

    override fun onPause() {
        if (AppLock.enabled(this)) {
            window.addFlags(WindowManager.LayoutParams.FLAG_SECURE)
            window.decorView.visibility = View.INVISIBLE
        }
        super.onPause()
    }
}
