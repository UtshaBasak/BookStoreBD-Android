package io.github.utshabasak.bookstorebd

import android.app.Application
import android.content.pm.PackageManager
import android.net.Uri
import androidx.core.content.pm.ShortcutManagerCompat
import androidx.test.core.app.ApplicationProvider
import com.google.common.truth.Truth.assertThat
import com.google.common.truth.Truth.assertWithMessage
import io.github.utshabasak.bookstorebd.core.ui.navigation.BookRoute
import io.github.utshabasak.bookstorebd.core.ui.navigation.CatalogueRoute
import io.github.utshabasak.bookstorebd.core.ui.navigation.ShopRoute
import io.github.utshabasak.bookstorebd.core.ui.navigation.routeForSiteLink
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(application = Application::class)
class AppEntryPointsTest {
    private val context = ApplicationProvider.getApplicationContext<Application>()

    @Test
    fun `a link to the website keeps its path, search and fragment`() {
        val uri = Uri.parse("https://${BuildConfig.LINK_HOST}/filter?search=Aparajito%20Bibhutibhushan&deals=1#top")

        assertThat(sitePath(uri)).isEqualTo("/filter?search=Aparajito%20Bibhutibhushan&deals=1#top")
        assertThat(routeForSiteLink(sitePath(uri))).isEqualTo(CatalogueRoute(search = "Aparajito Bibhutibhushan", dealsOnly = true))
        assertThat(sitePath(Uri.parse("https://${BuildConfig.LINK_HOST}"))).isEqualTo("/")
    }

    @Test
    fun `a link's path is decoded once`() {
        fun screen(path: String) = routeForSiteLink(sitePath(Uri.parse("https://${BuildConfig.LINK_HOST}$path")))

        assertThat(screen("/shop/Boi%20Ghor")).isEqualTo(ShopRoute("Boi Ghor"))
        assertThat(screen("/shop/What%3F")).isEqualTo(ShopRoute("What?"))
        assertThat(screen("/shop/50%25%20Off")).isEqualTo(ShopRoute("50% Off"))
        assertThat(screen("/shop/a%2523b")).isEqualTo(ShopRoute("a%23b"))
        assertThat(screen("/book/one%2Ftwo")).isEqualTo(BookRoute("one/two"))
        assertThat(screen("/%61dmin/returns")).isNull()
    }

    @Test
    fun `only the website's own https pages are opened`() {
        val host = BuildConfig.LINK_HOST

        assertThat(websitePage(Uri.parse("https://$host/privacy?from=app#assistant"))).isEqualTo("https://$host/privacy?from=app#assistant")
        assertThat(websitePage(Uri.parse("https://${host.uppercase()}/privacy"))).isEqualTo("https://$host/privacy")
        listOf(
            "https://evil.example/privacy",
            "https://$host.evil.example/privacy",
            "https://$host@evil.example/privacy",
            "https://someone@$host/privacy",
            "https://$host:8443/privacy",
            "https://evil.example\\@$host/privacy",
            "http://$host/privacy",
            "javascript:alert(1)",
            "file:///data/data/${BuildConfig.APPLICATION_ID}/files/datastore/session.preferences_pb",
            "content://media/external/images/1",
            "intent://$host/#Intent;scheme=https;end",
            "//$host/privacy",
        ).forEach { hostile -> assertWithMessage(hostile).that(websitePage(Uri.parse(hostile))).isNull() }
    }

    @Test
    fun `the home-screen shortcuts include scanning only where there is a camera`() {
        shadowOf(context.packageManager).setSystemFeature(PackageManager.FEATURE_CAMERA_ANY, true)
        AppShortcut.publish(context)
        val shortcuts = ShortcutManagerCompat.getDynamicShortcuts(context).sortedBy { it.rank }
        assertThat(shortcuts.map { it.id }).containsExactly("search", "scan", "cart", "orders").inOrder()

        shadowOf(context.packageManager).setSystemFeature(PackageManager.FEATURE_CAMERA_ANY, false)
        AppShortcut.publish(context)
        assertThat(ShortcutManagerCompat.getDynamicShortcuts(context).map { it.id }).doesNotContain("scan")
    }

    @Test
    fun `each shortcut opens its screen`() {
        assertThat(AppShortcut.forId("scan")?.route).isEqualTo(CatalogueRoute(scan = true))
        assertThat(AppShortcut.forId("search")?.route).isEqualTo(CatalogueRoute(focusSearch = true))
        assertThat(AppShortcut.forId("unknown")).isNull()
    }
}
