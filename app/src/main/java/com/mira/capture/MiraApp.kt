package com.mira.capture

import com.prismraw.camera.SrEngine

import android.app.Application

class MiraApp : Application() {
    override fun onCreate() {
        super.onCreate()
        SrEngine.init(this)
        MomentKey.init(this)
        JobStore.init(this)
    }
}
