package sk.peropoznamky.model

/** Importovaný PDF súbor uložený v poznámke. Obsah sa nikdy nemení. */
class NotePdf(val bytes: ByteArray) {
    /** Medzipamäť pre vykresľovanie (PdfSource). Neukladá sa. */
    var renderCache: Any? = null

    companion object {
        /** PDF je celé v pamäti a nahráva sa s každou zmenou poznámky, preto má veľkosť hranicu. */
        const val MAX_BYTES = 32 * 1024 * 1024
    }
}
