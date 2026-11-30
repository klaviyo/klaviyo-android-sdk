package com.klaviyo.sample

import android.content.Context
import android.content.Intent
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.viewModels
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.systemBarsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.Button
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalLifecycleOwner
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import com.klaviyo.inbox.InboxArchiveFilter
import com.klaviyo.inbox.InboxMessage
import com.klaviyo.inbox.InboxReadFilter
import com.klaviyo.inbox.InboxStateChange
import com.klaviyo.sample.ui.theme.KlaviyoAndroidSdkTheme
import java.text.DateFormat
import java.util.Date

/**
 * SETUP NOTE: A Mobile Inbox validation screen, opened from the "Mobile Inbox" section of the main
 * screen. It is a developer tool for exercising the SDK's Inbox API, not a customer inbox UI.
 *
 * Mobile Inbox is opt-in by dependency: the `inbox` module is added to this app's build file and
 * nothing else is needed to start capturing pushes. Your own inbox UI decides how to render
 * messages and where a tap goes. See the main README's "Mobile Inbox" section.
 */
class InboxActivity : ComponentActivity() {

    private val viewModel: InboxViewModel by viewModels()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContent {
            KlaviyoAndroidSdkTheme {
                Surface(modifier = Modifier.fillMaxSize()) {
                    InboxScreen(viewModel, onBack = { finish() })
                }
            }
        }
    }

    companion object {
        fun intent(context: Context) = Intent(context, InboxActivity::class.java)
    }
}

@Composable
private fun InboxScreen(viewModel: InboxViewModel, onBack: () -> Unit) {
    val state by viewModel.state.collectAsState()

    // Pushes are captured while the app is in the background, so read again on return
    val lifecycleOwner = LocalLifecycleOwner.current
    DisposableEffect(lifecycleOwner) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) viewModel.reload()
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }

    LazyColumn(
        modifier = Modifier
            .fillMaxSize()
            .systemBarsPadding()
            .semantics { testTag = InboxTestTags.SCREEN },
        contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        item {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Text("Mobile Inbox", style = MaterialTheme.typography.headlineSmall)
                TextButton(onClick = onBack) { Text("Back") }
            }
            Text(
                text = "Unread: ${state.unreadCount ?: "-"}",
                modifier = Modifier.semantics { testTag = InboxTestTags.UNREAD_BADGE }
            )
            Text(
                text = "${state.pages.sumOf { it.size }} message(s) on ${state.pages.size} page(s)",
                modifier = Modifier.semantics { testTag = InboxTestTags.SUMMARY }
            )
            Text(
                text = "Change signals: ${state.changeSignals}",
                style = MaterialTheme.typography.bodySmall,
                modifier = Modifier.semantics { testTag = InboxTestTags.CHANGE_SIGNAL_COUNT }
            )
            state.error?.let {
                Text(
                    text = it,
                    color = MaterialTheme.colorScheme.error,
                    modifier = Modifier.semantics { testTag = InboxTestTags.ERROR }
                )
            }
            state.notice?.let {
                Text(
                    text = it,
                    modifier = Modifier.semantics { testTag = InboxTestTags.STATE_NOTICE }
                )
            }
        }

        item {
            FilterRow("Read", InboxReadFilter.entries, state.readFilter, InboxTestTags::readFilter) {
                viewModel.setReadFilter(it)
            }
            FilterRow(
                "Archive",
                InboxArchiveFilter.entries,
                state.archiveFilter,
                InboxTestTags::archiveFilter
            ) { viewModel.setArchiveFilter(it) }
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text("Page size")
                TextButton(
                    onClick = { viewModel.setPageSize(state.pageSize - 1) },
                    modifier = Modifier.semantics { testTag = InboxTestTags.PAGE_SIZE_DECREASE }
                ) { Text("-") }
                Text(
                    text = "${state.pageSize}",
                    modifier = Modifier.semantics { testTag = InboxTestTags.PAGE_SIZE_VALUE }
                )
                TextButton(
                    onClick = { viewModel.setPageSize(state.pageSize + 1) },
                    modifier = Modifier.semantics { testTag = InboxTestTags.PAGE_SIZE_INCREASE }
                ) { Text("+") }
                TextButton(onClick = { viewModel.reload(refreshing = true) }) { Text("Refresh") }
            }
        }

        item {
            Text("Bulk actions", style = MaterialTheme.typography.titleSmall)
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedButton(
                    onClick = viewModel::archiveAll,
                    modifier = Modifier.semantics { testTag = InboxTestTags.BTN_ARCHIVE_ALL }
                ) { Text("Archive all") }
                OutlinedButton(
                    onClick = viewModel::markAllRead,
                    modifier = Modifier.semantics { testTag = InboxTestTags.BTN_MARK_ALL_READ }
                ) { Text("Read all") }
            }
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedButton(
                    onClick = viewModel::unarchiveAll,
                    modifier = Modifier.semantics { testTag = InboxTestTags.BTN_UNARCHIVE_ALL }
                ) { Text("Unarchive all") }
                OutlinedButton(
                    onClick = viewModel::clearAll,
                    modifier = Modifier.semantics { testTag = InboxTestTags.BTN_CLEAR_ALL }
                ) { Text("Clear all") }
            }
            HorizontalDivider(Modifier.padding(vertical = 8.dp))
        }

        if (state.pages.all { it.isEmpty() } && state.error == null) {
            item {
                Text(
                    text = "No messages. Send a push from Klaviyo, then return to this screen.",
                    modifier = Modifier.semantics { testTag = InboxTestTags.EMPTY }
                )
            }
        }

        state.pages.forEachIndexed { index, page ->
            item(key = "page-$index") {
                Text(
                    text = "Page ${index + 1}",
                    style = MaterialTheme.typography.labelLarge,
                    modifier = Modifier.semantics { testTag = InboxTestTags.pageHeader(index) }
                )
            }
            items(page, key = { it.id }) { MessageRow(it, viewModel) }
        }
    }
}

@Composable
private fun <T : Enum<T>> FilterRow(
    label: String,
    options: List<T>,
    selected: T,
    tag: (String) -> String,
    onSelect: (T) -> Unit
) {
    Row(
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        Text(label, modifier = Modifier.padding(end = 4.dp))
        options.forEach { option ->
            val name = option.name.lowercase().replaceFirstChar { it.uppercase() }
            val modifier = Modifier.semantics { testTag = tag(option.name.lowercase()) }
            if (option == selected) {
                Button(onClick = { onSelect(option) }, modifier = modifier) { Text(name) }
            } else {
                OutlinedButton(onClick = { onSelect(option) }, modifier = modifier) { Text(name) }
            }
        }
    }
}

/**
 * One message. Unread is bold, archived is labelled. The buttons are named for the change a tap
 * makes, and "Tap" records a click without touching state, since the two are independent.
 */
@Composable
private fun MessageRow(message: InboxMessage, viewModel: InboxViewModel) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .semantics { testTag = InboxTestTags.message(message.id) }
    ) {
        Text(
            text = message.title ?: "(no title)",
            fontWeight = if (message.isRead) FontWeight.Normal else FontWeight.Bold
        )
        message.body?.let { Text(it, style = MaterialTheme.typography.bodyMedium) }
        Text(
            text = buildString {
                append(DateFormat.getDateTimeInstance().format(Date(message.sentAt)))
                if (message.isArchived) append("  ·  archived")
                append("  ·  ${message.defaultDestination.type}")
            },
            style = MaterialTheme.typography.bodySmall
        )
        Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
            TextButton(
                onClick = {
                    viewModel.updateState(
                        message,
                        if (message.isRead) InboxStateChange.MARK_UNREAD else InboxStateChange.MARK_READ
                    )
                },
                modifier = Modifier.semantics { testTag = InboxTestTags.readToggle(message.id) }
            ) { Text(if (message.isRead) "Mark unread" else "Mark read") }
            TextButton(
                onClick = {
                    viewModel.updateState(
                        message,
                        if (message.isArchived) InboxStateChange.UNARCHIVE else InboxStateChange.ARCHIVE
                    )
                },
                modifier = Modifier.semantics { testTag = InboxTestTags.archiveToggle(message.id) }
            ) { Text(if (message.isArchived) "Unarchive" else "Archive") }
            TextButton(onClick = { viewModel.trackClick(message) }) { Text("Tap") }
        }
        HorizontalDivider()
    }
}
