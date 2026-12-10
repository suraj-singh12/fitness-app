package com.recoveredfitness.app.imports

import java.io.IOException
import java.io.InputStream
import kotlin.coroutines.cancellation.CancellationException

class ImportTooLargeException(val limitBytes: Long) : IOException("file is larger than the ${limitBytes / (1024 * 1024)} MiB import limit")

/** Reads a UTF-8 text stream with a hard size limit and a cancellation check between chunks. */
object BoundedTextReader {
    const val DEFAULT_LIMIT_BYTES = 25L * 1024 * 1024

    /** [isCancelled] is polled between 64 KiB chunks; when it returns true a [CancellationException] is thrown. */
    fun read(input: InputStream, limitBytes: Long = DEFAULT_LIMIT_BYTES, isCancelled: () -> Boolean = { false }): String {
        val out = java.io.ByteArrayOutputStream()
        val buffer = ByteArray(64 * 1024)
        var total = 0L
        while (true) {
            if (isCancelled()) throw CancellationException("import cancelled")
            val n = input.read(buffer)
            if (n < 0) break
            total += n
            if (total > limitBytes) throw ImportTooLargeException(limitBytes)
            out.write(buffer, 0, n)
        }
        return out.toString(Charsets.UTF_8.name())
    }
}
