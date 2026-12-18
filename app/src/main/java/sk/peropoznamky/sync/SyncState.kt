package sk.peropoznamky.sync

import java.io.File
import java.io.IOException

/**
 * Stav pri poslednej zhode s Dropboxom: pre každú poznámku hash obsahu a revízia.
 * Podľa neho sa pozná, na ktorej strane sa poznámka zmenila. Riadok = id TAB hash TAB rev.
 */
class SyncState(private val file: File) {
    data class Base(val hash: String, val rev: String)

    private val items = LinkedHashMap<String, Base>()

    init {
        if (file.exists()) {
            for (line in file.readLines()) {
                val p = line.split('\t')
                if (p.size == 3) items[p[0]] = Base(p[1], p[2])
            }
        }
    }

    val ids: Set<String> get() = items.keys.toSet()
    operator fun get(id: String): Base? = items[id]

    fun put(id: String, hash: String, rev: String) {
        val b = Base(hash, rev)
        if (items[id] == b) return
        items[id] = b
        write()
    }

    fun remove(id: String) {
        if (items.remove(id) != null) write()
    }

    fun clear() {
        items.clear()
        write()
    }

    private fun write() {
        val tmp = File(file.path + ".tmp")
        tmp.writeText(items.entries.joinToString("") { (id, b) -> "$id\t${b.hash}\t${b.rev}\n" })
        if (!tmp.renameTo(file)) throw IOException("Stav synchronizácie sa nepodarilo uložiť")
    }
}
