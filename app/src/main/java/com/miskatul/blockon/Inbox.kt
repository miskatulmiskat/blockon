package com.miskatul.blockon

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL

/** Remote announcement inbox.
 *
 * The developer publishes site/notifications.json (served at
 * https://blockon.pages.dev/notifications.json). The app fetches it,
 * caches it on-device, and shows a bell inbox with preview + full read.
 * Format: {"notifications":[{"id":"1","title":"...","body":"...",
 * "link":"https://...","date":"2026-12-23"}]}  (a bare array also works;
 * "message"/"url" are accepted as aliases for body/link.)
 */
object Inbox {
    const val URL = "https://blockon.pages.dev/notifications.json"

    data class Item(
        val id: String, val title: String, val body: String,
        val link: String, val date: String
    )

    private fun p(c: Context) = c.getSharedPreferences("blockon_inbox", Context.MODE_PRIVATE)

    fun cached(c: Context): List<Item> = parse(p(c).getString("json", "") ?: "")

    fun parse(raw: String): List<Item> {
        if (raw.isBlank()) return emptyList()
        val out = mutableListOf<Item>()
        try {
            val arr: JSONArray = if (raw.trimStart().startsWith("[")) JSONArray(raw)
                else JSONObject(raw).optJSONArray("notifications") ?: JSONArray()
            for (i in 0 until arr.length()) {
                val o = arr.optJSONObject(i) ?: continue
                val title = o.optString("title").trim()
                val body = o.optString("body").ifBlank { o.optString("message") }.trim()
                if (title.isEmpty() && body.isEmpty()) continue
                out.add(Item(
                    id = o.optString("id").ifBlank { "n$i-${title.hashCode()}" },
                    title = title.ifBlank { "BlockOn update" },
                    body = body,
                    link = o.optString("link").ifBlank { o.optString("url") }.trim(),
                    date = o.optString("date").trim()
                ))
            }
        } catch (_: Exception) { }
        return out
    }

    fun readIds(c: Context): Set<String> =
        p(c).getStringSet("read", emptySet()) ?: emptySet()

    fun unreadCount(c: Context): Int {
        val read = readIds(c)
        return cached(c).count { it.id !in read }
    }

    fun markRead(c: Context, id: String) {
        p(c).edit().putStringSet("read", readIds(c) + id).apply()
    }

    fun markAllRead(c: Context) {
        p(c).edit().putStringSet("read", cached(c).map { it.id }.toSet()).apply()
    }

    /** Fetch on a background thread; callback on main thread via [post].
     *  Returns through callback: true if the cached list changed. */
    fun refresh(c: Context, post: (Runnable) -> Unit, done: (Boolean) -> Unit) {
        Thread {
            var changed = false
            try {
                val conn = URL(URL).openConnection() as HttpURLConnection
                conn.connectTimeout = 8000
                conn.readTimeout = 8000
                conn.setRequestProperty("Cache-Control", "no-cache")
                if (conn.responseCode == 200) {
                    val raw = conn.inputStream.bufferedReader().use { it.readText() }
                    if (parse(raw).isNotEmpty() && raw != p(c).getString("json", "")) {
                        p(c).edit().putString("json", raw)
                            .putLong("fetchedAt", System.currentTimeMillis()).apply()
                        changed = true
                    }
                }
                conn.disconnect()
            } catch (_: Exception) { }
            post(Runnable { done(changed) })
        }.start()
    }
}
