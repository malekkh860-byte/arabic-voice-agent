package com.malek.voiceagent

import android.app.Application
import com.malek.voiceagent.core.AppGraph

class App : Application() {
    override fun onCreate() {
        super.onCreate()
        AppGraph.init(this)
    }
}
