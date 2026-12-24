package com.firch.agent

import android.content.Intent
import android.os.Build
import android.os.SystemClock
import android.provider.AlarmClock
import com.firch.agent.Lang.t

// Timer (hitung mundur lewat aplikasi Jam) dan stopwatch (dihitung Firch sendiri, bisa ditanya kapan saja).

internal val timerWords = setOf("timer", "countdown", "hitung mundur", "pewaktu")
internal val stopwatchWords = setOf("stopwatch", "stop watch", "stopwac", "stopwach")

private var timerEndsAt = 0L
private var stopwatchStart = 0L

internal fun isTimerCommand(text: String) = timerWords.any { text.contains(it) }
internal fun isStopwatchCommand(text: String) = stopwatchWords.any { text.contains(it) }

private val cancelWords = Regex("\\b(batal|batalkan|cancel|hapus|matikan|matiin|stop|hentikan|delete|dismiss)\\b")
private val askWords = Regex("\\b(sisa|berapa|how much|how long|left|lagi berapa|tinggal)\\b")

internal fun CommandHandler.timer(text: String): Reply {
    val now = SystemClock.elapsedRealtime()
    // "sisa timer berapa?"
    if (askWords.containsMatchIn(text) && Durations.seconds(text) == null) {
        val left = ((timerEndsAt - now) / 1000).toInt()
        return if (left > 0) Reply(t("${Durations.say(left, false)} left on the timer.", "Timernya tinggal ${Durations.say(left, true)}."))
        else Reply(t("There's no timer running, sir.", "Gak ada timer yang jalan."))
    }
    if (cancelWords.containsMatchIn(text)) {
        timerEndsAt = 0L
        val ok = Build.VERSION.SDK_INT >= 28 && start(Intent(AlarmClock.ACTION_DISMISS_TIMER))
        return Reply(if (ok) t("Timer cancelled.", "Timer dibatalkan.") else t("Timer stopped.", "Timer dihentikan."))
    }
    remember { s -> timer("timer $s") }
    val secs = Durations.seconds(text)
        ?: return followUp(t("For how long, sir?", "Berapa lama?")) { ans -> Durations.seconds(ans)?.let { timer("timer $ans") } }
    val intent = Intent(AlarmClock.ACTION_SET_TIMER)
        .putExtra(AlarmClock.EXTRA_LENGTH, secs)
        .putExtra(AlarmClock.EXTRA_MESSAGE, "Firch")
        .putExtra(AlarmClock.EXTRA_SKIP_UI, true)
    if (!start(intent)) return Reply(t("I couldn't find a clock app, sir.", "Aplikasi jamnya gak ketemu."))
    timerEndsAt = now + secs * 1000L
    return Reply(t("Timer set for ${Durations.say(secs, false)}.", "Timer ${Durations.say(secs, true)} dimulai."))
}

internal fun CommandHandler.stopwatch(said: String): Reply {
    val text = said.replace("stop watch", "stopwatch")
    val now = SystemClock.elapsedRealtime()
    val running = stopwatchStart != 0L
    val elapsed = ((now - stopwatchStart) / 1000).toInt()
    return when {
        cancelWords.containsMatchIn(text) || Regex("\\b(selesai|udahan|end|finish)\\b").containsMatchIn(text) -> {
            if (!running) return Reply(t("The stopwatch isn't running, sir.", "Stopwatch-nya belum jalan."))
            stopwatchStart = 0L
            Reply(t("Stopwatch stopped at ${Durations.say(elapsed, false)}.", "Stopwatch berhenti di ${Durations.say(elapsed, true)}."))
        }
        askWords.containsMatchIn(text) || Regex("\\b(lap|cek|check)\\b").containsMatchIn(text) ->
            if (running) Reply(t("${Durations.say(elapsed, false)} so far.", "Sudah ${Durations.say(elapsed, true)}."))
            else Reply(t("The stopwatch isn't running, sir.", "Stopwatch-nya belum jalan."))
        Regex("\\b(ulang|reset|restart|dari awal)\\b").containsMatchIn(text) || !running -> {
            stopwatchStart = now
            Reply(t("Stopwatch started.", "Stopwatch dimulai."))
        }
        else -> Reply(t("The stopwatch is at ${Durations.say(elapsed, false)}.", "Stopwatch-nya sudah ${Durations.say(elapsed, true)}."))
    }
}

internal fun CommandHandler.driving(on: Boolean): Reply {
    if (on == Driving.active) return Reply(if (on) t("Driving mode is already on, sir.", "Mode berkendara sudah nyala.") else t("Driving mode is already off.", "Mode berkendara sudah mati."))
    if (on) Driving.start(null) else Driving.stop()
    return Reply(
        if (on) t("Driving mode on. I'll read your messages out loud. Drive safe, sir.", "Mode berkendara nyala. Pesan WA kubacakan semua. Hati-hati di jalan.")
        else t("Driving mode off. Welcome, sir.", "Mode berkendara mati. Selamat sampai.")
    )
}
