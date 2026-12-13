package com.freedpi.proxy

import android.app.Application
import com.freedpi.proxy.work.RefreshScheduler

/**
 * Application entry point. It only registers background work: the tunnel service
 * is started by the user, never by the app process start.
 */
class FreeDpiApp : Application() {

    override fun onCreate() {
        super.onCreate()
        RefreshScheduler.schedule(this)
    }
}
