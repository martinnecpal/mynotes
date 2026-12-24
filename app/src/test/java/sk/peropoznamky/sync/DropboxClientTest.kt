package sk.peropoznamky.sync

import org.json.JSONObject
import org.junit.After
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.net.InetAddress
import java.net.ServerSocket
import java.net.Socket
import java.util.Locale
import kotlin.concurrent.thread

/** Klient proti miestnemu HTTP serveru s odpoveďami podľa dokumentácie Dropboxu. */
class DropboxClientTest {
    private class Request(val path: String, val auth: String?, val arg: String?, val body: ByteArray)

    private val requests = ArrayList<Request>()
    private var answer: (Request) -> Pair<Int, ByteArray> = { 200 to "{}".toByteArray() }
    private var tokens = 0
    private val server = ServerSocket(0, 10, InetAddress.getByName("127.0.0.1")).also { srv ->
        thread(isDaemon = true) {
            while (!srv.isClosed) runCatching { srv.accept().use(::handle) }
        }
    }
    private val url = "http://127.0.0.1:${server.localPort}"
    private val client = DropboxClient("kluc", "obnova", hosts = DropboxClient.Hosts(url, url, url))

    private fun handle(socket: Socket) {
        val input = socket.getInputStream().buffered()
        fun line() = buildString { while (true) { val c = input.read(); if (c < 0 || c == 10) break; if (c != 13) append(c.toChar()) } }
        val path = line().split(" ")[1]
        val headers = generateSequence { line().takeIf { it.isNotEmpty() } }.associate { it.substringBefore(":").lowercase() to it.substringAfter(":").trim() }
        val body = input.readNBytes(headers["content-length"]?.toInt() ?: 0)
        val r = Request(path, headers["authorization"], headers["dropbox-api-arg"], body)
        val (code, data) = if (path == "/oauth2/token") token(r) else { requests.add(r); answer(r) }
        socket.getOutputStream().apply {
            write("HTTP/1.1 $code X\r\nContent-Length: ${data.size}\r\nConnection: close\r\n\r\n".toByteArray())
            write(data)
            flush()
        }
    }

    private var tokenAnswer: Pair<Int, String>? = null
    private fun token(r: Request): Pair<Int, ByteArray> {
        assertTrue("client_id=kluc" in String(r.body))
        tokens++
        return (tokenAnswer ?: (200 to """{"access_token":"t$tokens","refresh_token":"novy","account_id":"dbid:1"}""")).let { it.first to it.second.toByteArray() }
    }

    private fun json(s: String) = 200 to s.toByteArray()

    @After fun stop() = server.close()

    @Test fun contentHashOfEmptyAndMultiBlock() {
        assertEquals("e3b0c44298fc1c149afbf4c8996fb92427ae41e4649b934ca495991b7852b855", ContentHash.of(ByteArray(0)))
        val sha = { b: ByteArray -> java.security.MessageDigest.getInstance("SHA-256").digest(b) }
        val data = ByteArray(5 * 1024 * 1024) { it.toByte() }
        val mb4 = 4 * 1024 * 1024
        val expected = sha(sha(data.copyOfRange(0, mb4)) + sha(data.copyOfRange(mb4, data.size)))
        assertEquals(expected.joinToString("") { "%02x".format(it) }, ContentHash.of(data))
    }

    @Test fun listFollowsPagesAndIgnoresOtherFiles() {
        answer = { r ->
            if (r.path.endsWith("/continue")) json("""{"entries":[{".tag":"file","name":"b.ppn","path_lower":"/b.ppn","content_hash":"h2","rev":"r2"},{".tag":"deleted","name":"a.ppn","path_lower":"/a.ppn"}],"cursor":"c2","has_more":false}""")
            else json("""{"entries":[{".tag":"file","name":"a.ppn","path_lower":"/a.ppn","content_hash":"h1","rev":"r1"},{".tag":"file","name":"b (conflicted copy).ppn","path_lower":"/b (conflicted copy).ppn","content_hash":"x","rev":"x"}],"cursor":"c1","has_more":true}""")
        }
        assertEquals(listOf("b" to "r2"), client.list().notes.map { it.id to it.rev })
        assertEquals("c2", client.cursor)
        assertEquals("c1", JSONObject(String(requests[1].body)).getString("cursor"))
    }

    @Test fun foldersAreProjects() {
        fun folder(path: String, name: String) = """{".tag":"folder","name":"$name","path_lower":"$path"}"""
        fun file(path: String) = """{".tag":"file","name":"${path.substringAfterLast('/')}","path_lower":"$path","content_hash":"h","rev":"r"}"""
        val entries = listOf(
            folder("/práca", "Práca"), folder("/prázdny", "Prázdny"), folder("/debug", "debug"), folder("/práca/vnorený", "Vnorený"),
            file("/a.ppn"), file("/práca/b.ppn"), file("/debug/c.ppn"), file("/práca/vnorený/d.ppn"),
        )
        answer = { json("""{"entries":$entries,"cursor":"c","has_more":false}""") }
        val l = client.list()
        assertTrue(JSONObject(String(requests[0].body)).getBoolean("recursive"))
        assertEquals(setOf("Práca", "Prázdny"), l.projects)
        assertEquals(setOf("a", "Práca/b"), l.notes.map { it.id }.toSet())
    }

    @Test fun projectNameInHeaderIsAscii() {
        answer = { json("""{"content_hash":"h","rev":"r1"}""") }
        client.upload("Práca/a", byteArrayOf(1), null)
        assertTrue(requests[0].arg!!.all { it.code < 0x7f })
        assertEquals("/Práca/a.ppn", JSONObject(requests[0].arg!!).getString("path"))
    }

    @Test fun projectWithForeignFilesIsNotDeleted() {
        answer = { json("""{"entries":[{".tag":"file","name":"faktura.pdf"}],"cursor":"c","has_more":false}""") }
        assertFalse(client.deleteProject("Práca"))
        assertEquals(1, requests.size)
        answer = { json("""{"entries":[],"cursor":"c","has_more":false}""") }
        assertTrue(client.deleteProject("Práca"))
        assertEquals("/2/files/delete_v2", requests.last().path)
        answer = { 409 to """{"error_summary":"path/not_found/."}""".toByteArray() }
        assertTrue(client.deleteProject("Práca"))
        answer = { 409 to """{"error_summary":"path/conflict/folder/."}""".toByteArray() }
        client.createProject("Práca") // už existuje, nie je to chyba
    }

    @Test fun missingSubfolderIsCreated() {
        var created = false
        answer = { r ->
            when {
                r.path.endsWith("/create_folder_v2") -> { created = true; json("{}") }
                r.path.endsWith("/upload") -> json("""{"content_hash":"h","rev":"r1"}""")
                created -> json("""{"entries":[],"cursor":"c","has_more":false}""")
                else -> 409 to """{"error_summary":"path/not_found/.."}""".toByteArray()
            }
        }
        val c = DropboxClient("kluc", "obnova", "/debug", DropboxClient.Hosts(url, url, url))
        assertTrue(c.list().notes.isEmpty())
        assertEquals("c", c.cursor)
        c.upload("a", byteArrayOf(1), null)
        assertEquals("/debug/a.ppn", JSONObject(requests.last().arg!!).getString("path"))
    }

    @Test fun uploadSendsRevisionAndReportsConflict() {
        answer = { json("""{"name":"a.ppn","content_hash":"h","rev":"r9"}""") }
        assertEquals("r9", client.upload("a", byteArrayOf(1, 2), "r8")?.rev)
        val arg = JSONObject(requests[0].arg!!)
        assertEquals("/a.ppn", arg.getString("path"))
        assertEquals("r8", arg.getJSONObject("mode").getString("update"))
        assertFalse(arg.getBoolean("autorename"))
        assertArrayEquals(byteArrayOf(1, 2), requests[0].body)

        answer = { 409 to """{"error_summary":"path/conflict/file/..","error":{}}""".toByteArray() }
        assertNull(client.upload("a", byteArrayOf(1), "r8"))
    }

    @Test fun downloadChecksContent() {
        val data = byteArrayOf(5, 6, 7)
        answer = { 200 to data }
        assertArrayEquals(data, client.download(RemoteFile("a", ContentHash.of(data), "r1")))
        assertEquals("rev:r1", JSONObject(requests[0].arg!!).getString("path"))
        val failed = runCatching { client.download(RemoteFile("a", "iny", "r1")) }
        assertTrue(failed.isFailure)
    }

    @Test fun deleteOfChangedFileIsRefused() {
        answer = { 409 to """{"error_summary":"path_write/conflict/file/"}""".toByteArray() }
        assertFalse(client.delete(RemoteFile("a", "h", "r1")))
        assertEquals("r1", JSONObject(String(requests[0].body)).getString("parent_rev"))
    }

    @Test fun expiredAccessTokenIsRefreshedOnce() {
        answer = { r -> if (r.auth == "Bearer t1" && requests.size > 1) 401 to "expired_access_token".toByteArray() else json("""{"email":"a@b.sk"}""") }
        client.accountEmail()
        assertEquals("a@b.sk", client.accountEmail())
        assertEquals(listOf("Bearer t1", "Bearer t1", "Bearer t2"), requests.map { it.auth })
        assertEquals("null", String(requests[0].body))
    }

    @Test fun spaceUsageOfPersonalAndTeamAccount() {
        answer = { json("""{"used":1073741824,"allocation":{".tag":"individual","allocated":5368709120}}""") }
        val s = client.spaceUsage()!!
        assertEquals("/2/users/get_space_usage", requests[0].path)
        assertEquals(0.2f, s.usedFraction, 0.001f)
        assertEquals(listOf("1 GB", "5 GB", "4 GB"), listOf(s.used, s.total, s.free).map(SpaceUsage::format))

        answer = { json("""{"used":10,"allocation":{".tag":"team","used":300,"allocated":1000}}""") }
        assertEquals(SpaceUsage(300, 1000), client.spaceUsage())
        answer = { json("""{"used":10,"allocation":{".tag":"other"}}""") }
        assertNull(client.spaceUsage())
    }

    @Test fun spaceFormatAndOverfullAccount() {
        assertEquals("1,5 GB", SpaceUsage.format(1536L * 1024 * 1024, Locale("sk")))
        assertEquals("1.5 GB", SpaceUsage.format(1536L * 1024 * 1024, Locale.ENGLISH))
        assertEquals("2 GB", SpaceUsage.format(2048L * 1024 * 1024, Locale.ENGLISH))
        assertEquals("0,5 MB", SpaceUsage.format(512L * 1024, Locale("sk")))
        val over = SpaceUsage(600, 500)
        assertEquals(0L, over.free)
        assertEquals(1f, over.usedFraction, 0f)
    }

    @Test(expected = DropboxAuthException::class) fun revokedAccessNeedsNewLogin() {
        tokenAnswer = 400 to """{"error":"invalid_grant"}"""
        client.list()
    }

    @Test fun codeIsExchangedForTokens() {
        val t = DropboxClient.exchangeCode("kluc", "kod", "overenie", DropboxClient.Hosts(url, url, url))
        assertEquals("novy", t.refreshToken)
        assertEquals("dbid:1", t.accountId)
    }

    @Test(timeout = 5000) fun waitingCanBeInterrupted() {
        // Prerušiť hneď po prijatí požiadavky: klient ešte nemusí čítať odpoveď a jedno disconnect() by nestačilo.
        val arrived = java.util.concurrent.CountDownLatch(1)
        answer = { arrived.countDown(); Thread.sleep(10_000); json("{}") }
        val result = java.util.concurrent.CompletableFuture<Result<*>>()
        thread(isDaemon = true) { result.complete(runCatching { client.waitForChange("c") }) }
        arrived.await()
        client.waitCanceller()()
        assertTrue(result.get().exceptionOrNull() is java.io.IOException)
    }

    @Test(timeout = 5000) fun cancellingFinishedWaitDoesNothing() {
        answer = { json("""{"changes":false}""") }
        client.waitForChange("c")
        client.waitCanceller()()
    }

    @Test fun longpollReturnsBackoff() {
        answer = { json("""{"changes":true,"backoff":7}""") }
        val c = client.waitForChange("c")
        assertTrue(c.changed)
        assertEquals(7, c.pauseS)
        answer = { json("""{"changes":false}""") }
        assertFalse(client.waitForChange("c").changed)
        assertNull(requests[0].auth)
    }
}
