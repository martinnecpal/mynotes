package sk.peropoznamky.update

import org.json.JSONException
import org.json.JSONObject
import sk.peropoznamky.model.Problem
import sk.peropoznamky.model.ProblemException
import java.io.IOException
import java.io.OutputStream
import java.net.HttpURLConnection
import java.net.URL
import java.security.MessageDigest

/** Vydanie aplikácie na GitHube. [build] je číslo zostavenia z názvu značky. */
class AppRelease(val name: String, val build: Int, val url: String, val size: Long, val sha256: String?) {
    /** CI dáva APK versionCode = 100 + číslo behu (pozri .github/workflows/build.yml). */
    val versionCode get() = BUILD_OFFSET + build

    companion object {
        const val BUILD_OFFSET = 100
    }
}

/** Posledné vydanie z GitHub Releases a stiahnutie jeho APK. Bez Androidu, testy na JVM. */
class ReleaseClient(private val latestUrl: String = "https://api.github.com/repos/martinnecpal/mynotes/releases/latest") {
    /** Testovacie vydania z PR sa medzi „latest“ nepočítajú. Null = vydanie nemá očakávaný tvar. */
    fun latest(): AppRelease? {
        val c = open(latestUrl)
        try {
            return parse(c.inputStream.use { String(it.readBytes()) })
        } finally {
            c.disconnect()
        }
    }

    /** Stiahne APK do [out]; veľkosť a odtlačok musia sedieť. [onProgress] dostáva 0..1 a výnimkou sťahovanie preruší. */
    fun download(r: AppRelease, out: OutputStream, onProgress: (Float) -> Unit) {
        val c = open(r.url)
        try {
            val sha = MessageDigest.getInstance("SHA-256")
            var total = 0L
            c.inputStream.use { input ->
                val buffer = ByteArray(64 * 1024)
                while (true) {
                    val n = input.read(buffer)
                    if (n < 0) break
                    out.write(buffer, 0, n)
                    sha.update(buffer, 0, n)
                    total += n
                    onProgress((total.toFloat() / r.size).coerceAtMost(1f))
                }
            }
            val hex = sha.digest().joinToString("") { "%02x".format(it) }
            if (total != r.size || (r.sha256 != null && r.sha256 != hex)) throw ProblemException(Problem.DOWNLOAD)
        } finally {
            c.disconnect()
        }
    }

    private fun open(url: String): HttpURLConnection {
        val c = URL(url).openConnection() as HttpURLConnection
        c.connectTimeout = 15_000
        c.readTimeout = 30_000
        val status = try { c.responseCode } catch (e: IOException) { c.disconnect(); throw e }
        if (status != 200) {
            c.disconnect()
            throw IOException("GitHub $status")
        }
        return c
    }

    companion object {
        private val TAG = Regex("v(.+)-build(\\d{1,8})")

        fun parse(json: String): AppRelease? {
            try {
                val o = JSONObject(json)
                val (name, build) = TAG.matchEntire(o.getString("tag_name"))?.destructured ?: return null
                val assets = o.getJSONArray("assets")
                val apk = (0 until assets.length()).map { assets.getJSONObject(it) }.firstOrNull { it.getString("name") == "PeroPoznamky.apk" } ?: return null
                val sha = apk.optString("digest").takeIf { it.startsWith("sha256:") }?.removePrefix("sha256:")
                return AppRelease(name, build.toInt(), apk.getString("browser_download_url"), apk.getLong("size"), sha)
            } catch (e: JSONException) {
                throw IOException("nečakaná odpoveď GitHubu", e)
            }
        }
    }
}
