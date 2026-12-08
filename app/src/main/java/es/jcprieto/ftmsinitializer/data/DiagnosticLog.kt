package es.jcprieto.ftmsinitializer.data

import java.time.Instant

class DiagnosticLog(private val capacity: Int = 500) {
    private val entries = ArrayDeque<String>()

    // Callers supply only protocol identifiers, fixed events and numeric status codes.
    @Synchronized
    fun add(message: String) {
        if (entries.size == capacity) entries.removeFirst()
        entries.addLast("${Instant.now()}  $message")
    }

    @Synchronized
    fun snapshot(): String = entries.joinToString(separator = "\n", postfix = "\n")
}
