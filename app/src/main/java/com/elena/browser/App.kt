package com.elena.browser

import android.app.Application
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch

class App : Application() {
    companion object {
        lateinit var instance: App
    }

    val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)

    override fun onCreate() {
        super.onCreate()
        instance = this
        Prefs.init(this)
        val old = Thread.getDefaultUncaughtExceptionHandler()
        Thread.setDefaultUncaughtExceptionHandler { t, e ->
            AppLog.add("CRASH", "${t.name}: " + android.util.Log.getStackTraceString(e))
            old?.uncaughtException(t, e)
        }
        AppLog.add("app", "started ${BuildConfig.VERSION_NAME}")
        Store.init(this)
        Downloads.init(this)
        Notif.init(this)
        Engine.init(this)
        scope.launch(Dispatchers.IO) { YtCore.init(this@App) }
        android.os.Handler(mainLooper).post { AppProxy.apply() }
        Vpn.autoStart(this)
    }
}

val appScope get() = App.instance.scope
