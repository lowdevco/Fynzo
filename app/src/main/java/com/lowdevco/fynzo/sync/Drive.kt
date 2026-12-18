package com.lowdevco.fynzo.sync

import org.json.JSONObject
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder

/** Thrown when Google says the access token is no longer valid; the user has to sign in again. */
class SignInNeeded : Exception()

/**
 * The few Google Drive / profile calls Fynzo makes, straight from the phone (no server).
 * Everything lives in the hidden app-data folder: only Fynzo can see it, and it can't see the rest of Drive.
 */
class Drive(private val token: String) {
    private val fileName = "fynzo-sync.json"

    private fun call(url: String, method: String = "GET", body: ByteArray? = null, contentType: String? = null): String {
        val c = URL(url).openConnection() as HttpURLConnection
        try {
            c.connectTimeout = 15_000
            c.readTimeout = 30_000
            // HttpURLConnection can't send PATCH; Google APIs accept POST with this override header.
            if (method == "PATCH") {
                c.requestMethod = "POST"
                c.setRequestProperty("X-HTTP-Method-Override", "PATCH")
            } else c.requestMethod = method
            c.setRequestProperty("Authorization", "Bearer $token")
            if (body != null) {
                c.doOutput = true
                c.setRequestProperty("Content-Type", contentType)
                c.outputStream.use { it.write(body) }
            }
            val code = c.responseCode
            if (code == 401) throw SignInNeeded()
            if (code !in 200..299) throw IOException("Google Drive replied $code")
            return c.inputStream.use { it.readBytes().decodeToString() }
        } finally {
            c.disconnect()
        }
    }

    /** Name, email and photo URL from the Google account. */
    fun profile(): Triple<String, String, String?> {
        val j = JSONObject(call("https://www.googleapis.com/oauth2/v3/userinfo"))
        return Triple(j.optString("name"), j.optString("email"), j.optString("picture").ifBlank { null })
    }

    fun findFile(): String? {
        val q = URLEncoder.encode("name = '$fileName'", "UTF-8")
        val files = JSONObject(call("https://www.googleapis.com/drive/v3/files?spaces=appDataFolder&fields=files(id)&q=$q"))
            .getJSONArray("files")
        return if (files.length() > 0) files.getJSONObject(0).getString("id") else null
    }

    fun download(id: String): String = call("https://www.googleapis.com/drive/v3/files/$id?alt=media")

    fun upload(id: String?, content: String) {
        if (id != null) {
            call("https://www.googleapis.com/upload/drive/v3/files/$id?uploadType=media", "PATCH", content.toByteArray(), "application/json")
            return
        }
        val boundary = "fynzo-boundary"
        val body = buildString {
            append("--$boundary\r\nContent-Type: application/json; charset=UTF-8\r\n\r\n")
            append(JSONObject().put("name", fileName).put("parents", org.json.JSONArray().put("appDataFolder")).toString())
            append("\r\n--$boundary\r\nContent-Type: application/json\r\n\r\n")
            append(content)
            append("\r\n--$boundary--")
        }
        call("https://www.googleapis.com/upload/drive/v3/files?uploadType=multipart", "POST", body.toByteArray(), "multipart/related; boundary=$boundary")
    }

    fun delete(id: String) {
        call("https://www.googleapis.com/drive/v3/files/$id", "DELETE")
    }
}
