package com.firch.agent

import android.os.Handler
import android.os.Looper
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/** Saluran sederhana dari service ke layar aplikasi: status terkini dan log singkat. */
object FirchBus {
    private val main = Handler(Looper.getMainLooper())
    private val logLines = ArrayDeque<String>()
    private val timeFmt = SimpleDateFormat("HH:mm:ss", Locale.US)

    var status: String = "Mati"
        private set

    var listener: (() -> Unit)? = null

    val log: List<String> get() = synchronized(logLines) { logLines.toList() }

    fun setStatus(text: String) {
        status = text
        notifyListener()
    }

    fun log(text: String) {
        synchronized(logLines) {
            logLines.addFirst("${timeFmt.format(Date())}  $text")
            while (logLines.size > 200) logLines.removeLast()
        }
        notifyListener()
    }

    /** Data lain berubah (pengingat, mode jangan ganggu): segarkan layar. */
    fun changed() = notifyListener()

    private fun notifyListener() {
        main.post { listener?.invoke() }
    }
}
