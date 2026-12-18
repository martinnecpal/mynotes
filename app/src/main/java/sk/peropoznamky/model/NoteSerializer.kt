package sk.peropoznamky.model

import java.io.BufferedInputStream
import java.io.BufferedOutputStream
import java.io.ByteArrayOutputStream
import java.io.DataInputStream
import java.io.DataOutputStream
import java.io.IOException
import java.io.InputStream
import java.io.OutputStream

/** Vlastný binárny formát poznámky (.ppn). */
object NoteSerializer {
    const val MAGIC = 0x50504E31 // "PPN1"
    const val VERSION = 2
    // Verzia 2: za typom papiera nasleduje veľkosť strany (mm), px na mm a počet strán.

    fun write(note: Note, out: OutputStream) {
        val d = DataOutputStream(BufferedOutputStream(out))
        d.writeInt(MAGIC)
        d.writeInt(VERSION)
        d.writeUTF(note.id)
        d.writeUTF(note.title)
        d.writeLong(note.created)
        d.writeLong(note.modified)
        d.writeInt(note.paper.code)
        d.writeFloat(note.pageFormat.widthMm)
        d.writeFloat(note.pageFormat.heightMm)
        d.writeFloat(note.pxPerMm)
        d.writeInt(note.pageCount)
        d.writeInt(note.strokes.size)
        for (s in note.strokes) {
            d.writeInt(s.kind.code)
            d.writeInt(s.color)
            d.writeFloat(s.size)
            d.writeInt(s.toolType)
            d.writeFloat(s.unitLengthCm)
            d.writeInt(s.noiseSeed)
            d.writeInt(s.points.size)
            for (f in s.points) d.writeFloat(f)
        }
        d.flush()
    }

    fun toBytes(note: Note): ByteArray = ByteArrayOutputStream().also { write(note, it) }.toByteArray()

    fun readMeta(input: InputStream): NoteMeta {
        val d = DataInputStream(BufferedInputStream(input))
        checkHeader(d)
        return NoteMeta(d.readUTF(), d.readUTF(), d.readLong(), d.readLong())
    }

    fun read(input: InputStream): Note {
        val d = DataInputStream(BufferedInputStream(input))
        val version = checkHeader(d)
        val id = d.readUTF()
        val title = d.readUTF()
        val created = d.readLong()
        val modified = d.readLong()
        val paper = Paper.of(d.readInt())
        var format = PageFormat.INFINITE
        var pxPerMm = 0f
        var pageCount = 1
        if (version >= 2) {
            format = PageFormat(d.readFloat(), d.readFloat())
            pxPerMm = d.readFloat()
            pageCount = d.readInt().coerceAtLeast(1)
        }
        val count = d.readInt()
        if (count < 0) throw IOException("Poškodený súbor")
        val strokes = ArrayList<StrokeData>(count)
        repeat(count) {
            val kind = BrushKind.of(d.readInt())
            val color = d.readInt()
            val size = d.readFloat()
            val toolType = d.readInt()
            val unit = d.readFloat()
            val seed = d.readInt()
            val n = d.readInt()
            if (n < 0 || n % StrokeData.STRIDE != 0) throw IOException("Poškodený súbor")
            val pts = FloatArray(n) { d.readFloat() }
            strokes.add(StrokeData(kind, color, size, toolType, unit, seed, pts))
        }
        return Note(id, title, created, modified, paper, strokes, format, pxPerMm, pageCount)
    }

    /** Vráti verziu súboru. */
    private fun checkHeader(d: DataInputStream): Int {
        if (d.readInt() != MAGIC) throw IOException("Nie je to súbor poznámky")
        val v = d.readInt()
        if (v > VERSION) throw IOException("Novšia verzia súboru ($v)")
        return v
    }
}
