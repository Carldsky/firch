package com.firch.agent

import android.app.AlarmManager
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.os.Build
import org.json.JSONArray
import org.json.JSONObject

/**
 * Pengingat ("ingatkan aku minum obat jam 8"): disimpan di HP, dibunyikan lewat AlarmManager,
 * muncul sebagai notifikasi dan diucapkan Firch (kecuali mode jangan ganggu).
 */
object Reminders {
    data class Item(val id: Int, val at: Long, val text: String, val indo: Boolean)

    private const val PREFS = "firch"
    private const val KEY = "reminders"
    private const val CHANNEL = "reminders"
    const val EXTRA_ID = "reminder_id"

    private fun prefs(context: Context) = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)

    fun all(context: Context): List<Item> {
        val json = prefs(context).getString(KEY, null) ?: return emptyList()
        return runCatching {
            val arr = JSONArray(json)
            (0 until arr.length()).map { i ->
                arr.getJSONObject(i).let { Item(it.getInt("id"), it.getLong("at"), it.getString("text"), it.optBoolean("indo")) }
            }.sortedBy { it.at }
        }.getOrDefault(emptyList())
    }

    private fun save(context: Context, items: List<Item>) {
        val arr = JSONArray()
        items.forEach { arr.put(JSONObject().put("id", it.id).put("at", it.at).put("text", it.text).put("indo", it.indo)) }
        prefs(context).edit().putString(KEY, arr.toString()).apply()
    }

    fun add(context: Context, at: Long, text: String): Item {
        val items = all(context)
        val item = Item((items.maxOfOrNull { it.id } ?: 0) + 1, at, text, Lang.indo)
        save(context, items + item)
        schedule(context, item)
        FirchBus.changed()
        return item
    }

    fun remove(context: Context, id: Int) {
        alarmManager(context).cancel(pending(context, id))
        save(context, all(context).filter { it.id != id })
        FirchBus.changed()
    }

    fun clear(context: Context) {
        all(context).forEach { alarmManager(context).cancel(pending(context, it.id)) }
        save(context, emptyList())
        FirchBus.changed()
    }

    private fun alarmManager(context: Context) = context.getSystemService(AlarmManager::class.java)

    private fun pending(context: Context, id: Int): PendingIntent = PendingIntent.getBroadcast(
        context, id,
        Intent(context, ReminderReceiver::class.java).putExtra(EXTRA_ID, id),
        PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
    )

    private fun schedule(context: Context, item: Item) {
        val am = alarmManager(context)
        val exact = Build.VERSION.SDK_INT < Build.VERSION_CODES.S || am.canScheduleExactAlarms()
        try {
            if (exact) am.setExactAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, item.at, pending(context, item.id))
            else am.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, item.at, pending(context, item.id))
        } catch (e: SecurityException) {
            am.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, item.at, pending(context, item.id))
        }
    }

    /** Setelah HP restart, alarm hilang: pasang ulang (yang sudah lewat langsung dibunyikan). */
    fun rescheduleAll(context: Context) {
        val now = System.currentTimeMillis()
        all(context).forEach { schedule(context, if (it.at < now) it.copy(at = now + 5_000) else it) }
    }

    fun fire(context: Context, id: Int) {
        val item = all(context).firstOrNull { it.id == id } ?: return
        save(context, all(context).filter { it.id != id })
        FirchBus.changed()
        notify(context, item)
        FirchBus.log("Pengingat: ${item.text}")
        if (!Prefs.isQuiet(context) && FirchService.running) {
            val speech = if (item.indo) "Hei, pengingat: ${item.text}." else "Hey sir, a reminder: ${item.text}."
            runCatching {
                context.startService(
                    Intent(context, FirchService::class.java)
                        .setAction(FirchService.ACTION_SAY)
                        .putExtra(FirchService.EXTRA_TEXT, speech)
                        .putExtra(FirchService.EXTRA_INDO, item.indo)
                )
            }
        }
    }

    /** Android melarang mikrofon menyala sendiri setelah restart: minta pengguna mengetuk notifikasi. */
    fun offerRestart(context: Context) {
        val nm = context.getSystemService(NotificationManager::class.java)
        nm.createNotificationChannel(NotificationChannel("restart", "Nyalakan ulang Firch", NotificationManager.IMPORTANCE_DEFAULT))
        val open = PendingIntent.getActivity(
            context, 1,
            Intent(context, MainActivity::class.java).setAction(MainActivity.ACTION_START_FIRCH)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
        )
        val n = Notification.Builder(context, "restart")
            .setSmallIcon(R.drawable.ic_stat_firch)
            .setContentTitle("Firch belum menyala")
            .setContentText("HP baru dinyalakan ulang. Ketuk untuk menyalakan Firch.")
            .setContentIntent(open)
            .setAutoCancel(true)
            .build()
        runCatching { nm.notify(900, n) }
    }

    private fun notify(context: Context, item: Item) {
        val nm = context.getSystemService(NotificationManager::class.java)
        nm.createNotificationChannel(
            NotificationChannel(CHANNEL, "Pengingat", NotificationManager.IMPORTANCE_HIGH).apply {
                description = "Pengingat yang kamu minta ke Firch"
            }
        )
        val open = PendingIntent.getActivity(
            context, 0, Intent(context, MainActivity::class.java), PendingIntent.FLAG_IMMUTABLE
        )
        val n = Notification.Builder(context, CHANNEL)
            .setSmallIcon(android.R.drawable.ic_popup_reminder)
            .setContentTitle("Pengingat dari Firch")
            .setContentText(item.text)
            .setCategory(Notification.CATEGORY_REMINDER)
            .setContentIntent(open)
            .setAutoCancel(true)
            .build()
        runCatching { nm.notify(1000 + item.id, n) }
    }
}

/** Dipanggil AlarmManager saat waktunya tiba, dan saat HP selesai menyala ulang. */
class ReminderReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        when (intent.action) {
            Intent.ACTION_BOOT_COMPLETED -> {
                Reminders.rescheduleAll(context)
                if (Prefs.wasRunning(context)) Reminders.offerRestart(context)
            }
            Intent.ACTION_MY_PACKAGE_REPLACED -> Reminders.rescheduleAll(context)
            else -> Reminders.fire(context, intent.getIntExtra(Reminders.EXTRA_ID, -1))
        }
    }
}
