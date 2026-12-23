package sk.peropoznamky.model

import java.text.Normalizer

/**
 * Projekt = priečinok s poznámkami; prázdny názov = poznámky bez projektu (koreň).
 * Kľúč poznámky je jej cesta bez prípony: „id“ alebo „projekt/id“.
 */
object Project {
    const val NONE = ""
    const val MAX_LENGTH = 60
    /** V koreni Dropboxu tu má testovacie poznámky DEBUG verzia. */
    const val RESERVED = "debug"
    private val FORBIDDEN = Regex("""[/\\:*?"<>|\p{Cntrl}]""")

    fun key(project: String, id: String) = if (project == NONE) id else "$project/$id"
    fun ofKey(key: String) = key.substringBeforeLast('/', NONE)
    fun idOfKey(key: String) = key.substringAfterLast('/')

    /** Upravený názov, alebo null, ak sa nedá použiť ako priečinok v tablete aj v Dropboxe. */
    fun cleanName(text: String): String? {
        val t = Normalizer.normalize(text.trim(), Normalizer.Form.NFC)
        val ok = t.isNotEmpty() && t.length <= MAX_LENGTH && !FORBIDDEN.containsMatchIn(t) &&
            !t.startsWith(".") && !t.endsWith(".") && !t.equals(RESERVED, ignoreCase = true)
        return if (ok) t else null
    }

    fun isValid(name: String) = cleanName(name) == name
}
