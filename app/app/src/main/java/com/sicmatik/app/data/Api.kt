package com.sicmatik.app.data

import com.sicmatik.app.domain.Group
import com.sicmatik.app.domain.LogEntry
import com.sicmatik.app.domain.LogSize
import com.sicmatik.app.domain.LogType
import com.sicmatik.app.domain.Pin
import com.sicmatik.app.domain.Player
import com.sicmatik.app.domain.Reaction
import java.io.IOException
import java.time.Instant
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.channels.awaitClose
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.callbackFlow
import kotlinx.coroutines.withContext
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.MultipartBody
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody
import okhttp3.RequestBody.Companion.toRequestBody
import okhttp3.Response
import okhttp3.sse.EventSource
import okhttp3.sse.EventSourceListener
import okhttp3.sse.EventSources
import org.json.JSONArray
import org.json.JSONObject

/** The server answered, but said no. Being offline is a plain [IOException] instead. */
class ApiException(val status: Int, private val body: JSONObject?) : IOException("HTTP $status") {
    fun codeFor(field: String): String? =
        body?.optJSONObject("data")?.optJSONObject(field)?.optString("code")

    val needsTerms get() = codeFor("terms") == "terms_needed"

    companion object {
        const val SIGNED_OUT = 401
        const val TOO_MANY = 429
    }
}

/** What this phone wants to be notified about. */
data class PushPrefs(
    val logs: Boolean = true,
    val overtakes: Boolean = true,
    val results: Boolean = true,
    val reminders: Boolean = true,
    /** When nobody has logged for a pet for a while. */
    val pets: Boolean = true,
    val pokes: Boolean = true,
) {
    override fun toString() = listOf(logs, overtakes, results, reminders, pets, pokes).joinToString(",") { if (it) "1" else "0" }

    companion object {
        /** Switches that didn't exist yet when it was saved are on. */
        fun parse(saved: String): PushPrefs {
            val on = saved.split(',').map { it == "1" }
            fun at(i: Int) = on.getOrElse(i) { true }
            return PushPrefs(at(0), at(1), at(2), at(3), at(4), at(5))
        }
    }
}

/** Who is signed in, the seat they have now, and whether they agreed to the terms as they are today. */
data class Account(val user: String, val player: String, val agreed: Boolean)

/** What came of poking someone. */
sealed interface Poke {
    data object Sent : Poke
    data class TooSoon(val waitSeconds: Int) : Poke

    /** No phone of theirs takes pokes: switched off, or an older version of the app. */
    data object Unreachable : Poke
}

sealed interface LiveEvent {
    /** The connection is up. Anything missed before this needs a normal sync. */
    data object Connected : LiveEvent
    data class LogChanged(val entry: LogEntry) : LiveEvent
    data class ReactionChanged(val reaction: Reaction) : LiveEvent
    data class PlayerChanged(val player: Player) : LiveEvent
    data class PlayerGone(val id: String) : LiveEvent
    data class GroupChanged(val group: Group) : LiveEvent

    /** You have another seat now, because you moved or because someone took you out of the group. */
    data class SeatChanged(val player: String) : LiveEvent
}

/** One page of records changed since a point in time. */
class Page<T>(val items: List<T>, val lastUpdated: String?, val isLast: Boolean)

class Api(
    private val server: String,
    private val client: OkHttpClient,
    private val loadToken: () -> String?,
    private val saveToken: (String?) -> Unit,
) {
    val signedIn get() = loadToken() != null

    /**
     * [idToken] is Google's word for who this is. The first time makes an account, with [name] in it. That needs
     * [agreed], and fails with [ApiException.needsTerms] without it.
     */
    suspend fun signIn(idToken: String, name: String, timezone: String, agreed: Boolean): Account = withContext(Dispatchers.IO) {
        val body = JSONObject().put("token", idToken).put("name", name).put("timezone", timezone).put("terms", if (agreed) TERMS else 0)
        send(Request.Builder().post("sicmatik/signin", body)).also { saveToken(it.getString("token")) }.let(::account)
    }

    /** Keeps the sign-in alive, and tells which seat you have. Every sync starts with this. */
    suspend fun refresh(): Account {
        val before = loadToken()
        val answer = call { post("collections/users/auth-refresh", JSONObject()) }
        if (loadToken() == before) saveToken(answer.getString("token")) // or else someone signed in or out meanwhile
        return account(answer)
    }

    private fun account(json: JSONObject) =
        json.getJSONObject("record").let { Account(it.getString("id"), it.getString("player"), it.optInt("terms_version") >= TERMS) }

    /** For someone who already had an account when the terms changed. */
    suspend fun agree() { call { post("sicmatik/terms", JSONObject().put("version", TERMS)) } }

    fun signOut() = saveToken(null)

    /** Everything the server has about you, as a file to keep. */
    suspend fun myData(): ByteArray = call { post("sicmatik/account/data", JSONObject()) }.toString(2).toByteArray()

    /** There is no way back from this. */
    suspend fun deleteAccount() { call { post("sicmatik/account/delete", JSONObject()) } }

    /** The accounts you blocked. */
    suspend fun blocked(): Set<String> = call { get("collections/blocks/records?perPage=500") }.items().mapTo(HashSet()) { it.getString("blocked") }

    suspend fun block(playerId: String, on: Boolean) { call { post("sicmatik/block", JSONObject().put("player", playerId).put("blocked", on)) } }

    /** [logId] when it is about what someone wrote there. */
    suspend fun report(playerId: String, logId: String?, reason: String, text: String) {
        call { post("sicmatik/report", JSONObject().put("player", playerId).put("log", logId.orEmpty()).put("reason", reason).put("text", text)) }
    }

    suspend fun group(): Group = group(call { get("collections/groups/records") }.items().first())

    suspend fun updateGroup(id: String, name: String, timezone: String): Group =
        group(call { patch("collections/groups/records/$id", JSONObject().put("name", name).put("timezone", timezone)) })

    /** With an invite code, or with one that hands over a seat from before there were accounts. */
    suspend fun joinGroup(code: String) { call { post("sicmatik/group/join", JSONObject().put("code", code)) } }

    suspend fun leaveGroup() { call { post("sicmatik/group/leave", JSONObject()) } }

    suspend fun removeFromGroup(playerId: String) { call { post("sicmatik/group/remove", JSONObject().put("player", playerId)) } }

    suspend fun newInviteCode() { call { post("sicmatik/group/code", JSONObject()) } }

    /** Your group, and your own seats from before. */
    suspend fun players(): List<Player> =
        call { get("collections/players/records?sort=position&perPage=500") }.items().map(::player)

    suspend fun logsSince(updated: String, page: Int): Page<LogEntry> = since("logs", updated, page, ::logEntry)

    suspend fun reactionsSince(updated: String, page: Int): Page<Reaction> =
        since("reactions", updated, page, ::reaction)

    suspend fun log(id: String): LogEntry = logEntry(call { get("collections/logs/records/$id") })

    suspend fun createLog(entry: LogEntry): LogEntry =
        logEntry(call { post("collections/logs/records", entry.toJson().put("id", entry.id)) })

    suspend fun updateLog(entry: LogEntry): LogEntry =
        logEntry(call { patch("collections/logs/records/${entry.id}", entry.toJson()) })

    suspend fun reaction(id: String): Reaction = reaction(call { get("collections/reactions/records/$id") })

    suspend fun createReaction(r: Reaction): Reaction =
        reaction(call { post("collections/reactions/records", r.toJson().put("id", r.id)) })

    suspend fun updateReaction(r: Reaction): Reaction =
        reaction(call { patch("collections/reactions/records/${r.id}", r.toJson()) })

    /** [walks] is only for pets. */
    suspend fun updatePlayer(id: String, name: String, photoJpeg: ByteArray?, walks: Boolean?): Player =
        player(call { url(api("collections/players/records/$id")).patch(form(name, photoJpeg, walks) {}) })

    suspend fun addPet(name: String, photoJpeg: ByteArray?, walks: Boolean): Player =
        player(call { url(api("collections/players/records")).post(form(name, photoJpeg, walks) { addFormDataPart("kind", "pet") }) })

    private fun form(name: String, photoJpeg: ByteArray?, walks: Boolean?, more: MultipartBody.Builder.() -> Unit): RequestBody =
        MultipartBody.Builder().setType(MultipartBody.FORM).addFormDataPart("name", name).apply {
            if (photoJpeg != null) addFormDataPart("photo", "photo.jpg", photoJpeg.toRequestBody("image/jpeg".toMediaType()))
            if (walks != null) addFormDataPart("walks", "$walks")
            more()
        }.build()

    /** Tells the server where to send this phone's push messages. */
    suspend fun registerDevice(token: String, wants: PushPrefs) {
        val body = JSONObject().put("token", token)
            .put("logs", wants.logs).put("overtakes", wants.overtakes).put("results", wants.results)
            .put("reminders", wants.reminders).put("pets", wants.pets).put("pokes", wants.pokes)
        call { post("sicmatik/device", body) }
    }

    suspend fun forgetDevice(token: String) { call { post("sicmatik/device/forget", JSONObject().put("token", token)) } }

    suspend fun poke(to: String): Poke {
        val answer = call { post("sicmatik/poke", JSONObject().put("to", to)) }
        return when (answer.getString("result")) {
            "sent" -> Poke.Sent
            "soon" -> Poke.TooSoon(answer.getInt("wait"))
            else -> Poke.Unreachable
        }
    }

    suspend fun photo(playerId: String, fileName: String): ByteArray = withContext(Dispatchers.IO) {
        val url = api("files/players/$playerId/$fileName").toHttpUrl().newBuilder().addQueryParameter("token", photoPass()).build()
        client.newCall(Request.Builder().url(url).build()).execute().use {
            if (!it.isSuccessful) throw ApiException(it.code, null)
            it.body.bytes()
        }
    }

    private class Pass(val value: String, val account: String?, val until: Long)
    @Volatile private var pass: Pass? = null

    /** Photos are private. One pass opens all of them, for a short while. */
    private fun photoPass(): String {
        val account = loadToken()
        pass?.takeIf { it.account == account && System.nanoTime() < it.until }?.let { return it.value }
        return callBlocking { post("files/token", JSONObject()) }.getString("token")
            .also { pass = Pass(it, account, System.nanoTime() + TimeUnit.SECONDS.toNanos(60)) }
    }

    /** Live changes for as long as the flow is collected. Fails with an exception when the connection drops. */
    fun live(): Flow<LiveEvent> = callbackFlow {
        val listener = object : EventSourceListener() {
            override fun onEvent(eventSource: EventSource, id: String?, type: String?, data: String) {
                val json = JSONObject(data)
                if (type == "PB_CONNECT") {
                    subscribe(json.getString("clientId")) { error -> if (error == null) trySend(LiveEvent.Connected) else close(error) }
                    return
                }
                val record = json.optJSONObject("record") ?: return
                when (type?.substringBefore('/')) {
                    "logs" -> trySend(LiveEvent.LogChanged(logEntry(record)))
                    "reactions" -> trySend(LiveEvent.ReactionChanged(reaction(record)))
                    "players" -> trySend(
                        if (json.optString("action") == "delete") LiveEvent.PlayerGone(record.getString("id"))
                        else LiveEvent.PlayerChanged(player(record)),
                    )
                    "groups" -> trySend(LiveEvent.GroupChanged(group(record)))
                    "users" -> trySend(LiveEvent.SeatChanged(record.getString("player")))
                }
            }

            override fun onClosed(eventSource: EventSource) {
                close(IOException("live connection closed"))
            }

            override fun onFailure(eventSource: EventSource, t: Throwable?, response: Response?) {
                close(t as? IOException ?: IOException("live connection failed", t))
            }
        }
        val streaming = client.newBuilder().readTimeout(0, TimeUnit.SECONDS).build()
        val source = EventSources.createFactory(streaming)
            .newEventSource(Request.Builder().url(api("realtime")).build(), listener)
        awaitClose { source.cancel() }
    }

    private fun subscribe(clientId: String, done: (IOException?) -> Unit) {
        val topics = JSONArray(listOf("logs/*", "reactions/*", "players/*", "groups/*", "users/*"))
        val body = JSONObject().put("clientId", clientId).put("subscriptions", topics)
        // Runs on the event thread, which must stay free for events.
        Thread {
            try {
                callBlocking { post("realtime", body) }
                done(null)
            } catch (e: IOException) {
                done(e)
            }
        }.start()
    }

    private suspend fun <T> since(collection: String, updated: String, page: Int, read: (JSONObject) -> T): Page<T> {
        val url = api("collections/$collection/records").toHttpUrl().newBuilder()
            .addQueryParameter("filter", "updated >= \"$updated\"")
            .addQueryParameter("sort", "updated,id")
            .addQueryParameter("perPage", "$PAGE_SIZE")
            .addQueryParameter("page", "$page")
            .addQueryParameter("skipTotal", "1")
            .build()
        val items = call { url(url).get() }.items()
        return Page(items.map(read), items.lastOrNull()?.getString("updated"), items.size < PAGE_SIZE)
    }

    private suspend fun call(prepare: Request.Builder.() -> Request.Builder): JSONObject =
        withContext(Dispatchers.IO) { callBlocking(prepare) }

    private fun callBlocking(prepare: Request.Builder.() -> Request.Builder): JSONObject {
        val token = loadToken() ?: throw ApiException(ApiException.SIGNED_OUT, null)
        return try {
            send(Request.Builder().prepare().header("Authorization", token))
        } catch (e: ApiException) {
            // Unless somebody signed in while this was on its way.
            if (e.status == ApiException.SIGNED_OUT && loadToken() == token) saveToken(null)
            throw e
        }
    }

    private fun send(request: Request.Builder): JSONObject =
        client.newCall(request.build()).execute().use { response ->
            val text = response.body.string()
            val json = if (text.startsWith("{")) JSONObject(text) else null
            if (!response.isSuccessful) throw ApiException(response.code, json)
            json ?: JSONObject()
        }

    private fun api(path: String) = "$server/api/$path"
    private fun Request.Builder.get(path: String) = url(api(path)).get()
    private fun Request.Builder.post(path: String, body: JSONObject) = url(api(path)).post(body.asBody())
    private fun Request.Builder.patch(path: String, body: JSONObject) = url(api(path)).patch(body.asBody())
    private fun JSONObject.asBody(): RequestBody = toString().toRequestBody(JSON)

    companion object {
        const val PAGE_SIZE = 500

        /** The version of the terms this app asks people to agree to. The server has the same number in accounts.js. */
        const val TERMS = 1
        private val JSON = "application/json".toMediaType()

        fun client(): OkHttpClient = OkHttpClient.Builder()
            .connectTimeout(10, TimeUnit.SECONDS)
            .readTimeout(15, TimeUnit.SECONDS)
            .pingInterval(25, TimeUnit.SECONDS) // notices a dead connection after switching networks
            .build()
    }
}

private fun JSONObject.items(): List<JSONObject> = getJSONArray("items").let { a -> List(a.length(), a::getJSONObject) }

private fun parseTime(value: String): Long = Instant.parse(value.replace(' ', 'T')).toEpochMilli()

private fun group(json: JSONObject) = Group(
    id = json.getString("id"),
    name = json.optString("name"),
    timezone = json.getString("timezone"),
    inviteCode = json.getString("invite_code"),
)

private fun player(json: JSONObject) = Player(
    id = json.getString("id"),
    name = json.optString("name"),
    isPet = json.optString("kind") == "pet",
    color = (json.optString("color").removePrefix("#").toIntOrNull(16) ?: 0x8A5530) or (0xFF shl 24),
    photo = json.optString("photo"),
    position = json.optInt("position"),
    group = json.getString("group"),
    user = json.optString("user"),
    leftAt = json.optString("left_at").ifEmpty { null }?.let(::parseTime),
    walks = json.optBoolean("walks"),
)

/** The server has no other way to say that there is none. */
private val NO_PIN = Pin(0.0, 0.0)

private fun logEntry(json: JSONObject) = LogEntry(
    id = json.getString("id"),
    playerId = json.getString("player"),
    byId = json.optString("by"),
    type = LogType.of(json.getString("type")),
    at = parseTime(json.getString("at")),
    deleted = json.optBoolean("deleted"),
    rating = json.optInt("rating"),
    size = LogSize.of(json.optString("size")),
    durationSeconds = json.optInt("duration"),
    note = json.optString("note"),
    place = json.optString("place"),
    pin = json.optJSONObject("pin")?.let { Pin(it.getDouble("lat"), it.getDouble("lon")) }?.takeIf { it != NO_PIN },
    doubted = json.optBoolean("doubted"),
    onServer = true,
    updated = json.optString("updated"),
)

private fun reaction(json: JSONObject) = Reaction(
    id = json.getString("id"),
    logId = json.getString("log"),
    playerId = json.getString("player"),
    emoji = json.optString("emoji"),
    stars = json.optInt("stars"),
    deleted = json.optBoolean("deleted"),
    onServer = true,
    updated = json.optString("updated"),
)

private fun LogEntry.toJson(): JSONObject = JSONObject()
    .put("player", playerId).put("type", type.wire)
    .put("at", Instant.ofEpochMilli(at).toString())
    .put("deleted", deleted).put("rating", rating).put("size", size?.wire.orEmpty())
    .put("duration", durationSeconds).put("note", note).put("place", place)
    .put("pin", (pin ?: NO_PIN).let { JSONObject().put("lat", it.lat).put("lon", it.lon) })

private fun Reaction.toJson(): JSONObject = JSONObject()
    .put("log", logId).put("player", playerId).put("emoji", emoji).put("stars", stars).put("deleted", deleted)
