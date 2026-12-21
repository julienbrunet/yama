package fr.jbrunet.yama.data.arome

import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.util.zip.Inflater

/**
 * Raster georeferenced in lat/lon (EPSG:4326). [values] is stored row by row from the north;
 * ([west], [north]) is the north-west corner of pixel (0, 0).
 */
class Raster(
    val width: Int,
    val height: Int,
    val west: Double,
    val north: Double,
    val resLon: Double,
    val resLat: Double,
    val values: FloatArray,
) {
    operator fun get(x: Int, y: Int) = values[y * width + x]
}

/**
 * Minimal GeoTIFF reader for Météo-France WCS responses: single bands of
 * floats (32/64 bits) or integers, uncompressed or Deflate, in strips or tiles.
 */
object GeoTiff {
    private const val WIDTH = 256
    private const val HEIGHT = 257
    private const val BITS = 258
    private const val COMPRESSION = 259
    private const val STRIP_OFFSETS = 273
    private const val ROWS_PER_STRIP = 278
    private const val STRIP_BYTES = 279
    private const val PREDICTOR = 317
    private const val TILE_WIDTH = 322
    private const val TILE_LENGTH = 323
    private const val TILE_OFFSETS = 324
    private const val TILE_BYTES = 325
    private const val SAMPLE_FORMAT = 339
    private const val PIXEL_SCALE = 33550
    private const val TIEPOINT = 33922
    private const val NODATA = 42113

    /** Largest side accepted (px): the area requested from AROME-PI is a few hundred pixels at most. */
    private const val MAX_SIDE = 2048
    private const val MAX_PIXELS = 1_048_576 // 1 Mpx = 4 MB of floats, x8 parallel downloads
    private const val MAX_TAG_VALUES = 65_536
    private const val SAMPLES_PER_PIXEL = 277
    private const val PLANAR_CONFIG = 284

    fun decode(bytes: ByteArray): Raster {
        require(bytes.size >= 8) { "TIFF too short" }
        val order = when {
            bytes[0] == 'I'.code.toByte() && bytes[1] == 'I'.code.toByte() -> ByteOrder.LITTLE_ENDIAN
            bytes[0] == 'M'.code.toByte() && bytes[1] == 'M'.code.toByte() -> ByteOrder.BIG_ENDIAN
            else -> error("Not a TIFF")
        }
        val buf = ByteBuffer.wrap(bytes).order(order)
        require(buf.getShort(2).toInt() == 42) { "Not a classic TIFF" }
        val ifdOffset = buf.getInt(4)
        require(ifdOffset in 8..bytes.size - 2) { "IFD outside the file" }
        val tags = readIfd(buf, ifdOffset)

        val width = tags.int(WIDTH)
        val height = tags.int(HEIGHT)
        require(width in 1..MAX_SIDE && height in 1..MAX_SIDE) { "Unexpected TIFF size ($width × $height)" }
        require(width.toLong() * height <= MAX_PIXELS) { "TIFF too large ($width × $height)" }
        require(tags.intOr(SAMPLES_PER_PIXEL, 1) == 1) { "Multi-band TIFF unsupported" }
        require(tags.intOr(PLANAR_CONFIG, 1) == 1) { "Planar TIFF unsupported" }
        val bits = tags.int(BITS)
        val compression = tags.intOr(COMPRESSION, 1)
        val predictor = tags.intOr(PREDICTOR, 1)
        val format = tags.intOr(SAMPLE_FORMAT, 1) // 1 unsigned integer, 2 signed, 3 float
        require(bits in intArrayOf(8, 16, 32, 64) && format in 1..3) { "Unsupported sample ($bits bits, type $format)" }
        require(format != 3 || bits == 32 || bits == 64) { "Unsupported float size $bits" }
        require(format == 3 || bits != 64) { "64-bit integers unsupported" }
        require(compression == 1 || compression == 8 || compression == 32946) { "Unsupported TIFF compression $compression" }
        require(predictor == 1) { "Unsupported TIFF predictor $predictor" }

        val scale = tags.doubles(PIXEL_SCALE)
        val tie = tags.doubles(TIEPOINT)
        require(scale.size >= 2 && tie.size >= 6) { "Incomplete georeferencing" }
        require(scale[0] > 0 && scale[1] > 0 && scale[0].isFinite() && scale[1].isFinite()) { "Bad pixel scale" }
        require(tie.all { it.isFinite() }) { "Bad tiepoint" }
        val noData = tags[NODATA]?.text?.trim()?.toDoubleOrNull()
        val bytesPerSample = bits / 8
        val values = FloatArray(width * height)

        fun sample(block: ByteBuffer, index: Int): Float {
            val pos = index * bytesPerSample
            val v = when {
                format == 3 && bits == 32 -> block.getFloat(pos).toDouble()
                format == 3 && bits == 64 -> block.getDouble(pos)
                bits == 16 -> if (format == 2) block.getShort(pos).toDouble() else (block.getShort(pos).toInt() and 0xFFFF).toDouble()
                bits == 8 -> if (format == 2) block.get(pos).toDouble() else (block.get(pos).toInt() and 0xFF).toDouble()
                bits == 32 -> if (format == 2) block.getInt(pos).toDouble() else (block.getInt(pos).toLong() and 0xFFFFFFFFL).toDouble()
                else -> error("Unsupported sample format ($bits bits, type $format)")
            }
            return if (!v.isFinite() || (noData != null && v == noData) || v > 1e10 || v < -1e10) 0f else v.toFloat()
        }

        fun block(offset: Long, length: Long, expected: Int): ByteBuffer {
            require(offset >= 0 && length >= 0 && offset + length <= bytes.size) { "TIFF strip outside the file" }
            val raw = bytes.copyOfRange(offset.toInt(), (offset + length).toInt())
            val data = if (compression == 1) raw else inflate(raw, expected)
            require(data.size >= expected) { "Truncated TIFF strip" }
            return ByteBuffer.wrap(data).order(buf.order())
        }

        if (tags[TILE_OFFSETS] != null) {
            val tw = tags.int(TILE_WIDTH)
            val th = tags.int(TILE_LENGTH)
            require(tw in 1..MAX_SIDE && th in 1..MAX_SIDE) { "Bad TIFF tile size ($tw × $th)" }
            val offsets = tags.longs(TILE_OFFSETS)
            val lengths = tags.longs(TILE_BYTES)
            val across = (width + tw - 1) / tw
            val down = (height + th - 1) / th
            require(offsets.size == lengths.size && offsets.size == across * down) { "Inconsistent TIFF tiles" }
            offsets.indices.forEach { t ->
                val b = block(offsets[t], lengths[t], tw * th * bytesPerSample)
                val tx = (t % across) * tw
                val ty = (t / across) * th
                for (y in 0 until th) for (x in 0 until tw) {
                    val gx = tx + x
                    val gy = ty + y
                    if (gx < width && gy < height) values[gy * width + gx] = sample(b, y * tw + x)
                }
            }
        } else {
            val rowsPerStrip = tags.intOr(ROWS_PER_STRIP, height)
            require(rowsPerStrip >= 1) { "Bad rows per strip" }
            val offsets = tags.longs(STRIP_OFFSETS)
            val lengths = tags.longs(STRIP_BYTES)
            require(offsets.size == lengths.size &&
                offsets.size == (height + rowsPerStrip - 1) / rowsPerStrip) { "Inconsistent TIFF strips" }
            offsets.indices.forEach { s ->
                val b = block(offsets[s], lengths[s], minOf(rowsPerStrip, height - s * rowsPerStrip) * width * bytesPerSample)
                val first = s * rowsPerStrip
                for (y in 0 until rowsPerStrip) {
                    val gy = first + y
                    if (gy >= height) break
                    for (x in 0 until width) values[gy * width + x] = sample(b, y * width + x)
                }
            }
        }

        // Tiepoint: pixel (i, j) ↔ (X, Y); with the scale we get the north-west corner.
        val west = tie[3] - tie[0] * scale[0]
        val north = tie[4] + tie[1] * scale[1]
        return Raster(width, height, west, north, scale[0], scale[1], values)
    }

    /** Decompresses at most [max] bytes: a corrupted file cannot fill up the memory. */
    private fun inflate(data: ByteArray, max: Int): ByteArray {
        val inflater = Inflater()
        try {
            inflater.setInput(data)
            val out = ByteArray(max)
            var size = 0
            while (size < max && !inflater.finished()) {
                val n = inflater.inflate(out, size, max - size)
                if (n == 0 && (inflater.needsInput() || inflater.needsDictionary())) break
                size += n
            }
            return if (size == max) out else out.copyOf(size)
        } finally {
            inflater.end()
        }
    }

    private class Tag(val numbers: List<Double>, val text: String?)

    private fun Map<Int, Tag>.int(id: Int) = requireNotNull(this[id]) { "Missing TIFF tag $id" }.numbers[0].toInt()
    private fun Map<Int, Tag>.intOr(id: Int, default: Int) = this[id]?.numbers?.firstOrNull()?.toInt() ?: default
    private fun Map<Int, Tag>.longs(id: Int) = requireNotNull(this[id]) { "Missing TIFF tag $id" }.numbers.map { it.toLong() }
    private fun Map<Int, Tag>.doubles(id: Int) = requireNotNull(this[id]) { "Missing georeferencing (tag $id)" }.numbers

    private fun readIfd(buf: ByteBuffer, offset: Int): Map<Int, Tag> {
        val count = buf.getShort(offset).toInt() and 0xFFFF
        require(offset.toLong() + 2 + count.toLong() * 12 + 4 <= buf.capacity()) { "Truncated IFD" }
        return (0 until count).associate { i ->
            val entry = offset + 2 + i * 12
            val id = buf.getShort(entry).toInt() and 0xFFFF
            val type = buf.getShort(entry + 2).toInt()
            val n = buf.getInt(entry + 4)
            require(n in 0..MAX_TAG_VALUES) { "Unreasonable TIFF tag count" }
            val size = when (type) { 1, 2, 6, 7 -> 1; 3, 8 -> 2; 4, 9, 11 -> 4; 5, 10, 12, 16 -> 8; else -> error("Unknown TIFF type $type") }
            val dataPos = if (n.toLong() * size <= 4) entry + 8 else buf.getInt(entry + 8)
            require(dataPos >= 0 && dataPos.toLong() + n.toLong() * size <= buf.capacity()) { "TIFF tag outside the file" }
            val numbers = if (type == 2) emptyList() else (0 until n).map { k ->
                val p = dataPos + k * size
                when (type) {
                    1, 7 -> (buf.get(p).toInt() and 0xFF).toDouble()
                    3 -> (buf.getShort(p).toInt() and 0xFFFF).toDouble()
                    4 -> (buf.getInt(p).toLong() and 0xFFFFFFFFL).toDouble()
                    16 -> buf.getLong(p).toDouble()
                    11 -> buf.getFloat(p).toDouble()
                    12 -> buf.getDouble(p)
                    5 -> (buf.getInt(p).toLong() and 0xFFFFFFFFL).toDouble() / (buf.getInt(p + 4).toLong() and 0xFFFFFFFFL)
                    6 -> buf.get(p).toDouble()
                    8 -> buf.getShort(p).toDouble()
                    9 -> buf.getInt(p).toDouble()
                    10 -> buf.getInt(p).toDouble() / buf.getInt(p + 4).toDouble()
                    else -> 0.0
                }
            }
            val text = if (type == 2) String(ByteArray(n) { buf.get(dataPos + it) }).trimEnd('\u0000') else null
            id to Tag(numbers, text)
        }
    }
}
