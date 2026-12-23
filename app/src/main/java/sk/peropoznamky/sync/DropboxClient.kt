package sk.peropoznamky.sync

import org.json.JSONObject
import sk.peropoznamky.model.NoteRepository
import sk.peropoznamky.model.Project
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder
import java.security.MessageDigest
import java.security.SecureRandom
import java.util.Base64

class DropboxException(val status: Int, message: String) : IOException(message)

/** Prístup bol zrušený alebo vypršal – treba sa znova prihlásiť. */
class DropboxAuthException(message: String) : IOException(message)

/** Prihlásenie OAuth 2 s PKCE: bez tajného kľúča, používateľ skopíruje kód zo stránky Dropboxu. */
object DropboxAuth {
    class Tokens(val refreshToken: String, val accountId: String)

    fun newVerifier(): String {
        val b = ByteArray(48).also { SecureRandom().nextBytes(it) }
        return base64(b)
    }

    fun authorizeUrl(appKey: String, verifier: String): String {
        val challenge = base64(MessageDigest.getInstance("SHA-256").digest(verifier.toByteArray()))
        return "https://www.dropbox.com/oauth2/authorize?" + form(
            "client_id" to appKey, "response_type" to "code", "token_access_type" to "offline",
            "code_challenge" to challenge, "code_challenge_method" to "S256",
        )
    }

    private fun base64(b: ByteArray) = Base64.getUrlEncoder().withoutPadding().encodeToString(b)
}

private fun form(vararg p: Pair<String, String>) =
    p.joinToString("&") { (k, v) -> "$k=" + URLEncoder.encode(v, "UTF-8") }

/** Malý klient Dropbox HTTP API. Poznámky sú v [folder] (prázdny = koreň priečinka aplikácie) ako <id>.ppn, projekty sú jeho podpriečinky. */
class DropboxClient(
    private val appKey: String,
    private val refreshToken: String,
    private val folder: String = "",
    private val hosts: Hosts = Hosts(),
) : RemoteStore {
    class Hosts(
        val api: String = "https://api.dropboxapi.com",
        val content: String = "https://content.dropboxapi.com",
        val notify: String = "https://notify.dropboxapi.com",
    )

    private var accessToken: String? = null

    /** Jedno čakanie na zmeny a jeho spojenie. */
    private class Wait(val connection: HttpURLConnection) {
        @Volatile var cancelled = false
        @Volatile var done = false
    }

    @Volatile private var waiting: Wait? = null

    /** Pozícia po poslednom [list]; [waitForChange] čaká na zmeny od nej. */
    var cursor: String? = null
        private set

    override fun list(): RemoteListing {
        // Kľúč = path_lower; iba v ňom má Dropbox celú cestu vždy v rovnakom tvare.
        val found = LinkedHashMap<String, JSONObject>()
        var page = firstPage()
        while (true) {
            val entries = page.getJSONArray("entries")
            for (i in 0 until entries.length()) {
                val e = entries.getJSONObject(i)
                val path = e.getString("path_lower")
                if (e.getString(".tag") == "deleted") found.keys.removeAll { it == path || it.startsWith("$path/") }
                else found[path] = e
            }
            val next = page.getString("cursor")
            if (!page.getBoolean("has_more")) {
                cursor = next
                return listing(found)
            }
            page = rpc("files/list_folder/continue", JSONObject().put("cursor", next))
        }
    }

    /** Vyberie projekty (priečinky prvej úrovne) a poznámky v nich a v koreni; ostatné ignoruje. */
    private fun listing(entries: Map<String, JSONObject>): RemoteListing {
        val root = folder.lowercase()
        val projects = HashMap<String, String>() // cesta priečinka -> projekt
        for ((path, e) in entries) {
            val name = e.getString("name")
            if (e.getString(".tag") == "folder" && path.substringBeforeLast('/') == root && Project.isValid(name)) projects[path] = name
        }
        val notes = entries.mapNotNull { (path, e) ->
            if (e.getString(".tag") != "file") return@mapNotNull null
            val id = NoteRepository.idOf(e.getString("name")) ?: return@mapNotNull null
            val parent = path.substringBeforeLast('/')
            val project = if (parent == root) Project.NONE else projects[parent] ?: return@mapNotNull null
            remoteFile(Project.key(project, id), e)
        }
        return RemoteListing(notes, projects.values.toSet())
    }

    override fun createProject(name: String) {
        try {
            rpc("files/create_folder_v2", JSONObject().put("path", "$folder/$name"))
        } catch (e: DropboxException) {
            if (e.status != 409 || "conflict/folder" !in e.message.orEmpty()) throw e
        }
    }

    override fun deleteProject(name: String): Boolean {
        val path = "$folder/$name"
        return try {
            // Mazanie priečinka zmaže všetko v ňom, preto sa najprv overí, že je prázdny.
            val rest = rpc("files/list_folder", JSONObject().put("path", path))
            if (rest.getJSONArray("entries").length() > 0 || rest.getBoolean("has_more")) return false
            rpc("files/delete_v2", JSONObject().put("path", path))
            true
        } catch (e: DropboxException) {
            if (e.status == 409 && "not_found" in e.message.orEmpty()) true else throw e
        }
    }

    private fun firstPage(): JSONObject {
        val arg = JSONObject().put("path", folder).put("limit", 2000).put("recursive", true)
        return try {
            rpc("files/list_folder", arg)
        } catch (e: DropboxException) {
            if (folder.isEmpty() || e.status != 409 || "not_found" !in e.message.orEmpty()) throw e
            rpc("files/create_folder_v2", JSONObject().put("path", folder))
            rpc("files/list_folder", arg)
        }
    }

    override fun download(file: RemoteFile): ByteArray {
        val arg = JSONObject().put("path", "rev:${file.rev}")
        val bytes = authorized { token ->
            post("${hosts.content}/2/files/download", null, "Authorization" to "Bearer $token", "Dropbox-API-Arg" to arg.toString())
        }
        if (ContentHash.of(bytes) != file.hash) throw IOException("Stiahnutý súbor je neúplný")
        return bytes
    }

    override fun upload(id: String, bytes: ByteArray, rev: String?): RemoteFile? {
        val mode = if (rev == null) JSONObject().put(".tag", "add") else JSONObject().put(".tag", "update").put("update", rev)
        val arg = JSONObject().put("path", path(id)).put("mode", mode).put("autorename", false).put("mute", true)
        return try {
            val answer = authorized { token ->
                post(
                    "${hosts.content}/2/files/upload", bytes, "Authorization" to "Bearer $token",
                    "Dropbox-API-Arg" to headerJson(arg), "Content-Type" to "application/octet-stream",
                )
            }
            remoteFile(id, JSONObject(String(answer)))
        } catch (e: DropboxException) {
            if (e.status == 409 && "conflict" in e.message.orEmpty()) null else throw e
        }
    }

    override fun delete(file: RemoteFile): Boolean = try {
        rpc("files/delete_v2", JSONObject().put("path", path(file.id)).put("parent_rev", file.rev))
        true
    } catch (e: DropboxException) {
        // Súbor medzitým niekto zmenil alebo zmazal; rozhodne ďalšia synchronizácia.
        if (e.status == 409 && ("conflict" in e.message.orEmpty() || "not_found" in e.message.orEmpty())) false else throw e
    }

    /** [changed] = niečo sa zmenilo; [pauseS] = koľko sekúnd žiada Dropbox počkať pred ďalším volaním. */
    class Change(val changed: Boolean, val pauseS: Int)

    /** Čaká (jedno volanie, najviac asi 6 minút), kým sa v Dropboxe niečo nezmení. */
    fun waitForChange(cursor: String): Change {
        val body = JSONObject().put("cursor", cursor).put("timeout", LONGPOLL_S).toString().toByteArray()
        var wait: Wait? = null
        val answer = try {
            post("${hosts.notify}/2/files/list_folder/longpoll", body, "Content-Type" to "application/json", readTimeoutMs = (LONGPOLL_S + 100) * 1000) { c ->
                wait = Wait(c).also { waiting = it }
            }
        } catch (e: RuntimeException) {
            // disconnect() z iného vlákna môže spojenie zhodiť aj inou chybou než IOException.
            if (wait?.cancelled == true) throw IOException("Čakanie zrušené", e) else throw e
        } finally {
            wait?.done = true
        }
        val o = JSONObject(String(answer))
        return Change(o.getBoolean("changes"), o.optInt("backoff", 0))
    }

    /**
     * Vráti akciu, ktorá preruší práve prebiehajúce čakanie (nie neskoršie) a skončí až s ním. Nevolať na hlavnom vlákne.
     * Opakuje sa, lebo disconnect() počas pripájania alebo tesne pred čítaním odpovede nemá účinok.
     */
    fun waitCanceller(): () -> Unit {
        val w = waiting
        return {
            w?.cancelled = true
            while (w?.done == false) {
                try {
                    w.connection.disconnect()
                } catch (_: RuntimeException) {
                    // súbeh s čakajúcim vláknom; o chvíľu sa skúsi znova
                }
                Thread.sleep(CANCEL_RETRY_MS)
            }
        }
    }

    fun accountEmail(): String = rpc("users/get_current_account", null).getString("email")

    /** Obsadené a celkové miesto účtu (pri tímovom účte celého tímu); null, ak ho Dropbox neuvádza. */
    fun spaceUsage(): SpaceUsage? {
        val o = rpc("users/get_space_usage", null)
        val allocation = o.getJSONObject("allocation")
        val total = allocation.optLong("allocated", 0)
        if (total <= 0) return null
        val used = if (allocation.getString(".tag") == "team") allocation.getLong("used") else o.getLong("used")
        return SpaceUsage(used, total)
    }

    /** Zruší prístup tohto zariadenia. */
    fun revoke() { rpc("auth/token/revoke", null) }

    private fun path(id: String) = "$folder/$id${NoteRepository.EXT}"

    private fun remoteFile(id: String, e: JSONObject) = RemoteFile(id, e.getString("content_hash"), e.getString("rev"))

    /** Hlavička HTTP smie mať iba ASCII; diakritika v názve projektu sa zapíše ako \\uXXXX. */
    private fun headerJson(o: JSONObject) = buildString {
        for (c in o.toString()) if (c.code < 0x7f) append(c) else append("\\u%04x".format(c.code))
    }

    private fun rpc(name: String, arg: JSONObject?): JSONObject {
        val answer = authorized { token ->
            post("${hosts.api}/2/$name", (arg?.toString() ?: "null").toByteArray(), "Authorization" to "Bearer $token", "Content-Type" to "application/json")
        }
        val text = String(answer)
        return if (text.startsWith("{")) JSONObject(text) else JSONObject()
    }

    /** Prístupový token platí pár hodín; pri 401 sa raz obnoví. */
    private fun <T> authorized(call: (String) -> T): T {
        accessToken?.let { t ->
            try {
                return call(t)
            } catch (e: DropboxException) {
                if (e.status != 401) throw e
            }
        }
        val fresh = refresh()
        accessToken = fresh
        try {
            return call(fresh)
        } catch (e: DropboxException) {
            // Zlé oprávnenie (missing_scope) je chyba nastavenia, nie odhlásenie.
            if (e.status == 401 && "missing_scope" !in e.message.orEmpty()) throw DropboxAuthException(e.message.orEmpty())
            throw e
        }
    }

    private fun refresh(): String = try {
        token(hosts, "grant_type" to "refresh_token", "refresh_token" to refreshToken, "client_id" to appKey).getString("access_token")
    } catch (e: DropboxException) {
        if ("invalid_grant" in e.message.orEmpty()) throw DropboxAuthException(e.message.orEmpty()) else throw e
    }

    companion object {
        private const val LONGPOLL_S = 300
        private const val CANCEL_RETRY_MS = 50L

        /** Vymení kód, ktorý používateľ skopíroval, za trvalý token. */
        fun exchangeCode(appKey: String, code: String, verifier: String, hosts: Hosts = Hosts()): DropboxAuth.Tokens {
            val t = token(hosts, "grant_type" to "authorization_code", "code" to code, "client_id" to appKey, "code_verifier" to verifier)
            return DropboxAuth.Tokens(t.getString("refresh_token"), t.getString("account_id"))
        }

        private fun token(hosts: Hosts, vararg p: Pair<String, String>) = JSONObject(
            String(post("${hosts.api}/oauth2/token", form(*p).toByteArray(), "Content-Type" to "application/x-www-form-urlencoded")),
        )

        private fun post(url: String, body: ByteArray?, vararg headers: Pair<String, String>, readTimeoutMs: Int = 60_000, onOpen: (HttpURLConnection) -> Unit = {}): ByteArray {
            val c = URL(url).openConnection() as HttpURLConnection
            try {
                onOpen(c)
                c.requestMethod = "POST"
                c.connectTimeout = 15_000
                c.readTimeout = readTimeoutMs
                c.doOutput = true
                for ((k, v) in headers) c.setRequestProperty(k, v)
                // Bez typu by HttpURLConnection doplnil formulárový, ktorý Dropbox pri sťahovaní odmieta.
                if (headers.none { it.first == "Content-Type" }) c.setRequestProperty("Content-Type", "application/octet-stream")
                val data = body ?: ByteArray(0)
                c.setFixedLengthStreamingMode(data.size)
                c.outputStream.use { it.write(data) }
                val status = c.responseCode
                if (status in 200..299) return c.inputStream.use { it.readBytes() }
                val error = c.errorStream?.use { String(it.readBytes()) }.orEmpty()
                throw DropboxException(status, "Dropbox $status: ${error.take(300)}")
            } finally {
                c.disconnect()
            }
        }
    }
}
