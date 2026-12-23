package com.sicmatik.app

import java.io.File
import java.net.Socket
import org.junit.Assume.assumeTrue

/** A throwaway PocketBase with the real schema. Needs PB_BIN, the path to the pocketbase binary. */
class TestServer(private val port: Int) {
    val url = "http://127.0.0.1:$port"
    private lateinit var dir: File
    private val log get() = File(dir.path + ".log")
    private var process: Process? = null

    private fun pocketbase(vararg args: String): Process {
        val root = File(System.getProperty("user.dir")!!).resolve("../../server").canonicalPath
        return ProcessBuilder(
            System.getenv("PB_BIN"), *args, "--dir=$dir", "--hooksDir=$root/pb_hooks",
            "--migrationsDir=$root/pb_migrations", "--automigrate=false",
        ).redirectErrorStream(true).redirectOutput(log).start()
    }

    fun create() {
        assumeTrue("PB_BIN is not set", System.getenv("PB_BIN") != null)
        dir = File.createTempFile("sicmatik", "pb").apply { delete(); mkdirs() }
        pocketbase("migrate", "up").waitFor()
        pocketbase("group-key", KEY).waitFor()
        start()
    }

    fun start() {
        process = pocketbase("serve", "--http=127.0.0.1:$port")
        repeat(100) { if (runCatching { Socket("127.0.0.1", port).close() }.isSuccess) return; Thread.sleep(50) }
        error("server did not start: ${log.readText()}")
    }

    /** Every registered phone with its notification switches, straight from the database. */
    fun devices(): List<String> =
        ProcessBuilder("sqlite3", "-readonly", "$dir/data.db", "select token||' '||logs||overtakes||results||reminders||dog||pokes from devices order by token")
            .start().inputStream.bufferedReader().readLines()

    fun stop() {
        process?.run { destroy(); waitFor() }
    }

    fun destroy() {
        stop()
        if (::dir.isInitialized) { dir.deleteRecursively(); log.delete() }
    }

    companion object { const val KEY = "test-key-123" }
}
