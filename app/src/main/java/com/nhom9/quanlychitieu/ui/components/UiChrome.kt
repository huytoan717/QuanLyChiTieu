package com.nhom9.quanlychitieu.ui.components

import android.os.Build
import android.content.res.Configuration
import androidx.activity.SystemBarStyle
import androidx.activity.enableEdgeToEdge
import androidx.annotation.IdRes
import androidx.appcompat.app.AppCompatActivity
import androidx.core.content.ContextCompat
import androidx.core.view.ViewCompat
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import com.nhom9.quanlychitieu.R

/** Call once after setContentView; system bars follow the selected app theme. */
object UiChrome {
    fun setup(activity: AppCompatActivity, @IdRes rootId: Int, includeIme: Boolean = false) {
        val surface = ContextCompat.getColor(activity, R.color.bg_main_dark)
        val dark = activity.resources.configuration.uiMode and Configuration.UI_MODE_NIGHT_MASK == Configuration.UI_MODE_NIGHT_YES
        activity.enableEdgeToEdge(
            statusBarStyle = if (dark) SystemBarStyle.dark(surface) else SystemBarStyle.light(surface, surface),
            navigationBarStyle = if (dark) SystemBarStyle.dark(surface) else SystemBarStyle.light(surface, surface)
        )
        WindowCompat.getInsetsController(activity.window, activity.window.decorView).apply {
            isAppearanceLightStatusBars = !dark
            isAppearanceLightNavigationBars = !dark
        }
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            activity.window.isNavigationBarContrastEnforced = false
        }

        val root = activity.findViewById<android.view.View>(rootId)
        val originalLeft = root.paddingLeft
        val originalTop = root.paddingTop
        val originalRight = root.paddingRight
        val originalBottom = root.paddingBottom
        ViewCompat.setOnApplyWindowInsetsListener(root) { view, insets ->
            val safe = insets.getInsets(
                WindowInsetsCompat.Type.systemBars() or WindowInsetsCompat.Type.displayCutout()
            )
            val keyboard = if (includeIme) insets.getInsets(WindowInsetsCompat.Type.ime()).bottom else 0
            view.setPadding(
                originalLeft + safe.left,
                originalTop + safe.top,
                originalRight + safe.right,
                originalBottom + maxOf(safe.bottom, keyboard)
            )
            insets
        }
        ViewCompat.requestApplyInsets(root)
    }
}
