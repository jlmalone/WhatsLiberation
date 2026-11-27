package vision.salient.export

import java.nio.ByteBuffer
import java.nio.charset.StandardCharsets
import java.nio.file.Files
import java.nio.file.Path
import java.security.DigestInputStream
import java.security.MessageDigest
import java.util.HexFormat
import java.util.zip.ZipInputStream

/** Aggregate preview of an explicitly supplied artifact. Does not extract files. */
object WhatsAppExportInspection {
    data class Receipt(
        val sha256: String,
        val eventCount: Int,
        val otherFileCount: Int,
    )

    private const val MAX_TRANSCRIPT_BYTES = 32 * 1024 * 1024
    private const val MAX_ENTRIES = 20_000
    private const val MAX_EXPANDED_BYTES = 8L * 1024 * 1024 * 1024

    fun inspect(path: Path, layout: WhatsAppTranscript.Layout, timestampPattern: String): Receipt {
        require(path.isAbsolute && Files.isRegularFile(path)) { "Expected an absolute export file path" }
        val digest = MessageDigest.getInstance("SHA-256")
        return DigestInputStream(Files.newInputStream(path).buffered(), digest).use { source ->
            val (transcript, otherFiles) = when (path.fileName.toString().substringAfterLast('.').lowercase()) {
                "txt" -> readTranscript(source) to 0
                "zip" -> readZip(source)
                else -> throw IllegalArgumentException("Expected TXT or ZIP export")
            }
            val text = StandardCharsets.UTF_8.newDecoder().decode(ByteBuffer.wrap(transcript)).toString()
            val events = WhatsAppTranscript.project(text, layout, timestampPattern)
            Receipt(HexFormat.of().formatHex(digest.digest()), events.size, otherFiles)
        }
    }

    private fun readTranscript(source: java.io.InputStream): ByteArray {
        val bytes = source.readNBytes(MAX_TRANSCRIPT_BYTES + 1)
        require(bytes.size <= MAX_TRANSCRIPT_BYTES) { "Transcript exceeds preview limit" }
        return bytes
    }

    private fun readZip(source: DigestInputStream): Pair<ByteArray, Int> {
        val zip = ZipInputStream(source)
        try {
            var transcript: ByteArray? = null
            var otherFiles = 0
            var entries = 0
            var expandedBytes = 0L
            val buffer = ByteArray(64 * 1024)
            while (true) {
                val entry = zip.nextEntry ?: break
                require(++entries <= MAX_ENTRIES) { "Archive exceeds entry limit" }
                if (!entry.isDirectory && entry.name.endsWith(".txt", ignoreCase = true)) {
                    require(transcript == null) { "Expected exactly one transcript in ZIP" }
                    transcript = readTranscript(zip)
                    expandedBytes += transcript.size
                } else {
                    if (!entry.isDirectory) otherFiles++
                    while (true) {
                        val count = zip.read(buffer)
                        if (count == -1) break
                        expandedBytes += count
                        require(expandedBytes <= MAX_EXPANDED_BYTES) { "Archive exceeds expanded size limit" }
                    }
                }
                require(expandedBytes <= MAX_EXPANDED_BYTES) { "Archive exceeds expanded size limit" }
            }
            // ZipInputStream stops at the central directory. Hash the rest of the source too.
            while (source.read(buffer) != -1) { /* digest the remainder */ }
            return requireNotNull(transcript) { "ZIP has no transcript" } to otherFiles
        } finally {
            zip.close()
        }
    }
}
