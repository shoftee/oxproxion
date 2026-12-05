package io.github.stardomains3.oxproxion

import android.app.Application

class MainApplication : Application() {
    override fun onCreate() {
        super.onCreate()
        // Before any activity is created, so the first frame already uses the right theme.
        AppTheme.applySaved(this)
    }
}
