package sk.peropoznamky.sync

import java.security.MessageDigest

/** Dropbox content_hash: SHA-256 zo spojených SHA-256 blokov po 4 MB. */
object ContentHash {
    private const val BLOCK = 4 * 1024 * 1024

    fun of(bytes: ByteArray): String {
        val total = MessageDigest.getInstance("SHA-256")
        val block = MessageDigest.getInstance("SHA-256")
        var from = 0
        while (from < bytes.size) {
            val n = minOf(BLOCK, bytes.size - from)
            block.update(bytes, from, n)
            total.update(block.digest())
            from += n
        }
        return total.digest().joinToString("") { "%02x".format(it) }
    }
}
