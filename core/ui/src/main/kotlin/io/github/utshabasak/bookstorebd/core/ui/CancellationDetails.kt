package io.github.utshabasak.bookstorebd.core.ui

import androidx.compose.foundation.layout.Column
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import io.github.utshabasak.bookstorebd.core.model.CancelledBy
import io.github.utshabasak.bookstorebd.core.model.OrderLine

/** Who called a book off, when, and why if they said: the same for its buyer and its seller. */
@Composable
fun CancellationDetails(
    line: OrderLine,
    modifier: Modifier = Modifier,
) {
    val who =
        stringResource(
            when (line.cancelledBy) {
                CancelledBy.Buyer -> R.string.core_ui_cancelled_by_buyer
                CancelledBy.Seller -> R.string.core_ui_cancelled_by_seller
                CancelledBy.Admin -> R.string.core_ui_cancelled_by_shop
                else -> R.string.core_ui_cancelled
            },
        )
    Column(modifier) {
        Text(
            listOf(who, formatDate(line.cancelledAt)).filter { it.isNotBlank() }.joinToString(" · "),
            style = MaterialTheme.typography.labelMedium,
            color = MaterialTheme.colorScheme.error,
        )
        if (line.cancelReason.isNotBlank()) {
            Text(stringResource(R.string.core_ui_cancel_reason, line.cancelReason), style = MaterialTheme.typography.bodySmall)
        }
    }
}
