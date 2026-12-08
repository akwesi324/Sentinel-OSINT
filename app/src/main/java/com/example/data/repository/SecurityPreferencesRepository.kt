package com.example.data.repository

import android.content.Context
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import com.example.security.CryptoIntegrity
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map

private val Context.securityDataStore by preferencesDataStore(name = "sentinel_security_prefs")

class SecurityPreferencesRepository(private val context: Context) {
    private object Keys {
        val PASSPHRASE_HASH = stringPreferencesKey("workspace_passphrase_pbkdf2")
    }

    val hasPassphraseLock: Flow<Boolean> = context.securityDataStore.data.map { prefs ->
        !prefs[Keys.PASSPHRASE_HASH].isNullOrBlank()
    }

    val storedPassphraseHash: Flow<String?> = context.securityDataStore.data.map { prefs ->
        prefs[Keys.PASSPHRASE_HASH]
    }

    suspend fun setPassphrase(passphrase: String) {
        val hashRecord = CryptoIntegrity.hashPassphrasePbkdf2(passphrase)
        context.securityDataStore.edit { prefs ->
            prefs[Keys.PASSPHRASE_HASH] = hashRecord
        }
    }

    suspend fun clearPassphrase() {
        context.securityDataStore.edit { prefs ->
            prefs.remove(Keys.PASSPHRASE_HASH)
        }
    }
}
