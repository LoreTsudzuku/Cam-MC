package com.cammc.app

import android.app.Application

class CamApp : Application() {
    override fun onCreate() {
        super.onCreate()
        Thread { Merger.warmUp() }.start()
    }
}
