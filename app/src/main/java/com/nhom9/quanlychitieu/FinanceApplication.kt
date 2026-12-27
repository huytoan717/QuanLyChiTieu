package com.nhom9.quanlychitieu

import android.app.Activity
import android.app.Application
import android.os.Bundle
import android.os.Build
import android.os.LocaleList
import android.app.LocaleManager
import androidx.core.content.edit
import androidx.core.os.LocaleListCompat
import androidx.appcompat.app.AppCompatDelegate
import com.nhom9.quanlychitieu.data.AppLock
import com.nhom9.quanlychitieu.data.AccountSession
import com.nhom9.quanlychitieu.model.VndAmount

class FinanceApplication : Application(), Application.ActivityLifecycleCallbacks {
    private var visibleActivities = 0

    override fun onCreate() {
        super.onCreate()
        val preferences = getSharedPreferences("appearance", MODE_PRIVATE)
        VndAmount.grouped = preferences.getBoolean(VndAmount.GROUPED_PREFERENCE, true)
        if (!preferences.getBoolean("locale_initialized", false)) {
            if (Build.VERSION.SDK_INT >= 33) {
                val locales = getSystemService(LocaleManager::class.java)
                if (locales.applicationLocales.isEmpty) locales.applicationLocales = LocaleList.forLanguageTags("vi")
            } else AppCompatDelegate.setApplicationLocales(LocaleListCompat.forLanguageTags("vi"))
            preferences.edit { putBoolean("locale_initialized", true) }
        }
        val mode = preferences.getInt("theme", AppCompatDelegate.MODE_NIGHT_YES)
        AppCompatDelegate.setDefaultNightMode(mode)
        registerActivityLifecycleCallbacks(this)
    }

    override fun onActivityStarted(activity: Activity) { visibleActivities++ }
    override fun onActivityStopped(activity: Activity) {
        visibleActivities = (visibleActivities - 1).coerceAtLeast(0)
        if (visibleActivities == 0 && !activity.isChangingConfigurations) {
            AccountSession.onBackground()
            AppLock.lock()
        }
    }
    override fun onActivityCreated(activity: Activity, state: Bundle?) = Unit
    override fun onActivityResumed(activity: Activity) = Unit
    override fun onActivityPaused(activity: Activity) = Unit
    override fun onActivitySaveInstanceState(activity: Activity, state: Bundle) = Unit
    override fun onActivityDestroyed(activity: Activity) = Unit
}
