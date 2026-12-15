package dev.premtechworks.noticue

import android.app.Application
import dev.premtechworks.noticue.core.di.AppContainer
import dev.premtechworks.noticue.worker.RetentionScheduler

/**
 * Application entry point owning NotiCue's lightweight manual dependency container
 * and scheduling the daily WorkManager retention sweep (SPEC.md F-08).
 */
class NotiCueApplication : Application() {
    lateinit var container: AppContainer
        private set

    override fun onCreate() {
        super.onCreate()
        container = AppContainer(this)
        RetentionScheduler.scheduleDailySweep(this)
    }
}
