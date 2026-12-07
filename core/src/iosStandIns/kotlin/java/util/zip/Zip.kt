@file:OptIn(kotlinx.cinterop.ExperimentalForeignApi::class)

package java.util.zip

import java.io.ByteArrayInputStream
import java.io.IOException
import java.io.InputStream
import kotlinx.cinterop.addressOf
import kotlinx.cinterop.alloc
import kotlinx.cinterop.convert
import kotlinx.cinterop.free
import kotlinx.cinterop.nativeHeap
import kotlinx.cinterop.ptr
import kotlinx.cinterop.reinterpret
import kotlinx.cinterop.sizeOf
import kotlinx.cinterop.usePinned
import platform.zlib.Z_BUF_ERROR
import platform.zlib.Z_NO_FLUSH
import platform.zlib.Z_OK
import platform.zlib.Z_STREAM_END
import platform.zlib.inflate
import platform.zlib.inflateEnd
import platform.zlib.inflateInit2_
import platform.zlib.z_stream
import platform.zlib.zlibVersion

open class ZipException(message: String?) : IOException(message)

class ZipEntry(val name: String) {
    var size: Long = -1
    var compressedSize: Long = -1
    var method: Int = -1
    val isDirectory: Boolean get() = name.endsWith("/")
    override fun toString(): String = name

    companion object {
        const val STORED = 0
        const val DEFLATED = 8
    }
}

/**
 * java.util.zip.ZipInputStream for the archives core opens (subtitle downloads, small): the whole
 * archive is read first, then entries are walked through their local headers, stored or deflated.
 * A deflated entry is inflated a buffer at a time as it is read, as on the JDK, so a caller's cap
 * stops a small entry that unpacks to gigabytes. It used to be inflated whole in [getNextEntry],
 * before any cap could run (2026-12-07, audit M1).
 */
class ZipInputStream(source: InputStream) : InputStream() {
    private val bytes: ByteArray = source.readBytes()
    private var position = 0
    private var stored: ByteArrayInputStream? = null
    private var deflated: RawInflate? = null
    private var deflatedStart = 0
    private var descriptor = false
    private var closed = false

    val nextEntry: ZipEntry? get() = getNextEntry()

    fun getNextEntry(): ZipEntry? {
        if (closed) throw IOException("Stream closed")
        closeEntry()
        if (position + 30 > bytes.size || int32(position) != 0x04034b50) return null
        val flags = int16(position + 6)
        val method = int16(position + 8)
        val compressed = int32(position + 18).toLong() and 0xFFFFFFFFL
        val size = int32(position + 22).toLong() and 0xFFFFFFFFL
        val nameLength = int16(position + 26)
        val extraLength = int16(position + 28)
        val dataStart = position + 30 + nameLength + extraLength
        if (dataStart > bytes.size) throw ZipException("Truncated local header")
        val nameBytes = bytes.copyOfRange(position + 30, position + 30 + nameLength)
        val name = if (flags and 0x800 != 0) nameBytes.decodeToString()
        else CharArray(nameBytes.size) { (nameBytes[it].toInt() and 0xFF).toChar() }.concatToString()
        val hasDescriptor = flags and 0x08 != 0
        when (method) {
            ZipEntry.STORED -> {
                if (hasDescriptor && compressed == 0L) throw ZipException("Stored entry without sizes: $name")
                if (compressed > bytes.size - dataStart) throw ZipException("Truncated stored entry: $name")
                stored = ByteArrayInputStream(bytes, dataStart, compressed.toInt())
                position = dataStart + compressed.toInt()
                if (hasDescriptor) skipDescriptor()
            }
            ZipEntry.DEFLATED -> {
                deflated = RawInflate(bytes, dataStart, bytes.size - dataStart)
                deflatedStart = dataStart
                descriptor = hasDescriptor
            }
            else -> throw ZipException("Unsupported compression method $method in $name")
        }
        return ZipEntry(name).also {
            it.method = method
            // As on the JDK: with a data descriptor the sizes are known only once the entry is read.
            it.size = if (hasDescriptor) -1 else size
            it.compressedSize = if (hasDescriptor) -1 else compressed
        }
    }

    /**
     * Past the current entry. As on the JDK, the rest of a deflated entry is inflated (into a
     * scratch buffer that is dropped) to find where it ends.
     */
    fun closeEntry() {
        stored = null
        val entry = deflated ?: return
        deflated = null
        try {
            val scratch = ByteArray(16 * 1024)
            while (true) {
                val n = entry.read(scratch, 0, scratch.size)
                if (n < 0) break
                if (n == 0) throw ZipException("Truncated deflate data")
            }
            position = deflatedStart + entry.consumed
        } finally {
            entry.end()
        }
        if (descriptor) skipDescriptor()
    }

    override fun read(): Int {
        val one = ByteArray(1)
        return if (read(one, 0, 1) <= 0) -1 else one[0].toInt() and 0xFF
    }

    override fun read(buffer: ByteArray, offset: Int, length: Int): Int {
        if (closed) throw IOException("Stream closed")
        stored?.let { return it.read(buffer, offset, length) }
        val entry = deflated ?: return -1
        if (length == 0) return 0
        val n = entry.read(buffer, offset, length)
        if (n == 0) throw ZipException("Truncated deflate data")
        return n
    }

    override fun close() {
        if (closed) return
        closed = true
        stored = null
        deflated?.end()
        deflated = null
    }

    private fun skipDescriptor() {
        position += if (position + 4 <= bytes.size && int32(position) == 0x08074b50) 16 else 12
    }

    private fun int16(at: Int): Int = (bytes[at].toInt() and 0xFF) or ((bytes[at + 1].toInt() and 0xFF) shl 8)

    private fun int32(at: Int): Int = int16(at) or (int16(at + 2) shl 16)
}

/**
 * Raw deflate (no zlib header), as zip entries hold it, inflated a buffer at a time from [length]
 * bytes of [input] at [start]: only what is asked for is ever unpacked. [end] frees zlib's state.
 */
internal class RawInflate(private val input: ByteArray, private val start: Int, private val length: Int) {
    private val stream = nativeHeap.alloc<z_stream>()
    private var ended = false
    private var released = false

    init {
        stream.zalloc = null
        stream.zfree = null
        stream.opaque = null
        stream.avail_in = 0u
        stream.next_in = null
        if (inflateInit2_(stream.ptr, -15, zlibVersion(), sizeOf<z_stream>().toInt()) != Z_OK) {
            nativeHeap.free(stream)
            released = true
            throw ZipException("Cannot start inflating")
        }
    }

    /** How many bytes of input the deflate stream has taken. */
    val consumed: Int get() = stream.total_in.toInt()

    /** True once every input byte is taken and the stream has not ended: more output needs more input. */
    val needsInput: Boolean get() = !ended && consumed >= length

    /** Up to [count] bytes into [buffer]: how many, -1 once the stream has ended, 0 when the input ran out first. */
    fun read(buffer: ByteArray, offset: Int, count: Int): Int {
        if (released) throw IOException("Stream closed")
        if (offset < 0 || count < 0 || offset + count > buffer.size) throw IndexOutOfBoundsException()
        if (count == 0) return 0
        if (ended) return -1
        while (true) {
            val left = length - consumed
            if (left <= 0) return 0
            // zlib keeps its window in its own state, so the input is pinned for this call only and
            // handed over again from where the stream got to.
            val result = input.usePinned { inPin ->
                buffer.usePinned { outPin ->
                    stream.next_in = inPin.addressOf(start + consumed).reinterpret()
                    stream.avail_in = left.convert()
                    stream.next_out = outPin.addressOf(offset).reinterpret()
                    stream.avail_out = count.convert()
                    val code = inflate(stream.ptr, Z_NO_FLUSH)
                    stream.next_in = null
                    stream.avail_in = 0u
                    stream.next_out = null
                    code
                }
            }
            val produced = count - stream.avail_out.toInt()
            if (result == Z_STREAM_END) {
                ended = true
                return if (produced > 0) produced else -1
            }
            if (result != Z_OK && result != Z_BUF_ERROR) throw ZipException("Corrupt deflate data ($result)")
            if (produced > 0) return produced
        }
    }

    fun end() {
        if (released) return
        released = true
        inflateEnd(stream.ptr)
        nativeHeap.free(stream)
    }
}

/**
 * java.util.zip.Inflater for raw or zlib wrapped data handed over whole, inflated a buffer at a
 * time as it is asked for, so a caller's output cap holds.
 */
class Inflater(private val nowrap: Boolean = false) {
    private var input = ByteArray(0)
    private var raw: RawInflate? = null
    private var finished = false

    fun setInput(bytes: ByteArray) = setInput(bytes, 0, bytes.size)
    fun setInput(bytes: ByteArray, offset: Int, length: Int) {
        end()
        input = bytes.copyOfRange(offset, offset + length)
        finished = false
    }

    fun inflate(buffer: ByteArray): Int = inflate(buffer, 0, buffer.size)

    fun inflate(buffer: ByteArray, offset: Int, length: Int): Int {
        if (finished) return 0
        // A zlib header is two bytes before the raw deflate; its check value is not verified.
        val skip = if (nowrap) 0 else minOf(2, input.size)
        val stream = raw ?: RawInflate(input, skip, input.size - skip).also { raw = it }
        val n = stream.read(buffer, offset, length)
        if (n < 0) {
            finished = true
            return 0
        }
        return n
    }

    fun finished(): Boolean = finished
    fun needsInput(): Boolean = !finished && (raw?.needsInput ?: input.isEmpty())
    fun needsDictionary(): Boolean = false
    fun end() {
        raw?.end()
        raw = null
    }
    fun reset() = setInput(ByteArray(0))
}
