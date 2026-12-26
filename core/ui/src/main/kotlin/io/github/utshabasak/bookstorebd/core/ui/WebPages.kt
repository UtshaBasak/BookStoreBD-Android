package io.github.utshabasak.bookstorebd.core.ui

import android.content.Context
import android.content.Intent
import androidx.browser.customtabs.CustomTabsClient
import androidx.browser.customtabs.CustomTabsIntent
import androidx.core.net.toUri

/**
 * Opens a web page in a Custom Tab: the browser, styled for the app, with the
 * person's own cookies.
 *
 * The app opens the shop's links itself (App Links), so a page of the website
 * handed to the browser is sent to the browser by name; otherwise Android would
 * give it straight back to the app.
 */
fun openInBrowser(
    context: Context,
    url: String,
) {
    if (url.isBlank()) return
    val tab = CustomTabsIntent.Builder().setShowTitle(true).build()
    val browser = CustomTabsClient.getPackageName(context, null)
    if (browser != null) {
        tab.intent.setPackage(browser)
    } else {
        // No browser with Custom Tabs: the phone's default browser, chosen by its category.
        tab.intent.selector = Intent.makeMainSelectorActivity(Intent.ACTION_MAIN, Intent.CATEGORY_APP_BROWSER)
    }
    val _ = runCatching { tab.launchUrl(context, url.toUri()) }
}

/**
 * Opens a page of the website by its path, as notifications and the assistant
 * name them. Anything that is not a path on the site is ignored.
 */
fun openSitePage(
    context: Context,
    site: String,
    path: String,
) {
    sitePageUrl(site, path)?.let { openInBrowser(context, it) }
}

/**
 * The address of [path] on [site], or null when it is not a path there. Joined
 * without the check, "@evil.example" or ".evil.example" would turn the site's
 * own address into another one's.
 */
fun sitePageUrl(
    site: String,
    path: String,
): String? = if (site.isBlank() || !path.startsWith("/") || path.startsWith("//")) null else site.trimEnd('/') + path
