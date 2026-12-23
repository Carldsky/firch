package com.firch.agent

import android.app.Activity
import android.app.PendingIntent
import android.content.Intent
import android.content.pm.PackageInstaller
import android.os.Build
import org.json.JSONObject
import java.io.File
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL

/**
 * Pembaruan Firch dari GitHub Releases: cek rilis terbaru, unduh APK-nya, lalu pasang.
 * fetchLatest() dan download() memakai jaringan, jadi panggil dari thread latar belakang.
 */
object Updater {
    const val ACTION_INSTALL_STATUS = "com.firch.agent.INSTALL_STATUS"

    data class Release(val version: String, val apkUrl: String)

    val configured: Boolean get() = BuildConfig.UPDATE_REPO.contains("/")

    /** Rilis terbaru di GitHub. */
    fun fetchLatest(): Release {
        val conn = open("https://api.github.com/repos/${BuildConfig.UPDATE_REPO}/releases/latest")
        conn.setRequestProperty("Accept", "application/vnd.github+json")
        try {
            when (conn.responseCode) {
                in 200..299 -> {}
                404 -> throw IOException("Belum ada rilis di GitHub")
                else -> throw IOException("GitHub menjawab ${conn.responseCode}")
            }
            val json = JSONObject(conn.inputStream.bufferedReader().use { it.readText() })
            val assets = json.getJSONArray("assets")
            val apk = (0 until assets.length()).map { assets.getJSONObject(it) }
                .firstOrNull { it.getString("name").endsWith(".apk") }
                ?: throw IOException("Rilis terbaru tidak punya file APK")
            return Release(json.getString("tag_name").removePrefix("v"), apk.getString("browser_download_url"))
        } finally {
            conn.disconnect()
        }
    }

    /** True jika versi [remote] (mis. "0.3") lebih baru dari versi yang terpasang. */
    fun isNewer(remote: String, local: String = BuildConfig.VERSION_NAME): Boolean {
        val r = remote.split(".").map { it.toIntOrNull() ?: 0 }
        val l = local.split(".").map { it.toIntOrNull() ?: 0 }
        for (i in 0 until maxOf(r.size, l.size)) {
            val a = r.getOrElse(i) { 0 }
            val b = l.getOrElse(i) { 0 }
            if (a != b) return a > b
        }
        return false
    }

    /** Mengunduh APK ke cache; [onProgress] menerima persen 0..100 (atau -1 jika ukuran tidak diketahui). */
    fun download(activity: Activity, release: Release, onProgress: (Int) -> Unit): File {
        val file = File(activity.cacheDir, "firch-update.apk")
        file.delete()
        val conn = open(release.apkUrl)
        try {
            if (conn.responseCode !in 200..299) throw IOException("Gagal mengunduh (${conn.responseCode})")
            val total = conn.contentLengthLong
            conn.inputStream.use { input ->
                file.outputStream().use { output ->
                    val buf = ByteArray(64 * 1024)
                    var done = 0L
                    var lastPercent = -2
                    while (true) {
                        val n = input.read(buf)
                        if (n < 0) break
                        output.write(buf, 0, n)
                        done += n
                        val percent = if (total > 0) (done * 100 / total).toInt() else -1
                        if (percent != lastPercent) {
                            lastPercent = percent
                            onProgress(percent)
                        }
                    }
                }
            }
        } finally {
            conn.disconnect()
        }
        return file
    }

    /**
     * Menyerahkan APK ke penginstal Android. Hasilnya dikirim ke MainActivity
     * dengan aksi [ACTION_INSTALL_STATUS]; di sana layar konfirmasi "Perbarui" ditampilkan.
     */
    fun install(activity: Activity, apk: File) {
        val installer = activity.packageManager.packageInstaller
        val params = PackageInstaller.SessionParams(PackageInstaller.SessionParams.MODE_FULL_INSTALL)
        params.setAppPackageName(activity.packageName)
        val sessionId = installer.createSession(params)
        installer.openSession(sessionId).use { session ->
            session.openWrite("firch.apk", 0, apk.length()).use { out ->
                apk.inputStream().use { it.copyTo(out) }
                session.fsync(out)
            }
            val callback = Intent(activity, MainActivity::class.java).setAction(ACTION_INSTALL_STATUS)
            val flags = PendingIntent.FLAG_UPDATE_CURRENT or
                (if (Build.VERSION.SDK_INT >= 31) PendingIntent.FLAG_MUTABLE else 0)
            session.commit(PendingIntent.getActivity(activity, 0, callback, flags).intentSender)
        }
    }

    private fun open(url: String): HttpURLConnection =
        (URL(url).openConnection() as HttpURLConnection).apply {
            connectTimeout = 15_000
            readTimeout = 30_000
            instanceFollowRedirects = true
            setRequestProperty("User-Agent", "Firch-updater")
        }
}
