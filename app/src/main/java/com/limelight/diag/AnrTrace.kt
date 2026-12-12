package com.limelight.diag

/**
 * The part of the system's ANR thread dump (`ApplicationExitInfo.getTraceInputStream`) that tells why the app stopped responding:
 * the main thread's Java stack and, when it waits for a lock, the stack of the thread that holds it. The `|` state lines and the
 * `native:` frames are left out (addresses, build ids and install paths that say nothing the Java frames do not).
 */
object AnrTrace {
    /** The dump is read no further than this many lines (a dump of every thread is a few thousand). */
    const val MAX_LINES = 50_000

    /** Frames and lock lines kept per thread. */
    const val MAX_THREAD_LINES = 60

    private const val MAIN_TID = "1"
    private val tidPattern = Regex("""\btid=(\d+)\b""")
    private val holderPattern = Regex("""held by thread (\d+)""")

    private class Block(val header: String, val tid: String?) {
        val lines = mutableListOf<String>()
        fun text() = (listOf(header) + lines).joinToString("\n")
    }

    /** The main thread (and the lock holder) from the [dump]'s lines, or blank when the dump has no main thread. */
    fun mainThread(dump: Sequence<String>): String {
        val threads = HashMap<String, Block>()
        var current: Block? = null
        var main: Block? = null
        var holderTid: String? = null
        val done = { main != null && (holderTid == null || holderTid in threads) }

        fun close() {
            val thread = current ?: return
            current = null
            val tid = thread.tid ?: return
            if (tid !in threads) threads[tid] = thread
            if (tid == MAIN_TID && main == null) {
                main = thread
                holderTid = thread.lines.firstNotNullOfOrNull { holderPattern.find(it)?.groupValues?.get(1) }?.takeIf { it != MAIN_TID }
            }
        }

        for (line in dump.take(MAX_LINES)) {
            when {
                line.startsWith("\"") && " tid=" in line -> {
                    close()
                    current = Block(line.trimEnd(), tidPattern.find(line)?.groupValues?.get(1))
                }
                line.isBlank() -> close()
                else -> {
                    val thread = current ?: continue
                    val text = line.trim()
                    if ((text.startsWith("at ") || text.startsWith("- ")) && thread.lines.size < MAX_THREAD_LINES) thread.lines += "  $text"
                }
            }
            if (current == null && done()) break
        }
        close()

        val found = main ?: return ""
        val holder = holderTid?.let(threads::get)
        return listOfNotNull(found, holder).joinToString("\n\n") { it.text() }
    }
}
