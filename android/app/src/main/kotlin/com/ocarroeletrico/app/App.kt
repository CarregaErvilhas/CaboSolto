package com.ocarroeletrico.app

import android.app.Application
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob

class App : Application() {
    val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    val store by lazy { Store(this) }
    val feed by lazy { Feed(this) }

    override fun onCreate() {
        super.onCreate()
        Alerts.createChannels(this)
    }
}

val android.content.Context.app: App get() = applicationContext as App
