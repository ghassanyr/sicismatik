package com.sicmatik.app.data

import com.sicmatik.app.domain.Crew
import com.sicmatik.app.domain.Group
import com.sicmatik.app.domain.LogEntry
import com.sicmatik.app.domain.LogType
import com.sicmatik.app.domain.Player
import com.sicmatik.app.domain.Reaction
import com.sicmatik.app.domain.Repeats
import com.sicmatik.app.domain.Syncable
import java.io.IOException
import java.math.BigInteger
import java.security.MessageDigest
import java.time.Instant
import java.time.ZoneId
import kotlin.random.Random
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.getAndUpdate
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull

/** [at] tells two taps for the same thing apart. */
data class WidgetAsk(val type: LogType, val playerId: String, val at: Long = System.nanoTime())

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
    /** Called when this phone goes to another account, to drop whatever else was kept for the old one. */
    private val onWipe: () -> Unit = {},
    private val now: () -> Long = System::currentTimeMillis,
) {
    private val disk: CoroutineDispatcher = Dispatchers.IO.limitedParallelism(1)
    private val syncLock = Mutex()
    private val wake = Channel<Unit>(Channel.CONFLATED)
    private val loaded = CompletableDeferred<Unit>()

    private val _signedIn = MutableStateFlow(false)
    private val _agreed = MutableStateFlow(true)
    private val _crew = MutableStateFlow<Crew?>(null)
    private val _logs = MutableStateFlow<Map<String, LogEntry>>(emptyMap())
    private val _reactions = MutableStateFlow<Map<String, Reaction>>(emptyMap())
    private val _live = MutableStateFlow(false)
    private val _pushPrefs = MutableStateFlow(PushPrefs())
    private val _widgetFor = MutableStateFlow<String?>(null)
    private val _ready = MutableStateFlow(false)

    /** False as well when the sign-in has expired. Everything stays on the phone then, for when the same account is back. */
    val signedIn: StateFlow<Boolean> = _signedIn

    /** False when the terms changed since you agreed to them. Until you do, nothing is sent. */
    val agreed: StateFlow<Boolean> = _agreed

    /** Who you play with. Null until it was fetched for the first time. */
    val crew: StateFlow<Crew?> = _crew
    val logs: StateFlow<Map<String, LogEntry>> = _logs
    val reactions: StateFlow<Map<String, Reaction>> = _reactions

    /** True while the live connection is up. */
    val live: StateFlow<Boolean> = _live

    val pushPrefs: StateFlow<PushPrefs> = _pushPrefs

    /** The pet the widget logs for, or null when it is for you. */
    val widgetFor: StateFlow<String?> = _widgetFor

    /** Logged from the widget a moment ago, so it can still offer to undo it. */
    val widgetUndo = MutableStateFlow<String?>(null)

    /** The widget was tapped for something suspicious, and waits for whether you mean it. */
    val widgetAsk = MutableStateFlow<WidgetAsk?>(null)

    /** True once the phone's own data has been read. */
    val ready: StateFlow<Boolean> = _ready

    init {
        scope.launch(disk) {
            _crew.value = Crew.of(db.group(), db["me"], db.players(), db["blocked"].orEmpty().split(',').filterTo(HashSet()) { it.isNotEmpty() })
            _logs.value = db.logs().associateBy { it.id }
            _reactions.value = db.reactions().associateBy { it.id }
            db["push_prefs"]?.let { _pushPrefs.value = PushPrefs.parse(it) }
            _widgetFor.value = db["widget_for"]
            _agreed.value = db["agreed"] != "0"
            _signedIn.value = api.signedIn
            _ready.value = true
            loaded.complete(Unit)
        }
    }

    suspend fun awaitReady() = loaded.await()

    /**
     * With Google's word for who this is. Another account than last time starts with an empty phone. Throws
     * [IOException], with [ApiException.needsTerms] when someone new has to agree first.
     */
    suspend fun signIn(idToken: String, name: String, agreed: Boolean) = toTheEnd {
        loaded.await()
        syncLock.withLock {
            checkOwner(api.signIn(idToken, name, ZoneId.systemDefault().id, agreed))
            _signedIn.value = true
        }
        if (!sync()) throw IOException("signed in, but the rest didn't arrive")
    }

    /** Only when everything was sent, so nothing gets lost. Throws [IOException]. */
    suspend fun signOut() = toTheEnd {
        val synced = sync()
        if (!_signedIn.value) return@toTheEnd // it had expired already
        if (!synced || hasUnsent) throw IOException("not everything was sent")
        syncLock.withLock {
            withContext(disk) { db["push_token"] }?.let { api.forgetDevice(it) }
            api.signOut()
            _signedIn.value = false
            wipe()
        }
    }

    suspend fun agree() = toTheEnd {
        syncLock.withLock {
            api.agree()
            setAgreed(true)
        }
        sync()
        Unit
    }

    /** Your account and everything in it, on the server and on this phone. Throws [IOException]. */
    suspend fun deleteAccount() = toTheEnd {
        syncLock.withLock {
            try {
                api.refresh() // or else an expired sign-in would look like any other failure
                api.deleteAccount()
            } catch (e: IOException) {
                expired()
                throw e
            }
            api.signOut()
            _signedIn.value = false
            wipe()
        }
    }

    suspend fun myData(): ByteArray = api.myData()

    private suspend fun setAgreed(agreed: Boolean) {
        _agreed.value = agreed
        withContext(disk) { db["agreed"] = if (agreed) "1" else "0" }
    }

    private suspend fun checkOwner(account: Account) {
        if (withContext(disk) { db["user"] } != account.user) {
            wipe()
            withContext(disk) { db["user"] = account.user }
        }
        if (_agreed.value != account.agreed) setAgreed(account.agreed)
    }

    private suspend fun wipe() {
        _crew.value = null
        _agreed.value = true
        _logs.value = emptyMap()
        _reactions.value = emptyMap()
        _pushPrefs.value = PushPrefs()
        _widgetFor.value = null
        widgetUndo.value = null
        widgetAsk.value = null
        withContext(disk) {
            val phone = db["push_token"]
            db.clear()
            db["push_token"] = phone
            onWipe()
        }
    }

    fun setWidgetFor(petId: String?) {
        _widgetFor.value = petId
        scope.launch(disk) { db["widget_for"] = petId }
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

    /** Whether [firstTime] was called for this. */
    suspend fun did(what: String): Boolean = withContext(disk) { db["did_$what"] != null }

    /** What logging this now would repeat, so it can be asked first. */
    fun earlier(type: LogType, player: Player): Repeats.Earlier? = Repeats.before(_logs.value.values, player, type, now())

    fun add(type: LogType, playerId: String): LogEntry {
        val entry = LogEntry(
            id = newId(), playerId = playerId, byId = _crew.value?.me.orEmpty(), type = type, at = now(), rev = 1,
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
    fun react(logId: String, emoji: String?) = opinion(logId) { it.copy(emoji = emoji.orEmpty()) }

    /** Gives the place of a log 1 to 5 stars. 0 takes them away. */
    fun rate(logId: String, stars: Int) = opinion(logId) { it.copy(stars = stars) }

    private fun opinion(logId: String, edit: (Reaction) -> Reaction) {
        val playerId = _crew.value?.me ?: return
        val id = reactionId(logId, playerId)
        _reactions.update { all ->
            val old = all[id]
            val before = old?.takeIf { !it.deleted } ?: Reaction(id, logId, playerId, "")
            val after = edit(before)
            val nothing = after.emoji.isEmpty() && after.stars == 0
            if (nothing && old == null) return
            all + (id to (old ?: before).copy(
                emoji = if (nothing) before.emoji else after.emoji, stars = if (nothing) before.stars else after.stars,
                deleted = nothing, rev = (old?.rev ?: 0) + 1,
            ))
        }
        saveAndSend { _reactions.value[id]?.let { db.saveReactions(listOf(it)) } }
    }

    // Everything from here to poke() needs a connection, unlike logging. It throws [IOException] when it fails.

    suspend fun updatePlayer(player: Player, name: String, photoJpeg: ByteArray?, walks: Boolean) {
        mergePlayer(api.updatePlayer(player.id, name, photoJpeg, walks.takeIf { player.isPet }))
    }

    suspend fun addPet(name: String, photoJpeg: ByteArray?, walks: Boolean) = mergePlayer(api.addPet(name, photoJpeg, walks))

    suspend fun updateGroup(name: String, timezone: String) {
        val group = _crew.value?.group ?: return
        mergeGroup(api.updateGroup(group.id, name, timezone))
    }

    suspend fun join(code: String) = move { api.joinGroup(code) }

    suspend fun leave() = move { api.leaveGroup() }

    suspend fun remove(playerId: String) = move { api.removeFromGroup(playerId) }

    suspend fun newInviteCode() = move { api.newInviteCode() }

    /** They don't find out. */
    suspend fun block(playerId: String, on: Boolean) = move { api.block(playerId, on) }

    suspend fun report(playerId: String, logId: String?, reason: String, text: String) = api.report(playerId, logId, reason, text)

    private suspend fun move(ask: suspend () -> Unit) = toTheEnd {
        syncLock.withLock { ask() }
        sync()
        Unit
    }

    /** Closing the screen that asked for something must not leave it half done. */
    private suspend fun <T> toTheEnd(work: suspend () -> T): T = scope.async { work() }.await()

    suspend fun poke(playerId: String): Poke = api.poke(playerId)

    suspend fun photo(playerId: String, fileName: String): ByteArray = api.photo(playerId, fileName)

    private fun saveLog(id: String) = saveAndSend { _logs.value[id]?.let { db.saveLogs(listOf(it)) } }

    private fun saveAndSend(save: () -> Unit) {
        scope.launch(disk) { save() } // in the queue right now, so a sync that starts after this waits for it
        scope.launch {
            scheduleSync()
            sync()
        }
    }

    /**
     * Sends local changes, then fetches everyone else's. Returns false if it should be tried again later.
     * Whatever it returns, everything logged before it is safely on this phone by then.
     */
    suspend fun sync(): Boolean = toTheEnd {
        loaded.await()
        withContext(disk) { } // the end of the queue
        syncLock.withLock {
            if (!_signedIn.value) return@withLock true // there is nothing to do until someone signs in
            try {
                // First of all, because the server treats an expired sign-in as a stranger: it shows them nothing
                // and refuses everything, which would look as if it was all gone.
                val account = api.refresh()
                checkOwner(account)
                pullCrew(account.player)
                if (!account.agreed) return@withLock true // the server takes nothing until then, so it stays here
                push(_logs, api::createLog, api::updateLog, api::log, ::settleLog) { it.copy(rev = 0, rejected = true) }
                push(
                    _reactions, api::createReaction, api::updateReaction, api::reaction, ::settleReaction,
                    // The server refuses a reaction to a log it hasn't got yet.
                    canSend = { _logs.value[it.logId]?.onServer == true },
                ) { it.copy(rev = 0, deleted = true) }
                pullPages("logs", { since, page -> api.logsSince(since, page) }, ::mergeLogs)
                pullPages("reactions", { since, page -> api.reactionsSince(since, page) }, ::mergeReactions)
                registerDevice(account.user)
                true
            } catch (_: IOException) {
                expired()
            }
        }
    }

    /** Whether the last answer was that the sign-in no longer counts. */
    private fun expired(): Boolean = !api.signedIn.also { _signedIn.value = it }

    private suspend fun pullCrew(me: String) {
        val crew = Crew.of(api.group(), me, api.players(), api.blocked()) ?: throw IOException("moved to another group just now")
        val before = _crew.value
        if (crew == before) return
        val moved = before?.me != me
        withContext(disk) {
            if (moved) { // the other group has a past of its own
                db["cursor_logs"] = null
                db["cursor_reactions"] = null
            }
            db.saveGroup(crew.group)
            db.savePlayers(crew.players)
            db["me"] = me
            db["blocked"] = crew.blocked.joinToString(",")
        }
        _crew.value = crew
        tidy(crew, moved)
    }

    /** Forgets what belongs to players who are gone, or to a group you are no longer in. */
    private suspend fun tidy(crew: Crew, moved: Boolean) {
        val players = crew.players.associateBy { it.id }
        val before = _logs.getAndUpdate { all -> all.mapNotNull { (id, log) -> kept(log, players, crew.me)?.let { id to it } }.toMap() }
        val after = _logs.value
        val reactionsBefore = _reactions.getAndUpdate { all ->
            if (moved) emptyMap() else all.filterValues { it.playerId in players && (it.logId in after || it.logId !in before) }
        }
        withContext(disk) {
            db.deleteLogs(before.keys - after.keys)
            db.saveLogs(after.values.filter { log -> before[log.id].let { it != null && it.playerId != log.playerId } })
            db.deleteReactions(reactionsBefore.keys - _reactions.value.keys)
        }
    }

    private fun kept(log: LogEntry, players: Map<String, Player>, me: String): LogEntry? {
        val player = players[log.playerId]
        val yours = log.playerId == log.byId && !log.onServer && !log.rejected
        val late = player == null || player.leftAt?.let { log.at > it } == true
        // You logged this without signal while you were being moved. It counts where you are now.
        return if (yours && late) log.copy(playerId = me, byId = me) else log.takeIf { player != null }
    }

    /** Only talks to the server when something about this phone changed. */
    private suspend fun registerDevice(user: String) {
        val token = withContext(disk) { db["push_token"] } ?: return
        val prefs = _pushPrefs.value
        val wanted = "$token $user $prefs"
        if (withContext(disk) { db["push_sent"] } == wanted) return
        try {
            api.registerDevice(token, prefs)
        } catch (e: ApiException) {
            if (e.status != 400) throw e // refused for good, trying again won't help
        }
        withContext(disk) { db["push_sent"] = wanted }
    }

    /** Keeps the live connection open. Runs while the app is on screen. */
    suspend fun stayLive() {
        loaded.await()
        _signedIn.collectLatest { signedIn ->
            try {
                if (signedIn) reconnectForever()
            } finally {
                _live.value = false
            }
        }
    }

    private suspend fun reconnectForever() {
        var pause = 1_000L
        while (true) {
            try {
                api.refresh() // an expired sign-in would connect as well, and then never hear anything
                api.live().collect { event ->
                    if (event == LiveEvent.Connected) {
                        pause = 1_000L
                        _live.value = true
                        scope.launch { sync() }
                    } else {
                        merge(event)
                    }
                }
            } catch (_: IOException) {
                // Expected whenever the signal drops. Try again below, unless you have to sign in first.
                expired()
            }
            _live.value = false
            withTimeoutOrNull(pause) { wake.receive() }
            pause = (pause * 2).coerceAtMost(30_000L)
        }
    }

    private suspend fun merge(event: LiveEvent) {
        val crew = _crew.value
        when (event) {
            LiveEvent.Connected -> Unit
            is LiveEvent.LogChanged -> {
                mergeLogs(listOf(event.entry))
                if (crew?.players?.none { it.id == event.entry.playerId } == true) scope.launch { sync() } // someone new
            }
            is LiveEvent.ReactionChanged -> mergeReactions(listOf(event.reaction))
            is LiveEvent.PlayerChanged -> mergePlayer(event.player)
            is LiveEvent.PlayerGone -> if (event.id != crew?.me) {
                changeCrew { it.copy(players = it.players.filter { p -> p.id != event.id }) }?.let { tidy(it, moved = false) }
            }
            is LiveEvent.GroupChanged -> mergeGroup(event.group)
            is LiveEvent.SeatChanged -> if (event.player != crew?.me) scope.launch { sync() }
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

    private suspend fun mergePlayer(player: Player) {
        changeCrew { crew -> crew.copy(players = (crew.players.filter { it.id != player.id } + player).sortedBy { it.position }) }
    }

    private suspend fun mergeGroup(group: Group) {
        changeCrew { if (it.group.id == group.id) it.copy(group = group) else it }
    }

    private suspend fun changeCrew(edit: (Crew) -> Crew): Crew? {
        val before = _crew.getAndUpdate { it?.let(edit) }
        val after = _crew.value ?: return null
        if (after != before) {
            withContext(disk) {
                db.saveGroup(after.group)
                db.savePlayers(after.players)
            }
        }
        return after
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
