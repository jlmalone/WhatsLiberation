package vision.salient.export

import java.time.LocalDateTime
import java.time.format.DateTimeFormatter
import java.time.format.ResolverStyle
import java.util.Locale

/** Source ranges are UTF-16 offsets into the unchanged decoded transcript. */
data class TranscriptEvent(
    val ordinal: Int,
    val previousOrdinal: Int?,
    val localTimestamp: LocalDateTime,
    val sourceStart: Int,
    val sourceEndExclusive: Int,
    val payloadStart: Int,
)

/**
 * Projects supported export text into an ordered, acyclic chain within one artifact.
 * Keep the original bytes in the archive. Text exports do not prove account coverage,
 * provider message identities, reply targets, time zones, or participant identities.
 */
object WhatsAppTranscript {
    enum class Layout { ANDROID, IOS }

    private val androidHeader = Regex("""^\u200e?(\d{1,4}[/.-]\d{1,2}[/.-]\d{1,4},? \d{1,2}:\d{2}(?::\d{2})?(?:[ \u202f\u00a0](?i:AM|PM))?) - """)
    private val iosHeader = Regex("""^\u200e?\[([^\]\r\n]+)] """)
    private val lineBreak = Regex("\\r\\n|[\\r\\n]")

    fun project(source: String, layout: Layout, timestampPattern: String): List<TranscriptEvent> {
        require(source.isNotEmpty()) { "Empty transcript" }
        val formatter = DateTimeFormatter.ofPattern(timestampPattern, Locale.US)
            .withResolverStyle(ResolverStyle.STRICT)
        val header = when (layout) {
            Layout.ANDROID -> androidHeader
            Layout.IOS -> iosHeader
        }
        val events = mutableListOf<TranscriptEvent>()

        fun readLine(start: Int, end: Int) {
            val contentStart = if (start == 0 && source[0] == '\uFEFF') 1 else start
            val match = header.find(source.substring(contentStart, end)) ?: return
            val timestamp = try {
                LocalDateTime.parse(match.groupValues[1].replace('\u202f', ' ').replace('\u00a0', ' '), formatter)
            } catch (_: java.time.format.DateTimeParseException) {
                throw IllegalArgumentException("A transcript header did not match the selected timestamp format")
            }
            val previous = events.lastOrNull()
            require(previous != null || start == 0) { "Unrecognized transcript preamble" }
            if (previous != null) events[previous.ordinal] = previous.copy(sourceEndExclusive = start)
            events += TranscriptEvent(
                ordinal = events.size,
                previousOrdinal = previous?.ordinal,
                localTimestamp = timestamp,
                sourceStart = start,
                sourceEndExclusive = source.length,
                payloadStart = contentStart + match.range.last + 1,
            )
        }

        var lineStart = 0
        for (separator in lineBreak.findAll(source)) {
            readLine(lineStart, separator.range.first)
            lineStart = separator.range.last + 1
        }
        if (lineStart < source.length) readLine(lineStart, source.length)
        require(events.isNotEmpty()) { "No recognized transcript headers" }
        return events
    }
}
