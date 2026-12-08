package com.recoveredfitness.backend

import com.recoveredfitness.core.sync.SyncContractJson
import java.io.File
import java.util.UUID
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Assume
import org.junit.Test

/** Runs the real scripts/backup.sh and scripts/restore.sh with the PostgreSQL client tools, then serves the restored database. */
class BackupRestoreTest {
    private fun script(name: String) = File("../scripts/$name").absoluteFile

    private fun run(env: Map<String, String>, vararg cmd: String): Pair<Int, String> {
        val pb = ProcessBuilder(*cmd).redirectErrorStream(true)
        pb.environment().putAll(env)
        val p = pb.start(); val out = p.inputStream.bufferedReader().readText()
        return p.waitFor() to out
    }

    @Test fun backupThenRestoreIntoNewDatabaseReproducesAllData() {
        Pg.require()
        val (toolDir, tried) = Pg.clientToolDir()
        if (toolDir == null) {
            val why = "ENVIRONMENTALLY BLOCKED: no PostgreSQL client tools (pg_dump, pg_restore, psql, createdb) found. Tried: " +
                tried.ifEmpty { listOf("nothing") }.joinToString("; ") +
                ". Set BACKEND_TEST_PG_BIN or PG_DUMP, or run scripts/fetch-postgres-tools.sh."
            // CI and acceptance runs set BACKEND_TEST_REQUIRE_PG_TOOLS=true so a missing tool is a failure, not a skip.
            check(System.getenv("BACKEND_TEST_REQUIRE_PG_TOOLS") != "true") { why }
            Assume.assumeTrue(why, false)
        }
        val jdbc = Pg.freshDatabase()
        val dbName = jdbc.substringAfterLast('/')
        val hostPort = jdbc.removePrefix("jdbc:postgresql://").substringBefore('/')
        val env = mapOf("PGHOST" to hostPort.substringBefore(':'), "PGPORT" to hostPort.substringAfter(':'), "PGUSER" to Pg.user, "PGPASSWORD" to Pg.password, "PG_BIN" to toolDir!!.path)
        val act = Fixtures.activity()
        val restoredName = "r_" + UUID.randomUUID().toString().replace("-", "")
        val dump = File.createTempFile("backend-backup", ".dump").also { it.delete() }

        val account: Account
        BackendServer(Pg.config(jdbc)).start().use { s ->
            val http = Client("http://127.0.0.1:${s.port}")
            account = http.register("ann@example.com")
            assertEquals(200, http.post("/api/v1/sync/push", Fixtures.push("phone-1", Fixtures.create(act)), account.access).status)
            assertEquals(201, http.post("/api/v1/goals", JSONObject().put("name", "10k"), account.access).status)
        }

        val (bc, bout) = run(env + ("PGDATABASE" to dbName), script("backup.sh").path, dump.path)
        assertEquals(bout, 0, bc); assertTrue(dump.length() > 0)
        val (rc, rout) = run(env, script("restore.sh").path, dump.path, restoredName)
        assertEquals(rout, 0, rc)
        // Restoring over an existing database must be refused.
        assertEquals(3, run(env, script("restore.sh").path, dump.path, restoredName).first)

        val restoredJdbc = jdbc.substringBeforeLast('/') + "/" + restoredName
        BackendServer(Pg.config(restoredJdbc)).start().use { s ->
            val http = Client("http://127.0.0.1:${s.port}")
            val again = http.login("ann@example.com")
            val feed = SyncContractJson.changesResponse(http.get("/api/v1/sync/changes", again.access).json)
            assertEquals(act.id, feed.changes.single().id)
            assertEquals(act.contentHash, SyncContractJson.contentHash(feed.changes.single().activity!!.let { a -> a.copy(streams = a.streams!!.sortedBy { st -> act.streams!!.map { x -> x.kind }.indexOf(st.kind) }) }))
            assertEquals(1, http.get("/api/v1/goals", again.access).json.getJSONArray("items").length())
            // Existing sessions were part of the backup, so the old token still works too.
            assertEquals(200, http.get("/api/v1/account", account.access).status)
        }
        dump.delete()
    }
}
