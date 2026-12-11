package org.sentrybrowser

import android.app.Application
import org.mozilla.geckoview.GeckoRuntime

class SentryApplication : Application() {
    lateinit var geckoRuntime: GeckoRuntime
        private set

    override fun onCreate() {
        super.onCreate()
        geckoRuntime = GeckoRuntime.create(this)
    }
}
