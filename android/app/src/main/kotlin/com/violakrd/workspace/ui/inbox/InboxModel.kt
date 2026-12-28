package com.violakrd.workspace.ui.inbox

import androidx.compose.runtime.Stable
import com.violakrd.workspace.core.Inbox
import com.violakrd.workspace.core.InboxItem
import com.violakrd.workspace.session.Remote
import com.violakrd.workspace.session.SignedIn
import com.violakrd.workspace.session.attempt
import kotlinx.coroutines.launch
import java.time.Instant

@Stable
class InboxModel(private val person: SignedIn) {
    private val inbox: Remote<Inbox> = Remote(person, Remote.Saved(person.graph.pages, "inbox", Inbox.serializer())) { load() }

    val items: List<InboxItem> get() = inbox.value?.items.orEmpty()
    val unread: Int get() = inbox.value?.unreadCount ?: 0
    val loaded: Boolean get() = inbox.value != null
    val error: String? get() = inbox.error

    private suspend fun load(): Inbox {
        val known = inbox.value
        val fresh = person.workspace.inbox(known?.version)
        return if (fresh.unchanged && known != null) known else fresh
    }

    fun refresh() = inbox.refresh()
    suspend fun pull() = inbox.refreshNow()

    fun read(item: InboxItem) {
        if (!item.isUnread) return
        val now = Instant.now().toString()
        inbox.change { page ->
            page.copy(items = page.items.map { if (it.id == item.id) it.copy(readRaw = now) else it }, unreadCount = (page.unreadCount - 1).coerceAtLeast(0))
        }
        person.scope.launch { person.attempt { person.workspace.markRead(item) } }
    }

    fun readAll() {
        val now = Instant.now().toString()
        inbox.change { page -> page.copy(items = page.items.map { if (it.isUnread) it.copy(readRaw = now) else it }, unreadCount = 0) }
        person.scope.launch {
            person.attempt { person.workspace.markAllRead() }
            inbox.refresh()
        }
    }
}
