package io.github.utshabasak.bookstorebd.core.ui.navigation

import androidx.navigation3.runtime.NavKey
import io.github.utshabasak.bookstorebd.core.model.BookType
import io.github.utshabasak.bookstorebd.core.model.CatalogueSort
import io.github.utshabasak.bookstorebd.core.model.SetupItem
import java.net.URLDecoder

/**
 * The screen for a path on the website, as notifications and shared links name
 * them (`/order-tracking/ABC`, `/book/<id>#reviews`, `/filter?search=...`). Null
 * for pages the app does not have, such as the administrators' tools, which then
 * open on the website.
 *
 * A link can come from anywhere, and what it carries is kept with the screens
 * that are open, so each part is cut to more than any name or title needs.
 */
fun routeForSiteLink(link: String): NavKey? {
    val path = link.substringBefore('#').substringBefore('?').trimEnd('/')
    val fragment = link.substringAfter('#', "")
    val query = queryOf(link)
    // Each part decoded, as the website encodes a shop's name: "Boi%20Ghor" is "Boi Ghor".
    val segments = path.split('/').filter { it.isNotEmpty() }.map { decodeSegment(it).take(MAX_PART) }
    return when {
        segments.isEmpty() -> HomeRoute
        segments.size == 2 && segments[0] == "order-tracking" -> OrderRoute(segments[1])
        segments.size == 2 && segments[0] == "book" -> BookRoute(segments[1], reviews = fragment == "reviews")
        segments.size == 2 && segments[0] == "shop" -> ShopRoute(segments[1])
        segments == listOf("buyer", "orders") -> OrdersRoute()
        segments.size == SELLER_ORDER_PARTS && segments[0] == "seller" && segments[1] == "order-tracking" -> SaleRoute(segments[2])
        segments.size > 1 -> null
        else -> singleSegment(segments[0], fragment, query)
    }
}

private fun singleSegment(
    segment: String,
    fragment: String,
    query: Map<String, String>,
): NavKey? =
    when (segment) {
        "profile" if fragment == "invite" -> InviteRoute
        "profile" if fragment == "notification-settings" -> NotificationSettingsRoute
        "update-profile" if fragment == "bkash" -> EditProfileRoute(SetupItem.Bkash.name)
        "filter" -> catalogueFor(query)
        "wanted" -> WantedRoute(ask = query["ask"]?.takeIf { it.isNotBlank() })
        "add-book" -> ListBookRoute(query["title"].orEmpty(), query["author"].orEmpty(), query["isbn"].orEmpty())
        else -> PAGES[segment]
    }

/** The catalogue with the website's search and filters from `/filter?...`. */
private fun catalogueFor(query: Map<String, String>): CatalogueRoute =
    CatalogueRoute(
        search = query["search"].orEmpty(),
        category = query["category"]?.takeIf { it.isNotBlank() },
        dealsOnly = query["deals"] == "1",
        sort = CatalogueSort.entries.firstOrNull { it.apiValue == query["sort"] } ?: CatalogueSort.Relevant,
        type =
            when (query["bookType"]) {
                "new" -> BookType.New
                "old" -> BookType.Old
                else -> null
            },
        inStockOnly = query["inStock"] == "1",
        minPrice = query["minPrice"]?.toIntOrNull()?.takeIf { it >= 0 },
        maxPrice = query["maxPrice"]?.toIntOrNull()?.takeIf { it >= 0 },
    )

/** One part of a path, decoded; a "+" in a path is itself, not a space. */
private fun decodeSegment(segment: String): String =
    runCatching { URLDecoder.decode(segment.replace("+", "%2B"), "UTF-8") }.getOrDefault(segment)

/** A link's query, decoded; the first value wins when a name repeats. */
private fun queryOf(link: String): Map<String, String> =
    link
        .substringBefore('#')
        .substringAfter('?', "")
        .split('&')
        .filter { it.isNotEmpty() }
        .mapNotNull { pair ->
            runCatching {
                URLDecoder.decode(pair.substringBefore('='), "UTF-8") to
                    URLDecoder.decode(pair.substringAfter('=', ""), "UTF-8").take(MAX_PART)
            }.getOrNull()
        }.reversed()
        .toMap()

/** Website pages with an address of one part, and the app's screen for each. */
private val PAGES: Map<String, NavKey> =
    mapOf(
        "buyer-books" to OrdersRoute(booksTab = true),
        "profile" to AccountRoute,
        "update-profile" to EditProfileRoute(),
        "wishlist" to WishlistRoute,
        "cart" to CartRoute,
        "notifications" to NotificationsRoute,
        "chat" to MessagesRoute,
        "seller-books" to MyBooksRoute,
        "seller-orders" to SalesRoute,
        "sign-in" to SignInRoute,
        "sign-up" to SignUpRoute,
    )

/** The longest a shop's name, a title or a search in a link may be. */
private const val MAX_PART = 300

/** `/seller/order-tracking/<number>` */
private const val SELLER_ORDER_PARTS = 3
