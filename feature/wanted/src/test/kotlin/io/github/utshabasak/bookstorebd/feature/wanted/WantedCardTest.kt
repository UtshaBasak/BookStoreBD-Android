package io.github.utshabasak.bookstorebd.feature.wanted

import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import io.github.utshabasak.bookstorebd.core.designsystem.theme.BookStoreTheme
import io.github.utshabasak.bookstorebd.core.model.WantedItem
import io.github.utshabasak.bookstorebd.core.model.WantedStatus
import io.mockk.mockk
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

@RunWith(RobolectricTestRunner::class)
class WantedCardTest {
    @get:Rule val compose = createComposeRule()

    private val open =
        WantedItem("w1", "Aparajito", "", "", "", 3, false, WantedStatus.Open, null, null, "2026-11-01T09:00:00Z")

    private fun show(item: WantedItem) =
        compose.setContent { BookStoreTheme { WantedCard(item, override = null, actions = mockk(relaxed = true)) } }

    @Test
    fun `a book still wanted can be joined`() {
        show(open)

        compose.onNodeWithText("I want this too").assertIsDisplayed()
    }

    @Test
    fun `a found book says when, and leaves nothing to join when its listing has gone`() {
        show(open.copy(status = WantedStatus.Found, foundAt = "2026-11-05T09:00:00Z"))

        compose.onNodeWithText("Found on 5 Nov 2026", substring = true).assertIsDisplayed()
        compose.onNodeWithText("I want this too").assertDoesNotExist()
        compose.onNodeWithText("See it").assertDoesNotExist()
    }
}
