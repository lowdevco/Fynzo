package com.lowdevco.fynzo.update

import com.lowdevco.fynzo.BuildConfig
import com.lowdevco.fynzo.FynzoApp
import com.lowdevco.fynzo.data.AvailableUpdate
import com.lowdevco.fynzo.data.now
import kotlinx.coroutines.flow.first
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL

/** Where new versions are published. Public repo: no key needed (GitHub allows 60 checks an hour per phone). */
private const val LATEST = "https://api.github.com/repos/lowdevco/Fynzo/releases/latest"
private const val DAY_MILLIS = 86_400_000L

/**
 * "v0.10.0" is newer than "0.9.2": compares number by number, ignoring a leading v/V and +build
 * metadata. A prerelease ("1.0.0-beta") is older than its release ("1.0.0").
 */
fun isNewer(tag: String, current: String): Boolean {
    fun split(v: String) = v.trim().removePrefix("v").removePrefix("V").substringBefore('+').let { it.substringBefore('-') to it.substringAfter('-', "") }
    val (coreA, preA) = split(tag)
    val (coreB, preB) = split(current)
    val a = coreA.split('.').map { it.toIntOrNull() ?: 0 }
    val b = coreB.split('.').map { it.toIntOrNull() ?: 0 }
    for (i in 0 until maxOf(a.size, b.size)) {
        val x = a.getOrElse(i) { 0 }
        val y = b.getOrElse(i) { 0 }
        if (x != y) return x > y
    }
    return when {
        preA == preB -> false
        preA.isEmpty() -> true // release beats its prerelease
        preB.isEmpty() -> false
        else -> preA > preB // shortcut: plain string order ("rc.10" < "rc.2"), fine for beta/rc tags
    }
}

/**
 * Asks GitHub for the latest release, at most once a day unless [force]. Only the request itself
 * leaves the phone (no data, no account). Returns a message for the "Check now" button.
 */
suspend fun checkForUpdate(app: FynzoApp, force: Boolean = false): String {
    val s = app.settings
    // in 0 until DAY: a clock set backwards must not block checks until it catches up.
    if (!force && (!s.checkUpdates.first() || now() - s.updateChecked.first() in 0 until DAY_MILLIS)) return ""
    return try {
        val c = URL(LATEST).openConnection() as HttpURLConnection
        c.connectTimeout = 10_000
        c.readTimeout = 10_000
        c.setRequestProperty("Accept", "application/vnd.github+json")
        c.setRequestProperty("User-Agent", "Fynzo-Android") // GitHub rejects requests without one
        try {
            when (c.responseCode) {
                404 -> { s.updateFound(null, now()); "No releases published yet." }
                200 -> {
                    val j = JSONObject(c.inputStream.use { it.readBytes().decodeToString() })
                    val tag = j.getString("tag_name")
                    if (isNewer(tag, BuildConfig.VERSION_NAME)) {
                        s.updateFound(AvailableUpdate(tag, j.getString("html_url")), now())
                        "Fynzo $tag is available."
                    } else {
                        s.updateFound(null, now())
                        "You have the latest version (${BuildConfig.VERSION_NAME})."
                    }
                }
                else -> "Couldn't check right now (GitHub replied ${c.responseCode})."
            }
        } finally {
            c.disconnect()
        }
    } catch (e: Exception) {
        "Couldn't check for updates. Are you online?"
    }
}
