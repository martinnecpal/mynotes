package sk.peropoznamky

import android.content.Context
import android.net.Uri
import android.provider.OpenableColumns
import sk.peropoznamky.model.NotePdf
import java.io.ByteArrayOutputStream
import java.io.Closeable
import java.io.IOException

/** PDF vybraté na import; čaká na výber strán. */
class PdfImport(val title: String, val pdf: NotePdf, val doc: PdfDoc) : Closeable by doc {
    companion object {
        /** Načíta a otvorí PDF. Pri chybe vyhodí IOException s textom pre používateľa. */
        fun open(ctx: Context, uri: Uri): PdfImport {
            val pdf = NotePdf(read(ctx, uri))
            val doc = try {
                PdfDoc(pdf.bytes, ctx.cacheDir)
            } catch (e: SecurityException) {
                throw IOException("súbor je chránený heslom", e)
            } catch (e: IOException) {
                throw IOException("súbor je poškodený alebo to nie je PDF", e)
            }
            if (doc.pageCount == 0) {
                doc.close()
                throw IOException("súbor nemá žiadne strany")
            }
            return PdfImport(title(ctx, uri), pdf, doc)
        }

        private fun read(ctx: Context, uri: Uri): ByteArray {
            val input = ctx.contentResolver.openInputStream(uri) ?: throw IOException("súbor sa nedá otvoriť")
            return input.use {
                val out = ByteArrayOutputStream()
                val buffer = ByteArray(64 * 1024)
                while (true) {
                    val n = it.read(buffer)
                    if (n < 0) break
                    out.write(buffer, 0, n)
                    if (out.size() > NotePdf.MAX_BYTES) {
                        throw IOException("súbor je väčší ako ${NotePdf.MAX_BYTES / 1024 / 1024} MB")
                    }
                }
                out.toByteArray()
            }
        }

        private fun title(ctx: Context, uri: Uri): String {
            val name = ctx.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)
                ?.use { c -> if (c.moveToFirst()) c.getString(0) else null }
            return name.orEmpty().replace(Regex("\\.pdf$", RegexOption.IGNORE_CASE), "").trim().take(200).ifEmpty { "PDF" }
        }
    }
}
