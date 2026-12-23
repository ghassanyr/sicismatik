package com.sicmatik.app.data

import com.sicmatik.app.domain.LogEntry
import com.sicmatik.app.domain.LogType
import com.sicmatik.app.domain.Player
import com.sicmatik.app.domain.Reaction
import com.sicmatik.app.domain.Syncable
import java.io.IOException
import java.math.BigInteger
import java.security.MessageDigest
import java.time.Instant
import kotlin.random.Random
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.getAndUpdate
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull

/**
 * Everything the app shows lives here in memory. Changes appear at once, are written to the
 * phone's database, and reach the server when there is a connection.
 */
class Repository(
    private val db: LocalDb,
    private val api: Api,
    private val scope: CoroutineScope,
    /** Called after a local change, to make sure it is sent even if the app gets closed. */
    private val scheduleSync: () -> Unit = {},
    private val now: () -> Long = System::currentTimeMillis,
) {
    private val disk: CoroutineDispatcher = Dispatchers.IO.limitedParallelism(1)
    private val syncLock = Mutex()
    private val wake = Channel<Unit>(Channel.CONFLATED)
    private val loaded = CompletableDeferred<Unit>()

    private val _players = MutableStateFlow<List<Player>>(emptyList())
    private val _logs = MutableStateFlow<Map<String, LogEntry>>(emptyMap())
    private val _reactions = MutableStateFlow<Map<String, Reaction>>(emptyMap())
    private val _me = MutableStateFlow<String?>(null)
    private val _live = MutableStateFlow(false)
    private val _pushPrefs = MutableStateFlow(PushPrefs())
    private val _widgetForDog = MutableStateFlow(false)
    private val _ready = MutableStateFlow(false)

    val players: StateFlow<List<Player>> = _players
    val logs: StateFlow<Map<String, LogEntry>> = _logs
    val reactions: StateFlow<Map<String, Reaction>> = _reactions

    /** The player this phone belongs to. */
    val me: StateFlow<String?> = _me

    /** True while the live connection is up. */
    val live: StateFlow<Boolean> = _live

    val pushPrefs: StateFlow<PushPrefs> = _pushPrefs

    /** The widget logs for the dog instead of for you. */
    val widgetForDog: StateFlow<Boolean> = _widgetForDog

    /** Logged from the widget a moment ago, so it can still offer to undo it. */
    val widgetUndo = MutableStateFlow<String?>(null)

    /** True once the phone's own data has been read. */
    val ready: StateFlow<Boolean> = _ready

    init {
        scope.launch(disk) {
            _players.value = db.players().sortedBy { it.position }
            _logs.value = db.logs().associateBy { it.id }
            _reactions.value = db.reactions().associateBy { it.id }
            _me.value = db["me"]
            db["push_prefs"]?.let { _pushPrefs.value = PushPrefs.parse(it) }
            _widgetForDog.value = db["widget_dog"] == "1"
            _ready.value = true
            loaded.complete(Unit)
        }
    }

    suspend fun awaitReady() = loaded.await()

    fun choosePlayer(id: String?) {
        _me.value = id
        scope.launch {
            withContext(disk) { db["me"] = id }
            sync()
        }
    }

    fun setWidgetForDog(on: Boolean) {
        _widgetForDog.value = on
        scope.launch(disk) { db["widget_dog"] = if (on) "1" else "0" }
    }

    fun setPushPrefs(prefs: PushPrefs) {
        _pushPrefs.value = prefs
        scope.launch {
            withContext(disk) { db["push_prefs"] = prefs.toString() }
            sync()
        }
    }

    fun setPushToken(token: String) {
        scope.launch {
            withContext(disk) { db["push_token"] = token }
            sync()
        }
    }

    /** True the first time it is called, ever. */
    suspend fun firstTime(what: String): Boolean = withContext(disk) {
        (db["did_$what"] == null).also { if (it) db["did_$what"] = "1" }
    }

    fun add(type: LogType, playerId: String): LogEntry {
        val entry = LogEntry(
            id = newId(), playerId = playerId, byId = _me.value.orEmpty(), type = type, at = now(), rev = 1,
        )
        _logs.update { it + (entry.id to entry) }
        saveLog(entry.id)
        return entry
    }

    fun change(id: String, edit: (LogEntry) -> LogEntry) {
        _logs.update { all ->
            val old = all[id] ?: return
            all + (id to edit(old).copy(rev = old.rev + 1, rejected = false))
        }
        saveLog(id)
    }

    /** Sets your reaction on a log. Null takes it away. */
    fun react(logId: String, emoji: String?) {
        val playerId = _me.value ?: return
        val id = reactionId(logId, playerId)
        _reactions.update { all ->
            val old = all[id] ?: if (emoji == null) return else Reaction(id, logId, playerId, emoji)
            all + (id to old.copy(emoji = emoji ?: old.emoji, deleted = emoji == null, rev = old.rev + 1))
        }
        scope.launch {
            withContext(disk) { _reactions.value[id]?.let { db.saveReactions(listOf(it)) } }
            scheduleSync()
            sync()
        }
    }

    /** Needs a connection, unlike logging. Throws [IOException] when it fails. */
    suspend fun updatePlayer(id: String, name: String?, photoJpeg: ByteArray?) {
        mergePlayers(listOf(api.updatePlayer(id, name, photoJpeg)))
    }

    /** Needs a connection too. Throws [IOException] when it fails. */
    suspend fun poke(playerId: String): Poke = api.poke(_me.value.orEmpty(), playerId)

    suspend fun photo(playerId: String, fileName: String): ByteArray = api.photo(playerId, fileName)

    private fun saveLog(id: String) {
        scope.launch {
            withContext(disk) { _logs.value[id]?.let { db.saveLogs(listOf(it)) } }
            scheduleSync()
            sync()
        }
    }

    /** Sends local changes, then fetches everyone else's. Returns false if it should be tried again later. */
    suspend fun sync(): Boolean {
        loaded.await()
        return syncLock.withLock {
            try {
                push(_logs, api::createLog, api::updateLog, api::log, ::settleLog) { it.copy(rev = 0, rejected = true) }
                push(
                    _reactions, api::createReaction, api::updateReaction, api::reaction, ::settleReaction,
                    // The server refuses a reaction to a log it hasn't got yet.
                    canSend = { _logs.value[it.logId]?.onServer == true },
                ) { it.copy(rev = 0, deleted = true) }
                pull()
                registerDevice()
                true
            } catch (_: IOException) {
                false
            }
        }
    }

    /** Only talks to the server when something about this phone changed. */
    private suspend fun registerDevice() {
        val playerId = _me.value ?: return
        val token = withContext(disk) { db["push_token"] } ?: return
        val prefs = _pushPrefs.value
        val wanted = "$token $playerId $prefs"
        if (withContext(disk) { db["push_sent"] } == wanted) return
        try {
            api.registerDevice(token, playerId, prefs)
        } catch (e: ApiException) {
            if (e.status != 400) throw e // refused for good, trying again won't help
        }
        withContext(disk) { db["push_sent"] = wanted }
    }

    /** Keeps the live connection open. Runs while the app is on screen. */
    suspend fun stayLive() {
        loaded.await()
        var pause = 1_000L
        try {
            while (true) {
                try {
                    api.live().collect { event ->
                        when (event) {
                            LiveEvent.Connected -> {
                                pause = 1_000L
                                _live.value = true
                                scope.launch { sync() }
                            }
                            is LiveEvent.LogChanged -> mergeLogs(listOf(event.entry))
                            is LiveEvent.ReactionChanged -> mergeReactions(listOf(event.reaction))
                            is LiveEvent.PlayerChanged -> mergePlayers(listOf(event.player))
                        }
                    }
                } catch (_: IOException) {
                    // Expected whenever the signal drops. Try again below.
                }
                _live.value = false
                withTimeoutOrNull(pause) { wake.receive() }
                pause = (pause * 2).coerceAtMost(30_000L)
            }
        } finally {
            _live.value = false
        }
    }

    /** The phone just got a connection: don't wait out the pause. */
    fun networkAvailable() {
        wake.trySend(Unit)
        if (_ready.value && hasUnsent) scope.launch { sync() }
    }

    private val hasUnsent get() = _logs.value.values.any { it.rev > 0 } || _reactions.value.values.any { it.rev > 0 }

    private suspend fun <T : Syncable> push(
        state: StateFlow<Map<String, T>>,
        create: suspend (T) -> T,
        update: suspend (T) -> T,
        fetch: suspend (String) -> T,
        settle: suspend (sent: T, saved: T) -> Unit,
        canSend: (T) -> Boolean = { true },
        refuse: (T) -> T,
    ) {
        for (item in state.value.values.filter { it.rev > 0 && canSend(it) }) {
            val saved = try {
                if (item.onServer) update(item) else create(item)
            } catch (e: ApiException) {
                when {
                    // An earlier attempt did arrive, only its answer got lost.
                    !item.onServer && e.codeFor("id") == "validation_not_unique" -> update(item)
                    e.status != 400 && e.status != 404 -> throw e
                    item.onServer -> fetch(item.id)
                    else -> refuse(item)
                }
            }
            settle(item, saved)
        }
    }

    private suspend fun settleLog(sent: LogEntry, saved: LogEntry) {
        _logs.update { all ->
            val current = all[sent.id] ?: return@update all
            // Changed again while it was being sent: keep the newer version and send that next time.
            all + (sent.id to if (current.rev == sent.rev) saved else current.copy(onServer = saved.onServer))
        }
        withContext(disk) { _logs.value[sent.id]?.let { db.saveLogs(listOf(it)) } }
    }

    private suspend fun settleReaction(sent: Reaction, saved: Reaction) {
        _reactions.update { all ->
            val current = all[sent.id] ?: return@update all
            all + (sent.id to if (current.rev == sent.rev) saved else current.copy(onServer = saved.onServer))
        }
        withContext(disk) { _reactions.value[sent.id]?.let { db.saveReactions(listOf(it)) } }
    }

    private suspend fun pull() {
        mergePlayers(api.players())
        pullPages("logs", { since, page -> api.logsSince(since, page) }, ::mergeLogs)
        pullPages("reactions", { since, page -> api.reactionsSince(since, page) }, ::mergeReactions)
    }

    private suspend fun <T> pullPages(
        name: String,
        fetch: suspend (since: String, page: Int) -> Page<T>,
        merge: suspend (List<T>) -> Unit,
    ) {
        val key = "cursor_$name"
        val since = withContext(disk) { db[key] } ?: "2000-01-01 00:00:00.000Z"
        var number = 1
        var newest: String? = null
        while (true) {
            val page = fetch(since, number++)
            merge(page.items)
            newest = page.lastUpdated ?: newest
            if (page.isLast) break
        }
        // Step back a little, in case two phones were writing at the same moment.
        newest?.let { last ->
            val cursor = Instant.parse(last.replace(' ', 'T')).minusSeconds(2).toString().replace('T', ' ')
            withContext(disk) { db[key] = cursor }
        }
    }

    private suspend fun mergeLogs(incoming: List<LogEntry>) = merge(_logs, incoming, db::saveLogs)
    private suspend fun mergeReactions(incoming: List<Reaction>) = merge(_reactions, incoming, db::saveReactions)

    private suspend fun <T : Syncable> merge(
        state: MutableStateFlow<Map<String, T>>,
        incoming: List<T>,
        save: (Collection<T>) -> Unit,
    ) {
        fun news(all: Map<String, T>) = incoming.filter { new ->
            val old = all[new.id]
            old == null || (old.rev == 0 && old != new && old.updated <= new.updated)
        }
        val before = state.getAndUpdate { all -> news(all).let { if (it.isEmpty()) all else all + it.associateBy(Syncable::id) } }
        val changed = news(before)
        if (changed.isNotEmpty()) {
            withContext(disk) { save(changed.mapNotNull { state.value[it.id] }) }
        }
    }

    private suspend fun mergePlayers(incoming: List<Player>) {
        val before = _players.getAndUpdate { all ->
            (all.associateBy { it.id } + incoming.associateBy { it.id }).values.sortedBy { it.position }
        }
        if (_players.value != before) withContext(disk) { db.savePlayers(_players.value) }
    }

    companion object {
        private const val ID_CHARS = "abcdefghijklmnopqrstuvwxyz0123456789"

        private fun newId() = String(CharArray(15) { ID_CHARS[Random.nextInt(ID_CHARS.length)] })

        /** Always the same for one player on one log, so there can never be two. */
        internal fun reactionId(logId: String, playerId: String): String =
            BigInteger(1, MessageDigest.getInstance("SHA-256").digest("$logId/$playerId".toByteArray()))
                .toString(36).take(15)
    }
}
