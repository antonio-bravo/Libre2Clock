package com.tonio.libre2clock.service

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import androidx.core.content.ContextCompat
import com.tonio.libre2clock.di.AppContainer
import com.tonio.libre2clock.util.LogLevel
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch

/**
 * Reprograma el sondeo de glucosa y arranca el servicio en primer plano tras
 * un reinicio del dispositivo o una actualización de la app.
 */
class BootReceiver : BroadcastReceiver() {

    companion object {
        private val bootScope = CoroutineScope(Dispatchers.IO + SupervisorJob())
    }

    override fun onReceive(context: Context, intent: Intent) {
        val action = intent.action ?: return
        if (action != Intent.ACTION_BOOT_COMPLETED && action != Intent.ACTION_MY_PACKAGE_REPLACED) {
            return
        }

        val appContext = context.applicationContext
        val pending = goAsync()
        bootScope.launch {
            try {
                val pm = AppContainer.providePreferenceManager(appContext)
                val token = pm.authToken.first()
                val demoMode = pm.isDemoMode.first()
                if (token.isNullOrBlank() && !demoMode) return@launch

                GlucoseForegroundService.scheduleNextPollAlarm(appContext, 15_000L)
                val serviceIntent = Intent(appContext, GlucoseForegroundService::class.java)
                try {
                    ContextCompat.startForegroundService(appContext, serviceIntent)
                } catch (e: Exception) {
                    AppContainer.provideEventLogManager(appContext).log(
                        LogLevel.WARNING,
                        "BootReceiver",
                        "No se pudo arrancar el servicio tras $action; la alarma programada lo reintentará",
                        e.javaClass.simpleName
                    )
                }
            } finally {
                pending.finish()
            }
        }
    }
}
