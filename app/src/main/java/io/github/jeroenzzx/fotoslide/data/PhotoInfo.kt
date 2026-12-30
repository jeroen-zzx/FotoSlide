package io.github.jeroenzzx.fotoslide.data

import android.media.ExifInterface
import java.io.IOException
import java.time.LocalDateTime
import java.time.format.DateTimeFormatter
import java.util.Locale
import kotlin.math.roundToInt

/** What the camera wrote in a photo. */
data class PhotoInfo(
    /** By the clock where it was taken. */
    val taken: LocalDateTime? = null,
    val camera: String? = null,
    /** Such as `1/120 s, f/1.8, ISO 100, 26 mm`. */
    val exposure: String? = null,
    val latitude: Double? = null,
    val longitude: Double? = null,
) {
    companion object {
        /** Enough of the file to hold it, in what phones and cameras make. */
        const val START_BYTES = 256 * 1024

        /** Reads it from the [start] of a JPEG, HEIC or WebP file; null when there is nothing in there. */
        fun from(start: ByteArray): PhotoInfo? {
            val at = exifAt(start) ?: return null
            val exif = try {
                ExifInterface(start.inputStream(at, start.size - at), ExifInterface.STREAM_TYPE_EXIF_DATA_ONLY)
            } catch (_: IOException) {
                return null
            }
            fun text(tag: String) = exif.getAttribute(tag)?.trim(' ', '\u0000')?.takeIf(String::isNotEmpty)
            val place = FloatArray(2).takeIf(exif::getLatLong)
            return PhotoInfo(
                taken = text(ExifInterface.TAG_DATETIME_ORIGINAL)?.let(::date),
                camera = camera(text(ExifInterface.TAG_MAKE), text(ExifInterface.TAG_MODEL)),
                exposure = exposure(
                    exif.getAttributeDouble(ExifInterface.TAG_EXPOSURE_TIME, 0.0), exif.getAttributeDouble(ExifInterface.TAG_F_NUMBER, 0.0),
                    exif.getAttributeInt(ExifInterface.TAG_ISO_SPEED_RATINGS, 0), exif.getAttributeInt(ExifInterface.TAG_FOCAL_LENGTH_IN_35MM_FILM, 0),
                ),
                latitude = place?.get(0)?.toDouble(),
                longitude = place?.get(1)?.toDouble(),
            ).takeIf { it != PhotoInfo() }
        }

        /** Where the camera's part starts: its name, and then the header of a TIFF file. In HEIC the name alone occurs elsewhere too. */
        internal fun exifAt(bytes: ByteArray): Int? = (0..bytes.size - HEADER).firstOrNull { at ->
            NAME.indices.all { bytes[at + it] == NAME[it] } && (4 until 8).let { rest ->
                rest.all { bytes[at + 2 + it] == LITTLE[it - 4] } || rest.all { bytes[at + 2 + it] == BIG[it - 4] }
            }
        }

        internal fun date(text: String): LocalDateTime? = runCatching { LocalDateTime.parse(text, WRITTEN) }.getOrNull()

        /** Most makers repeat their name in the model's. */
        internal fun camera(make: String?, model: String?): String? = when {
            make == null || model == null -> model ?: make
            model.startsWith(make.substringBefore(' '), ignoreCase = true) -> model
            else -> "${make.replaceFirstChar(Char::uppercase)} $model"
        }

        internal fun exposure(seconds: Double, aperture: Double, iso: Int, millimetres: Int): String? = listOfNotNull(
            when {
                seconds <= 0 -> null
                seconds < 0.4 -> "1/${(1 / seconds).roundToInt()} s"
                else -> "${number(seconds)} s"
            },
            if (aperture > 0) "f/${number(aperture)}" else null,
            if (iso > 0) "ISO $iso" else null,
            if (millimetres > 0) "$millimetres mm" else null,
        ).joinToString(", ").ifEmpty { null }

        private fun number(value: Double) = String.format(Locale.getDefault(), "%.1f", value)

        private val NAME = "Exif\u0000\u0000".toByteArray()
        private val LITTLE = byteArrayOf(0x49, 0x49, 0x2A, 0)
        private val BIG = byteArrayOf(0x4D, 0x4D, 0, 0x2A)
        private const val HEADER = 10
        private val WRITTEN = DateTimeFormatter.ofPattern("yyyy:MM:dd HH:mm:ss")
    }
}
