package rocks.myburgh.bokyqr.ui

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import rocks.myburgh.bokyqr.core.HistoryCodec
import rocks.myburgh.bokyqr.scan.BatchScanItem
import rocks.myburgh.bokyqr.scan.ScanViewModel

/**
 * In-memory batch scan review sheet.
 *
 * Protected by [SecureWindow]. Batch items live only in memory for the current session unless the
 * user has opted into local history in Settings. Tapping an item opens it in [ResultSheet].
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun BatchSheet(
    viewModel: ScanViewModel,
    onDismiss: () -> Unit,
) {
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    val sheetProperties = rememberSheetSecureProperties()
    val copy = rememberSecureCopier()
    val items = viewModel.batchItems

    SecureWindow()

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
        properties = sheetProperties,
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 24.dp)
                .padding(bottom = 28.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                Text("Batch scan (${items.size})", style = MaterialTheme.typography.titleMedium)
                if (items.isNotEmpty()) {
                    TextButton(
                        onClick = {
                            viewModel.clearBatch()
                            onDismiss()
                        },
                    ) { Text("Clear") }
                }
            }

            Text(
                "Held in memory for this session only. Tap any item to inspect or open it.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )

            if (items.isNotEmpty()) {
                val allLines = items.asReversed().joinToString("\n") { it.payload }
                val csv = HistoryCodec.formatBatchCsv(
                    items.asReversed().map { it.format.label to it.payload },
                )
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    CopyActionButton(
                        label = "Copy all",
                        clipLabel = "Batch scan lines",
                        text = allLines,
                        copy = copy,
                        outlined = true,
                        modifier = Modifier.weight(1f),
                    )
                    CopyActionButton(
                        label = "Copy CSV",
                        clipLabel = "Batch scan CSV",
                        text = csv,
                        copy = copy,
                        outlined = true,
                        modifier = Modifier.weight(1f),
                    )
                }

                LazyColumn(
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(max = 360.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    items(items = items, key = { it.id }) { item ->
                        BatchRow(
                            item = item,
                            onInspect = {
                                onDismiss()
                                viewModel.inspectPayload(item.payload, item.format)
                            },
                            onRemove = { viewModel.removeBatchItem(item.id) },
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun BatchRow(
    item: BatchScanItem,
    onInspect: () -> Unit,
    onRemove: () -> Unit,
) {
    Surface(
        color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.35f),
        shape = RoundedCornerShape(10.dp),
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onInspect),
    ) {
        Row(
            modifier = Modifier.padding(start = 14.dp, top = 10.dp, bottom = 10.dp, end = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Column(
                modifier = Modifier.weight(1f),
                verticalArrangement = Arrangement.spacedBy(2.dp),
            ) {
                Text(
                    text = item.format.label,
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Text(
                    text = item.payload,
                    fontFamily = FontFamily.Monospace,
                    style = MaterialTheme.typography.bodyMedium,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            IconButton(onClick = onRemove) {
                Icon(Icons.Filled.Close, contentDescription = "Remove item")
            }
        }
    }
}
