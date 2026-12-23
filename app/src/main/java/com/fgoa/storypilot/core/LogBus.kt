package com.fgoa.storypilot.core

import android.os.Handler
import android.os.Looper
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.concurrent.CopyOnWriteArraySet

object LogBus {
    private const val MAX_LINES = 35
    private val mainHandler = Handler(Looper.getMainLooper())
    private val timeFormat = SimpleDateFormat("HH:mm:ss", Locale.US)
    private val lines = ArrayDeque<String>()
    private val listeners = CopyOnWriteArraySet<(List<String>, String) -> Unit>()

    @Volatile
    var lastStatus: String = "FGOa sẵn sàng"
        private set

    fun log(message: String, pillStatus: String = message) {
        val stamp = timeFormat.format(Date())
        val entry = "[$stamp] $message"
        lastStatus = pillStatus
        val snapshot: List<String>
        synchronized(lines) {
            lines.addFirst(entry)
            while (lines.size > MAX_LINES) lines.removeLast()
            snapshot = lines.toList()
        }
        mainHandler.post {
            listeners.forEach { it(snapshot, pillStatus) }
        }
    }

    fun clear() {
        synchronized(lines) {
            lines.clear()
        }
        lastStatus = "FGOa sẵn sàng"
        mainHandler.post {
            listeners.forEach { it(emptyList(), lastStatus) }
        }
    }

    fun addListener(listener: (List<String>, String) -> Unit) {
        listeners.add(listener)
        val snapshot = synchronized(lines) { lines.toList() }
        mainHandler.post { listener(snapshot, lastStatus) }
    }

    fun removeListener(listener: (List<String>, String) -> Unit) {
        listeners.remove(listener)
    }
}
