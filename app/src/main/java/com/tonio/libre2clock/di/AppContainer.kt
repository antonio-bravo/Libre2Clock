package com.tonio.libre2clock.di

import android.annotation.SuppressLint
import android.content.Context
import com.tonio.libre2clock.data.api.LibreService
import com.tonio.libre2clock.data.local.GlucoseHistoryDatabaseHelper
import com.tonio.libre2clock.data.repository.GlucoseRepositoryImpl
import com.tonio.libre2clock.data.repository.PreferenceManager
import com.tonio.libre2clock.data.repository.SecureCredentialStore
import com.tonio.libre2clock.data.sync.AuthManager
import com.tonio.libre2clock.data.sync.CloudSyncManager
import com.tonio.libre2clock.util.AppUpdateManager
import com.tonio.libre2clock.util.EventLogManager

@SuppressLint("StaticFieldLeak")
object AppContainer {

    @Volatile
    private var preferenceManager: PreferenceManager? = null

    @Volatile
    private var glucoseRepository: GlucoseRepositoryImpl? = null

    @Volatile
    private var authManager: AuthManager? = null

    @Volatile
    private var cloudSyncManager: CloudSyncManager? = null

    @Volatile
    private var eventLogManager: EventLogManager? = null

    @Volatile
    private var historyDbHelper: GlucoseHistoryDatabaseHelper? = null

    @Volatile
    private var appUpdateManager: AppUpdateManager? = null

    fun provideHistoryDbHelper(context: Context): GlucoseHistoryDatabaseHelper {
        val existing = historyDbHelper
        if (existing != null) return existing

        return synchronized(this) {
            val cached = historyDbHelper
            if (cached != null) cached
            else GlucoseHistoryDatabaseHelper(context.applicationContext).also { historyDbHelper = it }
        }
    }

    fun providePreferenceManager(context: Context): PreferenceManager {
        val existing = preferenceManager
        if (existing != null) return existing

        return synchronized(this) {
            val cached = preferenceManager
            if (cached != null) cached
            else PreferenceManager(context.applicationContext).also { preferenceManager = it }
        }
    }

    fun provideAuthManager(context: Context): AuthManager {
        val existing = authManager
        if (existing != null) return existing

        return synchronized(this) {
            val cached = authManager
            if (cached != null) cached
            else AuthManager(context.applicationContext).also { authManager = it }
        }
    }

    fun provideCloudSyncManager(context: Context): CloudSyncManager {
        val existing = cloudSyncManager
        if (existing != null) return existing

        return synchronized(this) {
            val cached = cloudSyncManager
            if (cached != null) {
                cached
            } else {
                val manager = CloudSyncManager(
                    context = context.applicationContext,
                    authManager = provideAuthManager(context),
                    preferenceManager = providePreferenceManager(context)
                )
                cloudSyncManager = manager
                manager
            }
        }
    }

    fun provideEventLogManager(context: Context): EventLogManager {
        val existing = eventLogManager
        if (existing != null) return existing

        return synchronized(this) {
            val cached = eventLogManager
            if (cached != null) cached
            else EventLogManager(context.applicationContext).also { eventLogManager = it }
        }
    }

    fun provideAppUpdateManager(context: Context): AppUpdateManager {
        val existing = appUpdateManager
        if (existing != null) return existing

        return synchronized(this) {
            val cached = appUpdateManager
            if (cached != null) cached
            else AppUpdateManager(context.applicationContext).also { appUpdateManager = it }
        }
    }

    fun provideGlucoseRepository(context: Context): GlucoseRepositoryImpl {
        val existing = glucoseRepository
        if (existing != null) return existing

        return synchronized(this) {
            val cached = glucoseRepository
            if (cached != null) cached
            else {
                val appContext = context.applicationContext
                val prefManager = providePreferenceManager(appContext)
                val credStore = SecureCredentialStore(appContext)
                val logManager = provideEventLogManager(appContext)

                LibreService.configure(prefManager, credStore, logManager)
                com.tonio.libre2clock.data.api.DexcomService.configure(prefManager, credStore, logManager)

                GlucoseRepositoryImpl(
                    context = appContext,
                    preferenceManager = prefManager
                ).also {
                    glucoseRepository = it
                }
            }
        }
    }
}
