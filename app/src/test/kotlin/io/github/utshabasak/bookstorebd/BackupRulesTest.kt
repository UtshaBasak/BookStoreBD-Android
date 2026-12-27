package io.github.utshabasak.bookstorebd

import android.app.Application
import androidx.test.core.app.ApplicationProvider
import com.google.common.truth.Truth.assertThat
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.xmlpull.v1.XmlPullParser

@RunWith(RobolectricTestRunner::class)
@Config(application = Application::class)
class BackupRulesTest {
    private val context = ApplicationProvider.getApplicationContext<Application>()

    /** Each rule as "section include path"; a section with no include backs everything up but what it excludes. */
    private fun rules(xml: Int): List<String> =
        buildList {
            val parser = context.resources.getXml(xml)
            var section = ""
            while (parser.next() != XmlPullParser.END_DOCUMENT) {
                if (parser.eventType != XmlPullParser.START_TAG) continue
                when (parser.name) {
                    "include", "exclude" -> add("$section ${parser.name} ${parser.getAttributeValue(null, "path")}")
                    else -> section = parser.name
                }
            }
        }

    private val settings = "datastore/settings.preferences_pb"
    private val language = "androidx.appcompat.app.AppCompatDelegate.application_locales_record_file"

    @Test
    fun `only the settings and the language are backed up or moved to a new phone`() {
        assertThat(rules(R.xml.data_extraction_rules)).containsExactly(
            "cloud-backup include $settings",
            "cloud-backup include $language",
            "device-transfer include $settings",
            "device-transfer include $language",
        )
        assertThat(rules(R.xml.backup_rules)).containsExactly(
            "full-backup-content include $settings",
            "full-backup-content include $language",
        )
    }
}
