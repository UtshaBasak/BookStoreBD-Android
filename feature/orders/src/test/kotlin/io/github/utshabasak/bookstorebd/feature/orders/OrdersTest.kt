package io.github.utshabasak.bookstorebd.feature.orders

import android.net.Uri
import androidx.compose.ui.test.hasScrollAction
import androidx.compose.ui.test.hasScrollToIndexAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollToNode
import androidx.paging.LoadState
import androidx.paging.LoadStates
import androidx.paging.PagingData
import androidx.paging.compose.collectAsLazyPagingItems
import app.cash.turbine.test
import com.google.common.truth.Truth.assertThat
import io.github.utshabasak.bookstorebd.core.data.image.ImagePreparer
import io.github.utshabasak.bookstorebd.core.data.repository.OrderRepository
import io.github.utshabasak.bookstorebd.core.data.session.UserSession
import io.github.utshabasak.bookstorebd.core.designsystem.theme.BookStoreTheme
import io.github.utshabasak.bookstorebd.core.model.BookType
import io.github.utshabasak.bookstorebd.core.model.ImageUpload
import io.github.utshabasak.bookstorebd.core.model.Order
import io.github.utshabasak.bookstorebd.core.model.OrderDelivery
import io.github.utshabasak.bookstorebd.core.model.OrderLine
import io.github.utshabasak.bookstorebd.core.model.OrderStatus
import io.github.utshabasak.bookstorebd.core.model.Outcome
import io.github.utshabasak.bookstorebd.core.model.ReturnDraft
import io.github.utshabasak.bookstorebd.core.model.ReturnStatus
import io.github.utshabasak.bookstorebd.core.testing.MainDispatcherRule
import io.github.utshabasak.bookstorebd.core.ui.buildReceipt
import io.github.utshabasak.bookstorebd.core.ui.navigation.ReturnRoute
import io.mockk.coEvery
import io.mockk.coVerify
import io.mockk.every
import io.mockk.mockk
import io.mockk.slot
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.test.runTest
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import java.util.Locale

@RunWith(RobolectricTestRunner::class)
@Config(qualifiers = "w411dp-h891dp")
class OrdersTest {
    @get:Rule val main = MainDispatcherRule()

    @get:Rule val compose = createComposeRule()

    private fun line(
        id: String,
        status: OrderStatus,
        returnableUntil: String? = null,
    ) = OrderLine(
        id = id,
        orderNumber = "ORDER00000000001",
        status = status,
        bookId = "b-$id",
        title = "Book $id",
        author = "Author",
        condition = null,
        type = BookType.New,
        price = 300.0,
        listPrice = 300.0,
        quantity = 1,
        sellerEmail = "s@example.com",
        createdAt = "2026-10-01T10:00:00Z",
        deliveredAt = null,
        cancelledAt = null,
        cancelledBy = null,
        cancelReason = "",
        returnStatus = null,
        returnableUntil = returnableUntil,
    )

    private fun order(
        status: OrderStatus,
        lines: List<OrderLine>,
        canCancel: Boolean = false,
    ) = Order(
        orderNumber = "ORDER00000000001",
        status = status,
        placedAt = "2026-10-01T10:00:00Z",
        lines = lines,
        booksTotal = 300.0,
        shipping = 70.0,
        discount = 0.0,
        total = 370.0,
        promo = null,
        delivery = OrderDelivery("Nusrat", "01712345678", "Dhaka", "Dhaka", "12 Road", "", "Cash on Delivery"),
        canCancel = canCancel,
    )

    @Test
    fun `cancelling reports the server's answer`() =
        runTest {
            val orders =
                mockk<OrderRepository>(relaxed = true) {
                    every { order("ORDER00000000001") } returns MutableStateFlow(null)
                    coEvery { cancel("ORDER00000000001", "Changed my mind") } returns Outcome.Success("Order cancelled")
                }
            val vm = OrderViewModel("ORDER00000000001", orders)

            vm.eventFlow.test {
                vm.cancel("Changed my mind")
                assertThat(awaitItem()).isEqualTo(OrderEvent.Cancelled("Order cancelled"))
            }
            coVerify { orders.refreshOrder("ORDER00000000001") }
        }

    @Test
    fun `a return needs a description, a bKash number and a photo, and sends them`() =
        runTest {
            val draft = slot<ReturnDraft>()
            val orders =
                mockk<OrderRepository>(relaxed = true) {
                    coEvery { requestReturn(capture(draft)) } returns
                        Outcome.Success("Return requested")
                }
            val images =
                mockk<ImagePreparer> { coEvery { prepare(any(), any()) } returns ImageUpload(byteArrayOf(1), "image/jpeg", "p.jpg") }
            val vm = ReturnViewModel(ReturnRoute("ORDER00000000001", listOf("l1", "l2"), listOf("A", "B")), orders, images)

            vm.send()
            assertThat(vm.uiState.value.problems).containsExactly(ReturnProblem.Description, ReturnProblem.Bkash, ReturnProblem.Photos)

            vm.setDescription("Water damage on the cover")
            vm.setBkash("+880 1712-345678")
            vm.addPhotos(listOf(Uri.parse("content://photos/1")))
            vm.eventFlow.test {
                vm.send()
                assertThat(awaitItem()).isEqualTo(ReturnEvent.Sent("Return requested"))
            }
            assertThat(draft.captured.lineIds).containsExactly("l1", "l2")
            assertThat(draft.captured.refundBkash).isEqualTo("01712345678")
            assertThat(draft.captured.photos).hasSize(1)
        }

    @Test
    fun `the tracking page shows the steps, and offers cancelling and returning only when allowed`() {
        val shipped = order(OrderStatus.Confirmed, listOf(line("a", OrderStatus.Confirmed)), canCancel = true)
        compose.setContent {
            BookStoreTheme {
                OrderScreen("ORDER00000000001", OrderUiState(order = shipped), OrderActions({}, {}, {}, {}, { _, _ -> }, {}, {}))
            }
        }

        compose.onNodeWithContentDescription("Status: Order confirmed").assertExists()
        compose.onNode(hasScrollAction()).performScrollToNode(hasText("Cancel this order"))
        compose.onNodeWithText("Cancel this order").assertExists()
        compose.onNodeWithText("Return a book").assertDoesNotExist()
    }

    @Test
    fun `a delivered order inside the return window offers a return`() {
        val delivered = order(OrderStatus.Delivered, listOf(line("a", OrderStatus.Delivered, returnableUntil = "2026-10-20T00:00:00Z")))
        compose.setContent {
            BookStoreTheme {
                OrderScreen("ORDER00000000001", OrderUiState(order = delivered), OrderActions({}, {}, {}, {}, { _, _ -> }, {}, {}))
            }
        }

        compose.onNode(hasScrollAction()).performScrollToNode(hasText("Return a book"))
        compose.onNodeWithText("Return a book").assertExists()
        compose.onNodeWithText("Cancel this order").assertDoesNotExist()
    }

    @Test
    fun `the receipt lists every book, strikes out cancelled ones, and says what is paid`() {
        val cancelled = line("b", OrderStatus.Cancelled)
        val placed = order(OrderStatus.Confirmed, listOf(line("a", OrderStatus.Confirmed), cancelled))
        val resources = RuntimeEnvironment.getApplication().resources

        val receipt = buildReceipt(placed, resources, Locale.UK, "11 Oct 2026", resources.getString(statusRes(placed.status)))

        assertThat(receipt.orderNumber).isEqualTo("#ORDER00000000001")
        assertThat(receipt.lines.map { it.cancelled }).containsExactly(false, true).inOrder()
        assertThat(receipt.lines[1].detail).isEqualTo("Author · cancelled")
        assertThat(receipt.totals.last()).isEqualTo("To pay on delivery" to "৳370")
        assertThat(receipt.deliveryFacts).contains("Address" to "12 Road, Dhaka, Dhaka")
        assertThat(receipt.footer.last()).endsWith("Downloaded 11 Oct 2026")
    }

    @Test
    fun `the list can cancel an order, and says what the server answered`() =
        runTest {
            val orders =
                mockk<OrderRepository>(relaxed = true) {
                    coEvery { cancel("ORDER00000000001", "") } returns Outcome.Success("Order cancelled")
                }
            val vm = OrdersViewModel(orders, mockk<UserSession> { every { user } returns flowOf(null) })

            vm.eventFlow.test {
                vm.cancel("ORDER00000000001", "")
                assertThat(awaitItem()).isEqualTo(OrdersEvent.Cancelled("Order cancelled"))
            }
            assertThat(vm.uiState.value.cancelling).isNull()
        }

    @Test
    fun `an order card offers what the website's list does, cancel while confirmed and return once delivered`() {
        // Cancel is offered as the server's rule says, for the whole order.
        val confirmed = order(OrderStatus.Confirmed, listOf(line("a", OrderStatus.Confirmed)), canCancel = true)
        val delivered =
            order(
                OrderStatus.Delivered,
                listOf(
                    line("b", OrderStatus.Delivered, returnableUntil = "2026-10-20T00:00:00Z"),
                    line("c", OrderStatus.Delivered, returnableUntil = "2026-10-20T00:00:00Z"),
                ),
            ).copy(orderNumber = "ORDER00000000002")
        var returning: List<OrderLine>? = null
        val done = LoadState.NotLoading(endOfPaginationReached = true)
        val pages = flowOf(PagingData.from(listOf(confirmed, delivered), LoadStates(done, done, done)))
        compose.setContent {
            BookStoreTheme {
                OrdersScreen(
                    state = OrdersUiState(),
                    orders = pages.collectAsLazyPagingItems(),
                    books = flowOf(PagingData.empty<BoughtBook>(LoadStates(done, done, done))).collectAsLazyPagingItems(),
                    initialBooksTab = false,
                    actions =
                        OrdersActions(
                            {},
                            {},
                            {},
                            {},
                            {},
                            {},
                            {},
                            {},
                            {},
                            onReturnLines = { _, lines -> returning = lines },
                        ),
                )
            }
        }

        compose.waitUntil { compose.onAllNodes(hasText("Cancel this order")).fetchSemanticsNodes().isNotEmpty() }
        compose.onNodeWithText("Cancel this order").assertExists()
        compose.onAllNodes(hasScrollToIndexAction())[1].performScrollToNode(hasText("Return the whole order"))
        compose.onNodeWithText("Return the whole order").performClick()
        assertThat(returning?.map { it.id }).containsExactly("b", "c")
    }

    @Test
    fun `an order the server says cannot be cancelled offers no cancel, though a search showed only its confirmed book`() {
        val partly = order(OrderStatus.Confirmed, listOf(line("a", OrderStatus.Confirmed)), canCancel = false)
        val done = LoadState.NotLoading(endOfPaginationReached = true)
        val pages = flowOf(PagingData.from(listOf(partly), LoadStates(done, done, done)))
        compose.setContent {
            BookStoreTheme {
                OrdersScreen(
                    state = OrdersUiState(),
                    orders = pages.collectAsLazyPagingItems(),
                    books = flowOf(PagingData.empty<BoughtBook>(LoadStates(done, done, done))).collectAsLazyPagingItems(),
                    initialBooksTab = false,
                    actions = OrdersActions({}, {}, {}, {}, {}, {}, {}, {}, {}),
                )
            }
        }

        compose.waitUntil { compose.onAllNodes(hasText(partly.orderNumber)).fetchSemanticsNodes().isNotEmpty() }
        compose.onNodeWithText("Cancel this order").assertDoesNotExist()
    }

    @Test
    fun `free delivery says Free, and a second-hand copy with no condition given says just that`() {
        val old = line("a", OrderStatus.Delivered).copy(type = BookType.Old, condition = null)
        compose.setContent {
            BookStoreTheme {
                OrderScreen(
                    "ORDER00000000001",
                    OrderUiState(order = order(OrderStatus.Delivered, listOf(old)).copy(shipping = 0.0, total = 300.0)),
                    OrderActions({}, {}, {}, {}, { _, _ -> }, {}, {}),
                )
            }
        }

        compose.onNodeWithText("Second-hand").assertExists()
        compose.onNode(hasScrollAction()).performScrollToNode(hasText("Free"))
        compose.onNodeWithText("Free").assertExists()
        compose.onNodeWithText("৳0").assertDoesNotExist()
    }

    @Test
    fun `the receipt marks a book that came back`() {
        val back = line("b", OrderStatus.Delivered).copy(returnStatus = ReturnStatus.Approved)
        val resources = RuntimeEnvironment.getApplication().resources
        val receipt =
            buildReceipt(order(OrderStatus.Delivered, listOf(back)), resources, Locale.UK, "11 Oct 2026", "Delivered")

        assertThat(receipt.lines.single().detail).isEqualTo("Author · returned")
    }

    @Test
    fun `a return form counts what is left of the 2000 characters`() {
        val orders = mockk<OrderRepository>(relaxed = true)
        val images = mockk<ImagePreparer>(relaxed = true)
        val vm = ReturnViewModel(ReturnRoute("ORDER00000000001", listOf("l1"), listOf("A")), orders, images)

        vm.setDescription("x".repeat(2500))

        assertThat(vm.uiState.value.description).hasLength(ReturnViewModel.DESCRIPTION_LIMIT)
    }

    @Test
    fun `the return form carries the first day the books' returns end`() {
        val lines =
            listOf(
                line("a", OrderStatus.Delivered, returnableUntil = "2026-11-12T10:00:00Z"),
                line("b", OrderStatus.Delivered, returnableUntil = "2026-11-10T10:00:00Z"),
            )

        val route = returnOf("ORDER00000000001", lines)
        val vm = ReturnViewModel(route, mockk(relaxed = true), mockk(relaxed = true))

        assertThat(route.lineIds).containsExactly("a", "b").inOrder()
        assertThat(vm.uiState.value.until).isEqualTo("2026-11-10T10:00:00Z")
    }

    @Test
    fun `a refund number typed on a Bangla keyboard is sent as the shop reads it`() =
        runTest {
            val draft = slot<ReturnDraft>()
            val orders = mockk<OrderRepository>(relaxed = true) { coEvery { requestReturn(capture(draft)) } returns Outcome.Success("ok") }
            val images =
                mockk<ImagePreparer> { coEvery { prepare(any(), any()) } returns ImageUpload(byteArrayOf(1), "image/jpeg", "p.jpg") }
            val vm = ReturnViewModel(ReturnRoute("ORDER00000000001", listOf("l1"), listOf("A")), orders, images)
            vm.setDescription("Torn pages")
            vm.setBkash("০১৭১২৩৪৫৬৭৮")
            vm.addPhotos(listOf(Uri.parse("content://photos/1")))

            vm.send()

            assertThat(vm.uiState.value.problems).isEmpty()
            assertThat(draft.captured.refundBkash).isEqualTo("01712345678")
        }

    @Test
    fun `each book on the order page says what it is and who sells it`() {
        val old = line("a", OrderStatus.Confirmed).copy(type = BookType.Old, condition = "good")
        compose.setContent {
            BookStoreTheme {
                OrderScreen(
                    "ORDER00000000001",
                    OrderUiState(order = order(OrderStatus.Confirmed, listOf(old))),
                    OrderActions({
                    }, {}, {}, {}, { _, _ -> }, {}, {}),
                )
            }
        }

        compose.onNodeWithText("Second-hand, Good").assertExists()
        compose.onNodeWithText("Seller: s@example.com").assertExists()
    }
}
