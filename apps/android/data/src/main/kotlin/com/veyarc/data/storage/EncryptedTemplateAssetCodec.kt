package com.veyarc.data.storage

import com.veyarc.model.AssetId
import java.io.ByteArrayOutputStream
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.util.zip.Deflater
import java.util.zip.DeflaterOutputStream
import java.util.zip.Inflater

const val TEMPLATE_ASSET_KEY_ALIAS = "veyarc.template-assets.v1"

/**
 * A tightly packed RGBA template held only while an editor or evaluator needs it.
 *
 * The constructor takes a defensive copy so a caller cannot mutate the bytes after validation.
 * The encrypted representation is produced by [EncryptedTemplateAssetCodec]; callers should
 * clear their own temporary byte arrays as soon as the codec has copied them.
 */
class DecodedTemplate private constructor(
    val widthPx: Int,
    val heightPx: Int,
    rgbaBytes: ByteArray,
    defensiveCopy: Boolean,
) {
    private var rgbaBytes: ByteArray

    constructor(
        widthPx: Int,
        heightPx: Int,
        rgbaBytes: ByteArray,
    ) : this(widthPx, heightPx, rgbaBytes, defensiveCopy = true)

    init {
        require(widthPx > 0) { "Template width must be positive" }
        require(heightPx > 0) { "Template height must be positive" }
        require(widthPx.toLong() * heightPx <= MAX_TEMPLATE_PIXELS) {
            "Template is too large to store safely"
        }
        val expectedBytes = widthPx.toLong() * heightPx * BYTES_PER_PIXEL
        require(expectedBytes <= Int.MAX_VALUE && rgbaBytes.size.toLong() == expectedBytes) {
            "Template RGBA bytes do not match its dimensions"
        }
        this.rgbaBytes = if (defensiveCopy) rgbaBytes.copyOf() else rgbaBytes
    }

    fun copyRgbaBytes(): ByteArray = rgbaBytes.copyOf()

    /** Transfers the pixel buffer to another short-lived owner without making another full-size copy. */
    fun takeRgbaBytes(): ByteArray {
        check(rgbaBytes.isNotEmpty()) { "Template pixels have already been transferred" }
        return rgbaBytes.also { rgbaBytes = ByteArray(0) }
    }

    /** Clears the in-memory template after encryption or evaluation is complete. */
    fun clear() {
        rgbaBytes.fill(0)
    }

    internal fun <R> withRgbaBytes(block: (ByteArray) -> R): R = block(rgbaBytes)

    companion object {
        const val MAX_TEMPLATE_PIXELS: Long = 3_000_000L
        private const val BYTES_PER_PIXEL = 4L

        internal fun fromOwnedRgba(
            widthPx: Int,
            heightPx: Int,
            ownedRgbaBytes: ByteArray,
        ): DecodedTemplate = DecodedTemplate(widthPx, heightPx, ownedRgbaBytes, defensiveCopy = false)
    }
}

/**
 * Encrypts and authenticates image-template payloads before they enter a workflow bundle.
 *
 * The workflow bundle is encrypted again by [EncryptedFileStore], but the asset remains encrypted
 * on its own so it cannot be accidentally exposed if a bundle is decoded for inspection. The
 * asset id is authenticated as associated data, preventing a valid template from being relabeled
 * and attached to a different condition.
 */
class EncryptedTemplateAssetCodec(
    private val keySource: SecretKeySource,
    private val maxEncryptedBytes: Long = DEFAULT_MAX_ENCRYPTED_BYTES,
) {
    init {
        require(maxEncryptedBytes > HEADER_BYTES + ENCRYPTION_OVERHEAD_BYTES) {
            "Template encrypted size limit is too small"
        }
    }

    fun encrypt(assetId: AssetId, template: DecodedTemplate): ByteArray {
        val plaintext = encode(template)
        try {
            val encrypted = codec.encrypt(plaintext, associatedData(assetId))
            check(encrypted.size.toLong() <= maxEncryptedBytes) {
                "Encrypted template exceeds its safety limit"
            }
            return encrypted
        } finally {
            plaintext.fill(0)
        }
    }

    fun decrypt(assetId: AssetId, encrypted: ByteArray): DecodedTemplate {
        require(encrypted.size.toLong() <= maxEncryptedBytes) {
            "Encrypted template exceeds its safety limit"
        }
        val plaintext = codec.decrypt(encrypted, associatedData(assetId))
        return try {
            decode(plaintext)
        } finally {
            plaintext.fill(0)
        }
    }

    /** Encodes the canonical compressed payload for the independently encrypted shared blob store. */
    internal fun encodePayload(template: DecodedTemplate): ByteArray = encode(template)

    /** Decodes a canonical payload after the shared blob store has authenticated and decrypted it. */
    internal fun decodePayload(payload: ByteArray): DecodedTemplate {
        require(payload.size.toLong() <= maxPlaintextBytes()) { "Template plaintext exceeds its safety limit" }
        return decode(payload)
    }

    /** Authenticates an asset, reports its dimensions, and upgrades legacy raw payloads. */
    internal fun verify(assetId: AssetId, encrypted: ByteArray): VerifiedTemplateAsset {
        require(encrypted.size.toLong() <= maxEncryptedBytes) {
            "Encrypted template exceeds its safety limit"
        }
        val plaintext = codec.decrypt(encrypted, associatedData(assetId))
        return try {
            val header = readHeader(plaintext)
            if (header.version == FORMAT_VERSION) {
                VerifiedTemplateAsset(header.widthPx, header.heightPx, null)
            } else {
                val decoded = decode(plaintext)
                try {
                    VerifiedTemplateAsset(
                        widthPx = decoded.widthPx,
                        heightPx = decoded.heightPx,
                        upgradedBytes = encrypt(assetId, decoded),
                    )
                } finally {
                    decoded.clear()
                }
            }
        } finally {
            plaintext.fill(0)
        }
    }

    private val codec = AesGcmFileCodec(keySource)

    private fun encode(template: DecodedTemplate): ByteArray = template.withRgbaBytes { bytes ->
        val initialCapacity = (bytes.size / 8).coerceIn(4_096, 256 * 1024) + HEADER_BYTES
        val output = SensitiveByteArrayOutputStream(initialCapacity)
        val deflater = Deflater(Deflater.BEST_SPEED)
        try {
            output.write(MAGIC)
            output.write(FORMAT_VERSION.toInt())
            writeIntBigEndian(output, template.widthPx)
            writeIntBigEndian(output, template.heightPx)
            DeflaterOutputStream(output, deflater, ZLIB_BUFFER_BYTES).use { stream ->
                stream.write(bytes)
            }
            require(output.size().toLong() <= maxPlaintextBytes()) {
                "Template plaintext exceeds its safety limit"
            }
            output.toByteArray()
        } finally {
            deflater.end()
            output.clearBuffer()
        }
    }

    private fun decode(plaintext: ByteArray): DecodedTemplate {
        val header = readHeader(plaintext)
        val templateBytes = if (header.version == LEGACY_FORMAT_VERSION) {
            plaintext.copyOfRange(HEADER_BYTES, plaintext.size)
        } else {
            inflateExactly(
                plaintext = plaintext,
                offset = HEADER_BYTES,
                length = plaintext.size - HEADER_BYTES,
                expectedBytes = Math.multiplyExact(Math.multiplyExact(header.widthPx, header.heightPx), 4),
            )
        }
        return try {
            DecodedTemplate.fromOwnedRgba(header.widthPx, header.heightPx, templateBytes)
        } catch (error: Throwable) {
            templateBytes.fill(0)
            throw error
        }
    }

    private fun readHeader(plaintext: ByteArray): TemplateHeader {
        require(plaintext.size > HEADER_BYTES) { "Template payload is truncated" }
        require(
            plaintext[0] == MAGIC[0] &&
                plaintext[1] == MAGIC[1] &&
                plaintext[2] == MAGIC[2] &&
                plaintext[3] == MAGIC[3],
        ) {
            "Template payload has an unknown format"
        }
        val version = plaintext[4]
        require(version == LEGACY_FORMAT_VERSION || version == FORMAT_VERSION) {
            "Template payload version is unsupported"
        }
        val buffer = ByteBuffer.wrap(plaintext, 5, 8).order(ByteOrder.BIG_ENDIAN)
        val width = buffer.int
        val height = buffer.int
        require(width > 0 && height > 0 && width.toLong() * height <= DecodedTemplate.MAX_TEMPLATE_PIXELS) {
            "Template dimensions are invalid"
        }
        return TemplateHeader(version, width, height)
    }

    private fun maxPlaintextBytes(): Long = maxEncryptedBytes - ENCRYPTION_OVERHEAD_BYTES

    private fun inflateExactly(
        plaintext: ByteArray,
        offset: Int,
        length: Int,
        expectedBytes: Int,
    ): ByteArray {
        val output = ByteArray(expectedBytes)
        val inflater = Inflater()
        try {
            inflater.setInput(plaintext, offset, length)
            var written = 0
            while (written < output.size) {
                val count = inflater.inflate(output, written, output.size - written)
                if (count == 0) {
                    require(!inflater.finished() && !inflater.needsInput() && !inflater.needsDictionary()) {
                        "Template payload is truncated"
                    }
                }
                written += count
            }
            val extra = ByteArray(1)
            while (!inflater.finished()) {
                val count = inflater.inflate(extra, 0, 1)
                require(count == 0) { "Template payload expands beyond its declared dimensions" }
                require(!inflater.needsInput() && !inflater.needsDictionary()) {
                    "Template payload is truncated"
                }
            }
            return output
        } catch (error: Throwable) {
            output.fill(0)
            throw error
        } finally {
            inflater.end()
        }
    }

    private fun writeIntBigEndian(output: ByteArrayOutputStream, value: Int) {
        output.write((value ushr 24) and 0xFF)
        output.write((value ushr 16) and 0xFF)
        output.write((value ushr 8) and 0xFF)
        output.write(value and 0xFF)
    }

    private fun associatedData(assetId: AssetId): ByteArray = "template:${assetId.value}".encodeToByteArray()

    private class SensitiveByteArrayOutputStream(initialCapacity: Int) : ByteArrayOutputStream(initialCapacity) {
        fun clearBuffer() {
            buf.fill(0)
            count = 0
        }
    }

    private companion object {
        val MAGIC = byteArrayOf('V'.code.toByte(), 'Y'.code.toByte(), 'T'.code.toByte(), '1'.code.toByte())
        const val LEGACY_FORMAT_VERSION: Byte = 1
        const val FORMAT_VERSION: Byte = 2
        const val HEADER_BYTES = 4 + 1 + 4 + 4
        const val ENCRYPTION_OVERHEAD_BYTES = 4 + 2 + 16 + 16
        const val DEFAULT_MAX_ENCRYPTED_BYTES = 16L * 1024L * 1024L
        const val ZLIB_BUFFER_BYTES = 32 * 1024
    }
}

private data class TemplateHeader(val version: Byte, val widthPx: Int, val heightPx: Int)

internal data class VerifiedTemplateAsset(
    val widthPx: Int,
    val heightPx: Int,
    val upgradedBytes: ByteArray?,
)
