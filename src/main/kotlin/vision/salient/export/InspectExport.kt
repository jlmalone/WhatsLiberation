package vision.salient.export

import java.nio.file.Path
import java.util.Locale
import kotlin.system.exitProcess

fun main(args: Array<String>) {
    if (args.size != 3) {
        System.err.println("Usage: inspect-export ANDROID|IOS <timestamp-pattern> <absolute TXT or ZIP path>")
        exitProcess(2)
    }
    val receipt = try {
        WhatsAppExportInspection.inspect(
            Path.of(args[2]),
            WhatsAppTranscript.Layout.valueOf(args[0].uppercase(Locale.ROOT)),
            args[1],
        )
    } catch (_: Exception) {
        System.err.println("Export inspection failed. Check the file, selected layout, timestamp pattern, and preview limits.")
        exitProcess(1)
    }
    println("sha256=${receipt.sha256} events=${receipt.eventCount} otherFiles=${receipt.otherFileCount}")
}
