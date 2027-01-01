package com.ocarroeletrico.cabosolto

import android.app.Application
import android.content.res.Configuration
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob

class App : Application() {
    val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    val store by lazy { Store(this) }
    val feed by lazy { Feed(this) }
    val streets by lazy { StreetMap(this) }
    val updates by lazy { Updates(this) }
    val account by lazy { Account(this) }
    val sender by lazy { Sender(this) }
    val planner by lazy { Planner(this) }
    val answerer by lazy { Answerer(this) }

    override fun onCreate() {
        super.onCreate()
        Lang.handOver(this)
        Look.handOver(this)
        Alerts.createChannels(this)
    }

    // The channels' names, in Android's settings, follow the language too.
    override fun onConfigurationChanged(newConfig: Configuration) {
        super.onConfigurationChanged(newConfig)
        Alerts.createChannels(this)
    }
}

val android.content.Context.app: App get() = applicationContext as App
