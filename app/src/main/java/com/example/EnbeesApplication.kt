package com.example

import android.app.Application
import com.example.player.youtube.InnerTubeXResolver
import com.example.player.youtube.StreamResolver

class EnbeesApplication : Application() {
    override fun onCreate() {
        super.onCreate()
        InnerTubeXResolver.getInstance(this).apply {
            debugLogging = BuildConfig.DEBUG
        }
        StreamResolver.getInstance(this)
    }
}
