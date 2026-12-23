package com.sicmatik.app

import java.io.File
import java.net.ServerSocket
import java.net.Socket
import java.security.KeyFactory
import java.security.Signature
import java.security.spec.PKCS8EncodedKeySpec
import java.util.Base64
import kotlin.concurrent.thread
import org.json.JSONObject
import org.junit.Assume.assumeTrue

/** A throwaway PocketBase with the real schema, and a stand-in for Google. Needs PB_BIN, the path to the pocketbase binary. */
class TestServer(private val port: Int) {
    val url = "http://127.0.0.1:$port"
    private lateinit var dir: File
    private lateinit var google: Google
    private val log get() = File(dir.path + ".log")
    private var process: Process? = null

    /** Signs like Google does, and publishes the certificate to check it with. */
    private class Google(dir: File) {
        private val key = File(dir, "google.key")
        private val certificate = File(dir, "google.pem").also {
            ProcessBuilder("openssl", "req", "-x509", "-newkey", "rsa:2048", "-nodes", "-days", "2", "-subj", "/CN=test", "-keyout", "$key", "-out", "$it")
                .redirectErrorStream(true).redirectOutput(File(dir, "openssl.log")).start().waitFor()
        }
        private val socket = ServerSocket(0)
        val url = "http://127.0.0.1:${socket.localPort}/certs"

        init {
            val body = JSONObject().put("a", certificate.readText()).toString()
            val answer = "HTTP/1.1 200 OK\r\nContent-Type: application/json\r\nCache-Control: max-age=3600\r\nContent-Length: ${body.length}\r\nConnection: close\r\n\r\n$body"
            thread(isDaemon = true) {
                while (!socket.isClosed) runCatching {
                    socket.accept().use {
                        val asked = it.getInputStream().bufferedReader()
                        while (!asked.readLine().isNullOrEmpty()) Unit
                        it.getOutputStream().write(answer.toByteArray())
                    }
                }
            }
        }

        fun sign(who: String): String {
            fun part(bytes: ByteArray) = Base64.getUrlEncoder().withoutPadding().encodeToString(bytes)
            val now = System.currentTimeMillis() / 1000
            val header = JSONObject().put("alg", "RS256").put("kid", "a").put("typ", "JWT")
            val claims = JSONObject().put("iss", "https://accounts.google.com").put("aud", CLIENT).put("sub", who).put("iat", now).put("exp", now + 3600)
            val input = part("$header".toByteArray()) + "." + part("$claims".toByteArray())
            val pem = key.readLines().filter { !it.startsWith("-") }.joinToString("")
            val signature = Signature.getInstance("SHA256withRSA").apply {
                initSign(KeyFactory.getInstance("RSA").generatePrivate(PKCS8EncodedKeySpec(Base64.getDecoder().decode(pem))))
                update(input.toByteArray())
            }.sign()
            return "$input.${part(signature)}"
        }

        fun close() = socket.close()
    }

    /** What the phone would get from Google after [who] picked their account. */
    fun idToken(who: String) = google.sign(who)

    private fun pocketbase(vararg args: String): Process {
        val root = File(System.getProperty("user.dir")!!).resolve("../../server").canonicalPath
        return ProcessBuilder(
            System.getenv("PB_BIN"), *args, "--dir=$dir/data", "--hooksDir=$root/pb_hooks",
            "--migrationsDir=$root/pb_migrations", "--automigrate=false",
        ).redirectErrorStream(true).redirectOutput(log).apply {
            environment()["GOOGLE_CLIENT_ID"] = CLIENT
            environment()["GOOGLE_CERTS_URL"] = google.url
        }.start()
    }

    fun create() {
        assumeTrue("PB_BIN is not set", System.getenv("PB_BIN") != null)
        dir = File.createTempFile("sicmatik", "pb").apply { delete(); mkdirs() }
        google = Google(dir)
        pocketbase("migrate", "up").waitFor()
        start()
    }

    fun start() {
        process = pocketbase("serve", "--http=127.0.0.1:$port")
        repeat(100) { if (runCatching { Socket("127.0.0.1", port).close() }.isSuccess) return; Thread.sleep(50) }
        error("server did not start: ${log.readText()}")
    }

    /** Every registered phone with its notification switches, straight from the database. */
    fun devices(): List<String> = ProcessBuilder(
        "sqlite3", "-readonly", "$dir/data/data.db",
        "select token||' '||logs||overtakes||results||reminders||pets||pokes from devices order by token",
    ).start().inputStream.bufferedReader().readLines()

    /** Straight into the database, or out of it. */
    fun sql(text: String): String = ProcessBuilder("sqlite3", "-cmd", ".timeout 3000", "$dir/data/data.db", text)
        .redirectErrorStream(true).start().inputStream.bufferedReader().readText().trim()

    fun stop() {
        process?.run { destroy(); waitFor() }
    }

    fun destroy() {
        stop()
        if (::google.isInitialized) google.close()
        if (::dir.isInitialized) { dir.deleteRecursively(); log.delete() }
    }

    private companion object { const val CLIENT = "test-client.apps.googleusercontent.com" }
}
