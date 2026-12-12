package com.kosd.today

import android.app.Application
import androidx.room.Room
import com.kosd.today.alerts.AlertScheduler
import com.kosd.today.billing.BillingManager
import com.kosd.today.data.Preferences
import com.kosd.today.data.TodayDatabase
import com.kosd.today.data.TodayRepository
import com.kosd.today.data.TimeManagerRepository
import com.kosd.today.wear.WearSync
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

class TodayApplication : Application() {
    val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    val preferences by lazy { Preferences(this) }
    val alerts by lazy { AlertScheduler(this, preferences) }
    val database by lazy { Room.databaseBuilder(this, TodayDatabase::class.java, "today.db")
        .addMigrations(TodayDatabase.MIGRATION_1_2, TodayDatabase.MIGRATION_2_3, TodayDatabase.MIGRATION_3_4, TodayDatabase.MIGRATION_4_5, TodayDatabase.MIGRATION_5_6).build() }
    val repository by lazy { TodayRepository(database, alerts = alerts) }
    val timeManager by lazy { TimeManagerRepository(database) }
    val billing by lazy { BillingManager(this, preferences) }

    override fun onCreate() {
        super.onCreate()
        // Connect billing lazily on first use; entitlement is served from cache meanwhile.
        scope.launch { runCatching { billing.start() } }
        // Keep the watch fed: push on every plan change plus a per-minute tick so the
        // tile's "last synced" freshness marker and countdowns stay accurate.
        scope.launch {
            repository.state.collect { state ->
                runCatching { WearSync.push(this@TodayApplication, state) }
            }
        }
        scope.launch {
            while (true) {
                delay(60_000)
                runCatching { WearSync.push(this@TodayApplication, repository.state.value) }
            }
        }
    }
}
