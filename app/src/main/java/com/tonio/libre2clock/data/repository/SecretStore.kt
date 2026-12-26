package com.tonio.libre2clock.data.repository

import android.annotation.SuppressLint
import android.content.Context
import android.content.SharedPreferences
import android.util.Log
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.edit
import kotlinx.coroutines.channels.awaitClose
import kotlinx.coroutines.channels.trySendBlocking
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.callbackFlow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.emitAll
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

/**
 * Almacén de secretos (tokens, claves de API, contactos SOS).
 *
 * Backend principal: [SecureCredentialStore] (EncryptedSharedPreferences con Android Keystore).
 * Si Keystore no está disponible se usa DataStore como respaldo, para no perder funcionalidad
 * (las alertas SOS dejarían de funcionar si el almacén cifrado falla).
 *
 * La primera lectura de cada clave migra el valor antiguo de DataStore al almacén cifrado y lo
 * borra de DataStore, de modo que los secretos dejan de estar en texto claro.
 */
class SecretStore(private val context: Context) {

    private val encrypted: SharedPreferences? = SecureCredentialStore(context).prefsOrNull()

    private val migrationMutex = Mutex()
    private val migrated = mutableSetOf<String>()

    /** Flujo reactivo del secreto. Incluye la migración inicial desde DataStore. */
    fun flow(key: String, legacy: Preferences.Key<String>, default: String? = null): Flow<String?> = flow {
        if (encrypted == null || !migrate(key, legacy)) {
            emitAll(legacyFlow(legacy, default))
        } else {
            emitAll(encryptedFlow(key, default))
        }
    }

    /** Lectura puntual del secreto. Incluye la migración inicial desde DataStore. */
    suspend fun get(key: String, legacy: Preferences.Key<String>): String? {
        if (encrypted == null || !migrate(key, legacy)) {
            return context.dataStore.data.first()[legacy]
        }
        return encrypted.getString(key, null)
    }

    /** Escribe (o borra con null) el secreto y elimina cualquier resto en DataStore. */
    @SuppressLint("ApplySharedPref")
    suspend fun put(key: String, legacy: Preferences.Key<String>, value: String?) {
        val prefs = encrypted
        if (prefs == null) {
            context.dataStore.edit { legacyPrefs ->
                if (value == null) legacyPrefs.remove(legacy) else legacyPrefs[legacy] = value
            }
            return
        }
        val editor = prefs.edit()
        if (value == null) editor.remove(key) else editor.putString(key, value)
        // commit() a propósito: el valor debe estar persistido antes de borrar la copia de DataStore
        editor.commit()
        if (context.dataStore.data.first().contains(legacy)) {
            context.dataStore.edit { it.remove(legacy) }
        }
    }

    private fun legacyFlow(legacy: Preferences.Key<String>, default: String?): Flow<String?> =
        context.dataStore.data.map { it[legacy] ?: default }.distinctUntilChanged()

    private fun encryptedFlow(key: String, default: String?): Flow<String?> = callbackFlow {
        val prefs = encrypted ?: run {
            close()
            return@callbackFlow
        }
        val listener = SharedPreferences.OnSharedPreferenceChangeListener { _, changedKey ->
            if (changedKey == key) trySendBlocking(prefs.getString(key, default))
        }
        prefs.registerOnSharedPreferenceChangeListener(listener)
        trySend(prefs.getString(key, default))
        awaitClose { prefs.unregisterOnSharedPreferenceChangeListener(listener) }
    }.distinctUntilChanged()

    /**
     * Mueve el valor de DataStore al almacén cifrado una sola vez por clave.
     * Devuelve false si la migración falla (el valor antiguo sigue en DataStore y se usa como respaldo).
     */
    @SuppressLint("ApplySharedPref")
    private suspend fun migrate(key: String, legacy: Preferences.Key<String>): Boolean {
        if (!migrationMutex.withLock { migrated.add(key) }) return true
        return try {
            val legacyValue = context.dataStore.data.first()[legacy]
            if (legacyValue != null) {
                val prefs = encrypted
                if (prefs == null) return false
                if (prefs.getString(key, null) == null) {
                    // commit() a propósito: solo se borra de DataStore si la copia cifrada está persistida
                    prefs.edit().putString(key, legacyValue).commit()
                }
                context.dataStore.edit { it.remove(legacy) }
            }
            true
        } catch (e: Exception) {
            Log.e("SecretStore", "No se pudo migrar el secreto '$key'; se usa DataStore como respaldo", e)
            migrationMutex.withLock { migrated.remove(key) }
            false
        }
    }
}
