package com.sicmatik.app.data

import com.sicmatik.app.domain.LogEntry
import com.sicmatik.app.domain.LogSize
import com.sicmatik.app.domain.LogType
import com.sicmatik.app.domain.Player
import com.sicmatik.app.domain.Reaction
import java.io.IOException
import java.io.InputStream
import java.security.KeyStore
import java.security.cert.CertificateFactory
import java.time.Instant
import java.util.concurrent.TimeUnit
import javax.net.ssl.SSLContext
import javax.net.ssl.TrustManagerFactory
import javax.net.ssl.X509TrustManager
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
}

/** What this phone wants to be notified about. */
data class PushPrefs(
    val logs: Boolean = true,
    val overtakes: Boolean = true,
    val results: Boolean = true,
    val reminders: Boolean = true,
    /** When nobody has logged the dog for a while. */
    val dog: Boolean = true,
    val pokes: Boolean = true,
) {
    override fun toString() = listOf(logs, overtakes, results, reminders, dog, pokes).joinToString(",") { if (it) "1" else "0" }

    companion object {
        /** Switches that didn't exist yet when it was saved are on. */
        fun parse(saved: String): PushPrefs {
            val on = saved.split(',').map { it == "1" }
            fun at(i: Int) = on.getOrElse(i) { true }
            return PushPrefs(at(0), at(1), at(2), at(3), at(4), at(5))
        }
    }
}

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
}

/** One page of records changed since a point in time. */
class Page<T>(val items: List<T>, val lastUpdated: String?, val isLast: Boolean)

class Api(
    private val server: String,
    private val groupKey: String,
    private val client: OkHttpClient,
    private val loadToken: () -> String?,
    private val saveToken: (String?) -> Unit,
) {
    suspend fun players(): List<Player> =
        call { get("collections/players/records?sort=position&perPage=50") }.items().map(::player)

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

    suspend fun updatePlayer(id: String, name: String?, photoJpeg: ByteArray?): Player {
        val body = MultipartBody.Builder().setType(MultipartBody.FORM).apply {
            if (name != null) addFormDataPart("name", name)
            if (photoJpeg != null) addFormDataPart("photo", "photo.jpg", photoJpeg.toRequestBody("image/jpeg".toMediaType()))
        }.build()
        return player(call { url(api("collections/players/records/$id")).patch(body) })
    }

    /** Tells the server where to send this phone's push messages. */
    suspend fun registerDevice(token: String, playerId: String, wants: PushPrefs) {
        val body = JSONObject().put("token", token).put("player", playerId)
            .put("logs", wants.logs).put("overtakes", wants.overtakes).put("results", wants.results)
            .put("reminders", wants.reminders).put("dog", wants.dog).put("pokes", wants.pokes)
        call { post("sicmatik/device", body) }
    }

    suspend fun poke(from: String, to: String): Poke {
        val answer = call { post("sicmatik/poke", JSONObject().put("from", from).put("to", to)) }
        return when (answer.getString("result")) {
            "sent" -> Poke.Sent
            "soon" -> Poke.TooSoon(answer.getInt("wait"))
            else -> Poke.Unreachable
        }
    }

    suspend fun photo(playerId: String, fileName: String): ByteArray = withContext(Dispatchers.IO) {
        client.newCall(Request.Builder().url(api("files/players/$playerId/$fileName")).build()).execute().use {
            if (!it.isSuccessful) throw ApiException(it.code, null)
            it.body.bytes()
        }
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
                    "players" -> trySend(LiveEvent.PlayerChanged(player(record)))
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
        val topics = JSONArray(listOf("logs/*", "reactions/*", "players/*"))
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
        val token = loadToken() ?: signIn()
        return try {
            send(Request.Builder().prepare().header("Authorization", token))
        } catch (e: ApiException) {
            if (e.status != 401) throw e
            saveToken(null)
            send(Request.Builder().prepare().header("Authorization", signIn()))
        }
    }

    private fun signIn(): String {
        val body = JSONObject().put("identity", "group").put("password", groupKey)
        val token = send(Request.Builder().post("collections/users/auth-with-password", body)).getString("token")
        saveToken(token)
        return token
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
        private val JSON = "application/json".toMediaType()

        /** Trusts exactly one certificate: the server's own. Nothing else, not even public authorities. */
        fun client(certificate: InputStream): OkHttpClient {
            val cert = certificate.use { CertificateFactory.getInstance("X.509").generateCertificate(it) }
            val store = KeyStore.getInstance(KeyStore.getDefaultType()).apply {
                load(null, null)
                setCertificateEntry("sicmatik", cert)
            }
            val trust = TrustManagerFactory.getInstance(TrustManagerFactory.getDefaultAlgorithm())
                .apply { init(store) }.trustManagers.first { it is X509TrustManager } as X509TrustManager
            val tls = SSLContext.getInstance("TLS").apply { init(null, arrayOf(trust), null) }
            return baseClient().sslSocketFactory(tls.socketFactory, trust).build()
        }

        fun baseClient(): OkHttpClient.Builder = OkHttpClient.Builder()
            .connectTimeout(10, TimeUnit.SECONDS)
            .readTimeout(15, TimeUnit.SECONDS)
            .pingInterval(25, TimeUnit.SECONDS) // notices a dead connection after switching networks
    }
}

private fun JSONObject.items(): List<JSONObject> = getJSONArray("items").let { a -> List(a.length(), a::getJSONObject) }

private fun parseTime(value: String): Long = Instant.parse(value.replace(' ', 'T')).toEpochMilli()

private fun player(json: JSONObject) = Player(
    id = json.getString("id"),
    name = json.optString("name"),
    isDog = json.optString("kind") == "dog",
    color = (json.optString("color").removePrefix("#").toIntOrNull(16) ?: 0x8A5530) or (0xFF shl 24),
    photo = json.optString("photo"),
    position = json.optInt("position"),
)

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
    onServer = true,
    updated = json.optString("updated"),
)

private fun reaction(json: JSONObject) = Reaction(
    id = json.getString("id"),
    logId = json.getString("log"),
    playerId = json.getString("player"),
    emoji = json.getString("emoji"),
    deleted = json.optBoolean("deleted"),
    onServer = true,
    updated = json.optString("updated"),
)

private fun LogEntry.toJson(): JSONObject = JSONObject()
    .put("player", playerId).put("by", byId).put("type", type.wire)
    .put("at", Instant.ofEpochMilli(at).toString())
    .put("deleted", deleted).put("rating", rating).put("size", size?.wire.orEmpty())
    .put("duration", durationSeconds).put("note", note)

private fun Reaction.toJson(): JSONObject = JSONObject()
    .put("log", logId).put("player", playerId).put("emoji", emoji).put("deleted", deleted)
