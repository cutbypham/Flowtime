package com.cutbypham.tinyclock

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.net.Uri
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL

/**
 * Tiny, zero-dependency GitHub Releases update checker.
 * Checks at most once every 24h on a background thread and posts a notification
 * when a newer version tag is published.
 */
object UpdateChecker {
    private const val REPO = "cutbypham/tiny-clock"
    private const val API_URL = "https://api.github.com/repos/$REPO/releases/latest"
    private const val PREFS = "tinyclock_update_prefs"
    private const val KEY_LAST_CHECK = "last_check_ms"
    private const val KEY_NOTIFIED_TAG = "notified_tag"
    private const val CHECK_INTERVAL_MS = 24L * 60L * 60L * 1000L
    private const val CHANNEL_ID = "tinyclock_updates"
    private const val NOTIFY_ID = 2001

    fun checkIfDue(context: Context) {
        val prefs = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        val now = System.currentTimeMillis()
        if (now - prefs.getLong(KEY_LAST_CHECK, 0L) < CHECK_INTERVAL_MS) return
        prefs.edit().putLong(KEY_LAST_CHECK, now).apply()

        val appContext = context.applicationContext
        Thread {
            try {
                val conn = (URL(API_URL).openConnection() as HttpURLConnection).apply {
                    requestMethod = "GET"
                    connectTimeout = 5000
                    readTimeout = 5000
                    setRequestProperty("Accept", "application/vnd.github+json")
                    setRequestProperty("User-Agent", "tiny-clock-Android")
                }
                if (conn.responseCode != HttpURLConnection.HTTP_OK) {
                    conn.disconnect()
                    return@Thread
                }
                val body = conn.inputStream.bufferedReader().use { it.readText() }
                conn.disconnect()

                val json = JSONObject(body)
                val latestTag = json.optString("tag_name", "").trim()
                val htmlUrl = json.optString("html_url", "https://github.com/$REPO/releases/latest")
                if (latestTag.isBlank()) return@Thread

                val currentVersion = appContext.packageManager
                    .getPackageInfo(appContext.packageName, 0)
                    .versionName ?: "0.0.0"

                if (isNewerVersion(latestTag, currentVersion) &&
                    prefs.getString(KEY_NOTIFIED_TAG, "") != latestTag
                ) {
                    prefs.edit().putString(KEY_NOTIFIED_TAG, latestTag).apply()
                    postUpdateNotification(appContext, latestTag, htmlUrl)
                }
            } catch (_: Exception) {
                // Silent fail — never bother user offline.
            }
        }.start()
    }

    private fun isNewerVersion(latestTag: String, currentVersion: String): Boolean {
        val latestParts = parseVersion(latestTag)
        val currentParts = parseVersion(currentVersion)
        val maxLen = maxOf(latestParts.size, currentParts.size)
        for (i in 0 until maxLen) {
            val l = latestParts.getOrElse(i) { 0 }
            val c = currentParts.getOrElse(i) { 0 }
            if (l != c) return l > c
        }
        return false
    }

    private fun parseVersion(raw: String): List<Int> =
        raw.trimStart('v', 'V')
            .split('-', '+')[0]
            .split('.')
            .map { it.toIntOrNull() ?: 0 }

    private fun postUpdateNotification(context: Context, tag: String, url: String) {
        val nm = context.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        val channel = NotificationChannel(
            CHANNEL_ID,
            "Updates",
            NotificationManager.IMPORTANCE_DEFAULT
        )
        nm.createNotificationChannel(channel)

        val openIntent = Intent(Intent.ACTION_VIEW, Uri.parse(url)).apply {
            flags = Intent.FLAG_ACTIVITY_NEW_TASK
        }
        val pi = PendingIntent.getActivity(
            context,
            NOTIFY_ID,
            openIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        val notification = Notification.Builder(context, CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_launcher_foreground)
            .setContentTitle("tiny-clock $tag available")
            .setContentText("Tap to download the latest APK")
            .setAutoCancel(true)
            .setContentIntent(pi)
            .build()
        nm.notify(NOTIFY_ID, notification)
    }
}
