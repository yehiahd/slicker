package dev.slicker.core

import android.os.Looper
import android.util.Printer
import java.util.concurrent.CopyOnWriteArrayList

/**
 * The main Looper has a single message-logging slot. Plugins that need per-message timing register
 * here instead of calling [Looper.setMessageLogging] directly, so they don't overwrite each other.
 * Lines are ">>>>> Dispatching to ..." before a message and "<<<<< Finished to ..." after it.
 */
object MainLooperMonitor {
    private val printers = CopyOnWriteArrayList<Printer>()
    private val dispatcher = Printer { line -> for (p in printers) p.println(line) }

    /** Call on the main thread. */
    fun add(printer: Printer) {
        if (printers.addIfAbsent(printer) && printers.size == 1) {
            Looper.getMainLooper().setMessageLogging(dispatcher)
        }
    }

    /** Call on the main thread. */
    fun remove(printer: Printer) {
        if (printers.remove(printer) && printers.isEmpty()) {
            Looper.getMainLooper().setMessageLogging(null)
        }
    }
}
