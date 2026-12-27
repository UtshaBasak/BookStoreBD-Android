package io.github.utshabasak.bookstorebd.core.datastore

import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import androidx.datastore.preferences.core.emptyPreferences
import androidx.datastore.preferences.core.preferencesOf
import androidx.datastore.preferences.core.stringPreferencesKey
import com.google.common.truth.Truth.assertThat
import io.github.utshabasak.bookstorebd.core.model.SessionUser
import io.github.utshabasak.bookstorebd.core.model.ThemePreference
import io.github.utshabasak.bookstorebd.core.testing.InMemoryPreferences
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.runTest
import org.junit.Assume.assumeFalse
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File

class StoresTest {
    @get:Rule val folder = TemporaryFolder()

    /** Stands in for the keystore: reversible, and visibly not the plain text. */
    private class FakeCipher : SecretCipher {
        override fun encrypt(plain: String) = "sealed:" + plain.reversed()

        override fun decrypt(encoded: String) = encoded.removePrefix("sealed:").takeIf { it != encoded }?.reversed()
    }

    private fun TestScope.sessionStore(cipher: SecretCipher = FakeCipher()): Pair<SessionStore, File> {
        val file = File(folder.root, "session.preferences_pb")
        val store = PreferenceDataStoreFactory.create(scope = backgroundScope) { file }
        return SessionStore(store, cipher) to file
    }

    private fun TestScope.settingsStore() =
        SettingsStore(preferences("settings"), preferences("device"))

    private fun TestScope.preferences(name: String) =
        PreferenceDataStoreFactory.create(scope = backgroundScope) { File(folder.root, "$name.preferences_pb") }

    private val user = SessionUser(id = "u1", username = "nusrat", email = "nusrat@example.com", isAdmin = false)

    @Test
    fun `keeps the user and the refresh token, and never writes the token in the clear`() =
        runTest {
            val (store, file) = sessionStore()

            store.save(user, "refresh-token-value")

            assertThat(store.user.first()).isEqualTo(user)
            assertThat(store.refreshToken()).isEqualTo("refresh-token-value")
            assertThat(file.readBytes().toString(Charsets.ISO_8859_1)).doesNotContain("refresh-token-value")
        }

    @Test
    fun `forgets everything on sign-out`() =
        runTest {
            // Checked in CI on Linux. Skipped on Windows, whose file locking keeps DataStore from replacing an open file.
            assumeFalse(System.getProperty("os.name").orEmpty().startsWith("Windows"))
            val (store, _) = sessionStore()
            store.save(user, "refresh-token-value")

            store.clear()

            assertThat(store.user.first()).isNull()
            assertThat(store.refreshToken()).isNull()
        }

    @Test
    fun `treats a token it can no longer decrypt as no session`() =
        runTest {
            val unreadable =
                object : SecretCipher {
                    override fun encrypt(plain: String) = "sealed"

                    override fun decrypt(encoded: String): String? = null
                }
            val (store, _) = sessionStore(unreadable)
            store.save(user, "refresh-token-value")

            assertThat(store.refreshToken()).isNull()
        }

    @Test
    fun `remembers the theme, following the phone until one is chosen`() =
        runTest {
            val settings = settingsStore()
            assertThat(settings.theme.first()).isEqualTo(ThemePreference.System)

            settings.setTheme(ThemePreference.Dark)

            assertThat(settings.theme.first()).isEqualTo(ThemePreference.Dark)
        }

    @Test
    fun `makes one random installation id and keeps it`() =
        runTest {
            val settings = settingsStore()

            val first = settings.installId()
            val second = settings.installId()

            assertThat(first).matches("[A-Za-z0-9_-]{32}")
            assertThat(second).isEqualTo(first)
        }

    @Test
    fun `the installation's own values stay out of the settings file, which is backed up`() =
        runTest {
            val settings = InMemoryPreferences()
            val store = SettingsStore(settings, InMemoryPreferences())

            store.installId()
            store.setPushToken("push-token")
            store.sawVersion(1100)
            store.setNotificationsAsked()

            assertThat(settings.data.first().asMap()).isEmpty()
        }

    private val fromOlderVersion =
        preferencesOf(
            stringPreferencesKey("theme") to "Dark",
            stringPreferencesKey("install_id") to "old-installation-id",
            stringPreferencesKey("push_token") to "old-push-token",
        )

    @Test
    fun `updating the app moves the installation's own values, and keeps the settings`() =
        runTest {
            val settings = InMemoryPreferences().apply { updateData { fromOlderVersion } }
            val migration = DeviceValuesMigration(settings) { true }

            assertThat(migration.shouldMigrate(emptyPreferences())).isTrue()
            val device = migration.migrate(emptyPreferences())
            migration.cleanUp()

            assertThat(device[stringPreferencesKey("install_id")]).isEqualTo("old-installation-id")
            assertThat(device[stringPreferencesKey("push_token")]).isEqualTo("old-push-token")
            assertThat(settings.data.first()).isEqualTo(preferencesOf(stringPreferencesKey("theme") to "Dark"))
            assertThat(migration.shouldMigrate(device)).isFalse()
        }

    @Test
    fun `a backup restored to a new phone does not bring the old phone's id`() =
        runTest {
            val settings = InMemoryPreferences().apply { updateData { fromOlderVersion } }
            val migration = DeviceValuesMigration(settings) { false }

            val device = migration.migrate(emptyPreferences())
            migration.cleanUp()

            assertThat(device.asMap()).isEmpty()
            assertThat(settings.data.first()).isEqualTo(preferencesOf(stringPreferencesKey("theme") to "Dark"))
        }

    @Test
    fun `remembers the newest version seen, which only rises`() =
        runTest {
            val settings = settingsStore()
            assertThat(settings.newestVersionSeen.first()).isEqualTo(0)
            settings.sawVersion(10300)
            settings.sawVersion(10200)
            assertThat(settings.newestVersionSeen.first()).isEqualTo(10300)
        }
}
