package com.violakrd.workspace.ui.assistant

import android.net.Uri
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.violakrd.workspace.alerts.AnswerService
import com.violakrd.workspace.core.*
import com.violakrd.workspace.session.Remote
import com.violakrd.workspace.session.SignedIn
import com.violakrd.workspace.session.attempt
import com.violakrd.workspace.ui.planning.Chosen
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Job
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.serialization.builtins.ListSerializer
import kotlinx.serialization.builtins.serializer

/** Viola AI: the list of chats, and the two that are open, one in Chat and one in Work. Each has its own draft. */
@Stable
class AssistantModel(private val person: SignedIn) {
    private val pages = person.graph.pages
    val chats = Remote(person, Remote.Saved(pages, "ai-chats", ListSerializer(AiChat.serializer()))) { person.workspace.assistant.chats() }
    val clients = Remote(person) { person.workspace.assistant.clients() }
    val folders = Remote(person) { person.workspace.assistant.folders() }

    var isWork by mutableStateOf(false)
    private var chat by mutableStateOf(Talk(person, this, false))
    private var work by mutableStateOf(Talk(person, this, true))
    val talk: Talk get() = if (isWork) work else chat

    /** Those that still get an answer, also after the person went on to another chat. */
    private val answering = mutableStateListOf<Talk>()
    val isAnswering: Boolean get() = answering.isNotEmpty()

    private fun show(talk: Talk) {
        if (talk.isWork) work = talk else chat = talk
        isWork = talk.isWork
    }

    fun startNew() = show(Talk(person, this, isWork))

    fun open(id: String) {
        (listOf(chat, work) + answering).firstOrNull { it.id == id }?.let { show(it); it.refresh(); return }
        val known = chats.value?.firstOrNull { it.id == id }
        val kept = pages.read(page(id), AiHistory.serializer())
        val client = (known ?: kept?.chat)?.workspaceClientId
        val talk = Talk(person, this, client != null && person.access.canWorkWithAi)
        talk.take(kept ?: AiHistory(known ?: AiChat(id)))
        show(talk)
        talk.refresh()
    }

    /** A chat that a link opened turned out to belong to Work. */
    internal fun moveToWork(talk: Talk, history: AiHistory) {
        if (chat !== talk) return
        chat = Talk(person, this, false)
        show(Talk(person, this, true).also { it.take(history); it.refresh() })
    }

    /** A new chat that begins with files or words from somewhere else. */
    fun startWith(words: String, files: List<Chosen>) {
        isWork = false
        startNew()
        talk.words = words.take(AiQuestion.MOST)
        talk.add(files)
    }

    fun rename(one: AiChat, title: String) = person.scope.launch {
        if (person.attempt { person.workspace.assistant.rename(one.id, title) }) {
            chats.change { all -> all.map { if (it.id == one.id) it.copy(title = title.trim()) else it } }
            chats.refresh()
        }
    }

    fun delete(one: AiChat) = person.scope.launch {
        if (!person.attempt { person.workspace.assistant.delete(one.id) }) return@launch
        chats.change { all -> all.filter { it.id != one.id } }
        pages.remove(page(one.id))
        answering.firstOrNull { it.id == one.id }?.stop()
        if (chat.id == one.id) chat = Talk(person, this@AssistantModel, false)
        if (work.id == one.id) work = Talk(person, this@AssistantModel, true)
        chats.refresh()
    }

    /** Someone changed a chat on another screen. */
    fun changedElsewhere() {
        if (chats.value != null) chats.refresh()
        talk.takeIf { it.id != null && !it.isAnswering }?.refresh()
    }

    internal fun began(talk: Talk) { if (talk !in answering) answering += talk }

    internal fun ended(talk: Talk, isWhole: Boolean) {
        answering -= talk
        chats.refresh()
        val isOpen = talk === this.talk
        if (!isOpen && isWhole) person.tell("Viola AI has answered: ${title(talk)}")
        if (answering.isEmpty()) AnswerService.end(person.graph.context, talk.id.takeIf { isWhole }, title(talk))
    }

    fun title(talk: Talk): String = chats.value?.firstOrNull { it.id == talk.id }?.title?.ifBlank { null } ?: talk.title

    // The last chats stay on the phone, so they open at once and without internet.

    private fun page(id: String) = "ai-chat-" + id.filter { it.isLetterOrDigit() || it == '-' || it == '_' }
    private val keeps = Mutex()

    internal fun keep(history: AiHistory) = person.scope.launch {
        keeps.withLock {
            val name = page(history.chat.id)
            // Enough to go on reading. The rest comes from the server.
            var short = history
            while (short.messages.size > 1 && short.messages.sumOf { it.content.length } > MOST_LETTERS) short = short.copy(messages = short.messages.drop(1), before = short.messages[1].id)
            pages.write(name, AiHistory.serializer(), short)
            val names = listOf(name) + (pages.read(INDEX, ListSerializer(String.serializer())).orEmpty() - name)
            names.drop(MOST_CHATS).forEach { pages.remove(it) }
            pages.write(INDEX, ListSerializer(String.serializer()), names.take(MOST_CHATS))
        }
    }

    private companion object {
        const val INDEX = "ai-kept"
        const val MOST_CHATS = 8
        const val MOST_LETTERS = 200_000
    }
}

/** A file on its way into a question. */
@Stable
class Added(val name: String, val isPicture: Boolean, val address: Uri?, file: AiFile? = null) {
    var file: AiFile? by mutableStateOf(file)
    var problem: String? by mutableStateOf(null)
    val isReady: Boolean get() = problem == null && file?.holdsBack == false
    val words: String? get() = problem ?: when {
        file == null -> "Uploading…"
        file!!.processing -> "Processing…"
        file!!.processingError -> if (isPicture) "Text extraction failed. Image available." else "Text extraction failed. Remove and retry."
        else -> null
    }
}

/** One conversation, with what the person is writing in it. */
@Stable
class Talk(private val person: SignedIn, private val home: AssistantModel, val isWork: Boolean) {
    private val ai = person.workspace.assistant

    private var info by mutableStateOf<AiChat?>(null)
    val id: String? get() = info?.id
    val title: String get() = info?.title.orEmpty()
    var client: AiClient? by mutableStateOf(null)
    /** Everything in a Work chat is about one client, so the choice stays once it began. */
    val isClientFixed: Boolean get() = info != null
    var messages: List<AiMessage> by mutableStateOf(emptyList())
        private set
    var before: String? by mutableStateOf(null)
        private set
    var loading: Boolean by mutableStateOf(false)
        private set
    /** Why the chat could not be loaded. */
    var error: String? by mutableStateOf(null)
        private set
    /** Why the last question has no whole answer. */
    var problem: String? by mutableStateOf(null)
    var documents: List<AiDocument> by mutableStateOf(emptyList())
        private set
    var versions: List<AiVersion> by mutableStateOf(emptyList())
        private set

    var words: String by mutableStateOf("")
    var making: AiMaking? by mutableStateOf(null)
    val files = mutableStateListOf<Added>()

    var isAnswering: Boolean by mutableStateOf(false)
        private set
    var activity: AiActivity? by mutableStateOf(null)
        private set
    private var job: Job? = null
    private var isStopped = false
    private var asked: AiMaking? = null

    val canSend: Boolean get() = !isAnswering && !loadingFirst && (words.isNotBlank() || files.isNotEmpty()) && files.all { it.isReady }
    private val loadingFirst: Boolean get() = loading && messages.isEmpty() && id != null
    /** The chat ends with a question, or with half an answer. */
    val canAskAgain: Boolean get() = !isAnswering && !loading && messages.lastOrNull().let { it != null && (it.isMine || it.id == null) }

    internal fun take(history: AiHistory) {
        info = history.chat
        messages = history.messages
        before = history.before
    }

    fun refresh() = person.scope.launch {
        val chat = id ?: return@launch
        if (loading || isAnswering) return@launch
        loading = true
        try {
            val fresh = ai.open(chat)
            if (isAnswering) return@launch
            val all = fresh.onto(AiHistory(fresh.chat, messages, before))
            if (!isWork && fresh.chat.workspaceClientId != null && person.access.canWorkWithAi) return@launch home.moveToWork(this@Talk, all)
            take(all)
            error = null
            home.keep(all)
            findClient(fresh.chat.workspaceClientId)
        } catch (_: WorkspaceError.SignedOut) {
            person.expired()
        } catch (problem: WorkspaceError) {
            error = if (problem is WorkspaceError.Server && problem.status == 404) "This chat is no longer there." else problem.message
        } finally {
            loading = false
        }
        lookAround()
    }

    private suspend fun findClient(client: String?) {
        if (client == null || this.client?.id == client) return
        if (home.clients.value == null) home.clients.refresh().join()
        this.client = home.clients.value?.firstOrNull { it.id == client } ?: AiClient(client, "This client")
    }

    /** What belongs to the chat besides its messages. Without it the chat still works. */
    private suspend fun lookAround() {
        val chat = id ?: return
        try {
            documents = ai.documents(chat)
            versions = ai.versions(chat)
        } catch (_: WorkspaceError) {
        }
    }

    fun loadEarlier() = person.scope.launch {
        val chat = id ?: return@launch
        val from = before ?: return@launch
        if (loading) return@launch
        loading = true
        person.attempt {
            val older = ai.open(chat, from)
            messages = older.messages.filter { one -> messages.none { it.id == one.id } } + messages
            before = older.before
        }
        loading = false
    }

    // Asking

    fun send() {
        val said = words.trim().ifEmpty { if (files.isEmpty()) return else "Please analyze the attached file(s)." }
        if (!canSend) return
        if (isWork && client == null) { problem = "Choose a client in Work before sending."; return }
        val making = making ?: if (AiQuestion.wantsPdf(said)) AiMaking.Pdf else null
        val sent = files.toList()
        val mine = AiMessage(role = "user", content = said, attachments = sent.mapNotNull { it.file })
        words = ""
        files.clear()
        this.making = null
        messages = messages + mine
        answer(AiQuestion(said, id, sent.mapNotNull { it.file?.id }, making, client, isWork)) {
            // Nothing of it reached the server, so it goes back to where it was written.
            messages = messages.filter { it.key != mine.key }
            if (words.isBlank() && files.isEmpty()) { words = said; files += sent; this.making = making }
        }
    }

    /** Asks an old question again with other words. What came after it goes, and stays in the earlier versions. */
    fun edit(message: AiMessage, said: String) {
        val place = messages.indexOfFirst { it.key == message.key }
        val id = message.id
        if (place < 0 || id == null || isAnswering || said.isBlank()) return
        val had = messages
        messages = messages.take(place) + message.copy(content = said.trim())
        answer(AiQuestion(said.trim(), this.id, making = if (AiQuestion.wantsPdf(said)) AiMaking.Pdf else asked.takeIf { place >= had.size - 2 }, client = client, isWork = isWork, edits = id)) { messages = had }
    }

    fun askAgain() {
        val question = messages.lastOrNull { it.isMine } ?: return
        if (question.id != null) return edit(question, question.content)
        // The server never said that it has this question.
        messages = messages.takeWhile { it.key != question.key }
        words = question.content
        files += question.attachments.map { Added(it.originalName, it.isPicture, null, it) }
        send()
    }

    fun stop() {
        isStopped = true
        job?.cancel()
    }

    private fun answer(question: AiQuestion, onNothingSent: () -> Unit) {
        val key = AiMessage().also { messages = messages + it }.key
        isAnswering = true
        isStopped = false
        problem = null
        asked = question.making
        activity = if (question.making == AiMaking.Picture) AiActivity.Picture else if (question.making == AiMaking.Pdf) AiActivity.File else AiActivity.Thinking
        home.began(this)
        val text = StringBuilder()
        var shown = 0
        var hasBegun = false
        var isWhole = false
        var wrong: String? = null
        fun show(change: (AiMessage) -> AiMessage) { messages = messages.map { if (it.key == key) change(it) else it } }
        fun paint() {
            if (shown == text.length) return
            shown = text.length
            show { it.copy(content = text.toString()) }
        }
        job = person.scope.launch(start = CoroutineStart.UNDISPATCHED) {
            try {
                coroutineScope {
                    // Words come faster than a screen can use, so they are drawn in steps.
                    val painter = launch {
                        var steps = 0
                        while (true) {
                            delay(60)
                            paint()
                            if (++steps % 50 == 0) keep()
                        }
                    }
                    ai.ask(question).collect { event ->
                        when (event) {
                            is AiEvent.Began -> {
                                hasBegun = true
                                if (info == null) info = AiChat(event.chat, question.words.take(60), client?.id?.takeIf { isWork })
                                val last = messages.indexOfLast { it.isMine }
                                messages = messages.mapIndexed { place, one -> if (place == last && event.question != null) one.copy(id = event.question) else one }
                            }
                            is AiEvent.Doing -> activity = event.what ?: AiActivity.Thinking.takeIf { text.isEmpty() }
                            is AiEvent.Words -> { text.append(event.more); if (activity == AiActivity.Thinking) activity = null }
                            is AiEvent.Picture -> { show { it.copy(attachments = it.attachments + event.file) }; activity = null }
                            is AiEvent.Failed -> wrong = event.words
                            is AiEvent.Finished -> { isWhole = wrong == null; show { it.copy(id = event.message, durationMs = event.milliseconds) } }
                        }
                    }
                    painter.cancel()
                }
            } catch (_: WorkspaceError.SignedOut) {
                person.expired()
            } catch (error: WorkspaceError) {
                wrong = error.message
                // Without internet nothing left the phone.
                if (!hasBegun && error !is WorkspaceError.Server) onNothingSent()
            } finally {
                paint()
                if (messages.none { it.key == key && (it.content.isNotBlank() || it.attachments.isNotEmpty()) }) messages = messages.filter { it.key != key }
                isAnswering = false
                activity = null
                problem = if (isWhole) null else if (isStopped) "Response stopped." else wrong ?: "The response was interrupted before completion."
                keep()
                home.ended(this@Talk, isWhole)
                if (isWhole) person.scope.launch { lookAround() }
            }
        }
    }

    private fun keep() { info?.let { home.keep(AiHistory(it, messages, before)) } }

    // Files

    private val turn = Mutex()

    fun add(chosen: List<Chosen>) {
        if (chosen.isEmpty()) return
        if (isWork && client == null) { problem = "Choose a client in Work before uploading."; return }
        val room = AiQuestion.MOST_FILES - files.size
        if (chosen.size > room) person.tell("You can attach up to five files.", isProblem = true)
        for (one in chosen.take(maxOf(0, room))) {
            val added = Added(one.upload.name, one.upload.isImage, one.address)
            files += added
            person.scope.launch {
                try {
                    // A file belongs to a chat, so the first one makes it.
                    val chat = turn.withLock { id ?: ai.start(client.takeIf { isWork }).also { info = it }.id }
                    var file = ai.attach(chat, one.upload)
                    added.file = file
                    while (file.processing && added in files) {
                        delay(1_500)
                        file = ai.look(file)
                        added.file = file
                    }
                } catch (_: WorkspaceError.SignedOut) {
                    person.expired()
                } catch (error: WorkspaceError) {
                    added.problem = error.message
                }
                // It was taken away before it had arrived.
                if (added !in files && messages.none { message -> message.attachments.any { it.id == added.file?.id } }) added.file?.let { gone -> try { ai.remove(gone) } catch (_: WorkspaceError) {} }
            }
        }
    }

    fun remove(added: Added) {
        files -= added
        val file = added.file ?: return
        if (!file.processing) person.scope.launch { try { ai.remove(file) } catch (_: WorkspaceError) {} }
    }

    // Branches

    /** Goes on from one message in a chat of its own. */
    fun branch(message: AiMessage) = person.scope.launch {
        val chat = id ?: return@launch
        val from = message.id ?: return@launch
        person.attempt {
            val made = ai.branch(chat, from)
            home.chats.refresh().join()
            home.open(made.conversationId)
            home.talk.takeIf { it.id == made.conversationId }?.let { new -> new.files += made.draftAttachments.map { Added(it.originalName, it.isPicture, null, it) } }
            person.tell("A new chat goes on from here.")
        }
    }

    fun goBack(version: AiVersion) = person.scope.launch {
        val chat = id ?: return@launch
        if (person.attempt { ai.goBack(chat, version) }) {
            messages = emptyList()
            before = null
            problem = null
            refresh()
        }
    }
}
