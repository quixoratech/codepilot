package com.codepilot.ai

import android.app.Application
import com.codepilot.ai.di.AppContainer

/**
 * Application entry point. Owns the manual dependency-injection container
 * (no Hilt/Dagger — deliberately lightweight for ARM32 devices).
 */
class CodePilotApplication : Application() {
    lateinit var container: AppContainer
        private set

    override fun onCreate() {
        super.onCreate()
        container = AppContainer(this)
    }
}
