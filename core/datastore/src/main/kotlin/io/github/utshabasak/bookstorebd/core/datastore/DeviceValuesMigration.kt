package io.github.utshabasak.bookstorebd.core.datastore

import androidx.datastore.core.DataMigration
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.edit
import kotlinx.coroutines.flow.first

/**
 * Versions before 0.11.0 kept this installation's own values in the settings
 * file, which is backed up. They move to the device file when the app was
 * updated on the same phone. On a new phone, where the settings came out of a
 * backup, they are another phone's: they are dropped, so the shop sees a new
 * installation and sends its new-device e-mail.
 */
internal class DeviceValuesMigration(
    private val settings: DataStore<Preferences>,
    private val updatedOnThisPhone: () -> Boolean,
) : DataMigration<Preferences> {
    override suspend fun shouldMigrate(currentData: Preferences): Boolean =
        settings.data
            .first()
            .asMap()
            .keys
            .any { it in KEYS }

    override suspend fun migrate(currentData: Preferences): Preferences {
        if (!updatedOnThisPhone()) return currentData
        val old = settings.data.first()
        return currentData.toMutablePreferences().apply {
            old.asMap().forEach { (key, value) ->
                @Suppress("UNCHECKED_CAST")
                if (key in KEYS && key !in this) this[key as Preferences.Key<Any>] = value
            }
        }
    }

    override suspend fun cleanUp() {
        settings.edit { prefs -> KEYS.forEach { prefs.remove(it) } }
    }

    private companion object {
        val KEYS: Set<Preferences.Key<*>> =
            setOf(
                SettingsStore.INSTALL_ID,
                SettingsStore.PUSH_TOKEN,
                SettingsStore.NEWEST_VERSION_SEEN,
                SettingsStore.NOTIFICATIONS_ASKED,
            )
    }
}
